package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.UltiTrade;
import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.trade.entity.TradeSession;
import com.ultikits.plugins.trade.entity.PendingStakeReturn;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.plugins.trade.gui.TradeConfirmPage;
import com.ultikits.plugins.trade.gui.TradeGUI;
import com.ultikits.plugins.trade.testsupport.SettingsOf;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import com.ultikits.ultitools.testkit.time.TestTime;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.damage.DamageSource;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@UltiToolsTest(value = UltiTrade.class, config = @ConfigOverride(module = UltiTrade.class,
        entity = TradeConfig.class, key = "confirm-threshold", value = "1"))
class TradeReviewWindowTest {
    private com.ultikits.ultitools.testkit.ui.TestDialogs dialogs;

    @org.junit.jupiter.api.BeforeEach
    void captureDialogs(com.ultikits.ultitools.testkit.ui.TestDialogs current) { dialogs = current; }

    @Test
    void reviewIsADialogAndSummaryIsInert(ServerMock server) throws Exception {
        var f = startTrade(server);
        var p = f.first();
        server.getPluginManager().callEvent(new InventoryClickEvent(p.getOpenInventory(), InventoryType.SlotType.CONTAINER,
                49, ClickType.LEFT, InventoryAction.PICKUP_ALL));
        f.time().advanceTicks(5);
        assertThat(dialogs.current(p)).isEmpty();
        assertThat(f.trade().isConfirmed(p.getUniqueId())).isFalse();
        clickMainConfirm(server, p);
        f.time().advanceTicks(5);
        assertThat(dialogs.current(p)).isPresent();
    }


    private static final ItemStack DIAMONDS = new ItemStack(Material.DIAMOND, 3);
    private static final ItemStack EMERALDS = new ItemStack(Material.EMERALD, 4);

    @ParameterizedTest
    @ValueSource(strings = {"DIAMOND", "OAK_SLAB"})
    void singleItemKeepsTranslatedTypeInHoverOnly(String type, ServerMock server) {
        var a = server.addPlayer();
        var b = server.addPlayer();
        var trade = new TradeSession(a, b);
        var item = new ItemStack(Material.valueOf(type));
        if (type.equals("OAK_SLAB")) {
            var meta = item.getItemMeta();
            meta.displayName(Component.text("Fake Diamond"));
            item.setItemMeta(meta);
        }
        trade.setItem(b.getUniqueId(), 0, item);
        var layout = new TradeConfirmPage(trades, trade, a).page();
        var scope = com.ultikits.ultitools.testkit.ui.TestLayout.scope(layout, Locale.US, t -> trades.getText().render(a, t));
        var drawing = com.ultikits.ultitools.ui.layout.Drawing.layout(layout, Locale.US, scope.measure(), scope.resolve());
        var hints = drawing.commands().stream().filter(com.ultikits.ultitools.ui.layout.DrawCommand.Hit.class::isInstance)
                .map(c -> ((com.ultikits.ultitools.ui.layout.DrawCommand.Hit) c).hint()).filter(Objects::nonNull)
                .map(t -> net.kyori.adventure.text.serializer.gson.GsonComponentSerializer.gson()
                        .serialize(trades.getText().render(a, t))).toList();
        assertThat(com.ultikits.ultitools.testkit.ui.TestLayout.record(layout, scope).lines().toString())
                .doesNotContain("item.minecraft.", "block.minecraft.", "Fake Diamond");
        assertThat(hints).anySatisfy(h -> assertThat(h).contains("\"translate\":\"" + item.getType().translationKey()));
        assertThat(hints).allSatisfy(h -> assertThat(h).doesNotContain("\"text\":\"item.minecraft.", "\"text\":\"block.minecraft."));
    }

