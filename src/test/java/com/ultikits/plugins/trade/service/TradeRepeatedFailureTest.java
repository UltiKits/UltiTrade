package com.ultikits.plugins.trade.service;

import com.ultikits.plugins.trade.UltiTrade;
import com.ultikits.plugins.trade.UltiTradeTestHelper;
import com.ultikits.plugins.trade.entity.PendingStakeReturn;
import com.ultikits.plugins.trade.i18n.CatalogueText;
import com.ultikits.plugins.trade.testsupport.SharedSqliteDatabase;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

/**
 * A storage fault that lasts is tried again with a growing delay and does not fill the console
 * (UltiKits/UltiTrade#142): the stack trace once, then short lines, and one line when it is over.
 */
class TradeRepeatedFailureTest {

    @TempDir
    Path dir;

    private ServerMock server;
    private DataOperator<PendingStakeReturn> table;
    private DataOperator<PendingStakeReturn> store;
    private TradeService service;
    private volatile String refused;

    /** The second at which each refused or accepted call of {@link #refused} ran. */
    private final List<Integer> attempts = new ArrayList<>();
    private final List<String> traces = new ArrayList<>();
    private final List<String> lines = new ArrayList<>();
    private volatile int second;
    private volatile boolean faulty = true;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        UltiTradeTestHelper.tearDown();
        server = MockBukkit.mock();
        table = SharedSqliteDatabase.in(dir).openAs(PendingStakeReturn.class);
        var delegate = delegatesTo(table);
        store = mock(DataOperator.class, invocation -> {
            if (invocation.getMethod().getName().equals(refused)) {
                attempts.add(second);
                if (faulty) {
                    throw new IllegalStateException("write failed", new SQLException("refused by a trigger"));
                }
            }
            return delegate.answer(invocation);
        });
        PluginLogger logger = mock(PluginLogger.class, invocation -> {
            String text = null;
            boolean trace = false;
            for (Object argument : invocation.getArguments()) {
                text = argument instanceof String line ? line : text;
                trace |= argument instanceof Throwable;
            }
            if (text != null) {
                (trace ? traces : lines).add(text);
            }
            return null;
        });
        UltiTrade plugin = mock(UltiTrade.class);
        lenient().when(plugin.getLogger()).thenReturn(logger);
        CatalogueText.install(plugin, "en");
        service = new TradeService();
        UltiTradeTestHelper.setField(service, "plugin", plugin);
        CatalogueText.install(service, "en");
        UltiTradeTestHelper.setField(service, "config", UltiTradeTestHelper.createDefaultConfig());
        UltiTradeTestHelper.setField(service, "logService", mock(TradeLogService.class));
        UltiTradeTestHelper.setField(service, "pendingReturns", store);
    }

    @AfterEach
    void tearDown() throws Exception {
        UltiTradeTestHelper.tearDown();
    }

    private StakeJournal attach(StakeJournal journal) throws Exception {
        UltiTradeTestHelper.setField(service, "journal", journal);
        journal.pending().handle((ignored, failure) -> null).join();
        return journal;
    }

    /** Runs the module's own timers for {@code seconds}, and lets each write it starts finish. */
    private void run(StakeJournal journal, int seconds) {
        for (int end = second + seconds; second < end; second++) {
            for (int tick = 0; tick < 20; tick++) {
                service.refreshConfirmationCountdowns();
                if (tick == 0) {
                    service.cleanupExpiredTradeWindows();
                }
                journal.pending().handle((ignored, failure) -> null).join();
                server.getScheduler().performOneTick();
            }
        }
    }

    @Test
    void aRefusedCleanupIsTriedLessAndLessOften() throws Exception {
        StakeJournal journal = attach(new StakeJournal(store, dir.resolve("server"), Set.of()));
        UUID owner = UUID.randomUUID();
        String key = UUID.randomUUID() + "_" + owner;
        journal.save(key, owner, "offer", 1).join();
        refused = "delById";
        journal.retireAll(Set.of(key), "claimed|test").handle((ignored, failure) -> null).join();

        run(journal, 50);

        assertThat(attempts).containsExactly(0, 1, 3, 7, 15, 31, 47);
        assertThat(traces).singleElement().asString().contains("stakes", "Trying again in 1 second");
        assertThat(lines).hasSize(6).allMatch(line -> line.contains("refused by a trigger") && !line.contains("\n"));
        assertThat(traces).as("the ID of the row").allMatch(line -> line.contains("[stake_" + key + "]"));
        assertThat(lines).allMatch(line -> line.contains("[stake_" + key + "]"));
        assertThat(lines.getLast()).contains("Trying again in 16 seconds");

        faulty = false;
        lines.clear();
        run(journal, 40);

        assertThat(table.getAll()).isEmpty();
        assertThat(attempts).hasSize(8);
        assertThat(traces).hasSize(1);
        assertThat(lines).singleElement().asString().contains("7 failed tries");
    }

    /**
     * Without its prefix the ID of a row saved during the trade is the ID of the owner's return, which may still wait
     * for the owner. An administrator who deleted the row with that ID would delete the items.
     */
    @Test
    void everyIdInAFailedCleanupIsTheIdOfItsRow() throws Exception {
        StakeJournal journal = attach(new StakeJournal(store, dir.resolve("server"), Set.of()));
        UUID owner = UUID.randomUUID();
        String returnId = UUID.randomUUID() + "_" + owner;
        journal.save(returnId, owner, "offer", 1).join();
        PendingStakeReturn changed = table.getById("stake_" + returnId);
        changed.setDeliveryToken("another server");
        table.update(changed);
        journal.save(returnId, owner, "offer", 1).handle((ignored, failure) -> {
            assertThat(failure).hasStackTraceContaining("stake_" + returnId);
            return null;
        }).join();

        journal.retireAll(Set.of(returnId), "claimed|test").handle((ignored, failure) -> null).join();
        run(journal, 5);

        assertThat(lines).isNotEmpty().allMatch(line -> line.contains("Missing active stake"));
        assertThat(traces).hasSize(1);
        assertThat(String.join("\n", traces) + String.join("\n", lines)).doesNotContainPattern("(?<!stake_)" + returnId);
    }

    @Test
    void aNewFaultAfterARecoveryIsLoggedInFullAgain() throws Exception {
        StakeJournal journal = attach(new StakeJournal(store, dir.resolve("server"), Set.of()));
        refused = "delById";
        for (int fault = 1; fault <= 2; fault++) {
            UUID owner = UUID.randomUUID();
            String key = UUID.randomUUID() + "_" + owner;
            journal.save(key, owner, "offer", 1).join();
            faulty = true;
            journal.retireAll(Set.of(key), "claimed|test").handle((ignored, failure) -> null).join();
            run(journal, 1);
            faulty = false;
            run(journal, 20);
            assertThat(traces).hasSize(fault);
        }
        assertThat(table.getAll()).isEmpty();
    }

    @Test
    void aRefusedRecoveryIsTriedLessAndLessOften() throws Exception {
        UUID owner = UUID.randomUUID();
        new StakeJournal(table, dir.resolve("server"), Set.of()).save(UUID.randomUUID() + "_" + owner, owner, "offer", 1).join();
        refused = "updateIf";
        StakeJournal journal = attach(new StakeJournal(store, dir.resolve("server"), Set.of()));
        UltiTradeTestHelper.setField(service, "recovery", journal.pending());

        run(journal, 80);

        assertThat(attempts).containsExactly(0, 5, 15, 35, 75);
        assertThat(traces).singleElement().asString().contains("Stake recovery", "Trying again in 5 seconds");
        assertThat(lines).hasSize(4).allMatch(line -> line.contains("refused by a trigger"));

        faulty = false;
        lines.clear();
        run(journal, 90);

        assertThat(table.getAll()).singleElement().matches(StakeJournal::recovered);
        assertThat(attempts).hasSize(6);
        assertThat(lines).singleElement().asString().contains("5 failed tries");
    }
}
