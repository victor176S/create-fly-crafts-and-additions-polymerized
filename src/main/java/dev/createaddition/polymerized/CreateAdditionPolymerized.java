package dev.createaddition.polymerized;

import eu.pb4.polymer.blocks.api.PolymerTexturedBlock;
import eu.pb4.polymer.core.api.block.PolymerBlock;
import eu.pb4.polymer.core.api.block.PolymerBlockUtils;
import eu.pb4.polymer.core.api.item.PolymerItem;
import eu.pb4.polymer.core.api.other.PolymerSoundEvent;
import eu.pb4.polymer.core.api.utils.PolymerSyncedObject;
import eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server-only Polymer patch for Create Fly: Crafts & Additions (namespace "createaddition").
 *
 * Every Create Additions registry entry is looked up by id, so nothing here links against
 * the addon. Entries are projected onto vanilla stand-ins (see {@link StandIns}); the
 * CAHandshake mixin removes the version check that would kick clients without the addon.
 */
public final class CreateAdditionPolymerized implements ModInitializer {
    public static final String TARGET = "createaddition";
    public static final Logger LOGGER = LoggerFactory.getLogger("createaddition-polymerized");

    @Override
    public void onInitialize() {
        Config.load();
        Wires.registerAssets();
        ServerTickEvents.END_SERVER_TICK.register(HeldWires::tick);
        int blocks = projectBlocks();
        int items = projectItems();
        int blockEntities = projectBlockEntities();
        int sounds = projectSounds();
        int effects = projectEffects();
        int fluids = projectFluids();
        LOGGER.info("Projected Create Additions: {} blocks, {} items, {} block entity types, {} sounds, {} effects, {} fluids",
                blocks, items, blockEntities, sounds, effects, fluids);
        auditOtherRegistries();

        // Item models: each projected item keeps its own item_model id (createaddition:<name>),
        // so adding the addon's assets to the generated pack is enough for clients that accept it.
        // Create's own assets are already added by Create Polymerized.
        if (PolymerResourcePackUtils.addModAssets(TARGET)) {
            LOGGER.info("Added {} assets to the Polymer resource pack", TARGET);
        } else {
            LOGGER.warn("Could not add {} assets to the Polymer resource pack", TARGET);
        }
    }

    private static int projectBlocks() {
        int count = 0;
        int cubeStates = 0;
        int displayBlocks = 0;
        for (Identifier id : idsOf(BuiltInRegistries.BLOCK)) {
            Block block = BuiltInRegistries.BLOCK.getValue(id);
            count++;

            // Fluids: water for the client, with the fluid's own texture drawn over it.
            if (BlockDisplays.isFluidBlock(id.getPath())) {
                BlockDisplays.registerFluid(id, block);
                displayBlocks++;
                LOGGER.info("Fluid display {}", id);
                continue;
            }

            // Blocks drawn by a display entity over an invisible barrier.
            Map<BlockState, List<BlockModels.Pose>> poses = BlockModels.poses(id, block);
            if (!poses.isEmpty()) {
                BlockDisplays.register(id, block, poses);
                displayBlocks++;
                LOGGER.info("Display model {}: {} states", id, poses.size());
                continue;
            }

            Block standIn = StandIns.block(id.getPath());
            // Cubes: state -> Polymer textured state, built from the addon's own blockstate JSON.
            Map<BlockState, BlockState> textured = BlockModels.cubes(id, block);
            if (!textured.isEmpty()) {
                cubeStates += textured.size();
                LOGGER.info("Textured cube {}: {} states", id, textured.size());
            }
            // PolymerTexturedBlock tells Polymer Blocks not to remap our textured states to its fallback.
            PolymerBlock.registerOverlay(block, (PolymerTexturedBlock) (state, context) -> {
                BlockState model = textured.get(state);
                if (model != null && (Config.assumeResourcePack() || PolymerResourcePackUtils.hasMainPack(context))) return model;
                return StandIns.copyProperties(state, standIn.defaultBlockState());
            });
        }
        LOGGER.info("Blocks: {} with display models, {} cube states", displayBlocks, cubeStates);
        return count;
    }

