package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.UltiTrade;
import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.entity.PendingStakeReturn;
import com.ultikits.plugins.trade.entity.TradeSession;
import com.ultikits.plugins.trade.gui.TradeGUI;
import com.ultikits.ultitools.UltiTools;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.manager.PluginManager;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.time.TestTime;
import org.bukkit.Material;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.mock;

/**
 * Items that do not fit and that another plugin does not let drop (UltiKits/UltiTrade#156): they go to the list of
 * saved returns, and no item is both handed over and listed.
 */
@UltiToolsTest(UltiTrade.class)
@DisplayName("A refused drop is kept as a saved return (UltiTrade#156)")
class TradeRefusedDropTest {
    private static final int OFFER = 7;

    @TempDir
    Path dir;

    private final Listener veto = new Veto();
    private PluginManager manager;
    private UltiToolsPlugin module;
    private TradeService trades;
    private DataOperator<PendingStakeReturn> store;
    private TestTime time;
    private PlayerMock owner;
    private PlayerMock partner;
    private TradeSession trade;
    /** Whether the database refuses the writes of returns, and those of the escrow rows. */
    private volatile boolean returnsRefused;
    private volatile boolean stakesRefused;

    public static final class Veto implements Listener {
        @EventHandler
        public void onSpawn(ItemSpawnEvent event) {
            event.setCancelled(true);
        }
    }

    @AfterEach
    void allowDrops() {
        HandlerList.unregisterAll(veto);
    }

    @Test
    void aCancelledTradeKeepsTheRefusedItemsAndHandsThemOverOnce(ServerMock server) throws Exception {
        openTrade(server);
        fill(owner);
        refuseDrops(server);

        trades.cancelTrade(partner);
        run();

        assertThat(emeralds(owner)).isZero();
        assertThat(onTheGround()).isZero();
        assertKept(owner, OFFER);
        assertThat(messages(owner)).anyMatch(line -> line.contains(OFFER + " item(s)") || line.contains(OFFER + " 个物品"));

        owner.getInventory().setItem(0, null);
        PendingReturnJoins.join(trades, owner);
        PendingReturnJoins.join(trades, owner);
        assertThat(emeralds(owner)).isEqualTo(OFFER);
        assertThat(rows(owner)).isEmpty();
    }

    @Test
    void aCompletedTradeKeepsTheRefusedItemsForTheBuyer(ServerMock server) throws Exception {
        openTrade(server);
        fill(partner);
        refuseDrops(server);

        trades.completeTrade(trade);
        journal().pending().join();
        run();

        assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
        assertThat(emeralds(owner) + emeralds(partner) + onTheGround()).isZero();
        assertThat(rows(owner)).isEmpty();
        assertKept(partner, OFFER);
    }

    @Test
    void onlyThePartThatWasRefusedIsKept(ServerMock server) throws Exception {
        openTrade(server);
        fillLeavingRoomForFour(owner);
        refuseDrops(server);

        trades.cancelTrade(partner);
        run();

        assertThat(emeralds(owner)).isEqualTo(64);
        assertThat(onTheGround()).isZero();
        assertKept(owner, OFFER - 4);
    }

    @Test
    void anAllowedDropStillLandsAndNothingIsKept(ServerMock server) throws Exception {
        openTrade(server);
        fill(owner);

        trades.cancelTrade(partner);
        run();

        assertThat(emeralds(owner)).isZero();
        assertThat(onTheGround()).isEqualTo(OFFER);
        assertThat(rows(owner)).isEmpty();
        assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
    }

    /** Until the database has the refused items, the module holds them and the escrow row still covers a crash. */
    @Test
    void refusedItemsAreHeldWhileTheDatabaseRefusesThemToo(ServerMock server) throws Exception {
        openTrade(server);
        fill(owner);
        refuseDrops(server);
        returnsRefused = true;

        trades.cancelTrade(partner);
        run();
        owner.getInventory().setItem(0, null); // room now, but the outcome of the save decides, not a second delivery
        run();

        assertThat(emeralds(owner) + onTheGround()).isZero();
        assertThat(rows(owner)).singleElement().matches(StakeJournal::active);
        assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.CANCELLING);

