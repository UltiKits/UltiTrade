package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.UltiTrade;
import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.entity.PendingStakeReturn;
import com.ultikits.plugins.trade.i18n.CatalogueText;
import com.ultikits.plugins.trade.testsupport.SharedSqliteDatabase;
import com.ultikits.ultitools.interfaces.DataOperator;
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

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

/**
 * A database that accepts a read and does not answer it must not hold the server when a player joins, and a look-up
 * without an answer must not count as "nothing saved" (UltiKits/UltiTrade#147).
 */
@Timeout(40)
class TradeJoinWhileDatabaseSilentTest {

    private static final String CLAIMED = "claimed|" + UUID.randomUUID() + "|1|survival";

    @TempDir
    Path dir;

    private final Thread serverThread = Thread.currentThread();
    /** The look-ups that have seen the list; their answer may still be held back. */
    private final AtomicInteger lookUps = new AtomicInteger();
    private final AtomicInteger readsOnTheServerThread = new AtomicInteger();
    private final List<String> errors = new ArrayList<>();
    /** While set, a look-up off the server thread waits for it; one on the server thread waits for three seconds. */
    private volatile CountDownLatch silent;
    private volatile boolean refuse;
    private volatile boolean refuseOnTheServerThread;

    private ServerMock server;
    private DataOperator<PendingStakeReturn> table;
    private TradeService service;
    private PlayerMock owner;

    @BeforeEach
    void setUp() throws Exception {
        UltiTradeTestHelper.tearDown();
        server = MockBukkit.mock();
        server.addSimpleWorld("world");
        table = SharedSqliteDatabase.in(dir).openAs(PendingStakeReturn.class);
        service = newService();
        owner = new PlayerMock(server, "Owner", UUID.randomUUID()) {
            @Override
            public void saveData() {
                // MockBukkit does not implement it.
            }
        };
        server.addPlayer(owner);
    }

    @AfterEach
    void tearDown() throws Exception {
        answer();
        UltiTradeTestHelper.tearDown();
    }

    @SuppressWarnings("unchecked")
    private TradeService newService() throws Exception {
        var delegate = delegatesTo(table);
        DataOperator<PendingStakeReturn> store = mock(DataOperator.class, invocation -> {
            if (!invocation.getMethod().getName().equals("getAll")) {
                return delegate.answer(invocation);
            }
            boolean onTheServerThread = Thread.currentThread() == serverThread;
            boolean refused = refuse || (onTheServerThread && refuseOnTheServerThread);
            Object rows = refused ? null : delegate.answer(invocation);
            CountDownLatch unanswered = silent;
            (onTheServerThread ? readsOnTheServerThread : lookUps).incrementAndGet();
            if (unanswered != null) {
                unanswered.await(onTheServerThread ? 3 : 30, TimeUnit.SECONDS);
            }
            if (refused) {
                throw new IllegalStateException("Communications link failure");
            }
            return rows;
        });
        UltiTrade plugin = mock(UltiTrade.class);
        PluginLogger logger = mock(PluginLogger.class, invocation -> {
            if (invocation.getMethod().getName().equals("error")) {
                errors.add(Arrays.toString(invocation.getArguments()));
            }
            return null;
        });
        lenient().when(plugin.getLogger()).thenReturn(logger);
        CatalogueText.install(plugin, "en");
        TradeService created = new TradeService();
        UltiTradeTestHelper.setField(created, "plugin", plugin);
        CatalogueText.install(created, "en");
        UltiTradeTestHelper.setField(created, "config", UltiTradeTestHelper.createDefaultConfig());
        UltiTradeTestHelper.setField(created, "logService", mock(TradeLogService.class));
        UltiTradeTestHelper.setField(created, "pendingReturns", store);
        return created;
    }

    private void save(int amount, String token) {
        String items = TradeService.serializeStacks(List.of(new ItemStack(Material.DIAMOND, amount)));
        PendingStakeReturn row = new PendingStakeReturn();
        row.setOwnerUuid(owner.getUniqueId().toString());
        row.setItems(token == null ? items : "");
        row.setAfterDelivery(token == null ? null : items);
        row.setStackCount(1);
        row.setDeliveryToken(token);
        table.insert(row);
    }

