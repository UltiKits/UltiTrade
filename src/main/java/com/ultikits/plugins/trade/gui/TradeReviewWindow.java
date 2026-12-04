package com.ultikits.plugins.trade.gui;

import static com.ultikits.plugins.trade.text.TradeText.arg;

import com.ultikits.plugins.trade.entity.TradeSession;
import com.ultikits.plugins.trade.service.TradeService;
import com.ultikits.ultitools.item.ItemSpec;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.BindingMode;
import com.ultikits.ultitools.ui.ContainerSpec;
import com.ultikits.ultitools.ui.Grid;
import com.ultikits.ultitools.ui.GridAction;
import com.ultikits.ultitools.ui.GridItem;
import com.ultikits.ultitools.ui.GridSession;
import com.ultikits.ultitools.ui.GridSlot;
import com.ultikits.ultitools.ui.UiService;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.Arrays;

public final class TradeReviewWindow {
    private final TradeWindowIdentity identity = new TradeWindowIdentity("review-view", TradeConfirmPage.SIZE,
            TradeConfirmPage.INFO_SLOT);
    private final TradeSession trade;
    private final Player viewer;
    private GridSession view;
    private InventoryCloseEvent.Reason closed;

    public TradeReviewWindow(TradeSession trade, Player viewer) {
        this.trade = trade;
        this.viewer = viewer;
    }

    public GridSession show(UiService ui, TradeService trades, GridAction confirm, GridAction back) {
        var page = new TradeConfirmPage(trades, trade, viewer);
        var snapshot = page.contents();
        var display = ui.container(ContainerSpec.template(TradeConfirmPage.SIZE)
                .baseline(Arrays.asList(snapshot)).endWhenUnviewed(true).build());
        var other = Bukkit.getPlayer(trade.getOtherPlayer(viewer.getUniqueId()));
        var title = trades.getText().text("confirm_title", arg("player", other == null ? "???" : other.getName()));
        var grid = Grid.builder(title, TradeConfirmPage.ROWS);
        for (int slot = 0; slot < snapshot.length; slot++) {
            var position = GridSlot.ofIndex(slot);
            switch (slot) {
                case TradeConfirmPage.INFO_SLOT -> grid.set(position, GridItem.of(identity.mark(icon(snapshot[slot])).build()));
                case TradeConfirmPage.CONFIRM_SLOT -> grid.set(position, GridItem.of(icon(snapshot[slot]).build(), confirm));
                case TradeConfirmPage.CANCEL_SLOT -> grid.set(position, GridItem.of(icon(snapshot[slot]).build(), back));
                default -> grid.bind(position, display, slot, BindingMode.VIEW);
            }
        }
        try {
            view = ui.show(viewer, grid.build());
            return view;
        } catch (RuntimeException failure) {
            display.end();
            throw failure;
        }
    }

    public void observeOpen(Inventory inventory) {
        identity.observeOpen(inventory);
    }

    public void observeClose(InventoryCloseEvent event) {
        if (identity.isOpenedInventory(event.getInventory())) {
            closed = event.getReason();
        }
    }

    public boolean wasOpened() {
        return identity.wasOpened();
    }

    public boolean isOpenedInventory(Inventory inventory) {
        return identity.isOpenedInventory(inventory);
    }

    public boolean escaped() {
        return closed == InventoryCloseEvent.Reason.PLAYER;
    }

    public TradeSession trade() {
        return trade;
    }

    public GridSession view() {
        return view;
    }

    static ItemSpec.Builder icon(ItemStack item) {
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
