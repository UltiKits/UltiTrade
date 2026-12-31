package com.ultikits.plugins.trade.service;

import static com.ultikits.plugins.trade.text.TradeText.arg;

import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.trade.entity.PendingStakeReturn;
import com.ultikits.plugins.trade.entity.PlayerTradeSettings;
import com.ultikits.plugins.trade.entity.TradeRequest;
import com.ultikits.plugins.trade.entity.TradeSession;
import com.ultikits.plugins.trade.gui.TradeEscrow;
import com.ultikits.plugins.trade.gui.TradeGUI;
import com.ultikits.plugins.trade.gui.TradeMainWindow;
import com.ultikits.plugins.trade.gui.TradeConfirmPage;
import com.ultikits.plugins.trade.gui.TradeConfirmPage.Action;
import com.ultikits.ultitools.ui.CloseCause;
import com.ultikits.plugins.trade.text.TradeText;
import com.ultikits.ultitools.UltiTools;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.Scheduled;
import com.ultikits.ultitools.annotations.Service;
import com.ultikits.ultitools.entities.WhereCondition;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.scheduling.TaskHandle;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.CloseReason;
import com.ultikits.ultitools.ui.Form;
import com.ultikits.ultitools.ui.FormResponse;
import com.ultikits.ultitools.ui.GridClick;
import com.ultikits.ultitools.ui.GridAction;
import com.ultikits.ultitools.ui.GridSession;
import com.ultikits.ultitools.ui.ShowOptions;
import com.ultikits.ultitools.ui.TextInput;
import com.ultikits.ultitools.ui.UiResult;
import com.ultikits.ultitools.ui.UiService;
import com.ultikits.ultitools.ui.UiSession;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.*;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Service for managing player trades.
 * Includes blacklist, toggle, sounds, particles, BossBar, and trade logging.
 *
 * @author wisdomme
 * @version 2.0.0
 */
@Service
public class TradeService {
    
    @Autowired
    private UltiToolsPlugin plugin;

    @Autowired
    private TradeConfig config;

    @Autowired
    private TradeLogService logService;

    @Autowired
    private UiService ui;

    @Autowired
    private Scheduler scheduler;

    private final Map<UUID, Review> reviewWindows = new HashMap<>();
    private final Map<UUID, ManagedWindows> managedWindows = new HashMap<>();

    private static final class ManagedWindows {
        final TradeEscrow escrow;
        PlayerDeathEvent activeDeath;
        Text deathCloseReason;
        final Map<UUID, Text> titles;
        final Map<UUID, TradeMainWindow> main = new HashMap<>();
        final Map<UUID, UiSession<FormResponse>> forms = new HashMap<>();

        ManagedWindows(TradeEscrow escrow, Map<UUID, Text> titles) {
            this.escrow = escrow;
            this.titles = titles;
        }
    }
    
    // Pending trade requests
    private final Map<UUID, TradeRequest> pendingRequests = new ConcurrentHashMap<>();
    
    // Active trade sessions
    private final Map<UUID, TradeSession> activeSessions = new ConcurrentHashMap<>();
    
    // Player to session mapping
    private final Map<UUID, UUID> playerSessionMap = new ConcurrentHashMap<>();
    
    // BossBar for trade requests
    private final Map<UUID, BossBar> requestBossBars = new ConcurrentHashMap<>();
    private final Map<UUID, TaskHandle> bossBarTasks = new ConcurrentHashMap<>();
    
    // Bukkit plugin instance for scheduler tasks
    private Plugin bukkitPlugin;

    // Stakes of cancelled trades whose owner could not be found, handed over at their next join
    // (UltiKits/UltiTrade#32). Null until init() has run, which the save path treats as a failed save.
    private DataOperator<PendingStakeReturn> pendingReturns;
    private StakeJournal journal;
    private final Map<CompletableFuture<Void>, Runnable> settlements = new LinkedHashMap<>();
    private CompletableFuture<Void> recovery;
    private final RetryNotice recoveryNotice = new RetryNotice("Stake recovery", 100);
    private final RetryNotice cleanupNotice = new RetryNotice("Clean-up of trade stakes", 20);
    private Throwable noticedCleanupFailure;
    private final Set<String> undeliveredOnUnload = new HashSet<>();
    private final Set<UUID> earlyJoins = new HashSet<>();
    // Saved stakes being looked up and read off the server thread, by owner. Used on the server thread only.
    private final Map<UUID, ReturnRead> returnReads = new HashMap<>();
    /** Deleting this row, which never exists, changes nothing but needs a database that takes writes. */
    static final String WRITE_CHECK_ID = "write-check";
    private final RetryNotice writeCheckNotice = new RetryNotice("Database check before handing over saved returns", 20);
    private CompletableFuture<Long> writeCheck;
    private Long lastWritable; // when the latest check went through; null once a write has met a lock
    private final Set<UUID> toldToWait = new HashSet<>();
    private boolean localPendingStore;
    private final Map<String, StakeTransfer> stakeTransfers = new LinkedHashMap<>();
    private final Map<PlayerDeathEvent, StakeTransfer> deathTransfers = new IdentityHashMap<>();
    /** The player of the death event being handled, if they keep their inventory. */
    private Player keepingInventory;
    /** The player of the quit event being handled. */
    private Player leaving;
    // Returns of offline owners are stored off the server thread, one at a time (UltiKits/UltiTrade#143).
    private java.util.concurrent.Executor returnWriter = Thread::startVirtualThread;
    private CompletableFuture<Void> returnWrites = CompletableFuture.completedFuture(null);
    private int nextReturnCheck;
    private int returnBackoff;
    private boolean processingReturns;
    private volatile boolean shuttingDown; // also read by a queued write check
    private boolean frameworkUnloading;

    /**
     * Monotonic clock for every lifetime this service judges: the open-window deadline and the
     * three-second confirmation lock. A test replaces it to move past a lock or a deadline without
     * waiting, as the approved design asks (m4trade-design.md section 7).
     */
    private java.util.function.LongSupplier nanoTime = System::nanoTime;

    /** How long a stop waits for the stake rows to be cleaned up. A test shortens it. */
    private java.time.Duration stakeCleanupLimit = java.time.Duration.ofSeconds(30);

    /** A clean-up that takes longer than this has the returned items saved while it goes on. */
    private static final long QUICK_CLEANUP_NANOS = java.time.Duration.ofSeconds(2).toNanos();

    // Economy integration. Callers read the provider once per operation. Held as Object, not Economy: this
    // module declares NEITHER a hard depend NOR a softdepend on Vault in plugin.yml, so nothing
    // guarantees Vault is present when the framework autowires this @Service bean and scans it for
    // @Scheduled methods (both walk Class#getDeclaredFields()/getDeclaredMethods(), which eagerly
    // resolve every declared type) -- a field or method return type of Economy directly would throw
    // NoClassDefFoundError and fail the whole module on a server without Vault, the same crash shape
    // as UltiKits/UltiTrade#48's PlaceholderAPI field, just for a different soft dependency.
    private volatile Object economy;
    
    @Autowired
    private TradeText tradeText = new TradeText(null);

    public TradeText getText() {
        return tradeText;
    }

    /**
     * Tells {@code player} that a confirmation cannot be taken yet: {@code seconds} of the
     * three-second lock after an offer change are still running.
     */
    private void sendConfirmationLocked(Player player, int seconds) {
        tradeText.send(player, "confirm_locked", arg("seconds", String.valueOf(seconds)));
    }

    /**
     * Initialize the trade service.
     */
    public void init() {
        // Initialize Bukkit plugin reference for scheduler tasks
        this.bukkitPlugin = Bukkit.getPluginManager().getPlugin("UltiTools");

        // Saved stakes of cancelled trades (UltiKits/UltiTrade#32)
        this.pendingReturns = plugin.getDataOperator(PendingStakeReturn.class);
        if (bukkitPlugin instanceof UltiTools && ((UltiTools) bukkitPlugin).getDataStore() != null) {
            String storeType = ((UltiTools) bukkitPlugin).getDataStore().getStoreType();
            localPendingStore = "sqlite".equalsIgnoreCase(storeType) || "json".equalsIgnoreCase(storeType);
        }
        if (pendingReturns != null && bukkitPlugin != null && bukkitPlugin.getDataFolder() != null) {
            journal = new StakeJournal(pendingReturns, bukkitPlugin.getDataFolder().toPath()
                    .resolve("UltiTrade/server-id"), Set.copyOf(activeSessions.keySet()));
            recovery = journal.pending();
        }
        warnAboutHeldClaims();

        // Setup economy
        if (config.isEnableMoneyTrade()) {
            setupEconomy();
        }
    }
    
    /**
     * Shutdown the service.
     */
    public void shutdown() {
        shuttingDown = true;
        returnReads.clear(); // the rows being read are unclaimed, so the next join finds them again
        settlements.clear();
        for (StakeTransfer transfer : List.copyOf(stakeTransfers.values())) {
            if (transfer.taken == null && transfer.session.hasBoundStake(transfer.owner)) {
                finishTransfer(transfer);
            }
        }
        // The framework has ended the windows and left their stakes to this module. Hand them over, then submit a single
        // cleanup transaction before writing cancellation logs, while the store is still available.
        managedWindows.keySet().forEach(id -> processReturns(id, true));
        if (journal != null) {
            Set<String> returned = new HashSet<>();
            for (UUID id : managedWindows.keySet()) {
                TradeSession session = activeSessions.get(id);
                if (session != null) {
                    returned.add(id + "_" + session.getPlayer1());
                    returned.add(id + "_" + session.getPlayer2());
                }
            }
            returned.removeAll(undeliveredOnUnload);
            returned.addAll(journal.retryableRetirements());
            retireStakes(returned);
        }
        // Cancel all active sessions. Each is isolated: a failure while closing one trade must not
        // skip the trades after it, which is how one unschedulable log write used to destroy every
        // staked item on the server (UltiKits/UltiTrade#34).
        for (TradeSession session : activeSessions.values()) {
            try {
                Text reason = tradeText.text("cancel_reason_shutdown");
                if (managedWindows.containsKey(session.getSessionId())) {
                    finishTrade(session, TradeSession.TradeState.CANCELLED);
                    recordCancellation(session, reason);
                } else {
                    cancelTrade(session, reason);
                }
            } catch (RuntimeException e) {
                // A handler whose only job is to stop one failure costing the other trades their items
                // must not be able to throw itself. The injected plugin is the only thing it needs, and
                // a service that never received one would otherwise turn this rescue into the very
                // abort it exists to prevent (measured: this line raised a NullPointerException from
                // inside the catch).
                if (plugin != null) {
                    plugin.getLogger().warn(e, tradeText.log("log_shutdown_cancel_failed"));
                }
            }
        }
        awaitReturnWrites();
        processReturns(null, true);
        // onUnregister is the last synchronous hook before the framework closes storage.
        if (journal != null) {
            finishStakeCleanup();
        }

        // Cleanup BossBars
        for (BossBar bar : requestBossBars.values()) {
            bar.removeAll();
        }
        for (TaskHandle task : bossBarTasks.values()) {
            task.cancel();
        }
        
        pendingRequests.clear();
        activeSessions.clear();
        playerSessionMap.clear();
        requestBossBars.clear();
        bossBarTasks.clear();
    }
    
    /**
     * Setup Vault economy.
     */
    private void setupEconomy() {
        // The held provider is replaced by exactly what this lookup finds, including nothing, so a
        // provider that has gone is never kept. If the lookup itself throws, the previous provider
        // stays in place.
        Economy found = null;
        if (Bukkit.getPluginManager().getPlugin("Vault") == null) {
            plugin.getLogger().warn(tradeText.log("log_vault_missing"));
        } else {
            RegisteredServiceProvider<Economy> rsp = Bukkit.getServicesManager().getRegistration(Economy.class);
            if (rsp != null) {
                found = rsp.getProvider();
            } else {
                plugin.getLogger().warn(tradeText.log("log_no_economy_provider"));
            }
        }
        economy = found;
    }
    
    /**
     * Reconcile the Vault economy provider with the current {@code enable-money-trade} value after
     * a configuration reload (UltiKits/UltiTrade#26). When money trading is enabled the provider
     * lookup is re-run and its result replaces the held provider (a provider that has gone is
     * dropped, a replaced one is adopted), so a {@code false} to {@code true} change takes effect
     * without a restart; when it is disabled the provider is dropped without a lookup or a log line.
     * The lookup registers nothing, so repeated reloads are safe.
     */
    public void reloadEconomy() {
        if (config.isEnableMoneyTrade()) {
            setupEconomy();
        } else {
            economy = null;
        }
    }

    /**
     * Withdraws, from every open trade, the money and experience offers a reload has made
     * unavailable, and tells both players (UltiKits/UltiTrade#28).
     * <p>
     * Before, such an offer could not be withdrawn at all -- the money slot needs money trading, and
     * the prompt refused every amount -- so the players could only cancel and start again; the trade
     * was then cancelled at completion anyway. Withdrawing an offer takes nothing from anybody: money
     * and experience move only when a trade completes. Setting an offer also resets both
     * confirmations, and the windows are redrawn by {@link #refreshOpenTradeWindowsAfterReload()},
     * which the reload runs after this. Called from {@link #resetConfirmationsAfterReload()}.
     */
    void withdrawUnavailableOffersAfterReload() {
        boolean moneyAvailable = hasEconomy();
        boolean expAvailable = config.isEnableExpTrade();
        for (TradeSession session : activeSessions.values()) {
            UUID first = session.getPlayer1();
            UUID second = session.getPlayer2();
            boolean moneyWithdrawn = false;
            boolean expWithdrawn = false;
            for (UUID participant : new UUID[] {first, second}) {
                if (!moneyAvailable && session.getPlayerMoney(participant) != 0) {
                    session.setMoney(participant, 0);
                    moneyWithdrawn = true;
                }
                if (!expAvailable && session.getPlayerExp(participant) != 0) {
                    session.setExp(participant, 0);
                    expWithdrawn = true;
                }
            }
            for (UUID participant : new UUID[] {first, second}) {
                Player player = Bukkit.getPlayer(participant);
                if (player == null) {
                    continue;
                }
                if (moneyWithdrawn) {
                    tradeText.send(player, "offer_withdrawn_money_unavailable");
                }
                if (expWithdrawn) {
                    tradeText.send(player, "offer_withdrawn_exp_unavailable");
                }
            }
        }
    }

    /**
     * Void every confirmation in open trades after a configuration reload (UltiKits/UltiTrade#26).
     * A reload can change the terms a confirmation was given for ({@code trade-tax},
     * {@code exp-tax-rate}, {@code confirm-threshold}, which offers are allowed), so a trade must never
     * complete on a confirmation given before it. Both players of an affected trade are told to
     * confirm again.
     */
    public void resetConfirmationsAfterReload() {
        // First withdraw the offers the reload made unavailable; that resets those trades'
        // confirmations as well (UltiKits/UltiTrade#28).
        withdrawUnavailableOffersAfterReload();
        for (TradeSession session : activeSessions.values()) {
            UUID first = session.getPlayer1();
            UUID second = session.getPlayer2();
            boolean confirmed = session.isConfirmed(first) || session.isConfirmed(second);
            session.termsChanged();
            if (!confirmed) {
                continue;
            }
            for (UUID participant : new UUID[] {first, second}) {
                Player player = Bukkit.getPlayer(participant);
                if (player != null) {
                    tradeText.send(player, "reconfirm_after_reload");
                }
            }
        }
    }

    /**
     * Redraw every open trade window from the reloaded configuration (UltiKits/UltiTrade#27).
     * <p>
     * An open trade window keeps its original title but reflects money and experience availability
     * and the money and experience tax
     * ({@code trade-tax}, {@code exp-tax-rate}). A window is redrawn in place, which keeps it open
     * and so does not trigger the close-cancels-the-trade handling. An open large-trade
     * confirmation page, which also shows the taxes and {@code confirm-threshold}, is replaced by
     * a trade window built from the reloaded configuration. Offers are read from the session, so
     * nothing offered is added, removed or returned.
     * <p>
     * Each player's window is redrawn in isolation: a failure is logged at SEVERE with the player's
     * name and the remaining windows are still redrawn. The players whose window could not be redrawn
     * are returned, so the reload can report itself as partial (UltiKits/UltiTrade#50).
     *
     * @return the names of the players whose window still shows the previous terms, in the order tried;
     *         empty when every open window was redrawn
     */
    public List<String> refreshOpenTradeWindowsAfterReload() {
        List<String> notRedrawn = new ArrayList<>();
        for (TradeSession session : activeSessions.values()) {
            for (UUID participant : new UUID[] {session.getPlayer1(), session.getPlayer2()}) {
                Player player = Bukkit.getPlayer(participant);
                if (player == null) {
                    continue;
                }
                try {
                    refreshOpenTradeWindow(session, player);
                } catch (RuntimeException | LinkageError e) {
                    plugin.getLogger().error(e, tradeText.log("log_window_redraw_failed", arg("player", player.getName())));
                    notRedrawn.add(player.getName());
                }
            }
        }
        return notRedrawn;
    }

    private void refreshOpenTradeWindow(TradeSession session, Player player) {
        if (closeReviewWindow(session, player.getUniqueId())) {
            reopenTradeWindow(session, player);
            return;
        }
        var windows = managedWindows.get(session.getSessionId());
        if (windows != null) {
            var main = windows.main.get(player.getUniqueId());
            if (main != null) {
                main.redraw();
            }
        }
    }

    /**
     * Check if economy is available.
     */
    public boolean hasEconomy() {
        Object current = economy;
        return current != null && config.isEnableMoneyTrade();
    }
    
    /**
     * Get the economy instance without exposing Vault types in this service's signature.
     */
    public Object getEconomy() {
        return economy;
    }
    
