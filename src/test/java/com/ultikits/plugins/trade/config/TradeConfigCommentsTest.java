package com.ultikits.plugins.trade.config;

import com.ultikits.plugins.trade.UltiTrade;
import com.ultikits.plugins.trade.i18n.CatalogueText;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.ConfigEntry;
import com.ultikits.ultitools.testkit.UltiToolsTest;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * UltiKits/UltiTrade#51: under {@code language: en} a fresh install writes {@code config/trade.yml} with
 * English comments. Every comment that used to be Chinese is now one {@code {key}} token that the framework
 * resolves through this module's catalogue (UltiTools-Reborn#542), in the server's language.
 * <p>
 * These cases load the real {@link TradeConfig} through the framework's own {@code init} against the module's
 * real catalogues, so a token whose key is missing, misspelt or empty in a catalogue shows up as the token
 * itself in the file, which is what the assertions below look for.
 */
@UltiToolsTest(UltiTrade.class)
@DisplayName("config/trade.yml comments follow the server language (UltiKits/UltiTrade#51)")
class TradeConfigCommentsTest {

    /** The settings whose comments were Chinese: the adoption's scope, counted at master 17e5a6e. */
    private static final int TOKEN_COMMENTS = 26;

    @Autowired
    private UltiTrade module;

    private byte[] originalConfig;

    @BeforeEach
    void snapshotFixture() throws IOException {
        originalConfig = Files.readAllBytes(file().toPath());
    }

    @AfterEach
    void restoreFixture() throws IOException {
        Files.write(file().toPath(), originalConfig);
    }

    /** Every {@code @ConfigEntry} of the entity: path -> declared comment. */
    private static Map<String, String> declaredComments() {
        Map<String, String> comments = new LinkedHashMap<>();
        for (Field f : TradeConfig.class.getDeclaredFields()) {
            ConfigEntry entry = f.getAnnotation(ConfigEntry.class);
            if (entry != null) {
                comments.put(entry.path(), entry.comment());
            }
        }
        return comments;
    }

    private static boolean isToken(String comment) {
        return comment.trim().matches("\\{[^{}]+}");
    }

    private static String keyOf(String token) {
        String trimmed = token.trim();
        return trimmed.substring(1, trimmed.length() - 1);
    }

    private static boolean containsHan(String text) {
        return text.codePoints().anyMatch(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN
                || (cp >= 0x3000 && cp <= 0x303F) || (cp >= 0xFF00 && cp <= 0xFFEF));
    }

    private File file() {
        return new File(framework().getDataFolder(), "pluginConfig/UltiTrade/" + TradeConfig.CONFIG_FILE);
    }

