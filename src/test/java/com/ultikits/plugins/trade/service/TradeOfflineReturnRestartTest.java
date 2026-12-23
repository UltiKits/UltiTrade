package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.UltiTrade;
import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.trade.entity.PendingStakeReturn;
import com.ultikits.plugins.trade.entity.TradeSession;
import com.ultikits.plugins.trade.i18n.CatalogueText;
import com.ultikits.plugins.trade.testsupport.MysqlTestDatabase;
import com.ultikits.plugins.trade.testsupport.SharedSqliteDatabase;
import com.ultikits.ultitools.interfaces.Cached;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.interfaces.impl.data.json.SimpleJsonDataOperator;
import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;
import com.ultikits.ultitools.text.Text;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockito.MockedStatic;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

/**
 * Both traders are offline when their trade is cancelled, neither has a usable last position, and the partner's return
 * is refused before it commits; the server then stops and starts on the same storage
 * ({@code ultitrade.persistence.pending-stake-return.redirect-both-offline-restart}, UltiKits/UltiTrade#106).
 * <p>
 * The storage is the framework's real operator for each backend, and the offers were saved while the trade was open, as
 * a real trade window saves them.
 */
@DisplayName("Offline returns survive a restart on every backend when the partner's save fails (UltiTrade#106)")
class TradeOfflineReturnRestartTest {

    @TempDir
    Path dir;

    private ServerMock server;
    private World world;
    private PlayerMock initiator;
    private PlayerMock partner;
    private ItemStack diamond;
    private ItemStack emerald;

    @BeforeEach
    void setUp() throws Exception {
        UltiTradeTestHelper.tearDown();
        server = MockBukkit.mock();
        world = server.addSimpleWorld("world");
        initiator = server.addPlayer("Initiator");
        partner = server.addPlayer("Partner");
        diamond = named(Material.DIAMOND, "Initiator's diamond");
        emerald = named(Material.EMERALD, "Partner's emerald");
        emerald.editMeta(meta -> {
            meta.setLore(List.of("staked, not traded"));
            meta.addEnchant(Enchantment.UNBREAKING, 2, true);
        });
    }

    @AfterEach
    void tearDown() throws Exception {
        UltiTradeTestHelper.tearDown();
    }

    private static ItemStack named(Material material, String name) {
        ItemStack item = new ItemStack(material);
        item.editMeta(meta -> meta.setDisplayName(name));
        return item;
    }

    /** SQLite and JSON belong to one server, so a row that is absent after the failure was certainly not written. */
    @ParameterizedTest
    @ValueSource(strings = {"sqlite", "json"})
    void theInitiatorReceivesBothOffersOnce(String backend) throws Exception {
        SharedSqliteDatabase sqlite = SharedSqliteDatabase.in(dir);
        Supplier<DataOperator<PendingStakeReturn>> open = backend.equals("sqlite")
                ? () -> sqlite.openAs(PendingStakeReturn.class)
                : () -> new SimpleJsonDataOperator<>(dir.resolve("returns").toString(), PendingStakeReturn.class);

        stopAfterCancellingWithBothOffline(open.get(), true);

        DataOperator<PendingStakeReturn> reopened = open.get();
        assertThat(reopened.getAll()).hasSize(2).allSatisfy(row -> {
            assertThat(row.getOwnerUuid()).isEqualTo(initiator.getUniqueId().toString());
            assertThat(row.getDeliveryToken()).isNull();
        });
        TradeService restarted = started(reopened, true);
        assertThat(joinTwice(restarted, initiator)).containsExactlyInAnyOrder(diamond, emerald);
        assertThat(joinTwice(restarted, partner)).isEmpty();
        assertThat(reopened.getAll()).isEmpty();
        assertThat(world.getEntitiesByClass(Item.class)).isEmpty();
    }

    /**
     * Servers may share a MySQL database, so an absent row may also have been written and already handed over elsewhere:
     * the partner's offer is not given to the initiator. The offer saved while the trade was open is still there and
     * goes back to the partner after the restart.
     */
    @Test
    void onMysqlEachTraderReceivesTheirOwnOfferOnce() throws Exception {
        try (MysqlTestDatabase mysql = new MysqlTestDatabase()) {
            stopAfterCancellingWithBothOffline(mysql.openAs(PendingStakeReturn.class), false);

            DataOperator<PendingStakeReturn> reopened = mysql.openAs(PendingStakeReturn.class);
            assertThat(reopened.getAll()).extracting(PendingStakeReturn::getOwnerUuid).containsExactlyInAnyOrder(
                    initiator.getUniqueId().toString(), partner.getUniqueId().toString());
            TradeService restarted = started(reopened, false);
            assertThat(joinTwice(restarted, initiator)).containsExactly(diamond);
            assertThat(joinTwice(restarted, partner)).containsExactly(emerald);
            assertThat(reopened.getAll()).isEmpty();
            assertThat(world.getEntitiesByClass(Item.class)).isEmpty();
        }
    }

