package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.entity.PlayerTradeSettings;
import com.ultikits.plugins.trade.i18n.CatalogueText;
import com.ultikits.plugins.trade.service.TradeLogService.SettingsChangeResult;
import com.ultikits.plugins.trade.service.TradeLogService.SettingsWrite;
import com.ultikits.plugins.trade.testsupport.SharedSqliteDatabase;
import com.ultikits.plugins.trade.testsupport.SilentDatabase;
import com.ultikits.ultitools.interfaces.DataOperator;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** What becomes of a settings change that fails, or is unfinished when the player leaves or the module stops (UltiKits/UltiTrade#154). */
@Timeout(60)
class TradeSettingsUnfinishedChangeTest {

    @TempDir
    Path dir;

    private final AtomicLong now = new AtomicLong();
    private SilentDatabase database;
    private DataOperator<PlayerTradeSettings> table;
    private TradeLogService service;
    private UUID playerUuid;
    private Player player;

    @BeforeEach
    void setUp() throws Exception {
        UltiTradeTestHelper.setUp();
        Thread serverThread = Thread.currentThread();
        doAnswer(call -> Thread.currentThread() == serverThread).when(Bukkit.getServer()).isPrimaryThread();
        database = new SilentDatabase();
        table = SharedSqliteDatabase.in(dir).openAs(PlayerTradeSettings.class);
        service = new TradeLogService();
        UltiTradeTestHelper.setField(service, "plugin", UltiTradeTestHelper.getMockPlugin());
        UltiTradeTestHelper.setField(service, "config", UltiTradeTestHelper.createDefaultConfig());
        UltiTradeTestHelper.setField(service, "settingsOperator", database.over(table));
        UltiTradeTestHelper.setField(service, "scheduler", database.scheduler);
        UltiTradeTestHelper.setField(service, "nanoTime", (LongSupplier) now::get);
        CatalogueText.install(service, "en");
        playerUuid = UUID.randomUUID();
        player = UltiTradeTestHelper.createMockPlayer("Alice", playerUuid);
        service.playerJoined(player);
        database.answer();
    }

    @AfterEach
    void tearDown() throws Exception {
        database.answer();
        assertThat(database.callsOnServerThread).as("calls on the server thread").hasValue(0);
        UltiTradeTestHelper.tearDown();
    }

    private static SettingsWrite outcome(CompletableFuture<SettingsChangeResult> change) {
        assertThat(change).isCompleted();
        return change.join().getWrite();
    }

    private void verifyWarned(int times, String line) {
        verify(UltiTradeTestHelper.getMockLogger(), times(times)).warn(line);
    }

    private static final String UNFINISHED = "The module stopped before the database confirmed a change to the trade "
            + "settings of Alice; the change may not have been saved";

    @Test
    void aWriteWhoseAnswerIsLostIsReportedAndWhatIsStoredIsReadAgain() throws Exception {
        database.answersToWritesLost = new IllegalStateException("Read timed out");
        var change = service.requestToggle(player);
        database.answer();

        assertThat(outcome(change)).isEqualTo(SettingsWrite.FAILED);
        assertThat(table.getAll()).as("precondition: stored all the same").singleElement()
                .satisfies(row -> assertThat(row.isTradeEnabled()).isFalse());
        assertThat(service.currentSettings(playerUuid)).isNotNull();
        assertThat(service.isTradeEnabled(playerUuid)).as("as stored").isFalse();
    }

    @Test
    void settingsAreUnknownAfterAFailedWriteUntilTheyAreRead() throws Exception {
        database.readsFail = new IllegalStateException("Communications link failure");
        var change = service.requestToggle(player);
        database.answer();
        assertThat(outcome(change)).isEqualTo(SettingsWrite.FAILED);
        assertThat(service.getPlayerStats(playerUuid)).isNull();

        database.readsFail = null;
        database.stopAnswering(); // a read that ended at once would be answered by the same call
        assertThat(service.currentSettings(playerUuid)).isNull();
        database.answer();
        assertThat(service.currentSettings(playerUuid)).isNotNull();
        assertThat(service.getPlayerStats(playerUuid).isTradeEnabled()).isTrue();
    }

    @Test
    void settingsReadBeforeARenameThatAnotherServerOvertookAreNotUsed() throws Exception {
        service.requestToggle(player);
        database.answer();
        service.playerQuit(playerUuid);
        String blocked = UUID.randomUUID().toString();
        database.overtakesWrites = () -> {
            PlayerTradeSettings row = table.getAll().getFirst();
            row.setTotalTrades(row.getTotalTrades() + 1);
            row.blockPlayer(blocked);
            table.updateCounted(row);
        };
        service.playerJoined(UltiTradeTestHelper.createMockPlayer("Alicia", playerUuid));
        database.answer();
        assertThat(table.getAll()).as("precondition: overtaken every time").singleElement()
                .satisfies(row -> assertThat(row.getPlayerName()).isEqualTo("Alice"));

        assertThat(service.getPlayerStats(playerUuid)).isNull();
        database.overtakesWrites = null;
        now.addAndGet(TradeLogService.READ_RETRY.toNanos());
        database.stopAnswering();
        assertThat(service.getPlayerStats(playerUuid)).isNull();
        database.answer();
        assertThat(service.currentSettings(playerUuid).isBlocked(blocked)).isTrue();
        assertThat(service.currentSettings(playerUuid).getPlayerName()).isEqualTo("Alicia");
    }

    @Test
    void aFailedReadIsRepeatedForPlaceholdersOnlyAfterAWhileAndLoggedOnce() throws Exception {
        database.readsFail = new IllegalStateException("Communications link failure");
        service.playerQuit(playerUuid);
        service.playerJoined(player);
        database.answer();
        int before = database.reads.get();

        for (int refresh = 0; refresh < 10; refresh++) {
            assertThat(service.getPlayerStats(playerUuid)).isNull();
        }
        database.answer();
        assertThat(database.reads).hasValue(before);

        now.addAndGet(TradeLogService.READ_RETRY.toNanos());
        assertThat(service.getPlayerStats(playerUuid)).isNull();
        database.answer();
        assertThat(database.reads).hasValue(before + 1);
        verify(UltiTradeTestHelper.getMockLogger()).warn(any(Throwable.class),
                argThat((String line) -> line.startsWith("Could not load the trade settings of Alice")));
    }

    @Test
    void tooManyUnfinishedChangesAreRefusedAtOnce() throws Exception {
        database.stopAnswering();
        List<CompletableFuture<SettingsChangeResult>> changes = new ArrayList<>();
        for (int i = 0; i < SettingsQueue.MAX_CHANGES; i++) {
            changes.add(service.requestToggle(player));
        }
        assertThat(outcome(service.requestToggle(player))).isEqualTo(SettingsWrite.BUSY);
        assertThat(changes).noneMatch(CompletableFuture::isDone);

        database.answer();
        assertThat(changes).allSatisfy(change -> assertThat(outcome(change)).isEqualTo(SettingsWrite.WRITTEN));
        assertThat(table.getAll().getFirst().isTradeEnabled()).as("an odd number of toggles").isFalse();
    }

    @Test
    void aChangeIsStoredAfterThePlayerLeftAndTheNextJoinSeesIt() throws Exception {
        database.stopAnswering();
        var change = service.requestToggle(player);
        service.playerQuit(playerUuid);
        service.playerJoined(player);
        database.answer();

        assertThat(outcome(change)).isEqualTo(SettingsWrite.WRITTEN);
        assertThat(service.isTradeEnabled(playerUuid)).isFalse();

        database.stopAnswering();
        service.requestToggle(player);
        service.playerQuit(playerUuid);
        database.answer();
        assertThat(table.getAll().getFirst().isTradeEnabled()).isTrue();
        assertThat(SettingsCacheProbe.rows(service)).as("nothing is held for a player who left").isEmpty();
    }

    @Test
    void aReloadLeavesUnfinishedChangesAlone() throws Exception {
        database.stopAnswering();
        var change = service.requestToggle(player);
        service.reloadCleanupTask();
        database.answer();
        assertThat(outcome(change)).isEqualTo(SettingsWrite.WRITTEN);
    }

    @Test
    void aStopWaitsForAChangeAndGivesItsAnswer() throws Exception {
        database.stopAnswering();
        var first = service.requestToggle(player);
        var second = service.requestBlock(player, UUID.randomUUID());
        Thread recovery = Thread.ofVirtual().start(() -> {
            try {
                Thread.sleep(200);
                database.answer();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        service.shutdown();

        assertThat(outcome(first)).isEqualTo(SettingsWrite.WRITTEN);
        assertThat(outcome(second)).isEqualTo(SettingsWrite.WRITTEN);
        verifyWarned(0, UNFINISHED);
        recovery.join();
    }

    @Test
    void aStopWithoutADatabaseEndsNamesTheChangesAndNeverStartsTheWaitingOnes() throws Exception {
        UltiTradeTestHelper.setField(service, "stopLimit", Duration.ofMillis(200));
        database.stopAnswering();
        var running = service.requestToggle(player);
        var waiting = service.requestBlock(player, UUID.randomUUID());

        long start = System.nanoTime();
        service.shutdown();

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
        assertThat(outcome(running)).isEqualTo(SettingsWrite.FAILED);
        assertThat(outcome(waiting)).isEqualTo(SettingsWrite.FAILED);
        verifyWarned(2, UNFINISHED);

        database.answer();
        assertThat(table.getAll()).allSatisfy(row -> assertThat(row.getBlockedPlayers()).isEmpty());
        assertThat(outcome(service.requestToggle(player))).as("a change after the stop").isEqualTo(SettingsWrite.FAILED);
    }

    @Test
    void aChangeThatCannotBeScheduledIsReported() throws Exception {
        var async = database.scheduler.async();
        doThrow(new RejectedExecutionException()).when(async).run(any(Runnable.class));
        assertThat(outcome(service.requestToggle(player))).isEqualTo(SettingsWrite.FAILED);
        verifyWarned(1, UNFINISHED);
    }

    @Test
    void anErrorInOneChangeDoesNotHoldTheNext() throws Exception {
        DataOperator<PlayerTradeSettings> own = UltiTradeTestHelper.getField(service, "settingsOperator");
        AtomicLong calls = new AtomicLong();
        UltiTradeTestHelper.setField(service, "settingsOperator", mock(DataOperator.class, call -> {
            if (calls.getAndIncrement() == 0) {
                Thread.sleep(200); // the next change is waiting by then
                throw new NoClassDefFoundError("a class of the database driver");
            }
            return call.getMethod().invoke(own, call.getRawArguments());
        }));
        var broken = service.requestToggle(player);
        var next = service.requestToggle(player);
        database.answer();
        verify(UltiTradeTestHelper.getMockLogger()).error(any(NoClassDefFoundError.class),
                eq("A background task for player trade settings stopped with an error"));
        assertThat(outcome(broken)).isEqualTo(SettingsWrite.FAILED);
        assertThat(outcome(next)).isEqualTo(SettingsWrite.WRITTEN);
    }

    @Test
    void aPlayerWhoIsNotHereIsReadInTheBackgroundAndAgainAfterAWhile() throws Exception {
        UUID away = UUID.randomUUID();
        PlayerTradeSettings row = new PlayerTradeSettings(away, "Bob");
        row.setId(away.toString());
        row.setTotalTrades(3);
        table.insert(row);

        database.stopAnswering();
        assertThat(service.getPlayerStats(away)).isNull();
        database.answer();
        int reads = database.reads.get();
        assertThat(service.getPlayerStats(away).getTotalTrades()).isEqualTo(3);
        database.answer();
        assertThat(database.reads).hasValue(reads);

        row.setTotalTrades(4); // on the server Bob plays on
        table.updateCounted(row);
        now.addAndGet(TradeLogService.AWAY_REFRESH.toNanos());
        database.stopAnswering();
        assertThat(service.getPlayerStats(away).getTotalTrades()).as("shown until the new value is read").isEqualTo(3);
        database.answer();
        assertThat(service.getPlayerStats(away).getTotalTrades()).isEqualTo(4);

        now.addAndGet(Duration.ofMinutes(6).toNanos());
        service.getPlayerStats(UUID.randomUUID());
        assertThat(UltiTradeTestHelper.<Map<UUID, ?>>getField(service, "away")).as("not kept for ever")
                .doesNotContainKey(away);
    }
}
