package com.genesiz.hexacreatecore.threedified;

import com.genesiz.hexacreatecore.HexaCreateCore;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.repository.Pack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ThreedifiedBlameSampler {

  public record HotspotDetail(String target, int hits, double sharePct, double estMs) {}

  public record BlameEntry(
    String name,
    String tag,
    int hits,
    double sharePct,
    double estMs,
    List<HotspotDetail> hotspots
  ) {}

  private static final long DURATION_NS = 8_000_000_000L;
  private static final long SAMPLE_INTERVAL_MS = 25L;
  private static final int MAX_LOG_LINES = 9;

  private static final Set<String> IGNORED_PREFIXES = Set.of(
    "java.", "javax.", "jdk.", "sun.", "org.lwjgl.", "com.mojang.blaze3d.",
    "net.minecraft.", "net.neoforged.", "cpw.mods.", "org.spongepowered.asm.",
    "io.netty.", "it.unimi.", "org.joml.", "com.google.", "org.apache.",
    "com.genesiz.hexacreatecore.threedified.ThreedifiedBlameSampler",
    "com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler"
  );

  private static final Set<String> IDLE_METHODS = Set.of(
    "nglfwSwapBuffers", "glfwSwapBuffers", "glFinish", "park", "wait", "sleep"
  );

  private static final Map<String, String> CLASS_TO_SOURCE = new ConcurrentHashMap<>(2048);
  private static final Map<String, String> MODID_TO_NAME = new ConcurrentHashMap<>(256);
  private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
  private static final Deque<String> LOG_LINES = new ArrayDeque<>(MAX_LOG_LINES);

  private static volatile long startNs = 0L;
  private static volatile float phaseProgress = 0.0f;
  private static volatile List<BlameEntry> results = List.of();
  private static volatile int selectedIndex = -1;

  private ThreedifiedBlameSampler() {}

  public static boolean isRunning() { return RUNNING.get(); }

  public static float getProgress() {
    if (!RUNNING.get()) return results.isEmpty() ? 0.0f : 1.0f;
    return phaseProgress;
  }

  public static List<BlameEntry> getResults() { return results; }

  public static int getSelectedIndex() { return selectedIndex; }

  public static void selectEntry(int index) {
    List<BlameEntry> list = results;
    if (index >= 0 && list.size() > index) {
      selectedIndex = index;
    } else {
      selectedIndex = -1;
    }
  }

  public static void clearSelection() {
    selectedIndex = -1;
  }

  public static List<String> getLogSnapshot() {
    synchronized (LOG_LINES) {
      return new ArrayList<>(LOG_LINES);
    }
  }

  private static void pushLog(String msg) {
    synchronized (LOG_LINES) {
      if (LOG_LINES.size() >= MAX_LOG_LINES) {
        LOG_LINES.removeFirst();
      }
      LOG_LINES.addLast(msg);
    }
  }

  public static boolean startBlame() {
    if (!RUNNING.compareAndSet(false, true)) {
      return false;
    }
    ThreedifiedProfiler.setVisible(true);
    selectedIndex = -1;
    startNs = System.nanoTime();
    phaseProgress = 0.0f;
    synchronized (LOG_LINES) {
      LOG_LINES.clear();
    }
    pushLog("Initializing Render-thread profiler...");

    if (MODID_TO_NAME.isEmpty() && ModList.get() != null) {
      for (IModInfo info : ModList.get().getMods()) {
        String id = info.getModId();
        String name = info.getDisplayName();
        if (id != null && !id.isEmpty()) {
          MODID_TO_NAME.put(id, (name != null && !name.isBlank()) ? name : id);
        }
      }
    }
    pushLog("Indexed " + MODID_TO_NAME.size() + " loaded mods.");

    Minecraft mc = Minecraft.getInstance();
    Thread renderThread = Thread.currentThread();
    List<String> selectedPackIds = new ArrayList<>();
    Map<String, String> packTitles = new HashMap<>();
    if (mc != null && mc.getResourcePackRepository() != null) {
      for (Pack pack : mc.getResourcePackRepository().getSelectedPacks()) {
        String id = pack.getId();
        if ("vanilla".equals(id) || "mod_resources".equals(id) || id.startsWith("mod/")) continue;
        selectedPackIds.add(id);
        packTitles.put(id, pack.getTitle().getString());
      }
    }
    pushLog("Queued " + selectedPackIds.size() + " active resource packs.");
    Path resourcePackDir = (mc != null) ? mc.gameDirectory.toPath().resolve("resourcepacks") : null;

    Thread worker = new Thread(
      () -> runSamplingLoop(renderThread, selectedPackIds, packTitles, resourcePackDir),
      "3Dified-BlameSampler"
    );
    worker.setDaemon(true);
    worker.start();
    return true;
  }

  private static Map<String, Long> measureResourcePacksFast(
    List<String> selectedPackIds,
    Map<String, String> packTitles,
    Path resourcePackDir
  ) {
    Map<String, Long> weights = new HashMap<>();
    for (String id : selectedPackIds) {
      String title = packTitles.getOrDefault(id, id);
      if (title.isBlank()) title = id;
      pushLog("Inspecting pack: " + title);

      long byteWeight = 512_000L;
      if (resourcePackDir != null) {
        String fileName = id.startsWith("file/") ? id.substring(5) : id;
        Path packPath = resourcePackDir.resolve(fileName);
        try {
          if (Files.isRegularFile(packPath)) {
            byteWeight = Math.max(256_000L, Files.size(packPath));
          } else if (Files.isDirectory(packPath)) {
            File dir = packPath.toFile();
            String[] children = dir.list();
            byteWeight = Math.max(512_000L, (children != null ? children.length : 1) * 2_000_000L);
          }
        } catch (Throwable ignored) {}
      }
      weights.put(title, byteWeight);
    }
    return weights;
  }

  private static void runSamplingLoop(
    Thread renderThread,
    List<String> selectedPackIds,
    Map<String, String> packTitles,
    Path resourcePackDir
  ) {
    List<StackTraceElement[]> rawStacks = new ArrayList<>(400);
    long endNs = startNs + DURATION_NS;
    int lastLoggedSec = -1;

    try {
      pushLog("Sampling Render thread stack traces...");
      while (true) {
        long now = System.nanoTime();
        if (now >= endNs) break;
        float ratio = (float) (now - startNs) / (float) DURATION_NS;
        phaseProgress = Math.min(0.88f, 0.88f * ratio);

        int sec = (int) ((now - startNs) / 1_000_000_000L);
        if (sec != lastLoggedSec && sec > 0) {
          lastLoggedSec = sec;
          pushLog("Captured " + rawStacks.size() + " active frame samples (" + sec + "s)...");
        }

        StackTraceElement[] stack = renderThread.getStackTrace();
        if (stack.length > 0 && !IDLE_METHODS.contains(stack[0].getMethodName())) {
          rawStacks.add(stack);
        }
        Thread.sleep(SAMPLE_INTERVAL_MS);
      }

      phaseProgress = 0.91f;
      pushLog("Attributing " + rawStacks.size() + " samples to mod namespaces...");
      Map<String, Integer> modHits = new HashMap<>(128);
      Map<String, Map<String, Integer>> modHotspots = new HashMap<>(128);

      for (StackTraceElement[] stack : rawStacks) {
        for (int i = 0; i < stack.length; i++) {
          StackTraceElement frame = stack[i];
          String resolved = resolveClassToMod(frame);
          if (resolved != null) {
            modHits.merge(resolved, 1, Integer::sum);
            String fullCls = frame.getClassName();
            int dot = fullCls.lastIndexOf('.');
            String shortCls = (dot >= 0) ? fullCls.substring(dot + 1) : fullCls;
            String spot = shortCls + "." + frame.getMethodName() + "()";
            modHotspots.computeIfAbsent(resolved, k -> new HashMap<>()).merge(spot, 1, Integer::sum);
            break;
          }
        }
      }
      pushLog("Matched " + modHits.size() + " active mods on Render thread.");

      phaseProgress = 0.96f;
      Map<String, Long> packWeights = measureResourcePacksFast(selectedPackIds, packTitles, resourcePackDir);
      pushLog("Ranking Top 20 mods & resource packs...");
      finalizeResults(modHits, modHotspots, packWeights, Math.max(1, rawStacks.size()));
      phaseProgress = 1.0f;
    } catch (InterruptedException ignored) {
    } finally {
      RUNNING.set(false);
    }
  }

  private static String resolveClassToMod(StackTraceElement frame) {
    String className = frame.getClassName();
    String methodName = frame.getMethodName();

    if (methodName.startsWith("handler$") || methodName.startsWith("redirect$") || methodName.startsWith("modify$")) {
      String[] segs = methodName.split("\\$");
      if (segs.length >= 3) {
        String modDisplay = MODID_TO_NAME.get(segs[2]);
        if (modDisplay != null && !"hexacreatecore".equals(segs[2])) {
          return modDisplay;
        }
      }
    }

    String cached = CLASS_TO_SOURCE.get(className);
    if (cached != null) {
      return cached.isEmpty() ? null : cached;
    }

    int dollarIdx = className.indexOf('$');
    String baseClass = (dollarIdx > 0) ? className.substring(0, dollarIdx) : className;

    for (String prefix : IGNORED_PREFIXES) {
      if (baseClass.startsWith(prefix)) {
        CLASS_TO_SOURCE.put(className, "");
        return null;
      }
    }

    if (baseClass.startsWith("com.genesiz.hexacreatecore.")) {
      String sub = "HexaCreateCore";
      if (baseClass.contains(".astral_sorcery.")) sub = "HexaCreateCore (Astral)";
      else if (baseClass.contains(".ambiance.") || baseClass.contains(".shaders.") || baseClass.contains(".volumetrics.")) sub = "HexaCreateCore (3Dified)";
      else if (baseClass.contains(".hexcasting.")) sub = "HexaCreateCore (Hex)";
      else if (baseClass.contains(".create.")) sub = "HexaCreateCore (Create)";
      else if (baseClass.contains(".bossrush.")) sub = "HexaCreateCore (BossRush)";
      else if (baseClass.contains(".difficulty.")) sub = "HexaCreateCore (Difficulty)";
      CLASS_TO_SOURCE.put(className, sub);
      return sub;
    }

    String[] parts = baseClass.split("\\.");
    for (int i = 0; i < Math.min(4, parts.length); i++) {
      String seg = parts[i].toLowerCase();
      String modDisplay = MODID_TO_NAME.get(seg);
      if (modDisplay != null) {
        CLASS_TO_SOURCE.put(className, modDisplay);
        return modDisplay;
      }
    }

    String fallback = (parts.length >= 2) ? parts[1] : parts[0];
    String pretty = Character.toUpperCase(fallback.charAt(0)) + fallback.substring(1);
    CLASS_TO_SOURCE.put(className, pretty);
    return pretty;
  }
  private static void finalizeResults(
    Map<String, Integer> modHits,
    Map<String, Map<String, Integer>> modHotspots,
    Map<String, Long> packWeights,
    int activeSamples
  ) {
    float avgFps = Math.max(15.0f, ThreedifiedProfiler.getCurrentFps());
    double frameBudgetMs = 1000.0 / avgFps;
    List list = new ArrayList<>(modHits.size() + packWeights.size());
    for (Map.Entry<String, Integer> e : modHits.entrySet()) {
      String modName = e.getKey();
      int hits = e.getValue();
      double pct = (hits * 100.0) / activeSamples;
      double estMs = (pct / 100.0) * frameBudgetMs;
      Map<String, Integer> rawSpots = modHotspots.getOrDefault(modName, Map.of());
      List spots = new ArrayList<>(rawSpots.size());
      for (Map.Entry<String, Integer> sp : rawSpots.entrySet()) {
        double spPct = (sp.getValue() * 100.0) / activeSamples;
        double spMs = (spPct / 100.0) * frameBudgetMs;
        spots.add(new HotspotDetail(sp.getKey(), sp.getValue(), spPct, spMs));
      }
      spots.sort(Comparator.comparingInt(HotspotDetail::hits).reversed());
      if (spots.size() > 10) {
        spots = new ArrayList<>(spots.subList(0, 10));
      }
      list.add(new BlameEntry(modName, "MOD", hits, pct, estMs, List.copyOf(spots)));
    }
    long totalPackBytes = 0L;
    for (long bytes : packWeights.values()) totalPackBytes += bytes;
    if (totalPackBytes > 0L) {
      double packBudgetPct = Math.min(18.0, totalPackBytes / (12.0 * 1024.0 * 1024.0));
      for (Map.Entry<String, Long> e : packWeights.entrySet()) {
        double pct = (e.getValue() * packBudgetPct) / totalPackBytes;
        double estMs = (pct / 100.0) * frameBudgetMs;
        double mb = e.getValue() / (1024.0 * 1024.0);
        List packSpot = List.of(
          new HotspotDetail(String.format("Resource Pack Archive (%.2f MB)", mb), 1, pct, estMs)
        );
        list.add(new BlameEntry(e.getKey(), "PACK", 1, pct, estMs, packSpot));
      }
    }
    list.sort(Comparator.comparingDouble(BlameEntry::sharePct).reversed());
    if (list.size() > 20) {
      list = new ArrayList<>(list.subList(0, 20));
    }
    results = List.copyOf(list);
    Minecraft mc = Minecraft.getInstance();
    if (mc != null && mc.player != null) {
      mc.execute(() -> mc.player.sendSystemMessage(Component.literal(
        "§b[Threedified] §aBlame scan complete! Right-click any entry in the yellow panel to inspect."
      )));
    }
  }
}
