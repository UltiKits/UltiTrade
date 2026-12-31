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
import static org.mockito.Mockito.*;

@DisplayName("TradeConfirmPage Tests")
class TradeConfirmPageTest {

    private TradeService tradeService;
    private TradeConfig config;
    private TradeSession session;
    private Player player1;
    private Player player2;
    private UUID uuid1;
    private UUID uuid2;

    @BeforeEach
    void setUp() throws Exception {
        UltiTradeTestHelper.setUp();

        tradeService = mock(TradeService.class);
        com.ultikits.plugins.trade.i18n.TradeSeams.speak(tradeService, "zh");
        config = UltiTradeTestHelper.createDefaultConfig();
        when(tradeService.getConfig()).thenReturn(config);

        uuid1 = UUID.randomUUID();
        uuid2 = UUID.randomUUID();
        player1 = UltiTradeTestHelper.createMockPlayer("Player1", uuid1);
        player2 = UltiTradeTestHelper.createMockPlayer("Player2", uuid2);

        session = new TradeSession(player1, player2);

        org.bukkit.Server server = Bukkit.getServer();
        when(server.getPlayer(uuid1)).thenReturn(player1);
        when(server.getPlayer(uuid2)).thenReturn(player2);
    }

    @AfterEach
    void tearDown() throws Exception {
        UltiTradeTestHelper.tearDown();
    }


    @Test
    @ResourceLock(Resources.LOCALE)
    void reviewUsesSettlementNetForBothPlayers() {
        doCallRealMethod().when(Bukkit.getServer()).getItemFactory();
        com.ultikits.plugins.trade.i18n.TradeSeams.speak(tradeService, "en");
        when(config.getTradeTax()).thenReturn(0.10);
        session.setMoney(uuid1, 10001.55);

        Locale previous = Locale.getDefault(Locale.Category.FORMAT);
        try {
            Locale.setDefault(Locale.Category.FORMAT, Locale.US);
            var sender = new TradeConfirmPage(tradeService, session, player1);
            var receiver = new TradeConfirmPage(tradeService, session, player2);

            assertThat(receiver.totals(uuid1).getFirst()).contains("10001.55", "9001.39");
            assertThat(sender.totals(uuid1)).isEqualTo(receiver.totals(uuid1));
        } finally {
            Locale.setDefault(Locale.Category.FORMAT, previous);
        }
    }

    @Test
    void countDoesNotOverwriteEitherSidesThirdPreview() {
        for (int index = 0; index < 5; index++) {
            session.setItem(uuid1, index, new ItemStack(Material.DIAMOND, index + 1));
            session.setItem(uuid2, index, new ItemStack(Material.EMERALD, index + 1));
        }
        var review = new TradeConfirmPage(tradeService, session, player1);
        for (int index = 0; index < 5; index++) {
            assertThat(review.details(uuid1).get(index)).endsWith((index + 1) + " × diamond");
            assertThat(review.details(uuid2).get(index)).endsWith((index + 1) + " × emerald");
        }
        assertThat(review.page(100).fallback()).isEqualTo(review.page(2).fallback());
        assertThat(review.page(-10).fallback()).isEqualTo(review.page(0).fallback());
    }

    @Test
    void bothSidesKeepTheirOriginalNamesLoreAndAmounts() {
        doCallRealMethod().when(Bukkit.getServer()).getItemFactory();
        var stake = new ItemStack(Material.DIAMOND, 2);
        var meta = stake.getItemMeta();
        meta.displayName(net.kyori.adventure.text.Component.text("<green>Named"));
        stake.setItemMeta(meta);
        session.setItem(uuid1, 0, stake);
        session.setItem(uuid2, 0, stake.clone());
        var review = new TradeConfirmPage(tradeService, session, player1);
        assertThat(review.details(uuid1)).containsExactly("#1 2 × diamond", "#1 <green>Named");
        assertThat(review.details(uuid2)).isEqualTo(review.details(uuid1));
        assertThat(stake.getItemMeta().hasLore()).isFalse();
    }
}
