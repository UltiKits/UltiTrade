package com.ultikits.plugins.trade.listener;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.ultikits.plugins.trade.service.ReservedDrops;
import com.ultikits.ultitools.annotations.EventListener;

import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;

/**
 * Leaves the items that a trade has dropped for a player to that player. A hopper asks on every try, so each handler
 * looks at the item's mark and does nothing else for other items.
 */
@EventListener
public class ReservedDropListener implements Listener {

    /** Hoppers and hopper minecarts. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInventoryPickup(InventoryPickupItemEvent event) {
        if (ReservedDrops.isReserved(event.getItem())) {
            event.setCancelled(true);
        }
    }

    /** Players are left to the item's owner, which the server checks itself. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onMobPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player) && ReservedDrops.isReserved(event.getItem())) {
            event.setCancelled(true);
        }
    }

    /** Also called when a chunk is loaded and when an item leaves a portal. Not every mob asks before it takes an item. */
    @EventHandler
    public void onAppear(EntityAddToWorldEvent event) {
        if (event.getEntity() instanceof Item item && ReservedDrops.isReserved(item)) {
            ReservedDrops.keepFromMobs(item);
        }
    }

    /** Only one of the two items stays, with its own mark or without one. */
    @EventHandler(ignoreCancelled = true)
    public void onMerge(ItemMergeEvent event) {
        if (ReservedDrops.isReserved(event.getEntity()) != ReservedDrops.isReserved(event.getTarget())) {
            event.setCancelled(true);
        }
    }
}
