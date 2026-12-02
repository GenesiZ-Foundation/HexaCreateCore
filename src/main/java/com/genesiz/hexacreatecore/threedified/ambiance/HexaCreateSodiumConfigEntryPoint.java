package com.genesiz.hexacreatecore.threedified.ambiance;

import net.caffeinemc.mods.sodium.api.config.ConfigEntryPoint;
import net.caffeinemc.mods.sodium.api.config.StorageEventHandler;
import net.caffeinemc.mods.sodium.api.config.option.OptionImpact;
import net.caffeinemc.mods.sodium.api.config.structure.ConfigBuilder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntSupplier;

import static net.caffeinemc.mods.sodium.api.config.option.OptionImpact.LOW;
import static net.caffeinemc.mods.sodium.api.config.option.OptionImpact.MEDIUM;

public final class HexaCreateSodiumConfigEntryPoint implements ConfigEntryPoint {

  private record Slider(
    String id, String name, String tooltip, OptionImpact impact,
    int min, int max, int step, int def,
    IntSupplier get, IntConsumer set, IntFunction<String> fmt
  ) {}

  private record Group(String name, List<Slider> sliders) {}
  private record Page(String name, List<Group> groups) {}

  private static final StorageEventHandler SAVE = AmbianceClientSettings::save;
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
      new Group("Tides & Player Wake", List.of(
        new Slider("tide_radius", "Water Tide Distance",
          "Controls how far around the player water surfaces simulate lunar tides and shoreline waves (0 disables tides).",
          MEDIUM, 0, 512, 8, 64,
          AmbianceClientSettings::getTideRadiusMeters, AmbianceClientSettings::setTideRadiusMeters, AmbianceClientSettings::formatRadiusLabel),
        new Slider("player_wake", "Player Wake Interaction",
          "Scales how strongly player movement creates water ripples, scatters dust, and bends nearby foliage.",
          LOW, 0, 200, 10, 100,
          AmbianceClientSettings::getPlayerWakePercent, AmbianceClientSettings::setPlayerWakePercent, AmbianceClientSettings::formatWakeLabel)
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
    ))
  );

  @Override
  public void registerConfigLate(ConfigBuilder builder) {
    var mod = builder.registerOwnModOptions().setName("HexaCreate").setNonTintedIcon(ICON);
    for (var page : SCHEMA) {
      var pageBuilder = builder.createOptionPage().setName(Component.literal(page.name()));
      for (var group : page.groups()) {
        var groupBuilder = builder.createOptionGroup().setName(Component.literal(group.name()));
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
        pageBuilder.addOptionGroup(groupBuilder);
      }
      mod.addPage(pageBuilder);
    }
  }
}
