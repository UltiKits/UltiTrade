package com.ultikits.plugins.trade.service;

import com.ultikits.ultitools.scheduling.Scheduler;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Runs the reads and changes of player settings off the server thread. The work of one player runs one piece at a
 * time, in the order it was added; no player waits for another (UltiKits/UltiTrade#154).
 */
final class SettingsQueue {

    /** Changes of one player that may be unfinished at once, so that repeating a command cannot fill the memory. */
    static final int MAX_CHANGES = 5;

    /** @param abandoned what to do when a stop gives the work up; {@code null} for a read, which nobody misses */
    private record Work(Runnable task, Runnable abandoned) {}

    /** The unfinished work of each player, the running piece first. Guarded by this object, like {@link #closed}. */
    private final Map<UUID, ArrayDeque<Work>> unfinished = new HashMap<>();
    private final Consumer<Throwable> broken;
    private boolean closed;

    /** @param broken told about a piece of work that threw; the player's next piece runs all the same */
    SettingsQueue(Consumer<Throwable> broken) {
        this.broken = broken;
    }

    /** Whether {@code player} has as many unfinished changes as are allowed. */
    synchronized boolean full(UUID player) {
        ArrayDeque<Work> own = unfinished.get(player);
        return own != null && own.stream().filter(work -> work.abandoned != null).count() >= MAX_CHANGES;
    }

    /**
     * Add one piece of work. Without a scheduler it runs at once, on this thread.
     *
     * @param abandoned see {@link Work}
     * @return whether it was added; {@code false} once the module stops
     */
    boolean add(Scheduler scheduler, UUID player, Runnable task, Runnable abandoned) {
        ArrayDeque<Work> started = new ArrayDeque<>(List.of(new Work(task, abandoned)));
        synchronized (this) {
            if (closed) {
                return false;
            }
            ArrayDeque<Work> own = unfinished.putIfAbsent(player, started);
            if (own != null) {
                own.addAll(started);
                return true;
            }
            if (scheduler != null) {
                try {
                    scheduler.async().run(() -> work(player, started));
                    return true;
                } catch (RuntimeException stopped) {
                    unfinished.remove(player); // the module or the UltiTools core is being unloaded
                    return false;
                }
            }
        }
        work(player, started);
        return true;
    }

    private void work(UUID player, ArrayDeque<Work> own) {
        for (Work next = first(player, own); next != null; next = first(player, own)) {
            try {
                next.task.run();
            } catch (RuntimeException | Error failure) {
                broken.accept(failure);
            } finally {
                finished(own);
            }
        }
    }

    /** The next piece to run, or {@code null} when there is none or the stop gave the rest up. */
    private synchronized Work first(UUID player, ArrayDeque<Work> own) {
        if (unfinished.get(player) != own) {
            return null;
        }
        if (closed) {
            own.removeIf(work -> work.abandoned == null);
        }
        if (own.isEmpty()) {
            unfinished.remove(player);
            notifyAll();
        }
        return own.peek();
    }

    private synchronized void finished(ArrayDeque<Work> own) {
        own.poll();
    }

    /**
     * Take no more work, drop the reads that have not begun, and wait for the changes, at most for {@code limit}. A
     * change that has not begun by then never will; one that is running may still be stored.
     *
     * @return what to do for each change given up
     */
    synchronized List<Runnable> close(Duration limit) {
        closed = true;
        long deadline = System.nanoTime() + limit.toNanos();
        long left = limit.toNanos();
        try {
            while (left > 0 && !changes().isEmpty()) {
                TimeUnit.NANOSECONDS.timedWait(this, left);
                left = deadline - System.nanoTime();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        List<Runnable> abandoned = changes();
        unfinished.clear();
        return abandoned;
    }

    private List<Runnable> changes() {
        List<Runnable> changes = new ArrayList<>();
        for (ArrayDeque<Work> own : unfinished.values()) {
            for (Work work : own) {
                if (work.abandoned != null) {
                    changes.add(work.abandoned);
                }
            }
        }
        return changes;
    }
}
