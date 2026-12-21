package dev.createaddition.polymerized;

/**
 * Create Additions block entities answer an "observe" request by sending a packet to the player
 * (network usage, time remaining). While {@link #active} is set, the two mixins that guard those
 * packets keep the numbers here instead of sending them. Server thread only.
 */
final class GogglesCapture {
    private GogglesCapture() {}

    static boolean active;
    static Integer demand;
    static Integer buffer;
    static Integer timeRemaining;

    static void begin() {
        active = true;
        demand = null;
        buffer = null;
        timeRemaining = null;
    }

    static void end() {
        active = false;
    }
}
