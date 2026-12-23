package com.ultikits.plugins.trade.paper;

import com.ultikits.ultitools.UltiTools;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.abstracts.data.BaseDataEntity;
import com.ultikits.ultitools.entities.WhereCondition;
import com.ultikits.ultitools.interfaces.DataOperator;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.ShulkerBox;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.persistence.PersistentDataType;

import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

final class LegacyTradeProbe {
    private static final String PACKAGE = "com.ultikits.plugins.trade.";
    private static final UUID OWNER = UUID.fromString("1be1d020-0742-4942-8689-a5007b10587f");
    private static final UUID PARTNER = UUID.fromString("2b1efcad-f6ec-4e5d-bc67-ce3e6c5c5491");
    private static final UUID SESSION = UUID.fromString("3cad8bab-acd9-4355-8974-c0bb01666a99");
    private static final String NORMAL = SESSION + ":" + OWNER;
    private static final String REMAINDER = "e703d1d6-96c6-460b-baf0-913bdaa5de4a";
    private static final String CLAIMED = SESSION + ":" + PARTNER;
    private static final String MARKER = "claimed|b991f913-7c7b-4a5e-83a1-e41ab292342e|1790000000000|legacy-probe";
    private static final long CREATED = 1_790_000_000_000L;
    private static final long EXPERIENCE = 3_000_000_007L;
    private static final NamespacedKey PDC_KEY = new NamespacedKey("trade_probe", "origin");
    private static final String NAME = "旧交易 § literal";
    private static final String OWNER_NAME = "交易者甲";
    private static final String PARTNER_NAME = "TradeProbeB";

    private final UltiToolsPlugin module;
    private final UltiTools framework;
    private final Class<BaseDataEntity<String>> returnType;
    private final Class<BaseDataEntity<String>> settingsType;
    private final Class<BaseDataEntity<String>> logType;
    private final Method serialize;
    private final Method deserialize;

    LegacyTradeProbe(String backend) throws ReflectiveOperationException {
        framework = (UltiTools) Objects.requireNonNull(Bukkit.getPluginManager().getPlugin("UltiTools"));
        expect("active storage backend", backend, framework.getDataStore().getStoreType());
        module = framework.getPluginManager().getPluginList().stream()
                .filter(candidate -> "UltiTrade".equals(candidate.getPluginName())).findFirst().orElseThrow();
        returnType = entityType("PendingStakeReturn");
        settingsType = entityType("PlayerTradeSettings");
        logType = entityType("TradeLogData");
        Class<?> service = load("service.TradeService");
        serialize = service.getDeclaredMethod("serializeStacks", List.class);
        serialize.setAccessible(true);
        deserialize = service.getDeclaredMethod("deserializeStacks", String.class);
        deserialize.setAccessible(true);
    }

    void seed() throws ReflectiveOperationException {
        DataOperator<BaseDataEntity<String>> returns = module.getDataOperator(returnType);
        expect("empty legacy returns table", List.of(), returns.getAll());
        returns.insert(pending(NORMAL, OWNER, normalItems(), null, null));
        returns.insert(pending(REMAINDER, PARTNER, remainderItems(), null, null));
        returns.insert(pending(CLAIMED, PARTNER, List.of(), MARKER, normalItems()));

        BaseDataEntity<String> settings = settingsType.getConstructor(UUID.class, String.class)
                .newInstance(OWNER, OWNER_NAME);
        settings.setId(OWNER.toString());
        set(settings, "TradeEnabled", boolean.class, false);
        set(settings, "BlockedPlayers", List.class, List.of(PARTNER.toString()));
        set(settings, "TotalTrades", int.class, 7);
        set(settings, "TotalMoneyTraded", double.class, 32.5);
        set(settings, "TotalExpTraded", long.class, EXPERIENCE);
        set(settings, "LastTradeTime", long.class, CREATED);
        module.getDataOperator(settingsType).insert(settings);

        BaseDataEntity<String> log = logType.getConstructor(UUID.class, UUID.class, String.class, UUID.class, String.class)
                .newInstance(SESSION, OWNER, OWNER_NAME, PARTNER, PARTNER_NAME);
        log.setId(SESSION.toString());
        set(log, "Player1Items", Collection.class, normalItems());
        set(log, "Player2Items", Collection.class, remainderItems());
        set(log, "Player1Money", double.class, 32.5);
        set(log, "Player2Money", double.class, 12.25);
        set(log, "Player1Exp", int.class, 123);
        set(log, "Player2Exp", int.class, 456);
        set(log, "MoneyTaxCollected", double.class, 2.75);
        set(log, "ExpTaxCollected", long.class, EXPERIENCE);
        set(log, "TradeTime", long.class, CREATED);
        logType.getMethod("markCompleted").invoke(log);
        module.getDataOperator(logType).insert(log);
    }

