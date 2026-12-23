package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.UltiTrade;
import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.trade.entity.PendingStakeReturn;
import com.ultikits.plugins.trade.i18n.CatalogueText;
import com.ultikits.plugins.trade.testsupport.MysqlTestDatabase;
import com.ultikits.plugins.trade.testsupport.SharedSqliteDatabase;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.interfaces.impl.data.json.SimpleJsonDataOperator;
import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

/**
 * Handing a saved return over writes on the server thread. The module first finds out in the background whether the
 * database takes writes, so that a lock that is already there does not hold the server (UltiKits/UltiTrade#145).
 */
@Timeout(40)
class TradeJoinWhileDatabaseLockedTest {

    @TempDir
    Path dir;

    private ServerMock server;
    private DataOperator<PendingStakeReturn> table;
    private TradeService service;
    private PlayerMock owner;

    /** Deletes of a row that does not exist: the background check. */
    private final AtomicInteger checks = new AtomicInteger();
    private final AtomicInteger claims = new AtomicInteger();
    private final List<String> callsAfterTheStop = Collections.synchronizedList(new ArrayList<>());
    private final List<String> traces = new ArrayList<>();
    private final List<String> notes = new ArrayList<>();
    private volatile boolean stopped;
    private volatile boolean refuseChecks;
    private volatile boolean refuseClaims;
    private volatile CountDownLatch held;

    @BeforeEach
    void setUp() throws Exception {
        UltiTradeTestHelper.tearDown();
        server = MockBukkit.mock();
        server.addSimpleWorld("world");
        table = SharedSqliteDatabase.in(dir).openAs(PendingStakeReturn.class);
        service = newService();
        owner = join("Owner");
    }

    @AfterEach
    void tearDown() throws Exception {
        if (held != null) {
            held.countDown();
        }
        UltiTradeTestHelper.tearDown();
    }

    private PlayerMock join(String name) {
        PlayerMock player = new PlayerMock(server, name, UUID.randomUUID()) {
            @Override
            public void saveData() {
                // MockBukkit does not implement it.
            }
        };
        server.addPlayer(player);
        return player;
    }

    @SuppressWarnings("unchecked")
    private TradeService newService() throws Exception {
        var delegate = delegatesTo(table);
        DataOperator<PendingStakeReturn> store = mock(DataOperator.class, invocation -> {
            String call = invocation.getMethod().getName();
            if (stopped) {
                callsAfterTheStop.add(call);
            }
            if (call.equals("delById") && table.getById(invocation.getArgument(0)) == null) {
                checks.incrementAndGet();
                if (held != null) {
                    held.await(30, TimeUnit.SECONDS);
                }
                if (refuseChecks) {
                    throw busy();
                }
            } else if (call.equals("transaction")) {
                claims.incrementAndGet();
                if (refuseClaims) {
                    throw busy();
                }
            }
            return delegate.answer(invocation);
        });
        PluginLogger logger = mock(PluginLogger.class, invocation -> {
            String text = null;
            boolean trace = false;
            for (Object argument : invocation.getArguments()) {
                text = argument instanceof String line ? line : text;
                trace |= argument instanceof Throwable;
            }
            if (text != null && text.startsWith("Database check")) {
                (trace ? traces : notes).add(text);
            }
            return null;
        });
        UltiTrade plugin = mock(UltiTrade.class);
        lenient().when(plugin.getLogger()).thenReturn(logger);
        CatalogueText.install(plugin, "en");
        TradeConfig config = UltiTradeTestHelper.createDefaultConfig();
        TradeService created = new TradeService();
        UltiTradeTestHelper.setField(created, "plugin", plugin);
        CatalogueText.install(created, "en");
        UltiTradeTestHelper.setField(created, "config", config);
        UltiTradeTestHelper.setField(created, "logService", mock(TradeLogService.class));
        UltiTradeTestHelper.setField(created, "pendingReturns", store);
        return created;
    }

    private static IllegalStateException busy() {
        return new IllegalStateException(new SQLException("[SQLITE_BUSY] The database file is locked"));
    }

    private void save(PlayerMock player, int amount) {
        PendingStakeReturn row = new PendingStakeReturn();
        row.setOwnerUuid(player.getUniqueId().toString());
        row.setItems(TradeService.serializeStacks(List.of(new ItemStack(Material.DIAMOND, amount))));
        row.setStackCount(1);
        table.insert(row);
    }

    private void tick() {
        service.refreshConfirmationCountdowns();
        server.getScheduler().performOneTick();
    }

    private void ticks(int count) throws InterruptedException {
        for (int tick = 0; tick < count; tick++) {
            tick();
            Thread.sleep(2);
        }
    }

    private void tickUntil(BooleanSupplier done) throws InterruptedException {
        for (long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(15); !done.getAsBoolean(); Thread.sleep(2)) {
            assertThat(System.nanoTime()).isLessThan(end);
            tick();
        }
    }

    private static int diamonds(PlayerMock player) {
        return Arrays.stream(player.getInventory().getContents()).filter(Objects::nonNull)
                .filter(item -> item.getType() == Material.DIAMOND).mapToInt(ItemStack::getAmount).sum();
    }

