package com.genesiz.hexacreatecore.mixins.compat;

import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntSupplier;

@Mixin(targets = "net.caffeinemc.mods.sodium.client.gui.SodiumOptionsGUI", remap = false)
public abstract class SodiumOptionsAmbianceMixin {

  @Shadow
  @Final
  private List<Object> pages;

  @Inject(method = "<init>", at = @At("RETURN"), require = 0)
  private void hexacreatecore$injectSodiumAmbiancePage(CallbackInfo ci) {
    if (this.pages == null || this.pages.isEmpty()) return;

    try {
      ClassLoader cl = this.getClass().getClassLoader();
      Class<?> optionImplClass = Class.forName("net.caffeinemc.mods.sodium.client.gui.options.OptionImpl", false, cl);
      Class<?> storageClass = Class.forName("net.caffeinemc.mods.sodium.client.gui.options.storage.OptionStorage", false, cl);
      Class<?> controlClass = Class.forName("net.caffeinemc.mods.sodium.client.gui.options.control.Control", false, cl);
      Class<?> sliderControlClass = Class.forName("net.caffeinemc.mods.sodium.client.gui.options.control.SliderControl", false, cl);
      Class<?> formatterClass = Class.forName("net.caffeinemc.mods.sodium.client.gui.options.control.ControlValueFormatter", false, cl);
      Class<?> impactClass = Class.forName("net.caffeinemc.mods.sodium.client.gui.options.OptionImpact", false, cl);
      Class<?> optionGroupClass = Class.forName("net.caffeinemc.mods.sodium.client.gui.options.OptionGroup", false, cl);
      Class<?> optionPageClass = Class.forName("net.caffeinemc.mods.sodium.client.gui.options.OptionPage", false, cl);

      Object dummyStorage = Proxy.newProxyInstance(cl, new Class<?>[]{ storageClass }, (proxy, method, args) -> {
        if ("getData".equals(method.getName())) return AmbianceClientSettings.class;
        return null;
      });

      Object impactMedium = Enum.valueOf((Class<Enum>) impactClass, "MEDIUM");
      Object impactLow = Enum.valueOf((Class<Enum>) impactClass, "LOW");

      List<Object> options = new ArrayList<>();
      options.add(buildSodiumSlider(
        cl, optionImplClass, storageClass, controlClass, sliderControlClass, formatterClass, impactClass,
        dummyStorage, impactMedium,
        "Volumetric Ambiance Distance",
        "Controls the render distance of volumetric ground dust and jungle mist.",
        10, 100, 1,
        AmbianceClientSettings::getVolumetricDistanceTenths,
        AmbianceClientSettings::setVolumetricDistanceTenths,
        AmbianceClientSettings::formatDistanceLabel
      ));
      options.add(buildSodiumSlider(
        cl, optionImplClass, storageClass, controlClass, sliderControlClass, formatterClass, impactClass,
        dummyStorage, impactMedium,
        "Godray Max Shafts",
        "Maximum simultaneous volumetric sun and moon light shafts (0 disables godrays).",
        0, 128, 8,
        AmbianceClientSettings::getGodrayMaxShafts,
        AmbianceClientSettings::setGodrayMaxShafts,
        AmbianceClientSettings::formatGodrayLabel
      ));
      options.add(buildSodiumSlider(
        cl, optionImplClass, storageClass, controlClass, sliderControlClass, formatterClass, impactClass,
        dummyStorage, impactMedium,
        "Leaf Sway Radius",
        "Radius around the player where tree canopies sway in wind and part when brushed.",
        0, 48, 2,
        AmbianceClientSettings::getLeafSwayRadiusMeters,
        AmbianceClientSettings::setLeafSwayRadiusMeters,
        AmbianceClientSettings::formatRadiusLabel
      ));
      options.add(buildSodiumSlider(
        cl, optionImplClass, storageClass, controlClass, sliderControlClass, formatterClass, impactClass,
        dummyStorage, impactLow,
        "Plant Sway Radius",
        "Radius around the player where grass, flowers, mushrooms, and kelp sway and bend.",
        0, 32, 2,
        AmbianceClientSettings::getPlantSwayRadiusMeters,
        AmbianceClientSettings::setPlantSwayRadiusMeters,
        AmbianceClientSettings::formatRadiusLabel
      ));
      options.add(buildSodiumSlider(
        cl, optionImplClass, storageClass, controlClass, sliderControlClass, formatterClass, impactClass,
        dummyStorage, impactMedium,
        "Max Swaying Plants",
        "Caps simultaneous swaying grass, flowers, mushrooms, and kelp in dense biomes.",
        40, 600, 20,
        AmbianceClientSettings::getMaxSwayingPlants,
        AmbianceClientSettings::setMaxSwayingPlants,
        AmbianceClientSettings::formatPlantsLabel
      ));
      options.add(buildSodiumSlider(
        cl, optionImplClass, storageClass, controlClass, sliderControlClass, formatterClass, impactClass,
        dummyStorage, impactLow,
        "Player Wake Interaction",
        "Scales how strongly player movement scatters dust, parts mist, and bends nearby foliage.",
        0, 200, 10,
        AmbianceClientSettings::getPlayerWakePercent,
        AmbianceClientSettings::setPlayerWakePercent,
        AmbianceClientSettings::formatWakeLabel
      ));
      options.add(buildSodiumSlider(
        cl, optionImplClass, storageClass, controlClass, sliderControlClass, formatterClass, impactClass,
        dummyStorage, impactMedium,
        "Water Tide Distance",
        "Controls how far around the player water surfaces simulate lunar tides and shoreline waves (0 disables tides).",
        0, 512, 8,
        AmbianceClientSettings::getTideRadiusMeters,
        AmbianceClientSettings::setTideRadiusMeters,
        AmbianceClientSettings::formatRadiusLabel
      ));
      options.add(buildSodiumSlider(
        cl, optionImplClass, storageClass, controlClass, sliderControlClass, formatterClass, impactClass,
        dummyStorage, impactLow,
        "Grass Wind Distance",
        "Radius around the player where grass blocks render rolling wind waves (0 disables grass wind).",
        0, 96, 4,
        AmbianceClientSettings::getGrassWindRadiusMeters,
        AmbianceClientSettings::setGrassWindRadiusMeters,
        AmbianceClientSettings::formatRadiusLabel
      ));
      options.add(buildSodiumSlider(
        cl, optionImplClass, storageClass, controlClass, sliderControlClass, formatterClass, impactClass,
        dummyStorage, impactLow,
        "Footprint Distance",
        "Render distance for dynamic player footprints on natural ground (0 disables footprints).",
        0, 96, 4,
        AmbianceClientSettings::getFootprintRadiusMeters,
        AmbianceClientSettings::setFootprintRadiusMeters,
        AmbianceClientSettings::formatRadiusLabel
      ));
      options.add(buildSodiumSlider(
        cl, optionImplClass, storageClass, controlClass, sliderControlClass, formatterClass, impactClass,
        dummyStorage, impactMedium,
        "Ambient Particles",
        "Maximum simultaneous 3D motes, tumbling leaves, snow, and meteors (0 disables particles).",
        0, 840, 60,
        AmbianceClientSettings::getMaxAmbianceParticles,
        AmbianceClientSettings::setMaxAmbianceParticles,
        AmbianceClientSettings::formatParticlesLabel
      ));
      options.add(buildSodiumSlider(
        cl, optionImplClass, storageClass, controlClass, sliderControlClass, formatterClass, impactClass,
        dummyStorage, impactLow,
        "Max Leaf Cluster",
        "Splits large tree canopies into independent swaying branch clusters for smoother motion and higher FPS.",
        16, 256, 16,
        AmbianceClientSettings::getMaxLeafClusterBlocks,
        AmbianceClientSettings::setMaxLeafClusterBlocks,
        AmbianceClientSettings::formatClusterLabel
      ));


      Object groupBuilder = optionGroupClass.getMethod("createBuilder").invoke(null);
      Method addOpt = groupBuilder.getClass().getMethod("add", optionImplClass);
      for (Object opt : options) {
        addOpt.invoke(groupBuilder, opt);
      }
      Object group = groupBuilder.getClass().getMethod("build").invoke(groupBuilder);

      Object page = optionPageClass
        .getConstructor(Component.class, com.google.common.collect.ImmutableList.class)
        .newInstance(Component.literal("Ambiance"), com.google.common.collect.ImmutableList.of(group));

      this.pages.add(page);
    } catch (Throwable ignored) {
    }
  }

