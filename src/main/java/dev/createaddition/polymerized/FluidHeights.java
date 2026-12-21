package dev.createaddition.polymerized;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;

/**
 * The height of the water surface the client draws for a fluid block, worked out the way the vanilla fluid
 * renderer does it: every corner of the surface is the weighted average of the heights around it. The
 * highest corner is the height a cube must have to hide that water completely.
 *
 * Nothing here may ask the world for a chunk that is not loaded yet. This is also called while a chunk is
 * being built (Polymer creates the display entities from the chunk constructor), and asking for chunks at
 * that point waits for chunks that are themselves waiting: the server hangs until the watchdog stops it.
 * Chunks that are not there simply count as "no fluid".
 */
final class FluidHeights {
    private FluidHeights() {}

    /** The highest corner of the fluid surface at {@code pos}, or -1 if there is no fluid there (or it is not known yet). */
    static float top(ServerLevel level, BlockPos pos) {
        FluidState own = fluidAt(level, pos);
        if (own == null || own.isEmpty()) return -1f;
        Fluid fluid = own.getType();

        float centre = height(level, fluid, pos);
        float n = height(level, fluid, pos.north());
        float s = height(level, fluid, pos.south());
        float e = height(level, fluid, pos.east());
        float w = height(level, fluid, pos.west());

        float top = centre;
        top = Math.max(top, corner(level, fluid, centre, n, e, pos.north().east()));
        top = Math.max(top, corner(level, fluid, centre, n, w, pos.north().west()));
        top = Math.max(top, corner(level, fluid, centre, s, e, pos.south().east()));
        top = Math.max(top, corner(level, fluid, centre, s, w, pos.south().west()));
        return top;
    }

    /** The fluid at a position, or null if its chunk is not loaded. Never loads or waits for a chunk. */
    private static FluidState fluidAt(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? null : chunk.getFluidState(pos);
    }

    /** Height of this fluid in a block: 1 if the same fluid is above, its own height otherwise, -1 if there is none. */
    private static float height(ServerLevel level, Fluid fluid, BlockPos pos) {
        FluidState state = fluidAt(level, pos);
        if (state == null || !fluid.isSame(state.getType())) return -1f;
        FluidState above = fluidAt(level, pos.above());
        return above != null && fluid.isSame(above.getType()) ? 1f : state.getOwnHeight();
    }

    private static float corner(ServerLevel level, Fluid fluid, float own, float h1, float h2, BlockPos diagonal) {
        if (h2 >= 1f || h1 >= 1f) return 1f;
        float[] weighted = new float[2];
        if (h2 > 0f || h1 > 0f) {
            float d = height(level, fluid, diagonal);
            if (d >= 1f) return 1f;
            add(weighted, d);
        }
        add(weighted, own);
        add(weighted, h2);
        add(weighted, h1);
        return weighted[1] == 0f ? own : weighted[0] / weighted[1];
    }

    private static void add(float[] weighted, float height) {
        if (height >= 0.8f) {
            weighted[0] += height * 10f;
            weighted[1] += 10f;
        } else if (height >= 0f) {
            weighted[0] += height;
            weighted[1] += 1f;
        }
    }
}
