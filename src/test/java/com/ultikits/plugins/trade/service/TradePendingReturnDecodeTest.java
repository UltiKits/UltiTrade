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
import org.bukkit.configuration.serialization.ConfigurationSerializable;
import org.bukkit.configuration.serialization.ConfigurationSerialization;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

/**
 * A saved stake is read off the server thread (UltiKits/UltiTrade#106): the first read of an older item format runs
 * the server's data upgrade, which held a join for about 25 seconds.
 * <p>
 * The stored item here is one whose reading blocks until the test releases it, so every test acts while the read is
 * under way. The table is the framework's real SQLite operator.
 */
@Timeout(30)
@DisplayName("Reading a saved stake does not hold the server thread, and nothing is claimed until it is read (UltiTrade#106)")
class TradePendingReturnDecodeTest {

    /** A stored item whose reading blocks, as the first data upgrade does. Seven diamonds. */
    public static final class SlowItem implements ConfigurationSerializable {
        static volatile CountDownLatch release;
        static volatile CountDownLatch started;
        static volatile Thread reader;

        @Override
        public Map<String, Object> serialize() {
            return Map.of();
        }

        public static ItemStack deserialize(Map<String, Object> stored) throws InterruptedException {
            reader = Thread.currentThread();
            started.countDown();
            release.await(2, TimeUnit.SECONDS); // bounded: the old code gets here on the test's own thread
            return new ItemStack(Material.DIAMOND, 7);
        }
    }

    private static final String SLOW_STAKE = "items:\n- ==: slow-item\n  amount: 7\n";

    @TempDir
    Path dir;

    private ServerMock server;
    private DataOperator<PendingStakeReturn> table;
    private TradeService service;
    private PlayerMock owner;

    @BeforeEach
    void setUp() throws Exception {
        UltiTradeTestHelper.tearDown();
        server = MockBukkit.mock();
        server.addSimpleWorld("world");
        ConfigurationSerialization.registerClass(SlowItem.class, "slow-item");
        SlowItem.release = new CountDownLatch(1);
        SlowItem.started = new CountDownLatch(1);
        SlowItem.reader = null;
        table = SharedSqliteDatabase.in(dir).openAs(PendingStakeReturn.class);
        service = newService();
        owner = new PlayerMock(server, "Owner", UUID.randomUUID()) {
            @Override
            public void saveData() {
                // MockBukkit does not implement it; without it the hand-over would stay unconfirmed.
            }
        };
        server.addPlayer(owner);
        save(SLOW_STAKE);
    }

    @AfterEach
    void tearDown() throws Exception {
        SlowItem.release.countDown();
        ConfigurationSerialization.unregisterClass("slow-item");
        UltiTradeTestHelper.tearDown();
    }

    private TradeService newService() throws Exception {
        UltiTrade plugin = mock(UltiTrade.class);
        lenient().when(plugin.getLogger()).thenReturn(mock(PluginLogger.class));
        CatalogueText.install(plugin, "en");
        TradeConfig config = UltiTradeTestHelper.createDefaultConfig();
        lenient().when(config.isEnableSounds()).thenReturn(false);
        lenient().when(config.isEnableParticles()).thenReturn(false);
        TradeService created = new TradeService();
        UltiTradeTestHelper.setField(created, "plugin", plugin);
        CatalogueText.install(created, "en");
        UltiTradeTestHelper.setField(created, "config", config);
        UltiTradeTestHelper.setField(created, "logService", mock(TradeLogService.class));
        UltiTradeTestHelper.setField(created, "pendingReturns", table);
        return created;
    }

    private void save(String items) {
        PendingStakeReturn row = new PendingStakeReturn();
        row.setOwnerUuid(owner.getUniqueId().toString());
        row.setItems(items);
        row.setStackCount(1);
        table.insert(row);
    }

