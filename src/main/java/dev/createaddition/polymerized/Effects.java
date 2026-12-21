package dev.createaddition.polymerized;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Sounds and particles that Create Additions produces on the client (a looping hum, item particles).
 * A client without the mod never runs that code, so the server sends the same effects instead.
 */
final class Effects {
    private Effects() {}

    /** A hum that follows the kinetic speed: restarted every {@code ticks} while the block is turning. */
    static Supplier<DisplayHolder.Extra> hum(String soundId, float volume, int ticks) {
        return () -> new DisplayHolder.Extra() {
            private int cooldown;

            @Override
            public void tick(ServerLevel level, BlockPos pos, float speed) {
                if (!Config.motorHum()) return;
                if (speed == 0f) {
                    cooldown = 0;
                    return;
                }
                if (cooldown-- > 0) return;
                cooldown = ticks;
                SoundEvent sound = BuiltInRegistries.SOUND_EVENT.getValue(Identifier.parse(soundId));
                if (sound != null) level.playSound(null, pos, sound, SoundSource.BLOCKS, volume, 1f);
            }
        };
    }

    /** The item particles the rolling mill throws off while it presses (RollingMillBlockEntity#spawnParticles). */
    static Supplier<DisplayHolder.Extra> rollingMillParticles() {
        return () -> (level, pos, speed) -> {
            if (!Config.particles() || speed == 0f || level.getGameTime() % 2 != 0) return;
            try {
                BlockEntity be = level.getBlockEntity(pos);
                if (be == null) return;
                if ((int) be.getClass().getField("timer").get(be) <= 0) return;

                Field field = be.getClass().getDeclaredField("inputInv");
                field.setAccessible(true);
                Object inventory = field.get(be);
                Method getItem = inventory.getClass().getMethod("getItem", int.class);
                getItem.setAccessible(true);
                ItemStack stack = (ItemStack) getItem.invoke(inventory, 0);
                if (stack == null || stack.isEmpty()) return;

                double angle = level.getRandom().nextDouble() * Math.PI * 2;
                Vec3 offset = new Vec3(Math.sin(angle) * 0.5, 0, Math.cos(angle) * 0.5);
                double turn = Math.toRadians(speed > 0f ? 25 : -25);
                Vec3 target = new Vec3(
                        offset.x * Math.cos(turn) + offset.z * Math.sin(turn), 0,
                        -offset.x * Math.sin(turn) + offset.z * Math.cos(turn));
                Vec3 velocity = target.subtract(offset);
                Vec3 centre = Vec3.atCenterOf(pos).add(offset);

                // With a count of zero the three "spread" values are the velocity of a single particle.
                level.sendParticles(new ItemParticleOption(ParticleTypes.ITEM, ItemStackTemplate.fromNonEmptyStack(stack)),
                        centre.x, centre.y, centre.z, 0, velocity.x, velocity.y, velocity.z, 1.0);
            } catch (ReflectiveOperationException | RuntimeException e) {
                // The block entity does not look as expected: no particles, nothing else to do.
            }
        };
    }
}
