package com.ultikits.plugins.trade.gui;

import static com.ultikits.plugins.trade.text.TradeText.arg;

import com.ultikits.plugins.trade.entity.TradeSession;
import com.ultikits.plugins.trade.service.TradeService;

import com.ultikits.ultitools.text.Arg;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.*;

/**
 * Main trade window controls and layout.
 *
 * @author wisdomme
 * @version 2.0.0
 */
public final class TradeGUI {
    
    private final TradeService tradeService;
    private final TradeSession session;
    private final Player viewer;
    private final ItemStack[] slots = new ItemStack[SIZE];
    
    // GUI layout constants
    // Left side (0-3 columns): Your items (slots 0-3, 9-12, 18-21, 27-30)
    // Middle (column 4): Separator and buttons
    // Right side (5-8 columns): Their items (slots 5-8, 14-17, 23-26, 32-35)
    // Bottom row: Status and confirm button
    
    public static final int SIZE = 54;

    public static final int[] YOUR_SLOTS = {0, 1, 2, 3, 9, 10, 11, 12, 18, 19, 20, 21, 27, 28, 29, 30};
    public static final int[] THEIR_SLOTS = {5, 6, 7, 8, 14, 15, 16, 17, 23, 24, 25, 26, 32, 33, 34, 35};
    public static final int[] SEPARATOR_SLOTS = {4, 13, 22, 31, 40};
    public static final int SUMMARY_SLOT = 49;
    public static final int CONFIRM_SLOT = 53;
    public static final int CANCEL_SLOT = 45;
    public static final int YOUR_MONEY_SLOT = 36;
    public static final int THEIR_MONEY_SLOT = 44;
    public static final int YOUR_EXP_SLOT = 37;
    public static final int THEIR_EXP_SLOT = 43;
    public static final int YOUR_STATUS_SLOT = 39;
    public static final int THEIR_STATUS_SLOT = 41;
    
    public TradeGUI(TradeService tradeService, TradeSession session, Player viewer) {
        this.tradeService = tradeService;
        this.session = session;
        this.viewer = viewer;
        initializeGUI();
        updateControls();
    }

    private void initializeGUI() {
        ItemStack separator = createItem(Material.BLACK_STAINED_GLASS_PANE, " ");
        for (int slot : SEPARATOR_SLOTS) {
            slots[slot] = separator;
        }

        ItemStack bottomFiller = createItem(Material.GRAY_STAINED_GLASS_PANE, " ");
        slots[38] = slots[42] = bottomFiller;
        for (int i = 45; i < 54; i++) {
            slots[i] = bottomFiller;
        }
    }

    void updateControls() {
        updateMoneyDisplay();
        updateExpDisplay();
        updateStatusDisplay();
        updateConfirmButton();
        updateCancelButton();
        List<String> summary = new ArrayList<>();
        UUID me = viewer.getUniqueId();
        summarize(summary, me, YOUR_STATUS_SLOT);
        summarize(summary, session.getOtherPlayer(me), THEIR_STATUS_SLOT);
        slots[SUMMARY_SLOT] = createItem(Material.PAPER, legacy("confirm_info_title"), summary.toArray(String[]::new));
    }

    private void summarize(List<String> lines, UUID owner, int status) {
        lines.add(white(session.getPlayerName(owner)) + " · " + slots[status].getItemMeta().getDisplayName());
        lines.add(legacy("confirm_items_line", arg("count", session.getPlayerItems(owner).size())));
        if (tradeService.hasEconomy()) {
            double amount = session.getPlayerMoney(owner);
            lines.add(legacy("confirm_money_line", arg("amount", formatMoney(amount))));
            lines.add(legacy("confirm_tax_line", arg("amount", formatMoney(amount * tradeService.getConfig().getTradeTax()))));
        }
        if (tradeService.getConfig().isEnableExpTrade()) {
            int exp = session.getPlayerExp(owner);
            lines.add(legacy("confirm_exp_line", arg("amount", exp)));
            lines.add(legacy("confirm_tax_line", arg("amount", TradeService.experienceTax(exp, tradeService.getConfig().getExpTaxRate()))));
        }
    }

    private void updateMoneyDisplay() {
        UUID viewerUuid = viewer.getUniqueId();
        
        if (tradeService.hasEconomy()) {
            double yourMoney = session.getPlayerMoney(viewerUuid);
            double theirMoney = session.getOtherPlayerMoney(viewerUuid);
            
            // Calculate tax
            double taxRate = tradeService.getConfig().getTradeTax();
            double yourTax = yourMoney * taxRate;
            double theirReceive = TradeService.netMoney(yourMoney, taxRate);
            
            List<String> yourLore = new ArrayList<>();
            yourLore.add(legacy("gui_money_click"));
            if (taxRate > 0 && yourMoney > 0) {
                yourLore.add(legacy("gui_tax_rate", arg("rate", String.format("%.1f%%", taxRate * 100))));
                yourLore.add(legacy("gui_tax", arg("amount", formatMoney(yourTax))));
                yourLore.add(legacy("gui_other_receives", arg("amount", formatMoney(theirReceive))));
            }
            
            ItemStack yourMoneyItem = createItem(Material.GOLD_NUGGET, 
                legacy("gui_your_money") + ": " + white(formatMoney(yourMoney)),
                yourLore.toArray(new String[0]));
            slots[YOUR_MONEY_SLOT] = yourMoneyItem;
            
            double theirTax = theirMoney * taxRate;
            ItemStack theirMoneyItem = createItem(Material.GOLD_NUGGET,
                legacy("gui_their_money") + ": " + white(formatMoney(theirMoney)),
                taxRate > 0 && theirMoney > 0
                    ? incomingTaxLore(formatMoney(theirTax), formatMoney(theirMoney - theirTax))
                    : new String[0]);
            slots[THEIR_MONEY_SLOT] = theirMoneyItem;
        } else {
            ItemStack disabled = createItem(Material.BARRIER, legacy("gui_money_disabled"));
            slots[YOUR_MONEY_SLOT] = disabled;
            slots[THEIR_MONEY_SLOT] = disabled;
        }
    }
    
