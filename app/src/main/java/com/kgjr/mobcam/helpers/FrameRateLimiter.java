package com.kgjr.mobcam.helpers;

/**
 * Paces frames towards a target rate without beating against the camera's own
 * rate.
 *
 * A plain "reject if now - last < 1/target" test collapses badly when the source
 * and target are close: a 30 fps camera against a 24 fps target has frames due
 * every 41.7 ms but arriving every 33.3 ms, so every second frame is rejected
 * and the real output is 15 fps.
 *
 * This keeps a running due-time that advances by exactly one interval per
 * accepted frame, and accepts a frame that arrives within half an interval of
 * being due. Credit is therefore never thrown away, and the long-run average
 * lands on the target.
 */
public class FrameRateLimiter {

    private long nextDueNanos = 0L;
    private int lastTargetFps = 0;

    /** True if this frame should be processed at the given target rate. */
    public boolean allow(int targetFps) {
        if (targetFps <= 0) {
            return true;
        }

        long now = System.nanoTime();
        long interval = 1_000_000_000L / targetFps;

        if (nextDueNanos == 0L || targetFps != lastTargetFps) {
            lastTargetFps = targetFps;
            nextDueNanos = now + interval;
            return true;
        }

        if (now + interval / 2 < nextDueNanos) {
            return false;
        }

        nextDueNanos += interval;
        if (nextDueNanos < now) {
            // Fell behind, e.g. a stall or a slow frame: resync instead of
            // letting a backlog of due frames burst through.
            nextDueNanos = now + interval;
        }
        return true;
    }

    /** Clears the pacing state, e.g. when streaming starts or the lens changes. */
    public void reset() {
        nextDueNanos = 0L;
        lastTargetFps = 0;
    }
}