package com.genesiz.hexacreatecore.compat;

import com.genesiz.hexacreatecore.HexaCreateCore;
import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.neoforged.fml.loading.FMLPaths;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@EventBusSubscriber(modid = HexaCreateCore.MODID)
public final class ExternalPerfConfigTuner {

  private static final Path PREFS_PATH = FMLPaths.CONFIGDIR.get().resolve("hexacreatecore_perf_tuner.properties");
  private static final Set<String> WATCHED_MODS = Set.of("cosmicentropy", "c2me", "sable", "sablelife");

  private static boolean loaded = false;
  private static boolean autoTuneEnabled = true;
  private static int cosmicEntropyMode = 0; // 0 = OFF, 1 = Low, 2 = Default
  private static int c2meThreads = 0;       // 0 = Auto (cores - 3), 2..12 = explicit
  private static int sableRangeBlocks = 160; // 64..320 (step 32)
  private static boolean applying = false;
  private static int dhPreset = 1; // 0 = Manual (Off), 1 = Minimal (Fast), 2 = Balanced, 3 = High


  private ExternalPerfConfigTuner() {}

  public static int getDefaultC2meThreads() {
    int cores = Math.max(4, Runtime.getRuntime().availableProcessors() / 2);
    return Math.max(2, Math.min(12, cores - 3)); // 5 threads on an 8-core / 16-thread CPU
  }

  private static void ensureLoaded() {
    if (loaded) return;
    loaded = true;
    if (!Files.exists(PREFS_PATH)) return;
    Properties p = new Properties();
    try (InputStream in = Files.newInputStream(PREFS_PATH)) {
      p.load(in);
      autoTuneEnabled = Boolean.parseBoolean(p.getProperty("autoTuneEnabled", "true"));
      cosmicEntropyMode = Math.max(0, Math.min(2, Integer.parseInt(p.getProperty("cosmicEntropyMode", "0").trim())));
      c2meThreads = Math.max(0, Math.min(12, Integer.parseInt(p.getProperty("c2meThreads", "0").trim())));
      sableRangeBlocks = Math.max(64, Math.min(320, Integer.parseInt(p.getProperty("sableRangeBlocks", "160").trim())));
      dhPreset = Math.max(0, Math.min(3, Integer.parseInt(p.getProperty("dhPreset", "1").trim())));
    } catch (Throwable ignored) {}
  }

  private static void savePrefs() {
    ensureLoaded();
    Properties p = new Properties();
    p.setProperty("autoTuneEnabled", Boolean.toString(autoTuneEnabled));
    p.setProperty("cosmicEntropyMode", Integer.toString(cosmicEntropyMode));
    p.setProperty("c2meThreads", Integer.toString(c2meThreads));
    p.setProperty("sableRangeBlocks", Integer.toString(sableRangeBlocks));
    p.setProperty("dhPreset", Integer.toString(dhPreset));
    try {
      Files.createDirectories(PREFS_PATH.getParent());
      try (OutputStream out = Files.newOutputStream(PREFS_PATH)) {
        p.store(out, "HexaCreateCore External Mod Performance Tuning");
      }
    } catch (Throwable ignored) {}
  }

  @SubscribeEvent
  public static void onLoadComplete(FMLLoadCompleteEvent event) {
    event.enqueueWork(ExternalPerfConfigTuner::applyAllIfEnabled);
  }

  @SubscribeEvent
  public static void onConfigLoad(ModConfigEvent.Loading event) {
    if (WATCHED_MODS.contains(event.getConfig().getModId())) {
      applyAllIfEnabled();
    }
  }

  @SubscribeEvent
  public static void onConfigReload(ModConfigEvent.Reloading event) {
    if (WATCHED_MODS.contains(event.getConfig().getModId())) {
      applyAllIfEnabled();
    }
  }

  public static synchronized void applyAllIfEnabled() {
    ensureLoaded();
    if (!autoTuneEnabled || applying) return;
    applying = true;
    try {
      Path cfgDir = FMLPaths.CONFIGDIR.get();
      applyCosmicEntropy(cfgDir.resolve("cosmicentropy-client.toml"));
      applyC2me(cfgDir.resolve("c2me.toml"));
      applySable(cfgDir);
      applyDistantHorizons(cfgDir.resolve("DistantHorizons.toml"));
    } finally {
      applying = false;
    }
  }

