package com.ultikits.plugins.trade.testsupport;

import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.scheduling.TaskContext;
import com.ultikits.ultitools.scheduling.TaskHandle;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A database that can stop answering, and a scheduler with real background threads. The thread that creates this is
 * the server thread: its global tasks run in {@link #tick()}, and what it asks the database is counted.
 */
public final class SilentDatabase {

    private final Thread serverThread = Thread.currentThread();
    private final List<Thread> tasks = new ArrayList<>();
    private final Queue<Runnable> nextTick = new ArrayDeque<>();
    private volatile CountDownLatch silence = new CountDownLatch(0);

    /** Calls to the database made on the server thread. */
    public final AtomicInteger callsOnServerThread = new AtomicInteger();
    /** Reads, on any thread. */
    public final AtomicInteger reads = new AtomicInteger();
    /** While set, a read fails. */
    public volatile RuntimeException readsFail;
    /** While set, a write is stored and then fails, as one does whose answer never arrives. */
    public volatile RuntimeException answersToWritesLost;
    /** While set, runs before every update: what another server writes just then. */
    public volatile Runnable overtakesWrites;

    public final Scheduler scheduler = mock(Scheduler.class);

    public SilentDatabase() {
        TaskContext async = mock(TaskContext.class);
        when(async.run(any(Runnable.class))).thenAnswer(call -> {
            synchronized (tasks) {
                tasks.add(Thread.ofVirtual().start(call.<Runnable>getArgument(0)));
            }
            return mock(TaskHandle.class);
        });
        TaskContext global = mock(TaskContext.class);
        when(global.run(any(Runnable.class))).thenAnswer(call -> {
            synchronized (nextTick) {
                nextTick.add(call.getArgument(0));
            }
            return mock(TaskHandle.class);
        });
        when(scheduler.async()).thenReturn(async);
        when(scheduler.global()).thenReturn(global);
    }

    /** {@code table}, behind this database. */
    @SuppressWarnings("unchecked")
    public <T extends com.ultikits.ultitools.abstracts.data.BaseDataEntity<String>> DataOperator<T> over(DataOperator<T> table) {
        return (DataOperator<T>) Proxy.newProxyInstance(DataOperator.class.getClassLoader(), new Class<?>[] {DataOperator.class},
                (proxy, method, args) -> {
                    boolean onServerThread = Thread.currentThread() == serverThread;
                    if (onServerThread) {
                        callsOnServerThread.incrementAndGet();
                    }
                    silence.await(onServerThread ? 1 : 30, TimeUnit.SECONDS);
                    if (method.getName().equals("query")) {
                        reads.incrementAndGet();
                        if (readsFail != null) {
                            throw readsFail;
                        }
                    }
                    if (overtakesWrites != null && method.getName().startsWith("update")) {
                        overtakesWrites.run();
                    }
                    try {
                        Object result = method.invoke(table, args);
                        if (answersToWritesLost != null && method.getName().startsWith("update")) {
                            throw answersToWritesLost;
                        }
                        return result;
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    public void stopAnswering() {
        silence = new CountDownLatch(1);
    }

    /** Answer again, let the background work end, and run what it left for the server thread. */
    public void answer() throws InterruptedException {
        silence.countDown();
        for (int done = 0; done < taskCount(); done++) {
            Thread task;
            synchronized (tasks) {
                task = tasks.get(done);
            }
            assertThat(task.join(Duration.ofSeconds(20))).as("a background task ended").isTrue();
        }
        tick();
    }

    private int taskCount() {
        synchronized (tasks) {
            return tasks.size();
        }
    }

    public void tick() {
        for (Runnable task = next(); task != null; task = next()) {
            task.run();
        }
    }

    private Runnable next() {
        synchronized (nextTick) {
            return nextTick.poll();
        }
    }
}
