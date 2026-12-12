package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.UltiTrade;
import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.entity.TradeSession;
import com.ultikits.plugins.trade.gui.TradeGUI;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.ui.CloseReason;
import com.ultikits.ultitools.ui.Form;
import com.ultikits.ultitools.ui.FormResponse;
import com.ultikits.ultitools.ui.ShowOptions;
import com.ultikits.ultitools.ui.TextInput;
import com.ultikits.ultitools.ui.UiResult;
import com.ultikits.ultitools.ui.UiService;
import com.ultikits.ultitools.ui.UiSession;
import net.kyori.adventure.text.Component;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@UltiToolsTest(UltiTrade.class)
class TradeAmountFormTest {
    @Autowired
    private TradeService trades;

    private UiService frameworkUi;
    private FormSession form;
    private ServerMock server;
    private TestTime time;
    private PlayerMock first;
    private PlayerMock second;
    private TradeSession trade;
    private AtomicLong clock;

    @BeforeEach
    void setup(ServerMock server) throws Exception {
        this.server = server;
        time = new TestTime(server);
        first = server.addPlayer();
        second = server.addPlayer();
        first.setLocale(Locale.US);
        first.setLevel(20);
        clock = new AtomicLong(System.nanoTime());
        UltiTradeTestHelper.setField(trades, "nanoTime", (LongSupplier) clock::getAndIncrement);
        var field = TradeService.class.getDeclaredField("ui");
        field.setAccessible(true);
        frameworkUi = (UiService) field.get(trades);
        var frontend = mock(UiService.class, delegatesTo(frameworkUi));
        doAnswer(invocation -> {
            form = new FormSession(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2),
                    new CompletableFuture<>());
            return form;
        }).when(frontend).show(any(Player.class), any(Form.class), any(ShowOptions.class));
        field.set(trades, frontend);
        var economy = mock(Economy.class);
        when(economy.getBalance(any(OfflinePlayer.class))).thenReturn(20.0);
        UltiTradeTestHelper.setField(trades, "economy", economy);
        trades.startTrade(first, second);
        time.advanceTicks(5);
        trade = trades.getSession(first.getUniqueId());
    }

    @Test
    void badAndCancelledAmountsExplainWhyTheOfferIsUnchanged() {
        Map<String, String> invalidAmounts = Map.of("words", "Invalid amount!", "-1", "Amount cannot be negative!");
        for (var invalid : invalidAmounts.entrySet()) {
            var entry = open(TradeGUI.YOUR_MONEY_SLOT, "0.0");
            while (first.nextMessage() != null) {
            }
            entry.submit(invalid.getKey());
            time.advanceTicks(5);
            assertThat(first.nextMessage()).contains(invalid.getValue());
            assertThat(trade.getPlayerMoney(first.getUniqueId())).isZero();
        }
        var entry = open(TradeGUI.YOUR_MONEY_SLOT, "0.0");
        entry.future().complete(new UiResult.Closed<>(CloseReason.PLAYER));
        time.advanceTicks(5);
        assertThat(first.nextMessage()).contains("Input cancelled");
        assertThat(trade.getPlayerMoney(first.getUniqueId())).isZero();
        assertThat(first.getOpenInventory().getTopInventory().getSize()).isEqualTo(TradeGUI.SIZE);
    }

    @ParameterizedTest
    @CsvSource({"UNSUPPORTED, Could not display the amount dialog.", "TIMED_OUT, timed out"})
    void failedDialogExplainsWhyTheOfferDidNotChange(CloseReason reason, String explanation) {
        var entry = open(TradeGUI.YOUR_EXP_SLOT, "0");
        while (first.nextMessage() != null) {
        }
        entry.future().complete(new UiResult.Closed<>(reason));
        time.advanceTicks(5);
        assertThat(first.nextMessage()).contains(explanation);
        assertThat(trade.getPlayerExp(first.getUniqueId())).isZero();
        assertThat(first.getOpenInventory().getTopInventory().getSize()).isEqualTo(TradeGUI.SIZE);
    }

    @Test
    void negativeZeroKeepsConfirmationAndPositiveZero() {
        trades.confirmTrade(second);
        open(TradeGUI.YOUR_MONEY_SLOT, "0.0").submit("-0");
        time.advanceTicks(5);
        assertThat(trade.isConfirmed(second.getUniqueId())).isTrue();
        assertThat(trade.getPlayerMoney(first.getUniqueId())).isEqualTo(0.0);
    }

    @Test
    void tinyMoneyCanBeReopenedAndCleared() {
        open(TradeGUI.YOUR_MONEY_SLOT, "0.0").submit("1e-300");
        time.advanceTicks(5);
        assertThat(trade.getPlayerMoney(first.getUniqueId())).isEqualTo(1e-300);
        open(TradeGUI.YOUR_MONEY_SLOT, "1.0E-300").submit("0");
        time.advanceTicks(5);
        assertThat(trade.getPlayerMoney(first.getUniqueId())).isZero();
    }

    @Test
    void largeMoneyPrefillsInPlainDecimal() {
        trade.setMoney(first.getUniqueId(), 10_000_000);
        time.advanceTicks(5);
        open(TradeGUI.YOUR_MONEY_SLOT, "10000000");
    }

    @Test
    void firstEnabledClickWorksWhenTheLockExpiresDuringRedraw() {
        open(TradeGUI.YOUR_EXP_SLOT, "0"); // Only the second player has a grid to redraw.
        long changed = clock.get();
        trade.setExp(first.getUniqueId(), 1);
        // Refresh sees one second left, then the clock crosses zero as the first grid is built.
        clock.set(changed + Duration.ofSeconds(3).toNanos() - 2);
        trades.refreshConfirmationCountdowns();
        trades.refreshConfirmationCountdowns();
        time.advanceTicks(2);
        server.getPluginManager().callEvent(new InventoryClickEvent(second.getOpenInventory(),
                InventoryType.SlotType.CONTAINER, TradeGUI.CONFIRM_SLOT, ClickType.LEFT, InventoryAction.PICKUP_ALL));
        time.advanceTicks(2);
        assertThat(trade.isConfirmed(second.getUniqueId())).isTrue();
    }

    @AfterEach
    void restore() throws Exception {
        if (frameworkUi != null) {
            UltiTradeTestHelper.setField(trades, "ui", frameworkUi);
        }
        trades.cancelTrade(first);
        UltiTradeTestHelper.setField(trades, "economy", null);
    }

    @Test
    void quittingWhileTheFormIsOpenReturnsStakeWithoutWaitingForItsResult() {
        var stake = new ItemStack(Material.EMERALD, 4);
        first.getOpenInventory().setCursor(stake.clone());
        click(TradeGUI.YOUR_SLOTS[0], InventoryAction.PLACE_ALL);
        time.advanceTicks(4);
        var editing = open(TradeGUI.YOUR_EXP_SLOT, "0");
        assertThat(editing.isOpen()).isTrue();
        assertThat(trade.snapshotStake(first.getUniqueId())).containsExactly(stake);
        assertThat(server.getPlayer(first.getUniqueId())).isSameAs(first);
        assertThat(first.getInventory().contains(Material.EMERALD)).isFalse();

        server.getPluginManager().callEvent(new PlayerQuitEvent(first, Component.empty(),
                PlayerQuitEvent.QuitReason.DISCONNECTED));

        assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        assertThat(Arrays.stream(first.getInventory().getContents()).filter(Objects::nonNull))
                .containsExactly(stake);
        assertThat(second.getInventory().contains(Material.EMERALD)).isFalse();
        assertThat(editing.submit("19")).isFalse();
        time.advanceTicks(10);
        assertThat(trades.getSession(first.getUniqueId())).isNull();
    }

    @Test
    void exactExperienceAndFractionalMoneyUseTheTypedAmountWithoutSpendingIt() {
        int experience = trades.getTotalExperience(first);
        open(TradeGUI.YOUR_EXP_SLOT, "0").submit("1.00000000000000001");
        time.advanceTicks(5);
        assertThat(trade.getPlayerExp(first.getUniqueId())).isZero();
        open(TradeGUI.YOUR_EXP_SLOT, "0").submit("2147483648");
        time.advanceTicks(5);
        assertThat(trade.getPlayerExp(first.getUniqueId())).isZero();
        open(TradeGUI.YOUR_EXP_SLOT, "0").submit("18.0");
        time.advanceTicks(5);
        assertThat(trade.getPlayerExp(first.getUniqueId())).isEqualTo(18);
        assertThat(trades.getTotalExperience(first)).isEqualTo(experience);

        for (String badAmount : new String[] {"21", "NaN", "Infinity", "-1", "words"}) {
            open(TradeGUI.YOUR_MONEY_SLOT, "0.0").submit(badAmount);
            time.advanceTicks(5);
            assertThat(trade.getPlayerMoney(first.getUniqueId())).isZero();
        }
        open(TradeGUI.YOUR_MONEY_SLOT, "0.0").submit(" 12.25 ");
        time.advanceTicks(5);
        assertThat(trade.getPlayerMoney(first.getUniqueId())).isEqualTo(12.25);
        assertThat(((Economy) trades.getEconomy()).getBalance(first)).isEqualTo(20.0);

        clock.addAndGet(Duration.ofSeconds(3).toNanos());
        trades.confirmTrade(second);
        int revision = trade.getRevision();
        open(TradeGUI.YOUR_MONEY_SLOT, "12.25").submit("12.25");
        time.advanceTicks(5);
        assertThat(trade.getRevision()).isEqualTo(revision);
        assertThat(trade.isConfirmed(second.getUniqueId())).isTrue();
        open(TradeGUI.YOUR_MONEY_SLOT, "12.25").submit("0");
        time.advanceTicks(5);
        assertThat(trade.getPlayerMoney(first.getUniqueId())).isZero();
        assertThat(trade.isConfirmed(second.getUniqueId())).isFalse();
    }

    @Test
    void cancelledTimedOutOrStaleFormNeverChangesAnOfferOrResurrectsATrade() {
        var stake = new ItemStack(Material.EMERALD, 4);
        first.getOpenInventory().setCursor(stake.clone());
        click(TradeGUI.YOUR_SLOTS[0], InventoryAction.PLACE_ALL);
        time.advanceTicks(4);
        for (CloseReason reason : new CloseReason[] {CloseReason.PLAYER, CloseReason.TIMED_OUT, CloseReason.INTERRUPTED}) {
            var current = open(TradeGUI.YOUR_EXP_SLOT, "0");
            assertThat(trade.snapshotStake(first.getUniqueId())).containsExactly(stake);
            current.future().complete(new UiResult.Closed<>(reason));
            time.advanceTicks(5);
            assertThat(first.getOpenInventory().getItem(TradeGUI.YOUR_SLOTS[0])).isEqualTo(stake);
            assertThat(trade.getPlayerExp(first.getUniqueId())).isZero();
        }
        var obsolete = open(TradeGUI.YOUR_EXP_SLOT, "0");
        trade.setExp(second.getUniqueId(), 1);
        obsolete.submit("19");
        time.advanceTicks(5);
        assertThat(trade.getPlayerExp(first.getUniqueId())).isZero();
        assertThat(trade.getPlayerExp(second.getUniqueId())).isOne();

        var closed = open(TradeGUI.YOUR_EXP_SLOT, "0");
        trades.cancelTrade(first);
        trades.startTrade(first, second);
        time.advanceTicks(5);
        var replacement = trades.getSession(first.getUniqueId());
        var replacementView = first.getOpenInventory();
        assertThat(closed.submit("10")).isFalse();
        time.advanceTicks(5);
        assertThat(replacement).isNotSameAs(trade);
        assertThat(trades.getSession(first.getUniqueId())).isSameAs(replacement);
        assertThat(replacement.getPlayerExp(first.getUniqueId())).isZero();
        assertThat(first.getOpenInventory()).isSameAs(replacementView);
    }

    private FormSession open(int slot, String initial) {
        form = null;
        click(slot, InventoryAction.PICKUP_ALL);
        time.advanceTicks(6);
        assertThat(form).isNotNull();
        assertThat(form.options().timeout()).contains(Duration.ofSeconds(10));
        assertThat(form.viewer()).isSameAs(first);
        assertThat(form.intent().inputs()).singleElement().isInstanceOfSatisfying(TextInput.class,
                input -> assertThat(input.initial()).isEqualTo(initial));
        return form;
    }

    private void click(int slot, InventoryAction action) {
        server.getPluginManager().callEvent(new InventoryClickEvent(first.getOpenInventory(),
                InventoryType.SlotType.CONTAINER, slot, ClickType.LEFT, action));
    }

    private record FormSession(Player viewer, Form intent, ShowOptions options,
                               CompletableFuture<UiResult<FormResponse>> future) implements UiSession<FormResponse> {
        boolean submit(String value) {
            return future.complete(new UiResult.Completed<>(FormResponse.of(intent, Map.of(intent.inputs().getFirst(), value))));
        }

        @Override
        public CompletableFuture<UiResult<FormResponse>> result() {
            return future;
        }

        @Override
        public boolean isOpen() {
            return !future.isDone();
        }

        @Override
        public void close() {
            future.complete(new UiResult.Closed<>(CloseReason.CLOSED_BY_CODE));
        }
    }
}
