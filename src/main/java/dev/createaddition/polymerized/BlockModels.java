package dev.createaddition.polymerized;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import eu.pb4.polymer.blocks.api.BlockModelType;
import eu.pb4.polymer.blocks.api.PolymerBlockModel;
import eu.pb4.polymer.blocks.api.PolymerBlockResourceUtils;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * Reads the addon's own assets/createaddition/blockstates/&lt;block&gt;.json to learn, for every
 * state of a block, which models and which x/y rotations it uses. Both "variants" and
 * "multipart" blockstates are understood.
 *
 * Two ways to show a block to a client:
 *  - Cubes (true cubes, or blocks without an item model): an opaque FULL_BLOCK Polymer state.
 *  - Everything else: see {@link BlockDisplays}. An opaque cube state would hide the faces of the
 *    neighbouring blocks even where the model does not fill the cube (you could see through the
 *    ground below a motor), and Create Polymerized has already used every non-opaque state.
 */
final class BlockModels {
    private BlockModels() {}

    /** Rotation of a model, in degrees, exactly as written in the blockstate file. */
    record Pose(int x, int y, String model) {}

    private record Variant(String model, int x, int y) {}

    /** Not worth projecting: fluids, no-collision or very state-heavy blocks. */
    /** liquid_blaze_burner: its block model has no geometry (a client renderer draws it), so it keeps the vanilla stand-in. */
    private static final Set<String> SKIP = Set.of("bioethanol", "seed_oil", "liquid_blaze_burner");

    /**
     * Blocks whose look depends on the state (powered, bites...) and that have no item model for it:
     * each state is drawn from its block model instead of the block item's model.
     */
    private static final Set<String> BLOCK_MODELS = Set.of("redstone_relay", "barbed_wire", "tesla_coil");

    static boolean usesBlockModels(String path) {
        return BLOCK_MODELS.contains(path);
    }

    private static boolean skipped(String path) {
        return SKIP.contains(path) || (path.equals("barbed_wire") && !Config.barbedWireSolid());
    }

    /**
     * Drawn with an opaque Polymer block state: only models that really fill the whole cube (checked
     * against the model files). A model smaller than the cube must not be here: its opaque state hides
     * the neighbours' faces and the ground shows through.
     */
    private static final Set<String> CUBES = Set.of("electrum_block", "biomass_pellet_block");

    static boolean isCube(String path) {
        return CUBES.contains(path);
    }

    static boolean isMultipart(String path) {
        JsonObject root = readRoot(path);
        return root != null && root.has("multipart");
    }

    /** State -> Polymer FULL_BLOCK state showing the block's model. Only for variant blockstates. */
    static Map<BlockState, BlockState> cubes(Identifier id, Block block) {
        Map<BlockState, BlockState> out = new HashMap<>();
        if (!isCube(id.getPath())) return out;
        JsonObject root = readRoot(id.getPath());
        if (root == null || !root.has("variants")) return out;
        JsonObject variants = root.getAsJsonObject("variants");

        Map<String, BlockState> requested = new HashMap<>();
        for (BlockState state : block.getStateDefinition().getPossibleStates()) {
            Variant variant = matchVariant(variants, values(state));
            if (variant == null) continue;
            String key = variant.model() + "|" + variant.x() + "|" + variant.y();
            BlockState clientState = requested.get(key);
            if (clientState == null) {
                clientState = PolymerBlockResourceUtils.requestBlock(BlockModelType.FULL_BLOCK,
                        PolymerBlockModel.of(Identifier.parse(variant.model()), variant.x(), variant.y()));
                if (clientState == null) {
                    CreateAdditionPolymerized.LOGGER.warn("Out of FULL_BLOCK states while projecting {}", id);
                    return out;
                }
                requested.put(key, clientState);
            }
            out.put(state, clientState);
        }
        return out;
    }

