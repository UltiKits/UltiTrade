package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.UltiTrade;
import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.trade.entity.PendingStakeReturn;
import com.ultikits.plugins.trade.i18n.CatalogueText;
import com.ultikits.plugins.trade.service.TradeService.HeldResolution;
import com.ultikits.plugins.trade.testsupport.InterleavingOperator;
import com.ultikits.plugins.trade.testsupport.MysqlTestDatabase;
import com.ultikits.plugins.trade.testsupport.SharedSqliteDatabase;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.interfaces.impl.data.json.SimpleJsonDataOperator;
import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * An administrator gives the items of an interrupted settlement back to the player who offered them
 * (UltiKits/UltiTrade#173). The rows are written by the module's own journal, as a server leaves them that ends
 * between the reservation of the offers and the payment, and are read through the framework's real storage.
 */
@DisplayName("/trade pending return gives an interrupted settlement's items back to their owner (UltiTrade#173)")
class TradeReturnHeldOfferTest {

    enum Storage { JSON, SQLITE, MYSQL }

    @TempDir
    Path dir;

    private ServerMock server;
    private ItemStack offer; // only a running test server can create it
    private AutoCloseable database = () -> { };
    /** Opens the storage once more, as another server sharing it does; JSON files have one user. */
    private Supplier<DataOperator<PendingStakeReturn>> open;
    private DataOperator<PendingStakeReturn> table;
    private PluginLogger logger;
    private PlayerMock seller;
    private PlayerMock buyer;
    private final UUID session = UUID.randomUUID();

    @BeforeEach
    void setUp() throws Exception {
        UltiTradeTestHelper.tearDown();
        server = MockBukkit.mock();
        offer = new ItemStack(Material.EMERALD, 7);
        seller = player("Seller");
        buyer = player("Buyer");
        store(Storage.SQLITE);
    }

    @AfterEach
    void tearDown() throws Exception {
        UltiTradeTestHelper.tearDown();
        database.close();
    }

    @ParameterizedTest
    @EnumSource(Storage.class)
    void theOwnerReceivesTheItemsOnceAndTheBuyerNothing(Storage storage) throws Exception {
        store(storage);
        var id = interruptedSettlement();
        var service = service(open.get());

        assertThat(service.returnHeld(id)).isEqualTo(HeldResolution.DONE);

        assertThat(rows()).singleElement().satisfies(row -> {
            assertThat(row.getOwnerUuid()).isEqualTo(seller.getUniqueId().toString());
            assertThat(row.getDeliveryToken()).isNull();
            assertThat(row.getStackCount()).isEqualTo(1);
            assertThat(TradeService.deserializeStacks(row.getItems())).containsExactly(offer);
        });
        assertThat(service.heldClaims()).isEmpty();
        PendingReturnJoins.join(service, buyer);
        PendingReturnJoins.join(service, seller);
        PendingReturnJoins.join(service, seller);
        assertThat(emeralds(buyer)).isZero();
        assertThat(emeralds(seller)).isEqualTo(7);
        assertThat(rows()).isEmpty();
        assertThat(service.returnHeld(id)).as("a second time").isEqualTo(HeldResolution.NOT_HELD);
    }

    @ParameterizedTest
    @EnumSource(Storage.class)
    void redeliverStillGivesTheItemsToTheBuyer(Storage storage) throws Exception {
        store(storage);
        var id = interruptedSettlement();
        var service = service(open.get());

        assertThat(service.redeliverHeld(id)).isEqualTo(HeldResolution.DONE);

        PendingReturnJoins.join(service, seller);
        PendingReturnJoins.join(service, buyer);
        assertThat(emeralds(seller)).isZero();
        assertThat(emeralds(buyer)).isEqualTo(7);
        assertThat(rows()).isEmpty();
    }

    @Test
    void anOwnerWhoIsOnlineReceivesTheItemsWithoutAJoin() throws Exception {
        var id = interruptedSettlement();
        server.addPlayer(seller);
        var service = service(open.get());

        service.returnHeld(id);
        PendingReturnJoins.finish(service, seller);

        assertThat(emeralds(seller)).isEqualTo(7);
        assertThat(rows()).isEmpty();
    }

    @Test
    void anOwnerWhoIsDeadReceivesTheItemsAfterTheRespawn() throws Exception {
        var id = interruptedSettlement();
        server.addPlayer(seller);
        seller.setHealth(0);
        var service = service(open.get());

        assertThat(service.returnHeld(id)).isEqualTo(HeldResolution.DONE);
        PendingReturnJoins.finish(service, seller);
        assertThat(emeralds(seller)).as("while dead").isZero();
        assertThat(rows()).as("while dead").hasSize(1);

        seller.respawn();
        PendingReturnJoins.finish(service, seller);
        assertThat(emeralds(seller)).isEqualTo(7);
        assertThat(rows()).isEmpty();
    }

    /** 4.0.0 did not store what was agreed, and builds before it separated the parts of the id with colons. */
    @ParameterizedTest
    @ValueSource(strings = {"stake_%s_%s", "stake:%s:%s"})
    void anEntryOfAnEarlierVersionNamesItsOwnerAndIsReturned(String format) throws Exception {
        var id = format.formatted(session, seller.getUniqueId());
        held(id, buyer, TradeService.serializeStacks(List.of(offer)));
        var service = service(open.get());

        assertThat(service.heldClaims()).singleElement().satisfies(claim -> {
            assertThat(claim.getTerms()).isNull();
            assertThat(claim.getOwnerName()).isEqualTo("Buyer");
            assertThat(claim.getOriginalOwnerUuid()).isEqualTo(seller.getUniqueId().toString());
            assertThat(claim.getOriginalOwnerName()).isEqualTo("Seller");
        });
        assertThat(service.returnHeld(id)).isEqualTo(HeldResolution.DONE);
        PendingReturnJoins.join(service, seller);
        assertThat(emeralds(seller)).isEqualTo(7);
        assertThat(rows()).isEmpty();
    }

    @Test
    void theListNamesTheOwnerByTheNameUsedInTheTrade() throws Exception {
        interruptedSettlement();

        assertThat(service(open.get()).heldClaims()).singleElement().satisfies(claim -> {
            assertThat(claim.getOwnerUuid()).isEqualTo(buyer.getUniqueId().toString());
            assertThat(claim.getOriginalOwnerUuid()).isEqualTo(seller.getUniqueId().toString());
            assertThat(claim.getOriginalOwnerName()).isEqualTo("NameInTheTrade");
        });
    }

    // ==================== Entries that no interrupted settlement left ====================

    @Test
    void anOrdinaryReturnThatWasNotConfirmedIsRefused() throws Exception {
        assertRefused(session + "_" + seller.getUniqueId(), seller, HeldResolution.NOT_SETTLEMENT);
        assertRefused("some-row", buyer, HeldResolution.NOT_SETTLEMENT);
    }

    /** The offer of an open trade, recovered after a crash, whose hand-over to its owner was not confirmed. */
    @Test
    void aRecoveredOfferWhoseHandOverWasNotConfirmedIsRefused() throws Exception {
        assertRefused("stake_" + session + "_" + seller.getUniqueId(), seller, HeldResolution.NOT_SETTLEMENT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"stake_", "stake_x", "stake_6e0f7a52-7d2c-4c5e-9f39-6f0d4a3a9a11",
            "stake_6e0f7a52-7d2c-4c5e-9f39-6f0d4a3a9a11_Seller", "stake_x_6e0f7a52-7d2c-4c5e-9f39-6f0d4a3a9a11"})
    void anIdWithoutAnOwnerIsRefused(String id) throws Exception {
        assertRefused(id, buyer, HeldResolution.OWNER_UNKNOWN);
    }

    /** The administrator found that the buyer had paid. The buyer may have the items, so the owner must not get them. */
    @Test
    void anOfferReleasedToTheBuyerWhoseHandOverWasNotConfirmedIsRefused() throws Exception {
        var id = interruptedSettlement();
        for (int crash = 0; crash < 2; crash++) {
            var service = service(open.get());
            assertThat(service.redeliverHeld(id)).isEqualTo(HeldResolution.DONE);
            var unsaved = new PlayerMock(server, "Buyer", buyer.getUniqueId()) {
                @Override
                public void saveData() {
                    throw new IllegalStateException("the server ends here");
                }
            };
            PendingReturnJoins.join(service, unsaved);
            var before = rows();
            assertThat(before).singleElement()
                    .matches(row -> TradeService.isClaimMarker(row.getDeliveryToken()), "held again");

            assertThat(service.heldClaims()).singleElement()
                    .satisfies(claim -> assertThat(claim.getOriginalOwnerUuid()).isNull());
            assertThat(service.returnHeld(id)).isEqualTo(HeldResolution.NOT_SETTLEMENT);
            assertThat(rows()).isEqualTo(before);
        }
        var service = service(open.get());
        service.redeliverHeld(id);
        PendingReturnJoins.join(service, buyer);
        assertThat(emeralds(buyer)).isEqualTo(7);
        assertThat(rows()).isEmpty();
    }

    @Test
    void anEntryThatIsNotHeldIsRefused() throws Exception {
        var journal = new StakeJournal(table, dir.resolve("server"), Set.of());
        var key = session + "_" + seller.getUniqueId();
        journal.save(key, seller.getUniqueId(), TradeService.serializeStacks(List.of(offer)), 1).join();
        var open = rows();
        var service = service(table);

        assertThat(service.returnHeld(StakeJournal.stakeId(key))).as("a trade in progress").isEqualTo(HeldResolution.NOT_HELD);
        assertThat(service.returnHeld("unknown")).isEqualTo(HeldResolution.NOT_HELD);
        assertThat(rows()).isEqualTo(open);
    }

    // ==================== Two decisions about one entry ====================

    @ParameterizedTest
    @ValueSource(strings = {"return", "redeliver", "void"})
    void aDecisionMadeOnAnotherServerJustBeforeStands(String other) throws Exception {
        var id = interruptedSettlement();
        var otherServer = service(open.get());
        var late = service(InterleavingOperator.beforeFirstUpdate(open.get(), () ->
                assertThat(decide(otherServer, other, id)).isEqualTo(HeldResolution.DONE)));

        assertThat(late.returnHeld(id)).isEqualTo(HeldResolution.NOT_HELD);

        PendingReturnJoins.join(late, seller);
        PendingReturnJoins.join(late, buyer);
        assertThat(emeralds(seller)).isEqualTo(other.equals("return") ? 7 : 0);
        assertThat(emeralds(buyer)).isEqualTo(other.equals("redeliver") ? 7 : 0);
        assertThat(rows()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(Storage.class)
    void ofDecisionsMadeAtTheSameTimeOneApplies(Storage storage) throws Exception {
        store(storage);
        var id = interruptedSettlement();
        var decisions = List.of("return", "redeliver", "return", "void");
        var start = new CyclicBarrier(decisions.size());
        try (var threads = Executors.newFixedThreadPool(decisions.size())) {
            var outcomes = new java.util.ArrayList<java.util.concurrent.Future<HeldResolution>>();
            for (var decision : decisions) {
                // All have read the held entry before the first of them writes.
                var service = service(InterleavingOperator.beforeFirstUpdate(open.get(), () -> {
                    try {
                        start.await(10, java.util.concurrent.TimeUnit.SECONDS);
                    } catch (Exception broken) {
                        throw new AssertionError(broken);
                    }
                }));
                outcomes.add(threads.submit(() -> decide(service, decision, id)));
            }
            var done = new java.util.ArrayList<String>();
            for (int i = 0; i < decisions.size(); i++) {
                if (outcomes.get(i).get() == HeldResolution.DONE) {
                    done.add(decisions.get(i));
                }
            }
            assertThat(done).hasSize(1);
            var service = service(open.get());
            PendingReturnJoins.join(service, seller);
            PendingReturnJoins.join(service, buyer);
            assertThat(emeralds(seller)).isEqualTo(done.getFirst().equals("return") ? 7 : 0);
            assertThat(emeralds(buyer)).isEqualTo(done.getFirst().equals("redeliver") ? 7 : 0);
            assertThat(rows()).isEmpty();
        }
    }

    // ==================== A write without an answer ====================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aWriteWithoutAnAnswerHandsNothingOverAndIsReportedAsUnknown(boolean stored) throws Exception {
        var id = interruptedSettlement();
        server.addPlayer(seller);
        var silent = service(failingUpdate(open.get(), stored));

        assertThat(silent.returnHeld(id)).isEqualTo(HeldResolution.FAILED);

        assertThat(silent.returnReads()).as("no hand-over was started").isEmpty();
        assertThat(emeralds(seller)).isZero();
        verify(logger).error(any(Throwable.class), argThat((String line) -> line.contains(id)
                && line.contains("unknown") && line.contains("/trade pending list")));
        // The list shows what the storage has: held, to be decided again, or on its way to the owner.
        var service = service(open.get());
        assertThat(service.heldClaims()).hasSize(stored ? 0 : 1);
        assertThat(service.returnHeld(id)).isEqualTo(stored ? HeldResolution.NOT_HELD : HeldResolution.DONE);
        PendingReturnJoins.join(service, seller);
        assertThat(emeralds(seller)).isEqualTo(7);
        assertThat(rows()).isEmpty();
    }

    // ==================== What the console says ====================

    @Test
    void theStartUpWarningNamesBothPlayersAndBothCommands() throws Exception {
        var id = interruptedSettlement();
        held("some-row", buyer, TradeService.serializeStacks(List.of(offer)));

        assertThat(service(open.get()).warnAboutHeldClaims()).isEqualTo(2);

        verify(logger, times(2)).warn(any(String.class)); // the count, and the one entry a settlement left
        verify(logger).warn(argThat((String line) -> line.contains("NameInTheTrade (" + seller.getUniqueId() + ")")
                && line.contains("Buyer (" + buyer.getUniqueId() + ")")
                && line.contains("/trade pending redeliver " + id) && line.contains("/trade pending return " + id)
                && line.contains("balances and inventories")));
    }

    @Test
    void theConsoleNamesWhoReceivesTheReturnedItems() throws Exception {
        var id = interruptedSettlement();

        service(open.get()).returnHeld(id);

        verify(logger).warn(argThat((String line) -> line.contains(id) && line.contains("EMERALD x7")
                && line.contains("NameInTheTrade (" + seller.getUniqueId() + ")")
                && line.contains("Buyer (" + buyer.getUniqueId() + ")")));
    }

    // ==================== Fixture ====================

    private void store(Storage storage) throws Exception {
        switch (storage) {
            case JSON -> {
                var files = new SimpleJsonDataOperator<>(Files.createTempDirectory(dir, "json").toString(),
                        PendingStakeReturn.class);
                open = () -> files;
            }
            case SQLITE -> {
                var shared = SharedSqliteDatabase.in(dir);
                open = () -> shared.openAs(PendingStakeReturn.class);
            }
            case MYSQL -> {
                var mysql = new MysqlTestDatabase();
                database = mysql;
                open = () -> mysql.openAs(PendingStakeReturn.class);
            }
        }
        table = open.get();
    }

    /** The offer is reserved for the buyer, and the server ends before the payment. */
    private String interruptedSettlement() {
        var key = session + "_" + seller.getUniqueId();
        var journal = new StakeJournal(table, dir.resolve("server"), Set.of());
        journal.save(key, seller.getUniqueId(), TradeService.serializeStacks(List.of(offer)), 1).join();
        var terms = new TradeTerms(seller.getUniqueId().toString(), "NameInTheTrade", 100, 5, 0, 0);
        journal.prepareSettlement(Map.of(key, new StakeJournal.Buyer(buyer.getUniqueId(), terms.toYaml())), marker()).join();
        new StakeJournal(table, dir.resolve("server"), Set.of()).pending().join(); // the next start
        assertThat(rows()).singleElement().satisfies(row -> {
            assertThat(row.getOwnerUuid()).isEqualTo(buyer.getUniqueId().toString());
            assertThat(TradeService.isClaimMarker(row.getDeliveryToken())).isTrue();
        });
        return StakeJournal.stakeId(key);
    }

    private static String marker() {
        return "claimed|" + UUID.randomUUID() + "|1759550400000|server-a";
    }

    private void held(String id, PlayerMock recipient, String items) {
        var row = new PendingStakeReturn();
        row.setId(id);
        row.setOwnerUuid(recipient.getUniqueId().toString());
        row.setItems("");
        row.setStackCount(1);
        row.setAfterDelivery(items);
        row.setDeliveryToken(marker());
        table.insert(row);
    }

    private void assertRefused(String id, PlayerMock recipient, HeldResolution reason) throws Exception {
        held(id, recipient, TradeService.serializeStacks(List.of(offer)));
        var before = rows();
        var service = service(open.get());

        assertThat(service.returnHeld(id)).isEqualTo(reason);

        assertThat(rows()).isEqualTo(before);
        assertThat(service.heldClaims()).filteredOn(claim -> claim.getId().equals(id)).singleElement()
                .satisfies(claim -> assertThat(claim.getOriginalOwnerUuid()).isNull());
        assertThat(service.redeliverHeld(id)).as("the other commands still work").isEqualTo(HeldResolution.DONE);
    }

    private static HeldResolution decide(TradeService service, String decision, String id) {
        Function<String, HeldResolution> command = switch (decision) {
            case "return" -> service::returnHeld;
            case "redeliver" -> service::redeliverHeld;
            default -> service::voidHeld;
        };
        return command.apply(id);
    }

    private List<PendingStakeReturn> rows() {
        return open.get().getAll();
    }

    private TradeService service(DataOperator<PendingStakeReturn> operator) throws Exception {
        UltiTrade plugin = mock(UltiTrade.class);
        logger = mock(PluginLogger.class);
        lenient().when(plugin.getLogger()).thenReturn(logger);
        CatalogueText.install(plugin, "en");
        TradeConfig config = UltiTradeTestHelper.createDefaultConfig();
        var service = new TradeService();
        UltiTradeTestHelper.setField(service, "plugin", plugin);
        CatalogueText.install(service, "en");
        UltiTradeTestHelper.setField(service, "config", config);
        UltiTradeTestHelper.setField(service, "pendingReturns", operator);
        UltiTradeTestHelper.setField(service, "returnWriter", (java.util.concurrent.Executor) Runnable::run);
        return service;
    }

    private PlayerMock player(String name) {
        var player = new PlayerMock(server, name, UUID.randomUUID()) {
            @Override
            public void saveData() {
                // The inventory of this object is what the test reads.
            }
        };
        server.getPlayerList().addOfflinePlayer(player); // has played here before: the name is known
        return player;
    }

    private static int emeralds(PlayerMock player) {
        return Arrays.stream(player.getInventory().getContents()).filter(Objects::nonNull)
                .filter(item -> item.getType() == Material.EMERALD).mapToInt(ItemStack::getAmount).sum();
    }

    /** The connection's read timeout ends the first update, which the storage has applied or has not. */
    @SuppressWarnings("unchecked")
    private static DataOperator<PendingStakeReturn> failingUpdate(DataOperator<PendingStakeReturn> operator, boolean stored) {
        return (DataOperator<PendingStakeReturn>) Proxy.newProxyInstance(DataOperator.class.getClassLoader(),
                new Class<?>[] {DataOperator.class}, (proxy, method, args) -> {
                    boolean update = method.getName().equals("updateIf");
                    if (update && !stored) {
                        throw new IllegalStateException("Read timed out");
                    }
                    Object result;
                    try {
                        result = method.invoke(operator, args);
                    } catch (InvocationTargetException failure) {
                        throw failure.getCause();
                    }
                    if (update) {
                        throw new IllegalStateException("Read timed out");
                    }
                    return result;
                });
    }
}
