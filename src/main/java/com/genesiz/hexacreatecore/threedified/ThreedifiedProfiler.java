package com.genesiz.hexacreatecore.threedified;

import com.genesiz.hexacreatecore.HexaCreateCore;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforgespi.language.IModInfo;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@EventBusSubscriber(modid = HexaCreateCore.MODID, value = Dist.CLIENT)
public final class ThreedifiedProfiler {

  public static final String CAT_ALL = "All";
  public static final String CAT_WATCHED = "Watched";
  public static final String CAT_ASTRAL_3D = "Astral Sorcery (3D)";
  public static final String CAT_AMBIANCE = "3Dified & UI";
  public static final String CAT_HEXCASTING = "Hexcasting (3D)";
  public static final String CAT_CREATE_WONDERUM = "Create / Wonderum";
  public static final String CAT_BOSSRUSH = "BossRush";
  public static final String CAT_DIFFICULTY = "Difficulty";

  private static final Set<String> IGNORED_MOD_IDS = Set.of(
    "minecraft", "neoforge", "hexacreatecore", "java", "fml"
  );

  private static final Set<String> WATCHED_LABELS =
  java.util.Collections.newSetFromMap(new ConcurrentHashMap<>());

  public static boolean isWatchedLabel(String label) {
    return label != null && WATCHED_LABELS.contains(label);
  }


  public static final class Bucket {
    public final String name;
    public final String category;
    long frameNs;
    int frameCalls;
    public double emaNs;
    public long peakNs;
    public int emaCalls;

    Bucket(String name, String category) {
      this.name = name;
      this.category = category;
    }

    void endFrame() {
      if (emaNs == 0.0) {
        emaNs = frameNs;
      } else {
        emaNs = emaNs * 0.90 + frameNs * 0.10;
      }
      if (frameNs > peakNs) {
        peakNs = frameNs;
      }
      emaCalls = frameCalls;
      frameNs = 0L;
      frameCalls = 0;
    }
  }

  public static final int FPS_HISTORY_CAPACITY = 300;
  private static final float[] FPS_HISTORY = new float[FPS_HISTORY_CAPACITY];
  private static int fpsHistoryCount = 0;
  private static int fpsHistoryHead = 0;
  private static long lastFpsSampleNs = 0L;
  private static int framesSinceSample = 0;
  private static float currentFps = 0.0f;

  private static final Map<String, Bucket> BUCKETS = new ConcurrentHashMap<>(128);
  private static final Map<String, String> MOD_ID_TO_CATEGORY = new ConcurrentHashMap<>(64);
  private static final CopyOnWriteArrayList<String> CATEGORIES = new CopyOnWriteArrayList<>(List.of(
    CAT_ALL, CAT_AMBIANCE, CAT_ASTRAL_3D, CAT_HEXCASTING, CAT_CREATE_WONDERUM, CAT_BOSSRUSH, CAT_DIFFICULTY
  ));

  private static volatile boolean modsScouted = false;
  private static int frameCounter = 0;
  private static boolean visible = false;
  private static boolean anchored = false;
  private static int activeCategoryIdx = 0;

  private ThreedifiedProfiler() {}

  public static void scoutLoadedMods() {
    if (modsScouted) return;
    ModList modList = ModList.get();
    if (modList == null) return;
    modsScouted = true;

    List<IModInfo> sortedMods = new ArrayList<>(modList.getMods());
    sortedMods.sort(Comparator.comparing(IModInfo::getDisplayName, String.CASE_INSENSITIVE_ORDER));

    for (IModInfo info : sortedMods) {
      String modId = info.getModId();
      if (modId == null || IGNORED_MOD_IDS.contains(modId)) continue;
      String displayName = info.getDisplayName();
      if (displayName == null || displayName.isBlank()) {
        displayName = modId;
      }
      MOD_ID_TO_CATEGORY.put(modId, displayName);
      MOD_ID_TO_CATEGORY.put(modId.replace('-', '_'), displayName);
      if (!CATEGORIES.contains(displayName)) {
        CATEGORIES.add(displayName);
      }
    }
    HexaCreateCore.LOGGER.info("[3Dified Profiler] Scouted {} mod categories.", CATEGORIES.size() - 1);
  }

  public static String resolveModCategory(String moduleOrModId) {
    if (!modsScouted) {
      scoutLoadedMods();
    }
    if (moduleOrModId == null || moduleOrModId.isEmpty()) return CAT_AMBIANCE;
    String cat = MOD_ID_TO_CATEGORY.get(moduleOrModId);
    if (cat != null) return cat;

    var opt = ModList.get().getModContainerById(moduleOrModId);
    if (opt.isEmpty()) {
      opt = ModList.get().getModContainerById(moduleOrModId.replace('_', '-'));
    }
    if (opt.isPresent()) {
      String display = opt.get().getModInfo().getDisplayName();
      MOD_ID_TO_CATEGORY.put(moduleOrModId, display);
      if (!CATEGORIES.contains(display)) {
        CATEGORIES.add(display);
      }
      return display;
    }
    return moduleOrModId;
  }

