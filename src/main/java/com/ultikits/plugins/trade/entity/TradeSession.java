package com.ultikits.plugins.trade.entity;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.LongSupplier;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Represents an active trade session between two players.
 *
 * @author wisdomme
 * @version 1.0.0
 */
public class TradeSession {
    private static final long SECOND = 1_000_000_000L;
    private static final long CONFIRMATION_LOCK = 3 * SECOND;
    
    private final UUID sessionId;
    private final UUID player1;
    private final UUID player2;
    private final String player1Name;
    private final String player2Name;
    private final long startTime;

    // The lifetime promised when this session opened. Reloads and offer changes cannot reset it.
    private final int windowTimeoutSeconds;
    private final long windowStartNanos;
    private final LongSupplier nanoTime;
    private boolean windowTimeoutWarningSent;
    
    // Items offered by each player
    private final Map<Integer, ItemStack> player1Items = new HashMap<>();
    private final Map<Integer, ItemStack> player2Items = new HashMap<>();
    private final Map<UUID, Map<Integer, ItemStack>> finalOffers = new HashMap<>();
    private final Map<UUID, StakeSource> stakes = new HashMap<>();
    private final Map<UUID, List<ItemStack>> observedStakes = new HashMap<>();
    
    // Money offered by each player
    private double player1Money = 0;
    private double player2Money = 0;
    
    // Experience offered by each player
    private int player1Exp = 0;
    private int player2Exp = 0;
    
    // Confirmation status
    private boolean player1Confirmed = false;
    private boolean player2Confirmed = false;
    
    // Trade state
    private TradeState state = TradeState.TRADING;

    // SlotContainer edits are provisional until every preceding storage transaction has succeeded.
    private CompletableFuture<Void> stakeSave = CompletableFuture.completedFuture(null);

    // Bumped by every change to either player's offer, so a view built from the offer can tell
    // whether it is still what the session holds.
    private int revision = 0;
    private int termsRevision;
    private long offerChangedAt;
    
    public TradeSession(Player p1, Player p2) {
        this(p1, p2, 0);
    }

    /**
     * Creates a session with a fixed lifetime in seconds; zero (or a negative value) means unlimited.
     * The existing two-player constructor remains unlimited. The monotonic clock measures elapsed
     * time even when server ticks lag, without changing the wall-clock timestamp used by trade logs.
     */
    public TradeSession(Player p1, Player p2, int windowTimeoutSeconds) {
        this(p1, p2, windowTimeoutSeconds, System::nanoTime);
    }

    public TradeSession(Player p1, Player p2, int windowTimeoutSeconds, LongSupplier nanoTime) {
        this.sessionId = UUID.randomUUID();
        this.player1 = p1.getUniqueId();
        this.player2 = p2.getUniqueId();
        this.player1Name = p1.getName();
        this.player2Name = p2.getName();
        this.startTime = System.currentTimeMillis();
        this.windowTimeoutSeconds = Math.max(0, windowTimeoutSeconds);
        this.nanoTime = nanoTime;
        this.windowStartNanos = nanoTime.getAsLong();
    }

    public int getWindowTimeoutSeconds() {
        return windowTimeoutSeconds;
    }

    /**
     * Remaining lifetime rounded up to seconds, zero at/after the deadline, or -1 when unlimited.
     * {@code nowNanos} must come from {@link System#nanoTime()}, not an epoch timestamp.
     */
    public int getWindowSecondsRemaining(long nowNanos) {
        if (windowTimeoutSeconds == 0) {
            return -1;
        }
        long remaining = windowTimeoutSeconds * SECOND - (nowNanos - windowStartNanos);
        return secondsRoundedUp(remaining);
    }

    /** Claims the one warning for this session; called only by the synchronous timeout scanner. */
    public boolean markWindowTimeoutWarning() {
        if (windowTimeoutWarningSent) {
            return false;
        }
        windowTimeoutWarningSent = true;
        return true;
    }
    
    public UUID getSessionId() {
        return sessionId;
    }
    
    /** Names at trade start remain available after a disconnect. */
    public String getPlayerName(UUID player) {
        return player1.equals(player) ? player1Name : player2Name;
    }

    public UUID getPlayer1() {
        return player1;
    }
    
    public UUID getPlayer2() {
        return player2;
    }
    
    public long getStartTime() {
        return startTime;
    }
    
    public UUID getOtherPlayer(UUID player) {
        return player.equals(player1) ? player2 : player1;
    }
    