    private YamlConfiguration fileOnDisk() throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().parseComments(true);
        yaml.load(file());
        return yaml;
    }

    private static JavaPlugin framework() {
        return (JavaPlugin) Bukkit.getPluginManager().getPlugin("UltiTools");
    }

    private UltiTrade plugin(String language) {
        framework().getConfig().set("fallback-language", language);
        return module;
    }

    /** Loads (and, on a fresh folder, writes) the configuration file as the framework does at module start. */
    private static TradeConfig load(UltiToolsPlugin plugin) throws IOException {
        TradeConfig config = new TradeConfig();
        config.init(plugin);
        return config;
    }

    private void assertCommentsIn(String language) throws Exception {
        YamlConfiguration yaml = fileOnDisk();
        int checked = 0;
        for (Map.Entry<String, String> e : declaredComments().entrySet()) {
            if (!isToken(e.getValue())) {
                continue;
            }
            String expected = CatalogueText.catalogue(language).get(keyOf(e.getValue()));
            assertThat(yaml.getComments(e.getKey())).as("comment of " + e.getKey() + " under " + language)
                    .containsExactly(expected);
            checked++;
        }
        assertThat(checked).isEqualTo(TOKEN_COMMENTS);
    }

    @Test
    @DisplayName("control: the entity declares twenty-six token comments, and none of its comments is Chinese")
    void twentySixTokensAndNoChineseComment() {
        Map<String, String> comments = declaredComments();
        int tokens = 0;
        for (Map.Entry<String, String> e : comments.entrySet()) {
            if (isToken(e.getValue())) {
                tokens++;
            }
            assertThat(containsHan(e.getValue())).as("the comment of " + e.getKey()).isFalse();
        }
        assertThat(comments).hasSize(TOKEN_COMMENTS);
        assertThat(tokens).isEqualTo(TOKEN_COMMENTS);
    }

    @Test
    @DisplayName("a fresh install under language: en writes every one of the twenty-six comments in English")
    void freshInstallWritesEnglishComments() throws Exception {
        load(plugin("en"));

        assertCommentsIn("en");
        for (String line : Files.readAllLines(file().toPath(), StandardCharsets.UTF_8)) {
            if (line.trim().startsWith("#")) {
                assertThat(containsHan(line)).as("a comment line under en holds no Chinese: " + line).isFalse();
                assertThat(line).as("no unresolved token is left in the file").doesNotContain("{trade.config.comment.");
            }
        }
    }

    @Test
    @DisplayName("a fresh install under language: zh writes every one of the twenty-six comments in Chinese")
    void freshInstallWritesChineseComments() throws Exception {
        load(plugin("zh"));

        assertCommentsIn("zh");
    }

    @Test
    @DisplayName("server-name ships empty and an operator's value is kept as written (UltiKits/UltiTrade#95)")
    void serverNameShipsEmptyAndKeepsOperatorValue() throws Exception {
        UltiTrade plugin = plugin("en");
        TradeConfig fresh = load(plugin);
        assertThat(fresh.getServerName()).as("empty keeps the folder label").isEmpty();
        String original = new String(Files.readAllBytes(file().toPath()), StandardCharsets.UTF_8);
        assertThat(fileOnDisk().isSet("server-name")).isTrue();
        assertThat(fileOnDisk().getString("server-name")).isEmpty();

        String edited = original.replace(fileLine(original, "server-name:"), "server-name: lobby-1");
        Files.write(file().toPath(), edited.getBytes(StandardCharsets.UTF_8));
        TradeConfig config = load(plugin);
        config.save();

        assertThat(config.getServerName()).isEqualTo("lobby-1");
        assertThat(new String(Files.readAllBytes(file().toPath()), StandardCharsets.UTF_8))
                .as("the operator's file is not rewritten").isEqualTo(edited);
    }

    private static String fileLine(String text, String prefix) {
        for (String line : text.split("\n")) {
            if (line.startsWith(prefix)) {
                return line;
            }
        }
        throw new AssertionError("no line starting with " + prefix);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {0, 1, 120, 600})
    @DisplayName("The window limit accepts its boundaries and never overwrites an operator's value or legacy key")
    void windowLifetimeKeepsOperatorValues(int seconds) throws Exception {
        UltiTrade plugin = plugin("en");
        load(plugin);
        String original = new String(Files.readAllBytes(file().toPath()), StandardCharsets.UTF_8);
        assertThat(original).contains("window-timeout: 0");
        byte[] edited = (original.replace("window-timeout: 0", "window-timeout: " + seconds)
                + "trade-timeout: 77\n").getBytes(StandardCharsets.UTF_8);
        Files.write(file().toPath(), edited);

        TradeConfig config = load(plugin);
        config.save();

        assertThat(config.getWindowTimeout()).isEqualTo(seconds);
        assertThat(Files.readAllBytes(file().toPath())).isEqualTo(edited);
        assertThat(fileOnDisk().getInt("trade-timeout")).isEqualTo(77);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {-1, 601})
    @DisplayName("An out-of-range window lifetime is refused without repairing the operator's file")
    void invalidWindowLifetimeDoesNotRewriteFile(int seconds) throws Exception {
        UltiTrade plugin = plugin("en");
        load(plugin);
        String original = new String(Files.readAllBytes(file().toPath()), StandardCharsets.UTF_8);
        byte[] edited = original.replace("window-timeout: 0", "window-timeout: " + seconds)
                .getBytes(StandardCharsets.UTF_8);
        Files.write(file().toPath(), edited);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> load(plugin))
                .isInstanceOf(com.ultikits.ultitools.exceptions.ConfigurationException.class)
                .hasMessageContaining("windowTimeout");
        assertThat(Files.readAllBytes(file().toPath())).isEqualTo(edited);
    }

    @Test
    @DisplayName("an upgraded file written with the old Chinese comments gets English ones at the next start, keeps its values, and then stays byte-identical")
    void upgradedFileSwitchesToTheServerLanguageAndKeepsValues() throws Exception {
        // The file the previous release wrote: the old Chinese comments, and an operator's edited values.
        YamlConfiguration old = new YamlConfiguration();
        old.options().parseComments(true);
        old.set("request-timeout", 45);
        old.setComments("request-timeout", Collections.singletonList("交易请求超时时间（秒）"));
        old.set("trade-tax", 0.25);
        old.setComments("trade-tax", Collections.singletonList("金币交易税率（0-1之间，0为不收税）"));
        Files.createDirectories(file().getParentFile().toPath());
        old.save(file());
        UltiTrade plugin = plugin("en");

        TradeConfig first = load(plugin);

        assertThat(first.getRequestTimeout()).as("an operator's value is untouched").isEqualTo(45);
        assertThat(first.getTradeTax()).isEqualTo(0.25);
        assertThat(fileOnDisk().getComments("request-timeout"))
                .containsExactly(CatalogueText.catalogue("en").get(keyOf(declaredComments().get("request-timeout"))));
        assertCommentsIn("en");
        byte[] afterFirstStart = Files.readAllBytes(file().toPath());

        load(plugin);

        assertThat(Files.readAllBytes(file().toPath())).as("the second start rewrites nothing").isEqualTo(afterFirstStart);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
            "enable-trade-log, 'Enable trade logging', false",
            "enable-trade-log, '启用交易日志记录', false",
            "confirm-threshold, 'Large trade confirmation threshold (money or experience above this value needs a second confirmation)', 25.0",
            "confirm-threshold, '大额交易确认阈值（金币或经验超过此值需二次确认）', 25.0"})
    @DisplayName("a comment an earlier version wrote with an older wording is replaced; the value, and a comment the operator changed, are kept (UltiKits/UltiTrade#158, #159)")
    void rewordedCommentReplacesTheOldWordingOnly(String key, String oldWording, String value) throws Exception {
        UltiTrade plugin = plugin("en");
        String expected = CatalogueText.catalogue("en").get(keyOf(declaredComments().get(key)));
        assertThat(expected).as("control: the wording changed").isNotEqualTo(oldWording);
        Files.createDirectories(file().getParentFile().toPath());

        Files.writeString(file().toPath(), "# " + oldWording + "\n" + key + ": " + value + "\n");
        load(plugin);
        assertThat(fileOnDisk().getComments(key)).containsExactly(expected);
        assertThat(fileOnDisk().getString(key)).isEqualTo(value);

        Files.writeString(file().toPath(), "# " + oldWording + "!\n" + key + ": " + value + "\n");
        load(plugin);
        assertThat(fileOnDisk().getComments(key)).containsExactly(oldWording + "!");
        assertThat(fileOnDisk().getString(key)).isEqualTo(value);
    }
}
