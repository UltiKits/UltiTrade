package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.entity.TradeSession;
import org.bukkit.entity.Player;

import java.util.concurrent.CompletableFuture;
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
        // One tick may repeat a look-up that began before the return was saved, one asks whether the database takes writes.
        for (int tick = 0; tick < 3; tick++) {
            awaitReads(service);
            service.handOverReadReturns(id -> id.equals(player.getUniqueId()) ? player : null);
            awaitWriteCheck(service);
        }
    }

    private static void awaitWriteCheck(TradeService service) {
        try {
            CompletableFuture<?> check = UltiTradeTestHelper.getField(service, "writeCheck");
            if (check != null) {
                check.handle((done, failed) -> done).get(10, TimeUnit.SECONDS);
            }
        } catch (Exception failure) {
            throw new AssertionError("The check did not end", failure);
        }
    }

    /**
     * Waits until {@code trade} counts its offers as saved; until then it cannot be settled. The end of the journal's
     * write is not enough: the trade learns of it a moment later, on the writing thread.
     */
    static void awaitStakes(TradeSession trade) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!trade.stakesSaved()) {
            if (trade.stakeSaveFailed() || System.nanoTime() - deadline > 0) {
                throw new AssertionError("The offers were not saved");
            }
            Thread.onSpinWait();
        }
    }

    /** Waits until every return write and write check queued so far has ended. */
    static void awaitWrites(TradeService service) {
        try {
            CompletableFuture<?> writes = UltiTradeTestHelper.getField(service, "returnWrites");
            writes.handle((done, failed) -> done).get(10, TimeUnit.SECONDS);
        } catch (Exception failure) {
            throw new AssertionError("The queued writes did not end", failure);
        }
    }

    /** Whether a database call is the check, which a test that lets a certain call fail does not mean. */
    static boolean isWriteCheck(Object[] arguments) {
        return arguments != null && arguments.length > 0 && TradeService.WRITE_CHECK_ID.equals(arguments[0]);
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
