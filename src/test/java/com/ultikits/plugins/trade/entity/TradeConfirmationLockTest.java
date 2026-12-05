package com.ultikits.plugins.trade.entity;

import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TradeConfirmationLockTest {
    private final AtomicLong now = new AtomicLong(-10);
    private TradeSession session;

    @BeforeEach
    void setUp() {
        Player first = mock(Player.class);
        Player second = mock(Player.class);
        when(first.getUniqueId()).thenReturn(UUID.randomUUID());
        when(second.getUniqueId()).thenReturn(UUID.randomUUID());
        session = new TradeSession(first, second, 0, now::get);
    }

    @Test
    void controlRenderedWhileLockedNeverBecomesAConfirmation() {
        TradeSession.OfferConfirmation oldControl = session.offerConfirmation();
        session.setConfirmed(session.getPlayer1(), true);
        session.setConfirmed(session.getPlayer2(), true);
        session.setMoney(session.getPlayer1(), 12.5);
        assertThat(session.isConfirmed(session.getPlayer1())).isFalse();
        assertThat(session.isConfirmed(session.getPlayer2())).isFalse();

        TradeSession.OfferConfirmation lockedControl = session.offerConfirmation();
        assertThat(session.confirmationSecondsRemaining()).isEqualTo(3);
        now.addAndGet(TimeUnit.SECONDS.toNanos(3) - 1);
        assertThat(session.confirmationSecondsRemaining()).isEqualTo(1);
        assertThat(session.acceptsConfirmation(session.offerConfirmation())).isFalse();
        now.incrementAndGet();

        assertThat(session.acceptsConfirmation(oldControl)).isFalse();
        assertThat(session.acceptsConfirmation(lockedControl)).isFalse();
        assertThat(session.acceptsConfirmation(session.offerConfirmation())).isTrue();
    }

    @Test
    void confirmationClickedInsideTheLockIsRefusedAndAcceptedOnceItExpires() {
        session.setExp(session.getPlayer1(), 5);
        assertThat(session.confirmationSecondsRemaining()).isEqualTo(3);

        assertThat(session.setConfirmed(session.getPlayer1(), true)).isFalse();
        assertThat(session.isConfirmed(session.getPlayer1())).isFalse();

        now.addAndGet(TimeUnit.SECONDS.toNanos(3));
        assertThat(session.setConfirmed(session.getPlayer1(), true)).isTrue();
        assertThat(session.isConfirmed(session.getPlayer1())).isTrue();

        // Withdrawing a confirmation is never locked: the player may change their mind immediately.
        now.set(0);
        assertThat(session.confirmationSecondsRemaining()).isEqualTo(3);
        assertThat(session.setConfirmed(session.getPlayer1(), false)).isTrue();
        assertThat(session.isConfirmed(session.getPlayer1())).isFalse();
    }

    @Test
    void sameAmountDoesNotExtendLockOrInvalidateAnUnchangedOffer() {
        session.setExp(session.getPlayer2(), 7);
        now.addAndGet(TimeUnit.SECONDS.toNanos(2));
        session.setExp(session.getPlayer2(), 7);
        assertThat(session.confirmationSecondsRemaining()).isEqualTo(1);
        now.addAndGet(TimeUnit.SECONDS.toNanos(1));
        TradeSession.OfferConfirmation control = session.offerConfirmation();
        session.setExp(session.getPlayer2(), 7);
        assertThat(session.acceptsConfirmation(control)).isTrue();
    }

    @Test
    void reloadInvalidatesAnOldTermsVersionWithoutCreatingAQuoteChange() {
        TradeSession.OfferConfirmation control = session.offerConfirmation();
        session.setConfirmed(session.getPlayer1(), true);
        int revision = session.getRevision();
        session.termsChanged();

        assertThat(session.isConfirmed(session.getPlayer1())).isFalse();
        assertThat(session.getRevision()).isEqualTo(revision);
        assertThat(session.confirmationSecondsRemaining()).isZero();
        assertThat(session.acceptsConfirmation(control)).isFalse();
        assertThat(session.acceptsConfirmation(session.offerConfirmation())).isTrue();
    }
}
