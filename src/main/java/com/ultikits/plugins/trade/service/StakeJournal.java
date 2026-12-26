package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.entity.PendingStakeReturn;
import com.ultikits.ultitools.entities.WhereCondition;
import com.ultikits.ultitools.interfaces.DataOperator;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;

/** Serializes escrow edits and retirement in submission order. Only detached rows cross threads. */
final class StakeJournal {
    private static final String KEY_PREFIX = "stake_";
    private static final String LEGACY_KEY_PREFIX = "stake:";
    private static final String PREFIX = "stake|";
    private final DataOperator<PendingStakeReturn> store;
    private final CompletableFuture<String> marker;
    private final Set<String> edited = ConcurrentHashMap.newKeySet();
    private final Set<String> queuedRetirements = ConcurrentHashMap.newKeySet();
    private final Set<String> failedRetirements = ConcurrentHashMap.newKeySet();
    // Rows that somebody else changed: this server's claim on them can never succeed.
    private final Set<String> lostStakes = ConcurrentHashMap.newKeySet();
    private volatile Throwable retirementFailure;
    private CompletableFuture<Void> tail;
    private final Set<UUID> recoveredOwners = new HashSet<>();

    StakeJournal(DataOperator<PendingStakeReturn> store, Path identity, Set<UUID> live) {
        this.store = store;
        marker = CompletableFuture.supplyAsync(() -> {
            try {
                if (Files.notExists(identity)) {
                    Files.createDirectories(identity.getParent());
                    Files.writeString(identity, UUID.randomUUID().toString(), StandardOpenOption.CREATE_NEW);
                }
                return PREFIX + UUID.fromString(Files.readString(identity).trim());
            } catch (IOException failure) {
                throw new CompletionException(failure);
            }
        }, Thread::startVirtualThread);
        tail = marker.thenAcceptAsync(token -> recover(token, live), Thread::startVirtualThread);
    }

    CompletableFuture<Void> retryRecovery(Set<UUID> live) {
        tail = tail.handleAsync((ignored, failure) -> {
            recover(marker.join(), live);
            return null;
        }, Thread::startVirtualThread);
        return tail;
    }

    // The server thread drains this set only after the recovery future completes.
    Set<UUID> recoveredOwners() {
        var owners = Set.copyOf(recoveredOwners);
        recoveredOwners.clear();
        return owners;
    }

    /**
     * Releases the rows that the last run left. The rows of this run carry the same marker, and a recovery that is
     * repeated can meet one whose trade has ended: its items are handed over, or this server still holds them.
     */
    private void recover(String token, Set<UUID> live) {
        var local = WhereCondition.builder().column("delivery_token").value(token).build();
        RuntimeException failed = null;
        for (var row : store.getAll(local)) {
            if (!token.equals(row.getDeliveryToken()) || !stakeKey(row.getId()) || writtenByThisRun(row.getId())) {
                continue;
            }
            try {
                UUID session = UUID.fromString(row.getId().substring(KEY_PREFIX.length()).split("[_:]", 2)[0]);
                if (!live.contains(session)) {
                    recoveredOwners.add(UUID.fromString(row.getOwnerUuid()));
                    row.setDeliveryToken(null);
                    if (!store.updateIf(row, local) && active(store.getById(row.getId()))) {
                        throw new IllegalStateException("Could not release stake " + row.getId());
                    }
                }
            } catch (RuntimeException failure) {
                failed = failure;
            }
        }
        if (failed != null) {
            throw failed;
        }
    }

    /** An ID is noted before its row is written and forgotten after the row is deleted. */
    private boolean writtenByThisRun(String stakeId) {
        return edited.stream().anyMatch(id -> stakeId(id).equals(stakeId));
    }

    static boolean active(PendingStakeReturn row) {
        return row != null && row.getDeliveryToken() != null && row.getDeliveryToken().startsWith(PREFIX);
    }

    static String stakeId(String transferId) {
        return KEY_PREFIX + transferId.replace(':', '_');
    }

    /** Whose offer a row holds, as its id says, or {@code null} if it is no offer's row or names nobody. */
    static UUID originalOwner(String id) {
        if (!stakeKey(id)) {
            return null;
        }
        String[] parts = id.substring(KEY_PREFIX.length()).split("[_:]", -1);
        try {
            UUID.fromString(parts[0]); // the trade
            return parts.length == 2 ? UUID.fromString(parts[1]) : null;
        } catch (IllegalArgumentException notAnOwner) {
            return null;
        }
    }

    /**
     * Follows the items in {@code after_delivery} while they are handed over to somebody else than their original
     * owner. Such a row otherwise looks like one that a settlement of 4.0.0 left. Reading the items ignores the line.
     */
    static final String HAND_OVER = "hand-over: true\n";

    /** Whether a held row was left by a settlement: it reserved the original owner's offer for the other trader. */
    static boolean leftBySettlement(PendingStakeReturn row) {
        UUID owner = originalOwner(row.getId());
        return owner != null && !owner.toString().equals(row.getOwnerUuid())
                && (row.getAfterDelivery() == null || !row.getAfterDelivery().endsWith("\n" + HAND_OVER));
    }

    static boolean stakeKey(String id) {
        return id != null && (id.startsWith(KEY_PREFIX) || id.startsWith(LEGACY_KEY_PREFIX));
    }

    static boolean recovered(PendingStakeReturn row) {
        return row.getDeliveryToken() == null && stakeKey(row.getId())
                && row.getStackCount() > 0 && row.getItems() != null && !row.getItems().isEmpty();
    }