    /**
     * Send a trade request.
     * 
     * @param sender Request sender
     * @param target Request target
     * @return true if request sent
     */
    public boolean sendRequest(Player sender, Player target) {
        // Ask for both, so that both are being read. Unknown settings may hold a block: refuse, never assume the defaults.
        PlayerTradeSettings senderSettings = logService.currentSettings(sender.getUniqueId());
        PlayerTradeSettings targetSettings = logService.currentSettings(target.getUniqueId());
        if (senderSettings == null || targetSettings == null) {
            tradeText.send(sender, "settings_loading");
            return false;
        }

        // Check if sender has trade enabled
        if (!senderSettings.isTradeEnabled()) {
            tradeText.send(sender, "sender_trade_disabled");
            return false;
        }
        
        // Check if target has trade enabled
        if (!targetSettings.isTradeEnabled()) {
            tradeText.send(sender, tradeText.configured("message_trade_disabled", config.getTradeDisabledMessage(), target.getName()));
            return false;
        }
        
        // Check if sender is blocked by target
        if (targetSettings.isBlocked(sender.getUniqueId().toString())) {
            tradeText.send(sender, tradeText.configured("message_player_blocked", config.getPlayerBlockedMessage(), target.getName()));
            return false;
        }
        
        // Check if target is blocked by sender
        if (senderSettings.isBlocked(target.getUniqueId().toString())) {
            tradeText.send(sender, "you_blocked_target", arg("player", target.getName()));
            return false;
        }
        
        // Check if sender is already trading
        if (isTrading(sender.getUniqueId())) {
            tradeText.send(sender, "already_trading");
            return false;
        }
        
        // Check if target is already trading
        if (isTrading(target.getUniqueId())) {
            tradeText.send(sender, "target_trading", arg("player", target.getName()));
            return false;
        }
        
        // A reverse request is an acceptance attempt, so a policy refusal consumes it too.
        TradeRequest reverseRequest = pendingRequests.get(sender.getUniqueId());
        if (!checkLocationPolicy(sender, target)) {
            if (reverseRequest != null && reverseRequest.getSender().equals(target.getUniqueId())) {
                removeBossBar(sender.getUniqueId());
                pendingRequests.remove(sender.getUniqueId());
            }
            return false;
        }
        
        // Check if there's already a pending request from sender
        TradeRequest existingRequest = pendingRequests.get(target.getUniqueId());
        if (existingRequest != null && existingRequest.getSender().equals(sender.getUniqueId())) {
            tradeText.send(sender, "request_already_sent");
            return false;
        }
        
        // Check if target has sent a request to sender (auto-accept)
        if (reverseRequest != null && reverseRequest.getSender().equals(target.getUniqueId())) {
            removeBossBar(sender.getUniqueId());
            pendingRequests.remove(sender.getUniqueId());
            startTrade(target, sender);
            return true;
        }
        
        // Create and store request
        // The timeout is promised to the receiver now; a later reload applies only to new requests.
        TradeRequest request = new TradeRequest(sender.getUniqueId(), target.getUniqueId(), config.getRequestTimeout());
        pendingRequests.put(target.getUniqueId(), request);
        
        // Notify sender
        tradeText.send(sender, tradeText.configured("message_request_sent", config.getRequestSentMessage(), target.getName()));
        playSound(sender, Sound.BLOCK_NOTE_BLOCK_PLING);
        
        // Notify target
        notifyTradeRequest(target, sender);
        
        // Show BossBar if enabled
        if (config.isEnableBossbar()) {
            showRequestBossBar(target, sender.getName(), request.getTimeoutSeconds());
        }
        
        return true;
    }
    
    /**
     * Apply the current world and distance settings, notifying the player making the attempt on
     * refusal. Both request creation (including reverse-request acceptance) and ordinary acceptance
     * use this check; pending requests do not retain the location policy from their creation time.
     */
    private boolean checkLocationPolicy(Player player, Player other) {
        boolean sameWorld = player.getWorld().equals(other.getWorld());
        if (!config.isAllowCrossWorld() && !sameWorld) {
            tradeText.send(player, "cross_world_disabled");
            return false;
        }

        // Distances are comparable only within the same world.
        int maxDistance = config.getMaxDistance();
        if (sameWorld && maxDistance > 0
                && player.getLocation().distance(other.getLocation()) > maxDistance) {
            tradeText.send(player, "too_far_away");
            return false;
        }
        return true;
    }

    /**
     * Notify player of trade request with clickable buttons.
     */
    private void notifyTradeRequest(Player target, Player sender) {
        if (config.isEnableClickableButtons()) {
            Component message = tradeText.render(target, "request_received_clickable", arg("player", sender.getName()));
            Component accept = tradeText.render(target, "request_accept_button")
                    .clickEvent(ClickEvent.runCommand("/trade accept"))
                    .hoverEvent(tradeText.render(target, "request_accept_hover"));
            Component deny = tradeText.render(target, "request_deny_button")
                    .clickEvent(ClickEvent.runCommand("/trade deny"))
                    .hoverEvent(tradeText.render(target, "request_deny_hover"));
            tradeText.send(target, Text.literal(Component.text().append(message, accept, deny)));
        } else {
            tradeText.send(target, tradeText.configured("message_request_received", config.getRequestReceivedMessage(), sender.getName()));
        }
        
        playSound(target, Sound.BLOCK_NOTE_BLOCK_BELL);
    }
    
    /**
     * Show BossBar for trade request countdown.
     */
    private void showRequestBossBar(Player target, String senderName, int timeoutSeconds) {
        // Remove existing BossBar if any
        removeBossBar(target.getUniqueId());
        
        BossBar bar = Bukkit.createBossBar(
            bossBarTitle(target, senderName, timeoutSeconds),
            BarColor.YELLOW,
            BarStyle.SOLID
        );
        bar.addPlayer(target);
        bar.setProgress(1.0);
        requestBossBars.put(target.getUniqueId(), bar);
        
        // Start countdown task
        final int[] remaining = {timeoutSeconds};
        TaskHandle task = scheduler.global().runRepeating(Duration.ofSeconds(1), Duration.ofSeconds(1), handle -> {
            remaining[0]--;
            if (remaining[0] <= 0) {
                removeBossBar(target.getUniqueId());
                return;
            }
            
            double progress = (double) remaining[0] / timeoutSeconds;
            bar.setProgress(Math.max(0, progress));
            bar.setTitle(bossBarTitle(target, senderName, remaining[0]));
            
            // Change color when time is running out
            if (remaining[0] <= 5) {
                bar.setColor(BarColor.RED);
            } else if (remaining[0] <= 10) {
                bar.setColor(BarColor.PINK);
            }
        });
        
        bossBarTasks.put(target.getUniqueId(), task);
    }
    
    private String bossBarTitle(Player viewer, String senderName, int secondsLeft) {
        return tradeText.legacy(viewer, "bossbar_request", arg("player", senderName), arg("seconds", secondsLeft));
    }

    /**
     * Remove BossBar for player.
     */
    private void removeBossBar(UUID playerUuid) {
        BossBar bar = requestBossBars.remove(playerUuid);
        if (bar != null) {
            bar.removeAll();
        }
        
        TaskHandle task = bossBarTasks.remove(playerUuid);
        if (task != null) {
            task.cancel();
        }
    }
    
    /**
     * Accept a trade request.
     * 
     * @param player Player accepting
     * @return true if accepted
     */
    public boolean acceptRequest(Player player) {
        removeBossBar(player.getUniqueId());
        
        TradeRequest request = pendingRequests.remove(player.getUniqueId());
        if (request == null || request.isExpired()) {
            tradeText.send(player, "no_pending_request");
            return false;
        }
        
        Player sender = Bukkit.getPlayer(request.getSender());
        if (sender == null || !sender.isOnline()) {
            tradeText.send(player, "player_offline");
            return false;
        }
        
        if (!checkLocationPolicy(player, sender)) {
            return false;
        }

        startTrade(sender, player);
        return true;
    }
    
    /**
     * Deny a trade request.
     * 
     * @param player Player denying
     * @return true if denied
     */
    public boolean denyRequest(Player player) {
        removeBossBar(player.getUniqueId());
        
        TradeRequest request = pendingRequests.remove(player.getUniqueId());
        if (request == null) {
            tradeText.send(player, "no_pending_request");
            return false;
        }
        
        Player sender = Bukkit.getPlayer(request.getSender());
        if (sender != null && sender.isOnline()) {
            tradeText.send(sender, "request_denied", arg("player", player.getName()));
            playSound(sender, Sound.ENTITY_VILLAGER_NO);
        }
        
        tradeText.send(player, "request_denied_self");
        return true;
    }
    
    /**
     * Start a trade between two players.
     */
    public void startTrade(Player player1, Player player2) {
        TradeSession session = new TradeSession(player1, player2, config.getWindowTimeout(), nanoTime);
        
        activeSessions.put(session.getSessionId(), session);
        playerSessionMap.put(player1.getUniqueId(), session.getSessionId());
        playerSessionMap.put(player2.getUniqueId(), session.getSessionId());

        startManagedTrade(session, player1, player2);
    }
    
    /**
     * Get active session for player.
     */
    public TradeSession getSession(UUID playerUuid) {
        UUID sessionId = playerSessionMap.get(playerUuid);
        if (sessionId == null) {
            return null;
        }
        return activeSessions.get(sessionId);
    }
    
    /**
     * Check if player is in trade.
     */
    public boolean isTrading(UUID playerUuid) {
        return playerSessionMap.containsKey(playerUuid);
    }
    
    /**
     * Confirm trade for player.
     * Handles large trade confirmation if threshold is exceeded.
     */
    public void confirmTrade(Player player) {
        TradeSession session = getSession(player.getUniqueId());
        if (session == null) {
            return;
        }
        
        if (cancelIfWindowExpired(session, nanoTime.getAsLong())) {
            return;
        }
        session.observeStakes();

        int lockSeconds = session.confirmationSecondsRemaining();
        if (lockSeconds > 0) {
            // An offer changed less than three seconds ago: the other player may not have seen it yet,
            // so this click confirms nothing and says how long is left (approved design
            // m4trade-design.md section 6). The trade itself stays open and editable.
            sendConfirmationLocked(player, lockSeconds);
            return;
        }

        // Check if large trade confirmation is needed
        double threshold = config.getConfirmThreshold();
        double totalMoney = session.getPlayerMoney(player.getUniqueId()) + 
                           session.getOtherPlayerMoney(player.getUniqueId());
        // In long: two offers of up to 2,147,483,647 points each would wrap an int sum below the threshold and skip
        // the large-trade confirmation (Codex run 2 on PR #66).
        long totalExp = (long) session.getPlayerExp(player.getUniqueId())
                       + session.getOtherPlayerExp(player.getUniqueId());
        
        // If already confirmed once (in session), proceed
        if (!session.isConfirmed(player.getUniqueId()) && 
            (totalMoney >= threshold || totalExp >= threshold)) {
            openConfirmPage(session, player);
            return;
        }
        
        session.setConfirmed(player.getUniqueId(), true);
        notifyConfirmation(session, player);
        
        // Check if both confirmed
        if (session.isBothConfirmed()) {
            completeTrade(session);
        }
    }
    
    private void openConfirmPage(TradeSession session, Player player) {
        var windows = managedWindows.get(session.getSessionId());
        if (windows != null) {
            retireMain(windows, player.getUniqueId());
            showReviewWindow(session, player, session.getRevision());
        }
    }

    private static final class Review {
        final TradeSession trade;
        UiSession<?> view;
        Inventory inventory;
        InventoryCloseEvent.Reason closed;

        Review(TradeSession trade, UiSession<Action> view) {
            this.trade = trade;
            this.view = view;
        }

        boolean owns(Inventory top) {
            return inventory != null && inventory.equals(top);
        }
    }

    private void showReviewWindow(TradeSession session, Player player, int shownRevision) {
        showReview(session, player, shownRevision, session.offerConfirmation());
    }

    private void showReview(TradeSession trade, Player player, int revision,
                            TradeSession.OfferConfirmation offer) {
        UUID id = player.getUniqueId();
        var world = player.getWorld();
        try {
            var page = new TradeConfirmPage(this, trade, player);
            var layout = page.page();
            var view = ui.show(player, layout, ShowOptions.builder().timeout(Duration.ofMinutes(10)).build());
            var review = new Review(trade, view);
            reviewWindows.put(id, review);
            java.util.function.Consumer<UiResult<Action>> finish = result -> {
                if (!reviewWindows.remove(id, review) || !isCurrentSession(id, trade)
                        || cancelIfWindowExpired(trade, nanoTime.getAsLong())) return;
                if (player.getWorld() != world) {
                    cancelTrade(player);
                    return;
                }
                if (!player.isOnline() || player.isDead()) {
                    cancelTrade(trade, !player.isOnline() ? tradeText.text("cancel_reason_player_offline") : deathReason(player));
                    return;
                }
                if (result instanceof UiResult.Closed<?> closed) {
                    if (closed.reason() == CloseReason.OWNER_UNLOADED) frameworkUnloading = true;
                    if (closed.reason() == CloseReason.PLAYER
                            || review.view.closeCause().orElse(null) == CloseCause.OPEN_REFUSED) {
                        reopenTradeWindow(trade, player);
                    } else {
                        cancelTrade(player);
                    }
                    return;
                }
                trade.observeStakes();
                if (!review.view.wasShown() || !trade.acceptsConfirmation(offer) || revision != trade.getRevision()) {
                    tradeText.send(player, "confirm_page_offer_changed");
                    reopenTradeWindow(trade, player);
                } else if (result instanceof UiResult.Completed<Action> done) {
                    switch (done.value()) {
                        case BACK -> reopenTradeWindow(trade, player);
                        case CONFIRM -> confirmFromPage(trade, player, revision);
                    }
                }
            };
            view.result().thenAcceptAsync(result -> {
                if (result instanceof UiResult.Closed<?> closed && closed.reason() == CloseReason.UNSUPPORTED
                        && reviewWindows.get(id) == review && isCurrentSession(id, trade)
                        && player.isOnline() && !player.isDead() && player.getWorld() == world
                        && !cancelIfWindowExpired(trade, nanoTime.getAsLong())) {
                    trade.observeStakes();
                    if (!trade.acceptsConfirmation(offer) || revision != trade.getRevision()) {
                        finish.accept(new UiResult.Completed<>(Action.BACK));
                        return;
                    }
                    showReviewGrid(page, review, finish);
                } else {
                    finish.accept(result);
                }
            }, scheduler.entity(player)).exceptionally(error -> {
                logQuietly(() -> plugin.getLogger().error(error, "Could not process trade review"));
                return null;
            });
        } catch (RuntimeException failure) {
            closeReviewWindow(trade, id);
            logQuietly(() -> plugin.getLogger().error(failure, "Could not open trade review"));
            reopenTradeWindow(trade, player);
        }
    }

    private void showReviewGrid(TradeConfirmPage page, Review review,
                                java.util.function.Consumer<UiResult<Action>> finish) {
        var player = page.viewer();
        var id = player.getUniqueId();
        var executor = scheduler.entity(player);
        java.util.function.Function<Action, GridAction> button = action -> click ->
                executor.execute(() -> {
                    if (reviewWindows.get(id) != review || click.session() != review.view
                            || !review.view.isOpen() || review.closed != null
                            || !review.owns(player.getOpenInventory().getTopInventory())) return;
                    review.view.close();
                    finish.accept(new UiResult.Completed<>(action));
                });
        try {
            var grid = page.showGrid(ui, button.apply(Action.BACK), button.apply(Action.CONFIRM));
            review.view = grid;
            if (reviewWindows.get(id) != review) {
                grid.close();
                return;
            }
            if (grid.wasShown() && grid.isOpen()) {
                review.inventory = player.getOpenInventory().getTopInventory();
            }
            grid.result().thenAcceptAsync(result -> {
                var reason = result instanceof UiResult.Closed<?> closed ? closed.reason() : CloseReason.INTERRUPTED;
                if (reason == CloseReason.PLAYER && review.closed != InventoryCloseEvent.Reason.PLAYER) {
                    reason = CloseReason.INTERRUPTED;
                }
                finish.accept(new UiResult.Closed<>(reason));
            }, executor);
        } catch (RuntimeException failure) {
            logQuietly(() -> plugin.getLogger().error(failure, "Could not open trade review grid"));
            finish.accept(new UiResult.Closed<>(CloseReason.INTERRUPTED));
        }
    }

    public void observeWindowOpen(Player player, Inventory inventory) {
        UUID viewer = player.getUniqueId();
        var trade = getSession(viewer);
        if (trade == null || !isCurrentSession(viewer, trade)) {
            return;
        }
        // Grid presentation may be deferred until the next tick. Capture the actual open event.
        var review = reviewWindows.get(viewer);
        if (review != null && review.trade == trade && review.view instanceof GridSession
                && review.inventory == null && inventory.getSize() == TradeGUI.SIZE) {
            review.inventory = inventory;
        }
        var windows = managedWindows.get(trade.getSessionId());
        var main = windows == null ? null : windows.main.get(viewer);
        if (main != null) {
            main.observeOpen(inventory);
        }
    }

    public void observeDeath(Player player, PlayerDeathEvent event) {
        var windows = managedWindows.get(playerSessionMap.get(player.getUniqueId()));
        if (windows != null) {
            windows.activeDeath = event;
        }
    }

    private Text deathReason(Player player) {
        return tradeText.text("cancel_reason_player_died", arg("player", player.getName()));
    }

    public void setDeathReason(Player player, boolean dying) {
        var windows = managedWindows.get(playerSessionMap.get(player.getUniqueId()));
        if (windows != null) {
            windows.deathCloseReason = dying ? deathReason(player) : null;
        }
    }

    public void observeReviewClose(InventoryCloseEvent event) {
        var review = reviewWindows.get(event.getPlayer().getUniqueId());
        if (review != null && review.owns(event.getInventory())) review.closed = event.getReason();
        // Keep the cause until the deferred main or review result cancels this trade.
        if (event.getReason() == InventoryCloseEvent.Reason.DEATH && event.getPlayer() instanceof Player player
                && isManagedTradeWindow(player, event.getInventory())) {
            setDeathReason(player, true);
        }
    }

    public boolean isManagedTradeWindow(Player player, Inventory inventory) {
        UUID viewer = player.getUniqueId();
        var trade = getSession(viewer);
        if (trade == null) {
            return false;
        }
        var windows = managedWindows.get(trade.getSessionId());
        var main = windows == null ? null : windows.main.get(viewer);
        var review = reviewWindows.get(viewer);
        return (main != null && main.isOpenedInventory(inventory))
                || (review != null && review.trade == trade && review.owns(inventory));
    }

    private boolean closeReviewWindow(TradeSession session, UUID playerId) {
        var review = reviewWindows.get(playerId);
        if (review == null || review.trade != session) {
            return false;
        }
        reviewWindows.remove(playerId);
        if (review.view != null) {
            review.view.close();
        }
        return true;
    }

