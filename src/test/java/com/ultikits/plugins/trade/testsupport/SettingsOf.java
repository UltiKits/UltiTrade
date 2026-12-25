package com.ultikits.plugins.trade.testsupport;

import com.ultikits.plugins.trade.entity.PlayerTradeSettings;
import com.ultikits.plugins.trade.service.TradeLogService;
import org.bukkit.entity.Player;
import org.mockbukkit.mockbukkit.ServerMock;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Settings for a mocked log service to answer with, and the wait for those a real one reads in the background. */
public final class SettingsOf {

    private SettingsOf() {
    }

    public static PlayerTradeSettings trading(boolean enabled) {
        PlayerTradeSettings settings = new PlayerTradeSettings();
        settings.setTradeEnabled(enabled);
        return settings;
    }

    public static PlayerTradeSettings blocking(UUID blocked) {
        PlayerTradeSettings settings = new PlayerTradeSettings();
        settings.blockPlayer(blocked.toString());
        return settings;
    }

    /** Run server ticks until {@code service} knows the settings of every player. */
    public static void awaitRead(ServerMock server, TradeLogService service, Player... players)
            throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        for (Player player : players) {
            while (service.currentSettings(player.getUniqueId()) == null) {
                assertThat(System.nanoTime() - deadline).as("the settings are read in the background").isNegative();
                server.getScheduler().performOneTick();
                Thread.sleep(10);
            }
        }
    }
}