    private void goSilent() {
        silent = new CountDownLatch(1);
    }

    private void answer() {
        CountDownLatch waiting = silent;
        silent = null;
        if (waiting != null) {
            waiting.countDown();
        }
    }

    private void joinAndWaitForTheLookUp() throws InterruptedException {
        int before = lookUps.get();
        service.deliverPendingReturns(owner);
        for (long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10); lookUps.get() == before; Thread.sleep(1)) {
            assertThat(System.nanoTime()).as("the list is looked up off the server thread").isLessThan(end);
        }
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
        for (long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(15); !done.getAsBoolean(); Thread.sleep(1)) {
            assertThat(System.nanoTime()).isLessThan(end);
            tick();
        }
    }

    private int diamonds() {
        return Arrays.stream(owner.getInventory().getContents()).filter(Objects::nonNull)
                .filter(item -> item.getType() == Material.DIAMOND).mapToInt(ItemStack::getAmount).sum();
    }

    private void assertUnclaimed() {
        assertThat(diamonds()).isZero();
        assertThat(table.getAll()).isNotEmpty().allSatisfy(row -> {
            assertThat(row.getDeliveryToken()).isNull();
            assertThat(row.getItems()).isNotEmpty();
        });
    }

    private void assertReceivedOnce(int amount) throws InterruptedException {
        ticks(30);
        assertThat(diamonds()).isEqualTo(amount);
        assertThat(table.getAll()).isEmpty();
        assertThat(service.returnReads()).isEmpty();
    }

    @Test
    void aPlayerWithoutReturnsNeverHoldsTheServer() throws Exception {
        goSilent();
        long start = System.nanoTime();
        service.deliverPendingReturns(owner);
        ticks(20);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));

        answer();
        tickUntil(() -> service.returnReads().isEmpty());
        assertThat(lookUps).hasValue(1);
        assertThat(readsOnTheServerThread).hasValue(0);
        assertThat(owner.nextMessage()).isNull();
        assertThat(errors).isEmpty();
    }

    @Test
    void savedItemsArriveOnceWhenTheDatabaseAnswers() throws Exception {
        save(7, null);
        goSilent();
        joinAndWaitForTheLookUp();
        ticks(20);
        assertThat(readsOnTheServerThread).hasValue(0);
        assertUnclaimed();

        answer();
        tickUntil(() -> diamonds() > 0);
        assertReceivedOnce(7);
    }

    @Test
    void aFailedLookUpIsNotTakenForAnEmptyListAndIsRepeated() throws Exception {
        save(7, null);
        refuse = true;
        service.deliverPendingReturns(owner);
        ticks(1000);
        assertThat(lookUps).as("after 0, 5, 15 and 35 seconds").hasValue(4);
        assertThat(errors).singleElement().asString().contains("Owner", "Communications link failure");
        assertThat(owner.nextMessage()).as("whether anything is saved is not known").isNull();
        assertUnclaimed();

        refuse = false;
        tickUntil(() -> diamonds() > 0);
        assertReceivedOnce(7);
    }

    @Test
    void aReadThatFailsJustBeforeTheHandOverIsRepeated() throws Exception {
        save(7, null);
        refuseOnTheServerThread = true;
        service.deliverPendingReturns(owner);
        tickUntil(() -> !errors.isEmpty());
        assertUnclaimed();

        refuseOnTheServerThread = false;
        tickUntil(() -> diamonds() > 0);
        assertReceivedOnce(7);
        assertThat(errors).hasSize(1);
    }

    @Test
    void aReadThatKeepsFailingBeforeTheHandOverIsRepeatedLessAndLessOften() throws Exception {
        save(7, null);
        refuseOnTheServerThread = true;
        service.deliverPendingReturns(owner);
        ticks(1000);
        assertThat(readsOnTheServerThread).as("after about 0, 5, 15 and 35 seconds").hasValue(4);
        assertThat(errors).hasSize(1);
        assertUnclaimed();

        refuseOnTheServerThread = false;
        tickUntil(() -> diamonds() > 0);
        assertReceivedOnce(7);
    }

    /** The recovery writes in the background, and a hand-over on the server thread could wait for its lock. */
    @Test
    void savedItemsWaitWhileTheStakesOfTheLastRunAreReleased() throws Exception {
        save(7, null);
        joinAndWaitForTheLookUp();
        var recovery = new CompletableFuture<Void>();
        UltiTradeTestHelper.setField(service, "recovery", recovery);
        UltiTradeTestHelper.setField(service, "journal", new StakeJournal(table, dir.resolve("server-id"), Set.of()));
        PendingReturnJoins.awaitReads(service);
        ticks(60);
        assertUnclaimed();

        recovery.complete(null);
        tickUntil(() -> diamonds() > 0);
        assertReceivedOnce(7);
    }

    @Test
    void nothingIsLookedUpForAPlayerWhoLeft() throws Exception {
        save(7, null);
        refuse = true;
        service.deliverPendingReturns(owner);
        tickUntil(() -> !errors.isEmpty());
        owner.disconnect();
        ticks(400);
        assertThat(lookUps).hasValue(1);
        assertThat(service.returnReads()).isEmpty();
        assertUnclaimed();

        refuse = false;
        owner.reconnect();
        service.deliverPendingReturns(owner);
        tickUntil(() -> diamonds() > 0);
        assertReceivedOnce(7);
    }

    /** For example a trade on another server that ended while the player was between two joins here. */
    @Test
    void aReturnSavedAfterTheLookUpReadTheListIsFoundByTheNextJoin() throws Exception {
        goSilent();
        joinAndWaitForTheLookUp();
        owner.disconnect();
        ticks(2);
        save(7, null);
        owner.reconnect();
        service.deliverPendingReturns(owner);
        service.deliverPendingReturns(owner);
        ticks(2);
        assertThat(lookUps).as("one look-up at a time").hasValue(1);

        answer();
        tickUntil(() -> diamonds() > 0);
        assertThat(lookUps).hasValue(2);
        assertReceivedOnce(7);
    }

    @Test
    void aReturnTakenOnAnotherServerDuringTheLookUpIsNotGivenAgain() throws Exception {
        save(7, null);
        goSilent();
        joinAndWaitForTheLookUp();
        table.delById(table.getAll().getFirst().getId());

        answer();
        tickUntil(() -> service.returnReads().isEmpty());
        ticks(30);
        assertThat(diamonds()).isZero();
        assertThat(owner.nextMessage()).isNull();
    }

    @Test
    void aDeadPlayerReceivesTheItemsAfterRespawning() throws Exception {
        save(7, null);
        goSilent();
        joinAndWaitForTheLookUp();
        owner.setHealth(0);
        answer();
        ticks(60);
        assertUnclaimed();

        owner.respawn();
        tickUntil(() -> diamonds() > 0);
        assertReceivedOnce(7);
    }

    @Test
    void aPlayerWithOnlyHeldReturnsIsToldWithoutAReadOnTheServerThread() throws Exception {
        save(7, CLAIMED);
        goSilent();
        joinAndWaitForTheLookUp();
        answer();
        tickUntil(() -> service.returnReads().isEmpty());

        assertThat(owner.nextMessage()).contains("1");
        assertThat(owner.nextMessage()).isNull();
        assertThat(readsOnTheServerThread).hasValue(0);
        assertThat(diamonds()).isZero();
        assertThat(table.getAll()).singleElement().matches(row -> CLAIMED.equals(row.getDeliveryToken()));
    }

    @Test
    void aStopDoesNotWaitForTheLookUpAndLeavesTheReturn() throws Exception {
        save(7, null);
        goSilent();
        joinAndWaitForTheLookUp();
        long start = System.nanoTime();
        service.shutdown();
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));

        answer();
        ticks(30);
        assertThat(lookUps).hasValue(1);
        assertUnclaimed();
    }
}