    /**
     * The confirmation page's Confirm button: marks {@code player} confirmed on the offer the page
     * showed. If either offer changed while the page was open, nothing is confirmed and the player is
     * sent back to the trade window to look again, because the page's figures are no longer the trade.
     */
    private void confirmFromPage(TradeSession session, Player player, int shownRevision) {
        UUID uuid = player.getUniqueId();
        if (!isCurrentSession(uuid, session)) {
            return;
        }
        if (cancelIfWindowExpired(session, nanoTime.getAsLong())) {
            return;
        }
        if (session.getRevision() != shownRevision) {
            tradeText.send(player, "confirm_page_offer_changed");
            reopenTradeWindow(session, player);
            return;
        }
        // The page's final confirmation is held to the same lock as the trade window's button.
        if (!session.setConfirmed(uuid, true)) {
            sendConfirmationLocked(player, session.confirmationSecondsRemaining());
            return;
        }
        notifyConfirmation(session, player);
        // The same completion the below-threshold path performs: a large trade used to stop here with
        // both players confirmed and never complete (UltiKits/UltiTrade#21).
        if (session.isBothConfirmed()) {
            completeTrade(session);
            return;
        }
        reopenTradeWindow(session, player);
        repaintOpenTradeWindows(session);
    }

    /** Opens a fresh trade window for {@code player} on the next tick, if they are still in this trade. */
    private void reopenTradeWindow(TradeSession session, Player player) {
        scheduler.global().runLater(Duration.ofMillis(50), () -> {
            var windows = managedWindows.get(session.getSessionId());
            UUID viewer = player.getUniqueId();
            if (windows != null && isCurrentSession(viewer, session) && !windows.main.containsKey(viewer)
                    && !reviewWindows.containsKey(viewer) && !windows.forms.containsKey(viewer)) {
                openMainWindow(session, windows, player);
            }
        });
    }

    private void repaintOpenTradeWindows(TradeSession session) {
        var windows = managedWindows.get(session.getSessionId());
        if (windows != null) {
            windows.main.values().forEach(TradeMainWindow::redraw);
        }
    }

    /**
     * Whether {@code session} is still {@code playerUuid}'s running trade. A delayed task decides from
     * this, never from whether the player is trading at all: by the time it runs the player may be in
     * a different, newer trade.
     */
    private boolean isCurrentSession(UUID playerUuid, TradeSession session) {
        return !shuttingDown && !frameworkUnloading && getSession(playerUuid) == session
                && session.getState() == TradeSession.TradeState.TRADING;
    }

    private void startManagedTrade(TradeSession trade, Player first, Player second) {
        try {
            var titles = Map.of(first.getUniqueId(), tradeTitle(first, second), second.getUniqueId(), tradeTitle(second, first));
            var escrow = new TradeEscrow(ui, trade, owner -> canEdit(trade, owner),
                    owner -> stakeChanged(trade, owner),
                    (owner, items) -> holdUnloadedStake(trade, owner, items));
            var windows = new ManagedWindows(escrow, titles);
            managedWindows.put(trade.getSessionId(), windows);
            openMainWindow(trade, windows, first);
            if (isCurrentSession(second.getUniqueId(), trade)) {
                openMainWindow(trade, windows, second);
            }
            if (trade.getWindowTimeoutSeconds() > 0 && isCurrentSession(first.getUniqueId(), trade)) {
                notifyWindowLifetime(trade, "window_timeout_started", trade.getWindowTimeoutSeconds());
            }
            playSound(first, Sound.BLOCK_CHEST_OPEN);
            playSound(second, Sound.BLOCK_CHEST_OPEN);
        } catch (RuntimeException failure) {
            logQuietly(() -> plugin.getLogger().error(failure, "Could not open trade windows"));
            cancelTrade(trade, tradeText.text("cancel_reason_window_refused"));
        }
    }

    private void stakeChanged(TradeSession trade, UUID owner) {
        if (shuttingDown || trade.getState() != TradeSession.TradeState.TRADING) {
            return;
        }
        // Snapshot and serialize Bukkit objects here. Only the detached YAML goes to the writer.
        try {
            var items = trade.snapshotStake(owner);
            trade.trackStakeSave(journal.save(trade.getSessionId() + "_" + owner, owner,
                    serializeStacks(items), items.size()));
        } catch (RuntimeException failure) {
            trade.trackStakeSave(CompletableFuture.failedFuture(failure));
        }
        if (trade.observeStakes()) {
            repaintOpenTradeWindows(trade);
        }
    }

    private Text tradeTitle(Player viewer, Player other) {
        return Text.literal(tradeText.render(viewer, tradeText.configured("gui_title", config.getGuiTitle(), other.getName())));
    }

    private void openMainWindow(TradeSession trade, ManagedWindows windows, Player player) {
        UUID playerId = player.getUniqueId();
        if (!player.isOnline() || cancelIfWindowExpired(trade, nanoTime.getAsLong())) {
            if (!player.isOnline()) {
                cancelTrade(trade, tradeText.text("cancel_reason_player_offline"));
            }
            return;
        }
        retireMain(windows, playerId);
        try {
            var main = new TradeMainWindow(this, trade, player, windows.escrow, windows.titles.get(playerId));
            windows.main.put(playerId, main);
            main.open(ui).result().thenAccept(result -> {
                if (result instanceof UiResult.Closed<?> closed && closed.reason() == CloseReason.OWNER_UNLOADED) {
                    frameworkUnloading = true;
                }
                if (!windows.main.remove(playerId, main) || !isCurrentSession(playerId, trade)) {
                    return;
                }
                if (result instanceof UiResult.Closed<?> closed && closed.reason() == CloseReason.DISCONNECTED) {
                    cancelTrade(trade, tradeText.text("cancel_reason_player_offline"));
                } else if (!main.wasOpened()) {
                    cancelTrade(trade, tradeText.text("cancel_reason_window_refused"));
                } else {
                    cancelTrade(player);
                }
            });
        } catch (RuntimeException failure) {
            logQuietly(() -> plugin.getLogger().error(failure, "Could not open trade window"));
            cancelTrade(trade, tradeText.text("cancel_reason_window_refused"));
        }
    }

    private static void retireMain(ManagedWindows windows, UUID viewer) {
        var main = windows.main.remove(viewer);
        if (main != null && main.view() != null) {
            main.view().close();
        }
    }

    private boolean canEdit(TradeSession trade, UUID viewer) {
        var windows = managedWindows.get(trade.getSessionId());
        var main = windows == null ? null : windows.main.get(viewer);
        return journal != null && !trade.stakeSaveFailed()
                && isCurrentSession(viewer, trade) && trade.getWindowSecondsRemaining(nanoTime.getAsLong()) != 0
                && main != null && main.view() != null && main.view().isOpen();
    }

    private boolean currentMain(GridClick click, TradeSession trade) {
        UUID viewer = click.viewer().getUniqueId();
        var windows = managedWindows.get(trade.getSessionId());
        var main = windows == null ? null : windows.main.get(viewer);
        return main != null && main.view() == click.session() && click.viewer().isOnline()
                && isCurrentSession(viewer, trade) && !cancelIfWindowExpired(trade, nanoTime.getAsLong());
    }

    public void confirmFromTradeView(GridClick click, TradeSession trade, TradeSession.OfferConfirmation offer) {
        if (!currentMain(click, trade)) {
            return;
        }
        trade.observeStakes();
        if (!trade.acceptsConfirmation(offer)) {
            repaintOpenTradeWindows(trade);
            return;
        }
        Player player = click.viewer();
        if (trade.isConfirmed(player.getUniqueId())) {
            cancelConfirmation(player);
        } else {
            confirmTrade(player);
        }
        repaintOpenTradeWindows(trade);
    }

    public void cancelFromTradeView(GridClick click, TradeSession trade) {
        if (currentMain(click, trade)) {
            cancelTrade(click.viewer());
        }
    }

    // Keep the original field and prefill limit even on frameworks supporting longer text.
    private static final int AMOUNT_INPUT_LIMIT = 256;

    public void openTradeAmount(GridClick click, TradeSession trade, TradeSession.OfferConfirmation offer, boolean money) {
        if (!currentMain(click, trade)) {
            return;
        }
        trade.observeStakes();
        if (!trade.matchesOffer(offer) || (money ? !hasEconomy() : !config.isEnableExpTrade())) {
            repaintOpenTradeWindows(trade);
            return;
        }
        Player player = click.viewer();
        UUID playerId = player.getUniqueId();
        if (!money && !isExperienceTotalReadable(player)) {
            tradeText.send(player, "exp_total_unreadable");
            return;
        }
        var windows = managedWindows.get(trade.getSessionId());
        String current = money ? moneyInputValue(trade.getPlayerMoney(playerId)) : Integer.toString(trade.getPlayerExp(playerId));
        var prompt = tradeText.text(money ? "input_money_prompt" : "input_exp_prompt");
        var input = TextInput.builder("amount", prompt).initial(current).maxLength(AMOUNT_INPUT_LIMIT).build();
        var form = Form.builder(prompt).input(input);
        if (!money) {
            form.addBody(tradeText.text("input_exp_current", arg("amount", getTotalExperience(player))));
        }
        retireMain(windows, playerId);
        try {
            String partner = trade.getPlayerName(trade.getOtherPlayer(playerId));
            String offered = money ? displayMoney(trade.getPlayerMoney(playerId)) : current;
            Text available = money ? balanceSnapshot(player) : Text.plain(Integer.toString(getTotalExperience(player)));
            var page = new TradeAmountPanel(tradeText, player).page(form.build(), input, money, partner, offered, available);
            var view = ui.show(player, page, ShowOptions.builder().timeout(Duration.ofSeconds(10)).build());
            windows.forms.put(playerId, view);
            view.result().thenAccept(result -> {
                if (result instanceof UiResult.Closed<?> closed && closed.reason() == CloseReason.OWNER_UNLOADED) {
                    frameworkUnloading = true;
                }
                if (!windows.forms.remove(playerId, view) || !isCurrentSession(playerId, trade)) {
                    return;
                }
                if (!player.isOnline()) {
                    cancelTrade(trade, tradeText.text("cancel_reason_player_offline"));
                    return;
                }
                if (cancelIfWindowExpired(trade, nanoTime.getAsLong())) {
                    return;
                }
                try {
                    if (result instanceof UiResult.Completed<FormResponse> completed) {
                        trade.observeStakes();
                        if (trade.matchesOffer(offer)) {
                            applyTradeAmount(trade, player, money, completed.value().get(input).trim());
                        } else {
                            tradeText.send(player, "input_offer_changed");
                        }
                    } else if (result instanceof UiResult.Closed<?> closed) {
                        switch (closed.reason()) {
                            case PLAYER -> tradeText.send(player, "input_cancelled");
                            case UNSUPPORTED -> tradeText.send(player, "input_unsupported");
                            case TIMED_OUT -> tradeText.send(player, "input_timed_out");
                        }
                    }
                } finally {
                    repaintOpenTradeWindows(trade);
                    reopenTradeWindow(trade, player);
                }
            });
        } catch (RuntimeException failure) {
            var abandoned = windows.forms.remove(playerId);
            if (abandoned != null) {
                abandoned.close();
            }
            logQuietly(() -> plugin.getLogger().error(failure, "Could not open trade amount form"));
            reopenTradeWindow(trade, player);
        }
    }

    private Text balanceSnapshot(Player player) {
        try {
            double balance = ((Economy) economy).getBalance(player);
            if (Double.isFinite(balance)) {
                return Text.plain(displayMoney(balance));
            }
        } catch (RuntimeException | LinkageError unavailable) {
            // A failed preview must not prevent clearing an existing offer.
        }
        return tradeText.text("input_unknown");
    }

    private static String displayMoney(double amount) {
        String plain = exactAmount(amount);
        return plain.length() <= 24 ? plain : Double.toString(amount);
    }

    private static String moneyInputValue(double amount) {
        String plain = exactAmount(amount);
        return plain.length() <= AMOUNT_INPUT_LIMIT ? plain : Double.toString(amount);
    }

    private void applyTradeAmount(TradeSession trade, Player player, boolean money, String input) {
        try {
            double value = Double.parseDouble(input) + 0.0; // Normalize negative zero before comparison and display.
            if (!Double.isFinite(value)) {
                tradeText.send(player, "invalid_amount");
            } else if (value < 0) {
                tradeText.send(player, "amount_negative");
            } else if (money) {
                Economy provider = (Economy) economy;
                if (value != 0 && (!config.isEnableMoneyTrade() || provider == null)) {
                    tradeText.send(player, "money_unavailable");
                } else if (value != 0 && provider.getBalance(player) < value) {
                    tradeText.send(player, "insufficient_money");
                } else {
                    trade.setMoney(player.getUniqueId(), value);
                    tradeText.send(player, "money_set", arg("amount", value));
                }
            } else {
                int experience = new BigDecimal(input).intValueExact();
                if (experience > 0 && !config.isEnableExpTrade()) {
                    tradeText.send(player, "exp_unavailable");
                } else if (experience > 0 && !isExperienceTotalReadable(player)) {
                    tradeText.send(player, "exp_total_unreadable");
                } else if (getTotalExperience(player) < experience) {
                    tradeText.send(player, "insufficient_exp");
                } else {
                    trade.setExp(player.getUniqueId(), experience);
                    tradeText.send(player, "exp_set", arg("amount", experience));
                }
            }
        } catch (NumberFormatException | ArithmeticException invalid) {
            tradeText.send(player, "invalid_amount");
        }
    }

    @Scheduled(period = 1, async = false)
    public void refreshConfirmationCountdowns() {
        for (var write : List.copyOf(settlements.keySet())) {
            if (write.isDone()) {
                settlements.remove(write).run();
            }
        }
        int now = Bukkit.getCurrentTick();
        if (recovery == null && recoveryNotice.due(now)) {
            recovery = journal.retryRecovery(Set.copyOf(activeSessions.keySet()));
        }
        if (recovery != null && recovery.isDone()) {
            if (recovery.isCompletedExceptionally()) {
                recoveryNotice.failed(now, plugin.getLogger(), recovery.exceptionNow(), "");
            } else {
                recoveryNotice.succeeded(plugin.getLogger());
            }
            earlyJoins.addAll(journal.recoveredOwners());
            recovery = null;
            for (UUID id : earlyJoins) {
                Player player = Bukkit.getPlayer(id);
                if (player != null) {
                    deliverPendingReturns(player);
                }
            }
            earlyJoins.clear();
        }
        noticeCleanup(now);
        if (stakeTransfers.values().stream().anyMatch(transfer -> transfer.write != null
                && transfer.write.outcome() != ReturnWrite.Outcome.WRITING)) {
            processReturns(null, false);
        }
        handOverReadReturns(Bukkit::getPlayer);
        for (TradeSession trade : activeSessions.values()) {
            if (trade.stakeSaveFailed()) {
                plugin.getLogger().error(trade.stakeSaveFailure(), "Could not save active trade stakes: " + trade.getSessionId());
                cancelTrade(trade, tradeText.text("cancel_reason_stake_save"));
            }
        }
        for (var windows : managedWindows.values()) {
            windows.main.values().forEach(TradeMainWindow::refreshCountdown);
        }
    }

    /**
     * Notify other player of confirmation.
     */
    private void notifyConfirmation(TradeSession session, Player confirmer) {
        Player other = Bukkit.getPlayer(session.getOtherPlayer(confirmer.getUniqueId()));
        if (other != null) {
            tradeText.send(other, "other_confirmed", arg("player", confirmer.getName()));
            playSound(other, Sound.BLOCK_NOTE_BLOCK_PLING);
        }
    }
    
    /**
     * Cancel confirmation.
     */
    public void cancelConfirmation(Player player) {
        TradeSession session = getSession(player.getUniqueId());
        if (session == null) {
            return;
        }
        
        session.setConfirmed(player.getUniqueId(), false);
    }
    
    /**
     * Complete the trade.
     */
    public void completeTrade(TradeSession session) {
        if (shuttingDown || !session.stakesSaved() || session.getState() != TradeSession.TradeState.TRADING) {
            return;
        }
        session.setState(TradeSession.TradeState.SETTLING);
        List<StakeTransfer> transfers = startTransfers(session);
        try {
            session.freezeStakes();
            // A payment can disconnect its recipient. Park the exact offers for review
            // before calling the economy, then resume on the server thread next tick.
            if (journal != null) {
                Map<String, StakeJournal.Buyer> buyers = new LinkedHashMap<>();
                for (var transfer : transfers) {
                    if (session.hasBoundStake(transfer.owner) && !transfer.remaining().isEmpty()) {
                        UUID buyer = session.getOtherPlayer(transfer.owner);
                        buyers.put(transfer.key(),
                                new StakeJournal.Buyer(buyer, TradeTerms.of(session, buyer).toYaml()));
                    }
                }
                if (!buyers.isEmpty()) {
                    var write = journal.prepareSettlement(buyers, newClaimMarker());
                    settlements.put(write, () -> finishSettlement(session, transfers, write));
                    return;
                }
            }
            settleTrade(session, transfers);
        } catch (RuntimeException failure) {
            settlementFailed(session, transfers, failure);
        }
    }

    private void finishSettlement(TradeSession session, List<StakeTransfer> transfers, CompletableFuture<Void> write) {
        try {
            write.join();
            settleTrade(session, transfers);
        } catch (RuntimeException failure) {
            settlementFailed(session, transfers, failure);
        }
    }

    private void settlementFailed(TradeSession session, List<StakeTransfer> transfers, RuntimeException failure) {
        logQuietly(() -> plugin.getLogger().error(failure, "Trade settlement failed: " + session.getSessionId()));
        if (session.getState() == TradeSession.TradeState.SETTLING) {
            if (transfers.get(0).paid) {
                processReturns(session.getSessionId(), false);
                finishTrade(session, TradeSession.TradeState.COMPLETED);
            } else {
                cancelSettlement(session, null);
            }
        }
    }

