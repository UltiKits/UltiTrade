package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.UltiTrade;
import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.trade.entity.TradeRequest;
import com.ultikits.plugins.trade.entity.TradeSession;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.context.SimpleContainer;
import com.ultikits.ultitools.ui.Grid;
import com.ultikits.ultitools.ui.GridSession;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicesManager;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.scheduling.TaskContext;
import com.ultikits.ultitools.scheduling.TaskHandle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * UltiKits/UltiTrade#26: {@code /ul reload UltiTrade} re-initialises the same {@link TradeConfig}
 * instance in place and then calls the module's {@code onReload()} hook. Three keys are captured
 * into service state when the services start ({@code enable-money-trade} through the Vault
 * economy lookup, {@code enable-trade-log} and {@code cleanup-interval-hours} through the cleanup
 * task), so the hook must reconcile both services with the reloaded values.
 * <p>
 * Each test edits {@code config/trade.yml}, re-runs {@code TradeConfig#init} on the same instance
 * (what the framework's config reload does), then invokes the module's {@code onReload()} through
 * {@link UltiToolsPlugin}, the way the framework's {@code reloadSelf()} does.
 */
@DisplayName("onReload reconciles init-captured configuration (UltiKits/UltiTrade#26)")
class TradeReloadReconciliationTest {

    @TempDir
    Path moduleFolder;

    private File configFile;
    private UltiTrade plugin;
    private TradeConfig config;
    private TradeService tradeService;

    /**
     * Monotonic clock shared by the service and the sessions built here, so a test can wait out the
     * three-second confirmation lock after an offer change instead of sleeping.
     */
    private final java.util.concurrent.atomic.AtomicLong clock =
            new java.util.concurrent.atomic.AtomicLong(System.nanoTime());
    private TradeLogService logService;
    private Scheduler tasks;

    @BeforeEach
    void setUp() throws Exception {
        UltiTradeTestHelper.setUp();
        configFile = moduleFolder.resolve("config").resolve("trade.yml").toFile();
        assertThat(configFile.getParentFile().mkdirs()).isTrue();

        plugin = mock(UltiTrade.class, CALLS_REAL_METHODS);
        setResourceFolderPath(plugin, moduleFolder.toString());
        config = new TradeConfig();
        // No language is loaded and no framework instance runs in a unit test: answer i18n from the
        // Chinese file this module ships, and hand the module its own configuration, as the framework
        // does (UltiKits/UltiTrade#16)
        com.ultikits.plugins.trade.i18n.CatalogueText.install(plugin, "zh");
        doReturn(config).when(plugin).getConfig(TradeConfig.class);
        // The framework's language setting (UltiTools' config.yml), which the config-text pass reads;
        // no framework instance runs here.

        tradeService = new TradeService();
        UltiTradeTestHelper.setField(tradeService, "plugin", UltiTradeTestHelper.getMockPlugin());
        com.ultikits.plugins.trade.i18n.CatalogueText.install(tradeService, "zh");
        UltiTradeTestHelper.setField(tradeService, "config", config);
        UltiTradeTestHelper.setField(tradeService, "nanoTime",
                (java.util.function.LongSupplier) clock::get);

        logService = new TradeLogService();
        UltiTradeTestHelper.setField(logService, "plugin", UltiTradeTestHelper.getMockPlugin());
        com.ultikits.plugins.trade.i18n.CatalogueText.install(logService, "zh");
        UltiTradeTestHelper.setField(logService, "config", config);
        tasks = UltiTradeTestHelper.mockTaskScheduler();
        UltiTradeTestHelper.setField(tradeService, "scheduler", tasks);
        UltiTradeTestHelper.setField(logService, "scheduler", tasks);

        SimpleContainer context = mock(SimpleContainer.class);
        when(context.getBean(TradeService.class)).thenReturn(tradeService);
        when(context.getBean(TradeLogService.class)).thenReturn(logService);
        doReturn(context).when(plugin).getContext();
        doReturn(UltiTradeTestHelper.getMockLogger()).when(plugin).getLogger();
    }

    @AfterEach
    void tearDown() throws Exception {
        UltiTradeTestHelper.tearDown();
    }

    @Test
    void aFailedGridUpdateReportsThePlayerAndDoesNotStopTheOtherGrid() throws Exception {
        loadConfig("enable-trade-log: false\n");
        Player first = UltiTradeTestHelper.createMockPlayer("First", UUID.randomUUID());
        Player second = UltiTradeTestHelper.createMockPlayer("Second", UUID.randomUUID());
        when(Bukkit.getServer().getPlayer(first.getUniqueId())).thenReturn(first);
        when(Bukkit.getServer().getPlayer(second.getUniqueId())).thenReturn(second);
        var firstView = mock(GridSession.class);
        var secondView = mock(GridSession.class);
        for (var view : java.util.List.of(firstView, secondView)) {
            when(view.isOpen()).thenReturn(true);
            when(view.result()).thenReturn(new CompletableFuture<>());
        }
        var ui = UltiTradeTestHelper.mockGridUi();
        doReturn(firstView).when(ui).show(eq(first), any(Grid.class));
        doReturn(secondView).when(ui).show(eq(second), any(Grid.class));
        UltiTradeTestHelper.setField(tradeService, "ui", ui);
        tradeService.startTrade(first, second);
        doThrow(new IllegalStateException("grid unavailable")).when(firstView).update(any(Grid.class));

        var report = reload("enable-trade-log: false\ntrade-tax: 0.1\n");

        assertThat(report.isPartial()).isTrue();
        assertThat(report.getPartialReasons()).singleElement().asString().contains("First").doesNotContain("Second");
        verify(secondView).update(any(Grid.class));
        assertThat(tradeService.isTrading(first.getUniqueId())).isTrue();
    }

    @Nested
    @DisplayName("enable-money-trade")
    class MoneyTrade {

        private Economy vaultEconomy;
        private Server server;

        @BeforeEach
        void registerVaultProvider() {
            server = Bukkit.getServer();
            vaultEconomy = mock(Economy.class);
            when(server.getPluginManager().getPlugin("Vault")).thenReturn(mock(Plugin.class));
            stubProvider(server, vaultEconomy);
        }

        @Test
        @DisplayName("false at startup, then true and reload: money trading becomes available without a restart")
        void falseToTrueEnablesMoneyTrade() throws Exception {
            loadConfig("enable-money-trade: false\n");
            tradeService.init();
            // Precondition is verifiably false at boot: no lookup happened and money trade is off.
            verify(server.getServicesManager(), never()).getRegistration(any());
            assertThat(tradeService.hasEconomy()).isFalse();

            reload("enable-money-trade: true\n");

            assertThat(tradeService.hasEconomy()).isTrue();
            assertThat(tradeService.getEconomy()).isSameAs(vaultEconomy);
        }

        @Test
        @DisplayName("true at startup, then false and reload: money trading stops and the provider is dropped")
        void trueToFalseDisablesMoneyTrade() throws Exception {
            loadConfig("enable-money-trade: true\n");
            tradeService.init();
            assertThat(tradeService.hasEconomy()).isTrue();

            reload("enable-money-trade: false\n");

            assertThat(tradeService.hasEconomy()).isFalse();
            assertThat(tradeService.getEconomy()).isNull();
        }

        @Test
        @DisplayName("false, true, false, true across reloads ends with the provider registered at the last lookup")
        void repeatedTogglesStayConsistent() throws Exception {
            Economy secondProvider = mock(Economy.class);
            loadConfig("enable-money-trade: false\n");
            tradeService.init();

            reload("enable-money-trade: true\n");
            assertThat(tradeService.getEconomy()).isSameAs(vaultEconomy);
            reload("enable-money-trade: false\n");
            assertThat(tradeService.hasEconomy()).isFalse();
            stubProvider(server, secondProvider);
            reload("enable-money-trade: true\n");

            assertThat(tradeService.hasEconomy()).isTrue();
            assertThat(tradeService.getEconomy()).isSameAs(secondProvider);
        }

        @Test
        @DisplayName("true stays true while the provider is replaced: the reload adopts the new provider")
        void unchangedKeyAdoptsReplacedProvider() throws Exception {
            Economy replacement = mock(Economy.class);
            loadConfig("enable-money-trade: true\n");
            tradeService.init();
            assertThat(tradeService.getEconomy()).isSameAs(vaultEconomy);

            stubProvider(server, replacement);
            reload("enable-money-trade: true\n");

            assertThat(tradeService.getEconomy()).isSameAs(replacement);
        }

        @Test
        @DisplayName("provider present, then absent, then a different one: each reload holds exactly what the lookup found")
        void providerPresentAbsentDifferent() throws Exception {
            Economy different = mock(Economy.class);
            loadConfig("enable-money-trade: true\n");
            tradeService.init();
            assertThat(tradeService.getEconomy()).isSameAs(vaultEconomy);

            when(server.getServicesManager().getRegistration(Economy.class)).thenReturn(null);
            reload("enable-money-trade: true\n");
            assertThat(tradeService.getEconomy()).isNull();
            assertThat(tradeService.hasEconomy()).isFalse();

            stubProvider(server, different);
            reload("enable-money-trade: true\n");
            assertThat(tradeService.getEconomy()).isSameAs(different);
            assertThat(tradeService.hasEconomy()).isTrue();
        }

        @Test
        @DisplayName("Vault removed while money trading stays on: the held provider is dropped and the warning is logged")
        void vaultGoneDropsProvider() throws Exception {
            loadConfig("enable-money-trade: true\n");
            tradeService.init();
            assertThat(tradeService.getEconomy()).isSameAs(vaultEconomy);

            when(server.getPluginManager().getPlugin("Vault")).thenReturn(null);
            reload("enable-money-trade: true\n");

            assertThat(tradeService.getEconomy()).isNull();
            verify(UltiTradeTestHelper.getMockLogger()).warn(zhLine("log_vault_missing"));
        }

        @Test
        @DisplayName("money trading on and Vault present without a provider: the reload logs that money trading is disabled")
        void noProviderIsReported() throws Exception {
            when(server.getServicesManager().getRegistration(Economy.class)).thenReturn(null);
            loadConfig("enable-money-trade: true\n");
            tradeService.init();

            reload("enable-money-trade: true\n");

            verify(UltiTradeTestHelper.getMockLogger(), times(2))
                    .warn(zhLine("log_no_economy_provider"));
        }

        @Test
        @DisplayName("money trading off: a reload performs no lookup and logs nothing, whether or not Vault exists")
        void moneyTradeOffLogsNothing() throws Exception {
            when(server.getPluginManager().getPlugin("Vault")).thenReturn(null);
            loadConfig("enable-money-trade: false\n");
            tradeService.init();

            reload("enable-money-trade: false\n");

            verify(server.getServicesManager(), never()).getRegistration(any());
            verify(UltiTradeTestHelper.getMockLogger(), never()).warn(anyString());
        }
    }

    @Nested
    @DisplayName("a pending trade request keeps the timeout it was sent with across a reload (UltiKits/UltiTrade#26)")
    class PendingRequestTimeout {

        private Server server;
        private Player sender;
        private Player receiver;
        private BossBar bar;
        private TaskContext scheduler;

        @BeforeEach
        void players() throws Exception {
            server = Bukkit.getServer();
            TradeLogService requestLog = mock(TradeLogService.class);
            when(requestLog.isTradeEnabled(any())).thenReturn(true);
            when(requestLog.isBlocked(any(), any())).thenReturn(false);
            UltiTradeTestHelper.setField(tradeService, "logService", requestLog);
            sender = UltiTradeTestHelper.createMockPlayer("Sender", UUID.randomUUID());
            receiver = UltiTradeTestHelper.createMockPlayer("Receiver", UUID.randomUUID());
            doReturn(sender.getWorld()).when(receiver).getWorld();
            doReturn(sender.getLocation().clone()).when(receiver).getLocation();
            UUID senderId = sender.getUniqueId();
            UUID receiverId = receiver.getUniqueId();
            doReturn(sender).when(server).getPlayer(senderId);
            doReturn(receiver).when(server).getPlayer(receiverId);
            bar = mock(BossBar.class);
            doReturn(bar).when(server).createBossBar(anyString(), any(BarColor.class), any(BarStyle.class));
            scheduler = tasks.global();
        }

        private Runnable sendRequestWithTimeout(int seconds) throws Exception {
            loadConfig("max-distance: 0\nrequest-timeout: " + seconds + "\n");
            assertThat(tradeService.sendRequest(sender, receiver)).isTrue();
            ArgumentCaptor<Consumer<TaskHandle>> countdown = ArgumentCaptor.captor();
            verify(scheduler).runRepeating(eq(Duration.ofSeconds(1)), eq(Duration.ofSeconds(1)), countdown.capture());
            return () -> countdown.getValue().accept(mock(TaskHandle.class));
        }

        @SuppressWarnings("PMD.AvoidAccessibilityAlteration") // ages the request without waiting in real time
        private void ageRequest(long millis) throws Exception {
            Map<UUID, TradeRequest> pending = UltiTradeTestHelper.getField(tradeService, "pendingRequests");
            TradeRequest request = pending.get(receiver.getUniqueId());
            Field timestamp = TradeRequest.class.getDeclaredField("timestamp");
            timestamp.setAccessible(true);
            timestamp.set(request, System.currentTimeMillis() - millis);
        }

        @Test
        @DisplayName("request-timeout 30 reloaded to 5: the bar keeps counting down from 30 and never gets a progress above 1.0")
        void barKeepsOriginalTimeoutWhenLowered() throws Exception {
            Runnable countdown = sendRequestWithTimeout(30);

            reload("max-distance: 0\nrequest-timeout: 5\n");
            countdown.run();

            ArgumentCaptor<Double> progress = ArgumentCaptor.forClass(Double.class);
            verify(bar, atLeastOnce()).setProgress(progress.capture());
            assertThat(progress.getAllValues()).allSatisfy(value -> assertThat(value).isBetween(0.0, 1.0));
            assertThat(progress.getValue()).isEqualTo(29.0 / 30.0);
        }

        @Test
        @DisplayName("request-timeout 5 reloaded to 30: the bar counts down from 5 and is removed at the original deadline")
        void barKeepsOriginalTimeoutWhenRaised() throws Exception {
            Runnable countdown = sendRequestWithTimeout(5);

            reload("max-distance: 0\nrequest-timeout: 30\n");
            countdown.run();

            verify(bar).setProgress(4.0 / 5.0);
            for (int tick = 0; tick < 4; tick++) {
                countdown.run();
            }
            verify(bar).removeAll();
        }

        @Test
        @DisplayName("request-timeout 30 reloaded to 5: a request 10 seconds old can still be accepted, as promised when it was sent")
        void acceptUsesOriginalTimeoutWhenLowered() throws Exception {
            sendRequestWithTimeout(30);
            reload("max-distance: 0\nrequest-timeout: 5\n");
            ageRequest(10_000L);
            UltiTradeTestHelper.setField(tradeService, "ui", UltiTradeTestHelper.mockGridUi());

            assertThat(tradeService.acceptRequest(receiver)).isTrue();
            assertThat(tradeService.isTrading(receiver.getUniqueId())).isTrue();
        }

        @Test
        @DisplayName("request-timeout 5 reloaded to 30: a request 10 seconds old has expired at its original deadline and cannot be accepted")
        void acceptUsesOriginalTimeoutWhenRaised() throws Exception {
            sendRequestWithTimeout(5);
            reload("max-distance: 0\nrequest-timeout: 30\n");
            ageRequest(10_000L);

            assertThat(tradeService.acceptRequest(receiver)).isFalse();
            assertThat(tradeService.isTrading(receiver.getUniqueId())).isFalse();
        }

        @Test
        @DisplayName("the cleanup task expires a request at the timeout it was sent with, not the reloaded one")
        void cleanupUsesOriginalTimeout() throws Exception {
            sendRequestWithTimeout(5);
            reload("max-distance: 0\nrequest-timeout: 30\n");
            ageRequest(10_000L);

            tradeService.cleanupExpiredRequests();

            Map<UUID, TradeRequest> pending = UltiTradeTestHelper.getField(tradeService, "pendingRequests");
            assertThat(pending).doesNotContainKey(receiver.getUniqueId());
        }

        @Test
        @DisplayName("the cleanup task keeps a request that is still within the timeout it was sent with after the timeout is lowered")
        void cleanupKeepsRequestWithinOriginalTimeout() throws Exception {
            sendRequestWithTimeout(30);
            reload("max-distance: 0\nrequest-timeout: 5\n");
            ageRequest(10_000L);

            tradeService.cleanupExpiredRequests();

            Map<UUID, TradeRequest> pending = UltiTradeTestHelper.getField(tradeService, "pendingRequests");
            assertThat(pending).containsKey(receiver.getUniqueId());
        }
    }

     @Nested
    @DisplayName("a trade that is open while a reload turns money trading off")
    class MidTradeDisable {

        private Economy vaultEconomy;
        private Server server;
        private TradeLogService sessionLog;
        private Player offerer;
        private Player counterparty;
        private PlayerInventory offererInventory;
        private PlayerInventory counterpartyInventory;
        private ItemStack offererItem;
        private ItemStack counterpartyItem;
        private TradeSession session;

        @BeforeEach
        void openTradeWithMoneyOffered() throws Exception {
            server = Bukkit.getServer();
            vaultEconomy = UltiTradeTestHelper.createMockEconomy();
            when(server.getPluginManager().getPlugin("Vault")).thenReturn(mock(Plugin.class));
            stubProvider(server, vaultEconomy);

            sessionLog = mock(TradeLogService.class);
            UltiTradeTestHelper.setField(tradeService, "logService", sessionLog);

            offerer = UltiTradeTestHelper.createMockPlayer("Offerer", UUID.randomUUID());
            counterparty = UltiTradeTestHelper.createMockPlayer("Counterparty", UUID.randomUUID());
            UUID offererId = offerer.getUniqueId();
            UUID counterpartyId = counterparty.getUniqueId();
            doReturn(offerer).when(server).getPlayer(offererId);
            doReturn(counterparty).when(server).getPlayer(counterpartyId);
            offererInventory = offerer.getInventory();
            counterpartyInventory = counterparty.getInventory();
            when(offererInventory.addItem(any(ItemStack.class))).thenReturn(new HashMap<>());
            when(counterpartyInventory.addItem(any(ItemStack.class))).thenReturn(new HashMap<>());

            loadConfig("enable-money-trade: true\n");
            tradeService.init();
            assertThat(tradeService.hasEconomy()).isTrue();

            session = new TradeSession(offerer, counterparty, 0, clock::get);
            // Real stacks of two distinguishable materials, not mocks: the delivery path copies the
            // stack it hands over (UltiKits/UltiTrade#37) and a Mockito mock's clone() is null, while the
            // verifications below match by equality and so stay exactly as discriminating as before.
            offererItem = new ItemStack(Material.DIAMOND, 4);
            counterpartyItem = new ItemStack(Material.GOLD_INGOT, 6);
            session.setItem(offerer.getUniqueId(), 0, offererItem);
            session.setItem(counterparty.getUniqueId(), 0, counterpartyItem);
            session.setMoney(offerer.getUniqueId(), 1000.0);
            Map<UUID, TradeSession> activeSessions = UltiTradeTestHelper.getField(tradeService, "activeSessions");
            Map<UUID, UUID> playerSessionMap = UltiTradeTestHelper.getField(tradeService, "playerSessionMap");
            activeSessions.put(session.getSessionId(), session);
            playerSessionMap.put(offerer.getUniqueId(), session.getSessionId());
            playerSessionMap.put(counterparty.getUniqueId(), session.getSessionId());
        }

        /**
         * UltiKits/UltiTrade#28: a reload that makes money trading unavailable withdraws the money
         * already offered, tells both players, and leaves an item trade they can still complete. Before,
         * the offer could not be withdrawn at all and the trade could only be cancelled.
         */
        @Test
        @DisplayName("A offers money, a reload turns money trading off: the money offer is withdrawn, both are told, and the item trade then completes (UltiKits/UltiTrade#28)")
        void reloadThatDisablesMoneyWithdrawsTheMoneyOffer() throws Exception {
            reload("enable-money-trade: false\n");

            assertThat(session.getPlayerMoney(offerer.getUniqueId())).isEqualTo(0.0);
            verify(offerer).sendMessage(contains(MONEY_OFFER_WITHDRAWN));
            verify(counterparty).sendMessage(contains(MONEY_OFFER_WITHDRAWN));

            clock.addAndGet(java.util.concurrent.TimeUnit.SECONDS.toNanos(3)); // the lock that followed the last offer change has run out

            session.setConfirmed(offerer.getUniqueId(), true);
            tradeService.confirmTrade(counterparty);

            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
            verify(vaultEconomy, never()).withdrawPlayer(any(Player.class), anyDouble());
            verify(vaultEconomy, never()).depositPlayer(any(Player.class), anyDouble());
            verify(counterpartyInventory).addItem(UltiTradeTestHelper.deliveredCopyOf(offererItem));
            verify(offererInventory).addItem(UltiTradeTestHelper.deliveredCopyOf(counterpartyItem));
        }

        @Test
        @DisplayName("the accepting player offered the money: a reload that turns money trading off withdraws that offer too (UltiKits/UltiTrade#28)")
        void counterpartyMoneyIsWithdrawnToo() throws Exception {
            session.setMoney(offerer.getUniqueId(), 0.0);
            session.setMoney(counterparty.getUniqueId(), 1000.0);

            reload("enable-money-trade: false\n");

            assertThat(session.getPlayerMoney(counterparty.getUniqueId())).isEqualTo(0.0);
            verify(counterparty).sendMessage(contains(MONEY_OFFER_WITHDRAWN));
            verify(vaultEconomy, never()).withdrawPlayer(any(Player.class), anyDouble());
        }

        @Test
        @DisplayName("provider still held but enable-money-trade already false in memory (hook not reached): the money trade is cancelled")
        void heldProviderWithMoneyTradeOffCancelsTrade() throws Exception {
            clock.addAndGet(java.util.concurrent.TimeUnit.SECONDS.toNanos(3)); // the lock that followed the last offer change has run out
            session.setConfirmed(offerer.getUniqueId(), true);

            // Only the configuration changes: onReload() is not run, so the provider stays held.
            loadConfig("enable-money-trade: false\n");
            assertThat(tradeService.getEconomy()).isSameAs(vaultEconomy);
            tradeService.confirmTrade(counterparty);

            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
            verify(vaultEconomy, never()).withdrawPlayer(any(Player.class), anyDouble());
            verify(vaultEconomy, never()).depositPlayer(any(Player.class), anyDouble());
        }

        @Test
        @DisplayName("one player confirmed, then a reload changes trade-tax: the trade does not complete on the other player's confirmation and both must confirm again")
        void reloadResetsConfirmationsBeforeChangedTermsApply() throws Exception {
            loadConfig("enable-money-trade: true\ntrade-tax: 0.0\n");
            clock.addAndGet(java.util.concurrent.TimeUnit.SECONDS.toNanos(3)); // the lock that followed the last offer change has run out
            session.setConfirmed(offerer.getUniqueId(), true);

            reload("enable-money-trade: true\ntrade-tax: 1.0\n");
            tradeService.confirmTrade(counterparty);

            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.TRADING);
            assertThat(session.isConfirmed(offerer.getUniqueId())).isFalse();
            verify(vaultEconomy, never()).withdrawPlayer(any(Player.class), anyDouble());
            verify(counterpartyInventory, never()).addItem(UltiTradeTestHelper.deliveredCopyOf(offererItem));
            verify(offerer).sendMessage(contains(RECONFIRM_AFTER_RELOAD));
        }

        @Test
        @DisplayName("experience offered, then a reload turns enable-exp-trade off: the experience offer is withdrawn, both are told, and the item trade completes (UltiKits/UltiTrade#28)")
        void reloadThatDisablesExperienceWithdrawsTheExperienceOffer() throws Exception {
            session.setMoney(offerer.getUniqueId(), 0.0);
            session.setExp(offerer.getUniqueId(), 100);

            reload("enable-money-trade: true\nenable-exp-trade: false\n");

            assertThat(session.getPlayerExp(offerer.getUniqueId())).isEqualTo(0);
            verify(offerer).sendMessage(contains(EXP_OFFER_WITHDRAWN));
            verify(counterparty).sendMessage(contains(EXP_OFFER_WITHDRAWN));

            clock.addAndGet(java.util.concurrent.TimeUnit.SECONDS.toNanos(3)); // the lock that followed the last offer change has run out

            session.setConfirmed(offerer.getUniqueId(), true);
            tradeService.confirmTrade(counterparty);

            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
            verify(counterparty, never()).giveExp(anyInt());
            verify(offerer, never()).setExp(anyFloat());
        }

        @Test
        @DisplayName("POSITIVE CONTROL: a reload that keeps money trading on leaves the money offer alone")
        void reloadThatKeepsMoneyLeavesTheOffer() throws Exception {
            reload("enable-money-trade: true\n");

            assertThat(session.getPlayerMoney(offerer.getUniqueId())).isEqualTo(1000.0);
            verify(offerer, never()).sendMessage(contains(MONEY_OFFER_WITHDRAWN));
        }

        @Test
        @DisplayName("no money offered: a reload that turns money trading off does not stop an item-only trade")
        void itemOnlyTradeStillCompletes() throws Exception {
            session.setMoney(offerer.getUniqueId(), 0.0);

            reload("enable-money-trade: false\n");
            clock.addAndGet(java.util.concurrent.TimeUnit.SECONDS.toNanos(3)); // the lock that followed the last offer change has run out
            session.setConfirmed(offerer.getUniqueId(), true);
            tradeService.confirmTrade(counterparty);

            assertThat(session.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
            verify(counterpartyInventory).addItem(UltiTradeTestHelper.deliveredCopyOf(offererItem));
            verify(offererInventory).addItem(UltiTradeTestHelper.deliveredCopyOf(counterpartyItem));
        }
    }

    @Nested
    @DisplayName("enable-trade-log and cleanup-interval-hours")
    class CleanupTask {

        private TaskContext scheduler;
        private TaskHandle first;
        private TaskHandle second;
        private TaskHandle third;

        @BeforeEach
        void distinctTasks() {
            scheduler = tasks.global();
            first = mock(TaskHandle.class);
            second = mock(TaskHandle.class);
            third = mock(TaskHandle.class);
            when(scheduler.runRepeating(any(Duration.class), any(Duration.class), any()))
                    .thenReturn(first, second, third);
        }

        @Test
        @DisplayName("true at startup, then false and reload: the running cleanup task is cancelled and none is started")
        void trueToFalseCancelsCleanupTask() throws Exception {
            loadConfig("enable-trade-log: true\n");
            logService.init();
            verify(scheduler, times(1)).runRepeating(any(Duration.class), any(Duration.class), any());

            reload("enable-trade-log: false\n");

            verify(first, times(1)).cancel();
            verify(scheduler, times(1)).runRepeating(any(Duration.class), any(Duration.class), any());
            assertThat((TaskHandle) UltiTradeTestHelper.getField(logService, "cleanupTask")).isNull();
        }

        @Test
        @DisplayName("false at startup, then true and reload: exactly one cleanup task is started with the configured interval")
        void falseToTrueStartsCleanupTask() throws Exception {
            loadConfig("enable-trade-log: false\ncleanup-interval-hours: 6\n");
            logService.init();
            verify(scheduler, never()).runRepeating(any(Duration.class), any(Duration.class), any());

            reload("enable-trade-log: true\ncleanup-interval-hours: 6\n");

            Duration ticks = Duration.ofHours(6);
            verify(scheduler, times(1)).runRepeating(eq(ticks), eq(ticks), any());
            assertThat((TaskHandle) UltiTradeTestHelper.getField(logService, "cleanupTask")).isSameAs(first);
        }

        @Test
        @DisplayName("changing cleanup-interval-hours replaces the task once; a second reload with the same interval keeps it")
        void intervalChangeReschedulesWithoutAccumulating() throws Exception {
            loadConfig("enable-trade-log: true\ncleanup-interval-hours: 24\n");
            logService.init();

            reload("enable-trade-log: true\ncleanup-interval-hours: 12\n");
            reload("enable-trade-log: true\ncleanup-interval-hours: 12\n");

            Duration twelveHours = Duration.ofHours(12);
            verify(scheduler, times(1)).runRepeating(eq(twelveHours), eq(twelveHours), any());
            verify(scheduler, times(2)).runRepeating(any(Duration.class), any(Duration.class), any());
            verify(first, times(1)).cancel();
            verify(second, never()).cancel();
            assertThat((TaskHandle) UltiTradeTestHelper.getField(logService, "cleanupTask")).isSameAs(second);
        }

        @Test
        @DisplayName("a reload that changes neither cleanup key keeps the running task and its countdown")
        void unrelatedReloadKeepsRunningTask() throws Exception {
            loadConfig("enable-trade-log: true\ncleanup-interval-hours: 24\nmax-distance: 50\n");
            logService.init();

            reload("enable-trade-log: true\ncleanup-interval-hours: 24\nmax-distance: 10\n");

            verify(first, never()).cancel();
            verify(scheduler, times(1)).runRepeating(any(Duration.class), any(Duration.class), any());
            assertThat((TaskHandle) UltiTradeTestHelper.getField(logService, "cleanupTask")).isSameAs(first);
        }

        @Test
        @DisplayName("logging on, off, on again with the same interval: a cleanup task is scheduled again")
        void onOffOnSameIntervalRestartsTask() throws Exception {
            loadConfig("enable-trade-log: true\ncleanup-interval-hours: 24\n");
            logService.init();

            reload("enable-trade-log: false\ncleanup-interval-hours: 24\n");
            verify(first, times(1)).cancel();
            reload("enable-trade-log: true\ncleanup-interval-hours: 24\n");

            Duration day = Duration.ofHours(24);
            verify(scheduler).runRepeating(eq(Duration.ofSeconds(1)), eq(day), any());
            verify(scheduler).runRepeating(eq(day), eq(day), any());
            assertThat((TaskHandle) UltiTradeTestHelper.getField(logService, "cleanupTask")).isSameAs(second);
        }

        @Test
        @DisplayName("logging off at startup and still off after a reload: nothing is scheduled")
        void offStaysOffSchedulesNothing() throws Exception {
            loadConfig("enable-trade-log: false\n");
            logService.init();

            reload("enable-trade-log: false\ncleanup-interval-hours: 6\n");

            verify(scheduler, never()).runRepeating(any(Duration.class), any(Duration.class), any());
        }

        @Test
        @DisplayName("if scheduling the replacement task fails, the previous task keeps running")
        void failedRescheduleKeepsPreviousTask() throws Exception {
            loadConfig("enable-trade-log: true\ncleanup-interval-hours: 24\n");
            logService.init();
            when(scheduler.runRepeating(any(Duration.class), any(Duration.class), any()))
                    .thenThrow(new IllegalStateException("scheduler unavailable"));

            loadConfig("enable-trade-log: true\ncleanup-interval-hours: 12\n");
            assertThatThrownBy(() -> logService.reloadCleanupTask()).isInstanceOf(IllegalStateException.class);

            verify(first, never()).cancel();
            assertThat((TaskHandle) UltiTradeTestHelper.getField(logService, "cleanupTask")).isSameAs(first);
        }
    }

    private static final String RECONFIRM_AFTER_RELOAD = "\u8BF7\u91CD\u65B0\u786E\u8BA4"; // "请重新确认"
    private static final String MONEY_OFFER_WITHDRAWN = "\u91D1\u5E01\u4EA4\u6613\u5DF2\u4E0D\u53EF\u7528"; // "金币交易已不可用"

    private static final String EXP_OFFER_WITHDRAWN = "\u7ECF\u9A8C\u4EA4\u6613\u5DF2\u4E0D\u53EF\u7528"; // "经验交易已不可用"


    /** Make the services manager return a registration for {@code provider}, built before the stub starts. */
    private static void stubProvider(Server server, Economy provider) {
        ServicesManager servicesManager = server.getServicesManager();
        RegisteredServiceProvider<Economy> registration = registrationOf(provider);
        doReturn(registration).when(servicesManager).getRegistration(Economy.class);
    }

    private static RegisteredServiceProvider<Economy> registrationOf(Economy provider) {
        @SuppressWarnings("unchecked")
        RegisteredServiceProvider<Economy> registration = mock(RegisteredServiceProvider.class);
        when(registration.getProvider()).thenReturn(provider);
        return registration;
    }

    private void loadConfig(String yaml) throws Exception {
        Files.write(configFile.toPath(), yaml.getBytes(StandardCharsets.UTF_8));
        config.init(plugin);
    }

    /** Edit the file, re-initialise the same config instance, then run the module's reload hook; returns its report. */
    @SuppressWarnings("PMD.AvoidAccessibilityAlteration") // onReload(ReloadReport) is protected on the framework base class
    private com.ultikits.ultitools.abstracts.ReloadReport reload(String yaml) throws Exception {
        loadConfig(yaml);
        // The hook the framework calls, with a fresh report, as reloadSelf() does (UltiKits/UltiTrade#50).
        Method hook = UltiToolsPlugin.class.getDeclaredMethod("onReload", com.ultikits.ultitools.abstracts.ReloadReport.class);
        hook.setAccessible(true);
        com.ultikits.ultitools.abstracts.ReloadReport report = new com.ultikits.ultitools.abstracts.ReloadReport();
        hook.invoke(plugin, report);
        return report;
    }

    @SuppressWarnings("PMD.AvoidAccessibilityAlteration") // points the module's config folder at a temp directory
    private static void setResourceFolderPath(UltiToolsPlugin plugin, String path) throws Exception {
        Field field = UltiToolsPlugin.class.getDeclaredField("resourceFolderPath");
        field.setAccessible(true);
        field.set(plugin, path);
    }

    /** The Chinese catalogue's console line for {@code key}, or a marker naming the missing key (UltiKits/UltiTrade#16). */
    private static String zhLine(String key) {
        return com.ultikits.plugins.trade.i18n.CatalogueText.entries("zh")
                .getOrDefault(key, "<lang/zh has no " + key + ">");
    }
}