  private static void applyCosmicEntropy(Path file) {
    if (!Files.exists(file)) return;
    if (cosmicEntropyMode == 0) {
      updateTomlKey(file, "enabled", "false");
    } else if (cosmicEntropyMode == 1) {
      updateTomlKey(file, "enabled", "true");
      updateTomlKey(file, "quality", "0");
      updateTomlKey(file, "bloom", "0.0");
      updateTomlKey(file, "distortion", "0.0");
      updateTomlKey(file, "worldSectionsPerTick", "1");
      updateTomlKey(file, "worldSnapshotBudgetMs", "1");
    } else {
      updateTomlKey(file, "enabled", "true");
      updateTomlKey(file, "quality", "1");
      updateTomlKey(file, "bloom", "0.8");
      updateTomlKey(file, "distortion", "1.0");
    }
  }
  private static void applyC2me(Path file) {
    if (!Files.exists(file)) return;
    int threads = (c2meThreads <= 0) ? getDefaultC2meThreads() : c2meThreads;
    updateTomlKey(file, "threadPoolPriorityPreset", "\"LOWER\"");
    updateTomlKey(file, "globalExecutorParallelism", Integer.toString(threads));
  }

  private static void applySable(Path cfgDir) {
    Path common = cfgDir.resolve("sable-common.toml");
    if (Files.exists(common)) {
      updateTomlKey(common, "sub_level_tracking_range", Double.toString((double) sableRangeBlocks));
      updateTomlKey(common, "sub_level_splitting_heatmap_steps", sableRangeBlocks <= 192 ? "50" : "200");
    }
    Path client = cfgDir.resolve("sable-client.toml");
    if (Files.exists(client)) {
      boolean lowOverhead = sableRangeBlocks <= 192;
      updateTomlKey(client, "sub_level_dynamic_shading", Boolean.toString(!lowOverhead));
      updateTomlKey(client, "sub_level_water_occlusion", Boolean.toString(!lowOverhead));
    }
    Path sableLife = cfgDir.resolve("sablelife-server.toml");
    if (Files.exists(sableLife)) {
      updateTomlKey(sableLife, "collisionChecksPerTick", sableRangeBlocks <= 192 ? "4194304" : "8388608");
    }
  }

  private static void updateTomlKey(Path path, String key, String newValue) {
    try {
      String content = Files.readString(path, StandardCharsets.UTF_8);
      Pattern pattern = Pattern.compile("(?m)^(\\s*" + Pattern.quote(key) + "\\s*=\\s*)([^#\\r\\n]+)(.*)$");
      Matcher matcher = pattern.matcher(content);
      if (matcher.find()) {
        String currentVal = matcher.group(2).trim();
        if (currentVal.equals(newValue)) return;
        String updated = matcher.replaceFirst(
          Matcher.quoteReplacement(matcher.group(1) + newValue) + "$3"
        );
        Files.writeString(path, updated, StandardCharsets.UTF_8);
      }
    } catch (Throwable ignored) {}
  }

  public static OptionInstance<Boolean> createAutoTuneOption() {
    ensureLoaded();
    return OptionInstance.createBoolean(
      "options.hexacreatecore.auto_tune_external",
      autoTuneEnabled,
      val -> {
        autoTuneEnabled = val;
        savePrefs();
        applyAllIfEnabled();
      }
    );
  }

  public static OptionInstance<Integer> createCosmicEntropyOption() {
    ensureLoaded();
    return new OptionInstance<>(
      "options.hexacreatecore.cosmic_entropy_mode",
      OptionInstance.noTooltip(),
      (c, v) -> Component.literal("Cosmic Entropy FX: " + (v == 0 ? "OFF (Fast)" : (v == 1 ? "Low" : "Default"))),
      new OptionInstance.IntRange(0, 2),
      cosmicEntropyMode,
      val -> {
        cosmicEntropyMode = val;
        savePrefs();
        applyAllIfEnabled();
      }
    );
  }

  public static OptionInstance<Integer> createC2meThreadsOption() {
    ensureLoaded();
    int initialSlider = (c2meThreads <= 0) ? 1 : c2meThreads;
    return new OptionInstance<>(
      "options.hexacreatecore.c2me_threads",
      OptionInstance.noTooltip(),
      (c, v) -> Component.literal("C2ME Threads (Restart): " + (v <= 1 ? ("Auto (" + getDefaultC2meThreads() + ")") : v)),
      new OptionInstance.IntRange(1, 12),
      initialSlider,
      val -> {
        c2meThreads = (val <= 1) ? 0 : val;
        savePrefs();
        applyAllIfEnabled();
      }
    );
  }

