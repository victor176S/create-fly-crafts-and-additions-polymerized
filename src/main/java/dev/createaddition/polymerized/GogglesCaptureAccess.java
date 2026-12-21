package dev.createaddition.polymerized;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** Public entry points for the mixins (they live in another package). */
public final class GogglesCaptureAccess {
    private GogglesCaptureAccess() {}

    /** Returns true if the packet should be swallowed because the overlay is collecting the numbers. */
    public static boolean captureEnergy(int demand, int buffer) {
        if (!GogglesCapture.active) return false;
        GogglesCapture.demand = demand;
        GogglesCapture.buffer = buffer;
        return true;
    }

    public static boolean captureTime(int timeRemaining) {
        if (!GogglesCapture.active) return false;
        GogglesCapture.timeRemaining = timeRemaining;
        return true;
    }

    /** Lines for the goggles overlay if the player is looking at a Create Additions block, otherwise null. */
    public static List<Component> tooltip(ServerPlayer player) {
        return AddonGoggles.tooltip(player);
    }
}
