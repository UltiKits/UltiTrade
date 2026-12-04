package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.UltiTrade;
import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.trade.entity.PendingStakeReturn;
import com.ultikits.plugins.trade.entity.TradeLogData;
import com.ultikits.plugins.trade.entity.TradeSession;
import com.ultikits.plugins.trade.gui.TradeConfirmPage;
import com.ultikits.plugins.trade.gui.TradeGUI;
import com.ultikits.ultitools.UltiTools;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import com.ultikits.ultitools.testkit.time.TestTime;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@UltiToolsTest(value = UltiTrade.class, config = @ConfigOverride(module = UltiTrade.class,
        entity = TradeConfig.class, key = "confirm-threshold", value = "1"))
class TradeManagedUnloadTest {
    @Autowired
    private TradeService trades;

    @Test
    @SuppressWarnings("unchecked")
    void unregisterReturnsUnviewedStakeExactlyOnceThroughTheFramework(ServerMock server) throws Exception {
        var clock = new AtomicLong(System.nanoTime());
        UltiTradeTestHelper.setField(trades, "nanoTime", (LongSupplier) clock::get);
        var owner = server.addPlayer("StakeOwner");
        var partner = server.addPlayer("StakePartner");
        var time = new TestTime(server);
        trades.startTrade(owner, partner);
        time.advanceTicks(5);
        var trade = trades.getSession(owner.getUniqueId());
        var stack = new ItemStack(Material.PURPLE_SHULKER_BOX, 1);
        offer(server, owner, stack);
        trade.setExp(owner.getUniqueId(), 1);
        clock.addAndGet(Duration.ofSeconds(3).toNanos());
        time.advanceTicks(5);
        trades.confirmTrade(owner);
        trades.confirmTrade(partner);
        time.advanceTicks(5);
        var ownerReview = owner.getOpenInventory();
        var partnerReview = partner.getOpenInventory();
        assertThat(ownerReview.getTopInventory().getSize()).isEqualTo(TradeConfirmPage.SIZE);
        assertThat(partnerReview.getTopInventory().getSize()).isEqualTo(TradeConfirmPage.SIZE);
        assertThat(trade.snapshotStake(owner.getUniqueId())).containsExactly(stack);
        assertThat(owner.getInventory().contains(Material.PURPLE_SHULKER_BOX)).isFalse();

        var manager = ((UltiTools) server.getPluginManager().getPlugin("UltiTools")).getPluginManager();
        var module = manager.getPluginList().stream().filter(UltiTrade.class::isInstance).findFirst().orElseThrow();
        var audit = module.getDataOperator(TradeLogData.class);
        var shutdownReason = trades.getText().log(trades.getText().text("cancel_reason_shutdown"));
        var operator = module.getDataOperator(PendingStakeReturn.class);
        var buyer = server.addPlayer("StillHere");
        var offline = server.addPlayer("WentOffline");
        var held = new ItemStack(Material.EMERALD, 5);
        trades.startTrade(buyer, offline);
        time.advanceTicks(5);
        var returning = trades.getSession(offline.getUniqueId());
        offer(server, offline, held);
        time.advanceTicks(3);
        server.getPlayerList().disconnectPlayer(offline);
        assertThat(server.getPlayer(offline.getUniqueId())).isNull();
        var reads = new AtomicInteger();
        String expectedId = returning.getSessionId() + ":" + offline.getUniqueId();
        DataOperator<PendingStakeReturn> unreliable = mock(DataOperator.class, delegatesTo(operator));
        doAnswer(invocation -> {
            if (reads.incrementAndGet() == 2) {
                throw new IllegalStateException("simulated missing write read-back");
            }
            return operator.getById(expectedId);
        }).when(unreliable).getById(expectedId);
        UltiTradeTestHelper.setField(trades, "pendingReturns", unreliable);
        trades.cancelTrade(buyer);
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
        assertThat(Arrays.stream(owner.getInventory().getContents()).filter(Objects::nonNull)
                .filter(item -> !item.getType().isAir())).containsExactly(stack);
        assertThat(partner.getInventory().contains(Material.PURPLE_SHULKER_BOX)).isFalse();
        assertThat(owner.getOpenInventory()).isNotSameAs(ownerReview);
        assertThat(partner.getOpenInventory()).isNotSameAs(partnerReview);
        assertThat(owner.getOpenInventory().getTopInventory()).isNull();
        assertThat(partner.getOpenInventory().getTopInventory()).isNull();
        assertThat(audit.getAll()).filteredOn(row -> row.getTradeId().equals(trade.getSessionId().toString()))
                .singleElement().satisfies(row -> {
                    assertThat(row.getStatus()).isEqualTo("CANCELLED");
                    assertThat(row.getCancelReason()).isEqualTo(shutdownReason);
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

    private static void offer(ServerMock server, PlayerMock player, ItemStack item) {
        var view = player.getOpenInventory();
        view.setCursor(item.clone());
        server.getPluginManager().callEvent(new InventoryClickEvent(view, InventoryType.SlotType.CONTAINER,
                TradeGUI.YOUR_SLOTS[0], ClickType.LEFT, InventoryAction.PLACE_ALL));
    }
}