  public static OptionInstance<Integer> createSableRangeOption() {
    ensureLoaded();
    return new OptionInstance<>(
      "options.hexacreatecore.sable_range",
      OptionInstance.noTooltip(),
    (c, v) -> Component.literal("Sable Physics Range: " + (v * 32) + "m" + ((v * 32) <= 192 ? " (Tuned)" : "")),
      new OptionInstance.IntRange(2, 10),
      sableRangeBlocks / 32,
      step -> {
        sableRangeBlocks = step * 32;
        savePrefs();
        applyAllIfEnabled();
      }
    );
  }

  public static int getAutoTuneInt() {
    ensureLoaded();
    return autoTuneEnabled ? 1 : 0;
  }

  public static void setAutoTuneInt(int val) {
    autoTuneEnabled = (val > 0);
    savePrefs();
    applyAllIfEnabled();
  }

  public static String formatAutoTuneLabel(int val) {
    return val > 0 ? "Enabled" : "Manual (Off)";
  }

  public static int getCosmicEntropyMode() {
    ensureLoaded();
    return cosmicEntropyMode;
  }

  public static void setCosmicEntropyMode(int val) {
    cosmicEntropyMode = Math.max(0, Math.min(2, val));
    savePrefs();
    applyAllIfEnabled();
  }

  public static String formatCosmicEntropyLabel(int val) {
    return val == 0 ? "OFF (Fast)" : (val == 1 ? "Low" : "Default");
  }

  public static int getC2meThreadsSlider() {
    ensureLoaded();
    return (c2meThreads <= 0) ? 1 : c2meThreads;
  }

  public static void setC2meThreadsSlider(int val) {
    c2meThreads = (val <= 1) ? 0 : Math.max(2, Math.min(12, val));
    savePrefs();
    applyAllIfEnabled();
  }

  public static String formatC2meThreadsLabel(int val) {
    return val <= 1 ? ("Auto (" + getDefaultC2meThreads() + ")") : (val + " threads");
  }

  public static int getSableRangeBlocks() {
    ensureLoaded();
    return sableRangeBlocks;
  }

  public static void setSableRangeBlocks(int blocks) {
    sableRangeBlocks = Math.max(64, Math.min(320, blocks));
    savePrefs();
    applyAllIfEnabled();
  }

  public static String formatSableRangeLabel(int blocks) {
    return blocks + "m" + (blocks <= 192 ? " (Tuned)" : "");
  }

  public static void saveAll() {
    savePrefs();
    applyAllIfEnabled();
  }

    private static void applyDistantHorizons(Path file) {
    if (!Files.exists(file) || dhPreset <= 0) return;
    int physicalCores = Math.max(4, Runtime.getRuntime().availableProcessors() / 2);

    if (dhPreset == 1) {
      // Minimal (Fast): 128m LODs, Medium quality, 1-2 low-priority threads, SURFACE_ONLY
      int threads = (physicalCores >= 12) ? 2 : 1;
      updateTomlKey(file, "lodChunkRenderDistanceRadius", "128");
      updateTomlKey(file, "verticalQuality", "\"MEDIUM\"");
      updateTomlKey(file, "horizontalQuality", "\"MEDIUM\"");
      updateTomlKey(file, "numberOfThreads", Integer.toString(threads));
      updateTomlKey(file, "threadRunTimeRatio", "\"0.5\"");
      updateTomlKey(file, "threadPriority", "4");
      updateTomlKey(file, "generatorPlan", "\"SURFACE_ONLY\"");
      updateTomlKey(file, "chunkGeneratorMode", "\"FEATURES\"");
      updateTomlKey(file, "enableVanillaFog", "false");
      updateTomlKey(file, "enableDhFog", "false");
    } else if (dhPreset == 2) {
      // Balanced: 192m LODs, Medium quality, 2-3 threads, SURFACE_ONLY
      int threads = Math.max(2, Math.min(4, physicalCores / 3));
      updateTomlKey(file, "lodChunkRenderDistanceRadius", "192");
      updateTomlKey(file, "verticalQuality", "\"MEDIUM\"");
      updateTomlKey(file, "horizontalQuality", "\"MEDIUM\"");
      updateTomlKey(file, "numberOfThreads", Integer.toString(threads));
      updateTomlKey(file, "threadRunTimeRatio", "\"0.75\"");
      updateTomlKey(file, "threadPriority", "4");
      updateTomlKey(file, "generatorPlan", "\"SURFACE_ONLY\"");
      updateTomlKey(file, "chunkGeneratorMode", "\"FEATURES\"");
      updateTomlKey(file, "enableVanillaFog", "false");
      updateTomlKey(file, "enableDhFog", "false");
    } else {
      // High: 256m LODs, High quality, half-cores threads, SURFACE_THEN_CHUNKS
      int threads = Math.max(3, Math.min(6, physicalCores / 2));
      updateTomlKey(file, "lodChunkRenderDistanceRadius", "256");
      updateTomlKey(file, "verticalQuality", "\"HIGH\"");
      updateTomlKey(file, "horizontalQuality", "\"HIGH\"");
      updateTomlKey(file, "numberOfThreads", Integer.toString(threads));
      updateTomlKey(file, "threadRunTimeRatio", "\"1.0\"");
      updateTomlKey(file, "threadPriority", "5");
      updateTomlKey(file, "generatorPlan", "\"SURFACE_THEN_CHUNKS\"");
      updateTomlKey(file, "enableVanillaFog", "false");
      updateTomlKey(file, "enableDhFog", "false");
    }
  }

