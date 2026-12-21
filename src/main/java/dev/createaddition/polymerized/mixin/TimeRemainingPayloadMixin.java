package dev.createaddition.polymerized.mixin;

import dev.createaddition.polymerized.GogglesCaptureAccess;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keeps the time remaining instead of sending a packet while the goggles overlay asks for it. */
@Mixin(targets = "com.mrh0.createaddition.network.TimeRemainingPacketPayload", remap = false)
public abstract class TimeRemainingPayloadMixin {
    @Inject(method = "send", at = @At("HEAD"), cancellable = true)
    private static void createadditionPolymerized$capture(
            int timeRemaining, ServerPlayer player, CallbackInfoReturnable<Boolean> cir) {
        if (GogglesCaptureAccess.captureTime(timeRemaining)) cir.setReturnValue(true);
    }
}
