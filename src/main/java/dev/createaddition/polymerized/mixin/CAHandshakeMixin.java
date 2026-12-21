package dev.createaddition.polymerized.mixin;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Create Additions adds a configuration-phase task that disconnects every client that
 * does not report the same Crafts & Additions build. Vanilla and Create-only clients
 * never will, so the task must not run. Targeted by name so this patch has no
 * compile-time dependency on Create Additions.
 */
@Mixin(targets = "com.mrh0.createaddition.network.CAHandshake", remap = false)
public abstract class CAHandshakeMixin {
    @Inject(method = "configure", at = @At("HEAD"), cancellable = true)
    private static void createadditionPolymerized$skipHandshake(
            ServerConfigurationPacketListenerImpl handler, MinecraftServer server, CallbackInfo ci) {
        ci.cancel();
    }
}
