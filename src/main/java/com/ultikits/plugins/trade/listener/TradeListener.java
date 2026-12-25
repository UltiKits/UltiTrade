package com.ultikits.plugins.trade.listener;

import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.trade.service.TradeService;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.EventListener;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;

/**
 * Listener for trade GUI interactions and shift+right-click trading.
 *
 * @author wisdomme
 * @version 2.0.0
 */
@EventListener
public class TradeListener implements Listener {
    
    @Autowired
    private TradeService tradeService;
    
    @Autowired
    private TradeConfig config;
    
    /**
     * Handle shift+right-click on players to request trade.
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerInteractEntity(PlayerInteractEntityEvent event) {
        if (!config.isEnableShiftClick()) {
            return;
        }
        
        // Only handle main hand clicks
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        
        Player player = event.getPlayer();
        Entity entity = event.getRightClicked();
        
        // Check if shift+right-click on a player
        if (!player.isSneaking() || !(entity instanceof Player)) {
            return;
        }
        
        Player target = (Player) entity;
        
        // Don't allow trading with self
        if (player.equals(target)) {
            return;
        }
        
        // Check permission
        if (!player.hasPermission("ultitrade.use")) {
            return;
        }
        
        event.setCancelled(true);
        tradeService.sendRequest(player, target);
    }
    
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player) {
            tradeService.observeWindowOpen(player, event.getInventory());
        }
    }

    // A death handler can cancel the trade before the inventory closes.
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeathStart(PlayerDeathEvent event) {
        tradeService.observeDeath(event.getEntity(), event);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeathEnd(PlayerDeathEvent event) {
        tradeService.observeDeath(event.getEntity(), null);
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        tradeService.observeReviewClose(event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onOutsideCursorDrop(InventoryClickEvent event) {
        if (event.getSlotType() == InventoryType.SlotType.OUTSIDE
                && (event.getAction() == InventoryAction.DROP_ALL_CURSOR || event.getAction() == InventoryAction.DROP_ONE_CURSOR)
                && event.getWhoClicked() instanceof Player player
                && tradeService.isManagedTradeWindow(player, event.getInventory())) {
            event.setCancelled(true);
        }
    }

    /**
     * Hand a joining player the stake of any trade that was cancelled while the server could not
     * find them (UltiKits/UltiTrade#32). Runs on the main thread, where the join event is fired.
     */
    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        tradeService.deliverPendingReturns(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerDeath(PlayerDeathEvent event) {
        tradeService.cancelTradeOnDeath(event);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeathOutcome(PlayerDeathEvent event) {
        tradeService.finishDeathTransfer(event);
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (tradeService.isTrading(player.getUniqueId())) {
            tradeService.cancelTradeOnQuit(player);
        }
    }

}