    void verify() throws ReflectiveOperationException {
        DataOperator<BaseDataEntity<String>> returns = module.getDataOperator(returnType);
        checkRow(returns.getById(NORMAL), NORMAL, OWNER, normalItems(), null, null);
        checkRow(returns.getById(REMAINDER), REMAINDER, PARTNER, remainderItems(), null, null);
        checkRow(returns.getById(CLAIMED), CLAIMED, PARTNER, List.of(), MARKER, normalItems());
        expect("rows for original owner", List.of(NORMAL), idsFor(returns, OWNER));
        expect("rows for partial and claimed recipient", List.of(CLAIMED, REMAINDER), idsFor(returns, PARTNER));

        BaseDataEntity<String> settings = module.getDataOperator(settingsType).getById(OWNER.toString());
        expectProperties(settings, Map.of("Id", OWNER.toString(), "PlayerUuid", OWNER.toString(),
                "PlayerName", OWNER_NAME, "TradeEnabled", false, "BlockedPlayers", List.of(PARTNER.toString()),
                "TotalTrades", 7, "TotalMoneyTraded", 32.5, "TotalExpTraded", EXPERIENCE, "LastTradeTime", CREATED));

        BaseDataEntity<String> log = module.getDataOperator(logType).getById(SESSION.toString());
        expectProperties(log, Map.of("Id", SESSION.toString(), "TradeId", SESSION.toString(),
                "Player1Uuid", OWNER.toString(), "Player1Name", OWNER_NAME, "Player2Uuid", PARTNER.toString(),
                "Player2Name", PARTNER_NAME, "Player1Money", 32.5, "Player2Money", 12.25,
                "Player1Exp", 123, "Player2Exp", 456));
        expectProperties(log, Map.of("MoneyTaxCollected", 2.75, "ExpTaxCollected", EXPERIENCE,
                "TradeTime", CREATED, "Status", "COMPLETED"));
        checkSummaries(get(log, "Player1ItemsJson"), List.of("DIAMOND_SWORD", "PURPLE_SHULKER_BOX"), List.of(1, 1));
        checkSummaries(get(log, "Player2ItemsJson"), List.of("CYAN_STAINED_GLASS_PANE"), List.of(19));
    }

    void verifyMysqlTransaction() throws Exception {
        try (Connection connection = framework.getDataStore().getDataSource(null).getConnection()) {
            for (String column : List.of("items", "after_delivery")) {
                List<String> types = new ArrayList<>();
                try (ResultSet columns = connection.getMetaData().getColumns(connection.getCatalog(), null,
                        "%trade_pending_returns", column)) {
                    while (columns.next()) {
                        types.add(columns.getString("TYPE_NAME").toLowerCase(java.util.Locale.ROOT));
                    }
                }
                expect("pending-return column " + column, List.of("longtext"), types);
            }
        }
        DataOperator<BaseDataEntity<String>> returns = module.getDataOperator(returnType);
        String temporaryMarker = MARKER + "-rollback";
        BaseDataEntity<String> proposed = pending(CLAIMED, PARTNER, List.of(), temporaryMarker, normalItems());
        IllegalStateException rollback = new IllegalStateException("probe rollback");
        try {
            returns.transaction(() -> {
                expect("stale claim token rejected", false, returns.updateIf(proposed, tokenIs(MARKER + "-stale")));
                expect("old claim token retained", MARKER, get(returns.getById(CLAIMED), "DeliveryToken"));
                expect("existing claim token accepted", true, returns.updateIf(proposed, tokenIs(MARKER)));
                expect("new claim token visible inside transaction", temporaryMarker,
                        get(returns.getById(CLAIMED), "DeliveryToken"));
                throw rollback;
            });
            throw new AssertionError("The transaction did not propagate the rollback signal");
        } catch (IllegalStateException failure) {
            if (failure != rollback) {
                throw failure;
            }
        }
        checkRow(returns.getById(CLAIMED), CLAIMED, PARTNER, List.of(), MARKER, normalItems());
    }

