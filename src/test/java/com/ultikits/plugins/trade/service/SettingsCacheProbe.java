package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.entity.PlayerTradeSettings;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Looks into what a {@link TradeLogService} holds for the players on its server. */
final class SettingsCacheProbe {

    private SettingsCacheProbe() {
    }

    /** The stored rows held; a player without a stored row, or not read yet, is left out. */
    static Map<UUID, PlayerTradeSettings> rows(TradeLogService service) throws Exception {
        Object noRow = UltiTradeTestHelper.getField(service, "NO_ROW");
        Map<UUID, PlayerTradeSettings> rows = new HashMap<>();
        for (Map.Entry<UUID, ?> entry : UltiTradeTestHelper.<Map<UUID, ?>>getField(service, "here").entrySet()) {
            PlayerTradeSettings row = UltiTradeTestHelper.getField(entry.getValue(), "row");
            if (row != null && row != noRow) {
                rows.put(entry.getKey(), row);
            }
        }
        return rows;
    }
}
