package com.ultikits.plugins.trade.paper;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.InvocationTargetException;

public final class TradePaperProbe extends JavaPlugin {
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof ConsoleCommandSender)) {
            return true;
        }
        if (args.length != 2 || (!args[0].equals("seed") && !args[0].equals("verify"))) {
            return false;
        }
        try {
            LegacyTradeProbe probe = new LegacyTradeProbe(args[1]);
            if (args[0].equals("seed")) {
                probe.seed();
            }
            probe.verify();
            if (args[0].equals("verify") && args[1].equals("mysql")) {
                probe.verifyMysqlTransaction();
            }
            sender.sendMessage("Legacy Trade rows verified: " + args[1]);
        } catch (AssertionError | Exception failure) {
            Throwable detail = failure instanceof InvocationTargetException
                    ? ((InvocationTargetException) failure).getTargetException() : failure;
            sender.sendMessage("Legacy Trade probe failed: " + detail);
        }
        return true;
    }
}
