package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.UltiTrade;
import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.trade.entity.PendingStakeReturn;
import com.ultikits.plugins.trade.gui.TradeGUI;
import com.ultikits.ultitools.UltiTools;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.time.TestTime;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(UltiTrade.class)
class TradeCrashRecoveryTest {
    @Test
    void aFreshServiceReturnsTheWindowOfferOnceWithoutCancellation(ServerMock server) throws Exception {
        var manager = ((UltiTools) server.getPluginManager().getPlugin("UltiTools")).getPluginManager();
        var module = manager.getPluginList().stream().filter(UltiTrade.class::isInstance).findFirst().orElseThrow();
        var original = module.getBeanRegistry().getBean(TradeService.class);
        var owner = server.addPlayer("ReturningTrader");
        var partner = server.addPlayer("OtherTrader");
        var time = new TestTime(server);
        original.startTrade(owner, partner);
        time.advanceTicks(5);
        var offer = new ItemStack(Material.EMERALD, 7);
        offer.lore(List.of(Component.text("Lost session")));
        var view = owner.getOpenInventory();
        view.setCursor(offer.clone());
        server.getPluginManager().callEvent(new InventoryClickEvent(view, InventoryType.SlotType.CONTAINER,
                TradeGUI.YOUR_SLOTS[0], ClickType.LEFT, InventoryAction.PLACE_ALL));
        var trade = original.getSession(owner.getUniqueId());
        assertThat(trade.snapshotStake(owner.getUniqueId())).containsExactly(offer);
        for (int i = 0; i < 500 && trade.confirmationSecondsRemaining() > 0; i++) {
            Thread.sleep(10);
        }
        assertThat(trade.confirmationSecondsRemaining()).isZero();
        UltiTradeTestHelper.<StakeJournal>getField(original, "journal").pending().join();

        // Start from the same store without stopping, cancelling or copying the original session.
        var restarted = new TradeService();
        UltiTradeTestHelper.setField(restarted, "plugin", module);
        UltiTradeTestHelper.setField(restarted, "config", module.getConfig(TradeConfig.class));
        UltiTradeTestHelper.setField(restarted, "tradeText", original.getText());
        restarted.init();
        assertThat(restarted.getSession(owner.getUniqueId())).isNull();
        // A join before the recovery has ended is only noted; the released row can be read a little earlier.
        UltiTradeTestHelper.<StakeJournal>getField(restarted, "journal").pending().join();
        assertThat(module.getDataOperator(PendingStakeReturn.class).getAll())
                .filteredOn(row -> row.getOwnerUuid().equals(owner.getUniqueId().toString()))
                .singleElement().extracting(PendingStakeReturn::getDeliveryToken).isNull();
        var returning = new PlayerMock(server, owner.getName(), owner.getUniqueId()) {
            @Override public void saveData() { }
        };
        PendingReturnJoins.join(restarted, returning);
        assertThat(returning.getInventory().getContents()).filteredOn(Objects::nonNull).containsExactly(offer);
        PendingReturnJoins.join(restarted, returning);
        assertThat(returning.getInventory().getContents()).filteredOn(Objects::nonNull).containsExactly(offer);
    }
}
