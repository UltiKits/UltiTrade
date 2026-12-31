package com.ultikits.plugins.trade.gui;

import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.trade.entity.TradeSession;
import com.ultikits.plugins.trade.service.TradeService;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("TradeGUI Tests")
class TradeGUITest {

    private TradeService tradeService;
    private TradeConfig config;
    private TradeSession session;
    private Player player1;
    private Player player2;
    private UUID uuid1;
    private UUID uuid2;
    private TradeGUI gui;

    @BeforeEach
    void setUp() throws Exception {
        UltiTradeTestHelper.setUp();

        tradeService = mock(TradeService.class);
        com.ultikits.plugins.trade.i18n.TradeSeams.speak(tradeService, "zh");
        config = UltiTradeTestHelper.createDefaultConfig();
        when(tradeService.getConfig()).thenReturn(config);
        when(tradeService.hasEconomy()).thenReturn(true);

        uuid1 = UUID.randomUUID();
        uuid2 = UUID.randomUUID();
        player1 = UltiTradeTestHelper.createMockPlayer("Player1", uuid1);
        player2 = UltiTradeTestHelper.createMockPlayer("Player2", uuid2);

        session = new TradeSession(player1, player2);

        org.bukkit.Server server = Bukkit.getServer();
        when(server.getPlayer(uuid1)).thenReturn(player1);
        when(server.getPlayer(uuid2)).thenReturn(player2);

        gui = new TradeGUI(tradeService, session, player1);
    }

    @Test
    void summaryAndControlsLeaveNoOpenFooterSlots() {
        assertThat(gui.item(49).getType()).isEqualTo(Material.PAPER);
        assertThat(gui.item(53).getType()).isEqualTo(Material.EMERALD);
        assertThat(gui.item(39).getType()).isEqualTo(Material.CLOCK);
        assertThat(gui.item(41).getType()).isEqualTo(Material.CLOCK);
        for (int i = 36; i < 54; i++) assertThat(gui.item(i)).isNotNull();
        session.setConfirmed(uuid2, true);
        gui.updateControls();
        assertThat(gui.item(41).getType()).isEqualTo(Material.WRITTEN_BOOK);
    }

    @Test
    void defaultScreenColorsAndTitleWidths() {
        for (var locale : java.util.List.of("en", "zh")) {
            var messages = com.ultikits.plugins.trade.i18n.CatalogueText.catalogue(locale);
            for (String key : java.util.List.of("trade.gui.title")) {
                String title = messages.get(key);
                assertThat(title).startsWith("<#243651>").contains("<player>");
                String fixed = title.replace("<#243651>", "").replace("<player>", "");
                // Conservative advances for Latin and CJK, plus 16 widest legal username characters.
                assertThat(fixed.chars().map(c -> c > 127 ? 9 : c == 32 ? 4 : 6).sum() + 16 * 6).isLessThanOrEqualTo(160);
            }
            for (String key : java.util.List.of("money_prompt", "exp_prompt", "exp_current")) {
                assertThat(messages.get("trade.input." + key)).startsWith("<white>");
            }
            assertThat(messages.get("trade.confirm.title")).startsWith("<white>");
        }
    }

    @AfterEach
    void tearDown() throws Exception {
        UltiTradeTestHelper.tearDown();
    }



    @Nested
    @DisplayName("Update")
    class Update {

        @Test
        @DisplayName("update should not throw for empty session")
        void updateEmpty() {
            // Should not throw
            gui.updateControls();
        }

        @Test
        @DisplayName("update should not throw with items in session")
        void updateWithItems() {
            session.setItem(uuid1, 0, new ItemStack(Material.DIAMOND, 10));
            session.setItem(uuid2, 0, new ItemStack(Material.GOLD_INGOT, 5));

            // Should not throw
            gui.updateControls();
        }

        @Test
        @DisplayName("update should not throw with money set")
        void updateWithMoney() {
            session.setMoney(uuid1, 100.0);
            session.setMoney(uuid2, 200.0);

            gui.updateControls();
        }

        @Test
        @DisplayName("update should not throw with exp set")
        void updateWithExp() {
            when(tradeService.getTotalExperience(player1)).thenReturn(500);
            session.setExp(uuid1, 100);
            session.setExp(uuid2, 200);

            gui.updateControls();
        }

        @Test
        @DisplayName("update should handle economy disabled")
        void updateEconomyDisabled() {
            when(tradeService.hasEconomy()).thenReturn(false);

            gui.updateControls();
        }

        @Test
        @DisplayName("update should handle exp trade disabled")
        void updateExpDisabled() {
            when(config.isEnableExpTrade()).thenReturn(false);

            gui.updateControls();
        }

        @Test
        @DisplayName("update should handle confirmed state")
        void updateWithConfirmation() {
            session.setConfirmed(uuid1, true);

            gui.updateControls();
        }