        returnsRefused = false;
        time.advanceTicks(400);
        run();
        assertThat(emeralds(owner)).isEqualTo(OFFER);
        assertThat(rows(owner)).isEmpty();
        assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
    }

    /** The escrow row lists the whole offer, so leaving it would return the part that was handed over again. */
    @Test
    void aStopThatCannotSaveTheRestDoesNotReturnTheHandedOverPartAgain(ServerMock server) throws Exception {
        openTrade(server);
        fillLeavingRoomForFour(owner);
        refuseDrops(server);
        returnsRefused = true;
        trades.cancelTrade(partner);
        run();

        List<String> errors = stop(server);

        assertThat(emeralds(owner)).isEqualTo(64);
        assertThat(rowsAfterRestart(owner)).isEmpty();
        assertThat(errors).anySatisfy(line -> assertThat(line).contains("not delivered", "EMERALD x" + (OFFER - 4)));
    }

    @Test
    void aStopThatSavesNothingNamesTheRestAndTheEscrowRow(ServerMock server) throws Exception {
        openTrade(server);
        fillLeavingRoomForFour(owner);
        refuseDrops(server);
        returnsRefused = true;
        stakesRefused = true;
        trades.cancelTrade(partner);
        run();
        UltiTradeTestHelper.setField(trades, "stakeCleanupLimit", Duration.ofSeconds(1));

        List<String> errors = stop(server);

        assertThat(errors).anySatisfy(line -> assertThat(line).contains("not delivered", "EMERALD x" + (OFFER - 4)));
        assertThat(errors).anySatisfy(line -> assertThat(line).contains("Stake cleanup incomplete",
                StakeJournal.stakeId(trade.getSessionId() + "_" + owner.getUniqueId())));
    }

    /** The framework returns the offers of open trades itself and reports what another plugin refused. */
    @Test
    void unloadingDuringATradeKeepsOnlyTheRefusedPart(ServerMock server) throws Exception {
        openTrade(server);
        fillLeavingRoomForFour(owner);
        refuseDrops(server);

        stop(server);

        assertThat(emeralds(owner)).isEqualTo(64);
        assertThat(onTheGround()).isZero();
        assertKept(owner, OFFER - 4);
        assertThat(rowsAfterRestart(owner)).hasSize(1);
    }

    @Test
    void unloadingDoesNotReturnTheHandedOverPartAgainWhenTheRestCannotBeSaved(ServerMock server) throws Exception {
        openTrade(server);
        fillLeavingRoomForFour(owner);
        refuseDrops(server);
        returnsRefused = true;

        List<String> errors = stop(server);

        assertThat(emeralds(owner)).isEqualTo(64);
        assertThat(rowsAfterRestart(owner)).isEmpty();
        assertThat(errors).anySatisfy(line -> assertThat(line).contains("not written", "EMERALD x" + (OFFER - 4)));
    }

    @Test
    void unloadingWithNothingHandedOverLeavesTheEscrowRowForTheRestart(ServerMock server) throws Exception {
        openTrade(server);
        fill(owner);
        refuseDrops(server);
        returnsRefused = true;

        stop(server);

        assertThat(emeralds(owner)).isZero();
        assertThat(rowsAfterRestart(owner)).singleElement()
                .satisfies(row -> assertThat(TradeService.deserializeStacks(row.getItems()))
                        .containsExactly(new ItemStack(Material.EMERALD, OFFER)));
    }

    /** The framework delivers the rest on the next tick. A player who has left by then finds it at the next join. */
    @Test
    void aPlayerWhoLeavesBeforeTheDropFindsTheItemsAtTheNextJoin(ServerMock server) throws Exception {
        openTrade(server);
        fill(owner);

        trades.cancelTrade(partner);
        server.getPlayerList().disconnectPlayer(owner);
        run();

        assertThat(emeralds(owner) + onTheGround()).isZero();
        assertKept(owner, OFFER);
    }

    /** The framework makes the delivery that is still waiting when it unloads the module. */
    @Test
    void aStopBeforeTheDropKeepsTheRefusedItems(ServerMock server) throws Exception {
        openTrade(server);
        fill(owner);
        refuseDrops(server);

        trades.cancelTrade(partner);
        stop(server);

        assertThat(emeralds(owner) + onTheGround()).isZero();
        assertKept(owner, OFFER);
        assertThat(rowsAfterRestart(owner)).hasSize(1);
    }

    /** A death empties the inventory, so the rest would fit, and be lost when the player respawns. */
    @Test
    void aPlayerWhoDiesBeforeTheDropDoesNotLoseTheItemsWithTheInventory(ServerMock server) throws Exception {
        openTrade(server);
        fill(owner);

        trades.cancelTrade(partner);
        owner.setHealth(0);
        owner.getInventory().clear();
        run();

        assertThat(owner.isDead()).isTrue();
        assertThat(emeralds(owner)).isZero();
        assertThat(onTheGround()).isZero();
        assertKept(owner, OFFER);
    }

    // ==================== Fixture ====================

    @SuppressWarnings("unchecked")
    private void openTrade(ServerMock server) throws Exception {
        manager = ((UltiTools) server.getPluginManager().getPlugin("UltiTools")).getPluginManager();
        if (manager.getPluginList().stream().noneMatch(UltiTrade.class::isInstance)) {
            assertThat(manager.register(UltiTrade.class)).isTrue();
        }
        module = manager.getPluginList().stream().filter(UltiTrade.class::isInstance).findFirst().orElseThrow();
        trades = module.getBeanRegistry().getBean(TradeService.class);
        store = module.getDataOperator(PendingStakeReturn.class);
        time = new TestTime(server);
        List.copyOf(server.getOnlinePlayers()).forEach(PlayerMock::disconnect); // the test server is shared
        time.advanceTicks(5);
        PendingReturnJoins.awaitWrites(trades);
        UltiTradeTestHelper.setField(trades, "pendingReturns", refusing(() -> returnsRefused));
        UltiTradeTestHelper.setField(trades, "journal",
                new StakeJournal(refusing(() -> stakesRefused), dir.resolve("server"), Set.of()));
        UltiTradeTestHelper.setField(trades, "returnBackoff", 0);
        owner = join(server, "Owner");
        partner = join(server, "Partner");
        onlyItemsOfThisTest();
        trades.startTrade(owner, partner);
        time.advanceTicks(5);
        trade = trades.getSession(owner.getUniqueId());
        var view = owner.getOpenInventory();
        view.setCursor(new ItemStack(Material.EMERALD, OFFER));
        server.getPluginManager().callEvent(new InventoryClickEvent(view, InventoryType.SlotType.CONTAINER,
                TradeGUI.YOUR_SLOTS[0], ClickType.LEFT, InventoryAction.PLACE_ALL));
        journal().pending().join();
        assertThat(rows(owner)).singleElement().matches(StakeJournal::active);
    }

    @SuppressWarnings("unchecked")
    private DataOperator<PendingStakeReturn> refusing(java.util.function.BooleanSupplier refused) {
        var delegate = delegatesTo(store);
        return mock(DataOperator.class, invocation -> {
            if (refused.getAsBoolean() && invocation.getMethod().getName().equals("transaction")) {
                throw new IllegalStateException("disk full");
            }
            return delegate.answer(invocation);
        });
    }

    private void onlyItemsOfThisTest() {
        owner.getWorld().getEntitiesByClass(Item.class).forEach(Item::remove);
    }

    private static PlayerMock join(ServerMock server, String name) {
        PlayerMock player = new PlayerMock(server, name, UUID.randomUUID()) {
            @Override
            public void saveData() {
                // The inventory of this object is what the test reads.
            }
        };
        server.addPlayer(player);
        return player;
    }

    private void refuseDrops(ServerMock server) {
        server.getPluginManager().registerEvents(veto, server.getPluginManager().getPlugin("UltiTools"));
    }

    private static void fill(PlayerMock player) {
        for (int slot = 0; slot < player.getInventory().getSize(); slot++) {
            player.getInventory().setItem(slot, new ItemStack(Material.STONE, 64));
        }
    }

    private static void fillLeavingRoomForFour(PlayerMock player) {
        fill(player);
        player.getInventory().setItem(0, new ItemStack(Material.EMERALD, 60));
    }

    /** Lets the delivery, the save and the look-up that follows it end. */
    private void run() {
        for (int tick = 0; tick < 25; tick++) {
            time.advanceTicks(1);
            PendingReturnJoins.awaitWrites(trades);
            PendingReturnJoins.awaitReads(trades);
        }
        journal().pending().handle((done, failed) -> done).join();
    }

    private StakeJournal journal() {
        try {
            return UltiTradeTestHelper.getField(trades, "journal");
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
    }

    /** Exactly one entry, which a join hands over: no escrow row and no held row beside it. */
    private void assertKept(PlayerMock player, int amount) throws Exception {
        assertThat(rows(player)).singleElement().satisfies(row -> {
            assertThat(row.getDeliveryToken()).isNull();
            assertThat(TradeService.deserializeStacks(row.getItems()))
                    .containsExactly(new ItemStack(Material.EMERALD, amount));
        });
        assertThat(UltiTradeTestHelper.<Map<String, ?>>getField(trades, "stakeTransfers")).isEmpty();
    }

    private List<PendingStakeReturn> rows(PlayerMock player) {
        return store.getAll().stream().filter(row -> row.getOwnerUuid().equals(player.getUniqueId().toString())).toList();
    }

    private List<PendingStakeReturn> rowsAfterRestart(PlayerMock player) {
        new StakeJournal(store, dir.resolve("server"), Set.of()).pending().join();
        return rows(player);
    }

    private int onTheGround() {
        return owner.getWorld().getEntitiesByClass(Item.class).stream().map(Item::getItemStack)
                .filter(item -> item.getType() == Material.EMERALD).mapToInt(ItemStack::getAmount).sum();
    }

    private static int emeralds(PlayerMock player) {
        return Arrays.stream(player.getInventory().getContents()).filter(Objects::nonNull)
                .filter(item -> item.getType() == Material.EMERALD).mapToInt(ItemStack::getAmount).sum();
    }

    private static List<String> messages(PlayerMock player) {
        List<String> lines = new ArrayList<>();
        for (String line = player.nextMessage(); line != null; line = player.nextMessage()) {
            lines.add(line);
        }
        return lines;
    }

    private List<String> stop(ServerMock server) {
        List<String> errors = Collections.synchronizedList(new ArrayList<>());
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord line) {
                if (line.getLevel() == Level.SEVERE) {
                    errors.add(line.getMessage());
                }
            }

            @Override
            public void flush() {
                // Nothing is buffered.
            }

            @Override
            public void close() {
                // Nothing is open.
            }
        };
        var logger = server.getPluginManager().getPlugin("UltiTools").getLogger();
        logger.addHandler(handler);
        try {
            manager.unregister(module);
        } finally {
            logger.removeHandler(handler);
        }
        return errors;
    }
}