    private static WhereCondition tokenIs(String token) {
        return WhereCondition.builder().column("delivery_token").value(token).build();
    }

    private BaseDataEntity<String> pending(String id, UUID owner, List<ItemStack> items, String marker,
                                          List<ItemStack> afterDelivery) throws ReflectiveOperationException {
        BaseDataEntity<String> row = returnType.getConstructor().newInstance();
        row.setId(id);
        set(row, "OwnerUuid", String.class, owner.toString());
        set(row, "Items", String.class, items.isEmpty() ? "" : serialize.invoke(null, items));
        set(row, "StackCount", int.class, afterDelivery == null ? items.size() : afterDelivery.size());
        set(row, "CreatedAt", long.class, CREATED);
        set(row, "DeliveryToken", String.class, marker);
        set(row, "AfterDelivery", String.class, afterDelivery == null ? null : serialize.invoke(null, afterDelivery));
        return row;
    }

    private void checkRow(BaseDataEntity<String> row, String id, UUID owner, List<ItemStack> items,
                          String marker, List<ItemStack> afterDelivery) throws ReflectiveOperationException {
        expectProperties(row, Map.of("Id", id, "OwnerUuid", owner.toString(), "CreatedAt", CREATED,
                "StackCount", afterDelivery == null ? items.size() : afterDelivery.size()));
        expect(id + " delivery token", marker, get(row, "DeliveryToken"));
        if (items.isEmpty()) {
            expect(id + " cleared items", "", get(row, "Items"));
        } else {
            checkStacks(id + " items", items, get(row, "Items"));
        }
        if (afterDelivery == null) {
            expect(id + " no after_delivery", null, get(row, "AfterDelivery"));
        } else {
            checkStacks(id + " after_delivery", afterDelivery, get(row, "AfterDelivery"));
        }
    }

    private void checkStacks(String label, List<ItemStack> expected, Object yaml) throws ReflectiveOperationException {
        List<?> stacks = readOffTheServerThread(yaml);
        expect(label + " stack count", expected.size(), stacks.size());
        for (int index = 0; index < expected.size(); index++) {
            ItemStack item = (ItemStack) stacks.get(index);
            ItemStack reference = expected.get(index);
            String slot = label + " stack " + index;
            expect(slot + " material", reference.getType(), item.getType());
            expect(slot + " amount", reference.getAmount(), item.getAmount());
            expect(slot + " full item and components", reference, item);
            if (reference.getType() == Material.DIAMOND_SWORD) {
                Damageable meta = (Damageable) item.getItemMeta();
                expect(slot + " custom name", Component.text(NAME, NamedTextColor.AQUA), meta.customName());
                expect(slot + " lore", List.of(Component.text("旧说明", NamedTextColor.GRAY)), meta.lore());
                expect(slot + " enchantment", 3, item.getEnchantmentLevel(Enchantment.SHARPNESS));
                expect(slot + " damage", 37, meta.getDamage());
                expect(slot + " PDC", "旧数据", meta.getPersistentDataContainer().get(PDC_KEY, PersistentDataType.STRING));
                expect(slot + " custom model data", reference.getData(DataComponentTypes.CUSTOM_MODEL_DATA),
                        item.getData(DataComponentTypes.CUSTOM_MODEL_DATA));
            }
            if (reference.getType() == Material.PURPLE_SHULKER_BOX) {
                ShulkerBox box = (ShulkerBox) ((BlockStateMeta) item.getItemMeta()).getBlockState();
                expect(slot + " nested stack", new ItemStack(Material.EMERALD, 11), box.getInventory().getItem(5));
            }
        }
    }