  public static boolean isVisible() { return visible; }

  public static void setVisible(boolean show) {
    if (show && !modsScouted) scoutLoadedMods();
    visible = show;
    if (!show) ThreedifiedProfilerHudRenderer.resetSmoothing();
  }

  public static boolean isAnchored() { return anchored; }
  public static void setAnchored(boolean anchor) { anchored = anchor; }

  public static String getActiveCategory() {
    if (!modsScouted) scoutLoadedMods();
    int size = CATEGORIES.size();
    if (size == 0) return CAT_ALL;
    return CATEGORIES.get(Math.floorMod(activeCategoryIdx, size));
  }

  public static int getActiveCategoryIndex() {
    if (!modsScouted) scoutLoadedMods();
    return Math.floorMod(activeCategoryIdx, Math.max(1, CATEGORIES.size()));
  }

  public static int getCategoryCount() {
    if (!modsScouted) scoutLoadedMods();
    return CATEGORIES.size();
  }

  public static void cycleCategory(int delta) {
    if (!modsScouted) scoutLoadedMods();
    activeCategoryIdx = Math.floorMod(activeCategoryIdx + delta, Math.max(1, CATEGORIES.size()));
  }

  public static long start() {
    return System.nanoTime();
  }

  public static void stop(String name, long startNs) {
    stop(name, classifyBucket(name), startNs);
  }

  public static void stop(String name, String category, long startNs) {
    long elapsed = System.nanoTime() - startNs;
    String key = category + "::" + name;
    Bucket b = BUCKETS.computeIfAbsent(key, k -> new Bucket(name, category));
    b.frameNs += elapsed;
    b.frameCalls++;
  }

  private static String classifyBucket(String name) {
    if (name.startsWith("Lumen") || name.startsWith("Astral") || name.startsWith("Sky")
        || name.startsWith("Attunement") || name.startsWith("WorldConst")) {
      return CAT_ASTRAL_3D;
    }
    if (name.startsWith("Hex") || name.startsWith("Arcane") || name.startsWith("Everbook")) {
      return CAT_HEXCASTING;
    }
    if (name.startsWith("Wonderum") || name.startsWith("Wormhole") || name.startsWith("Aero")) {
      return CAT_CREATE_WONDERUM;
    }
    if (name.startsWith("Boss") || name.startsWith("Dragon") || name.startsWith("Ender")) {
      return CAT_BOSSRUSH;
    }
    if (name.startsWith("Diff") || name.startsWith("Parry") || name.startsWith("Soul")) {
      return CAT_DIFFICULTY;
    }
    return CAT_AMBIANCE;
  }

  public static List<Bucket> getFilteredBuckets(String filter) {
    boolean all = CAT_ALL.equals(filter);
    List<Bucket> list = new ArrayList<>(BUCKETS.size());
    for (Bucket b : BUCKETS.values()) {
      if (all || b.category.equals(filter)) {
        list.add(b);
      }
    }
    list.sort(Comparator.comparingDouble((Bucket b) -> b.emaNs).reversed());
    return list;
  }

  public static float getCurrentFps() { return currentFps; }

  public static int copyFpsHistory(float[] dst) {
    int count = Math.min(fpsHistoryCount, dst.length);
    int start = Math.floorMod(fpsHistoryHead - count, FPS_HISTORY_CAPACITY);
    for (int i = 0; i < count; i++) {
      dst[i] = FPS_HISTORY[(start + i) % FPS_HISTORY_CAPACITY];
    }
    return count;
  }

  @SubscribeEvent
  public static void onFrameEnd(RenderFrameEvent.Post event) {
    long now = System.nanoTime();
    framesSinceSample++;
    if (lastFpsSampleNs == 0L) {
      lastFpsSampleNs = now;
    } else {
      long dtNs = now - lastFpsSampleNs;
      if (dtNs >= 100_000_000L) {
        float fps = (float) ((framesSinceSample * 1_000_000_000.0) / dtNs);
        currentFps = fps;
        FPS_HISTORY[fpsHistoryHead] = fps;
        fpsHistoryHead = (fpsHistoryHead + 1) % FPS_HISTORY_CAPACITY;
        if (fpsHistoryCount < FPS_HISTORY_CAPACITY) {
          fpsHistoryCount++;
        }
        lastFpsSampleNs = now;
        framesSinceSample = 0;
      }
    }

    frameCounter++;
    boolean resetPeaks = (frameCounter % 180) == 0;
    for (Bucket b : BUCKETS.values()) {
      b.endFrame();
      if (resetPeaks) {
        b.peakNs = (long) b.emaNs;
      }
    }
  }

