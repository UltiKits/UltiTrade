package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.UltiTrade;
import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.entity.PendingStakeReturn;
import com.ultikits.plugins.trade.gui.TradeGUI;
import com.ultikits.ultitools.UltiTools;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.manager.PluginManager;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.time.TestTime;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Item;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.mock;

/**
 * The server stops with a trade open while the database cannot be reached (UltiKits/UltiTrade#140). The framework has
 * given the offers back by then, so a stake row that stays unmarked is handed over a second time after the restart.
 */
@UltiToolsTest(UltiTrade.class)
class TradeStopWithoutDatabaseTest {

    private static final int FOREVER = Integer.MAX_VALUE;

    /** Keeps the worlds of earlier tests from being collected, which their entities do not survive. */
    private static final List<World> EARLIER_WORLDS = new ArrayList<>();

    @TempDir
    Path dir;

    /**
     * What happened, in order: a refused transaction, a committed one, a saved player with the emeralds they hold, the
     * saved world with the emeralds on the ground.
     */
    private final List<String> events = Collections.synchronizedList(new ArrayList<>());
    private volatile int refusals;
    private volatile boolean answersLost;
    private volatile CountDownLatch stalled;
    private volatile String unsavable = "";
    /** What the stop told the console about its wait, by level. */
    private final List<String> notes = Collections.synchronizedList(new ArrayList<>());

    private PluginManager manager;
    private UltiToolsPlugin module;
    private TradeService trades;
    private DataOperator<PendingStakeReturn> store;
    private PlayerMock owner;
    private PlayerMock partner;
    private String ownerRow;
    private String partnerRow;

    @Test
    void theRowsAreMarkedOnceTheDatabaseIsBack(ServerMock server) throws Exception {
        openTrade(server);
        refusals = 3;

        assertThat(stop(server)).isEmpty();

        assertThat(notes).hasSize(2);
        assertThat(notes.get(0)).startsWith("WARNING").contains("up to 30 seconds", "Do not kill the server");
        assertThat(notes.get(1)).startsWith("INFO").contains("Stake cleanup finished");
        assertThat(rowsAfterRestart()).isEmpty();
        assertItemsReturnedOnce();
    }

    /**
     * What a killed process leaves behind. The rows go last: until both saves are done they are still there, so a kill
     * between the saves can only return the items twice. The players go first, as in the server's own stop.
     */
    @Test
    void thePlayersAndThenTheWorldsAreSavedBeforeTheRetries(ServerMock server) throws Exception {
        openTrade(server);
        refusals = 1;

        assertThat(stop(server)).isEmpty();

        assertThat(events).containsExactly("refused", "saved Owner 3", "saved Partner 0", "saved world 0",
                "committed", "committed", "committed", "committed");
    }

