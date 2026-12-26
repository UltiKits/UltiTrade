package com.ultikits.plugins.trade;

import com.ultikits.ultitools.testkit.server.RealServer;
import com.ultikits.ultitools.testkit.server.UltiToolsServerTest;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsServerTest(alsoInstall = {
        "target/paper-plugins/Vault.jar", "target/paper-plugins/PlaceholderAPI-2.12.3.jar"
})
class UltiTradeServerIT {
    @Test
    void packagedTradeRegistersItsCommandsAndResolvesSoftDependencies(RealServer server) throws IOException {
        server.assertModuleLoaded("UltiTrade");
        server.assertCommandRegistered("trade");
        server.assertCommandRegistered("t");
        assertThat(server.console("trade pending list"))
                .containsAnyOf("No held trade-stake hand-overs.", "没有暂扣的交易物品发还。");
        assertThat(server.console("t pending void no-such-return")).contains("no-such-return")
                .containsAnyOf("is not held", "未被暂扣");
        assertThat(server.console("version Vault")).contains("1.7.3-b131");
        assertThat(server.console("version PlaceholderAPI")).contains("2.12.3");
        assertThat(server.console("papi list")).contains("ultitrade");
        assertThat(Files.readString(server.consoleLog()))
                .containsAnyOf("No Vault economy provider is registered", "没有注册任何 Vault 经济服务")
                .containsAnyOf("UltiTrade enabled!", "UltiTrade 已启用！")
                .doesNotContain("Vault not found!", "未找到 Vault")
                .doesNotContain("could not parse the running versions", "无法解析当前版本");
        server.assertNoErrors();
    }

    /** One line per taker: the entity or block that takes the item, and an item that it is certain to take. */
    private enum Taker {
        HOPPER("emerald"), HOPPER_MINECART("emerald"), ZOMBIE("emerald"), VILLAGER("wheat"), SULFUR_CUBE("oak_planks");

        final String item;

        Taker(String item) {
            this.item = item;
        }

        /** Two of each, five blocks apart, with one item within reach of each. They hang in the air. */
        void place(RealServer server, int number, boolean reserved) {
            String at = 2 + 5 * (reserved ? 0 : 1) + ".5 " + (200 + 5 * number);
            if (this == HOPPER) {
                run(server, "setblock " + at.replace(".5", "") + " 8 minecraft:hopper", "Changed the block", "方块");
            } else {
                run(server, "summon minecraft:" + name().toLowerCase(Locale.ROOT) + " " + at
                        + " 8.5 {NoAI:1b,NoGravity:1b,Invulnerable:1b,CanPickUpLoot:1b}", "Summoned new", "召唤");
            }
            run(server, "summon minecraft:item " + at + (this == HOPPER ? ".7" : ".1") + " 8.5 {NoGravity:1b,"
                    + "Tags:[\"" + (reserved ? "reserved" : "other") + "\"],Owner:[I;1,2,3,4],Item:{id:\"minecraft:"
                    + item + "\",count:1}" + (reserved ? ",BukkitValues:{\"ultitrade:reserved_drop\":1b}" : "") + "}",
                    "Summoned new", "召唤");
        }
    }

    /** The items differ in nothing but the mark that a trade gives them. */
    @Test
    void hoppersAndMobsTakeOnlyItemsThatNoTradeHasLeftForAPlayer(RealServer server) throws Exception {
        server.console("forceload add 0 0 15 15");
        for (long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
                !server.console("execute if loaded 8 200 8").contains("passed"); ) {
            assertThat(System.nanoTime()).as("the chunk is loaded").isLessThan(end);
            Thread.sleep(200);
        }
        for (Taker taker : Taker.values()) {
            taker.place(server, taker.ordinal(), true);
            taker.place(server, taker.ordinal(), false);
        }

        String left = "";
        for (int second = 0; second < 20 && !left.contains("failed"); second++) {
            Thread.sleep(1000);
            left = server.console("execute if entity @e[type=minecraft:item,tag=other]");
        }

        assertThat(left).as("control: each of them has taken its other item; " + server.console(
                "execute as @e[type=minecraft:item] run data get entity @s Item")).contains("failed");
        assertThat(server.console("execute if entity @e[type=minecraft:item,tag=reserved]"))
                .endsWith("Count: " + Taker.values().length);
        server.console("kill @e[type=minecraft:item]");
        server.assertNoErrors();
    }

    private static void run(RealServer server, String command, String... done) {
        assertThat(server.console(command)).as(command).containsAnyOf(done);
    }
}