  public static int getDhPreset() {
    ensureLoaded();
    return dhPreset;
  }

  public static void setDhPreset(int val) {
    dhPreset = Math.max(0, Math.min(3, val));
    savePrefs();
    applyAllIfEnabled();
  }

  public static String formatDhPresetLabel(int val) {
    return switch (val) {
      case 1 -> "Minimal (128ch, Fast)";
      case 2 -> "Balanced (192ch)";
      case 3 -> "High (256ch)";
      default -> "Manual (Off)";
    };
  }


  public static final String ZGC_JVM_ARGS =
  "-XX:+UseZGC -XX:+ZGenerational -XX:+AlwaysPreTouch -XX:+DisableExplicitGC -XX:+PerfDisableSharedMem";

  public static void copyZgcArgsToClipboard() {
    try {
      net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
      if (mc != null && mc.keyboardHandler != null) {
        mc.keyboardHandler.setClipboard(ZGC_JVM_ARGS);
        if (mc.player != null) {
          mc.player.sendSystemMessage(Component.literal(
            "§b[HexaCreate] §aCopied Generational ZGC JVM arguments to clipboard! Paste them into your launcher's Additional Arguments (set RAM to 10–12 GB)."
          ));
        }
      }
    } catch (Throwable ignored) {}
  }

  private static int zgcCopyToggle = 0;

  public static int getZgcCopyToggle() {
    return zgcCopyToggle;
  }

  public static void setZgcCopyToggle(int val) {
    zgcCopyToggle = val;
    try {
      net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
      if (mc != null && mc.keyboardHandler != null) {
        mc.keyboardHandler.setClipboard(ZGC_JVM_ARGS);
        if (mc.player != null) {
          mc.player.sendSystemMessage(Component.literal(
            "§b[HexaCreate] §aCopied Generational ZGC JVM arguments to clipboard! Paste them into your launcher's Additional Arguments (set RAM to 10–12 GB)."
          ));
        }
      }
    } catch (Throwable ignored) {}
  }

  public static String formatZgcCopyLabel(int val) {
    return (val == 0) ? "Click to Copy" : "Copied to Clipboard!";
  }

  public static boolean isAutoTuneEnabled() {
    ensureLoaded();
    return autoTuneEnabled;
  }

  public static void setAutoTuneEnabled(boolean enabled) {
    autoTuneEnabled = enabled;
    savePrefs();
    applyAllIfEnabled();
  }

  public static boolean isZgcCopied() {
    return zgcCopyToggle > 0;
  }

  public static void setZgcCopied(boolean val) {
    setZgcCopyToggle(val ? 1 : 0);
  }

  public enum ZgcCopyAction {
    COPY("Copy ZGC Flags");

    private final String label;
    ZgcCopyAction(String label) { this.label = label; }
    public Component getText() { return Component.literal(this.label); }
  }
}