    private void settleTrade(TradeSession session, List<StakeTransfer> transfers) {
        if (session.getWindowSecondsRemaining(nanoTime.getAsLong()) == 0) {
            cancelSettlement(session, tradeText.text("cancel_reason_window_timeout"));
            return;
        }
        Player player1 = Bukkit.getPlayer(session.getPlayer1());
        Player player2 = Bukkit.getPlayer(session.getPlayer2());
        
        if (player1 == null || player2 == null) {
            cancelSettlement(session, tradeText.text("cancel_reason_player_offline"));
            return;
        }
        // The respawn discards the experience a dead player is given. Their death did not end the trade itself, because
        // it came while the offers were being reserved for the settlement.
        if (player1.isDead() || player2.isDead()) {
            cancelSettlement(session, deathReason(player1.isDead() ? player1 : player2));
            return;
        }
        for (StakeTransfer transfer : transfers) {
            transfer.take();
        }
        
        double moneyTax = 0;
        long expTax = 0;

        double money1 = session.getPlayerMoney(session.getPlayer1());
        double money2 = session.getPlayerMoney(session.getPlayer2());
        // Read the provider once: a reload may replace it at any time.
        Economy currentEconomy = (Economy) economy;
        boolean moneyAvailable = currentEconomy != null && config.isEnableMoneyTrade();

        // Never move items or experience while silently dropping offered money (UltiKits/UltiTrade#26):
        // money is only withdrawn here, so cancelling leaves every balance untouched and returns items.
        if ((money1 > 0 || money2 > 0) && !moneyAvailable) {
            cancelSettlement(session, tradeText.text("cancel_reason_money_unavailable"));
            return;
        }

        // The same rule for experience: an offer is never dropped while the items still move.
        int exp1 = session.getPlayerExp(session.getPlayer1());
        int exp2 = session.getPlayerExp(session.getPlayer2());
        boolean expAvailable = config.isEnableExpTrade();
        if ((exp1 > 0 || exp2 > 0) && !expAvailable) {
            cancelSettlement(session, tradeText.text("cancel_reason_exp_unavailable"));
            return;
        }
        // Every check runs before anything moves: a trade cancelled by a check leaves every balance,
        // every experience level and every item where it was (UltiKits/UltiTrade#58).
        double taxRate = config.getTradeTax();
        if (moneyAvailable) {
            if (money1 > 0 && currentEconomy.getBalance(player1) < money1) {
                cancelSettlement(session, tradeText.text("cancel_reason_insufficient_money", arg("player", player1.getName())));
                return;
            }
            if (money2 > 0 && currentEconomy.getBalance(player2) < money2) {
                cancelSettlement(session, tradeText.text("cancel_reason_insufficient_money", arg("player", player2.getName())));
                return;
            }
        }
        if (expAvailable) {
            // A total above Integer.MAX_VALUE is read capped, and the rebuild below would set the sender to the cap less
            // the offer, taking far more than offered: such an offer is refused (UltiKits/UltiTrade#65, gate-1 F1).
            if (exp1 > 0 && !isExperienceTotalReadable(player1)) {
                cancelSettlement(session, tradeText.text("cancel_reason_exp_unreadable", arg("player", player1.getName())));
                return;
            }
            if (exp2 > 0 && !isExperienceTotalReadable(player2)) {
                cancelSettlement(session, tradeText.text("cancel_reason_exp_unreadable", arg("player", player2.getName())));
                return;
            }
            if (exp1 > 0 && getTotalExperience(player1) < exp1) {
                cancelSettlement(session, tradeText.text("cancel_reason_insufficient_exp", arg("player", player1.getName())));
                return;
            }
            if (exp2 > 0 && getTotalExperience(player2) < exp2) {
                cancelSettlement(session, tradeText.text("cancel_reason_insufficient_exp", arg("player", player2.getName())));
                return;
            }
        }

        // Money is settled before experience or items move (maintainer decision of 2026-10-04,
        // UltiKits/UltiTrade#58). A balance can still change between the check above and the withdrawal
        // (another server sharing the economy's database, an asynchronous plugin), so the economy's own
        // answer decides.
        if (moneyAvailable && !settleMoney(session, currentEconomy, player1, player2, money1, money2, taxRate)) {
            return;
        }
        if (moneyAvailable) {
            moneyTax = money1 * taxRate + money2 * taxRate;
        }
        for (StakeTransfer transfer : transfers) {
            transfer.paid = true;
            transfer.recipient = session.getOtherPlayer(transfer.owner);
        }

        // Handle experience transfer
        if (expAvailable) {
            double expTaxRate = config.getExpTaxRate();
            int tax1 = experienceTax(exp1, expTaxRate);
            int tax2 = experienceTax(exp2, expTaxRate);
            expTax = (long) tax1 + tax2; // in long: two taxes near the int range would wrap (Codex run 2 on PR #66)
            // Both senders' totals are read before any experience moves, both senders rebuilt, and only then is
            // either side paid: a total read after its owner received the other offer can exceed the int range and
            // read capped, and a rebuild from it would take the remainder off the cap (Codex run 1 on PR #66).
            int remaining1 = exp1 > 0 ? getTotalExperience(player1) - exp1 : 0;
            int remaining2 = exp2 > 0 ? getTotalExperience(player2) - exp2 : 0;
            if (exp1 > 0) {
                setTotalExperience(player1, remaining1);
            }
            if (exp2 > 0) {
                setTotalExperience(player2, remaining2);
            }
            if (exp1 > 0) {
                player2.giveExp(exp1 - tax1);
            }
            if (exp2 > 0) {
                player1.giveExp(exp2 - tax2);
            }
        }
        
        processReturns(session.getSessionId(), false);
        finishTrade(session, TradeSession.TradeState.COMPLETED);

        // After the state change and the cleanup, so that a failure here cannot leave a paid trade
        // that the pending close event can still cancel and refund a second time (UltiKits/UltiTrade#34).
        logService.logCompletedTrade(session, player1, player2, moneyTax, expTax);
        
        // Notify players
        Text completeMsg = tradeText.configured("trade_complete", config.getTradeCompleteMessage());
        tradeText.send(player1, completeMsg);
        tradeText.send(player2, completeMsg);
        
        // Play success effects
        playSuccessEffects(player1);
        playSuccessEffects(player2);
    }
    
    /**
     * Move both sides' money, all or nothing (maintainer decision of 2026-10-04, UltiKits/UltiTrade#58).
     * Returns whether it moved; when it did not, the trade has been cancelled -- nothing paid, every
     * payer refunded, no tax taken, every stake returned -- and both players told.
     * <p>
     * Both sides are withdrawn first. A withdrawal the economy refuses, or one that throws, refunds what
     * was already withdrawn and cancels the trade with a reason telling both players the balance changed
     * and nothing was transferred. Only then are the payees paid, each the payer's amount less the tax.
     * A deposit that is refused or throws cancels the trade the same way: every deposit that already
     * landed is taken back from its payee, and every payer is refunded in full. A refund or a take-back
     * that the economy refuses is logged at SEVERE, naming both players, their UUIDs, the amount and the
     * currency, so an operator can correct the balances by hand; one that throws has only the outcome-unknown
     * line of {@link #moved}, because it may have gone through (gate-1 F6 of PR #66).
     * <p>
     * The economy is passed as {@code Object} and cast where it is used, so no method signature names a
     * Vault type: the class must stay loadable without Vault (UltiKits/UltiTrade#49).
     */
    private boolean settleMoney(TradeSession session, Object economy, Player player1, Player player2,
                                double money1, double money2, double taxRate) {
        Player[] payers = {player1, player2};
        Player[] payees = {player2, player1};
        double[] amounts = {money1, money2};
        double[] netAmounts = {netMoney(money1, taxRate), netMoney(money2, taxRate)};
        boolean[] withdrawn = new boolean[2];
        for (int i = 0; i < 2; i++) {
            if (amounts[i] <= 0) {
                continue;
            }
            if (moved(economy, payers[i], amounts[i], true) != Moved.YES) {
                boolean restored = refundWithdrawn(economy, payers, payees, amounts, withdrawn);
                cancelSettlement(session, restored
                        ? tradeText.text("cancel_reason_money_withdraw_refused", arg("player", payers[i].getName()))
                        : tradeText.text("cancel_reason_money_not_restored"));
                return false;
            }
            withdrawn[i] = true;
        }
        boolean[] deposited = new boolean[2];
        for (int i = 0; i < 2; i++) {
            if (amounts[i] <= 0 || netAmounts[i] == 0) {
                continue;
            }
            if (moved(economy, payees[i], netAmounts[i], false) != Moved.YES) {
                boolean restored = true;
                for (int j = 0; j < 2; j++) {
                    if (!deposited[j]) {
                        continue;
                    }
                    Moved takenBack = moved(economy, payees[j], netAmounts[j], true);
                    if (takenBack == Moved.REFUSED) {
                        logLostMoney("log_trade_money_takeback_failed", economy, payees[j], payers[j], netAmounts[j]);
                    }
                    // UNKNOWN: moved() already logged the outcome-unknown line; a second, certain "take it back by hand"
                    // line would have an operator take it twice if the call went through (gate-1 F6 of PR #66).
                    if (takenBack != Moved.YES) {
                        restored = false;
                    }
                }
                restored &= refundWithdrawn(economy, payers, payees, amounts, withdrawn);
                // "Nothing was transferred" is said only when it is true (gate-1 top-up r3 M1).
                cancelSettlement(session, restored
                        ? tradeText.text("cancel_reason_money_deposit_refused", arg("player", payees[i].getName()))
                        : tradeText.text("cancel_reason_money_not_restored"));
                return false;
            }
            deposited[i] = true;
        }
        return true;
    }

    /**
     * Refund every payer whose withdrawal went through. A refused refund is logged at SEVERE with the certain
     * "give it back by hand" line; a refund that threw has only the outcome-unknown line {@link #moved} logs.
     * Returns whether every refund went through.
     */
    private boolean refundWithdrawn(Object economy, Player[] payers, Player[] payees, double[] amounts, boolean[] withdrawn) {
        boolean all = true;
        for (int i = 0; i < 2; i++) {
            if (!withdrawn[i]) {
                continue;
            }
            Moved refunded = moved(economy, payers[i], amounts[i], false);
            if (refunded == Moved.REFUSED) {
                logLostMoney("log_trade_money_refund_failed", economy, payers[i], payees[i], amounts[i]);
            }
            // UNKNOWN: moved() already logged the outcome-unknown line, which is the only instruction: a certain
            // "give it back by hand" line would have an operator refund twice if the call went through (gate-1 F6).
            if (refunded != Moved.YES) {
                all = false;
            }
        }
        return all;
    }

    /**
     * One withdrawal ({@code withdraw}) or deposit through the economy. Returns whether the economy
     * reported success; a refused response, a missing one and a thrown exception all count as not moved.
     * <p>
     * A thrown exception does not say whether the economy applied the call before it failed (its storage
     * may have committed and then lost the connection), so the trade treats it as not moved and logs one
     * SEVERE line saying the outcome is unknown and naming the player and the exact amount, so an operator
     * can check that balance (UltiKits/UltiTrade#60; maintainer decision of 2026-10-06). Reading the
     * balance again cannot settle it: another writer may have changed it too.
     */
    private Moved moved(Object economy, Player player, double amount, boolean withdraw) {
        try {
            Economy vault = (Economy) economy;
            EconomyResponse response = withdraw ? vault.withdrawPlayer(player, amount) : vault.depositPlayer(player, amount);
            return response != null && response.transactionSuccess() ? Moved.YES : Moved.REFUSED;
        } catch (RuntimeException e) {
            String key = withdraw ? "log_trade_money_withdraw_threw" : "log_trade_money_deposit_threw";
            String line = tradeText.log(key, arg("player", player.getName()),
                    arg("amount", exactAmount(amount))); // exact: the operator checks this amount
            logQuietly(() -> plugin.getLogger().error(e, line));
            return Moved.UNKNOWN;
        }
    }

    /** What one economy call did: moved, refused (certainly not moved), or unknown (it threw). */
    private enum Moved {
        YES, REFUSED, UNKNOWN
    }

    /**
     * {@code amount} in full for an operator's line ({@code 12345678.9}, never {@code 1.23456789E7}). A non-finite
     * amount -- reachable only through a NaN {@code trade-tax}, which the framework refuses at load since
     * UltiTools-Reborn#625 -- is printed as {@code String.valueOf} prints it, because {@code BigDecimal.valueOf} throws for
     * it, and a throw here would escape the money path after money had moved (gate-1 F5 of PR #66).
     */
    public static String exactAmount(double amount) {
        return Double.isFinite(amount) ? BigDecimal.valueOf(amount).toPlainString() : String.valueOf(amount);
    }

    /** The SEVERE line for money a failed trade could not put back: {@code key} says whose and why. */
    private void logLostMoney(String key, Object economy, Player holder, Player other, double amount) {
        String currency;
        try {
            currency = ((Economy) economy).currencyNamePlural();
        } catch (RuntimeException e) {
            currency = "?";
        }
        String line = tradeText.log(key,
                arg("player", holder.getName()),
                arg("uuid", holder.getUniqueId()),
                arg("other", other.getName()),
                arg("other_uuid", other.getUniqueId()),
                arg("amount", exactAmount(amount)), // exact: the operator restores this by hand
                arg("currency", currency));
        logQuietly(() -> plugin.getLogger().error(line));
    }

    /**
     * Cancel a trade.
     */
    public void cancelTrade(TradeSession session, Text reason) {
        cancelTrade(session, reason, null);
    }

    private void cancelTrade(TradeSession session, Text reason, PlayerDeathEvent death) {
        if (session.getState() != TradeSession.TradeState.TRADING) {
            return;
        }
        session.setState(TradeSession.TradeState.CANCELLING);
        var transfers = startTransfers(session);
        session.freezeStakes();
        if (death != null && !death.getKeepInventory()) {
            for (StakeTransfer transfer : transfers) {
                if (transfer.owner.equals(death.getEntity().getUniqueId())) {
                    transfer.take();
                    // Later listeners can edit the drops and still cancel the death.
                    transfer.taken.forEach(item -> death.getDrops().add(item.clone()));
                    deathTransfers.put(death, transfer);
                    finishTransfer(transfer);
                }
            }
        }
        finishCancellation(session, reason);
    }

    private void cancelSettlement(TradeSession session, Text reason) {
        session.setState(TradeSession.TradeState.CANCELLING);
        finishCancellation(session, reason);
    }

    private void finishCancellation(TradeSession session, Text reason) {
        var windows = managedWindows.get(session.getSessionId());
        if (windows != null && windows.deathCloseReason != null) {
            reason = windows.deathCloseReason;
        } else if (windows != null && windows.activeDeath != null && !windows.activeDeath.isCancelled()) {
            reason = deathReason(windows.activeDeath.getEntity());
        }
        if (!shuttingDown) {
            processReturns(session.getSessionId(), false);
        }
        finishTrade(session, stakeTransfers.values().stream().anyMatch(transfer -> transfer.session == session)
                ? TradeSession.TradeState.CANCELLING : TradeSession.TradeState.CANCELLED);
        recordCancellation(session, reason);
    }

    private void recordCancellation(TradeSession session, Text reason) {
        for (UUID participant : Arrays.asList(session.getPlayer1(), session.getPlayer2())) {
            Player player = Bukkit.getPlayer(participant);
            if (player != null) {
                logQuietly(() -> {
                    tradeText.send(player, tradeText.cancellation(player, config.getTradeCancelledMessage(), reason));
                    playFailEffects(player);
                });
            }
        }
        logQuietly(() -> logService.logCancelledTrade(session, reason == null ? null : tradeText.log(reason)));
    }

    private void finishTrade(TradeSession session, TradeSession.TradeState state) {
        session.setState(state);
        cleanupSession(session);
        var windows = managedWindows.remove(session.getSessionId());
        if (windows == null) {
            return;
        }
        for (UUID participant : Arrays.asList(session.getPlayer1(), session.getPlayer2())) {
            retireMain(windows, participant);
            closeReviewWindow(session, participant);
            var form = windows.forms.remove(participant);
            if (form != null) {
                form.close();
            }
        }
    }

    /**
     * Cancel trade by player.
     */
    public void cancelTrade(Player player) {
        cancelTradeByPlayer(player, null);
    }

    public void cancelTradeOnQuit(Player player) {
        leaving = player;
        try {
            cancelTrade(player);
        } finally {
            leaving = null;
        }
    }

    public void cancelTradeOnDeath(PlayerDeathEvent event) {
        keepingInventory = event.getKeepInventory() ? event.getEntity() : null;
        try {
            cancelTradeByPlayer(event.getEntity(), event);
        } finally {
            keepingInventory = null;
        }
    }

    public void finishDeathTransfer(PlayerDeathEvent event) {
        StakeTransfer transfer = deathTransfers.remove(event);
        if (transfer != null && event.isCancelled()) {
            stakeTransfers.put(transfer.key(), transfer);
            keepingInventory = event.getEntity(); // the server revives them after this event
            try {
                processReturns(transfer.session.getSessionId(), transfer.owner, false);
            } finally {
                keepingInventory = null;
            }
        }
    }

    private void cancelTradeByPlayer(Player player, PlayerDeathEvent death) {
        TradeSession session = getSession(player.getUniqueId());
        if (session != null) {
            cancelTrade(session, tradeText.text("cancel_reason_player_cancelled", arg("player", player.getName())), death);
        }
    }
    
    // ==================== Stakes of an owner the server could not find (UltiKits/UltiTrade#32) ====================

    private static final class StakeTransfer {
        final TradeSession session;
        final UUID owner;
        UUID recipient;
        List<ItemStack> taken;
        PendingStakeReturn expected;
        /** The running or just ended try to store {@link #expected}; the items stay in {@link #taken} meanwhile. */
        ReturnWrite write;
        boolean mayHavePersisted;
        boolean paid;
        boolean waitForBuyer;
        /** The module stopped while the trade was open. */
        boolean heldAtStop;
        /** The recipient could not get {@link #taken}, so it is stored for them although they may be online. */
        boolean undelivered;
        /** Part of the stake has reached the recipient or the ground, so its escrow row lists too much. */
        boolean partlyHandedOver;

        StakeTransfer(TradeSession session, UUID owner) {
            this.session = session;
            this.owner = owner;
            recipient = owner;
        }

        String key() {
            return session.getSessionId() + "_" + owner;
        }

        String id() {
            return paid ? session.getSessionId() + "_" + recipient : key();
        }

        List<ItemStack> remaining() {
            return taken == null ? session.snapshotStake(owner) : taken;
        }

        void take() {
            if (taken == null) {
                taken = session.takeStake(owner);
                taken.removeIf(item -> item == null || item.getType().isAir());
            }
        }
    }

