package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.entity.PlayerTradeSettings;
import com.ultikits.plugins.trade.i18n.CatalogueText;
import com.ultikits.plugins.trade.testsupport.SharedSqliteDatabase;
import com.ultikits.plugins.trade.util.SettingsWaitBudget;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.scheduling.TaskContext;
import com.ultikits.ultitools.scheduling.TaskHandle;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** A join loads the trade settings without holding the server while the database is silent (UltiKits/UltiTrade#147). */
@Timeout(40)
class TradeSettingsLoadAtJoinTest {

    @TempDir
    Path dir;

    private final Thread serverThread = Thread.currentThread();
    private final List<Thread> tasks = new ArrayList<>();
    private final CountDownLatch reading = new CountDownLatch(1);
    private final AtomicInteger readsOnTheServerThread = new AtomicInteger();
    /** While set, a read waits for it; one on the server thread waits for three seconds. */
    private volatile CountDownLatch silent;
    private volatile RuntimeException refused;

    private DataOperator<PlayerTradeSettings> table;
    private TradeLogService service;
    private UUID playerUuid;
    private Player player;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        UltiTradeTestHelper.setUp();
        when(Bukkit.isPrimaryThread()).thenAnswer(call -> Thread.currentThread() == serverThread);
        table = SharedSqliteDatabase.in(dir).openAs(PlayerTradeSettings.class);
        playerUuid = UUID.randomUUID();
        player = UltiTradeTestHelper.createMockPlayer("Visitor", playerUuid);
        PlayerTradeSettings row = new PlayerTradeSettings(playerUuid, "Visitor");
        row.setId(playerUuid.toString());
        row.setTradeEnabled(false);
        table.insert(row);

        var delegate = delegatesTo(table);
        DataOperator<PlayerTradeSettings> store = mock(DataOperator.class, invocation -> {
            if (invocation.getMethod().getName().equals("query")) {
                RuntimeException failure = refused;
                if (Thread.currentThread() == serverThread) {
                    readsOnTheServerThread.incrementAndGet();
                }
                reading.countDown();
                if (silent != null) {
                    silent.await(Thread.currentThread() == serverThread ? 3 : 30, TimeUnit.SECONDS);
                }
                if (failure != null) {
                    throw failure;
                }
            }
            return delegate.answer(invocation);
        });
        TaskContext async = mock(TaskContext.class);
        when(async.run(any(Runnable.class))).thenAnswer(call -> {
            tasks.add(Thread.ofVirtual().start(call.<Runnable>getArgument(0)));
            return mock(TaskHandle.class);
        });
        Scheduler scheduler = mock(Scheduler.class);
        when(scheduler.async()).thenReturn(async);
        service = new TradeLogService();
        UltiTradeTestHelper.setField(service, "plugin", UltiTradeTestHelper.getMockPlugin());
        UltiTradeTestHelper.setField(service, "config", UltiTradeTestHelper.createDefaultConfig());
        UltiTradeTestHelper.setField(service, "settingsOperator", store);
        UltiTradeTestHelper.setField(service, "scheduler", scheduler);
        CatalogueText.install(service, "en");
    }

    @AfterEach
    void tearDown() throws Exception {
        answer();
        UltiTradeTestHelper.tearDown();
    }

    private void answer() throws InterruptedException {
        if (silent != null) {
            silent.countDown();
        }
        for (Thread task : tasks) {
            assertThat(task.join(Duration.ofSeconds(10))).isTrue();
        }
    }

    private void joinWhileSilent() throws InterruptedException {
        silent = new CountDownLatch(1);
        long start = System.nanoTime();
        service.playerJoined(player);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).as("the join").isLessThan(Duration.ofSeconds(1));
        assertThat(reading.await(10, TimeUnit.SECONDS)).isTrue();
    }

    private Map<UUID, PlayerTradeSettings> cache() throws Exception {
        return UltiTradeTestHelper.getField(service, "settingsCache");
    }

    @Test
    void aSilentDatabaseDoesNotHoldTheJoinAndTheSettingsAreLoadedOnceItAnswers() throws Exception {
        joinWhileSilent();
        assertThat(cache()).isEmpty();

        answer();
        assertThat(cache().get(playerUuid).isTradeEnabled()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aUseThatWaitedForTheLoadTakesItsResult(boolean orCreate) throws Exception {
        joinWhileSilent();
        Field deadline = SettingsWaitBudget.class.getDeclaredField("DEADLINE");
        deadline.setAccessible(true);
        @SuppressWarnings("unchecked")
        var budget = (ThreadLocal<Long>) deadline.get(null);
        budget.set(System.nanoTime() + TimeUnit.SECONDS.toNanos(20)); // instead of 50 ms, for a slow test host
        try {
            Thread answering = Thread.ofVirtual().start(() -> {
                while (serverThread.getState() != Thread.State.TIMED_WAITING) {
                    Thread.onSpinWait();
                }
                silent.countDown();
            });
            assertThat(orCreate ? service.getOrCreateSettings(playerUuid, "Visitor") : service.getSettings(playerUuid))
                    .isSameAs(cache().get(playerUuid)).isNotNull();
            assertThat(answering.join(Duration.ofSeconds(10))).isTrue();
        } finally {
            budget.remove();
        }
        assertThat(readsOnTheServerThread).hasValue(0);
    }

    @Test
    void aNewNameIsStoredInTheBackground() throws Exception {
        player = UltiTradeTestHelper.createMockPlayer("Revisitor", playerUuid);
        joinWhileSilent();
        answer();

        assertThat(table.getAll()).singleElement().satisfies(row -> {
            assertThat(row.getPlayerName()).isEqualTo("Revisitor");
            assertThat(row.isTradeEnabled()).isFalse();
        });
        assertThat(cache().get(playerUuid).getPlayerName()).isEqualTo("Revisitor");
    }

    @Test
    void aPlayerWhoLeftDuringTheLoadIsNotCached() throws Exception {
        joinWhileSilent();
        service.playerQuit(playerUuid);
        answer();
        assertThat(cache()).isEmpty();
    }

    @Test
    void joiningAgainDuringTheLoadCachesTheSettings() throws Exception {
        joinWhileSilent();
        service.playerQuit(playerUuid);
        service.playerJoined(player);
        answer();
        assertThat(cache()).containsOnlyKeys(playerUuid);
        assertThat(UltiTradeTestHelper.<Map<?, ?>>getField(service, "writeLocks")).isEmpty();
    }

    /** What the first load read may be older than what another server stored while the player was away. */
    @Test
    void aLoadOfAnEarlierJoinIsNotUsedForTheNextOne() throws Exception {
        joinWhileSilent();
        service.playerQuit(playerUuid);
        refused = new IllegalStateException("Communications link failure");
        service.playerJoined(player);
        answer();
        assertThat(cache()).isEmpty();
    }

    @Test
    void aStopDuringTheLoadLeavesTheCacheEmpty() throws Exception {
        joinWhileSilent();
        service.shutdown();
        answer();
        assertThat(cache()).isEmpty();
    }

    @Test
    void aFailedLoadIsReportedAndTheNextUseReadsTheSettings() throws Exception {
        refused = new IllegalStateException("Communications link failure");
        service.playerJoined(player);
        answer();
        verify(UltiTradeTestHelper.getMockLogger()).warn(any(Throwable.class),
                argThat((String line) -> line.contains("Could not load the trade settings of Visitor")));
        assertThat(cache()).isEmpty();

        refused = null;
        assertThat(service.isTradeEnabled(playerUuid)).isFalse();
    }

    @Test
    void aJoinDuringTheUnloadIsIgnored() throws Exception {
        Scheduler stopped = mock(Scheduler.class);
        TaskContext async = mock(TaskContext.class);
        when(stopped.async()).thenReturn(async);
        when(async.run(any(Runnable.class))).thenThrow(new RejectedExecutionException());
        UltiTradeTestHelper.setField(service, "scheduler", stopped);

        assertThatCode(() -> service.playerJoined(player)).doesNotThrowAnyException();
        assertThat(cache()).isEmpty();
    }
}
