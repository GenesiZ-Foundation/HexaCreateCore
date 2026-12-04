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

  private static int volumetricDistanceTenths = 10; // 10..100 -> 1.0x..10.0x
  private static int godrayMaxShafts = 48;           // 0..128 (step 8)
  private static int leafSwayRadiusMeters = 18;      // 0..48  (step 2)
  private static int plantSwayRadiusMeters = 14;     // 0..32  (step 2)
  private static int maxSwayingPlants = 260;         // 40..600 (step 20)
  private static int playerWakePercent = 100;        // 0..200 (step 10)
  private static int tideRadiusMeters = 64;          // 0..512 (step 8)
  private static int grassWindRadiusMeters = 44;     // 0..96  (step 4)
  private static int footprintRadiusMeters = 48;     // 0..96  (step 4)
  private static int maxAmbianceParticles = 420;     // 0..840 (step 60)
  private static int maxLeafClusterBlocks = 64;
  private static int leafCanopyDepth = 1;

  // Voxel Water & Coastal Wave Settings
  private static boolean coastalWavesEnabled = true;
  private static boolean beachBackwashEnabled = true;
  private static boolean deepTideEnabled = true;
  private static boolean splashDropletsEnabled = true;
  private static int waterDetailDistMeters = 42;     // 8..96 (step 4)
  private static int entityWakeDistMeters = 20;      // 0..64 (step 4)
  private static int maxCoastalWaves = 10;           // 0..24 (step 2)
  private static int coastalSpawnRadiusMeters = 36;  // 16..64 (step 4)
  private static int maxSwashReachBlocks = 6;        // 0..6 (step 1)
  private static int shoreWaveMaxSplit = 3;          // 1..3 (step 1)
  private static int waterSimTps = 20;               // 10..20 (step 5)
  private static int calmPatchMergeSize = 16;        // 4..16 (step 4)
  private static int deepWaveSpeedPercent = 100;     // 25..250 (step 5) -> 0.25x..2.50x
  private static int deepWaveAmplitudePercent = 100; // 25..250 (step 5) -> 0.25x..2.50x


  // Legacy Tide LOD fields kept for binary compatibility
  private static int tideDetailDistTenths = 10;
  private static int tideLodCutoffTenths = 10;
  private static int tideRefreshBudgetTenths = 10;
  private static int tideScanBudgetTenths = 10;

  private static boolean loaded = false;

  private AmbianceClientSettings() {}

  private static void refreshMeshTrackingState() {
    MeshThreadPosTracker.setTrackingEnabled(
      leafSwayRadiusMeters > 0 || plantSwayRadiusMeters > 0 || tideRadiusMeters > 0
    );
  }

  private static void ensureLoaded() {
    if (loaded) return;
    loaded = true;
    if (Files.exists(CONFIG_PATH)) {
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
        grassWindRadiusMeters    = clampStep(parseInt(props, "grassWindRadiusMeters", 44), 0, 96, 4);
        footprintRadiusMeters    = clampStep(parseInt(props, "footprintRadiusMeters", 48), 0, 96, 4);
        maxAmbianceParticles     = clampStep(parseInt(props, "maxAmbianceParticles", 420), 0, 840, 60);
        maxLeafClusterBlocks     = clampStep(parseInt(props, "maxLeafClusterBlocks", 64), 16, 256, 16);
        leafCanopyDepth          = clampStep(parseInt(props, "leafCanopyDepth", 1), 0, 4, 1);

        coastalWavesEnabled      = parseBool(props, "coastalWavesEnabled", true);
        beachBackwashEnabled     = parseBool(props, "beachBackwashEnabled", true);
        deepTideEnabled          = parseBool(props, "deepTideEnabled", true);
        splashDropletsEnabled    = parseBool(props, "splashDropletsEnabled", true);
        waterDetailDistMeters    = clampStep(parseInt(props, "waterDetailDistMeters", 42), 8, 96, 4);
        entityWakeDistMeters     = clampStep(parseInt(props, "entityWakeDistMeters", 20), 0, 64, 4);
        maxCoastalWaves          = clampStep(parseInt(props, "maxCoastalWaves", 10), 0, 24, 2);
        coastalSpawnRadiusMeters = clampStep(parseInt(props, "coastalSpawnRadiusMeters", 36), 16, 64, 4);
        maxSwashReachBlocks      = clampStep(parseInt(props, "maxSwashReachBlocks", 6), 0, 6, 1);
        shoreWaveMaxSplit        = clampStep(parseInt(props, "shoreWaveMaxSplit", 3), 1, 3, 1);
        waterSimTps              = clampStep(parseInt(props, "waterSimTps", 20), 10, 20, 5);
        calmPatchMergeSize       = clampStep(parseInt(props, "calmPatchMergeSize", 16), 4, 16, 4);

        deepWaveSpeedPercent     = clampStep(parseInt(props, "deepWaveSpeedPercent", 100), 25, 250, 5);
        deepWaveAmplitudePercent = clampStep(parseInt(props, "deepWaveAmplitudePercent", 100), 25, 250, 5);

      } catch (Throwable ignored) {}
    }
    refreshMeshTrackingState();
  }

  public static void save() {
    ensureLoaded();
    refreshMeshTrackingState();
    Properties props = new Properties();
    props.setProperty("volumetricDistanceTenths", Integer.toString(volumetricDistanceTenths));
    props.setProperty("godrayMaxShafts", Integer.toString(godrayMaxShafts));
    props.setProperty("leafSwayRadiusMeters", Integer.toString(leafSwayRadiusMeters));
    props.setProperty("plantSwayRadiusMeters", Integer.toString(plantSwayRadiusMeters));
    props.setProperty("maxSwayingPlants", Integer.toString(maxSwayingPlants));
    props.setProperty("playerWakePercent", Integer.toString(playerWakePercent));
    props.setProperty("tideRadiusMeters", Integer.toString(tideRadiusMeters));
    props.setProperty("grassWindRadiusMeters", Integer.toString(grassWindRadiusMeters));
    props.setProperty("footprintRadiusMeters", Integer.toString(footprintRadiusMeters));
    props.setProperty("maxAmbianceParticles", Integer.toString(maxAmbianceParticles));
    props.setProperty("maxLeafClusterBlocks", Integer.toString(maxLeafClusterBlocks));
    props.setProperty("leafCanopyDepth", Integer.toString(leafCanopyDepth));

    props.setProperty("coastalWavesEnabled", Boolean.toString(coastalWavesEnabled));
    props.setProperty("beachBackwashEnabled", Boolean.toString(beachBackwashEnabled));
    props.setProperty("deepTideEnabled", Boolean.toString(deepTideEnabled));
    props.setProperty("splashDropletsEnabled", Boolean.toString(splashDropletsEnabled));
    props.setProperty("waterDetailDistMeters", Integer.toString(waterDetailDistMeters));
    props.setProperty("entityWakeDistMeters", Integer.toString(entityWakeDistMeters));
    props.setProperty("maxCoastalWaves", Integer.toString(maxCoastalWaves));
    props.setProperty("coastalSpawnRadiusMeters", Integer.toString(coastalSpawnRadiusMeters));
    props.setProperty("maxSwashReachBlocks", Integer.toString(maxSwashReachBlocks));
    props.setProperty("shoreWaveMaxSplit", Integer.toString(shoreWaveMaxSplit));
    props.setProperty("waterSimTps", Integer.toString(waterSimTps));
    props.setProperty("calmPatchMergeSize", Integer.toString(calmPatchMergeSize));
    props.setProperty("deepWaveSpeedPercent", Integer.toString(deepWaveSpeedPercent));
    props.setProperty("deepWaveAmplitudePercent", Integer.toString(deepWaveAmplitudePercent));


    try {
      Files.createDirectories(CONFIG_PATH.getParent());
      try (OutputStream out = Files.newOutputStream(CONFIG_PATH)) {
        props.store(out, "HexaCreateCore Ambiance & Foliage Video Settings");
      }
    } catch (Throwable ignored) {}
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

  private static boolean parseBool(Properties props, String key, boolean def) {
    String val = props.getProperty(key);
    if (val == null) return def;
    return Boolean.parseBoolean(val.trim());
  }

  private static int clampStep(int val, int min, int max, int step) {
    int clamped = Math.max(min, Math.min(max, val));
    return min + Math.round((float) (clamped - min) / step) * step;
  }

  public static int getVolumetricDistanceTenths() { ensureLoaded(); return volumetricDistanceTenths; }
  public static void setVolumetricDistanceTenths(int val) { volumetricDistanceTenths = clampStep(val, 10, 100, 1); save(); }
  public static float getVolumetricDistanceMultiplier() { return getVolumetricDistanceTenths() * 0.1f; }
  public static String formatDistanceLabel(int tenths) {
    float mult = tenths * 0.1f;
    return String.format("%.1fx (%dm)", mult, Math.round(36.0f * mult));
  }

  public static int getGodrayMaxShafts() { ensureLoaded(); return godrayMaxShafts; }
  public static void setGodrayMaxShafts(int val) { godrayMaxShafts = clampStep(val, 0, 128, 8); save(); }
  public static String formatGodrayLabel(int val) { return (val <= 0) ? "OFF" : (val + " shafts"); }

  public static int getLeafSwayRadiusMeters() { ensureLoaded(); return leafSwayRadiusMeters; }
  public static void setLeafSwayRadiusMeters(int val) { leafSwayRadiusMeters = clampStep(val, 0, 48, 2); save(); }
  public static float getLeafSwayRadius() { return (float) getLeafSwayRadiusMeters(); }
  public static String formatRadiusLabel(int meters) { return (meters <= 0) ? "OFF" : (meters + "m"); }

  public static int getPlantSwayRadiusMeters() { ensureLoaded(); return plantSwayRadiusMeters; }
  public static void setPlantSwayRadiusMeters(int val) { plantSwayRadiusMeters = clampStep(val, 0, 32, 2); save(); }
  public static float getPlantSwayRadius() { return (float) getPlantSwayRadiusMeters(); }
  public static int getMaxSwayingPlants() { ensureLoaded(); return maxSwayingPlants; }
  public static void setMaxSwayingPlants(int val) { maxSwayingPlants = clampStep(val, 40, 600, 20); save(); }
  public static String formatPlantsLabel(int count) { return count + " plants"; }
  public static int getPlayerWakePercent() { ensureLoaded(); return playerWakePercent; }
  public static void setPlayerWakePercent(int val) { playerWakePercent = clampStep(val, 0, 200, 10); save(); }
  public static float getPlayerWakeMultiplier() { return getPlayerWakePercent() * 0.01f; }
  public static String formatWakeLabel(int percent) { return (percent <= 0) ? "OFF" : (percent + "%"); }
  public static int getTideRadiusMeters() { ensureLoaded(); return tideRadiusMeters; }
  public static void setTideRadiusMeters(int val) { tideRadiusMeters = clampStep(val, 0, 512, 8); save(); }
  public static float getTideRadius() { return (float) getTideRadiusMeters(); }
  public static int getGrassWindRadiusMeters() { ensureLoaded(); return grassWindRadiusMeters; }
  public static void setGrassWindRadiusMeters(int val) { grassWindRadiusMeters = clampStep(val, 0, 96, 4); save(); }
  public static float getGrassWindRadius() { return (float) getGrassWindRadiusMeters(); }
  public static int getFootprintRadiusMeters() { ensureLoaded(); return footprintRadiusMeters; }
  public static void setFootprintRadiusMeters(int val) { footprintRadiusMeters = clampStep(val, 0, 96, 4); save(); }
  public static float getFootprintRadius() { return (float) getFootprintRadiusMeters(); }
  public static int getMaxAmbianceParticles() { ensureLoaded(); return maxAmbianceParticles; }
  public static void setMaxAmbianceParticles(int val) { maxAmbianceParticles = clampStep(val, 0, 840, 60); save(); }
  public static String formatParticlesLabel(int count) { return (count <= 0) ? "OFF" : (count + " motes"); }
  // New Voxel Water & Coastal Wave Getters / Setters / Formatters
  public static boolean isCoastalWavesEnabled() { ensureLoaded(); return coastalWavesEnabled; }
  public static void setCoastalWavesEnabled(boolean val) { coastalWavesEnabled = val; save(); }
  public static boolean isBeachBackwashEnabled() { ensureLoaded(); return beachBackwashEnabled; }
  public static void setBeachBackwashEnabled(boolean val) { beachBackwashEnabled = val; save(); }
  public static boolean isDeepTideEnabled() { ensureLoaded(); return deepTideEnabled; }
  public static void setDeepTideEnabled(boolean val) { deepTideEnabled = val; save(); }
  public static boolean isSplashDropletsEnabled() { ensureLoaded(); return splashDropletsEnabled; }
  public static void setSplashDropletsEnabled(boolean val) { splashDropletsEnabled = val; save(); }
  public static int getWaterDetailDistMeters() { ensureLoaded(); return waterDetailDistMeters; }
  public static void setWaterDetailDistMeters(int val) { waterDetailDistMeters = clampStep(val, 8, 96, 4); save(); }
  public static int getEntityWakeDistMeters() { ensureLoaded(); return entityWakeDistMeters; }
  public static void setEntityWakeDistMeters(int val) { entityWakeDistMeters = clampStep(val, 0, 64, 4); save(); }
  public static int getMaxCoastalWaves() { ensureLoaded(); return maxCoastalWaves; }
  public static void setMaxCoastalWaves(int val) { maxCoastalWaves = clampStep(val, 0, 24, 2); save(); }
  public static String formatCoastalWavesLabel(int count) { return (count <= 0) ? "OFF" : (count + " swells"); }
  public static int getCoastalSpawnRadiusMeters() { ensureLoaded(); return coastalSpawnRadiusMeters; }
  public static void setCoastalSpawnRadiusMeters(int val) { coastalSpawnRadiusMeters = clampStep(val, 16, 64, 4); save(); }
  public static int getMaxSwashReachBlocks() { ensureLoaded(); return maxSwashReachBlocks; }
  public static void setMaxSwashReachBlocks(int val) { maxSwashReachBlocks = clampStep(val, 0, 6, 1); save(); }
  public static String formatSwashReachLabel(int blocks) { return (blocks <= 0) ? "OFF" : (blocks + (blocks == 1 ? " block" : " blocks")); }
  public static int getShoreWaveMaxSplit() { ensureLoaded(); return shoreWaveMaxSplit; }
  public static void setShoreWaveMaxSplit(int val) { shoreWaveMaxSplit = clampStep(val, 1, 3, 1); save(); }
  public static String formatShoreSplitLabel(int count) {
    return (count == 1) ? "1 wave (Low)" : (count == 2 ? "1-2 waves (Med)" : "1-3 waves (Full)");
  }
  public static int getWaterSimTps() { ensureLoaded(); return waterSimTps; }
  public static void setWaterSimTps(int val) { waterSimTps = clampStep(val, 10, 20, 5); save(); }
  public static String formatTpsLabel(int tps) { return tps + " TPS"; }
  public static int getCalmPatchMergeSize() { ensureLoaded(); return calmPatchMergeSize; }
  public static void setCalmPatchMergeSize(int val) { calmPatchMergeSize = clampStep(val, 4, 16, 4); save(); }
  public static String formatMergeSizeLabel(int size) { return size + "x" + size; }
  public static OptionInstance createDistanceOption() {
    return new OptionInstance<>("options.hexacreatecore.volumetric_distance", OptionInstance.noTooltip(),
    (c, v) -> Component.literal("Volumetric Distance: " + formatDistanceLabel(v)),
      new OptionInstance.IntRange(10, 100), getVolumetricDistanceTenths(), AmbianceClientSettings::setVolumetricDistanceTenths);
  }
  public static OptionInstance createGodrayOption() {
    return new OptionInstance<>("options.hexacreatecore.godray_shafts", OptionInstance.noTooltip(),
    (c, v) -> Component.literal("Godray Shafts: " + formatGodrayLabel(v * 8)),
      new OptionInstance.IntRange(0, 16), getGodrayMaxShafts() / 8, step -> setGodrayMaxShafts(step * 8));
  }
  public static OptionInstance createLeafSwayOption() {
    return new OptionInstance<>("options.hexacreatecore.leaf_sway_radius", OptionInstance.noTooltip(),
    (c, v) -> Component.literal("Leaf Sway Radius: " + formatRadiusLabel(v * 2)),
      new OptionInstance.IntRange(0, 24), getLeafSwayRadiusMeters() / 2, step -> setLeafSwayRadiusMeters(step * 2));
  }
  public static OptionInstance createPlantSwayOption() {
    return new OptionInstance<>("options.hexacreatecore.plant_sway_radius", OptionInstance.noTooltip(),
    (c, v) -> Component.literal("Plant Sway Radius: " + formatRadiusLabel(v * 2)),
      new OptionInstance.IntRange(0, 16), getPlantSwayRadiusMeters() / 2, step -> setPlantSwayRadiusMeters(step * 2));
  }
  public static OptionInstance createMaxPlantsOption() {
    return new OptionInstance<>("options.hexacreatecore.max_swaying_plants", OptionInstance.noTooltip(),
    (c, v) -> Component.literal("Max Swaying Plants: " + formatPlantsLabel(v * 20)),
      new OptionInstance.IntRange(2, 30), getMaxSwayingPlants() / 20, step -> setMaxSwayingPlants(step * 20));
  }
  public static OptionInstance createPlayerWakeOption() {
    return new OptionInstance<>("options.hexacreatecore.player_wake", OptionInstance.noTooltip(),
    (c, v) -> Component.literal("Player Wake Interaction: " + formatWakeLabel(v * 10)),
      new OptionInstance.IntRange(0, 20), getPlayerWakePercent() / 10, step -> setPlayerWakePercent(step * 10));
  }
  public static OptionInstance createTideRadiusOption() {
    return new OptionInstance<>("options.hexacreatecore.tide_radius", OptionInstance.noTooltip(),
    (c, v) -> Component.literal("Water Tide Distance: " + formatRadiusLabel(v * 8)),
      new OptionInstance.IntRange(0, 64), getTideRadiusMeters() / 8, step -> setTideRadiusMeters(step * 8));
  }
  public static OptionInstance createGrassWindOption() {
    return new OptionInstance<>("options.hexacreatecore.grass_wind_radius", OptionInstance.noTooltip(),
    (c, v) -> Component.literal("Grass Wind Distance: " + formatRadiusLabel(v * 4)),
      new OptionInstance.IntRange(0, 24), getGrassWindRadiusMeters() / 4, step -> setGrassWindRadiusMeters(step * 4));
  }
  public static OptionInstance createFootprintOption() {
    return new OptionInstance<>("options.hexacreatecore.footprint_radius", OptionInstance.noTooltip(),
    (c, v) -> Component.literal("Footprint Distance: " + formatRadiusLabel(v * 4)),
      new OptionInstance.IntRange(0, 24), getFootprintRadiusMeters() / 4, step -> setFootprintRadiusMeters(step * 4));
  }
  public static OptionInstance createMaxParticlesOption() {
    return new OptionInstance<>("options.hexacreatecore.max_particles", OptionInstance.noTooltip(),
    (c, v) -> Component.literal("Ambient Particles: " + formatParticlesLabel(v * 60)),
      new OptionInstance.IntRange(0, 14), getMaxAmbianceParticles() / 60, step -> setMaxAmbianceParticles(step * 60));
  }
  public static int getMaxLeafClusterBlocks() {
    ensureLoaded();
    return maxLeafClusterBlocks;
  }
  public static void setMaxLeafClusterBlocks(int val) {
    maxLeafClusterBlocks = clampStep(val, 16, 256, 16);
    save();
  }
  public static String formatClusterLabel(int blocks) {
    return blocks + " blocks";
  }
  public static OptionInstance createLeafClusterOption() {
    return new OptionInstance<>(
      "options.hexacreatecore.leaf_cluster_size",
      OptionInstance.noTooltip(),
    (c, v) -> Component.literal("Max Leaf Cluster: " + formatClusterLabel(v * 16)),
      new OptionInstance.IntRange(1, 16),
      getMaxLeafClusterBlocks() / 16,
      step -> setMaxLeafClusterBlocks(step * 16)
    );
  }
  public static int getLeafCanopyDepth() {
    ensureLoaded();
    return leafCanopyDepth;
  }
  public static void setLeafCanopyDepth(int val) {
    leafCanopyDepth = clampStep(val, 0, 4, 1);
    save();
  }
  public static String formatCanopyDepthLabel(int depth) {
    return (depth <= 0) ? "Outer Only" : (depth + (depth == 1 ? " layer" : " layers"));
  }
  public static OptionInstance createLeafCanopyDepthOption() {
    return new OptionInstance<>(
      "options.hexacreatecore.leaf_canopy_depth",
      OptionInstance.noTooltip(),
    (c, v) -> Component.literal("Leaf Canopy Depth: " + formatCanopyDepthLabel(v)),
      new OptionInstance.IntRange(0, 4),
      getLeafCanopyDepth(),
      AmbianceClientSettings::setLeafCanopyDepth
    );
  }
  private static int astralVfxDistanceTenths = 10;
  public static int getAstralVfxDistanceTenths() {
    return astralVfxDistanceTenths;
  }
  public static void setAstralVfxDistanceTenths(int tenths) {
    astralVfxDistanceTenths = net.minecraft.util.Mth.clamp(tenths, 5, 100);
  }
  public static float getAstralVfxDistanceScale() {
    return astralVfxDistanceTenths / 10.0f;
  }
  public static String formatAstralDistanceLabel(int tenths) {
    return String.format(java.util.Locale.ROOT, "%.1fx", tenths / 10.0f);
  }
  // Legacy getters/setters retained so external references compile cleanly
  public static int getTideDetailDistTenths() { ensureLoaded(); return tideDetailDistTenths; }
  public static void setTideDetailDistTenths(int val) { tideDetailDistTenths = clampStep(val, 1, 30, 1); save(); }
  public static float getTideDetailDistMultiplier() { return getTideDetailDistTenths() * 0.1f; }
  public static String formatTideDetailDistLabel(int tenths) {
    float mult = tenths * 0.1f;
    return String.format(java.util.Locale.ROOT, "%.1fx (%.1fm)", mult, 16.0f * mult);
  }
  public static int getTideLodCutoffTenths() { ensureLoaded(); return tideLodCutoffTenths; }
  public static void setTideLodCutoffTenths(int val) { tideLodCutoffTenths = clampStep(val, 1, 30, 1); save(); }
  public static float getTideLodCutoffMultiplier() { return getTideLodCutoffTenths() * 0.1f; }
  public static String formatTideLodCutoffLabel(int tenths) {
    float mult = tenths * 0.1f;
    return String.format(java.util.Locale.ROOT, "%.1fx (%.1fm)", mult, 24.0f * mult);
  }
  public static int getTideRefreshBudgetTenths() { ensureLoaded(); return tideRefreshBudgetTenths; }
  public static void setTideRefreshBudgetTenths(int val) { tideRefreshBudgetTenths = clampStep(val, 1, 30, 1); save(); }
  public static int getTideRefreshBudget() { return Math.max(1, Math.round(2.0f * getTideRefreshBudgetTenths() * 0.1f)); }
  public static String formatTideRefreshBudgetLabel(int tenths) {
    float mult = tenths * 0.1f;
    return String.format(java.util.Locale.ROOT, "%.1fx (%d/frame)", mult, Math.max(1, Math.round(2.0f * mult)));
  }
  public static int getTideScanBudgetTenths() { ensureLoaded(); return tideScanBudgetTenths; }
  public static void setTideScanBudgetTenths(int val) { tideScanBudgetTenths = clampStep(val, 1, 30, 1); save(); }
  public static int getTideScanBudget() { return Math.max(2, Math.round(16.0f * getTideScanBudgetTenths() * 0.1f)); }
  public static String formatTideScanBudgetLabel(int tenths) {
    float mult = tenths * 0.1f;
    return String.format(java.util.Locale.ROOT, "%.1fx (%d/frame)", mult, Math.max(2, Math.round(16.0f * mult)));
  }


  public static int getDeepWaveSpeedPercent() { ensureLoaded(); return deepWaveSpeedPercent; }
  public static void setDeepWaveSpeedPercent(int val) { deepWaveSpeedPercent = clampStep(val, 25, 250, 5); save(); }
  public static float getDeepWaveSpeed() { return getDeepWaveSpeedPercent() * 0.01f; }
  public static String formatWaveSpeedLabel(int percent) { return percent + "%"; }

  public static int getDeepWaveAmplitudePercent() { ensureLoaded(); return deepWaveAmplitudePercent; }
  public static void setDeepWaveAmplitudePercent(int val) { deepWaveAmplitudePercent = clampStep(val, 25, 250, 5); save(); }
  public static float getDeepWaveAmplitude() { return getDeepWaveAmplitudePercent() * 0.01f; }
  public static String formatWaveAmplitudeLabel(int percent) { return percent + "%"; }

}
