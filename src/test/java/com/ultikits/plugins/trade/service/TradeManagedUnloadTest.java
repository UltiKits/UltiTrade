package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.UltiTrade;
import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.trade.entity.PendingStakeReturn;
import com.ultikits.plugins.trade.entity.SerializedItemStack;
import com.ultikits.plugins.trade.entity.TradeLogData;
import com.ultikits.plugins.trade.entity.TradeSession;

import com.ultikits.plugins.trade.gui.TradeGUI;
import com.ultikits.ultitools.UltiTools;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.manager.PluginManager;
import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.scheduling.TaskContext;
import com.ultikits.ultitools.ui.CloseReason;
import com.ultikits.ultitools.ui.UiResult;
import com.ultikits.ultitools.ui.UiSession;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.time.TestTime;
import net.kyori.adventure.text.Component;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Material;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@UltiToolsTest(UltiTrade.class)
class TradeManagedUnloadTest {
    @Test
    void unloadingOpenReviewsNeedsNoScheduler(ServerMock server) throws Exception {
        var manager = ((UltiTools) server.getPluginManager().getPlugin("UltiTools")).getPluginManager();
        var module = loadModule(manager);
        module.getConfig(TradeConfig.class).setConfirmThreshold(1);
        var trades = module.getBeanRegistry().getBean(TradeService.class);
        var clock = new AtomicLong(System.nanoTime());
        UltiTradeTestHelper.setField(trades, "nanoTime", (LongSupplier) clock::get);
        var owner = server.addPlayer("StakeOwner");
        var partner = server.addPlayer("StakePartner");
        var time = new TestTime(server);
        trades.startTrade(owner, partner);
        time.advanceTicks(5);
        var trade = trades.getSession(owner.getUniqueId());
        var stack = new ItemStack(Material.PURPLE_SHULKER_BOX, 1);
        var partnerStack = new ItemStack(Material.DIAMOND, 4);
        partnerStack.lore(List.of(Component.text("Partner's escrow")));
        offer(server, owner, stack);
        offer(server, partner, partnerStack);
        trade.setExp(owner.getUniqueId(), 1);
        PendingReturnJoins.awaitStakes(trade);
        clock.addAndGet(Duration.ofSeconds(3).toNanos());
        time.advanceTicks(5);
        var tasks = mock(Scheduler.class);
        var disabled = mock(TaskContext.class, invocation -> {
            throw new org.bukkit.plugin.IllegalPluginAccessException("Plugin disabled");
        });
        when(tasks.entity(any())).thenReturn(disabled);
        when(tasks.global()).thenReturn(disabled);
        UltiTradeTestHelper.setField(trades, "scheduler", tasks);
        trades.confirmTrade(owner);
        trades.confirmTrade(partner);
        time.advanceTicks(5);
        java.util.Map<java.util.UUID, ?> reviews = UltiTradeTestHelper.getField(trades, "reviewWindows");
        UiSession<?> view = UltiTradeTestHelper.getField(reviews.get(owner.getUniqueId()), "view");
        assertThat(view.isOpen()).isTrue();
        var logger = mock(PluginLogger.class);
        var logging = mock(UltiToolsPlugin.class, delegatesTo(module));
        org.mockito.Mockito.doReturn(logger).when(logging).getLogger();
        UltiTradeTestHelper.setField(trades, "plugin", logging);
        var records = mock(TradeLogService.class);
        UltiTradeTestHelper.setField(trades, "logService", records);

        manager.unregister(module);

        assertThat(view.result().toCompletableFuture().join()).isEqualTo(new UiResult.Closed<>(CloseReason.OWNER_UNLOADED));
        org.mockito.Mockito.verifyNoInteractions(logger, disabled);
        assertThat(reviews).isEmpty();
        assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        verify(records).logCancelledTrade(org.mockito.ArgumentMatchers.eq(trade), any());
        assertThat(inventoryItems(owner)).containsExactly(stack);
        assertThat(inventoryItems(partner)).containsExactly(partnerStack);
    }

