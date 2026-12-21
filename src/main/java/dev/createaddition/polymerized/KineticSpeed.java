package dev.createaddition.polymerized;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Reads KineticBlockEntity#getSpeed() by reflection, so this patch does not link against Create. */
final class KineticSpeed {
    private KineticSpeed() {}

    private static final String CLASS = "com.zurrtum.create.content.kinetics.base.KineticBlockEntity";
    private static Class<?> kineticClass;
    private static MethodHandle getSpeed;
    private static boolean initialised;

    private static void init() {
        if (initialised) return;
        initialised = true;
        try {
            kineticClass = Class.forName(CLASS, false, KineticSpeed.class.getClassLoader());
            getSpeed = MethodHandles.publicLookup().findVirtual(kineticClass, "getSpeed", MethodType.methodType(float.class));
        } catch (ReflectiveOperationException | RuntimeException e) {
            CreateAdditionPolymerized.LOGGER.warn("Cannot read kinetic speed, shafts will not spin: {}", e.toString());
        }
    }

    static float of(ServerLevel level, BlockPos pos) {
        init();
        if (getSpeed == null) return 0f;
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null || !kineticClass.isInstance(be)) return 0f;
        try {
            return (float) getSpeed.invoke(be);
        } catch (Throwable t) {
            return 0f;
        }
    }
}
