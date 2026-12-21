package dev.createaddition.polymerized;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ManualAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * The wire a player drags from a connector to the next one after clicking the first with a spool.
 * The original draws it on the client from the spool's stored position. Here the server draws it,
 * for that player only, and updates it every tick as they move.
 */
final class HeldWires {
    private HeldWires() {}

    private record Pending(BlockPos pos, int node, String type) {}

    private static final class Held {
        final ServerLevel level;
        final BlockPos pos;
        final String type;
        final ElementHolder holder = new ElementHolder();
        final ManualAttachment attachment;
        final List<ItemDisplayElement> elements = new ArrayList<>();

        Held(ServerLevel level, BlockPos pos, String type) {
            this.level = level;
            this.pos = pos;
            this.type = type;
            this.attachment = new ManualAttachment(holder, level, () -> Vec3.atCenterOf(pos));
        }

        void destroy() {
            holder.destroy();
            attachment.destroy();
        }
    }

    private static final Map<UUID, Held> HELD = new HashMap<>();

    private static boolean initialised;
    private static MethodHandle spoolNode;     // Util.getWireNodeOfSpools(ItemStack...)
    private static MethodHandle isRemover;     // WireSpool.isRemover(Item)
    private static Field tripleA, tripleB, tripleC;

    private static void init() {
        if (initialised) return;
        initialised = true;
        try {
            ClassLoader loader = HeldWires.class.getClassLoader();
            Class<?> util = Class.forName("com.mrh0.createaddition.util.Util", false, loader);
            Class<?> triple = Class.forName("com.mrh0.createaddition.util.Util$Triple", false, loader);
            Class<?> spool = Class.forName("com.mrh0.createaddition.item.WireSpool", false, loader);
            var lookup = MethodHandles.publicLookup();
            spoolNode = lookup.findStatic(util, "getWireNodeOfSpools", MethodType.methodType(triple, ItemStack[].class)).asFixedArity();
            isRemover = lookup.findStatic(spool, "isRemover", MethodType.methodType(boolean.class, Item.class));
            tripleA = triple.getField("a");
            tripleB = triple.getField("b");
            tripleC = triple.getField("c");
        } catch (ReflectiveOperationException | RuntimeException e) {
            CreateAdditionPolymerized.LOGGER.warn("Cannot read held spools, the wire in hand will not be drawn: {}", e.toString());
            spoolNode = null;
        }
    }

    private static Pending pending(ItemStack stack) {
        init();
        if (spoolNode == null || stack.isEmpty()) return null;
        try {
            if ((boolean) isRemover.invoke(stack.getItem())) return null;
            Object triple = spoolNode.invoke(new ItemStack[] {stack});
            if (triple == null) return null;
            BlockPos pos = (BlockPos) tripleA.get(triple);
            int node = (Integer) tripleB.get(triple);
            String type = ((Enum<?>) tripleC.get(triple)).name().toLowerCase(Locale.ROOT);
            return pos == null ? null : new Pending(pos.immutable(), node, type);
        } catch (Throwable t) {
            return null;
        }
    }

    static void tick(MinecraftServer server) {
        if (!Config.renderWires()) {
            HELD.values().forEach(Held::destroy);
            HELD.clear();
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) update(player);
        HELD.entrySet().removeIf(entry -> {
            if (server.getPlayerList().getPlayer(entry.getKey()) != null) return false;
            entry.getValue().destroy();
            return true;
        });
    }

    private static void update(ServerPlayer player) {
        UUID id = player.getUUID();
        Held held = HELD.get(id);
        Pending pending = pending(player.getMainHandItem());
        if (pending == null || !(player.level() instanceof ServerLevel level)) {
            stop(id, held);
            return;
        }
        Vec3 offset = Wires.nodeOffset(level, pending.pos(), pending.node());
        if (offset == null) {
            stop(id, held);
            return;
        }

        if (held == null || held.level != level || !held.pos.equals(pending.pos()) || !held.type.equals(pending.type())) {
            if (held != null) held.destroy();
            held = new Held(level, pending.pos(), pending.type());
            held.holder.startWatching(player);
            HELD.put(id, held);
        }

        // From the hand that holds the spool: about waist height, a bit to the side and in front.
        // (The original starts half a block off the player's feet position, which looks nowhere near the hand.)
        double yaw = Math.toRadians(player.getYRot());
        boolean right = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT;
        double side = right ? 0.35 : -0.35;
        double forward = 0.4;
        double height = player.isShiftKeyDown() ? 0.8 : 1.0;
        Vec3 start = player.position().add(
                -Math.sin(yaw) * forward - Math.cos(yaw) * side,
                height,
                Math.cos(yaw) * forward - Math.sin(yaw) * side);
        Vec3 end = Vec3.atCenterOf(pending.pos()).add(offset);
        double distance = start.distanceTo(end);
        List<Wires.Segment> segments = Wires.segments(new Wires.Wire(start, end, pending.type(), distance, false),
                Vec3.atCenterOf(pending.pos()));

        if (held.elements.size() != segments.size()) {
            for (ItemDisplayElement element : held.elements) held.holder.removeElement(element);
            held.elements.clear();
            for (Wires.Segment segment : segments) {
                ItemDisplayElement element = new ItemDisplayElement(Rotors.stackFor(segment.model()));
                element.setItemDisplayContext(ItemDisplayContext.NONE);
                element.setInterpolationDuration(1);
                held.holder.addElement(element);
                held.elements.add(element);
            }
        }
        for (int i = 0; i < segments.size(); i++) {
            Wires.Segment segment = segments.get(i);
            ItemDisplayElement element = held.elements.get(i);
            element.setOffset(segment.position());
            element.setLeftRotation(segment.rotation());
            element.setScale(new Vector3f(1f, 1f, segment.length() + Wires.OVERLAP));
            element.startInterpolation();
        }
        held.attachment.tick();
    }

    private static void stop(UUID id, Held held) {
        if (held == null) return;
        held.destroy();
        HELD.remove(id);
    }
}
