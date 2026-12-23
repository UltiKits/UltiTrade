package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.UltiTrade;
import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.trade.entity.PendingStakeReturn;
import com.ultikits.plugins.trade.entity.TradeSession;
import com.ultikits.plugins.trade.i18n.CatalogueText;
import com.ultikits.plugins.trade.testsupport.SharedSqliteDatabase;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;
import com.ultikits.ultitools.text.Text;
import org.bukkit.Material;
import org.bukkit.entity.Item;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * The return of an owner who is offline is written off the server thread (UltiKits/UltiTrade#143). The items belong to
 * the module until the write has a known result, whatever happens meanwhile.
 */
@Timeout(40)
class TradeOfflineReturnWriteTest {

    @TempDir
    Path dir;

    private ServerMock server;
    private WorldMock world;
    private DataOperator<PendingStakeReturn> table;
    private DataOperator<PendingStakeReturn> journalTable;
    private StakeJournal journal;
    private TradeService service;
    private PluginLogger logger;
    private PlayerMock owner;
    private PlayerMock partner;
    private TradeSession trade;

    /** The named call waits for the latch; {@code "commit"} is just before the commit, {@code "read-back"} after it. */
    private volatile String held = "";
    /** How many more write transactions are refused. */
    private final AtomicInteger refusals = new AtomicInteger();
    private final CountDownLatch started = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);

    @BeforeEach
    void setUp() throws Exception {
        UltiTradeTestHelper.tearDown();
        server = MockBukkit.mock();
        world = server.addSimpleWorld("world");
        SharedSqliteDatabase database = SharedSqliteDatabase.in(dir);
        table = database.openAs(PendingStakeReturn.class);
        journalTable = database.openAs(PendingStakeReturn.class);
        service = newService();
        partner = server.addPlayer("Partner");
        owner = new PlayerMock(server, "Owner", UUID.randomUUID()) {
            @Override
            public void saveData() {
                // MockBukkit does not implement it.
            }
        };
        server.addPlayer(owner);
        trade = new TradeSession(partner, owner);
        stake(owner, new ItemStack(Material.DIAMOND, 7));
        stake(partner, new ItemStack(Material.EMERALD, 3));
        UltiTradeTestHelper.<Map<UUID, TradeSession>>getField(service, "activeSessions").put(trade.getSessionId(), trade);
        owner.disconnect();
    }

    /** The offer is in the window, and its row was saved while the trade was open. */
    private void stake(PlayerMock player, ItemStack item) {
        TradeOfflineReturnRestartTest.offer(trade, player, item);
        journal.save(trade.getSessionId() + "_" + player.getUniqueId(), player.getUniqueId(),
                TradeService.serializeStacks(List.of(item)), 1).join();
    }

    @AfterEach
    void tearDown() throws Exception {
        release.countDown();
        UltiTradeTestHelper.tearDown();
    }

    @SuppressWarnings("unchecked")
    private TradeService newService() throws Exception {
        var delegate = delegatesTo(table);
        DataOperator<PendingStakeReturn> store = mock(DataOperator.class, invocation -> {
            String call = invocation.getMethod().getName();
            hold(call);
            if (!call.equals("transaction")) {
                return delegate.answer(invocation);
            }
            if (refusals.getAndUpdate(left -> Math.max(0, left - 1)) > 0) {
                throw new IllegalStateException(new SQLException("[SQLITE_BUSY] The database file is locked"));
            }
            Callable<?> body = invocation.getArgument(0);
            Object committed = table.transaction(() -> {
                Object result = body.call();
                hold("commit");
                return result;
            });
            hold("read-back");
            return committed;
        });
        logger = mock(PluginLogger.class);
        UltiTrade plugin = mock(UltiTrade.class);
        lenient().when(plugin.getLogger()).thenReturn(logger);
        CatalogueText.install(plugin, "en");
        TradeConfig config = UltiTradeTestHelper.createDefaultConfig();
        lenient().when(config.isEnableSounds()).thenReturn(false);
        lenient().when(config.isEnableParticles()).thenReturn(false);
        TradeService created = new TradeService();
        UltiTradeTestHelper.setField(created, "plugin", plugin);
        CatalogueText.install(created, "en");
        UltiTradeTestHelper.setField(created, "config", config);
        UltiTradeTestHelper.setField(created, "logService", mock(TradeLogService.class));
        UltiTradeTestHelper.setField(created, "pendingReturns", store);
        UltiTradeTestHelper.setField(created, "localPendingStore", true);
        journal = new StakeJournal(journalTable, dir.resolve("server-id"), Set.of());
        journal.pending().join();
        UltiTradeTestHelper.setField(created, "journal", journal);
        return created;
    }

    private void hold(String call) throws InterruptedException {
        if (call.equals(held)) {
            started.countDown();
            release.await(30, TimeUnit.SECONDS);
        }
    }

    private void letGo() {
        held = "";
        release.countDown();
    }

    private void letGoAfterHalfASecond() {
        Thread.ofVirtual().start(() -> {
            LockSupport.parkNanos(500_000_000L);
            letGo();
        });
    }

    private void tick() {
        service.refreshConfirmationCountdowns();
        if (server.getScheduler().getCurrentTick() % 20 == 0) {
            service.cleanupExpiredTradeWindows();
        }
        server.getScheduler().performOneTick();
    }

    private void tickUntil(BooleanSupplier done) throws InterruptedException {
        for (long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(15); !done.getAsBoolean(); Thread.sleep(2)) {
            assertThat(System.nanoTime()).isLessThan(end);
            tick();
        }
    }

    private static int count(PlayerMock player, Material material) {
        return Arrays.stream(player.getInventory().getContents()).filter(Objects::nonNull)
                .filter(item -> item.getType() == material).mapToInt(ItemStack::getAmount).sum();
    }

    private void assertHeldByTheModule() throws Exception {
        assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.CANCELLING);
        assertThat(TradeUnverifiedUnloadTest.heldItems(service, trade, owner.getUniqueId()))
                .containsExactly(new ItemStack(Material.DIAMOND, 7));
        assertThat(count(owner, Material.DIAMOND)).isZero();
        assertThat(world.getEntitiesByClass(Item.class)).isEmpty();
    }

    private List<PendingStakeReturn> ownerRows() {
        return table.getAll().stream()
                .filter(row -> row.getOwnerUuid().equals(owner.getUniqueId().toString())).toList();
    }

    private void assertStoredOnce() {
        assertThat(ownerRows()).singleElement().satisfies(row -> {
            assertThat(row.getDeliveryToken()).isNull();
            assertThat(TradeService.deserializeStacks(row.getItems())).containsExactly(new ItemStack(Material.DIAMOND, 7));
        });
        assertThat(world.getEntitiesByClass(Item.class)).isEmpty();
    }

    private Duration timed(Runnable action) {
        long start = System.nanoTime();
        action.run();
        return Duration.ofNanos(System.nanoTime() - start);
    }

    private void cancel() {
        service.cancelTrade(trade, Text.plain("test"));
    }

    private void cancelAndWaitForTheWrite() throws InterruptedException {
        assertThat(timed(this::cancel)).isLessThan(Duration.ofSeconds(1));
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
    }

    private Connection connectAgain() throws Exception {
        try (var files = Files.newDirectoryStream(dir, "*.db")) {
            return DriverManager.getConnection("jdbc:sqlite:" + files.iterator().next());
        }
    }

    @Test
    void aLockedDatabaseDoesNotHoldTheServerThread() throws Exception {
        try (Connection other = connectAgain(); var lock = other.createStatement()) {
            lock.execute("BEGIN IMMEDIATE");

            assertThat(timed(this::cancel)).isLessThan(Duration.ofSeconds(1));
            assertThat(count(partner, Material.EMERALD)).as("the partner is online and does not wait").isEqualTo(3);
            Duration longest = Duration.ZERO;
            for (int tick = 0; tick < 100; tick++) {
                Duration tickTime = timed(this::tick);
                longest = tickTime.compareTo(longest) > 0 ? tickTime : longest;
                Thread.sleep(45); // long enough for one attempt to run into SQLite's own three-second limit
            }
            assertThat(longest).isLessThan(Duration.ofSeconds(1));
            assertHeldByTheModule();
            assertThat(table.getAll()).allMatch(StakeJournal::active);
            lock.execute("ROLLBACK");
        }
        tickUntil(() -> trade.getState() == TradeSession.TradeState.CANCELLED);
        assertStoredOnce();
    }

    @Test
    void anOwnerWhoJoinsDuringTheWriteReceivesTheItemsOnce() throws Exception {
        held = "transaction";
        cancelAndWaitForTheWrite();
        owner.reconnect();
        service.deliverPendingReturns(owner);
        tick();
        assertHeldByTheModule();

        letGo();
        tickUntil(() -> count(owner, Material.DIAMOND) > 0);
        service.deliverPendingReturns(owner);
        for (int tick = 0; tick < 30; tick++) {
            tick();
            PendingReturnJoins.awaitReads(service);
        }
        assertThat(count(owner, Material.DIAMOND)).isEqualTo(7);
        assertThat(ownerRows()).isEmpty();
        assertThat(world.getEntitiesByClass(Item.class)).isEmpty();
    }

    /** The next try only reads, and a lock does not stop a read, so the owner need not wait for the lock to end. */
    @Test
    void anOwnerWhoJoinsWhileTheDatabaseIsLockedReceivesTheItemsOnce() throws Exception {
        try (Connection other = connectAgain(); var lock = other.createStatement()) {
            lock.execute("BEGIN IMMEDIATE");
            cancel();
            tickUntil(() -> !isWriting());
            assertHeldByTheModule();
            owner.reconnect();
            assertThat(timed(() -> service.deliverPendingReturns(owner))).isLessThan(Duration.ofSeconds(1));

            tickUntil(() -> count(owner, Material.DIAMOND) > 0);
            assertThat(ownerRows()).as("the lock still holds").singleElement().matches(StakeJournal::active);
            lock.execute("ROLLBACK");
        }
        tickUntil(() -> ownerRows().isEmpty());
        PendingReturnJoins.join(service, owner);
        assertThat(count(owner, Material.DIAMOND)).isEqualTo(7);
        assertThat(world.getEntitiesByClass(Item.class)).isEmpty();
    }

    /**
     * The row is committed, but the write has not read it back yet. If a join claimed it now, the read-back would find
     * nothing, take the write for refused and give the items a second time.
     */
    @Test
    void aWrittenRowIsNotClaimedBeforeTheResultIsKnown() throws Exception {
        held = "read-back";
        cancelAndWaitForTheWrite();
        assertStoredOnce();
        owner.reconnect();
        PendingReturnJoins.join(service, owner);
        assertStoredOnce();
        assertHeldByTheModule();

        letGo();
        tickUntil(() -> count(owner, Material.DIAMOND) > 0 && ownerRows().isEmpty());
        assertThat(count(owner, Material.DIAMOND)).isEqualTo(7);
        assertThat(world.getEntitiesByClass(Item.class)).isEmpty();
    }

    /**
     * A retry that finds the owner online does not write, because the items can be handed over at once. If the owner
     * has left again when that answer arrives, nothing was refused, so the items must not be dropped.
     */
    @Test
    void anOwnerWhoLeavesAgainDuringTheRetryHasTheItemsStored() throws Exception {
        refusals.set(Integer.MAX_VALUE);
        cancel();
        tickUntil(() -> !isWriting());
        assertHeldByTheModule();
        refusals.set(0);
        owner.reconnect();
        held = "getById";
        tickUntil(() -> started.getCount() == 0);
        owner.disconnect();
        letGo();

        tickUntil(() -> trade.getState() == TradeSession.TradeState.CANCELLED);
        assertStoredOnce();
        assertThat(count(owner, Material.DIAMOND)).isZero();
    }

    /** The second case has the write that ran end without a result, so that the stop tries once more itself. */
    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void aStopWaitsForTheWriteThatIsRunning(int refused) throws Exception {
        held = "transaction";
        refusals.set(refused);
        cancelAndWaitForTheWrite();
        letGoAfterHalfASecond();

        service.shutdown();

        assertStoredOnce();
        verify(logger, never()).error(nullable(Throwable.class), anyString());
        assertReceivedOnceAfterTheRestart(() -> { });
    }

    /**
     * The module starts again in the same process while the old write still hangs, and hands the offer over from the
     * row saved during the trade. The old write must not add a second one when the database lets it go on.
     */
    @Test
    void aWriteThatTheStopGaveUpCannotCommitLater() throws Exception {
        held = "transaction";
        stopWithoutAResult();
        CompletableFuture<?> old = UltiTradeTestHelper.getField(service, "returnWrites");

        held = ""; // for the new service; the old write stays blocked
        assertReceivedOnceAfterTheRestart(() -> {
            assertThat(old).isNotDone();
            letGo();
            assertThat(old).succeedsWithin(Duration.ofSeconds(5)); // no thread is left behind
        });
    }

    /** The stop came during the commit itself: the return replaces the row saved during the trade, never both. */
    @Test
    void aCommitThatOutlastsTheStopLeavesOneRow() throws Exception {
        held = "commit";
        stopWithoutAResult();
        CompletableFuture<?> old = UltiTradeTestHelper.getField(service, "returnWrites");
        letGo();
        assertThat(old).succeedsWithin(Duration.ofSeconds(5));

        assertStoredOnce();
        assertReceivedOnceAfterTheRestart(() -> { });
    }

    /** A refused start has written nothing: the module keeps the items, and the next try or the stop stores them. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aWriteThatCannotBeStartedIsTriedAgain(boolean stop) throws Exception {
        Executor working = UltiTradeTestHelper.getField(service, "returnWriter");
        UltiTradeTestHelper.setField(service, "returnWriter", (Executor) task -> {
            throw new RejectedExecutionException("shut down");
        });
        cancel();
        for (int tick = 0; tick < 50; tick++) {
            tick();
        }
        assertHeldByTheModule();
        assertThat(ownerRows()).singleElement().matches(StakeJournal::active);

        if (stop) {
            service.shutdown();
        } else {
            UltiTradeTestHelper.setField(service, "returnWriter", working);
            tickUntil(() -> trade.getState() == TradeSession.TradeState.CANCELLED);
        }
        assertStoredOnce();
    }

    private void stopWithoutAResult() throws Exception {
        cancelAndWaitForTheWrite();
        UltiTradeTestHelper.setField(service, "stakeCleanupLimit", Duration.ofSeconds(1));
        assertThat(timed(service::shutdown)).isBetween(Duration.ofMillis(900), Duration.ofSeconds(8));
        verify(logger).error(nullable(Throwable.class), contains("return outcome unknown"));
        assertThat(count(partner, Material.DIAMOND)).isZero();
    }

    private void assertReceivedOnceAfterTheRestart(Runnable afterTheFirstJoin) throws Exception {
        service = newService();
        owner.reconnect();
        PendingReturnJoins.join(service, owner);
        assertThat(count(owner, Material.DIAMOND)).isEqualTo(7);
        afterTheFirstJoin.run();
        PendingReturnJoins.join(service, owner);
        assertThat(count(owner, Material.DIAMOND)).isEqualTo(7);
        assertThat(ownerRows()).isEmpty();
        assertThat(world.getEntitiesByClass(Item.class)).isEmpty();
    }

    private boolean isWriting() {
        try {
            Map<String, ?> transfers = UltiTradeTestHelper.getField(service, "stakeTransfers");
            for (Object transfer : List.copyOf(transfers.values())) {
                if (UltiTradeTestHelper.getField(transfer, "write") != null) {
                    return true;
                }
            }
            return false;
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
    }
}
