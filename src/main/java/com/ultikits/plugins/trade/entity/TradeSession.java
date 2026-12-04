package com.ultikits.plugins.trade.entity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Represents an active trade session between two players.
 *
 * @author wisdomme
 * @version 1.0.0
 */
public class TradeSession {
    
    private final UUID sessionId;
    private final UUID player1;
    private final UUID player2;
    private final long startTime;

    // The lifetime promised when this session opened. Reloads and offer changes cannot reset it.
    private final int windowTimeoutSeconds;
    private final long windowStartNanos;
    private boolean windowTimeoutWarningSent;
    
    // Items offered by each player
    private final Map<Integer, ItemStack> player1Items = new HashMap<>();
    private final Map<Integer, ItemStack> player2Items = new HashMap<>();
    private final Map<UUID, Map<Integer, ItemStack>> finalOffers = new HashMap<>();
    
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

    // Bumped by every change to either player's offer, so a view built from the offer can tell
    // whether it is still what the session holds.
    private int revision = 0;
    
    public TradeSession(Player p1, Player p2) {
        this(p1, p2, 0);
    }

    /**
     * Creates a session with a fixed lifetime in seconds; zero (or a negative value) means unlimited.
     * The existing two-player constructor remains unlimited. The monotonic clock measures elapsed
     * time even when server ticks lag, without changing the wall-clock timestamp used by trade logs.
     */
    public TradeSession(Player p1, Player p2, int windowTimeoutSeconds) {
        this.sessionId = UUID.randomUUID();
        this.player1 = p1.getUniqueId();
        this.player2 = p2.getUniqueId();
        this.startTime = System.currentTimeMillis();
        this.windowTimeoutSeconds = Math.max(0, windowTimeoutSeconds);
        this.windowStartNanos = System.nanoTime();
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
        long remaining = windowTimeoutSeconds * 1_000_000_000L - (nowNanos - windowStartNanos);
        return remaining <= 0 ? 0 : (int) ((remaining + 999_999_999L) / 1_000_000_000L);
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
        resetConfirmation();
        revision++;
        if (player.equals(player1)) {
            if (item == null) {
                player1Items.remove(slot);
            } else {
                player1Items.put(slot, item);
            }
        } else {
            if (item == null) {
                player2Items.remove(slot);
            } else {
                player2Items.put(slot, item);
            }
        }
    }
    
    public Map<Integer, ItemStack> getPlayerItems(UUID player) {
        Map<Integer, ItemStack> finalOffer = finalOffers.get(player);
        return finalOffer == null ? ownedItems(player) : finalOffer;
    }
    
    public Map<Integer, ItemStack> getOtherPlayerItems(UUID player) {
        return getPlayerItems(getOtherPlayer(player));
    }

    public List<ItemStack> takeStake(UUID player) {
        Map<Integer, ItemStack> owned = ownedItems(player);
        Map<Integer, ItemStack> audit = new LinkedHashMap<>();
        owned.forEach((slot, item) -> audit.put(slot, item.clone()));
        List<ItemStack> stake = new ArrayList<>(owned.values());
        finalOffers.putIfAbsent(player, Collections.unmodifiableMap(audit));
        owned.clear();
        return stake;
    }

    public List<ItemStack> snapshotStake(UUID player) {
        List<ItemStack> snapshot = new ArrayList<>();
        new LinkedHashMap<>(ownedItems(player)).values().forEach(item -> snapshot.add(item.clone()));
        return snapshot;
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
        resetConfirmation();
        revision++;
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
        resetConfirmation();
        revision++;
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
    public void setConfirmed(UUID player, boolean confirmed) {
        if (player.equals(player1)) {
            player1Confirmed = confirmed;
        } else {
            player2Confirmed = confirmed;
        }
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
