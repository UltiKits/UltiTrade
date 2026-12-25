package com.ultikits.plugins.placeholderapi.trade;

import static com.ultikits.plugins.trade.text.TradeText.arg;

import com.ultikits.plugins.trade.entity.PlayerTradeSettings;
import com.ultikits.plugins.trade.service.TradeLogService;
import com.ultikits.plugins.trade.service.TradeService;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import com.ultikits.ultitools.text.Arg;
import net.kyori.adventure.audience.Audience;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * PlaceholderAPI expansion for UltiTrade.
 * Provides trade-related placeholders.
 * <p>
 * This class lives outside {@code com.ultikits.plugins.trade}, the module's scan package,
 * on purpose (moved here to fix a load-time crash without PlaceholderAPI, UltiKits/UltiTrade#48,
 * mirroring UltiKits/UltiEconomy#20). A class extending {@link PlaceholderExpansion} cannot be
 * loaded on a server without PlaceholderAPI, and the framework's component scan attempts to load
 * every class under the module's scan package at boot. Here it is loaded only when
 * {@code UltiTrade#registerPlaceholderAPI} creates it, after checking that PlaceholderAPI is
 * installed.
 *
 * @author wisdomme
 * @version 1.0.0
 */
public class TradePlaceholderExpansion extends PlaceholderExpansion {
    
    private final TradeService tradeService;
    private final TradeLogService logService;
    
    public TradePlaceholderExpansion(TradeService tradeService, TradeLogService logService) {
        this.tradeService = tradeService;
        this.logService = logService;
    }
    
    @Override
    public @NotNull String getIdentifier() {
        return "ultitrade";
    }
    
    @Override
    public @NotNull String getAuthor() {
        return "wisdomme";
    }
    
    @Override
    public @NotNull String getVersion() {
        return "1.0.0";
    }
    
    @Override
    public boolean persist() {
        return true; // This expansion will not be cleared on PlaceholderAPI reload
    }
    
    /**
     * The value of one placeholder. Never waits for the database (UltiKits/UltiTrade#154): a placeholder that shows
     * stored settings is empty until they have been read in the background, because any other value could be wrong.
     */
    @Override
    public @Nullable String onRequest(OfflinePlayer player, @NotNull String params) {
        if (player == null) {
            return "";
        }

        PlayerTradeSettings stats = logService.getPlayerStats(player.getUniqueId());
        if (stats != null) {
            return value(player, params, stats);
        }
        return switch (params.toLowerCase()) {
            case "is_trading", "in_trade" -> value(player, params, new PlayerTradeSettings());
            default -> value(player, params, new PlayerTradeSettings()) == null ? null : "";
        };
    }

    private @Nullable String value(OfflinePlayer player, String params, PlayerTradeSettings stats) {
        switch (params.toLowerCase()) {
            // Total number of completed trades
            case "total_trades":
                return String.valueOf(stats.getTotalTrades());
            
            // Total money traded (given to others)
            case "total_money":
            case "total_money_traded":
                return String.format("%.2f", stats.getTotalMoneyTraded());
            
            // Total experience traded (given to others)
            case "total_exp":
            case "total_exp_traded":
                return String.valueOf(stats.getTotalExpTraded());
            
            // Whether trade is enabled for this player
            case "trade_enabled":
            case "enabled":
                return stats.isTradeEnabled() ? "true" : "false";
            
            // Whether trade is enabled (localized)
            case "trade_enabled_display":
            case "enabled_display":
                return stats.isTradeEnabled()
                    ? display(player, "placeholder_enabled")
                    : display(player, "placeholder_disabled");
            
            // Whether player is currently in a trade
            case "is_trading":
            case "in_trade":
                return tradeService.isTrading(player.getUniqueId()) ? "true" : "false";
            
            // Last trade time (formatted)
            case "last_trade_time":
                long lastTime = stats.getLastTradeTime();
                if (lastTime == 0) {
                    return display(player, "placeholder_never_traded");
                }
                return formatTimestamp(lastTime);
            
            // Time since last trade
            case "last_trade_ago":
                long last = stats.getLastTradeTime();
                if (last == 0) {
                    return display(player, "placeholder_never");
                }
                return formatTimeAgo(player, System.currentTimeMillis() - last);
            
            // Number of blocked players
            case "blocked_count":
                return String.valueOf(stats.getBlockedPlayers().size());
            
            default:
                return null;
        }
    }
    
    /**
     * Format timestamp to readable date.
     */
    private String formatTimestamp(long timestamp) {
        java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm");
        return sdf.format(new java.util.Date(timestamp));
    }
    
    /**
     * Format time duration to readable string.
     */
    private String formatTimeAgo(OfflinePlayer player, long millis) {
        long seconds = millis / 1000;
        long minutes = seconds / 60;
        long hours = minutes / 60;
        long days = hours / 24;
        
        if (days > 0) {
            return display(player, "placeholder_days_ago", arg("count", String.valueOf(days)));
        } else if (hours > 0) {
            return display(player, "placeholder_hours_ago", arg("count", String.valueOf(hours)));
        } else if (minutes > 0) {
            return display(player, "placeholder_minutes_ago", arg("count", String.valueOf(minutes)));
        } else {
            return display(player, "placeholder_just_now");
        }
    }

    private String display(OfflinePlayer player, String key, Arg... args) {
        var online = player.getPlayer();
        var tradeText = tradeService.getText();
        return tradeText.plain(online == null ? Audience.empty() : online, tradeText.text(key, args));
    }
}
