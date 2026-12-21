package dev.createaddition.polymerized;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Vector3f;

/**
 * Splits a Create Additions block into a static body and spinning shafts.
 *
 * The block item's model (models/block/&lt;name&gt;/item.json) is the block model plus the shafts
 * and rollers, all using Create's axis texture. Each such element becomes its own tiny model,
 * shifted so its rotation axis passes through the middle of the block, and the body is shown
 * with the block's own model. The generated models and item definitions are added to the
 * Polymer resource pack under the createaddition_polymerized namespace.
 */
final class Rotors {
    private Rotors() {}

    static final String NS = "createaddition_polymerized";

    /** A spinning element: its item model id, where its axis sits relative to the block centre (in blocks), and spin axis. */
    record Part(String itemModel, Vector3f offset, Vector3f axis, boolean reverse) {}

    private static final Map<String, byte[]> FILES = new LinkedHashMap<>();
    private static final Map<String, String> BODIES = new HashMap<>();

    static {
        PolymerResourcePackUtils.RESOURCE_PACK_CREATION_EVENT.register(
                builder -> FILES.forEach((path, data) -> builder.addData(path, data)));
    }

    /** Spinning parts of a block, or an empty list if its item model has no axis elements. */
    static List<Part> partsFor(String path) {
        JsonObject item = readJson("assets/" + CreateAdditionPolymerized.TARGET + "/models/block/" + path + "/item.json");
        if (item == null || !item.has("elements")) return List.of();
        JsonObject textures = item.has("textures") ? item.getAsJsonObject("textures") : new JsonObject();

        List<Part> parts = new ArrayList<>();
        for (JsonElement e : item.getAsJsonArray("elements")) {
            JsonObject element = e.getAsJsonObject();
            if (!usesOnlyAxisTextures(element, textures)) continue;

            double[] from = numbers(element.getAsJsonArray("from"));
            double[] to = numbers(element.getAsJsonArray("to"));
            int axis = longestSide(from, to);
            double[] shift = new double[3];
            for (int i = 0; i < 3; i++) {
                if (i != axis) shift[i] = (from[i] + to[i]) / 2 - 8;
            }

            JsonObject shifted = element.deepCopy();
            shifted.add("from", array(minus(from, shift)));
            shifted.add("to", array(minus(to, shift)));
            if (shifted.has("rotation") && shifted.getAsJsonObject("rotation").has("origin")) {
                JsonObject rotation = shifted.getAsJsonObject("rotation");
                rotation.add("origin", array(minus(numbers(rotation.getAsJsonArray("origin")), shift)));
            }

            String key = path + "_" + parts.size();
            JsonObject model = new JsonObject();
            model.add("textures", textures.deepCopy());
            JsonArray elements = new JsonArray();
            elements.add(shifted);
            model.add("elements", elements);
            put("assets/" + NS + "/models/block/shaft/" + key + ".json", model.toString());
            put("assets/" + NS + "/items/shaft/" + key + ".json", itemDefinition(NS + ":block/shaft/" + key));

            Vector3f offset = new Vector3f((float) shift[0] / 16f, (float) shift[1] / 16f, (float) shift[2] / 16f);
            Vector3f spin = new Vector3f();
            spin.setComponent(axis, 1f);
            // Rollers that sit off-centre (rolling mill) turn against the one on the centre line.
            boolean reverse = !parts.isEmpty() && offset.lengthSquared() > 0f;
            parts.add(new Part(NS + ":shaft/" + key, offset, spin, reverse));
        }
        return parts;
    }

    /** Item model id that shows a block model (e.g. createaddition:block/electric_motor/block). */
    static String bodyFor(String model) {
        return BODIES.computeIfAbsent(model, m -> {
            String key = m.replace(':', '_').replace('/', '_');
            put("assets/" + NS + "/items/body/" + key + ".json", itemDefinition(m));
            return NS + ":body/" + key;
        });
    }

    /**
     * An item stack showing the given item model. Only call this once the server is running:
     * item components are not bound yet while mods initialise.
     */
    static ItemStack stackFor(String itemModel) {
        ItemStack stack = new ItemStack(Items.STICK);
        stack.set(DataComponents.ITEM_MODEL, Identifier.parse(itemModel));
        return stack;
    }

    private static String itemDefinition(String model) {
        return "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"" + model + "\"}}";
    }

    static void putRaw(String path, byte[] data) {
        FILES.put(path, data);
    }

    private static void put(String path, String json) {
        FILES.put(path, json.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean usesOnlyAxisTextures(JsonObject element, JsonObject textures) {
        if (!element.has("faces")) return false;
        for (var face : element.getAsJsonObject("faces").entrySet()) {
            JsonElement ref = face.getValue().getAsJsonObject().get("texture");
            if (ref == null) return false;
            String name = ref.getAsString();
            String resolved = name.startsWith("#") && textures.has(name.substring(1))
                    ? textures.get(name.substring(1)).getAsString() : name;
            if (!resolved.contains("axis")) return false;
        }
        return true;
    }

    private static int longestSide(double[] from, double[] to) {
        int best = 0;
        for (int i = 1; i < 3; i++) {
            if (Math.abs(to[i] - from[i]) > Math.abs(to[best] - from[best])) best = i;
        }
        return best;
    }

    private static double[] numbers(JsonArray array) {
        return new double[] {array.get(0).getAsDouble(), array.get(1).getAsDouble(), array.get(2).getAsDouble()};
    }

    private static double[] minus(double[] a, double[] b) {
        return new double[] {a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    private static JsonArray array(double[] v) {
        JsonArray out = new JsonArray();
        for (double d : v) out.add(d);
        return out;
    }

    private static JsonObject readJson(String path) {
        var container = FabricLoader.getInstance().getModContainer(CreateAdditionPolymerized.TARGET);
        if (container.isEmpty()) return null;
        var file = container.get().findPath(path);
        if (file.isEmpty()) return null;
        try (Reader reader = Files.newBufferedReader(file.get())) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            CreateAdditionPolymerized.LOGGER.warn("Could not read {}: {}", path, e.toString());
            return null;
        }
    }
}
