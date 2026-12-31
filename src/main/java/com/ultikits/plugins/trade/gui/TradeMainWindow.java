package com.ultikits.plugins.trade.gui;

import static com.ultikits.plugins.trade.text.TradeText.arg;

import com.ultikits.plugins.trade.entity.TradeSession;
import com.ultikits.plugins.trade.service.TradeService;
import com.ultikits.ultitools.item.ItemSpec;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.Grid;
import com.ultikits.ultitools.ui.GridAction;
import com.ultikits.ultitools.ui.GridItem;
import com.ultikits.ultitools.ui.GridSession;
import com.ultikits.ultitools.ui.GridSlot;
import com.ultikits.ultitools.ui.UiService;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.Map;

public final class TradeMainWindow {
    private static final int IDENTITY_SLOT = TradeGUI.SEPARATOR_SLOTS[0];

    private final TradeWindowIdentity identity = new TradeWindowIdentity("trade-view", TradeGUI.SIZE, IDENTITY_SLOT);
    private final Player viewer;
    private final TradeSession trade;
    private final TradeService trades;
    private final TradeGUI controls;
    private final TradeEscrow escrow;
    private final Text title;
    private GridSession view;
    private int displayedSeconds;

    public TradeMainWindow(TradeService trades, TradeSession trade, Player viewer, TradeEscrow escrow, Text title) {
        this.viewer = viewer;
        this.trade = trade;
        this.trades = trades;
        this.escrow = escrow;
        this.title = title;
        controls = new TradeGUI(trades, trade, viewer);
    }

    public GridSession open(UiService ui) {
        view = ui.show(viewer, grid());
        return view;
    }

    public void redraw() {
        if (view != null && view.isOpen()) {
            controls.updateControls();
            view.update(grid());
        }
    }

    public void refreshCountdown() {
        if (displayedSeconds != trade.confirmationSecondsRemaining()) {
            redraw();
        }
    }

    public GridSession view() {
        return view;
    }

    public void observeOpen(Inventory inventory) {
        identity.observeOpen(inventory);
    }

    public boolean wasOpened() {
        return identity.wasOpened();
    }

    public boolean isOpenedInventory(Inventory inventory) {
        return identity.isOpenedInventory(inventory);
    }

    private Grid grid() {
        var builder = escrow.bind(Grid.builder(title, 6), viewer.getUniqueId());
        var offer = trade.offerConfirmation();
        displayedSeconds = offer.secondsRemaining();
        Map<Integer, GridAction> actions = Map.of(
                TradeGUI.YOUR_MONEY_SLOT, click -> trades.openTradeAmount(click, trade, offer, true),
                TradeGUI.YOUR_EXP_SLOT, click -> trades.openTradeAmount(click, trade, offer, false),
                TradeGUI.CANCEL_SLOT, click -> trades.cancelFromTradeView(click, trade),
                TradeGUI.CONFIRM_SLOT, click -> trades.confirmFromTradeView(click, trade, offer));
        for (int slot = 0; slot < TradeGUI.SIZE; slot++) {
            var item = controls.item(slot);
            if (item == null || item.getType().isAir()) {
                continue;
            }
            var position = GridSlot.ofIndex(slot);
            if (slot == TradeGUI.CONFIRM_SLOT && displayedSeconds > 0) {
                var locked = ItemSpec.builder(Material.GRAY_CONCRETE).name(trades.getText().text("gui_confirm_countdown",
                        arg("seconds", displayedSeconds))).build();
                builder.set(position, GridItem.of(locked));
            } else if (slot == IDENTITY_SLOT) {
                builder.set(position, GridItem.of(identity.mark(icon(item)).build()));
            } else {
                var icon = icon(item).build();
                var action = actions.get(slot);
                builder.set(position, action == null ? GridItem.of(icon) : GridItem.of(icon, action));
            }
        }
        return builder.build();
    }

    private static ItemSpec.Builder icon(ItemStack item) {
        var icon = ItemSpec.builder(item.getType());
        var meta = item.getItemMeta();
        if (meta.displayName() != null) {
            icon.name(Text.literal(meta.displayName()));
        }
        if (meta.lore() != null) {
            icon.lore(meta.lore().stream().map(Text::literal).toList());
        }
        return icon;
    }
}
