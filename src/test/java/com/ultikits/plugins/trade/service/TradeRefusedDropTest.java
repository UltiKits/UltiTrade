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
import net.kyori.adventure.text.Component;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.GameRule;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Items that do not fit: they land for their recipient only. Those that another plugin does not let drop go to the list
 * of saved returns (UltiKits/UltiTrade#156). No item is both handed over and listed.
 */
@UltiToolsTest(UltiTrade.class)
@DisplayName("Items that do not fit land for their recipient, and a refused drop is kept as a saved return")
class TradeRefusedDropTest {
    private static final int OFFER = 7;
    private static final UUID NOBODY = new UUID(0, 0);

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
    private boolean experienceBreaks;
    private int unreservedAtTheSpawn;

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

    /** How many of the seven items fit into the inventory. */
    enum Room {
        NONE(0), SOME(4), ENOUGH(OFFER);

        final int amount;

        Room(int amount) {
            this.amount = amount;
        }

        void leaveIn(PlayerMock player) {
            if (this == NONE) {
                fill(player);
            } else if (this == SOME) {
                fillLeavingRoomForFour(player);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Room.class)
    void whatDoesNotFitAfterACancelLandsForItsOwner(Room room, ServerMock server) throws Exception {
        openTrade(server);
        room.leaveIn(owner);

        List<UUID> owners = ownersAtTheSpawn(server, () -> {
            trades.cancelTrade(partner);
            run();
        });

        assertHandedOver(owner, room, owners);
        assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
    }

    @ParameterizedTest
    @EnumSource(Room.class)
    void whatDoesNotFitAfterATradeLandsForTheBuyer(Room room, ServerMock server) throws Exception {
        openTrade(server);
        room.leaveIn(partner);

        List<UUID> owners = ownersAtTheSpawn(server, () -> {
            trades.completeTrade(trade);
            journal().pending().join();
            run();
        });

        assertHandedOver(partner, room, owners);
        assertThat(emeralds(owner)).isZero();
        assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
    }

    @ParameterizedTest
    @EnumSource(Room.class)
    void whatDoesNotFitWhenTheModuleStopsLandsForItsOwner(Room room, ServerMock server) throws Exception {
        openTrade(server);
        room.leaveIn(owner);

        List<UUID> owners = ownersAtTheSpawn(server, () -> assertThat(stop(server)).isEmpty());

        assertHandedOver(owner, room, owners);
        assertThat(rowsAfterRestart(owner)).isEmpty();
        assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
    }

    /** Both have confirmed, but nothing has moved yet, so each side gets the own offer back. */
    @Test
    void aStopBeforeTheItemsMoveReturnsBothOffersToTheirOwners(ServerMock server) throws Exception {
        openTrade(server);
        offer(server, partner, new ItemStack(Material.DIAMOND, 5));
        fill(owner);
        fill(partner);
        trades.completeTrade(trade);
        assertThat(trade.getState()).as("precondition").isEqualTo(TradeSession.TradeState.SETTLING);

        assertThat(stop(server)).isEmpty();

        assertThat(landed()).containsOnly(Map.entry(owner.getUniqueId(), OFFER), Map.entry(partner.getUniqueId(), 5));
        assertThat(rowsAfterRestart(owner)).isEmpty();
        assertThat(rowsAfterRestart(partner)).isEmpty();
    }

    @Test
    void aStopSavesTheOfferOfAPlayerWhoIsDead(ServerMock server) throws Exception {
        openTrade(server);
        trades.completeTrade(trade);
        owner.setHealth(0);

        stop(server);

        assertThat(emeralds(owner) + emeralds(partner) + onTheGround()).isZero();
        assertKept(owner, OFFER);
        assertThat(rowsAfterRestart(owner)).hasSize(1);
    }

    /** Closing the windows of a stopping module runs other plugins, which can end a trader's life or connection. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aPlayerWhoIsGoneWhenTheStopClosesTheWindowKeepsTheOffer(boolean dies, ServerMock server) throws Exception {
        openTrade(server);
        var reaction = new Listener() {
            @EventHandler
            public void onClose(InventoryCloseEvent event) {
                HandlerList.unregisterAll(this);
                if (dies) {
                    owner.setHealth(0);
                } else {
                    server.getPlayerList().disconnectPlayer(owner);
                }
            }
        };
        server.getPluginManager().registerEvents(reaction, server.getPluginManager().getPlugin("UltiTools"));

        stop(server);

        assertThat(emeralds(owner) + emeralds(partner) + onTheGround()).isZero();
        assertKept(owner, OFFER);
        assertThat(rowsAfterRestart(owner)).hasSize(1);
    }

    /** With {@code keepInventory} both get their own offers back at once. */
    @Test
    void whatDoesNotFitAfterADeathThatKeepsTheInventoryLandsForItsOwner(ServerMock server) throws Exception {
        openTrade(server);
        offer(server, partner, new ItemStack(Material.DIAMOND, 5));
        fill(owner);
        fill(partner);
        var keeping = new Listener() {
            @EventHandler(priority = EventPriority.LOWEST)
            public void onDeath(PlayerDeathEvent event) {
                event.setKeepInventory(true);
            }
        };
        server.getPluginManager().registerEvents(keeping, server.getPluginManager().getPlugin("UltiTools"));
        owner.getWorld().setGameRule(GameRule.KEEP_INVENTORY, true); // the test server reads this, not the event
        try {
            owner.setHealth(0);
            run();
        } finally {
            HandlerList.unregisterAll(keeping);
            owner.getWorld().setGameRule(GameRule.KEEP_INVENTORY, false);
        }

        assertThat(landed()).containsOnly(Map.entry(owner.getUniqueId(), OFFER), Map.entry(partner.getUniqueId(), 5));
        assertThat(rows(owner)).isEmpty();
        assertThat(rows(partner)).isEmpty();
    }

    /** Without {@code keepInventory} the offer is part of the death drops, which are anybody's (UltiKits/UltiTrade#114). */
    @Test
    void anOfferInTheDeathDropsIsLeftToTheServer(ServerMock server) throws Exception {
        openTrade(server);
        offer(server, partner, new ItemStack(Material.DIAMOND, 5));
        fill(partner);
        List<ItemStack> drops = new ArrayList<>();
        var witness = new Listener() {
            @EventHandler(priority = EventPriority.MONITOR)
            public void onDeath(PlayerDeathEvent event) {
                event.getDrops().stream().filter(Objects::nonNull).forEach(drops::add); // the test server lists empty slots
            }
        };
        server.getPluginManager().registerEvents(witness, server.getPluginManager().getPlugin("UltiTools"));
        try {
            owner.setHealth(0);
            run();
        } finally {
            HandlerList.unregisterAll(witness);
        }

        assertThat(drops).as("plain items, with nothing of the module on them")
                .containsExactly(new ItemStack(Material.EMERALD, OFFER));
        // The test server does not drop them. What lies there is what the module dropped.
        assertThat(landed()).containsOnly(Map.entry(partner.getUniqueId(), 5));
        assertThat(rows(owner)).isEmpty();
    }

    /** Nobody waits beside items for a player who is leaving, so what does not fit is saved for the next join. */
    @ParameterizedTest
    @EnumSource(Room.class)
    void whatDoesNotFitWhenThePlayerLeavesIsSaved(Room room, ServerMock server) throws Exception {
        openTrade(server);
        room.leaveIn(owner);

        // A server announces the quit while the player is still listed, the test server only afterwards.
        server.getPluginManager().callEvent(new PlayerQuitEvent(owner, Component.empty(),
                PlayerQuitEvent.QuitReason.DISCONNECTED));
        assertThat(emeralds(owner)).as("in time for the player file").isEqualTo(room.amount + (room == Room.SOME ? 60 : 0));
        server.getPlayerList().disconnectPlayer(owner);
        run();

        assertThat(onTheGround()).isZero();
        if (room == Room.ENOUGH) {
            assertThat(rows(owner)).isEmpty();
        } else {
            assertKept(owner, OFFER - room.amount);
        }
    }

    /** The items are where they belong when the call returns, so leaving at once changes nothing. */
    @Test
    void aPlayerWhoLeavesRightAfterTheCancelLeavesTheItemsOnTheGround(ServerMock server) throws Exception {
        openTrade(server);
        fill(owner);

        trades.cancelTrade(partner);
        server.getPlayerList().disconnectPlayer(owner);
        run();

        assertThat(landed()).containsOnly(Map.entry(owner.getUniqueId(), OFFER));
        assertThat(rows(owner)).isEmpty();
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
        assertThat(errors).anySatisfy(line -> assertThat(line).contains("not delivered", "EMERALD x" + (OFFER - 4)));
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

    @Test
    void aStopRightAfterTheCancelKeepsTheRefusedItems(ServerMock server) throws Exception {
        openTrade(server);
        fill(owner);
        refuseDrops(server);

        trades.cancelTrade(partner);
        stop(server);

        assertThat(emeralds(owner) + onTheGround()).isZero();
        assertKept(owner, OFFER);
        assertThat(rowsAfterRestart(owner)).hasSize(1);
    }

    /** The buyer has paid, and the escrow row lists too much to stay, so the save has to be tried until it works. */
    @Test
    void theRestOfAPaidOfferIsSavedOnceTheDatabaseTakesItAlthoughTheBuyerHasLeft(ServerMock server) throws Exception {
        openTrade(server);
        fillLeavingRoomForFour(partner);
        refuseDrops(server);
        returnsRefused = true;
        trades.completeTrade(trade);
        journal().pending().join();
        run();
        server.getPlayerList().disconnectPlayer(partner);
        run();
        assertThat(emeralds(partner)).isEqualTo(64);
        assertThat(onTheGround()).isZero();
        returnsRefused = false;
        time.advanceTicks(400);
        run();

        assertKept(partner, OFFER - 4);
        stop(server);
        assertThat(rowsAfterRestart(partner)).hasSize(1);
    }

    @Test
    void aStopSavesTheRestOfAPaidOfferWhoseBuyerLeftWhileTheDatabaseRefusedIt(ServerMock server) throws Exception {
        openTrade(server);
        fillLeavingRoomForFour(partner);
        refuseDrops(server);
        returnsRefused = true;

        trades.completeTrade(trade);
        journal().pending().join();
        run();
        server.getPlayerList().disconnectPlayer(partner);
        time.advanceTicks(400);
        run();
        returnsRefused = false;
        stop(server);

        assertThat(emeralds(partner)).isEqualTo(64);
        assertKept(partner, OFFER - 4);
        assertThat(rowsAfterRestart(partner)).hasSize(1);
    }

    /** The trade was cancelled, but the database did not take the return before the stop (UltiTrade#173). */
    @ParameterizedTest
    @ValueSource(strings = {"return", "redeliver"})
    void afterAStopThatCouldNotSaveTheReturnTheAdministratorDecidesWhoGetsTheItems(String decision, ServerMock server)
            throws Exception {
        openTrade(server);
        returnsRefused = true;
        settleWhileDead(owner);
        assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.CANCELLING);

        List<String> errors = stop(server);

        assertThat(errors).anySatisfy(line -> assertThat(line).startsWith("[UltiTrade] Stake ")
                .contains("original owner " + owner.getUniqueId(), "EMERALD x" + OFFER));
        returnsRefused = false;
        assertThat(rowsAfterRestart(owner)).isEmpty();
        assertThat(rows(partner)).singleElement().matches(row -> TradeService.isClaimMarker(row.getDeliveryToken()));
        var id = rows(partner).getFirst().getId();
        owner.respawn();
        assertThat(manager.register(UltiTrade.class)).isTrue();
        trades = manager.getPluginList().stream().filter(UltiTrade.class::isInstance).findFirst().orElseThrow()
                .getBeanRegistry().getBean(TradeService.class);
        journal().pending().join(); // until the recovery has ended, a join is only noted
        assertThat(trades.heldClaims()).filteredOn(claim -> claim.getId().equals(id)).singleElement()
                .satisfies(claim -> assertThat(claim.getOriginalOwnerUuid()).isEqualTo(owner.getUniqueId().toString()));

        assertThat(decision.equals("return") ? trades.returnHeld(id) : trades.redeliverHeld(id))
                .isEqualTo(TradeService.HeldResolution.DONE);
        for (var player : List.of(owner, partner, owner, partner)) {
            PendingReturnJoins.join(trades, player);
        }

        assertThat(emeralds(owner)).isEqualTo(decision.equals("return") ? OFFER : 0);
        assertThat(emeralds(partner)).isEqualTo(decision.equals("return") ? 0 : OFFER);
        assertThat(rows(owner)).isEmpty();
        assertThat(rows(partner)).isEmpty();
        assertThat(onTheGround()).isZero();
    }

    /** The items are with their recipient, and only the deletion of their entry failed. */
    @ParameterizedTest(name = "completed: {0}, {1}")
    @CsvSource({"false, return", "false, redeliver", "true, return", "true, redeliver"})
    void anEntryWhoseItemsThisServerHasHandedOverIsNotHeld(boolean completed, String decision, ServerMock server)
            throws Exception {
        openTrade(server);
        killWhilePaying(completed); // nobody dies
        trades.completeTrade(trade);
        journal().pending().join();
        stakesRefused = true;
        run();
        var recipient = completed ? partner : owner;
        assertThat(emeralds(recipient)).as("precondition").isEqualTo(OFFER);
        stakesRefused = false;
        var id = StakeJournal.stakeId(trade.getSessionId() + "_" + owner.getUniqueId());
        assertThat(store.getById(id)).as("precondition").matches(row -> TradeService.isClaimMarker(row.getDeliveryToken()));

        assertThat(trades.heldClaims()).extracting(TradeService.HeldClaim::getId).doesNotContain(id);
        assertThat(decision.equals("return") ? trades.returnHeld(id) : trades.redeliverHeld(id))
                .isEqualTo(TradeService.HeldResolution.NOT_HELD);

        time.advanceTicks(400);
        run();
        PendingReturnJoins.join(trades, owner);
        PendingReturnJoins.join(trades, partner);
        assertThat(emeralds(recipient)).isEqualTo(OFFER);
        assertThat(emeralds(owner) + emeralds(partner) + onTheGround()).isEqualTo(OFFER);
        assertThat(store.getById(id)).isNull();
    }

    /**
     * The start could not read the saved offers, so the module looks for those of the last run again while this one
     * already trades (UltiTrade#177). What this run has written is not left over, whatever has become of its trade.
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"cancelled", "completed", "cancelled while settling", "open"})
    void aRepeatedRecoveryOnlyReleasesTheOffersOfTheLastRun(String end, ServerMock server) throws Exception {
        openTrade(server);
        UUID earlier = UUID.randomUUID();
        new StakeJournal(store, dir.resolve("server"), Set.of(trade.getSessionId())).save(UUID.randomUUID() + "_" + earlier,
                earlier, TradeService.serializeStacks(List.of(new ItemStack(Material.EMERALD, 1))), 1).join();
        UltiTradeTestHelper.setField(trades, "recovery",
                CompletableFuture.failedFuture(new IllegalStateException("The database is away")));
        var recipient = end.equals("completed") ? partner : owner;
        switch (end) {
            case "cancelled" -> {
                stakesRefused = true;
                trades.cancelTrade(partner);
            }
            case "completed" -> {
                trades.completeTrade(trade);
                journal().pending().join();
                stakesRefused = true;
            }
            case "cancelled while settling" -> {
                stakesRefused = true;
                trades.completeTrade(trade);
                journal().pending().handle((done, failed) -> done).join();
            }
            default -> { }
        }

        for (int second = 0; second < 6; second++) {
            run(); // the first repetition is due after five seconds; the row cannot be removed until later
        }

        assertThat(store.getAll()).filteredOn(row -> row.getOwnerUuid().equals(earlier.toString())).singleElement()
                .as("left by the last run").matches(StakeJournal::recovered);
        var id = StakeJournal.stakeId(trade.getSessionId() + "_" + owner.getUniqueId());
        assertThat(store.getById(id)).as("precondition: written by this run and still there").isNotNull();

        if (end.equals("open")) {
            trades.cancelTrade(partner);
        }
        stakesRefused = false;
        time.advanceTicks(400);
        run();
        PendingReturnJoins.join(trades, recipient);
        assertReceivedOnce(recipient, OFFER);
        assertThat(emeralds(owner) + emeralds(partner)).isEqualTo(OFFER);
        assertThat(store.getById(id)).isNull();
    }

    /** Released, the row could be handed out by another server on this database while this one holds the items. */
    @Test
    void aRepeatedRecoveryKeepsTheRowOfItemsThatStillWaitForTheDatabase(ServerMock server) throws Exception {
        openTrade(server);
        fill(owner);
        refuseDrops(server);
        returnsRefused = true;
        UltiTradeTestHelper.setField(trades, "recovery",
                CompletableFuture.failedFuture(new IllegalStateException("The database is away")));
        trades.cancelTrade(partner);

        for (int second = 0; second < 6; second++) {
            run();
        }

        assertThat(trade.getState()).as("precondition").isEqualTo(TradeSession.TradeState.CANCELLING);
        assertThat(rows(owner)).singleElement().matches(StakeJournal::active);
        returnsRefused = false;
        time.advanceTicks(400);
        run();
        assertKept(owner, OFFER);
    }

    /** An entry that somebody else has changed cannot be cleaned up any more. */
    @Test
    void anEntryChangedBySomebodyElseDoesNotKeepTheCleanupOfTheOthers(ServerMock server) throws Exception {
        openTrade(server);
        offer(server, partner, new ItemStack(Material.DIAMOND, 5));
        stakesRefused = true;
        trades.cancelTrade(partner);
        run();
        var changed = rows(partner).getFirst();
        changed.setDeliveryToken("changed by somebody else");
        store.update(changed);
        stakesRefused = false;

        for (int tries = 0; tries < 4; tries++) {
            time.advanceTicks(400);
            run();
        }

        assertThat(rows(owner)).isEmpty();
        assertThat(rows(partner)).extracting(PendingStakeReturn::getDeliveryToken).containsExactly("changed by somebody else");
    }

    /** Before anything has moved, a death ends the trade as it does before the confirmation. */
    @ParameterizedTest(name = "dead: {0}, keepInventory: {1}, the save ends at once: {2}")
    @CsvSource({"owner, false, false", "owner, false, true", "owner, true, false", "owner, true, true",
            "partner, false, false", "partner, false, true", "partner, true, false", "partner, true, true",
            "both, false, false", "both, false, true", "both, true, false", "both, true, true"})
    void aTraderWhoIsDeadWhenTheSettlementStartsEndsTheTrade(String who, boolean keepInventory, boolean atOnce,
            ServerMock server) throws Exception {
        openTrade(server);
        offer(server, partner, new ItemStack(Material.DIAMOND, 5));
        if (atOnce) {
            savesEndAtOnce();
        }
        for (PlayerMock player : List.of(owner, partner)) {
            player.giveExp(100);
            assertThat(trades.getTotalExperience(player)).as("precondition").isEqualTo(100);
            trade.setMoney(player.getUniqueId(), 5);
            trade.setExp(player.getUniqueId(), player == owner ? 30 : 20);
        }
        Economy economy = economy(true);
        List<PlayerMock> dead = switch (who) {
            case "owner" -> List.of(owner);
            case "partner" -> List.of(partner);
            default -> List.of(owner, partner);
        };
        messages(owner);
        messages(partner);

        owner.getWorld().setGameRule(GameRule.KEEP_INVENTORY, keepInventory);
        try {
            settleWhileDead(dead.toArray(PlayerMock[]::new));

            assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
            for (PlayerMock player : List.of(owner, partner)) {
                assertThat(messages(player)).singleElement().asString()
                        .containsPattern(dead.get(0).getName() + "( died| 死亡了)");
            }
            for (PlayerMock player : dead) {
                assertThat(count(player, Material.EMERALD) + count(player, Material.DIAMOND)).as("still dead").isZero();
                assertKept(player, player == owner ? Material.EMERALD : Material.DIAMOND, player == owner ? OFFER : 5);
            }
            assertThat(onTheGround()).isZero();
            dead.forEach(this::respawn);
        } finally {
            owner.getWorld().setGameRule(GameRule.KEEP_INVENTORY, false);
        }

        assertReceivedOnce(owner, OFFER);
        assertReceivedOnce(partner, 0);
        assertThat(count(partner, Material.DIAMOND)).isEqualTo(5);
        assertThat(count(owner, Material.DIAMOND)).isZero();
        for (PlayerMock player : List.of(owner, partner)) {
            assertThat(trades.getTotalExperience(player)).as("experience of " + player.getName())
                    .isEqualTo(dead.contains(player) && !keepInventory ? 0 : 100);
        }
        verify(economy, never()).withdrawPlayer(any(OfflinePlayer.class), anyDouble());
        verify(economy, never()).depositPlayer(any(OfflinePlayer.class), anyDouble());
    }

    /** Whoever is alive again when the settlement starts can keep what they receive. */
    @Test
    void aTraderWhoRespawnedBeforeTheSettlementStartsStillGetsWhatTheyBought(ServerMock server) throws Exception {
        openTrade(server);
        owner.giveExp(100);
        trade.setExp(owner.getUniqueId(), 30);

        trades.completeTrade(trade);
        partner.setHealth(0);
        partner.respawn();
        journal().pending().join();
        run();

        assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
        assertReceivedOnce(partner, OFFER);
        assertThat(trades.getTotalExperience(owner)).isEqualTo(70);
        assertThat(trades.getTotalExperience(partner)).isEqualTo(30);
    }

    /** A payout that has begun goes on when a trader dies, but a dead buyer gets nothing before the respawn. */
    @ParameterizedTest(name = "the save ends at once: {0}")
    @ValueSource(booleans = {true, false})
    void aBuyerWhoDiesDuringThePayoutGetsTheItemsAfterTheRespawn(boolean atOnce, ServerMock server) throws Exception {
        openTrade(server);
        if (atOnce) {
            savesEndAtOnce();
        }

        dieDuringPayout(true, partner);

        assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
        assertThat(partner.isDead()).isTrue();
        assertThat(emeralds(partner) + onTheGround()).isZero();
        assertKept(partner, OFFER);

        respawn(partner);
        assertReceivedOnce(partner, OFFER);
    }

    @Test
    void aSaveThatEndsAfterTheRespawnStillBringsTheItemsOnce(ServerMock server) throws Exception {
        openTrade(server);
        var answer = new CountDownLatch(1);
        UltiTradeTestHelper.setField(trades, "returnWriter", (Executor) task -> Thread.startVirtualThread(() -> {
            try {
                answer.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            task.run();
        }));
        killWhilePaying(true, partner);
        trades.completeTrade(trade);
        journal().pending().join();
        time.advanceTicks(5);
        assertThat(partner.isDead()).as("precondition").isTrue();
        partner.respawn();
        time.advanceTicks(25);
        assertThat(emeralds(partner)).as("precondition: not saved yet").isZero();

        answer.countDown();
        run();

        assertReceivedOnce(partner, OFFER);
    }

    @ParameterizedTest(name = "the save ends at once: {0}")
    @ValueSource(booleans = {true, false})
    void aBuyerWhoRespawnsWhileTheDatabaseRefusesTheItemsGetsThemOnce(boolean atOnce, ServerMock server) throws Exception {
        openTrade(server);
        if (atOnce) {
            savesEndAtOnce();
        }
        returnsRefused = true;
        dieDuringPayout(true, partner);
        respawn(partner);
        returnsRefused = false;
        time.advanceTicks(400);
        run();

        assertReceivedOnce(partner, OFFER);
    }

    @ParameterizedTest(name = "the save ends at once: {0}")
    @ValueSource(booleans = {true, false})
    void aDeadBuyerWhoLeavesFindsTheItemsOnceAtTheNextJoin(boolean atOnce, ServerMock server) throws Exception {
        openTrade(server);
        if (atOnce) {
            savesEndAtOnce();
        }
        dieDuringPayout(true, partner);

        server.getPlayerList().disconnectPlayer(partner);
        run();
        assertKept(partner, OFFER);
        assertThat(rowsAfterRestart(partner)).as("a crash now leaves the same single entry").hasSize(1);
        partner.respawn();
        PendingReturnJoins.join(trades, partner);

        assertReceivedOnce(partner, OFFER);
    }

    /** As at a join: what fits is handed over, and the rest stays listed. */
    @ParameterizedTest(name = "the save ends at once: {0}")
    @ValueSource(booleans = {true, false})
    void aBuyerWithoutRoomAfterTheRespawnGetsWhatFits(boolean atOnce, ServerMock server) throws Exception {
        openTrade(server);
        if (atOnce) {
            savesEndAtOnce();
        }
        dieDuringPayout(true, partner);

        partner.respawn();
        fillLeavingRoomForFour(partner);
        run();

        assertThat(emeralds(partner)).isEqualTo(64);
        assertThat(onTheGround()).isZero();
        assertKept(partner, OFFER - 4);
    }

    @ParameterizedTest(name = "the save ends at once: {0}")
    @ValueSource(booleans = {true, false})
    void twoDeadTradersEachGetWhatTheyBoughtAfterTheirRespawn(boolean atOnce, ServerMock server) throws Exception {
        openTrade(server);
        offer(server, partner, new ItemStack(Material.DIAMOND, 5));
        if (atOnce) {
            savesEndAtOnce();
        }

        dieDuringPayout(true, owner, partner);
        respawn(partner);
        assertThat(count(owner, Material.DIAMOND)).as("still dead").isZero();
        respawn(owner);

        assertReceivedOnce(partner, OFFER);
        assertReceivedOnce(owner, 0);
        assertThat(count(owner, Material.DIAMOND)).isEqualTo(5);
        assertThat(count(partner, Material.DIAMOND)).isZero();
    }

    /** The payout is refused, so the dead trader's own offer comes back. */
    @ParameterizedTest(name = "the save ends at once: {0}")
    @ValueSource(booleans = {true, false})
    void aTraderWhoIsDeadWhenThePayoutIsRefusedGetsTheOfferBackAfterTheRespawn(boolean atOnce, ServerMock server)
            throws Exception {
        openTrade(server);
        if (atOnce) {
            savesEndAtOnce();
        }

        dieDuringPayout(false, owner);
        assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        respawn(owner);

        assertReceivedOnce(owner, OFFER);
        assertThat(emeralds(partner)).isZero();
    }

    /** The payment has gone through, so the trade counts as completed and the buyer keeps the claim to the items. */
    @ParameterizedTest(name = "the save ends at once: {0}")
    @ValueSource(booleans = {true, false})
    void aDeadBuyerGetsTheItemsAfterTheRespawnAlthoughThePayoutBrokeOff(boolean atOnce, ServerMock server) throws Exception {
        openTrade(server);
        if (atOnce) {
            savesEndAtOnce();
        }
        owner.setLevel(5);
        trade.setExp(owner.getUniqueId(), 3);
        experienceBreaks = true;

        dieDuringPayout(true, partner);
        assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
        respawn(partner);

        assertReceivedOnce(partner, OFFER);
    }

    /** Another plugin prevents the death, the inventory is full, and the drop is refused before the call returns. */
    @ParameterizedTest(name = "the save ends at once: {0}")
    @ValueSource(booleans = {true, false})
    void anOfferRefusedAfterAPreventedDeathArrivesOnceThereIsRoom(boolean atOnce, ServerMock server) throws Exception {
        openTrade(server);
        fill(owner);
        refuseDrops(server);
        if (atOnce) {
            savesEndAtOnce();
        }
        var prevention = new Listener() {
            @EventHandler(priority = EventPriority.HIGHEST)
            public void onDeath(PlayerDeathEvent event) {
                event.setCancelled(true);
            }
        };
        server.getPluginManager().registerEvents(prevention, server.getPluginManager().getPlugin("UltiTools"));
        try {
            owner.setHealth(0);
        } finally {
            HandlerList.unregisterAll(prevention);
            HandlerList.unregisterAll(veto);
        }
        owner.setHealth(20);
        owner.getInventory().setItem(0, null);
        run();

        assertReceivedOnce(owner, OFFER);
    }

    @Test
    void aBuyerWhoIsStillDeadAtAStopFindsTheItemsAtTheNextJoin(ServerMock server) throws Exception {
        openTrade(server);
        returnsRefused = true;
        dieDuringPayout(true, partner);
        returnsRefused = false;

        stop(server);

        assertThat(emeralds(partner) + onTheGround()).isZero();
        assertKept(partner, OFFER);
    }

    /** The inventory is kept, so a death that ends the trade returns the offer at once as before. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aDeathThatKeepsTheInventoryReturnsTheOfferIntoIt(boolean prevented, ServerMock server) throws Exception {
        openTrade(server);
        var death = new Listener() {
            @EventHandler(priority = EventPriority.LOWEST)
            public void onDeath(PlayerDeathEvent event) {
                event.setKeepInventory(!prevented);
            }

            @EventHandler(priority = EventPriority.HIGHEST)
            public void onDeathLate(PlayerDeathEvent event) {
                event.setCancelled(prevented);
            }
        };
        server.getPluginManager().registerEvents(death, server.getPluginManager().getPlugin("UltiTools"));
        owner.getWorld().setGameRule(GameRule.KEEP_INVENTORY, !prevented); // the test server reads this, not the event
        try {
            owner.setHealth(0);
        } finally {
            owner.getWorld().setGameRule(GameRule.KEEP_INVENTORY, false);
            HandlerList.unregisterAll(death);
        }

        assertThat(emeralds(owner)).isEqualTo(OFFER);
        run();
        assertThat(emeralds(owner)).isEqualTo(OFFER);
        assertThat(rows(owner)).isEmpty();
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
        UltiTradeTestHelper.setField(trades, "economy", null);
        UltiTradeTestHelper.setField(trades, "returnWriter", (Executor) Thread::startVirtualThread);
        owner = join(server, "Owner");
        partner = join(server, "Partner");
        onlyItemsOfThisTest();
        trades.startTrade(owner, partner);
        time.advanceTicks(5);
        trade = trades.getSession(owner.getUniqueId());
        offer(server, owner, new ItemStack(Material.EMERALD, OFFER));
        PendingReturnJoins.awaitStakes(trade);
        assertThat(rows(owner)).singleElement().matches(StakeJournal::active);
    }

    /** The database ends the save of a return within the call that starts it. */
    private void savesEndAtOnce() throws Exception {
        UltiTradeTestHelper.setField(trades, "returnWriter", (Executor) Runnable::run);
    }

    /** The payment, which the partner makes, kills {@code dead} before the economy answers. */
    private void killWhilePaying(boolean paid, PlayerMock... dead) throws Exception {
        trade.setMoney(partner.getUniqueId(), 1);
        economy(paid, dead);
    }

    private void dieDuringPayout(boolean paid, PlayerMock... dead) throws Exception {
        killWhilePaying(paid, dead);
        trades.completeTrade(trade);
        journal().pending().join();
        run();
    }

    private Economy economy(boolean pays, PlayerMock... dead) throws Exception {
        var economy = mock(Economy.class);
        when(economy.getBalance(any(OfflinePlayer.class))).thenReturn(1000.0);
        when(economy.withdrawPlayer(any(OfflinePlayer.class), anyDouble())).thenAnswer(call -> {
            for (PlayerMock player : dead) {
                player.setHealth(0);
            }
            return new EconomyResponse(0, 0, pays ? EconomyResponse.ResponseType.SUCCESS
                    : EconomyResponse.ResponseType.FAILURE, null);
        });
        when(economy.depositPlayer(any(OfflinePlayer.class), anyDouble()))
                .thenReturn(new EconomyResponse(0, 0, EconomyResponse.ResponseType.SUCCESS, null));
        UltiTradeTestHelper.setField(trades, "economy", economy);
        return economy;
    }

    /** Both have confirmed, and the money and the items would move on the next tick. */
    private void settleWhileDead(PlayerMock... dead) {
        trades.completeTrade(trade);
        assertThat(trade.getState()).as("precondition").isEqualTo(TradeSession.TradeState.SETTLING);
        for (PlayerMock player : dead) {
            player.setHealth(0);
        }
        journal().pending().join();
        run();
    }

    private void respawn(PlayerMock player) {
        player.respawn();
        run();
    }

    /** {@code player} has the items, and neither time nor a join brings them again. */
    private void assertReceivedOnce(PlayerMock player, int amount) {
        assertThat(emeralds(player)).isEqualTo(amount);
        assertThat(rows(player)).isEmpty();
        time.advanceTicks(400);
        run();
        PendingReturnJoins.join(trades, player);
        assertThat(emeralds(player)).isEqualTo(amount);
        assertThat(onTheGround()).isZero();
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

    private void offer(ServerMock server, PlayerMock player, ItemStack item) {
        var view = player.getOpenInventory();
        // Without the window the event below is one that the test server skips the test for.
        assertThat(view.getTopInventory().getSize()).as("the trade window is open").isEqualTo(54);
        view.setCursor(item);
        server.getPluginManager().callEvent(new InventoryClickEvent(view, InventoryType.SlotType.CONTAINER,
                TradeGUI.YOUR_SLOTS[0], ClickType.LEFT, InventoryAction.PLACE_ALL));
        PendingReturnJoins.awaitStakes(trade);
    }

    private void onlyItemsOfThisTest() {
        owner.getWorld().getEntitiesByClass(Item.class).forEach(Item::remove);
    }

    private PlayerMock join(ServerMock server, String name) {
        PlayerMock player = new PlayerMock(server, name, UUID.randomUUID()) {
            @Override
            public void saveData() {
                // The inventory of this object is what the test reads.
            }

            @Override
            public void giveExp(int amount) {
                if (experienceBreaks) {
                    throw new IllegalStateException("experience cannot be given");
                }
                super.giveExp(amount);
            }

            /** A server takes the experience at the respawn, the test server already at the death. */
            @Override
            public void setHealth(double health) {
                int level = getLevel();
                float progress = getExp();
                super.setHealth(health);
                setLevel(level);
                setExp(progress);
            }

            /** Shows whether a dead player was given anything. A server takes only the experience, not the items. */
            @Override
            public PlayerRespawnEvent respawn() {
                if (!Boolean.TRUE.equals(getWorld().getGameRuleValue(GameRule.KEEP_INVENTORY))) {
                    getInventory().clear();
                    setLevel(0);
                    setExp(0);
                }
                return super.respawn();
            }

            @Override
            public boolean isDead() {
                return getHealth() <= 0 || super.isDead(); // on a server it is true during the death event already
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
        assertKept(player, Material.EMERALD, amount);
    }

    private void assertKept(PlayerMock player, Material type, int amount) throws Exception {
        assertThat(rows(player)).singleElement().satisfies(row -> {
            assertThat(row.getDeliveryToken()).isNull();
            assertThat(TradeService.deserializeStacks(row.getItems()))
                    .containsExactly(new ItemStack(type, amount));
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

    /** The owners that the dropped items have in the event that announces them. */
    private List<UUID> ownersAtTheSpawn(ServerMock server, ThrowingRunnable action) throws Exception {
        List<UUID> owners = new ArrayList<>();
        var witness = new Listener() {
            @EventHandler
            public void onSpawn(ItemSpawnEvent event) {
                owners.add(event.getEntity().getOwner());
                if (!ReservedDrops.isReserved(event.getEntity()) || event.getEntity().canMobPickup()) {
                    unreservedAtTheSpawn++;
                }
            }
        };
        server.getPluginManager().registerEvents(witness, server.getPluginManager().getPlugin("UltiTools"));
        try {
            action.run();
        } finally {
            HandlerList.unregisterAll(witness);
        }
        return owners;
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    /** What fits is in the inventory, the rest is on the ground for this player only, and nothing is saved as well. */
    private void assertHandedOver(PlayerMock player, Room room, List<UUID> ownersAtTheSpawn) {
        assertThat(emeralds(player)).isEqualTo(room.amount + (room == Room.SOME ? 60 : 0));
        if (room == Room.ENOUGH) {
            assertThat(ownersAtTheSpawn).isEmpty();
            assertThat(onTheGround()).isZero();
        } else {
            assertThat(ownersAtTheSpawn).containsExactly(player.getUniqueId());
            assertThat(landed()).containsOnly(Map.entry(player.getUniqueId(), OFFER - room.amount));
            assertThat(unreservedAtTheSpawn).as("items that a hopper or a mob could take").isZero();
        }
        assertThat(rows(player)).isEmpty();
    }

    /** How many items lie on the ground for each owner; those of nobody count for {@link #NOBODY}. */
    private Map<UUID, Integer> landed() {
        Map<UUID, Integer> landed = new HashMap<>();
        for (Item item : owner.getWorld().getEntitiesByClass(Item.class)) {
            landed.merge(Objects.requireNonNullElse(item.getOwner(), NOBODY), item.getItemStack().getAmount(), Integer::sum);
        }
        return landed;
    }

    private int onTheGround() {
        return owner.getWorld().getEntitiesByClass(Item.class).stream().map(Item::getItemStack)
                .filter(item -> item.getType() == Material.EMERALD || item.getType() == Material.DIAMOND)
                .mapToInt(ItemStack::getAmount).sum();
    }

    private static int emeralds(PlayerMock player) {
        return count(player, Material.EMERALD);
    }

    private static int count(PlayerMock player, Material type) {
        return Arrays.stream(player.getInventory().getContents()).filter(Objects::nonNull)
                .filter(item -> item.getType() == type).mapToInt(ItemStack::getAmount).sum();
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
