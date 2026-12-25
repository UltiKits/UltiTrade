package com.ultikits.plugins.trade.commands;

import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.i18n.CatalogueText;
import com.ultikits.plugins.trade.service.TradeLogService;
import com.ultikits.plugins.trade.service.TradeService;
import com.ultikits.ultitools.annotations.command.CmdMapping;
import com.ultikits.ultitools.annotations.command.CmdTarget;

import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The operator command for hand-overs a crash left held (maintainer decision of 2026-10-04, "UltiTrade
 * pending-return crash reconciliation"; UltiKits/UltiTrade#55): {@code /trade pending list},
 * {@code /trade pending redeliver <id>}, {@code /trade pending return <id>}, {@code /trade pending void <id>}.
 */
@DisplayName("/trade pending: list and resolve held hand-overs (UltiTrade#55)")
class TradePendingCommandTest {

    private TradeService tradeService;
    private TradeCommand command;
    private CommandSender console;

    @BeforeEach
    void setUp() throws Exception {
        UltiTradeTestHelper.setUp();
        com.ultikits.plugins.trade.i18n.CatalogueText.install(UltiTradeTestHelper.getMockPlugin(), "en");
        tradeService = mock(TradeService.class);
        command = new TradeCommand(com.ultikits.plugins.trade.i18n.CatalogueText.renderer("en"), tradeService, mock(TradeLogService.class));
        console = mock(CommandSender.class);
        when(console.getName()).thenReturn("CONSOLE");
    }

    @AfterEach
    void tearDown() throws Exception {
        UltiTradeTestHelper.tearDown();
    }

    private List<String> sent() {
        ArgumentCaptor<String> lines = ArgumentCaptor.forClass(String.class);
        verify(console, atLeastOnce()).sendMessage(lines.capture());
        return lines.getAllValues();
    }

    @Test
    @DisplayName("list names each held row: id, player name and UUID, items, claim time and server")
    void listNamesEveryField() {
        when(tradeService.heldClaims(org.mockito.ArgumentMatchers.any())).thenReturn(Collections.singletonList(new TradeService.HeldClaim(
                "row-1", "11111111-1111-1111-1111-111111111111", "Away", "DIAMOND x10, EMERALD x1",
                1759550400000L, "server-a")));

        command.pendingList(console);

        String all = String.join("\n", sent());
        assertThat(all).contains("row-1", "Away", "11111111-1111-1111-1111-111111111111", "DIAMOND x10, EMERALD x1",
                "server-a", "2025");
    }

    @Test
    @DisplayName("an interrupted payout also names the other trader and what both agreed to pay (UltiTrade#157)")
    void listNamesTheAgreedPayment() {
        when(tradeService.heldClaims(org.mockito.ArgumentMatchers.any())).thenReturn(List.of(new TradeService.HeldClaim(
                "row-1", "11111111-1111-1111-1111-111111111111", "Buyer", "DIAMOND x10", 1759550400000L, "server-a",
                new com.ultikits.plugins.trade.service.TradeTerms("22222222-2222-2222-2222-222222222222", "Seller",
                        12345678.9, 30, 0, 4))));

        command.pendingList(console);

        assertThat(String.join("\n", sent()).replaceAll("§.", ""))
                .contains("Buyer pays: 12345678.9 money, 30 experience.")
                .contains("Other trader Seller (22222222-2222-2222-2222-222222222222) pays: 0.0 money, 4 experience.");
    }

    @Test
    @DisplayName("list with nothing held says so")
    void listEmpty() {
        when(tradeService.heldClaims(org.mockito.ArgumentMatchers.any())).thenReturn(Collections.emptyList());

        command.pendingList(console);

        assertThat(String.join("\n", sent())).contains("No").doesNotContain("row-");
    }

    @Test
    @DisplayName("redeliver and void resolve the row by id and report the outcome")
    void resolveReportsTheOutcome() {
        when(tradeService.redeliverHeld("row-1")).thenReturn(TradeService.HeldResolution.DONE);
        when(tradeService.voidHeld("row-2")).thenReturn(TradeService.HeldResolution.NOT_HELD);

        command.pendingRedeliver(console, "row-1");
        command.pendingVoid(console, "row-2");

        verify(tradeService).redeliverHeld("row-1");
        verify(tradeService).voidHeld("row-2");
        List<String> lines = sent();
        assertThat(lines.get(0)).contains("row-1").contains("next join");
        assertThat(lines.get(1)).contains("row-2").contains("not held");
    }

    @Test
    @DisplayName("list tells for an interrupted settlement who offered the items, who is to receive them and what to do (UltiTrade#173)")
    void listTellsWhatToDoWithAnInterruptedSettlement() {
        when(tradeService.heldClaims(org.mockito.ArgumentMatchers.any())).thenReturn(List.of(new TradeService.HeldClaim(
                "row-1", "11111111-1111-1111-1111-111111111111", "Buyer", "DIAMOND x10", 1759550400000L, "server-a",
                null, "22222222-2222-2222-2222-222222222222", "Seller"),
                new TradeService.HeldClaim("row-2", "33333333-3333-3333-3333-333333333333", "Other", "DIRT x1",
                        1759550400000L, "server-a")));

        command.pendingList(console);

        List<String> lines = sent().stream().map(line -> line.replaceAll("§.", "")).toList();
        assertThat(lines).hasSize(5);
        assertThat(lines.get(2)).contains("Offered by Seller (22222222-2222-2222-2222-222222222222)",
                "recipient of the entry: Buyer (11111111-1111-1111-1111-111111111111)", "balances and inventories");
        assertThat(lines.get(3)).contains("/trade pending redeliver row-1 gives the items to Buyer",
                "/trade pending return row-1 gives them back to Seller", "/trade pending void row-1");
        assertThat(lines.get(4)).startsWith("row-2 Other");
    }

    @Test
    @DisplayName("return reports the outcome and why an entry was refused")
    void returnReportsTheOutcome() {
        when(tradeService.returnHeld("row-1")).thenReturn(TradeService.HeldResolution.DONE);
        when(tradeService.returnHeld("row-2")).thenReturn(TradeService.HeldResolution.NOT_HELD);
        when(tradeService.returnHeld("row-3")).thenReturn(TradeService.HeldResolution.NOT_SETTLEMENT);
        when(tradeService.returnHeld("row-4")).thenReturn(TradeService.HeldResolution.OWNER_UNKNOWN);
        when(tradeService.returnHeld("row-5")).thenReturn(TradeService.HeldResolution.FAILED);

        for (int row = 1; row <= 5; row++) {
            command.pendingReturn(console, "row-" + row);
        }

        List<String> lines = sent();
        assertThat(lines).hasSize(5);
        assertThat(lines.get(0)).contains("row-1", "next join", "offered the items");
        assertThat(lines.get(1)).contains("row-2", "not held");
        assertThat(lines.get(2)).contains("row-3", "not left by an interrupted settlement", "not changed");
        assertThat(lines.get(3)).contains("row-4", "does not say who offered", "not changed");
        assertThat(lines.get(4)).contains("row-5", "unknown", "/trade pending list");
    }

    @Test
    @DisplayName("the return subcommand is declared, which is what completion is built from, and help shows it to an administrator only")
    void declaredAndInTheHelpOfAnAdministrator() {
        var administrator = mock(org.bukkit.entity.Player.class);
        when(administrator.hasPermission("ultitrade.admin")).thenReturn(true);
        var player = mock(org.bukkit.entity.Player.class);

        assertThat(command.getMappings()).containsKeys("pending list", "pending redeliver <id>", "pending return <id>",
                "pending void <id>");

        command.help(administrator);
        command.help(player);
        verify(administrator).sendMessage(org.mockito.ArgumentMatchers.contains("/trade pending"));
        verify(player, org.mockito.Mockito.never()).sendMessage(org.mockito.ArgumentMatchers.contains("/trade pending"));
    }

    @Test
    @DisplayName("a storage error reports an unknown result and names the list command to check")
    void aStorageErrorReportsAnUnknownResult() {
        when(tradeService.voidHeld("row-3")).thenReturn(TradeService.HeldResolution.FAILED);

        command.pendingVoid(console, "row-3");

        assertThat(String.join("\n", sent())).contains("row-3", "unknown", "/trade pending list");
    }

    @Test
    @DisplayName("no storage-error text claims that nothing was changed: a write that timed out may still be stored")
    void storageErrorTextsDoNotClaimNothingChanged() {
        for (String key : List.of("pending_resolve_failed", "log_pending_return_resolve_failed", "settings_not_saved")) {
            assertThat(CatalogueText.text("en", key)).as("en %s", key).doesNotContain("nothing was changed");
            assertThat(CatalogueText.text("zh", key)).as("zh %s", key).doesNotContain("未做任何");
        }
        for (String key : List.of("pending_resolve_failed", "log_pending_return_resolve_failed")) {
            assertThat(CatalogueText.text("en", key)).as("en %s", key).contains("unknown", "/trade pending list");
            assertThat(CatalogueText.text("zh", key)).as("zh %s", key).contains("结果未知", "/trade pending list");
        }
    }

    @Test
    @DisplayName("the framework accepts the command class: no method widens the class-level target, so /trade still registers (Codex run 1 P1)")
    void theFrameworkAcceptsTheTargetComposition() {
        assertThat(com.ultikits.ultitools.abstracts.command.validation.CmdTargetComposition.check(TradeCommand.class)).isEmpty();
    }

    @Test
    @DisplayName("every player subcommand stays player-only")
    void playerSubcommandsStayPlayerOnly() {
        for (Method method : TradeCommand.class.getDeclaredMethods()) {
            CmdMapping mapping = method.getAnnotation(CmdMapping.class);
            if (mapping == null || mapping.format().startsWith("pending")) {
                continue;
            }
            assertThat(com.ultikits.ultitools.abstracts.command.validation.CmdTargetComposition.resolve(
                    TradeCommand.class.getAnnotation(CmdTarget.class).value(), method))
                    .as(method.getName()).isEqualTo(CmdTarget.CmdTargetType.PLAYER);
        }
    }

    @Test
    @DisplayName("every pending subcommand is permission-gated and usable from the console")
    void gatedAndConsoleUsable() {
        for (String name : Arrays.asList("pendingList", "pendingRedeliver", "pendingReturn", "pendingVoid")) {
            Method method = Arrays.stream(TradeCommand.class.getDeclaredMethods())
                    .filter(m -> m.getName().equals(name)).findFirst().orElseThrow(AssertionError::new);
            assertThat(method.getAnnotation(CmdMapping.class).permission()).as(name).isEqualTo("ultitrade.admin");
            assertThat(method.getAnnotation(CmdTarget.class)).as(name).isNotNull();
            assertThat(method.getAnnotation(CmdTarget.class).value()).as(name).isEqualTo(CmdTarget.CmdTargetType.BOTH);
        }
    }
}
