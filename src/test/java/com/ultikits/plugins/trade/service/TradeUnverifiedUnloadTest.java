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
import com.ultikits.ultitools.ui.ContainerState;
import com.ultikits.ultitools.ui.SlotContainer;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Item;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@UltiToolsTest(UltiTrade.class)
class TradeUnverifiedUnloadTest {
    private TradeService trades;
    private static final AtomicInteger nextPlayer = new AtomicInteger();

    @ParameterizedTest
    @ValueSource(strings = {"[SQLITE_BUSY] database is locked",
            "[SQLITE_BUSY_SNAPSHOT] Another database connection has already written to the database"})
    @SuppressWarnings("unchecked")
    void busyConversionRetriesWithoutRedirectingTheOwnersOffer(String refusal, ServerMock server) throws Exception {
        var fixture = openTrade(server);
        DataOperator<PendingStakeReturn> busy = mock(DataOperator.class, delegatesTo(fixture.storage()));
        var attempts = new AtomicInteger();
        doAnswer(invocation -> {
            if (attempts.incrementAndGet() == 1) {
                throw new IllegalStateException(new java.sql.SQLException(refusal));
            }
            fixture.storage().insert(invocation.getArgument(0));
            return null;
        }).when(busy).insert(any(PendingStakeReturn.class));
        writeReturnsInline(busy);
        disconnectAndCancel(server, fixture);
        fixture.time().advanceTicks(40);
        trades.cleanupExpiredTradeWindows();
        assertThat(countStake(fixture.partner())).isZero();
        assertThat(fixture.partner().getWorld().getEntitiesByClass(Item.class)).isEmpty();
        assertThat(fixture.storage().getById(fixture.sourceId())).isNotNull()
                .extracting(PendingStakeReturn::getOwnerUuid).isEqualTo(fixture.owner().getUniqueId().toString());
        assertThat(attempts.get()).isEqualTo(2);
        unregister(fixture);
    }

    @Test
    void unregisterDoesNotReturnAnUnverifiedStakeToAnOwnerWhoHasRejoined(ServerMock server) throws Exception {
        var fixture = openTrade(server);
        var fault = new StoreFault(fixture, true);

        disconnectAndCancel(server, fixture);
        assertThat(fault.reads.get()).isEqualTo(2);
        assertThat(fixture.trade().getState()).isEqualTo(TradeSession.TradeState.CANCELLING);
        assertHeldInTransit(fixture);
        assertThat(fixture.storage().getById(fixture.sourceId())).satisfies(pending -> {
            assertThat(pending.getOwnerUuid()).isEqualTo(fixture.owner().getUniqueId().toString());
            assertThat(pending.getDeliveryToken()).isNull();
            assertThat(TradeService.deserializeStacks(pending.getItems())).containsExactly(fixture.stack());
        });

        var returned = rejoin(server, fixture);
        assertThat(countStake(returned)).isZero();
        assertHeldInTransit(fixture);
        assertDiagnostic(fixture, unregister(fixture));

        assertThat(fixture.manager().getPluginList()).doesNotContain(fixture.module());
        verify(fault.operator, times(1)).insert(any(PendingStakeReturn.class));
        assertThat(fixture.storage().getById(fixture.sourceId())).isNotNull();
        assertThat(countStake(returned))
                .as("items in the owner's inventory while a claimable row for the same stake still exists")
                .isZero();
    }

    @Test
    void firstInsertStartsOnlyAfterTheContainerHasEndedAndTheModuleHoldsTheStake(ServerMock server) throws Exception {
        var fixture = openTrade(server);
        Map<UUID, TradeSession.StakeSource> sources = UltiTradeTestHelper.getField(fixture.trade(), "stakes");
        var source = spy(sources.get(fixture.owner().getUniqueId()));
        sources.put(fixture.owner().getUniqueId(), source);
        var fault = new StoreFault(fixture, true);
        doAnswer(invocation -> {
            assertHeldInTransit(fixture);
            PendingStakeReturn row = invocation.getArgument(0);
            assertThat(row.getId()).isEqualTo(fixture.sourceId());
            assertThat(TradeService.deserializeStacks(row.getItems())).containsExactly(fixture.stack());
            fixture.storage().insert(row);
            return null;
        }).when(fault.operator).insert(any(PendingStakeReturn.class));

        disconnectAndCancel(server, fixture);

        var order = inOrder(source, fault.operator);
        order.verify(source).drain();
        order.verify(fault.operator).insert(any(PendingStakeReturn.class));
        assertHeldInTransit(fixture);
        fault.readable.set(true);
        assertThat(unregister(fixture)).isEmpty();
    }

