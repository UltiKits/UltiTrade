package com.ultikits.plugins.trade.config;

import com.ultikits.ultitools.abstracts.AbstractConfigEntity;
import com.ultikits.ultitools.annotations.ConfigEntity;
import com.ultikits.ultitools.annotations.ConfigEntry;
import com.ultikits.ultitools.annotations.config.NotEmpty;
import com.ultikits.ultitools.annotations.config.Range;

import lombok.Getter;
import lombok.Setter;

/**
 * Configuration for UltiTrade.
 *
 * @author wisdomme
 * @version 1.0.0
 */
@Getter
@Setter
@ConfigEntity(TradeConfig.CONFIG_FILE)
public class TradeConfig extends AbstractConfigEntity {

    /**
     * This entity's file, relative to the module's folder. The one place the path is written: the
     * annotation above, the constructor and the removed-key check in {@code UltiTrade} all read it
     * from here, so they cannot drift apart (UltiKits/UltiTrade#17, #18).
     */
    public static final String CONFIG_FILE = "config/trade.yml";
    
    // ==================== Basic Settings ====================

    @Range(min = 5, max = 600)
    @ConfigEntry(path = "request-timeout", comment = "{trade.config.comment.request_timeout}")
    private int requestTimeout = 30;

    @Range(min = 0, max = 600)
    @ConfigEntry(path = "window-timeout", comment = "{trade.config.comment.window_timeout}")
    private int windowTimeout = 0;

    @Range(min = 0, max = 1000)
    @ConfigEntry(path = "max-distance", comment = "{trade.config.comment.max_distance}")
    private int maxDistance = 50;
    
    @ConfigEntry(path = "allow-cross-world", comment = "{trade.config.comment.allow_cross_world}")
    private boolean allowCrossWorld = false;
    
    // ==================== Trade Features ====================
    
    @ConfigEntry(path = "enable-money-trade", comment = "{trade.config.comment.enable_money_trade}")
    private boolean enableMoneyTrade = true;
    
    @ConfigEntry(path = "enable-exp-trade", comment = "{trade.config.comment.enable_exp_trade}")
    private boolean enableExpTrade = true;
    
    @ConfigEntry(path = "enable-shift-click", comment = "{trade.config.comment.enable_shift_click}")
    private boolean enableShiftClick = true;
    
    // ==================== Tax Settings ====================

    @Range(min = 0.0, max = 1.0)
    @ConfigEntry(path = "trade-tax", comment = "{trade.config.comment.trade_tax}")
    private double tradeTax = 0.0;

    @Range(min = 0.0, max = 1.0)
    @ConfigEntry(path = "exp-tax-rate", comment = "{trade.config.comment.exp_tax_rate}")
    private double expTaxRate = 0.0;

    // ==================== Confirmation Settings ====================

    @Range(min = 0.0, max = 1000000000.0)
    @ConfigEntry(path = "confirm-threshold", comment = "{trade.config.comment.confirm_threshold}",
            previousComments = {"Large trade confirmation threshold (money or experience above this value needs a second confirmation)",
                    "大额交易确认阈值（金币或经验超过此值需二次确认）"})
    private double confirmThreshold = 10000;
    
    // ==================== Log Settings ====================

    // previousComments: what earlier versions wrote here, so that an existing file gets the current wording.
    @ConfigEntry(path = "enable-trade-log", comment = "{trade.config.comment.enable_trade_log}",
            previousComments = {"Enable trade logging", "启用交易日志记录"})
    private boolean enableTradeLog = true;

    @Range(min = 1, max = 365)
    @ConfigEntry(path = "log-retention-days", comment = "{trade.config.comment.log_retention_days}")
    private int logRetentionDays = 30;

    @Range(min = 1, max = 168)
    @ConfigEntry(path = "cleanup-interval-hours", comment = "{trade.config.comment.cleanup_interval_hours}")
    private int cleanupIntervalHours = 24;
    
    /**
     * The name this server shows in {@code /trade pending list} for the claims it makes. Empty (the default) keeps the
     * server folder's name. Only the first 64 characters are used (UltiKits/UltiTrade#95).
     */
    @ConfigEntry(path = "server-name", comment = "{trade.config.comment.server_name}")
    private String serverName = "";

    // ==================== Effect Settings ====================
    
    @ConfigEntry(path = "enable-sounds", comment = "{trade.config.comment.enable_sounds}")
    private boolean enableSounds = true;
    
    @ConfigEntry(path = "enable-particles", comment = "{trade.config.comment.enable_particles}")
    private boolean enableParticles = true;
    
    @ConfigEntry(path = "enable-bossbar", comment = "{trade.config.comment.enable_bossbar}")
    private boolean enableBossbar = true;
    
    @ConfigEntry(path = "enable-clickable-buttons", comment = "{trade.config.comment.enable_clickable_buttons}")
    private boolean enableClickableButtons = true;
    