    private static int projectItems() {
        int count = 0;
        for (Identifier id : idsOf(BuiltInRegistries.ITEM)) {
            Item item = BuiltInRegistries.ITEM.getValue(id);
            Item standIn;
            if (item instanceof BlockItem blockItem) {
                Identifier blockId = BuiltInRegistries.BLOCK.getKey(blockItem.getBlock());
                Item fromBlock = StandIns.block(blockId.getPath()).asItem();
                standIn = fromBlock == Items.AIR ? StandIns.item(id.getPath()) : fromBlock;
            } else {
                standIn = StandIns.item(id.getPath());
            }
            Item finalStandIn = standIn;
            PolymerItem.registerOverlay(item, (stack, context) -> finalStandIn);
            count++;
        }
        return count;
    }

    private static int projectBlockEntities() {
        int count = 0;
        for (Identifier id : idsOf(BuiltInRegistries.BLOCK_ENTITY_TYPE)) {
            BlockEntityType<?> type = BuiltInRegistries.BLOCK_ENTITY_TYPE.getValue(id);
            PolymerBlockUtils.registerBlockEntity(type);
            count++;
        }
        return count;
    }

    private static int projectSounds() {
        int count = 0;
        for (Identifier id : idsOf(BuiltInRegistries.SOUND_EVENT)) {
            PolymerSoundEvent.registerOverlay(BuiltInRegistries.SOUND_EVENT.getValue(id), StandIns.sound(id.getPath()));
            count++;
        }
        return count;
    }

    private static int projectEffects() {
        int count = 0;
        for (Identifier id : idsOf(BuiltInRegistries.MOB_EFFECT)) {
            MobEffect effect = BuiltInRegistries.MOB_EFFECT.getValue(id);
            // null replacement = the client never sees the effect.
            PolymerSyncedObject.setSyncedObject(BuiltInRegistries.MOB_EFFECT, effect, (e, context) -> null);
            count++;
        }
        return count;
    }

    private static int projectFluids() {
        int count = 0;
        for (Identifier id : idsOf(BuiltInRegistries.FLUID)) {
            Fluid fluid = BuiltInRegistries.FLUID.getValue(id);
            Fluid replacement = id.getPath().startsWith("flowing_") ? Fluids.FLOWING_WATER : Fluids.WATER;
            PolymerSyncedObject.setSyncedObject(BuiltInRegistries.FLUID, fluid, (f, context) -> replacement);
            count++;
        }
        return count;
    }

    /** Logs every other registry that holds Create Additions entries, so gaps show up in the server log. */
    private static void auditOtherRegistries() {
        List<Registry<?>> handled = List.of(
                BuiltInRegistries.BLOCK, BuiltInRegistries.ITEM, BuiltInRegistries.BLOCK_ENTITY_TYPE,
                BuiltInRegistries.SOUND_EVENT, BuiltInRegistries.MOB_EFFECT, BuiltInRegistries.FLUID);
        for (Registry<?> registry : BuiltInRegistries.REGISTRY) {
            if (handled.contains(registry)) continue;
            long n = registry.keySet().stream().filter(id -> id.getNamespace().equals(TARGET)).count();
            if (n > 0) {
                LOGGER.warn("Not projected: {} holds {} {} entries. If a vanilla client cannot join, check this registry first.",
                        registry.key(), n, TARGET);
            }
        }
    }

    private static <T> List<Identifier> idsOf(Registry<T> registry) {
        List<Identifier> out = new ArrayList<>();
        for (Identifier id : registry.keySet()) {
            if (id.getNamespace().equals(TARGET)) out.add(id);
        }
        return out;
    }
}