    @Test
    void restoredReadBackReleasesTheHeldStakeAndThenTheOwnerClaimsOnlyOnce(ServerMock server) throws Exception {
        var fixture = openTrade(server);
        var fault = new StoreFault(fixture, true);
        disconnectAndCancel(server, fixture);
        var returned = rejoin(server, fixture);
        assertThat(countStake(returned)).isZero();
        assertHeldInTransit(fixture);

        fault.readable.set(true);
        fixture.time().advanceTicks(20);
        PendingReturnJoins.join(trades, returned);
        assertThat(countStake(returned)).isEqualTo(fixture.stack().getAmount());
        assertThat(transfers()).doesNotContainKey(fixture.sourceId());
        assertThat(fixture.storage().getById(fixture.sourceId())).isNull();
        assertThat(unregister(fixture)).isEmpty();
        assertThat(countStake(returned)).isEqualTo(fixture.stack().getAmount());
    }

    /**
     * A return that is written in the background, behind a write check for somebody else: its failed read-back is
     * noticed a tick later than an inline one, and so is the next try. The stake stays held until then, and the
     * scheduled tasks hand it over once, without another join.
     */
    @Test
    void readBackThatFailsInTheBackgroundOnlyDelaysTheHandOver(ServerMock server) throws Exception {
        var fixture = openTrade(server);
        var check = new CountDownLatch(1);
        var ending = new CountDownLatch(1);
        var fault = new StoreFault(fixture, true);
        queueWriteCheck(server, fixture, check);
        var logged = new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (record.getMessage().contains("readback failed: " + fixture.sourceId())) {
                    await(ending); // the try has failed, but has not ended
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        fixture.logger().addHandler(logged);
        PlayerMock returned;
        try {
            disconnectAndCancel(server, fixture);
            assertThat(fault.reads.get()).as("the write waits for the check").isZero();
            check.countDown();
            returned = rejoin(server, fixture);
            ending.countDown();
            PendingReturnJoins.awaitWrites(trades);
        } finally {
            check.countDown();
            ending.countDown();
            fixture.logger().removeHandler(logged);
        }
        assertThat(fault.reads.get()).isEqualTo(2);

        fault.readable.set(true);
        fixture.time().advanceTicks(20);
        PendingReturnJoins.join(trades, returned);
        assertThat(countStake(returned)).as("one tick before the next try").isZero();
        assertHeldInTransit(fixture);
        assertThat(fixture.storage().getById(fixture.sourceId())).isNotNull();

        fixture.time().advanceTicks(20); // the next clean-up task tries again, and asks for the read
        PendingReturnJoins.awaitReads(trades);
        fixture.time().advanceTicks(2);
        assertThat(countStake(returned)).isEqualTo(fixture.stack().getAmount());
        assertThat(transfers()).doesNotContainKey(fixture.sourceId());
        assertThat(fixture.storage().getById(fixture.sourceId())).isNull();
        PendingReturnJoins.join(trades, returned);
        assertThat(unregister(fixture)).isEmpty();
        assertThat(countStake(returned)).isEqualTo(fixture.stack().getAmount());
    }

    /** Somebody else's saved stake asks whether the database takes writes; the answer waits for {@code gate}. */
    private void queueWriteCheck(ServerMock server, Fixture fixture, CountDownLatch gate) throws Exception {
        var waiting = savingPlayer(server, "Waiting" + nextPlayer.incrementAndGet(), UUID.randomUUID());
        var row = new PendingStakeReturn();
        row.setOwnerUuid(waiting.getUniqueId().toString());
        row.setItems(TradeService.serializeStacks(List.of(new ItemStack(Material.DIAMOND))));
        row.setStackCount(1);
        row.setCreatedAt(System.currentTimeMillis());
        fixture.storage().insert(row);
        server.addPlayer(waiting); // after the insert, so that the look-up of the join already finds the row
        // An earlier test's check has ended by now, but its result would still count as fresh when it is taken.
        UltiTradeTestHelper.setField(trades, "writeCheck", null);
        UltiTradeTestHelper.setField(trades, "lastWritable", null);
        Executor writer = UltiTradeTestHelper.getField(trades, "returnWriter");
        UltiTradeTestHelper.setField(trades, "returnWriter", (Executor) task -> Thread.startVirtualThread(() -> {
            await(gate);
            task.run();
        }));
        trades.deliverPendingReturns(waiting);
        PendingReturnJoins.awaitReads(trades);
        fixture.time().advanceTicks(1);
        assertThat(UltiTradeTestHelper.<CompletableFuture<?>>getField(trades, "writeCheck")).isNotDone();
        UltiTradeTestHelper.setField(trades, "returnWriter", writer);
    }

    private static void await(CountDownLatch gate) {
        try {
            assertThat(gate.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException interrupted) {
            throw new AssertionError(interrupted);
        }
    }

    enum UncommittedWrite {
        UNREADABLE_AT_UNLOAD, LOCAL_EMPTY_AT_UNLOAD, SHARED_EMPTY_AT_UNLOAD
    }

    @ParameterizedTest
    @EnumSource(UncommittedWrite.class)
    void unloadNeverGuessesThatAnUncommittedWriteFailed(UncommittedWrite readBack, ServerMock server) throws Exception {
        var fixture = openTrade(server);
        var fault = new StoreFault(fixture, false);
        UltiTradeTestHelper.setField(trades, "localPendingStore", readBack != UncommittedWrite.SHARED_EMPTY_AT_UNLOAD);
        disconnectAndCancel(server, fixture);
        assertHeldInTransit(fixture);
        assertThat(fixture.storage().getById(fixture.sourceId())).isNull();
        if (readBack == UncommittedWrite.SHARED_EMPTY_AT_UNLOAD) {
            fault.readable.set(true);
            fixture.time().advanceTicks(20);
            trades.cleanupExpiredTradeWindows();
        }
        var returned = rejoin(server, fixture);
        PendingReturnJoins.join(trades, returned);
        assertThat(countStake(returned)).isZero();
        assertHeldInTransit(fixture);

        if (readBack == UncommittedWrite.LOCAL_EMPTY_AT_UNLOAD) {
            fault.readable.set(true);
        }
        var errors = unregister(fixture);

        if (readBack == UncommittedWrite.LOCAL_EMPTY_AT_UNLOAD) {
            assertThat(countStake(returned)).isEqualTo(fixture.stack().getAmount());
            assertThat(errors).isEmpty();
        } else {
            assertThat(countStake(returned)).isZero();
            assertDiagnostic(fixture, errors);
        }
        verify(fault.operator, times(1)).insert(any(PendingStakeReturn.class));
        assertThat(fixture.storage().getById(fixture.sourceId())).isNull();
        assertThat(fixture.container().state()).isEqualTo(ContainerState.ENDED);
        assertThat(transfers()).isEmpty();
        assertThat(countStake(fixture.partner())).isZero();
        assertThat(returned.getWorld().getEntitiesByClass(Item.class)).isEmpty();
    }

    @Test
    void rejectedDrainLeavesTheFrameworkAsTheOnlyOwnerAndDoesNotStartAWrite(ServerMock server) throws Exception {
        var fixture = openTrade(server);
        Map<UUID, TradeSession.StakeSource> sources = UltiTradeTestHelper.getField(fixture.trade(), "stakes");
        var source = spy(sources.get(fixture.owner().getUniqueId()));
        doThrow(new IllegalStateException("unloading: drain refused")).when(source).drain();
        sources.put(fixture.owner().getUniqueId(), source);

        disconnectAndCancel(server, fixture);

        verify(source).drain();
        assertThat(fixture.container().state()).isEqualTo(ContainerState.READ_ONLY);
        assertThat(fixture.trade().snapshotStake(fixture.owner().getUniqueId())).containsExactly(fixture.stack());
        var audit = CompletableFuture.supplyAsync(() -> fixture.trade().getPlayerItems(fixture.owner().getUniqueId()));
        assertThat(audit.get(5, TimeUnit.SECONDS).values()).containsExactly(fixture.stack());
        assertThat(fixture.storage().getById(fixture.sourceId())).isNull();
        var rejected = transfers().get(fixture.sourceId());
        if (rejected != null) {
            assertThat(UltiTradeTestHelper.<List<ItemStack>>getField(rejected, "taken")).isNull();
        }

        assertThat(unregister(fixture)).isEmpty();
        assertThat(transfers()).isEmpty();
        assertThat(fixture.storage().getById(fixture.sourceId())).satisfies(row -> {
            assertThat(row.getId()).isEqualTo(fixture.sourceId());
            assertThat(TradeService.deserializeStacks(row.getItems())).containsExactly(fixture.stack());
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void unloadDiagnosticDistinguishesKnownMissingWriteFromUnknownOutcome(boolean readable, ServerMock server)
            throws Exception {
        var fixture = openTrade(server);
        var fault = new StoreFault(fixture, false);
        fault.readable.set(readable);
        UltiTradeTestHelper.setField(trades, "localPendingStore", true);
        server.getPlayerList().disconnectPlayer(fixture.owner());
        assertThat(server.getPlayer(fixture.owner().getUniqueId())).isNull();
        assertThat(fixture.trade().snapshotStake(fixture.owner().getUniqueId())).containsExactly(fixture.stack());

        var errors = unregister(fixture);

        verify(fault.operator, times(1)).insert(any(PendingStakeReturn.class));
        assertThat(fixture.storage().getById(fixture.sourceId())).isNull();
        assertThat(errors).singleElement().satisfies(message -> assertThat(message)
                .contains(readable ? "unloaded contents not written" : "unloaded contents return outcome unknown",
                        fixture.sourceId(), TradeService.serializeStacks(List.of(fixture.stack()))));
    }

    private record Fixture(PlayerMock partner, PlayerMock owner, TestTime time, TradeSession trade, ItemStack stack,
                           SlotContainer container, Logger logger, PluginManager manager, UltiToolsPlugin module,
                           DataOperator<PendingStakeReturn> storage) {
        String sourceId() {
            return trade.getSessionId() + "_" + owner.getUniqueId();
        }
    }

    private Fixture openTrade(ServerMock server) throws Exception {
        var framework = (UltiTools) server.getPluginManager().getPlugin("UltiTools");
        var manager = framework.getPluginManager();
        if (manager.getPluginList().stream().noneMatch(UltiTrade.class::isInstance)) {
            assertThat(manager.register(UltiTrade.class)).isTrue();
        }
        var module = manager.getPluginList().stream().filter(UltiTrade.class::isInstance).findFirst().orElseThrow();
        trades = module.getBeanRegistry().getBean(TradeService.class);
        int number = nextPlayer.incrementAndGet();
        var partner = server.addPlayer("StakePartner" + number);
        var owner = server.addPlayer("ReturnOwner" + number);
        var time = new TestTime(server);
        var stack = new ItemStack(Material.EMERALD, 5);
        stack.lore(List.of(Component.text("The entire held stack")));
        trades.startTrade(partner, owner);
        time.advanceTicks(5);
        var trade = trades.getSession(owner.getUniqueId());
        var view = owner.getOpenInventory();
        view.setCursor(stack.clone());
        server.getPluginManager().callEvent(new InventoryClickEvent(view, InventoryType.SlotType.CONTAINER,
                TradeGUI.YOUR_SLOTS[0], ClickType.LEFT, InventoryAction.PLACE_ALL));
        time.advanceTicks(3);
        UltiTradeTestHelper.<StakeJournal>getField(trades, "journal").pending().join();
        assertThat(trade.snapshotStake(owner.getUniqueId())).containsExactly(stack);
        Map<UUID, TradeSession.StakeSource> sources = UltiTradeTestHelper.getField(trade, "stakes");
        SlotContainer container = UltiTradeTestHelper.getField(sources.get(owner.getUniqueId()), "container");
        return new Fixture(partner, owner, time, trade, stack, container, framework.getLogger(), manager, module,
                module.getDataOperator(PendingStakeReturn.class));
    }

    /**
     * From now on returns go to {@code store} on the calling thread. A write that is still queued has to end first: a
     * recovered stake of an earlier test can have a write check under way, and the next return would run behind it on
     * that thread.
     */
    private void writeReturnsInline(DataOperator<PendingStakeReturn> store) throws Exception {
        PendingReturnJoins.awaitWrites(trades);
        UltiTradeTestHelper.setField(trades, "pendingReturns", store);
        UltiTradeTestHelper.setField(trades, "returnWriter", (Executor) Runnable::run);
    }

    private void disconnectAndCancel(ServerMock server, Fixture fixture) {
        server.getPlayerList().disconnectPlayer(fixture.owner());
        assertThat(server.getPlayer(fixture.owner().getUniqueId())).isNull();
        trades.cancelTrade(fixture.partner());
    }

    private static PlayerMock rejoin(ServerMock server, Fixture fixture) {
        var returned = savingPlayer(server, fixture.owner().getName(), fixture.owner().getUniqueId());
        server.addPlayer(returned);
        assertThat(server.getPlayer(fixture.owner().getUniqueId())).isSameAs(returned);
        return returned;
    }

    private static PlayerMock savingPlayer(ServerMock server, String name, UUID id) {
        return new PlayerMock(server, name, id) {
            @Override
            public void saveData() {
            }
        };
    }

    private Map<String, ?> transfers() throws Exception {
        return UltiTradeTestHelper.getField(trades, "stakeTransfers");
    }

    private void assertHeldInTransit(Fixture fixture) throws Exception {
        assertThat(fixture.container().state()).isEqualTo(ContainerState.ENDED);
        assertThat(fixture.trade().snapshotStake(fixture.owner().getUniqueId())).isEmpty();
        assertThat(transfers()).containsKey(fixture.sourceId());
        assertThat(heldItems(trades, fixture.trade(), fixture.owner().getUniqueId())).containsExactly(fixture.stack());
    }

    static List<ItemStack> heldItems(TradeService service, TradeSession trade, UUID owner) throws Exception {
        Map<String, ?> inTransit = UltiTradeTestHelper.getField(service, "stakeTransfers");
        return UltiTradeTestHelper.getField(inTransit.get(trade.getSessionId() + "_" + owner), "taken");
    }

    private List<String> unregister(Fixture fixture) throws Exception {
        List<String> messages = new ArrayList<>();
        var handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (record.getLevel() == Level.SEVERE && record.getMessage().contains(fixture.sourceId())) {
                    messages.add(record.getMessage());
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        fixture.logger().addHandler(handler);
        try {
            fixture.manager().unregister(fixture.module());
            fixture.time().advanceTicks(25);
        } finally {
            fixture.logger().removeHandler(handler);
        }
        return messages;
    }

    private static void assertDiagnostic(Fixture fixture, List<String> errors) {
        assertThat(errors).singleElement().satisfies(message -> assertThat(message)
                .contains("outcome unknown", fixture.sourceId(), "original owner " + fixture.owner().getUniqueId(),
                        "recipient " + fixture.owner().getUniqueId(), TradeService.serializeStacks(List.of(fixture.stack()))));
    }

    private static int countStake(PlayerMock player) {
        return Arrays.stream(player.getInventory().getContents()).filter(Objects::nonNull)
                .filter(item -> item.getType() == Material.EMERALD).mapToInt(ItemStack::getAmount).sum();
    }

    private final class StoreFault {
        final AtomicInteger reads = new AtomicInteger();
        final AtomicBoolean readable = new AtomicBoolean();
        final DataOperator<PendingStakeReturn> operator;

        @SuppressWarnings("unchecked")
        StoreFault(Fixture fixture, boolean commit) throws Exception {
            operator = mock(DataOperator.class, delegatesTo(fixture.storage()));
            doAnswer(invocation -> {
                if (reads.incrementAndGet() > 1 && !readable.get()) {
                    throw new IllegalStateException("pending return read-back still unavailable");
                }
                return fixture.storage().getById(fixture.sourceId());
            }).when(operator).getById(fixture.sourceId());
            if (!commit) {
                doThrow(new IllegalStateException("simulated failure before commit"))
                        .when(operator).insert(any(PendingStakeReturn.class));
            }
            writeReturnsInline(operator);
        }
    }
}
