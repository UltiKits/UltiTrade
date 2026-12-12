package com.ultikits.plugins.trade.gui;

import static com.ultikits.plugins.trade.text.TradeText.arg;

import com.ultikits.plugins.trade.entity.TradeSession;
import com.ultikits.plugins.trade.service.TradeService;

import com.ultikits.ultitools.text.Arg;

import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.*;

/**
 * Trade confirmation page for large trades.
 * Shows summary of the trade and requires explicit confirmation.
 *
 * @author wisdomme
 * @version 1.0.0
 */
public final class TradeConfirmPage {
    
    private final TradeService tradeService;
    private final TradeSession session;
    private final Player viewer;
    private final ItemStack[] slots = new ItemStack[SIZE];

    public static final int ROWS = 5;
    public static final int SIZE = ROWS * 9;
    
    // Button positions
    public static final int CONFIRM_SLOT = 38;
    public static final int CANCEL_SLOT = 42;
    public static final int INFO_SLOT = 13;
    
    // Display positions
    public static final int YOUR_ITEMS_START = 10;
    public static final int THEIR_ITEMS_START = 14;
    /**
     * Where the "N more items" indicator goes for the viewer's side: the slot left of their three
     * previews (the slot to their right is {@link #INFO_SLOT}). It used to overwrite the third
     * preview, so a 4-item offer showed only two items (UltiKits/UltiTrade#22).
     */
    public static final int YOUR_MORE_ITEMS_SLOT = YOUR_ITEMS_START - 1;
    /** Where the "N more items" indicator goes for the other side: the slot right of its three previews. */
    public static final int THEIR_MORE_ITEMS_SLOT = THEIR_ITEMS_START + 3;
    public static final int YOUR_MONEY_SLOT = 28;
    public static final int YOUR_EXP_SLOT = 29;
    public static final int THEIR_MONEY_SLOT = 32;
    public static final int THEIR_EXP_SLOT = 33;
    
    public TradeConfirmPage(TradeService tradeService, TradeSession session, Player viewer) {
        this.tradeService = tradeService;
        this.session = session;
        this.viewer = viewer;
        initializeGUI();
    }

    private void initializeGUI() {
        UUID viewerUuid = viewer.getUniqueId();
        
        // Fill background
        ItemStack background = createItem(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < SIZE; i++) {
            slots[i] = background;
        }
        
        // Info item
        double yourMoney = session.getPlayerMoney(viewerUuid);
        double theirMoney = session.getOtherPlayerMoney(viewerUuid);
        int yourExp = session.getPlayerExp(viewerUuid);
        int theirExp = session.getOtherPlayerExp(viewerUuid);
        double taxRate = tradeService.getConfig().getTradeTax();
        double youReceive = TradeService.netMoney(theirMoney, taxRate);
        double theyReceive = TradeService.netMoney(yourMoney, taxRate);
        double expTaxRate = tradeService.getConfig().getExpTaxRate();
        
        double threshold = tradeService.getConfig().getConfirmThreshold();
        
        List<String> infoLore = new ArrayList<>();
        infoLore.add("");
        infoLore.add(legacy("confirm_needed"));
        infoLore.add(legacy("confirm_threshold", arg("amount", String.valueOf((int) threshold))));
        infoLore.add("");
        infoLore.add(legacy("confirm_you_give"));
        infoLore.add(legacy("confirm_money_line", arg("amount", String.format("%.2f", yourMoney))));
        if (taxRate > 0 && yourMoney > 0) {
            infoLore.add(legacy("confirm_tax_line", arg("amount", String.format("%.2f", yourMoney * taxRate))));
        }
        infoLore.add(legacy("confirm_exp_line", arg("amount", String.valueOf(yourExp))));
        if (expTaxRate > 0 && yourExp > 0) {
            infoLore.add(legacy("confirm_tax_line", arg("amount", String.valueOf(TradeService.experienceTax(yourExp, expTaxRate)))));
        }
        infoLore.add(legacy("confirm_items_line", arg("count", String.valueOf(session.getPlayerItems(viewerUuid).size()))));
        infoLore.add("");
        infoLore.add(legacy("confirm_you_receive"));
        infoLore.add(legacy("confirm_money_line", arg("amount", String.format("%.2f", youReceive))));
        infoLore.add(legacy("confirm_exp_line", arg("amount", String.valueOf(theirExp - TradeService.experienceTax(theirExp, expTaxRate)))));
        infoLore.add(legacy("confirm_items_line", arg("count", String.valueOf(session.getOtherPlayerItems(viewerUuid).size()))));
        infoLore.add("");
        infoLore.add(legacy("confirm_check_carefully"));
        
        ItemStack infoItem = createItem(Material.PAPER, legacy("confirm_info_title"), infoLore);
        slots[INFO_SLOT] = infoItem;
        
        // Display your items (3 slots)
        displayItems(session.getPlayerItems(viewerUuid), YOUR_ITEMS_START, YOUR_MORE_ITEMS_SLOT, legacy("gui_your_items"), true);
        
        // Display their items (3 slots)
        displayItems(session.getOtherPlayerItems(viewerUuid), THEIR_ITEMS_START, THEIR_MORE_ITEMS_SLOT,
                legacy("gui_their_items"), false);
        
        // Money display
        ItemStack yourMoneyItem = createItem(Material.GOLD_INGOT, 
            legacy("confirm_your_money"),
            Arrays.asList(
                legacy("confirm_amount", arg("amount", String.format("%.2f", yourMoney))),
                taxRate > 0 ? legacy("confirm_other_receives_after_tax", arg("amount", String.format("%.2f", theyReceive))) : ""
            ));
        slots[YOUR_MONEY_SLOT] = yourMoneyItem;
        
        ItemStack theirMoneyItem = createItem(Material.GOLD_INGOT,
            legacy("confirm_their_money"),
            Arrays.asList(
                legacy("confirm_amount", arg("amount", String.format("%.2f", theirMoney))),
                taxRate > 0 ? legacy("confirm_you_receive_amount", arg("amount", String.format("%.2f", youReceive))) : ""
            ));
        slots[THEIR_MONEY_SLOT] = theirMoneyItem;
        
        // Exp display
        ItemStack yourExpItem = createItem(Material.EXPERIENCE_BOTTLE,
            legacy("confirm_your_exp"),
            Arrays.asList(
                legacy("confirm_exp_amount", arg("amount", String.valueOf(yourExp))),
                expTaxRate > 0 ? legacy("confirm_other_receives_after_tax", arg("amount", String.valueOf(yourExp - TradeService.experienceTax(yourExp, expTaxRate)))) : ""
            ));
        slots[YOUR_EXP_SLOT] = yourExpItem;
        
        ItemStack theirExpItem = createItem(Material.EXPERIENCE_BOTTLE,
            legacy("confirm_their_exp"),
            Arrays.asList(
                legacy("confirm_exp_amount", arg("amount", String.valueOf(theirExp))),
                expTaxRate > 0 ? legacy("confirm_you_receive_amount", arg("amount", String.valueOf(theirExp - TradeService.experienceTax(theirExp, expTaxRate)))) : ""
            ));
        slots[THEIR_EXP_SLOT] = theirExpItem;
        
        // Confirm button
        ItemStack confirmBtn = createItem(Material.LIME_CONCRETE,
            legacy("confirm_button"),
            Arrays.asList(
                legacy("confirm_button_lore"),
                "",
                legacy("confirm_button_warning")
            ));
        slots[CONFIRM_SLOT] = confirmBtn;
        
        // Cancel button
        ItemStack cancelBtn = createItem(Material.RED_CONCRETE,
            legacy("confirm_back_button"),
            Arrays.asList(
                legacy("confirm_back_lore"),
                "",
                legacy("confirm_back_note")
            ));
        slots[CANCEL_SLOT] = cancelBtn;
    }
    