    @Test
    void paidEscrowGoesToBuyerOnceAcrossExperienceFailureAndUnload(ServerMock server) throws Exception {
        var manager = ((UltiTools) server.getPluginManager().getPlugin("UltiTools")).getPluginManager();
        var module = loadModule(manager);
        var trades = module.getBeanRegistry().getBean(TradeService.class);
        var seller = server.addPlayer("Seller");
        var buyer = server.addPlayer("Buyer");
        buyer.setLevel(1);
        var economy = mock(Economy.class);
        var paid = new EconomyResponse(10, 10, EconomyResponse.ResponseType.SUCCESS, "");
        when(economy.getBalance(buyer)).thenReturn(10.0);
        when(economy.withdrawPlayer(buyer, 10.0)).thenReturn(paid);
        when(economy.depositPlayer(seller, 10.0)).thenReturn(paid);
        UltiTradeTestHelper.setField(trades, "economy", economy);
        var time = new TestTime(server);
        trades.startTrade(seller, buyer);
        time.advanceTicks(5);
        var trade = trades.getSession(seller.getUniqueId());
        var goods = new ItemStack(Material.DIAMOND, 4);
        offer(server, seller, goods);
        assertThat(trade.snapshotStake(seller.getUniqueId())).containsExactly(goods);
        trade.setMoney(buyer.getUniqueId(), 10);
        trade.setExp(buyer.getUniqueId(), 4);
        var settlement = spy(trades);
        doThrow(new IllegalStateException("Experience rebuild failed")).when(settlement).setTotalExperience(buyer, 3);

        var journal = UltiTradeTestHelper.<StakeJournal>getField(trades, "journal");
        PendingReturnJoins.awaitStakes(trade);
        settlement.completeTrade(trade);
        journal.pending().join();
        settlement.refreshConfirmationCountdowns();
        verify(economy).withdrawPlayer(buyer, 10.0);
        verify(economy).depositPlayer(seller, 10.0);
        verify(settlement).setTotalExperience(buyer, 3);
        manager.unregister(module);
        time.advanceTicks(25);

        assertThat(inventoryItems(seller)).isEmpty();
        assertThat(inventoryItems(buyer)).containsExactly(goods);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shutdownFinishesQueuedRetirementsBeforeStorageCloses(ServerMock server,
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        var manager = ((UltiTools) server.getPluginManager().getPlugin("UltiTools")).getPluginManager();
        var module = loadModule(manager);
        var trades = module.getBeanRegistry().getBean(TradeService.class);
        var store = module.getDataOperator(PendingStakeReturn.class);
        var closed = new java.util.concurrent.atomic.AtomicBoolean();
        var stopping = new java.util.concurrent.atomic.AtomicBoolean();
        var delegate = delegatesTo(store);
        DataOperator<PendingStakeReturn> delayed = mock(DataOperator.class, invocation -> {
            if (stopping.get() && List.of("transaction", "updateIf", "delById").contains(invocation.getMethod().getName())) {
                Thread.sleep(1000);
            }
            if (closed.get()) {
                throw new IllegalStateException("pool closed");
            }
            return delegate.answer(invocation);
        });
        var journal = new StakeJournal(delayed, dir.resolve("server"), java.util.Set.of());
        UltiTradeTestHelper.setField(trades, "journal", journal);
        var owner = server.addPlayer("ClosingOwner");
        var other = server.addPlayer("ClosingPartner");
        trades.startTrade(owner, other);
        new TestTime(server).advanceTicks(5);
        var emeralds = new ItemStack(Material.EMERALD, 3);
        var diamonds = new ItemStack(Material.DIAMOND, 5);
        offer(server, owner, emeralds);
        offer(server, other, diamonds);
        journal.pending().join();
        var owners = List.of(owner.getUniqueId().toString(), other.getUniqueId().toString());
        assertThat(store.getAll()).filteredOn(row -> owners.contains(row.getOwnerUuid()))
                .hasSize(2).allMatch(StakeJournal::active);

        // Two transactions, two updates and two deletes exceed the old five-second deadline.
        stopping.set(true);
        manager.unregister(module);
        closed.set(true);
        assertThat(journal.pending()).isCompleted();
        assertThat(store.getAll()).noneMatch(row -> owners.contains(row.getOwnerUuid()));
        assertThat(inventoryItems(owner)).containsExactly(emeralds);
        assertThat(inventoryItems(other)).containsExactly(diamonds);
    }

    @Test
    void activeOfferSurvivesLossOfTheSession(ServerMock server) throws Exception {
        var manager = ((UltiTools) server.getPluginManager().getPlugin("UltiTools")).getPluginManager();
        var module = loadModule(manager);
        var trades = module.getBeanRegistry().getBean(TradeService.class);
        var store = module.getDataOperator(PendingStakeReturn.class);
        var owner = server.addPlayer("OfferOwner");
        var partner = server.addPlayer("OtherTrader");
        var time = new TestTime(server);
        trades.startTrade(owner, partner);
        time.advanceTicks(5);
        var stack = new ItemStack(Material.EMERALD, 7);
        stack.lore(List.of(Component.text("Recover this offer")));
        offer(server, owner, stack);
        time.advanceTicks(2);
        StakeJournal journal = UltiTradeTestHelper.getField(trades, "journal");
        journal.pending().join();
        assertThat(store.getAll()).filteredOn(row -> row.getOwnerUuid().equals(owner.getUniqueId().toString()))
                .singleElement().satisfies(row -> {
                    assertThat(StakeJournal.active(row)).isTrue();
                    assertThat(TradeService.deserializeStacks(row.getItems())).containsExactly(stack);
                });
        PendingReturnJoins.join(trades, owner);
        assertThat(inventoryItems(owner)).isEmpty();
        trades.cancelTrade(owner);
        time.advanceTicks(5);
        journal.pending().join();
        assertThat(store.getAll()).filteredOn(row -> row.getOwnerUuid().equals(owner.getUniqueId().toString())).isEmpty();
        assertThat(inventoryItems(owner)).containsExactly(stack);
    }

    @Test
    void provisionalOfferCannotSettleAndAFailedSaveReturnsIt(ServerMock server) throws Exception {
        var manager = ((UltiTools) server.getPluginManager().getPlugin("UltiTools")).getPluginManager();
        var module = loadModule(manager);
        var trades = module.getBeanRegistry().getBean(TradeService.class);
        var owner = server.addPlayer("SavingOwner");
        owner.setLocale(java.util.Locale.US);
        var partner = server.addPlayer("WaitingTrader");
        var time = new TestTime(server);
        trades.startTrade(owner, partner);
        time.advanceTicks(5);
        var session = trades.getSession(owner.getUniqueId());
        var write = new java.util.concurrent.CompletableFuture<Void>();
        session.trackStakeSave(write);
        var stack = new ItemStack(Material.EMERALD, 5);
        offer(server, owner, stack);
        StakeJournal journal = UltiTradeTestHelper.getField(trades, "journal");
        journal.pending().join();
        trades.completeTrade(session);
        assertThat(session.getState()).isEqualTo(TradeSession.TradeState.TRADING);
        write.completeExceptionally(new IllegalStateException("storage unavailable"));
        trades.refreshConfirmationCountdowns();
        time.advanceTicks(5);
        journal.pending().join();
        assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        assertThat(inventoryItems(owner)).containsExactly(stack);
        assertThat(inventoryItems(partner)).isEmpty();
        var messages = new ArrayList<String>();
        for (Component message; (message = owner.nextComponentMessage()) != null;) {
            messages.add(net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(message));
        }
        assertThat(messages).anyMatch(line -> line.contains("offered items could not be saved"));
        assertThat(module.getDataOperator(PendingStakeReturn.class).getAll())
                .filteredOn(row -> row.getOwnerUuid().equals(owner.getUniqueId().toString())).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void unregisterReturnsUnviewedStakeExactlyOnceThroughTheFramework(ServerMock server) throws Exception {
        var manager = ((UltiTools) server.getPluginManager().getPlugin("UltiTools")).getPluginManager();
        var module = loadModule(manager);
        module.getConfig(TradeConfig.class).setConfirmThreshold(1);
        var trades = module.getBeanRegistry().getBean(TradeService.class);
        var clock = new AtomicLong(System.nanoTime());
        UltiTradeTestHelper.setField(trades, "nanoTime", (LongSupplier) clock::get);
        var owner = server.addPlayer("StakeOwner");
        var partner = server.addPlayer("StakePartner");
        var time = new TestTime(server);
        trades.startTrade(owner, partner);
        time.advanceTicks(5);
        var trade = trades.getSession(owner.getUniqueId());
        var stack = new ItemStack(Material.PURPLE_SHULKER_BOX, 1);
        var partnerStack = new ItemStack(Material.DIAMOND, 4);
        partnerStack.lore(List.of(Component.text("Partner's escrow")));
        offer(server, owner, stack);
        offer(server, partner, partnerStack);
        trade.setExp(owner.getUniqueId(), 1);
        PendingReturnJoins.awaitStakes(trade);
        clock.addAndGet(Duration.ofSeconds(3).toNanos());
        time.advanceTicks(5);
        trades.confirmTrade(owner);
        trades.confirmTrade(partner);
        time.advanceTicks(5);
        java.util.Map<java.util.UUID, ?> reviews = UltiTradeTestHelper.getField(trades, "reviewWindows");
        com.ultikits.ultitools.ui.UiSession<?> ownerReview = UltiTradeTestHelper.getField(reviews.get(owner.getUniqueId()), "view");
        com.ultikits.ultitools.ui.UiSession<?> partnerReview = UltiTradeTestHelper.getField(reviews.get(partner.getUniqueId()), "view");
        assertThat(ownerReview.isOpen()).isTrue();
        assertThat(partnerReview.isOpen()).isTrue();
        assertThat(trade.snapshotStake(owner.getUniqueId())).containsExactly(stack);
        assertThat(trade.snapshotStake(partner.getUniqueId())).containsExactly(partnerStack);
        assertThat(inventoryItems(owner)).isEmpty();
        assertThat(inventoryItems(partner)).isEmpty();

        var audit = module.getDataOperator(TradeLogData.class);
        var shutdownReason = trades.getText().log(trades.getText().text("cancel_reason_shutdown"));
        DataOperator<TradeLogData> auditWrite = mock(DataOperator.class, delegatesTo(audit));
        var inventoriesAtAudit = new ArrayList<List<ItemStack>>();
        doAnswer(invocation -> {
            TradeLogData row = invocation.getArgument(0);
            if (row.getTradeId().equals(trade.getSessionId().toString())) {
                inventoriesAtAudit.add(inventoryItems(owner));
                inventoriesAtAudit.add(inventoryItems(partner));
            }
            audit.insert(row);
            return null;
        }).when(auditWrite).insert(any(TradeLogData.class));
        UltiTradeTestHelper.setField(module.getBeanRegistry().getBean(TradeLogService.class), "logOperator", auditWrite);
        var operator = module.getDataOperator(PendingStakeReturn.class);
        var buyer = server.addPlayer("StillHere");
        var offline = server.addPlayer("WentOffline");
        var held = new ItemStack(Material.EMERALD, 5);
        trades.startTrade(buyer, offline);
        time.advanceTicks(5);
        var returning = trades.getSession(offline.getUniqueId());
        offer(server, offline, held);
        time.advanceTicks(3);
        UltiTradeTestHelper.<StakeJournal>getField(trades, "journal").pending().join();
        server.getPlayerList().disconnectPlayer(offline);
        assertThat(server.getPlayer(offline.getUniqueId())).isNull();
        var reads = new AtomicInteger();
        String expectedId = returning.getSessionId() + "_" + offline.getUniqueId();
        DataOperator<PendingStakeReturn> unreliable = mock(DataOperator.class, delegatesTo(operator));
        doAnswer(invocation -> {
            if (reads.incrementAndGet() == 2) {
                throw new IllegalStateException("simulated missing write read-back");
            }
            return operator.getById(expectedId);
        }).when(unreliable).getById(expectedId);
        UltiTradeTestHelper.setField(trades, "pendingReturns", unreliable);
        trades.cancelTrade(buyer);
        UltiTradeTestHelper.<java.util.concurrent.CompletableFuture<?>>getField(trades, "returnWrites").join();
        assertThat(returning.getState()).isEqualTo(TradeSession.TradeState.CANCELLING);
        assertThat(returning.snapshotStake(offline.getUniqueId())).isEmpty();
        assertThat(TradeUnverifiedUnloadTest.heldItems(trades, returning, offline.getUniqueId())).containsExactly(held);
        assertThat(operator.getById(expectedId)).isNotNull();
        assertThat(reads.get()).isEqualTo(2);

        manager.unregister(module);
        time.advanceTicks(25);

        assertThat(manager.getPluginList()).doesNotContain(module);
        assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        assertThat(trades.getSession(owner.getUniqueId())).isNull();
        assertThat(trades.getSession(partner.getUniqueId())).isNull();
        assertThat(inventoryItems(owner)).containsExactly(stack);
        assertThat(inventoryItems(partner)).containsExactly(partnerStack);
        assertThat(inventoriesAtAudit).containsExactly(List.of(stack), List.of(partnerStack));
        assertThat(ownerReview.isOpen()).isFalse();
        assertThat(partnerReview.isOpen()).isFalse();
        assertThat(owner.getOpenInventory().getTopInventory()).isNull();
        assertThat(partner.getOpenInventory().getTopInventory()).isNull();
        assertThat(audit.getAll()).filteredOn(row -> row.getTradeId().equals(trade.getSessionId().toString()))
                .singleElement().satisfies(row -> {
                    assertThat(row.getStatus()).isEqualTo("CANCELLED");
                    assertThat(row.getCancelReason()).isEqualTo(shutdownReason);
                    assertThat(row.getPlayer1ItemsJson()).isEqualTo(SerializedItemStack.itemsToJson(List.of(stack)));
                    assertThat(row.getPlayer2ItemsJson()).isEqualTo(SerializedItemStack.itemsToJson(List.of(partnerStack)));
                });
        for (var player : List.of(owner, partner)) {
            var messages = new ArrayList<String>();
            for (String message; (message = player.nextMessage()) != null;) {
                messages.add(message);
            }
            assertThat(messages).filteredOn(message -> message.contains(shutdownReason)).hasSize(1);
        }
        assertThat(reads.get()).isEqualTo(3);
        verify(unreliable, times(1)).insert(any(PendingStakeReturn.class));
        assertThat(operator.getAll()).singleElement().satisfies(entry -> {
            assertThat(entry.getId()).isEqualTo(expectedId);
            assertThat(entry.getOwnerUuid()).isEqualTo(offline.getUniqueId().toString());
            assertThat(TradeService.deserializeStacks(entry.getItems())).containsExactly(held);
        });
        assertThat(buyer.getInventory().contains(Material.EMERALD)).isFalse();
    }

    @Test
    void unregisterAuditsTheLastCommittedEditsWithoutAnotherTick(ServerMock server) throws Exception {
        var manager = ((UltiTools) server.getPluginManager().getPlugin("UltiTools")).getPluginManager();
        var module = loadModule(manager);
        var trades = module.getBeanRegistry().getBean(TradeService.class);
        var owner = server.addPlayer("LastEditOwner");
        var partner = server.addPlayer("LastEditPartner");
        var time = new TestTime(server);
        trades.startTrade(owner, partner);
        time.advanceTicks(5);
        var trade = trades.getSession(owner.getUniqueId());
        var audit = module.getDataOperator(TradeLogData.class);
        var original = new ItemStack(Material.DIAMOND, 6);
        var remainder = new ItemStack(Material.DIAMOND, 3);
        var partnerStack = new ItemStack(Material.EMERALD, 4);
        offer(server, owner, original);
        var ownerView = owner.getOpenInventory();
        server.getPluginManager().callEvent(new InventoryClickEvent(ownerView, InventoryType.SlotType.CONTAINER,
                TradeGUI.YOUR_SLOTS[0], ClickType.RIGHT, InventoryAction.PICKUP_HALF));
        assertThat(ownerView.getCursor()).isEqualTo(remainder);
        owner.getInventory().setItem(0, ownerView.getCursor().clone());
        ownerView.setCursor(ItemStack.empty());
        offer(server, partner, partnerStack);
        assertThat(trade.snapshotStake(owner.getUniqueId())).containsExactly(remainder);
        assertThat(trade.snapshotStake(partner.getUniqueId())).containsExactly(partnerStack);

        manager.unregister(module);
        time.advanceTicks(25);

        assertThat(inventoryItems(owner)).containsExactly(original);
        assertThat(inventoryItems(partner)).containsExactly(partnerStack);
        assertThat(audit.getAll()).filteredOn(row -> row.getTradeId().equals(trade.getSessionId().toString()))
                .singleElement().satisfies(row -> {
                    assertThat(row.getPlayer1ItemsJson()).isEqualTo(SerializedItemStack.itemsToJson(List.of(remainder)));
                    assertThat(row.getPlayer2ItemsJson()).isEqualTo(SerializedItemStack.itemsToJson(List.of(partnerStack)));
                });
    }

    private static UltiToolsPlugin loadModule(PluginManager manager) {
        if (manager.getPluginList().stream().noneMatch(UltiTrade.class::isInstance)) {
            assertThat(manager.register(UltiTrade.class)).isTrue();
        }
        return manager.getPluginList().stream().filter(UltiTrade.class::isInstance).findFirst().orElseThrow();
    }

    private static List<ItemStack> inventoryItems(PlayerMock player) {
        return Arrays.stream(player.getInventory().getContents()).filter(Objects::nonNull)
                .filter(item -> !item.getType().isAir()).map(ItemStack::clone).toList();
    }

    private static void offer(ServerMock server, PlayerMock player, ItemStack item) {
        var view = player.getOpenInventory();
        view.setCursor(item.clone());
        server.getPluginManager().callEvent(new InventoryClickEvent(view, InventoryType.SlotType.CONTAINER,
                TradeGUI.YOUR_SLOTS[0], ClickType.LEFT, InventoryAction.PLACE_ALL));
    }
}
