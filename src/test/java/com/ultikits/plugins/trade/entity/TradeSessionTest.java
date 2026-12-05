package com.ultikits.plugins.trade.entity;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.*;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@DisplayName("TradeSession Tests")
class TradeSessionTest {

    private Player player1;
    private Player player2;
    private UUID uuid1;
    private UUID uuid2;
    private TradeSession session;

    /** Monotonic clock of the session under test, so a test can wait out the confirmation lock. */
    private final AtomicLong clock = new AtomicLong();

    @BeforeEach
    void setUp() {
        uuid1 = UUID.randomUUID();
        uuid2 = UUID.randomUUID();
        player1 = mock(Player.class);
        player2 = mock(Player.class);
        when(player1.getUniqueId()).thenReturn(uuid1);
        when(player2.getUniqueId()).thenReturn(uuid2);

        session = new TradeSession(player1, player2, 0, clock::get);
    }

    @Nested
    @DisplayName("Constructor")
    class Constructor {

        @Test
        @DisplayName("Should generate session ID")
        void generateSessionId() {
            assertThat(session.getSessionId()).isNotNull();
        }

        @Test
        @DisplayName("Should set player1 UUID")
        void setPlayer1Uuid() {
            assertThat(session.getPlayer1()).isEqualTo(uuid1);
        }

        @Test
        @DisplayName("Should set player2 UUID")
        void setPlayer2Uuid() {
            assertThat(session.getPlayer2()).isEqualTo(uuid2);
        }

        @Test
        @DisplayName("Should set start time")
        void setStartTime() {
            long now = System.currentTimeMillis();
            assertThat(session.getStartTime()).isCloseTo(now, within(100L));
        }

        @Test
        @DisplayName("Should initialize state as TRADING")
        void initialState() {
            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.TRADING);
        }

        @Test
        @DisplayName("Should initialize confirmation as false")
        void initialConfirmation() {
            assertThat(session.isConfirmed(uuid1)).isFalse();
            assertThat(session.isConfirmed(uuid2)).isFalse();
            assertThat(session.isBothConfirmed()).isFalse();
        }

        @Test
        @DisplayName("Should initialize money as zero")
        void initialMoney() {
            assertThat(session.getPlayerMoney(uuid1)).isZero();
            assertThat(session.getPlayerMoney(uuid2)).isZero();
        }

        @Test
        @DisplayName("Should initialize exp as zero")
        void initialExp() {
            assertThat(session.getPlayerExp(uuid1)).isZero();
            assertThat(session.getPlayerExp(uuid2)).isZero();
        }