    private static List<String> messages(PlayerMock player) {
        List<String> messages = new ArrayList<>();
        for (String message; (message = player.nextMessage()) != null;) {
            messages.add(message);
        }
        return messages;
    }

    private void assertUnclaimed(int rows) {
        assertThat(diamonds(owner)).isZero();
        assertThat(table.getAll()).hasSize(rows).allSatisfy(row -> {
            assertThat(row.getDeliveryToken()).isNull();
            assertThat(row.getItems()).isNotEmpty();
        });
    }

    private static Duration timed(Runnable action) {
        long start = System.nanoTime();
        action.run();
        return Duration.ofNanos(System.nanoTime() - start);
    }

    private CompletableFuture<?> writes() throws Exception {
        return UltiTradeTestHelper.getField(service, "returnWrites");
    }

    @Test
    void aLockedDatabaseDoesNotHoldTheServerThread() throws Exception {
        save(owner, 3);
        save(owner, 4);
        Path file;
        try (var files = Files.newDirectoryStream(dir, "*.db")) {
            file = files.iterator().next();
        }
        try (Connection other = DriverManager.getConnection("jdbc:sqlite:" + file);
             Statement lock = other.createStatement()) {
            lock.execute("BEGIN IMMEDIATE");
            Duration longest = timed(() -> service.deliverPendingReturns(owner));
            for (int tick = 0; tick < 100; tick++) {
                Duration time = timed(this::tick);
                longest = time.compareTo(longest) > 0 ? time : longest;
                Thread.sleep(45); // long enough for one check to run into SQLite's own three-second limit
            }
            assertThat(longest).isLessThan(Duration.ofSeconds(1));
            assertUnclaimed(2);
            assertThat(messages(owner)).singleElement().asString().contains("without rejoining");
            assertThat(traces).hasSize(1);
            lock.execute("ROLLBACK");
        }
        tickUntil(() -> diamonds(owner) > 0);

        assertThat(diamonds(owner)).as("without another join").isEqualTo(7);
        assertThat(table.getAll()).isEmpty();
        assertThat(messages(owner)).singleElement().asString().contains("have been returned");
        assertThat(traces).hasSize(1);
        assertThat(notes.getLast()).contains("succeeded after");
    }

    @Test
    void aLongLockIsCheckedLessAndLessOftenForAllPlayersTogether() throws Exception {
        PlayerMock other = join("Other");
        save(owner, 3);
        save(other, 5);
        refuseChecks = true;
        service.deliverPendingReturns(owner);
        service.deliverPendingReturns(other);

        ticks(50 * 20);

        assertThat(checks).hasValueBetween(6, 7); // after 1, 3, 7, 15, 31 and 47 seconds, not per player
        assertThat(traces).hasSize(1);
        assertThat(notes).hasSizeBetween(5, 6);
        assertThat(messages(owner)).hasSize(1);
        assertThat(messages(other)).hasSize(1);

        refuseChecks = false;
        tickUntil(() -> table.getAll().isEmpty());
        assertThat(diamonds(owner)).isEqualTo(3);
        assertThat(diamonds(other)).isEqualTo(5);
    }

    @Test
    void joiningAgainDuringACheckQueuesNoSecondOne() throws Exception {
        save(owner, 7);
        held = new CountDownLatch(1);
        service.deliverPendingReturns(owner);
        tickUntil(() -> checks.get() == 1);
        for (int join = 0; join < 3; join++) {
            owner.disconnect();
            ticks(2);
            owner.reconnect();
            service.deliverPendingReturns(owner);
            ticks(2);
        }
        assertThat(checks).hasValue(1);
        assertUnclaimed(1);

        held.countDown();
        tickUntil(() -> diamonds(owner) > 0);
        ticks(30);
        assertThat(diamonds(owner)).isEqualTo(7);
        assertThat(table.getAll()).isEmpty();
        assertThat(service.returnReads()).isEmpty();
    }

    @Test
    void nobodyIsCheckedForAfterTheOwnerLeft() throws Exception {
        save(owner, 7);
        refuseChecks = true;
        service.deliverPendingReturns(owner);
        tickUntil(() -> !messages(owner).isEmpty());
        owner.disconnect();
        ticks(2);
        int before = checks.get();
        ticks(200);
        assertThat(checks).hasValue(before);
        assertThat(service.returnReads()).isEmpty();
        assertUnclaimed(1);

        refuseChecks = false;
        owner.reconnect();
        service.deliverPendingReturns(owner);
        tickUntil(() -> diamonds(owner) == 7);
        assertThat(table.getAll()).isEmpty();
    }

    @Test
    void aStopWaitsForTheRunningCheckAndLeavesTheReturn() throws Exception {
        save(owner, 7);
        held = new CountDownLatch(1);
        service.deliverPendingReturns(owner);
        tickUntil(() -> checks.get() == 1);
        Thread.ofVirtual().start(() -> {
            LockSupport.parkNanos(500_000_000L);
            held.countDown();
        });

        service.shutdown();
        stopped = true;

        assertThat(writes()).as("no check is left running").isDone();
        Thread.sleep(200);
        assertThat(callsAfterTheStop).isEmpty();
        assertUnclaimed(1);
        stopped = false;
        service = newService();
        service.deliverPendingReturns(owner);
        tickUntil(() -> diamonds(owner) == 7);
        assertThat(table.getAll()).isEmpty();
    }

