package com.ultikits.plugins.trade.service;

import com.ultikits.ultitools.text.Text;

import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.trade.entity.TradeLogData;
import com.ultikits.plugins.trade.entity.TradeRequest;
import com.ultikits.plugins.trade.entity.TradeSession;
import com.cryptomorin.xseries.particles.XParticle;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.*;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("TradeService Tests")
class TradeServiceTest {

    private TradeService service;
    private TradeConfig config;
    private TradeLogService logService;
    private Economy economy;

    private Player player1;
    private Player player2;
    private UUID uuid1;
    private UUID uuid2;

    /** Monotonic clock shared by the service and the sessions built below, so a test can pass a lock. */
    private final java.util.concurrent.atomic.AtomicLong confirmationClock =
            new java.util.concurrent.atomic.AtomicLong();

    /**
     * Registers a running trade between player1 and player2 whose lifetimes (the open-window deadline
     * and the three-second confirmation lock) are read from {@link #confirmationClock}.
     */
    private TradeSession sessionWithConfirmationClock() throws Exception {
        UltiTradeTestHelper.setField(service, "nanoTime",
                (java.util.function.LongSupplier) confirmationClock::get);
        TradeSession session = new TradeSession(player1, player2, 0, confirmationClock::get);
        @SuppressWarnings("unchecked")
        Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
        @SuppressWarnings("unchecked")
        Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
        activeSessions.put(session.getSessionId(), session);
        playerSessionMap.put(uuid1, session.getSessionId());
        playerSessionMap.put(uuid2, session.getSessionId());
        return session;
    }

    @BeforeEach
    void setUp() throws Exception {
        UltiTradeTestHelper.setUp();

        config = UltiTradeTestHelper.createDefaultConfig();
        logService = mock(TradeLogService.class);
        economy = UltiTradeTestHelper.createMockEconomy();

        service = new TradeService();
        // The module plugin, whose language file the service reads (UltiKits/UltiTrade#16)
        UltiTradeTestHelper.setField(service, "plugin", UltiTradeTestHelper.getMockPlugin());
        com.ultikits.plugins.trade.i18n.CatalogueText.install(service, "zh");

        // Inject dependencies via reflection
        UltiTradeTestHelper.setField(service, "config", config);
        UltiTradeTestHelper.setField(service, "logService", logService);
        UltiTradeTestHelper.setField(service, "economy", economy);

        uuid1 = UUID.randomUUID();
        uuid2 = UUID.randomUUID();
        player1 = UltiTradeTestHelper.createMockPlayer("Player1", uuid1);
        player2 = UltiTradeTestHelper.createMockPlayer("Player2", uuid2);

        when(logService.isTradeEnabled(any())).thenReturn(true);
        when(logService.isBlocked(any(), any())).thenReturn(false);
    }

    @AfterEach
    void tearDown() throws Exception {
        UltiTradeTestHelper.tearDown();
    }

    @Nested
    @DisplayName("Economy Integration")
    class EconomyIntegration {

        @Test
        @DisplayName("hasEconomy should return true when economy is set")
        void hasEconomyTrue() {
            assertThat(service.hasEconomy()).isTrue();
        }

        @Test
        @DisplayName("hasEconomy should return false when economy is null")
        void hasEconomyFalse() throws Exception {
            UltiTradeTestHelper.setField(service, "economy", null);

            assertThat(service.hasEconomy()).isFalse();
        }

        @Test
        @DisplayName("hasEconomy should return false when money trade disabled")
        void hasEconomyDisabled() {
            when(config.isEnableMoneyTrade()).thenReturn(false);

            assertThat(service.hasEconomy()).isFalse();
        }

        @Test
        @DisplayName("getEconomy should return economy instance")
        void getEconomy() {
            assertThat(service.getEconomy()).isSameAs(economy);
        }

        @Test
        @DisplayName("getEconomy should return null when not set")
        void getEconomyNull() throws Exception {
            UltiTradeTestHelper.setField(service, "economy", null);
            assertThat(service.getEconomy()).isNull();
        }
    }

    @Nested
    @DisplayName("Session Management")
    class SessionManagement {

        @Test
        @DisplayName("getSession should return null for non-trading player")
        void getSessionNull() {
            assertThat(service.getSession(uuid1)).isNull();
        }

        @Test
        @DisplayName("isTrading should return false for non-trading player")
        void isTradingFalse() {
            assertThat(service.isTrading(uuid1)).isFalse();
        }

        @Test
        @DisplayName("isTrading should return true for trading player")
        void isTradingTrue() throws Exception {
            TradeSession session = new TradeSession(player1, player2);

            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            playerSessionMap.put(uuid1, session.getSessionId());

            assertThat(service.isTrading(uuid1)).isTrue();
        }

        @Test
        @DisplayName("getSession should return session for trading player")
        void getSessionForTradingPlayer() throws Exception {
            TradeSession session = new TradeSession(player1, player2);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());

            TradeSession result = service.getSession(uuid1);
            assertThat(result).isSameAs(session);
        }