        @Test
        @DisplayName("Should initialize items as empty")
        void initialItems() {
            assertThat(session.getPlayerItems(uuid1)).isEmpty();
            assertThat(session.getPlayerItems(uuid2)).isEmpty();
        }
    }

    @Nested
    @DisplayName("Player Identification")
    class PlayerIdentification {

        @Test
        @DisplayName("getOtherPlayer should return correct UUID")
        void getOtherPlayer() {
            assertThat(session.getOtherPlayer(uuid1)).isEqualTo(uuid2);
            assertThat(session.getOtherPlayer(uuid2)).isEqualTo(uuid1);
        }

        @Test
        @DisplayName("isParticipant should return true for both players")
        void isParticipant() {
            assertThat(session.isParticipant(uuid1)).isTrue();
            assertThat(session.isParticipant(uuid2)).isTrue();
        }

        @Test
        @DisplayName("isParticipant should return false for non-participant")
        void isNotParticipant() {
            UUID other = UUID.randomUUID();
            assertThat(session.isParticipant(other)).isFalse();
        }
    }

    @Nested
    @DisplayName("Item Management")
    class ItemManagement {

        // TradeSession is a plain POJO (Map<Integer, ItemStack> storage) — it never touches a
        // Bukkit registry. The registry access these tests used to hit came only from this test's
        // own fixture construction (new ItemStack(Material.X) is registry-backed as of Paper
        // 1.21), not from any production code path — confirmed by isolating this class (`mvn -B
        // test -Dtest=TradeSessionTest`) both before and after this fix: the production class
        // under test never references Material/Registry/ItemStack construction anywhere.
        // Fixture-only, per CONTEXT.md's own precedent (UltiBot's DamageSource.builder(...) ->
        // mock(DamageSource.class)): replaced with mock(ItemStack.class), which needs no live
        // server, since every assertion below only needs a distinguishable opaque value stored
        // in and retrieved from a Map.

        @Test
        @DisplayName("setItem should add item for player1")
        void setItemPlayer1() {
            ItemStack item = mock(ItemStack.class);
            session.setItem(uuid1, 0, item);

            Map<Integer, ItemStack> items = session.getPlayerItems(uuid1);
            assertThat(items).containsKey(0);
            assertThat(items.get(0)).isEqualTo(item);
        }

        @Test
        @DisplayName("setItem should add item for player2")
        void setItemPlayer2() {
            ItemStack item = mock(ItemStack.class);
            session.setItem(uuid2, 1, item);

            Map<Integer, ItemStack> items = session.getPlayerItems(uuid2);
            assertThat(items).containsKey(1);
            assertThat(items.get(0)).isNull();
        }

        @Test
        @DisplayName("setItem with null should remove item")
        void removeItem() {
            ItemStack item = mock(ItemStack.class);
            session.setItem(uuid1, 0, item);
            session.setItem(uuid1, 0, null);

            assertThat(session.getPlayerItems(uuid1)).doesNotContainKey(0);
        }

        @Test
        @DisplayName("setItem with null should remove player2's item")
        void removeItemPlayer2() {
            ItemStack item = mock(ItemStack.class);
            session.setItem(uuid2, 1, item);
            session.setItem(uuid2, 1, null);

            assertThat(session.getPlayerItems(uuid2)).doesNotContainKey(1);
        }

        @Test
        @DisplayName("setItem should reset confirmation")
        void resetConfirmationOnSetItem() {
            session.setConfirmed(uuid1, true);
            session.setConfirmed(uuid2, true);

            session.setItem(uuid1, 0, mock(ItemStack.class));

            assertThat(session.isConfirmed(uuid1)).isFalse();
            assertThat(session.isConfirmed(uuid2)).isFalse();
        }

        @Test
        @DisplayName("getOtherPlayerItems should return correct items")
        void getOtherPlayerItems() {
            ItemStack item = mock(ItemStack.class);
            session.setItem(uuid1, 0, item);

            Map<Integer, ItemStack> otherItems = session.getOtherPlayerItems(uuid2);
            assertThat(otherItems).containsKey(0);
            assertThat(otherItems.get(0)).isEqualTo(item);
        }

        @Test
        @DisplayName("Should handle multiple items per player")
        void multipleItems() {
            session.setItem(uuid1, 0, mock(ItemStack.class));
            session.setItem(uuid1, 1, mock(ItemStack.class));
            session.setItem(uuid2, 0, mock(ItemStack.class));

            assertThat(session.getPlayerItems(uuid1)).hasSize(2);
            assertThat(session.getPlayerItems(uuid2)).hasSize(1);
        }
    }

    @Nested
    @DisplayName("Money Management")
    class MoneyManagement {

        @Test
        @DisplayName("setMoney should set money for player1")
        void setMoneyPlayer1() {
            session.setMoney(uuid1, 100.0);
            assertThat(session.getPlayerMoney(uuid1)).isEqualTo(100.0);
        }

        @Test
        @DisplayName("setMoney should set money for player2")
        void setMoneyPlayer2() {
            session.setMoney(uuid2, 250.5);
            assertThat(session.getPlayerMoney(uuid2)).isEqualTo(250.5);
        }

        @Test
        @DisplayName("setMoney should reset confirmation")
        void resetConfirmationOnSetMoney() {
            session.setConfirmed(uuid1, true);
            session.setConfirmed(uuid2, true);

            session.setMoney(uuid1, 100.0);

            assertThat(session.isConfirmed(uuid1)).isFalse();
            assertThat(session.isConfirmed(uuid2)).isFalse();
        }

        @Test
        @DisplayName("re-entering the same amount keeps both confirmations and the offer's revision")
        void sameMoneyChangesNothing() {
            session.setMoney(uuid1, 100.0);
            clock.addAndGet(TimeUnit.SECONDS.toNanos(3)); // the lock after an offer change has run out
            assertThat(session.setConfirmed(uuid1, true)).isTrue();
            assertThat(session.setConfirmed(uuid2, true)).isTrue();
            int revision = session.getRevision();

            session.setMoney(uuid1, 100.0);

            assertThat(session.isConfirmed(uuid1)).isTrue();
            assertThat(session.isConfirmed(uuid2)).isTrue();
            assertThat(session.getRevision()).isEqualTo(revision);
        }

        @Test
        @DisplayName("re-entering the same experience keeps both confirmations and the offer's revision")
        void sameExpChangesNothing() {
            session.setExp(uuid2, 30);
            clock.addAndGet(TimeUnit.SECONDS.toNanos(3)); // the lock after an offer change has run out
            assertThat(session.setConfirmed(uuid1, true)).isTrue();
            assertThat(session.setConfirmed(uuid2, true)).isTrue();
            int revision = session.getRevision();

            session.setExp(uuid2, 30);

            assertThat(session.isConfirmed(uuid1)).isTrue();
            assertThat(session.isConfirmed(uuid2)).isTrue();
            assertThat(session.getRevision()).isEqualTo(revision);
        }

        @Test
        @DisplayName("getOtherPlayerMoney should return correct money")
        void getOtherPlayerMoney() {
            session.setMoney(uuid1, 100.0);
            assertThat(session.getOtherPlayerMoney(uuid2)).isEqualTo(100.0);
        }

        @Test
        @DisplayName("Should handle decimal values")
        void decimalValues() {
            session.setMoney(uuid1, 123.45);
            assertThat(session.getPlayerMoney(uuid1)).isEqualTo(123.45);
        }
    }

    @Nested
    @DisplayName("Experience Management")
    class ExperienceManagement {

        @Test
        @DisplayName("setExp should set exp for player1")
        void setExpPlayer1() {
            session.setExp(uuid1, 100);
            assertThat(session.getPlayerExp(uuid1)).isEqualTo(100);
        }

        @Test
        @DisplayName("setExp should set exp for player2")
        void setExpPlayer2() {
            session.setExp(uuid2, 250);
            assertThat(session.getPlayerExp(uuid2)).isEqualTo(250);
        }

        @Test
        @DisplayName("setExp should reset confirmation")
        void resetConfirmationOnSetExp() {
            session.setConfirmed(uuid1, true);
            session.setConfirmed(uuid2, true);

            session.setExp(uuid1, 100);

            assertThat(session.isConfirmed(uuid1)).isFalse();
            assertThat(session.isConfirmed(uuid2)).isFalse();
        }

        @Test
        @DisplayName("getOtherPlayerExp should return correct exp")
        void getOtherPlayerExp() {
            session.setExp(uuid1, 100);
            assertThat(session.getOtherPlayerExp(uuid2)).isEqualTo(100);
        }
    }

    @Nested
    @DisplayName("Confirmation")
    class Confirmation {

        @Test
        @DisplayName("setConfirmed should set confirmation for player1")
        void setConfirmedPlayer1() {
            session.setConfirmed(uuid1, true);
            assertThat(session.isConfirmed(uuid1)).isTrue();
        }

        @Test
        @DisplayName("setConfirmed should set confirmation for player2")
        void setConfirmedPlayer2() {
            session.setConfirmed(uuid2, true);
            assertThat(session.isConfirmed(uuid2)).isTrue();
        }

        @Test
        @DisplayName("isBothConfirmed should return true when both confirmed")
        void bothConfirmedTrue() {
            session.setConfirmed(uuid1, true);
            session.setConfirmed(uuid2, true);
            assertThat(session.isBothConfirmed()).isTrue();
        }

        @Test
        @DisplayName("isBothConfirmed should return false when only one confirmed")
        void bothConfirmedFalseOne() {
            session.setConfirmed(uuid1, true);
            assertThat(session.isBothConfirmed()).isFalse();
        }

        @Test
        @DisplayName("isBothConfirmed should return false when none confirmed")
        void bothConfirmedFalseNone() {
            assertThat(session.isBothConfirmed()).isFalse();
        }

        @Test
        @DisplayName("resetConfirmation should reset both confirmations")
        void resetConfirmation() {
            session.setConfirmed(uuid1, true);
            session.setConfirmed(uuid2, true);

            session.resetConfirmation();

            assertThat(session.isConfirmed(uuid1)).isFalse();
            assertThat(session.isConfirmed(uuid2)).isFalse();
            assertThat(session.isBothConfirmed()).isFalse();
        }

        @Test
        @DisplayName("Should unconfirm player")
        void unconfirm() {
            session.setConfirmed(uuid1, true);
            session.setConfirmed(uuid1, false);
            assertThat(session.isConfirmed(uuid1)).isFalse();
        }
    }

    @Nested
    @DisplayName("State Management")
    class StateManagement {

        @Test
        @DisplayName("setState should set state")
        void setState() {
            session.setState(TradeSession.TradeState.COMPLETED);
            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
        }

        @Test
        @DisplayName("Should support all states")
        void allStates() {
            for (TradeSession.TradeState state : TradeSession.TradeState.values()) {
                session.setState(state);
                assertThat(session.getState()).isEqualTo(state);
            }
        }

        @Test
        @DisplayName("TradeState enum should have all expected values")
        void tradeStateValues() {
            assertThat(TradeSession.TradeState.values())
                    .containsExactly(
                            TradeSession.TradeState.TRADING,
                            TradeSession.TradeState.CONFIRMED,
                            TradeSession.TradeState.SETTLING,
                            TradeSession.TradeState.CANCELLING,
                            TradeSession.TradeState.COMPLETED,
                            TradeSession.TradeState.CANCELLED
                    );
        }
    }
}
