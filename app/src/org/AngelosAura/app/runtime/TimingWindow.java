package org.AngelosAura.app.runtime;

import com.badlogic.gdx.utils.LongQueue;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

/**
 * Keeps the latest second of timing samples in parallel array-backed FIFO queues with a running sum
 * and a reusable percentile scratch array.
 */
final class TimingWindow {
    private static final long WINDOW_NANOS = TimeUnit.SECONDS.toNanos(1);

    private final LongQueue completionTimes = new LongQueue();
    private final LongQueue durations = new LongQueue();
    private long[] sorted = new long[16];
    private long totalNanos;

    /**
     * Records a timing sample and expires samples at least one window old.
     *
     * <p>Two circular FIFO queues store timestamps and durations in parallel. Removing from the
     * head preserves order and lets a running sum track the live durations.
     *
     * <p>Time: Amortized O(1) because each sample enters and leaves once. Worst case O(n) for n
     * queued samples when they expire together or arrays grow.<br>
     * Space: O(n) queue capacity at peak occupancy.
     */
    void record(long completedNanos, long durationNanos) {
        while (completionTimes.notEmpty()
                && completedNanos - completionTimes.first() >= WINDOW_NANOS) {
            completionTimes.removeFirst();
            totalNanos -= durations.removeFirst();
        }

        completionTimes.addLast(completedNanos);
        // Keep timestamps and durations in the same logical order.
        durations.addLast(durationNanos);
        totalNanos += durationNanos;
    }

    /**
     * Computes the mean and tail percentiles of recent timings.
     *
     * <p>Uses the running sum for the mean and sorts a copy of live durations in a reusable
     * primitive array. Nearest-rank lookup reads the corresponding index without disturbing queue
     * order.
     *
     * <p>Time: Copying n samples takes O(n). Sorting is typically linearithmic on unordered data,
     * with O(n^2) bounding average and worst-case snapshot time.<br>
     * Space: O(n) for the sample copy and sort scratch.
     */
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

    /**
     * Reads the nearest-rank percentile from sorted samples.
     *
     * <p>Rounds the rank up, then subtracts one to index the zero-based duration array.
     *
     * <p>Time: O(1) average and worst case for rank arithmetic and indexed access.<br>
     * Space: O(1) for the rank.
     */
    private long percentile(int percent, int size) {
        int rank = (int) Math.ceilDiv((long) percent * size, 100);
        return sorted[rank - 1];
    }

    /** Holds the mean and tail latency values for one snapshot, measured in nanoseconds. */
    record Statistics(long averageNanos, long p95Nanos, long p99Nanos) {}
}