    public boolean isParticipant(UUID player) {
        return player.equals(player1) || player.equals(player2);
    }
    
    // Items management
    public void setItem(UUID player, int slot, ItemStack item) {
        if (stakes.containsKey(player)) {
            throw new IllegalStateException("Only the bound container may edit a stake");
        }
        Map<Integer, ItemStack> owned = ownedItems(player);
        if (Objects.equals(owned.get(slot), item)) {
            return;
        }
        if (item == null) {
            owned.remove(slot);
        } else {
            owned.put(slot, item);
        }
        offerChanged();
    }
    
    public Map<Integer, ItemStack> getPlayerItems(UUID player) {
        Map<Integer, ItemStack> finalOffer = finalOffers.get(player);
        return finalOffer == null ? currentOffer(player) : finalOffer;
    }
    
    public Map<Integer, ItemStack> getOtherPlayerItems(UUID player) {
        return getPlayerItems(getOtherPlayer(player));
    }

    public List<ItemStack> takeStake(UUID player) {
        Map<Integer, ItemStack> owned = currentOffer(player);
        Map<Integer, ItemStack> audit = new LinkedHashMap<>();
        owned.forEach((slot, item) -> audit.put(slot, item.clone()));
        finalOffers.putIfAbsent(player, Collections.unmodifiableMap(audit));
        StakeSource source = stakes.get(player);
        List<ItemStack> stake;
        if (source == null) {
            stake = new ArrayList<>(owned.values());
            owned.clear();
        } else {
            stake = new ArrayList<>(source.drain());
        }
        return stake;
    }

    public List<ItemStack> snapshotStake(UUID player) {
        List<ItemStack> snapshot = new ArrayList<>();
        new LinkedHashMap<>(currentOffer(player)).values().forEach(item -> snapshot.add(item.clone()));
        return snapshot;
    }

    public List<ItemStack> snapshotAuditItems(UUID player) {
        StakeSource source = stakes.get(player);
        Collection<ItemStack> items = !finalOffers.containsKey(player) && source != null && source.isEnded()
                ? observedStakes.get(player) : getPlayerItems(player).values();
        return items.stream().filter(item -> item != null && !item.getType().isAir()).map(ItemStack::clone).toList();
    }

    public void bindStake(UUID player, StakeSource source) {
        if (!isParticipant(player) || stakes.containsKey(player) || !ownedItems(player).isEmpty()) {
            throw new IllegalStateException("Cannot replace a stake source");
        }
        observedStakes.put(player, source.contents());
        stakes.put(player, source);
    }

    public void freezeStakes() {
        stakes.values().forEach(StakeSource::freeze);
    }

    public boolean hasBoundStake(UUID player) {
        return stakes.containsKey(player);
    }

    public boolean observeStakes() {
        boolean changed = false;
        for (Map.Entry<UUID, StakeSource> stake : stakes.entrySet()) {
            List<ItemStack> next = stake.getValue().contents();
            changed |= !next.equals(observedStakes.put(stake.getKey(), next));
        }
        if (changed) {
            offerChanged();
        }
        return changed;
    }

    private Map<Integer, ItemStack> currentOffer(UUID player) {
        StakeSource source = stakes.get(player);
        if (source == null) {
            return ownedItems(player);
        }
        List<ItemStack> slots = source.contents();
        Map<Integer, ItemStack> offer = new LinkedHashMap<>();
        for (int index = 0; index < slots.size(); index++) {
            ItemStack item = slots.get(index);
            if (item != null && !item.getType().isAir()) {
                offer.put(index, item);
            }
        }
        return Collections.unmodifiableMap(offer);
    }

    public interface StakeSource {
        List<ItemStack> contents();

        boolean isEnded();

        void freeze();

        List<ItemStack> drain();
    }

    private Map<Integer, ItemStack> ownedItems(UUID player) {
        return player.equals(player1) ? player1Items : player2Items;
    }
    
    // Money management
    /**
     * Sets {@code player}'s money offer. Only a different amount is a change of offer: it voids both
     * confirmations and advances the revision. Re-entering the amount already offered changes nothing,
     * so it neither clears the other player's confirmation nor invalidates a confirmation page showing
     * that same amount.
     */
    public void setMoney(UUID player, double amount) {
        if (Double.compare(getPlayerMoney(player), amount) == 0) {
            return;
        }
        offerChanged();
        if (player.equals(player1)) {
            player1Money = amount;
        } else {
            player2Money = amount;
        }
    }
    