    /** The framework drops what does not fit, so the items are in no player's saved data. */
    @Test
    void itemsDroppedAtAFullInventoryAreSavedWithTheWorldBeforeTheRetries(ServerMock server) throws Exception {
        openTrade(server);
        for (int slot = 0; slot < owner.getInventory().getSize(); slot++) {
            owner.getInventory().setItem(slot, new ItemStack(Material.STONE, 64));
        }
        refusals = 1;

        assertThat(stop(server)).isEmpty();

        assertThat(events).containsSubsequence("saved Owner 0", "saved world 3", "committed");
        assertThat(rowsAfterRestart()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Owner", "world"})
    void theRowsStayWhenASaveFails(String failing, ServerMock server) throws Exception {
        openTrade(server);
        refusals = 1;
        unsavable = failing;

        List<String> errors = stop(server);

        assertThat(events).doesNotContain("committed").contains("saved Partner 0");
        assertThat(rows()).extracting(PendingStakeReturn::getId).containsExactlyInAnyOrder(ownerRow, partnerRow);
        assertThat(errors).filteredOn(line -> line.contains("Stake cleanup")).singleElement()
                .satisfies(line -> assertThat(line).contains(ownerRow, partnerRow));
    }

    /** The database may have stored a write that never answers, so the items are saved while it is awaited. */
    @Test
    void theItemsAreSavedWhileTheFirstWriteHangs(ServerMock server) throws Exception {
        openTrade(server);
        stalled = new CountDownLatch(1);
        UltiTradeTestHelper.setField(trades, "stakeCleanupLimit", Duration.ofSeconds(3));
        try {
            List<String> errors = stop(server);

            assertThat(events).containsExactly("saved Owner 3", "saved Partner 0", "saved world 0");
            assertThat(notes).singleElement().asString().startsWith("WARNING").contains("up to 3 seconds");
            assertThat(errors).filteredOn(line -> line.contains("Stake cleanup")).singleElement()
                    .satisfies(line -> assertThat(line).contains(ownerRow, partnerRow));
        } finally {
            stalled.countDown();
        }
    }

    @Test
    void aStopWithTheDatabaseAvailableSavesNothingItself(ServerMock server) throws Exception {
        openTrade(server);

        assertThat(stop(server)).isEmpty();

        assertThat(events).containsOnly("committed");
        assertThat(notes).isEmpty();
        assertThat(rowsAfterRestart()).isEmpty();
    }

    @Test
    void aWriteWhoseAnswerWasLostIsFinished(ServerMock server) throws Exception {
        openTrade(server);
        refusals = 1;
        answersLost = true;

        assertThat(stop(server)).isEmpty();

        assertThat(rowsAfterRestart()).isEmpty();
        assertItemsReturnedOnce();
    }

    @Test
    void theConsoleNamesTheRowsWhenTheDatabaseStaysAway(ServerMock server) throws Exception {
        openTrade(server);
        refusals = FOREVER;
        UltiTradeTestHelper.setField(trades, "stakeCleanupLimit", Duration.ofSeconds(2));

        long start = System.nanoTime();
        List<String> errors = stop(server);

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(10));
        assertThat(errors).filteredOn(line -> line.contains("Stake cleanup")).singleElement()
                .satisfies(line -> assertThat(line).contains(ownerRow, partnerRow));
        assertThat(rows()).extracting(PendingStakeReturn::getId).containsExactlyInAnyOrder(ownerRow, partnerRow);
        assertItemsReturnedOnce();
    }

    @Test
    void aRowThatCannotBeMarkedDoesNotKeepTheOthers(ServerMock server) throws Exception {
        openTrade(server);
        PendingStakeReturn changed = store.getById(partnerRow);
        changed.setDeliveryToken("changed by someone else");
        store.update(changed);

        long start = System.nanoTime();
        List<String> errors = stop(server);

        assertThat(Duration.ofNanos(System.nanoTime() - start)).as("trying again cannot help")
                .isLessThan(Duration.ofSeconds(10));
        assertThat(errors).filteredOn(line -> line.contains("Stake cleanup")).singleElement()
                .satisfies(line -> assertThat(line).contains(partnerRow).doesNotContain(ownerRow));
        assertThat(rows()).extracting(PendingStakeReturn::getId).containsExactly(partnerRow);
        assertItemsReturnedOnce();
    }

    @SuppressWarnings("unchecked")
    private void openTrade(ServerMock server) throws Exception {
        manager = ((UltiTools) server.getPluginManager().getPlugin("UltiTools")).getPluginManager();
        if (manager.getPluginList().stream().noneMatch(UltiTrade.class::isInstance)) {
            assertThat(manager.register(UltiTrade.class)).isTrue();
        }
        module = manager.getPluginList().stream().filter(UltiTrade.class::isInstance).findFirst().orElseThrow();
        trades = module.getBeanRegistry().getBean(TradeService.class);
        store = module.getDataOperator(PendingStakeReturn.class);
        var delegate = delegatesTo(store);
        DataOperator<PendingStakeReturn> remote = mock(DataOperator.class, invocation -> {
            boolean write = invocation.getMethod().getName().equals("transaction");
            if (write && stalled != null) {
                stalled.await(20, TimeUnit.SECONDS);
            }
            if (write && refusals > 0) {
                refusals--;
                if (answersLost) {
                    delegate.answer(invocation);
                }
                events.add("refused");
                throw new IllegalStateException(new SQLException("Communications link failure"));
            }
            Object answer = delegate.answer(invocation);
            if (write) {
                events.add("committed");
            }
            return answer;
        });
        StakeJournal journal = new StakeJournal(remote, dir.resolve("server"), Set.of());
        UltiTradeTestHelper.setField(trades, "journal", journal);

        WorldMock world = new WorldMock() {
            @Override
            public void save(boolean flush) {
                assertThat(flush).as("wait until it is on disk").isTrue();
                failIf("world");
                events.add("saved world " + getEntitiesByClass(Item.class).stream().map(Item::getItemStack)
                        .filter(item -> item.getType() == Material.EMERALD).mapToInt(ItemStack::getAmount).sum());
            }
        };
        List.copyOf(server.getOnlinePlayers()).forEach(PlayerMock::disconnect); // the test server is shared
        List.copyOf(server.getWorlds()).forEach(other -> {
            server.removeWorld((WorldMock) other);
            EARLIER_WORLDS.add(other);
        });
        server.addWorld(world);
        owner = join(server, "Owner");
        partner = join(server, "Partner");
        trades.startTrade(owner, partner);
        new TestTime(server).advanceTicks(5);
        offer(server, owner, new ItemStack(Material.EMERALD, 3));
        offer(server, partner, new ItemStack(Material.DIAMOND, 5));
        journal.pending().join();
        String session = trades.getSession(owner.getUniqueId()).getSessionId().toString();
        ownerRow = StakeJournal.stakeId(session + "_" + owner.getUniqueId());
        partnerRow = StakeJournal.stakeId(session + "_" + partner.getUniqueId());
        assertThat(rows()).hasSize(2).allMatch(StakeJournal::active);
        assertThat(count(owner, Material.EMERALD) + count(partner, Material.DIAMOND)).isZero();
        events.clear();
    }

    private PlayerMock join(ServerMock server, String name) {
        PlayerMock player = new PlayerMock(server, name, UUID.randomUUID()) {
            @Override
            public void saveData() {
                failIf(name);
                events.add("saved " + name + " " + count(this, Material.EMERALD));
            }
        };
        server.addPlayer(player);
        return player;
    }

    private void failIf(String name) {
        if (unsavable.equals(name)) {
            throw new IllegalStateException("No space left on device");
        }
    }

    private static void offer(ServerMock server, PlayerMock player, ItemStack item) {
        var view = player.getOpenInventory();
        view.setCursor(item);
        server.getPluginManager().callEvent(new InventoryClickEvent(view, InventoryType.SlotType.CONTAINER,
                TradeGUI.YOUR_SLOTS[0], ClickType.LEFT, InventoryAction.PLACE_ALL));
    }

    /** Unloads the module as a server stop does. Returns the errors it logged. */
    private List<String> stop(ServerMock server) {
        List<String> errors = Collections.synchronizedList(new ArrayList<>());
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord line) {
                if (line.getLevel() == Level.SEVERE) {
                    errors.add(line.getMessage());
                } else if (line.getMessage().contains("Stake cleanup")) {
                    notes.add(line.getLevel() + " " + line.getMessage());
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

    private List<PendingStakeReturn> rows() {
        Set<String> owners = Set.of(owner.getUniqueId().toString(), partner.getUniqueId().toString());
        return store.getAll().stream().filter(row -> owners.contains(row.getOwnerUuid())).toList();
    }

    private List<PendingStakeReturn> rowsAfterRestart() {
        new StakeJournal(store, dir.resolve("server"), Set.of()).pending().join();
        return rows();
    }

    private void assertItemsReturnedOnce() {
        assertThat(count(owner, Material.EMERALD)).isEqualTo(3);
        assertThat(count(partner, Material.DIAMOND)).isEqualTo(5);
    }

    private static int count(PlayerMock player, Material material) {
        return Arrays.stream(player.getInventory().getContents()).filter(Objects::nonNull)
                .filter(item -> item.getType() == material).mapToInt(ItemStack::getAmount).sum();
    }
}
