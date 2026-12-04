package com.ultikits.plugins.trade.gui;

import com.ultikits.ultitools.item.ItemSpec;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.Inventory;
import org.bukkit.persistence.PersistentDataType;

import java.util.UUID;

final class TradeWindowIdentity {
    private final NamespacedKey marker;
    private final int size;
    private final int slot;
    private final String generation = UUID.randomUUID().toString();
    private Inventory opened;

    TradeWindowIdentity(String key, int size, int slot) {
        marker = new NamespacedKey("ultitrade", key);
        this.size = size;
        this.slot = slot;
    }

    ItemSpec.Builder mark(ItemSpec.Builder icon) {
        return icon.marker(marker, PersistentDataType.STRING, generation);
    }

    void observeOpen(Inventory inventory) {
        if (opened == null && marked(inventory)) {
            opened = inventory;
        }
    }

    boolean wasOpened() {
        return opened != null;
    }

    boolean isOpenedInventory(Inventory inventory) {
        return opened != null && opened.equals(inventory) && marked(inventory);
    }

    private boolean marked(Inventory inventory) {
        if (inventory.getSize() != size) {
            return false;
        }
        var item = inventory.getItem(slot);
        return item != null && item.hasItemMeta()
                && generation.equals(item.getItemMeta().getPersistentDataContainer().get(marker, PersistentDataType.STRING));
    }
}