    private static int diamonds(PlayerMock player) {
        int count = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            count += item != null && item.getType() == Material.DIAMOND ? item.getAmount() : 0;
        }
        return count;
    }

    private void joinAndWaitForTheRead() throws InterruptedException {
        service.deliverPendingReturns(owner);
        assertThat(SlowItem.started.await(5, TimeUnit.SECONDS)).isTrue();
    }

    private void finishTheRead() {
        SlowItem.release.countDown();
        PendingReturnJoins.awaitReads(service);
    }

    private void assertUnclaimed() {
        assertThat(table.getAll()).singleElement().satisfies(row -> {
            assertThat(row.getItems()).isEqualTo(SLOW_STAKE);
            assertThat(row.getDeliveryToken()).isNull();
        });
        assertThat(diamonds(owner)).isZero();
    }

    @Test
    void theServerThreadIsNotHeldWhileTheStakeIsRead() throws Exception {
        joinAndWaitForTheRead();

        assertThat(SlowItem.reader).isNotSameAs(Thread.currentThread());
        service.refreshConfirmationCountdowns();
        assertUnclaimed();

        finishTheRead();
        service.refreshConfirmationCountdowns();
        assertThat(diamonds(owner)).isEqualTo(7);
        assertThat(table.getAll()).isEmpty();
    }

    @Test
    void askingAgainWhileTheStakeIsReadDeliversItOnce() throws Exception {
        joinAndWaitForTheRead();
        var firstRead = service.returnReads().iterator().next();
        service.deliverPendingReturns(owner);
        assertThat(service.returnReads()).singleElement().as("one read at a time").isSameAs(firstRead);
        owner.disconnect();
        service.refreshConfirmationCountdowns();
        owner.reconnect();
        service.deliverPendingReturns(owner);
        assertUnclaimed();

        finishTheRead();
        for (int tick = 0; tick < 3; tick++) {
            service.refreshConfirmationCountdowns();
        }
        service.deliverPendingReturns(owner);
        PendingReturnJoins.awaitReads(service);
        service.refreshConfirmationCountdowns();
        assertThat(diamonds(owner)).isEqualTo(7);
        assertThat(table.getAll()).isEmpty();
    }

    @Test
    void anOwnerWhoLeftReceivesTheStakeAtTheNextJoin() throws Exception {
        joinAndWaitForTheRead();
        owner.disconnect();
        finishTheRead();
        service.refreshConfirmationCountdowns();
        assertUnclaimed();

        owner.reconnect();
        PendingReturnJoins.join(service, owner);
        assertThat(diamonds(owner)).isEqualTo(7);
        assertThat(table.getAll()).isEmpty();
    }

    @Test
    void aStopDoesNotWaitForTheReadAndTheNextStartDeliversOnce() throws Exception {
        joinAndWaitForTheRead();
        long start = System.nanoTime();
        service.shutdown();
        assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)).isLessThan(1000);
        finishTheRead();
        service.refreshConfirmationCountdowns();
        assertUnclaimed();

        PendingReturnJoins.join(newService(), owner);
        assertThat(diamonds(owner)).isEqualTo(7);
        assertThat(table.getAll()).isEmpty();
    }

    @Test
    void aRowAnotherServerHandedOverMeanwhileIsNotDeliveredAgain() throws Exception {
        joinAndWaitForTheRead();
        PendingStakeReturn row = table.getAll().getFirst();
        row.setItems("");
        row.setAfterDelivery(SLOW_STAKE);
        row.setDeliveryToken("claimed|other|0|other");
        table.update(row);

        finishTheRead();
        service.refreshConfirmationCountdowns();
        assertThat(diamonds(owner)).isZero();
        assertThat(table.getAll()).singleElement().matches(held -> TradeService.isClaimMarker(held.getDeliveryToken()));
    }

    /**
     * A hand-over writes the player's data. Doing that between a click in the trade window and the save of the offer it
     * changed could store an inventory without the item before the offer that holds it.
     */
    @Test
    void aTradeOpenedWhileTheStakeIsReadIsNotTouchedAndTheStakeFollowsIt() throws Exception {
        joinAndWaitForTheRead();
        PlayerMock partner = server.addPlayer("Partner");
        TradeSession trade = new TradeSession(owner, partner);
        trade.setItem(owner.getUniqueId(), 0, new ItemStack(Material.EMERALD, 3));
        Map<UUID, TradeSession> active = UltiTradeTestHelper.getField(service, "activeSessions");
        Map<UUID, UUID> byPlayer = UltiTradeTestHelper.getField(service, "playerSessionMap");
        active.put(trade.getSessionId(), trade);
        byPlayer.put(owner.getUniqueId(), trade.getSessionId());
        byPlayer.put(partner.getUniqueId(), trade.getSessionId());

        finishTheRead();
        service.refreshConfirmationCountdowns();
        assertUnclaimed();
        assertThat(trade.snapshotStake(owner.getUniqueId())).containsExactly(new ItemStack(Material.EMERALD, 3));

        service.cancelTrade(trade, Text.plain("test"));
        service.refreshConfirmationCountdowns();
        assertThat(diamonds(owner)).isEqualTo(7);
        assertThat(owner.getInventory().contains(Material.EMERALD, 3)).isTrue();
        assertThat(table.getAll()).isEmpty();
    }

    /** The inventory of a dead player is discarded at respawn, so a stake added to it would be lost. */
    @Test
    void aDeadOwnerReceivesTheStakeAfterRespawning() throws Exception {
        joinAndWaitForTheRead();
        owner.setHealth(0);
        finishTheRead();
        service.refreshConfirmationCountdowns();
        assertUnclaimed();

        owner.respawn();
        service.refreshConfirmationCountdowns();
        assertThat(diamonds(owner)).isEqualTo(7);
        assertThat(table.getAll()).isEmpty();
    }
}