    private List<StakeTransfer> startTransfers(TradeSession session) {
        List<StakeTransfer> transfers = Arrays.asList(new StakeTransfer(session, session.getPlayer1()),
                new StakeTransfer(session, session.getPlayer2()));
        for (StakeTransfer transfer : transfers) {
            stakeTransfers.put(transfer.key(), transfer);
        }
        return transfers;
    }

    /**
     * Takes over a stake whose window the framework ends because the module stops. That happens before {@link #shutdown}
     * runs, which hands the items over once every window is closed. Until then nothing else may end the trade.
     */
    private void holdUnloadedStake(TradeSession trade, UUID owner, List<ItemStack> items) {
        frameworkUnloading = true;
        trade.setState(TradeSession.TradeState.CANCELLING);
        var held = new StakeTransfer(trade, owner);
        var transfer = Objects.requireNonNullElse(stakeTransfers.putIfAbsent(held.key(), held), held);
        transfer.taken = items.stream().filter(item -> !item.isEmpty()).map(ItemStack::clone)
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        transfer.heldAtStop = true;
    }

    private void processReturns(UUID sessionId, boolean lastAttempt) {
        processReturns(sessionId, null, lastAttempt);
    }

    private void processReturns(UUID sessionId, UUID joining, boolean lastAttempt) {
        if (processingReturns || stakeTransfers.isEmpty()) {
            return;
        }
        processingReturns = true;
        Set<UUID> readyToClaim = new HashSet<>();
        try {
            boolean checkStorage = lastAttempt || returnBackoff == 0 || Bukkit.getCurrentTick() - nextReturnCheck >= 0;
            for (StakeTransfer transfer : new ArrayList<>(stakeTransfers.values())) {
                if ((sessionId != null && !sessionId.equals(transfer.session.getSessionId()))
                        || (joining != null && !joining.equals(transfer.recipient))
                        || (transfer.session.getState() == TradeSession.TradeState.SETTLING && !transfer.paid)) {
                    continue;
                }
                try {
                    if (transfer.remaining().isEmpty()) {
                        transfer.take();
                        finishTransfer(transfer);
                        continue;
                    }
                    Player recipient = Bukkit.getPlayer(transfer.recipient);
                    if (recipient != null && transfer.expected == null && !transfer.undelivered) {
                        deliverStake(transfer, recipient);
                        if (!transfer.undelivered) {
                            continue;
                        }
                    }
                    if ((checkStorage || transfer.write != null) && !transfer.waitForBuyer) {
                        if (!lastAttempt && !transfer.session.stakesSaved() && !transfer.session.stakeSaveFailed()) {
                            transfer.take();
                            continue;
                        }
                        boolean again = lastAttempt && transfer.write != null;
                        ReturnWrite.Outcome outcome = finishStoredReturn(transfer, recipient, lastAttempt);
                        if (again && outcome == ReturnWrite.Outcome.UNRESOLVED) {
                            outcome = finishStoredReturn(transfer, recipient, true);
                        }
                        if (outcome == ReturnWrite.Outcome.UNRESOLVED && !lastAttempt) {
                            // Tries that ran together and failed together lengthen the delay once.
                            if (returnBackoff == 0 || Bukkit.getCurrentTick() - nextReturnCheck >= 0) {
                                returnBackoff = returnBackoff == 0 ? 20 : Math.min(320, returnBackoff * 2);
                                nextReturnCheck = Bukkit.getCurrentTick() + returnBackoff;
                            }
                            checkStorage = false;
                        } else if (outcome == ReturnWrite.Outcome.STORED || outcome == ReturnWrite.Outcome.NOT_WRITTEN) {
                            returnBackoff = 0;
                        }
                        if (outcome == ReturnWrite.Outcome.STORED && recipient != null) {
                            readyToClaim.add(transfer.recipient);
                        }
                    }
                } catch (RuntimeException failure) {
                    logQuietly(() -> plugin.getLogger().error(failure, "Stake return failed: " + transfer.id()));
                }
                if (lastAttempt && stakeTransfers.containsKey(transfer.key())) {
                    giveUp(transfer);
                }
            }
        } finally {
            processingReturns = false;
        }
        // What was stored within this call is taken up here, because no later call sees it (UltiKits/UltiTrade#166). Only
        // deliverPendingReturns, which names the player and no trade, looks up the saved returns itself.
        if ((joining == null || sessionId != null) && !lastAttempt) {
            for (UUID owner : readyToClaim) {
                Player player = Bukkit.getPlayer(owner);
                if (player != null) {
                    deliverPendingReturns(player);
                }
            }
        }
    }

    private void giveUp(StakeTransfer transfer) {
        reportStake(transfer, transfer.remaining(),
                transfer.expected == null ? "not delivered" : "return outcome unknown", null);
        if (!transfer.partlyHandedOver) {
            undeliveredOnUnload.add(transfer.key());
        }
        finishTransfer(transfer);
    }

