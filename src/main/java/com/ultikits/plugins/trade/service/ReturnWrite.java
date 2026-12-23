package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.entity.PendingStakeReturn;
import com.ultikits.ultitools.entities.WhereCondition;
import com.ultikits.ultitools.interfaces.DataOperator;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;

/**
 * One try at storing the return of an owner who is offline. It may run on any thread: it touches the database only,
 * never the items, a player or the transfer it belongs to. The server thread reads the result once the try has ended.
 */
final class ReturnWrite implements Runnable {

    enum Outcome {
        STORED, NOT_WRITTEN, UNRESOLVED,
        /** The try has not ended. */
        WRITING
    }

    private enum Gate { OPEN, COMMITTING, ABANDONED }

    private final DataOperator<PendingStakeReturn> store;
    private final PendingStakeReturn row;
    /** The escrow row this return replaces, or {@code null}. */
    private final String stakeId;
    private final boolean retry;
    private final boolean online;
    /** Whether a missing row proves that nothing was written. */
    private final boolean local;
    private final BiConsumer<String, Throwable> warn;
    private final AtomicReference<Gate> gate = new AtomicReference<>(Gate.OPEN);

    private volatile boolean mayHavePersisted;
    private volatile boolean skipped;
    private volatile boolean ended;
    // A try that could not be started, or that broke off, has not changed what is known.
    private volatile Outcome outcome = Outcome.UNRESOLVED;

    /**
     * @param retry            whether an earlier try has no known result
     * @param mayHavePersisted whether an earlier try may have written the row
     * @param online           whether the recipient can receive the items directly, so that a retry need not write
     */
    ReturnWrite(DataOperator<PendingStakeReturn> store, PendingStakeReturn row, String stakeId, boolean retry,
            boolean mayHavePersisted, boolean online, boolean local, BiConsumer<String, Throwable> warn) {
        this.store = store;
        this.row = row;
        this.stakeId = stakeId;
        this.retry = retry;
        this.mayHavePersisted = mayHavePersisted;
        this.online = online;
        this.local = local;
        this.warn = warn;
    }

    /**
     * Ends a try that broke off, or that never started because the executor refused it. The return then stays with the
     * module and is tried again; a refused try has written nothing, so the next one may write.
     */
    void end(Throwable brokenOff) {
        if (brokenOff != null) {
            warn("Pending return write broke off: ", brokenOff);
        }
        ended = true;
    }

    Outcome outcome() {
        return ended ? outcome : Outcome.WRITING;
    }

    /** Whether nothing was written only because the recipient was online. */
    boolean skipped() {
        return skipped;
    }

    boolean mayHavePersisted() {
        return mayHavePersisted;
    }

    /**
     * Forbids this try to commit; for a stop that cannot wait any longer. A commit that has already begun is the
     * database's to finish. In both cases exactly one row, the escrow row or the return, is left for the next start.
     */
    void abandon() {
        gate.compareAndSet(Gate.OPEN, Gate.ABANDONED);
    }

    @Override
    public void run() {
        try {
            if (gate.get() == Gate.OPEN) {
                outcome = write();
            }
        } catch (RuntimeException unreadable) {
            warn("Pending return readback failed: ", unreadable);
        } finally {
            ended = true;
        }
    }

    private Outcome write() {
        if (retry) {
            PendingStakeReturn existing = store.getById(row.getId());
            if (existing != null) {
                mayHavePersisted = true;
                return same(existing) ? Outcome.STORED : Outcome.UNRESOLVED;
            }
            if (mayHavePersisted || online) {
                skipped = !mayHavePersisted;
                return missing();
            }
        }
        try {
            store.transaction(() -> {
                // Convert escrow in the same transaction. Write first to avoid a SQLite
                // read-lock upgrade racing the background writer. A failed insert rolls back both.
                if (stakeId != null) {
                    store.del(WhereCondition.builder().column("id").value(stakeId).build());
                }
                PendingStakeReturn existing = store.getById(row.getId());
                mayHavePersisted = true;
                if (existing == null) {
                    store.insert(row);
                }
                if (!gate.compareAndSet(Gate.OPEN, Gate.COMMITTING)) {
                    throw new IllegalStateException("The module stopped before the commit");
                }
                return null;
            });
        } catch (Exception failure) {
            warn("Pending return write failed: ", failure);
            if (StakeJournal.busy(failure)) {
                mayHavePersisted = false;
                return Outcome.UNRESOLVED;
            }
        }
        if (gate.get() == Gate.ABANDONED) {
            return Outcome.UNRESOLVED; // the storage may be closed by now
        }
        PendingStakeReturn stored = store.getById(row.getId());
        if (stored != null) {
            return same(stored) ? Outcome.STORED : Outcome.UNRESOLVED;
        }
        return missing();
    }

    private Outcome missing() {
        return local || !mayHavePersisted ? Outcome.NOT_WRITTEN : Outcome.UNRESOLVED;
    }

    private boolean same(PendingStakeReturn stored) {
        return row.getId().equals(stored.getId())
                && row.getOwnerUuid().equals(stored.getOwnerUuid())
                && row.getItems().equals(stored.getItems())
                && stored.getDeliveryToken() == null;
    }

    private void warn(String text, Throwable failure) {
        if (gate.get() != Gate.ABANDONED) {
            warn.accept(text + row.getId(), failure);
        }
    }
}
