package com.ultikits.plugins.trade.service;

import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;

/**
 * Spaces out the retries of work that keeps failing, and keeps the console readable meanwhile: the stack trace once,
 * then one line for each failed try, and one line when it is over. Server thread only; times are server ticks.
 */
final class RetryNotice {
    private static final int LONGEST = 16;
    private final String work;
    private final int first;
    private int failures;
    private int delay;
    private int next;

    /** @param first the delay before the first retry; it doubles with each try, up to sixteen times this */
    RetryNotice(String work, int first) {
        this.work = work;
        this.first = first;
    }

    boolean failing() {
        return failures > 0;
    }

    /** Whether the next try is to start now. */
    boolean due(int now) {
        if (!failing() || now - next < 0) {
            return false;
        }
        delay = Math.min(delay * 2, first * LONGEST);
        next = now + delay;
        return true;
    }

    void failed(int now, PluginLogger logger, Throwable failure, String detail) {
        if (failures++ == 0) {
            delay = first;
            next = now + delay;
        } else if (now - next >= 0) {
            next = now + delay; // the try took longer than the delay
        }
        int seconds = (next - now + 19) / 20;
        String retry = " Trying again in " + seconds + (seconds == 1 ? " second." : " seconds.");
        if (failures == 1) {
            logger.error(failure, work + " failed" + detail + "." + retry);
            return;
        }
        Throwable cause = failure;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        logger.warn(work + " failed again" + detail + ", " + failures + " failed tries: "
                + String.valueOf(cause).lines().findFirst().orElse("") + "." + retry);
    }

    void succeeded(PluginLogger logger) {
        if (failing()) {
            logger.info(work + " succeeded after " + failures + (failures == 1 ? " failed try." : " failed tries."));
            failures = 0;
        }
    }
}