    @Test
    void singleScreenReviewShowsBothFullOffers(ServerMock server) {
        var first = server.addPlayer();
        var second = server.addPlayer();
        var trade = new TradeSession(first, second);
        var book = new ItemStack(Material.ENCHANTED_BOOK);
        var stored = (org.bukkit.inventory.meta.EnchantmentStorageMeta) book.getItemMeta();
        stored.addStoredEnchant(org.bukkit.enchantments.Enchantment.MENDING, 1, true);
        stored.addStoredEnchant(org.bukkit.enchantments.Enchantment.SHARPNESS, 5, true);
        book.setItemMeta(stored);
        trade.setItem(first.getUniqueId(), 0, book);
        var sword = new ItemStack(Material.DIAMOND_SWORD);
        var damaged = (org.bukkit.inventory.meta.Damageable) sword.getItemMeta();
        damaged.setDamage(100);
        damaged.displayName(Component.text("W".repeat(80)));
        damaged.addEnchant(org.bukkit.enchantments.Enchantment.UNBREAKING, 3, true);
        damaged.addEnchant(org.bukkit.enchantments.Enchantment.MENDING, 1, true);
        damaged.addEnchant(org.bukkit.enchantments.Enchantment.SHARPNESS, 5, true);
        damaged.addEnchant(org.bukkit.enchantments.Enchantment.LOOTING, 3, true);
        damaged.addEnchant(org.bukkit.enchantments.Enchantment.FIRE_ASPECT, 2, true);
        damaged.setUnbreakable(true);
        sword.setItemMeta(damaged);
        trade.setItem(first.getUniqueId(), 1, sword);
        var review = new TradeConfirmPage(trades, trade, first);
        assertThat(review.hint(book).toString()).contains("mending", "sharpness");
        assertThat(review.hint(sword).toString()).contains("unbreaking", "1461/1561", "W".repeat(80));
        var box = new ItemStack(Material.SHULKER_BOX);
        var meta = (org.bukkit.inventory.meta.BlockStateMeta) box.getItemMeta();
        var state = (org.bukkit.block.ShulkerBox) meta.getBlockState();
        for (int i = 0; i < 27; i++) state.getInventory().setItem(i, book.clone());
        meta.setBlockState(state);
        meta.addEnchant(org.bukkit.enchantments.Enchantment.UNBREAKING, 3, true);
        box.setItemMeta(meta);
        assertThat(review.hint(box).toString()).contains("27 ×", "enchanted_book");
        var potion = new ItemStack(Material.POTION);
        var effects = (org.bukkit.inventory.meta.PotionMeta) potion.getItemMeta();
        effects.addCustomEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.SPEED, 2500, 1), true);
        potion.setItemMeta(effects);
        assertThat(review.hint(potion).toString()).contains("speed", "2:05");
        var bundle = new ItemStack(Material.BUNDLE);
        var contents = (org.bukkit.inventory.meta.BundleMeta) bundle.getItemMeta();
        contents.addItem(DIAMONDS.clone());
        bundle.setItemMeta(contents);
        assertThat(review.hint(bundle).toString()).contains("diamond", "×3");
        var gson = new com.google.gson.GsonBuilder().registerTypeAdapter(com.ultikits.ultitools.ui.layout.Node.class,
                (com.google.gson.JsonSerializer<com.ultikits.ultitools.ui.layout.Node<?>>)
                        (node, type, context) -> context.serialize(node, node.getClass()))
                .registerTypeHierarchyAdapter(Component.class, (com.google.gson.JsonSerializer<Component>)
                        (component, type, context) -> net.kyori.adventure.text.serializer.gson.GsonComponentSerializer.gson()
                                .serializeToTree(component)).create();
        int largest = 0;
        for (boolean mixed : List.of(false, true)) {
            for (int i = 0; i < 16; i++) {
                var stack = (mixed ? List.of(book, sword, potion, bundle, box).get(i % 5) : box).clone();
                var data = stack.getItemMeta();
                data.displayName(Component.text("Stack " + i));
                stack.setItemMeta(data);
                trade.setItem(first.getUniqueId(), i, stack);
                trade.setItem(second.getUniqueId(), i, stack.clone());
            }
            for (var locale : List.of(Locale.US, Locale.CHINA)) {
                var service = mock(TradeService.class);
                when(service.getConfig()).thenReturn(trades.getConfig());
                com.ultikits.plugins.trade.i18n.TradeSeams.speak(service, locale.getLanguage());
                var layout = new TradeConfirmPage(service, trade, first).page();
                var scope = com.ultikits.ultitools.testkit.ui.TestLayout.scope(layout, locale,
                        text -> service.getText().render(first, text));
                var drawing = com.ultikits.ultitools.testkit.ui.TestLayout.record(layout, scope);
                assertThat(com.ultikits.ultitools.ui.layout.Drawing.record(layout.root(), scope, 288).commands()
                        .stream().filter(com.ultikits.ultitools.ui.layout.DrawCommand.Icon.class::isInstance).count()).isEqualTo(32);
                assertThat(drawing.clickableActionIds()).hasSize(2);
                var hints = drawing.targets().stream().filter(t -> t.hint() != null && t.hint().contains("Stack ")).toList();
                assertThat(hints).hasSize(32);
                var fallback = (com.ultikits.ultitools.ui.Choice<?>) layout.fallback();
                var entries = fallback.body().stream().map(text -> service.getText().render(first, text))
                        .filter(line -> line.hoverEvent() != null).toList();
                assertThat(entries).hasSize(32);
                String tree = gson.toJson(layout.root());
                for (int i = 0; i < 32; i++) {
                    String name = "Stack " + i % 16;
                    assertThat(hints.get(i).hint()).contains(name);
                    var detail = gson.toJson(entries.get(i).hoverEvent().value());
                    assertThat(detail).contains(name).doesNotContain("minecraft:");
                    // Each side's panel hover retains the same rich component as the native entry.
                    assertThat(tree.indexOf(detail)).isGreaterThanOrEqualTo(0).isLessThan(tree.lastIndexOf(detail));
                    if (!mixed || i % 16 % 5 == 4) assertThat(detail).contains("unbreaking", "enchanted_book");
                    if (mixed && i % 16 % 5 == 1) assertThat(detail).contains("diamond_sword", "mending",
                            "sharpness", "looting", "unbreaking", "fire_aspect", "1461/1561");
                    if (mixed && i % 16 % 5 == 0) assertThat(detail).contains("mending", "sharpness");
                }
                assertThat(drawing.lines().toString()).doesNotContain("minecraft:").contains(locale == Locale.US ? "Tax" : "税");
                int length = tree.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
                System.out.println("Review layout tree JSON bytes " + locale + " mixed=" + mixed + " " + length);
                largest = Math.max(largest, length);
            }
        }
        assertThat(largest).isBetween(2000, 120 * 1024 - 1);
    }

    @Test
    void longCustomReviewCopyKeepsBothPanelActions(ServerMock server) throws Exception {
        var fixture = startTrade(server);
        var viewer = fixture.first();
        var original = trades.getText();
        var messages = org.mockito.Mockito.spy(original);
        var custom = Component.text("Long translation ".repeat(32));
        org.mockito.Mockito.doAnswer(call -> call.getArgument(1) instanceof com.ultikits.ultitools.text.Text.Literal literal
                ? literal.component() : custom).when(messages).render(any(), any(com.ultikits.ultitools.text.Text.class));
        UltiTradeTestHelper.setField(trades, "tradeText", messages);
        try {
            trades.confirmTrade(viewer);
            fixture.time().advanceTicks(5);
            var panel = dialogs.layout(viewer).orElseThrow();
            assertThat(panel.clickableActionIds()).hasSize(2);
            assertThat(panel.targets()).anyMatch(t -> "CONFIRM".equals(t.key()) && t.clickable())
                    .anyMatch(t -> "BACK".equals(t.key()) && t.clickable());
            assertThat(panel.targets()).anyMatch(t -> t.hint() != null && t.hint().contains("Long translation ".repeat(30)));
        } finally {
            UltiTradeTestHelper.setField(trades, "tradeText", original);
        }
    }

    @Test
    void nativeReviewAlsoOffersBackBeforeConfirmation(ServerMock server) throws Exception {
        var f = startTrade(server);
        var player = f.first();
        player.setLocale(Locale.US);
        UltiTradeTestHelper.setField(f.trade(), "player2Name", "علي");
        trades.confirmTrade(player);
        f.time().advanceTicks(5);
        assertThat(dialogs.layout(player)).isEmpty();
        var plain = dialogs.current(player).orElseThrow();
        assertThat(plain.buttons()).containsSubsequence("Back to trade", "✔ Confirm trade");
        assertThat(plain.body()).anyMatch(line -> line.contains("×3")).anyMatch(line -> line.contains("×4"));
        dialogs.close(player);
        f.time().advanceTicks(5);
        assertThat(f.trade().isConfirmed(player.getUniqueId())).isFalse();
        assertThat(player.getOpenInventory().getItem(TradeGUI.YOUR_SLOTS[0])).isEqualTo(DIAMONDS);
    }

    @Test
    void anEditInvalidatesBothOpenReviews(ServerMock server) throws Exception {
        var f = startTrade(server);
        var p = f.first();
        var view = p.getOpenInventory();
        var named = new ItemStack(Material.IRON_INGOT);
        named.lore(List.of(Component.text("Item description")));
        view.setCursor(named);
        server.getPluginManager().callEvent(new InventoryClickEvent(view, InventoryType.SlotType.CONTAINER,
                TradeGUI.YOUR_SLOTS[15], ClickType.LEFT, InventoryAction.PLACE_ALL));
        f.time().advanceTicks(4);
        PendingReturnJoins.awaitStakes(f.trade());
        f.clock().addAndGet(Duration.ofSeconds(4).toNanos());
        trades.confirmTrade(p);
        trades.confirmTrade(f.second());
        f.time().advanceTicks(5);
        assertThat(dialogs.layout(p).orElseThrow().targets()).anyMatch(t -> t.hint() != null && t.hint().contains("Item description"));
        assertThat(f.trade().isConfirmed(p.getUniqueId())).isFalse();
        f.trade().setMoney(p.getUniqueId(), 4);
        dialogs.clickKey(p, "CONFIRM");
        dialogs.clickKey(f.second(), "CONFIRM");
        f.time().advanceTicks(6);
        for (var player : List.of(p, f.second())) {
            assertThat(f.trade().isConfirmed(player.getUniqueId())).isFalse();
            assertThat(player.getOpenInventory().getTopInventory().getSize()).isEqualTo(54);
        }
    }

    @Test
    void deathAfterSelectionCannotConfirm(ServerMock server) throws Exception {
        var f = startTrade(server);
        trades.confirmTrade(f.first());
        f.time().advanceTicks(5);
        dialogs.clickKey(f.first(), "CONFIRM");
        f.first().setHealth(0);
        f.time().advanceTicks(6);
        assertThat(f.trade().getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        assertThat(f.trade().isConfirmed(f.first().getUniqueId())).isFalse();
    }

    @Autowired
    private TradeService trades;

    @Autowired
    private TradeConfig config;

    @Test
    @SuppressWarnings("unchecked")
    void paidOfferCannotReturnToSellerAfterBuyerDisconnects(ServerMock server,
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        DataOperator<PendingStakeReturn> store = UltiTradeTestHelper.getField(trades, "pendingReturns");
        var originalJournal = UltiTradeTestHelper.<StakeJournal>getField(trades, "journal");
        var local = UltiTradeTestHelper.<Boolean>getField(trades, "localPendingStore");
        try {
            var identity = dir.resolve("server");
            var journal = new StakeJournal(store, identity, java.util.Set.of());
            UltiTradeTestHelper.setField(trades, "journal", journal);
            var fixture = startTrade(server, 0);
            var buyer = fixture.second();
            var trade = fixture.trade();
            trade.setMoney(buyer.getUniqueId(), 10);
            var economy = mock(Economy.class);
            var success = new EconomyResponse(10, 100, EconomyResponse.ResponseType.SUCCESS, "");
            when(economy.getBalance(any(OfflinePlayer.class))).thenReturn(100.0);
            when(economy.withdrawPlayer(any(OfflinePlayer.class), anyDouble())).thenReturn(success);
            when(economy.depositPlayer(any(OfflinePlayer.class), anyDouble())).thenAnswer(invocation -> {
                server.getPlayerList().disconnectPlayer(buyer);
                return success;
            });
            DataOperator<PendingStakeReturn> failing = mock(DataOperator.class, org.mockito.AdditionalAnswers.delegatesTo(store));
            org.mockito.Mockito.doThrow(new IllegalStateException("insert failed")).when(failing).insert(any(PendingStakeReturn.class));
            UltiTradeTestHelper.setField(trades, "pendingReturns", failing);
            UltiTradeTestHelper.setField(trades, "localPendingStore", true);
            UltiTradeTestHelper.setField(trades, "economy", economy);
            trades.completeTrade(trade);
            journal.pending().join();
            trades.refreshConfirmationCountdowns();
            assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
            trades.shutdown();
            new StakeJournal(store, identity, java.util.Set.of()).pending().join();
            var row = store.getById(StakeJournal.stakeId(trade.getSessionId() + "_" + fixture.first().getUniqueId()));
            assertThat(row.getOwnerUuid()).isEqualTo(buyer.getUniqueId().toString());
            assertThat(TradeService.isClaimMarker(row.getDeliveryToken())).isTrue();
            assertThat(TradeService.deserializeStacks(row.getAfterDelivery())).containsExactly(DIAMONDS);
        } finally {
            UltiTradeTestHelper.setField(trades, "shuttingDown", false);
            UltiTradeTestHelper.setField(trades, "journal", originalJournal);
            UltiTradeTestHelper.setField(trades, "localPendingStore", local);
            UltiTradeTestHelper.setField(trades, "pendingReturns", store);
            UltiTradeTestHelper.setField(trades, "economy", null);
        }
    }

    @Test
    void requestBossBarCountsDownOnTheTwentiethTick(ServerMock server) throws Exception {
        var sender = server.addPlayer();
        var target = server.addPlayer();
        SettingsOf.awaitRead(server, trades.getLogService(), sender, target);
        var time = new TestTime(server);
        assertThat(trades.sendRequest(sender, target)).isTrue();
        Map<UUID, org.bukkit.boss.BossBar> bars = UltiTradeTestHelper.getField(trades, "requestBossBars");
        var bar = bars.get(target.getUniqueId());
        assertThat(bar).isNotNull();
        assertThat(bar.getProgress()).isEqualTo(1.0);
        time.advanceTicks(19);
        assertThat(bar.getProgress()).isEqualTo(1.0);
        time.advanceTicks(1);
        assertThat(bar.getProgress()).isEqualTo((config.getRequestTimeout() - 1.0) / config.getRequestTimeout());
    }

    @Test
    void deathCancelledLaterReturnsBothStakesOnce(ServerMock server) throws Exception {
        Fixture fixture = startTrade(server);
        var owner = fixture.first();
        var partner = fixture.second();
        var death = new PlayerDeathEvent(owner, mock(DamageSource.class), new ArrayList<>(), 0, Component.empty(), false);
        death.setKeepInventory(false);
        Listener guard = new Listener() {
            @EventHandler(priority = EventPriority.HIGHEST)
            public void preventDeath(PlayerDeathEvent event) {
                if (event == death) {
                    assertThat(event.getDrops()).containsExactly(DIAMONDS);
                    event.getDrops().getFirst().setAmount(1);
                    event.setCancelled(true);
                }
            }
        };
        server.getPluginManager().registerEvents(guard, server.getPluginManager().getPlugin("UltiTools"));
        try {
            server.getPluginManager().callEvent(death);
            assertThat(death.isCancelled()).isTrue();
            assertThat(fixture.trade().getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
            fixture.time().advanceTicks(10);
            assertThat(Arrays.stream(owner.getInventory().getContents()).filter(Objects::nonNull))
                    .containsExactly(DIAMONDS);
            assertThat(Arrays.stream(partner.getInventory().getContents()).filter(Objects::nonNull))
                    .containsExactly(EMERALDS);
        } finally {
            HandlerList.unregisterAll(guard);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void deathRespectsInventoryPolicyAfterDeferredCloseAndRespawn(boolean keepInventory, ServerMock server)
            throws Exception {
        Fixture fixture = startTrade(server);
        var owner = fixture.first();
        var partner = fixture.second();
        var ordinary = new ItemStack(Material.GOLD_INGOT);
        var drops = new ArrayList<ItemStack>();
        if (!keepInventory) {
            drops.add(ordinary);
        }
        var death = new PlayerDeathEvent(owner, mock(DamageSource.class), drops, 0, Component.empty(), false);
        death.setKeepInventory(keepInventory);

        server.getPluginManager().callEvent(death);
        assertThat(fixture.trade().getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        assertThat(trades.isTrading(owner.getUniqueId())).isFalse();
        assertThat(trades.isTrading(partner.getUniqueId())).isFalse();
        assertDeathStakes(fixture, drops, ordinary, keepInventory);

        owner.closeInventory(InventoryCloseEvent.Reason.DEATH);
        if (!keepInventory) {
            owner.getInventory().clear();
        }
        fixture.time().advanceTicks(5);
        owner.respawn();
        fixture.time().advanceTicks(5);

        assertDeathStakes(fixture, drops, ordinary, keepInventory);
        assertThat(fixture.trade().getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
    }

    private static void assertDeathStakes(Fixture fixture, List<ItemStack> drops, ItemStack ordinary,
                                          boolean keepInventory) {
        var owner = fixture.first();
        var partner = fixture.second();
        assertThat(drops).containsExactlyElementsOf(keepInventory ? List.of() : List.of(ordinary, DIAMONDS));
        assertThat(Arrays.stream(owner.getInventory().getContents()).filter(Objects::nonNull))
                .containsExactlyElementsOf(keepInventory ? List.of(DIAMONDS) : List.of());
        assertThat(Arrays.stream(partner.getInventory().getContents()).filter(Objects::nonNull))
                .containsExactly(EMERALDS);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void quitReturnsBothStakesBeforePaperCanSaveThePlayer(boolean reviewing, ServerMock server) throws Exception {
        Fixture fixture = startTrade(server);
        var owner = fixture.first();
        var partner = fixture.second();
        if (reviewing) {
            trades.confirmTrade(owner);
            fixture.time().advanceTicks(5);
            assertThat(dialogs.current(owner)).isPresent();
        } else {
            assertThat(owner.getOpenInventory().getTopInventory().getSize()).isEqualTo(TradeGUI.SIZE);
        }
        assertThat(owner.getInventory().contains(Material.DIAMOND)).isFalse();
        assertThat(partner.getInventory().contains(Material.EMERALD)).isFalse();

        server.getPluginManager().callEvent(new PlayerQuitEvent(owner, Component.empty(),
                PlayerQuitEvent.QuitReason.DISCONNECTED));

        assertThat(fixture.trade().getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        assertThat(Arrays.stream(owner.getInventory().getContents()).filter(Objects::nonNull))
                .containsExactly(DIAMONDS);
        assertThat(Arrays.stream(partner.getInventory().getContents()).filter(Objects::nonNull))
                .containsExactly(EMERALDS);
        assertThat(owner.getInventory().contains(Material.EMERALD)).isFalse();
        assertThat(partner.getInventory().contains(Material.DIAMOND)).isFalse();
        fixture.time().advanceTicks(10);
        assertThat(Arrays.stream(owner.getInventory().getContents()).filter(Objects::nonNull))
                .containsExactly(DIAMONDS);
        assertThat(Arrays.stream(partner.getInventory().getContents()).filter(Objects::nonNull))
                .containsExactly(EMERALDS);
    }

    @Test
    void refusingTheSecondMainWindowCancelsWithItsActualReasonAndReturnsAnyStake(ServerMock server) {
        var first = server.addPlayer();
        var second = server.addPlayer();
        var refused = new AtomicInteger();
        var time = new TestTime(server);
        Listener guard = new Listener() {
            @EventHandler(priority = EventPriority.HIGHEST)
            public void refuseSecondMain(InventoryOpenEvent event) {
                if (event.getPlayer() == second && event.getInventory().getSize() == TradeGUI.SIZE) {
                    var trade = trades.getSession(first.getUniqueId());
                    offer(server, first, DIAMONDS);
                    assertThat(trade.snapshotStake(first.getUniqueId())).containsExactly(DIAMONDS);
                    refused.incrementAndGet();
                    event.setCancelled(true);
                }
            }
        };
        server.getPluginManager().registerEvents(guard, server.getPluginManager().getPlugin("UltiTools"));
        try {
            trades.startTrade(first, second);
            time.advanceTicks(10);
            assertThat(refused.get()).isOne();
            assertThat(trades.getSession(first.getUniqueId())).isNull();
            assertThat(trades.getSession(second.getUniqueId())).isNull();
            assertThat(Arrays.stream(first.getInventory().getContents()).filter(Objects::nonNull)
                    .filter(item -> !item.getType().isAir())).containsExactly(DIAMONDS);
            assertThat(second.getInventory().contains(Material.DIAMOND)).isFalse();
            String reason = trades.getText().log(trades.getText().text("cancel_reason_window_refused"));
            var replies = new ArrayList<String>();
            for (String message; (message = first.nextMessage()) != null;) {
                replies.add(message);
            }
            assertThat(replies).anySatisfy(reply -> assertThat(reply).contains(reason));
        } finally {
            HandlerList.unregisterAll(guard);
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    static void unsupportedDialogs(TradeService trades) throws Exception {
        var original = UltiTradeTestHelper.<com.ultikits.ultitools.ui.UiService>getField(trades, "ui");
        var frontend = mock(com.ultikits.ultitools.ui.UiService.class, org.mockito.AdditionalAnswers.delegatesTo(original));
        var rejected = mock(com.ultikits.ultitools.ui.UiSession.class);
        when(rejected.result()).thenReturn(java.util.concurrent.CompletableFuture.completedFuture(
                new com.ultikits.ultitools.ui.UiResult.Closed<>(com.ultikits.ultitools.ui.CloseReason.UNSUPPORTED)));
        org.mockito.Mockito.doReturn(rejected).when(frontend).show(any(org.bukkit.entity.Player.class),
                any(com.ultikits.ultitools.ui.Layout.class), any(com.ultikits.ultitools.ui.ShowOptions.class));
        UltiTradeTestHelper.setField(trades, "ui", frontend);
    }

    private void openReview(Fixture f, boolean legacy, PlayerMock... players) throws Exception {
        var original = UltiTradeTestHelper.getField(trades, "ui");
        try {
            if (legacy) unsupportedDialogs(trades);
            for (var player : players) trades.confirmTrade(player);
            f.time().advanceTicks(6);
            for (var player : players) {
                if (legacy) {
                    assertThat(review(player)).isInstanceOf(com.ultikits.ultitools.ui.GridSession.class);
                    assertThat(trades.isManagedTradeWindow(player, player.getOpenInventory().getTopInventory())).isTrue();
                } else assertThat(dialogs.current(player)).isPresent();
            }
        } finally {
            UltiTradeTestHelper.setField(trades, "ui", original);
        }
    }

    private static void gridClick(ServerMock server, PlayerMock player, int slot, InventoryAction action) {
        var event = new InventoryClickEvent(player.getOpenInventory(),
                slot < 0 ? InventoryType.SlotType.OUTSIDE : InventoryType.SlotType.CONTAINER, slot, ClickType.LEFT, action);
        server.getPluginManager().callEvent(event);
        assertThat(event.isCancelled()).as("slot %s", slot).isTrue();
    }

    private static List<ItemStack> inventory(PlayerMock player) {
        return Arrays.stream(player.getInventory().getContents()).filter(Objects::nonNull)
                .filter(item -> !item.getType().isAir()).toList();
    }

    @ParameterizedTest
    @ValueSource(strings = {"back", "escape", "offer", "terms", "revert"})
    void gridReadOnlyAndStaleAnswersReturnToTrade(String exit, ServerMock server) throws Exception {
        var f = startTrade(server);
        var p = f.first();
        openReview(f, true, p);
        var view = p.getOpenInventory();
        assertThat(view.getItem(49).getType()).isEqualTo(Material.PAPER);
        var grid = ((com.ultikits.ultitools.ui.GridSession) review(p)).current();
        var info = grid.item(com.ultikits.ultitools.ui.GridSlot.ofIndex(49)).orElseThrow().icon();
        assertThat(info.lore()).hasSize(6);
        assertThat(trades.getText().plain(p, info.lore().getFirst())).contains("net to partner");
        for (var slots : List.of(TradeGUI.YOUR_SLOTS, TradeGUI.THEIR_SLOTS)) {
            gridClick(server, p, slots[0], InventoryAction.PICKUP_ALL);
            var cursor = new ItemStack(Material.IRON_INGOT, 2);
            view.setCursor(cursor);
            gridClick(server, p, slots[1], InventoryAction.PLACE_ALL);
            gridClick(server, p, -999, InventoryAction.DROP_ALL_CURSOR);
            var drag = new InventoryDragEvent(view, null, cursor, false, Map.of(slots[1], cursor));
            server.getPluginManager().callEvent(drag);
            assertThat(drag.isCancelled()).isTrue();
            assertThat(view.getCursor()).isEqualTo(cursor);
            view.setCursor(null);
        }
        assertThat(view.getItem(TradeGUI.YOUR_SLOTS[0])).isEqualTo(DIAMONDS);
        assertThat(view.getItem(TradeGUI.THEIR_SLOTS[0])).isEqualTo(EMERALDS);
        switch (exit) {
            case "back" -> gridClick(server, p, 45, InventoryAction.PICKUP_ALL);
            case "escape" -> p.closeInventory(InventoryCloseEvent.Reason.PLAYER);
            default -> {
                if (exit.equals("terms")) f.trade().termsChanged();
                else {
                    f.trade().setMoney(f.second().getUniqueId(), 5);
                    if (exit.equals("revert")) f.trade().setMoney(f.second().getUniqueId(), 0);
                }
                f.clock().addAndGet(Duration.ofSeconds(5).toNanos());
                gridClick(server, p, 53, InventoryAction.PICKUP_ALL);
            }
        }
        f.time().advanceTicks(10);
        assertThat(f.trade().isConfirmed(p.getUniqueId())).isFalse();
        assertThat(f.trade().getState()).isEqualTo(TradeSession.TradeState.TRADING);
        assertThat(p.getOpenInventory().getTopInventory()).isNotSameAs(view.getTopInventory());
        assertThat(p.getOpenInventory().getItem(TradeGUI.YOUR_SLOTS[0])).isEqualTo(DIAMONDS);
        assertThat(p.getOpenInventory().getItem(TradeGUI.THEIR_SLOTS[0])).isEqualTo(EMERALDS);
        assertThat(inventory(p)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void reloadWhileAnswerIsPendingInvalidatesBothReviews(boolean legacy, ServerMock server) throws Exception {
        var f = startTrade(server);
        openReview(f, legacy, f.first(), f.second());
        for (var player : List.of(f.first(), f.second())) {
            if (legacy) gridClick(server, player, 53, InventoryAction.PICKUP_ALL);
            else acceptReview(player);
        }
        trades.resetConfirmationsAfterReload();
        trades.refreshOpenTradeWindowsAfterReload();
        f.time().advanceTicks(10);
        assertThat(f.trade().getState()).isEqualTo(TradeSession.TradeState.TRADING);
        for (var player : List.of(f.first(), f.second())) {
            assertThat(f.trade().isConfirmed(player.getUniqueId())).isFalse();
            assertThat(player.getOpenInventory().getTopInventory().getSize()).isEqualTo(54);
            assertThat(inventory(player)).isEmpty();
        }
        assertThat(f.trade().snapshotStake(f.first().getUniqueId())).containsExactly(DIAMONDS);
        assertThat(f.trade().snapshotStake(f.second().getUniqueId())).containsExactly(EMERALDS);
    }

    @Test
    void gridLeavesCursorIntactForServerCloseHandling(ServerMock server) throws Exception {
        var f = startTrade(server);
        var p = f.first();
        openReview(f, true, p);
        var view = p.getOpenInventory();
        var cursor = new ItemStack(Material.IRON_INGOT, 2);
        view.setCursor(cursor.clone());
        var atClose = new ArrayList<ItemStack>();
        var listener = new Listener() {
            @EventHandler(priority = EventPriority.MONITOR)
            public void closing(InventoryCloseEvent event) {
                if (event.getView() == view) atClose.add(event.getView().getCursor().clone());
            }
        };
        server.getPluginManager().registerEvents(listener, server.getPluginManager().getPlugin("UltiTools"));
        try {
            gridClick(server, p, 53, InventoryAction.SWAP_WITH_CURSOR);
            p.closeInventory(InventoryCloseEvent.Reason.PLAYER);
            f.time().advanceTicks(10);
            assertThat(atClose).containsExactly(cursor);
            assertThat(f.trade().isConfirmed(p.getUniqueId())).isFalse();
            assertThat(f.trade().snapshotStake(p.getUniqueId())).containsExactly(DIAMONDS);
        } finally {
            HandlerList.unregisterAll(listener);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"grid-world", "grid-replace", "grid-cancel", "grid-death", "grid-quit",
            "dialog-world", "dialog-replace", "dialog-cancel", "dialog-idle"})
    void interruptedReviewReturnsEachStakeOnce(String scenario, ServerMock server) throws Exception {
        var f = startTrade(server);
        var p = f.first();
        boolean legacy = scenario.startsWith("grid");
        openReview(f, legacy, p);
        switch (scenario.split("-")[1]) {
            case "world" -> {
                var old = p.getWorld();
                p.teleport(server.addSimpleWorld("other").getSpawnLocation());
                server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerChangedWorldEvent(p, old));
            }
            case "replace" -> p.openInventory(server.createInventory(null, 27));
            case "death" -> {
                var death = new PlayerDeathEvent(p, mock(DamageSource.class), new ArrayList<>(), 0, Component.empty(), false);
                death.setKeepInventory(true);
                server.getPluginManager().callEvent(death);
            }
            case "quit" -> server.getPluginManager().callEvent(new PlayerQuitEvent(p, Component.empty(),
                    PlayerQuitEvent.QuitReason.DISCONNECTED));
            case "idle" -> f.time().advanceTicks(20 * 601);
            case "cancel" -> {
                if (legacy) gridClick(server, p, 53, InventoryAction.PICKUP_ALL);
                else acceptReview(p);
                trades.cancelTrade(f.second());
            }
        }
        f.time().advanceTicks(10);
        assertThat(f.trade().getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        assertThat(f.trade().isConfirmed(p.getUniqueId())).isFalse();
        assertThat(inventory(p)).containsExactly(DIAMONDS);
        assertThat(inventory(f.second())).containsExactly(EMERALDS);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void repeatedConfirmationChargesOnlyOnce(boolean legacy, ServerMock server) throws Exception {
        var f = startTrade(server, 0);
        var eco = mock(Economy.class);
        when(eco.getBalance(any(OfflinePlayer.class))).thenReturn(100.0);
        var ok = new EconomyResponse(12, 100, EconomyResponse.ResponseType.SUCCESS, "");
        when(eco.withdrawPlayer(any(OfflinePlayer.class), anyDouble())).thenReturn(ok);
        when(eco.depositPlayer(any(OfflinePlayer.class), anyDouble())).thenReturn(ok);
        var original = UltiTradeTestHelper.getField(trades, "economy");
        UltiTradeTestHelper.setField(trades, "economy", eco);
        try {
            f.trade().setMoney(f.first().getUniqueId(), 12);
            f.clock().addAndGet(Duration.ofSeconds(4).toNanos());
            openReview(f, legacy, f.first(), f.second());
            for (var player : List.of(f.first(), f.second())) {
                if (legacy) {
                    gridClick(server, player, 53, InventoryAction.PICKUP_ALL);
                    gridClick(server, player, 53, InventoryAction.PICKUP_ALL);
                } else {
                    acceptReview(player);
                    acceptReview(player);
                }
            }
            for (int i = 0; i < 4; i++) {
                f.time().advanceTicks(5);
                UltiTradeTestHelper.<StakeJournal>getField(trades, "journal").pending().join();
                trades.refreshConfirmationCountdowns();
            }
            assertThat(f.trade().getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
            verify(eco).withdrawPlayer(any(OfflinePlayer.class), anyDouble());
            verify(eco).depositPlayer(any(OfflinePlayer.class), anyDouble());
            assertThat(inventory(f.first())).containsExactly(EMERALDS);
            assertThat(inventory(f.second())).containsExactly(DIAMONDS);
        } finally {
            UltiTradeTestHelper.setField(trades, "economy", original);
        }
    }

    @Test
    void refusedDialogReopensTradeWithBothOffers(ServerMock server) throws Exception {
        Fixture fixture = startTrade(server);
        var original = UltiTradeTestHelper.<com.ultikits.ultitools.ui.UiService>getField(trades, "ui");
        var frontend = mock(com.ultikits.ultitools.ui.UiService.class, org.mockito.AdditionalAnswers.delegatesTo(original));
        org.mockito.Mockito.doThrow(new IllegalStateException("refused")).when(frontend).show(
                org.mockito.ArgumentMatchers.eq(fixture.first()), any(com.ultikits.ultitools.ui.Layout.class),
                any(com.ultikits.ultitools.ui.ShowOptions.class));
        UltiTradeTestHelper.setField(trades, "ui", frontend);
        try {
            trades.confirmTrade(fixture.first());
            fixture.time().advanceTicks(10);
            assertThat(dialogs.current(fixture.first())).isEmpty();
            assertThat(trades.getSession(fixture.first().getUniqueId())).isSameAs(fixture.trade());
            assertThat(trades.getSession(fixture.second().getUniqueId())).isSameAs(fixture.trade());
            var view = fixture.first().getOpenInventory();
            assertThat(view.getItem(TradeGUI.YOUR_SLOTS[0])).isEqualTo(DIAMONDS);
            assertThat(view.getItem(TradeGUI.THEIR_SLOTS[0])).isEqualTo(EMERALDS);
            assertThat(fixture.first().getInventory().contains(Material.DIAMOND)).isFalse();
            assertThat(fixture.second().getInventory().contains(Material.EMERALD)).isFalse();
        } finally {
            UltiTradeTestHelper.setField(trades, "ui", original);
        }
    }

    @Test
    void externallyClosingOpenedDialogCancelsAndReturnsBothOffers(ServerMock server) throws Exception {
        Fixture fixture = startTrade(server);
        trades.confirmTrade(fixture.first());
        fixture.time().advanceTicks(5);
        assertThat(dialogs.current(fixture.first())).isPresent();
        assertThat(fixture.trade().snapshotStake(fixture.first().getUniqueId())).containsExactly(DIAMONDS);
        assertThat(fixture.trade().snapshotStake(fixture.second().getUniqueId())).containsExactly(EMERALDS);

        review(fixture.first()).close();
        fixture.time().advanceTicks(10);

        assertThat(fixture.trade().getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
        assertThat(trades.getSession(fixture.first().getUniqueId())).isNull();
        assertThat(trades.getSession(fixture.second().getUniqueId())).isNull();
        assertThat(Arrays.stream(fixture.first().getInventory().getContents()).filter(Objects::nonNull)
                .filter(item -> !item.getType().isAir())).containsExactly(DIAMONDS);
        assertThat(Arrays.stream(fixture.second().getInventory().getContents()).filter(Objects::nonNull)
                .filter(item -> !item.getType().isAir())).containsExactly(EMERALDS);
        assertThat(fixture.first().getInventory().contains(Material.EMERALD)).isFalse();
        assertThat(fixture.second().getInventory().contains(Material.DIAMOND)).isFalse();
    }

    @Test
    void escapingOpenedDialogReopensTradeWithBothOffers(ServerMock server) throws Exception {
        Fixture fixture = startTrade(server);
        trades.confirmTrade(fixture.first());
        fixture.time().advanceTicks(5);
        assertThat(dialogs.current(fixture.first())).isPresent();

        dialogs.close(fixture.first());
        fixture.time().advanceTicks(10);

        assertThat(trades.getSession(fixture.first().getUniqueId())).isSameAs(fixture.trade());
        var view = fixture.first().getOpenInventory();
        assertThat(view.getItem(TradeGUI.YOUR_SLOTS[0])).isEqualTo(DIAMONDS);
        assertThat(view.getItem(TradeGUI.THEIR_SLOTS[0])).isEqualTo(EMERALDS);
    }

    @Test
    void oldReviewCloseDoesNotAffectTheNextDialog(ServerMock server) throws Exception {
        Fixture fixture = startTrade(server);
        trades.confirmTrade(fixture.first());
        fixture.time().advanceTicks(5);
        var old = review(fixture.first());
        dialogs.close(fixture.first());
        fixture.time().advanceTicks(10);
        trades.confirmTrade(fixture.first());
        fixture.time().advanceTicks(5);
        var next = review(fixture.first());
        assertThat(next).isNotSameAs(old);
        old.close();
        fixture.time().advanceTicks(5);
        assertThat(review(fixture.first())).isSameAs(next);
        dialogs.close(fixture.first());
        fixture.time().advanceTicks(10);
        assertThat(trades.getSession(fixture.first().getUniqueId())).isSameAs(fixture.trade());
        assertThat(fixture.first().getOpenInventory().getItem(TradeGUI.YOUR_SLOTS[0])).isEqualTo(DIAMONDS);
    }

    @Test
    void aClickOnTheLockedButtonCannotConfirmAfterTheDeadline(ServerMock server) throws Exception {
        Fixture fixture = startTrade(server);
        fixture.trade().setExp(fixture.first().getUniqueId(), 2);
        fixture.time().advanceTicks(2);
        var firstView = fixture.first().getOpenInventory();
        assertThat(firstView.getItem(TradeGUI.CONFIRM_SLOT).getType()).isEqualTo(Material.GRAY_CONCRETE);
        assertThat(fixture.second().getOpenInventory().getItem(TradeGUI.CONFIRM_SLOT).getType())
                .isEqualTo(Material.GRAY_CONCRETE);
        server.getPluginManager().callEvent(new InventoryClickEvent(firstView, InventoryType.SlotType.CONTAINER,
                TradeGUI.CONFIRM_SLOT, ClickType.LEFT, InventoryAction.PICKUP_ALL));

        fixture.clock().addAndGet(Duration.ofSeconds(3).toNanos());
        fixture.time().advanceTicks(3);
        assertThat(fixture.first().getOpenInventory()).isSameAs(firstView);
        assertThat(fixture.trade().isConfirmed(fixture.first().getUniqueId())).isFalse();
        assertThat(firstView.getItem(TradeGUI.CONFIRM_SLOT).getType()).isNotEqualTo(Material.GRAY_CONCRETE);
        server.getPluginManager().callEvent(new InventoryClickEvent(firstView, InventoryType.SlotType.CONTAINER,
                TradeGUI.CONFIRM_SLOT, ClickType.RIGHT, InventoryAction.PICKUP_HALF));
        fixture.time().advanceTicks(5);
        assertThat(dialogs.current(fixture.first())).isPresent();
    }

    @Test
    void editingAnItemClearsTheOtherConfirmationAndLocksBothButtons(ServerMock server) throws Exception {
        Fixture fixture = startTrade(server, 0);
        var first = fixture.first();
        var second = fixture.second();
        var trade = fixture.trade();
        var originalOffer = trade.offerConfirmation();
        assertThat(trade.acceptsConfirmation(originalOffer)).isTrue();
        clickMainConfirm(server, second);
        fixture.time().advanceTicks(3);
        assertThat(trade.isConfirmed(second.getUniqueId())).isTrue();

        var view = first.getOpenInventory();
        var ingot = new ItemStack(Material.GOLD_INGOT);
        view.setCursor(ingot.clone());
        server.getPluginManager().callEvent(new InventoryClickEvent(view, InventoryType.SlotType.CONTAINER,
                TradeGUI.YOUR_SLOTS[1], ClickType.LEFT, InventoryAction.PLACE_ALL));
        fixture.time().advanceTicks(3);

        assertThat(view.getCursor().getType()).isEqualTo(Material.AIR);
        assertThat(trade.snapshotStake(first.getUniqueId())).containsExactly(DIAMONDS, ingot);
        assertThat(trade.isConfirmed(second.getUniqueId())).isFalse();
        assertThat(trade.matchesOffer(originalOffer)).isFalse();
        assertThat(trade.confirmationSecondsRemaining()).isEqualTo(3);

        PendingReturnJoins.awaitStakes(trade);
        fixture.clock().addAndGet(Duration.ofMillis(2999).toNanos());
        fixture.time().advanceTicks(3);
        for (var player : List.of(first, second)) {
            assertThat(player.getOpenInventory().getItem(TradeGUI.CONFIRM_SLOT).getType())
                    .isEqualTo(Material.GRAY_CONCRETE);
            clickMainConfirm(server, player);
        }
        fixture.time().advanceTicks(3);
        assertThat(trade.isConfirmed(first.getUniqueId())).isFalse();
        assertThat(trade.isConfirmed(second.getUniqueId())).isFalse();
        assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.TRADING);

        fixture.clock().addAndGet(Duration.ofMillis(1).toNanos());
        fixture.time().advanceTicks(3);
        assertThat(view.getItem(TradeGUI.CONFIRM_SLOT).getType()).isNotEqualTo(Material.GRAY_CONCRETE);
        server.getPluginManager().callEvent(new InventoryClickEvent(view, InventoryType.SlotType.CONTAINER,
                TradeGUI.CONFIRM_SLOT, ClickType.RIGHT, InventoryAction.PICKUP_HALF));
        fixture.time().advanceTicks(3);
        assertThat(trade.isConfirmed(first.getUniqueId())).isTrue();
        assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.TRADING);
        server.getPluginManager().callEvent(new InventoryClickEvent(second.getOpenInventory(),
                InventoryType.SlotType.CONTAINER, TradeGUI.CONFIRM_SLOT, ClickType.RIGHT, InventoryAction.PICKUP_HALF));
        fixture.time().advanceTicks(5);
        UltiTradeTestHelper.<StakeJournal>getField(trades, "journal").pending().join();
        trades.refreshConfirmationCountdowns();
        assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
    }

    @Test
    void bothPerspectivesAndTheReadOnlyReviewDisplayTheOriginalOffer(ServerMock server) throws Exception {
        Fixture fixture = startTrade(server);
        var offer = new ItemStack(Material.DIAMOND_SWORD);
        var meta = offer.getItemMeta();
        meta.displayName(Component.text("Original name"));
        meta.lore(List.of(Component.text("Original lore")));
        meta.getPersistentDataContainer().set(new NamespacedKey("test", "original"), PersistentDataType.INTEGER, 71);
        offer.setItemMeta(meta);
        var firstView = fixture.first().getOpenInventory();
        firstView.setCursor(offer.clone());
        server.getPluginManager().callEvent(new InventoryClickEvent(firstView, InventoryType.SlotType.CONTAINER,
                TradeGUI.YOUR_SLOTS[1], ClickType.LEFT, InventoryAction.PLACE_ALL));
        fixture.time().advanceTicks(4);

        assertThat(firstView.getItem(TradeGUI.YOUR_SLOTS[1])).isEqualTo(offer);
        var secondView = fixture.second().getOpenInventory();
        assertThat(secondView.getItem(TradeGUI.THEIR_SLOTS[1])).isEqualTo(offer);
        var take = new InventoryClickEvent(secondView, InventoryType.SlotType.CONTAINER,
                TradeGUI.THEIR_SLOTS[1], ClickType.LEFT, InventoryAction.PICKUP_ALL);
        server.getPluginManager().callEvent(take);
        assertThat(take.isCancelled()).isTrue();
        assertThat(secondView.getCursor().getType()).isEqualTo(Material.AIR);
        assertThat(fixture.trade().snapshotStake(fixture.first().getUniqueId())).containsExactly(DIAMONDS, offer);

        PendingReturnJoins.awaitStakes(fixture.trade());
        fixture.clock().addAndGet(Duration.ofSeconds(3).toNanos());
        trades.confirmTrade(fixture.second());
        fixture.time().advanceTicks(5);
        var review = new TradeConfirmPage(trades, fixture.trade(), fixture.second());
        assertThat(dialogs.current(fixture.second())).isPresent();
        assertThat(review.hint(offer).toString()).contains("Original name", "Original lore");
        assertThat(fixture.trade().snapshotStake(fixture.first().getUniqueId())).containsExactly(DIAMONDS, offer);
    }

    @Test
    void refusedGesturesCannotMoveOffers(ServerMock server) throws Exception {
        Fixture fixture = startTrade(server);
        var view = fixture.first().getOpenInventory();
        int own = TradeGUI.YOUR_SLOTS[0];
        var collect = new InventoryClickEvent(view, InventoryType.SlotType.CONTAINER, own,
                ClickType.DOUBLE_CLICK, InventoryAction.COLLECT_TO_CURSOR);
        var offhand = new InventoryClickEvent(view, InventoryType.SlotType.CONTAINER, own,
                ClickType.SWAP_OFFHAND, InventoryAction.HOTBAR_SWAP);
        var partner = new InventoryClickEvent(view, InventoryType.SlotType.CONTAINER, TradeGUI.THEIR_SLOTS[0],
                ClickType.LEFT, InventoryAction.PICKUP_ALL);
        var cursor = new ItemStack(Material.IRON_INGOT, 2);
        view.setCursor(cursor);
        var crossRegion = new InventoryDragEvent(view, null, cursor, false,
                Map.of(TradeGUI.YOUR_SLOTS[1], new ItemStack(Material.IRON_INGOT),
                        TradeGUI.SIZE, new ItemStack(Material.IRON_INGOT)));
        for (var event : List.of(collect, offhand, partner, crossRegion)) {
            server.getPluginManager().callEvent(event);
            assertThat(event.isCancelled()).as(event.getEventName()).isTrue();
        }
        fixture.time().advanceTicks(5);
        assertThat(view.getCursor()).isEqualTo(cursor);
        assertThat(fixture.trade().snapshotStake(fixture.first().getUniqueId())).containsExactly(DIAMONDS);
        assertThat(fixture.trade().snapshotStake(fixture.second().getUniqueId())).containsExactly(EMERALDS);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void clickingOutsideCannotDropTheCursorInATradeWindow(boolean reviewing, ServerMock server) throws Exception {
        Fixture fixture = startTrade(server);
        var player = fixture.first();
        if (reviewing) {
            trades.confirmTrade(player);
            fixture.time().advanceTicks(5);
            assertThat(dialogs.current(player)).isPresent();
            assertThat(player.getOpenInventory().getTopInventory()).isNull();
            assertThat(fixture.trade().snapshotStake(player.getUniqueId())).containsExactly(DIAMONDS);
            return;
        }
        var view = player.getOpenInventory();
        view.setCursor(new ItemStack(Material.IRON_INGOT, 2));
        for (var action : List.of(InventoryAction.DROP_ALL_CURSOR, InventoryAction.DROP_ONE_CURSOR)) {
            var event = new InventoryClickEvent(view, InventoryType.SlotType.OUTSIDE, -999, ClickType.LEFT, action);
            server.getPluginManager().callEvent(event);
            assertThat(event.isCancelled()).as("%s while reviewing=%s", action, reviewing).isTrue();
        }
        assertThat(view.getCursor().getAmount()).isEqualTo(2);
        assertThat(fixture.trade().snapshotStake(player.getUniqueId())).containsExactly(DIAMONDS);
    }

    @Test
    void staleReviewCannotConfirmAnEditedOffer(ServerMock server) throws Exception {
        Fixture fixture = startTrade(server);
        var first = fixture.first();
        trades.confirmTrade(first);
        fixture.time().advanceTicks(5);
        var review = first.getOpenInventory();
        assertThat(dialogs.current(first)).isPresent();

        fixture.trade().setExp(fixture.second().getUniqueId(), 2);
        acceptReview(first);
        fixture.time().advanceTicks(5);

        assertThat(fixture.trade().isConfirmed(first.getUniqueId())).isFalse();
        assertThat(first.getOpenInventory()).isNotSameAs(review);
        assertThat(first.getOpenInventory().getItem(TradeGUI.YOUR_SLOTS[0])).isEqualTo(DIAMONDS);
        assertThat(first.getOpenInventory().getItem(TradeGUI.THEIR_SLOTS[0])).isEqualTo(EMERALDS);
    }

    @Test
    void reloadingWhileReviewingReturnsToTheMainViewWithoutChangingEitherStake(ServerMock server) throws Exception {
        Fixture fixture = startTrade(server);
        var first = fixture.first();
        trades.confirmTrade(first);
        fixture.time().advanceTicks(5);
        assertThat(dialogs.current(first)).isPresent();

        trades.resetConfirmationsAfterReload();
        assertThat(trades.refreshOpenTradeWindowsAfterReload()).isEmpty();
        fixture.time().advanceTicks(5);

        assertThat(trades.getSession(first.getUniqueId())).isSameAs(fixture.trade());
        assertThat(first.getOpenInventory().getItem(TradeGUI.YOUR_SLOTS[0])).isEqualTo(DIAMONDS);
        assertThat(first.getOpenInventory().getItem(TradeGUI.THEIR_SLOTS[0])).isEqualTo(EMERALDS);
    }

    @Test
    void tradeDeadlineIsAnnouncedOnceAndStillCancelsAnOpenReview(ServerMock server) throws Exception {
        int originalTimeout = config.getWindowTimeout();
        config.setWindowTimeout(60);
        try {
            Fixture fixture = startTrade(server);
            for (var player : List.of(fixture.first(), fixture.second())) {
                var notice = trades.getText().render(player, trades.getText().text("window_timeout_started",
                        com.ultikits.plugins.trade.text.TradeText.arg("seconds", 60)));
                var plain = PlainTextComponentSerializer.plainText();
                var messages = new ArrayList<String>();
                for (Component message; (message = player.nextComponentMessage()) != null;) {
                    messages.add(plain.serialize(message));
                }
                assertThat(messages).filteredOn(message -> message.contains(plain.serialize(notice)))
                        .as("the first window announces its deadline once to %s", player.getName()).hasSize(1);
            }
            trades.confirmTrade(fixture.first());
            fixture.time().advanceTicks(5);
            var review = review(fixture.first());
            assertThat(dialogs.current(fixture.first())).isPresent();

            fixture.clock().addAndGet(Duration.ofSeconds(60).toNanos());
            trades.cleanupExpiredTradeWindows(fixture.clock().get());
            fixture.time().advanceTicks(8);

            assertThat(fixture.trade().getState()).isEqualTo(TradeSession.TradeState.CANCELLED);
            assertThat(review.isOpen()).isFalse();
            assertThat(fixture.first().getOpenInventory().getTopInventory()).isNull();
            assertThat(fixture.first().getInventory().contains(DIAMONDS)).isTrue();
            assertThat(fixture.second().getInventory().contains(EMERALDS)).isTrue();
        } finally {
            config.setWindowTimeout(originalTimeout);
        }
    }

    @Test
    void reloadDoesNotRetitleOpenOrReopenedTradeButNextTradeUsesNewTitle(ServerMock server) throws Exception {
        Fixture fixture = startTrade(server);
        var first = fixture.first().getOpenInventory();
        var second = fixture.second().getOpenInventory();
        var firstTitle = first.title();
        var secondTitle = second.title();
        var cursor = new ItemStack(Material.CYAN_STAINED_GLASS_PANE, 7);
        second.setCursor(cursor.clone());
        String oldTitle = config.getGuiTitle();
        config.setGuiTitle("Reloaded {PLAYER}");
        try {
            trades.resetConfirmationsAfterReload();
            assertThat(trades.refreshOpenTradeWindowsAfterReload()).isEmpty();
            fixture.time().advanceTicks(4);
            assertThat(fixture.first().getOpenInventory()).isSameAs(first);
            assertThat(fixture.second().getOpenInventory()).isSameAs(second);
            assertThat(first.title()).isEqualTo(firstTitle);
            assertThat(second.title()).isEqualTo(secondTitle);
            assertThat(second.getCursor()).isEqualTo(cursor);
            assertThat(second.getItem(TradeGUI.THEIR_SLOTS[0])).isEqualTo(DIAMONDS);

            fixture.clock().addAndGet(Duration.ofSeconds(3).toNanos());
            trades.confirmTrade(fixture.first());
            fixture.time().advanceTicks(5);
            assertThat(dialogs.current(fixture.first())).isPresent();
            dialogs.close(fixture.first());
            fixture.time().advanceTicks(5);
            assertThat(fixture.first().getOpenInventory().title()).isEqualTo(firstTitle);
            assertThat(fixture.first().getOpenInventory().getItem(TradeGUI.YOUR_SLOTS[0])).isEqualTo(DIAMONDS);

            trades.cancelTrade(fixture.first());
            fixture.time().advanceTicks(5);
            trades.startTrade(fixture.first(), fixture.second());
            fixture.time().advanceTicks(5);
            assertThat(fixture.first().getOpenInventory().title()).isEqualTo(Component.text("Reloaded " + fixture.second().getName()));
            assertThat(fixture.second().getOpenInventory().title()).isEqualTo(Component.text("Reloaded " + fixture.first().getName()));
        } finally {
            config.setGuiTitle(oldTitle);
        }
    }

    @Test
    void bothBoundStakesAreDrainedBeforeFirstVaultCall(ServerMock server) throws Exception {
        Fixture fixture = startTrade(server);
        var trade = fixture.trade();
        var firstId = fixture.first().getUniqueId();
        var secondId = fixture.second().getUniqueId();
        var calls = new AtomicInteger();
        var economy = mock(Economy.class);
        when(economy.getBalance(any(OfflinePlayer.class))).thenAnswer(invocation -> {
            calls.incrementAndGet();
            assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.SETTLING);
            assertThat(trade.snapshotStake(firstId)).isEmpty();
            assertThat(trade.snapshotStake(secondId)).isEmpty();
            assertThat(fixture.first().getInventory().contains(Material.EMERALD)).isFalse();
            assertThat(fixture.second().getInventory().contains(Material.DIAMOND)).isFalse();
            return 100.0;
        });
        var success = new EconomyResponse(1, 100, EconomyResponse.ResponseType.SUCCESS, "");
        when(economy.withdrawPlayer(any(OfflinePlayer.class), anyDouble())).thenReturn(success);
        when(economy.depositPlayer(any(OfflinePlayer.class), anyDouble())).thenReturn(success);
        UltiTradeTestHelper.setField(trades, "economy", economy);
        try {
            trade.setExp(firstId, 0);
            trade.setMoney(firstId, 12);
            trade.setMoney(secondId, 4);
            fixture.clock().addAndGet(Duration.ofSeconds(3).toNanos());
            trades.confirmTrade(fixture.first());
            trades.confirmTrade(fixture.second());
            fixture.time().advanceTicks(5);
            for (var player : List.of(fixture.first(), fixture.second())) {
                assertThat(dialogs.current(player)).isPresent();
                acceptReview(player);
                fixture.time().advanceTicks(5);
            }
            UltiTradeTestHelper.<StakeJournal>getField(trades, "journal").pending().join();
            trades.refreshConfirmationCountdowns();
            assertThat(calls.get()).isEqualTo(2);
            assertThat(trade.getState()).isEqualTo(TradeSession.TradeState.COMPLETED);
            assertThat(Arrays.stream(fixture.first().getInventory().getContents()).filter(Objects::nonNull)
                    .filter(item -> !item.getType().isAir())).containsExactly(EMERALDS);
            assertThat(Arrays.stream(fixture.second().getInventory().getContents()).filter(Objects::nonNull)
                    .filter(item -> !item.getType().isAir())).containsExactly(DIAMONDS);
        } finally {
            UltiTradeTestHelper.setField(trades, "economy", null);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void deathCloseReportsTheOwner(boolean reviewing, ServerMock server) throws Exception {
        Fixture fixture = deathFixture(server, reviewing);
        assertCancellation(fixture, false, () -> {
            if (reviewing) {
                server.getPluginManager().callEvent(new PlayerDeathEvent(fixture.first(), mock(DamageSource.class),
                        new ArrayList<>(), 0, Component.empty(), false));
            } else {
                fixture.first().closeInventory(InventoryCloseEvent.Reason.DEATH);
            }
            fixture.time().advanceTicks(5);
        });
    }

    private Fixture deathFixture(ServerMock server, boolean reviewing) throws Exception {
        Fixture fixture = startTrade(server);
        if (reviewing) {
            trades.confirmTrade(fixture.first());
            fixture.time().advanceTicks(5);
            assertThat(dialogs.current(fixture.first())).isPresent();
        }
        return fixture;
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void deathCloseDuringDispatchKeepsItsReason(boolean reviewing, ServerMock server) throws Exception {
        Fixture fixture = deathFixture(server, reviewing);
        Listener listener = new Listener() {
            @EventHandler(priority = EventPriority.HIGHEST)
            public void closeOnDeath(PlayerDeathEvent event) {
                event.getEntity().closeInventory(InventoryCloseEvent.Reason.DEATH);
            }
        };
        assertDeathDispatch(server, fixture, listener, false);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void deathDuringCancellationNamesTheOwner(boolean prevented, ServerMock server) throws Exception {
        Fixture fixture = startTrade(server);
        Listener listener = new Listener() {
            @EventHandler(priority = EventPriority.NORMAL)
            public void cancelOnDeath(PlayerDeathEvent event) {
                event.setCancelled(prevented);
                trades.cancelTrade(event.getEntity());
            }
        };
        assertDeathDispatch(server, fixture, listener, prevented);
    }

    private void assertDeathDispatch(ServerMock server, Fixture fixture, Listener listener, boolean prevented) throws Exception {
        server.getPluginManager().registerEvents(listener, server.getPluginManager().getPlugin("UltiTools"));
        try {
            var death = new PlayerDeathEvent(fixture.first(), mock(DamageSource.class),
                    new ArrayList<>(), 0, Component.empty(), false);
            assertCancellation(fixture, prevented, () -> {
                server.getPluginManager().callEvent(death);
                fixture.time().advanceTicks(5);
            });
        } finally {
            HandlerList.unregisterAll(listener);
        }
    }

    private void assertCancellation(Fixture fixture, boolean prevented, Runnable action) throws Exception {
        var settings = fixture.first().getServer().getPluginManager().getPlugin("UltiTools").getConfig();
        var language = settings.get("language");
        var fallback = settings.get("fallback-language");
        fixture.first().setLocale(Locale.US);
        fixture.second().setLocale(Locale.SIMPLIFIED_CHINESE);
        TradeLogService original = UltiTradeTestHelper.getField(trades, "logService");
        var log = mock(TradeLogService.class);
        UltiTradeTestHelper.setField(trades, "logService", log);
        try {
            settings.set("language", "auto");
            settings.set("fallback-language", "en");
            action.run();
        } finally {
            UltiTradeTestHelper.setField(trades, "logService", original);
            settings.set("language", language);
            settings.set("fallback-language", fallback);
        }
        String name = fixture.first().getName();
        String english = name + (prevented ? " cancelled the trade" : " died");
        verify(log).logCancelledTrade(fixture.trade(), english);
        assertReason(fixture.first(), english);
        assertReason(fixture.second(), name + (prevented ? " 取消了交易" : " 死亡了"));
    }

    private static void assertReason(PlayerMock player, String reason) {
        var lines = new ArrayList<String>();
        for (String message; (message = player.nextMessage()) != null;) {
            lines.add(message);
        }
        assertThat(lines).anyMatch(line -> line.contains(reason));
    }

    private Fixture startTrade(ServerMock server) throws Exception {
        return startTrade(server, 1);
    }

    private Fixture startTrade(ServerMock server, int experience) throws Exception {
        var clock = new AtomicLong(System.nanoTime());
        UltiTradeTestHelper.setField(trades, "nanoTime", (LongSupplier) clock::get);
        var first = server.addPlayer();
        var second = server.addPlayer();
        var time = new TestTime(server);
        trades.startTrade(first, second);
        time.advanceTicks(5);
        TradeSession trade = trades.getSession(first.getUniqueId());
        assertThat(trade).isNotNull();
        offer(server, first, DIAMONDS);
        offer(server, second, EMERALDS);
        trade.setExp(first.getUniqueId(), experience);
        // Advancing the test clock does not advance the asynchronous storage worker.
        PendingReturnJoins.awaitStakes(trade);
        clock.addAndGet(Duration.ofSeconds(4).toNanos());
        time.advanceTicks(5);
        return new Fixture(first, second, trade, time, clock);
    }

    private static void offer(ServerMock server, PlayerMock player, ItemStack item) {
        var view = player.getOpenInventory();
        view.setCursor(item.clone());
        server.getPluginManager().callEvent(new InventoryClickEvent(view, InventoryType.SlotType.CONTAINER,
                TradeGUI.YOUR_SLOTS[0], ClickType.LEFT, InventoryAction.PLACE_ALL));
    }

    private com.ultikits.ultitools.ui.UiSession<?> review(PlayerMock player) throws Exception {
        java.util.Map<java.util.UUID, ?> views = UltiTradeTestHelper.getField(trades, "reviewWindows");
        return UltiTradeTestHelper.getField(views.get(player.getUniqueId()), "view");
    }

    private void acceptReview(PlayerMock player) {
        dialogs.clickKey(player, "CONFIRM");
    }

    private static void clickMainConfirm(ServerMock server, PlayerMock player) {
        server.getPluginManager().callEvent(new InventoryClickEvent(player.getOpenInventory(),
                InventoryType.SlotType.CONTAINER, TradeGUI.CONFIRM_SLOT, ClickType.LEFT, InventoryAction.PICKUP_ALL));
    }

    private record Fixture(PlayerMock first, PlayerMock second, TradeSession trade, TestTime time, AtomicLong clock) {
    }
}
