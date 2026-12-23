package com.ultikits.plugins.trade;

import com.ultikits.ultitools.testkit.server.RealServer;
import com.ultikits.ultitools.testkit.server.UltiToolsServerTest;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;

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
}