    CompletableFuture<Void> pending() {
        return tail;
    }

    CompletableFuture<Void> save(String id, UUID owner, String items, int count) {
        edited.add(id);
        var row = new PendingStakeReturn();
        row.setId(stakeId(id));
        row.setOwnerUuid(owner.toString());
        row.setItems(items);
        row.setStackCount(count);
        row.setCreatedAt(System.currentTimeMillis());
        return enqueue(token -> write(id, count == 0 ? null : row, token));
    }

    /** The rows whose retirement failed or has not finished. */
    java.util.List<String> unretiredStakeIds() {
        return java.util.stream.Stream.concat(queuedRetirements.stream(), failedRetirements.stream())
                .map(StakeJournal::stakeId).distinct().sorted().toList();
    }

    /** Why the latest failed retirement failed. */
    Throwable retirementFailure() {
        return retirementFailure;
    }

    Set<String> failedRetirements() {
        return Set.copyOf(failedRetirements);
    }

    /** The failed retirements that may succeed when tried again. */
    Set<String> retryableRetirements() {
        var ids = new HashSet<>(failedRetirements);
        ids.removeAll(lostStakes);
        return ids;
    }

    /** Whether the items of this row were handed on and only the row is left, which nobody else has changed. */
    boolean retiring(String stakeId) {
        return java.util.stream.Stream.concat(queuedRetirements.stream(), failedRetirements.stream())
                .anyMatch(id -> stakeId(id).equals(stakeId) && !lostStakes.contains(id));
    }

    CompletableFuture<Void> retireAll(Set<String> ids, String claim) {
        var keys = new HashSet<>(ids);
        keys.retainAll(edited);
        if (keys.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }
        queuedRetirements.addAll(keys);
        failedRetirements.removeAll(keys);
        // Commit the reconciliation evidence separately. A rollback of the delete must
        // never turn a delivered stack back into an automatic return.
        enqueue(token -> keys.forEach(id -> hold(id, token, claim, null)));
        tail = tail.thenRunAsync(() -> transaction(() -> keys.forEach(id -> store.delById(stakeId(id)))),
                Thread::startVirtualThread).whenComplete((ignored, failure) -> {
            if (failure == null) {
                edited.removeAll(keys);
            } else {
                retirementFailure = failure;
                failedRetirements.addAll(keys);
            }
            queuedRetirements.removeAll(keys);
        });
        return tail;
    }

    /** Who receives a stake once the payment has gone through, and the {@link TradeTerms} as stored text. */
    record Buyer(UUID id, String terms) {}

    CompletableFuture<Void> prepareSettlement(Map<String, Buyer> buyers, String claim) {
        return enqueue(token -> buyers.forEach((id, buyer) -> hold(id, token, claim, buyer)));
    }

    private void hold(String id, String token, String claim, Buyer buyer) {
        var row = store.getById(stakeId(id));
        if (buyer == null && (row == null || TradeService.isClaimMarker(row.getDeliveryToken()))) {
            return;
        }
        if (row == null || !token.equals(row.getDeliveryToken())) {
            if (buyer == null) {
                lostStakes.add(id);
            }
            throw new IllegalStateException("Missing active stake " + stakeId(id));
        }
        row.setAfterDelivery(row.getItems());
        if (buyer != null) {
            row.setOwnerUuid(buyer.id().toString());
            row.setAfterDelivery(row.getItems() + buyer.terms());
        }
        row.setItems("");
        row.setDeliveryToken(claim);
        if (!store.updateIf(row, WhereCondition.builder().column("delivery_token").value(token).build())) {
            throw new IllegalStateException("Cannot hold stake " + stakeId(id));
        }
    }

    private CompletableFuture<Void> enqueue(Consumer<String> change) {
        // Even after a failed edit, cancellation must be able to retire an earlier snapshot.
        tail = tail.handleAsync((ignored, previousFailure) -> {
            String token = marker.join();
            transaction(() -> change.accept(token));
            return null;
        }, Thread::startVirtualThread);
        return tail;
    }

    private void transaction(Runnable change) {
        for (int attempt = 0; ; attempt++) {
            try {
                store.transaction(() -> {
                    change.run();
                    return null;
                });
                return;
            } catch (Exception failure) {
                // A simultaneous log write can briefly lock SQLite. Retry the entire
                // idempotent transaction on this worker, never on the server thread.
                if (attempt >= 5 || !busy(failure)) {
                    throw new CompletionException(failure);
                }
                java.util.concurrent.locks.LockSupport.parkNanos(10_000_000L << attempt);
            }
        }
    }

    /** Whether SQLite refused a write because of another writer, so nothing was committed and a retry can succeed. */
    static boolean busy(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            // Also SQLITE_BUSY_SNAPSHOT: in WAL mode a transaction that read before another writer
            // committed cannot write any more and has to start again.
            if (cause instanceof java.sql.SQLException && String.valueOf(cause.getMessage()).contains("[SQLITE_BUSY")) {
                return true;
            }
        }
        return false;
    }

    private void write(String id, PendingStakeReturn next, String token) {
        if (next == null) {
            store.delById(stakeId(id));
            return;
        }
        next.setDeliveryToken(token);
        var current = store.getById(next.getId());
        if (current == null) {
            // A queued edit can run after the ordinary pending return committed.
            if (store.getById(id) == null) {
                store.insert(next);
            }
        } else if (!token.equals(current.getDeliveryToken()) || store.updateCounted(next) != 1) {
            throw new IllegalStateException("Cannot update stake " + stakeId(id));
        }
    }
}
