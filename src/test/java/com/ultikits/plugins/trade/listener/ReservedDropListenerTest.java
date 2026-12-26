package com.ultikits.plugins.trade.listener;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.ultikits.plugins.trade.UltiTrade;
import com.ultikits.plugins.trade.service.ReservedDrops;
import com.ultikits.ultitools.UltiTools;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Villager;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The events are sent through the server, so these tests also show that the module listens to them. */
@UltiToolsTest(UltiTrade.class)
class ReservedDropListenerTest {
    /** Written out here: items on the ground keep it through an update of the module. */
    private static final NamespacedKey MARK = new NamespacedKey("ultitrade", "reserved_drop");

    private WorldMock world;

    @AfterEach
    void removeItems() {
        if (world != null) {
            world.getEntitiesByClass(Item.class).forEach(Item::remove);
        }
    }

    @ParameterizedTest(name = "reserved: {0}")
    @ValueSource(booleans = {true, false})
    void aHopperTakesOnlyItemsThatAreNotReserved(boolean reserved, ServerMock server) {
        var event = new InventoryPickupItemEvent(server.createInventory(null, InventoryType.HOPPER), item(server, reserved));

        assertThat(cancelled(server, event)).isEqualTo(reserved);
    }

    @ParameterizedTest(name = "reserved: {0}")
    @ValueSource(booleans = {true, false})
    void aMobTakesOnlyItemsThatAreNotReserved(boolean reserved, ServerMock server) {
        var item = item(server, reserved);
        LivingEntity mob = world.spawn(new Location(world, 0, 5, 0), Villager.class);
        try {
            assertThat(cancelled(server, new EntityPickupItemEvent(mob, item, 0))).isEqualTo(reserved);
        } finally {
            mob.remove();
        }
    }

    /** The server lets only the owner get this far. */
    @Test
    void aPlayerTakesAReservedItem(ServerMock server) {
        var item = item(server, true);
        PlayerMock player = server.addPlayer();

        assertThat(cancelled(server, new EntityPickupItemEvent(player, item, 0))).isFalse();
    }

    /** The mark is stored with the item, but whether mobs may take it is not. */
    @ParameterizedTest(name = "reserved: {0}")
    @ValueSource(booleans = {true, false})
    void aReservedItemThatIsLoadedAgainIsKeptFromMobs(boolean reserved, ServerMock server) {
        var item = item(server, reserved);
        assertThat(item.canMobPickup()).as("precondition").isTrue();

        server.getPluginManager().callEvent(new EntityAddToWorldEvent(item, world));

        assertThat(item.canMobPickup()).isEqualTo(!reserved);
    }

    @Test
    void otherEntitiesAppearAsBefore(ServerMock server) {
        world = (WorldMock) server.getWorlds().getFirst();

        server.getPluginManager().callEvent(new EntityAddToWorldEvent(server.addPlayer(), world));
    }

    @Test
    void theStartKeepsReservedItemsThatAreAlreadyThereFromMobs(ServerMock server) {
        var reserved = item(server, true);
        var other = item(server, false);

        ReservedDrops.keepLoadedItemsFromMobs();

        assertThat(reserved.canMobPickup()).isFalse();
        assertThat(other.canMobPickup()).isTrue();
    }

    @Test
    void aReservedItemStaysReservedWhenTheModuleIsLoadedAgain(ServerMock server) throws Exception {
        var manager = ((UltiTools) server.getPluginManager().getPlugin("UltiTools")).getPluginManager();
        var reserved = item(server, true);
        var other = item(server, false);
        manager.unregister(manager.getPluginList().getFirst());

        assertThat(manager.register(UltiTrade.class)).isTrue();

        assertThat(reserved.canMobPickup()).isFalse();
        assertThat(other.canMobPickup()).isTrue();
        var hopper = server.createInventory(null, InventoryType.HOPPER);
        assertThat(cancelled(server, new InventoryPickupItemEvent(hopper, reserved))).isTrue();
        assertThat(cancelled(server, new InventoryPickupItemEvent(hopper, other))).isFalse();
    }

    /** One of the two disappears, and with it its mark. */
    enum Pair {
        BOTH(true, true, false), ONLY_THE_ONE_THAT_GOES(true, false, true), ONLY_THE_ONE_THAT_STAYS(false, true, true),
        NEITHER(false, false, false);

        final boolean goes;
        final boolean stays;
        final boolean refused;

        Pair(boolean goes, boolean stays, boolean refused) {
            this.goes = goes;
            this.stays = stays;
            this.refused = refused;
        }
    }

    @ParameterizedTest
    @EnumSource(Pair.class)
    void aReservedItemDoesNotMergeWithAnotherOneOfItsOwner(Pair pair, ServerMock server) {
        var goes = item(server, pair.goes);
        var stays = item(server, pair.stays);

        assertThat(cancelled(server, new ItemMergeEvent(goes, stays))).isEqualTo(pair.refused);
    }

    private static <E extends Event & Cancellable> boolean cancelled(ServerMock server, E event) {
        server.getPluginManager().callEvent(event);
        return event.isCancelled();
    }

    /** With an owner in both cases, as the server gives one to an item of {@code /give} too. */
    private Item item(ServerMock server, boolean reserved) {
        if (server.getWorlds().isEmpty()) {
            server.addSimpleWorld("world");
        }
        world = (WorldMock) server.getWorlds().getFirst();
        return world.dropItem(new Location(world, 0, 5, 0), new ItemStack(Material.EMERALD), item -> {
            item.setOwner(UUID.randomUUID());
            if (reserved) {
                item.getPersistentDataContainer().set(MARK, PersistentDataType.BYTE, (byte) 1);
            }
        });
    }
}
