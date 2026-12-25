package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.placeholderapi.trade.TradePlaceholderExpansion;
import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.commands.TradeCommand;
import com.ultikits.plugins.trade.entity.PlayerTradeSettings;
import com.ultikits.plugins.trade.i18n.CatalogueText;
import com.ultikits.plugins.trade.testsupport.SharedSqliteDatabase;
import com.ultikits.plugins.trade.testsupport.SilentDatabase;
import com.ultikits.ultitools.interfaces.DataOperator;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

/**
 * No command, trade request or placeholder asks the database on the server thread (UltiKits/UltiTrade#154), and a
 * player without stored settings is read once (UltiKits/UltiTrade#155). Everything here goes through what a player or
 * another plugin can reach, so it also runs against the code before the fix.
 */
@Timeout(60)
class TradeSettingsWhileDatabaseSilentTest {

    @TempDir
    Path dir;

    private SilentDatabase database;
    private DataOperator<PlayerTradeSettings> table;
    private TradeLogService logs;
    private TradeService trades;
    private TradeCommand command;
    private TradePlaceholderExpansion placeholders;
    private Player alice;
    private Player bob;
    private final List<String> toldAlice = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        UltiTradeTestHelper.setUp();
        Thread serverThread = Thread.currentThread();
        doAnswer(call -> Thread.currentThread() == serverThread).when(Bukkit.getServer()).isPrimaryThread();
        database = new SilentDatabase();
        table = SharedSqliteDatabase.in(dir).openAs(PlayerTradeSettings.class);
        logs = new TradeLogService();
        UltiTradeTestHelper.setField(logs, "plugin", UltiTradeTestHelper.getMockPlugin());
        UltiTradeTestHelper.setField(logs, "config", UltiTradeTestHelper.createDefaultConfig());
        UltiTradeTestHelper.setField(logs, "settingsOperator", database.over(table));
        UltiTradeTestHelper.setField(logs, "scheduler", database.scheduler);
        CatalogueText.install(logs, "en");
        var config = UltiTradeTestHelper.createDefaultConfig();
        when(config.isEnableSounds()).thenReturn(false);
        when(config.isEnableBossbar()).thenReturn(false);
        when(config.isEnableClickableButtons()).thenReturn(false);
        when(config.isAllowCrossWorld()).thenReturn(true);
        trades = new TradeService();
        UltiTradeTestHelper.setField(trades, "plugin", UltiTradeTestHelper.getMockPlugin());
        UltiTradeTestHelper.setField(trades, "config", config);
        UltiTradeTestHelper.setField(trades, "logService", logs);
        CatalogueText.install(trades, "en");
        command = new TradeCommand(CatalogueText.renderer("en"), trades, logs);
        placeholders = new TradePlaceholderExpansion(trades, logs);

