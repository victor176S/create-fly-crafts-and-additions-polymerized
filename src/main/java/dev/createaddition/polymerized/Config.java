package dev.createaddition.polymerized;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;

/**
 * config/createaddition_polymerized.properties
 *
 * assume_resource_pack=true  -> send textured block models to every client, without asking
 *                               Polymer whether the server sent them the pack. Use it when
 *                               players install the pack by hand: the server cannot tell.
 * assume_resource_pack=false -> only clients that accepted the pack from the server get models.

 * render_wires=false         -> do not draw wires between connectors (add the line by hand).
 * barbed_wire_solid=false    -> barbed wire keeps a vanilla stand-in without collision (add the line by hand).
 * energy_symbol=FE            -> unit shown after energy values in the goggles (empty: lightning bolt if the
 *                                overlay font has it, otherwise "FE").
 * motor_hum=false             -> no hum from motors and alternators (add the line by hand).
 * particles=false             -> no particles sent from the server (add the line by hand).
 * goggles=false              -> no energy information in the goggles overlay (add the line by hand).
 * wire_brightness=1.0        -> multiplies the wire colours (needs the pack regenerated).
 * reverse_rotation=true      -> animated shafts spin the opposite way from the default (add the line by hand).
 */
final class Config {
    private Config() {}

    private static boolean assumePack = true;
    private static boolean reverseRotation = false;
    private static boolean renderWires = true;
    private static boolean goggles = true;
    private static boolean motorHum = true;
    private static boolean particles = true;

    /** False turns off the motor and alternator hum played from the server (motor_hum=false). */
    static boolean motorHum() {
        return motorHum;
    }

    /** False turns off the particles sent from the server (particles=false). */
    static boolean particles() {
        return particles;
    }
    private static String energySymbol;

    /** The unit shown after energy values in the goggles overlay, or null to pick one the overlay font can draw. */
    static String energySymbol() {
        return energySymbol;
    }

    /** False turns off the energy information added to the goggles overlay (goggles=false). */
    static boolean goggles() {
        return goggles;
    }
    private static boolean barbedWireSolid = true;

    /**
     * True: the barbed wire gets its real model, but players cannot walk through it (the client sees a solid block).
     * False: it keeps a vanilla string stand-in without collision.
     */
    static boolean barbedWireSolid() {
        return barbedWireSolid;
    }
    private static float wireBrightness = 1.0f;

    /** Multiplies the wire colours when the resource pack is generated (wire_brightness=1.3 for lighter wires). */
    static float wireBrightness() {
        return wireBrightness;
    }

    /** False turns the wire display entities off (render_wires=false), e.g. if they cost too much. */
    static boolean renderWires() {
        return renderWires;
    }

    /** True if animated shafts should spin the other way round from the default. */
    static boolean reverseRotation() {
        return reverseRotation;
    }

    static boolean assumeResourcePack() {
        return assumePack || Boolean.getBoolean("createaddition_polymerized.forceTextured");
    }

    static void load() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("createaddition_polymerized.properties");
        Properties props = new Properties();
        if (Files.exists(file)) {
            try (Reader reader = Files.newBufferedReader(file)) {
                props.load(reader);
            } catch (IOException e) {
                CreateAdditionPolymerized.LOGGER.warn("Could not read {}: {}", file, e.toString());
            }
        } else {
            props.setProperty("assume_resource_pack", "true");
            try (Writer writer = Files.newBufferedWriter(file)) {
                props.store(writer, "true: textured blocks for everyone (pack installed by hand). false: only clients that got the pack from the server.");
            } catch (IOException e) {
                CreateAdditionPolymerized.LOGGER.warn("Could not write {}: {}", file, e.toString());
            }
        }
        assumePack = Boolean.parseBoolean(props.getProperty("assume_resource_pack", "true").trim());
        try {
            wireBrightness = Math.max(0.1f, Math.min(4f, Float.parseFloat(props.getProperty("wire_brightness", "1.0").trim())));
        } catch (NumberFormatException e) {
            wireBrightness = 1.0f;
        }
        barbedWireSolid = Boolean.parseBoolean(props.getProperty("barbed_wire_solid", "true").trim());
        String symbol = props.getProperty("energy_symbol", "").trim();
        energySymbol = symbol.isEmpty() ? null : symbol;
        motorHum = Boolean.parseBoolean(props.getProperty("motor_hum", "true").trim());
        particles = Boolean.parseBoolean(props.getProperty("particles", "true").trim());
        goggles = Boolean.parseBoolean(props.getProperty("goggles", "true").trim());
        renderWires = Boolean.parseBoolean(props.getProperty("render_wires", "true").trim());
        reverseRotation = Boolean.parseBoolean(props.getProperty("reverse_rotation", "false").trim());
        CreateAdditionPolymerized.LOGGER.info("assume_resource_pack = {}, reverse_rotation = {}", assumePack, reverseRotation);
    }
}