    /**
     * Shows up to three of a side's items from {@code startSlot}, and, when the side offers more,
     * the "N more items" indicator in {@code moreSlot} -- a slot of its own, so all three previews
     * stay visible (UltiKits/UltiTrade#22).
     */
    private void displayItems(Map<Integer, ItemStack> items, int startSlot, int moreSlot, String emptyName,
                              boolean markItems) {
        int displaySlots = 3;
        List<ItemStack> itemList = new ArrayList<>(items.values());
        
        for (int i = 0; i < displaySlots; i++) {
            if (i < itemList.size()) {
                ItemStack item = itemList.get(i).clone();
                // Add info to lore
                ItemMeta meta = item.getItemMeta();
                if (markItems && meta != null) {
                    List<String> lore = meta.hasLore() ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
                    lore.add("");
                    lore.add(legacy("confirm_item_marker"));
                    // The marker lives on this copy's lore only once it is set back on the meta
                    // (UltiKits/UltiTrade#43).
                    meta.setLore(lore);
                    item.setItemMeta(meta);
                }
                slots[startSlot + i] = item;
            } else {
                ItemStack empty = createItem(Material.LIGHT_GRAY_STAINED_GLASS_PANE, emptyName);
                slots[startSlot + i] = empty;
            }
        }
        
        // If more than 3 items, show count
        if (itemList.size() > displaySlots) {
            ItemStack moreItem = createItem(Material.CHEST,
                legacy("confirm_more_items", arg("count", String.valueOf(itemList.size() - displaySlots))),
                Arrays.asList(legacy("confirm_more_items_lore")));
            slots[moreSlot] = moreItem;
        }
    }
    
    private ItemStack createItem(Material material, String name, List<String> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            if (lore != null && !lore.isEmpty()) {
                // Filter out empty strings
                List<String> filteredLore = new ArrayList<>();
                for (String line : lore) {
                    if (line != null && !line.isEmpty()) {
                        filteredLore.add(line);
                    }
                }
                meta.setLore(filteredLore);
            }
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            item.setItemMeta(meta);
        }
        return item;
    }
    
    /**
     * Create an item with name only.
     */
    private ItemStack createItem(Material material, String name) {
        return createItem(material, name, null);
    }
    
    public ItemStack item(int slot) {
        return slots[slot];
    }

    ItemStack[] contents() {
        return slots.clone();
    }

    private String legacy(String key, Arg... args) {
        return tradeService.getText().legacy(viewer, key, args);
    }
}