    /**
     * Gives the returns that are being stored a limited time to end. One that has not ended by then may not commit any
     * more, unless its commit has begun: the storage closes after this.
     */
    private void awaitReturnWrites() {
        try {
            returnWrites.get(stakeCleanupLimit.toNanos(), java.util.concurrent.TimeUnit.NANOSECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException unfinished) {
            // Each transfer below is judged by its own try.
        }
        for (StakeTransfer transfer : stakeTransfers.values()) {
            if (transfer.write != null && transfer.write.outcome() == ReturnWrite.Outcome.WRITING) {
                transfer.write.abandon();
            }
        }
    }

    /**
     * Waits until the stake rows of returned items are cleaned up, and tries again while that fails, because a row that
     * stays is handed over again after the restart (UltiKits/UltiTrade#140). Rows still open at the limit are named in
     * the console.
     * <p>
     * The server saves players and worlds only after this returns. If the process is killed during a long wait, a
     * cleaned-up row must not have been the only record of its items, so they are saved before another try.
     */
    private void finishStakeCleanup() {
        long deadline = System.nanoTime() + stakeCleanupLimit.toNanos();
        long pause = 100;
        Boolean saved = null; // null: not tried
        Exception failure = null;
        try {
            while (true) {
                long left = Math.max(0, deadline - System.nanoTime());
                try {
                    failure = null;
                    journal.pending().get(saved != null ? left : Math.min(left, QUICK_CLEANUP_NANOS),
                            java.util.concurrent.TimeUnit.NANOSECONDS);
                } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException unfinished) {
                    failure = unfinished;
                }
                boolean running = failure instanceof java.util.concurrent.TimeoutException;
                if (!running && journal.retryableRetirements().isEmpty() || deadline - System.nanoTime() <= 0) {
                    break;
                }
                if (saved == null) {
                    plugin.getLogger().warn("Stake cleanup is waiting for the database, for up to "
                            + stakeCleanupLimit.toSeconds() + " seconds. Do not kill the server meanwhile.");
                    saved = saveReturnedItems();
                }
                if (!running) {
                    if (!saved || deadline - System.nanoTime() <= 0) {
                        break;
                    }
                    Thread.sleep(Math.min(pause, java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(
                            Math.max(0, deadline - System.nanoTime()))));
                    pause = Math.min(pause * 2, 2000);
                    // One at a time, so that a row that cannot be changed does not keep the others.
                    journal.retryableRetirements().forEach(id -> journal.retireAll(Set.of(id), newClaimMarker()));
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            failure = interrupted;
        }
        List<String> open = journal.unretiredStakeIds();
        if (!open.isEmpty()) {
            plugin.getLogger().error(failure != null ? failure : journal.retirementFailure(),
                    "Stake cleanup incomplete at shutdown. The items of these trade_pending_returns rows were already "
                            + "handed on: " + open + ". Check the players' items (with a full inventory they lie at the "
                            + "player's feet, and only that player can pick them up) and delete these rows before the "
                            + "next start, or the items can be handed out again. After a start, /trade pending list shows the rows that are still "
                            + "there.");
        } else if (failure != null) {
            plugin.getLogger().error(failure, "Stake cleanup incomplete at shutdown. Check returns before restart.");
        } else if (saved != null) {
            plugin.getLogger().info("Stake cleanup finished. The returned items will not be handed out again.");
        } else {
            cleanupNotice.succeeded(plugin.getLogger());
        }
    }

    /**
     * Saves the players and then the worlds, as the server's own stop does; an inventory that was full had its items
     * dropped. The rows are still there in between, so a kill there cannot lose the returned items.
     *
     * @return whether everything was saved; the server logs, but does not report, a file it could not write
     */
    private boolean saveReturnedItems() {
        boolean saved = true;
        for (Player player : Bukkit.getOnlinePlayers()) {
            saved &= savedWhileStopping(player.getName(), player::saveData);
        }
        for (World world : Bukkit.getWorlds()) {
            saved &= savedWhileStopping(world.getName(), () -> world.save(true));
        }
        return saved;
    }

    private boolean savedWhileStopping(String name, Runnable save) {
        try {
            save.run();
            return true;
        } catch (RuntimeException unsaved) {
            plugin.getLogger().warn(unsaved, "Could not save " + name + " while the stop waits for the database");
            return false;
        }
    }

    /** A failure is logged by {@link #noticeCleanup}, or by {@link #finishStakeCleanup} during a stop. */
    private void retireStakes(Set<String> ids) {
        if (!ids.isEmpty()) {
            journal.retireAll(ids, newClaimMarker());
        }
    }

    private void noticeCleanup(int now) {
        if (journal == null) {
            return;
        }
        Throwable failure = journal.retirementFailure();
        if (failure != noticedCleanupFailure) {
            noticedCleanupFailure = failure;
            // The row's own ID: without its prefix it is the ID of the owner's return, which may be unclaimed.
            cleanupNotice.failed(now, plugin.getLogger(), failure, " "
                    + journal.failedRetirements().stream().map(StakeJournal::stakeId).sorted().toList());
        } else if (cleanupNotice.failing() && journal.unretiredStakeIds().isEmpty()) {
            cleanupNotice.succeeded(plugin.getLogger());
        }
    }

    private void finishTransfer(StakeTransfer transfer) {
        if (journal != null && transfer.session.hasBoundStake(transfer.owner)
                && !undeliveredOnUnload.contains(transfer.key())
                && !(shuttingDown && managedWindows.containsKey(transfer.session.getSessionId()))) { // see shutdown()
            retireStakes(Set.of(transfer.key()));
        }
        stakeTransfers.remove(transfer.key(), transfer);
        if (transfer.session.getState() == TradeSession.TradeState.CANCELLING
                && !stakeTransfers.values().stream().anyMatch(pending -> pending.session == transfer.session)) {
            transfer.session.setState(TradeSession.TradeState.CANCELLED);
        }
    }

    /**
     * Puts the items into the player's inventory and drops the rest at their feet, where only they can pick it up. The
     * transfer ends when nothing is left; what another plugin does not let drop stays in it and is stored for the player
     * (UltiKits/UltiTrade#156). So is the rest of a player who is leaving, and everything for a dead player, who
     * receives it after the respawn.
     */
    private void deliverStake(StakeTransfer transfer, Player player) {
        transfer.take();
        if (player.isDead() && player != keepingInventory) {
            finishDelivery(transfer, transfer.taken);
            return;
        }
        var inventory = player.getInventory();
        List<ItemStack> stake = transfer.taken;
        transfer.taken = new ArrayList<>(); // whatever happens below, nothing hands these out a second time
        List<ItemStack> overflow = new ArrayList<>();
        for (ItemStack item : stake) {
            try {
                overflow.addAll(inventory.addItem(item.clone()).values());
            } catch (RuntimeException uncertain) {
                reportStake(transfer, Collections.singletonList(item), "inventory movement not verified", uncertain);
            }
        }
        List<ItemStack> refused = player == leaving ? overflow
                : dropStake(transfer, overflow, player.getWorld(), player.getLocation());
        transfer.partlyHandedOver |= amount(refused) < amount(stake);
        finishDelivery(transfer, refused);
    }

    private void finishDelivery(StakeTransfer transfer, List<ItemStack> undelivered) {
        transfer.taken = new ArrayList<>(undelivered);
        transfer.undelivered = !undelivered.isEmpty();
        if (transfer.undelivered) {
            transfer.waitForBuyer = false;
        } else {
            finishTransfer(transfer);
        }
    }

    /**
     * Drops the stacks for the recipient, who alone can take them from the moment they appear, and returns those that
     * another plugin kept out of the world. The server removes such an item at once. {@code isValid} would not tell: it
     * is also false for an item that was dropped in a chunk that is not loaded.
     */
    private List<ItemStack> dropStake(StakeTransfer transfer, List<ItemStack> stacks, World world, Location location) {
        List<ItemStack> refused = new ArrayList<>();
        for (ItemStack stack : stacks) {
            try {
                if (world.dropItemNaturally(location, stack, item -> ReservedDrops.reserve(item, transfer.recipient)).isDead()) {
                    refused.add(stack);
                }
            } catch (RuntimeException uncertain) {
                reportStake(transfer, Collections.singletonList(stack), "drop not verified", uncertain);
            }
        }
        return refused;
    }

    private ReturnWrite.Outcome finishStoredReturn(StakeTransfer transfer, Player recipient, boolean now) {
        ReturnWrite.Outcome outcome = persistReturn(transfer, now);
        if (outcome == ReturnWrite.Outcome.STORED) {
            String summary = summarize(transfer.taken);
            transfer.taken.clear();
            finishTransfer(transfer);
            logSavedReturn(transfer.expected, summary);
        } else if (outcome == ReturnWrite.Outcome.NOT_WRITTEN) {
            transfer.expected = null;
            transfer.mayHavePersisted = false;
            if (transfer.heldAtStop && !transfer.partlyHandedOver) {
                return ReturnWrite.Outcome.UNRESOLVED; // the escrow row still covers them and stays for the next start
            }
            if (recipient != null && transfer.undelivered && !shuttingDown) {
                return ReturnWrite.Outcome.UNRESOLVED; // neither way works now, so the store is tried again later
            }
            transfer.undelivered = false;
            if (recipient != null) {
                deliverStake(transfer, recipient);
            } else if (transfer.paid && transfer.partlyHandedOver) {
                return ReturnWrite.Outcome.UNRESOLVED; // no escrow row will cover the rest after a stop
            } else if (transfer.paid) {
                transfer.waitForBuyer = true;
            } else {
                return fallbackReturn(transfer, now);
            }
        }
        return outcome;
    }

    private ReturnWrite.Outcome fallbackReturn(StakeTransfer transfer, boolean now) {
        if (!transfer.owner.equals(transfer.recipient)) {
            return ReturnWrite.Outcome.UNRESOLVED;
        }
        Location where = lastKnownLocation(transfer.owner);
        if (where != null) {
            transfer.take();
            World world = where.getWorld();
            List<ItemStack> refused = dropStake(transfer, transfer.taken, world, where);
            List<ItemStack> dropped = new ArrayList<>(transfer.taken);
            dropped.removeIf(stack -> refused.stream().anyMatch(kept -> kept == stack));
            if (dropped.isEmpty()) {
                return ReturnWrite.Outcome.UNRESOLVED;
            }
            int count = dropped.size();
            String summary = summarize(dropped);
            transfer.partlyHandedOver = true;
            transfer.taken = new ArrayList<>(refused);
            if (refused.isEmpty()) {
                finishTransfer(transfer);
            }
            logQuietly(() -> plugin.getLogger().error(new IllegalStateException("Pending return not saved"),
                    tradeText.log("log_pending_return_save_failed",
                            arg("player", describeOwner(transfer.owner)),
                            arg("count", String.valueOf(count)),
                            arg("location", world.getName() + " " + where.getBlockX() + " " + where.getBlockY() + " " + where.getBlockZ()),
                            arg("items", summary))));
            return refused.isEmpty() ? ReturnWrite.Outcome.NOT_WRITTEN : ReturnWrite.Outcome.UNRESOLVED;
        }
        UUID initiator = transfer.session.getPlayer1();
        if (transfer.owner.equals(initiator)) {
            return ReturnWrite.Outcome.UNRESOLVED;
        }
        transfer.recipient = initiator;
        logQuietly(() -> plugin.getLogger().warn(tradeText.log("log_pending_return_redirected",
                arg("owner", describeOwner(transfer.owner)),
                arg("recipient", describeOwner(initiator)),
                arg("items", summarize(transfer.remaining())))));
        Player player = Bukkit.getPlayer(initiator);
        if (player == null) {
            return finishStoredReturn(transfer, null, now);
        }
        deliverStake(transfer, player);
        logQuietly(() -> tradeText.send(player, "message_pending_return_redirected"));
        return ReturnWrite.Outcome.NOT_WRITTEN;
    }

    /**
     * Stores the items as a return, off the server thread unless {@code now} is set. While that takes, the answer is
     * {@code WRITING}, {@code expected} is set and nothing else gives the items to anybody; the call after
     * the try has ended takes its result.
     */
    private ReturnWrite.Outcome persistReturn(StakeTransfer transfer, boolean now) {
        if (transfer.write == null) {
            if (pendingReturns == null) {
                return transfer.expected == null ? ReturnWrite.Outcome.NOT_WRITTEN : ReturnWrite.Outcome.UNRESOLVED;
            }
            boolean retry = transfer.expected != null;
            if (!retry) {
                transfer.take();
                PendingStakeReturn entry = new PendingStakeReturn();
                entry.setId(transfer.id());
                entry.setOwnerUuid(transfer.recipient.toString());
                entry.setItems(serializeStacks(transfer.taken));
                entry.setStackCount(transfer.taken.size());
                entry.setCreatedAt(System.currentTimeMillis());
                transfer.expected = entry;
            }
            boolean online = Bukkit.getPlayer(transfer.recipient) != null && !transfer.undelivered;
            var write = new ReturnWrite(pendingReturns, transfer.expected,
                    journal != null && transfer.session.hasBoundStake(transfer.owner)
                            ? StakeJournal.stakeId(transfer.key()) : null,
                    retry, transfer.mayHavePersisted, online, localPendingStore,
                    (text, failure) -> logQuietly(() -> plugin.getLogger().warn(failure, text)));
            transfer.write = write;
            if (now) {
                write.run();
            } else {
                returnWrites = returnWrites.handleAsync((ignored, earlier) -> {
                    write.run();
                    return (Void) null;
                }, returnWriter).whenComplete((ignored, brokenOff) -> write.end(brokenOff));
            }
        }
        ReturnWrite.Outcome outcome = transfer.write.outcome();
        if (outcome == ReturnWrite.Outcome.WRITING) {
            return outcome;
        }
        boolean nothingTried = outcome == ReturnWrite.Outcome.NOT_WRITTEN && transfer.write.skipped();
        transfer.mayHavePersisted = transfer.write.mayHavePersisted();
        transfer.write = null;
        if (nothingTried && Bukkit.getPlayer(transfer.recipient) == null) {
            transfer.expected = null; // the recipient left again: this was no refusal, so it is stored after all
            return ReturnWrite.Outcome.UNRESOLVED;
        }
        return outcome;
    }

    private void reportStake(StakeTransfer transfer, List<ItemStack> stacks, String outcome, Throwable cause) {
        logQuietly(() -> plugin.getLogger().error(cause, "Stake " + outcome + ": " + transfer.id()
                + "; original owner " + transfer.owner + "; recipient " + transfer.recipient
                + "; items " + summarize(stacks) + "\n" + serializeStacks(stacks)));
    }

    private void logSavedReturn(PendingStakeReturn entry, String summary) {
        logQuietly(() -> plugin.getLogger().warn(tradeText.log("log_pending_return_saved",
                arg("player", describeOwner(UUID.fromString(entry.getOwnerUuid()))),
                arg("count", String.valueOf(entry.getStackCount())),
                arg("items", summary))));
    }

    private IllegalStateException pendingReturnFailure(String reason, PendingStakeReturn entry,
            UUID originalOwner, String summary, Exception cause) {
        String details = reason + ": " + entry.getId() + "; original owner " + originalOwner
                + "; recipient " + entry.getOwnerUuid() + "; items " + summary;
        logQuietly(() -> plugin.getLogger().error(cause,
                tradeText.log("log_pending_return_storage_failed",
                        arg("owner", describeOwner(originalOwner)),
                        arg("recipient", entry.getOwnerUuid()),
                        arg("id", entry.getId()),
                        arg("items", summary))));
        return new IllegalStateException(details, cause);
    }

    /**
     * Hand a joining player what fits of every stake saved for them, and
     * keep the rest listed for a later join (maintainer answers of 2026-09-24, amended 2026-09-25 for
     * this step: 「只发装得下的，其余留在列表」).
     * <p>
     * <b>Claim before handing over</b> (maintainer decision of 2026-10-04, UltiKits/UltiTrade#55). Servers
     * sharing one database share the list, but each keeps its own player files, so the hand-over's state is
     * kept in the list itself. Before anything is handed over, one transaction marks the entry CLAIMED --
     * conditioned on the entry still holding exactly the items this join read, so of two servers only one
     * applies -- and lists the part that did not fit as a new, unclaimed entry. Only the server whose claim
     * applied hands the items over; once the player's data save returns, the entry is removed.
     * <p>
     * <b>Held entries</b> (maintainer decision of 2026-10-04, "pending-return crash reconciliation": 数据库记状态，
     * 用命令交给服主). An entry left CLAIMED -- a crash anywhere between the claim and the removal, or a failed
     * save -- is never handed over by a join: whether its items reached the player cannot be known from the
     * database alone. Start-up and every reload warn with the count, and {@code /trade pending} lists such
     * entries and lets the operator, after checking the player, redeliver or void each one. Nothing is
     * dropped at the join, and nothing is ever handed over twice by the module itself.
     * <p>
     * <b>Reading the entries</b> (UltiKits/UltiTrade#106, #147). A database that does not answer can hold a read for
     * many seconds, and so can the first read of an item stored by an older Minecraft version, which runs the server's
     * data upgrade. Both therefore happen off the server thread, and {@link #handOverReadReturns} goes on with
     * the result. Until then nothing is claimed, given or written; the entries are looked up again before the claim, so
     * an entry that changed meanwhile is handled as it is then.
     *
     * @param player the player who joined
     */
    public void deliverPendingReturns(Player player) {
        UUID owner = player.getUniqueId();
        if (isRecovering()) {
            earlyJoins.add(owner);
            return;
        }
        processReturns(null, owner, false);
        if (pendingReturns == null) {
            return;
        }
        ReturnRead running = returnReads.get(owner);
        if (running == null) {
            returnReads.put(owner, new ReturnRead(readReturns(owner)));
        } else {
            running.askedAgain = true;
        }
    }

    /** Whether the stakes of the last run are being released; their owners are then looked up again. */
    private boolean isRecovering() {
        return recovery != null && !recovery.isDone();
    }

    /** Looks up a player's entries and turns their texts into items, both off the server thread. */
    private CompletableFuture<SavedReturns> readReturns(UUID owner) {
        return CompletableFuture.supplyAsync(() -> pendingReturns.getAll(WhereCondition.builder()
                        .column("owner_uuid").value(owner.toString()).build()), Thread::startVirtualThread)
                // Not a virtual thread: a read may compute for many seconds without yielding, and on a host with one
                // CPU the journal could not save or retire a stake until it ended.
                .thenApplyAsync(entries -> {
                    Map<String, ReadStake> stakes = new HashMap<>();
                    stakesToRead(entries).forEach(text -> stakes.put(text, ReadStake.of(text)));
                    return new SavedReturns(entries, stakes);
                }, task -> Thread.ofPlatform().daemon().name("UltiTrade-saved-return").start(task));
    }

    /** A player's entries as they were when they were looked up, and their texts as items. */
    private record SavedReturns(List<PendingStakeReturn> entries, Map<String, ReadStake> stakes) {}

    /** The reading of one player's entries. */
    private static final class ReturnRead {
        CompletableFuture<SavedReturns> result;
        /** Whether an entry may have been saved after the running look-up saw the list. */
        boolean askedAgain;
        /** The delay before the failed look-up is repeated, in ticks; zero while none has failed. */
        int delay;
        int next;

        ReturnRead(CompletableFuture<SavedReturns> result) {
            this.result = result;
        }

        void repeat(CompletableFuture<SavedReturns> again) {
            result = again;
            askedAgain = false;
            next = 0;
        }
    }

    /**
     * What is saved for the player is not known after a failed look-up, so it is repeated while they are online, after
     * five seconds first and with a growing delay. The console names the player once.
     */
    private void repeatFailedRead(Player player, ReturnRead read) {
        int now = Bukkit.getCurrentTick();
        if (read.next == 0) {
            if (read.delay == 0) {
                plugin.getLogger().error(read.result.exceptionNow(),
                        tradeText.log("log_pending_return_lookup_failed", arg("player", player.getName())));
            }
            read.delay = Math.clamp(read.delay * 2L, 100, 1600);
            read.next = now + read.delay;
        } else if (now - read.next >= 0) {
            read.repeat(readReturns(player.getUniqueId()));
        }
    }

    /** What reading one stored text gave: its stacks, or why it cannot be read. */
    private record ReadStake(List<ItemStack> stacks, Throwable failure) {
        static ReadStake of(String text) {
            try {
                return new ReadStake(deserializeStacks(text), null);
            } catch (Throwable unreadable) {
                return new ReadStake(null, unreadable);
            }
        }

        List<ItemStack> orThrow() {
            if (failure != null) {
                throw new IllegalStateException(failure.getMessage(), failure);
            }
            return stacks;
        }
    }

    /**
     * Goes on with the players whose reading has finished; runs on the server thread every tick. An owner who left
     * finds their entries, still unclaimed, at the next join. An owner in a trade waits until it ends: the
     * hand-over saves the player's data, and between a click in the trade window and the save of the changed
     * offer that could store an inventory without the item before the offer that holds it. A dead owner
     * waits until they respawn. All wait until the database takes writes
     * (UltiKits/UltiTrade#145), and their entries stay unclaimed until then. They also wait while the stakes of the
     * last run are released: that writes in the background, and a claim could wait for its lock on this thread.
     *
     * @param online the player the server has for an owner now, or {@code null}
     */
    void handOverReadReturns(java.util.function.Function<UUID, Player> online) {
        takeWriteCheck();
        for (UUID owner : List.copyOf(returnReads.keySet())) {
            ReturnRead read = returnReads.get(owner);
            if (!read.result.isDone()) {
                continue;
            }
            Player player = online.apply(owner);
            if (player == null) {
                forgetRead(owner);
                continue;
            }
            if (read.result.isCompletedExceptionally()) {
                repeatFailedRead(player, read);
                continue;
            }
            SavedReturns found = read.result.resultNow();
            if (found.entries().stream().noneMatch(this::isUnclaimed)) {
                if (read.askedAgain) {
                    read.repeat(readReturns(owner));
                } else {
                    forgetRead(owner);
                    handOverEntries(player, found.entries(), found.stakes());
                }
                continue;
            }
            if (isTrading(owner) || player.isDead() || isRecovering()) {
                continue;
            }
            if (!databaseTakesWrites()) {
                if (writeCheck == null && toldToWait.add(owner)) {
                    tradeText.send(player, "message_pending_return_waiting");
                }
                continue;
            }
            forgetRead(owner);
            handOverReturns(player, read, found.stakes());
        }
    }

    private void forgetRead(UUID owner) {
        returnReads.remove(owner);
        toldToWait.remove(owner);
    }

    /**
     * Whether a write went through within the last second, so that a hand-over, which writes on this thread, is not
     * likely to wait for a lock. If that is not known, one check for all waiting owners is queued off this thread; it
     * is repeated with a growing delay while it fails. A stop waits for it with the other queued writes.
     */
    private boolean databaseTakesWrites() {
        if (lastWritable != null && nanoTime.getAsLong() - lastWritable <= 1_000_000_000L) {
            return true;
        }
        if (writeCheck == null
                && (!writeCheckNotice.failing() || writeCheckNotice.due(Bukkit.getCurrentTick()))) {
            writeCheck = returnWrites.handleAsync((ignored, earlier) -> {
                if (!shuttingDown) {
                    pendingReturns.delById(WRITE_CHECK_ID);
                }
                return nanoTime.getAsLong();
            }, returnWriter);
            returnWrites = writeCheck.thenAccept(done -> { });
        }
        return false;
    }

    /** Takes the result of a check in the tick after it ended, whether or not anybody still waits for it. */
    private void takeWriteCheck() {
        if (writeCheck == null || !writeCheck.isDone()) {
            return;
        }
        if (writeCheck.isCompletedExceptionally()) {
            writeCheckNotice.failed(Bukkit.getCurrentTick(), plugin.getLogger(), writeCheck.exceptionNow(), "");
        } else {
            writeCheckNotice.succeeded(plugin.getLogger());
            lastWritable = writeCheck.resultNow();
        }
        writeCheck = null;
    }

    /** After a write that met a lock no other one is tried: each would hold the server for as long again. */
    private void noteLock(Exception failure) {
        if (StakeJournal.busy(failure)) {
            lastWritable = null;
        }
    }

    Collection<? extends CompletableFuture<?>> returnReads() {
        return returnReads.values().stream().map(read -> read.result).toList();
    }

    /** The stored texts a hand-over of {@code entries} needs as items. Also called off the server thread. */
    private static Set<String> stakesToRead(List<PendingStakeReturn> entries) {
        Set<String> texts = new HashSet<>();
        for (PendingStakeReturn entry : entries) {
            if (StakeJournal.active(entry) || isClaimMarker(entry.getDeliveryToken())) {
                continue;
            }
            texts.add(entry.getItems());
            if (entry.getDeliveryToken() != null) {
                texts.add(entry.getAfterDelivery()); // a legacy entry may keep only this part
            }
        }
        texts.removeIf(text -> text == null || text.isEmpty());
        return texts;
    }

    private boolean isUnclaimed(PendingStakeReturn entry) {
        return !StakeJournal.active(entry) && !isOutstandingReturn(entry.getId())
                && !isClaimMarker(entry.getDeliveryToken());
    }

    /**
     * Hands over what the database holds for the player now. It answered a write within the last second.
     *
     * @param read   the reading that has finished; it goes on, with the delay it had reached, if this one fails
     * @param stakes the items read for this hand-over
     */
    private void handOverReturns(Player player, ReturnRead read, Map<String, ReadStake> stakes) {
        UUID owner = player.getUniqueId();
        processReturns(null, owner, false);
        List<PendingStakeReturn> entries;
        try {
            entries = pendingReturns.getAll(WhereCondition.builder().column("owner_uuid").value(owner.toString()).build());
        } catch (RuntimeException e) {
            read.repeat(CompletableFuture.failedFuture(e));
            returnReads.put(owner, read);
            return;
        }
        if (!stakes.keySet().containsAll(stakesToRead(entries))) {
            read.repeat(readReturns(owner));
            returnReads.put(owner, read);
            return;
        }
        handOverEntries(player, entries, stakes);
    }

    private void handOverEntries(Player player, List<PendingStakeReturn> entries, Map<String, ReadStake> read) {
        int delivered = 0;
        int kept = 0;
        int held = 0;
        boolean retry = false;
        for (PendingStakeReturn entry : entries) {
            if (StakeJournal.active(entry) || isOutstandingReturn(entry.getId())) {
                continue;
            }
            if (isClaimMarker(entry.getDeliveryToken())) {
                held++;
                // Claimed by a hand-over that was never confirmed (a crash, or a failed save): never
                // handed over by a join; the operator resolves it with /trade pending (maintainer
                // decision of 2026-10-04).
                plugin.getLogger().info(tradeText.log("log_pending_return_held_skipped", arg("player", player.getName()), arg("id", String.valueOf(entry.getId()))));
                continue;
            }
            if (lastWritable == null) {
                retry |= !stakesToRead(List.of(entry)).isEmpty();
                continue;
            }
            if (entry.getDeliveryToken() != null && !settleLegacy(player, entry, read)) {
                retry = true;
                continue;
            }
            if (entry.getItems() == null || entry.getItems().isEmpty()) {
                removeEmpty(player, entry); // an unclaimed entry left with nothing to hand over
                continue;
            }
            List<ItemStack> stacks;
            try {
                stacks = read.get(entry.getItems()).orThrow();
            } catch (RuntimeException e) {
                plugin.getLogger().error(e, tradeText.log("log_pending_return_unreadable", arg("player", player.getName()), arg("id", String.valueOf(entry.getId()))));
                continue;
            }
            int[] outcome = handOver(player, entry, stacks);
            delivered += outcome[0];
            kept += outcome[1];
            retry |= outcome[2] > 0;
        }
        pruneLegacyDeliveries(player, entries);
        if (held > 0) {
            // Once per join, with the count of held entries (maintainer decision of 2026-10-04: 告诉玩家正在核对).
            tradeText.send(player, "message_pending_return_held", arg("count", String.valueOf(held)));
        }
        if (retry) {
            tradeText.send(player, "message_pending_return_retry");
        }
        if (kept > 0) {
            tradeText.send(player, "message_pending_return_partial", arg("count", String.valueOf(kept)));
            plugin.getLogger().info(tradeText.log("log_pending_return_kept", arg("player", player.getName()), arg("count", String.valueOf(kept))));
        } else if (delivered > 0) {
            tradeText.send(player, "message_pending_return_delivered");
        }
        if (delivered > 0) {
            plugin.getLogger().info(tradeText.log("log_pending_return_delivered", arg("player", player.getName()), arg("count", String.valueOf(delivered))));
        }
    }

    // ==================== Hand-over state in the database (maintainer decision of 2026-10-04) ====================
    //
    // 数据库记状态，用命令交给服主: a hand-over's state lives in the entry itself, never in a log an
    // operator has to pair up. The existing columns carry it, because the framework of the builds that created
    // these tables never added a column to an existing table. The encoding stays, so rows those builds wrote
    // keep their meaning:
    //   delivery_token  NULL                      unclaimed: the next join may hand it over
    //                   "claimed|<claim id>|<epoch ms>|<server>"
    //                                             CLAIMED by a hand-over not yet confirmed; never handed
    //                                             over by a join; listed and resolved by /trade pending
    //                   anything else             a legacy token of a build before UltiKits/UltiTrade#55
    //   items           what may still be handed over; empty while CLAIMED
    //   after_delivery  while CLAIMED: the stacks that hand-over gave (legacy rows: the part that stays)

    private static final String CLAIM_PREFIX = "claimed|";

    static boolean isClaimMarker(String token) {
        return token != null && token.startsWith(CLAIM_PREFIX);
    }

    /** The longest operator-chosen server name a claim label keeps (UltiKits/UltiTrade#95). */
    static final int MAX_SERVER_NAME_LENGTH = 64;

    private String newClaimMarker() {
        return newClaimMarker(config == null ? null : config.getServerName());
    }

    /**
     * @param serverName the operator's {@code server-name}; blank keeps the server folder's name
     */
    private static String newClaimMarker(String serverName) {
        String server;
        try {
            String ip = Bukkit.getIp();
            server = ((ip == null || ip.isEmpty()) ? "*" : ip) + ":" + Bukkit.getPort();
        } catch (RuntimeException e) {
            server = "?";
        }
        String name = serverName == null ? "" : serverName.trim();
        if (!name.isEmpty()) {
            // The operator's name for this server, for backends that share a folder name (containers often all run
            // from /data). Capped so the marker stays well inside delivery_token's VARCHAR(255) on MySQL.
            if (name.length() > MAX_SERVER_NAME_LENGTH) {
                name = name.substring(0, MAX_SERVER_NAME_LENGTH);
            }
            return CLAIM_PREFIX + UUID.randomUUID() + "|" + System.currentTimeMillis() + "|" + name + "@" + server;
        }
        try {
            // A folder label helps distinguish backends using the same bind address, but is not a
            // globally unique ID. Canonicalize first: Paper commonly returns "." as the container.
            String folder = Bukkit.getWorldContainer().getCanonicalFile().getName();
            if (!folder.isEmpty()) {
                server = folder + "@" + server;
            }
        } catch (java.io.IOException | RuntimeException ignored) {
            // Diagnostics must not prevent a return: retain the bind address when the folder is unavailable.
        }
        return CLAIM_PREFIX + UUID.randomUUID() + "|" + System.currentTimeMillis() + "|" + server;
    }

    /** A hand-over that was claimed and never confirmed, as {@code /trade pending list} shows it. */
    public static final class HeldClaim {
        private final String id;
        private final String ownerUuid;
        private final String ownerName;
        private final String items;
        private final long claimedAt;
        private final String server;
        private final TradeTerms terms;
        private final String originalOwnerUuid;
        private final String originalOwnerName;

        public HeldClaim(String id, String ownerUuid, String ownerName, String items, long claimedAt, String server) {
            this(id, ownerUuid, ownerName, items, claimedAt, server, null);
        }

        public HeldClaim(String id, String ownerUuid, String ownerName, String items, long claimedAt, String server,
                         TradeTerms terms) {
            this(id, ownerUuid, ownerName, items, claimedAt, server, terms, null, null);
        }

        public HeldClaim(String id, String ownerUuid, String ownerName, String items, long claimedAt, String server,
                         TradeTerms terms, String originalOwnerUuid, String originalOwnerName) {
            this.id = id;
            this.ownerUuid = ownerUuid;
            this.ownerName = ownerName;
            this.items = items;
            this.claimedAt = claimedAt;
            this.server = server;
            this.terms = terms;
            this.originalOwnerUuid = originalOwnerUuid;
            this.originalOwnerName = originalOwnerName;
        }

        public String getId() {
            return id;
        }

        public String getOwnerUuid() {
            return ownerUuid;
        }

        public String getOwnerName() {
            return ownerName;
        }

        public String getItems() {
            return items;
        }

        public long getClaimedAt() {
            return claimedAt;
        }

        public String getServer() {
            return server;
        }

        /** What was agreed, for an entry left by an interrupted payout; {@code null} for any other entry. */
        public TradeTerms getTerms() {
            return terms;
        }

        /** Who offered the items of an entry left by an interrupted settlement; {@code null} for any other entry. */
        public String getOriginalOwnerUuid() {
            return originalOwnerUuid;
        }

        /** Their name, or {@code "?"}; {@code null} for an entry that no interrupted settlement left. */
        public String getOriginalOwnerName() {
            return originalOwnerName;
        }
    }

    /** The outcome of resolving a held row. */
    public enum HeldResolution {
        /** Resolved as asked. */
        DONE,
        /** No such entry, or it is not held (already resolved, possibly from another server). */
        NOT_HELD,
        /** Held, but not by an interrupted settlement, so there is nobody to return the items to. Nothing was changed. */
        NOT_SETTLEMENT,
        /** The id of the held entry does not say who offered the items. Nothing was changed. */
        OWNER_UNKNOWN,
        /** A storage error; the result is unknown, because a write that timed out may still be stored. */
        FAILED
    }

    /**
     * Every entry a hand-over claimed and never confirmed, on every server sharing the database.
     */
    public List<HeldClaim> heldClaims() {
        return heldClaims(row -> { });
    }

    /** Include automatic crash returns in the same scan without making them operator-resolvable. */
    public List<HeldClaim> heldClaims(java.util.function.Consumer<PendingStakeReturn> recovered) {
        List<HeldClaim> held = new ArrayList<>();
        if (pendingReturns == null) {
            return held;
        }
        for (PendingStakeReturn entry : pendingReturns.getAll()) {
            if (isClaimMarker(entry.getDeliveryToken()) && !isOutstandingReturn(entry.getId())) {
                held.add(describeHeld(entry));
            } else if (StakeJournal.recovered(entry)) {
                recovered.accept(entry);
            }
        }
        return held;
    }

    private HeldClaim describeHeld(PendingStakeReturn entry) {
        String[] parts = entry.getDeliveryToken().split("\\|", 4);
        long claimedAt = 0;
        try {
            claimedAt = parts.length > 2 ? Long.parseLong(parts[2]) : 0;
        } catch (NumberFormatException ignored) {
            // shown as 0: the marker was written by this class, so this does not happen in practice
        }
        String server = parts.length > 3 ? parts[3] : "?";
        String items = "?";
        TradeTerms terms = null;
        try {
            YamlConfiguration stored = parseStake(entry.getAfterDelivery());
            terms = TradeTerms.read(stored);
            items = summarize(stacksOf(stored));
        } catch (RuntimeException e) {
            // listed without what cannot be read
        }
        String originalUuid = null;
        String originalName = null;
        if (StakeJournal.leftBySettlement(entry)) {
            originalUuid = StakeJournal.originalOwner(entry.getId()).toString();
            originalName = terms != null && originalUuid.equals(terms.otherUuid()) ? terms.otherName()
                    : nameOf(originalUuid);
        }
        return new HeldClaim(entry.getId(), entry.getOwnerUuid(), nameOf(entry.getOwnerUuid()), items, claimedAt, server,
                terms, originalUuid, originalName);
    }

    private static String nameOf(String uuid) {
        String name = null;
        try {
            name = Bukkit.getOfflinePlayer(UUID.fromString(uuid)).getName();
        } catch (RuntimeException ignored) {
            // listed without the name; the UUID still identifies the player
        }
        return name == null ? "?" : name;
    }

    /**
     * Release a held entry for redelivery: it becomes unclaimed and lists the items that hand-over had
     * claimed, so the owner's next join hands them over through the normal claim. If the owner is online on
     * this server, that join's hand-over runs now: the operator has just checked the player, and the
     * normal claim still guarantees a single hand-over. Conditional on the entry still carrying the marker
     * that was read, so two operators (or two servers) cannot both resolve it.
     */
    public HeldResolution redeliverHeld(String id) {
        PendingStakeReturn entry = readHeld(id);
        if (entry == null) {
            return HeldResolution.NOT_HELD;
        }
        return release(entry, entry.getOwnerUuid(), held -> tradeText.log("log_pending_return_released",
                arg("id", held.getId()),
                arg("player", held.getOwnerName()),
                arg("uuid", held.getOwnerUuid()),
                arg("items", held.getItems())));
    }

    /**
     * Give the items of an entry that an interrupted settlement left back to the player who offered them. The
     * settlement had already reserved them for the other trader, so {@link #redeliverHeld} would hand them to that
     * player although nobody paid (UltiKits/UltiTrade#173). Only the recipient and the claim change; what follows is
     * the hand-over of {@link #redeliverHeld}, and so is the condition under which the write applies.
     */
    public HeldResolution returnHeld(String id) {
        PendingStakeReturn entry = readHeld(id);
        if (entry == null) {
            return HeldResolution.NOT_HELD;
        }
        if (!StakeJournal.leftBySettlement(entry)) {
            return StakeJournal.stakeKey(id) && StakeJournal.originalOwner(id) == null
                    ? HeldResolution.OWNER_UNKNOWN : HeldResolution.NOT_SETTLEMENT;
        }
        return release(entry, StakeJournal.originalOwner(id).toString(), held -> tradeText.log("log_pending_return_returned",
                arg("id", held.getId()),
                arg("player", held.getOwnerName()),
                arg("uuid", held.getOwnerUuid()),
                arg("owner", held.getOriginalOwnerName()),
                arg("owner_uuid", held.getOriginalOwnerUuid()),
                arg("items", held.getItems())));
    }

    private HeldResolution release(PendingStakeReturn entry, String recipient,
                                   java.util.function.Function<HeldClaim, String> line) {
        PendingStakeReturn released = copyOf(entry);
        released.setOwnerUuid(recipient);
        String claimedItems = entry.getAfterDelivery() == null ? "" : entry.getAfterDelivery();
        released.setItems(claimedItems);
        released.setStackCount(claimedItems.isEmpty() ? 0 : deserializeStacksQuietly(claimedItems));
        released.setAfterDelivery(null);
        released.setDeliveryToken(null);
        HeldResolution outcome = resolve(entry, released);
        if (outcome != HeldResolution.DONE) {
            return outcome;
        }
        HeldClaim described = describeHeld(entry);
        logQuietly(() -> plugin.getLogger().warn(line.apply(described)));
        Player online = onlineOwner(released);
        if (online != null) {
            deliverPendingReturns(online);
        }
        return HeldResolution.DONE;
    }

    /**
     * Void a held entry: it is removed and the items it had claimed are not handed over again. The
     * removal is logged at WARNING naming the entry, the player and the items. Conditional like
     * {@link #redeliverHeld}.
     */
    public HeldResolution voidHeld(String id) {
        PendingStakeReturn entry = readHeld(id);
        if (entry == null) {
            return HeldResolution.NOT_HELD;
        }
        PendingStakeReturn emptied = copyOf(entry);
        emptied.setItems("");
        emptied.setStackCount(0);
        emptied.setAfterDelivery(null);
        emptied.setDeliveryToken(null);
        HeldResolution outcome = resolve(entry, emptied);
        if (outcome != HeldResolution.DONE) {
            return outcome;
        }
        HeldClaim described = describeHeld(entry);
        logQuietly(() -> plugin.getLogger().warn(tradeText.log("log_pending_return_voided",
                arg("id", String.valueOf(entry.getId())),
                arg("player", described.getOwnerName()),
                arg("uuid", described.getOwnerUuid()),
                arg("items", described.getItems()))));
        try {
            pendingReturns.delById(entry.getId());
        } catch (RuntimeException e) {
            // The entry is now unclaimed and empty: a later join removes it.
            plugin.getLogger().warn(e, tradeText.log("log_pending_return_void_remove_failed", arg("id", String.valueOf(entry.getId()))));
        }
        return HeldResolution.DONE;
    }

    private PendingStakeReturn readHeld(String id) {
        if (pendingReturns == null || id == null || isOutstandingReturn(id)) {
            return null;
        }
        PendingStakeReturn entry = pendingReturns.getById(id);
        return entry != null && isClaimMarker(entry.getDeliveryToken()) ? entry : null;
    }

    private HeldResolution resolve(PendingStakeReturn entry, PendingStakeReturn next) {
        try {
            return pendingReturns.updateIf(next, WhereCondition.builder()
                    .column("delivery_token").value(entry.getDeliveryToken()).build())
                    ? HeldResolution.DONE : HeldResolution.NOT_HELD;
        } catch (RuntimeException e) {
            plugin.getLogger().error(e, tradeText.log("log_pending_return_resolve_failed", arg("id", String.valueOf(entry.getId()))));
            return HeldResolution.FAILED;
        }
    }

    private static Player onlineOwner(PendingStakeReturn entry) {
        try {
            return Bukkit.getPlayer(UUID.fromString(entry.getOwnerUuid()));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static int deserializeStacksQuietly(String items) {
        try {
            return deserializeStacks(items).size();
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** For an entry left by an interrupted settlement: who offered the items and for whom, and how to decide. */
    public static List<Text> settlementHints(TradeText tradeText, HeldClaim claim) {
        return List.of(
                tradeText.text("pending_list_offered",
                        arg("owner", claim.getOriginalOwnerName()),
                        arg("owner_uuid", claim.getOriginalOwnerUuid()),
                        arg("player", claim.getOwnerName()),
                        arg("uuid", claim.getOwnerUuid())),
                tradeText.text("pending_list_decide",
                        arg("id", claim.getId()),
                        arg("player", claim.getOwnerName()),
                        arg("owner", claim.getOriginalOwnerName())));
    }

    /**
     * Warn once, naming the count, when hand-overs are held (claimed and never confirmed), and once for each entry
     * that an interrupted settlement left; run at start-up and on every reload. Returns the count.
     */
    public int warnAboutHeldClaims() {
        List<HeldClaim> held;
        try {
            held = heldClaims();
        } catch (RuntimeException e) {
            plugin.getLogger().warn(e, tradeText.log("log_pending_return_held_lookup_failed"));
            return 0;
        }
        if (!held.isEmpty()) {
            plugin.getLogger().warn(tradeText.log("log_pending_return_held_count", arg("count", String.valueOf(held.size()))));
        }
        for (HeldClaim claim : held) {
            if (claim.getOriginalOwnerUuid() != null) {
                plugin.getLogger().warn(settlementHints(tradeText, claim).stream().map(tradeText::log).map(String::strip)
                        .collect(java.util.stream.Collectors.joining(" ")));
            }
        }
        return held.size();
    }

    /** The persistent-data key in which builds before UltiKits/UltiTrade#55 recorded their hand-overs. */
    private static final NamespacedKey LEGACY_DELIVERIES = NamespacedKey.fromString("ultitrade:pending_return_deliveries");

    /**
     * Settle an entry a build before UltiKits/UltiTrade#55 marked for hand-over, so an upgrade neither
     * hands it over again nor loses it. Such a build marked the entry with a token, gave the items and
     * saved the token into the player's data, and completed the entry only at the next join. If the token
     * is in the player's data, that hand-over reached it: the entry keeps only the part that stayed listed
     * ({@code afterDelivery}); otherwise it never did, and the entry keeps everything. Either way the token
     * is cleared with a conditional write on the items this join read, the same claim as a hand-over, and
     * the entry then goes through the normal hand-over. Returns whether it may; a write that fails or does
     * not apply leaves the entry for a later join.
     * <p>
     * A token is in the data of the server that wrote it only, so an entry marked on one server and
     * settled on another is handed over again there once: the defect UltiKits/UltiTrade#55 removes, left
     * only for entries an earlier build had marked and not yet completed when the server was upgraded.
     */
    private boolean settleLegacy(Player player, PendingStakeReturn entry, Map<String, ReadStake> read) {
        String token = entry.getDeliveryToken();
        boolean reachedDisk = legacyDeliveries(player).contains(token);
        PendingStakeReturn settled = copyOf(entry);
        settled.setDeliveryToken(null);
        settled.setAfterDelivery(null);
        boolean won;
        try {
            if (reachedDisk) {
                String after = entry.getAfterDelivery() == null ? "" : entry.getAfterDelivery();
                settled.setItems(after);
                settled.setStackCount(after.isEmpty() ? 0 : read.get(after).orThrow().size());
            }
            won = pendingReturns.updateIf(settled, WhereCondition.builder()
                    .column("items").value(entry.getItems()).build());
        } catch (RuntimeException e) {
            noteLock(e);
            plugin.getLogger().error(e, tradeText.log("log_pending_return_mark_failed", arg("player", player.getName()), arg("id", String.valueOf(entry.getId()))));
            return false;
        }
        if (!won) {
            plugin.getLogger().warn(tradeText.log("log_pending_return_claim_lost", arg("player", player.getName()), arg("id", String.valueOf(entry.getId()))));
            return false;
        }
        entry.setItems(settled.getItems());
        entry.setStackCount(settled.getStackCount());
        entry.setDeliveryToken(null);
        entry.setAfterDelivery(null);
        return true;
    }

    /** Drop every legacy marker from the player's data that no entry still carries. */
    private static void pruneLegacyDeliveries(Player player, List<PendingStakeReturn> entries) {
        Set<String> tokens = legacyDeliveries(player);
        if (tokens.isEmpty()) {
            return;
        }
        Set<String> live = new HashSet<>();
        for (PendingStakeReturn entry : entries) {
            if (entry.getDeliveryToken() != null) {
                live.add(entry.getDeliveryToken());
            }
        }
        if (tokens.retainAll(live)) {
            if (tokens.isEmpty()) {
                player.getPersistentDataContainer().remove(LEGACY_DELIVERIES);
            } else {
                player.getPersistentDataContainer().set(LEGACY_DELIVERIES, PersistentDataType.STRING, String.join(",", tokens));
            }
        }
    }

    private static Set<String> legacyDeliveries(Player player) {
        String value = player.getPersistentDataContainer().get(LEGACY_DELIVERIES, PersistentDataType.STRING);
        Set<String> tokens = new LinkedHashSet<>();
        if (value != null && !value.isEmpty()) {
            tokens.addAll(Arrays.asList(value.split(",")));
        }
        return tokens;
    }

    /**
     * Claim one entry and hand over what fits. Returns {items handed over, items kept listed because they
     * did not fit, 1 if the entry could not be claimed and waits for a later join}.
     * <p>
     * The items go into the inventory first, in memory, to learn what fits; nothing can reach the
     * player's saved data before the claim below, as this all runs on the main thread. If the claim does
     * not apply or fails, they are taken back out.
     */
    private int[] handOver(Player player, PendingStakeReturn entry, List<ItemStack> stacks) {
        List<ItemStack> given = new ArrayList<>();
        List<ItemStack> remaining = new ArrayList<>();
        for (ItemStack stack : stacks) {
            int left = 0;
            for (ItemStack leftover : player.getInventory().addItem(stack.clone()).values()) {
                left += leftover.getAmount();
            }
            int fitted = stack.getAmount() - left;
            if (fitted > 0) {
                ItemStack part = stack.clone();
                part.setAmount(fitted);
                given.add(part);
            }
            if (left > 0) {
                ItemStack part = stack.clone();
                part.setAmount(left);
                remaining.add(part);
            }
        }
        int givenCount = amount(given);
        int keptCount = amount(remaining);
        if (given.isEmpty()) {
            return new int[] {0, keptCount, 0};
        }
        // The claim (maintainer decision of 2026-10-04): one transaction marks this entry CLAIMED -- its
        // items replaced by nothing, the stacks handed over recorded beside the marker -- conditioned on the
        // items this join read, and lists the part that did not fit as a new, unclaimed entry. Of two servers
        // claiming one entry only one applies; the remainder exists exactly when the claim does.
        String marker = newClaimMarker();
        PendingStakeReturn claimed = copyOf(entry);
        claimed.setItems("");
        claimed.setStackCount(given.size());
        UUID original = StakeJournal.originalOwner(entry.getId());
        claimed.setAfterDelivery(original == null || original.toString().equals(entry.getOwnerUuid())
                ? serializeStacks(given) : serializeStacks(given) + StakeJournal.HAND_OVER);
        claimed.setDeliveryToken(marker);
        String summary = summarize(given);
        logQuietly(() -> plugin.getLogger().info(tradeText.log("log_pending_return_handing_over",
                arg("id", String.valueOf(entry.getId())),
                arg("player", player.getName()),
                arg("uuid", player.getUniqueId().toString()),
                arg("items", summary))));
        boolean won;
        try {
            won = Boolean.TRUE.equals(pendingReturns.transaction(() -> {
                if (!pendingReturns.updateIf(claimed, WhereCondition.builder()
                        .column("items").value(entry.getItems()).build())) {
                    return false;
                }
                if (!remaining.isEmpty()) {
                    PendingStakeReturn rest = new PendingStakeReturn();
                    if (StakeJournal.recovered(entry)) {
                        rest.setId(StakeJournal.stakeId(UUID.randomUUID().toString()));
                    }
                    rest.setOwnerUuid(entry.getOwnerUuid());
                    rest.setItems(serializeStacks(remaining));
                    rest.setStackCount(remaining.size());
                    rest.setCreatedAt(entry.getCreatedAt());
                    pendingReturns.insert(rest);
                }
                return true;
            }));
        } catch (Exception e) {
            // The transaction may have committed before the call failed (a connection lost after the
            // commit): the entry says whether it carries this claim's marker.
            won = carriesMarker(entry.getId(), marker);
            if (!won) {
                player.getInventory().removeItem(given.toArray(new ItemStack[0]));
                noteLock(e);
                plugin.getLogger().error(e, tradeText.log("log_pending_return_mark_failed", arg("player", player.getName()), arg("id", String.valueOf(entry.getId()))));
                return new int[] {0, 0, 1};
            }
        }
        if (!won) {
            player.getInventory().removeItem(given.toArray(new ItemStack[0]));
            plugin.getLogger().warn(tradeText.log("log_pending_return_claim_lost", arg("player", player.getName()), arg("id", String.valueOf(entry.getId()))));
            return new int[] {0, 0, 1};
        }
        try {
            player.saveData();
        } catch (RuntimeException e) {
            // Unreachable on Paper, whose saveData() catches its own write failure (logging "Failed to save
            // player data for <name>"); kept because the Bukkit API does not promise it. The entry is not
            // confirmed, so it stays held for the operator.
            plugin.getLogger().warn(e, tradeText.log("log_pending_return_player_save_failed", arg("count", String.valueOf(givenCount)), arg("player", player.getName())));
            return new int[] {givenCount, keptCount, 0};
        }
        // Confirm: the player's data save returned, so the entry is removed -- only while it still carries
        // this claim's marker: an operator may have resolved it meanwhile from another server, and that
        // decision stands (Codex run 1 P2). A failure leaves it held.
        try {
            PendingStakeReturn confirmed = copyOf(entry);
            confirmed.setItems("");
            confirmed.setStackCount(0);
            confirmed.setAfterDelivery(null);
            confirmed.setDeliveryToken(null);
            if (!pendingReturns.updateIf(confirmed, WhereCondition.builder()
                    .column("delivery_token").value(marker).build())) {
                plugin.getLogger().warn(tradeText.log("log_pending_return_resolved_meanwhile", arg("player", player.getName()), arg("id", String.valueOf(entry.getId()))));
                return new int[] {givenCount, keptCount, 0};
            }
            removeEmpty(player, confirmed);
            logQuietly(() -> plugin.getLogger().info(tradeText.log("log_pending_return_handed_over",
                    arg("id", String.valueOf(entry.getId())),
                    arg("player", player.getName()),
                    arg("uuid", player.getUniqueId().toString()),
                    arg("items", summary))));
        } catch (RuntimeException e) {
            noteLock(e);
            plugin.getLogger().warn(e, tradeText.log("log_pending_return_remove_failed", arg("player", player.getName()), arg("id", String.valueOf(entry.getId()))));
        }
        return new int[] {givenCount, keptCount, 0};
    }

    /** Whether the stored entry carries {@code marker}; {@code false} also when it cannot be read. */
    private boolean carriesMarker(String id, String marker) {
        try {
            PendingStakeReturn now = pendingReturns.getById(id);
            return now != null && marker.equals(now.getDeliveryToken());
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Remove an entry that lists no items any more. Any server may do this: the entry holds nothing, so
     * removing it cannot take or duplicate an item. A failure leaves it for a later join.
     */
    private void removeEmpty(Player player, PendingStakeReturn entry) {
        try {
            pendingReturns.delById(entry.getId());
        } catch (RuntimeException e) {
            noteLock(e);
            plugin.getLogger().warn(e, tradeText.log("log_pending_return_empty_remove_failed", arg("player", player.getName()), arg("id", String.valueOf(entry.getId()))));
        }
    }

    private static PendingStakeReturn copyOf(PendingStakeReturn entry) {
        PendingStakeReturn copy = new PendingStakeReturn();
        copy.setId(entry.getId());
        copy.setOwnerUuid(entry.getOwnerUuid());
        copy.setItems(entry.getItems());
        copy.setStackCount(entry.getStackCount());
        copy.setCreatedAt(entry.getCreatedAt());
        copy.setDeliveryToken(entry.getDeliveryToken());
        copy.setAfterDelivery(entry.getAfterDelivery());
        return copy;
    }

    private static int amount(List<ItemStack> stacks) {
        int n = 0;
        for (ItemStack stack : stacks) {
            n += stack.getAmount();
        }
        return n;
    }

    /**
     * Write a log line after the stake's fate is settled, without letting a logging failure escape:
     * {@link #cancelTrade(TradeSession, Text)} must still reach {@code cleanupSession}, or a later
     * cancel of the same session would save or drop the stake a second time.
     */
    private void logQuietly(Runnable line) {
        if (plugin == null) {
            return;
        }
        try {
            line.run();
        } catch (RuntimeException ignored) {
            // The stake is already saved or dropped; the log line is a courtesy.
        }
    }

    /** The owner's real last position, or null when this server cannot supply one. */
    private static Location lastKnownLocation(UUID owner) {
        try {
            Location last = Bukkit.getOfflinePlayer(owner).getLocation();
            if (last != null && last.getWorld() != null) {
                return last;
            }
        } catch (RuntimeException | LinkageError ignored) {
            // Older APIs lack this method; newer servers may have no usable saved position either.
        }
        return null;
    }

    /** The owner's last known name and UUID, for an operator reading the log. */
    private static String describeOwner(UUID owner) {
        String name = null;
        try {
            name = Bukkit.getOfflinePlayer(owner).getName();
        } catch (RuntimeException ignored) {
            // The UUID alone still identifies the player.
        }
        return name == null ? owner.toString() : name + " (" + owner + ")";
    }

    /** "DIAMOND x10, GOLD_INGOT x5": the stacks named with their amounts, for the log. */
    private static String summarize(List<ItemStack> stacks) {
        StringBuilder out = new StringBuilder();
        for (ItemStack item : stacks) {
            if (out.length() > 0) {
                out.append(", ");
            }
            out.append(item.getType().name()).append(" x").append(item.getAmount());
        }
        return out.toString();
    }

    /** Bukkit's own, complete item serialization, as YAML. */
    static String serializeStacks(List<ItemStack> stacks) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("items", stacks);
        return yaml.saveToString();
    }

    /**
     * The inverse of {@link #serializeStacks}.
     *
     * @throws IllegalStateException if the text does not read back as a list of item stacks
     */
    static List<ItemStack> deserializeStacks(String text) {
        return stacksOf(parseStake(text));
    }

    private static YamlConfiguration parseStake(String text) {
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.loadFromString(text == null ? "" : text);
        } catch (org.bukkit.configuration.InvalidConfigurationException e) {
            throw new IllegalStateException("saved stake is not valid YAML", e);
        }
        return yaml;
    }

    private static List<ItemStack> stacksOf(YamlConfiguration yaml) {
        List<?> raw = yaml.getList("items");
        if (raw == null || raw.isEmpty()) {
            throw new IllegalStateException("saved stake holds no items");
        }
        List<ItemStack> stacks = new ArrayList<>();
        for (Object element : raw) {
            if (!(element instanceof ItemStack) || ((ItemStack) element).getType().isAir()) {
                throw new IllegalStateException("saved stake holds an entry that is not an item");
            }
            stacks.add((ItemStack) element);
        }
        return stacks;
    }

    /**
     * Cleanup session.
     */
    private void cleanupSession(TradeSession session) {
        activeSessions.remove(session.getSessionId());
        playerSessionMap.remove(session.getPlayer1(), session.getSessionId());
        playerSessionMap.remove(session.getPlayer2(), session.getSessionId());
    }
    
    /**
     * Cleanup expired requests every 10 seconds.
     * Scheduled task using @Scheduled annotation.
     */
    @Scheduled(period = 200, async = false)
    public void cleanupExpiredRequests() {
        Iterator<Map.Entry<UUID, TradeRequest>> it = pendingRequests.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, TradeRequest> entry = it.next();
            if (entry.getValue().isExpired()) {
                it.remove();
                removeBossBar(entry.getKey());
                
                // Notify receiver
                Player receiver = Bukkit.getPlayer(entry.getKey());
                if (receiver != null) {
                    tradeText.send(receiver, tradeText.configured("request_timeout", config.getRequestTimeoutMessage()));
                }
            }
        }
    }
    
    /**
     * Enforce captured window lifetimes on the main thread. The framework owns this task and cancels
     * it on module unload; no per-session timer survives completion, cancellation or shutdown. A slow
     * server checks real elapsed time at its next opportunity, never touches inventories asynchronously.
     */
    @Scheduled(period = 20, async = false)
    public void cleanupExpiredTradeWindows() {
        if (journal != null && !journal.failedRetirements().isEmpty() && cleanupNotice.due(Bukkit.getCurrentTick())) {
            // A row that somebody else has changed fails each time. It must not take the others with it.
            Set<String> retryable = journal.retryableRetirements();
            Set<String> changed = new HashSet<>(journal.failedRetirements());
            changed.removeAll(retryable);
            retireStakes(retryable);
            retireStakes(changed);
        }
        cleanupExpiredTradeWindows(nanoTime.getAsLong());
    }

    // Explicit time makes boundary tests deterministic without sleeping or altering the server clock.
    void cleanupExpiredTradeWindows(long nowNanos) {
        processReturns(null, false);
        for (TradeSession session : activeSessions.values()) {
            if (session.getState() != TradeSession.TradeState.TRADING) {
                continue;
            }
            try {
                if (cancelIfWindowExpired(session, nowNanos)) {
                    continue;
                }
                int remaining = session.getWindowSecondsRemaining(nowNanos);
                if (remaining > 0 && remaining <= 10 && session.markWindowTimeoutWarning()) {
                    notifyWindowLifetime(session, "window_timeout_warning", remaining);
                }
            } catch (RuntimeException e) {
                // In particular, a cancelled-trade log can fail after the stakes were safely returned.
                // That must not prevent the remaining sessions' deadlines from being enforced.
                logQuietly(() -> plugin.getLogger().warn(e, tradeText.log("log_window_timeout_failed")));
            }
        }
    }

    /** Whether this server still has the items of the entry, or has handed them over and has yet to remove the entry. */
    private boolean isOutstandingReturn(String id) {
        return journal != null && journal.retiring(id) || stakeTransfers.values().stream().anyMatch(transfer -> transfer.id().equals(id)
                || StakeJournal.stakeId(transfer.key()).equals(id));
    }

    private boolean cancelIfWindowExpired(TradeSession session, long nowNanos) {
        if (session.getWindowSecondsRemaining(nowNanos) != 0) {
            return false;
        }
        cancelTrade(session, tradeText.text("cancel_reason_window_timeout"));
        return true;
    }

    private void notifyWindowLifetime(TradeSession session, String key, int seconds) {
        Text message = tradeText.text(key, arg("seconds", seconds));
        for (UUID participant : new UUID[] {session.getPlayer1(), session.getPlayer2()}) {
            Player player = Bukkit.getPlayer(participant);
            if (player != null) {
                tradeText.send(player, message);
            }
        }
    }

    // ==================== Sound and Particle Effects ====================
    
    /**
     * Play a sound to player.
     */
    public void playSound(Player player, Sound sound) {
        if (config.isEnableSounds() && player != null) {
            player.playSound(player.getLocation(), sound, 1.0f, 1.0f);
        }
    }
    
    /**
     * Play success effects (sound + particles).
     */
    private void playSuccessEffects(Player player) {
        if (player == null) return;
        
        playSound(player, Sound.ENTITY_PLAYER_LEVELUP);
        
        if (config.isEnableParticles()) {
            Location loc = player.getLocation().add(0, 1, 0);
            player.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, loc, 30, 0.5, 0.5, 0.5, 0.1);
            player.getWorld().spawnParticle(Particle.END_ROD, loc, 15, 0.3, 0.5, 0.3, 0.05);
        }
    }

    /**
     * Play fail effects (sound + particles).
     */
    private void playFailEffects(Player player) {
        if (player == null) return;

        playSound(player, Sound.ENTITY_VILLAGER_NO);

        if (config.isEnableParticles()) {
            Location loc = player.getLocation().add(0, 1, 0);
            player.getWorld().spawnParticle(Particle.SMOKE, loc, 20, 0.3, 0.3, 0.3, 0.05);
        }
    }
    
    // ==================== Experience Utilities ====================
    
    /**
     * The experience tax on an offer: the offer times the rate with the fraction dropped (floor), computed in exact
     * decimal arithmetic from the rate as configured. A double product lands just under a whole number for many
     * rates (100 x 0.29 = 28.999999999999996), so a cast truncated the tax a point short; 100 at 29% is 29 here, as
     * the rule says (follow-up of UltiKits/UltiTrade#64). The trade itself and every window that shows the tax or the
     * amount received after it use this method, so what is shown is what is taken.
     *
     * <p>A rate that is not greater than zero takes no tax -- NaN included: {@code rate <= 0} is false for NaN, which
     * then reached {@code BigDecimal.valueOf} and threw, in the trade itself after money had moved and in both trade
     * windows (UltiKits/UltiTrade#65; the framework also refuses NaN at load since UltiTools-Reborn#625).
     *
     * @param offered the experience points offered
     * @param rate    the configured {@code exp-tax-rate} (0 to 1)
     * @return the points taken as tax, never more than {@code offered}
     */
    public static int experienceTax(int offered, double rate) {
        if (offered <= 0 || !(rate > 0)) {
            return 0;
        }
        // BigDecimal.valueOf goes through Double.toString, the shortest decimal that reads back as the configured
        // value (0.29, not 0.28999999999999998), so the product is the decimal the operator wrote times the offer.
        return BigDecimal.valueOf(rate).multiply(BigDecimal.valueOf(offered))
                .setScale(0, RoundingMode.FLOOR).intValue();
    }

    /** Subtract the tax before formatting. Multiplying by (1 - rate) can change the displayed cent. */
    public static double netMoney(double offered, double rate) {
        return offered - offered * rate;
    }

    /**
     * Get total experience points for a player, exactly.
     *
     * <p>The server keeps the progress inside the current level as a float fraction of the points that level needs,
     * so multiplying it back can land just under a whole number (3/13 x 13 = 2.9999998 for a player holding 30
     * points). The points inside the level are therefore rounded to the nearest whole point, never truncated: a
     * truncation read such a player one point short, refused an offer of all of their experience and, through
     * {@link #setTotalExperience}, left them one point lower after a trade (UltiKits/UltiTrade#64).
     */
    public int getTotalExperience(Player player) {
        // In long, then clamped: a level total near Integer.MAX_VALUE plus the progress inside the level must not wrap to a
        // negative total (UltiKits/UltiTrade#65). A clamped total is not exact: see isExperienceTotalReadable.
        return (int) Math.min(trueTotalExperience(player), Integer.MAX_VALUE);
    }

    /**
     * Whether {@code player}'s experience total can be read exactly: its true total, computed in {@code long}, fits an
     * {@code int}. From 21,864 levels it does not, and {@link #getTotalExperience} answers the capped value; an experience
     * offer from such a player is refused (at the experience slot, at the amount prompt and before a trade moves anything),
     * because taking the offer off a capped total would rebuild the player far below their real total
     * (UltiKits/UltiTrade#65, gate-1 finding F1; maintainer decision of 2026-10-06). Decided on the true total, so a total
     * of exactly {@code Integer.MAX_VALUE} still counts as readable.
     *
     * @param player the player
     * @return whether the player's total fits an {@code int}
     */
    public static boolean isExperienceTotalReadable(Player player) {
        return trueTotalExperience(player) <= Integer.MAX_VALUE;
    }

    /** The player's true experience total in {@code long}; {@code Long.MAX_VALUE} for a level far above the int range. */
    private static long trueTotalExperience(Player player) {
        int level = player.getLevel();
        if (level > LEVEL_TOTAL_SURELY_ABOVE_INT) {
            return Long.MAX_VALUE;
        }
        return pointsToReachLevelExact(level) + Math.round(player.getExp() * player.getExpToLevel());
    }

    /**
     * Total points a player needs to reach {@code level} from zero (Minecraft's own table), in integer arithmetic:
     * {@code L^2 + 6L} up to 16, {@code 2.5L^2 - 40.5L + 360} from 17 to 31 and {@code 4.5L^2 - 162.5L + 2220} above,
     * each of which is a whole number for every whole level.
     *
     * <p>Computed in {@code long} and clamped to {@code Integer.MAX_VALUE}: in {@code int}, {@code 9 * level * level}
     * overflows from level 15,466, and a player set to such a level (for example {@code /xp set <player> 16000
     * levels}) read a negative total, so every experience offer was refused and {@code /trade} showed a negative
     * total (UltiKits/UltiTrade#65). The true total exceeds {@code Integer.MAX_VALUE} from level 21,864; above
     * {@link #LEVEL_TOTAL_SURELY_ABOVE_INT} the answer is the clamp without computing, so the {@code long} product
     * itself cannot overflow either.
     */
    static int pointsToReachLevel(int level) {
        if (level <= 16) {
            return level * level + 6 * level;
        } else if (level <= 31) {
            return (5 * level * level - 81 * level) / 2 + 360;
        } else if (level > LEVEL_TOTAL_SURELY_ABOVE_INT) {
            return Integer.MAX_VALUE;
        }
        return (int) Math.min(pointsToReachLevelExact(level), Integer.MAX_VALUE);
    }

    /** {@link #pointsToReachLevel} without the clamp, for a level at most {@link #LEVEL_TOTAL_SURELY_ABOVE_INT}. */
    private static long pointsToReachLevelExact(int level) {
        long l = level;
        if (level <= 16) {
            return l * l + 6 * l;
        } else if (level <= 31) {
            return (5 * l * l - 81 * l) / 2 + 360;
        }
        return (9 * l * l - 325 * l) / 2 + 2220;
    }

    /** A level whose total is far above {@code Integer.MAX_VALUE}, low enough that {@code 9 * level * level} fits a long. */
    private static final int LEVEL_TOTAL_SURELY_ABOVE_INT = 1_000_000;
    
    /**
     * Set total experience points for a player.
     */
    public void setTotalExperience(Player player, int totalExp) {
        player.setExp(0);
        player.setLevel(0);
        player.setTotalExperience(0);
        
        if (totalExp > 0) {
            player.giveExp(totalExp);
        }
    }
    
    /**
     * Get config.
     */
    public TradeConfig getConfig() {
        return config;
    }
    
    /**
     * Get log service.
     */
    public TradeLogService getLogService() {
        return logService;
    }
}
