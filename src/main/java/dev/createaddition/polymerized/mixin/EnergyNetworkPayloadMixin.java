package dev.createaddition.polymerized.mixin;

import dev.createaddition.polymerized.GogglesCaptureAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keeps the network numbers instead of sending a packet while the goggles overlay asks for them. */
@Mixin(targets = "com.mrh0.createaddition.network.EnergyNetworkPacketPayload", remap = false)
public abstract class EnergyNetworkPayloadMixin {
    @Inject(method = "send", at = @At("HEAD"), cancellable = true)
    private static void createadditionPolymerized$capture(
            BlockPos pos, int demand, int buff, ServerPlayer player, CallbackInfoReturnable<Boolean> cir) {
        if (GogglesCaptureAccess.captureEnergy(demand, buff)) cir.setReturnValue(true);
    }
}
