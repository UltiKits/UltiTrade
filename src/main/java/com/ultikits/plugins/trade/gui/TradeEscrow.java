package com.ultikits.plugins.trade.gui;

import com.ultikits.plugins.trade.entity.TradeSession;
import com.ultikits.ultitools.ui.BindingMode;
import com.ultikits.ultitools.ui.ContainerSpec;
import com.ultikits.ultitools.ui.ContainerState;
import com.ultikits.ultitools.ui.Disposition;
import com.ultikits.ultitools.ui.Grid;
import com.ultikits.ultitools.ui.GridSlot;
import com.ultikits.ultitools.ui.SlotContainer;
import com.ultikits.ultitools.ui.StoreAnswer;
import com.ultikits.ultitools.ui.TransferDecision;
import com.ultikits.ultitools.ui.UiService;
import org.bukkit.inventory.ItemStack;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;

public final class TradeEscrow {
    private static final int SIZE = 16;
    private final TradeSession trade;
    private final SlotContainer first;
    private final SlotContainer second;

    public TradeEscrow(UiService ui, TradeSession trade, Predicate<UUID> canEdit, Runnable changed,
                       BiConsumer<UUID, List<ItemStack>> endedByStop) {
        this(ui, trade, canEdit, owner -> changed.run(), endedByStop);
    }

    public TradeEscrow(UiService ui, TradeSession trade, Predicate<UUID> canEdit, Consumer<UUID> changed,
                       BiConsumer<UUID, List<ItemStack>> endedByStop) {
        this.trade = trade;
        first = create(ui, trade.getPlayer1(), canEdit, changed, endedByStop);
        try {
            second = create(ui, trade.getPlayer2(), canEdit, changed, endedByStop);
        } catch (RuntimeException failure) {
            first.end();
            throw failure;
        }
        trade.bindStake(trade.getPlayer1(), new BoundStake(first));
        trade.bindStake(trade.getPlayer2(), new BoundStake(second));
    }

    /**
     * The trade itself drains the containers. Only when the module stops does the framework end them, and it then hands
     * the contents to {@code endedByStop} instead of the players.
     */
    private static SlotContainer create(UiService ui, UUID owner, Predicate<UUID> canEdit,
                                        Consumer<UUID> changed, BiConsumer<UUID, List<ItemStack>> endedByStop) {
        return ui.container(ContainerSpec.storage(SIZE)
                .initial(owner, Collections.nCopies(SIZE, ItemStack.empty()))
                .disposition(Disposition.COMMIT)
                .store(snapshot -> {
                    endedByStop.accept(owner, snapshot.contents());
                    return CompletableFuture.completedFuture(StoreAnswer.written());
                })
                .endWhenUnviewed(false)
                .policy(request -> owner.equals(request.viewer().getUniqueId()) && canEdit.test(owner)
                        ? TransferDecision.allow() : TransferDecision.refuse())
                .onChange(change -> changed.accept(owner))
                .undelivered((contributor, items) -> endedByStop.accept(owner, items)) // only for a refused write
                .build());
    }

    public Grid.Builder bind(Grid.Builder grid, UUID viewer) {
        if (!trade.isParticipant(viewer)) {
            throw new IllegalArgumentException("Viewer is not a participant");
        }
        boolean isFirst = trade.getPlayer1().equals(viewer);
        for (int index = 0; index < SIZE; index++) {
            grid.bind(GridSlot.ofIndex(TradeGUI.YOUR_SLOTS[index]), isFirst ? first : second, index, BindingMode.EDITABLE);
            grid.bind(GridSlot.ofIndex(TradeGUI.THEIR_SLOTS[index]), isFirst ? second : first, index, BindingMode.VIEW);
        }
        return grid;
    }

    private record BoundStake(SlotContainer container) implements TradeSession.StakeSource {
        @Override
        public List<ItemStack> contents() {
            return container.contents();
        }

        @Override
        public boolean isEnded() {
            return container.state() == ContainerState.ENDED;
        }

        @Override
        public void freeze() {
            container.setReadOnly(true);
        }

        @Override
        public List<ItemStack> drain() {
            return container.drain();
        }
    }
}
