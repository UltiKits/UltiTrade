package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.UltiTrade;
import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.trade.entity.PendingStakeReturn;
import com.ultikits.plugins.trade.gui.TradeGUI;
import com.ultikits.ultitools.UltiTools;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.time.TestTime;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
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

/** An entry left by a crash during the payout names the other trader and the agreed payment (UltiKits/UltiTrade#157). */
@UltiToolsTest(UltiTrade.class)
class TradeInterruptedPayoutTest {
    @Test
    void theHeldEntryTellsWhatWasAgreed(ServerMock server) throws Exception {
        var manager = ((UltiTools) server.getPluginManager().getPlugin("UltiTools")).getPluginManager();
        var module = manager.getPluginList().stream().filter(UltiTrade.class::isInstance).findFirst().orElseThrow();
        var trades = module.getBeanRegistry().getBean(TradeService.class);
        var seller = server.addPlayer("Seller");
        var buyer = server.addPlayer("Buyer");
        var time = new TestTime(server);
        trades.startTrade(seller, buyer);
        time.advanceTicks(5);
        var trade = trades.getSession(seller.getUniqueId());
        var goods = new ItemStack(Material.DIAMOND, 4);
        var view = seller.getOpenInventory();
        view.setCursor(goods.clone());
        server.getPluginManager().callEvent(new InventoryClickEvent(view, InventoryType.SlotType.CONTAINER,
                TradeGUI.YOUR_SLOTS[0], ClickType.LEFT, InventoryAction.PLACE_ALL));
        trade.setMoney(buyer.getUniqueId(), 12345678.9);
        trade.setExp(buyer.getUniqueId(), 30);
        trade.setExp(seller.getUniqueId(), 4);
        var journal = UltiTradeTestHelper.<StakeJournal>getField(trades, "journal");
        PendingReturnJoins.awaitStakes(trade);
        trades.completeTrade(trade);
        journal.pending().join();

        // The process ends here: the payment starts on the next tick, which this server never reaches.
        var restarted = new TradeService();
        UltiTradeTestHelper.setField(restarted, "plugin", module);
        UltiTradeTestHelper.setField(restarted, "config", module.getConfig(TradeConfig.class));
        UltiTradeTestHelper.setField(restarted, "tradeText", trades.getText());
        UltiTradeTestHelper.setField(restarted, "pendingReturns", module.getDataOperator(PendingStakeReturn.class));

        var held = restarted.heldClaims().stream()
                .filter(claim -> claim.getOwnerUuid().equals(buyer.getUniqueId().toString())).toList();
        assertThat(held).singleElement().satisfies(claim -> {
            assertThat(claim.getItems()).isEqualTo("DIAMOND x4");
            assertThat(claim.getTerms()).isEqualTo(
                    new TradeTerms(seller.getUniqueId().toString(), "Seller", 12345678.9, 30, 0, 4));
        });

        // The operator may still release it, and the items are what a version without the terms reads too.
        var row = module.getDataOperator(PendingStakeReturn.class).getById(held.getFirst().getId());
        var stored = new YamlConfiguration();
        stored.loadFromString(row.getAfterDelivery());
        assertThat(stored.getList("items")).isEqualTo(List.of(goods));
        assertThat(restarted.redeliverHeld(row.getId())).isEqualTo(TradeService.HeldResolution.DONE);
        var returning = new PlayerMock(server, "Buyer", buyer.getUniqueId()) {
            @Override
            public void saveData() {
                // The inventory of this object is what the test reads.
            }
        };
        PendingReturnJoins.join(restarted, returning);
        assertThat(returning.getInventory().getContents()).filteredOn(Objects::nonNull).containsExactly(goods);
        assertThat(module.getDataOperator(PendingStakeReturn.class).getById(row.getId())).isNull();
    }

