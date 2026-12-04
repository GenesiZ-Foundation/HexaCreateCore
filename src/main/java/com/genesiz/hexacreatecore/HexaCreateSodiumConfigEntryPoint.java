package com.genesiz.hexacreatecore;

import com.genesiz.hexacreatecore.compat.ExternalPerfConfigTuner;
import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings;
import net.caffeinemc.mods.sodium.api.config.ConfigEntryPoint;
import net.caffeinemc.mods.sodium.api.config.StorageEventHandler;
import net.caffeinemc.mods.sodium.api.config.option.OptionImpact;
import net.caffeinemc.mods.sodium.api.config.structure.ConfigBuilder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntSupplier;

import static net.caffeinemc.mods.sodium.api.config.option.OptionImpact.HIGH;
import static net.caffeinemc.mods.sodium.api.config.option.OptionImpact.LOW;
import static net.caffeinemc.mods.sodium.api.config.option.OptionImpact.MEDIUM;

public final class HexaCreateSodiumConfigEntryPoint implements ConfigEntryPoint {

  private enum ActionState { READY, COPIED }

  private record Toggle(
    String id, String name, String tooltip, OptionImpact impact,
    boolean def, BooleanSupplier get, Consumer<Boolean> set
  ) {}

  private record Slider(
    String id, String name, String tooltip, OptionImpact impact,
    int min, int max, int step, int def,
    IntSupplier get, IntConsumer set, IntFunction<String> fmt
  ) {}

  private record Action(
    String id, String name, String tooltip, OptionImpact impact,
    String buttonLabel, Runnable onClick
  ) {}

  private record Group(String name, List<Toggle> toggles, List<Slider> sliders, List<Action> actions) {
    Group(String name, List<Slider> sliders) {
      this(name, List.of(), sliders, List.of());
    }
    Group(String name, List<Toggle> toggles, List<Slider> sliders) {
      this(name, toggles, sliders, List.of());
    }
    static Group actions(String name, List<Action> actions) {
      return new Group(name, List.of(), List.of(), actions);
    }
  }

  private record Page(String name, List<Group> groups) {}

  private static final StorageEventHandler SAVE = () -> {
    AmbianceClientSettings.save();
    ExternalPerfConfigTuner.saveAll();
  };
  private static final ResourceLocation ICON = ResourceLocation.fromNamespaceAndPath("hexacreatecore", "icon.png");