  @Unique
  private static Object buildSodiumSlider(
    ClassLoader cl,
    Class<?> optionImplClass,
    Class<?> storageClass,
    Class<?> controlClass,
    Class<?> sliderControlClass,
    Class<?> formatterClass,
    Class<?> impactClass,
    Object storage,
    Object impact,
    String title,
    String tooltip,
    int min, int max, int step,
    IntSupplier getter,
    IntConsumer setter,
    IntFunction<String> labelFmt
  ) throws Exception {
    Object builder = optionImplClass.getMethod("createBuilder", Class.class, storageClass)
      .invoke(null, int.class, storage);

    builder.getClass().getMethod("setName", Component.class).invoke(builder, Component.literal(title));
    builder.getClass().getMethod("setTooltip", Component.class).invoke(builder, Component.literal(tooltip));
    builder.getClass().getMethod("setImpact", impactClass).invoke(builder, impact);

    BiConsumer<Object, Integer> bindingSetter = (data, val) -> setter.accept(val);
    Function<Object, Integer> bindingGetter = data -> getter.getAsInt();
    builder.getClass().getMethod("setBinding", BiConsumer.class, Function.class)
      .invoke(builder, bindingSetter, bindingGetter);

    Object fmtProxy = Proxy.newProxyInstance(cl, new Class<?>[]{ formatterClass }, (proxy, method, args) -> {
      if ("format".equals(method.getName()) && args != null && args.length == 1
          && Array.get(args, 0) instanceof Integer val) {
        return Component.literal(labelFmt.apply(val));
      }
      return Component.empty();
    });

    Function<Object, Object> controlFactory = opt -> {
      try {
        return sliderControlClass
          .getConstructor(optionImplClass, int.class, int.class, int.class, formatterClass)
          .newInstance(opt, min, max, step, fmtProxy);
      } catch (Exception e) {
        throw new RuntimeException(e);
      }
    };
    builder.getClass().getMethod("setControl", Function.class).invoke(builder, controlFactory);

    return builder.getClass().getMethod("build").invoke(builder);
  }
}
