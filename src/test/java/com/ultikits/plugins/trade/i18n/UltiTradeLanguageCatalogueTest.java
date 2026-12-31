package com.ultikits.plugins.trade.i18n;

import com.ultikits.plugins.trade.commands.TradeCommand;
import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.trade.text.TradeKeys;
import com.ultikits.ultitools.annotations.ConfigEntry;
import com.ultikits.ultitools.annotations.command.CmdExecutor;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class UltiTradeLanguageCatalogueTest {
    private static final List<String> NEW_KEYS = List.of(
            "trade.review.money", "trade.review.exp", "trade.review.empty", "trade.review.open_failed",
            "trade.gui.confirm_countdown", "trade.input.offer_changed",
            "trade.input.money_title", "trade.input.exp_title", "trade.input.partner", "trade.input.limit",
            "trade.input.offered", "trade.input.available", "trade.input.unknown",
            "trade.input.money_label", "trade.input.exp_label",
            "trade.input.unsupported", "trade.input.timed_out", "trade.cancel.reason_player_died",
            "trade.cancel.reason_stake_save", "trade.pending.recovered",
            "trade.pending.list_terms", "trade.message.pending_return_waiting", "trade.log.settings_load_failed",
            "trade.settings.loading", "trade.command.help.status_loading", "trade.log.settings_unfinished",
            "trade.log.settings_work_broken", "trade.pending.list_offered", "trade.pending.list_decide",
            "trade.pending.returned", "trade.pending.not_settlement", "trade.pending.owner_unknown",
            "trade.log.pending_return_returned", "trade.command.help.pending");

    @Test
    void outgoingNetNamesTheRecipientInBothLanguages() {
        assertThat(CatalogueText.catalogue("en").get("trade.confirm.you_give")).contains("You give", "net to partner");
        assertThat(CatalogueText.catalogue("zh").get("trade.confirm.you_give")).contains("你将给出", "对方税后实收");
    }

    @Test
    void deathNamesThePlayerInBothLanguages() {
        assertThat(CatalogueText.entries("en")).containsEntry("cancel_reason_player_died", "{PLAYER} died");
        assertThat(CatalogueText.entries("zh")).containsEntry("cancel_reason_player_died", "{PLAYER} 死亡了");
    }

    @Test
    void bothCataloguesContainExactlyTheRegisteredKeys() {
        var keys = TradeKeys.all().values();
        assertThat(keys).hasSize(251 - REMOVED_REVIEW_KEYS.size() + NEW_KEYS.size()).containsAll(NEW_KEYS).doesNotHaveDuplicates()
                .allMatch(key -> key.matches("trade\\.[a-z0-9_.]+"));
        for (String locale : List.of("en", "zh")) {
            assertThat(CatalogueText.catalogue(locale).keySet()).containsExactlyInAnyOrderElementsOf(keys);
        }
        assertThat(CatalogueText.catalogue("en").values()).noneMatch(I18nSourceScanner::containsCjk);
    }

    @Test
    void onlyRetiredMessagesAreUnreferenced() throws Exception {
        var literals = I18nSourceScanner.scanMainSources(I18nSourceScanner.moduleRoot()).stream()
                .filter(source -> !source.path.endsWith("/TradeKeys.java"))
                .flatMap(source -> source.literals.stream())
                .map(literal -> literal.value)
                .collect(Collectors.toSet());
        assertThat(literals).contains("trade_enabled", "{trade.config.comment.request_timeout}");
        var unreferenced = TradeKeys.all().entrySet().stream()
                .filter(entry -> !literals.contains(entry.getKey()) && !literals.contains(entry.getValue())
                        && !literals.contains("{" + entry.getValue() + "}"))
                .map(java.util.Map.Entry::getKey)
                .toList();
        assertThat(unreferenced).containsExactlyInAnyOrder(
                "log_config_default_save_failed", "input_cancel", "trade_ended", "cancel_reason_reload_window_failed",
                "log_success_particle_missing", "log_fail_particle_missing", "log_cleanup_not_scheduled",
                "item_flags", "item_enchantments", "item_details", "item_custom_model");
    }

    @Test
    void annotationKeysExistInBothCatalogues() {
        var annotations = Arrays.stream(TradeConfig.class.getDeclaredFields())
                .map(field -> field.getAnnotation(ConfigEntry.class)).filter(java.util.Objects::nonNull).toList();
        assertThat(annotations).hasSizeGreaterThan(20);
        var entries = CatalogueText.catalogue("en");
        assertThat(entries).containsKey(TradeCommand.class.getAnnotation(CmdExecutor.class).description());
        for (ConfigEntry annotation : annotations) {
            assertThat(annotation.comment()).matches("\\{trade\\.config\\.comment\\.[a-z0-9_]+}");
            assertThat(entries).containsKey(annotation.comment().substring(1, annotation.comment().length() - 1));
        }
    }

    private static final Set<String> REMOVED_REVIEW_KEYS = Set.of(
            "trade.confirm.exp_amount", "trade.confirm.their_money", "trade.gui.your_items",
            "trade.confirm.button_lore", "trade.confirm.item_marker", "trade.confirm.their_exp",
            "trade.confirm.amount", "trade.confirm.back_lore", "trade.confirm.your_exp",
            "trade.confirm.needed", "trade.confirm.more_items", "trade.confirm.your_money",
            "trade.confirm.more_items_lore", "trade.confirm.back_note", "trade.gui.their_items",
            "trade.confirm.other_receives_after_tax", "trade.confirm.button_warning");

    private static final Set<String> STORAGE_RESULT_UNKNOWN = Set.of("trade.settings.not_saved",
            "trade.pending.resolve_failed", "trade.log.pending_return_resolve_failed");

    /** Reworded after the migration (UltiKits/UltiTrade#156, #158, #159, #160). The table keeps the old text. */
    private static final Set<String> REWORDED = Set.of("trade.input.money_prompt", "trade.input.exp_prompt",
            "trade.gui.title", "trade.confirm.title", "trade.confirm.back_button", "trade.confirm.you_give",
            "trade.input.exp_current", "trade.confirm.threshold", "trade.config.comment.confirm_threshold",
            "trade.config.comment.enable_trade_log", "trade.log.pending_return_saved",
            "trade.log.pending_return_delivered", "trade.message.pending_return_partial",
            "trade.message.pending_return_retry", "trade.message.pending_return_held",
            "trade.message.pending_return_delivered");

    @Test
    void theAmountFormDoesNotSendPlayersToTheChat() {
        for (String locale : List.of("en", "zh")) {
            var texts = CatalogueText.catalogue(locale);
            for (String key : List.of("trade.input.money_prompt", "trade.input.exp_prompt")) {
                assertThat(texts.get(key)).as("%s %s", locale, key).doesNotContain("聊天").doesNotContainIgnoringCase("chat");
            }
        }
    }

    /** The second confirmation opens at the threshold itself. */
    @Test
    void theThresholdTextsIncludeTheThreshold() {
        for (String key : List.of("trade.confirm.threshold", "trade.config.comment.confirm_threshold")) {
            assertThat(CatalogueText.catalogue("en").get(key)).as(key).contains("at or above");
            assertThat(CatalogueText.catalogue("zh").get(key)).as(key).contains("达到或超过");
        }
    }

    /** {@code enable-trade-log} does not decide whether a trade counts. */
    @Test
    void theTradeLogCommentSaysThatStatisticsAreCountedAnyway() {
        assertThat(CatalogueText.catalogue("en").get("trade.config.comment.enable_trade_log")).contains("statistics");
        assertThat(CatalogueText.catalogue("zh").get("trade.config.comment.enable_trade_log")).contains("统计");
    }

    /** The items of a completed trade can be kept too, when they do not fit and may not drop. */
    @Test
    void theTextsAboutKeptItemsDoNotSayThatTheTradeWasCancelled() {
        for (String key : REWORDED) {
            assertThat(CatalogueText.catalogue("en").get(key)).as(key).doesNotContainIgnoringCase("cancelled");
            assertThat(CatalogueText.catalogue("zh").get(key)).as(key).doesNotContain("取消");
        }
    }

    @Test
    void eachMigrationRowKeepsTheOriginalTextAndNamedPlaceholders() throws Exception {
        var keys = new HashSet<>(TradeKeys.all().values());
        keys.removeAll(NEW_KEYS);
        keys.addAll(REMOVED_REVIEW_KEYS);
        assertThat(keys).hasSize(251);
        var en = CatalogueText.catalogue("en");
        var zh = CatalogueText.catalogue("zh");
        var rows = Pattern.compile("^\\| `(trade\\.[a-z0-9_.]+)` \\| .*? \\| `(.*)` \\| `(.*)` \\|$");
        for (String line : Files.readAllLines(Path.of("docs/migration-6x-to-7x.md"))) {
            var row = rows.matcher(line);
            if (row.matches()) {
                assertThat(keys.remove(row.group(1))).as(row.group(1)).isTrue();
                if (REMOVED_REVIEW_KEYS.contains(row.group(1))) continue;
                // The historical warning directs operators to retired files. RemovedConfigKeysTest
                // checks the new guidance in both locales against the current catalogues.
                if (row.group(1).equals("trade.removed.key_reason_moved")) {
                    assertThat(zh.get(row.group(1))).contains("<entry>");
                    assertThat(en.get(row.group(1))).contains("<entry>");
                    continue;
                }
                // Reworded after the migration: a write that times out may still be stored, so these no longer
                // say that nothing was changed. TradePendingCommandTest checks the new wording.
                if (STORAGE_RESULT_UNKNOWN.contains(row.group(1))) {
                    if (row.group(2).contains("{ID}")) {
                        assertThat(zh.get(row.group(1))).contains("<id>");
                        assertThat(en.get(row.group(1))).contains("<id>");
                    }
                    continue;
                }
                // Reworded after the migration: a failed look-up is also repeated while the player is online.
                if (row.group(1).equals("trade.log.pending_return_lookup_failed")) {
                    assertThat(zh.get(row.group(1))).contains("<player>", "在线期间");
                    assertThat(en.get(row.group(1))).contains("<player>", "while the player is online");
                    continue;
                }
                // Reworded after the migration: only the owner can pick up what drops.
                if (row.group(1).equals("trade.log.pending_return_save_failed")) {
                    String[] names = {"<player>", "<count>", "<location>", "<items>"};
                    assertThat(zh.get(row.group(1))).contains(names).contains("只有该玩家能捡");
                    assertThat(en.get(row.group(1))).contains(names).contains("only that player can pick them up");
                    continue;
                }
                if (REWORDED.contains(row.group(1))) {
                    Pattern.compile("\\{([A-Z_]+)}").matcher(row.group(2)).results()
                            .map(name -> "<" + name.group(1).toLowerCase(Locale.ROOT) + ">").forEach(name -> {
                                assertThat(zh.get(row.group(1))).contains(name);
                                assertThat(en.get(row.group(1))).contains(name);
                            });
                    continue;
                }
                assertSameRendering(row.group(1), row.group(2), zh.get(row.group(1)));
                assertSameRendering(row.group(1), row.group(3), en.get(row.group(1)));
            }
        }
        assertThat(keys).isEmpty();
    }

    private static void assertSameRendering(String key, String old, String modern) {
        var mini = MiniMessage.miniMessage();
        var legacy = LegacyComponentSerializer.legacyAmpersand();
        var args = TagResolver.builder();
        Pattern.compile("\\{([A-Z_]+)}").matcher(old).results().map(match -> match.group(1)).distinct().forEach(name ->
                args.resolver(Placeholder.unparsed(name.toLowerCase(Locale.ROOT), "{" + name + "}")));
        var original = legacy.deserialize(old.replace("\\|", "|"));
        Component rendered = mini.deserialize(modern, args.build());
        if (key.equals("trade.item.durability")) {
            rendered = Component.empty().color(NamedTextColor.GRAY).append(rendered);
        }
        assertThat(legacy.serialize(rendered)).as(old).isEqualTo(legacy.serialize(original));
    }
}
