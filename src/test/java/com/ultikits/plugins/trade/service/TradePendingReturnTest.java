package com.ultikits.plugins.trade.service;

import com.ultikits.ultitools.text.Text;

import com.ultikits.plugins.trade.UltiTrade;
import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.commands.TradeCommand;
import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.trade.entity.PendingStakeReturn;
import com.ultikits.plugins.trade.entity.TradeSession;
import com.ultikits.plugins.trade.i18n.CatalogueText;
import com.ultikits.plugins.trade.listener.TradeListener;
import com.ultikits.ultitools.entities.WhereCondition;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A cancelled trade whose participant the server cannot resolve
 * (<a href="https://github.com/UltiKits/UltiTrade/issues/32">UltiTrade#32</a>).
 *
 * <h2>The defect</h2>
 * {@code cancelTrade} returned each side's stake only inside {@code if (player != null)}, then
 * discarded the session, which is the stake's only record: the stake of a participant
 * {@code Bukkit#getPlayer} could not resolve was destroyed.
 *
 * <h2>The decision this implements (maintainer, 2026-09-24)</h2>
 * Keep the stake in a saved pending-returns list and hand it back when that player next joins,
 * through the module's give-or-drop step; if saving the list fails, drop the items at the player's
 * last known location and log an error naming the player and the items.
 *
 * <h2>What makes a vacuous pass impossible here</h2>
 * A real MockBukkit server with real player inventories and a real world; the saved list is an
 * in-memory store that keeps exactly what the service inserted, so every assertion reads stored rows,
 * real inventories or item entities in the world. The "unresolvable" participant is a real player
 * object that is simply not on the server, then joins it.
 */
@DisplayName("A cancelled trade keeps the stake of a participant the server cannot find (UltiTrade#32)")
class TradePendingReturnTest {

    private ServerMock server;
    private World world;
    private TradeService service;
    private TradeLogService logService;
    private Economy economy;
    private PluginLogger logger;
    private InMemoryPendingReturns store;

    private PlayerMock present;
    private PlayerMock away;

    @BeforeEach
    void setUp() throws Exception {
        // A real MockBukkit server, not the shared helper's spy: that one stubs the item factory with
        // a mock ItemMeta, and this test must see an item's name, lore and enchantment round-trip.
        UltiTradeTestHelper.tearDown(); // clears any server a previous class left behind
        server = MockBukkit.mock();
        world = server.addSimpleWorld("world");

        UltiTrade plugin = mock(UltiTrade.class);
        logger = mock(PluginLogger.class);
        lenient().when(plugin.getLogger()).thenReturn(logger);
        com.ultikits.plugins.trade.i18n.CatalogueText.install(plugin, "en");
        store = new InMemoryPendingReturns();
        lenient().when(plugin.getDataOperator(PendingStakeReturn.class)).thenReturn(store);

        TradeConfig config = UltiTradeTestHelper.createDefaultConfig();
        lenient().when(config.isEnableSounds()).thenReturn(false);
        lenient().when(config.isEnableParticles()).thenReturn(false);
        lenient().when(config.isEnableMoneyTrade()).thenReturn(false);
        logService = mock(TradeLogService.class);
        economy = mock(Economy.class);

        service = new TradeService();
        UltiTradeTestHelper.setField(service, "plugin", plugin);
        UltiTradeTestHelper.setField(service, "ui", UltiTradeTestHelper.mockGridUi());
        com.ultikits.plugins.trade.i18n.CatalogueText.install(service, "en");
        UltiTradeTestHelper.setField(service, "config", config);
        UltiTradeTestHelper.setField(service, "logService", logService);
        UltiTradeTestHelper.setField(service, "economy", economy);
        UltiTradeTestHelper.setField(service, "pendingReturns", store);
        UltiTradeTestHelper.setField(service, "returnWriter", (java.util.concurrent.Executor) Runnable::run);
        UltiTradeTestHelper.setField(service, "localPendingStore", true);

        present = server.addPlayer("Present");
        // A real player object that is NOT on the server: Bukkit#getPlayer cannot resolve it.
        away = new PlayerMock(server, "Away", UUID.randomUUID());
        away.setLocation(world.getSpawnLocation());
        // Legacy owner-return tests have a real known offline position. Unknown-position tests
        // explicitly replace the lookup, so they exercise the new routing rather than this control.
        server.getPlayerList().addOfflinePlayer(away);
    }

    @AfterEach
    void tearDown() throws Exception {
        UltiTradeTestHelper.tearDown();
    }

    private static ItemStack namedSword() {
        ItemStack sword = new ItemStack(Material.DIAMOND_SWORD);
        ItemMeta meta = sword.getItemMeta();
        meta.setDisplayName("Blade of the Away Player");
        meta.setLore(Collections.singletonList("staked, not traded"));
        meta.addEnchant(Enchantment.SHARPNESS, 5, true);
        sword.setItemMeta(meta);
        return sword;
    }

    /** A live session between the present player and the away one, each with a stake. */
    private TradeSession sessionWithStakes() throws Exception {
        return sessionWithStakes(0);
    }

    private TradeSession sessionWithStakes(int timeoutSeconds) throws Exception {
        TradeSession session = new TradeSession(present, away, timeoutSeconds);
        session.setItem(present.getUniqueId(), 0, new ItemStack(Material.EMERALD, 4));
        session.setItem(away.getUniqueId(), 0, new ItemStack(Material.DIAMOND, 10));
        session.setItem(away.getUniqueId(), 1, namedSword());
        session.setMoney(away.getUniqueId(), 50.0);
        session.setExp(away.getUniqueId(), 30);
        Map<UUID, TradeSession> active = UltiTradeTestHelper.getField(service, "activeSessions");
        Map<UUID, UUID> bySession = UltiTradeTestHelper.getField(service, "playerSessionMap");
        active.put(session.getSessionId(), session);
        bySession.put(present.getUniqueId(), session.getSessionId());
        bySession.put(away.getUniqueId(), session.getSessionId());
        return session;
    }

    private List<ItemStack> savedStacksOf(PlayerMock owner) {
        List<ItemStack> all = new ArrayList<>();
        for (PendingStakeReturn row : store.rowsOf(owner.getUniqueId())) {
            all.addAll(TradeService.deserializeStacks(row.getItems()));
        }
        return all;
    }

    private int count(PlayerMock player, Material material) {
        int n = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && item.getType() == material) {
                n += item.getAmount();
            }
        }
        return n;
    }

    @Test
    @DisplayName("Window expiry uses the same pending return for an owner the server cannot resolve (UltiTrade#41)")
    void timeoutSavesTheAwayStake() throws Exception {
        TradeSession session = sessionWithStakes(30);
        long started = UltiTradeTestHelper.getField(session, "windowStartNanos");
        service.cleanupExpiredTradeWindows(started + java.util.concurrent.TimeUnit.SECONDS.toNanos(30));
        service.cleanupExpiredTradeWindows(started + java.util.concurrent.TimeUnit.SECONDS.toNanos(60));

        assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        assertThat(count(present, Material.EMERALD)).isEqualTo(4);
        assertThat(savedStacksOf(away)).containsExactlyInAnyOrder(new ItemStack(Material.DIAMOND, 10), namedSword());
        assertThat(store.rowsOf(away.getUniqueId())).hasSize(1);
        verifyNoMoneyMoved();
    }

    private void verifyNoMoneyMoved() {
        verify(economy, never()).withdrawPlayer(any(org.bukkit.OfflinePlayer.class), anyDouble());
        verify(economy, never()).depositPlayer(any(org.bukkit.OfflinePlayer.class), anyDouble());
    }

    @Test
    @DisplayName("Completion offline guard: the away player's stake is saved, the present player's is returned")
    void offlineGuardSavesTheStake() throws Exception {
        TradeSession session = sessionWithStakes();

        service.completeTrade(session);

        assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        assertThat(count(present, Material.EMERALD)).as("the present player's own stake came back").isEqualTo(4);
        assertThat(store.rowsOf(away.getUniqueId())).as("one saved entry for the away player").hasSize(1);
        assertThat(savedStacksOf(away))
                .as("exactly the stacks the away player staked")
                .containsExactlyInAnyOrder(new ItemStack(Material.DIAMOND, 10), namedSword());
        assertThat(store.rowsOf(present.getUniqueId())).as("nothing saved for the present player").isEmpty();
        verify(logger).warn(argThat((String s) -> s.contains(away.getUniqueId().toString())
                && s.contains("DIAMOND x10") && s.contains("DIAMOND_SWORD x1")));
    }

    @Test
    @DisplayName("The first participant's stake is kept the same way when they are the one the server cannot find")
    void firstParticipantStakeIsKeptToo() throws Exception {
        TradeSession session = new TradeSession(away, present);
        session.setItem(away.getUniqueId(), 0, new ItemStack(Material.DIAMOND, 10));
        session.setItem(present.getUniqueId(), 0, new ItemStack(Material.EMERALD, 4));
        Map<UUID, TradeSession> active = UltiTradeTestHelper.getField(service, "activeSessions");
        active.put(session.getSessionId(), session);

        service.cancelTrade(session, Text.plain("test"));

        assertThat(count(present, Material.EMERALD)).isEqualTo(4);
        assertThat(savedStacksOf(away)).containsExactly(new ItemStack(Material.DIAMOND, 10));
    }

    @Test
    @DisplayName("Cancelling moves no money and no experience")
    void cancellingMovesNoMoneyOrExperience() throws Exception {
        present.setTotalExperience(100);
        TradeSession session = sessionWithStakes();

        service.cancelTrade(session, Text.plain("test"));

        verify(economy, never()).withdrawPlayer(any(org.bukkit.OfflinePlayer.class), anyDouble());
        verify(economy, never()).depositPlayer(any(org.bukkit.OfflinePlayer.class), anyDouble());
        assertThat(present.getTotalExperience()).isEqualTo(100);
    }

    @Test
    @DisplayName("Shutdown reaches the same handling")
    void shutdownSavesTheStake() throws Exception {
        sessionWithStakes();

        service.shutdown();

        assertThat(savedStacksOf(away)).containsExactlyInAnyOrder(new ItemStack(Material.DIAMOND, 10), namedSword());
    }

    @Test
    @DisplayName("A quit or /trade cancel by the present player reaches the same handling")
    void cancelByThePresentPlayerSavesTheAwayStake() throws Exception {
        sessionWithStakes();

        service.cancelTrade(present);

        assertThat(count(present, Material.EMERALD)).isEqualTo(4);
        assertThat(savedStacksOf(away)).containsExactlyInAnyOrder(new ItemStack(Material.DIAMOND, 10), namedSword());
    }

    @Test
    @DisplayName("A failed save drops the stake in the world and logs an error naming player and items")
    void failedSaveDropsAndLogs() throws Exception {
        store.failInsert = true;

        service.completeTrade(sessionWithStakes());

        int diamonds = 0;
        int swords = 0;
        for (Item item : world.getEntitiesByClass(Item.class)) {
            if (item.getItemStack().getType() == Material.DIAMOND) {
                diamonds += item.getItemStack().getAmount();
            }
            if (item.getItemStack().isSimilar(namedSword())) {
                swords++;
            }
        }
        assertThat(diamonds).as("the stake is in the world, not destroyed").isEqualTo(10);
        assertThat(swords).isEqualTo(1);
        assertThat(store.rows).as("nothing was saved").isEmpty();
        verify(logger).error(any(Throwable.class), argThat((String s) -> s.contains(away.getUniqueId().toString())
                && s.contains("DIAMOND x10") && s.contains("DIAMOND_SWORD x1")));
    }

    @Test
    @DisplayName("Neither saved nor dropped: the stake is held and saved once the store works again (UltiTrade#156)")
    void aRefusedFallbackDropKeepsTheStake() throws Exception {
        store.failInsert = true;
        org.bukkit.event.Listener veto = new TradeRefusedDropTest.Veto();
        server.getPluginManager().registerEvents(veto, MockBukkit.createMockPlugin());
        TradeSession session = sessionWithStakes();

        service.completeTrade(session);

        assertThat(world.getEntitiesByClass(Item.class)).isEmpty();
        assertThat(TradeUnverifiedUnloadTest.heldItems(service, session, away.getUniqueId()))
                .containsExactlyInAnyOrder(new ItemStack(Material.DIAMOND, 10), namedSword());
        verify(logger, never()).error(any(Throwable.class), argThat((String s) -> s.contains("they were dropped")));

        store.failInsert = false;
        server.getScheduler().performTicks(20);
        service.cleanupExpiredTradeWindows();
        assertThat(savedStacksOf(away)).containsExactlyInAnyOrder(new ItemStack(Material.DIAMOND, 10), namedSword());
        assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
    }

    /** Paper adds an item in a chunk that is not loaded, but calls it valid only once the chunk is loaded. */
    @Test
    @DisplayName("A drop in a chunk that is not loaded counts as dropped, so it is not saved as well (UltiTrade#156)")
    void aDropInAnUnloadedChunkIsNotAlsoSaved() throws Exception {
        store.failInsert = true;
        World far = mock(World.class);
        Item added = mock(Item.class);
        when(added.isValid()).thenReturn(false);
        when(added.isDead()).thenReturn(false);
        when(far.dropItemNaturally(any(), any(), any())).thenReturn(added);
        when(far.getName()).thenReturn("far");
        org.bukkit.OfflinePlayer offline = mock(org.bukkit.OfflinePlayer.class);
        when(offline.getLocation()).thenReturn(new org.bukkit.Location(far, 5000, 70, 5000));
        TradeSession session = sessionWithStakes();
        try (org.mockito.MockedStatic<org.bukkit.Bukkit> bukkit = org.mockito.Mockito.mockStatic(
                org.bukkit.Bukkit.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
            bukkit.when(() -> org.bukkit.Bukkit.getOfflinePlayer(away.getUniqueId())).thenReturn(offline);
            service.cancelTrade(session, Text.plain("test"));
            store.failInsert = false;
            server.getScheduler().performTicks(400);
            service.cleanupExpiredTradeWindows();
        }

        verify(far, org.mockito.Mockito.times(2)).dropItemNaturally(any(), any(), any());
        assertThat(store.rows).isEmpty();
        assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
    }

    @Test
    @DisplayName("A failed save drops the stake where the player last was, not at the spawn")
    void failedSaveDropsAtTheLastKnownLocation() throws Exception {
        store.failInsert = true;
        // The away player was on the server, far from the spawn, and has since left it.
        server.addPlayer(away);
        org.bukkit.Location lastSeen = new org.bukkit.Location(world, 500.5, 70, -300.5);
        away.teleport(lastSeen);
        away.disconnect();
        assertThat(org.bukkit.Bukkit.getPlayer(away.getUniqueId()))
                .as("precondition: the server can no longer resolve the away player").isNull();

        service.completeTrade(sessionWithStakes());

        List<Item> diamonds = new ArrayList<>();
        for (Item item : world.getEntitiesByClass(Item.class)) {
            if (item.getItemStack().getType() == Material.DIAMOND) {
                diamonds.add(item);
            }
        }
        assertThat(diamonds).as("the stake was dropped").isNotEmpty();
        for (Item item : diamonds) {
            assertThat(item.getLocation().distance(lastSeen))
                    .as("dropped where the player was last seen, not at the world spawn %s", world.getSpawnLocation())
                    .isLessThan(2.0);
            assertThat(item.getOwner()).isEqualTo(away.getUniqueId());
            assertThat(ReservedDrops.isReserved(item)).isTrue();
        }
    }

    /**
     * The placeholder class of UltiKits/UltiMail#37, swept into this module (maintainer decision to
     * fix it as one class across the modules): the world name is inserted before {@code {ITEMS}}, so a
     * world whose name contains that token had it replaced by the item summary, and the error named a
     * place that does not exist.
     */
    @Test
    @DisplayName("A world name containing a later placeholder's token is named exactly as it is (one-pass fill)")
    void aWorldNameContainingAPlaceholderTokenIsNamedAsWritten() throws Exception {
        store.failInsert = true;
        server.addPlayer(away);
        org.mockbukkit.mockbukkit.world.WorldMock odd = server.addSimpleWorld("farm{ITEMS}");
        away.teleport(new org.bukkit.Location(odd, 10.5, 70, 10.5));
        away.disconnect();

        service.completeTrade(sessionWithStakes());

        verify(logger).error(any(Throwable.class), argThat((String s) -> s.contains("farm{ITEMS} 10 70 10")));
    }

    @Test
    @DisplayName("A saved stake whose log line then fails is not also dropped")
    void aFailingLogAfterTheSaveDoesNotDropTheStake() throws Exception {
        org.mockito.Mockito.doThrow(new IllegalStateException("logger unavailable during shutdown"))
                .when(logger).warn(anyString());

        try {
            service.completeTrade(sessionWithStakes());
        } catch (IllegalStateException expected) {
            // Whether the logging failure escapes is not what this test is about.
        }

        assertThat(store.rowsOf(away.getUniqueId())).as("the stake was saved once").hasSize(1);
        int dropped = 0;
        for (Item item : world.getEntitiesByClass(Item.class)) {
            if (item.getItemStack().getType() == Material.DIAMOND) {
                dropped += item.getItemStack().getAmount();
            }
        }
        assertThat(dropped).as("and not also dropped into the world, which would hand it out twice").isZero();
    }

    @Test
    @DisplayName("A failing log line never leaves the cancelled session open, so a later cancel cannot save or drop the stake again")
    void aFailingLogDoesNotLeaveTheSessionOpen() throws Exception {
        org.mockito.Mockito.doThrow(new IllegalStateException("logger unavailable"))
                .when(logger).warn(anyString());
        TradeSession session = sessionWithStakes();

        service.completeTrade(session);

        assertThat(service.getSession(present.getUniqueId()))
                .as("the session is closed, so no later cancel reaches the same stake").isNull();
        assertThat(store.rowsOf(away.getUniqueId())).hasSize(1);
    }

    // ==================== Unknown offline locations (UltiTools-Reborn#655) ====================

    private org.bukkit.OfflinePlayer unavailableLocation(String kind) {
        org.bukkit.OfflinePlayer offline = mock(org.bukkit.OfflinePlayer.class);
        lenient().when(offline.getName()).thenReturn(away.getName());
        if ("null-world".equals(kind)) {
            lenient().when(offline.getLocation()).thenReturn(new org.bukkit.Location(null, 1, 2, 3));
        } else if ("runtime".equals(kind)) {
            lenient().when(offline.getLocation()).thenThrow(new IllegalStateException("position unavailable"));
        } else if ("linkage".equals(kind)) {
            lenient().when(offline.getLocation()).thenThrow(new NoSuchMethodError("OfflinePlayer.getLocation"));
        }
        return offline;
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"null", "null-world", "runtime", "linkage"})
    void unknownOfflineLocationStillSavesForTheOriginalOwnerFirst(String kind) throws Exception {
        TradeSession session = sessionWithStakes();
        present.teleport(new org.bukkit.Location(world, 500, 70, -300));
        org.bukkit.OfflinePlayer offline = unavailableLocation(kind);
        try (org.mockito.MockedStatic<org.bukkit.Bukkit> bukkit = org.mockito.Mockito.mockStatic(
                org.bukkit.Bukkit.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
            bukkit.when(() -> org.bukkit.Bukkit.getOfflinePlayer(away.getUniqueId())).thenReturn(offline);
            service.completeTrade(session);
            verify(offline, never()).getLocation(); // location is only needed after a failed save
        }
        assertThat(count(present, Material.EMERALD)).isEqualTo(4);
        assertThat(count(present, Material.DIAMOND)).isZero();
        assertThat(savedStacksOf(away)).containsExactlyInAnyOrder(new ItemStack(Material.DIAMOND, 10), namedSword());
        assertThat(store.rowsOf(present.getUniqueId())).isEmpty();
        PendingReturnJoins.join(service, saving(away));
        PendingReturnJoins.join(service, saving(away));
        assertThat(count(away, Material.DIAMOND)).isEqualTo(10);
        assertThat(away.getInventory().getItem(away.getInventory().first(Material.DIAMOND_SWORD))).isEqualTo(namedSword());
        assertThat(store.rows).isEmpty();
        assertThat(world.getEntitiesByClass(Item.class)).isEmpty();
    }

    @Test
    void redirectedOverflowStillDropsOnlyAtTheInitiatorsActualLocation() throws Exception {
        store.failOwner = away.getUniqueId();
        TradeSession session = sessionWithStakes();
        org.bukkit.Location feet = new org.bukkit.Location(world, 500, 70, -300);
        present.teleport(feet);
        fillAllBut(present, 5);
        present.getInventory().setItem(5, new ItemStack(Material.DIAMOND, 60));
        org.bukkit.OfflinePlayer offline = unavailableLocation("null");
        try (org.mockito.MockedStatic<org.bukkit.Bukkit> bukkit = org.mockito.Mockito.mockStatic(
                org.bukkit.Bukkit.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
            bukkit.when(() -> org.bukkit.Bukkit.getOfflinePlayer(away.getUniqueId())).thenReturn(offline);
            service.cancelTrade(session, Text.plain("test"));
        }
        assertThat(count(present, Material.DIAMOND)).isEqualTo(64);
        assertThat(droppedInWorld(Material.DIAMOND)).isEqualTo(6);
        assertThat(droppedInWorld(Material.DIAMOND_SWORD)).isEqualTo(1);
        assertThat(world.getEntitiesByClass(Item.class)).allSatisfy(item ->
                assertThat(item.getLocation().distance(feet)).isLessThan(2));
        assertThat(world.getEntitiesByClass(Item.class)).allMatch(item -> present.getUniqueId().equals(item.getOwner()));
        assertThat(session.getPlayerItems(away.getUniqueId()).get(0).getAmount()).isEqualTo(10);
        assertThat(store.rows).isEmpty();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"en,sqlite", "zh,sqlite", "en,json", "zh,json"})
    void bothOfflineReturnsSurviveARealFileReopenAndJoinExactlyOnce(String language, String backend,
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        com.ultikits.plugins.trade.testsupport.SharedSqliteDatabase database =
                com.ultikits.plugins.trade.testsupport.SharedSqliteDatabase.in(dir);
        java.util.function.Supplier<DataOperator<PendingStakeReturn>> open = "sqlite".equals(backend)
                ? () -> database.openAs(PendingStakeReturn.class)
                : () -> new com.ultikits.ultitools.interfaces.impl.data.json.SimpleJsonDataOperator<>(
                        dir.resolve("returns").toString(), PendingStakeReturn.class);
        DataOperator<PendingStakeReturn> writer = open.get();
        UltiTrade plugin = UltiTradeTestHelper.getField(service, "plugin");
        com.ultikits.plugins.trade.i18n.CatalogueText.install(service, language);
        UltiTradeTestHelper.setField(service, "pendingReturns", writer);
        TradeSession session = sessionWithStakes();
        present.disconnect();
        org.bukkit.OfflinePlayer offline = unavailableLocation("linkage");
        try (org.mockito.MockedStatic<org.bukkit.Bukkit> bukkit = org.mockito.Mockito.mockStatic(
                org.bukkit.Bukkit.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
            bukkit.when(() -> org.bukkit.Bukkit.getOfflinePlayer(away.getUniqueId())).thenReturn(offline);
            service.cancelTrade(session, Text.plain("test"));
        }
        // A normal stop flushes cached backends. The new operator reads real files, never old rows.
        if (writer instanceof com.ultikits.ultitools.interfaces.Cached) {
            ((com.ultikits.ultitools.interfaces.Cached) writer).flush();
        }
        TradeService restarted = new TradeService();
        for (String field : new String[] {"plugin", "config", "logService", "economy", "tradeText"}) {
            UltiTradeTestHelper.setField(restarted, field, UltiTradeTestHelper.getField(service, field));
        }
        UltiTradeTestHelper.setField(service, "pendingReturns", null);
        DataOperator<PendingStakeReturn> reopened = open.get();
        UltiTradeTestHelper.setField(restarted, "pendingReturns", reopened);
        UltiTradeTestHelper.setField(restarted, "returnWriter", (java.util.concurrent.Executor) Runnable::run);
        assertThat(reopened.getAll()).hasSize(2).extracting(PendingStakeReturn::getOwnerUuid)
                .containsExactlyInAnyOrder(present.getUniqueId().toString(), away.getUniqueId().toString());
        assertThat(reopened.getAll()).flatExtracting(row -> TradeService.deserializeStacks(row.getItems()))
                .containsExactlyInAnyOrder(new ItemStack(Material.EMERALD, 4),
                        new ItemStack(Material.DIAMOND, 10), namedSword());
        PlayerMock joined = saving(new PlayerMock(server, "Present", present.getUniqueId()));
        TradeListener listener = new TradeListener();
        UltiTradeTestHelper.setField(listener, "tradeService", restarted);
        listener.onPlayerJoin(new PlayerJoinEvent(joined, "joined"));
        PendingReturnJoins.finish(restarted, joined);
        assertThat(count(joined, Material.EMERALD)).isEqualTo(4);
        assertThat(count(joined, Material.DIAMOND)).isZero();
        assertThat(joined.nextMessage()).isEqualTo(org.bukkit.ChatColor.GREEN + ("en".equals(language)
                ? "Items kept for you from a trade have been returned to you."
                : "交易中为你保留的物品已发还给你。"));
        listener.onPlayerJoin(new PlayerJoinEvent(joined, "joined again"));
        PendingReturnJoins.finish(restarted, joined);
        listener.onPlayerJoin(new PlayerJoinEvent(saving(away), "partner joined"));
        PendingReturnJoins.finish(restarted, saving(away));
        assertThat(count(joined, Material.DIAMOND)).isZero();
        assertThat(count(away, Material.DIAMOND)).isEqualTo(10);
        assertThat(away.getInventory().getItem(away.getInventory().first(Material.DIAMOND_SWORD))).isEqualTo(namedSword());
        listener.onPlayerJoin(new PlayerJoinEvent(saving(away), "partner joined again"));
        PendingReturnJoins.finish(restarted, saving(away));
        assertThat(count(away, Material.DIAMOND)).isEqualTo(10);
        assertThat(joined.nextMessage()).isNull();
        if (reopened instanceof com.ultikits.ultitools.interfaces.Cached) {
            ((com.ultikits.ultitools.interfaces.Cached) reopened).flush();
        }
        assertThat(open.get().getAll()).isEmpty();
        assertThat(world.getEntitiesByClass(Item.class)).isEmpty();
    }

    @Test
    void aCommittedInitialSaveThatThrowsIsNotAlsoDroppedOrSavedTwice() throws Exception {
        store.failAfterCommit = true;
        TradeSession session = new TradeSession(present, away);
        session.setItem(away.getUniqueId(), 0, namedSword());
        service.cancelTrade(session, Text.plain("test"));
        service.cancelTrade(session, Text.plain("same source retried"));
        assertThat(store.rowsOf(away.getUniqueId())).hasSize(1);
        assertThat(savedStacksOf(away)).containsExactly(namedSword());
        assertThat(world.getEntitiesByClass(Item.class)).isEmpty();
        assertThat(present.getInventory().all(Material.DIAMOND_SWORD)).isEmpty();
    }

    @Test
    void unreadableCommittedOutcomeNeverHandsOutASecondCopy() throws Exception {
        store.failAfterCommit = true;
        store.unreadableAfterCommit = true;
        TradeSession session = new TradeSession(present, away);
        session.setItem(away.getUniqueId(), 0, namedSword());
        service.cancelTrade(session, Text.plain("test"));
        assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLING);
        assertThat(store.rows).hasSize(1);
        assertThat(world.getEntitiesByClass(Item.class)).isEmpty();
        assertThat(present.getInventory().all(Material.DIAMOND_SWORD)).isEmpty();
    }

    @ParameterizedTest(name = "Repeated timeout scan rather than /trade cancel: {0}")
    @ValueSource(booleans = {false, true})
    void unknownReturnDoesNotRepeatTheOtherOwnersDelivery(boolean timeoutScan) throws Exception {
        store.failAfterCommit = true;
        store.unreadableAfterCommit = true;
        TradeSession session = sessionWithStakes(30);
        UltiTrade plugin = UltiTradeTestHelper.getField(service, "plugin");
        TradeCommand command = new TradeCommand(com.ultikits.plugins.trade.i18n.CatalogueText.renderer("en"), service, logService);
        long expiry = System.nanoTime() + TimeUnit.SECONDS.toNanos(31);

        for (int attempt = 0; attempt < 3; attempt++) {
            if (timeoutScan) {
                service.cleanupExpiredTradeWindows(expiry + TimeUnit.SECONDS.toNanos(attempt));
            } else {
                catchThrowable(() -> command.cancel(present));
            }
        }

        assertThat(count(present, Material.EMERALD)).as("the online owner receives exactly one stake").isEqualTo(4);
        assertThat(count(present, Material.DIAMOND)).isZero();
        assertThat(world.getEntitiesByClass(Item.class)).isEmpty();
        assertThat(store.rowsOf(away.getUniqueId())).extracting(PendingStakeReturn::getId)
                .containsExactly(session.getSessionId() + "_" + away.getUniqueId());
        assertThat(session.snapshotStake(away.getUniqueId())).isEmpty();
        assertThat(TradeUnverifiedUnloadTest.heldItems(service, session, away.getUniqueId()))
                .containsExactlyInAnyOrder(new ItemStack(Material.DIAMOND, 10), namedSword());

        store.failAfterCommit = false;
        store.unreadable = false;
        server.getScheduler().performTicks(20);
        service.cleanupExpiredTradeWindows(expiry + TimeUnit.SECONDS.toNanos(30));
        PlayerMock joined = saving(away);
        PendingReturnJoins.join(service, joined);
        PendingReturnJoins.join(service, joined);
        service.shutdown();

        assertThat(count(present, Material.EMERALD)).isEqualTo(4);
        assertThat(count(joined, Material.DIAMOND)).isEqualTo(10);
        assertThat(new ArrayList<ItemStack>(joined.getInventory().all(Material.DIAMOND_SWORD).values()))
                .containsExactly(namedSword());
        assertThat(store.rows).isEmpty();
        assertThat(world.getEntitiesByClass(Item.class)).isEmpty();
    }

    @Test
    void shutdownOfAnUnreadableReturnLogsRecoverableItemDetails() throws Exception {
        TradeSession session = sessionWithStakes();
        String operation = session.getSessionId() + "_" + away.getUniqueId();
        store.unreadable = true;

        service.shutdown();

        assertThat(count(present, Material.EMERALD)).isEqualTo(4);
        assertThat(store.rows).isEmpty();
        assertThat(world.getEntitiesByClass(Item.class)).isEmpty();
        assertThat(mockingDetails(logger).getInvocations()).anySatisfy(invocation -> {
            assertThat(invocation.getMethod().getName()).isEqualTo("error");
            assertThat(java.util.Arrays.toString(invocation.getArguments()))
                    .contains(operation, away.getUniqueId().toString(), "Blade of the Away Player",
                            "staked, not traded");
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void emptyReadAfterAnUnknownWriteRequiresAnExclusiveStore(boolean local) throws Exception {
        UltiTradeTestHelper.setField(service, "localPendingStore", local);
        store.failAfterCommit = true;
        store.unreadableAfterCommit = true;
        TradeSession session = sessionWithStakes();
        service.cancelTrade(session, Text.plain("test"));

        assertThat(store.rowsOf(away.getUniqueId())).hasSize(1);
        assertThat(session.snapshotStake(away.getUniqueId())).isEmpty();
        assertThat(TradeUnverifiedUnloadTest.heldItems(service, session, away.getUniqueId())).hasSize(2);
        store.rows.clear();
        store.failAfterCommit = false;
        store.unreadable = false;
        PlayerMock joined = saving(away);
        server.addPlayer(joined);
        PendingReturnJoins.join(service, joined);
        assertThat(count(joined, Material.DIAMOND)).isZero();
        server.getScheduler().performTicks(20);
        service.cleanupExpiredTradeWindows();
        PendingReturnJoins.join(service, joined);
        service.shutdown();

        assertThat(store.attemptedOwners).containsExactly(away.getUniqueId().toString());
        assertThat(store.rows).isEmpty();
        assertThat(world.getEntitiesByClass(Item.class)).isEmpty();
        assertThat(count(present, Material.EMERALD)).isEqualTo(4);
        assertThat(count(joined, Material.DIAMOND)).isEqualTo(local ? 10 : 0);
    }

    @Test
    void joiningCannotClaimAnInTransitStakeUntilReadbackEvenWhenOtherRowsCanBeClaimed() throws Exception {
        TradeSession session = sessionWithStakes();
        store.failAfterCommit = true;
        store.unreadableAfterCommit = true;
        service.cancelTrade(session, Text.plain("test"));
        store.unreadable = false;
        store.failAfterCommit = false;

        PendingStakeReturn unrelated = new PendingStakeReturn();
        unrelated.setId("unrelated");
        unrelated.setOwnerUuid(away.getUniqueId().toString());
        unrelated.setItems(TradeService.serializeStacks(Collections.singletonList(new ItemStack(Material.IRON_INGOT, 2))));
        unrelated.setStackCount(1);
        store.insert(unrelated);
        PlayerMock joined = saving(away);
        server.addPlayer(joined);
        PendingReturnJoins.join(service, joined);

        assertThat(count(joined, Material.IRON_INGOT)).isEqualTo(2);
        assertThat(count(joined, Material.DIAMOND)).isZero();
        assertThat(session.snapshotStake(away.getUniqueId())).isEmpty();
        assertThat(TradeUnverifiedUnloadTest.heldItems(service, session, away.getUniqueId())).hasSize(2);
        assertThat(store.rows).hasSize(1);
        server.getScheduler().performTicks(20);
        service.cleanupExpiredTradeWindows();
        PendingReturnJoins.finish(service, joined);
        service.shutdown();

        assertThat(count(joined, Material.DIAMOND)).isEqualTo(10);
        assertThat(new ArrayList<ItemStack>(joined.getInventory().all(Material.DIAMOND_SWORD).values()))
                .containsExactly(namedSword());
        assertThat(session.snapshotStake(away.getUniqueId())).isEmpty();
        assertThat(count(present, Material.EMERALD)).isEqualTo(4);
        assertThat(store.rows).isEmpty();
    }

    @Test
    void unreadableStorageUsesSharedBackoffAndResetsAfterRecovery() throws Exception {
        TradeSession session = sessionWithStakes();
        store.unreadable = true;
        service.cancelTrade(session, Text.plain("test"));
        TradeSession other = new TradeSession(present, away);
        other.setItem(away.getUniqueId(), 0, namedSword());
        service.cancelTrade(other, Text.plain("test"));
        int previous = store.reads;

        for (int delay : new int[] {20, 40, 80, 160, 320, 320}) {
            for (int passed = 0; passed < delay; passed++) {
                service.cleanupExpiredTradeWindows();
                server.getScheduler().performOneTick();
            }
            assertThat(store.reads).isEqualTo(previous);
            service.cleanupExpiredTradeWindows();
            assertThat(store.reads).isEqualTo(++previous);
        }

        store.unreadable = false;
        server.getScheduler().performTicks(320);
        service.cleanupExpiredTradeWindows();
        assertThat(store.rowsOf(away.getUniqueId())).hasSize(2);
        assertThat(count(present, Material.EMERALD)).isEqualTo(4);

        store.unreadable = true;
        TradeSession later = new TradeSession(present, away);
        later.setItem(away.getUniqueId(), 0, namedSword());
        service.cancelTrade(later, Text.plain("test"));
        previous = store.reads;
        server.getScheduler().performTicks(19);
        service.cleanupExpiredTradeWindows();
        assertThat(store.reads).isEqualTo(previous);
        server.getScheduler().performOneTick();
        service.cleanupExpiredTradeWindows();
        assertThat(store.reads).isEqualTo(previous + 1);
    }

    @Test
    void conflictingStoredOutcomeIsNotASecondHandOut() throws Exception {
        TradeSession session = new TradeSession(present, away);
        session.setItem(away.getUniqueId(), 0, namedSword());
        PendingStakeReturn conflicting = new PendingStakeReturn();
        conflicting.setId(session.getSessionId() + "_" + away.getUniqueId());
        conflicting.setOwnerUuid(UUID.randomUUID().toString());
        conflicting.setItems(TradeService.serializeStacks(Collections.singletonList(namedSword())));
        store.insert(conflicting);
        service.cancelTrade(session, Text.plain("test"));
        service.cancelTrade(session, Text.plain("retry"));
        assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLING);
        assertThat(session.snapshotStake(away.getUniqueId())).isEmpty();
        assertThat(TradeUnverifiedUnloadTest.heldItems(service, session, away.getUniqueId())).containsExactly(namedSword());
        assertThat(store.rows).hasSize(1);
        assertThat(world.getEntitiesByClass(Item.class)).isEmpty();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
            "en,The other trader's staked items could not be saved for them and their location is unavailable; the items have been returned to you.",
            "zh,无法为对方保存押物且无法取得其位置；其押入的物品已返还给你。"})
    void immediateRedirectUsesTheLiteralLanguageMessage(String language, String expected) throws Exception {
        store.failOwner = away.getUniqueId();
        UltiTrade plugin = UltiTradeTestHelper.getField(service, "plugin");
        com.ultikits.plugins.trade.i18n.CatalogueText.install(service, language);
        org.bukkit.OfflinePlayer offline = unavailableLocation("null");
        try (org.mockito.MockedStatic<org.bukkit.Bukkit> bukkit = org.mockito.Mockito.mockStatic(
                org.bukkit.Bukkit.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
            bukkit.when(() -> org.bukkit.Bukkit.getOfflinePlayer(away.getUniqueId())).thenReturn(offline);
            service.cancelTrade(sessionWithStakes(), Text.plain("test"));
        }
        List<String> messages = new ArrayList<>();
        String message;
        while ((message = present.nextMessage()) != null) {
            messages.add(message);
        }
        assertThat(messages).contains(org.bukkit.ChatColor.YELLOW + expected);
    }

    @Test
    void sourceContainsNoSyntheticSpawnFallback() throws Exception {
        java.nio.file.Path root = java.nio.file.Paths.get("src/main/java");
        try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(root)) {
            for (java.nio.file.Path file : (Iterable<java.nio.file.Path>) files
                    .filter(path -> path.toString().endsWith(".java"))::iterator) {
                assertThat(new String(java.nio.file.Files.readAllBytes(file), java.nio.charset.StandardCharsets.UTF_8))
                        .as(file.toString()).doesNotContain("getSpawnLocation(");
            }
        }
        // Behavioral overflow tests above are the positive control: actual player-location drops remain.
    }

    @Test
    void unavailableLocationAndFailedStoreNeverUseASyntheticSpawn() throws Exception {
        store.failInsert = true;
        org.bukkit.OfflinePlayer offline = unavailableLocation("linkage");
        try (org.mockito.MockedStatic<org.bukkit.Bukkit> bukkit = org.mockito.Mockito.mockStatic(
                org.bukkit.Bukkit.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
            bukkit.when(() -> org.bukkit.Bukkit.getOfflinePlayer(away.getUniqueId())).thenReturn(offline);
            bukkit.when(org.bukkit.Bukkit::getWorlds).thenThrow(new AssertionError("no first world is needed"));
            service.cancelTrade(sessionWithStakes(), Text.plain("test"));
        }
        assertThat(count(present, Material.DIAMOND)).isEqualTo(10);
        assertThat(world.getEntitiesByClass(Item.class)).isEmpty();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void ownerSaveFailureRedirectsAndLogsOwnerRecipientAndItems(boolean online) throws Exception {
        store.failOwner = away.getUniqueId();
        TradeSession session = sessionWithStakes();
        if (!online) present.disconnect();
        org.bukkit.OfflinePlayer offline = unavailableLocation("linkage");
        try (org.mockito.MockedStatic<org.bukkit.Bukkit> bukkit = org.mockito.Mockito.mockStatic(
                org.bukkit.Bukkit.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
            bukkit.when(() -> org.bukkit.Bukkit.getOfflinePlayer(away.getUniqueId())).thenReturn(offline);
            service.cancelTrade(session, Text.plain("test"));
        }
        assertThat(store.attemptedOwners).contains(away.getUniqueId().toString());
        assertThat(store.rowsOf(away.getUniqueId())).isEmpty();
        verify(logger).warn(argThat((String line) -> line.contains(away.getUniqueId().toString())
                && line.contains(present.getUniqueId().toString())
                && line.contains("DIAMOND x10") && line.contains("DIAMOND_SWORD x1")));
        if (!online) {
            assertThat(savedStacksOf(present)).containsExactlyInAnyOrder(new ItemStack(Material.EMERALD, 4),
                    new ItemStack(Material.DIAMOND, 10), namedSword());
            PendingReturnJoins.join(service, saving(present));
            PendingReturnJoins.join(service, saving(present));
        }
        assertThat(count(present, Material.DIAMOND)).isEqualTo(10);
        assertThat(present.getInventory().getItem(present.getInventory().first(Material.DIAMOND_SWORD))).isEqualTo(namedSword());
        assertThat(world.getEntitiesByClass(Item.class)).isEmpty();
    }

    @Test
    void failedOfflineRecipientSaveNamesItemsAndBothPlayers() throws Exception {
        store.failOwner = away.getUniqueId();
        TradeSession session = new TradeSession(present, away);
        session.setItem(away.getUniqueId(), 0, namedSword());
        present.disconnect();
        store.failInsert = true;
        org.bukkit.OfflinePlayer offline = unavailableLocation("null");
        try (org.mockito.MockedStatic<org.bukkit.Bukkit> bukkit = org.mockito.Mockito.mockStatic(
                org.bukkit.Bukkit.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
            bukkit.when(() -> org.bukkit.Bukkit.getOfflinePlayer(away.getUniqueId())).thenReturn(offline);
            service.cancelTrade(session, Text.plain("test"));
            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLING);
            service.shutdown();
        }
        verify(logger).error(org.mockito.ArgumentMatchers.<Throwable>isNull(), argThat((String line) -> line.contains("DIAMOND_SWORD x1")
                && line.contains(away.getUniqueId().toString()) && line.contains(present.getUniqueId().toString())));
        assertThat(world.getEntitiesByClass(Item.class)).isEmpty();
    }

    // ==================== The join-time hand-over (maintainer answers 2026-09-24, amended 2026-09-25) ====================
    //
    // The hand-over touches two stores that cannot be committed together: the pending-returns table
    // and the player's data file. Since UltiKits/UltiTrade#55 (maintainer decision of 2026-10-04) a join
    // claims the entry in the table first and only then hands the items over, accepting that a crash
    // between the claim and the player save loses that hand-over. The tests model the data file the way
    // the server writes it: at Player#saveData the inventory is written, and a crash rolls the player
    // back to the last such write. A crash is a SimulatedCrash (an Error, so no catch in production code
    // can mistake it for a storage failure) thrown from a store or save hook.

    /** A process death at a chosen point; nothing after it runs. */
    static final class SimulatedCrash extends Error {
        private static final long serialVersionUID = 1L;
    }

    /** The player's data file as the server last wrote it. */
    private ItemStack[] savedContents;

    /** {@code player}, whose saveData writes the file above; the hooks run before and after the write. */
    private PlayerMock saving(PlayerMock player, Runnable beforeSave, Runnable afterSave) {
        PlayerMock spy = org.mockito.Mockito.spy(player);
        org.mockito.Mockito.doAnswer(inv -> {
            beforeSave.run();
            savedContents = copy(spy.getInventory().getContents());
            afterSave.run();
            return null;
        }).when(spy).saveData();
        return spy;
    }

    private PlayerMock saving(PlayerMock player) {
        return saving(player, () -> { }, () -> { });
    }

    private static ItemStack[] copy(ItemStack[] contents) {
        ItemStack[] out = new ItemStack[contents.length];
        for (int i = 0; i < contents.length; i++) {
            out[i] = contents[i] == null ? null : contents[i].clone();
        }
        return out;
    }

    private int count(ItemStack[] contents, Material material) {
        int n = 0;
        for (ItemStack item : contents) {
            if (item != null && item.getType() == material) {
                n += item.getAmount();
            }
        }
        return n;
    }

    /** How many of {@code material} the table lists for the away player, as the next join reads it. */
    private int countListed(Material material) {
        int n = 0;
        for (PendingStakeReturn row : store.rowsOf(away.getUniqueId())) {
            if (row.getItems() == null || row.getItems().isEmpty()) {
                continue;
            }
            for (ItemStack item : TradeService.deserializeStacks(row.getItems())) {
                if (item.getType() == material) {
                    n += item.getAmount();
                }
            }
        }
        return n;
    }

    /** Fill every slot but {@code free} with dirt (MockBukkit's addItem also fills armour slots). */
    private void fillAllBut(PlayerMock player, int... free) {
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

    private int droppedInWorld(Material material) {
        int n = 0;
        for (Item item : world.getEntitiesByClass(Item.class)) {
            if (item.getItemStack().getType() == material) {
                n += item.getItemStack().getAmount();
            }
        }
        return n;
    }

    @Test
    @DisplayName("The next join hands the stake over, metadata intact, and empties the list; a second join delivers nothing")
    void joinDeliversOnceWithMetadata() throws Exception {
        service.completeTrade(sessionWithStakes());
        server.addPlayer(away);
        PlayerMock joined = saving(away);

        PendingReturnJoins.join(service, joined);

        assertThat(count(joined, Material.DIAMOND)).isEqualTo(10);
        ItemStack sword = joined.getInventory().getItem(joined.getInventory().first(Material.DIAMOND_SWORD));
        assertThat(sword).as("name, lore and enchantment survive the round trip").isEqualTo(namedSword());
        assertThat(countListed(Material.DIAMOND) + countListed(Material.DIAMOND_SWORD))
                .as("the list, as the next join reads it, is empty").isZero();
        assertThat(away.nextMessage()).contains("returned to you");

        PendingReturnJoins.join(service, joined);

        assertThat(count(joined, Material.DIAMOND)).as("a second join delivers nothing").isEqualTo(10);
        assertThat(joined.getInventory().all(Material.DIAMOND_SWORD)).hasSize(1);
        assertThat(store.rowsOf(away.getUniqueId())).as("and settles the entry away").isEmpty();
    }

    @Test
    @DisplayName("The join listener hands the stake over")
    void joinListenerDelivers() throws Exception {
        service.completeTrade(sessionWithStakes());
        server.addPlayer(away);
        PlayerMock joined = saving(away);
        TradeListener listener = new TradeListener();
        UltiTradeTestHelper.setField(listener, "tradeService", service);

        listener.onPlayerJoin(new PlayerJoinEvent(joined, "joined"));
        PendingReturnJoins.finish(service, joined);

        assertThat(count(joined, Material.DIAMOND)).isEqualTo(10);
        assertThat(countListed(Material.DIAMOND)).isZero();
    }

    @Test
    @DisplayName("A full inventory: nothing is dropped, the whole stake stays in the list, the player is told (amended answer 2026-09-25)")
    void fullInventoryKeepsTheStakeInTheList() throws Exception {
        service.completeTrade(sessionWithStakes());
        server.addPlayer(away);
        fillAllBut(away);
        PlayerMock joined = saving(away);

        PendingReturnJoins.join(service, joined);

        assertThat(droppedInWorld(Material.DIAMOND)).as("nothing is dropped").isZero();
        assertThat(countListed(Material.DIAMOND)).as("the diamonds are still listed").isEqualTo(10);
        assertThat(countListed(Material.DIAMOND_SWORD)).isEqualTo(1);
        assertThat(away.nextMessage()).contains("11").contains("rejoin");
    }

    @Test
    @DisplayName("Only what fits is handed over; the rest stays listed and arrives at a later join with space")
    void partialDeliveryKeepsTheRest() throws Exception {
        service.completeTrade(sessionWithStakes());
        server.addPlayer(away);
        fillAllBut(away, 5);
        away.getInventory().setItem(5, new ItemStack(Material.DIAMOND, 60));
        PlayerMock joined = saving(away);

        PendingReturnJoins.join(service, joined);

        assertThat(count(joined, Material.DIAMOND)).as("4 diamonds topped the stack up to 64").isEqualTo(64);
        assertThat(droppedInWorld(Material.DIAMOND)).as("nothing is dropped").isZero();
        assertThat(countListed(Material.DIAMOND)).as("6 diamonds stay listed").isEqualTo(6);
        assertThat(countListed(Material.DIAMOND_SWORD)).isEqualTo(1);
        assertThat(savedContents).as("the player was saved holding what was handed over").isNotNull();
        assertThat(count(savedContents, Material.DIAMOND)).isEqualTo(64);
        assertThat(away.nextMessage()).contains("7");

        for (int i = 9; i < 20; i++) {
            joined.getInventory().setItem(i, null);
        }
        PendingReturnJoins.join(service, joined);

        assertThat(count(joined, Material.DIAMOND)).as("the rest arrived, once").isEqualTo(70);
        assertThat(joined.getInventory().all(Material.DIAMOND_SWORD)).hasSize(1);
        PendingReturnJoins.join(service, joined);
        assertThat(count(joined, Material.DIAMOND)).as("a further join hands nothing over again").isEqualTo(70);
        assertThat(store.rowsOf(away.getUniqueId())).isEmpty();
    }

    /**
     * A crash at each point of a hand-over, for a stake that only partly fits and for one that fits
     * entirely (maintainer decision of 2026-10-04, "UltiTrade pending-return crash reconciliation"): the
     * claim marks the entry CLAIMED in one transaction, and the entry is removed only after the player's
     * data save returned. Before the claim commits nothing is held and the next join hands the stake over;
     * from the claim until the removal the handed part is held -- never handed over by a join, listed for
     * the operator -- while the part that did not fit stays an unclaimed entry; after the removal nothing
     * is held. No item is ever handed over twice. The same points run against the real SQLite operator in
     * {@code TradePendingReturnClaimStateTest}.
     */
    @org.junit.jupiter.params.ParameterizedTest(name = "{0}")
    @org.junit.jupiter.params.provider.ValueSource(strings = {
            "partial/before-claim", "partial/before-save", "partial/after-save", "partial/after-confirm",
            "full/before-claim", "full/before-save", "full/after-save", "full/after-confirm"})
    @DisplayName("A crash at any point never hands an item over twice; a claimed, unconfirmed hand-over is held for the operator")
    void crashAtAnyPointNeverDuplicatesAndHoldsWhatWasClaimed(String scenario) throws Exception {
        String shape = scenario.substring(0, scenario.indexOf('/'));
        String point = scenario.substring(scenario.indexOf('/') + 1);
        service.completeTrade(sessionWithStakes());
        server.addPlayer(away);
        if (shape.equals("partial")) {
            fillAllBut(away, 0); // room for the diamonds only; the sword stays listed
        }
        savedContents = copy(away.getInventory().getContents());
        Runnable crash = () -> {
            throw new SimulatedCrash();
        };
        final int[] updates = {0};
        store.beforeUpdate = () -> {
            updates[0]++;
            // update 1 is the claim, update 2 the confirm
            if ((updates[0] == 1 && point.equals("before-claim")) || (updates[0] == 2 && point.equals("after-save"))) {
                crash.run();
            }
        };
        store.afterUpdate = () -> {
            if (updates[0] == 2 && point.equals("after-confirm")) {
                crash.run();
            }
        };
        PlayerMock joined = saving(away,
                () -> { if (point.equals("before-save")) crash.run(); },
                () -> { });

        try {
            PendingReturnJoins.join(service, joined);
        } catch (SimulatedCrash expected) {
            // the process died here
        }

        boolean held = point.equals("before-save") || point.equals("after-save");
        assertThat(service.heldClaims()).as("held only between the claim and the confirm").hasSize(held ? 1 : 0);
        int inFile = count(savedContents, Material.DIAMOND);
        assertThat(inFile + countListed(Material.DIAMOND)).as("never in both the file and the list")
                .isLessThanOrEqualTo(10);

        store.beforeUpdate = () -> { };
        store.afterUpdate = () -> { };
        PlayerMock restarted = new PlayerMock(server, "Away", away.getUniqueId());
        restarted.getInventory().setContents(copy(savedContents));
        restarted.getInventory().remove(Material.DIRT); // room for the rest
        PlayerMock rejoined = saving(restarted);

        PendingReturnJoins.join(service, rejoined);
        PendingReturnJoins.join(service, rejoined);

        int expectedDiamonds = point.equals("before-save") ? 0 : 10; // held and not in the file: the operator decides
        assertThat(count(rejoined, Material.DIAMOND)).as("never more than the stake").isEqualTo(expectedDiamonds);
        // The sword: claimed with the diamonds when everything fitted (then in the file once saved, or held
        // and in neither place when the crash came before the save); otherwise an unclaimed entry handed over now.
        boolean swordNowhere = point.equals("before-save") && shape.equals("full");
        assertThat(rejoined.getInventory().all(Material.DIAMOND_SWORD)).hasSize(swordNowhere ? 0 : 1);
        assertThat(service.heldClaims()).hasSize(held ? 1 : 0);
    }

    @Test
    @DisplayName("An entry whose claim fails is not handed over, and is handed over once at a later join")
    void markFailureDeliversNothingThenOnce() throws Exception {
        service.completeTrade(sessionWithStakes());
        server.addPlayer(away);
        away.getInventory().setItem(3, new ItemStack(Material.DIAMOND, 5));
        PlayerMock joined = saving(away);
        store.failUpdate = true;

        PendingReturnJoins.join(service, joined);

        assertThat(count(joined, Material.DIAMOND)).as("nothing handed over while the entry cannot be marked; the player's own 5 stay").isEqualTo(5);
        assertThat(countListed(Material.DIAMOND)).isEqualTo(10);
        verify(logger).error(any(Throwable.class), argThat((String s) -> s.contains("Away") && s.contains("tried again")));
        assertThat(away.nextMessage()).as("a storage failure is not reported as a full inventory")
                .contains("could not be handed over right now").doesNotContain("did not fit");

        store.failUpdate = false;
        PendingReturnJoins.join(service, joined);
        PendingReturnJoins.join(service, joined);

        assertThat(count(joined, Material.DIAMOND)).as("delivered exactly once").isEqualTo(15);
    }

    @Test
    @DisplayName("An entry whose row is deleted between the join's read and its claim is not handed over, and nothing arrives later (UltiKits/UltiTrade#53, #55)")
    void entryDeletedBeforeItsMarkIsNotHandedOver() throws Exception {
        service.completeTrade(sessionWithStakes());
        server.addPlayer(away);
        away.getInventory().setItem(3, new ItemStack(Material.DIAMOND, 5));
        PlayerMock joined = saving(away);
        // Another writer (an administrator, or a second server on the same database) removes the entry
        // after the join has read it and before the join's first write to it.
        store.beforeUpdate = () -> store.rows.clear();

        PendingReturnJoins.join(service, joined);

        assertThat(count(joined, Material.DIAMOND)).as("nothing is handed over for an entry the list no longer holds; the player's own 5 stay").isEqualTo(5);
        assertThat(joined.getInventory().all(Material.DIAMOND_SWORD)).as("nor the sword").isEmpty();
        verify(logger).warn(argThat((String s) -> s.contains("Away") && s.contains("nothing from it was handed over")));

        store.beforeUpdate = () -> { };
        PendingReturnJoins.join(service, joined);

        assertThat(count(joined, Material.DIAMOND)).as("a later join finds nothing to deliver").isEqualTo(5);
    }

    @Test
    @DisplayName("A hand-over whose confirming removal fails stays held: a later join hands nothing over again, and the operator sees it")
    void confirmFailureLeavesTheEntryHeld() throws Exception {
        service.completeTrade(sessionWithStakes());
        server.addPlayer(away);
        PlayerMock joined = saving(away);
        final int[] updates = {0};
        store.beforeUpdate = () -> {
            if (++updates[0] == 2) { // update 1 is the claim, update 2 the confirm
                throw new IllegalStateException("simulated confirm failure");
            }
        };

        PendingReturnJoins.join(service, joined);

        assertThat(count(joined, Material.DIAMOND)).isEqualTo(10);
        assertThat(service.heldClaims()).as("the claimed entry stays, held").hasSize(1);
        verify(logger).warn(any(Throwable.class), argThat((String s) -> s.contains("Away")));

        store.beforeUpdate = () -> { };
        PendingReturnJoins.join(service, joined);

        assertThat(count(joined, Material.DIAMOND)).as("not handed over twice").isEqualTo(10);
        assertThat(joined.getInventory().all(Material.DIAMOND_SWORD)).hasSize(1);
        assertThat(service.heldClaims()).hasSize(1);
    }

    // ==================== Upgrade from the delivery-token protocol (Codex run 2 on UltiKits/UltiTrade#56) ====================

    private static final org.bukkit.NamespacedKey LEGACY_DELIVERIES =
            org.bukkit.NamespacedKey.fromString("ultitrade:pending_return_deliveries");

    /**
     * The state an earlier build leaves after a hand-over at the player's previous join: the entry still
     * lists the whole stake, carries a token and the part that stays listed; the player's saved data
     * holds the token (if {@code reachedDisk}) and the handed-over items.
     */
    private PendingStakeReturn legacyMarkedEntry(String afterDelivery, boolean reachedDisk) throws Exception {
        service.completeTrade(sessionWithStakes());
        PendingStakeReturn row = store.rows.get(0);
        row.setDeliveryToken("legacy-token");
        row.setAfterDelivery(afterDelivery);
        if (reachedDisk) {
            away.getPersistentDataContainer().set(LEGACY_DELIVERIES,
                    org.bukkit.persistence.PersistentDataType.STRING, "legacy-token");
        }
        return row;
    }

    @Test
    @DisplayName("Upgrade: an entry an earlier build handed over whole, whose token is in the player's data, is not handed over again")
    void legacyEntryHandedOverWholeIsNotHandedOverAgain() throws Exception {
        legacyMarkedEntry("", true);
        server.addPlayer(away);
        PlayerMock joined = saving(away);

        PendingReturnJoins.join(service, joined);
        PendingReturnJoins.join(service, joined);

        assertThat(count(joined, Material.DIAMOND)).as("the earlier build already handed these over").isZero();
        assertThat(joined.getInventory().all(Material.DIAMOND_SWORD)).isEmpty();
        assertThat(store.rowsOf(away.getUniqueId())).isEmpty();
        assertThat(joined.getPersistentDataContainer().has(LEGACY_DELIVERIES)).as("the old marker is cleared").isFalse();
    }

    @Test
    @DisplayName("Upgrade: an entry an earlier build handed over in part hands over only the part that stayed listed")
    void legacyEntryHandedOverInPartHandsOverOnlyTheRest() throws Exception {
        String swordOnly = TradeService.serializeStacks(java.util.Collections.singletonList(namedSword()));
        legacyMarkedEntry(swordOnly, true);
        server.addPlayer(away);
        PlayerMock joined = saving(away);

        PendingReturnJoins.join(service, joined);
        PendingReturnJoins.join(service, joined);

        assertThat(count(joined, Material.DIAMOND)).as("the diamonds were handed over by the earlier build").isZero();
        assertThat(joined.getInventory().all(Material.DIAMOND_SWORD)).as("the sword, once").hasSize(1);
        assertThat(store.rowsOf(away.getUniqueId())).isEmpty();
    }

    @Test
    @DisplayName("Upgrade: an entry whose earlier hand-over never reached the player's data is handed over once")
    void legacyEntryNotOnDiskIsHandedOverOnce() throws Exception {
        legacyMarkedEntry("", false);
        server.addPlayer(away);
        PlayerMock joined = saving(away);

        PendingReturnJoins.join(service, joined);
        PendingReturnJoins.join(service, joined);

        assertThat(count(joined, Material.DIAMOND)).isEqualTo(10);
        assertThat(joined.getInventory().all(Material.DIAMOND_SWORD)).hasSize(1);
        assertThat(store.rowsOf(away.getUniqueId())).isEmpty();
    }

    @Test
    @DisplayName("An unreadable entry is kept and reported; a readable one beside it is still handed over")
    void unreadableEntryIsKept() throws Exception {
        service.completeTrade(sessionWithStakes());
        PendingStakeReturn broken = new PendingStakeReturn();
        broken.setOwnerUuid(away.getUniqueId().toString());
        broken.setItems("items: [");
        store.insert(broken);
        server.addPlayer(away);
        PlayerMock joined = saving(away);

        PendingReturnJoins.join(service, joined);

        assertThat(count(joined, Material.DIAMOND)).isEqualTo(10);
        PendingReturnJoins.join(service, joined);
        assertThat(store.rowsOf(away.getUniqueId())).as("only the unreadable entry remains").containsExactly(broken);
        verify(logger, org.mockito.Mockito.atLeastOnce()).error(any(Throwable.class), argThat((String s) -> s.contains(broken.getId())));
    }

    @Test
    @DisplayName("The stacks column holds more than MySQL's TEXT limit of 65,535 bytes")
    void stacksColumnIsLongText() throws Exception {
        com.ultikits.ultitools.annotations.Column column = PendingStakeReturn.class.getDeclaredField("items")
                .getAnnotation(com.ultikits.ultitools.annotations.Column.class);
        // The framework writes the declared type into CREATE TABLE verbatim; a stake of written books
        // or filled shulker boxes serialises well past 64 KiB, and on MySQL a TEXT column would refuse
        // it (strict mode, so the stake falls to the ground) or truncate it (so it can never be read).
        assertThat(column.type()).isEqualTo("LONGTEXT");
    }

    /** Stores exactly what it is given; can be told to fail inserts or deletes. */
    /**
     * Stores copies of what it is given (a caller mutating its own object changes nothing stored until
     * it writes again), like a database; can be told to fail, and runs hooks around updates.
     */
    static final class InMemoryPendingReturns implements DataOperator<PendingStakeReturn> {
        final List<PendingStakeReturn> rows = new ArrayList<>();
        boolean failInsert;
        UUID failOwner;
        final List<String> attemptedOwners = new ArrayList<>();
        boolean failAfterCommit;
        boolean unreadableAfterCommit;
        boolean unreadable;
        int reads;
        boolean failDelete;
        boolean failUpdate;
        Runnable beforeUpdate = () -> { };
        Runnable afterUpdate = () -> { };
        Runnable beforeDelete = () -> { };
        Runnable afterDelete = () -> { };
        private int nextId = 1;

        static PendingStakeReturn copyOf(PendingStakeReturn row) {
            PendingStakeReturn c = new PendingStakeReturn();
            c.setId(row.getId());
            c.setOwnerUuid(row.getOwnerUuid());
            c.setItems(row.getItems());
            c.setStackCount(row.getStackCount());
            c.setCreatedAt(row.getCreatedAt());
            c.setDeliveryToken(row.getDeliveryToken());
            c.setAfterDelivery(row.getAfterDelivery());
            return c;
        }

        List<PendingStakeReturn> rowsOf(UUID owner) {
            List<PendingStakeReturn> out = new ArrayList<>();
            for (PendingStakeReturn row : rows) {
                if (owner.toString().equals(row.getOwnerUuid())) {
                    out.add(copyOf(row));
                }
            }
            return out;
        }

        @Override
        public void insert(PendingStakeReturn entity) {
            attemptedOwners.add(entity.getOwnerUuid());
            if (failInsert || entity.getOwnerUuid().equals(String.valueOf(failOwner))) {
                throw new IllegalStateException("simulated storage failure");
            }
            if (entity.getId() == null) {
                entity.setId(String.valueOf(nextId++));
            }
            if (getById(entity.getId()) != null) {
                throw new IllegalStateException("duplicate primary key");
            }
            rows.add(copyOf(entity));
        }

        @Override
        public List<PendingStakeReturn> getAll(WhereCondition... conditions) {
            List<PendingStakeReturn> out = new ArrayList<>();
            for (PendingStakeReturn row : rows) {
                out.add(copyOf(row));
            }
            for (WhereCondition c : conditions) {
                if (!"owner_uuid".equals(c.getColumn())) {
                    throw new UnsupportedOperationException("unexpected column " + c.getColumn());
                }
                out.removeIf(row -> !String.valueOf(c.getValue()).equals(row.getOwnerUuid()));
            }
            return out;
        }

        @Override
        public void delById(Object id) {
            beforeDelete.run();
            if (failDelete) {
                throw new IllegalStateException("simulated delete failure");
            }
            rows.removeIf(row -> row.getId().equals(id));
            afterDelete.run();
        }

        /** A database transaction: everything written inside it is undone if it does not return normally. */
        @Override
        public <R> R transaction(java.util.concurrent.Callable<R> action) throws Exception {
            List<PendingStakeReturn> snapshot = new ArrayList<>();
            for (PendingStakeReturn row : rows) {
                snapshot.add(copyOf(row));
            }
            int idBefore = nextId;
            R result;
            try {
                result = action.call();
            } catch (Throwable t) {
                rows.clear();
                rows.addAll(snapshot);
                nextId = idBefore;
                throw t;
            }
            if (failAfterCommit) {
                unreadable = unreadableAfterCommit;
                throw new IllegalStateException("committed, then connection lost");
            }
            return result;
        }

        @Override
        public void update(PendingStakeReturn entity) {
            beforeUpdate.run();
            if (failUpdate) {
                throw new IllegalStateException("simulated update failure");
            }
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i).getId().equals(entity.getId())) {
                    rows.set(i, copyOf(entity));
                }
            }
            afterUpdate.run();
        }

        /**
         * The framework's counted update (6.3.0): writes {@code entity} over the stored row with its id and
         * returns how many rows that was -- {@code 0} when none has it, as the real backends do since
         * UltiTools-Reborn#558, so a row deleted between a read and this write is visible to the caller
         * (UltiKits/UltiTrade#53).
         */
        @Override
        public int updateCounted(PendingStakeReturn entity) {
            beforeUpdate.run();
            if (failUpdate) {
                throw new IllegalStateException("simulated update failure");
            }
            int written = 0;
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i).getId().equals(entity.getId())) {
                    rows.set(i, copyOf(entity));
                    written++;
                }
            }
            afterUpdate.run();
            return written;
        }

        /**
         * The framework's conditional update (6.3.0, UltiTools-Reborn#543): writes {@code entity} over the
         * stored row with its id only while that row still holds every expected value, in one step, and
         * reports whether it did. Only {@code items} and {@code delivery_token} are compared, the columns the
         * module conditions on.
         */
        @Override
        public boolean updateIf(PendingStakeReturn entity, WhereCondition... expected) {
            beforeUpdate.run();
            if (failUpdate) {
                throw new IllegalStateException("simulated update failure");
            }
            boolean written = false;
            for (int i = 0; i < rows.size(); i++) {
                PendingStakeReturn row = rows.get(i);
                if (!row.getId().equals(entity.getId())) {
                    continue;
                }
                boolean matches = true;
                for (WhereCondition c : expected) {
                    if ("items".equals(c.getColumn())) {
                        matches &= String.valueOf(c.getValue()).equals(row.getItems());
                    } else if ("delivery_token".equals(c.getColumn())) {
                        matches &= String.valueOf(c.getValue()).equals(row.getDeliveryToken());
                    } else {
                        throw new UnsupportedOperationException("unexpected column " + c.getColumn());
                    }
                }
                if (matches) {
                    rows.set(i, copyOf(entity));
                    written = true;
                }
            }
            afterUpdate.run();
            return written;
        }

        @Override
        public List<PendingStakeReturn> getAll() {
            return getAll(new WhereCondition[0]);
        }

        @Override
        public boolean exist(PendingStakeReturn entity) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean exist(WhereCondition... conditions) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PendingStakeReturn getById(Object id) {
            reads++;
            if (unreadable) {
                throw new IllegalStateException("readback unavailable");
            }
            for (PendingStakeReturn row : rows) {
                if (row.getId().equals(id)) {
                    return copyOf(row);
                }
            }
            return null;
        }

        @Override
        public List<PendingStakeReturn> getLike(String column, String value, LikeType type) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<PendingStakeReturn> page(int page, int size, WhereCondition... conditions) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void del(WhereCondition... conditions) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void update(String column, Object value, Object id) {
            throw new UnsupportedOperationException();
        }
    }
}
