package dev.createaddition.polymerized;

import eu.pb4.polymer.core.api.block.PolymerBlock;
import eu.pb4.polymer.virtualentity.api.BlockWithElementHolder;
import eu.pb4.polymer.virtualentity.api.ElementHolder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Draws a block with display entities, while the client sees an invisible barrier (full
 * collision, does not hide neighbouring faces).
 *
 * - Blocks whose item model contains shafts (motor, alternator, rolling mill): a static body plus
 *   shafts that spin with the block's kinetic speed.
 * - Multipart blockstates (connectors, accumulator) and blocks that change look with their state (relay,
 *   barbed wire, Tesla coil): one display per matching part, built from the block models.
 * - Everything else: the block item's model as a single display.
 */
final class BlockDisplays {
    private BlockDisplays() {}

    static void register(Identifier id, Block block, Map<BlockState, List<BlockModels.Pose>> poses) {
        List<Rotors.Part> parts = Rotors.partsFor(id.getPath());
        boolean blockModels = parts.isEmpty()
                && (BlockModels.isMultipart(id.getPath()) || BlockModels.usesBlockModels(id.getPath()));
        boolean wires = Wires.isWireBlock(id.getPath());
        if (!parts.isEmpty()) {
            CreateAdditionPolymerized.LOGGER.info("{}: {} spinning part(s)", id, parts.size());
        }
        if (!parts.isEmpty() || blockModels) {
            // Item definitions for block models must exist before the resource pack is built,
            // not when the first block loads.
            poses.values().stream().flatMap(List::stream).map(BlockModels.Pose::model).distinct().forEach(Rotors::bodyFor);
        }

        // Sounds and particles the original makes on the client.
        Supplier<DisplayHolder.Extra> extra = switch (id.getPath()) {
            case "electric_motor", "alternator" -> Effects.hum("createaddition:electric_motor_buzz", 0.75f, 190);
            case "rolling_mill" -> Effects.rollingMillParticles();
            default -> null;
        };

        Function<BlockState, List<DisplayHolder.Piece>> layout =
                state -> pieces(block, parts, blockModels, poses.get(state));

        PolymerBlock.registerOverlay(block, (state, context) -> Blocks.BARRIER.defaultBlockState());
        BlockWithElementHolder.registerOverlay(block, new BlockWithElementHolder() {
            @Override
            public ElementHolder createElementHolder(ServerLevel level, BlockPos pos, BlockState state) {
                return new DisplayHolder(level, pos, state, layout, wires, extra, null);
            }

            @Override
            public boolean tickElementHolder(ServerLevel level, BlockPos pos, BlockState state) {
                return !parts.isEmpty() || wires || extra != null;
            }
        });
    }

    private static List<DisplayHolder.Piece> pieces(Block block, List<Rotors.Part> parts, boolean blockModels,
                                                    List<BlockModels.Pose> poses) {
        if (poses == null || poses.isEmpty()) {
            return List.of(DisplayHolder.Piece.fixed(() -> new ItemStack(block.asItem()), new Quaternionf()));
        }

        List<DisplayHolder.Piece> out = new ArrayList<>();
        if (!parts.isEmpty()) {
            BlockModels.Pose pose = poses.get(0);
            Quaternionf rotation = rotation(pose);
            out.add(DisplayHolder.Piece.fixed(() -> Rotors.stackFor(Rotors.bodyFor(pose.model())), rotation));
            for (Rotors.Part part : parts) {
                // Create turns things about the positive end of their axis. When the pose points this shaft
                // towards west, north or down, a positive angle about it would go the other way round.
                Vector3f world = rotation.transform(new Vector3f(part.axis()));
                float orientation = world.x() + world.y() + world.z() < 0f ? -1f : 1f;
                out.add(new DisplayHolder.Piece(() -> Rotors.stackFor(part.itemModel()), rotation, part.offset(),
                        part.axis(), (part.reverse() ? -1f : 1f) * orientation, null, null));
            }
        } else if (blockModels) {
            for (BlockModels.Pose pose : poses) {
                out.add(DisplayHolder.Piece.fixed(() -> Rotors.stackFor(Rotors.bodyFor(pose.model())), rotation(pose)));
            }
        } else {
            out.add(DisplayHolder.Piece.fixed(() -> new ItemStack(block.asItem()), rotation(poses.get(0))));
        }
        return out;
    }

