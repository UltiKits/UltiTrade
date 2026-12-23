package com.ultikits.plugins.trade.service;

import com.ultikits.ultitools.text.Text;

import com.ultikits.plugins.trade.UltiTrade;
import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.trade.entity.PendingStakeReturn;
import com.ultikits.plugins.trade.entity.TradeSession;
import com.ultikits.plugins.trade.i18n.CatalogueText;
import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * A trade's money is settled before anything else moves
 * (<a href="https://github.com/UltiKits/UltiTrade/issues/58">UltiTrade#58</a>).
 *
 * <h2>The defect</h2>
 * {@code completeTrade} checked each payer's balance, then withdrew and deposited without reading the
 * withdrawal's {@code EconomyResponse}: a withdrawal refused after the check (the balance changed, for
 * example on another server sharing the economy's database) still paid the other player, and the items
 * still moved.
 *
 * <h2>The decision this implements (maintainer, 2026-10-04)</h2>
 * Withdraw both sides first. If either withdrawal is refused (or throws), refund what was already
 * withdrawn and cancel the whole trade: no items move, and both players are told the balance changed
 * and nothing was transferred. Only after both withdrawals succeed come the deposits and the item
 * exchange. A refused or throwing deposit refunds the payer; a refund that fails writes one SEVERE line
 * naming both players and the amount. No tax is taken on a cancelled trade.
 *
 * <h2>What makes a vacuous pass impossible here</h2>
 * The economy is a ledger kept by the test: every withdrawal and deposit the service makes changes the
 * balances it reports, and each call can be refused or made to throw. The assertions read those
 * balances, real inventories and the session's state.
 */
@DisplayName("A trade's money is settled before anything else moves (UltiTrade#58)")
class TradeMoneySettlementTest {

    private ServerMock server;
    private TradeService service;
    private PluginLogger logger;
    private Economy economy;
    private PlayerMock alice;
    private PlayerMock bob;

    /** The ledger: balance per player. */
    private final Map<UUID, Double> balances = new HashMap<>();
    /** Per player: refuse their next withdrawal / deposit, or throw from it. */
    private final Map<UUID, String> withdrawFault = new HashMap<>();
    private final Map<UUID, String> depositFault = new HashMap<>();
    /** Run once when a deposit is refused or throws (to arm a fault for the calls that follow it). */
    private Runnable afterDepositFault = () -> { };

    @BeforeEach
    void setUp() throws Exception {
        UltiTradeTestHelper.tearDown();
        server = MockBukkit.mock();
        server.addSimpleWorld("world");
        alice = server.addPlayer("Alice");
        bob = server.addPlayer("Bob");
        balances.put(alice.getUniqueId(), 1000.0);
        balances.put(bob.getUniqueId(), 1000.0);

        UltiTrade plugin = mock(UltiTrade.class);
        logger = mock(PluginLogger.class);
        lenient().when(plugin.getLogger()).thenReturn(logger);
        com.ultikits.plugins.trade.i18n.CatalogueText.install(plugin, "en");
        TradeConfig config = UltiTradeTestHelper.createDefaultConfig();
        lenient().when(config.isEnableSounds()).thenReturn(false);
        lenient().when(config.isEnableParticles()).thenReturn(false);
        lenient().when(config.isEnableMoneyTrade()).thenReturn(true);
        lenient().when(config.getTradeTax()).thenReturn(0.1);
        lenient().when(config.getTradeCancelledMessage()).thenReturn("&cTrade cancelled!");
        lenient().when(config.getTradeCompleteMessage()).thenReturn("&aTrade completed!");

        economy = mock(Economy.class);
        lenient().when(economy.getBalance(any(OfflinePlayer.class)))
                .thenAnswer(inv -> balances.get(((OfflinePlayer) inv.getArgument(0)).getUniqueId()));
        lenient().when(economy.currencyNamePlural()).thenReturn("coins");
        lenient().when(economy.withdrawPlayer(any(OfflinePlayer.class), anyDouble())).thenAnswer(inv -> {
            UUID id = ((OfflinePlayer) inv.getArgument(0)).getUniqueId();
            double amount = inv.getArgument(1);
            String fault = withdrawFault.remove(id);
            if ("throw".equals(fault)) {
                throw new IllegalStateException("simulated economy storage error");
            }
            if (amount == 0 || "refuse".equals(fault) || balances.get(id) < amount) {
                return new EconomyResponse(0, balances.get(id), EconomyResponse.ResponseType.FAILURE, "insufficient funds");
            }
            balances.put(id, balances.get(id) - amount);
            return new EconomyResponse(amount, balances.get(id), EconomyResponse.ResponseType.SUCCESS, "");
        });
        lenient().when(economy.depositPlayer(any(OfflinePlayer.class), anyDouble())).thenAnswer(inv -> {
            UUID id = ((OfflinePlayer) inv.getArgument(0)).getUniqueId();
            double amount = inv.getArgument(1);
            String fault = depositFault.get(id);
            if (fault != null && fault.endsWith("-always")) {
                fault = fault.substring(0, fault.length() - "-always".length());
            } else {
                depositFault.remove(id);
            }
            if (fault != null) {
                Runnable hook = afterDepositFault;
                afterDepositFault = () -> { };
                hook.run();
            }
            if ("throw".equals(fault)) {
                throw new IllegalStateException("simulated economy storage error");
            }
            if (amount == 0 || "refuse".equals(fault)) {
                return new EconomyResponse(0, balances.get(id), EconomyResponse.ResponseType.FAILURE, "refused");
            }
            balances.put(id, balances.get(id) + amount);
            return new EconomyResponse(amount, balances.get(id), EconomyResponse.ResponseType.SUCCESS, "");
        });

        service = new TradeService();
        UltiTradeTestHelper.setField(service, "plugin", plugin);
        com.ultikits.plugins.trade.i18n.CatalogueText.install(service, "en");
        UltiTradeTestHelper.setField(service, "config", config);
        UltiTradeTestHelper.setField(service, "logService", mock(TradeLogService.class));
        UltiTradeTestHelper.setField(service, "economy", economy);
    }

    @AfterEach
    void tearDown() throws Exception {
        UltiTradeTestHelper.tearDown();
    }

    /** Alice stakes 4 emeralds and 100 coins, Bob 10 diamonds and 200 coins. */
    private TradeSession openTrade() throws Exception {
        TradeSession session = new TradeSession(alice, bob);
        session.setItem(alice.getUniqueId(), 0, new ItemStack(Material.EMERALD, 4));
        session.setItem(bob.getUniqueId(), 0, new ItemStack(Material.DIAMOND, 10));
        session.setMoney(alice.getUniqueId(), 100.0);
        session.setMoney(bob.getUniqueId(), 200.0);
        Map<UUID, TradeSession> active = UltiTradeTestHelper.getField(service, "activeSessions");
        Map<UUID, UUID> bySession = UltiTradeTestHelper.getField(service, "playerSessionMap");
        active.put(session.getSessionId(), session);
        bySession.put(alice.getUniqueId(), session.getSessionId());
        bySession.put(bob.getUniqueId(), session.getSessionId());
        return session;
    }

    private static int count(PlayerMock player, Material material) {
        int n = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && item.getType() == material) {
                n += item.getAmount();
            }
        }
        return n;
    }

    private double balance(PlayerMock player) {
        return balances.get(player.getUniqueId());
    }

    /** Neither player received the other's items; each got their own stake back. */
    private void assertNoItemsMoved() {
        assertThat(count(alice, Material.DIAMOND)).as("Alice did not receive Bob's diamonds").isZero();
        assertThat(count(bob, Material.EMERALD)).as("Bob did not receive Alice's emeralds").isZero();
        assertThat(count(alice, Material.EMERALD)).as("Alice's own stake is back").isEqualTo(4);
        assertThat(count(bob, Material.DIAMOND)).as("Bob's own stake is back").isEqualTo(10);
    }

    private static void assertToldNothingWasTransferred(PlayerMock player) {
        String message = null;
        String next;
        while ((next = player.nextMessage()) != null) {
            message = next;
        }
        assertThat(message).as("the last line " + player.getName() + " read")
                .contains("Trade cancelled").contains("balance changed").contains("nothing was transferred");
    }

    @ParameterizedTest
    @CsvSource({"1.0, 0", "0.5, 5"})
    void settlesWithoutZeroTransfers(double taxRate, double net) throws Exception {
        TradeConfig config = UltiTradeTestHelper.getField(service, "config");
        lenient().when(config.getTradeTax()).thenReturn(taxRate);
        TradeSession session = openTrade();
        session.setMoney(alice.getUniqueId(), 10.0);
        session.setMoney(bob.getUniqueId(), 0.0);

        service.completeTrade(session);

        assertThat(session.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
        assertThat(balance(alice)).isEqualTo(990.0);
        assertThat(balance(bob)).isEqualTo(1000.0 + net);
        assertThat(count(alice, Material.DIAMOND)).isEqualTo(10);
        assertThat(count(bob, Material.EMERALD)).isEqualTo(4);
        verify(economy, never()).depositPlayer(any(OfflinePlayer.class), eq(0.0));
        verify(economy, never()).withdrawPlayer(any(OfflinePlayer.class), eq(0.0));
    }

    @Test
    @DisplayName("Control: both withdrawals and deposits succeed; money (less 10% tax) and items move")
    void controlEverythingMoves() throws Exception {
        TradeSession session = openTrade();

        service.completeTrade(session);

        assertThat(session.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
        assertThat(balance(alice)).isEqualTo(1000 - 100 + 180.0);
        assertThat(balance(bob)).isEqualTo(1000 - 200 + 90.0);
        assertThat(count(alice, Material.DIAMOND)).isEqualTo(10);
        assertThat(count(bob, Material.EMERALD)).isEqualTo(4);
    }

    @Test
    @DisplayName("The second side's withdrawal is refused: the first side is refunded, nothing is paid, no items move, both are told")
    void secondWithdrawalRefusedRefundsTheFirst() throws Exception {
        TradeSession session = openTrade();
        withdrawFault.put(bob.getUniqueId(), "refuse");

        service.completeTrade(session);

        assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        assertThat(balance(alice)).as("Alice's 100 came back, no tax taken").isEqualTo(1000.0);
        assertThat(balance(bob)).as("Bob paid nothing and received nothing").isEqualTo(1000.0);
        assertNoItemsMoved();
        assertToldNothingWasTransferred(alice);
        assertToldNothingWasTransferred(bob);
    }

    @Test
    @DisplayName("The first side's withdrawal is refused: nothing is withdrawn from the second side, no items move")
    void firstWithdrawalRefusedTouchesNothingElse() throws Exception {
        TradeSession session = openTrade();
        withdrawFault.put(alice.getUniqueId(), "refuse");

        service.completeTrade(session);

        assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        assertThat(balance(alice)).isEqualTo(1000.0);
        assertThat(balance(bob)).isEqualTo(1000.0);
        verify(economy, never()).withdrawPlayer(bob, 200.0);
        verify(economy, never()).depositPlayer(any(OfflinePlayer.class), org.mockito.ArgumentMatchers.eq(90.0));
        assertNoItemsMoved();
        assertToldNothingWasTransferred(alice);
        assertToldNothingWasTransferred(bob);
    }

    @Test
    @DisplayName("A withdrawal that throws counts as refused: the first side is refunded and the trade is cancelled")
    void throwingWithdrawalIsRefused() throws Exception {
        TradeSession session = openTrade();
        withdrawFault.put(bob.getUniqueId(), "throw");

        service.completeTrade(session);

        assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        assertThat(balance(alice)).isEqualTo(1000.0);
        assertThat(balance(bob)).isEqualTo(1000.0);
        assertNoItemsMoved();
    }

    @Test
    @DisplayName("A deposit that throws refunds the payer; nothing else stays moved and no items move")
    void throwingDepositRefundsThePayer() throws Exception {
        TradeSession session = openTrade();
        depositFault.put(bob.getUniqueId(), "throw"); // Alice's 90 to Bob throws; Alice's refund is to Alice

        service.completeTrade(session);

        assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        assertThat(balance(alice)).as("Alice refunded in full, no tax").isEqualTo(1000.0);
        assertThat(balance(bob)).as("Bob's own withdrawal refunded too").isEqualTo(1000.0);
        assertNoItemsMoved();
    }

    @Test
    @DisplayName("A refused deposit after the other deposit landed: that deposit is taken back, both payers refunded, no items move")
    void refusedSecondDepositUndoesTheFirst() throws Exception {
        TradeSession session = openTrade();
        depositFault.put(alice.getUniqueId(), "refuse"); // Bob's 180 to Alice is refused; Alice's 90 to Bob landed

        service.completeTrade(session);

        assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        assertThat(balance(alice)).isEqualTo(1000.0);
        assertThat(balance(bob)).isEqualTo(1000.0);
        assertNoItemsMoved();
    }

    @Test
    @DisplayName("A payment that cannot be taken back: one SEVERE line names payee, payer, UUIDs, amount and currency; both payers refunded; no items move; nobody is told nothing was transferred (gate-1 top-up r3 M1, M3)")
    void failedTakeBackIsLoggedSevereAndNotCalledNothingTransferred() throws Exception {
        TradeSession session = openTrade();
        // Alice's 90 to Bob lands; Bob's 180 to Alice is refused; taking the 90 back from Bob is refused too.
        depositFault.put(alice.getUniqueId(), "refuse");
        afterDepositFault = () -> withdrawFault.put(bob.getUniqueId(), "refuse");

        service.completeTrade(session);

        assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        assertNoItemsMoved();
        assertThat(balance(alice)).as("Alice refunded her 100").isEqualTo(1000.0);
        assertThat(balance(bob)).as("Bob refunded his 200, and keeps the 90 that could not be taken back").isEqualTo(1090.0);
        verify(logger).error(argThat((String line) -> line.contains("Bob") && line.contains(bob.getUniqueId().toString())
                && line.contains("Alice") && line.contains(alice.getUniqueId().toString())
                && line.contains("90") && line.contains("coins")));
        for (PlayerMock player : new PlayerMock[] {alice, bob}) {
            String last = null;
            String next;
            while ((next = player.nextMessage()) != null) {
                last = next;
            }
            assertThat(last).as(player.getName() + " is not told nothing was transferred")
                    .contains("Trade cancelled").doesNotContain("nothing was transferred").contains("operator");
        }
    }

    @Test
    @DisplayName("A refund that fails writes one SEVERE line naming both players, their UUIDs, the amount and the currency")
    void failedRefundIsLoggedSevere() throws Exception {
        TradeSession session = openTrade();
        withdrawFault.put(bob.getUniqueId(), "refuse");
        // Alice's refund is refused (a refused call is certain; a thrown one logs the outcome-unknown line instead, gate-1 F6)
        depositFault.put(alice.getUniqueId(), "refuse-always");

        service.completeTrade(session);

        assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        assertNoItemsMoved();
        verify(logger).error(argThat((String line) -> line.contains("Alice") && line.contains(alice.getUniqueId().toString())
                && line.contains("Bob") && line.contains(bob.getUniqueId().toString())
                && line.contains("100") && line.contains("coins")));
        String last = null;
        String next;
        while ((next = alice.nextMessage()) != null) {
            last = next;
        }
        assertThat(last).as("Alice, whose refund failed, is not told nothing was transferred")
                .doesNotContain("nothing was transferred").contains("operator");
    }

    @Test
    @DisplayName("The SEVERE line keeps the amount's full precision, so the operator can restore it exactly (Codex run 1 on #59)")
    void failedRefundLineKeepsFullPrecision() throws Exception {
        TradeSession session = openTrade();
        session.setMoney(alice.getUniqueId(), 0.005);
        withdrawFault.put(bob.getUniqueId(), "refuse");
        depositFault.put(alice.getUniqueId(), "refuse-always"); // refused, so the certain refund line is the one logged (gate-1 F6)

        service.completeTrade(session);

        verify(logger).error(argThat((String line) -> line.contains("Alice") && line.contains("0.005")));
    }

    @Test
    @DisplayName("Experience is checked before any money moves: too little experience cancels with every balance untouched")
    void experienceShortfallCancelsBeforeMoneyMoves() throws Exception {
        TradeSession session = openTrade();
        session.setExp(bob.getUniqueId(), 5000); // Bob has no experience

        service.completeTrade(session);

        assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        assertThat(balance(alice)).isEqualTo(1000.0);
        assertThat(balance(bob)).isEqualTo(1000.0);
        assertNoItemsMoved();
    }

    @Test
    void paidTradeStillDeliversToTheBuyersWhenExperienceRebuildThrows() throws Exception {
        service = spy(service);
        TradeConfig config = UltiTradeTestHelper.getField(service, "config");
        lenient().when(config.isEnableExpTrade()).thenReturn(true);
        TradeSession session = openTrade();
        alice.setLevel(1);
        session.setExp(alice.getUniqueId(), 4);
        doThrow(new IllegalStateException("simulated experience rebuild failure"))
                .when(service).setTotalExperience(alice, 3);

        catchThrowable(() -> service.completeTrade(session));
        assertThat(balance(alice)).isEqualTo(1080.0);
        assertThat(balance(bob)).isEqualTo(890.0);
        service.cancelTrade(alice);
        service.shutdown();

        assertThat(count(bob, Material.EMERALD)).as("the paid-for stake goes to Bob, not Alice").isEqualTo(4);
        assertThat(count(alice, Material.DIAMOND)).isEqualTo(10);
        assertThat(count(alice, Material.EMERALD)).isZero();
        assertThat(count(bob, Material.DIAMOND)).isZero();
        verify(service, times(1)).setTotalExperience(alice, 3);
        verify(economy, times(2)).withdrawPlayer(any(OfflinePlayer.class), anyDouble());
        verify(economy, times(2)).depositPlayer(any(OfflinePlayer.class), anyDouble());
    }

    @ParameterizedTest
    @CsvSource({"true, false", "false, true", "false, false"})
    void paidOfflineBuyersGoodsAreStoredOrKeptOnlyForTheBuyer(boolean writeSucceeds, boolean buyerReturns) throws Exception {
        TradePendingReturnTest.InMemoryPendingReturns store = new TradePendingReturnTest.InMemoryPendingReturns();
        store.failInsert = !writeSucceeds;
        UltiTradeTestHelper.setField(service, "pendingReturns", store);
        UltiTradeTestHelper.setField(service, "returnWriter", (java.util.concurrent.Executor) Runnable::run);
        UltiTradeTestHelper.setField(service, "localPendingStore", true);
        service = spy(service);
        TradeConfig config = UltiTradeTestHelper.getField(service, "config");
        lenient().when(config.isEnableExpTrade()).thenReturn(true);
        TradeSession session = openTrade();
        alice.setLevel(1);
        session.setExp(alice.getUniqueId(), 4);
        doAnswer(invocation -> {
            bob.disconnect();
            throw new IllegalStateException("experience rebuild failed after the buyer quit");
        }).when(service).setTotalExperience(alice, 3);

        service.completeTrade(session);
        service.cancelTrade(session, Text.plain("repeated cancellation"));
        server.getScheduler().performTicks(40);
        service.cleanupExpiredTradeWindows();

        assertThat(count(alice, Material.DIAMOND)).isEqualTo(10);
        assertThat(count(alice, Material.EMERALD)).isZero();
        assertThat(count(bob, Material.EMERALD)).isZero();
        assertThat(store.attemptedOwners).containsExactly(bob.getUniqueId().toString());
        if (writeSucceeds) {
            assertThat(store.rows).singleElement().satisfies(row -> {
                assertThat(row.getId()).isEqualTo(session.getSessionId() + "_" + bob.getUniqueId());
                assertThat(row.getOwnerUuid()).isEqualTo(bob.getUniqueId().toString());
                assertThat(TradeService.deserializeStacks(row.getItems())).containsExactly(new ItemStack(Material.EMERALD, 4));
            });
        } else if (buyerReturns) {
            assertThat(store.rows).isEmpty();
            assertThat(bob.reconnect()).isTrue();
            PendingReturnJoins.join(service, bob);
            PendingReturnJoins.join(service, bob);
            assertThat(count(bob, Material.EMERALD)).isEqualTo(4);
        }
        service.shutdown();
        if (!writeSucceeds && !buyerReturns) {
            verify(logger).error(org.mockito.ArgumentMatchers.<Throwable>isNull(), argThat((String line) -> line
                    .contains(session.getSessionId() + "_" + bob.getUniqueId())
                    && line.contains("recipient " + bob.getUniqueId())
                    && line.contains(TradeService.serializeStacks(java.util.List.of(new ItemStack(Material.EMERALD, 4))))));
            assertThat(store.attemptedOwners).containsExactly(bob.getUniqueId().toString());
            assertThat(count(alice, Material.EMERALD)).isZero();
            assertThat(count(bob, Material.EMERALD)).isZero();
        }
        assertThat(store.rows).extracting(PendingStakeReturn::getOwnerUuid)
                .containsExactlyElementsOf(writeSucceeds ? java.util.Collections.singletonList(bob.getUniqueId().toString())
                        : java.util.Collections.emptyList());
        assertThat(server.getWorlds().get(0).getEntitiesByClass(org.bukkit.entity.Item.class)).isEmpty();
        assertThat(balance(alice)).isEqualTo(1080.0);
        assertThat(balance(bob)).isEqualTo(890.0);
        verify(service, times(1)).setTotalExperience(alice, 3);
    }

    /** The outcome-unknown line of {@code key} (`lang/en.yml`), filled as the module fills it. */
    private static String outcomeUnknown(String key, String player, String amount) {
        return CatalogueText.text("en", key).replace("{PLAYER}", player).replace("{AMOUNT}", amount);
    }

    @Test
    @DisplayName("A withdrawal that throws logs one SEVERE outcome-unknown line naming the player and the exact amount, no WARNING; the trade is still refused (UltiTrade#60)")
    void throwingWithdrawalLogsOutcomeUnknownAtSevere() throws Exception {
        TradeSession session = openTrade();
        balances.put(bob.getUniqueId(), 20000000.0); // enough to pass the balance check made before anything moves
        session.setMoney(bob.getUniqueId(), 12345678.9); // String.valueOf would print 1.23456789E7
        withdrawFault.put(bob.getUniqueId(), "throw");

        service.completeTrade(session);

        verify(logger, times(1)).error(any(IllegalStateException.class),
                eq(outcomeUnknown("log_trade_money_withdraw_threw", "Bob", "12345678.9")));
        verify(logger, never()).warn(any(Throwable.class), anyString());
        assertThat(session.getState()).as("the refusal behaviour is unchanged").isEqualTo(TradeSession.TradeState.CANCELLED);
        assertThat(balance(alice)).isEqualTo(1000.0);
        assertThat(balance(bob)).isEqualTo(20000000.0);
        assertNoItemsMoved();
    }

    @Test
    @DisplayName("A deposit that throws logs one SEVERE outcome-unknown line naming the payee and the exact amount, no WARNING; the payer is still refunded (UltiTrade#60)")
    void throwingDepositLogsOutcomeUnknownAtSevere() throws Exception {
        TradeSession session = openTrade();
        depositFault.put(bob.getUniqueId(), "throw"); // Alice's 90 (100 less 10% tax) to Bob throws

        service.completeTrade(session);

        verify(logger, times(1)).error(any(IllegalStateException.class),
                eq(outcomeUnknown("log_trade_money_deposit_threw", "Bob", "90.0")));
        verify(logger, never()).warn(any(Throwable.class), anyString());
        assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        assertThat(balance(alice)).as("Alice refunded in full").isEqualTo(1000.0);
        assertNoItemsMoved();
    }

    @Test
    @DisplayName("Both outcome-unknown lines say the outcome is unknown and which balance to check, in every catalogue (UltiTrade#60)")
    void outcomeUnknownLinesSayWhatToCheck() {
        for (String key : new String[] {"log_trade_money_withdraw_threw", "log_trade_money_deposit_threw"}) {
            assertThat(CatalogueText.text("en", key)).as(key).startsWith("Outcome unknown:")
                    .contains("Check {PLAYER}'s balance for {AMOUNT}");
            assertThat(CatalogueText.text("zh", key)).as(key).startsWith("结果未知：")
                    .contains("{PLAYER}").contains("{AMOUNT}");
        }
    }

    @Test
    @DisplayName("A refund that throws logs only the outcome-unknown line for the payer, never the certain 'give it back by hand' line (gate-1 F6 of PR #66)")
    void thrownRefundLogsOnlyTheOutcomeUnknownLine() throws Exception {
        TradeSession session = openTrade();
        withdrawFault.put(bob.getUniqueId(), "refuse");
        depositFault.put(alice.getUniqueId(), "throw-always"); // Alice's refund throws: it may have been applied

        service.completeTrade(session);

        verify(logger, times(1)).error(any(IllegalStateException.class),
                eq(outcomeUnknown("log_trade_money_deposit_threw", "Alice", "100.0")));
        verify(logger, never()).error(argThat((String line) -> line.contains("could not be given back")));
        assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        assertNoItemsMoved();
    }

    @Test
    @DisplayName("A take-back that throws logs only the outcome-unknown line for the payee, never the certain 'take it back by hand' line (gate-1 F6 of PR #66)")
    void thrownTakeBackLogsOnlyTheOutcomeUnknownLine() throws Exception {
        TradeSession session = openTrade();
        // Alice's 90 to Bob lands; Bob's 180 to Alice is refused; taking the 90 back from Bob throws.
        depositFault.put(alice.getUniqueId(), "refuse");
        afterDepositFault = () -> withdrawFault.put(bob.getUniqueId(), "throw");

        service.completeTrade(session);

        verify(logger, times(1)).error(any(IllegalStateException.class),
                eq(outcomeUnknown("log_trade_money_withdraw_threw", "Bob", "90.0")));
        verify(logger, never()).error(argThat((String line) -> line.contains("could not be taken back")));
        assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        assertNoItemsMoved();
    }

    @Test
    @DisplayName("A thrown deposit of a NaN amount (trade-tax: .nan) is logged with 'NaN' and the trade is still undone; nothing escapes the money path (gate-1 F5 of PR #66)")
    void nanAmountInAThrownCallIsLoggedNotThrown() throws Exception {
        TradeConfig config = UltiTradeTestHelper.getField(service, "config");
        lenient().when(config.getTradeTax()).thenReturn(Double.NaN);
        TradeSession session = openTrade();
        depositFault.put(bob.getUniqueId(), "throw"); // Alice's NaN deposit to Bob throws

        service.completeTrade(session);

        verify(logger, times(1)).error(any(IllegalStateException.class),
                eq(outcomeUnknown("log_trade_money_deposit_threw", "Bob", "NaN")));
        assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        assertThat(balance(alice)).as("Alice refunded").isEqualTo(1000.0);
        assertThat(balance(bob)).as("Bob refunded").isEqualTo(1000.0);
        assertNoItemsMoved();
    }
}
