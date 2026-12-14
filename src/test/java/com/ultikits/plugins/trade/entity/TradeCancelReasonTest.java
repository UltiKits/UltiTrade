package com.ultikits.plugins.trade.entity;

import com.ultikits.ultitools.interfaces.impl.data.sqlite.SQLiteDataOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class TradeCancelReasonTest {
    @Test
    void literalMarkerAndLegacyTextRemainReadable() throws Exception {
        TradeLogData log = new TradeLogData();
        var column = TradeLogData.class.getDeclaredField("cancelReason");
        column.setAccessible(true);
        for (String text : new String[]{"取消", "literal \\uD83D", "ultitrade:b64:!", "ultitrade:b64:YWJj"}) {
            column.set(log, text);
            assertThat(log.getCancelReason()).isEqualTo(text);
        }
        log.setCancelReason("ultitrade:b64:8J+agA==");
        assertThat(log.getCancelReason()).isEqualTo("ultitrade:b64:8J+agA==");
        log.setCancelReason("Alice cancelled");
        assertThat(column.get(log)).isEqualTo("Alice cancelled");
        log.setCancelReason(null);
        assertThat(log.getCancelReason()).isNull();
    }

    @Test
    void customCancellationSurvivesUtf8mb3Storage(@TempDir Path dir) throws Exception {
        SQLiteDataSource source = new SQLiteDataSource();
        source.setUrl("jdbc:sqlite:" + dir.resolve("logs.db"));
        var logs = new SQLiteDataOperator<>(source, TradeLogData.class);
        String reason = "Alice 取消了交易 🚫💎 (literal \\uD83D\\uDEAB)";
        TradeLogData log = new TradeLogData(UUID.randomUUID(), UUID.randomUUID(), "Alice",
                UUID.randomUUID(), "Bob");
        log.markCancelled(reason);
        logs.insert(log);

        try (var connection = source.getConnection();
             var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT cancel_reason FROM trade_logs WHERE status = 'CANCELLED'")) {
            assertThat(rows.next()).isTrue();
            String stored = rows.getString(1);
            assertThat(stored).as("MySQL utf8mb3 cancel_reason").doesNotContain("🚫", "💎");
            assertThat(stored.codePoints().allMatch(Character::isBmpCodePoint)).isTrue();
        }
        assertThat(logs.getAll()).extracting(TradeLogData::getCancelReason).containsExactly(reason);
    }
}
