package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.entity.TradeSession;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.UUID;

/**
 * What the two sides of a trade agreed to pay, seen from the player who receives the items of a held entry
 * (UltiKits/UltiTrade#157). While a trade is being paid out, it is stored behind the items in the entry's
 * {@code after_delivery} text, under a YAML key of its own. Reading the items ignores that key, in earlier versions too.
 *
 * @param otherUuid       the other trader, who offered the items
 * @param otherName       their name when the trade started
 * @param money           the money the recipient offered, before tax
 * @param experience      the experience the recipient offered, before tax
 * @param otherMoney      the money the other trader offered, before tax
 * @param otherExperience the experience the other trader offered, before tax
 */
public record TradeTerms(String otherUuid, String otherName, double money, int experience,
                         double otherMoney, int otherExperience) {
    private static final String KEY = "trade";

    static TradeTerms of(TradeSession trade, UUID recipient) {
        UUID other = trade.getOtherPlayer(recipient);
        return new TradeTerms(other.toString(), trade.getPlayerName(other),
                trade.getPlayerMoney(recipient), trade.getPlayerExp(recipient),
                trade.getPlayerMoney(other), trade.getPlayerExp(other));
    }

    /** Whole lines, to be put behind the stored items. */
    String toYaml() {
        YamlConfiguration yaml = new YamlConfiguration();
        ConfigurationSection terms = yaml.createSection(KEY);
        terms.set("other-uuid", otherUuid);
        terms.set("other-name", otherName);
        terms.set("money", money);
        terms.set("experience", experience);
        terms.set("other-money", otherMoney);
        terms.set("other-experience", otherExperience);
        return yaml.saveToString();
    }

    /** @return the terms stored in {@code yaml}, or {@code null} if it holds none */
    static TradeTerms read(YamlConfiguration yaml) {
        ConfigurationSection terms = yaml.getConfigurationSection(KEY);
        return terms == null ? null : new TradeTerms(terms.getString("other-uuid"), terms.getString("other-name"),
                terms.getDouble("money"), terms.getInt("experience"),
                terms.getDouble("other-money"), terms.getInt("other-experience"));
    }
}
