package com.pranesh.ndrrescue.tms;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Allows at most N requests in any 60-second window (a sliding window).
 * Callers block until a slot frees up instead of getting a 429 from the TMS.
 */
public class RateLimiter {

    private static final long WINDOW_MS = 60_000;

    private final int limit;
    private final Deque<Long> sentAt = new ArrayDeque<Long>();

    public RateLimiter(int limitPerMinute) {
        this.limit = limitPerMinute;
    }

    public void acquire() throws InterruptedException {
        if (limit <= 0) {
            return;
        }
        while (true) {
            long waitMs;
            synchronized (this) {
                long now = System.currentTimeMillis();
                // Forget requests older than the window.
                while (!sentAt.isEmpty() && now - sentAt.peekFirst() >= WINDOW_MS) {
                    sentAt.pollFirst();
                }
                if (sentAt.size() < limit) {
                    sentAt.addLast(now);
                    return;
                }
                // Wait until the oldest request leaves the window.
                waitMs = WINDOW_MS - (now - sentAt.peekFirst()) + 5;
            }
            Thread.sleep(waitMs);
        }
    }
}
