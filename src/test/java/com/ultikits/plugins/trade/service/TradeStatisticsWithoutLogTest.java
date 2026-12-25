package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.trade.entity.PlayerTradeSettings;
import com.ultikits.plugins.trade.entity.TradeLogData;
import com.ultikits.plugins.trade.entity.TradeSession;
import com.ultikits.plugins.trade.i18n.CatalogueText;
import com.ultikits.plugins.trade.testsupport.SharedSqliteDatabase;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.scheduling.TaskContext;
import com.ultikits.ultitools.scheduling.TaskHandle;
import com.ultikits.ultitools.scheduling.TaskState;

import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code enable-trade-log} decides only whether a trade is recorded; the statistics count it either way, and a failure
 * of one does not stop the other (UltiKits/UltiTrade#158). The tables are real, and so is every write.
 */
class TradeStatisticsWithoutLogTest {

    @TempDir
    Path dir;

    private final List<Runnable> submitted = new ArrayList<>();
    private DataOperator<PlayerTradeSettings> settings;
    private DataOperator<TradeLogData> logs;
    private TradeConfig config;
    private TradeLogService service;
    private Player alice;
    private Player bob;

    @BeforeEach
    void setUp() throws Exception {
        UltiTradeTestHelper.setUp();
        SharedSqliteDatabase database = SharedSqliteDatabase.in(dir);
        settings = database.openAs(PlayerTradeSettings.class);
        logs = database.openAs(TradeLogData.class);
        config = UltiTradeTestHelper.createDefaultConfig();
        service = new TradeLogService();
        UltiTradeTestHelper.setField(service, "plugin", UltiTradeTestHelper.getMockPlugin());
        UltiTradeTestHelper.setField(service, "config", config);
        UltiTradeTestHelper.setField(service, "settingsOperator", settings);
        UltiTradeTestHelper.setField(service, "logOperator", logs);
        CatalogueText.install(service, "en");
        alice = UltiTradeTestHelper.createMockPlayer("Alice", UUID.randomUUID());
        bob = UltiTradeTestHelper.createMockPlayer("Bob", UUID.randomUUID());
    }

    @AfterEach
    void tearDown() throws Exception {
        UltiTradeTestHelper.tearDown();
    }

    private void tradeLog(boolean enabled) {
        when(config.isEnableTradeLog()).thenReturn(enabled);
    }

    private TradeSession session() {
        TradeSession session = new TradeSession(alice, bob);
        session.setMoney(alice.getUniqueId(), 12.5);
        session.setExp(alice.getUniqueId(), 7);
        session.setMoney(bob.getUniqueId(), 3.0);
        return session;
    }

    private void completeTrade() {
        service.logCompletedTrade(session(), alice, bob, 0.0, 0);
    }

    /** Completed trades wait in {@link #submitted}; the task each one got is returned. */
    private TaskHandle writesWait(CompletableFuture<Void> completion) throws Exception {
        TaskHandle handle = mock(TaskHandle.class);
        when(handle.completion()).thenReturn(completion);
        TaskContext async = mock(TaskContext.class);
        when(async.run(any(Runnable.class))).thenAnswer(call -> {
            submitted.add(call.getArgument(0));
            return handle;
        });
        Scheduler scheduler = mock(Scheduler.class);
        when(scheduler.async()).thenReturn(async);
        UltiTradeTestHelper.setField(service, "scheduler", scheduler);
        return handle;
    }

    private void assertStatistics(Player player, int trades, double money, long experience) {
        assertThat(settings.getAll()).filteredOn(row -> player.getUniqueId().toString().equals(row.getPlayerUuid()))
                .as("the stored row of %s", player.getName()).singleElement().satisfies(row -> {
                    assertThat(row.getTotalTrades()).as("trades").isEqualTo(trades);
                    assertThat(row.getTotalMoneyTraded()).as("money given").isEqualTo(money);
                    assertThat(row.getTotalExpTraded()).as("experience given").isEqualTo(experience);
                    assertThat(row.getLastTradeTime()).as("last trade")
                            .isBetween(System.currentTimeMillis() - 60_000, System.currentTimeMillis());
                });
    }

    private void assertCountedOnce() {
        assertStatistics(alice, 1, 12.5, 7);
        assertStatistics(bob, 1, 3.0, 0);
    }

    /** {@code table}, whose method {@code name} fails for the rows {@code failing} matches. */
    @SuppressWarnings("unchecked")
    private static <T extends com.ultikits.ultitools.abstracts.data.BaseDataEntity<String>> DataOperator<T> failing(
            DataOperator<T> table, String name, Predicate<T> failing) {
        return (DataOperator<T>) Proxy.newProxyInstance(DataOperator.class.getClassLoader(), new Class<?>[] {DataOperator.class},
                (proxy, method, args) -> {
                    if (method.getName().equals(name) && failing.test((T) args[0])) {
                        throw new IllegalStateException("Data too long for column");
                    }
                    try {
                        return method.invoke(table, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    @Test
    void withTheLogOffACompletedTradeCountsAndLeavesNoRecord() {
        tradeLog(false);

        completeTrade();

        assertCountedOnce();
        assertThat(logs.getAll()).isEmpty();
    }

    @Test
    void withTheLogOffACancelledTradeLeavesNothing() {
        tradeLog(false);

        service.logCancelledTrade(session(), "Player left");

        assertThat(settings.getAll()).isEmpty();
        assertThat(logs.getAll()).isEmpty();
    }

    @Test
    void afterTheLogIsTurnedOnOnlyTheNextTradeIsRecordedAndEachCountsOnce() {
        tradeLog(false);
        completeTrade();
        tradeLog(true);
        TradeSession second = session();

        service.logCompletedTrade(second, alice, bob, 0.0, 0);

        assertThat(logs.getAll()).singleElement()
                .satisfies(row -> assertThat(row.getTradeId()).isEqualTo(second.getSessionId().toString()));
        assertStatistics(alice, 2, 25.0, 14);
        assertStatistics(bob, 2, 6.0, 0);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aReloadBeforeTheWriteChangesNeitherTheRecordNorTheCount(boolean enabledWhenCompleted) throws Exception {
        writesWait(new CompletableFuture<>());
        tradeLog(enabledWhenCompleted);
        completeTrade();
        assertThat(settings.getAll()).as("precondition: nothing is written yet").isEmpty();

        tradeLog(!enabledWhenCompleted);
        submitted.forEach(Runnable::run);

        assertThat(logs.getAll()).hasSize(enabledWhenCompleted ? 1 : 0);
        assertCountedOnce();
    }

    @Test
    void aRecordThatCannotBeWrittenIsReportedAndTheTradeStillCounts() throws Exception {
        UltiTradeTestHelper.setField(service, "logOperator", failing(logs, "insert", row -> true));

        completeTrade();

        assertCountedOnce();
        assertThat(logs.getAll()).isEmpty();
        verify(UltiTradeTestHelper.getMockLogger()).warn(any(Throwable.class), eq("Failed to log trade"));
        verify(UltiTradeTestHelper.getMockLogger(), never()).warn(any(Throwable.class),
                org.mockito.ArgumentMatchers.startsWith("Failed to save player settings"));
    }

    @Test
    void statisticsThatCannotBeWrittenAreReportedAndNothingElseIsLost() throws Exception {
        UltiTradeTestHelper.setField(service, "settingsOperator",
                failing(settings, "insert", row -> "Alice".equals(row.getPlayerName())));

        completeTrade();

        assertThat(logs.getAll()).hasSize(1);
        assertStatistics(bob, 1, 3.0, 0);
        assertThat(settings.getAll()).hasSize(1);
        verify(UltiTradeTestHelper.getMockLogger()).warn(any(Throwable.class), anyString());
        verify(UltiTradeTestHelper.getMockLogger()).warn(any(Throwable.class),
                eq(CatalogueText.catalogue("en").get("trade.log.settings_save_failed").replace("<player>", "Alice")));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aTradeWhoseWriteIsDroppedByAStopCountsOnce(boolean logEnabled) throws Exception {
        CompletableFuture<Void> completion = new CompletableFuture<>();
        TaskHandle handle = writesWait(completion);
        tradeLog(logEnabled);
        completeTrade();
        assertThat(settings.getAll()).as("precondition: nothing is written yet").isEmpty();

        when(handle.state()).thenReturn(TaskState.CANCELLED);
        completion.completeExceptionally(new java.util.concurrent.CancellationException("unloaded"));
        assertThat(submitted).as("precondition: the trade was handed to the scheduler").isNotEmpty();
        submitted.forEach(Runnable::run); // the scheduler was already starting it

        assertCountedOnce();
        assertThat(logs.getAll()).hasSize(logEnabled ? 1 : 0);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aTradeThatCompletesAfterTheSchedulerStoppedCountsOnce(boolean logEnabled) throws Exception {
        TaskContext async = mock(TaskContext.class);
        when(async.run(any(Runnable.class))).thenThrow(new RejectedExecutionException("Owner unloaded"));
        Scheduler scheduler = mock(Scheduler.class);
        when(scheduler.async()).thenReturn(async);
        UltiTradeTestHelper.setField(service, "scheduler", scheduler);
        tradeLog(logEnabled);

        completeTrade();

        assertCountedOnce();
        assertThat(logs.getAll()).hasSize(logEnabled ? 1 : 0);
    }
}
