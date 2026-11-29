package com.genesiz.hexacreatecore.threedified.ambiance;

import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.loading.FMLPaths;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public final class AmbianceClientSettings {

  private static final Path CONFIG_PATH = FMLPaths.CONFIGDIR.get().resolve("hexacreatecore_ambiance.properties");

  // Stored integer slider steps
  private static int volumetricDistanceTenths = 10; // 10..100 -> 1.0x..10.0x
  private static int godrayMaxShafts = 48;           // 0..128 (step 8)
  private static int leafSwayRadiusMeters = 18;      // 0..48  (step 2)
  private static int plantSwayRadiusMeters = 14;     // 0..32  (step 2)
  private static int maxSwayingPlants = 260;         // 40..600 (step 20)
  private static int playerWakePercent = 100;        // 0..200 (step 10)
  private static int tideRadiusMeters = 64;          // 0..512 (step 8)

  private static boolean loaded = false;

  private AmbianceClientSettings() {}

  private static void ensureLoaded() {
    if (loaded) return;
    loaded = true;
    if (!Files.exists(CONFIG_PATH)) return;

    Properties props = new Properties();
    try (InputStream in = Files.newInputStream(CONFIG_PATH)) {
      props.load(in);
      volumetricDistanceTenths = clampStep(parseInt(props, "volumetricDistanceTenths", 10), 10, 100, 1);
      godrayMaxShafts          = clampStep(parseInt(props, "godrayMaxShafts", 48), 0, 128, 8);
      leafSwayRadiusMeters     = clampStep(parseInt(props, "leafSwayRadiusMeters", 18), 0, 48, 2);
      plantSwayRadiusMeters    = clampStep(parseInt(props, "plantSwayRadiusMeters", 14), 0, 32, 2);
      maxSwayingPlants         = clampStep(parseInt(props, "maxSwayingPlants", 260), 40, 600, 20);
      playerWakePercent        = clampStep(parseInt(props, "playerWakePercent", 100), 0, 200, 10);
      tideRadiusMeters         = clampStep(parseInt(props, "tideRadiusMeters", 64), 0, 512, 8);

    } catch (Throwable ignored) {
    }
  }

  public static void save() {
    ensureLoaded();
    Properties props = new Properties();
    props.setProperty("volumetricDistanceTenths", Integer.toString(volumetricDistanceTenths));
    props.setProperty("godrayMaxShafts", Integer.toString(godrayMaxShafts));
    props.setProperty("leafSwayRadiusMeters", Integer.toString(leafSwayRadiusMeters));
    props.setProperty("plantSwayRadiusMeters", Integer.toString(plantSwayRadiusMeters));
    props.setProperty("maxSwayingPlants", Integer.toString(maxSwayingPlants));
    props.setProperty("playerWakePercent", Integer.toString(playerWakePercent));
    props.setProperty("tideRadiusMeters", Integer.toString(tideRadiusMeters));

    try {
      Files.createDirectories(CONFIG_PATH.getParent());
      try (OutputStream out = Files.newOutputStream(CONFIG_PATH)) {
        props.store(out, "HexaCreateCore Ambiance & Foliage Video Settings");
      }
    } catch (Throwable ignored) {
    }
  }

  private static int parseInt(Properties props, String key, int def) {
    String val = props.getProperty(key);
    if (val == null) return def;
    try {
      return Integer.parseInt(val.trim());
    } catch (NumberFormatException e) {
      return def;
    }
  }

  private static int clampStep(int val, int min, int max, int step) {
    int clamped = Math.max(min, Math.min(max, val));
    return min + Math.round((float) (clamped - min) / step) * step;
  }

  // --- Getters & Setters ---

  public static int getVolumetricDistanceTenths() {
    ensureLoaded();
    return volumetricDistanceTenths;
  }

  public static void setVolumetricDistanceTenths(int val) {
    volumetricDistanceTenths = clampStep(val, 10, 100, 1);
    save();
  }

  public static float getVolumetricDistanceMultiplier() {
    return getVolumetricDistanceTenths() * 0.1f;
  }

  public static String formatDistanceLabel(int tenths) {
    float mult = tenths * 0.1f;
    int meters = Math.round(36.0f * mult);
    return String.format("%.1fx (%dm)", mult, meters);
  }

  public static int getGodrayMaxShafts() {
    ensureLoaded();
    return godrayMaxShafts;
  }

  public static void setGodrayMaxShafts(int val) {
    godrayMaxShafts = clampStep(val, 0, 128, 8);
    save();
  }

  public static String formatGodrayLabel(int val) {
    return (val <= 0) ? "OFF" : (val + " shafts");
  }

  public static int getLeafSwayRadiusMeters() {
    ensureLoaded();
    return leafSwayRadiusMeters;
  }

  public static void setLeafSwayRadiusMeters(int val) {
    leafSwayRadiusMeters = clampStep(val, 0, 48, 2);
    save();
  }

  public static float getLeafSwayRadius() {
    return (float) getLeafSwayRadiusMeters();
  }

  public static String formatRadiusLabel(int meters) {
    return (meters <= 0) ? "OFF" : (meters + "m");
  }

  public static int getPlantSwayRadiusMeters() {
    ensureLoaded();
    return plantSwayRadiusMeters;
  }

  public static void setPlantSwayRadiusMeters(int val) {
    plantSwayRadiusMeters = clampStep(val, 0, 32, 2);
    save();
  }

  public static float getPlantSwayRadius() {
    return (float) getPlantSwayRadiusMeters();
  }

  public static int getMaxSwayingPlants() {
    ensureLoaded();
    return maxSwayingPlants;
  }

  public static void setMaxSwayingPlants(int val) {
    maxSwayingPlants = clampStep(val, 40, 600, 20);
    save();
  }

  public static String formatPlantsLabel(int count) {
    return count + " plants";
  }

  public static int getPlayerWakePercent() {
    ensureLoaded();
    return playerWakePercent;
  }

  public static void setPlayerWakePercent(int val) {
    playerWakePercent = clampStep(val, 0, 200, 10);
    save();
  }

  public static float getPlayerWakeMultiplier() {
    return getPlayerWakePercent() * 0.01f;
  }

  public static String formatWakeLabel(int percent) {
    return (percent <= 0) ? "OFF" : (percent + "%");
  }

  // --- Vanilla VideoSettingsScreen OptionInstances ---

  public static OptionInstance<Integer> createDistanceOption() {
    return new OptionInstance<>(
      "options.hexacreatecore.volumetric_distance",
      OptionInstance.noTooltip(),
      (caption, val) -> Component.literal("Volumetric Distance: " + formatDistanceLabel(val)),
      new OptionInstance.IntRange(10, 100),
      getVolumetricDistanceTenths(),
      AmbianceClientSettings::setVolumetricDistanceTenths
    );
  }

  public static OptionInstance<Integer> createGodrayOption() {
    return new OptionInstance<>(
      "options.hexacreatecore.godray_shafts",
      OptionInstance.noTooltip(),
      (caption, val) -> Component.literal("Godray Shafts: " + formatGodrayLabel(val * 8)),
      new OptionInstance.IntRange(0, 16),
      getGodrayMaxShafts() / 8,
      step -> setGodrayMaxShafts(step * 8)
    );
  }

  public static OptionInstance<Integer> createLeafSwayOption() {
    return new OptionInstance<>(
      "options.hexacreatecore.leaf_sway_radius",
      OptionInstance.noTooltip(),
      (caption, val) -> Component.literal("Leaf Sway Radius: " + formatRadiusLabel(val * 2)),
      new OptionInstance.IntRange(0, 24),
      getLeafSwayRadiusMeters() / 2,
      step -> setLeafSwayRadiusMeters(step * 2)
    );
  }

  public static OptionInstance<Integer> createPlantSwayOption() {
    return new OptionInstance<>(
      "options.hexacreatecore.plant_sway_radius",
      OptionInstance.noTooltip(),
      (caption, val) -> Component.literal("Plant Sway Radius: " + formatRadiusLabel(val * 2)),
      new OptionInstance.IntRange(0, 16),
      getPlantSwayRadiusMeters() / 2,
      step -> setPlantSwayRadiusMeters(step * 2)
    );
  }

  public static OptionInstance<Integer> createMaxPlantsOption() {
    return new OptionInstance<>(
      "options.hexacreatecore.max_swaying_plants",
      OptionInstance.noTooltip(),
      (caption, val) -> Component.literal("Max Swaying Plants: " + formatPlantsLabel(val * 20)),
      new OptionInstance.IntRange(2, 30),
      getMaxSwayingPlants() / 20,
      step -> setMaxSwayingPlants(step * 20)
    );
  }

  public static OptionInstance<Integer> createPlayerWakeOption() {
    return new OptionInstance<>(
      "options.hexacreatecore.player_wake",
      OptionInstance.noTooltip(),
      (caption, val) -> Component.literal("Player Wake Interaction: " + formatWakeLabel(val * 10)),
      new OptionInstance.IntRange(0, 20),
      getPlayerWakePercent() / 10,
      step -> setPlayerWakePercent(step * 10)
    );
  }

  public static int getTideRadiusMeters() {
    ensureLoaded();
    return tideRadiusMeters;
  }

  public static void setTideRadiusMeters(int val) {
    tideRadiusMeters = clampStep(val, 0, 512, 8);
    save();
  }

  public static float getTideRadius() {
    return (float) getTideRadiusMeters();
  }

  public static OptionInstance<Integer> createTideRadiusOption() {
    return new OptionInstance<>(
      "options.hexacreatecore.tide_radius",
      OptionInstance.noTooltip(),
      (caption, val) -> Component.literal("Water Tide Distance: " + formatRadiusLabel(val * 8)),
      new OptionInstance.IntRange(0, 64),
      getTideRadiusMeters() / 8,
      step -> setTideRadiusMeters(step * 8)
    );
  }

}
