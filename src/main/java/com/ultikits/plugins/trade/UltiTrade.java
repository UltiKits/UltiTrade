package com.ultikits.plugins.trade;

import static com.ultikits.plugins.trade.text.TradeText.arg;

import com.ultikits.plugins.trade.config.RemovedConfigKeys;
import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.placeholderapi.trade.TradePlaceholderExpansion;
import com.ultikits.plugins.trade.service.TradeLogService;
import com.ultikits.plugins.trade.service.TradeService;
import com.ultikits.plugins.trade.text.TradeText;
import com.ultikits.ultitools.abstracts.ReloadReport;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.UltiToolsModule;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.util.List;

/**
 * UltiTrade - Player-to-player trading system.
 * <p>
 * Features:
 * - Safe item trading between players
 * - Money trading support (Vault)
 * - Experience trading support
 * - Trade confirmation system
 * - Trade request timeout with BossBar countdown
 * - Trade logging and statistics
 * - Player blacklist
 * - Shift+right-click trading
 * - Large trade confirmation
 * - PlaceholderAPI integration
 * </p>
 *
 * @author wisdomme
 * @version 2.0.0
 */
@UltiToolsModule(scanBasePackages = {"com.ultikits.plugins.trade"})
public class UltiTrade extends UltiToolsPlugin {

    @Autowired
    private TradeText tradeText;

    // Created only when PlaceholderAPI is installed; unregistered again on unload
    // (UltiKits/UltiTrade#48). Held as Object, not TradePlaceholderExpansion: the framework's
    // container reflects over this class's declared fields (AutowireFactory#autowireBean), and
    // Class#getDeclaredFields() eagerly resolves every field's declared type. A field typed
    // TradePlaceholderExpansion forces the JVM to load that class, which forces loading its
    // PlaceholderAPI supertype -- on a server without PlaceholderAPI this throws
    // NoClassDefFoundError and the whole module fails to load, regardless of whether
    // PlaceholderAPI is ever actually used. The concrete type is still used, and only used,
    // inside the PlaceholderAPI-present branches of registerPlaceholderAPI()/onUnregister()
    // below, where the cast is resolved lazily at first execution -- never on a server without
    // PlaceholderAPI, because those branches never run there.
    private Object placeholderExpansion;

    @Override
    public boolean registerSelf() {
        // Only old, stable Bukkit APIs here: do not initialize services or touch InventoryView
        // until the framework version that rewrites its class/interface calls is known to suffice.
        String serverVersion = Bukkit.getBukkitVersion();
        Plugin core = Bukkit.getPluginManager().getPlugin("UltiTools");
        String frameworkVersion = core == null || core.getDescription() == null
                ? null : core.getDescription().getVersion();
        RuntimeCompatibility.Result compatibility = RuntimeCompatibility.check(serverVersion, frameworkVersion);
        if (compatibility == RuntimeCompatibility.Result.REFUSE) {
            getLogger().error(tradeText.log("startup_framework_too_old",
                    arg("server", String.valueOf(serverVersion)),
                    arg("framework", String.valueOf(frameworkVersion))));
            return false; // The framework closes this module's container; never disable the core plugin.
        }
        if (compatibility == RuntimeCompatibility.Result.UNKNOWN) {
            getLogger().warn(tradeText.log("startup_version_unknown",
                    arg("server", String.valueOf(serverVersion)),
                    arg("framework", String.valueOf(frameworkVersion))));
        }

        // Deleting a key from TradeConfig does nothing to the operator's existing file, so tell them
        // about any key this version no longer reads (UltiKits/UltiTrade#17, #18).
        warnAboutRemovedConfigKeys();

        // Initialize services
        initializeServices();

        // Register PlaceholderAPI expansion if available
        registerPlaceholderAPI();

        getLogger().info(tradeText.log("trade_enabled"));
        return true;
    }

    @Override
    protected void onUnregister() {
        // Shutdown services
        shutdownServices();

        // Unregister PlaceholderAPI expansion
        if (placeholderExpansion != null) {
            ((TradePlaceholderExpansion) placeholderExpansion).unregister();
            placeholderExpansion = null;
        }

        getLogger().info(tradeText.log("trade_disabled"));
    }

