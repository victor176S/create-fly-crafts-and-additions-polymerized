package dev.createaddition.polymerized;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The information Create Additions shows with the engineer's goggles (energy used or produced, stored
 * energy, network usage, time remaining), built on the server for Create Polymerized's overlay.
 *
 * The original builds these lines in client classes that the server cannot run, so the numbers are
 * read from the block entities by reflection and the lines are rebuilt here with the same wording.
 * The values the original receives by packet (network usage, time remaining) are collected by letting
 * the block entity answer its "observe" request while {@link GogglesCapture} swallows the packets.
 */
final class AddonGoggles {
    private AddonGoggles() {}

    private static final String BASE = "com.mrh0.createaddition.";
    private static final String POLY_CONTENT = "com.zurrtum.create.infrastructure.polymer.hud.PolymerGogglesContent";
    private static final String POLY_OVERLAY = "com.zurrtum.create.infrastructure.polymer.hud.PolymerGogglesOverlay";

    private enum Kind { MOTOR, SERVO, ALTERNATOR, PUMP, CONNECTOR, RELAY, ACCUMULATOR, TESLA, BURNER }

    private static boolean failed;

    static List<Component> tooltip(ServerPlayer player) {
        if (failed || !Config.goggles()) return null;
        try {
            return build(player);
        } catch (Throwable t) {
            failed = true;
            CreateAdditionPolymerized.LOGGER.warn("The goggles information for Create Additions is disabled: {}", t.toString());
            return null;
        }
    }

    private static List<Component> build(ServerPlayer player) throws Exception {
        BlockHitResult hit = (BlockHitResult) callStatic(cls("com.zurrtum.create.infrastructure.polymer.PolymerReach"), "targetBlock", player);
        if (hit == null) return null;
        if (!(player.level() instanceof ServerLevel level)) return null;
        BlockPos pos = hit.getBlockPos();
        if (!level.isLoaded(pos)) return null;
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null) return null;
        if (!CreateAdditionPolymerized.TARGET.equals(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(be.getType()).getNamespace())) return null;

        Kind kind = kindOf(be);
        if (kind == null) return null;

        // All of these need the goggles, exactly as in the original.
        boolean wearing = (boolean) callStatic(cls("com.zurrtum.create.content.equipment.goggles.GogglesItem"),
                "isWearingGoggles", player);
        if (!wearing) return List.of();

