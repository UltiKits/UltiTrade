package com.ultikits.plugins.trade.i18n;

import com.ultikits.plugins.trade.UltiTrade;
import com.ultikits.plugins.trade.commands.TradeCommand;
import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.trade.service.TradeService;
import com.ultikits.plugins.trade.text.TradeKeys;
import com.ultikits.plugins.trade.text.TradeText;
import com.ultikits.plugins.trade.testsupport.SettingsOf;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import com.ultikits.ultitools.testkit.text.MessageAssertions;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentIteratorType;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(value = UltiTrade.class, config = @ConfigOverride(module = UltiTrade.class,
        entity = TradeConfig.class, key = "messages.request-sent", value = "'&bCustom message for {PLAYER} <red>'"))
class TradeMessagesTest {
    @Autowired
    private UltiTrade module;
    @Autowired
    private Messages messages;
    @Autowired
    private TradeText tradeText;
    @Autowired
    private TradeCommand command;
    @Autowired
    private TradeService trades;
    @Autowired
    private TradeConfig config;

    @BeforeEach
    void useClientLanguages() {
        framework().getConfig().set("language", "auto");
        framework().getConfig().set("fallback-language", "en");
    }

    @Test
    void commandReplyUsesTheRecipientLanguageAndDoesNotParseTheInput(ServerMock server) {
        PlayerMock en = player(server, Locale.ENGLISH);
        PlayerMock zh = player(server, Locale.SIMPLIFIED_CHINESE);
        String unknownName = "<red>missing";
        command.sendRequest(en, unknownName);
        command.sendRequest(zh, unknownName);
        MessageAssertions assertions = new MessageAssertions(messages);
        assertions.assertMessage(en, messages.key("trade.player.not_found"), Arg.string("player", unknownName));
        assertions.assertMessage(zh, messages.key("trade.player.not_found"), Arg.string("player", unknownName));
        var plain = PlainTextComponentSerializer.plainText();
        assertThat(plain.serialize(tradeText.render(en, "player_not_found", TradeText.arg("player", unknownName))))
                .isEqualTo("Player <red>missing is not online!");
        assertThat(plain.serialize(tradeText.render(zh, "player_not_found", TradeText.arg("player", unknownName))))
                .isEqualTo("玩家 <red>missing 不在线！");
    }

    @Test
    void bothHistoricalDefaultsAndMissingValuesTranslateWithoutChangingConfig(ServerMock server) {
        PlayerMock en = player(server, Locale.ENGLISH);
        PlayerMock zh = player(server, Locale.SIMPLIFIED_CHINESE);
        for (String key : List.of("gui_title", "message_request_sent", "message_request_received", "request_timeout",
                "trade_complete", "trade_cancelled", "message_trade_disabled", "message_player_blocked")) {
            boolean playerArgument = CatalogueText.text("en", key).contains("{PLAYER}");
            Arg[] args = playerArgument ? new Arg[] {Arg.string("player", "Alex")} : new Arg[0];
            MessageAssertions assertions = new MessageAssertions(messages);
            for (String previous : new String[] {null,
                    key.equals("gui_title") ? "&6Trade with {PLAYER}" : CatalogueText.text("en", key),
                    key.equals("gui_title") ? "&6与 {PLAYER} 交易" : CatalogueText.text("zh", key)}) {
                Text text = playerArgument ? tradeText.configured(key, previous, "Alex") : tradeText.configured(key, previous);
                assertThat(text).as(key).isInstanceOf(Text.Translated.class);
                tradeText.send(en, text);
                tradeText.send(zh, text);
                assertions.assertMessage(en, messages.key(TradeKeys.key(key)), args);
                assertions.assertMessage(zh, messages.key(TradeKeys.key(key)), args);
            }
        }
        assertThat(config.getGuiTitle()).isEqualTo("&6与 {PLAYER} 交易");
    }