  private static final List<Page> SCHEMA = List.of(
    new Page("Atmosphere", List.of(
      new Group("Volumetrics & Sky", List.of(
        new Slider("volumetric_distance", "Volumetric Ambiance Distance",
          "Controls the render distance of volumetric ground dust, cave mist, and jungle haze.",
          MEDIUM, 10, 100, 1, 10,
          AmbianceClientSettings::getVolumetricDistanceTenths, AmbianceClientSettings::setVolumetricDistanceTenths, AmbianceClientSettings::formatDistanceLabel),
        new Slider("godray_shafts", "Godray Max Shafts",
          "Maximum simultaneous volumetric sun and moon light shafts (0 disables godrays).",
          MEDIUM, 0, 128, 8, 48,
          AmbianceClientSettings::getGodrayMaxShafts, AmbianceClientSettings::setGodrayMaxShafts, AmbianceClientSettings::formatGodrayLabel)
      ))
    )),
    new Page("Water & Tides", List.of(
      new Group("Tides & Wave Features",
        List.of(
          new Toggle("coastal_waves_enabled", "Coastal Waves & Beach Swash",
            "Simulates breaking coastal swells that split into smaller white-foam shore waves.",
            MEDIUM, true,
            AmbianceClientSettings::isCoastalWavesEnabled, AmbianceClientSettings::setCoastalWavesEnabled),
          new Toggle("beach_backwash_enabled", "Beach Backwash Water Film",
            "Leaves a thin layer of water behind coastal wakes on sand that slowly retracts back to sea.",
            LOW, true,
            AmbianceClientSettings::isBeachBackwashEnabled, AmbianceClientSettings::setBeachBackwashEnabled),
          new Toggle("deep_tide_enabled", "Deep Water Tide Oscillation",
            "Animates rolling sub-voxel height swells across deep water beyond the shoreline.",
            HIGH, true,
            AmbianceClientSettings::isDeepTideEnabled, AmbianceClientSettings::setDeepTideEnabled),
          new Toggle("splash_droplets_enabled", "3D Splash Droplets",
            "Spawns physical 3D water droplets in the air when players, boats, or mobs splash into water.",
            LOW, true,
            AmbianceClientSettings::isSplashDropletsEnabled, AmbianceClientSettings::setSplashDropletsEnabled)
        ),
        List.of(
          new Slider("tide_radius", "Water Tide Distance",
            "Controls how far around the player water surfaces simulate volumetric tides and waves (0 disables tides).",
            MEDIUM, 0, 512, 8, 64,
            AmbianceClientSettings::getTideRadiusMeters, AmbianceClientSettings::setTideRadiusMeters, AmbianceClientSettings::formatRadiusLabel),
          new Slider("player_wake", "Player & Entity Wake Strength",
            "Scales how strongly movement creates water ripples, scatters dust, and bends nearby foliage.",
            LOW, 0, 200, 10, 100,
            AmbianceClientSettings::getPlayerWakePercent, AmbianceClientSettings::setPlayerWakePercent, AmbianceClientSettings::formatWakeLabel)
        )
      ),
      new Group("Voxel Water Performance", List.of(
        new Slider("water_detail_dist", "Voxel Wave Detail Distance",
          "Distance around the player where active waves render full 16x16 sub-voxel meshes before switching to merged quads.",
          HIGH, 8, 96, 4, 42,
          AmbianceClientSettings::getWaterDetailDistMeters, AmbianceClientSettings::setWaterDetailDistMeters, AmbianceClientSettings::formatRadiusLabel),
        new Slider("entity_wake_dist", "Entity Wake Distance",
          "Maximum distance around the player where entities, boats, and mobs generate water wakes.",
          MEDIUM, 0, 64, 4, 20,
          AmbianceClientSettings::getEntityWakeDistMeters, AmbianceClientSettings::setEntityWakeDistMeters, AmbianceClientSettings::formatRadiusLabel),
        new Slider("max_coastal_waves", "Max Active Coastal Waves",
          "Caps simultaneous near-shore swells and breaking shore waves simulated around the player.",
          HIGH, 0, 24, 2, 10,
          AmbianceClientSettings::getMaxCoastalWaves, AmbianceClientSettings::setMaxCoastalWaves, AmbianceClientSettings::formatCoastalWavesLabel),
        new Slider("coastal_spawn_radius", "Coastal Wave Spawn Radius",
          "Radius around the player where new coastal swells can form along shallow shelves.",
          MEDIUM, 16, 64, 4, 36,
          AmbianceClientSettings::getCoastalSpawnRadiusMeters, AmbianceClientSettings::setCoastalSpawnRadiusMeters, AmbianceClientSettings::formatRadiusLabel),
        new Slider("max_swash_reach", "Max Beach Swash Reach",
          "Maximum distance in blocks that coastal wave wakes can wash onto dry beaches (requires chunk reload for higher values).",
          LOW, 0, 6, 1, 6,
          AmbianceClientSettings::getMaxSwashReachBlocks, AmbianceClientSettings::setMaxSwashReachBlocks, AmbianceClientSettings::formatSwashReachLabel),
        new Slider("shore_split_max", "Shore Wave Split Complexity",
          "Maximum number of smaller breaking waves each coastal swell can split into upon hitting the shore.",
          LOW, 1, 3, 1, 3,
          AmbianceClientSettings::getShoreWaveMaxSplit, AmbianceClientSettings::setShoreWaveMaxSplit, AmbianceClientSettings::formatShoreSplitLabel),
        new Slider("water_sim_tps", "Water Simulation Tick Rate",
          "Controls how many times per second the 2D voxel wave physics advances (lower values reduce CPU usage).",
          MEDIUM, 10, 20, 5, 20,
          AmbianceClientSettings::getWaterSimTps, AmbianceClientSettings::setWaterSimTps, AmbianceClientSettings::formatTpsLabel),
        new Slider("calm_merge_size", "Calm Patch Merge Size",
          "Maximum block span merged into a single quad across calm or uniform tide water.",
          LOW, 4, 16, 4, 16,
          AmbianceClientSettings::getCalmPatchMergeSize, AmbianceClientSettings::setCalmPatchMergeSize, AmbianceClientSettings::formatMergeSizeLabel),
        new Slider("deep_wave_speed", "Ocean Wave Speed",
          "Scales the travel speed of deep ocean swells and coastal waves.",
          LOW, 25, 250, 5, 100,
          AmbianceClientSettings::getDeepWaveSpeedPercent, AmbianceClientSettings::setDeepWaveSpeedPercent, AmbianceClientSettings::formatWaveSpeedLabel),
        new Slider("deep_wave_amplitude", "Ocean Wave Amplitude",
          "Scales the vertical height of deep ocean swells and shore run-up.",
          LOW, 25, 250, 5, 100,
          AmbianceClientSettings::getDeepWaveAmplitudePercent, AmbianceClientSettings::setDeepWaveAmplitudePercent, AmbianceClientSettings::formatWaveAmplitudeLabel)

      ))
    )),
    new Page("Foliage & Wind", List.of(
      new Group("Trees & Canopies", List.of(
        new Slider("leaf_sway_radius", "Leaf Sway Radius",
          "Radius around the player where tree canopies sway in wind and part when brushed.",
          MEDIUM, 0, 48, 2, 18,
          AmbianceClientSettings::getLeafSwayRadiusMeters, AmbianceClientSettings::setLeafSwayRadiusMeters, AmbianceClientSettings::formatRadiusLabel),
        new Slider("leaf_cluster_size", "Max Leaf Cluster",
          "Splits large tree canopies into independent swaying branch clusters for smoother motion and higher FPS.",
          LOW, 16, 256, 16, 64,
          AmbianceClientSettings::getMaxLeafClusterBlocks, AmbianceClientSettings::setMaxLeafClusterBlocks, AmbianceClientSettings::formatClusterLabel),
        new Slider("leaf_canopy_depth", "Leaf Canopy Depth",
          "Controls how many interior leaf layers render 3D wind sway beneath the outer canopy shell.",
          MEDIUM, 0, 4, 1, 1,
          AmbianceClientSettings::getLeafCanopyDepth, AmbianceClientSettings::setLeafCanopyDepth, AmbianceClientSettings::formatCanopyDepthLabel)
      )),
      new Group("Plants & Grass", List.of(
        new Slider("plant_sway_radius", "Plant Sway Radius",
          "Radius around the player where grass, flowers, mushrooms, and kelp sway and bend.",
          LOW, 0, 32, 2, 14,
          AmbianceClientSettings::getPlantSwayRadiusMeters, AmbianceClientSettings::setPlantSwayRadiusMeters, AmbianceClientSettings::formatRadiusLabel),
        new Slider("max_swaying_plants", "Max Swaying Plants",
          "Caps simultaneous swaying grass, flowers, mushrooms, and kelp in dense biomes.",
          MEDIUM, 40, 600, 20, 260,
          AmbianceClientSettings::getMaxSwayingPlants, AmbianceClientSettings::setMaxSwayingPlants, AmbianceClientSettings::formatPlantsLabel),
        new Slider("grass_wind_radius", "Grass Wind Distance",
          "Radius around the player where grass blocks render rolling wind waves (0 disables grass wind).",
          LOW, 0, 96, 4, 44,
          AmbianceClientSettings::getGrassWindRadiusMeters, AmbianceClientSettings::setGrassWindRadiusMeters, AmbianceClientSettings::formatRadiusLabel)
      ))
    )),
    new Page("World & Critters", List.of(
      new Group("Ambient Ecosystem & Trails", List.of(
        new Slider("max_particles", "Ambient Critters & Motes",
          "Maximum simultaneous 3D critters, fireflies, butterflies, fish, tumbling leaves, and meteors (0 disables).",
          MEDIUM, 0, 840, 60, 420,
          AmbianceClientSettings::getMaxAmbianceParticles, AmbianceClientSettings::setMaxAmbianceParticles, AmbianceClientSettings::formatParticlesLabel),
        new Slider("footprint_radius", "Footprint Distance",
          "Render distance for dynamic player footprints on natural ground (0 disables footprints).",
          LOW, 0, 96, 4, 48,
          AmbianceClientSettings::getFootprintRadiusMeters, AmbianceClientSettings::setFootprintRadiusMeters, AmbianceClientSettings::formatRadiusLabel),
        new Slider("astral_vfx_distance", "Astral & Lumen VFX Distance",
          "Scales the fade and render distance of Lumen Array galaxies, stars, light pillars, and Astral Sorcery VFX (0.5x to 10.0x).",
          MEDIUM, 5, 100, 1, 10,
          AmbianceClientSettings::getAstralVfxDistanceTenths, AmbianceClientSettings::setAstralVfxDistanceTenths, AmbianceClientSettings::formatAstralDistanceLabel)
      ))
    )),
    new Page("Performance", List.of(
      new Group("External Mod Auto-Tuning",
        List.of(
          new Toggle("auto_tune_external", "Auto-Tune External Mods",
            "Automatically applies tuned performance defaults to Cosmic Entropy, C2ME, Sable, and Distant Horizons on launch.",
            MEDIUM, true,
            ExternalPerfConfigTuner::isAutoTuneEnabled, ExternalPerfConfigTuner::setAutoTuneEnabled)
        ),
        List.of(
          new Slider("cosmic_entropy_mode", "Cosmic Entropy FX",
            "Controls Cosmic Entropy post-processing and OpenGL state capture (OFF saves ~3.5 ms/frame on Zink/NVK).",
            HIGH, 0, 2, 1, 0,
            ExternalPerfConfigTuner::getCosmicEntropyMode, ExternalPerfConfigTuner::setCosmicEntropyMode, ExternalPerfConfigTuner::formatCosmicEntropyLabel),
          new Slider("c2me_threads", "C2ME Worker Threads (Restart)",
            "Caps C2ME worldgen worker threads so CPU cores remain free for the render thread, server tick, and Vulkan driver.",
            HIGH, 1, 12, 1, 1,
            ExternalPerfConfigTuner::getC2meThreadsSlider, ExternalPerfConfigTuner::setC2meThreadsSlider, ExternalPerfConfigTuner::formatC2meThreadsLabel),
          new Slider("sable_range", "Sable Physics Tracking Range",
            "Controls Sable sub-level physics tracking distance and broad-phase check budget (160m cuts idle overhead by ~75%).",
            MEDIUM, 64, 320, 32, 160,
            ExternalPerfConfigTuner::getSableRangeBlocks, ExternalPerfConfigTuner::setSableRangeBlocks, ExternalPerfConfigTuner::formatSableRangeLabel),
          new Slider("distant_horizons_preset", "Distant Horizons Auto-Tune",
            "Automatically configures Distant Horizons LOD radius, thread budget, SURFACE_ONLY generator, and fog removal.",
            HIGH, 0, 3, 1, 1,
            ExternalPerfConfigTuner::getDhPreset, ExternalPerfConfigTuner::setDhPreset, ExternalPerfConfigTuner::formatDhPresetLabel)
        )
      ),
      Group.actions("Java 21 Garbage Collector", List.of(
        new Action("copy_zgc_args", "Java 21 ZGC Arguments",
          "Copies recommended Java 21 Generational ZGC flags (-XX:+UseZGC -XX:+ZGenerational ...) to your clipboard for pasting into your launcher.",
          LOW, "Copy Flags", ExternalPerfConfigTuner::copyZgcArgsToClipboard)
      ))
    ))
  );
  @Override
  public void registerConfigLate(ConfigBuilder builder) {
    var mod = builder.registerOwnModOptions().setName("HexaCreate").setNonTintedIcon(ICON);
    for (var page : SCHEMA) {
      var pageBuilder = builder.createOptionPage().setName(Component.literal(page.name()));
      for (var group : page.groups()) {
        var groupBuilder = builder.createOptionGroup().setName(Component.literal(group.name()));
        for (var t : group.toggles()) {
          groupBuilder.addOption(builder.createBooleanOption(ResourceLocation.fromNamespaceAndPath("hexacreatecore", t.id()))
            .setName(Component.literal(t.name()))
            .setTooltip(Component.literal(t.tooltip()))
            .setImpact(t.impact())
            .setStorageHandler(SAVE)
            .setDefaultValue(t.def())
            .setBinding(t.set()::accept, t.get()::getAsBoolean));
        }
        for (var s : group.sliders()) {
          groupBuilder.addOption(builder.createIntegerOption(ResourceLocation.fromNamespaceAndPath("hexacreatecore", s.id()))
            .setName(Component.literal(s.name()))
            .setTooltip(Component.literal(s.tooltip()))
            .setImpact(s.impact())
            .setStorageHandler(SAVE)
            .setRange(s.min(), s.max(), s.step())
            .setDefaultValue(s.def())
            .setValueFormatter(v -> Component.literal(s.fmt().apply(v)))
            .setBinding(s.set()::accept, s.get()::getAsInt));
        }
        for (var a : group.actions()) {
          final ActionState[] state = { ActionState.READY };
          groupBuilder.addOption(builder.createEnumOption(ResourceLocation.fromNamespaceAndPath("hexacreatecore", a.id()), ActionState.class)
            .setName(Component.literal(a.name()))
            .setTooltip(Component.literal(a.tooltip()))
            .setImpact(a.impact())
            .setStorageHandler(() -> {})
            .setDefaultValue(ActionState.READY)
            .setElementNameProvider(v -> {
              if (v == ActionState.COPIED && state[0] != ActionState.COPIED) {
                state[0] = ActionState.COPIED;
                a.onClick().run();
              } else if (v == ActionState.READY) {
                state[0] = ActionState.READY;
              }
              return Component.literal(v == ActionState.COPIED ? "Copied!" : a.buttonLabel());
            })
            .setBinding(v -> {}, () -> state[0]));
        }
        pageBuilder.addOptionGroup(groupBuilder);
      }
      mod.addPage(pageBuilder);
    }
  }
}