        List<Component> lines = new ArrayList<>();
        switch (kind) {
            case MOTOR -> {
                baseKinetic(be, lines, true);
                int rpm = (int) Math.round(Math.abs(num(tryCall(be, "getGeneratedSpeed", num(call(be, "getSpeed"))))));
                energy(lines, "createaddition.tooltip.energy.consumption", "Energy Usage:", consumption(rpm), true);
            }
            case SERVO -> {
                baseKinetic(be, lines, false);
                int rpm = (int) Math.round(Math.abs(num(call(be, "getSpeed"))));
                energy(lines, "createaddition.tooltip.energy.consumption", "Energy Usage:", consumption(rpm), true);
            }
            case ALTERNATOR -> {
                baseKinetic(be, lines, false);
                int rpm = (boolean) call(be, "isSpeedRequirementFulfilled") ? (int) num(call(be, "getSpeed")) : 0;
                long produced = num(callStatic(be.getClass(), "getEnergyProductionRate", rpm));
                energy(lines, "createaddition.tooltip.energy.production", "Energy Generated:", produced, true);
            }
            case PUMP -> {
                baseKinetic(be, lines, false);
                energy(lines, "createaddition.tooltip.energy.consumption", "Energy Usage:", num(call(be, "getEnergyConsumption")), true);
            }
            case CONNECTOR -> {
                observe(player, be, pos, 0);
                add(lines, text("createaddition.tooltip.connector.info", "Connector Info:").withStyle(ChatFormatting.WHITE));
                add(lines, text("createaddition.tooltip.energy.mode", "Mode:").withStyle(ChatFormatting.GRAY));
                add(lines, Component.literal(" ").append(connectorMode(be)).withStyle(ChatFormatting.AQUA));
                networkUsage(lines);
            }
            case RELAY -> {
                int node = (int) call(be, "getAvailableNode", hit.getLocation());
                observe(player, be, pos, node);
                add(lines, text("createaddition.tooltip.relay.info", "Relay Info:").withStyle(ChatFormatting.WHITE));
                add(lines, text("createaddition.tooltip.energy.selected", "Focused Connector:").withStyle(ChatFormatting.GRAY));
                boolean input = (boolean) call(be, "isNodeInput", node);
                add(lines, Component.literal(" ").append(input
                        ? text("createaddition.tooltip.energy.push", "Push")
                        : text("createaddition.tooltip.energy.pull", "Pull")).withStyle(ChatFormatting.AQUA));
                networkUsage(lines);
            }
            case ACCUMULATOR -> {
                Object controller = call(be, "getControllerBE");
                if (controller == null) return List.of();
                Object energy = call(controller, "getEnergy");
                add(lines, text("createaddition.tooltip.accumulator.info", "Accumulator Info:").withStyle(ChatFormatting.WHITE));
                add(lines, text("createaddition.tooltip.energy.stored", "Stored Energy:").withStyle(ChatFormatting.GRAY));
                add(lines, Component.literal(" " + format(num(call(energy, "getAmount"))) + symbol()).withStyle(ChatFormatting.AQUA));
                add(lines, text("createaddition.tooltip.energy.capacity", "Capacity:").withStyle(ChatFormatting.GRAY));
                add(lines, Component.literal(" " + format(num(call(energy, "getCapacity"))) + symbol()).withStyle(ChatFormatting.AQUA));
            }
            case TESLA -> {
                observe(player, be, pos, 0);
                int remaining = GogglesCapture.timeRemaining == null ? 0 : GogglesCapture.timeRemaining;
                if (remaining == 0 || (remaining > 0 && remaining <= 20)) return List.of();
                String time = remaining == -1 ? (supported('\u221E') ? "\u221E" : "inf") : formatTime(remaining);
                add(lines, text("createaddition.tooltip.charging.info", "Tesla Coil Info:").withStyle(ChatFormatting.WHITE));
                add(lines, Component.literal(" ")
                        .append(text("createaddition.tooltip.charging.time_remaining", "Charge Time Remaining:").withStyle(ChatFormatting.GRAY))
                        .append(Component.literal(" " + time).withStyle(ChatFormatting.AQUA)));
            }
            case BURNER -> {
                observe(player, be, pos, 0);
                int remaining = GogglesCapture.timeRemaining == null ? 0 : GogglesCapture.timeRemaining;
                add(lines, text("createaddition.tooltip.liquid_burning.info", "Liquid Blaze Burner Info:").withStyle(ChatFormatting.WHITE));
                if (remaining > 20) {
                    add(lines, Component.literal(" ")
                            .append(text("createaddition.tooltip.liquid_burning.time_remaining", "Burn Time Remaining:").withStyle(ChatFormatting.GRAY))
                            .append(Component.literal(" " + formatTime(remaining)).withStyle(ChatFormatting.AQUA)));
                }
            }
        }

