package com.ultikits.plugins.trade.commands;

import static com.ultikits.plugins.trade.text.TradeText.arg;

import com.ultikits.plugins.trade.service.TradeLogService;
import com.ultikits.plugins.trade.service.TradeService;
import com.ultikits.plugins.trade.service.TradeTerms;
import com.ultikits.plugins.trade.text.TradeText;
import com.ultikits.plugins.trade.util.SettingsWaitBudget;
import com.ultikits.ultitools.abstracts.command.BaseCommandExecutor;
import com.ultikits.ultitools.annotations.command.*;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Text;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import java.util.List;
import java.util.Date;
import java.text.SimpleDateFormat;
import org.bukkit.entity.Player;

/**
 * Trade command executor with blacklist and toggle support.
 *
 * @author wisdomme
 * @version 2.0.0
 */
// BOTH at class level so the console-usable /trade pending subcommands do not widen it (the framework
// refuses a method that widens its class's target and would reject the whole class); every player
// subcommand narrows itself back to PLAYER (UltiKits/UltiTrade#55, Codex run 1 P1).
@CmdTarget(CmdTarget.CmdTargetType.BOTH)
@CmdExecutor(
    alias = {"trade", "t"},
    permission = "ultitrade.use",
    description = "trade.command.description"
)
public class TradeCommand extends BaseCommandExecutor {
    
    private final TradeText tradeText;
    private final TradeService tradeService;
    private final TradeLogService logService;

    public TradeCommand(TradeText tradeText, TradeService tradeService, TradeLogService logService) {
        this.tradeText = tradeText;
        this.tradeService = tradeService;
        this.logService = logService;
    }

    /**
     * Tell the player when a settings change was not saved, and say whether it was. A change is saved
     * when it was written or the stored settings already held it; otherwise the change is not
     * confirmed and the success reply could be false (UltiKits/UltiTrade#54): a row another server kept changing gets
     * the try-again reply, a storage failure the not-saved reply (the console line names the cause).
     *
     * @return whether the change is in the stored settings
     */
    private boolean replyIfNotSaved(Player player, TradeLogService.SettingsWrite write) {
        if (write == TradeLogService.SettingsWrite.BUSY) {
            tradeText.send(player, "settings_busy");
            return false;
        }
        if (write == TradeLogService.SettingsWrite.FAILED) {
            tradeText.send(player, "settings_not_saved");
            return false;
        }
        return true;
    }

    @CmdTarget(CmdTarget.CmdTargetType.PLAYER)
    @CmdMapping(format = "<player>")
    public void sendRequest(@CmdSender Player sender, @CmdParam("player") String targetName) {
        Player target = Bukkit.getPlayerExact(targetName);
        if (target == null) {
            tradeText.send(sender, "player_not_found", arg("player", targetName));
            return;
        }
        
        if (target.equals(sender)) {
            tradeText.send(sender, "cannot_trade_self");
            return;
        }
        
        tradeService.sendRequest(sender, target);
    }
    
    @CmdTarget(CmdTarget.CmdTargetType.PLAYER)
    @CmdMapping(format = "accept")
    public void accept(@CmdSender Player player) {
        tradeService.acceptRequest(player);
    }
    
    @CmdTarget(CmdTarget.CmdTargetType.PLAYER)
    @CmdMapping(format = "deny")
    public void deny(@CmdSender Player player) {
        tradeService.denyRequest(player);
    }
    
    @CmdTarget(CmdTarget.CmdTargetType.PLAYER)
    @CmdMapping(format = "cancel")
    public void cancel(@CmdSender Player player) {
        if (!tradeService.isTrading(player.getUniqueId())) {
            tradeText.send(player, "not_trading");
            return;
        }
        tradeService.cancelTrade(player);
    }
    
    @CmdTarget(CmdTarget.CmdTargetType.PLAYER)
    @CmdMapping(format = "toggle")
    public void toggle(@CmdSender Player player) {
        TradeLogService.SettingsChangeResult result = logService.toggle(player);
        if (!replyIfNotSaved(player, result.getWrite())) {
            return;
        }
        boolean newState = result.getSettings() != null
            ? result.getSettings().isTradeEnabled()
            : logService.isTradeEnabled(player.getUniqueId());
        tradeText.send(player, newState ? "trade_toggle_on" : "trade_toggle_off", arg("player", player.getName()));
    }
    
    @CmdTarget(CmdTarget.CmdTargetType.PLAYER)
    @CmdMapping(format = "block <player>")
    public void blockPlayer(@CmdSender Player player, @CmdParam("player") String targetName) {
        try (SettingsWaitBudget budget = SettingsWaitBudget.open()) {
            blockPlayerInBudget(player, targetName);
        }
    }

    private void blockPlayerInBudget(Player player, String targetName) {
        Player target = Bukkit.getPlayerExact(targetName);
        if (target == null) {
            // Try to block by name even if offline
            tradeText.send(player, "block_player_offline", arg("player", targetName));
            return;
        }
        
        if (target.equals(player)) {
            tradeText.send(player, "cannot_block_self");
            return;
        }
        
        if (logService.isBlocked(player.getUniqueId(), target.getUniqueId())) {
            tradeText.send(player, "already_blocked", arg("player", target.getName()));
            return;
        }
        
        if (!replyIfNotSaved(player, logService.block(player, target.getUniqueId()))) {
            return;
        }
        tradeText.send(player, "block_success", arg("player", target.getName()));
        tradeText.send(player, "block_success_hint");
    }
    