        @Test
        @DisplayName("getSession should return null when session ID mapped but session removed")
        void getSessionOrphanedMapping() throws Exception {
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            playerSessionMap.put(uuid1, UUID.randomUUID());

            assertThat(service.getSession(uuid1)).isNull();
        }
    }

    /**
     * UltiKits/UltiTrade#64: a player's experience is read exactly, whatever float the server stores for the
     * level progress. Minecraft keeps the progress inside a level as a float fraction, so multiplying it back by the
     * points the level needs can land just under a whole number (3/13 x 13 = 2.9999998); truncating that lost one
     * point, so a player holding exactly 30 points could not offer 30.
     */
    @Nested
    @DisplayName("Experience is read exactly (UltiTrade#64)")
    class ExperienceExactness {

        /** Points needed to go from {@code level} to the next one (Minecraft's own table). */
        private int needed(int level) {
            return level >= 30 ? 112 + (level - 30) * 9 : level >= 15 ? 37 + (level - 15) * 5 : 7 + level * 2;
        }

        /** Stubs player1 with the level and progress Minecraft stores after {@code points} are given at once from zero. */
        private void holdGivenAtOnce(int points) {
            int level = 0;
            float progress = (float) points / (float) needed(0);
            while (progress >= 1.0F) {
                progress = (progress - 1.0F) * (float) needed(level);
                level++;
                progress /= (float) needed(level);
            }
            stub(level, progress);
        }

        /** Stubs player1 with the level and progress Minecraft stores after {@code points} single points are given one by one. */
        private void holdGivenOneByOne(int points) {
            int level = 0;
            float progress = 0.0F;
            for (int i = 0; i < points; i++) {
                progress += 1.0F / (float) needed(level);
                while (progress >= 1.0F) {
                    progress = (progress - 1.0F) * (float) needed(level);
                    level++;
                    progress /= (float) needed(level);
                }
            }
            stub(level, progress);
        }

        private void stub(int level, float progress) {
            when(player1.getLevel()).thenReturn(level);
            when(player1.getExp()).thenReturn(progress);
            when(player1.getExpToLevel()).thenReturn(needed(level));
        }

        @Test
        @DisplayName("a player holding exactly 30 points has 30 (level 3 plus 3 of 13)")
        void thirtyPointsAreThirty() {
            stub(3, 3.0F / 13.0F);
            assertThat(service.getTotalExperience(player1)).isEqualTo(30);
        }

        @Test
        @DisplayName("30 points given by the server's own command read back as 30")
        void thirtyPointsGivenAtOnce() {
            holdGivenAtOnce(30);
            assertThat(service.getTotalExperience(player1)).isEqualTo(30);
        }

        @Test
        @DisplayName("level boundaries read back exactly")
        void levelBoundaries() {
            for (int points : new int[] {0, 7, 16, 27, 352, 394, 1507, 1628}) {
                holdGivenAtOnce(points);
                assertThat(service.getTotalExperience(player1)).as("%d points", points).isEqualTo(points);
            }
        }

        @Test
        @DisplayName("mid-level amounts read back exactly")
        void midLevelAmounts() {
            for (int points : new int[] {3, 30, 100, 500, 1000, 2000, 5000}) {
                holdGivenAtOnce(points);
                assertThat(service.getTotalExperience(player1)).as("%d points", points).isEqualTo(points);
            }
        }

        @Test
        @DisplayName("every amount up to level 40, given at once or point by point, reads back exactly")
        void everyAmountReadsBack() {
            for (int points = 0; points <= 2920; points++) {
                holdGivenAtOnce(points);
                assertThat(service.getTotalExperience(player1)).as("%d points given at once", points).isEqualTo(points);
                holdGivenOneByOne(points);
                assertThat(service.getTotalExperience(player1)).as("%d points given one by one", points).isEqualTo(points);
            }
        }
    }

    /**
     * The experience tax is "offer x rate, fraction dropped" (floor) in exact decimal arithmetic. The product of an
     * int and a double rate lands just under a whole number for many rates (100 x 0.29 = 28.999999999999996), so a
     * cast truncated it a point short; 100 at 29% must be 29, not 28 (follow-up of UltiKits/UltiTrade#64).
     */
    @Nested
    @DisplayName("Experience tax is offer x rate floored exactly (UltiTrade#64 follow-up)")
    class ExperienceTaxExactness {

        private int expectedReceived(int offer, double rate) {
            int tax = new java.math.BigDecimal(Double.toString(rate)).multiply(java.math.BigDecimal.valueOf(offer))
                    .setScale(0, java.math.RoundingMode.FLOOR).intValueExact();
            return offer - tax;
        }

        /** Runs one experience-only trade of {@code offer} points from player1 to player2 and returns what player2 was given. */
        private int tradeOnce(int offer, double rate) throws Exception {
            when(config.isEnableExpTrade()).thenReturn(true);
            when(config.getExpTaxRate()).thenReturn(rate);
            when(config.isEnableMoneyTrade()).thenReturn(false);
            UltiTradeTestHelper.setField(service, "economy", null);
            TradeSession session = new TradeSession(player1, player2);
            session.setExp(uuid1, offer);
            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());
            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);
            // player1 holds level 40 (2920 points), more than any offer below
            when(player1.getLevel()).thenReturn(40);
            when(player1.getExp()).thenReturn(0.0f);
            when(player1.getExpToLevel()).thenReturn(202);
            clearInvocations(player1, player2);
            service.completeTrade(session);
            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
            org.mockito.ArgumentCaptor<Integer> given = org.mockito.ArgumentCaptor.forClass(Integer.class);
            verify(player2).giveExp(given.capture());
            return given.getValue();
        }

        @Test
        @DisplayName("100 points at 29% are taxed 29: the other player receives 71")
        void hundredAtTwentyNinePercent() throws Exception {
            assertThat(tradeOnce(100, 0.29)).isEqualTo(71);
        }

        @Test
        @DisplayName("experienceTax, which the trade window and the confirm page also show, floors offer x rate exactly")
        void experienceTaxHelper() {
            assertThat(TradeService.experienceTax(100, 0.29)).isEqualTo(29);
            assertThat(TradeService.experienceTax(1000, 0.99)).isEqualTo(990);
            assertThat(TradeService.experienceTax(100, 0.295)).isEqualTo(29); // floor, not round
            assertThat(TradeService.experienceTax(7, 0.14)).isEqualTo(0);
            assertThat(TradeService.experienceTax(100, 0.0)).isZero();
            assertThat(TradeService.experienceTax(0, 0.29)).isZero();
            for (double rate : new double[] {0.07, 0.14, 0.29, 0.57, 0.99}) {
                for (int offer = 1; offer <= 1000; offer++) {
                    assertThat(TradeService.experienceTax(offer, rate)).as("offer %d at rate %s", offer, rate)
                            .isEqualTo(offer - expectedReceived(offer, rate));
                }
            }
        }

        @Test
        @DisplayName("every offer from 1 to 1000 at 7%, 14%, 29%, 57% and 99% is taxed by exact decimal floor")
        void sweepOfOffersAndRates() throws Exception {
            for (double rate : new double[] {0.07, 0.14, 0.29, 0.57, 0.99}) {
                for (int offer = 1; offer <= 1000; offer++) {
                    assertThat(tradeOnce(offer, rate)).as("offer %d at rate %s", offer, rate)
                            .isEqualTo(expectedReceived(offer, rate));
                }
            }
        }
    }

    @Nested
    @DisplayName("Experience Calculation")
    class ExperienceCalculation {

        @Test
        @DisplayName("getTotalExperience should calculate for low levels (<=16)")
        void lowLevelExp() {
            when(player1.getLevel()).thenReturn(10);
            when(player1.getExp()).thenReturn(0.5f);
            when(player1.getExpToLevel()).thenReturn(20);

            int total = service.getTotalExperience(player1);

            // Level 10: 10*10 + 6*10 = 160, plus partial exp 0.5*20 = 10
            assertThat(total).isEqualTo(170);
        }

        @Test
        @DisplayName("getTotalExperience should calculate for level 0")
        void zeroLevelExp() {
            when(player1.getLevel()).thenReturn(0);
            when(player1.getExp()).thenReturn(0.0f);
            when(player1.getExpToLevel()).thenReturn(7);

            int total = service.getTotalExperience(player1);
            assertThat(total).isZero();
        }

        @Test
        @DisplayName("getTotalExperience should calculate for level 16 boundary")
        void level16Exp() {
            when(player1.getLevel()).thenReturn(16);
            when(player1.getExp()).thenReturn(0.0f);
            when(player1.getExpToLevel()).thenReturn(37);

            int total = service.getTotalExperience(player1);
            // Level 16: 16*16 + 6*16 = 256 + 96 = 352
            assertThat(total).isEqualTo(352);
        }

        @Test
        @DisplayName("getTotalExperience should calculate for mid levels (17-31)")
        void midLevelExp() {
            when(player1.getLevel()).thenReturn(20);
            when(player1.getExp()).thenReturn(0.0f);
            when(player1.getExpToLevel()).thenReturn(0);

            int total = service.getTotalExperience(player1);

            // Level 20: 2.5*400 - 40.5*20 + 360 = 1000 - 810 + 360 = 550
            assertThat(total).isEqualTo(550);
        }

        @Test
        @DisplayName("getTotalExperience should calculate for level 31 boundary")
        void level31Exp() {
            when(player1.getLevel()).thenReturn(31);
            when(player1.getExp()).thenReturn(0.0f);
            when(player1.getExpToLevel()).thenReturn(0);

            int total = service.getTotalExperience(player1);
            // Level 31: 2.5*961 - 40.5*31 + 360 = 2402.5 - 1255.5 + 360 = 1507
            assertThat(total).isEqualTo(1507);
        }

        @Test
        @DisplayName("getTotalExperience should calculate for high levels (>=32)")
        void highLevelExp() {
            when(player1.getLevel()).thenReturn(35);
            when(player1.getExp()).thenReturn(0.0f);
            when(player1.getExpToLevel()).thenReturn(0);

            int total = service.getTotalExperience(player1);

            // Level 35: 4.5*1225 - 162.5*35 + 2220 = 5512.5 - 5687.5 + 2220 = 2045
            assertThat(total).isPositive();
        }

        @Test
        @DisplayName("setTotalExperience should reset and set exp")
        void setTotalExperience() {
            service.setTotalExperience(player1, 1000);

            verify(player1).setExp(0);
            verify(player1).setLevel(0);
            verify(player1).setTotalExperience(0);
            verify(player1).giveExp(1000);
        }

        @Test
        @DisplayName("setTotalExperience should handle zero")
        void setTotalExperienceZero() {
            service.setTotalExperience(player1, 0);

            verify(player1).setExp(0);
            verify(player1).setLevel(0);
            verify(player1).setTotalExperience(0);
            verify(player1, never()).giveExp(anyInt());
        }

        @Test
        @DisplayName("setTotalExperience should handle negative (treat as zero)")
        void setTotalExperienceNegative() {
            service.setTotalExperience(player1, -5);

            verify(player1).setExp(0);
            verify(player1).setLevel(0);
            verify(player1).setTotalExperience(0);
            verify(player1, never()).giveExp(anyInt());
        }
    }

    @Nested
    @DisplayName("Config and Service Getters")
    class Getters {

        @Test
        @DisplayName("getConfig should return config")
        void getConfig() {
            assertThat(service.getConfig()).isSameAs(config);
        }

        @Test
        @DisplayName("getLogService should return log service")
        void getLogService() {
            assertThat(service.getLogService()).isSameAs(logService);
        }
    }

    @Nested
    @DisplayName("Send Request Validation")
    class SendRequestValidation {

        @BeforeEach
        void playersInSameWorld() {
            // Cross-world cases override this ordinary request fixture explicitly.
            doReturn(player1.getWorld()).when(player2).getWorld();
            doReturn(player1.getLocation().clone()).when(player2).getLocation();
        }

        @Test
        @DisplayName("sendRequest should fail if sender trade disabled")
        void senderTradeDisabled() {
            when(logService.isTradeEnabled(uuid1)).thenReturn(false);

            boolean result = service.sendRequest(player1, player2);

            assertThat(result).isFalse();
            verify(player1).sendMessage(contains("已关闭交易功能"));
        }

        @Test
        @DisplayName("sendRequest should fail if target trade disabled")
        void targetTradeDisabled() {
            when(logService.isTradeEnabled(uuid2)).thenReturn(false);

            boolean result = service.sendRequest(player1, player2);

            assertThat(result).isFalse();
        }

        @Test
        @DisplayName("sendRequest should fail if sender blocked by target")
        void senderBlocked() {
            when(logService.isBlocked(uuid2, uuid1)).thenReturn(true);

            boolean result = service.sendRequest(player1, player2);

            assertThat(result).isFalse();
        }

        @Test
        @DisplayName("sendRequest should fail if target blocked by sender")
        void targetBlocked() {
            when(logService.isBlocked(uuid1, uuid2)).thenReturn(true);

            boolean result = service.sendRequest(player1, player2);

            assertThat(result).isFalse();
            verify(player1).sendMessage(contains("黑名单"));
        }

        @Test
        @DisplayName("sendRequest should fail if sender is already trading")
        void senderAlreadyTrading() throws Exception {
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            playerSessionMap.put(uuid1, UUID.randomUUID());

            boolean result = service.sendRequest(player1, player2);

            assertThat(result).isFalse();
            verify(player1).sendMessage(contains("已经在交易中"));
        }

        @Test
        @DisplayName("sendRequest should fail if target is already trading")
        void targetAlreadyTrading() throws Exception {
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            playerSessionMap.put(uuid2, UUID.randomUUID());

            boolean result = service.sendRequest(player1, player2);

            assertThat(result).isFalse();
            verify(player1).sendMessage(contains("正在交易中"));
        }

        @Test
        @DisplayName("sendRequest should fail if cross-world and not allowed")
        void crossWorldNotAllowed() {
            when(config.getMaxDistance()).thenReturn(50);
            when(config.isAllowCrossWorld()).thenReturn(false);

            World world1 = mock(World.class);
            World world2 = mock(World.class);
            when(player1.getWorld()).thenReturn(world1);
            when(player2.getWorld()).thenReturn(world2);

            boolean result = service.sendRequest(player1, player2);

            assertThat(result).isFalse();
            verify(player1).sendMessage(contains("跨世界交易"));
        }

        @Test
        @DisplayName("sendRequest refuses cross-world trading even without a distance limit")
        void crossWorldRefusedWithoutDistanceLimit() throws Exception {
            when(config.getMaxDistance()).thenReturn(0);
            when(config.isAllowCrossWorld()).thenReturn(false);
            when(player1.getWorld()).thenReturn(mock(World.class));
            when(player2.getWorld()).thenReturn(mock(World.class));

            boolean result = service.sendRequest(player1, player2);

            assertThat(result).isFalse();
            verify(player1).sendMessage(contains("不能跨世界交易！"));
            Map<UUID, TradeRequest> pendingRequests = UltiTradeTestHelper.getField(service, "pendingRequests");
            assertThat(pendingRequests).doesNotContainKey(uuid2);
        }

        @Test
        @DisplayName("sendRequest allows cross-world trading with max-distance 0 when configured")
        void crossWorldAllowedWithoutDistanceLimit() throws Exception {
            when(config.getMaxDistance()).thenReturn(0);
            when(config.isAllowCrossWorld()).thenReturn(true);
            World otherWorld = mock(World.class);
            when(player2.getWorld()).thenReturn(otherWorld);
            when(player2.getLocation()).thenReturn(new Location(otherWorld, 10000, 64, 0));

            boolean result = service.sendRequest(player1, player2);

            assertThat(result).isTrue();
            Map<UUID, TradeRequest> pendingRequests = UltiTradeTestHelper.getField(service, "pendingRequests");
            assertThat(pendingRequests).containsKey(uuid2);
            assertThat(pendingRequests.get(uuid2).getSender()).isEqualTo(uuid1);
        }

        @Test
        @DisplayName("sendRequest allows cross-world trading with max-distance 50 when configured")
        void crossWorldAllowedWithDistanceLimit() throws Exception {
            when(config.getMaxDistance()).thenReturn(50);
            when(config.isAllowCrossWorld()).thenReturn(true);
            World otherWorld = mock(World.class);
            when(player2.getWorld()).thenReturn(otherWorld);
            when(player2.getLocation()).thenReturn(new Location(otherWorld, 10000, 64, 0));

            boolean result = service.sendRequest(player1, player2);

            assertThat(result).isTrue();
            Map<UUID, TradeRequest> pendingRequests = UltiTradeTestHelper.getField(service, "pendingRequests");
            assertThat(pendingRequests).containsKey(uuid2);
            assertThat(pendingRequests.get(uuid2).getSender()).isEqualTo(uuid1);
        }

        @Test
        @DisplayName("sendRequest should fail if distance too far")
        void distanceTooFar() {
            when(config.getMaxDistance()).thenReturn(10);

            World world = mock(World.class);
            Location loc1 = new Location(world, 0, 64, 0);
            Location loc2 = new Location(world, 100, 64, 0);
            when(player1.getWorld()).thenReturn(world);
            when(player2.getWorld()).thenReturn(world);
            when(player1.getLocation()).thenReturn(loc1);
            when(player2.getLocation()).thenReturn(loc2);

            boolean result = service.sendRequest(player1, player2);

            assertThat(result).isFalse();
            verify(player1).sendMessage(contains("距离太远"));
        }

        @Test
        @DisplayName("sendRequest should skip distance check when maxDistance is 0")
        void noDistanceLimit() {
            when(config.getMaxDistance()).thenReturn(0);
            World world = player1.getWorld();
            when(player2.getLocation()).thenReturn(new Location(world, 10000, 64, 0));

            boolean result = service.sendRequest(player1, player2);

            assertThat(result).isTrue();
        }

        @Test
        @DisplayName("sendRequest should fail if duplicate request exists")
        void duplicateRequest() throws Exception {
            when(config.getMaxDistance()).thenReturn(0); // Skip distance check

            Map<UUID, TradeRequest> pendingRequests = UltiTradeTestHelper.getField(service, "pendingRequests");
            TradeRequest existing = new TradeRequest(uuid1, uuid2);
            pendingRequests.put(uuid2, existing);

            boolean result = service.sendRequest(player1, player2);

            assertThat(result).isFalse();
            verify(player1).sendMessage(contains("已经向该玩家发送过交易请求"));
        }

        @Test
        @DisplayName("sendRequest should succeed and store request")
        void sendRequestSuccess() throws Exception {
            when(config.getMaxDistance()).thenReturn(0);

            boolean result = service.sendRequest(player1, player2);

            assertThat(result).isTrue();
            Map<UUID, TradeRequest> pendingRequests = UltiTradeTestHelper.getField(service, "pendingRequests");
            assertThat(pendingRequests).containsKey(uuid2);
        }

        @Test
        @DisplayName("sendRequest should notify target with clickable buttons")
        void sendRequestNotifiesTarget() throws Exception {
            when(config.getMaxDistance()).thenReturn(0);
            when(config.isEnableClickableButtons()).thenReturn(true);

            service.sendRequest(player1, player2);

            verify(player2).sendMessage(contains("[接受]"));
        }

        @Test
        @DisplayName("sendRequest should notify target with plain text when buttons disabled")
        void sendRequestPlainText() throws Exception {
            when(config.getMaxDistance()).thenReturn(0);
            when(config.isEnableClickableButtons()).thenReturn(false);
            when(config.isEnableBossbar()).thenReturn(false);

            service.sendRequest(player1, player2);

            verify(player2).sendMessage(anyString());
        }

        @Test
        @DisplayName("sendRequest should auto-accept reverse request")
        void autoAcceptReverseRequest() throws Exception {
            when(config.getMaxDistance()).thenReturn(0);

            // Mock Bukkit.getPlayer for startTrade's TradeGUI creation
            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            // Player2 already sent a request to player1
            Map<UUID, TradeRequest> pendingRequests = UltiTradeTestHelper.getField(service, "pendingRequests");
            TradeRequest reverseRequest = new TradeRequest(uuid2, uuid1);
            pendingRequests.put(uuid1, reverseRequest);

            boolean result = service.sendRequest(player1, player2);

            assertThat(result).isTrue();
            // The reverse request should be removed
            assertThat(pendingRequests).doesNotContainKey(uuid1);
        }
    }

    @Nested
    @DisplayName("Accept Request")
    class AcceptRequest {

        @Test
        @DisplayName("acceptRequest should fail when no pending request")
        void noRequest() {
            boolean result = service.acceptRequest(player1);

            assertThat(result).isFalse();
            verify(player1).sendMessage(contains("没有待处理的交易请求"));
        }

        @Test
        @DisplayName("acceptRequest should fail when request expired")
        void expiredRequest() throws Exception {
            Map<UUID, TradeRequest> pendingRequests = UltiTradeTestHelper.getField(service, "pendingRequests");
            TradeRequest request = new TradeRequest(uuid2, uuid1);
            // Make it expired using reflection
            java.lang.reflect.Field timestampField = TradeRequest.class.getDeclaredField("timestamp");
            timestampField.setAccessible(true);
            timestampField.set(request, System.currentTimeMillis() - 60000L); // 60 seconds ago
            pendingRequests.put(uuid1, request);

            boolean result = service.acceptRequest(player1);

            assertThat(result).isFalse();
            verify(player1).sendMessage(contains("没有待处理的交易请求"));
        }

        @Test
        @DisplayName("acceptRequest should fail when sender offline")
        void senderOffline() throws Exception {
            Map<UUID, TradeRequest> pendingRequests = UltiTradeTestHelper.getField(service, "pendingRequests");
            TradeRequest request = new TradeRequest(uuid2, uuid1);
            pendingRequests.put(uuid1, request);
            // Bukkit.getPlayer(uuid2) returns null by default

            boolean result = service.acceptRequest(player1);

            assertThat(result).isFalse();
            verify(player1).sendMessage(contains("对方已离线"));
        }
    }

    @Nested
    @DisplayName("Accept Request - Current Location Policy")
    class AcceptRequestLocationPolicy {

        @BeforeEach
        void prepareRequestPlayers() {
            doReturn(player1.getWorld()).when(player2).getWorld();
            doReturn(player1.getLocation().clone()).when(player2).getLocation();
            when(config.isEnableBossbar()).thenReturn(false);
            when(config.isEnableSounds()).thenReturn(false);
            when(org.bukkit.Bukkit.getServer().getPlayer(uuid1)).thenReturn(player1);
            when(org.bukkit.Bukkit.getServer().getPlayer(uuid2)).thenReturn(player2);
        }

        @Test
        @DisplayName("accept refuses a world change even without a distance limit and consumes the request")
        void acceptRefusesWorldChangeWithoutDistanceLimit() throws Exception {
            when(config.getMaxDistance()).thenReturn(0);
            assertThat(service.sendRequest(player1, player2)).isTrue();
            moveRequesterToAnotherWorld();

            assertAcceptanceRefused("不能跨世界交易！");
        }

        @Test
        @DisplayName("accept refuses a world change with a positive distance limit")
        void acceptRefusesWorldChangeWithDistanceLimit() throws Exception {
            assertThat(service.sendRequest(player1, player2)).isTrue();
            moveRequesterToAnotherWorld();

            assertAcceptanceRefused("不能跨世界交易！");
        }

        @Test
        @DisplayName("accept refuses when the players moved beyond the distance limit")
        void acceptRefusesDistanceGrowth() throws Exception {
            assertThat(service.sendRequest(player1, player2)).isTrue();
            moveRequesterBeyondDistanceLimit();

            assertAcceptanceRefused("距离太远，无法交易！");
        }

        @org.junit.jupiter.params.ParameterizedTest
        @org.junit.jupiter.params.provider.ValueSource(ints = {0, 50})
        @DisplayName("accept allows configured cross-world trading without comparing worlds' coordinates")
        void acceptAllowsWorldChangeWhenConfigured(int maxDistance) throws Exception {
            when(config.getMaxDistance()).thenReturn(maxDistance);
            when(config.isAllowCrossWorld()).thenReturn(true);
            assertThat(service.sendRequest(player1, player2)).isTrue();
            moveRequesterToAnotherWorld();

            assertThat(service.acceptRequest(player2)).isTrue();
            assertTradeStartedAndRequestConsumed();
        }

        @Test
        @DisplayName("accept still starts a same-world trade within the current distance limit")
        void acceptAllowsSameWorldWithinDistance() throws Exception {
            assertThat(service.sendRequest(player1, player2)).isTrue();
            Location nearby = player2.getLocation().clone().add(5, 0, 0);
            when(player1.getLocation()).thenReturn(nearby);

            assertThat(service.acceptRequest(player2)).isTrue();
            assertTradeStartedAndRequestConsumed();
        }

        @Test
        @DisplayName("accept uses the cross-world policy in force at acceptance, not at request creation")
        void acceptUsesCurrentCrossWorldPolicy() throws Exception {
            when(config.isAllowCrossWorld()).thenReturn(true);
            moveRequesterToAnotherWorld();
            assertThat(service.sendRequest(player1, player2)).isTrue();
            when(config.isAllowCrossWorld()).thenReturn(false);

            assertAcceptanceRefused("不能跨世界交易！");
        }

        @Test
        @DisplayName("accept uses the distance limit in force at acceptance")
        void acceptUsesCurrentDistanceLimit() throws Exception {
            assertThat(service.sendRequest(player1, player2)).isTrue();
            when(config.getMaxDistance()).thenReturn(5);
            Location nearby = player2.getLocation().clone().add(10, 0, 0);
            when(player1.getLocation()).thenReturn(nearby);

            assertAcceptanceRefused("距离太远，无法交易！");
        }

        @Test
        @DisplayName("reverse-request auto-accept refuses a world change and consumes the old request")
        void reverseRequestRefusesWorldChange() throws Exception {
            when(config.getMaxDistance()).thenReturn(0);
            assertThat(service.sendRequest(player1, player2)).isTrue();
            moveRequesterToAnotherWorld();

            assertThat(service.sendRequest(player2, player1)).isFalse();
            assertRefusedState("不能跨世界交易！");
        }

        @Test
        @DisplayName("reverse-request auto-accept refuses distance growth and consumes the old request")
        void reverseRequestRefusesDistanceGrowth() throws Exception {
            assertThat(service.sendRequest(player1, player2)).isTrue();
            moveRequesterBeyondDistanceLimit();

            assertThat(service.sendRequest(player2, player1)).isFalse();
            assertRefusedState("距离太远，无法交易！");
        }

        private void moveRequesterToAnotherWorld() {
            World otherWorld = mock(World.class);
            when(player1.getWorld()).thenReturn(otherWorld);
            when(player1.getLocation()).thenReturn(new Location(otherWorld, 10000, 64, 0));
        }

        private void moveRequesterBeyondDistanceLimit() {
            Location farAway = player2.getLocation().clone().add(100, 0, 0);
            when(player1.getLocation()).thenReturn(farAway);
        }

        private void assertAcceptanceRefused(String message) throws Exception {
            assertThat(service.acceptRequest(player2)).isFalse();
            assertRefusedState(message);
        }

        private void assertRefusedState(String message) throws Exception {
            verify(player2).sendMessage(contains(message));
            Map<UUID, TradeRequest> requests = UltiTradeTestHelper.getField(service, "pendingRequests");
            assertThat(requests).doesNotContainKeys(uuid1, uuid2);
            assertThat(service.isTrading(uuid1)).isFalse();
            assertThat(service.isTrading(uuid2)).isFalse();
            verify(player1, never()).openInventory(any(org.bukkit.inventory.Inventory.class));
            verify(player2, never()).openInventory(any(org.bukkit.inventory.Inventory.class));
        }

        private void assertTradeStartedAndRequestConsumed() throws Exception {
            Map<UUID, TradeRequest> requests = UltiTradeTestHelper.getField(service, "pendingRequests");
            assertThat(requests).doesNotContainKey(uuid2);
            assertThat(service.isTrading(uuid1)).isTrue();
            assertThat(service.isTrading(uuid2)).isTrue();
            verify(player1).openInventory(any(org.bukkit.inventory.Inventory.class));
            verify(player2).openInventory(any(org.bukkit.inventory.Inventory.class));
        }
    }

    @Nested
    @DisplayName("Deny Request")
    class DenyRequest {

        @Test
        @DisplayName("denyRequest should fail when no pending request")
        void noRequest() {
            boolean result = service.denyRequest(player1);

            assertThat(result).isFalse();
            verify(player1).sendMessage(contains("没有待处理的交易请求"));
        }

        @Test
        @DisplayName("denyRequest should succeed and notify sender")
        void denySuccess() throws Exception {
            Map<UUID, TradeRequest> pendingRequests = UltiTradeTestHelper.getField(service, "pendingRequests");
            TradeRequest request = new TradeRequest(uuid2, uuid1);
            pendingRequests.put(uuid1, request);

            // Mock Bukkit.getPlayer to return player2 for uuid2
            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid2)).thenReturn(player2);
            when(player2.isOnline()).thenReturn(true);

            boolean result = service.denyRequest(player1);

            assertThat(result).isTrue();
            verify(player1).sendMessage(contains("已拒绝交易请求"));
            verify(player2).sendMessage(contains("拒绝了你的交易请求"));
        }

        @Test
        @DisplayName("denyRequest should succeed even if sender offline")
        void denySenderOffline() throws Exception {
            Map<UUID, TradeRequest> pendingRequests = UltiTradeTestHelper.getField(service, "pendingRequests");
            TradeRequest request = new TradeRequest(uuid2, uuid1);
            pendingRequests.put(uuid1, request);
            // Bukkit.getPlayer(uuid2) returns null by default

            boolean result = service.denyRequest(player1);

            assertThat(result).isTrue();
            verify(player1).sendMessage(contains("已拒绝交易请求"));
        }
    }

    @Nested
    @DisplayName("Confirmation Logic")
    class ConfirmationLogic {

        @Test
        @DisplayName("cancelConfirmation should reset confirmation")
        void cancelConfirmation() throws Exception {
            TradeSession session = new TradeSession(player1, player2);
            session.setConfirmed(uuid1, true);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());

            service.cancelConfirmation(player1);

            assertThat(session.isConfirmed(uuid1)).isFalse();
        }

        @Test
        @DisplayName("cancelConfirmation should handle no session")
        void cancelConfirmationNoSession() {
            // Should not throw exception
            service.cancelConfirmation(player1);
        }

        @Test
        @DisplayName("confirmTrade should handle no session")
        void confirmTradeNoSession() {
            // Should not throw exception
            service.confirmTrade(player1);
        }

        @Test
        @DisplayName("confirmTrade should confirm when below threshold")
        void confirmBelowThreshold() throws Exception {
            when(config.getConfirmThreshold()).thenReturn(10000.0);

            TradeSession session = new TradeSession(player1, player2);
            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            service.confirmTrade(player1);

            assertThat(session.isConfirmed(uuid1)).isTrue();
        }

        @Test
        @DisplayName("confirmTrade should complete trade when both confirmed")
        void confirmBothCompletes() throws Exception {
            when(config.getConfirmThreshold()).thenReturn(10000.0);

            TradeSession session = new TradeSession(player1, player2);
            session.setConfirmed(uuid2, true);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            // Mock Bukkit.getPlayer for completeTrade
            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            service.confirmTrade(player1);

            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
        }

        @Test
        @DisplayName("a confirmation clicked inside the lock after an offer change confirms nothing")
        void confirmInsideConfirmationLock() throws Exception {
            TradeSession session = sessionWithConfirmationClock();
            session.setItem(uuid1, 0, new ItemStack(Material.DIRT, 1));

            service.confirmTrade(player1);

            assertThat(session.isConfirmed(uuid1)).as("a click inside the lock confirms nothing").isFalse();
            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.TRADING);
            verify(player1).sendMessage(contains("刚刚发生变化"));
        }

        @Test
        @DisplayName("the same click confirms once the three-second lock has run out")
        void confirmAfterConfirmationLockExpires() throws Exception {
            TradeSession session = sessionWithConfirmationClock();
            session.setItem(uuid1, 0, new ItemStack(Material.DIRT, 1));
            confirmationClock.addAndGet(java.util.concurrent.TimeUnit.SECONDS.toNanos(3));

            service.confirmTrade(player1);

            assertThat(session.isConfirmed(uuid1)).isTrue();
            verify(player1, never()).sendMessage(contains("刚刚发生变化"));
        }
    }

    @Nested
    @DisplayName("Complete Trade")
    class CompleteTrade {

        @Test
        @DisplayName("completeTrade should cancel if player1 offline")
        void player1Offline() throws Exception {
            TradeSession session = new TradeSession(player1, player2);
            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            // Both players offline (Bukkit.getPlayer returns null by default)
            service.completeTrade(session);

            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        }

        @Test
        @DisplayName("completeTrade should transfer items")
        void transferItems() throws Exception {
            TradeSession session = new TradeSession(player1, player2);
            ItemStack diamond = new ItemStack(Material.DIAMOND, 10);
            ItemStack gold = new ItemStack(Material.GOLD_INGOT, 5);
            session.setItem(uuid1, 0, diamond);
            session.setItem(uuid2, 0, gold);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            PlayerInventory inv1 = player1.getInventory();
            PlayerInventory inv2 = player2.getInventory();
            when(inv1.addItem(any(ItemStack.class))).thenReturn(new HashMap<>());
            when(inv2.addItem(any(ItemStack.class))).thenReturn(new HashMap<>());

            service.completeTrade(session);

            verify(inv2).addItem(UltiTradeTestHelper.deliveredCopyOf(diamond));
            verify(inv1).addItem(UltiTradeTestHelper.deliveredCopyOf(gold));
            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
        }

        @Test
        @DisplayName("completeTrade dismisses an open confirmation page before closing it, so the close listener does not mistake this call for an unrelated plugin's (UltiKits/UltiTrade#47 review)")
        void completeTradeDismissesAnOpenConfirmationPageFirst() throws Exception {
            TradeSession session = new TradeSession(player1, player2);
            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            com.ultikits.plugins.trade.gui.TradeConfirmPage confirmPage =
                    mock(com.ultikits.plugins.trade.gui.TradeConfirmPage.class);
            org.bukkit.inventory.Inventory topInventory = mock(org.bukkit.inventory.Inventory.class);
            when(topInventory.getHolder()).thenReturn(confirmPage);
            org.bukkit.inventory.InventoryView view = mock(org.bukkit.inventory.InventoryView.class);
            when(view.getTopInventory()).thenReturn(topInventory);
            when(player1.getOpenInventory()).thenReturn(view);

            service.completeTrade(session);

            verify(confirmPage).dismiss();
        }

        @Test
        @DisplayName("completeTrade should handle money transfer with tax")
        void moneyTransferWithTax() throws Exception {
            when(config.getTradeTax()).thenReturn(0.1);
            when(config.isEnableExpTrade()).thenReturn(false);

            TradeSession session = new TradeSession(player1, player2);
            session.setMoney(uuid1, 100.0);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            service.completeTrade(session);

            // player1 offered 100, tax = 10, player2 gets 90
            verify(economy).withdrawPlayer(player1, 100.0);
            verify(economy).depositPlayer(player2, 90.0);
        }

        @Test
        @DisplayName("completeTrade should cancel if player has insufficient balance")
        void insufficientBalance() throws Exception {
            when(economy.getBalance(player1)).thenReturn(50.0);

            TradeSession session = new TradeSession(player1, player2);
            session.setMoney(uuid1, 100.0);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            service.completeTrade(session);

            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        }

        @Test
        @DisplayName("completeTrade should cancel if player2 has insufficient balance")
        void player2InsufficientBalance() throws Exception {
            when(economy.getBalance(player2)).thenReturn(5.0);

            TradeSession session = new TradeSession(player1, player2);
            session.setMoney(uuid2, 100.0);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            service.completeTrade(session);

            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        }

        @Test
        @DisplayName("completeTrade should transfer experience with tax")
        void expTransferWithTax() throws Exception {
            when(config.isEnableExpTrade()).thenReturn(true);
            when(config.getExpTaxRate()).thenReturn(0.1);
            when(config.isEnableMoneyTrade()).thenReturn(false);
            UltiTradeTestHelper.setField(service, "economy", null);

            TradeSession session = new TradeSession(player1, player2);
            session.setExp(uuid1, 100);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            // Player1 has enough exp
            when(player1.getLevel()).thenReturn(30);
            when(player1.getExp()).thenReturn(0.5f);
            when(player1.getExpToLevel()).thenReturn(50);

            service.completeTrade(session);

            // player2 should receive exp minus tax
            verify(player2).giveExp(90); // 100 - 10% tax = 90
            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
        }

        @Test
        @DisplayName("completeTrade should cancel if player1 has insufficient exp")
        void insufficientExp() throws Exception {
            when(config.isEnableExpTrade()).thenReturn(true);
            when(config.isEnableMoneyTrade()).thenReturn(false);
            UltiTradeTestHelper.setField(service, "economy", null);

            TradeSession session = new TradeSession(player1, player2);
            session.setExp(uuid1, 10000);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            // Player1 has very little exp (level 1)
            when(player1.getLevel()).thenReturn(1);
            when(player1.getExp()).thenReturn(0.0f);
            when(player1.getExpToLevel()).thenReturn(0);

            service.completeTrade(session);

            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        }

        @Test
        @DisplayName("completeTrade should not transfer money when economy disabled")
        void noMoneyTransferWhenDisabled() throws Exception {
            when(config.isEnableMoneyTrade()).thenReturn(false);
            UltiTradeTestHelper.setField(service, "economy", null);
            when(config.isEnableExpTrade()).thenReturn(false);

            TradeSession session = new TradeSession(player1, player2);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            service.completeTrade(session);

            verify(economy, never()).withdrawPlayer(any(Player.class), anyDouble());
            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
        }

        @Test
        @DisplayName("completeTrade should log completed trade")
        void logCompletedTrade() throws Exception {
            when(config.isEnableExpTrade()).thenReturn(false);

            TradeSession session = new TradeSession(player1, player2);
            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            service.completeTrade(session);

            verify(logService).logCompletedTrade(eq(session), eq(player1), eq(player2), anyDouble(), anyLong());
        }

        @Test
        @DisplayName("completeTrade should cleanup session after completion")
        void cleanupAfterCompletion() throws Exception {
            when(config.isEnableExpTrade()).thenReturn(false);

            TradeSession session = new TradeSession(player1, player2);
            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            service.completeTrade(session);

            assertThat(activeSessions).doesNotContainKey(session.getSessionId());
            assertThat(playerSessionMap).doesNotContainKey(uuid1);
            assertThat(playerSessionMap).doesNotContainKey(uuid2);
        }
    }

    @Nested
    @DisplayName("Cancel Trade")
    class CancelTrade {

        @Test
        @DisplayName("cancelTrade by player should cancel session")
        void cancelTradeByPlayer() throws Exception {
            TradeSession session = new TradeSession(player1, player2);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            service.cancelTrade(player1);

            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        }

        @Test
        @DisplayName("cancelTrade by player should do nothing if not trading")
        void cancelNotTrading() {
            // Should not throw exception
            service.cancelTrade(player1);
        }

        @Test
        @DisplayName("cancelTrade should return items to owners")
        void returnItems() throws Exception {
            TradeSession session = new TradeSession(player1, player2);
            ItemStack diamond = new ItemStack(Material.DIAMOND, 10);
            session.setItem(uuid1, 0, diamond);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);
            when(player1.getInventory().addItem(any(ItemStack.class))).thenReturn(new HashMap<>());

            service.cancelTrade(session, Text.plain("test reason"));

            // player1 should get their diamond back
            verify(player1.getInventory()).addItem(UltiTradeTestHelper.deliveredCopyOf(diamond));
        }

        @Test
        @DisplayName("cancelTrade dismisses an open confirmation page before closing it, so the close listener does not mistake this call for an unrelated plugin's (UltiKits/UltiTrade#47 review)")
        void cancelTradeDismissesAnOpenConfirmationPageFirst() throws Exception {
            TradeSession session = new TradeSession(player1, player2);
            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            com.ultikits.plugins.trade.gui.TradeConfirmPage confirmPage =
                    mock(com.ultikits.plugins.trade.gui.TradeConfirmPage.class);
            org.bukkit.inventory.Inventory topInventory = mock(org.bukkit.inventory.Inventory.class);
            when(topInventory.getHolder()).thenReturn(confirmPage);
            org.bukkit.inventory.InventoryView view = mock(org.bukkit.inventory.InventoryView.class);
            when(view.getTopInventory()).thenReturn(topInventory);
            when(player1.getOpenInventory()).thenReturn(view);

            service.cancelTrade(session, Text.plain("test reason"));

            verify(confirmPage).dismiss();
        }

        @Test
        @DisplayName("cancelTrade should handle null players gracefully")
        void cancelWithNullPlayers() throws Exception {
            TradeSession session = new TradeSession(player1, player2);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            // Both players offline (null from Bukkit.getPlayer)
            service.cancelTrade(session, Text.plain("test"));

            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        }

        @Test
        @DisplayName("cancelTrade should include reason in message")
        void cancelWithReason() throws Exception {
            TradeSession session = new TradeSession(player1, player2);
            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            service.cancelTrade(session, Text.plain("player disconnected"));

            verify(player1).sendMessage(contains("player disconnected"));
        }

        @Test
        @DisplayName("cancelTrade should handle null reason")
        void cancelWithNullReason() throws Exception {
            TradeSession session = new TradeSession(player1, player2);
            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            service.cancelTrade(session, null);

            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        }

        @Test
        @DisplayName("cancelTrade should log cancelled trade")
        void logCancelledTrade() throws Exception {
            TradeSession session = new TradeSession(player1, player2);
            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            service.cancelTrade(session, Text.plain("test reason"));

            verify(logService).logCancelledTrade(session, "test reason");
        }
    }

    @Nested
    @DisplayName("Shutdown")
    class Shutdown {

        @Test
        @DisplayName("shutdown should handle empty state without errors")
        void emptyShutdown() {
            // Should not throw
            service.shutdown();
        }

        @Test
        @DisplayName("shutdown should cancel all active sessions")
        void cancelActiveSessions() throws Exception {
            TradeSession session = new TradeSession(player1, player2);
            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            service.shutdown();

            verify(logService).logCancelledTrade(eq(session), anyString());
        }

        @Test
        @DisplayName("shutdown should clear all maps")
        void clearAllMaps() throws Exception {
            Map<UUID, TradeRequest> pendingRequests = UltiTradeTestHelper.getField(service, "pendingRequests");
            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");

            pendingRequests.put(UUID.randomUUID(), new TradeRequest(uuid1, uuid2));
            playerSessionMap.put(uuid1, UUID.randomUUID());

            service.shutdown();

            assertThat(pendingRequests).isEmpty();
            assertThat(activeSessions).isEmpty();
            assertThat(playerSessionMap).isEmpty();
        }
    }


    /**
     * Shutdown hands every staked item back even though no task can be scheduled at that point.
     * <p>
     * These cases use a REAL {@link TradeLogService} whose Bukkit plugin reports
     * {@code isEnabled() == false}, and a scheduler that models the measured {@code CraftScheduler}
     * contract — {@code validate} throws {@link IllegalPluginAccessException} for a plugin that is not
     * enabled. MockBukkit's scheduler does not enforce that check, which is why this defect could not
     * appear in a unit test that did not model it, and the existing shutdown case asserts only
     * {@code verify(logService).logCancelledTrade(...)} on a mock — the very call that used to abort the
     * hand-back (UltiKits/UltiTrade#34).
     */
    @Nested
    @DisplayName("shutdown returns every stake even with the plugin already disabled (UltiKits/UltiTrade#34)")
    class ShutdownWithThePluginDisabled {

        private DataOperator<TradeLogData> logOperator;
        private Player player3;
        private Player player4;
        private UUID uuid3;
        private UUID uuid4;

        @SuppressWarnings("unchecked")
        @BeforeEach
        void wireARealLogServiceOnADisabledPlugin() throws Exception {
            logOperator = mock(DataOperator.class);

            TradeLogService realLogService = new TradeLogService();
            UltiTradeTestHelper.setField(realLogService, "plugin", UltiTradeTestHelper.getMockPlugin());
            com.ultikits.plugins.trade.i18n.CatalogueText.install(realLogService, "zh");
            UltiTradeTestHelper.setField(realLogService, "config", config);
            UltiTradeTestHelper.setField(realLogService, "logOperator", logOperator);
            UltiTradeTestHelper.setField(realLogService, "settingsOperator", mock(DataOperator.class));

            Plugin disabledPlugin = mock(Plugin.class);
            when(disabledPlugin.isEnabled()).thenReturn(false);
            UltiTradeTestHelper.setField(realLogService, "bukkitPlugin", disabledPlugin);
            UltiTradeTestHelper.setField(service, "logService", realLogService);

            BukkitScheduler scheduler = org.bukkit.Bukkit.getScheduler();
            doAnswer(invocation -> {
                Plugin target = invocation.getArgument(0);
                if (target == null || !target.isEnabled()) {
                    throw new IllegalPluginAccessException(
                            "Plugin attempted to register task while disabled");
                }
                return mock(BukkitTask.class);
            }).when(scheduler).runTaskAsynchronously(any(Plugin.class), any(Runnable.class));

            uuid3 = UUID.randomUUID();
            uuid4 = UUID.randomUUID();
            player3 = UltiTradeTestHelper.createMockPlayer("Player3", uuid3);
            player4 = UltiTradeTestHelper.createMockPlayer("Player4", uuid4);

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);
            when(server.getPlayer(uuid3)).thenReturn(player3);
            when(server.getPlayer(uuid4)).thenReturn(player4);
            for (Player p : new Player[]{player1, player2, player3, player4}) {
                when(p.getInventory().addItem(any(ItemStack.class))).thenReturn(new HashMap<>());
            }
        }

        private TradeSession liveSession(Player a, UUID ua, ItemStack stakeA,
                                        Player b, UUID ub, ItemStack stakeB) throws Exception {
            TradeSession session = new TradeSession(a, b);
            session.setItem(ua, 0, stakeA);
            session.setItem(ub, 0, stakeB);
            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(ua, session.getSessionId());
            playerSessionMap.put(ub, session.getSessionId());
            return session;
        }

        @Test
        @DisplayName("both players of an open trade get their own stake back")
        void everyStakeIsReturned() throws Exception {
            ItemStack stake1 = new ItemStack(Material.DIAMOND, 3);
            ItemStack stake2 = new ItemStack(Material.GOLD_INGOT, 5);
            liveSession(player1, uuid1, stake1, player2, uuid2, stake2);

            service.shutdown();

            verify(player1.getInventory()).addItem(UltiTradeTestHelper.deliveredCopyOf(stake1));
            verify(player2.getInventory()).addItem(UltiTradeTestHelper.deliveredCopyOf(stake2));
        }

        @Test
        @DisplayName("a second open trade is not skipped because the first one's log could not be scheduled")
        void aSecondSessionIsNotSkipped() throws Exception {
            ItemStack stake1 = new ItemStack(Material.DIAMOND, 3);
            ItemStack stake2 = new ItemStack(Material.GOLD_INGOT, 5);
            ItemStack stake3 = new ItemStack(Material.EMERALD, 7);
            ItemStack stake4 = new ItemStack(Material.IRON_INGOT, 9);
            liveSession(player1, uuid1, stake1, player2, uuid2, stake2);
            liveSession(player3, uuid3, stake3, player4, uuid4, stake4);

            service.shutdown();

            verify(player1.getInventory()).addItem(UltiTradeTestHelper.deliveredCopyOf(stake1));
            verify(player2.getInventory()).addItem(UltiTradeTestHelper.deliveredCopyOf(stake2));
            verify(player3.getInventory()).addItem(UltiTradeTestHelper.deliveredCopyOf(stake3));
            verify(player4.getInventory()).addItem(UltiTradeTestHelper.deliveredCopyOf(stake4));
            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            assertThat(activeSessions).isEmpty();
        }

        @Test
        @DisplayName("a service that never received its plugin still hands every stake back (UltiKits/UltiTrade#16, #34)")
        void everyStakeIsReturnedWithoutAnInjectedPlugin() throws Exception {
            // The cancellation reason now comes from the language file. A service with no injected
            // plugin must not throw while resolving it: the per-trade catch in shutdown() would
            // swallow the exception before the stakes were returned.
            UltiTradeTestHelper.setField(service, "plugin", null);
            ItemStack stake1 = new ItemStack(Material.DIAMOND, 3);
            ItemStack stake2 = new ItemStack(Material.GOLD_INGOT, 5);
            liveSession(player1, uuid1, stake1, player2, uuid2, stake2);

            service.shutdown();

            verify(player1.getInventory()).addItem(UltiTradeTestHelper.deliveredCopyOf(stake1));
            verify(player2.getInventory()).addItem(UltiTradeTestHelper.deliveredCopyOf(stake2));
        }

        @Test
        @DisplayName("the cancellation is still recorded: with no scheduler available the entry is written on the calling thread")
        void theAuditRecordSurvivesShutdown() throws Exception {
            liveSession(player1, uuid1, new ItemStack(Material.DIAMOND, 3),
                        player2, uuid2, new ItemStack(Material.GOLD_INGOT, 5));

            service.shutdown();

            verify(logOperator).insert(any(TradeLogData.class));
        }
    }

    /**
     * What a player staked must still read correctly after delivery, because that is what the trade log
     * serialises. {@code CraftInventory#addItem} reports its leftover by calling {@code setAmount} on
     * the stack it was given (measured in the Paper 1.21.11 bytecode), so a shared hand-back helper must
     * not pass the session's own object (UltiKits/UltiTrade#37).
     */
    @Nested
    @DisplayName("delivery does not rewrite what the session says was staked (UltiKits/UltiTrade#37)")
    class DeliveryDoesNotMutateTheStake {

        /**
         * Models {@code CraftInventory#addItem} merging into an existing partial stack: everything is
         * accepted, and the argument is left reporting what the merge consumed.
         */
        private void stubMergingInventory(Player receiver, int remainderWrittenBack) {
            when(receiver.getInventory().addItem(any(ItemStack.class))).thenAnswer(invocation -> {
                ItemStack passed = invocation.getArgument(0);
                passed.setAmount(remainderWrittenBack);
                return new HashMap<Integer, ItemStack>();
            });
        }

        @Test
        @DisplayName("a completed trade leaves the staked stack reading its original amount")
        void completedTradeKeepsTheStakedAmount() throws Exception {
            when(config.isEnableExpTrade()).thenReturn(false);
            ItemStack stake = new ItemStack(Material.DIAMOND, 64);
            TradeSession session = new TradeSession(player1, player2);
            session.setItem(uuid1, 0, stake);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());
            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);
            stubMergingInventory(player2, 60);

            service.completeTrade(session);

            // The delivery happened, so this is not a vacuous pass ...
            verify(player2.getInventory()).addItem(any(ItemStack.class));
            // ... and the session still reports what was actually staked, which is what the log reads.
            assertThat(session.getPlayerItems(uuid1).get(0).getAmount()).isEqualTo(64);
        }

        @Test
        @DisplayName("a cancelled trade leaves the staked stack reading its original amount")
        void cancelledTradeKeepsTheStakedAmount() throws Exception {
            ItemStack stake = new ItemStack(Material.DIAMOND, 64);
            TradeSession session = new TradeSession(player1, player2);
            session.setItem(uuid1, 0, stake);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());
            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);
            stubMergingInventory(player1, 60);

            service.cancelTrade(session, Text.plain("test reason"));

            verify(player1.getInventory()).addItem(any(ItemStack.class));
            assertThat(session.getPlayerItems(uuid1).get(0).getAmount()).isEqualTo(64);
        }
    }

    @Nested
    @DisplayName("Sound Effects")
    class SoundEffects {

        @Test
        @DisplayName("playSound should play when sounds enabled")
        void playSoundEnabled() {
            when(config.isEnableSounds()).thenReturn(true);

            service.playSound(player1, org.bukkit.Sound.BLOCK_NOTE_BLOCK_PLING);

            verify(player1).playSound(any(org.bukkit.Location.class), eq(org.bukkit.Sound.BLOCK_NOTE_BLOCK_PLING), eq(1.0f), eq(1.0f));
        }

        @Test
        @DisplayName("playSound should not play when sounds disabled")
        void playSoundDisabled() {
            when(config.isEnableSounds()).thenReturn(false);

            service.playSound(player1, org.bukkit.Sound.BLOCK_NOTE_BLOCK_PLING);

            verify(player1, never()).playSound(any(org.bukkit.Location.class), any(org.bukkit.Sound.class), anyFloat(), anyFloat());
        }

        @Test
        @DisplayName("playSound should handle null player")
        void playSoundNullPlayer() {
            // Should not throw exception
            service.playSound(null, org.bukkit.Sound.BLOCK_NOTE_BLOCK_PLING);
        }
    }

    @Nested
    @DisplayName("Cleanup Expired Requests")
    class CleanupExpiredRequests {

        @Test
        @DisplayName("cleanupExpiredRequests should remove expired requests")
        void removeExpiredRequests() throws Exception {
            Map<UUID, TradeRequest> pendingRequests = UltiTradeTestHelper.getField(service, "pendingRequests");

            TradeRequest expired = new TradeRequest(uuid1, uuid2);
            // Make it expired via reflection
            java.lang.reflect.Field timestampField = TradeRequest.class.getDeclaredField("timestamp");
            timestampField.setAccessible(true);
            timestampField.set(expired, System.currentTimeMillis() - 60000L);
            pendingRequests.put(uuid2, expired);

            service.cleanupExpiredRequests();

            assertThat(pendingRequests).isEmpty();
        }

        @Test
        @DisplayName("cleanupExpiredRequests should keep valid requests")
        void keepValidRequests() throws Exception {
            Map<UUID, TradeRequest> pendingRequests = UltiTradeTestHelper.getField(service, "pendingRequests");

            TradeRequest valid = new TradeRequest(uuid1, uuid2);
            pendingRequests.put(uuid2, valid);

            service.cleanupExpiredRequests();

            assertThat(pendingRequests).containsKey(uuid2);
        }

        @Test
        @DisplayName("cleanupExpiredRequests should notify online receiver")
        void notifyOnlineReceiver() throws Exception {
            Map<UUID, TradeRequest> pendingRequests = UltiTradeTestHelper.getField(service, "pendingRequests");

            TradeRequest expired = new TradeRequest(uuid1, uuid2);
            java.lang.reflect.Field timestampField = TradeRequest.class.getDeclaredField("timestamp");
            timestampField.setAccessible(true);
            timestampField.set(expired, System.currentTimeMillis() - 60000L);
            pendingRequests.put(uuid2, expired);

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid2)).thenReturn(player2);

            service.cleanupExpiredRequests();

            verify(player2).sendMessage(anyString());
        }

        @Test
        @DisplayName("cleanupExpiredRequests should handle offline receiver")
        void handleOfflineReceiver() throws Exception {
            Map<UUID, TradeRequest> pendingRequests = UltiTradeTestHelper.getField(service, "pendingRequests");

            TradeRequest expired = new TradeRequest(uuid1, uuid2);
            java.lang.reflect.Field timestampField = TradeRequest.class.getDeclaredField("timestamp");
            timestampField.setAccessible(true);
            timestampField.set(expired, System.currentTimeMillis() - 60000L);
            pendingRequests.put(uuid2, expired);

            // Bukkit.getPlayer returns null by default - should not throw
            service.cleanupExpiredRequests();

            assertThat(pendingRequests).isEmpty();
        }

        @Test
        @DisplayName("cleanupExpiredRequests should handle empty map")
        void emptyMap() {
            // Should not throw
            service.cleanupExpiredRequests();
        }
    }

    @Nested
    @DisplayName("Complete Trade - Additional Paths")
    class CompleteTradeAdditional {

        @Test
        @DisplayName("completeTrade should transfer money from player2 with tax")
        void moneyTransferFromPlayer2() throws Exception {
            when(config.getTradeTax()).thenReturn(0.1);
            when(config.isEnableExpTrade()).thenReturn(false);

            TradeSession session = new TradeSession(player1, player2);
            session.setMoney(uuid2, 200.0);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            service.completeTrade(session);

            // player2 offered 200, tax = 20, player1 gets 180
            verify(economy).withdrawPlayer(player2, 200.0);
            verify(economy).depositPlayer(player1, 180.0);
            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
        }

        @Test
        @DisplayName("completeTrade should transfer experience from player2 with tax")
        void expTransferFromPlayer2() throws Exception {
            when(config.isEnableExpTrade()).thenReturn(true);
            when(config.getExpTaxRate()).thenReturn(0.1);
            when(config.isEnableMoneyTrade()).thenReturn(false);
            UltiTradeTestHelper.setField(service, "economy", null);

            TradeSession session = new TradeSession(player1, player2);
            session.setExp(uuid2, 200);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            // Player2 has enough exp
            when(player2.getLevel()).thenReturn(30);
            when(player2.getExp()).thenReturn(0.5f);
            when(player2.getExpToLevel()).thenReturn(50);

            service.completeTrade(session);

            // player1 should receive 200 - 10% = 180
            verify(player1).giveExp(180);
            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
        }

        @Test
        @DisplayName("completeTrade should cancel if player2 has insufficient exp")
        void player2InsufficientExp() throws Exception {
            when(config.isEnableExpTrade()).thenReturn(true);
            when(config.isEnableMoneyTrade()).thenReturn(false);
            UltiTradeTestHelper.setField(service, "economy", null);

            TradeSession session = new TradeSession(player1, player2);
            session.setExp(uuid2, 10000);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            when(player2.getLevel()).thenReturn(1);
            when(player2.getExp()).thenReturn(0.0f);
            when(player2.getExpToLevel()).thenReturn(0);

            service.completeTrade(session);

            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        }

        @Test
        @DisplayName("completeTrade should handle item overflow (drops)")
        void itemOverflow() throws Exception {
            when(config.isEnableExpTrade()).thenReturn(false);

            TradeSession session = new TradeSession(player1, player2);
            ItemStack diamond = new ItemStack(Material.DIAMOND, 64);
            session.setItem(uuid1, 0, diamond);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            // Simulate inventory full - overflow
            HashMap<Integer, ItemStack> overflow = new HashMap<>();
            overflow.put(0, diamond);
            when(player2.getInventory().addItem(any(ItemStack.class))).thenReturn(overflow);

            service.completeTrade(session);

            // Should drop the overflowed items
            verify(player2.getWorld()).dropItemNaturally(eq(player2.getLocation()), eq(diamond));
            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
        }

        @Test
        @DisplayName("completeTrade should play success effects with particles enabled")
        void successEffectsWithParticles() throws Exception {
            when(config.isEnableExpTrade()).thenReturn(false);
            when(config.isEnableSounds()).thenReturn(true);
            when(config.isEnableParticles()).thenReturn(true);

            TradeSession session = new TradeSession(player1, player2);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            service.completeTrade(session);

            // Verify success sound played
            verify(player1).playSound(any(Location.class), eq(org.bukkit.Sound.ENTITY_PLAYER_LEVELUP), eq(1.0f), eq(1.0f));
            verify(player2).playSound(any(Location.class), eq(org.bukkit.Sound.ENTITY_PLAYER_LEVELUP), eq(1.0f), eq(1.0f));
            // Verify particles spawned
            verify(player1.getWorld()).spawnParticle(eq(XParticle.HAPPY_VILLAGER.get()), any(Location.class), anyInt(), anyDouble(), anyDouble(), anyDouble(), anyDouble());
            verify(player2.getWorld()).spawnParticle(eq(XParticle.HAPPY_VILLAGER.get()), any(Location.class), anyInt(), anyDouble(), anyDouble(), anyDouble(), anyDouble());
        }

        @Test
        @DisplayName("completeTrade should skip particles when disabled")
        void successEffectsNoParticles() throws Exception {
            when(config.isEnableExpTrade()).thenReturn(false);
            when(config.isEnableSounds()).thenReturn(true);
            when(config.isEnableParticles()).thenReturn(false);

            TradeSession session = new TradeSession(player1, player2);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            service.completeTrade(session);

            verify(player1.getWorld(), never()).spawnParticle(any(org.bukkit.Particle.class), any(Location.class), anyInt(), anyDouble(), anyDouble(), anyDouble(), anyDouble());
        }

        @Test
        @DisplayName("completeTrade should send both players bidirectional money and exp")
        void bidirectionalMoneyAndExp() throws Exception {
            when(config.getTradeTax()).thenReturn(0.0);
            when(config.getExpTaxRate()).thenReturn(0.0);
            when(config.isEnableExpTrade()).thenReturn(true);

            TradeSession session = new TradeSession(player1, player2);
            session.setMoney(uuid1, 50.0);
            session.setMoney(uuid2, 100.0);
            session.setExp(uuid1, 30);
            session.setExp(uuid2, 60);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            // Both have enough
            when(player1.getLevel()).thenReturn(30);
            when(player1.getExp()).thenReturn(0.5f);
            when(player1.getExpToLevel()).thenReturn(50);
            when(player2.getLevel()).thenReturn(30);
            when(player2.getExp()).thenReturn(0.5f);
            when(player2.getExpToLevel()).thenReturn(50);

            service.completeTrade(session);

            // Money
            verify(economy).withdrawPlayer(player1, 50.0);
            verify(economy).depositPlayer(player2, 50.0);
            verify(economy).withdrawPlayer(player2, 100.0);
            verify(economy).depositPlayer(player1, 100.0);
            // Exp
            verify(player2).giveExp(30);
            verify(player1).giveExp(60);
            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
        }
    }

    @Nested
    @DisplayName("Cancel Trade - Additional Paths")
    class CancelTradeAdditional {

        @Test
        @DisplayName("cancelTrade should return items from both players")
        void returnItemsFromBothPlayers() throws Exception {
            TradeSession session = new TradeSession(player1, player2);
            ItemStack diamond = new ItemStack(Material.DIAMOND, 10);
            ItemStack gold = new ItemStack(Material.GOLD_INGOT, 5);
            session.setItem(uuid1, 0, diamond);
            session.setItem(uuid2, 0, gold);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);
            when(player1.getInventory().addItem(any(ItemStack.class))).thenReturn(new HashMap<>());
            when(player2.getInventory().addItem(any(ItemStack.class))).thenReturn(new HashMap<>());

            service.cancelTrade(session, Text.plain("test reason"));

            verify(player1.getInventory()).addItem(UltiTradeTestHelper.deliveredCopyOf(diamond));
            verify(player2.getInventory()).addItem(UltiTradeTestHelper.deliveredCopyOf(gold));
        }

        @Test
        @DisplayName("cancelTrade should drop overflowed items on cancel")
        void cancelOverflowDrops() throws Exception {
            TradeSession session = new TradeSession(player1, player2);
            ItemStack diamond = new ItemStack(Material.DIAMOND, 64);
            session.setItem(uuid1, 0, diamond);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            HashMap<Integer, ItemStack> overflow = new HashMap<>();
            overflow.put(0, diamond);
            when(player1.getInventory().addItem(any(ItemStack.class))).thenReturn(overflow);

            service.cancelTrade(session, Text.plain("test"));

            verify(player1.getWorld()).dropItemNaturally(eq(player1.getLocation()), eq(diamond));
        }

        @Test
        @DisplayName("cancelTrade should play fail effects with particles")
        void cancelFailEffects() throws Exception {
            when(config.isEnableSounds()).thenReturn(true);
            when(config.isEnableParticles()).thenReturn(true);

            TradeSession session = new TradeSession(player1, player2);
            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            service.cancelTrade(session, Text.plain("test"));

            verify(player1).playSound(any(Location.class), eq(org.bukkit.Sound.ENTITY_VILLAGER_NO), eq(1.0f), eq(1.0f));
            verify(player1.getWorld()).spawnParticle(eq(XParticle.SMOKE.get()), any(Location.class), anyInt(), anyDouble(), anyDouble(), anyDouble(), anyDouble());
        }
    }

    @Nested
    @DisplayName("Start Trade")
    class StartTrade {

        @Test
        @DisplayName("startTrade should create session and open GUIs")
        void startTradeCreatesSession() throws Exception {
            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            service.startTrade(player1, player2);

            assertThat(service.isTrading(uuid1)).isTrue();
            assertThat(service.isTrading(uuid2)).isTrue();
            verify(player1).openInventory(any(org.bukkit.inventory.Inventory.class));
            verify(player2).openInventory(any(org.bukkit.inventory.Inventory.class));
        }

        @Test
        @DisplayName("startTrade should play chest open sound")
        void startTradeSound() throws Exception {
            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            service.startTrade(player1, player2);

            verify(player1).playSound(any(Location.class), eq(org.bukkit.Sound.BLOCK_CHEST_OPEN), eq(1.0f), eq(1.0f));
            verify(player2).playSound(any(Location.class), eq(org.bukkit.Sound.BLOCK_CHEST_OPEN), eq(1.0f), eq(1.0f));
        }

        @Test
        @DisplayName("startTrade cancels the freshly-created session rather than leaving one side in a phantom trade if the first player's own open is refused (Codex sweep, UltiKits/UltiTrade#47)")
        void startTradeCancelsWhenTheFirstOpenIsRefused() throws Exception {
            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);
            when(player1.openInventory(any(org.bukkit.inventory.Inventory.class))).thenReturn(null);

            service.startTrade(player1, player2);

            assertThat(service.isTrading(uuid1)).isFalse();
            assertThat(service.isTrading(uuid2)).isFalse();
            // player2's own window is never attempted once player1's refusal cancels the session --
            // there is nothing left to show them.
            verify(player2, never()).openInventory(any(org.bukkit.inventory.Inventory.class));
        }
    }

    @Nested
    @DisplayName("Confirmation Logic - Additional Paths")
    class ConfirmationAdditional {

        @Test
        @DisplayName("confirmTrade should show confirm page for large money trades")
        void largeMoneyTrade() throws Exception {
            when(config.getConfirmThreshold()).thenReturn(100.0);

            TradeSession session = sessionWithConfirmationClock();
            session.setMoney(uuid1, 500.0);
            // The offer changed, so the three-second confirmation lock is running; let it run out.
            confirmationClock.addAndGet(java.util.concurrent.TimeUnit.SECONDS.toNanos(3));

            service.confirmTrade(player1);

            // Should close inventory and schedule confirm page
            verify(player1).closeInventory();
            // The player should NOT be confirmed yet (waiting for confirm page)
            assertThat(session.isConfirmed(uuid1)).isFalse();
        }

        @Test
        @DisplayName("confirmTrade should skip confirm page if already confirmed once")
        void alreadyConfirmedSkipsPage() throws Exception {
            when(config.getConfirmThreshold()).thenReturn(100.0);

            TradeSession session = sessionWithConfirmationClock();
            session.setMoney(uuid1, 500.0);
            confirmationClock.addAndGet(java.util.concurrent.TimeUnit.SECONDS.toNanos(3));
            assertThat(session.setConfirmed(uuid1, true))
                    .as("the offer changed three seconds ago, so a confirmation is accepted now").isTrue();

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid2)).thenReturn(player2);

            service.confirmTrade(player1);

            // Should proceed with confirmation (already confirmed, so this re-confirms)
            assertThat(session.isConfirmed(uuid1)).isTrue();
        }

        @Test
        @DisplayName("confirmTrade should show confirm page for large exp trades")
        void largeExpTrade() throws Exception {
            when(config.getConfirmThreshold()).thenReturn(100.0);

            TradeSession session = sessionWithConfirmationClock();
            session.setExp(uuid1, 500);
            confirmationClock.addAndGet(java.util.concurrent.TimeUnit.SECONDS.toNanos(3));

            service.confirmTrade(player1);

            verify(player1).closeInventory();
            assertThat(session.isConfirmed(uuid1)).isFalse();
        }
    }

    @Nested
    @DisplayName("Shutdown - Additional Paths")
    class ShutdownAdditional {

        @Test
        @DisplayName("shutdown should cleanup boss bars")
        void cleanupBossBars() throws Exception {
            org.bukkit.boss.BossBar bar = mock(org.bukkit.boss.BossBar.class);
            org.bukkit.scheduler.BukkitTask task = mock(org.bukkit.scheduler.BukkitTask.class);

            Map<UUID, org.bukkit.boss.BossBar> bossBars = UltiTradeTestHelper.getField(service, "requestBossBars");
            Map<UUID, org.bukkit.scheduler.BukkitTask> tasks = UltiTradeTestHelper.getField(service, "bossBarTasks");
            bossBars.put(uuid1, bar);
            tasks.put(uuid1, task);

            service.shutdown();

            verify(bar).removeAll();
            verify(task).cancel();
            assertThat(bossBars).isEmpty();
            assertThat(tasks).isEmpty();
        }
    }

    @Nested
    @DisplayName("Init and Economy Setup")
    class InitAndEconomySetup {

        @Test
        @DisplayName("init should warn and leave economy unset when Vault plugin is absent")
        void initWithoutVault() throws Exception {
            UltiTradeTestHelper.setField(service, "plugin", UltiTradeTestHelper.getMockPlugin());
            com.ultikits.plugins.trade.i18n.CatalogueText.install(service, "zh");
            UltiTradeTestHelper.setField(service, "economy", null);
            when(config.isEnableMoneyTrade()).thenReturn(true);
            // Vault absent: PluginManager.getPlugin("Vault") returns null by default

            service.init();

            assertThat(service.hasEconomy()).isFalse();
            verify(UltiTradeTestHelper.getMockLogger()).warn(com.ultikits.plugins.trade.i18n.CatalogueText.entries("zh")
                    .getOrDefault("log_vault_missing", "<lang/zh has no log_vault_missing>"));
        }

        @Test
        @DisplayName("init should leave economy unset when Vault is present but no provider is registered")
        void initVaultPresentNoProvider() throws Exception {
            UltiTradeTestHelper.setField(service, "plugin", UltiTradeTestHelper.getMockPlugin());
            com.ultikits.plugins.trade.i18n.CatalogueText.install(service, "zh");
            UltiTradeTestHelper.setField(service, "economy", null);
            when(config.isEnableMoneyTrade()).thenReturn(true);

            org.bukkit.plugin.Plugin vaultPlugin = mock(org.bukkit.plugin.Plugin.class);
            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPluginManager().getPlugin("Vault")).thenReturn(vaultPlugin);
            when(server.getServicesManager().getRegistration(Economy.class)).thenReturn(null);

            service.init();

            // Positively prove the mid-branch was reached: `economy` starts null and
            // hasEconomy() is already false in the initial state, so the end-state
            // assertion alone would also pass under a mutation that short-circuits
            // setupEconomy() right after the Vault-presence check, never reaching the
            // registration lookup. Mirrors initMoneyTradeDisabled's never()-call proof
            // for the opposite branch.
            verify(server.getServicesManager()).getRegistration(Economy.class);
            assertThat(service.hasEconomy()).isFalse();
        }

        @Test
        @DisplayName("init should adopt the registered Vault economy provider when one is available")
        void initVaultPresentWithProvider() throws Exception {
            UltiTradeTestHelper.setField(service, "plugin", UltiTradeTestHelper.getMockPlugin());
            com.ultikits.plugins.trade.i18n.CatalogueText.install(service, "zh");
            UltiTradeTestHelper.setField(service, "economy", null);
            when(config.isEnableMoneyTrade()).thenReturn(true);

            org.bukkit.plugin.Plugin vaultPlugin = mock(org.bukkit.plugin.Plugin.class);
            Economy vaultEconomy = mock(Economy.class);
            @SuppressWarnings("unchecked")
            org.bukkit.plugin.RegisteredServiceProvider<Economy> registration =
                    mock(org.bukkit.plugin.RegisteredServiceProvider.class);
            when(registration.getProvider()).thenReturn(vaultEconomy);

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPluginManager().getPlugin("Vault")).thenReturn(vaultPlugin);
            when(server.getServicesManager().getRegistration(Economy.class)).thenReturn(registration);

            service.init();

            assertThat(service.hasEconomy()).isTrue();
            assertThat(service.getEconomy()).isSameAs(vaultEconomy);
        }

        @Test
        @DisplayName("init should skip economy setup entirely when money trading is disabled")
        void initMoneyTradeDisabled() throws Exception {
            UltiTradeTestHelper.setField(service, "plugin", UltiTradeTestHelper.getMockPlugin());
            com.ultikits.plugins.trade.i18n.CatalogueText.install(service, "zh");
            UltiTradeTestHelper.setField(service, "economy", null);
            when(config.isEnableMoneyTrade()).thenReturn(false);

            org.bukkit.plugin.Plugin vaultPlugin = mock(org.bukkit.plugin.Plugin.class);
            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPluginManager().getPlugin("Vault")).thenReturn(vaultPlugin);

            service.init();

            // If setupEconomy() had run, Vault's presence alone would have triggered a
            // services-manager lookup regardless of whether a provider exists; proving that
            // lookup never happened is what shows the whole method was skipped, not just its
            // outcome.
            verify(server.getServicesManager(), never()).getRegistration(any());
            assertThat(service.hasEconomy()).isFalse();
        }
    }

    @Nested
    @DisplayName("Request BossBar Countdown")
    class RequestBossBarCountdown {

        @BeforeEach
        void playersInSameWorld() {
            // Cross-world cases override this ordinary request fixture explicitly.
            doReturn(player1.getWorld()).when(player2).getWorld();
            doReturn(player1.getLocation().clone()).when(player2).getLocation();
        }

        @Test
        @DisplayName("countdown turns the bar pink between six and ten seconds remaining")
        void countdownTurnsPinkNearExpiry() throws Exception {
            when(config.getMaxDistance()).thenReturn(0);
            when(config.getRequestTimeout()).thenReturn(11);

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            org.bukkit.boss.BossBar bar = mock(org.bukkit.boss.BossBar.class);
            when(server.createBossBar(anyString(), any(org.bukkit.boss.BarColor.class), any(org.bukkit.boss.BarStyle.class)))
                    .thenReturn(bar);

            org.bukkit.scheduler.BukkitScheduler scheduler = server.getScheduler();
            org.mockito.ArgumentCaptor<Runnable> captor = org.mockito.ArgumentCaptor.forClass(Runnable.class);

            service.sendRequest(player1, player2);

            verify(scheduler).runTaskTimer(any(), captor.capture(), anyLong(), anyLong());

            // First tick: 11 - 1 = 10 seconds remaining -> pink, not yet red
            captor.getValue().run();

            verify(bar).setColor(org.bukkit.boss.BarColor.PINK);
            verify(bar, never()).setColor(org.bukkit.boss.BarColor.RED);
        }

        @Test
        @DisplayName("countdown turns the bar red within the final five seconds")
        void countdownTurnsRedNearExpiry() throws Exception {
            when(config.getMaxDistance()).thenReturn(0);
            when(config.getRequestTimeout()).thenReturn(6);

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            org.bukkit.boss.BossBar bar = mock(org.bukkit.boss.BossBar.class);
            when(server.createBossBar(anyString(), any(org.bukkit.boss.BarColor.class), any(org.bukkit.boss.BarStyle.class)))
                    .thenReturn(bar);

            org.bukkit.scheduler.BukkitScheduler scheduler = server.getScheduler();
            org.mockito.ArgumentCaptor<Runnable> captor = org.mockito.ArgumentCaptor.forClass(Runnable.class);

            service.sendRequest(player1, player2);

            verify(scheduler).runTaskTimer(any(), captor.capture(), anyLong(), anyLong());

            // First tick: 6 - 1 = 5 seconds remaining -> red
            captor.getValue().run();

            verify(bar).setColor(org.bukkit.boss.BarColor.RED);
        }

        @Test
        @DisplayName("countdown removes the boss bar and cancels its task when time expires")
        void countdownExpiryRemovesBar() throws Exception {
            when(config.getMaxDistance()).thenReturn(0);
            when(config.getRequestTimeout()).thenReturn(1);

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            org.bukkit.boss.BossBar bar = mock(org.bukkit.boss.BossBar.class);
            when(server.createBossBar(anyString(), any(org.bukkit.boss.BarColor.class), any(org.bukkit.boss.BarStyle.class)))
                    .thenReturn(bar);

            org.bukkit.scheduler.BukkitScheduler scheduler = server.getScheduler();
            org.mockito.ArgumentCaptor<Runnable> captor = org.mockito.ArgumentCaptor.forClass(Runnable.class);

            service.sendRequest(player1, player2);

            verify(scheduler).runTaskTimer(any(), captor.capture(), anyLong(), anyLong());

            Map<UUID, org.bukkit.scheduler.BukkitTask> bossBarTasks =
                    UltiTradeTestHelper.getField(service, "bossBarTasks");
            org.bukkit.scheduler.BukkitTask task = bossBarTasks.get(uuid2);

            // First tick: 1 - 1 = 0 seconds remaining -> expiry
            captor.getValue().run();

            verify(bar).removeAll();
            verify(task).cancel();

            Map<UUID, org.bukkit.boss.BossBar> requestBossBars =
                    UltiTradeTestHelper.getField(service, "requestBossBars");
            assertThat(requestBossBars).doesNotContainKey(uuid2);
            assertThat(bossBarTasks).doesNotContainKey(uuid2);
        }
    }

    @Nested
    @DisplayName("Accept Request - Additional Paths")
    class AcceptRequestAdditional {

        @Test
        @DisplayName("acceptRequest should start the trade when the requester is online")
        void acceptRequestStartsTrade() throws Exception {
            doReturn(player1.getWorld()).when(player2).getWorld();
            doReturn(player1.getLocation().clone()).when(player2).getLocation();
            Map<UUID, TradeRequest> pendingRequests = UltiTradeTestHelper.getField(service, "pendingRequests");
            TradeRequest request = new TradeRequest(uuid2, uuid1);
            pendingRequests.put(uuid1, request);

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid2)).thenReturn(player2);
            when(player2.isOnline()).thenReturn(true);

            boolean result = service.acceptRequest(player1);

            assertThat(result).isTrue();
            assertThat(service.isTrading(uuid1)).isTrue();
            assertThat(service.isTrading(uuid2)).isTrue();
            verify(player1).openInventory(any(org.bukkit.inventory.Inventory.class));
            verify(player2).openInventory(any(org.bukkit.inventory.Inventory.class));
        }
    }

    @Nested
    @DisplayName("Complete/Cancel Trade - Player2 Overflow Mirror")
    class OverflowMirror {

        @Test
        @DisplayName("completeTrade should drop player2's overflowed items onto player1 when player1's inventory is full")
        void completeTradeOverflowFromPlayer2() throws Exception {
            when(config.isEnableExpTrade()).thenReturn(false);

            TradeSession session = new TradeSession(player1, player2);
            ItemStack emerald = new ItemStack(Material.EMERALD, 64);
            session.setItem(uuid2, 0, emerald);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            HashMap<Integer, ItemStack> overflow = new HashMap<>();
            overflow.put(0, emerald);
            when(player1.getInventory().addItem(any(ItemStack.class))).thenReturn(overflow);

            service.completeTrade(session);

            verify(player1.getWorld()).dropItemNaturally(eq(player1.getLocation()), eq(emerald));
            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
        }

        @Test
        @DisplayName("cancelTrade should drop player2's overflowed items back to player2 when their inventory is full")
        void cancelTradeOverflowFromPlayer2() throws Exception {
            TradeSession session = new TradeSession(player1, player2);
            ItemStack emerald = new ItemStack(Material.EMERALD, 64);
            session.setItem(uuid2, 0, emerald);

            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(service, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(service, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(uuid1, session.getSessionId());
            playerSessionMap.put(uuid2, session.getSessionId());

            org.bukkit.Server server = org.bukkit.Bukkit.getServer();
            when(server.getPlayer(uuid1)).thenReturn(player1);
            when(server.getPlayer(uuid2)).thenReturn(player2);

            HashMap<Integer, ItemStack> overflow = new HashMap<>();
            overflow.put(0, emerald);
            when(player2.getInventory().addItem(any(ItemStack.class))).thenReturn(overflow);

            service.cancelTrade(session, Text.plain("test"));

            verify(player2.getWorld()).dropItemNaturally(eq(player2.getLocation()), eq(emerald));
        }
    }
}
