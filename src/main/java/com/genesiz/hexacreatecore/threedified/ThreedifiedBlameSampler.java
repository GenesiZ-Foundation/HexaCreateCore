package com.genesiz.hexacreatecore.threedified;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.repository.Pack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.io.File;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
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

  public enum TargetSide {
    CLIENT("Client", "ms/frame"),
    SERVER("Server", "ms/tick");

    public final String label;
    public final String unit;

    TargetSide(String label, String unit) {
      this.label = label;
      this.unit = unit;
    }
  }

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

  private static final Set<String> GPU_SYNC_METHODS = Set.of(
    "nglfwSwapBuffers", "glfwSwapBuffers", "glFinish", "glFlush",
    "nglClientWaitSync", "nglWaitSync"
  );

  private static final Set<String> IDLE_METHODS = Set.of(
    "park", "parkNanos", "parkUntil", "wait", "sleep",
    "epollWait", "select", "poll"
  );

  private static final Map<String, String> CLASS_TO_SOURCE = new ConcurrentHashMap<>(2048);
  private static final Map<String, String> MODID_TO_NAME = new ConcurrentHashMap<>(256);
  private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
  private static final Deque<String> LOG_LINES = new ArrayDeque<>(MAX_LOG_LINES);

  private static volatile long startNs = 0L;
  private static volatile float phaseProgress = 0.0f;
  private static volatile TargetSide activeSide = TargetSide.CLIENT;
  private static volatile List<BlameEntry> results = List.of();
  private static volatile int selectedIndex = -1;

  private ThreedifiedBlameSampler() {}

  public static boolean isRunning() { return RUNNING.get(); }

  public static TargetSide getActiveSide() { return activeSide; }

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

  private static String activeGcName = "GC";

  private static long totalGcTimeMs() {
    long total = 0L;
    for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
      String name = gc.getName();
      if (name != null && name.contains("Cycles")) {
        continue;
      }
      if (name != null && !name.isBlank()) {
        activeGcName = name;
      }
      long t = gc.getCollectionTime();
      if (t > 0L) total += t;
    }
    return total;
  }

  private static long getThreadAllocatedBytes(long threadId) {
    try {
      java.lang.management.ThreadMXBean bean = ManagementFactory.getThreadMXBean();
      if (bean instanceof com.sun.management.ThreadMXBean sunBean && sunBean.isThreadAllocatedMemorySupported()) {
        long bytes = sunBean.getThreadAllocatedBytes(threadId);
        return Math.max(0L, bytes);
      }
    } catch (Throwable ignored) {}
    return -1L;
  }

  public static boolean startBlame() {
    return startBlame(TargetSide.CLIENT);
  }

  public static boolean startBlame(TargetSide side) {
    Minecraft mc = Minecraft.getInstance();
    MinecraftServer server = null;
    Thread targetThread;

    if (side == TargetSide.SERVER) {
      if (mc != null && mc.getSingleplayerServer() != null) {
        server = mc.getSingleplayerServer();
      } else {
        server = ServerLifecycleHooks.getCurrentServer();
      }
      if (server == null || server.getRunningThread() == null) {
        if (mc != null && mc.player != null) {
          mc.player.sendSystemMessage(Component.literal(
            "§b[Threedified] §cNo local/integrated server thread found (multiplayer remote server)."
          ));
        }
        return false;
      }
      targetThread = server.getRunningThread();
    } else {
      targetThread = Thread.currentThread();
    }

    if (!RUNNING.compareAndSet(false, true)) {
      return false;
    }

    activeSide = side;
    ThreedifiedProfiler.setVisible(true);
    selectedIndex = -1;
    startNs = System.nanoTime();
    phaseProgress = 0.0f;
    synchronized (LOG_LINES) {
      LOG_LINES.clear();
    }
    pushLog("Initializing " + side.label + "-thread profiler...");

    if (MODID_TO_NAME.isEmpty() && ModList.get() != null) {
      for (IModInfo info : ModList.get().getMods()) {
        String id = info.getModId();
        String name = info.getDisplayName();
        if (id == null || id.isEmpty()) continue;
        String label = (name != null && !name.isBlank()) ? name : id;

        try {
          var modFile = info.getOwningFile().getFile();
          var parentFile = modFile.getDiscoveryAttributes().parent();
          if (parentFile != null && !parentFile.getModInfos().isEmpty()) {
            IModInfo parentInfo = parentFile.getModInfos().get(0);
            String parentName = parentInfo.getDisplayName();
            if (parentName == null || parentName.isBlank()) {
              parentName = parentInfo.getModId();
            }
            if (parentName != null && !parentName.equalsIgnoreCase(label)) {
              label = label + " (via " + parentName + ")";
            }
          }
        } catch (Throwable ignored) {}

        MODID_TO_NAME.put(id, label);
      }
    }
    pushLog("Indexed " + MODID_TO_NAME.size() + " loaded mods.");

    List<String> selectedPackIds = new ArrayList<>();
    Map<String, String> packTitles = new HashMap<>();
    final Path resourcePackDir = (side == TargetSide.CLIENT && mc != null)
      ? mc.gameDirectory.toPath().resolve("resourcepacks")
      : null;

    if (side == TargetSide.CLIENT && mc != null && mc.getResourcePackRepository() != null) {
      for (Pack pack : mc.getResourcePackRepository().getSelectedPacks()) {
        String id = pack.getId();
        if ("vanilla".equals(id) || "mod_resources".equals(id) || id.startsWith("mod/")) continue;
        selectedPackIds.add(id);
        packTitles.put(id, pack.getTitle().getString());
      }
      pushLog("Queued " + selectedPackIds.size() + " active resource packs.");
    } else {
      pushLog("Targeting Server tick & entity/block-entity loop.");
    }

    final MinecraftServer targetServer = server;
    Thread worker = new Thread(
      () -> runSamplingLoop(side, targetThread, targetServer, selectedPackIds, packTitles, resourcePackDir),
      "3Dified-BlameSampler-" + side.label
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
    TargetSide side,
    Thread targetThread,
    MinecraftServer server,
    List<String> selectedPackIds,
    Map<String, String> packTitles,
    Path resourcePackDir
  ) {
    List<StackTraceElement[]> rawStacks = new ArrayList<>(400);
    List<Long> rawAllocDeltas = new ArrayList<>(400);
    long endNs = startNs + DURATION_NS;
    int lastLoggedSec = -1;
    long gcStartMs = totalGcTimeMs();
    int gpuSyncHits = 0;
    Map<String, Integer> gpuHotspots = new HashMap<>(8);

    long targetThreadId = targetThread.threadId();
    long prevAllocBytes = getThreadAllocatedBytes(targetThreadId);

    try {
      pushLog("Sampling " + side.label + " thread stack traces...");
      while (true) {
        long now = System.nanoTime();
        if (now >= endNs) break;
        float ratio = (float) (now - startNs) / (float) DURATION_NS;
        phaseProgress = Math.min(0.88f, 0.88f * ratio);

        int sec = (int) ((now - startNs) / 1_000_000_000L);
        if (sec != lastLoggedSec && sec > 0) {
          lastLoggedSec = sec;
          pushLog("Captured " + rawStacks.size() + " active " + side.label.toLowerCase() + " samples (" + sec + "s)...");
        }

        long curAllocBytes = getThreadAllocatedBytes(targetThreadId);
        long deltaBytes = (prevAllocBytes >= 0L && curAllocBytes >= prevAllocBytes)
          ? (curAllocBytes - prevAllocBytes) : 0L;
        prevAllocBytes = curAllocBytes;

        StackTraceElement[] stack = targetThread.getStackTrace();
        if (stack.length > 0) {
          String topMethod = stack[0].getMethodName();
          if (GPU_SYNC_METHODS.contains(topMethod)) {
            gpuSyncHits++;
            gpuHotspots.merge("OpenGL/Vulkan Sync (" + topMethod + ")", 1, Integer::sum);
          } else if (!IDLE_METHODS.contains(topMethod)) {
            rawStacks.add(stack);
            rawAllocDeltas.add(deltaBytes);
          }
        }
        Thread.sleep(SAMPLE_INTERVAL_MS);
      }

      long gcElapsedMs = Math.max(0L, totalGcTimeMs() - gcStartMs);
      double elapsedSec = Math.max(1.0, (System.nanoTime() - startNs) / 1_000_000_000.0);
      phaseProgress = 0.91f;
      pushLog("Attributing " + rawStacks.size() + " samples (STW GC: " + gcElapsedMs + "ms)...");
      Map<String, Integer> modHits = new HashMap<>(128);
      Map<String, Long> modAllocBytes = new HashMap<>(128);
      Map<String, Map<String, Integer>> modHotspots = new HashMap<>(128);

      for (int idx = 0; rawStacks.size() > idx; idx++) {
        StackTraceElement[] stack = rawStacks.get(idx);
        long allocDelta = rawAllocDeltas.get(idx);
        String matchedMod = null;
        String matchedSpot = null;
        String vanillaFallbackSpot = null;

        for (int i = 0; stack.length > i; i++) {
          StackTraceElement frame = stack[i];
          String resolved = resolveClassToMod(frame);
          if (resolved != null) {
            matchedMod = resolved;
            String fullCls = frame.getClassName();
            int dot = fullCls.lastIndexOf('.');
            String shortCls = (dot >= 0) ? fullCls.substring(dot + 1) : fullCls;
            matchedSpot = shortCls + "." + frame.getMethodName() + "()";
            break;
          }
          if (vanillaFallbackSpot == null) {
            String fullCls = frame.getClassName();
            if (fullCls.startsWith("net.minecraft.") || fullCls.startsWith("org.lwjgl.") || fullCls.startsWith("com.mojang.blaze3d.")) {
              int dot = fullCls.lastIndexOf('.');
              String shortCls = (dot >= 0) ? fullCls.substring(dot + 1) : fullCls;
              vanillaFallbackSpot = shortCls + "." + frame.getMethodName() + "()";
            }
          }
        }

        if (matchedMod == null) {
          matchedMod = "Minecraft / LWJGL Engine";
          matchedSpot = (vanillaFallbackSpot != null) ? vanillaFallbackSpot : "Native/Unknown Frame";
        }
        modHits.merge(matchedMod, 1, Integer::sum);
        modAllocBytes.merge(matchedMod, allocDelta, Long::sum);
        modHotspots.computeIfAbsent(matchedMod, k -> new HashMap<>()).merge(matchedSpot, 1, Integer::sum);
      }

      Map<String, Integer> labeledHits = new HashMap<>(modHits.size() + 2);
      Map<String, Map<String, Integer>> labeledHotspots = new HashMap<>(modHotspots.size() + 2);
      for (Map.Entry<String, Integer> e : modHits.entrySet()) {
        String baseName = e.getKey();
        long bytes = modAllocBytes.getOrDefault(baseName, 0L);
        double mbPerSec = bytes / (1024.0 * 1024.0 * elapsedSec);
        String label = (mbPerSec >= 15.0)
          ? String.format("%s [%.0f MB/s]", baseName, mbPerSec)
          : baseName;
        labeledHits.put(label, e.getValue());
        labeledHotspots.put(label, modHotspots.getOrDefault(baseName, Map.of()));
      }

      if (gpuSyncHits > 0) {
        labeledHits.put("GPU Driver / Swap Stall (Zink/NVK)", gpuSyncHits);
        labeledHotspots.put("GPU Driver / Swap Stall (Zink/NVK)", gpuHotspots);
      }
      if (gcElapsedMs > 15L) {
        int gcEquivalentHits = Math.max(1, (int) (gcElapsedMs / SAMPLE_INTERVAL_MS));
        labeledHits.put("JVM Garbage Collection (GC)", gcEquivalentHits);
        labeledHotspots.put("JVM Garbage Collection (GC)", Map.of("STW Pauses [" + activeGcName + "] (" + gcElapsedMs + "ms / 8s)", gcEquivalentHits));
      }

      int totalAttributedSamples = Math.max(1, rawStacks.size() + gpuSyncHits);
      phaseProgress = 0.96f;
      Map<String, Long> packWeights = (side == TargetSide.CLIENT)
        ? measureResourcePacksFast(selectedPackIds, packTitles, resourcePackDir)
        : Map.of();
      double budgetMs;
      if (side == TargetSide.SERVER && server != null) {
        double avgTickMs = server.getAverageTickTimeNanos() / 1_000_000.0;
        budgetMs = Math.max(1.0, avgTickMs);
      } else {
        float avgFps = Math.max(15.0f, ThreedifiedProfiler.getCurrentFps());
        budgetMs = 1000.0 / avgFps;
      }
      pushLog("Ranking Top 20 (" + side.label + ")...");
      finalizeResults(side, labeledHits, labeledHotspots, packWeights, totalAttributedSamples, budgetMs);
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
      String[] segs = methodName.split("$");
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
    for (int i = 0; Math.min(4, parts.length) > i; i++) {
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
    TargetSide side,
    Map<String, Integer> modHits,
    Map<String, Map<String, Integer>> modHotspots,
    Map<String, Long> packWeights,
    int activeSamples,
    double budgetMs
  ) {
    List<BlameEntry> list = new ArrayList<>(modHits.size() + packWeights.size());
    for (Map.Entry<String, Integer> e : modHits.entrySet()) {
      String modName = e.getKey();
      int hits = e.getValue();
      double pct = (hits * 100.0) / activeSamples;
      double estMs = (pct / 100.0) * budgetMs;
      Map<String, Integer> rawSpots = modHotspots.getOrDefault(modName, Map.of());
      List<HotspotDetail> spots = new ArrayList<>(rawSpots.size());
      for (Map.Entry<String, Integer> sp : rawSpots.entrySet()) {
        double spPct = (sp.getValue() * 100.0) / activeSamples;
        double spMs = (spPct / 100.0) * budgetMs;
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
        double estMs = (pct / 100.0) * budgetMs;
        double mb = e.getValue() / (1024.0 * 1024.0);
        List<HotspotDetail> packSpot = List.of(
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
        "§b[Threedified] §a" + side.label + " blame scan complete! Right-click any entry in the yellow panel to inspect."
      )));
    }
  }
}

