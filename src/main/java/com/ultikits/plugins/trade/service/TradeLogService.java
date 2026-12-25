package com.ultikits.plugins.trade.service;

import static com.ultikits.plugins.trade.text.TradeText.arg;

import com.ultikits.plugins.trade.text.TradeText;
import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.trade.entity.PlayerTradeSettings;
import com.ultikits.plugins.trade.entity.TradeLogData;
import com.ultikits.plugins.trade.entity.TradeSession;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.Service;
import com.ultikits.ultitools.entities.Comparison;
import com.ultikits.ultitools.entities.WhereCondition;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.scheduling.TaskHandle;
import com.ultikits.ultitools.scheduling.TaskState;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Service for managing trade logs and player settings.
 *
 * @author wisdomme
 * @version 1.0.0
 */
@Service
public class TradeLogService {
    
    @Autowired
    private UltiToolsPlugin plugin;

    @Autowired
    private TradeConfig config;
    
    /** Stands for "read, and there is no stored row" ({@link Known#row}); never written to or handed out. */
    private static final PlayerTradeSettings NO_ROW = new PlayerTradeSettings();

    /** How long after a failed read a placeholder may start the next one. */
    static final Duration READ_RETRY = Duration.ofSeconds(10);
    /** How old the settings shown for a player who is not on this server may get before they are read again. */
    static final Duration AWAY_REFRESH = Duration.ofSeconds(30);
    /** How long the settings of such a player are kept after they were last asked for. */
    private static final Duration AWAY_KEPT = Duration.ofMinutes(5);

    /**
     * What this server knows of one player's stored settings: a new object for each join, and one for a player asked
     * about while they are not here. A read or write that ends after the player left fills an object nobody uses.
     */
    private static final class Known {
        /** The name the player joined under; {@code null} for a player who is not on this server. */
        final String joinedAs;
        /** The stored row, {@link #NO_ROW}, or {@code null} while it has not been read or a failed write left it unknown. */
        volatile PlayerTradeSettings row;
        volatile long askedAt;
        // Guarded by this object.
        boolean reading;
        long nextRead;
        boolean failureLogged;

        Known(String joinedAs, long now) {
            this.joinedAs = joinedAs;
            this.askedAt = now;
            this.nextRead = now;
        }
    }

    /** The players on this server. An entry lives from the join to the quit. */
    private final Map<UUID, Known> here = new ConcurrentHashMap<>();
    /** Players asked about while they are not on this server. */
    private final Map<UUID, Known> away = new ConcurrentHashMap<>();

    /** Reads and changes run here, off the server thread, in the order asked for (UltiKits/UltiTrade#154). */
    private final SettingsQueue queue = new SettingsQueue(this::logBrokenWork);
    /** Answers to finished changes, given on the server thread. */
    private final Queue<Runnable> answers = new ConcurrentLinkedQueue<>();
    /** How long a stop waits for unfinished changes. A test shortens it. */
    private Duration stopLimit = Duration.ofSeconds(5);
    private LongSupplier nanoTime = System::nanoTime;

    /**
     * Per-player write order on this server. Every settings write -- a command's change, the
     * post-trade statistics, a rename at join -- and every fill of the cache from a read holds the player's
     * lock, together with publishing its result to the cache, so the cache follows the order of this server's writes
     * for that player (comparing a background write's read values with the cached entry let two overlapping writes
     * publish out of order, Codex run 2 on PR #66). One lock per player: no player waits for another player's write
     * (maintainer decision 2026-10-06, gate-1 top-up T1).
     * <p>
     * <b>No entry outlives its use.</b> An entry counts the threads holding or waiting for its lock; the count changes
     * only inside {@code ConcurrentHashMap#compute} for the player's key, so it is exact, and the entry is removed when
     * the count reaches zero. Every {@link #acquire} that returns an entry is paired with a {@link #release} in a
     * {@code finally}. A quit removes nothing: removing the entry while a background write holds it would let the next
     * writer create a second lock for the same player, and two writes would run at once. An entry is removed only when
     * no thread holds or waits for it, so an entry created after the removal is equivalent to the removed one.
     */
    private final Map<UUID, PlayerLock> writeLocks = new ConcurrentHashMap<>();

    /**
     * Main-thread lock allowance, about one tick (maintainer decision 2026-10-06, top-up T2). Only the statistics of
     * a trade that ends while the module is being unloaded are still written there; background threads wait as long
     * as needed.
     */
    static final long MAIN_THREAD_WAIT_MILLIS = 50;

    /** A player's lock and the number of threads holding or waiting for it (changed only inside {@code compute}). */
    private static final class PlayerLock {
        final ReentrantLock lock = new ReentrantLock();
        int users;
    }