    @CmdTarget(CmdTarget.CmdTargetType.PLAYER)
    @CmdMapping(format = "unblock <player>")
    public void unblockPlayer(@CmdSender Player player, @CmdParam("player") String targetName) {
        try (SettingsWaitBudget budget = SettingsWaitBudget.open()) {
            unblockPlayerInBudget(player, targetName);
        }
    }

    private void unblockPlayerInBudget(Player player, String targetName) {
        Player target = Bukkit.getPlayerExact(targetName);
        if (target == null) {
            tradeText.send(player, "unblock_player_offline", arg("player", targetName));
            return;
        }
        
        if (!logService.isBlocked(player.getUniqueId(), target.getUniqueId())) {
            tradeText.send(player, "not_blocked", arg("player", target.getName()));
            return;
        }
        
        if (!replyIfNotSaved(player, logService.unblock(player, target.getUniqueId()))) {
            return;
        }
        tradeText.send(player, "unblock_success", arg("player", target.getName()));
    }
    
    /**
     * Lists every hand-over of a saved trade stake that was claimed and never confirmed -- the rows a crash
     * or a failed save left held, which no join hands over (maintainer decision of 2026-10-04,
     * UltiKits/UltiTrade#55). Console-usable; needs {@code ultitrade.admin}.
     */
    @CmdTarget(CmdTarget.CmdTargetType.BOTH)
    @CmdMapping(format = "pending list", permission = "ultitrade.admin")
    public void pendingList(@CmdSender CommandSender sender) {
        List<TradeService.HeldClaim> held = tradeService.heldClaims(row ->
                tradeText.send(sender, "pending_recovered", arg("id", row.getId()),
                        arg("uuid", row.getOwnerUuid()), arg("count", row.getStackCount())));
        if (held.isEmpty()) {
            tradeText.send(sender, "pending_list_empty");
            return;
        }
        tradeText.send(sender, "pending_list_header", arg("count", String.valueOf(held.size())));
        SimpleDateFormat time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        for (TradeService.HeldClaim claim : held) {
            tradeText.send(sender, "pending_list_entry",
                    arg("id", claim.getId()),
                    arg("player", claim.getOwnerName()),
                    arg("uuid", claim.getOwnerUuid()),
                    arg("time", time.format(new Date(claim.getClaimedAt()))),
                    arg("server", claim.getServer()),
                    arg("items", claim.getItems()));
            TradeTerms terms = claim.getTerms();
            if (terms != null) {
                tradeText.send(sender, "pending_list_terms",
                        arg("player", claim.getOwnerName()),
                        arg("money", TradeService.exactAmount(terms.money())),
                        arg("exp", terms.experience()),
                        arg("other", terms.otherName()),
                        arg("other_uuid", terms.otherUuid()),
                        arg("other_money", TradeService.exactAmount(terms.otherMoney())),
                        arg("other_exp", terms.otherExperience()));
            }
        }
    }

    /** Releases a held hand-over so the owner's next join hands it over (now, if they are online here). */
    @CmdTarget(CmdTarget.CmdTargetType.BOTH)
    @CmdMapping(format = "pending redeliver <id>", permission = "ultitrade.admin")
    public void pendingRedeliver(@CmdSender CommandSender sender, @CmdParam("id") String id) {
        tradeText.send(sender, resolution(tradeService.redeliverHeld(id), "pending_redelivered", id));
    }

    /** Voids a held hand-over: the entry is removed and its items are not handed over again. */
    @CmdTarget(CmdTarget.CmdTargetType.BOTH)
    @CmdMapping(format = "pending void <id>", permission = "ultitrade.admin")
    public void pendingVoid(@CmdSender CommandSender sender, @CmdParam("id") String id) {
        tradeText.send(sender, resolution(tradeService.voidHeld(id), "pending_voided", id));
    }

    private Text resolution(TradeService.HeldResolution outcome, String doneKey, String id) {
        String key = doneKey;
        if (outcome == TradeService.HeldResolution.NOT_HELD) {
            key = "pending_not_held";
        } else if (outcome == TradeService.HeldResolution.FAILED) {
            key = "pending_resolve_failed";
        }
        return tradeText.text(key, arg("id", id));
    }

    @CmdTarget(CmdTarget.CmdTargetType.PLAYER)
    @CmdMapping(format = "")
    public void help(@CmdSender Player player) {
        tradeText.send(player, "help_header");
        tradeText.send(player, "help_request");
        tradeText.send(player, "help_accept");
        tradeText.send(player, "help_deny");
        tradeText.send(player, "help_cancel");
        tradeText.send(player, "help_toggle");
        tradeText.send(player, "help_block");
        tradeText.send(player, "help_unblock");
        tradeText.send(player, Text.plain(""));
        
        // Show current status
        boolean tradeEnabled = logService.isTradeEnabled(player.getUniqueId());
        Text status = tradeText.text(tradeEnabled ? "help_status_on" : "help_status_off");
        tradeText.send(player, "help_status", Arg.text("status", status));
    }
    
    @Override
    protected void handleHelp(CommandSender sender) {
        if (sender instanceof Player) {
            help((Player) sender);
        }
    }
}
