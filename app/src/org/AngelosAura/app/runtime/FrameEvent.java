package org.AngelosAura.app.runtime;

import jdk.jfr.Category;
import jdk.jfr.Event;
import jdk.jfr.Label;
import jdk.jfr.Name;
import jdk.jfr.StackTrace;
import jdk.jfr.Timespan;

/** One render callback and the gap until the next callback starts. */
@Name("dnd.Frame")
@Label("Game frame")
@Category("DND")
@StackTrace(false)
final class FrameEvent extends Event {
    @Timespan long interval;
    @Timespan long input;
    @Timespan long simulation;
    @Timespan long worldAndHud;
    @Timespan long bookkeepingAndPanels;
    @Timespan long betweenCallbacks;
    int terrainDrawCalls;
    boolean performancePanel;

    private transient long start;
    private transient long callbackEnd;

    /** Starts a JFR event at the beginning of the render callback. */
    void startFrame(long now) {
        start = now;
        begin();
    }

    /**
     * Captures callback phase durations and the render counters available when drawing finishes.
     */
    void finishCallback(
            long simulationStart, long renderStart, long renderEnd, int calls, boolean panel) {
        terrainDrawCalls = calls;
        performancePanel = panel;
        input = simulationStart - start;
        simulation = renderStart - simulationStart;
        worldAndHud = renderEnd - renderStart;
        callbackEnd = System.nanoTime();
        bookkeepingAndPanels = callbackEnd - renderEnd;
    }

    /**
     * Records the gap following the callback and commits the completed JFR event on the next frame.
     */
    void finishInterval(long nextStart) {
        betweenCallbacks = nextStart - callbackEnd;
        interval = nextStart - start;
        commit();
    }
}
