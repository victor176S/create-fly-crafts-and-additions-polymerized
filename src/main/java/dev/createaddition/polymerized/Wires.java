package dev.createaddition.polymerized;

import java.io.ByteArrayOutputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Draws Create Additions wires between connectors with thin display entities.
 *
 * Wires live in the connector block entities, which implement IWireNode: for every node they know
 * the remote position, the wire type and where on the block the wire attaches. That is read here by
 * reflection, so the patch does not link against Create Additions. The curve is the same one the
 * original client renderer draws (a catenary-like drop plus a sag), cut into short straight
 * segments, each a stretched display entity with a tiny coloured model.
 */
final class Wires {
    private Wires() {}

    /** Blocks that hold wire nodes and should draw them. */
    private static final Set<String> BLOCKS = Set.of("connector", "small_light_connector", "large_connector", "redstone_relay");

    private static final String NODE_CLASS = "com.mrh0.createaddition.energy.IWireNode";
    private static final String TYPE_CLASS = "com.mrh0.createaddition.energy.WireType";

    /** Wire colours from WireType (copper, gold, electrum, festive). */
    private static final Map<String, int[]> COLORS = Map.of(
            "copper", new int[] {78, 37, 30},
            "gold", new int[] {88, 66, 37},          // swapped with electrum: checked in game against the original
            "electrum", new int[] {98, 83, 29},
            "festive", new int[] {26, 94, 12});

    /** The original sags by 0.5 * distance / this length (its small connector limit, 16 by default). */
    private static final double SAG_REFERENCE_LENGTH = 16.0;
    private static final double SAG = 0.5;
    /** A little longer than the segment so neighbouring segments overlap and leave no gaps. */
    static final float OVERLAP = 0.02f;

    record Wire(Vec3 start, Vec3 end, String type, double distance, boolean remoteLoaded) {}

    static boolean isWireBlock(String path) {
        return BLOCKS.contains(path);
    }

    // ---- resource pack ------------------------------------------------------------------------