    /**
     * State -> models to draw, for blocks shown with display entities. A variant blockstate gives
     * one model per state; a multipart one gives every part whose "when" matches.
     */
    static Map<BlockState, List<Pose>> poses(Identifier id, Block block) {
        Map<BlockState, List<Pose>> out = new HashMap<>();
        if (isCube(id.getPath()) || skipped(id.getPath())) return out;
        JsonObject root = readRoot(id.getPath());
        if (root == null) return out;

        for (BlockState state : block.getStateDefinition().getPossibleStates()) {
            Map<String, String> values = values(state);
            List<Pose> list = new ArrayList<>();
            if (root.has("variants")) {
                Variant variant = matchVariant(root.getAsJsonObject("variants"), values);
                if (variant != null) list.add(new Pose(variant.x(), variant.y(), variant.model()));
            } else if (root.has("multipart")) {
                for (JsonElement part : root.getAsJsonArray("multipart")) {
                    JsonObject object = part.getAsJsonObject();
                    if (object.has("when") && !whenMatches(object.getAsJsonObject("when"), values)) continue;
                    Variant variant = variantOf(object.get("apply"));
                    if (variant != null) list.add(new Pose(variant.x(), variant.y(), variant.model()));
                }
            }
            if (!list.isEmpty()) out.put(state, List.copyOf(list));
        }
        return out;
    }

    private static JsonObject readRoot(String path) {
        var container = FabricLoader.getInstance().getModContainer(CreateAdditionPolymerized.TARGET);
        if (container.isEmpty()) return null;
        var file = container.get().findPath("assets/" + CreateAdditionPolymerized.TARGET + "/blockstates/" + path + ".json");
        if (file.isEmpty()) return null;
        Path p = file.get();
        try (Reader reader = Files.newBufferedReader(p)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            CreateAdditionPolymerized.LOGGER.warn("Could not read blockstate {}: {}", p, e.toString());
            return null;
        }
    }

    private static Map<String, String> values(BlockState state) {
        Map<String, String> values = new HashMap<>();
        for (Property<?> property : state.getProperties()) {
            values.put(property.getName(), valueName(state, property));
        }
        return values;
    }

    /** Vanilla variant keys look like "facing=north,powered=true"; "" matches every state. */
    private static Variant matchVariant(JsonObject variants, Map<String, String> values) {
        for (Map.Entry<String, JsonElement> entry : variants.entrySet()) {
            if (matchesKey(entry.getKey(), values)) return variantOf(entry.getValue());
        }
        return null;
    }

    private static boolean matchesKey(String key, Map<String, String> values) {
        if (key.isEmpty()) return true;
        for (String pair : key.split(",")) {
            int eq = pair.indexOf('=');
            if (eq < 0 || !pair.substring(eq + 1).equals(values.get(pair.substring(0, eq)))) return false;
        }
        return true;
    }

    /** A multipart "when": property -> "a" or "a|b", plus optional "OR" / "AND" lists of conditions. */
    private static boolean whenMatches(JsonObject when, Map<String, String> values) {
        if (when.has("OR")) {
            for (JsonElement condition : when.getAsJsonArray("OR")) {
                if (whenMatches(condition.getAsJsonObject(), values)) return true;
            }
            return false;
        }
        if (when.has("AND")) {
            for (JsonElement condition : when.getAsJsonArray("AND")) {
                if (!whenMatches(condition.getAsJsonObject(), values)) return false;
            }
            return true;
        }
        for (Map.Entry<String, JsonElement> entry : when.entrySet()) {
            String actual = values.get(entry.getKey());
            if (actual == null) return false;
            boolean ok = false;
            for (String allowed : entry.getValue().getAsString().split("\\|")) {
                if (allowed.equals(actual)) {
                    ok = true;
                    break;
                }
            }
            if (!ok) return false;
        }
        return true;
    }

    /** A variant or "apply" entry: an object, or an array of weighted objects (the first one is used). */
    private static Variant variantOf(JsonElement element) {
        if (element == null) return null;
        JsonObject v = element.isJsonArray() ? element.getAsJsonArray().get(0).getAsJsonObject() : element.getAsJsonObject();
        if (!v.has("model")) return null;
        return new Variant(v.get("model").getAsString(),
                v.has("x") ? v.get("x").getAsInt() : 0,
                v.has("y") ? v.get("y").getAsInt() : 0);
    }

    private static <T extends Comparable<T>> String valueName(BlockState state, Property<T> property) {
        return property.getName(state.getValue(property));
    }
}
