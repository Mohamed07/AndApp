package com.eshara.gestures;

/** Turns noisy per-frame labels into deliberate commands: hold an open palm to wake, then hold a command. */
final class GestureEngine {
    enum Event { NONE, WOKE, COMMAND, TIMEOUT }

    static final String WAKE = "Open_Palm";
    static final long HOLD_MS = 600;
    static final long GRACE_MS = 600;
    static final long WINDOW_MS = 5000;

    private String candidate;
    private long since;
    private long lastSeen;
    private boolean awake;
    private long awakeSince;
    private String command;

    boolean isAwake() { return awake; }

    String command() { return command; }

    /** @param gesture model label, or null when no known gesture is visible */
    Event onFrame(String gesture, long now) {
        if (candidate != null && now - lastSeen > GRACE_MS) candidate = null;
        if (awake && now - awakeSince > WINDOW_MS) {
            awake = false;
            candidate = null;
            return Event.TIMEOUT;
        }
        if (gesture == null) return Event.NONE;
        if (!gesture.equals(candidate)) {
            candidate = gesture;
            since = now;
        }
        lastSeen = now;
        if (now - since < HOLD_MS) return Event.NONE;

        boolean palm = WAKE.equals(gesture);
        if (!awake) {
            if (!palm) return Event.NONE;
            awake = true;
            awakeSince = now;
            return Event.WOKE;
        }
        if (palm) {               // still showing the wake palm: keep listening
            awakeSince = now;
            return Event.NONE;
        }
        awake = false;
        candidate = null;
        command = gesture;
        return Event.COMMAND;
    }
}
