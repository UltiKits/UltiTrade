package com.ultikits.plugins.trade.text;

import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.Service;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.util.regex.Pattern;

@Service
public class TradeText {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .hexColors().useUnusualXRepeatedCharacterHexFormat().build();
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();
    private static final Pattern CONFIG_COLOR = Pattern.compile("&([0-9a-fk-orx])", Pattern.CASE_INSENSITIVE);

    private final Messages messages;

    @Autowired
    public TradeText(Messages messages) {
        this.messages = messages;
    }

    public static Arg arg(String name, Object value) {
        return Arg.string(name, String.valueOf(value));
    }

    public Text text(String legacyName, Arg... args) {
        String key = TradeKeys.key(legacyName);
        return messages == null ? Text.plain(legacyName) : Text.of(messages.key(key), args);
    }

    public Component render(Audience audience, Text text) {
        return text instanceof Text.Literal literal ? literal.component() : messages.render(text, audience);
    }

    public Component render(Audience audience, String legacyName, Arg... args) {
        return render(audience, text(legacyName, args));
    }

    public void send(Audience audience, Text text) {
        if (messages == null) {
            audience.sendMessage(render(audience, text));
        } else {
            messages.send(audience, text);
        }
    }

    public void send(Audience audience, String legacyName, Arg... args) {
        send(audience, text(legacyName, args));
    }

    public String log(String legacyName, Arg... args) {
        return log(text(legacyName, args));
    }

    public String log(Text text) {
        return plain(Audience.empty(), text);
    }

    public String plain(Audience audience, Text text) {
        return PLAIN.serialize(render(audience, text));
    }

    public String legacy(Audience audience, String legacyName, Arg... args) {
        return legacy(audience, text(legacyName, args));
    }

    public String legacy(Audience audience, Text text) {
        return LEGACY.serialize(render(audience, text));
    }

    public Text configured(String legacyName, String value) {
        return TradeKeys.isConfigDefault(legacyName, value) ? text(legacyName) : Text.literal(configText(value));
    }

    public Text configured(String legacyName, String value, String playerName) {
        return TradeKeys.isConfigDefault(legacyName, value)
                ? text(legacyName, arg("player", playerName))
                : Text.literal(configText(value.replace("{PLAYER}", playerName)));
    }

    public Text cancellation(Audience audience, String value, Text reason) {
        Text message = configured("trade_cancelled", value);
        if (reason == null) {
            return message;
        }
        Component suffix = Component.text(" (").append(render(audience, reason)).append(Component.text(")"));
        Component base = render(audience, message);
        return Text.literal(appendInLastStyle(base, suffix));
    }

    private static Component appendInLastStyle(Component base, Component suffix) {
        var children = base.children();
        if (children.isEmpty()) {
            return base.append(suffix);
        }
        var updated = new java.util.ArrayList<>(children);
        updated.set(updated.size() - 1, appendInLastStyle(updated.getLast(), suffix));
        return base.children(updated);
    }

    private static Component configText(String value) {
        boolean mixedCodes = value.indexOf(LegacyComponentSerializer.SECTION_CHAR) >= 0 || value.contains("&#");
        char prefix = mixedCodes ? LegacyComponentSerializer.SECTION_CHAR : LegacyComponentSerializer.AMPERSAND_CHAR;
        String normalized = CONFIG_COLOR.matcher(value).replaceAll(match ->
                String.valueOf(prefix) + Character.toLowerCase(match.group(1).charAt(0)));
        return (mixedCodes ? LEGACY : LegacyComponentSerializer.legacyAmpersand()).deserialize(normalized);
    }
}
