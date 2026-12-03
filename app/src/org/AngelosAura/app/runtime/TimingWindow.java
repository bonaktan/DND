package org.AngelosAura.app.runtime;

import com.badlogic.gdx.utils.LongQueue;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

final class TimingWindow {
    private static final long WINDOW_NANOS = TimeUnit.SECONDS.toNanos(1);

    private final LongQueue completionTimes = new LongQueue();
    private final LongQueue durations = new LongQueue();
    private long[] sorted = new long[16];
    private long totalNanos;

    void record(long completedNanos, long durationNanos) {
        while (completionTimes.notEmpty()
                && completedNanos - completionTimes.first() >= WINDOW_NANOS) {
            completionTimes.removeFirst();
            totalNanos -= durations.removeFirst();
        }

        completionTimes.addLast(completedNanos);
        durations.addLast(durationNanos);
        totalNanos += durationNanos;
    }

    Statistics statistics() {
        int size = durations.size;
        if (size == 0) {
            return new Statistics(0, 0, 0);
        }
        if (size > sorted.length) {
            sorted = new long[Math.max(size, sorted.length * 2)];
        }
        for (int i = 0; i < size; i++) {
            sorted[i] = durations.get(i);
        }
        Arrays.sort(sorted, 0, size);
        return new Statistics(totalNanos / size, percentile(95, size), percentile(99, size));
    }

    private long percentile(int percent, int size) {
        int rank = (int) Math.ceilDiv((long) percent * size, 100);
        return sorted[rank - 1];
    }

    record Statistics(long averageNanos, long p95Nanos, long p99Nanos) {}
}
