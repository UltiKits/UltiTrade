package com.ultikits.plugins.trade.config;

import static com.ultikits.plugins.trade.text.TradeText.arg;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

import com.ultikits.plugins.trade.text.TradeKeys;
import com.ultikits.plugins.trade.text.TradeText;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Reports configuration keys this module no longer reads but which are still sitting in the
 * operator's own {@code config/trade.yml}.
 * <p>
 * Deleting a key from {@link TradeConfig} stops the framework writing it into a fresh file, but it
 * does nothing to the files already on disk: the framework only ever writes a declared default for a
 * key that is <em>missing</em>, so an existing install keeps the key, keeps whatever value the
 * operator gave it, and gets no indication that the value means nothing. This class is that
 * indication -- one warning per leftover key that still has a value (see
 * {@link #warnAboutLeftovers}), naming the module, the file and the key, and saying where the
 * setting went.
 *
 * @author wisdomme
 * @version 1.0.0
 */
public final class RemovedConfigKeys {

    /**
     * Every key removed from {@code config/trade.yml}, mapped to the language-file entry that now
     * carries the reply it described, or to {@code null} when nothing replaces it. Insertion order is
     * the order the warnings are emitted in. The guidance text itself lives in the language file, so it
     * follows the server's language setting (UltiKits/UltiTrade#16); {@link #reasonFor} is what reads
     * it.
     */
    private static final Map<String, String> REMOVED;

    static {
        Map<String, String> removed = new LinkedHashMap<String, String>();
        removed.put("trade-timeout", null);
        removed.put("messages.toggle-on", "trade_toggle_on");
        removed.put("messages.toggle-off", "trade_toggle_off");
        removed.put("messages.block-success", "block_success");
        removed.put("messages.unblock-success", "unblock_success");
        removed.put("messages.already-blocked", "already_blocked");
        removed.put("messages.not-blocked", "not_blocked");
        REMOVED = Collections.unmodifiableMap(removed);
    }

    private RemovedConfigKeys() {
        // Utility class
    }

    /**
     * The guidance printed for {@code removedKey}, in the server's language. Every removed key has its
     * own case, so a key added to {@link #REMOVED} without guidance fails loudly rather than printing
     * someone else's.
     */
    private static String reasonFor(String removedKey, TradeText tradeText) {
        switch (removedKey) {
            case "trade-timeout":
                return tradeText.log("removed_key_reason_trade_timeout");
            case "messages.toggle-on":
            case "messages.toggle-off":
            case "messages.block-success":
            case "messages.unblock-success":
            case "messages.already-blocked":
            case "messages.not-blocked":
                return tradeText.log("removed_key_reason_moved", arg("entry", TradeKeys.key(REMOVED.get(removedKey))));
            default:
                throw new IllegalStateException("No guidance for removed key " + removedKey);
        }
    }

    /**
     * The keys this class knows about, in the order it reports them.
     *
     * @return an unmodifiable map of removed key path to the language-file entry that now carries its
     *         reply, or {@code null} when nothing replaces it
     */
    public static Map<String, String> removedKeys() {
        return REMOVED;
    }

    /**
     * Emit one warning per removed key that is still present, with a value, in the operator's
     * configuration file.
     * <p>
     * A key left with no value ({@code trade-timeout:} or {@code trade-timeout: ~}) is not reported:
     * Bukkit's YAML loader drops a null-valued key, so it reads back exactly as if it were absent. It
     * carries no setting for the operator to lose, and the framework never writes one.
     * <p>
     * Silent when the file is absent or unreadable -- there is then nothing to report and nothing to
     * be sure of. A parse failure is deliberately not reported here: the framework's own config
     * loading already fails loudly on an unparseable file, and a second message from this check would
     * only add noise to it.
     *
     * @param configFile the operator's {@code config/trade.yml}; may be {@code null}
     * @param warn       where to send each warning, normally the module logger's warn method
     * @param tradeText  the module message renderer
     */
    public static void warnAboutLeftovers(File configFile, Consumer<String> warn, TradeText tradeText) {
        if (configFile == null || !configFile.isFile()) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(configFile);
        } catch (IOException | InvalidConfigurationException e) {
            return;
        }
        for (Map.Entry<String, String> entry : REMOVED.entrySet()) {
            if (yaml.contains(entry.getKey())) {
                // No "[UltiTrade]" prefix: the module logger adds that itself, and the module is
                // still named in the sentence for any consumer that does not.
                // One pass: the operator's path is inserted exactly as it is, even when a directory
                // name contains a placeholder token (the class of UltiKits/UltiMail#37).
                warn.accept(tradeText.log("removed_key_warning",
                        arg("file", configFile.getPath()),
                        arg("key", entry.getKey()),
                        arg("reason", reasonFor(entry.getKey(), tradeText))));
            }
        }
    }
}
