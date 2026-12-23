package com.ultikits.plugins.trade.service;

import com.ultikits.ultitools.text.Text;

import com.ultikits.plugins.trade.UltiTrade;
import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.trade.entity.PendingStakeReturn;
import com.ultikits.plugins.trade.entity.TradeLogData;
import com.ultikits.plugins.trade.entity.TradeSession;
import com.ultikits.plugins.trade.i18n.CatalogueText;
import com.ultikits.plugins.trade.testsupport.SharedSqliteDatabase;
import com.ultikits.ultitools.entities.WhereCondition;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.interfaces.impl.data.json.SimpleJsonDataOperator;
import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * The database records each pending-return hand-over's state, and the operator resolves what a crash
 * left behind with a command (maintainer decision of 2026-10-04, "UltiTrade pending-return crash
 * reconciliation": 数据库记状态，用命令交给服主; UltiKits/UltiTrade#55).
 *
 * <h2>The decision this implements</h2>
 * Before handing over, the row is marked CLAIMED with a conditional write; after the player's data save
 * returns, the row is removed. A row left CLAIMED by a crash anywhere in between is never handed over
 * again by a join; start-up and reload warn with the count, and an operator command lists such rows and
 * resolves each one: redeliver or void. A partial hand-over leaves the part that did not fit as an
 * unclaimed row.
 *
 * <h2>What makes a vacuous pass impossible here</h2>
 * The table is the framework's real SQLite operator with a real transaction manager; a "restart" is a
 * new service and a player object rebuilt from the contents the last {@code saveData} wrote; every
 * assertion reads the table, that saved file, or a live inventory.
 */
@DisplayName("A hand-over's state is in the database; a crash leaves a held row the operator resolves (UltiTrade#55)")
class TradePendingReturnClaimStateTest {

    @TempDir
    Path dir;

    private ServerMock server;
    private World world;
    private SharedSqliteDatabase database;
    private DataOperator<PendingStakeReturn> table;
    private UUID awayId;
    private final List<PluginLogger> loggers = new ArrayList<>();

    /** The player's data file as the last saveData wrote it. */
    private ItemStack[] savedFile;

    @BeforeEach
    void setUp() throws Exception {
        UltiTradeTestHelper.tearDown();
        server = MockBukkit.mock();
        world = server.addSimpleWorld("world");
        database = SharedSqliteDatabase.in(dir);
        table = database.openAs(PendingStakeReturn.class);
        awayId = UUID.randomUUID();
        savedFile = new ItemStack[0];
    }

    @AfterEach
    void tearDown() throws Exception {
        UltiTradeTestHelper.tearDown();
    }

    @Test
    void shutdownReportsQueuedStakeIdsWhenDeletionStalls() throws Exception {
        var release = new CountDownLatch(1);
        var stalled = around(table, "delById", () -> {
            try {
                // A safety release keeps a regression to an unbounded wait from hanging the suite.
                release.await(40, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
        }, NOTHING);
        var journal = new StakeJournal(stalled, dir.resolve("server"), Set.of());
        var service = serverWith(stalled);
        UltiTradeTestHelper.setField(service, "journal", journal);
        String key = UUID.randomUUID() + "_" + awayId;
        journal.save(key, awayId, "offer", 1).join();
        journal.retireAll(Set.of(key), "claimed|test");
        try {
            long start = System.nanoTime();
            service.shutdown();
            assertThat(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start)).isBetween(30L, 38L);
            assertThat(journal.pending()).isNotDone();
            verify(loggers.getFirst()).error(org.mockito.ArgumentMatchers.any(TimeoutException.class),
                    argThat((String line) -> line.contains(StakeJournal.stakeId(key))
                            && line.contains("/trade pending list")));
        } finally {
            release.countDown();
            journal.pending().get(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void aFailedRetirementRemainsRetryableAfterTheStoreRecovers() throws Exception {
        var identity = dir.resolve("server");
        var failing = around(table, "delById", () -> {
            throw new IllegalStateException("connection failed");
        }, NOTHING);
        var journal = new StakeJournal(failing, identity, Set.of());
        String key = UUID.randomUUID() + ":" + awayId;
        journal.save(key, awayId, "offer", 1).join();
        journal.retireAll(Set.of(key), "claimed|test").handle((ignored, failure) -> null).join();
        new StakeJournal(table, identity, Set.of()).pending().join();
        assertThat(rows()).singleElement().satisfies(row -> {
            assertThat(TradeService.isClaimMarker(row.getDeliveryToken())).isTrue();
            assertThat(row.getAfterDelivery()).isEqualTo("offer");
        });
        journal.retireAll(Set.of(key), "claimed|test").join();
        new StakeJournal(table, identity, Set.of()).pending().join();
        assertThat(rows()).isEmpty();
    }

    @Test
    void aStakeWriteIsRetriedWhenAnotherWriterCommitsBetweenItsReadAndItsWrite() throws Exception {
        var otherWriter = database.openAs(TradeLogData.class);
        var log = new TradeLogData();
        log.setTradeId("other writer");
        // SQLite refuses the journal's write once: its transaction read a snapshot this insert replaced.
        var contended = around(table, "getById", NOTHING, () -> otherWriter.insert(log));
        var journal = new StakeJournal(contended, dir.resolve("server"), Set.of());
        String key = UUID.randomUUID() + "_" + awayId;

        journal.save(key, awayId, "offer", 1).join();

        assertThat(otherWriter.getAll()).as("control: the other writer committed").hasSize(1);
        assertThat(rows()).singleElement().satisfies(row -> {
            assertThat(row.getId()).isEqualTo(StakeJournal.stakeId(key));
            assertThat(row.getItems()).isEqualTo("offer");
        });
    }

    @Test
    void recoveryRetriesOneFailedRowAndStillReleasesTheOther() throws Exception {
        var identity = dir.resolve("origin");
        var journal = new StakeJournal(table, identity, Set.of());
        journal.save(UUID.randomUUID() + ":" + awayId, awayId, "first", 1).join();
        journal.save(UUID.randomUUID() + ":" + awayId, awayId, "second", 1).join();
        var flaky = around(table, "updateIf", () -> {
            throw new IllegalStateException("transient outage");
        }, NOTHING);
        var recovery = new StakeJournal(flaky, identity, Set.of());
        var service = serverWith(flaky);
        UltiTradeTestHelper.setField(service, "journal", recovery);
        UltiTradeTestHelper.setField(service, "recovery", recovery.pending());
        recovery.pending().handle((ignored, failure) -> null).join();
        assertThat(rows()).filteredOn(StakeJournal::recovered).hasSize(1);
        for (int tick = 0; tick <= 100; tick++) {
            service.refreshConfirmationCountdowns();
            server.getScheduler().performOneTick();
        }
        recovery.pending().get(5, java.util.concurrent.TimeUnit.SECONDS);
        service.refreshConfirmationCountdowns();
        assertThat(rows()).hasSize(2).allMatch(StakeJournal::recovered);
    }

    @Test
    void windowsSafeJsonFilesRecoverNamedOfferAndOfflineReturnOnce() throws Exception {
        var directory = Files.createDirectory(dir.resolve("returns"));
        var identity = dir.resolve("server-id");
        var store = new SimpleJsonDataOperator<>(directory.toString(), PendingStakeReturn.class);
        table = store;
        var journal = new StakeJournal(store, identity, Set.of());
        var key = UUID.randomUUID() + "_" + awayId;
        var named = new ItemStack(Material.GOLD_INGOT, 3);
        named.editMeta(meta -> meta.displayName(net.kyori.adventure.text.Component.text("Saved offer")));
        journal.save(key, awayId, TradeService.serializeStacks(List.of(named)), 1).join();
        stakeIsPending(serverWith(store));
        store.flush();

        var ids = rows().stream().map(PendingStakeReturn::getId).toList();
        assertThat(ids).hasSize(2).contains(StakeJournal.stakeId(key)).doesNotHaveDuplicates();
        // UUID pairs with an optional stake prefix also exclude reserved Windows device names.
        assertThat(ids).allMatch(id -> id.matches("(stake_)?[0-9a-f-]{36}_[0-9a-f-]{36}"));
        try (var files = Files.list(directory)) {
            assertThat(files.map(path -> path.getFileName().toString()).toList())
                    .containsExactlyInAnyOrderElementsOf(ids.stream().map(id -> id + ".json").toList());
        }

        for (int restart = 0; restart < 2; restart++) {
            var reopened = new SimpleJsonDataOperator<>(directory.toString(), PendingStakeReturn.class);
            new StakeJournal(reopened, identity, Set.of()).pending().join();
            var service = serverWith(reopened);
            PendingReturnJoins.join(service, joining());
            assertThat(savedFile).filteredOn(java.util.Objects::nonNull).containsExactlyInAnyOrder(
                    named, new ItemStack(Material.DIAMOND, 10), new ItemStack(Material.EMERALD, 1));
            assertThat(reopened.getAll()).isEmpty();
            reopened.flush();
        }
    }

    @Test
    void newKeysArePortableAndExistingKeysStillRecover() throws Exception {
        var identity = dir.resolve("origin");
        var journal = new StakeJournal(table, identity, Set.of());
        String key = UUID.randomUUID() + ":" + awayId;
        journal.save(key, awayId, "saved", 1).join();
        var row = rows().getFirst();
        assertThat(row.getId()).matches("[a-zA-Z0-9_-]+");
        table.delById(row.getId());
        // A loaded row keeps its stored key, so the row an earlier build wrote needs its own instance.
        var legacy = new PendingStakeReturn();
        legacy.setId("stake:" + key);
        legacy.setOwnerUuid(row.getOwnerUuid());
        legacy.setItems(row.getItems());
        legacy.setStackCount(row.getStackCount());
        legacy.setCreatedAt(row.getCreatedAt());
        legacy.setDeliveryToken(row.getDeliveryToken());
        table.insert(legacy);
        new StakeJournal(table, identity, Set.of()).pending().join();
        assertThat(rows()).singleElement().matches(StakeJournal::recovered);
        stakeIsPending(server());
        assertThat(rows()).filteredOn(entry -> !entry.getId().startsWith("stake:"))
                .singleElement().satisfies(entry -> assertThat(entry.getId()).matches("[a-zA-Z0-9_-]+"));
    }

    @Test
    void confirmedRecoveryAwaitingDeletionIsNotListed() throws Exception {
        var journal = new StakeJournal(table, dir.resolve("server"), Set.of());
        journal.save(UUID.randomUUID() + ":" + awayId, awayId,
                TradeService.serializeStacks(List.of(new ItemStack(Material.DIAMOND))), 1).join();
        new StakeJournal(table, dir.resolve("server"), Set.of()).pending().join();
        var service = serverWith(around(table, "delById", () -> {
            throw new IllegalStateException("delete unavailable");
        }, NOTHING));
        PendingReturnJoins.join(service, joining());
        assertThat(rows()).singleElement().satisfies(row -> assertThat(row.getStackCount()).isZero());
        List<PendingStakeReturn> automatic = new ArrayList<>();
        service.heldClaims(automatic::add);
        assertThat(automatic).isEmpty();
    }

    @Test
    void recoveredRemainderStaysOnTheAutomaticList() throws Exception {
        var journal = new StakeJournal(table, dir.resolve("server"), Set.of());
        journal.save(UUID.randomUUID() + ":" + awayId, awayId, TradeService.serializeStacks(
                List.of(new ItemStack(Material.DIAMOND, 8))), 1).join();
        new StakeJournal(table, dir.resolve("server"), Set.of()).pending().join();
        var player = joining();
        fillAllBut(player, 0);
        player.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 61));
        var service = server();
        PendingReturnJoins.join(service, player);
        List<PendingStakeReturn> automatic = new ArrayList<>();
        service.heldClaims(automatic::add);
        assertThat(automatic).singleElement().satisfies(row -> assertThat(TradeService.deserializeStacks(
                row.getItems())).containsExactly(new ItemStack(Material.DIAMOND, 5)));
    }

    @Test
    void onlyTheOriginRecoversTheLatestOrphanedOfferOnce() throws Exception {
        var identity = dir.resolve("origin");
        var session = UUID.randomUUID();
        var id = session + ":" + awayId;
        var journal = new StakeJournal(table, identity, Set.of());
        journal.save(id, awayId, TradeService.serializeStacks(List.of(new ItemStack(Material.DIAMOND, 8))), 1);
        journal.save(id, awayId, TradeService.serializeStacks(List.of(new ItemStack(Material.DIAMOND, 3))), 1).join();

        new StakeJournal(table, dir.resolve("other"), Set.of()).pending().join();
        new StakeJournal(table, identity, Set.of(session)).pending().join();
        PendingReturnJoins.join(server(), joining());
        assertThat(savedFile).isEmpty();
        assertThat(rows()).singleElement().matches(StakeJournal::active);

        var reopened = database.openAs(PendingStakeReturn.class);
        new StakeJournal(reopened, identity, Set.of()).pending().join();
        assertThat(rows()).singleElement().matches(StakeJournal::recovered);
        var restarted = serverWith(reopened);
        List<PendingStakeReturn> automatic = new ArrayList<>();
        assertThat(restarted.heldClaims(automatic::add)).isEmpty();
        assertThat(automatic).extracting(PendingStakeReturn::getId).containsExactly(StakeJournal.stakeId(id));
        PendingReturnJoins.join(restarted, joining());
        new StakeJournal(table, identity, Set.of()).pending().join();
        PendingReturnJoins.join(server(), joining());
        assertThat(count(savedFile, Material.DIAMOND)).isEqualTo(3);
        assertThat(rows()).isEmpty();
    }

    @Test
    void withdrawalsAndRetirementCannotBeOvertakenByEarlierWrites() {
        var journal = new StakeJournal(table, dir.resolve("origin"), Set.of());
        var id = UUID.randomUUID() + ":" + awayId;
        journal.save(id, awayId, "first", 1);
        journal.save(id, awayId, "", 0).join();
        assertThat(rows()).isEmpty();
        journal.save(id, awayId, "second", 1);
        journal.retireAll(Set.of(id), "claimed|test").join();
        assertThat(rows()).isEmpty();
    }

    /** A process death at a chosen point; nothing after it runs. */
    static final class SimulatedCrash extends Error {
        private static final long serialVersionUID = 1L;
    }

    private TradeService serverWith(DataOperator<PendingStakeReturn> operator) throws Exception {
        UltiTrade plugin = mock(UltiTrade.class);
        PluginLogger logger = mock(PluginLogger.class);
        loggers.add(logger);
        lenient().when(plugin.getLogger()).thenReturn(logger);
        com.ultikits.plugins.trade.i18n.CatalogueText.install(plugin, "en");
        lenient().when(plugin.getDataOperator(PendingStakeReturn.class)).thenReturn(operator);
        TradeConfig config = UltiTradeTestHelper.createDefaultConfig();
        lenient().when(config.isEnableSounds()).thenReturn(false);
        lenient().when(config.isEnableParticles()).thenReturn(false);
        lenient().when(config.isEnableMoneyTrade()).thenReturn(false);
        TradeService service = new TradeService();
        UltiTradeTestHelper.setField(service, "plugin", plugin);
        com.ultikits.plugins.trade.i18n.CatalogueText.install(service, "en");
        UltiTradeTestHelper.setField(service, "config", config);
        UltiTradeTestHelper.setField(service, "logService", mock(TradeLogService.class));
        UltiTradeTestHelper.setField(service, "economy", mock(Economy.class));
        UltiTradeTestHelper.setField(service, "pendingReturns", operator);
        UltiTradeTestHelper.setField(service, "returnWriter", (java.util.concurrent.Executor) Runnable::run);
        return service;
    }

    private TradeService server() throws Exception {
        return serverWith(database.openAs(PendingStakeReturn.class));
    }

    /** A pending return for the away player: 10 diamonds and 1 emerald. */
    private void stakeIsPending(TradeService service) throws Exception {
        PlayerMock present = server.addPlayer("Present");
        PlayerMock away = new PlayerMock(server, "Away", awayId);
        away.setLocation(world.getSpawnLocation());
        server.getPlayerList().addOfflinePlayer(away); // has played here before: its name is known
        TradeSession session = new TradeSession(present, away);
        session.setItem(awayId, 0, new ItemStack(Material.DIAMOND, 10));
        session.setItem(awayId, 1, new ItemStack(Material.EMERALD, 1));
        Map<UUID, TradeSession> active = UltiTradeTestHelper.getField(service, "activeSessions");
        active.put(session.getSessionId(), session);
        int before = rows().size();
        service.cancelTrade(session, Text.plain("test"));
        assertThat(rows()).hasSize(before + 1);
    }

    /** The away player as a join sees them: built from the saved file; saveData writes the file, with hooks around it. */
    private PlayerMock joining(Runnable beforeSave, Runnable afterSave) {
        PlayerMock player = org.mockito.Mockito.spy(new PlayerMock(server, "Away", awayId));
        player.getInventory().setContents(copy(savedFile.length == 0 ? player.getInventory().getContents() : savedFile));
        org.mockito.Mockito.doAnswer(inv -> {
            beforeSave.run();
            savedFile = copy(player.getInventory().getContents());
            afterSave.run();
            return null;
        }).when(player).saveData();
        return player;
    }

    private PlayerMock joining() {
        return joining(() -> { }, () -> { });
    }

    private static ItemStack[] copy(ItemStack[] contents) {
        ItemStack[] out = new ItemStack[contents.length];
        for (int i = 0; i < contents.length; i++) {
            out[i] = contents[i] == null ? null : contents[i].clone();
        }
        return out;
    }

    private static int count(ItemStack[] contents, Material material) {
        int n = 0;
        for (ItemStack item : contents) {
            if (item != null && item.getType() == material) {
                n += item.getAmount();
            }
        }
        return n;
    }

    private List<PendingStakeReturn> rows() {
        return table.getAll(WhereCondition.builder().column("owner_uuid").value(awayId.toString()).build());
    }

    private static void fillAllBut(PlayerMock player, int... free) {
        java.util.Set<Integer> keep = new java.util.HashSet<>();
        for (int f : free) {
            keep.add(f);
        }
        for (int i = 0; i < player.getInventory().getSize(); i++) {
            if (!keep.contains(i)) {
                player.getInventory().setItem(i, new ItemStack(Material.DIRT, 64));
            }
        }
    }

    /** {@code operator}, with {@code before}/{@code after} run around the named method's first call. */
    @SuppressWarnings("unchecked")
    private static DataOperator<PendingStakeReturn> around(DataOperator<PendingStakeReturn> operator, String methodName,
                                                          Runnable before, Runnable after) {
        boolean[] ran = {false};
        return (DataOperator<PendingStakeReturn>) java.lang.reflect.Proxy.newProxyInstance(
                DataOperator.class.getClassLoader(), new Class<?>[] {DataOperator.class}, (proxy, method, args) -> {
                    boolean hook = method.getName().equals(methodName) && !PendingReturnJoins.isWriteCheck(args) && !ran[0];
                    if (hook) {
                        ran[0] = true;
                        before.run();
                    }
                    Object result;
                    try {
                        result = method.invoke(operator, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                    if (hook) {
                        after.run();
                    }
                    return result;
                });
    }

    /** {@code operator}, with {@code before}/{@code after} run around the {@code n}-th call (1-based) of the named method. */
    @SuppressWarnings("unchecked")
    private static DataOperator<PendingStakeReturn> aroundNth(DataOperator<PendingStakeReturn> operator, String methodName, int n,
                                                             Runnable before, Runnable after) {
        int[] calls = {0};
        return (DataOperator<PendingStakeReturn>) java.lang.reflect.Proxy.newProxyInstance(
                DataOperator.class.getClassLoader(), new Class<?>[] {DataOperator.class}, (proxy, method, args) -> {
                    boolean hook = method.getName().equals(methodName) && !PendingReturnJoins.isWriteCheck(args) && ++calls[0] == n;
                    if (hook) {
                        before.run();
                    }
                    Object result;
                    try {
                        result = method.invoke(operator, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                    if (hook) {
                        after.run();
                    }
                    return result;
                });
    }

    private static final Runnable NOTHING = () -> { };
    private static final Runnable CRASH = () -> {
        throw new SimulatedCrash();
    };

    /** Run the join until the simulated process death, if any. */
    private static void untilCrash(Runnable join) {
        try {
            join.run();
        } catch (SimulatedCrash expected) {
            // the process died here
        }
    }

    // ==================== Crash points ====================

    @Test
    @DisplayName("Crash before the claim: nothing is held, and the join after the restart hands the stake over once")
    void crashBeforeTheClaim() throws Exception {
        TradeService serverA = serverWith(around(database.openAs(PendingStakeReturn.class), "transaction", CRASH, NOTHING));
        stakeIsPending(server());
        untilCrash(() -> PendingReturnJoins.join(serverA, joining()));

        TradeService restarted = server();
        assertThat(restarted.heldClaims()).isEmpty();
        PlayerMock rejoined = joining();
        PendingReturnJoins.join(restarted, rejoined);
        PendingReturnJoins.join(restarted, rejoined);

        assertThat(count(savedFile, Material.DIAMOND)).isEqualTo(10);
        assertThat(count(savedFile, Material.EMERALD)).isEqualTo(1);
        assertThat(rows()).isEmpty();
    }

    @Test
    @DisplayName("Crash after the claim committed, before the items reached the player's file: the row is held, a later join hands nothing over, and the start-up warning counts it")
    void crashAfterTheClaimBeforeTheSave() throws Exception {
        TradeService serverA = serverWith(around(database.openAs(PendingStakeReturn.class), "transaction", NOTHING, CRASH));
        stakeIsPending(server());
        untilCrash(() -> PendingReturnJoins.join(serverA, joining()));

        TradeService restarted = server();
        assertThat(restarted.warnAboutHeldClaims()).as("start-up warning count").isEqualTo(1);
        verify(loggers.get(loggers.size() - 1)).warn(argThat((String line) -> line.contains("1") && line.contains("/trade pending")));
        PlayerMock rejoined = joining();
        PendingReturnJoins.join(restarted, rejoined);

        assertThat(count(rejoined.getInventory().getContents(), Material.DIAMOND)).as("a held row is never handed over by a join").isZero();
        List<TradeService.HeldClaim> held = restarted.heldClaims();
        assertThat(held).hasSize(1);
        assertThat(held.get(0).getOwnerUuid()).isEqualTo(awayId.toString());
        assertThat(held.get(0).getOwnerName()).isEqualTo("Away");
        assertThat(held.get(0).getItems()).contains("DIAMOND x10").contains("EMERALD x1");
        assertThat(held.get(0).getClaimedAt()).isPositive();
        assertThat(held.get(0).getServer()).isNotBlank();
    }

    @Test
    @DisplayName("Crash inside the player save, before the file is written: the row is held, the file holds nothing")
    void crashInsideTheSave() throws Exception {
        TradeService serverA = server();
        stakeIsPending(serverA);
        untilCrash(() -> PendingReturnJoins.join(serverA, joining(CRASH, NOTHING)));

        assertThat(count(savedFile, Material.DIAMOND)).isZero();
        TradeService restarted = server();
        PendingReturnJoins.join(restarted, joining());
        assertThat(count(savedFile, Material.DIAMOND)).as("not handed over by a join").isZero();
        assertThat(restarted.heldClaims()).hasSize(1);
    }

    @Test
    @DisplayName("Crash after the player save, before the row is removed: the row is held and the file holds the items, so a join hands nothing over again")
    void crashAfterTheSaveBeforeTheConfirm() throws Exception {
        // updateIf call 1 is the claim (inside the transaction), call 2 the confirm.
        TradeService serverA = serverWith(aroundNth(database.openAs(PendingStakeReturn.class), "updateIf", 2, CRASH, NOTHING));
        stakeIsPending(server());
        untilCrash(() -> PendingReturnJoins.join(serverA, joining()));

        assertThat(count(savedFile, Material.DIAMOND)).isEqualTo(10);
        TradeService restarted = server();
        PlayerMock rejoined = joining();
        PendingReturnJoins.join(restarted, rejoined);
        assertThat(count(rejoined.getInventory().getContents(), Material.DIAMOND)).as("exactly once").isEqualTo(10);
        assertThat(restarted.heldClaims()).hasSize(1);
    }

    @Test
    @DisplayName("Crash after the row was removed: nothing is held and nothing is handed over again")
    void crashAfterTheConfirm() throws Exception {
        TradeService serverA = serverWith(aroundNth(database.openAs(PendingStakeReturn.class), "updateIf", 2, NOTHING, CRASH));
        stakeIsPending(server());
        untilCrash(() -> PendingReturnJoins.join(serverA, joining()));

        TradeService restarted = server();
        assertThat(restarted.heldClaims()).isEmpty();
        assertThat(restarted.warnAboutHeldClaims()).isZero();
        PlayerMock rejoined = joining();
        PendingReturnJoins.join(restarted, rejoined);
        assertThat(count(rejoined.getInventory().getContents(), Material.DIAMOND)).isEqualTo(10);
        assertThat(rows()).isEmpty();
    }

    @Test
    @DisplayName("Partial hand-over with a crash after the claim: only the handed part is held; the part that did not fit stays an unclaimed row a later join delivers")
    void partialHandOverHoldsOnlyTheHandedPart() throws Exception {
        TradeService serverA = serverWith(around(database.openAs(PendingStakeReturn.class), "transaction", NOTHING, CRASH));
        stakeIsPending(server());
        untilCrash(() -> {
            PlayerMock player = joining();
            fillAllBut(player, 0); // the diamonds fit, the emerald does not
            PendingReturnJoins.join(serverA, player);
        });

        TradeService restarted = server();
        List<TradeService.HeldClaim> held = restarted.heldClaims();
        assertThat(held).hasSize(1);
        assertThat(held.get(0).getItems()).contains("DIAMOND x10").doesNotContain("EMERALD");
        PlayerMock rejoined = joining();
        PendingReturnJoins.join(restarted, rejoined);
        assertThat(count(rejoined.getInventory().getContents(), Material.EMERALD)).as("the remainder arrives").isEqualTo(1);
        assertThat(count(rejoined.getInventory().getContents(), Material.DIAMOND)).as("the held part does not").isZero();
    }

    @Test
    @DisplayName("A claim whose call committed and then threw is recognised as this join's own claim: the hand-over completes, nothing is held")
    void aClaimThatCommittedThenThrewCompletes() throws Exception {
        TradeService serverA = serverWith(around(database.openAs(PendingStakeReturn.class), "transaction", NOTHING,
                () -> { throw new IllegalStateException("connection lost after the commit"); }));
        stakeIsPending(server());
        PlayerMock player = joining();

        PendingReturnJoins.join(serverA, player);

        assertThat(count(player.getInventory().getContents(), Material.DIAMOND)).isEqualTo(10);
        assertThat(rows()).isEmpty();
        assertThat(serverA.heldClaims()).isEmpty();
    }

    @Test
    @DisplayName("A failed delete after confirmation leaves an unclaimed empty row, not a held return")
    void deleteAfterConfirmFailureReportsEmptyRow() throws Exception {
        TradeService service = serverWith(around(table, "delById", () -> {
            throw new IllegalStateException("delete unavailable");
        }, NOTHING));
        stakeIsPending(service);
        String id = rows().get(0).getId();
        PlayerMock player = joining();

        PendingReturnJoins.join(service, player);

        assertThat(count(savedFile, Material.DIAMOND)).isEqualTo(10);
        assertThat(rows()).hasSize(1);
        assertThat(rows().get(0).getDeliveryToken()).isNull();
        assertThat(rows().get(0).getItems()).isEmpty();
        assertThat(service.heldClaims()).isEmpty();
        verify(loggers.get(0)).warn(org.mockito.ArgumentMatchers.any(Throwable.class),
                argThat((String line) -> line.contains(id) && line.contains("lists no items")
                        && line.contains("later join") && !line.contains("stays held")));

        PendingReturnJoins.join(service, player);
        assertThat(rows()).isEmpty();
        assertThat(count(player.getInventory().getContents(), Material.DIAMOND)).isEqualTo(10);
    }

    @Test
    @DisplayName("A failed join-time cleanup reports an empty row without claiming a hand-over occurred")
    void emptyRowCleanupFailureReportsEmptyRow() throws Exception {
        TradeService service = serverWith(around(table, "delById", () -> {
            throw new IllegalStateException("delete unavailable");
        }, NOTHING));
        PendingStakeReturn empty = new PendingStakeReturn();
        empty.setOwnerUuid(awayId.toString());
        empty.setItems("");
        table.insert(empty);
        PlayerMock player = joining();

        PendingReturnJoins.join(service, player);

        assertThat(rows()).hasSize(1);
        assertThat(service.heldClaims()).isEmpty();
        assertThat(count(player.getInventory().getContents(), Material.DIAMOND)).isZero();
        verify(loggers.get(0)).warn(org.mockito.ArgumentMatchers.any(Throwable.class),
                argThat((String line) -> line.contains(empty.getId()) && line.contains("lists no items")
                        && line.contains("later join") && !line.contains("received") && !line.contains("held")));
        PendingReturnJoins.join(service, player);
        assertThat(rows()).isEmpty();
    }

    @Test
    @DisplayName("A failed confirmation still reports a held row rather than an empty-row cleanup")
    void confirmFailureReportsHeldRow() throws Exception {
        TradeService service = serverWith(aroundNth(table, "updateIf", 2, () -> {
            throw new IllegalStateException("confirm unavailable");
        }, NOTHING));
        stakeIsPending(service);

        PendingReturnJoins.join(service, joining());

        assertThat(service.heldClaims()).hasSize(1);
        assertThat(count(savedFile, Material.DIAMOND)).isEqualTo(10);
        verify(loggers.get(0)).warn(org.mockito.ArgumentMatchers.any(Throwable.class),
                argThat((String line) -> line.contains("stays held") && line.contains("/trade pending list")));
    }

    @Test
    @DisplayName("Claims distinguish server folders even when both bind to the same blank IP and port")
    void claimServerIncludesCanonicalServerFolder() throws Exception {
        server.setIp("");
        server.setPort(25565);
        try (org.mockito.MockedStatic<org.bukkit.Bukkit> bukkit = org.mockito.Mockito.mockStatic(
                org.bukkit.Bukkit.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
            bukkit.when(org.bukkit.Bukkit::getWorldContainer).thenReturn(dir.resolve("survival/.").toFile());
            String first = crashLeavesAHeldRow();
            bukkit.when(org.bukkit.Bukkit::getWorldContainer).thenReturn(dir.resolve("creative/.").toFile());
            crashLeavesAHeldRow();
            String second = rows().stream().map(PendingStakeReturn::getId)
                    .filter(id -> !id.equals(first)).findFirst().get();

            List<TradeService.HeldClaim> claims = server().heldClaims();
            assertThat(claims).filteredOn(c -> c.getId().equals(first)).extracting(TradeService.HeldClaim::getServer)
                    .containsExactly("survival@*:25565");
            assertThat(claims).filteredOn(c -> c.getId().equals(second)).extracting(TradeService.HeldClaim::getServer)
                    .containsExactly("creative@*:25565");
        }
    }

    @Test
    @DisplayName("An unreadable server folder retains the address-only claim identity")
    void claimServerFallsBackWhenFolderCannotBeResolved() throws Exception {
        server.setIp("127.0.0.1");
        server.setPort(25566);
        java.io.File folder = mock(java.io.File.class);
        org.mockito.Mockito.when(folder.getCanonicalFile()).thenThrow(new java.io.IOException("unavailable"));
        try (org.mockito.MockedStatic<org.bukkit.Bukkit> bukkit = org.mockito.Mockito.mockStatic(
                org.bukkit.Bukkit.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
            bukkit.when(org.bukkit.Bukkit::getWorldContainer).thenReturn(folder);
            crashLeavesAHeldRow();

            assertThat(server().heldClaims()).extracting(TradeService.HeldClaim::getServer)
                    .containsExactly("127.0.0.1:25566");
        }
    }

    @Test
    @DisplayName("A configured server-name replaces the folder in the claim label (UltiTrade#95)")
    void configuredServerNameReplacesTheFolder() throws Exception {
        // Containerised backends often all run from the same folder (for example /data); the operator's
        // server-name tells them apart in /trade pending list (maintainer decision 2026-11-08).
        server.setIp("");
        server.setPort(25565);
        try (org.mockito.MockedStatic<org.bukkit.Bukkit> bukkit = org.mockito.Mockito.mockStatic(
                org.bukkit.Bukkit.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
            bukkit.when(org.bukkit.Bukkit::getWorldContainer).thenReturn(dir.resolve("data/.").toFile());
            crashLeavesAHeldRow(" lobby-1 ");

            assertThat(server().heldClaims()).extracting(TradeService.HeldClaim::getServer)
                    .containsExactly("lobby-1@*:25565");
        }
    }

    @Test
    @DisplayName("A blank server-name keeps the folder label")
    void blankServerNameKeepsTheFolder() throws Exception {
        server.setIp("");
        server.setPort(25565);
        try (org.mockito.MockedStatic<org.bukkit.Bukkit> bukkit = org.mockito.Mockito.mockStatic(
                org.bukkit.Bukkit.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
            bukkit.when(org.bukkit.Bukkit::getWorldContainer).thenReturn(dir.resolve("survival/.").toFile());
            crashLeavesAHeldRow("   ");

            assertThat(server().heldClaims()).extracting(TradeService.HeldClaim::getServer)
                    .containsExactly("survival@*:25565");
        }
    }

    @Test
    @DisplayName("A configured server-name longer than 64 characters is shortened to 64 in the claim label")
    void longServerNameIsShortened() throws Exception {
        server.setIp("");
        server.setPort(25565);
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < 30; i++) {
            name.append("node-");
        }
        try (org.mockito.MockedStatic<org.bukkit.Bukkit> bukkit = org.mockito.Mockito.mockStatic(
                org.bukkit.Bukkit.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
            bukkit.when(org.bukkit.Bukkit::getWorldContainer).thenReturn(dir.resolve("data/.").toFile());
            crashLeavesAHeldRow(name.toString());

            assertThat(server().heldClaims()).extracting(TradeService.HeldClaim::getServer)
                    .containsExactly(name.substring(0, 64) + "@*:25565");
        }
    }

    // ==================== Resolving a held row ====================

    private String crashLeavesAHeldRow() throws Exception {
        return crashLeavesAHeldRow(null);
    }

    /** As {@link #crashLeavesAHeldRow()}, on a claiming server whose {@code server-name} is {@code serverName}. */
    private String crashLeavesAHeldRow(String serverName) throws Exception {
        TradeService serverA = serverWith(around(database.openAs(PendingStakeReturn.class), "transaction", NOTHING, CRASH));
        if (serverName != null) {
            org.mockito.Mockito.when(serverA.getConfig().getServerName()).thenReturn(serverName);
        }
        stakeIsPending(server());
        untilCrash(() -> PendingReturnJoins.join(serverA, joining()));
        return server().heldClaims().get(0).getId();
    }

    @Test
    @DisplayName("Redeliver: the held row becomes unclaimed with its items, and the next join hands it over once")
    void redeliverReleasesTheRow() throws Exception {
        String id = crashLeavesAHeldRow();
        TradeService restarted = server();

        assertThat(restarted.redeliverHeld(id)).isEqualTo(TradeService.HeldResolution.DONE);

        assertThat(restarted.heldClaims()).isEmpty();
        PlayerMock rejoined = joining();
        PendingReturnJoins.join(restarted, rejoined);
        PendingReturnJoins.join(restarted, rejoined);
        assertThat(count(rejoined.getInventory().getContents(), Material.DIAMOND)).isEqualTo(10);
        assertThat(count(rejoined.getInventory().getContents(), Material.EMERALD)).isEqualTo(1);
        assertThat(rows()).isEmpty();
    }

    @Test
    @DisplayName("Void: the held row is removed and logged, and nothing is handed over")
    void voidRemovesTheRow() throws Exception {
        String id = crashLeavesAHeldRow();
        TradeService restarted = server();

        assertThat(restarted.voidHeld(id)).isEqualTo(TradeService.HeldResolution.DONE);

        assertThat(rows()).isEmpty();
        verify(loggers.get(loggers.size() - 1)).warn(argThat((String line) -> line.contains(id) && line.contains("DIAMOND x10")));
        PlayerMock rejoined = joining();
        PendingReturnJoins.join(restarted, rejoined);
        assertThat(count(rejoined.getInventory().getContents(), Material.DIAMOND)).isZero();
    }

    @Test
    @DisplayName("A resolve whose answer is lost may have been stored, so the console says the result is unknown (UltiTrade#137)")
    void aResolveWithALostAnswerIsReportedAsUnknown() throws Exception {
        String id = crashLeavesAHeldRow();
        // The write reaches the database, then the connection's read timeout ends the call.
        TradeService operatorServer = serverWith(aroundNth(table, "updateIf", 1, NOTHING, () -> {
            throw new IllegalStateException("Read timed out");
        }));

        assertThat(operatorServer.redeliverHeld(id)).isEqualTo(TradeService.HeldResolution.FAILED);

        assertThat(operatorServer.heldClaims()).as("the entry was released although the call failed").isEmpty();
        verify(loggers.get(loggers.size() - 1)).error(org.mockito.ArgumentMatchers.any(Throwable.class),
                argThat((String line) -> line.contains(id) && line.contains("unknown")
                        && line.contains("/trade pending list") && !line.contains("nothing was changed")));
    }

    @Test
    @DisplayName("Resolving a row that is not held, or resolving it twice from two servers, changes nothing the second time")
    void resolvingTwiceIsRefused() throws Exception {
        String id = crashLeavesAHeldRow();
        TradeService first = server();
        TradeService second = server();

        assertThat(first.redeliverHeld(id)).isEqualTo(TradeService.HeldResolution.DONE);
        assertThat(second.voidHeld(id)).as("no longer held: the void is refused").isEqualTo(TradeService.HeldResolution.NOT_HELD);
        assertThat(rows()).as("the released row is still there for the next join").hasSize(1);
        assertThat(first.redeliverHeld("no-such-id")).isEqualTo(TradeService.HeldResolution.NOT_HELD);
    }

    @Test
    @DisplayName("A hand-over whose row an operator released while it was in flight does not remove the released row when it confirms (Codex run 1 P2)")
    void aConfirmDoesNotRemoveARowReleasedMeanwhile() throws Exception {
        TradeService operatorServer = server();
        String[] heldId = new String[1];
        // Between this join's player save and its confirm, an operator on another server releases the row.
        TradeService serverA = server();
        stakeIsPending(serverA);
        PlayerMock player = joining(NOTHING, () -> {
            heldId[0] = operatorServer.heldClaims().get(0).getId();
            assertThat(operatorServer.redeliverHeld(heldId[0])).isEqualTo(TradeService.HeldResolution.DONE);
        });

        PendingReturnJoins.join(serverA, player);

        assertThat(rows()).as("the released row is still there for the operator's redelivery").hasSize(1);
        assertThat(rows().get(0).getId()).isEqualTo(heldId[0]);
        // UltiKits/UltiTrade#95 item 2: the console line itself tells the operator to check for a duplicate.
        verify(loggers.get(1)).warn(argThat((String line) -> line.contains(player.getName())
                && line.contains("Check " + player.getName()) && line.contains("duplicate") && line.contains("before their next join")));
    }

    @Test
    @DisplayName("The Chinese resolved-meanwhile line also asks the operator to check for a duplicate (UltiTrade#95)")
    void chineseResolvedMeanwhileLineAsksForADuplicateCheck() {
        assertThat(CatalogueText.text("zh", "log_pending_return_resolved_meanwhile"))
                .contains("{PLAYER}").contains("重复").contains("下次进服前");
    }

    private static List<String> messages(PlayerMock player) {
        List<String> out = new ArrayList<>();
        String next;
        while ((next = player.nextMessage()) != null) {
            out.add(next);
        }
        return out;
    }

    @Test
    @DisplayName("A join with held entries tells the player once that a return is waiting for an administrator's check, with the count (maintainer, 2026-10-04: 告诉玩家正在核对)")
    void aJoinWithHeldEntriesTellsThePlayerOnce() throws Exception {
        crashLeavesAHeldRow();
        // A second held entry for the same player.
        TradeService serverB = serverWith(around(database.openAs(PendingStakeReturn.class), "transaction", NOTHING, CRASH));
        stakeIsPending(server());
        untilCrash(() -> PendingReturnJoins.join(serverB, joining()));
        TradeService restarted = server();
        assertThat(restarted.heldClaims()).hasSize(2);
        PlayerMock rejoined = joining();

        PendingReturnJoins.join(restarted, rejoined);

        List<String> told = messages(rejoined);
        assertThat(told).filteredOn(m -> m.contains("administrator")).as("one message, whatever the count").hasSize(1);
        assertThat(told).filteredOn(m -> m.contains("administrator")).first().asString().contains("2");
    }

    @Test
    @DisplayName("Control: a join with no held entry says nothing about an administrator's check")
    void aJoinWithoutHeldEntriesSaysNothingAboutAChecks() throws Exception {
        TradeService serverA = server();
        stakeIsPending(serverA);
        PlayerMock player = joining();

        PendingReturnJoins.join(serverA, player);

        assertThat(messages(player)).noneMatch(m -> m.contains("administrator"));
    }

    @Test
    @DisplayName("No held rows: start-up writes no warning")
    void noHeldRowsNoWarning() throws Exception {
        TradeService serverA = server();
        stakeIsPending(serverA);

        assertThat(serverA.warnAboutHeldClaims()).isZero();
        verify(loggers.get(0), never()).warn(argThat((String line) -> line.contains("/trade pending")));
    }
}