    /** The module reads saved stakes on a thread of its own; this fails if the server needs its own thread for it. */
    private List<?> readOffTheServerThread(Object yaml) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return (List<?>) deserialize.invoke(null, yaml);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException(failure);
            }
        }, task -> Thread.ofPlatform().daemon().start(task)).orTimeout(60, TimeUnit.SECONDS).join();
    }

    private void checkSummaries(Object json, List<String> types, List<Integer> amounts) throws ReflectiveOperationException {
        List<?> summaries = (List<?>) load("entity.SerializedItemStack").getMethod("listFromJson", String.class)
                .invoke(null, json);
        expect("log summary count", types.size(), summaries.size());
        for (int index = 0; index < types.size(); index++) {
            expect("log material " + index, types.get(index), get(summaries.get(index), "Type"));
            expect("log amount " + index, amounts.get(index), get(summaries.get(index), "Amount"));
        }
    }

    private static List<ItemStack> normalItems() {
        ItemStack sword = new ItemStack(Material.DIAMOND_SWORD);
        sword.editMeta(Damageable.class, meta -> {
            meta.customName(Component.text(NAME, NamedTextColor.AQUA));
            meta.lore(List.of(Component.text("旧说明", NamedTextColor.GRAY)));
            meta.setDamage(37);
            meta.addEnchant(Enchantment.SHARPNESS, 3, false);
            meta.getPersistentDataContainer().set(PDC_KEY, PersistentDataType.STRING, "旧数据");
        });
        sword.setData(DataComponentTypes.CUSTOM_MODEL_DATA, CustomModelData.customModelData()
                .addFloat(3027).addString("legacy-probe").addFlag(true).build());
        ItemStack box = new ItemStack(Material.PURPLE_SHULKER_BOX);
        box.editMeta(BlockStateMeta.class, meta -> {
            ShulkerBox state = (ShulkerBox) meta.getBlockState();
            state.getInventory().setItem(5, new ItemStack(Material.EMERALD, 11));
            meta.setBlockState(state);
        });
        return List.of(sword, box);
    }

    private static List<ItemStack> remainderItems() {
        return List.of(new ItemStack(Material.CYAN_STAINED_GLASS_PANE, 19));
    }

    private Class<?> load(String type) throws ClassNotFoundException {
        return module.getClass().getClassLoader().loadClass(PACKAGE + type);
    }

    @SuppressWarnings("unchecked")
    private Class<BaseDataEntity<String>> entityType(String type) throws ClassNotFoundException {
        return (Class<BaseDataEntity<String>>) load("entity." + type).asSubclass(BaseDataEntity.class);
    }

    private static List<String> idsFor(DataOperator<BaseDataEntity<String>> rows, UUID recipient) {
        return rows.getAll(WhereCondition.builder().column("owner_uuid").value(recipient.toString()).build())
                .stream().map(BaseDataEntity::getId).sorted().collect(Collectors.toList());
    }

    private static void set(Object row, String property, Class<?> type, Object value) throws ReflectiveOperationException {
        row.getClass().getMethod("set" + property, type).invoke(row, value);
    }

    private static Object get(Object row, String property) throws ReflectiveOperationException {
        Method accessor;
        try {
            accessor = row.getClass().getMethod("get" + property);
        } catch (NoSuchMethodException notGetter) {
            accessor = row.getClass().getMethod("is" + property);
        }
        return accessor.invoke(row);
    }

    private static void expectProperties(Object row, Map<String, ?> properties) throws ReflectiveOperationException {
        if (row == null) {
            throw new AssertionError("Missing stored row: " + properties);
        }
        for (Map.Entry<String, ?> property : properties.entrySet()) {
            expect(row.getClass().getSimpleName() + "." + property.getKey(), property.getValue(), get(row, property.getKey()));
        }
    }

    private static void expect(String description, Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError(description + ": expected " + expected + ", got " + actual);
        }
    }
}