    private void stopAfterCancellingWithBothOffline(DataOperator<PendingStakeReturn> storage, boolean local)
            throws Exception {
        TradeService service = started(refusingReturnsFor(partner.getUniqueId(), storage), local);
        StakeJournal journal = UltiTradeTestHelper.getField(service, "journal");
        TradeSession trade = new TradeSession(initiator, partner);
        stake(trade, journal, initiator, diamond);
        stake(trade, journal, partner, emerald);
        assertThat(storage.getAll()).hasSize(2).allMatch(StakeJournal::active);
        Map<UUID, TradeSession> active = UltiTradeTestHelper.getField(service, "activeSessions");
        active.put(trade.getSessionId(), trade);

        initiator.disconnect();
        partner.disconnect();
        OfflinePlayer nowhere = mock(OfflinePlayer.class);
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class, CALLS_REAL_METHODS)) {
            bukkit.when(() -> Bukkit.getOfflinePlayer(any(UUID.class))).thenReturn(nowhere);
            service.cancelTrade(trade, Text.plain("test"));
            service.shutdown();
        }
        if (storage instanceof Cached cached) {
            cached.flush(); // as a normal stop does
        }
    }

    private static void stake(TradeSession trade, StakeJournal journal, PlayerMock owner, ItemStack item) {
        offer(trade, owner, item);
        journal.save(trade.getSessionId() + "_" + owner.getUniqueId(), owner.getUniqueId(),
                TradeService.serializeStacks(List.of(item)), 1).join();
    }

    /** {@code owner} holds {@code item} in the trade window. */
    static void offer(TradeSession trade, PlayerMock owner, ItemStack item) {
        List<ItemStack> contents = new ArrayList<>(List.of(item));
        trade.bindStake(owner.getUniqueId(), new TradeSession.StakeSource() {
            @Override
            public List<ItemStack> contents() {
                return List.copyOf(contents);
            }

            @Override
            public boolean isEnded() {
                return false;
            }

            @Override
            public void freeze() {
                // Nobody edits this offer.
            }

            @Override
            public List<ItemStack> drain() {
                List<ItemStack> drained = List.copyOf(contents);
                contents.clear();
                return drained;
            }
        });
    }

    /** A service on {@code storage} as the module starts it, with this server's identity file. */
    private TradeService started(DataOperator<PendingStakeReturn> storage, boolean local) throws Exception {
        UltiTrade plugin = mock(UltiTrade.class);
        lenient().when(plugin.getLogger()).thenReturn(mock(PluginLogger.class));
        CatalogueText.install(plugin, "en");
        TradeConfig config = UltiTradeTestHelper.createDefaultConfig();
        lenient().when(config.isEnableSounds()).thenReturn(false);
        lenient().when(config.isEnableParticles()).thenReturn(false);
        StakeJournal journal = new StakeJournal(storage, dir.resolve("server-id"), Set.of());
        journal.pending().join();
        TradeService service = new TradeService();
        UltiTradeTestHelper.setField(service, "plugin", plugin);
        CatalogueText.install(service, "en");
        UltiTradeTestHelper.setField(service, "config", config);
        UltiTradeTestHelper.setField(service, "logService", mock(TradeLogService.class));
        UltiTradeTestHelper.setField(service, "pendingReturns", storage);
        UltiTradeTestHelper.setField(service, "returnWriter", (java.util.concurrent.Executor) Runnable::run);
        UltiTradeTestHelper.setField(service, "localPendingStore", local);
        UltiTradeTestHelper.setField(service, "journal", journal);
        return service;
    }

    /** {@code storage}, refusing a cancelled trade's return for {@code owner} before it reaches the database. */
    @SuppressWarnings("unchecked")
    private static DataOperator<PendingStakeReturn> refusingReturnsFor(UUID owner,
                                                                      DataOperator<PendingStakeReturn> storage) {
        return (DataOperator<PendingStakeReturn>) Proxy.newProxyInstance(DataOperator.class.getClassLoader(),
                new Class<?>[] {DataOperator.class}, (proxy, method, args) -> {
                    if (method.getName().equals("insert") && args[0] instanceof PendingStakeReturn row
                            && !StakeJournal.active(row) && owner.toString().equals(row.getOwnerUuid())) {
                        throw new IllegalStateException("refused before commit");
                    }
                    try {
                        return method.invoke(storage, args);
                    } catch (InvocationTargetException failure) {
                        throw failure.getCause();
                    }
                });
    }

    private List<ItemStack> joinTwice(TradeService service, PlayerMock who) {
        PlayerMock joined = new PlayerMock(server, who.getName(), who.getUniqueId()) {
            @Override
            public void saveData() {
                // MockBukkit does not implement it.
            }
        };
        PendingReturnJoins.join(service, joined);
        PendingReturnJoins.join(service, joined);
        return Arrays.stream(joined.getInventory().getContents()).filter(Objects::nonNull).toList();
    }
}