    /**
     * Reconcile the services with configuration values they capture at startup. The framework
     * calls this after it has re-read {@code config/trade.yml}, so both services see the new
     * values (UltiKits/UltiTrade#26). Each reconciliation is isolated: a failure is logged at
     * SEVERE, recorded in {@code report} as a part that did not reload, and the other steps still
     * run, so {@code /ul reload UltiTrade} replies that the reload was partial and names the step
     * instead of an unconditional success (UltiKits/UltiTrade#50, UltiTools-Reborn#529).
     * <p>
     * It runs on every reload of this module -- a bare {@code /ul reload} as well as
     * {@code /ul reload UltiTrade} -- and first repeats the removed-key warning, so an operator who
     * edits a key this version no longer reads and reloads is told it has no effect
     * (UltiKits/UltiTrade#17, #18). That warning and the rewrite of built-in text into the file are
     * not reload steps: the first is advisory, and the second only persists text the module already
     * uses this session, so neither failure marks the reload partial.
     *
     * @param report where each step that did not reload is recorded
     */
    @Override
    protected void onReload(ReloadReport report) {
        warnAboutRemovedConfigKeys();

        TradeLogService logService = getContext().getBean(TradeLogService.class);
        if (logService != null) {
            try {
                logService.reloadCleanupTask();
            } catch (RuntimeException e) {
                getLogger().error(e, tradeText.log("log_cleanup_reconcile_failed"));
                report.partial(partialReason("reload_partial_cleanup_task", e));
            }
        }

        TradeService tradeService = getContext().getBean(TradeService.class);
        if (tradeService != null) {
            // Held hand-overs (claimed, never confirmed) are named again at each reload; advisory, not a
            // reload step (UltiKits/UltiTrade#55, maintainer decision of 2026-10-04).
            try {
                tradeService.warnAboutHeldClaims();
            } catch (RuntimeException ignored) {
                // the method logs its own failure
            }
            try {
                tradeService.reloadEconomy();
            } catch (RuntimeException e) {
                getLogger().error(e, tradeText.log("log_economy_reconcile_failed"));
                report.partial(partialReason("reload_partial_economy", e));
            }

            // Confirmations given before the reload may cover terms the reload changed, and open
            // windows show those terms: void the first, then redraw the second.
            try {
                tradeService.resetConfirmationsAfterReload();
                // A window that could not be redrawn still shows the previous terms: that part did not reload.
                List<String> notRedrawn = tradeService.refreshOpenTradeWindowsAfterReload();
                if (notRedrawn != null && !notRedrawn.isEmpty()) {
                    report.partial(tradeText.log("reload_partial_window_redraw", arg("players", String.join(", ", notRedrawn))));
                }
            } catch (RuntimeException e) {
                getLogger().error(e, tradeText.log("log_confirmation_reset_failed"));
                report.partial(partialReason("reload_partial_confirmation_reset", e));
            }
        }
    }

    /**
     * The reason recorded for one reload step that failed: {@code line}, the step's language-file line in
     * the server's language, with {@code {ERROR}} filled in one pass by the cause's message, or by its type
     * when it has none, so text inside the message is never expanded again.
     */
    private String partialReason(String key, RuntimeException cause) {
        String message = cause.getMessage();
        return tradeText.log(key, arg("error",
                message == null || message.trim().isEmpty() ? cause.getClass().getName() : message));
    }

    private void warnAboutRemovedConfigKeys() {
        // Advisory only: nothing it throws may cost the module its enable or its reload.
        try {
            RemovedConfigKeys.warnAboutLeftovers(operatorConfigFile(), getLogger()::warn, tradeText);
        } catch (RuntimeException e) {
            getLogger().warn(e, tradeText.log("log_removed_key_check_failed", arg("file", TradeConfig.CONFIG_FILE)));
        }
    }

    /**
     * The path of this module's configuration file, relative to its folder -- read from
     * {@link TradeConfig#CONFIG_FILE}, the same constant that entity binds, never a copy of it.
     * Package-private so a test can require the two to be equal.
     *
     * @return {@code config/trade.yml}
     */
    String operatorConfigPath() {
        return TradeConfig.CONFIG_FILE;
    }

    /**
     * The operator's own copy of this module's configuration file.
     * <p>
     * A seam, package-private on purpose. {@code UltiToolsPlugin#getConfigFile} is {@code protected}
     * and {@code final}, so a test in this package can neither call it nor stub it, and a mocked
     * plugin returns {@code null} from it -- which means that without this method the removed-key
     * check's wiring could not be asserted at all, only its predicate.
     *
     * @return the file {@code config/trade.yml} resolves to for this installation
     */
    File operatorConfigFile() {
        return getConfigFile(operatorConfigPath());
    }

    /**
     * Initialize all services required by the plugin.
     * Services are retrieved from the IoC container and initialized in order.
     */
    private void initializeServices() {
        TradeLogService logService = getContext().getBean(TradeLogService.class);
        if (logService != null) {
            logService.init();
        }

        TradeService tradeService = getContext().getBean(TradeService.class);
        if (tradeService != null) {
            tradeService.init();
        }
    }

    /**
     * Shutdown all services in reverse order.
     */
    private void shutdownServices() {
        TradeService tradeService = getContext().getBean(TradeService.class);
        if (tradeService != null) {
            tradeService.shutdown();
        }

        TradeLogService logService = getContext().getBean(TradeLogService.class);
        if (logService != null) {
            logService.shutdown();
        }
    }

    /**
     * Register PlaceholderAPI expansion if the plugin is available.
     */
    private void registerPlaceholderAPI() {
        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") == null) {
            getLogger().info(tradeText.log("log_placeholderapi_missing"));
            return;
        }

        TradeService tradeService = getContext().getBean(TradeService.class);
        TradeLogService logService = getContext().getBean(TradeLogService.class);

        TradePlaceholderExpansion expansion = new TradePlaceholderExpansion(tradeService, logService);
        boolean registered = expansion.register();
        placeholderExpansion = expansion;
        if (registered) {
            getLogger().info(tradeText.log("log_placeholderapi_registered"));
        }
    }
}