        alice = online("Alice");
        bob = online("Bob");
        doAnswer(call -> toldAlice.add(call.getArgument(0))).when(alice).sendMessage(anyString());
    }

    @AfterEach
    void tearDown() throws Exception {
        database.answer();
        UltiTradeTestHelper.tearDown();
    }

    private static Player online(String name) {
        UUID uuid = UUID.randomUUID();
        Player player = UltiTradeTestHelper.createMockPlayer(name, uuid);
        doReturn(player).when(Bukkit.getServer()).getPlayer(uuid);
        doReturn(player).when(Bukkit.getServer()).getPlayerExact(name);
        return player;
    }

    private void bothJoin() throws InterruptedException {
        logs.playerJoined(alice);
        logs.playerJoined(bob);
        database.answer();
        assertThat(database.callsOnServerThread).hasValue(0);
    }

    private PlayerTradeSettings stored(Player player) {
        return table.getAll().stream().filter(row -> row.getPlayerUuid().equals(player.getUniqueId().toString()))
                .findFirst().orElseThrow();
    }

    private void store(Player player, java.util.function.Consumer<PlayerTradeSettings> settings) {
        PlayerTradeSettings row = new PlayerTradeSettings(player.getUniqueId(), player.getName());
        row.setId(player.getUniqueId().toString());
        settings.accept(row);
        table.insert(row);
    }

    private static String plain(String message) {
        return message.replaceAll("§.", "");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "toggle|Trade disabled!",
        "block|Added Bob to your trade blacklist!",
        "unblock|Bob is not in your blacklist!"
    })
    void aSettingsCommandWaitsForTheDatabaseInTheBackground(String name, String reply) throws Exception {
        bothJoin();
        database.stopAnswering();

        switch (name) {
            case "toggle" -> command.toggle(alice);
            case "block" -> command.blockPlayer(alice, "Bob");
            default -> command.unblockPlayer(alice, "Bob");
        }
        database.tick();

        assertThat(database.callsOnServerThread).as("calls on the server thread").hasValue(0);
        assertThat(toldAlice).as("nothing is claimed before the database confirmed it").isEmpty();
        database.answer();
        assertThat(plain(toldAlice.getFirst())).isEqualTo(reply);
    }

    @Test
    void changesTakeEffectInTheOrderTheyWereAskedFor() throws Exception {
        bothJoin();
        database.stopAnswering();
        command.toggle(alice);
        command.blockPlayer(alice, "Bob");
        command.toggle(alice);
        command.unblockPlayer(alice, "Bob");
        command.toggle(alice);
        database.answer();

        assertThat(toldAlice.stream().map(TradeSettingsWhileDatabaseSilentTest::plain)
                .filter(line -> !line.startsWith("Players in the") && !line.contains("can no longer")).toList())
                .containsSubsequence("Trade disabled!", "Added Bob to your trade blacklist!", "Trade enabled!",
                        "Removed Bob from your trade blacklist!", "Trade disabled!");
        assertThat(stored(alice).isTradeEnabled()).isFalse();
        assertThat(stored(alice).getBlockedPlayers()).isEmpty();
        assertThat(logs.isTradeEnabled(alice.getUniqueId())).as("held here as stored").isFalse();
        assertThat(database.callsOnServerThread).hasValue(0);
    }

    @Test
    void aTradeRequestIsRefusedUntilBothPlayersSettingsAreKnown() throws Exception {
        store(bob, row -> row.blockPlayer(alice.getUniqueId().toString()));
        database.stopAnswering();
        logs.playerJoined(alice);
        logs.playerJoined(bob);

        assertThat(trades.sendRequest(alice, bob)).as("a block that is not known yet is not passed over").isFalse();
        assertThat(database.callsOnServerThread).hasValue(0);
        assertThat(toldAlice.stream().map(TradeSettingsWhileDatabaseSilentTest::plain))
                .containsExactly("Trade settings are still being loaded. Please try again in a moment.");

        toldAlice.clear();
        database.answer();
        assertThat(trades.sendRequest(alice, bob)).as("Bob blocked Alice").isFalse();
        assertThat(toldAlice).singleElement().asString().doesNotContain("still being loaded");
        assertThat(database.callsOnServerThread).hasValue(0);
    }

    @Test
    void thePlaceholdersOfUnknownSettingsAreEmpty() throws Exception {
        store(alice, row -> {
            row.setTradeEnabled(false);
            row.setTotalTrades(7);
        });
        database.stopAnswering();
        logs.playerJoined(alice);

        for (String name : List.of("total_trades", "total_money", "total_exp", "trade_enabled", "trade_enabled_display",
                "last_trade_time", "last_trade_ago", "blocked_count")) {
            assertThat(placeholders.onRequest(alice, name)).as(name).isEmpty();
        }
        assertThat(placeholders.onRequest(alice, "is_trading")).as("known without the database").isEqualTo("false");
        assertThat(placeholders.onRequest(alice, "no_such_placeholder")).isNull();
        assertThat(database.callsOnServerThread).hasValue(0);

        database.answer();
        assertThat(placeholders.onRequest(alice, "total_trades")).isEqualTo("7");
        assertThat(placeholders.onRequest(alice, "trade_enabled")).isEqualTo("false");
        assertThat(database.callsOnServerThread).hasValue(0);
    }

    @Test
    void aPlayerWithoutStoredSettingsIsReadOnce() throws Exception {
        logs.playerJoined(alice);
        database.answer();
        int atTheJoin = database.reads.get();
        assertThat(atTheJoin).isEqualTo(1);

        for (int refresh = 0; refresh < 20; refresh++) {
            assertThat(placeholders.onRequest(alice, "total_trades")).isEqualTo("0");
            assertThat(placeholders.onRequest(alice, "trade_enabled")).isEqualTo("true");
            assertThat(placeholders.onRequest(alice, "is_trading")).isEqualTo("false");
        }
        database.answer();
        assertThat(database.reads).hasValue(atTheJoin);

        command.toggle(alice);
        database.answer();
        assertThat(placeholders.onRequest(alice, "trade_enabled")).as("their first change is shown").isEqualTo("false");
    }

    @Test
    void settingsMadeOnAnotherServerAreReadAtTheNextJoin() throws Exception {
        logs.playerJoined(alice);
        database.answer();
        assertThat(placeholders.onRequest(alice, "trade_enabled")).isEqualTo("true");

        logs.playerQuit(alice.getUniqueId());
        store(alice, row -> row.setTradeEnabled(false));
        logs.playerJoined(alice);
        database.answer();
        assertThat(placeholders.onRequest(alice, "trade_enabled")).isEqualTo("false");
    }

    @Test
    void theHelpDoesNotWaitForTheStatusItShows() throws Exception {
        store(alice, row -> row.setTradeEnabled(false));
        database.stopAnswering();
        logs.playerJoined(alice);

        command.help(alice);
        assertThat(database.callsOnServerThread).hasValue(0);
        assertThat(plain(toldAlice.getLast())).isEqualTo("Trade status: still loading");

        database.answer();
        command.help(alice);
        assertThat(plain(toldAlice.getLast())).isEqualTo("Trade status: disabled");
    }
}