    /** Blockstate rotation: x first, then y; y is clockwise seen from above, so both are negated for JOML. */
    private static Quaternionf rotation(BlockModels.Pose pose) {
        return new Quaternionf()
                .rotateY((float) Math.toRadians(-pose.y()))
                .rotateX((float) Math.toRadians(-pose.x()));
    }

    // ---- fluids ----------------------------------------------------------------------------------------

    static boolean isFluidBlock(String path) {
        return path.equals("seed_oil") || path.equals("bioethanol");
    }

    /**
     * The client sees water (so it swims and slows down as in the fluid), and a cube with the fluid's own
     * animated texture is drawn over it. Its height follows the block's "level" property.
     */
    static void registerFluid(Identifier id, Block block) {
        String name = id.getPath();
        String still = CreateAdditionPolymerized.TARGET + ":block/" + name + "_still";
        String flow = CreateAdditionPolymerized.TARGET + ":block/" + name + "_flow";
        String face = "{\"uv\":[0,0,16,16],\"texture\":\"#%s\"}";
        String model = "{\"textures\":{\"still\":\"" + still + "\",\"flow\":\"" + flow + "\",\"particle\":\"" + still + "\"},"
                + "\"elements\":[{\"from\":[0,0,0],\"to\":[16,16,16],\"faces\":{"
                + "\"up\":" + face.formatted("still") + ",\"down\":" + face.formatted("still") + ","
                + "\"north\":" + face.formatted("flow") + ",\"south\":" + face.formatted("flow") + ","
                + "\"east\":" + face.formatted("flow") + ",\"west\":" + face.formatted("flow") + "}}]}";
        String modelId = Rotors.NS + ":block/fluid/" + name;
        Rotors.putRaw("assets/" + Rotors.NS + "/models/block/fluid/" + name + ".json", model.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String itemModel = Rotors.bodyFor(modelId);

        PolymerBlock.registerOverlay(block, (state, context) -> StandIns.copyProperties(state, Blocks.WATER.defaultBlockState()));
        BlockWithElementHolder.registerOverlay(block, new BlockWithElementHolder() {
            @Override
            public ElementHolder createElementHolder(ServerLevel level, BlockPos pos, BlockState state) {
                return new DisplayHolder(level, pos, state, s -> fluidPieces(itemModel, level, pos, s), false, null,
                        () -> Math.round(FluidHeights.top(level, pos) * 1000f));
            }

            @Override
            public boolean tickElementHolder(ServerLevel level, BlockPos pos, BlockState state) {
                return true;
            }
        });
    }

    private static List<DisplayHolder.Piece> fluidPieces(String itemModel, ServerLevel level, BlockPos pos, BlockState state) {
        // The water underneath slopes towards its neighbours, so the cube has to be as high as the highest
        // corner of that surface, or the water shows over its top.
        float height = FluidHeights.top(level, pos);
        if (height <= 0f) {
            // Not in the world yet: use the level in the block state (0 source, 1-7 flowing, 8+ falling).
            int fluidLevel = 0;
            for (net.minecraft.world.level.block.state.properties.Property<?> property : state.getProperties()) {
                if (!property.getName().equals("level")) continue;
                try {
                    fluidLevel = Integer.parseInt(valueName(state, property));
                } catch (NumberFormatException ignored) {
                    // keep a full block
                }
            }
            height = fluidLevel >= 8 ? 1f : Math.max(0.12f, 1f - fluidLevel / 8f);
        }
        height = Math.min(1f, height + 0.004f);
        float finalHeight = height;
        return List.of(DisplayHolder.Piece.segment(() -> Rotors.stackFor(itemModel), new Quaternionf(),
                new Vector3f(1.002f, finalHeight, 1.002f), new Vec3(0, (finalHeight - 1f) / 2.0, 0)));
    }

    private static <T extends Comparable<T>> String valueName(BlockState state, net.minecraft.world.level.block.state.properties.Property<T> property) {
        return property.getName(state.getValue(property));
    }
}