    @Test
    void reloadLeavesCustomValuesOnDiskAndUsesLegacyColorsAndPlaceholder(ServerMock server) {
        var file = Path.of(framework().getDataFolder().getPath(), "pluginConfig/UltiTrade/", TradeConfig.CONFIG_FILE).toFile();
        String original = "&bCustom message for {PLAYER} <red>";
        assertThat(YamlConfiguration.loadConfiguration(file).getString("messages.request-sent")).isEqualTo(original);
        module.reloadWithReport();
        assertThat(YamlConfiguration.loadConfiguration(file).getString("messages.request-sent")).isEqualTo(original);
        assertThat(module.getConfig(TradeConfig.class).getRequestSentMessage()).isEqualTo(original);
        PlayerMock zh = player(server, Locale.SIMPLIFIED_CHINESE);
        tradeText.send(zh, tradeText.configured("message_request_sent", original, "Alex"));
        assertThat(zh.nextComponentMessage()).isEqualTo(Component.text("Custom message for Alex <red>", NamedTextColor.AQUA));
    }

    @Test
    void customTradeTitleKeepsItsColorAndPartner() {
        Text title = tradeText.configured("gui_title", "&bDeal with {PLAYER}", "Alex");
        assertThat(tradeText.render(net.kyori.adventure.audience.Audience.empty(), title))
                .isEqualTo(Component.text("Deal with Alex", NamedTextColor.AQUA));
    }

    @ParameterizedTest
    @ValueSource(strings = {"&BMixed &ccases", "&X&1&2&3&4&5&6Legacy RGB", "&AMixed \u00a7bcodes", "&fLiteral &#123456"})
    void customConfigurationKeepsTheLegacyColorInterpretation(String value) {
        var expected = LegacyComponentSerializer.legacySection()
                .deserialize(org.bukkit.ChatColor.translateAlternateColorCodes('&', value));
        assertThat(tradeText.render(net.kyori.adventure.audience.Audience.empty(), tradeText.configured("gui_title", value)))
                .isEqualTo(expected);
    }

    @Test
    void removedConfigWarningRendersKeyAndNestedReasonInTheFallbackLanguage() {
        Text reason = tradeText.text("removed_key_reason_trade_timeout");
        assertThat(tradeText.log("removed_key_warning", TradeText.arg("file", "trade.yml"),
                TradeText.arg("key", "trade-timeout"), Arg.text("reason", reason)))
                .startsWith("trade.yml still contains 'trade-timeout',")
                .contains(tradeText.log(reason))
                .endsWith("Delete the key from the file to silence this warning.");
    }

    @Test
    void clickableRequestRetainsButtonCommandsAndLocalizedHoverText(ServerMock server) throws Exception {
        PlayerMock requester = server.addPlayer("Alex");
        PlayerMock receiver = player(server, Locale.SIMPLIFIED_CHINESE);
        SettingsOf.awaitRead(server, trades.getLogService(), requester, receiver);
        assertThat(trades.sendRequest(requester, receiver)).isTrue();

        Component message = receiver.nextComponentMessage();
        var plain = PlainTextComponentSerializer.plainText();
        assertThat(plain.serialize(message)).isEqualTo("Alex 请求与你交易！ [接受] [拒绝]");
        var buttons = new LinkedHashMap<ClickEvent, String>();
        for (Component part : message.iterable(ComponentIteratorType.DEPTH_FIRST)) {
            if (part.clickEvent() != null) {
                assertThat(part.hoverEvent().action()).isEqualTo(HoverEvent.Action.SHOW_TEXT);
                buttons.put(part.clickEvent(), plain.serialize((Component) part.hoverEvent().value()));
            }
        }
        assertThat(buttons).containsEntry(ClickEvent.runCommand("/trade accept"), "点击接受交易请求")
                .containsEntry(ClickEvent.runCommand("/trade deny"), "点击拒绝交易请求").hasSize(2);
    }

    private static JavaPlugin framework() {
        return (JavaPlugin) Bukkit.getPluginManager().getPlugin("UltiTools");
    }

    private static PlayerMock player(ServerMock server, Locale locale) {
        PlayerMock player = server.addPlayer();
        player.setLocale(locale);
        while (player.nextComponentMessage() != null) {
            continue;
        }
        return player;
    }
}
