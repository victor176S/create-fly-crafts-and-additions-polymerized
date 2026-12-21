package dev.createaddition.polymerized;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * What vanilla clients see for each Create Additions entry. These are placeholders:
 * edit freely. Unknown paths fall back to an iron block / paper / silence, and
 * {@link #copyProperties} carries over any state property the stand-in also has
 * (facing, level, bites, ...).
 */
final class StandIns {
    private StandIns() {}

    static Block block(String path) {
        return switch (path) {
            case "electric_motor" -> Blocks.GOLD_BLOCK;
            case "servo_motor" -> Blocks.RAW_IRON_BLOCK;
            case "alternator" -> Blocks.RAW_COPPER_BLOCK;
            case "electric_pump" -> Blocks.CHISELED_STONE_BRICKS;
            case "rolling_mill" -> Blocks.POLISHED_ANDESITE;
            case "creative_energy" -> Blocks.CRYING_OBSIDIAN;
            case "connector", "small_light_connector", "large_connector" -> Blocks.END_ROD;
            case "redstone_relay" -> Blocks.REPEATER;
            case "chocolate_cake", "honey_cake" -> Blocks.CAKE;
            case "barbed_wire" -> Blocks.TRIPWIRE;               // no collision, like the original
            case "tesla_coil" -> Blocks.AMETHYST_BLOCK;
            case "modular_accumulator" -> Blocks.IRON_BLOCK;
            case "liquid_blaze_burner" -> Blocks.BLAST_FURNACE;
            case "portable_energy_interface" -> Blocks.POLISHED_BLACKSTONE;
            case "biomass_pellet_block" -> Blocks.DRIED_KELP_BLOCK;
            case "electrum_block" -> Blocks.RAW_GOLD_BLOCK;
            case "digital_adapter" -> Blocks.OBSERVER;
            case "seed_oil", "bioethanol" -> Blocks.WATER;       // fluid blocks
            default -> Blocks.IRON_BLOCK;
        };
    }

    static Item item(String path) {
        if (path.endsWith("_bucket")) return Items.WATER_BUCKET;
        if (path.endsWith("_spool")) return path.startsWith("festive") ? Items.STRING : Items.LEAD;
        if (path.endsWith("_wire")) return Items.STRING;
        if (path.endsWith("_rod")) return Items.STICK;
        if (path.endsWith("_sheet")) return Items.IRON_NUGGET;
        if (path.endsWith("_amulet")) return Items.AMETHYST_SHARD;
        return switch (path) {
            case "capacitor" -> Items.COPPER_INGOT;
            case "diamond_grit" -> Items.PRISMARINE_SHARD;
            case "diamond_grit_sandpaper" -> Items.PAPER;
            case "biomass" -> Items.DRIED_KELP;
            case "biomass_pellet" -> Items.CHARCOAL;
            case "electrum_ingot" -> Items.GOLD_INGOT;
            case "electrum_nugget" -> Items.GOLD_NUGGET;
            case "cake_base" -> Items.WHEAT;
            case "cake_base_baked" -> Items.BREAD;
            case "straw" -> Items.BAMBOO;
            default -> Items.PAPER;
        };
    }

    /** Null means "play nothing" for clients without the addon's resource pack. */
    static SoundEvent sound(String path) {
        return switch (path) {
            case "loud_zap" -> SoundEvents.LIGHTNING_BOLT_IMPACT;
            default -> null;
        };
    }

    static BlockState copyProperties(BlockState from, BlockState to) {
        BlockState result = to;
        for (Property<?> source : from.getProperties()) {
            Property<?> target = to.getBlock().getStateDefinition().getProperty(source.getName());
            if (target != null) result = trySet(result, target, nameOf(from, source));
        }
        return result;
    }

    private static <T extends Comparable<T>> String nameOf(BlockState state, Property<T> property) {
        return property.getName(state.getValue(property));
    }

    private static <T extends Comparable<T>> BlockState trySet(BlockState state, Property<T> property, String name) {
        return property.getValue(name).map(value -> state.setValue(property, value)).orElse(state);
    }
}