  @EventBusSubscriber(modid = HexaCreateCore.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
  public static final class ModBusScout {
    @SubscribeEvent
    public static void onLoadComplete(FMLLoadCompleteEvent event) {
      event.enqueueWork(ThreedifiedProfiler::scoutLoadedMods);
    }
  }


  private static final Set<net.minecraft.world.level.block.Block> WATCHED_BLOCKS =
  java.util.Collections.newSetFromMap(new ConcurrentHashMap<>());
  private static final Set WATCHED_ENTITIES =
  java.util.Collections.newSetFromMap(new ConcurrentHashMap<>());

  public static boolean watchBlock(net.minecraft.world.level.block.Block block) {
    if (block == null) return false;
    boolean added = WATCHED_BLOCKS.add(block);
    if (added) {
      String label = block.getName().getString();
      String modCat = resolveBlockMod(block);
      BUCKETS.computeIfAbsent(CAT_WATCHED + "::" + label, k -> new Bucket(label, CAT_WATCHED));
      if (modCat != null && !modCat.isEmpty() && !CAT_AMBIANCE.equals(modCat)) {
        BUCKETS.computeIfAbsent(modCat + "::" + label, k -> new Bucket(label, modCat));
      }
      WATCHED_LABELS.add(label);
    }
    return added;
  }


  public static boolean unwatchBlock(net.minecraft.world.level.block.Block block) {
    if (block == null) return false;
    boolean removed = WATCHED_BLOCKS.remove(block);
    if (removed) {
      String label = block.getName().getString();
      String modCat = resolveBlockMod(block);
      BUCKETS.remove(CAT_WATCHED + "::" + label);
      if (modCat != null && !modCat.isEmpty()) {
        BUCKETS.remove(modCat + "::" + label);
      }
      WATCHED_LABELS.remove(label);
    }
    return removed;
  }

  public static boolean watchEntity(net.minecraft.world.entity.EntityType<?> type) {
    if (type == null) return false;
    boolean added = WATCHED_ENTITIES.add(type);
    if (added) {
      String label = type.getDescription().getString();
      String modCat = resolveBlockOrEntityMod(type);
      BUCKETS.computeIfAbsent(CAT_WATCHED + "::" + label, k -> new Bucket(label, CAT_WATCHED));
      if (modCat != null && !modCat.isEmpty() && !CAT_AMBIANCE.equals(modCat)) {
        BUCKETS.computeIfAbsent(modCat + "::" + label, k -> new Bucket(label, modCat));
      }
      WATCHED_LABELS.add(label);
    }
    return added;
  }

  public static boolean unwatchEntity(net.minecraft.world.entity.EntityType<?> type) {
    if (type == null) return false;
    boolean removed = WATCHED_ENTITIES.remove(type);
    if (removed) {
      String label = type.getDescription().getString();
      String modCat = resolveBlockOrEntityMod(type);
      BUCKETS.remove(CAT_WATCHED + "::" + label);
      if (modCat != null && !modCat.isEmpty()) {
        BUCKETS.remove(modCat + "::" + label);
      }
      WATCHED_LABELS.remove(label);
    }
    return removed;
  }

  public static boolean isWatched(net.minecraft.world.level.block.Block block) {
    return block != null && WATCHED_BLOCKS.contains(block);
  }

  public static boolean isWatched(net.minecraft.world.entity.EntityType<?> type) {
    return type != null && WATCHED_ENTITIES.contains(type);
  }

  public static boolean hasWatchedItems() {
    return !WATCHED_BLOCKS.isEmpty() || !WATCHED_ENTITIES.isEmpty();
  }

  public static boolean hasWatchedBlocks() {
    return !WATCHED_BLOCKS.isEmpty();
  }

  public static String resolveBlockMod(net.minecraft.world.level.block.Block block) {
    var key = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block);
    return (key != null) ? resolveModCategory(key.getNamespace()) : CAT_AMBIANCE;
  }

  public static String resolveBlockOrEntityMod(net.minecraft.world.entity.EntityType<?> type) {
    var key = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(type);
    return (key != null) ? resolveModCategory(key.getNamespace()) : CAT_AMBIANCE;
  }

  public static void stopWatched(String label, String modCategory, long startNs) {
    stop(label, CAT_WATCHED, startNs);
    if (modCategory != null && !modCategory.isEmpty() && !CAT_AMBIANCE.equals(modCategory)) {
      stop(label, modCategory, startNs);
    }
  }


}
