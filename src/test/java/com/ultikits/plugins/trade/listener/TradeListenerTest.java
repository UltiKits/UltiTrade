package com.ultikits.plugins.trade.listener;

import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.config.TradeConfig;
import com.ultikits.plugins.trade.service.TradeService;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.junit.jupiter.api.*;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("TradeListener Tests")
class TradeListenerTest {

    private TradeListener listener;
    private TradeService tradeService;
    private TradeConfig config;
    private Player player1;
    private Player player2;
    private UUID uuid1;
    private UUID uuid2;

    @BeforeEach
    void setUp() throws Exception {
        UltiTradeTestHelper.setUp();

        tradeService = mock(TradeService.class);
        com.ultikits.plugins.trade.i18n.TradeSeams.speak(tradeService, "zh");
        config = UltiTradeTestHelper.createDefaultConfig();

        listener = new TradeListener();
        UltiTradeTestHelper.setField(listener, "tradeService", tradeService);
        UltiTradeTestHelper.setField(listener, "config", config);

        uuid1 = UUID.randomUUID();
        uuid2 = UUID.randomUUID();
        player1 = UltiTradeTestHelper.createMockPlayer("Player1", uuid1);
        player2 = UltiTradeTestHelper.createMockPlayer("Player2", uuid2);
    }

    @AfterEach
    void tearDown() throws Exception {
        UltiTradeTestHelper.tearDown();
    }

    @Nested
    @DisplayName("Shift+Right-Click Trading")
    class ShiftRightClickTrading {

        @Test
        @DisplayName("Should send trade request on shift+right-click")
        void shiftRightClickSendRequest() {
            when(config.isEnableShiftClick()).thenReturn(true);
            when(player1.isSneaking()).thenReturn(true);
            when(player1.hasPermission("ultitrade.use")).thenReturn(true);

            PlayerInteractEntityEvent event = mock(PlayerInteractEntityEvent.class);
            when(event.getPlayer()).thenReturn(player1);
            when(event.getRightClicked()).thenReturn(player2);
            when(event.getHand()).thenReturn(EquipmentSlot.HAND);

            listener.onPlayerInteractEntity(event);

            verify(event).setCancelled(true);
            verify(tradeService).sendRequest(player1, player2);
        }

        @Test
        @DisplayName("Should not trigger if shift-click disabled")
        void shiftClickDisabled() {
            when(config.isEnableShiftClick()).thenReturn(false);

            PlayerInteractEntityEvent event = mock(PlayerInteractEntityEvent.class);
            when(event.getPlayer()).thenReturn(player1);

            listener.onPlayerInteractEntity(event);

            verify(tradeService, never()).sendRequest(any(), any());
        }

        @Test
        @DisplayName("Should not trigger if not sneaking")
        void notSneaking() {
            when(config.isEnableShiftClick()).thenReturn(true);
            when(player1.isSneaking()).thenReturn(false);

            PlayerInteractEntityEvent event = mock(PlayerInteractEntityEvent.class);
            when(event.getPlayer()).thenReturn(player1);
            when(event.getRightClicked()).thenReturn(player2);
            when(event.getHand()).thenReturn(EquipmentSlot.HAND);

            listener.onPlayerInteractEntity(event);

            verify(tradeService, never()).sendRequest(any(), any());
        }

        @Test
        @DisplayName("Should not trigger if not main hand")
        void notMainHand() {
            when(config.isEnableShiftClick()).thenReturn(true);

            PlayerInteractEntityEvent event = mock(PlayerInteractEntityEvent.class);
            when(event.getHand()).thenReturn(EquipmentSlot.OFF_HAND);

            listener.onPlayerInteractEntity(event);

            verify(tradeService, never()).sendRequest(any(), any());
        }

        @Test
        @DisplayName("Should not trigger if no permission")
        void noPermission() {
            when(config.isEnableShiftClick()).thenReturn(true);
            when(player1.isSneaking()).thenReturn(true);
            when(player1.hasPermission("ultitrade.use")).thenReturn(false);

            PlayerInteractEntityEvent event = mock(PlayerInteractEntityEvent.class);
            when(event.getPlayer()).thenReturn(player1);
            when(event.getRightClicked()).thenReturn(player2);
            when(event.getHand()).thenReturn(EquipmentSlot.HAND);

            listener.onPlayerInteractEntity(event);

            verify(tradeService, never()).sendRequest(any(), any());
        }

        @Test
        @DisplayName("Should not trigger for self-trade")
        void selfTrade() {
            when(config.isEnableShiftClick()).thenReturn(true);
            when(player1.isSneaking()).thenReturn(true);

            PlayerInteractEntityEvent event = mock(PlayerInteractEntityEvent.class);
            when(event.getPlayer()).thenReturn(player1);
            when(event.getRightClicked()).thenReturn(player1);
            when(event.getHand()).thenReturn(EquipmentSlot.HAND);

            listener.onPlayerInteractEntity(event);

            verify(tradeService, never()).sendRequest(any(), any());
        }

        @Test
        @DisplayName("Should not trigger if right-clicked entity is not a Player")
        void nonPlayerEntity() {
            when(config.isEnableShiftClick()).thenReturn(true);
            when(player1.isSneaking()).thenReturn(true);

            Entity entity = mock(Entity.class); // Not a Player
            PlayerInteractEntityEvent event = mock(PlayerInteractEntityEvent.class);
            when(event.getPlayer()).thenReturn(player1);
            when(event.getRightClicked()).thenReturn(entity);
            when(event.getHand()).thenReturn(EquipmentSlot.HAND);

            listener.onPlayerInteractEntity(event);

            verify(tradeService, never()).sendRequest(any(), any());
        }
    }

    @Nested
    @DisplayName("Player Quit Handling")
    class PlayerQuitHandling {

        @Test
        @DisplayName("Should cancel trade on quit")
        void cancelTradeOnQuit() {
            when(tradeService.isTrading(uuid1)).thenReturn(true);

            PlayerQuitEvent event = new PlayerQuitEvent(player1, "Quit message");

            listener.onPlayerQuit(event);

            verify(tradeService).cancelTradeOnQuit(player1);
        }

        @Test
        @DisplayName("Should not cancel if not trading")
        void noTradeOnQuit() {
            when(tradeService.isTrading(uuid1)).thenReturn(false);

            PlayerQuitEvent event = new PlayerQuitEvent(player1, "Quit message");

            listener.onPlayerQuit(event);

            verify(tradeService, never()).cancelTradeOnQuit(any());
        }

    }
}
