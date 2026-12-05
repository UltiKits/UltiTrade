package com.ultikits.plugins.trade.i18n;

import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.text.TradeKeys;
import com.ultikits.plugins.trade.text.TradeText;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.MessageKey;
import com.ultikits.ultitools.text.Text;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

public final class CatalogueText {
    private static final Pattern TAG = Pattern.compile("(?<!\\\\)<([a-z_]+)>");
    private static final Set<String> ARGUMENTS = Set.of(
            "amount", "count", "currency", "current", "days", "entry", "error", "file", "framework",
            "id", "items", "key", "location", "max", "name", "other_uuid", "other", "owner", "players",
            "player", "rate", "reason", "recipient", "seconds", "server", "status", "time", "uuid");
    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final LegacyComponentSerializer AMPERSAND = LegacyComponentSerializer.legacyAmpersand();
    private static final LegacyComponentSerializer SECTION = LegacyComponentSerializer.legacySection();

    private CatalogueText() {
    }

    public static Map<String, String> catalogue(String code) {
        var stream = Objects.requireNonNull(CatalogueText.class.getResourceAsStream("/messages/" + code + ".yml"));
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return new Yaml().load(reader);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read the " + code + " catalogue", e);
        }
    }

    public static Map<String, String> entries(String code) {
        Map<String, String> raw = catalogue(code);
        Map<String, String> templates = new LinkedHashMap<>();
        TradeKeys.all().forEach((old, key) -> {
            String value = Objects.requireNonNull(raw.get(key), key);
            TagResolver.Builder args = TagResolver.builder();
            TAG.matcher(value).results().map(match -> match.group(1)).distinct().forEach(name -> {
                if (ARGUMENTS.contains(name)) {
                    args.resolver(Placeholder.unparsed(name, "{" + name.toUpperCase(Locale.ROOT) + "}"));
                }
            });
            templates.put(old, AMPERSAND.serialize(MINI.deserialize(value, args.build())));
        });
        return templates;
    }

    public static String text(String code, String key) {
        return Objects.requireNonNull(entries(code).get(key), key);
    }

    public static void install(Object target, String code) {
        try {
            UltiTradeTestHelper.setField(target, "tradeText", renderer(code));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot install the catalogue fixture", e);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Legacy logic tests capture Bukkit string sends; framework delivery is tested separately with testkit. */
    public static TradeText renderer(String code) {
        Map<String, String> catalogue = catalogue(code);
        return new TradeText(null) {
            @Override
            public Text text(String legacyName, Arg... args) {
                return Text.of(MessageKey.of("ultitrade", TradeKeys.key(legacyName)), args);
            }

            @Override
            public Component render(Audience audience, Text text) {
                if (text instanceof Text.Literal literal) {
                    return literal.component();
                }
                Text.Translated translation = (Text.Translated) text;
                TagResolver.Builder tags = TagResolver.builder();
                for (Arg arg : translation.args()) {
                    if (arg instanceof Arg.Unparsed unparsed) {
                        tags.resolver(Placeholder.unparsed(arg.name(), unparsed.value()));
                    } else if (arg instanceof Arg.Localized localized) {
                        tags.resolver(Placeholder.component(arg.name(), render(audience, localized.value())));
                    }
                }
                return MINI.deserialize(Objects.requireNonNull(catalogue.get(translation.key().path())), tags.build());
            }

            @Override
            public void send(Audience audience, Text text) {
                ((CommandSender) audience).sendMessage(SECTION.serialize(render(audience, text)));
            }
        };
    }
}
