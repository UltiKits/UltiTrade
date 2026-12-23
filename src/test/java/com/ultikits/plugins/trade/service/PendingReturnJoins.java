package com.ultikits.plugins.trade.service;

import org.bukkit.entity.Player;

import java.util.concurrent.TimeUnit;

/** Test support: a join, and the server tick that hands over what the join found. */
final class PendingReturnJoins {

    private PendingReturnJoins() {
    }

    /**
     * {@code player} joins, their saved stakes are read, and the next tick hands them over on this thread.
     * {@code player} is what the server resolves for that tick, so a test can pass a player with save hooks.
     */
    static void join(TradeService service, Player player) {
        service.deliverPendingReturns(player);
        finish(service, player);
    }

    /** What follows a join that the test caused itself, for example through the listener. */
    static void finish(TradeService service, Player player) {
        awaitReads(service);
        service.handOverReadReturns(id -> id.equals(player.getUniqueId()) ? player : null);
    }

    static void awaitReads(TradeService service) {
        for (var read : service.returnReads()) {
            try {
                read.get(10, TimeUnit.SECONDS);
            } catch (Exception failure) {
                throw new AssertionError("The saved stakes were not read", failure);
            }
        }
    }
}