    /**
     * Update experience display.
     */
    private void updateExpDisplay() {
        UUID viewerUuid = viewer.getUniqueId();
        
        if (tradeService.getConfig().isEnableExpTrade()) {
            int yourExp = session.getPlayerExp(viewerUuid);
            int theirExp = session.getOtherPlayerExp(viewerUuid);
            int totalExp = tradeService.getTotalExperience(viewer);
            
            // Calculate tax
            double taxRate = tradeService.getConfig().getExpTaxRate();
            int yourTax = TradeService.experienceTax(yourExp, taxRate);
            int theirReceive = yourExp - yourTax;
            
            List<String> yourLore = new ArrayList<>();
            yourLore.add(legacy("gui_exp_click"));
            // A capped total is not the player's total: show why experience cannot be offered (UltiKits/UltiTrade#65, F1)
            yourLore.add(TradeService.isExperienceTotalReadable(viewer)
                ? legacy("gui_your_total_exp", arg("amount", String.valueOf(totalExp)))
                : legacy("exp_total_unreadable"));
            if (taxRate > 0 && yourExp > 0) {
                yourLore.add(legacy("gui_tax_rate", arg("rate", String.format("%.1f%%", taxRate * 100))));
                yourLore.add(legacy("gui_tax", arg("amount", String.valueOf(yourTax))));
                yourLore.add(legacy("gui_other_receives", arg("amount", String.valueOf(theirReceive))));
            }
            
            ItemStack yourExpItem = createItem(Material.EXPERIENCE_BOTTLE, 
                legacy("gui_your_exp") + ": " + white(yourExp),
                yourLore.toArray(new String[0]));
            slots[YOUR_EXP_SLOT] = yourExpItem;
            
            int theirTax = TradeService.experienceTax(theirExp, taxRate);
            ItemStack theirExpItem = createItem(Material.EXPERIENCE_BOTTLE,
                legacy("gui_their_exp") + ": " + white(theirExp),
                taxRate > 0 && theirExp > 0
                    ? incomingTaxLore(String.valueOf(theirTax), String.valueOf(theirExp - theirTax))
                    : new String[0]);
            slots[THEIR_EXP_SLOT] = theirExpItem;
        } else {
            ItemStack disabled = createItem(Material.BARRIER, legacy("gui_exp_disabled"));
            slots[YOUR_EXP_SLOT] = disabled;
            slots[THEIR_EXP_SLOT] = disabled;
        }
    }
    
    /**
     * Update status display.
     */
    private void updateStatusDisplay() {
        UUID viewerUuid = viewer.getUniqueId();
        
        boolean yourConfirmed = session.isConfirmed(viewerUuid);
        boolean theirConfirmed = session.isConfirmed(session.getOtherPlayer(viewerUuid));
        
        ItemStack yourStatus = createItem(
            yourConfirmed ? Material.WRITTEN_BOOK : Material.CLOCK,
            yourConfirmed
                ? legacy("gui_status_self_confirmed")
                : legacy("gui_status_self_pending")
        );
        slots[YOUR_STATUS_SLOT] = yourStatus;
        
        ItemStack theirStatus = createItem(
            theirConfirmed ? Material.WRITTEN_BOOK : Material.CLOCK,
            theirConfirmed
                ? legacy("gui_status_other_confirmed")
                : legacy("gui_status_other_pending")
        );
        slots[THEIR_STATUS_SLOT] = theirStatus;
    }
    
    /**
     * Update confirm button.
     */
    private void updateConfirmButton() {
        boolean confirmed = session.isConfirmed(viewer.getUniqueId());
        
        ItemStack confirmBtn = createItem(
            confirmed ? Material.ARROW : Material.EMERALD,
            confirmed ? legacy("gui_unconfirm") : legacy("gui_confirm"),
            confirmed ? legacy("gui_confirm_locked") : legacy("gui_confirm_hint")
        );
        slots[CONFIRM_SLOT] = confirmBtn;
    }

    private void updateCancelButton() {
        ItemStack cancelBtn = createItem(Material.BARRIER, legacy("gui_cancel"));
        slots[CANCEL_SLOT] = cancelBtn;
    }

    static String formatMoney(double amount) {
        return String.format(Locale.ROOT, "%.2f", amount);
    }

    private String[] incomingTaxLore(String tax, String received) {
        return new String[] {
            legacy("gui_tax", arg("amount", tax)),
            legacy("confirm_you_receive_amount", arg("amount", received))
        };
    }

    private String legacy(String key, Arg... args) {
        return tradeService.getText().legacy(viewer, key, args);
    }

    private static String white(Object value) {
        return LegacyComponentSerializer.legacySection().serialize(Component.text(String.valueOf(value), NamedTextColor.WHITE));
    }

    /**
     * Create an item with name and lore.
     */
    private ItemStack createItem(Material material, String name, String... lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            if (lore.length > 0) {
                meta.setLore(Arrays.asList(lore));
            }
            item.setItemMeta(meta);
        }
        return item;
    }
    
    public ItemStack item(int slot) {
        return slots[slot];
    }
}