    /**
     * Take {@code playerUuid}'s lock: on the main thread for at most {@link #MAIN_THREAD_WAIT_MILLIS} (re-entrant: a
     * thread already holding it gets it at once); elsewhere for as long as needed. Returns the entry to pass to
     * {@link #release}, or {@code null} when the main thread could not get the lock in time (nothing is held then).
     */
    private PlayerLock acquire(UUID playerUuid) {
        PlayerLock entry = writeLocks.compute(playerUuid, (uuid, current) -> {
            PlayerLock lock = current != null ? current : new PlayerLock();
            lock.users++;
            return lock;
        });
        boolean held;
        if (Bukkit.isPrimaryThread()) {
            try {
                held = entry.lock.tryLock(MAIN_THREAD_WAIT_MILLIS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                held = false;
            }
        } else {
            entry.lock.lock();
            held = true;
        }
        if (!held) {
            leave(playerUuid, entry);
            return null;
        }
        return entry;
    }

    /** Release a lock {@link #acquire} returned. */
    private void release(UUID playerUuid, PlayerLock entry) {
        entry.lock.unlock();
        leave(playerUuid, entry);
    }

    private void leave(UUID playerUuid, PlayerLock entry) {
        writeLocks.computeIfPresent(playerUuid, (uuid, current) -> {
            if (current != entry) {
                return current; // cannot happen while this thread is counted in entry; kept defensive
            }
            current.users--;
            return current.users == 0 ? null : current;
        });
    }

    @Autowired
    private TradeText tradeText = new TradeText(null);
    
    // Data operators
    private DataOperator<TradeLogData> logOperator;
    private DataOperator<PlayerTradeSettings> settingsOperator;
    
    @Autowired
    private Scheduler scheduler;

    // Cleanup task, and the interval it was scheduled with
    private TaskHandle cleanupTask;
    private int scheduledIntervalHours;
    
    /**
     * Initialize the log service.
     */
    public void init() {
        // Initialize data operators
        logOperator = plugin.getDataOperator(TradeLogData.class);
        settingsOperator = plugin.getDataOperator(PlayerTradeSettings.class);

        // Start cleanup task
        if (config.isEnableTradeLog()) {
            cleanupTask = scheduleCleanupTask(config.getCleanupIntervalHours(), Duration.ofSeconds(1));
        }

        // Players who joined before this module was loaded.
        Bukkit.getOnlinePlayers().forEach(this::playerJoined);
    }

    /**
     * Reconcile the periodic log cleanup task with the current {@code enable-trade-log} and
     * {@code cleanup-interval-hours} values after a configuration reload (UltiKits/UltiTrade#26).
     * <p>
     * A reload that changes neither key leaves the running task and its countdown untouched.
     * Otherwise the replacement task is scheduled first and only then is the previous one
     * cancelled, so at most one task stays scheduled and a failure to schedule keeps the previous
     * task running. A replacement task first runs one full new interval after the reload.
     */
    public void reloadCleanupTask() {
        boolean enabled = config.isEnableTradeLog();
        int intervalHours = config.getCleanupIntervalHours();
        TaskHandle previous = cleanupTask;
        if (enabled == (previous != null) && (!enabled || intervalHours == scheduledIntervalHours)) {
            return;
        }
        TaskHandle next = enabled ? scheduleCleanupTask(intervalHours, Duration.ofHours(intervalHours)) : null;
        if (previous != null) {
            previous.cancel();
        }
        cleanupTask = next;
    }

    private TaskHandle scheduleCleanupTask(int intervalHours, Duration initialDelay) {
        Duration interval = Duration.ofHours(intervalHours);
        TaskHandle task = scheduler.global().runRepeating(initialDelay, interval,
                handle -> scheduler.async().run(this::cleanupOldLogs));
        scheduledIntervalHours = intervalHours;
        return task;
    }
    
    /**
     * Shutdown the service.
     * <p>
     * Cached settings are discarded, never written: every change was written when it was made, and a
     * cached copy written back here would revert whatever another server sharing the database changed
     * since this server read it (UltiKits/UltiTrade#54; maintainer decision of 2026-10-06).
     * <p>
     * Changes that are still being written get up to {@link #stopLimit}, because the store closes after this. The
     * console names the player of each one given up, and the player is told that it may not have been saved.
     */
    public void shutdown() {
        if (cleanupTask != null) {
            cleanupTask.cancel();
            cleanupTask = null;
        }
        queue.close(stopLimit).forEach(Runnable::run);
        giveAnswers();
        here.clear();
        away.clear();
    }
    
    /**
     * Count a completed trade in both players' statistics, and record it in the trade log if that is enabled now, when
     * the trade completes. Neither the log being off nor a failure to write one of them stops the others
     * (UltiKits/UltiTrade#158).
     *
     * @param session The completed trade session
     * @param player1 Player 1
     * @param player2 Player 2
     * @param moneyTax Money tax collected
     * @param expTax Experience tax collected
     */
    public void logCompletedTrade(TradeSession session, Player player1, Player player2,
                                   double moneyTax, long expTax) {
        boolean recorded = config.isEnableTradeLog();
        UUID tradeId = session.getSessionId();
        LoggedOffer first = snapshotOffer(session, session.getPlayer1(), player1);
        LoggedOffer second = snapshotOffer(session, session.getPlayer2(), player2);
        String failureLine = tradeText.log("log_trade_write_failed");
        submitLogWrite(failureLine, () -> {
            if (recorded) {
                runGuarded(failureLine, () -> {
                    TradeLogData log = assembleLog(tradeId, first, second);
                    log.setMoneyTaxCollected(moneyTax);
                    log.setExpTaxCollected(expTax);
                    log.markCompleted();
                    logOperator.insert(log);
                });
            }
            updatePlayerStats(first.playerId(), first.name(), first.money(), first.experience());
            updatePlayerStats(second.playerId(), second.name(), second.money(), second.experience());
        });
    }
    
    /**
     * Log a cancelled trade.
     *
     * @param session The cancelled trade session
     * @param reason Cancellation reason
     */
    public void logCancelledTrade(TradeSession session, String reason) {
        if (!config.isEnableTradeLog()) {
            return;
        }
        
        UUID tradeId = session.getSessionId();
        UUID firstId = session.getPlayer1();
        UUID secondId = session.getPlayer2();
        LoggedOffer first = snapshotOffer(session, firstId, Bukkit.getPlayer(firstId));
        LoggedOffer second = snapshotOffer(session, secondId, Bukkit.getPlayer(secondId));
        submitLogWrite(tradeText.log("log_cancelled_trade_write_failed"), () -> {
            TradeLogData log = assembleLog(tradeId, first, second);
            log.markCancelled(reason);
            logOperator.insert(log);
        });
    }

    private record LoggedOffer(UUID playerId, String name, List<ItemStack> items, double money, int experience) {}

    private static LoggedOffer snapshotOffer(TradeSession session, UUID playerId, Player player) {
        return new LoggedOffer(playerId, player == null ? session.getPlayerName(playerId) : player.getName(),
                session.snapshotAuditItems(playerId),
                session.getPlayerMoney(playerId), session.getPlayerExp(playerId));
    }

    private static TradeLogData assembleLog(UUID tradeId, LoggedOffer first, LoggedOffer second) {
        TradeLogData log = new TradeLogData(tradeId, first.playerId(), first.name(), second.playerId(), second.name());
        log.setPlayer1Items(first.items());
        log.setPlayer2Items(second.items());
        log.setPlayer1Money(first.money());
        log.setPlayer2Money(second.money());
        log.setPlayer1Exp(first.experience());
        log.setPlayer2Exp(second.experience());
        return log;
    }
    
    /**
     * One log write. Declared to allow a checked exception because the framework's
     * {@link com.ultikits.ultitools.interfaces.DataOperator} does, and {@link #runGuarded} is the one
     * place that turns such a failure into a warning.
     *
     * @since 1.0.0
     */
    @FunctionalInterface
    private interface LogWrite {
        void run() throws Exception;
    }

    /**
     * Submit one log write, off the main thread when that is possible and inline when it is not.
     * <p>
     * Module unload may reject submissions or cancel jobs that have not run yet. In either case,
     * write the record inline while storage is still available. This does not repeat a write that
     * already started, and write failures cannot reach settlement (UltiKits/UltiTrade#34).
     *
     * @param failureLine the console line logged if the write fails, in the server's language
     * @param write       the write itself
     * @since 1.0.0
     */
    private void submitLogWrite(String failureLine, LogWrite write) {
        if (scheduler == null) {
            runGuarded(failureLine, write);
            return;
        }
        var started = new AtomicBoolean();
        Runnable recordOnce = () -> {
            if (started.compareAndSet(false, true)) {
                runGuarded(failureLine, write);
            }
        };
        try {
            TaskHandle task = scheduler.async().run(recordOnce);
            task.completion().whenComplete((result, failure) -> {
                if (task.state() == TaskState.CANCELLED || task.state() == TaskState.RETIRED) {
                    recordOnce.run();
                }
            });
        } catch (RejectedExecutionException stopped) {
            recordOnce.run();
        }
    }

    /**
     * Run one log write, turning any failure into a warning.
     *
     * @param failureLine the console line logged if the write fails, in the server's language
     * @param write       the write itself
     * @since 1.0.0
     */
    private void runGuarded(String failureLine, LogWrite write) {
        try {
            write.run();
        } catch (Exception e) {
            // Same rule as TradeService#shutdown's rescue: the point of this method is that a log
            // failure reaches nobody, so the reporting itself must not be able to throw.
            if (plugin != null) {
                plugin.getLogger().warn(e, failureLine);
            }
        }
    }

    /**
     * Add one completed trade to a player's statistics, as a compare-and-set loop through
     * {@link #change}: the stored counters are read again and the trade added to them, written only if
     * the row still holds what was read. A trade the player completed on another server sharing the
     * database in the meantime is therefore added to, never overwritten (UltiKits/UltiTrade#54). A
     * failure is logged by {@link #change}; the trade itself is already complete.
     */
    private void updatePlayerStats(UUID playerUuid, String playerName,
                                   double moneyTraded, int expTraded) {
        change(playerUuid, playerName, row -> {
            row.incrementTradeStats(moneyTraded, expTraded);
            return true;
        });
    }
    
    /**
     * Cleanup old logs based on retention days.
     */
    private void cleanupOldLogs() {
        try {
            int retentionDays = config.getLogRetentionDays();
            long cutoffTime = System.currentTimeMillis() - (retentionDays * 24L * 60L * 60L * 1000L);
            
            WhereCondition expired = WhereCondition.builder().column("trade_time")
                    .comparison(Comparison.LESS).value(cutoffTime).build();
            // DataOperator.page limits the SQL result. Query.delete loads every matching summary.
            // Deletion shifts the remaining rows to page one.
            int batchSize = 32;
            int deleted = 0;
            List<TradeLogData> batch;
            do {
                batch = logOperator.page(1, batchSize, expired);
                for (TradeLogData log : batch) {
                    logOperator.delById(log.getId());
                    deleted++;
                }
            } while (batch.size() == batchSize);

            if (deleted > 0) {
                plugin.getLogger().info(tradeText.log("log_logs_cleaned", arg("count", String.valueOf(deleted)), arg("days", String.valueOf(retentionDays))));
            }
        } catch (Exception e) {
            plugin.getLogger().warn(e, tradeText.log("log_logs_cleanup_failed"));
        }
    }
    
    // ==================== Player Settings Management ====================

    /*
     * The settings cache (UltiKits/UltiTrade#54; maintainer decision of 2026-10-06 00:04).
     *
     * `here` is a READ cache scoped to a player's time on this server: an entry is added when the player joins,
     * filled by a background read, holds the row as written after each change, and is dropped when they quit and at
     * shutdown. That a player has no stored row is kept in the same way (UltiKits/UltiTrade#155). Nothing is ever
     * written from it: every change re-reads the stored row and writes conditionally, so a copy held here can never
     * revert what another server sharing the database changed. `away` holds what a placeholder showed for a player
     * who is not on this server; it is read again after AWAY_REFRESH.
     *
     * No method that the server thread calls waits for the database (UltiKits/UltiTrade#154). While the settings are
     * not known, currentSettings answers null and the caller has to say so instead of assuming the defaults.
     */

    /**
     * Load a joining player's stored settings into the cache, off the server thread: a database that does not
     * answer must not hold the server (UltiKits/UltiTrade#147). A load that failed is tried again when the settings
     * are next needed. When the stored name differs from the player's current name, the name is written through
     * {@link #change}, so nothing else in the row is touched.
     *
     * @param player the player who joined this server
     */
    public void playerJoined(Player player) {
        UUID playerUuid = player.getUniqueId();
        Known known = new Known(player.getName(), nanoTime.getAsLong());
        here.put(playerUuid, known);
        away.remove(playerUuid);
        startRead(playerUuid, known, true);
    }

    /**
     * Read {@code known} in the background, after the player's changes asked for earlier, unless that is already under
     * way. A placeholder may ask many times a second, so its reads keep a distance; a player who waits does not.
     */
    private void startRead(UUID playerUuid, Known known, boolean atOnce) {
        synchronized (known) {
            if (known.reading || !atOnce && nanoTime.getAsLong() - known.nextRead < 0) {
                return;
            }
            known.reading = true;
        }
        if (!queue.add(scheduler, playerUuid, () -> read(playerUuid, known), null)) {
            readEnded(known, READ_RETRY);
        }
    }

    private void read(UUID playerUuid, Known known) {
        Duration next = READ_RETRY;
        try {
            readInOrder(playerUuid, known);
            next = known.row == null ? READ_RETRY : AWAY_REFRESH;
        } catch (RuntimeException e) {
            if (!known.failureLogged) { // once for each join: a placeholder repeats the read for as long as it fails
                known.failureLogged = true;
                plugin.getLogger().warn(e, tradeText.log("log_settings_load_failed",
                        arg("player", known.joinedAs == null ? playerUuid.toString() : known.joinedAs)));
            }
        } finally {
            readEnded(known, next);
        }
    }

    private void readEnded(Known known, Duration next) {
        synchronized (known) {
            known.reading = false;
            known.nextRead = nanoTime.getAsLong() + next.toNanos();
        }
    }

    private void readInOrder(UUID playerUuid, Known known) {
        PlayerLock held = acquire(playerUuid);
        if (held == null) {
            return; // main thread only: a write of this player is in progress beyond its wait
        }
        try {
            if (known.joinedAs != null && here.get(playerUuid) != known) {
                return; // the player left while this read waited
            }
            PlayerTradeSettings row = readStoredRow(playerUuid);
            if (row != null && known.joinedAs != null && !known.joinedAs.equals(row.getPlayerName())) {
                row = change(playerUuid, known.joinedAs, unchanged -> false).row;
                if (row == null) {
                    known.row = null; // not renamed: the row read before may be out of date, the next use reads again
                    return;
                }
            }
            known.row = row == null ? NO_ROW : row;
        } finally {
            release(playerUuid, held);
        }
    }

    /**
     * Drop a player who left this server from the cache. Nothing is written: every change was written
     * when it was made or is still in the queue, and the copy held here may be older than what another server has
     * stored since.
     *
     * @param playerUuid the player who quit
     */
    public void playerQuit(UUID playerUuid) {
        here.remove(playerUuid);
    }

    /** The settings as this server knows them: a row, {@link #NO_ROW}, or {@code null}, which starts a read. */
    private PlayerTradeSettings known(UUID playerUuid, boolean atOnce) {
        Known known = here.get(playerUuid);
        if (known == null) {
            known = away(playerUuid);
        }
        PlayerTradeSettings row = known.row;
        if (row == null || known.joinedAs == null) {
            startRead(playerUuid, known, atOnce && row == null);
            row = known.row;
        }
        return row;
    }

    private Known away(UUID playerUuid) {
        long now = nanoTime.getAsLong();
        Known known = away.get(playerUuid);
        if (known == null) {
            away.values().removeIf(old -> now - old.askedAt > AWAY_KEPT.toNanos());
            known = away.computeIfAbsent(playerUuid, uuid -> new Known(null, now));
        }
        known.askedAt = now;
        return known;
    }

    /** After a write, the cache holds the row as written. Called holding the player's lock, so the last publication is the last write. */
    private void rememberWritten(UUID playerUuid, PlayerTradeSettings row) {
        Known known = here.get(playerUuid);
        if (known == null) {
            known = away.get(playerUuid);
        }
        if (known != null) {
            known.row = row;
        }
    }

    /**
     * After a change that did not go through, what is held may differ from what is stored: a write that timed out may
     * still be stored, and a contended row was changed by another server. Read it again; after a failure the held
     * settings are not used until then. Called holding the player's lock.
     */
    private void readAgain(UUID playerUuid, SettingsWrite write) {
        Known known = here.get(playerUuid);
        if (known == null) {
            away.remove(playerUuid);
            return;
        }
        if (write == SettingsWrite.FAILED) {
            known.row = null;
        }
        startRead(playerUuid, known, true);
    }

    /** The row held for a player on this server, or {@code null}. */
    private PlayerTradeSettings heldRow(UUID playerUuid) {
        Known known = here.get(playerUuid);
        PlayerTradeSettings row = known == null ? null : known.row;
        return row == NO_ROW ? null : row;
    }

    private void logBrokenWork(Throwable failure) {
        plugin.getLogger().error(failure, tradeText.log("log_settings_work_broken"));
    }

    /**
     * The player's settings as this server knows them now, for a decision or an answer to a player. Never waits for
     * the database. A background write that fails can make settings unknown at any moment, so take them once and
     * decide everything on that; do not decide anything while they are unknown.
     *
     * @param playerUuid Player UUID
     * @return the settings, with the default values for a player without stored settings; null when they are not
     *         known yet, which starts a read, so that they are soon; read-only
     */
    public PlayerTradeSettings currentSettings(UUID playerUuid) {
        return orDefaults(playerUuid, known(playerUuid, true));
    }

    private static PlayerTradeSettings orDefaults(UUID playerUuid, PlayerTradeSettings known) {
        return known == NO_ROW ? new PlayerTradeSettings(playerUuid, null) : known;
    }

    /**
     * Get or create player settings: the cached settings of a player online here, otherwise the stored
     * row, created (with the defaults) when there is none. A stored name that differs from
     * {@code playerName} is updated through {@link #change}.
     * <p>
     * This waits for the database. Do not call it on the server thread; this module does not use it.
     *
     * @param playerUuid Player UUID
     * @param playerName Player name
     * @return the player's settings; read-only -- a change goes through this service's change methods
     */
    public PlayerTradeSettings getOrCreateSettings(UUID playerUuid, String playerName) {
        PlayerTradeSettings cached = heldRow(playerUuid);
        if (cached != null) {
            return cached;
        }
        PlayerLock held = acquire(playerUuid);
        if (held == null) {
            // Main thread, a write of this player in progress: read without caching (an insert never overwrites).
            PlayerTradeSettings stored = readStoredRow(playerUuid);
            return stored != null ? stored : createSettings(playerUuid, playerName);
        }
        try {
            cached = heldRow(playerUuid);
            if (cached != null) {
                return cached; // loaded or written while this thread waited for the lock
            }
            PlayerTradeSettings settings = readStoredRow(playerUuid);
            if (settings == null) {
                settings = createSettings(playerUuid, playerName);
            } else if (playerName != null && !playerName.equals(settings.getPlayerName())) {
                ChangeResult renamed = change(playerUuid, playerName, unchanged -> false);
                if (renamed.row == null) {
                    return settings; // not renamed: may be out of date, so it is not kept
                }
                settings = renamed.row;
            }
            rememberWritten(playerUuid, settings);
            return settings;
        } finally {
            release(playerUuid, held);
        }
    }

    /**
     * Get player settings, as this server knows them. Never waits for the database: settings that are not known yet
     * are read in the background ({@link #currentSettings} tells the two apart).
     *
     * @param playerUuid Player UUID
     * @return PlayerTradeSettings, or null when the player has no stored settings or they are not known yet; read-only
     */
    public PlayerTradeSettings getSettings(UUID playerUuid) {
        PlayerTradeSettings known = known(playerUuid, false);
        return known == NO_ROW ? null : known;
    }

    private PlayerTradeSettings selectCanonicalSettings(List<PlayerTradeSettings> existing) {
        return existing.stream()
            .min(Comparator.comparing(PlayerTradeSettings::getId, Comparator.nullsLast(String::compareTo)))
            .orElse(existing.get(0));
    }
    
    /**
     * Create the player's first settings row, under the id every server derives for this player.
     * <p>
     * A new row's id is the player's UUID, not a random one, so two servers sharing a database that both
     * read "no row" and both create one address the same primary key: the second insert fails instead of
     * adding a second row, and that server takes the row the first one wrote (UltiKits/UltiTrade#57).
     * An insert never overwrites a stored row, so it cannot revert another server's change
     * (UltiKits/UltiTrade#54).
     */
    private PlayerTradeSettings createSettings(UUID playerUuid, String playerName) {
        PlayerTradeSettings settings = new PlayerTradeSettings(playerUuid, playerName);
        settings.setId(playerUuid.toString());
        try {
            settingsOperator.insert(settings);
            // The stored row, not this object: the JSON backend ignores an insert whose id another writer on this
            // server stored first, and returns normally (Codex run 1 on PR #66).
            PlayerTradeSettings stored = readStoredRow(playerUuid);
            if (stored == null) {
                throw new IllegalStateException("the inserted trade settings row of " + playerUuid + " is not stored");
            }
            return stored;
        } catch (IllegalStateException notStored) {
            throw notStored;
        } catch (RuntimeException insertFailed) {
            List<PlayerTradeSettings> existing = rowsOf(playerUuid.toString());
            if (existing.isEmpty()) {
                throw insertFailed;
            }
            return selectCanonicalSettings(existing);
        }
    }

    private List<PlayerTradeSettings> rowsOf(String playerUuid) {
        List<PlayerTradeSettings> rows = settingsOperator.query()
            .where("player_uuid").eq(playerUuid)
            .list();
        return rows == null ? new ArrayList<>() : rows;
    }

    /**
     * Check if player has trade enabled; {@code true} while that is not known ({@link #currentSettings}).
     *
     * @param playerUuid Player UUID
     * @return true if trade is enabled
     */
    public boolean isTradeEnabled(UUID playerUuid) {
        PlayerTradeSettings settings = getSettings(playerUuid);
        return settings == null || settings.isTradeEnabled();
    }
    
    /**
     * Toggle trade status for player.
     *
     * @param player Player
     * @return the trade-enabled state now stored: the toggled state when it was written, otherwise the
     *         state as it is (see {@link #toggle} for whether the write happened)
     */
    public boolean toggleTrade(Player player) {
        SettingsChangeResult result = toggle(player);
        return result.getSettings() != null ? result.getSettings().isTradeEnabled() : isTradeEnabled(player.getUniqueId());
    }

    /**
     * Flip {@code player}'s trading on or off, through {@link #change}: the stored state is read again
     * and flipped, written only if the row still holds what was read. The state flipped is the stored
     * one, so a toggle another server made in the meantime is not reverted -- both toggles count
     * (UltiKits/UltiTrade#54). This waits for the database; the server thread uses {@link #requestToggle}.
     *
     * @param player the player toggling
     * @return what happened, and the settings as now stored ({@code null} unless written)
     */
    public SettingsChangeResult toggle(Player player) {
        ChangeResult result = change(player.getUniqueId(), player.getName(), row -> {
            row.setTradeEnabled(!row.isTradeEnabled());
            return true;
        });
        return new SettingsChangeResult(result.write, result.write == SettingsWrite.WRITTEN ? result.row : null);
    }
    
    /**
     * Check if target is blocked by player; {@code false} while that is not known ({@link #currentSettings}).
     *
     * @param playerUuid Player UUID
     * @param targetUuid Target UUID
     * @return true if target is blocked
     */
    public boolean isBlocked(UUID playerUuid, UUID targetUuid) {
        PlayerTradeSettings settings = getSettings(playerUuid);
        return settings != null && settings.isBlocked(targetUuid.toString());
    }
    
    /**
     * Block a player.
     *
     * @param player Player doing the blocking
     * @param targetUuid Target to block
     * @return true if blocked successfully
     */
    public boolean blockPlayer(Player player, UUID targetUuid) {
        return block(player, targetUuid) == SettingsWrite.WRITTEN;
    }

    /**
     * Add {@code targetUuid} to {@code player}'s blocklist, through {@link #change}: the stored row is
     * read again and only the block is added to it, so a setting another server changed is kept.
     * This waits for the database; the server thread uses {@link #requestBlock}.
     *
     * @param player     the player doing the blocking
     * @param targetUuid the player to block
     * @return {@link SettingsWrite#WRITTEN}; {@link SettingsWrite#UNCHANGED} when the stored list already
     *         holds the target; {@link SettingsWrite#BUSY} when nothing was written;
     *         {@link SettingsWrite#FAILED} when the write is not confirmed
     */
    public SettingsWrite block(Player player, UUID targetUuid) {
        String target = targetUuid.toString();
        return change(player.getUniqueId(), player.getName(), row -> row.blockPlayer(target)).write;
    }

    // ==================== Changes asked for on the server thread (UltiKits/UltiTrade#154) ====================

    /**
     * {@link #toggle} in the background, after every change this player asked for earlier.
     *
     * @param player the player toggling
     * @return completed on the server thread once the change is stored or given up, also when the player has left.
     *         {@link SettingsWrite#BUSY} at once, with nothing changed, when too many of the player's changes are
     *         unfinished
     */
    public CompletableFuture<SettingsChangeResult> requestToggle(Player player) {
        return request(player, () -> toggle(player));
    }

    /**
     * {@link #block} in the background, as {@link #requestToggle}.
     *
     * @param player     the player doing the blocking
     * @param targetUuid the player to block
     * @return as {@link #requestToggle}, without the settings
     */
    public CompletableFuture<SettingsChangeResult> requestBlock(Player player, UUID targetUuid) {
        return request(player, () -> new SettingsChangeResult(block(player, targetUuid), null));
    }

    /**
     * {@link #unblock} in the background, as {@link #requestToggle}.
     *
     * @param player     the player doing the unblocking
     * @param targetUuid the player to unblock
     * @return as {@link #requestToggle}, without the settings
     */
    public CompletableFuture<SettingsChangeResult> requestUnblock(Player player, UUID targetUuid) {
        return request(player, () -> new SettingsChangeResult(unblock(player, targetUuid), null));
    }

    private CompletableFuture<SettingsChangeResult> request(Player player, Supplier<SettingsChangeResult> change) {
        UUID playerUuid = player.getUniqueId();
        String playerName = player.getName();
        var answer = new CompletableFuture<SettingsChangeResult>();
        if (queue.full(playerUuid)) {
            answer.complete(new SettingsChangeResult(SettingsWrite.BUSY, null));
            return answer;
        }
        var failed = new SettingsChangeResult(SettingsWrite.FAILED, null);
        Runnable abandoned = () -> {
            plugin.getLogger().warn(tradeText.log("log_settings_unfinished", arg("player", playerName)));
            answer.complete(failed);
        };
        Runnable task = () -> {
            SettingsChangeResult result = failed;
            try {
                result = change.get();
            } finally {
                answer(answer, result);
            }
        };
        if (!queue.add(scheduler, playerUuid, task, abandoned)) {
            abandoned.run();
        }
        return answer;
    }

    private void answer(CompletableFuture<SettingsChangeResult> answer, SettingsChangeResult result) {
        answers.add(() -> answer.complete(result));
        if (scheduler == null) {
            giveAnswers();
            return;
        }
        try {
            scheduler.global().run(this::giveAnswers);
        } catch (RuntimeException stopping) {
            // The module is being unloaded: shutdown gives the answer.
        }
    }

    private void giveAnswers() {
        for (Runnable answer = answers.poll(); answer != null; answer = answers.poll()) {
            answer.run();
        }
    }

    // ==================== Conditional settings writes (UltiKits/UltiTrade#54) ====================

    /**
     * How many times one settings change is tried before it is given up as contended -- the same bound
     * as UltiEconomy's balance changes (UltiKits/UltiEconomy#41).
     */
    static final int MAX_WRITE_ATTEMPTS = 3;

    /** What one settings change did. */
    public enum SettingsWrite {
        /** The change was written to the stored row. */
        WRITTEN,
        /** The stored row already held what the change asked for; nothing was written. */
        UNCHANGED,
        /**
         * The stored row changed again on every attempt (another server is writing it); nothing was
         * written, and the player is asked to try again.
         */
        BUSY,
        /** The storage failed; the write is not confirmed, and one that timed out may still be stored. */
        FAILED
    }

    /** One change to a player's settings, applied to the row as read. Returns whether it changed anything. */
    @FunctionalInterface
    private interface SettingsChange {
        boolean apply(PlayerTradeSettings row);
    }

    /** The result of {@link #change}: what happened, and the row as now stored ({@code null} when unknown). */
    private static final class ChangeResult {
        final SettingsWrite write;
        final PlayerTradeSettings row;

        ChangeResult(SettingsWrite write, PlayerTradeSettings row) {
            this.write = write;
            this.row = row;
        }
    }

    /** What a settings change did, and the settings as now stored. */
    public static final class SettingsChangeResult {
        private final SettingsWrite write;
        private final PlayerTradeSettings settings;

        /**
         * @param write    what the change did
         * @param settings the settings as now stored when the change was written; otherwise {@code null}
         */
        public SettingsChangeResult(SettingsWrite write, PlayerTradeSettings settings) {
            this.write = write;
            this.settings = settings;
        }

        /** @return what the change did */
        public SettingsWrite getWrite() {
            return write;
        }

        /** @return the settings as now stored when the change was written; otherwise {@code null} */
        public PlayerTradeSettings getSettings() {
            return settings;
        }
    }

    /**
     * Apply one change to a player's stored settings so that it can never revert a change another server
     * sharing the database made (UltiKits/UltiTrade#54; maintainer decision of 2026-10-06, the UltiEconomy
     * pattern).
     * <p>
     * The row is read from the database -- never from the cache -- the change is applied to it, and it is
     * written with {@code DataOperator#updateIf} conditioned on <b>every</b> value it was read with.
     * {@code updateIf} writes every column, so conditioning on all of them is what makes the write change
     * only what this change changed: if any column moved since the read, nothing is written, the row is
     * read again and the change decided again on the new values, at most {@link #MAX_WRITE_ATTEMPTS} times.
     * The player's live name is written with the change when the stored one differs.
     * <p>
     * A player with no stored row gets one, under the player's UUID as id (as {@link #createSettings}):
     * built from the settings this server last held for the player when it holds any -- the row was
     * deleted while the server ran, and the maintainer's decision of 2026-10-04 re-creates it with the
     * current settings (UltiKits/UltiTrade#57) -- and from the defaults otherwise. When another server
     * inserts the same id first, the insert fails and the change is applied to that server's row instead.
     * <p>
     * After a write, the cache holds the row as written ({@link #rememberWritten}), in this server's write order.
     * A failure is logged with the player named and nothing is written: a contended row with the reason,
     * a storage error with its exception.
     */
    private ChangeResult change(UUID playerUuid, String playerName, SettingsChange change) {
        String failureLine = tradeText.log("log_settings_save_failed", arg("player", String.valueOf(playerName)));
        PlayerLock held = acquire(playerUuid);
        if (held == null) {
            // Main thread only: another write of this player did not finish within about one tick. Nothing is read or
            // written (maintainer decision 2026-10-06).
            return new ChangeResult(SettingsWrite.BUSY, null);
        }
        try {
            return changeInOrder(playerUuid, playerName, change, failureLine);
        } finally {
            release(playerUuid, held);
        }
    }

    /** {@link #change}, holding the player's lock. */
    private ChangeResult changeInOrder(UUID playerUuid, String playerName, SettingsChange change, String failureLine) {
        try {
            for (int attempt = 1; ; attempt++) {
                PlayerTradeSettings row = readStoredRow(playerUuid);
                if (row == null) {
                    ChangeResult unchanged = createWith(playerUuid, playerName, change);
                    if (unchanged != null) {
                        return unchanged;
                    }
                    row = readStoredRow(playerUuid);
                    if (row == null) {
                        // The JSON backend ignores an insert whose id it already holds, and returns normally: only
                        // reading the row back proves one is stored (UltiKits/UltiTrade#52, #57).
                        throw new IllegalStateException("the trade settings row of " + playerUuid + " is not stored");
                    }
                }
                ChangeResult result = updateWith(row, playerName, change);
                if (result != null) {
                    if (result.row != null) {
                        rememberWritten(playerUuid, result.row);
                    }
                    return result;
                }
                if (attempt >= MAX_WRITE_ATTEMPTS) {
                    if (plugin != null) {
                        plugin.getLogger().warn(failureLine + ": " + tradeText.log("log_settings_write_contended"));
                    }
                    readAgain(playerUuid, SettingsWrite.BUSY);
                    return new ChangeResult(SettingsWrite.BUSY, null);
                }
            }
        } catch (RuntimeException e) {
            if (plugin != null) {
                plugin.getLogger().warn(e, failureLine);
            }
            readAgain(playerUuid, SettingsWrite.FAILED);
            return new ChangeResult(SettingsWrite.FAILED, null);
        }
    }

    /** The player's stored row as it is now in the database (the canonical lowest-id row), or {@code null}. */
    private PlayerTradeSettings readStoredRow(UUID playerUuid) {
        List<PlayerTradeSettings> rows = rowsOf(playerUuid.toString());
        return rows.isEmpty() ? null : selectCanonicalSettings(rows);
    }

    /**
     * One attempt on an existing row: apply the change and write it only if the row still holds every
     * value it was read with. Returns {@code null} when it did not (re-read and try again).
     */
    private ChangeResult updateWith(PlayerTradeSettings row, String playerName, SettingsChange change) {
        WhereCondition[] asRead = valuesAsRead(row);
        boolean renamed = playerName != null && !playerName.equals(row.getPlayerName());
        if (renamed) {
            row.setPlayerName(playerName);
        }
        boolean changed = change.apply(row);
        if (!changed && !renamed) {
            return new ChangeResult(SettingsWrite.UNCHANGED, row);
        }
        if (!settingsOperator.updateIf(row, asRead)) {
            return null;
        }
        return new ChangeResult(changed ? SettingsWrite.WRITTEN : SettingsWrite.UNCHANGED, row);
    }

    /**
     * For a player with no stored row: insert one <b>without</b> the change -- the settings this server last held
     * for the player (the row was deleted while they were online here; the maintainer's decision of 2026-10-04
     * re-creates it with the current settings, UltiKits/UltiTrade#57) or the defaults -- under the player's UUID
     * as id. The change is then applied by {@link #change} to whatever row is stored, through the same conditional
     * write as every other change. Inserting the change itself could not tell a stored insert from one the JSON
     * backend ignored because another writer on this server (the statistics task) had inserted the row first, and
     * would report the change as written while it was not (Codex run 1 on PR #66). On the relational backends a
     * duplicate insert fails, and the change is likewise applied to the row the other writer stored.
     * <p>
     * Returns {@code UNCHANGED} when the change would change nothing for a player this server holds nothing for
     * (nothing is inserted); otherwise {@code null}.
     */
    private ChangeResult createWith(UUID playerUuid, String playerName, SettingsChange change) {
        PlayerTradeSettings held = heldRow(playerUuid);
        PlayerTradeSettings base = held != null ? copyOf(held) : new PlayerTradeSettings(playerUuid, playerName);
        base.setId(playerUuid.toString());
        if (playerName != null) {
            base.setPlayerName(playerName);
        }
        if (held == null && !change.apply(copyOf(base))) {
            // Nothing to record for a player with no row and no settings this server knows of.
            return new ChangeResult(SettingsWrite.UNCHANGED, null);
        }
        try {
            settingsOperator.insert(base);
        } catch (RuntimeException insertFailed) {
            if (readStoredRow(playerUuid) == null) {
                throw insertFailed;
            }
            return null; // another server inserted the row first: the change is applied to it
        }
        if (held != null && plugin != null) {
            plugin.getLogger().warn(tradeText.log("log_settings_row_recreated", arg("player", String.valueOf(base.getPlayerName()))));
        }
        return null;
    }

    /** A detached copy of {@code settings}, so a row built from it never shares state with the cache. */
    private static PlayerTradeSettings copyOf(PlayerTradeSettings settings) {
        PlayerTradeSettings copy = new PlayerTradeSettings();
        copy.setPlayerUuid(settings.getPlayerUuid());
        copy.setPlayerName(settings.getPlayerName());
        copy.setTradeEnabled(settings.isTradeEnabled());
        copy.setBlockedPlayersJson(settings.getBlockedPlayersJson());
        copy.setTotalTrades(settings.getTotalTrades());
        copy.setTotalMoneyTraded(settings.getTotalMoneyTraded());
        copy.setTotalExpTraded(settings.getTotalExpTraded());
        copy.setLastTradeTime(settings.getLastTradeTime());
        return copy;
    }

    /**
     * One condition per stored column, holding the value {@code row} was read with -- the
     * compare-and-set of {@link #change}. The values are bound exactly as the framework binds them when
     * it writes the row, so a column compares equal to the value it was read as on every backend. A
     * column read as {@code null} cannot be compared ({@code updateIf} refuses a null value, because
     * {@code = NULL} is never true) and is left out; this module never writes a null into any of them.
     */
    private static WhereCondition[] valuesAsRead(PlayerTradeSettings row) {
        List<WhereCondition> conditions = new ArrayList<>();
        addCondition(conditions, "player_uuid", row.getPlayerUuid());
        addCondition(conditions, "player_name", row.getPlayerName());
        addCondition(conditions, "trade_enabled", row.isTradeEnabled());
        addCondition(conditions, "blocked_players", row.getBlockedPlayersJson());
        addCondition(conditions, "total_trades", row.getTotalTrades());
        addCondition(conditions, "total_money_traded", row.getTotalMoneyTraded());
        addCondition(conditions, "total_exp_traded", row.getTotalExpTraded());
        addCondition(conditions, "last_trade_time", row.getLastTradeTime());
        return conditions.toArray(new WhereCondition[0]);
    }

    private static void addCondition(List<WhereCondition> conditions, String column, Object value) {
        if (value != null) {
            conditions.add(WhereCondition.builder().column(column).value(value).build());
        }
    }
    
    /**
     * Unblock a player.
     *
     * @param player Player doing the unblocking
     * @param targetUuid Target to unblock
     * @return true if unblocked successfully
     */
    public boolean unblockPlayer(Player player, UUID targetUuid) {
        return unblock(player, targetUuid) == SettingsWrite.WRITTEN;
    }

    /**
     * Remove {@code targetUuid} from {@code player}'s blocklist, through {@link #change}: the stored list
     * is read again and only that player removed, so a block another server added is kept
     * (UltiKits/UltiTrade#54). This waits for the database; the server thread uses {@link #requestUnblock}.
     *
     * @param player     the player doing the unblocking
     * @param targetUuid the player to unblock
     * @return {@link SettingsWrite#WRITTEN}; {@link SettingsWrite#UNCHANGED} when the stored list does not
     *         hold the target; {@link SettingsWrite#BUSY} when nothing was written;
     *         {@link SettingsWrite#FAILED} when the write is not confirmed
     */
    public SettingsWrite unblock(Player player, UUID targetUuid) {
        String target = targetUuid.toString();
        return change(player.getUniqueId(), player.getName(), row -> row.unblockPlayer(target)).write;
    }
    
    /**
     * Get player statistics, as this server knows them. Never waits for the database: statistics that are not known
     * yet are read in the background, after a failure only every {@link #READ_RETRY}, because placeholders ask often.
     *
     * @param playerUuid Player UUID
     * @return PlayerTradeSettings with statistics, with the default values for a player without stored settings;
     *         null when they are not known yet
     */
    public PlayerTradeSettings getPlayerStats(UUID playerUuid) {
        return orDefaults(playerUuid, known(playerUuid, false));
    }
    
    /**
     * Get trade logs for a player.
     *
     * @param playerUuid Player UUID
     * @param limit Maximum number of logs to return
     * @return List of trade logs
     */
    public List<TradeLogData> getPlayerLogs(UUID playerUuid, int limit) {
        try {
            List<TradeLogData> allLogs = logOperator.getAll();
            String uuidStr = playerUuid.toString();
            
            List<TradeLogData> playerLogs = new ArrayList<>();
            for (TradeLogData log : allLogs) {
                if (uuidStr.equals(log.getPlayer1Uuid()) || uuidStr.equals(log.getPlayer2Uuid())) {
                    playerLogs.add(log);
                }
            }
            
            // Sort by time descending
            playerLogs.sort((a, b) -> Long.compare(b.getTradeTime(), a.getTradeTime()));
            
            // Limit results
            if (playerLogs.size() > limit) {
                return playerLogs.subList(0, limit);
            }
            return playerLogs;
            
        } catch (Exception e) {
            plugin.getLogger().warn(e, tradeText.log("log_player_logs_failed"));
            return new ArrayList<>();
        }
    }
}
