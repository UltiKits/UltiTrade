package com.ultikits.plugins.trade;

import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.scheduling.TaskContext;
import com.ultikits.ultitools.scheduling.TaskHandle;
import com.ultikits.ultitools.ui.ContainerSpec;
import com.ultikits.ultitools.ui.Delivery;
import com.ultikits.ultitools.ui.Grid;
import com.ultikits.ultitools.ui.GridSession;
import com.ultikits.ultitools.ui.SlotContainer;
import com.ultikits.ultitools.ui.UiService;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ItemFactory;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.ServicesManager;
import org.bukkit.scheduler.BukkitScheduler;

import org.bukkit.scheduler.BukkitTask;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.inventory.InventoryMock;
import org.mockbukkit.mockbukkit.plugin.PluginManagerMock;
import org.mockbukkit.mockbukkit.scheduler.BukkitSchedulerMock;
import org.mockbukkit.mockbukkit.services.ServicesManagerMock;

import java.lang.reflect.Field;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Test helper for mocking UltiTools framework dependencies.
 * <p>
 * UltiTools is a {@code final class extends JavaPlugin} — it cannot be mocked.
 * This helper mocks only UltiTrade (extends abstract UltiToolsPlugin) and
 * avoids any code paths that call {@code UltiTools.getInstance()}.
 * <p>
 * Call {@link #setUp()} in {@code @BeforeEach} and {@link #tearDown()} in {@code @AfterEach}.
 */
public final class UltiTradeTestHelper {

    private UltiTradeTestHelper() {}

    private static UltiTrade mockPlugin;
    private static PluginLogger mockLogger;

    public static Scheduler mockTaskScheduler() {
        var scheduler = mock(Scheduler.class);
        var global = mock(TaskContext.class);
        var async = mock(TaskContext.class);
        when(scheduler.global()).thenReturn(global);
        when(scheduler.async()).thenReturn(async);
        when(global.runRepeating(any(Duration.class), any(Duration.class), any())).thenAnswer(invocation -> mock(TaskHandle.class));
        when(async.run(any(Runnable.class))).thenAnswer(invocation -> {
            var task = mock(TaskHandle.class);
            when(task.completion()).thenReturn(new CompletableFuture<>());
            return task;
        });
        return scheduler;
    }

    public static UiService mockGridUi() {
        UiService ui = mock(UiService.class);
        when(ui.container(any(ContainerSpec.class))).thenAnswer(invocation -> {
            ContainerSpec spec = invocation.getArgument(0);
            SlotContainer container = mock(SlotContainer.class);
            when(container.size()).thenReturn(spec.size());
            when(container.contents()).thenReturn(spec.initial());
            return container;
        });
        when(ui.deliver(any(Player.class), anyList())).thenAnswer(invocation -> deliverAtTheFeet(
                invocation.getArgument(0), invocation.getArgument(1)));
        when(ui.show(any(Player.class), any(Grid.class))).thenAnswer(invocation -> {
            GridSession view = mock(GridSession.class);
            when(view.result()).thenReturn(new CompletableFuture<>());
            when(view.isOpen()).thenReturn(true);
            return view;
        });
        return ui;
    }

    /** What {@code UiService#deliver} does for a full inventory, without the tick it waits. */
    private static CompletableFuture<Delivery> deliverAtTheFeet(Player player, List<ItemStack> items) {
        items.forEach(item -> player.getWorld().dropItemNaturally(player.getLocation(), item));
        return CompletableFuture.completedFuture(new Delivery(List.of(), items, List.of()));
    }

    /**
     * Set up UltiTrade mock. Must be called before each test.
     */
    @SuppressWarnings("unchecked")
    public static void setUp() throws Exception {
        // Set up Bukkit server mock
        setupBukkitServer();

        // Mock UltiTrade (abstract UltiToolsPlugin — mockable)
        mockPlugin = mock(UltiTrade.class);

        // Mock logger
        mockLogger = mock(PluginLogger.class);
        lenient().when(mockPlugin.getLogger()).thenReturn(mockLogger);

        // i18n answers from the Chinese catalogue this module really ships, so a test sees the text an
        // operator on the default language sees
        com.ultikits.plugins.trade.i18n.CatalogueText.install(mockPlugin, "zh");

        // Mock getDataOperator
        lenient().when(mockPlugin.getDataOperator(any()))
                .thenReturn(mock(DataOperator.class));
    }

    /**
     * Set up a live test-time Bukkit server so that registry-backed production code (real
     * {@code ItemStack} construction, {@code Sound}, {@code Enchantment}, {@code Bukkit.getUnsafe()})
     * resolves, while every existing {@code when(server.getX())} call site in this module's test
     * suite keeps working exactly as before.
     * <p>
     * {@code MockBukkit.mock()} returns a real, functioning {@link ServerMock} — {@code Registry}/
     * {@code Material}/{@code Sound} resolution and real {@code ItemStack} construction both need
     * this live instance, not a bare Mockito mock (measured: a bare {@code mock(Server.class)}
     * cannot satisfy {@code Bukkit.getTag(...)}, which Paper 1.21's registry population calls
     * internally). Wrapping the live server in a Mockito {@code spy()} lets every method this test
     * suite already stubs (scheduler, item factory, boss bars, {@code getPlayer(uuid)}, ...)
     * continue to be stubbed with {@code when(...)}, while every other method — in particular the
     * registry/tag resolution production code needs — delegates to the real, working
     * implementation instead of a bare mock returning {@code null}.
     */
    private static void setupBukkitServer() throws Exception {
        MockBukkitSupport.ensureCleanState();
        ServerMock realServer = MockBukkit.mock();
        Server server = spy(realServer);
        // ServerMock.getScheduler() has a covariant return type (BukkitSchedulerMock, not the bare
        // BukkitScheduler interface) — Mockito's spy stubbing enforces the concrete method's actual
        // declared return type, so the stub value must itself be a BukkitSchedulerMock or the stub
        // is rejected with "WrongTypeOfReturnValue ... should return BukkitSchedulerMock" (measured).
        BukkitScheduler scheduler = mock(BukkitSchedulerMock.class);
        ItemFactory itemFactory = mock(ItemFactory.class);

        // getPluginManager()/getServicesManager()/createInventory(...) are likewise covariant on
        // ServerMock (PluginManagerMock/ServicesManagerMock/InventoryMock respectively) — same
        // reasoning as the scheduler above.
        PluginManager pluginManager = mock(PluginManagerMock.class);

        // On a live server Bukkit.getPluginManager().getPlugin("UltiTools") returns the enabled
        // framework plugin, and that is what every scheduler call in this module passes. Without this
        // stub it returns null, which production code now reads as "not enabled" and routes down its
        // shutdown path (UltiKits/UltiTrade#34) — so the default fixture must present the running-server
        // state, and a test that wants the disabled state injects its own plugin.
        Plugin ultiToolsPlugin = mock(Plugin.class);
        lenient().when(ultiToolsPlugin.getName()).thenReturn("UltiTools");
        lenient().when(ultiToolsPlugin.isEnabled()).thenReturn(true);
        lenient().when(pluginManager.getPlugin("UltiTools")).thenReturn(ultiToolsPlugin);

        ServicesManager servicesManager = mock(ServicesManagerMock.class);
        BossBar mockBossBar = mock(BossBar.class);

        BukkitTask mockBukkitTask = mock(BukkitTask.class);
        lenient().when(scheduler.runTaskTimer(any(), any(Runnable.class), anyLong(), anyLong()))
                .thenReturn(mockBukkitTask);
        lenient().when(scheduler.runTaskTimerAsynchronously(any(), any(Runnable.class), anyLong(), anyLong()))
                .thenReturn(mockBukkitTask);
        lenient().when(scheduler.runTaskLater(any(), any(Runnable.class), anyLong()))
                .thenReturn(mockBukkitTask);

        // NOTE: server is a spy() over a real, live MockBukkit ServerMock (not a bare mock()).
        // when(spy.method()) invokes the REAL method first, which corrupts Mockito's return-type
        // tracking once a later thenReturn(...) supplies a different concrete type (measured:
        // "WrongTypeOfReturnValue ... cannot be returned by getScheduler()"). doReturn(...).when(spy)
        // never invokes the real method, which is the documented-safe way to stub a spy.
        lenient().doReturn(scheduler).when(server).getScheduler();
        lenient().doReturn(itemFactory).when(server).getItemFactory();
        lenient().doReturn(pluginManager).when(server).getPluginManager();
        lenient().doReturn(servicesManager).when(server).getServicesManager();
        lenient().doReturn(Logger.getLogger("MockBukkit")).when(server).getLogger();
        lenient().doReturn(mockBossBar).when(server)
                .createBossBar(anyString(), any(BarColor.class), any(BarStyle.class));
        lenient().doReturn(mock(InventoryMock.class)).when(server)
                .createInventory(any(), anyInt(), anyString());
        lenient().when(itemFactory.isApplicable(any(), any(ItemStack.class))).thenReturn(true);

        // Return a mock ItemMeta so that ItemStack.getItemMeta() is non-null
        ItemMeta mockMeta = mock(ItemMeta.class);
        lenient().when(itemFactory.getItemMeta(any())).thenReturn(mockMeta);

        // Two contracts a real ItemMeta honours and an unstubbed mock does not, both of which
        // ItemStack#equals depends on once anything clones a stack (UltiKits/UltiTrade#37):
        //   - clone() returns an equal meta, where a mock returns null, which would leave the copy
        //     reporting hasItemMeta() == false and so unequal to its own original;
        //   - ItemFactory#equals decides meta equality, where a mock answers false for everything,
        //     which would make every stack unequal to its own copy.
        // Answering by identity-or-equality keeps two genuinely different metas unequal.
        lenient().when(mockMeta.clone()).thenReturn(mockMeta);
        lenient().when(itemFactory.equals(any(), any())).thenAnswer(invocation -> {
            Object left = invocation.getArgument(0);
            Object right = invocation.getArgument(1);
            return left == right || java.util.Objects.equals(left, right);
        });

        setStaticField(Bukkit.class, "server", server);
    }

    /**
     * Clean up state.
     */
    public static void tearDown() throws Exception {
        MockBukkitSupport.safeUnmock();
    }

    public static UltiTrade getMockPlugin() {
        return mockPlugin;
    }

    public static PluginLogger getMockLogger() {
        return mockLogger;
    }

    /**
     * Create a default TradeConfig mock with all features enabled.
     */
    public static TradeConfig createDefaultConfig() {
        TradeConfig config = mock(TradeConfig.class);
        lenient().when(config.getRequestTimeout()).thenReturn(30);
        lenient().when(config.getMaxDistance()).thenReturn(50);
        lenient().when(config.isAllowCrossWorld()).thenReturn(false);
        lenient().when(config.isEnableMoneyTrade()).thenReturn(true);
        lenient().when(config.isEnableExpTrade()).thenReturn(true);
        lenient().when(config.isEnableShiftClick()).thenReturn(true);
        lenient().when(config.getTradeTax()).thenReturn(0.0);
        lenient().when(config.getExpTaxRate()).thenReturn(0.0);
        lenient().when(config.getConfirmThreshold()).thenReturn(10000.0);
        lenient().when(config.isEnableTradeLog()).thenReturn(true);
        lenient().when(config.getLogRetentionDays()).thenReturn(30);
        lenient().when(config.getCleanupIntervalHours()).thenReturn(24);
        lenient().when(config.isEnableSounds()).thenReturn(true);
        lenient().when(config.isEnableParticles()).thenReturn(true);
        lenient().when(config.isEnableBossbar()).thenReturn(true);
        lenient().when(config.isEnableClickableButtons()).thenReturn(true);
        lenient().when(config.getGuiTitle()).thenReturn("&6与 {PLAYER} 交易");
        lenient().when(config.getRequestSentMessage()).thenReturn("&a已向 &f{PLAYER} &a发送交易请求！");
        lenient().when(config.getRequestReceivedMessage()).thenReturn("&e{PLAYER} &f请求与你交易！");
        lenient().when(config.getRequestTimeoutMessage()).thenReturn("&c交易请求已超时！");
        lenient().when(config.getTradeCompleteMessage()).thenReturn("&a交易完成！");
        lenient().when(config.getTradeCancelledMessage()).thenReturn("&c交易已取消！");
        lenient().when(config.getTradeDisabledMessage()).thenReturn("&c对方已关闭交易功能！");
        lenient().when(config.getPlayerBlockedMessage()).thenReturn("&c对方已将你加入黑名单！");
        return config;
    }

    /**
     * Create a mock Player with basic properties.
     */
    public static Player createMockPlayer(String name, UUID uuid) {
        Player player = mock(Player.class);
        lenient().when(player.getName()).thenReturn(name);
        lenient().when(player.getUniqueId()).thenReturn(uuid);
        lenient().when(player.getLevel()).thenReturn(30);
        lenient().when(player.getExp()).thenReturn(0.5f);
        lenient().when(player.hasPermission(anyString())).thenReturn(true);
        lenient().when(player.isOnline()).thenReturn(true);

        World world = mock(World.class);
        lenient().when(world.getName()).thenReturn("world");
        Location location = new Location(world, 100.5, 64.0, -200.5);
        lenient().when(player.getLocation()).thenReturn(location);
        lenient().when(player.getWorld()).thenReturn(world);

        PlayerInventory inventory = mock(PlayerInventory.class);
        lenient().when(player.getInventory()).thenReturn(inventory);

        // Mock Player.Spigot for sendMessage(TextComponent)
        Player.Spigot spigot = mock(Player.Spigot.class);
        lenient().when(player.spigot()).thenReturn(spigot);

        // The realistic default: an ordinary, unblocked openInventory() call succeeds.
        // HumanEntity#openInventory is @Nullable -- returning null (Mockito's own default for an
        // unstubbed non-primitive method) simulates another plugin refusing the InventoryOpenEvent,
        // which TradeService#openOrCancel (UltiKits/UltiTrade#47 review) now reacts to by cancelling
        // the trade. A test that specifically wants to exercise a refused open should override this
        // with a narrower stub, as LargeTradeConfirmationFlowTest#refusedConfirmPageOpenFallsBackToTheTradeWindow
        // does.
        lenient().when(player.openInventory(any(Inventory.class))).thenReturn(mock(InventoryView.class));

        return player;
    }

    /**
     * Create a mock Economy instance.
     */
    public static Economy createMockEconomy() {
        Economy economy = mock(Economy.class);
        EconomyResponse successResponse = new EconomyResponse(0, 0,
                EconomyResponse.ResponseType.SUCCESS, "");
        lenient().when(economy.getBalance(any(Player.class))).thenReturn(1000.0);
        lenient().when(economy.has(any(Player.class), anyDouble())).thenReturn(true);
        lenient().when(economy.withdrawPlayer(any(Player.class), anyDouble())).thenReturn(successResponse);
        lenient().when(economy.depositPlayer(any(Player.class), anyDouble())).thenReturn(successResponse);
        return economy;
    }

    /**
     * Matcher for a stack delivered by {@code TradeService}, which hands the inventory a
     * copy rather than the caller's own object (UltiKits/UltiTrade#37).
     * <p>
     * Identity matching cannot be used for a delivered stack under this fixture: measured, a real
     * {@code ItemStack} built here reports {@code hasItemMeta() == true} while {@code clone()} of it
     * reports {@code false}, because the meta the mocked {@code ItemFactory} supplies does not survive
     * Bukkit's clone — so an original and its copy are not {@code equals} here even though they are on a
     * server. Material and amount are what the assertions actually mean, and they stay just as
     * discriminating between two different stakes.
     *
     * @param expected the stack that should have been delivered
     * @return {@code null}, having registered the Mockito matcher
     */
    public static ItemStack deliveredCopyOf(ItemStack expected) {
        return argThat(actual -> actual != null
                && actual.getType() == expected.getType()
                && actual.getAmount() == expected.getAmount());
    }

    // --- Reflection ---

    public static void setStaticField(Class<?> clazz, String fieldName, Object value)
            throws Exception {
        Field field = clazz.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(null, value);
    }

    public static void setField(Object target, String fieldName, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(target, value);
    }

    @SuppressWarnings("unchecked")
    public static <T> T getField(Object target, String fieldName) throws Exception {
        Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        return (T) field.get(target);
    }
}
