package com.ultikits.plugins.trade.service;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Item;
import org.bukkit.persistence.PersistentDataType;

import java.util.UUID;

/**
 * Items of a trade that lie on the ground for one player. The owner keeps other players away, but neither hoppers nor
 * mobs. Such an item therefore carries a mark, which stays with it through a restart. An owner alone does not tell these
 * items from others: the server also sets one for {@code /give} with a full inventory.
 */
public final class ReservedDrops {
    private static final NamespacedKey MARK = new NamespacedKey("ultitrade", "reserved_drop");

    private ReservedDrops() {
    }

    /** Called before the item enters the world, so that nothing can take it first. */
    static void reserve(Item item, UUID recipient) {
        item.setOwner(recipient);
        item.getPersistentDataContainer().set(MARK, PersistentDataType.BYTE, (byte) 1);
        keepFromMobs(item);
    }

    public static boolean isReserved(Item item) {
        return item.getPersistentDataContainer().has(MARK, PersistentDataType.BYTE);
    }

    /** The server does not store this, so an item that comes back from the disk or through a portal needs it again. */
    public static void keepFromMobs(Item item) {
        item.setCanMobPickup(false);
    }

    /** For the items that were there before the module started. */
    public static void keepLoadedItemsFromMobs() {
        for (World world : Bukkit.getWorlds()) {
            for (Item item : world.getEntitiesByClass(Item.class)) {
                if (isReserved(item)) {
                    keepFromMobs(item);
                }
            }
        }
    }
}
