package dev.createaddition.polymerized;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.BlockBoundAttachment;
import eu.pb4.polymer.virtualentity.api.attachment.HolderAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Display entities for one block. The pieces are rebuilt whenever the block changes state without
 * being replaced (rotated with a wrench, powered, connection mode...), because Polymer keeps the
 * same holder in that case. Pieces with an axis spin at the speed of the kinetic block entity.
 */
final class DisplayHolder extends ElementHolder {
    /**
     * One display entity. {@code axis} is null for static pieces; otherwise it is the local axis the
     * piece spins around and {@code direction} is -1 or 1. {@code offset} is the position of that axis
     * relative to the block centre, in blocks, before the pose rotation.
     */
    record Piece(Supplier<ItemStack> stack, Quaternionf pose, Vector3f offset, Vector3f axis, float direction,
                 Vector3f scale, Vec3 position) {
        static Piece fixed(Supplier<ItemStack> stack, Quaternionf pose) {
            return new Piece(stack, pose, new Vector3f(), null, 0f, null, null);
        }

        /** A stretched piece (a wire segment) standing at {@code position}, relative to the block centre. */
        static Piece segment(Supplier<ItemStack> stack, Quaternionf pose, Vector3f scale, Vec3 position) {
            return new Piece(stack, pose, new Vector3f(), null, 0f, scale, position);
        }

        boolean spins() {
            return axis != null;
        }
    }

    private final ServerLevel level;
    private final BlockPos pos;
    private final Function<BlockState, List<Piece>> layout;
    private final List<ItemDisplayElement> built = new ArrayList<>();
    private final List<ItemDisplayElement> spinElements = new ArrayList<>();
    private final List<Piece> spinPieces = new ArrayList<>();
    /** Extra server-side behaviour of a block (hum, particles), called every tick with the kinetic speed. */
    interface Extra {
        void tick(ServerLevel level, BlockPos pos, float speed);
    }

    private final Extra extra;
    private final IntSupplier watcher;
    private int lastWatch = Integer.MIN_VALUE;
    private int watchTicks;
    private final boolean drawsWires;
    private BlockState state;
    private List<Piece> wirePieces = List.of();
    private String wireSignature = "";
    private int ticks;
    private float angle;

    DisplayHolder(ServerLevel level, BlockPos pos, BlockState state, Function<BlockState, List<Piece>> layout,
                  boolean drawsWires, Supplier<Extra> extraFactory, IntSupplier watcher) {
        this.level = level;
        this.pos = pos.immutable();
        this.layout = layout;
        this.extra = extraFactory == null ? null : extraFactory.get();
        this.watcher = watcher;
        this.drawsWires = drawsWires && Config.renderWires();
        build(state);
    }

    private void build(BlockState state) {
        this.state = state;
        for (ItemDisplayElement element : built) removeElement(element);
        built.clear();
        spinElements.clear();
        spinPieces.clear();

        List<Piece> pieces = new ArrayList<>(layout.apply(state));
        pieces.addAll(wirePieces);
        for (Piece piece : pieces) {
            ItemDisplayElement element = new ItemDisplayElement(piece.stack().get());
            element.setItemDisplayContext(ItemDisplayContext.NONE);
            element.setLeftRotation(piece.pose());
            if (piece.offset().lengthSquared() > 0f) {
                // Translation is applied after the rotation, so the offset has to be rotated by the pose too.
                element.setTranslation(piece.pose().transform(new Vector3f(piece.offset())));
            }
            if (piece.scale() != null) element.setScale(piece.scale());
            if (piece.position() != null) element.setOffset(piece.position());
            if (piece.spins()) {
                element.setInterpolationDuration(1);
                spinElements.add(element);
                spinPieces.add(piece);
            }
            addElement(element);
            built.add(element);
        }
    }

    @Override
    public void notifyUpdate(HolderAttachment.UpdateType updateType) {
        super.notifyUpdate(updateType);
        if (updateType == BlockBoundAttachment.BLOCK_STATE_UPDATE
                && getAttachment() instanceof BlockBoundAttachment attachment) {
            build(attachment.getBlockState());
        }
    }

    /** Connections are made and broken by the block entity, which tells nobody, so look every half second. */
    private void pollWires() {
        List<Wires.Wire> wires = Wires.read(level, pos);
        String signature = Wires.signature(wires);
        if (signature.equals(wireSignature)) return;
        wireSignature = signature;
        wirePieces = Wires.pieces(wires, pos);
        build(state);
    }

    @Override
    protected void onTick() {
        super.onTick();
        if (drawsWires && ticks++ % 10 == 0) pollWires();
        // The look of some blocks depends on their neighbours (fluid height): rebuild when that value changes.
        if (watcher != null && watchTicks++ % 4 == 0) {
            int value = watcher.getAsInt();
            if (value != lastWatch) {
                lastWatch = value;
                build(state);
            }
        }
        if (spinElements.isEmpty() && extra == null) return;
        float speed = KineticSpeed.of(level, pos);
        if (extra != null) extra.tick(level, pos, speed);
        if (spinElements.isEmpty() || speed == 0f) return;

        // rpm * 360 degrees / 60 s / 20 ticks, kept under 180 so the client takes the short way round.
        // Sign convention checked in game against a creative motor; reverse_rotation=true flips every shaft.
        float step = speed * 0.3f * (Config.reverseRotation() ? -1f : 1f);
        step = Math.max(-170f, Math.min(170f, step));
        angle = (angle + step) % 360f;

        for (int i = 0; i < spinElements.size(); i++) {
            Piece piece = spinPieces.get(i);
            Quaternionf rotation = new Quaternionf(piece.pose()).rotateAxis(
                    (float) Math.toRadians(angle * piece.direction()),
                    piece.axis().x(), piece.axis().y(), piece.axis().z());
            spinElements.get(i).setLeftRotation(rotation);
            spinElements.get(i).startInterpolation();
        }
    }
}