    /** The payment had not begun, so the operator gives the items back to the player who offered them (UltiTrade#173). */
    @Test
    void theOwnerGetsTheOfferBackWhenNobodyHasPaid(ServerMock server) throws Exception {
        var manager = ((UltiTools) server.getPluginManager().getPlugin("UltiTools")).getPluginManager();
        var module = manager.getPluginList().stream().filter(UltiTrade.class::isInstance).findFirst().orElseThrow();
        var trades = module.getBeanRegistry().getBean(TradeService.class);
        var store = module.getDataOperator(PendingStakeReturn.class);
        var seller = server.addPlayer("ReturnSeller");
        var buyer = server.addPlayer("ReturnBuyer");
        var time = new TestTime(server);
        trades.startTrade(seller, buyer);
        time.advanceTicks(5);
        var trade = trades.getSession(seller.getUniqueId());
        var goods = new ItemStack(Material.DIAMOND, 4);
        var view = seller.getOpenInventory();
        view.setCursor(goods.clone());
        server.getPluginManager().callEvent(new InventoryClickEvent(view, InventoryType.SlotType.CONTAINER,
                TradeGUI.YOUR_SLOTS[0], ClickType.LEFT, InventoryAction.PLACE_ALL));
        trade.setMoney(buyer.getUniqueId(), 100);
        PendingReturnJoins.awaitStakes(trade);
        trades.completeTrade(trade);
        UltiTradeTestHelper.<StakeJournal>getField(trades, "journal").pending().join();

        // The process ends here: the payment starts on the next tick, which this server never reaches.
        var restarted = new TradeService();
        UltiTradeTestHelper.setField(restarted, "plugin", module);
        UltiTradeTestHelper.setField(restarted, "config", module.getConfig(TradeConfig.class));
        UltiTradeTestHelper.setField(restarted, "tradeText", trades.getText());
        UltiTradeTestHelper.setField(restarted, "pendingReturns", store);
        var held = restarted.heldClaims().stream()
                .filter(claim -> claim.getOwnerUuid().equals(buyer.getUniqueId().toString())).toList();
        assertThat(held).singleElement().satisfies(claim -> {
            assertThat(claim.getOriginalOwnerUuid()).isEqualTo(seller.getUniqueId().toString());
            assertThat(claim.getOriginalOwnerName()).isEqualTo("ReturnSeller");
        });

        assertThat(restarted.returnHeld(held.getFirst().getId())).isEqualTo(TradeService.HeldResolution.DONE);

        for (var player : List.of(seller, buyer)) {
            var returning = new PlayerMock(server, player.getName(), player.getUniqueId()) {
                @Override
                public void saveData() {
                    // The inventory of this object is what the test reads.
                }
            };
            PendingReturnJoins.join(restarted, returning);
            PendingReturnJoins.join(restarted, returning);
            assertThat(returning.getInventory().getContents()).as(player.getName()).filteredOn(Objects::nonNull)
                    .containsExactlyElementsOf(player == seller ? List.of(goods) : List.of());
        }
        assertThat(store.getById(held.getFirst().getId())).isNull();
    }

    /** Entries that 4.0.0 left, and those of an ordinary hand-over, hold the items only. */
    @Test
    void anEntryWithoutTermsIsListedAsBefore(ServerMock server) {
        var manager = ((UltiTools) server.getPluginManager().getPlugin("UltiTools")).getPluginManager();
        var module = manager.getPluginList().stream().filter(UltiTrade.class::isInstance).findFirst().orElseThrow();
        var store = module.getDataOperator(PendingStakeReturn.class);
        var owner = server.addPlayer("Owner");
        var yaml = new YamlConfiguration();
        yaml.set("items", List.of(new ItemStack(Material.DIAMOND, 3)));
        var row = new PendingStakeReturn();
        row.setId("stake_old_" + owner.getUniqueId());
        row.setOwnerUuid(owner.getUniqueId().toString());
        row.setItems("");
        row.setAfterDelivery(yaml.saveToString());
        row.setDeliveryToken("claimed|" + java.util.UUID.randomUUID() + "|1000|old-server");
        store.insert(row);
        try {
            var held = module.getBeanRegistry().getBean(TradeService.class).heldClaims().stream()
                    .filter(claim -> claim.getOwnerUuid().equals(row.getOwnerUuid())).toList();
            assertThat(held).singleElement().satisfies(claim -> {
                assertThat(claim.getItems()).isEqualTo("DIAMOND x3");
                assertThat(claim.getServer()).isEqualTo("old-server");
                assertThat(claim.getTerms()).isNull();
            });
        } finally {
            store.delById(row.getId());
        }
    }
}