    // ==================== GUI Settings ====================

    @NotEmpty
    @ConfigEntry(path = "gui-title", comment = "{trade.config.comment.gui_title}")
    private String guiTitle = SHIPPED_GUI_TITLE;
    
    // ==================== Messages ====================

    @NotEmpty
    @ConfigEntry(path = "messages.request-sent", comment = "{trade.config.comment.messages_request_sent}")
    private String requestSentMessage = SHIPPED_REQUEST_SENT_MESSAGE;

    @NotEmpty
    @ConfigEntry(path = "messages.request-received", comment = "{trade.config.comment.messages_request_received}")
    private String requestReceivedMessage = SHIPPED_REQUEST_RECEIVED_MESSAGE;

    @NotEmpty
    @ConfigEntry(path = "messages.request-timeout", comment = "{trade.config.comment.messages_request_timeout}")
    private String requestTimeoutMessage = SHIPPED_REQUEST_TIMEOUT_MESSAGE;

    @NotEmpty
    @ConfigEntry(path = "messages.trade-complete", comment = "{trade.config.comment.messages_trade_complete}")
    private String tradeCompleteMessage = SHIPPED_TRADE_COMPLETE_MESSAGE;

    @NotEmpty
    @ConfigEntry(path = "messages.trade-cancelled", comment = "{trade.config.comment.messages_trade_cancelled}")
    private String tradeCancelledMessage = SHIPPED_TRADE_CANCELLED_MESSAGE;

    @NotEmpty
    @ConfigEntry(path = "messages.trade-disabled", comment = "{trade.config.comment.messages_trade_disabled}")
    private String tradeDisabledMessage = SHIPPED_TRADE_DISABLED_MESSAGE;

    @NotEmpty
    @ConfigEntry(path = "messages.player-blocked", comment = "{trade.config.comment.messages_player_blocked}")
    private String playerBlockedMessage = SHIPPED_PLAYER_BLOCKED_MESSAGE;
    
    // ==================== Text defaults an earlier version shipped ====================
    /** The default every earlier version shipped for {@code gui-title}; the Java default, compared byte for byte. */
    static final String SHIPPED_GUI_TITLE = "&6与 {PLAYER} 交易";

    /** The default every earlier version shipped for {@code messages.request-sent}; the Java default, compared byte for byte. */
    static final String SHIPPED_REQUEST_SENT_MESSAGE = "&a已向 &f{PLAYER} &a发送交易请求！";

    /** The default every earlier version shipped for {@code messages.request-received}; the Java default, compared byte for byte. */
    static final String SHIPPED_REQUEST_RECEIVED_MESSAGE = "&e{PLAYER} &f请求与你交易！输入 /trade accept 接受";

    /** The default every earlier version shipped for {@code messages.request-timeout}; the Java default, compared byte for byte. */
    static final String SHIPPED_REQUEST_TIMEOUT_MESSAGE = "&c交易请求已超时！";

    /** The default every earlier version shipped for {@code messages.trade-complete}; the Java default, compared byte for byte. */
    static final String SHIPPED_TRADE_COMPLETE_MESSAGE = "&a交易完成！";

    /** The default every earlier version shipped for {@code messages.trade-cancelled}; the Java default, compared byte for byte. */
    static final String SHIPPED_TRADE_CANCELLED_MESSAGE = "&c交易已取消！";

    /** The default every earlier version shipped for {@code messages.trade-disabled}; the Java default, compared byte for byte. */
    static final String SHIPPED_TRADE_DISABLED_MESSAGE = "&c对方已关闭交易功能！";

    /** The default every earlier version shipped for {@code messages.player-blocked}; the Java default, compared byte for byte. */
    static final String SHIPPED_PLAYER_BLOCKED_MESSAGE = "&c对方已将你加入黑名单！";

    public static boolean matchesOriginalText(String key, String value) {
        return value != null && value.equals(switch (key) {
            case "gui_title" -> SHIPPED_GUI_TITLE;
            case "message_request_sent" -> SHIPPED_REQUEST_SENT_MESSAGE;
            case "message_request_received" -> SHIPPED_REQUEST_RECEIVED_MESSAGE;
            case "request_timeout" -> SHIPPED_REQUEST_TIMEOUT_MESSAGE;
            case "trade_complete" -> SHIPPED_TRADE_COMPLETE_MESSAGE;
            case "trade_cancelled" -> SHIPPED_TRADE_CANCELLED_MESSAGE;
            case "message_trade_disabled" -> SHIPPED_TRADE_DISABLED_MESSAGE;
            case "message_player_blocked" -> SHIPPED_PLAYER_BLOCKED_MESSAGE;
            default -> null;
        });
    }

    public TradeConfig() {
        super(CONFIG_FILE);
    }
}