        @Test
        @DisplayName("update should handle both confirmed")
        void updateBothConfirmed() {
            session.setConfirmed(uuid1, true);
            session.setConfirmed(uuid2, true);

            gui.updateControls();
        }

        @Test
        @ResourceLock(Resources.LOCALE)
        void moneyUsesDecimalPointsWithGermanLocale() {
            doCallRealMethod().when(Bukkit.getServer()).getItemFactory();
            com.ultikits.plugins.trade.i18n.TradeSeams.speak(tradeService, "en");
            when(config.getTradeTax()).thenReturn(0.25);
            session.setMoney(uuid1, 5.0);
            session.setMoney(uuid2, 10.0);

            Locale previous = Locale.getDefault(Locale.Category.FORMAT);
            try {
                Locale.setDefault(Locale.Category.FORMAT, Locale.GERMANY);
                gui.updateControls();
                var review = new TradeConfirmPage(tradeService, session, player1);

                var incoming = gui.item(TradeGUI.THEIR_MONEY_SLOT).getItemMeta();
                assertThat(incoming.getLore()).extracting(ChatColor::stripColor)
                        .contains("Tax: 2.50", "You receive: 7.50");
                assertThat(ChatColor.stripColor(incoming.getDisplayName())).endsWith("10.00");
                assertThat(gui.item(TradeGUI.YOUR_MONEY_SLOT).getItemMeta().getLore())
                        .extracting(ChatColor::stripColor).contains("Tax: 1.25", "They receive: 3.75");
                assertThat(review.totals(uuid2).getFirst()).contains("10.00", "2.50", "7.50");
            } finally {
                Locale.setDefault(Locale.Category.FORMAT, previous);
            }
        }

        @Test
        void incomingMoneyShowsZeroReceivedAtFullTax() {
            doCallRealMethod().when(Bukkit.getServer()).getItemFactory();
            com.ultikits.plugins.trade.i18n.TradeSeams.speak(tradeService, "en");
            when(config.getTradeTax()).thenReturn(1.0);
            session.setMoney(uuid2, 10.0);

            gui.updateControls();

            assertThat(gui.item(TradeGUI.THEIR_MONEY_SLOT).getItemMeta().getLore())
                    .extracting(ChatColor::stripColor)
                    .contains("Tax: 10.00", "You receive: 0.00");
        }

        @Test
        void incomingExperienceUsesThePartnersOfferAndFloorsTax() {
            doCallRealMethod().when(Bukkit.getServer()).getItemFactory();
            com.ultikits.plugins.trade.i18n.TradeSeams.speak(tradeService, "en");
            when(config.getExpTaxRate()).thenReturn(0.29);
            session.setExp(uuid1, 100);
            session.setExp(uuid2, 50);

            gui.updateControls();

            assertThat(gui.item(TradeGUI.THEIR_EXP_SLOT).getItemMeta().getLore())
                    .extracting(ChatColor::stripColor)
                    .contains("Tax: 14", "You receive: 36");
        }

        @Test
        @DisplayName("update should handle tax display")
        void updateWithTax() {
            when(config.getTradeTax()).thenReturn(0.1);
            when(config.getExpTaxRate()).thenReturn(0.05);
            session.setMoney(uuid1, 100.0);
            session.setExp(uuid1, 50);

            gui.updateControls();
        }
    }

    @Nested
    @DisplayName("Static Constants")
    class StaticConstants {

        @Test
        @DisplayName("YOUR_SLOTS should have 16 slots")
        void yourSlotsLength() {
            assertThat(TradeGUI.YOUR_SLOTS).hasSize(16);
        }

        @Test
        @DisplayName("THEIR_SLOTS should have 16 slots")
        void theirSlotsLength() {
            assertThat(TradeGUI.THEIR_SLOTS).hasSize(16);
        }

        @Test
        @DisplayName("SEPARATOR_SLOTS should have 5 slots")
        void separatorSlotsLength() {
            assertThat(TradeGUI.SEPARATOR_SLOTS).hasSize(5);
        }

        @Test
        @DisplayName("Slot constants should have expected values")
        void slotConstants() {
            assertThat(TradeGUI.CONFIRM_SLOT).isEqualTo(53);
            assertThat(TradeGUI.CANCEL_SLOT).isEqualTo(45);
            assertThat(TradeGUI.YOUR_MONEY_SLOT).isEqualTo(36);
            assertThat(TradeGUI.THEIR_MONEY_SLOT).isEqualTo(44);
            assertThat(TradeGUI.YOUR_EXP_SLOT).isEqualTo(37);
            assertThat(TradeGUI.THEIR_EXP_SLOT).isEqualTo(43);
            assertThat(TradeGUI.YOUR_STATUS_SLOT).isEqualTo(39);
            assertThat(TradeGUI.THEIR_STATUS_SLOT).isEqualTo(41);
        }
    }

}
