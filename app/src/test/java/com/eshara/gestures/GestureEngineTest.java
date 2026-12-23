package com.eshara.gestures;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

public class GestureEngineTest {
    private final GestureEngine e = new GestureEngine();
    private long t = 1000;

    /** Feeds one label for a while; returns the first event that is not NONE. */
    private GestureEngine.Event feed(String g, long ms) {
        for (long end = t + ms; t < end; t += 100) {
            GestureEngine.Event ev = e.onFrame(g, t);
            if (ev != GestureEngine.Event.NONE) { t += 100; return ev; }
        }
        return GestureEngine.Event.NONE;
    }

    @Test public void commandNeedsWakeFirst() {
        assertEquals(GestureEngine.Event.NONE, feed("Victory", 3000));
    }

    @Test public void palmThenVictory() {
        assertEquals(GestureEngine.Event.WOKE, feed("Open_Palm", 1000));
        assertEquals(GestureEngine.Event.COMMAND, feed("Victory", 1000));
        assertEquals("Victory", e.command());
        assertEquals(GestureEngine.Event.NONE, feed("Victory", 3000));
    }

    @Test public void briefPalmDoesNothing() {
        assertEquals(GestureEngine.Event.NONE, feed("Open_Palm", 400));
        feed(null, 1000);
        assertEquals(GestureEngine.Event.NONE, feed("Open_Palm", 400));
        assertFalse(e.isAwake());
    }

    @Test public void droppedFramesAreTolerated() {
        feed("Open_Palm", 300);
        feed(null, 300);
        assertEquals(GestureEngine.Event.WOKE, feed("Open_Palm", 300));
    }

    @Test public void timesOut() {
        feed("Open_Palm", 1000);
        assertEquals(GestureEngine.Event.TIMEOUT, feed(null, 6000));
        assertEquals(GestureEngine.Event.NONE, feed("Thumb_Up", 2000));
    }
}
