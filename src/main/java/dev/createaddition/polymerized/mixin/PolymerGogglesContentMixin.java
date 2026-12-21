package dev.createaddition.polymerized.mixin;

import dev.createaddition.polymerized.GogglesCaptureAccess;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Create Polymerized builds the goggles overlay from a fixed list of Create block entities and has no
 * hook for addons. This asks us first: for a Create Additions block we return its lines, for anything
 * else we return null and the original method runs.
 */
@Mixin(targets = "com.zurrtum.create.infrastructure.polymer.hud.PolymerGogglesContent", remap = false)
public abstract class PolymerGogglesContentMixin {
    @Inject(method = "tooltip", at = @At("HEAD"), cancellable = true)
    private static void createadditionPolymerized$tooltip(ServerPlayer player, CallbackInfoReturnable<List<Component>> cir) {
        List<Component> lines = GogglesCaptureAccess.tooltip(player);
        if (lines != null) cir.setReturnValue(lines);
    }
}