    public double getPlayerMoney(UUID player) {
        return player.equals(player1) ? player1Money : player2Money;
    }
    
    public double getOtherPlayerMoney(UUID player) {
        return player.equals(player1) ? player2Money : player1Money;
    }
    
    // Experience management
    /** Sets {@code player}'s experience offer; as {@link #setMoney}, re-entering the same amount changes nothing. */
    public void setExp(UUID player, int amount) {
        if (getPlayerExp(player) == amount) {
            return;
        }
        offerChanged();
        if (player.equals(player1)) {
            player1Exp = amount;
        } else {
            player2Exp = amount;
        }
    }
    
    public int getPlayerExp(UUID player) {
        return player.equals(player1) ? player1Exp : player2Exp;
    }
    
    public int getOtherPlayerExp(UUID player) {
        return player.equals(player1) ? player2Exp : player1Exp;
    }
    
    // Confirmation
    /**
     * Records {@code player}'s confirmation, unless it is a confirmation taken while the offer's
     * three-second lock is still running: the other player may not have seen this offer yet, so such
     * a click confirms nothing (approved design m4trade-design.md section 6). Clearing a confirmation
     * is always allowed.
     *
     * @return whether {@code confirmed} was recorded
     */
    public boolean setConfirmed(UUID player, boolean confirmed) {
        if (confirmed && confirmationSecondsRemaining() > 0) {
            return false;
        }
        if (player.equals(player1)) {
            player1Confirmed = confirmed;
        } else {
            player2Confirmed = confirmed;
        }
        return true;
    }
    
    public boolean isConfirmed(UUID player) {
        return player.equals(player1) ? player1Confirmed : player2Confirmed;
    }
    
    public boolean isBothConfirmed() {
        return player1Confirmed && player2Confirmed;
    }
    
    /**
     * How many times either player's offer has changed. The large-trade confirmation page records it
     * when it is built and refuses to confirm an offer that changed while it was open.
     *
     * @return the offer's revision
     */
    public int getRevision() {
        return revision;
    }

    public void offerChanged() {
        revision++;
        offerChangedAt = nanoTime.getAsLong();
        resetConfirmation();
    }

    public void termsChanged() {
        termsRevision++;
        resetConfirmation();
    }

    public OfferConfirmation offerConfirmation() {
        return new OfferConfirmation(sessionId, revision, termsRevision, confirmationSecondsRemaining());
    }

    public boolean matchesOffer(OfferConfirmation control) {
        return sessionId.equals(control.sessionId) && revision == control.offer && termsRevision == control.terms;
    }

    public boolean acceptsConfirmation(OfferConfirmation control) {
        return state == TradeState.TRADING && control.secondsRemaining == 0 && matchesOffer(control) && confirmationSecondsRemaining() == 0;
    }

    public void trackStakeSave(CompletableFuture<Void> write) {
        stakeSave = CompletableFuture.allOf(stakeSave, write);
    }

    public boolean stakesSaved() {
        return stakeSave.isDone() && !stakeSave.isCompletedExceptionally();
    }

    public Throwable stakeSaveFailure() {
        return stakeSave.exceptionNow();
    }

    public boolean stakeSaveFailed() {
        return stakeSave.isCompletedExceptionally();
    }

    public int confirmationSecondsRemaining() {
        int seconds = revision == 0 ? 0 : secondsRoundedUp(CONFIRMATION_LOCK - (nanoTime.getAsLong() - offerChangedAt));
        return stakesSaved() ? seconds : Math.max(1, seconds);
    }

    private static int secondsRoundedUp(long remaining) {
        return remaining <= 0 ? 0 : (int) ((remaining + SECOND - 1) / SECOND);
    }

    public static final class OfferConfirmation {
        private final UUID sessionId;
        private final int offer;
        private final int terms;
        private final int secondsRemaining;

        private OfferConfirmation(UUID sessionId, int offer, int terms, int secondsRemaining) {
            this.sessionId = sessionId;
            this.offer = offer;
            this.terms = terms;
            this.secondsRemaining = secondsRemaining;
        }

        public int secondsRemaining() {
            return secondsRemaining;
        }
    }

    public void resetConfirmation() {
        player1Confirmed = false;
        player2Confirmed = false;
    }
    
    // State management
    public TradeState getState() {
        return state;
    }
    
    public void setState(TradeState state) {
        this.state = state;
    }
    
    public enum TradeState {
        TRADING,
        CONFIRMED,
        SETTLING,
        CANCELLING,
        COMPLETED,
        CANCELLED
    }
}