    @Test
    void aCheckThatIsStillQueuedDoesNotRunAfterTheStop() throws Exception {
        save(owner, 7);
        CompletableFuture<Void> hanging = new CompletableFuture<>();
        UltiTradeTestHelper.setField(service, "returnWrites", hanging);
        UltiTradeTestHelper.setField(service, "stakeCleanupLimit", Duration.ofSeconds(1));
        service.deliverPendingReturns(owner);
        PendingReturnJoins.awaitReads(service);
        ticks(3);
        CompletableFuture<?> queued = writes();
        assertThat(queued).isNotSameAs(hanging).isNotDone();

        service.shutdown();
        stopped = true;
        hanging.complete(null);

        assertThat(queued).succeedsWithin(Duration.ofSeconds(5));
        assertThat(callsAfterTheStop).isEmpty();
        assertThat(checks).hasValue(0);
        assertUnclaimed(1);
    }

    /** A check says nothing about later, so one that has become old is made again. */
    @Test
    void anOwnerWhoWasDeadIsCheckedForAgain() throws Exception {
        save(owner, 7);
        PlayerMock other = join("Other");
        save(other, 1);
        owner.setHealth(0);
        service.deliverPendingReturns(owner);
        service.deliverPendingReturns(other);
        tickUntil(() -> diamonds(other) == 1);
        assertThat(checks).hasValue(1);
        ticks(30);
        assertUnclaimed(1);

        refuseChecks = true;
        owner.respawn();
        ticks(10);
        assertThat(checks).hasValue(2);
        assertUnclaimed(1);

        refuseChecks = false;
        tickUntil(() -> diamonds(owner) == 7);
    }

    /** The lock came between the check and the claim: the server waits for one claim, not for each. */
    @Test
    void aLockAfterTheCheckStopsAtTheFirstClaim() throws Exception {
        save(owner, 1);
        save(owner, 2);
        save(owner, 4);
        refuseClaims = true;
        service.deliverPendingReturns(owner);
        tickUntil(() -> claims.get() > 0);
        ticks(30);
        assertThat(claims).hasValue(1);
        assertUnclaimed(3);
        assertThat(messages(owner)).singleElement().asString().contains("Rejoin to receive them");

        refuseClaims = false;
        service.deliverPendingReturns(owner);
        tickUntil(() -> table.getAll().isEmpty());
        assertThat(diamonds(owner)).isEqualTo(7);
    }

    /** JSON storage has no lock to wait for: the check changes no file and lets the hand-over go on. */
    @Test
    void onJsonTheCheckPassesAndChangesNothing() throws Exception {
        Path folder = Files.createDirectory(dir.resolve("json"));
        SimpleJsonDataOperator<PendingStakeReturn> json =
                new SimpleJsonDataOperator<>(folder.toString(), PendingStakeReturn.class);
        table = json;
        save(owner, 7);
        json.flush();
        List<String> before = files(folder);

        json.delById(TradeService.WRITE_CHECK_ID);
        json.flush();
        assertThat(files(folder)).isEqualTo(before).hasSize(1);

        service = newService();
        service.deliverPendingReturns(owner);
        tickUntil(() -> diamonds(owner) == 7);
        assertThat(checks).hasValue(1);
        assertThat(json.getAll()).isEmpty();
    }

    private static List<String> files(Path folder) throws Exception {
        List<String> files = new ArrayList<>();
        try (var paths = Files.walk(folder)) {
            for (Path path : paths.filter(Files::isRegularFile).sorted().toList()) {
                files.add(path.getFileName() + " " + Files.readString(path));
            }
        }
        return files;
    }

    /**
     * On MySQL the check waits for a lock on the whole table and needs a server that answers. It does not see a lock on
     * the owner's own row.
     */
    @Test
    void onMysqlTheCheckSeesATableLockButNotARowLock() throws Exception {
        try (MysqlTestDatabase mysql = new MysqlTestDatabase()) {
            table = mysql.openAs(PendingStakeReturn.class);
            save(owner, 7);
            try (Connection other = mysql.connect(); Statement lock = other.createStatement()) {
                lock.execute("LOCK TABLES trade_pending_returns WRITE");
                var check = CompletableFuture.runAsync(() -> table.delById(TradeService.WRITE_CHECK_ID));
                Thread.sleep(1000);
                assertThat(check).as("table lock").isNotDone();
                lock.execute("UNLOCK TABLES");
                assertThat(check).succeedsWithin(Duration.ofSeconds(5));

                other.setAutoCommit(false);
                lock.execute("SELECT * FROM trade_pending_returns FOR UPDATE");
                assertThat(CompletableFuture.runAsync(() -> table.delById(TradeService.WRITE_CHECK_ID)))
                        .as("row lock").succeedsWithin(Duration.ofSeconds(5));
                other.rollback();
            }
            assertUnclaimed(1);
        }
    }
}
