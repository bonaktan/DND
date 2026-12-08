package org.AngelosAura.app.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** Verifies expiration and nearest-rank calculation for recent timing samples. */
class TimingWindowTest {
    /** Checks that recording expires samples at the one-second boundary. */
    @Test
    void dropsSamplesAtLeastOneSecondOld() {
        var window = new TimingWindow();
        long second = TimeUnit.SECONDS.toNanos(1);

        window.record(100, 100);
        window.record(second / 2, 300);
        assertEquals(new TimingWindow.Statistics(200, 300, 300), window.statistics());

        window.record(second + 100, 500);
        assertEquals(new TimingWindow.Statistics(400, 500, 500), window.statistics());

        window.record(3 * second, 700);
        assertEquals(new TimingWindow.Statistics(700, 700, 700), window.statistics());
    }

    /** Checks that percentiles use sorted durations rather than insertion order. */
    @Test
    void calculatesNearestRankPercentilesFromSortedDurations() {
        var window = new TimingWindow();
        for (int time = 1; time <= 100; time++) {
            window.record(time, 101 - time);
        }
        assertEquals(new TimingWindow.Statistics(50, 95, 99), window.statistics());
    }
}