        int max = maxLines();
        return lines.size() > max ? List.copyOf(lines.subList(0, max)) : List.copyOf(lines);
    }

    // ---- which block entity is it ------------------------------------------------------------------

    private static Kind kindOf(BlockEntity be) {
        String name = be.getClass().getSimpleName();
        if (is(be, BASE + "blocks.connector.base.AbstractConnectorBlockEntity")) return Kind.CONNECTOR;
        return switch (name) {
            case "ElectricMotorBlockEntity" -> Kind.MOTOR;
            case "ServoMotorBlockEntity" -> Kind.SERVO;
            case "AlternatorBlockEntity" -> Kind.ALTERNATOR;
            case "ElectricPumpBlockEntity" -> Kind.PUMP;
            case "RedstoneRelayBlockEntity" -> Kind.RELAY;
            case "ModularAccumulatorBlockEntity" -> Kind.ACCUMULATOR;
            case "TeslaCoilBlockEntity" -> Kind.TESLA;
            case "LiquidBlazeBurnerBlockEntity" -> Kind.BURNER;
            default -> null;
        };
    }

    private static boolean is(Object o, String className) {
        try {
            return cls(className).isInstance(o);
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    // ---- lines -------------------------------------------------------------------------------------

    /** Create's own stress and speed lines, produced by Create Polymerized's overlay code. */
    private static void baseKinetic(BlockEntity be, List<Component> lines, boolean generating) throws Exception {
        Class<?> content = cls(POLY_CONTENT);
        callStatic(content, generating ? "generatingGoggles" : "kineticGoggles", be, lines);
    }

    private static void energy(List<Component> lines, String key, String fallback, long value, boolean perTick) throws Exception {
        add(lines, text(key, fallback).withStyle(ChatFormatting.GRAY));
        add(lines, Component.literal(" " + format(value) + symbol() + "/t ").withStyle(ChatFormatting.AQUA)
                .append(text("create.gui.goggles.at_current_speed", "at current speed").withStyle(ChatFormatting.DARK_GRAY)));
    }

    private static void networkUsage(List<Component> lines) throws Exception {
        add(lines, text("createaddition.tooltip.energy.usage", "Network Usage:").withStyle(ChatFormatting.GRAY));
        int usage = GogglesCapture.buffer == null ? 0 : GogglesCapture.buffer;
        add(lines, Component.literal(" " + format(usage) + symbol() + "/t").withStyle(ChatFormatting.AQUA));
    }

    private static Component connectorMode(BlockEntity be) throws Exception {
        BlockState state = be.getBlockState();
        for (Property<?> property : state.getProperties()) {
            if (!property.getName().equals("mode")) continue;
            Object value = state.getValue(property);
            try {
                Object tooltip = call(value, "getTooltip");
                if (tooltip instanceof Component component) return component;
            } catch (ReflectiveOperationException ignored) {
                // fall back to the enum name below
            }
            return Component.literal(value.toString());
        }
        return Component.empty();
    }

    private static void add(List<Component> lines, Component content) {
        lines.add(Component.literal("    ").append(content));
    }

    /** The translation if the server knows the key, otherwise the English text. */
    private static MutableComponent text(String key, String fallback) {
        return Language.getInstance().has(key) ? Component.translatable(key) : Component.literal(fallback);
    }

    private static long consumption(int rpm) throws Exception {
        Class<?> motor = cls(BASE + "blocks.electric_motor.ElectricMotorBlockEntity");
        return num(callStatic(motor, "getEnergyConsumptionRate", rpm));
    }

    private static String format(long n) throws Exception {
        Class<?> util = cls(BASE + "util.Util");
        return (String) callStatic(util, "format", n);
    }

    private static String formatTime(int ticks) throws Exception {
        Class<?> util = cls(BASE + "util.Util");
        return (String) callStatic(util, "formatTime", ticks);
    }

    /**
     * Create Polymerized draws the overlay with its own font, built from the vanilla one, and shows "?" for
     * any character that font lacks (the lightning bolt is not in it). Use the bolt only if it is there.
     */
    private static String symbol() {
        String configured = Config.energySymbol();
        if (configured != null) return configured;
        return supported('\u26A1') ? "\u26A1" : "FE";
    }

    private static boolean supported(int codepoint) {
        try {
            if (advancesField == null) {
                advancesField = cls(POLY_OVERLAY).getDeclaredField("advances");
                advancesField.setAccessible(true);
            }
            return advancesField.get(null) instanceof Map<?, ?> map && map.containsKey(codepoint);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    private static int maxLines() {
        if (maxLines < 0) {
            try {
                maxLines = (int) cls(POLY_OVERLAY).getField("MAX_LINES").get(null);
            } catch (ReflectiveOperationException | RuntimeException e) {
                maxLines = 10;
            }
        }
        return maxLines;
    }

    // ---- asking the block entity ---------------------------------------------------------------------

    /** Makes the block entity answer the way it does when a client with the mod looks at it. */
    private static void observe(ServerPlayer player, BlockEntity be, BlockPos pos, int node) throws Exception {
        Constructor<?> constructor = CONSTRUCTORS.get("observe");
        if (constructor == null) {
            constructor = cls(BASE + "network.ObservePacketPayload").getConstructor(BlockPos.class, int.class);
            CONSTRUCTORS.put("observe", constructor);
        }
        Object packet = constructor.newInstance(pos, node);
        GogglesCapture.begin();
        try {
            call(be, "onObserved", player, packet);
        } finally {
            GogglesCapture.end();
        }
    }

    // ---- small reflection helpers ----------------------------------------------------------------------

    private static Object call(Object target, String name, Object... args) throws Exception {
        return invoke(target.getClass(), target, name, args);
    }

    private static Object tryCall(Object target, String name, Object fallback) {
        try {
            return call(target, name);
        } catch (Exception e) {
            return fallback;
        }
    }

    private static Object callStatic(Class<?> type, String name, Object... args) throws Exception {
        return invoke(type, null, name, args);
    }

    private static final Map<String, Class<?>> CLASSES = new HashMap<>();
    private static final Map<String, Method> METHODS = new HashMap<>();
    private static final Map<String, Constructor<?>> CONSTRUCTORS = new HashMap<>();
    private static Field advancesField;
    private static int maxLines = -1;

    /** Looking classes, methods and fields up by name is slow, and this runs every tick while someone looks at a block. */
    private static Class<?> cls(String name) throws ClassNotFoundException {
        Class<?> found = CLASSES.get(name);
        if (found == null) {
            found = Class.forName(name, false, AddonGoggles.class.getClassLoader());
            CLASSES.put(name, found);
        }
        return found;
    }

    private static Object invoke(Class<?> type, Object target, String name, Object[] args) throws Exception {
        StringBuilder key = new StringBuilder(type.getName()).append('#').append(name).append(target == null ? "/s" : "/i");
        for (Object arg : args) key.append(',').append(arg == null ? "null" : arg.getClass().getName());

        Method method = METHODS.get(key.toString());
        if (method == null) {
            method = findMethod(type, target == null, name, args);
            METHODS.put(key.toString(), method);
        }
        return method.invoke(target, args);
    }

    private static Method findMethod(Class<?> type, boolean wantStatic, String name, Object[] args) throws NoSuchMethodException {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            for (Method method : c.getDeclaredMethods()) {
                if (!method.getName().equals(name) || method.getParameterCount() != args.length) continue;
                if (wantStatic != Modifier.isStatic(method.getModifiers())) continue;
                if (!accepts(method.getParameterTypes(), args)) continue;
                method.setAccessible(true);
                return method;
            }
        }
        // public methods that only exist on an interface or a default implementation
        for (Method method : type.getMethods()) {
            if (!method.getName().equals(name) || method.getParameterCount() != args.length) continue;
            if (!accepts(method.getParameterTypes(), args)) continue;
            method.setAccessible(true);
            return method;
        }
        throw new NoSuchMethodException(type.getName() + "#" + name);
    }

    /** Like Java's own call rules: an Integer may be passed to an int, long, float or double parameter. */
    private static boolean accepts(Class<?>[] types, Object[] args) {
        for (int i = 0; i < types.length; i++) {
            Class<?> type = types[i];
            Object arg = args[i];
            if (arg == null) {
                if (type.isPrimitive()) return false;
            } else if (type.isPrimitive()) {
                if (!widens(arg, type)) return false;
            } else if (!type.isInstance(arg)) {
                return false;
            }
        }
        return true;
    }

    private static boolean widens(Object arg, Class<?> primitive) {
        if (primitive == boolean.class) return arg instanceof Boolean;
        int from = rank(arg.getClass());
        int to = rank(primitive);
        return from > 0 && to > 0 && from <= to;
    }

    private static int rank(Class<?> type) {
        if (type == byte.class || type == Byte.class) return 1;
        if (type == short.class || type == Short.class) return 2;
        if (type == int.class || type == Integer.class) return 3;
        if (type == long.class || type == Long.class) return 4;
        if (type == float.class || type == Float.class) return 5;
        if (type == double.class || type == Double.class) return 6;
        return -1;
    }

    private static long num(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }
}