    /** Adds one tiny model, item definition and texture per wire type and shade to the pack. */
    static void registerAssets() {
        for (Map.Entry<String, int[]> entry : COLORS.entrySet()) {
            for (int shade = 0; shade < 2; shade++) {
                String name = entry.getKey() + "_" + (shade == 0 ? "a" : "b");
                float factor = (shade == 0 ? 1f : 0.7f) * Config.wireBrightness();   // the original darkens every other segment
                int[] c = entry.getValue();

                byte[] png = png(clamp(c[0] * factor), clamp(c[1] * factor), clamp(c[2] * factor));
                // Textures of block and item models are only picked up from textures/block and textures/item.
                Rotors.putRaw("assets/" + Rotors.NS + "/textures/block/wire/" + name + ".png", png);

                String texture = Rotors.NS + ":block/wire/" + name;
                String face = "{\"uv\":[0,0,2,2],\"texture\":\"#0\"}";
                String model = "{\"textures\":{\"0\":\"" + texture + "\",\"particle\":\"" + texture + "\"},"
                        + "\"elements\":[{\"from\":[7.75,7.75,0],\"to\":[8.25,8.25,16],\"faces\":{"
                        + "\"north\":" + face + ",\"south\":" + face + ",\"east\":" + face + ","
                        + "\"west\":" + face + ",\"up\":" + face + ",\"down\":" + face + "}}]}";
                Rotors.putRaw("assets/" + Rotors.NS + "/models/block/wire/" + name + ".json", model.getBytes(StandardCharsets.UTF_8));
                String item = "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"" + Rotors.NS + ":block/wire/" + name + "\"}}";
                Rotors.putRaw("assets/" + Rotors.NS + "/items/wire/" + name + ".json", item.getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    private static int clamp(float value) {
        return Math.max(0, Math.min(255, Math.round(value)));
    }

    /** A 2x2 solid-colour PNG, written by hand so it needs no image library on the server. */
    private static byte[] png(int r, int g, int b) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});

        ByteBuffer header = ByteBuffer.allocate(13);
        header.putInt(2).putInt(2).put((byte) 8).put((byte) 2).put((byte) 0).put((byte) 0).put((byte) 0);
        chunk(out, "IHDR", header.array());

        byte[] raw = new byte[2 * (1 + 2 * 3)];                  // per row: filter byte + two RGB pixels
        for (int row = 0; row < 2; row++) {
            int o = row * 7;
            for (int px = 0; px < 2; px++) {
                raw[o + 1 + px * 3] = (byte) r;
                raw[o + 2 + px * 3] = (byte) g;
                raw[o + 3 + px * 3] = (byte) b;
            }
        }
        Deflater deflater = new Deflater();
        deflater.setInput(raw);
        deflater.finish();
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        byte[] buffer = new byte[64];
        while (!deflater.finished()) {
            compressed.write(buffer, 0, deflater.deflate(buffer));
        }
        deflater.end();
        chunk(out, "IDAT", compressed.toByteArray());
        chunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    private static void chunk(ByteArrayOutputStream out, String type, byte[] data) {
        byte[] name = type.getBytes(StandardCharsets.US_ASCII);
        out.writeBytes(ByteBuffer.allocate(4).putInt(data.length).array());
        out.writeBytes(name);
        out.writeBytes(data);
        CRC32 crc = new CRC32();
        crc.update(name);
        crc.update(data);
        out.writeBytes(ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
    }

    // ---- reading wires from block entities ----------------------------------------------------

    private static boolean initialised;
    private static Class<?> nodeClass;
    private static MethodHandle nodeCount, hasConnection, nodePos, nodeType, nodeOffset, otherIndex;

    private static void init() {
        if (initialised) return;
        initialised = true;
        try {
            ClassLoader loader = Wires.class.getClassLoader();
            nodeClass = Class.forName(NODE_CLASS, false, loader);
            Class<?> typeClass = Class.forName(TYPE_CLASS, false, loader);
            var lookup = MethodHandles.publicLookup();
            nodeCount = lookup.findVirtual(nodeClass, "getNodeCount", MethodType.methodType(int.class));
            hasConnection = lookup.findVirtual(nodeClass, "hasConnection", MethodType.methodType(boolean.class, int.class));
            nodePos = lookup.findVirtual(nodeClass, "getNodePos", MethodType.methodType(BlockPos.class, int.class));
            nodeType = lookup.findVirtual(nodeClass, "getNodeType", MethodType.methodType(typeClass, int.class));
            nodeOffset = lookup.findVirtual(nodeClass, "getNodeOffset", MethodType.methodType(Vec3.class, int.class));
            otherIndex = lookup.findVirtual(nodeClass, "getOtherNodeIndex", MethodType.methodType(int.class, int.class));
        } catch (ReflectiveOperationException | RuntimeException e) {
            CreateAdditionPolymerized.LOGGER.warn("Cannot read wire nodes, wires will not be drawn: {}", e.toString());
            nodeClass = null;
        }
    }

    /** Where on the block entity at {@code pos} the given node attaches, or null if it is not a wire node. */
    static Vec3 nodeOffset(ServerLevel level, BlockPos pos, int index) {
        init();
        if (nodeClass == null) return null;
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null || !nodeClass.isInstance(be)) return null;
        try {
            return (Vec3) nodeOffset.invoke(be, index);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * The wires this block should draw. Each wire is stored at both of its ends; when both ends are
     * loaded only the one with the smaller position draws it, so it is not drawn twice.
     */
    static List<Wire> read(ServerLevel level, BlockPos pos) {
        init();
        if (nodeClass == null) return List.of();
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null || !nodeClass.isInstance(be)) return List.of();

        List<Wire> out = new ArrayList<>();
        try {
            int count = (int) nodeCount.invoke(be);
            for (int i = 0; i < count; i++) {
                if (!(boolean) hasConnection.invoke(be, i)) continue;
                BlockPos remotePos = (BlockPos) nodePos.invoke(be, i);
                Object type = nodeType.invoke(be, i);
                Vec3 local = (Vec3) nodeOffset.invoke(be, i);
                if (remotePos == null || type == null || local == null) continue;

                BlockEntity remote = level.isLoaded(remotePos) ? level.getBlockEntity(remotePos) : null;
                boolean remoteIsNode = remote != null && nodeClass.isInstance(remote);
                if (remoteIsNode && pos.asLong() > remotePos.asLong()) continue;   // the other end draws it

                Vec3 remoteOffset = Vec3.ZERO;
                if (remoteIsNode) {
                    Vec3 offset = (Vec3) nodeOffset.invoke(remote, (int) otherIndex.invoke(be, i));
                    if (offset != null) remoteOffset = offset;
                }
                Vec3 start = Vec3.atCenterOf(remotePos).add(remoteOffset);
                Vec3 end = Vec3.atCenterOf(pos).add(local);
                double distance = Math.sqrt(pos.distSqr(remotePos));
                String name = ((Enum<?>) type).name().toLowerCase(java.util.Locale.ROOT);
                out.add(new Wire(start, end, name, distance, remoteIsNode));
            }
        } catch (Throwable t) {
            CreateAdditionPolymerized.LOGGER.warn("Could not read wires at {}: {}", pos, t.toString());
        }
        return out;
    }

    // ---- geometry ----------------------------------------------------------------------------

    /** One straight piece of a wire: where it stands (relative to {@code centre}), how it points and how long it is. */
    record Segment(Vec3 position, Quaternionf rotation, float length, String model) {}

    static List<Segment> segments(Wire wire, Vec3 centre) {
        List<Segment> out = new ArrayList<>();
        if (!COLORS.containsKey(wire.type())) return out;
        int count = Math.max(6, Math.min(16, (int) Math.ceil(wire.distance())));
        Vec3[] points = new Vec3[count + 1];
        for (int i = 0; i <= count; i++) points[i] = point(wire, (double) i / count);

        for (int i = 0; i < count; i++) {
            Vec3 a = points[i];
            Vec3 b = points[i + 1];
            Vec3 direction = b.subtract(a);
            double length = direction.length();
            if (length < 1.0e-4) length = 1.0e-4;   // keep the segment count stable while the player moves

            Quaternionf rotation = new Quaternionf().rotationTo(
                    0f, 0f, 1f, (float) (direction.x / length), (float) (direction.y / length), (float) (direction.z / length));
            // The original darkens every other segment, starting with the first.
            String model = Rotors.NS + ":wire/" + wire.type() + (i % 2 == 0 ? "_b" : "_a");
            out.add(new Segment(a.add(b).scale(0.5).subtract(centre), rotation, (float) length, model));
        }
        return out;
    }

    /** One display entity per straight segment of each wire, positioned relative to the block centre. */
    static List<DisplayHolder.Piece> pieces(List<Wire> wires, BlockPos pos) {
        List<DisplayHolder.Piece> out = new ArrayList<>();
        Vec3 centre = Vec3.atCenterOf(pos);
        for (Wire wire : wires) {
            for (Segment segment : segments(wire, centre)) {
                String model = segment.model();
                out.add(DisplayHolder.Piece.segment(() -> Rotors.stackFor(model), segment.rotation(),
                        new Vector3f(1f, 1f, segment.length() + OVERLAP), segment.position()));
            }
        }
        return out;
    }

    /** The original renderer's curve, from the remote node (part 0) to this one (part 1). */
    private static Vec3 point(Wire wire, double part) {
        Vec3 v = wire.end().subtract(wire.start());
        double drop = v.y > 0.0 ? v.y * part * part : v.y - v.y * (1.0 - part) * (1.0 - part);
        double sag = Math.sin(-part * Math.PI) * (SAG * wire.distance() / SAG_REFERENCE_LENGTH);
        return wire.start().add(v.x * part, drop + sag, v.z * part);
    }

    /** A cheap fingerprint, so the pieces are only rebuilt when something about the wires changed. */
    static String signature(List<Wire> wires) {
        StringBuilder sb = new StringBuilder();
        for (Wire w : wires) {
            sb.append(w.type()).append(w.remoteLoaded()).append(w.start()).append(w.end()).append(';');
        }
        return sb.toString();
    }
}
