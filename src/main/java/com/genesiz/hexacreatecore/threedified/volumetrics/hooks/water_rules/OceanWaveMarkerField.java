// PART 1 of 4: Package, Imports, Nested Classes & Fields
package com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.fml.loading.FMLPaths;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.PriorityQueue;

public final class OceanWaveMarkerField {

  private static final int WAVE_GRID_DIM = 64;
  private static final int WAVE_GRID_MASK = 63;
  private static final int WAVE_GRID_SIZE = WAVE_GRID_DIM * WAVE_GRID_DIM;
  private static final long[] GRID_CHUNK_KEYS = new long[WAVE_GRID_SIZE];
  private static final long[] GRID_MASKS = new long[WAVE_GRID_SIZE];
  private static final float[] GRID_D00 = new float[WAVE_GRID_SIZE];
  private static final float[] GRID_D10 = new float[WAVE_GRID_SIZE];
  private static final float[] GRID_D01 = new float[WAVE_GRID_SIZE];
  private static final float[] GRID_D11 = new float[WAVE_GRID_SIZE];
  private static final float[] GRID_S00 = new float[WAVE_GRID_SIZE];
  private static final float[] GRID_S10 = new float[WAVE_GRID_SIZE];
  private static final float[] GRID_S01 = new float[WAVE_GRID_SIZE];
  private static final float[] GRID_S11 = new float[WAVE_GRID_SIZE];
  private static final float[] GRID_B00 = new float[WAVE_GRID_SIZE];
  private static final float[] GRID_B10 = new float[WAVE_GRID_SIZE];
  private static final float[] GRID_B01 = new float[WAVE_GRID_SIZE];
  private static final float[] GRID_B11 = new float[WAVE_GRID_SIZE];
  private static final float[] GRID_LAND_D00 = new float[WAVE_GRID_SIZE];
  private static final float[] GRID_LAND_D10 = new float[WAVE_GRID_SIZE];
  private static final float[] GRID_LAND_D01 = new float[WAVE_GRID_SIZE];
  private static final float[] GRID_LAND_D11 = new float[WAVE_GRID_SIZE];

  
  private static final Long2FloatOpenHashMap CHUNK_TRAVEL_DIST = new Long2FloatOpenHashMap(4096);
  private static final Long2FloatOpenHashMap CHUNK_TRAVEL_DIST_2 = new Long2FloatOpenHashMap(4096);
  private static final Long2FloatOpenHashMap CHUNK_SOURCE_BLEND = new Long2FloatOpenHashMap(4096);

  private static volatile int waveGridEpoch = 1;
  private static final int[] GRID_SLOT_EPOCH = new int[WAVE_GRID_SIZE];

  private static final int LAND_CACHE_DIM = 256;
  private static final int LAND_CACHE_MASK = 255;
  private static final long[] LAND_CACHE_KEYS = new long[LAND_CACHE_DIM * LAND_CACHE_DIM];
  private static final float[] LAND_CACHE_VALS = new float[LAND_CACHE_DIM * LAND_CACHE_DIM];

  private static final byte[] SPIRAL_4M_DX;
  private static final byte[] SPIRAL_4M_DZ;
  private static final float[] SPIRAL_4M_DIST;

  public static final float[] COS_LUT = new float[512];
  public static final float[] SIN_LUT = new float[512];
  public static final float RAD_TO_LUT = 512.0f / ((float) (Math.PI * 2.0));


  public static final int MARKER_SPACING = 300;
  public static final float LANDMASS_BUFFER_BLOCKS = 20.0f;
  private static final float INV_LANDMASS_BUFFER = 1.0f / LANDMASS_BUFFER_BLOCKS;

  public static final class OceanMarker {
    private static final int STATE_DYNAMIC      = 1 << 31;
    private static final int STATE_VALID_OCEAN  = 1 << 30;
    private static final int STATE_HAS_RESOLVED = 1 << 29;
    private static final int STATE_ID_MASK      = 0x1FFFFFFF;

    public final int id;
    public final int x;
    public final int z;
    private int state;

    public OceanMarker(int id, int x, int z, boolean dynamic) {
      this.id = id;
      this.x = x;
      this.z = z;
      this.state = dynamic ? STATE_DYNAMIC : 0;
    }

    public boolean isDynamic()          { return (state & STATE_DYNAMIC) != 0; }
    public boolean isValidOceanMarker() { return (state & STATE_VALID_OCEAN) != 0; }
    public void setValidOceanMarker(boolean v) {
      state = v ? (state | STATE_VALID_OCEAN) : (state & ~STATE_VALID_OCEAN);
    }
    public int getResolvedSourceMarkerId() {
      if ((state & STATE_HAS_RESOLVED) == 0) return -1;
      int raw = state & STATE_ID_MASK;
      return ((raw & (1 << 28)) != 0) ? (raw | ~STATE_ID_MASK) : raw;
    }
    public void setResolvedSourceMarkerId(int sid) {
      if (sid == -1) state &= ~(STATE_HAS_RESOLVED | STATE_ID_MASK);
      else state = (state & ~STATE_ID_MASK) | STATE_HAS_RESOLVED | (sid & STATE_ID_MASK);
    }
  }

  private static final Int2ObjectOpenHashMap<OceanMarker> MARKERS = new Int2ObjectOpenHashMap<>(128);
  private static final LongOpenHashSet EVALUATED_GRID_CELLS = new LongOpenHashSet(256);
  private static final LongOpenHashSet LANDMASS_CORE_CHUNKS = new LongOpenHashSet(1024);
  private static final LongOpenHashSet LANDMASS_CELLS_4M = new LongOpenHashSet(4096);
  private static final Long2FloatOpenHashMap SMOOTH_LAND_DIST_4M = new Long2FloatOpenHashMap(8192);
  private static final Long2LongOpenHashMap LOCKED_CHUNK_MASKS = new Long2LongOpenHashMap(2048);
  private static final Long2LongOpenHashMap CHUNK_FLOW_PACKED = new Long2LongOpenHashMap(2048);
  private static final LongOpenHashSet SCANNED_CHUNKS = new LongOpenHashSet(2048);

  static {
    java.util.Arrays.fill(GRID_CHUNK_KEYS, Long.MIN_VALUE);
    java.util.Arrays.fill(LAND_CACHE_KEYS, Long.MIN_VALUE);
    SMOOTH_LAND_DIST_4M.defaultReturnValue(-1.0f);
    CHUNK_FLOW_PACKED.defaultReturnValue(0L);

    for (int i = 0; 512 != i; i++) {
      double rad = (i * (Math.PI * 2.0)) / 512.0;
      COS_LUT[i] = (float) Math.cos(rad);
      SIN_LUT[i] = (float) Math.sin(rad);
    }

    int count = 0;
    for (int dz = -7; 7 >= dz; dz++) {
      for (int dx = -7; 7 >= dx; dx++) {
        int d2 = dx * dx + dz * dz;
        if (d2 > 0 && 64 > d2) count++;
      }
    }
    int[] packed = new int[count];
    int idx = 0;
    for (int dz = -7; 7 >= dz; dz++) {
      for (int dx = -7; 7 >= dx; dx++) {
        int d2 = dx * dx + dz * dz;
        if (d2 > 0 && 64 > d2) {
          packed[idx++] = (d2 << 16) | ((dz & 0xFF) << 8) | (dx & 0xFF);
        }
      }
    }
    java.util.Arrays.sort(packed);
    SPIRAL_4M_DX = new byte[count];
    SPIRAL_4M_DZ = new byte[count];
    SPIRAL_4M_DIST = new float[count];
    for (int i = 0; count != i; i++) {
      SPIRAL_4M_DX[i] = (byte) (packed[i] & 0xFF);
      SPIRAL_4M_DZ[i] = (byte) ((packed[i] >>> 8) & 0xFF);
      SPIRAL_4M_DIST[i] = Mth.sqrt(packed[i] >>> 16) * 4.0f;
    }
  }


  public static void invalidateFastWaveGrid() {
    waveGridEpoch++;
  }

  public static final long MASK_VALID = 1L << 63;
  public static final long MASK_IN_BUFFER = 1L << 51;
  public static final long MASK_IS_CORE = 1L << 52;
  public static final long MASK_HAS_LAND = 1L << 53;
  public static final long MASK_OCEAN_REACHABLE = 1L << 54;

  private static long activeWorldSeed = Long.MIN_VALUE;
  private static Path activeCacheFile = null;
  private static boolean dirty = false;
  private static int nextDynamicId = -1;
  private static boolean hasOrigin = false;
  private static int originX = 0;
  private static int originZ = 0;
  private static long lastFlowGraphSolveMs = 0L;


  private static volatile boolean flowGraphDirty = false;
  private static volatile boolean flowSolveInFlight = false;
  private static final java.util.concurrent.ExecutorService FLOW_SOLVER_EXEC =
  java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "HexaCreate-WaveFlowSolver");
    t.setDaemon(true);
    return t;
  });
  private static volatile boolean saveInFlight = false;



  public static int getOriginX() { return originX; }
  public static int getOriginZ() { return originZ; }

  private OceanWaveMarkerField() {}

  public static long packChunk(int cx, int cz) {
    return (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
  }

  private static final long FLOW_VALID_BIT = 1L << 63;

  private static long packFlowData(float d1, float d2, float blend) {
    int q1 = Mth.clamp(Math.round(d1 * 4.0f), 0, 65534);
    int q2 = (0.0f > d2 || d2 >= 16383.0f) ? 65535 : Mth.clamp(Math.round(d2 * 4.0f), 0, 65534);
    int qb = Mth.clamp(Math.round(blend * 255.0f), 0, 255);
    return FLOW_VALID_BIT | (q1 & 0xFFFFL) | ((q2 & 0xFFFFL) << 16) | ((qb & 0xFFL) << 32);
  }

  private static float unpackFlowD1(long p)    { return (p & FLOW_VALID_BIT) != 0L ? ((p & 0xFFFFL) * 0.25f) : -1.0f; }
  private static float unpackFlowD2(long p)    { int q = (int) ((p >>> 16) & 0xFFFFL); return ((p & FLOW_VALID_BIT) != 0L && q != 65535) ? (q * 0.25f) : -1.0f; }
  private static float unpackFlowBlend(long p) { return (p & FLOW_VALID_BIT) != 0L ? (((p >>> 32) & 0xFFL) * (1.0f / 255.0f)) : 0.0f; }

  public static void onWorldChanged(ClientLevel level) {
    if (dirty && activeCacheFile != null) saveToDisk();
    MARKERS.clear();
    EVALUATED_GRID_CELLS.clear();
    LOCKED_CHUNK_MASKS.clear();
    SCANNED_CHUNKS.clear();
    LANDMASS_CORE_CHUNKS.clear();
    LANDMASS_CELLS_4M.clear();
    SMOOTH_LAND_DIST_4M.clear();
    CHUNK_FLOW_PACKED.clear();
    nextDynamicId = -1;
    hasOrigin = false;
    originX = 0;
    originZ = 0;
    dirty = false;

    if (level == null) {
      activeWorldSeed = Long.MIN_VALUE;
      activeCacheFile = null;
      return;
    }

    activeWorldSeed = resolveWorldKey(level);
    String dimFolder = level.dimension().location().toString().replace(':', '_').replace('/', '_');
    activeCacheFile = FMLPaths.GAMEDIR.get()
      .resolve("hexacreatecore_wave_cache")
      .resolve(Long.toHexString(activeWorldSeed) + "_" + dimFolder + ".bin");
    loadFromDisk();

    BlockPos spawn = level.getSharedSpawnPos();
    if (!hasOrigin || MARKERS.isEmpty()) {
      initializeOriginAndInitialGrid(level);
    } else {
      populateGridInRadius(level, spawn.getX(), spawn.getZ(), 1200);
      validateMarkersInRadius(level, spawn.getX(), spawn.getZ(), 1200);
      scheduleAsyncFlowGraphSolve(level, spawn.getX() >> 4, spawn.getZ() >> 4);
    }
  }

  public static int regenerateMarkers(ClientLevel level) {
    MARKERS.clear();
    EVALUATED_GRID_CELLS.clear();
    LOCKED_CHUNK_MASKS.clear();
    SCANNED_CHUNKS.clear();
    LANDMASS_CORE_CHUNKS.clear();
    LANDMASS_CELLS_4M.clear();
    SMOOTH_LAND_DIST_4M.clear();
    CHUNK_FLOW_PACKED.clear();
    nextDynamicId = -1;
    hasOrigin = false;
    dirty = false;

    if (activeCacheFile != null) {
      try {
        Files.deleteIfExists(activeCacheFile);
      } catch (Throwable ignored) {}
    }

    if (level != null) {
      if (activeWorldSeed == Long.MIN_VALUE) {
        activeWorldSeed = resolveWorldKey(level);
      }
      initializeOriginAndInitialGrid(level);

      Minecraft mc = Minecraft.getInstance();
      int centerCx = (mc.player != null) ? mc.player.chunkPosition().x : (level.getSharedSpawnPos().getX() >> 4);
      int centerCz = (mc.player != null) ? mc.player.chunkPosition().z : (level.getSharedSpawnPos().getZ() >> 4);
      int centerX = (centerCx << 4) + 8;
      int centerZ = (centerCz << 4) + 8;

      populateGridInRadius(level, centerX, centerZ, 1200);
      validateMarkersInRadius(level, centerX, centerZ, 1200);

      int scanRadius = Math.min(12, Math.max(6, mc.options.getEffectiveRenderDistance()));
      for (int dz = -scanRadius; scanRadius >= dz; dz++) {
        for (int dx = -scanRadius; scanRadius >= dx; dx++) {
          int cx = centerCx + dx;
          int cz = centerCz + dz;
          if (level.hasChunk(cx, cz)) {
            scanAndLockChunkInternal(level, level.getChunk(cx, cz), false);
          }
        }
      }

      scheduleAsyncFlowGraphSolve(level, centerCx, centerCz);
      com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVolumetricHook.onFlowFieldUpdated();
    }
    return MARKERS.size();
  }


  private static void initializeOriginAndInitialGrid(ClientLevel level) {
    long h = Mth.getSeed(0, 1337, 0) ^ activeWorldSeed;
    double angle = (((h >>> 8) & 0xFFFF) / 65535.0) * (Math.PI * 2.0);
    double radius = Math.sqrt(((h >>> 24) & 0xFFFF) / 65535.0) * 200.0;
    originX = Mth.floor(Math.cos(angle) * radius);
    originZ = Mth.floor(Math.sin(angle) * radius);
    hasOrigin = true;
    dirty = true;

    populateGridInRadius(level, 0, 0, 750);
    if (level != null) {
      BlockPos spawn = level.getSharedSpawnPos();
      populateGridInRadius(level, spawn.getX(), spawn.getZ(), 750);
    }
  }

  private static void populateGridInRadius(Level anyLevel, int centerX, int centerZ, int radiusBlocks) {
    int minGx = Math.floorDiv((centerX - radiusBlocks) - originX, MARKER_SPACING);
    int maxGx = Math.floorDiv((centerX + radiusBlocks) - originX, MARKER_SPACING);
    int minGz = Math.floorDiv((centerZ - radiusBlocks) - originZ, MARKER_SPACING);
    int maxGz = Math.floorDiv((centerZ + radiusBlocks) - originZ, MARKER_SPACING);
    boolean addedAny = false;

    for (int gz = minGz; maxGz >= gz; gz++) {
      for (int gx = minGx; maxGx >= gx; gx++) {
        long cellKey = packChunk(gx, gz);
        if (EVALUATED_GRID_CELLS.contains(cellKey)) continue;
        EVALUATED_GRID_CELLS.add(cellKey);

        int mx = originX + gx * MARKER_SPACING;
        int mz = originZ + gz * MARKER_SPACING;
        long mh = Mth.getSeed(gx, 0, gz) ^ activeWorldSeed;
        int markerId = (int) (mh ^ (mh >>> 32));
        if (markerId == 0) markerId = 1;
        while (MARKERS.containsKey(markerId)) markerId++;

        OceanMarker m = new OceanMarker(markerId, mx, mz, false);
        MARKERS.put(markerId, m);
        if (anyLevel != null) {
          validateMarkerNonBlocking(anyLevel, m);
        }
        addedAny = true;
        dirty = true;
      }
    }

    if (addedAny && anyLevel != null) {
      flowGraphDirty = true;
    }
  }

  public static void flushSaveIfDirty() {
    if (dirty && activeCacheFile != null) saveToDisk();
  }

  private static long resolveWorldKey(ClientLevel level) {
    Minecraft mc = Minecraft.getInstance();
    if (mc.getSingleplayerServer() != null) {
      return mc.getSingleplayerServer().getWorldData().worldGenOptions().seed();
    }
    if (mc.getCurrentServer() != null) {
      String ip = mc.getCurrentServer().ip;
      long h = 1125899906842597L;
      for (int i = 0; i < ip.length(); i++) h = 31L * h + ip.charAt(i);
      return h;
    }
    return level.dimension().location().toString().hashCode();
  }

  public static void updateMarkersAround(ClientLevel level, int centerCx, int centerCz) {
    if (!hasOrigin || MARKERS.isEmpty()) {
      initializeOriginAndInitialGrid(level);
    }
    int centerX = (centerCx << 4) + 8;
    int centerZ = (centerCz << 4) + 8;
    populateGridInRadius(level, centerX, centerZ, 1200);
    tickPregeneration(level);

    if (flowGraphDirty && !pregenActive && !flowSolveInFlight) {
      long now = System.currentTimeMillis();
      if ((now - lastFlowGraphSolveMs) > 350L) {
        lastFlowGraphSolveMs = now;
        flowGraphDirty = false;
        scheduleAsyncFlowGraphSolve(level, centerCx, centerCz);
      }
    }
  }

  public static int addDynamicMarker(int wx, int wz) {
    int id = nextDynamicId--;
    MARKERS.put(id, new OceanMarker(id, wx, wz, true));
    Minecraft mc = Minecraft.getInstance();
    if (mc.level != null) resolveMarkerFlowGraph(mc.level);
    dirty = true;
    return id;
  }

  public static void removeMarker(int markerId) {
    if (MARKERS.remove(markerId) == null) return;
    var it = LOCKED_CHUNK_MASKS.long2LongEntrySet().fastIterator();
    while (it.hasNext()) {
      if (unpackMarkerId(it.next().getLongValue()) == markerId) it.remove();
    }
    Minecraft mc = Minecraft.getInstance();
    if (mc.level != null) resolveMarkerFlowGraph(mc.level);
    dirty = true;
  }


  public static void resolveMarkerFlowGraph(Level anyLevel) {
    Minecraft mc = Minecraft.getInstance();
    if (MARKERS.isEmpty()) return;
    int centerCx = (mc.player != null) ? mc.player.chunkPosition().x : (originX >> 4);
    int centerCz = (mc.player != null) ? mc.player.chunkPosition().z : (originZ >> 4);
    int seaLevel = (anyLevel != null) ? anyLevel.getSeaLevel() : 63;

    OceanMarker[] markerSnapshot = MARKERS.values().toArray(new OceanMarker[0]);
    if (anyLevel != null) {
      preScanLoadedMarkerChunksOnMainThread(anyLevel, markerSnapshot, centerCx, centerCz);
    }

    LongOpenHashSet scannedSnapshot;
    LongOpenHashSet landChunksSnapshot;
    LongOpenHashSet land4mSnapshot;
    Long2LongOpenHashMap lockedSnapshot;
    Long2LongOpenHashMap flowSnapshot;
    synchronized (SCANNED_CHUNKS) {
      scannedSnapshot = new LongOpenHashSet(SCANNED_CHUNKS);
    }
    synchronized (LANDMASS_CORE_CHUNKS) {
      landChunksSnapshot = new LongOpenHashSet(LANDMASS_CORE_CHUNKS);
    }
    synchronized (LANDMASS_CELLS_4M) {
      land4mSnapshot = new LongOpenHashSet(LANDMASS_CELLS_4M);
    }
    lockedSnapshot = new Long2LongOpenHashMap(LOCKED_CHUNK_MASKS);
    flowSnapshot = new Long2LongOpenHashMap(CHUNK_FLOW_PACKED);
    flowSnapshot.defaultReturnValue(0L);

    solveLocalFlowGraphAsync(
      markerSnapshot, scannedSnapshot, landChunksSnapshot, land4mSnapshot,
      lockedSnapshot, flowSnapshot, centerCx, centerCz, seaLevel
    );
  }

  private static void applyFlowFieldToChunk(
    Level anyLevel, int cx, int cz, int markerId, float flowDirX, float flowDirZ, float totalDist
  ) {
    long key = packChunk(cx, cz);
    long existing = LOCKED_CHUNK_MASKS.get(key);
    boolean hasLandOrShallow = ((existing & MASK_VALID) != 0L && (existing & MASK_HAS_LAND) != 0L)
      || LANDMASS_CORE_CHUNKS.contains(key);

    float centerDist = sampleSmoothLandmassDist((cx << 4) + 8.0f, (cz << 4) + 8.0f);
    boolean isCore = isStrictLandChunk(anyLevel, cx, cz);
    boolean inOrangeBuffer = !isCore && (centerDist <= LANDMASS_BUFFER_BLOCKS);

    float dirX = flowDirX;
    float dirZ = flowDirZ;

    if (inOrangeBuffer) {
      float edgeDirX = 0.0f;
      float edgeDirZ = 0.0f;
      for (int dz = -2; 2 >= dz; dz++) {
        for (int dx = -2; 2 >= dx; dx++) {
          if (dx == 0 && dz == 0) continue;
          if (LANDMASS_CORE_CHUNKS.contains(packChunk(cx + dx, cz + dz))) {
            float inv = 1.0f / (dx * dx + dz * dz);
            edgeDirX += dx * inv;
            edgeDirZ += dz * inv;
          }
        }
      }
      float eLen = Mth.sqrt(edgeDirX * edgeDirX + edgeDirZ * edgeDirZ);
      if (eLen > 1.0e-3f) {
        edgeDirX /= eLen;
        edgeDirZ /= eLen;
        dirX = Mth.lerp(0.35f, dirX, edgeDirX);
        dirZ = Mth.lerp(0.35f, dirZ, edgeDirZ);
        float nLen = Mth.sqrt(dirX * dirX + dirZ * dirZ);
        if (nLen > 1.0e-3f) {
          dirX /= nLen;
          dirZ /= nLen;
        }
      }
    }

    LOCKED_CHUNK_MASKS.put(key, packChunkMask(markerId, dirX, dirZ, totalDist, inOrangeBuffer, isCore, hasLandOrShallow, true));
  }

  private static float sampleTravelDistAtChunk(int cx, int cz, float fallbackDist) {
    long key = packChunk(cx, cz);
    float d = unpackFlowD1(CHUNK_FLOW_PACKED.get(key));
    if (d >= 0.0f) return d;
    long mask = LOCKED_CHUNK_MASKS.get(key);
    if ((mask & MASK_VALID) != 0L && (mask & MASK_OCEAN_REACHABLE) != 0L) {
      return unpackDist(mask);
    }
    return fallbackDist;
  }

  private static void saveToDisk() {
    final Path file = activeCacheFile;
    if (file == null || saveInFlight) return;
    saveInFlight = true;
    dirty = false;

    final boolean snapHasOrigin = hasOrigin;
    final int snapOriginX = originX;
    final int snapOriginZ = originZ;

    final int mCount = MARKERS.size();
    final int[] mIds = new int[mCount];
    final int[] mXs = new int[mCount];
    final int[] mZs = new int[mCount];
    final byte[] mFlags = new byte[mCount];
    int mi = 0;
    for (OceanMarker m : MARKERS.values()) {
      mIds[mi] = m.id;
      mXs[mi] = m.x;
      mZs[mi] = m.z;
      mFlags[mi] = (byte) ((m.isDynamic() ? 1 : 0) | (m.isValidOceanMarker() ? 2 : 0));
      mi++;
    }

    final long[] snapCells = EVALUATED_GRID_CELLS.toLongArray();

    final int cCount = LOCKED_CHUNK_MASKS.size();
    final long[] cKeys = new long[cCount];
    final long[] cMasks = new long[cCount];
    final long[] cFlows = new long[cCount];
    int ci = 0;
    for (var entry : LOCKED_CHUNK_MASKS.long2LongEntrySet()) {
      long k = entry.getLongKey();
      cKeys[ci] = k;
      cMasks[ci] = entry.getLongValue();
      cFlows[ci] = CHUNK_FLOW_PACKED.get(k);
      ci++;
    }

    final long[] snapLand4m;
    synchronized (LANDMASS_CELLS_4M) {
      snapLand4m = LANDMASS_CELLS_4M.toLongArray();
    }

    FLOW_SOLVER_EXEC.execute(() -> {
      try {
        Files.createDirectories(file.getParent());
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(file)))) {
          out.writeInt(0x48435735);
          out.writeBoolean(snapHasOrigin);
          out.writeInt(snapOriginX);
          out.writeInt(snapOriginZ);
          out.writeInt(mCount);
          for (int i = 0; mCount != i; i++) {
            out.writeInt(mIds[i]);
            out.writeInt(mXs[i]);
            out.writeInt(mZs[i]);
            out.writeByte(mFlags[i]);
          }
          out.writeInt(snapCells.length);
          for (int i = 0; snapCells.length != i; i++) out.writeLong(snapCells[i]);
          out.writeInt(cCount);
          for (int i = 0; cCount != i; i++) {
            out.writeLong(cKeys[i]);
            out.writeLong(cMasks[i]);
            out.writeLong(cFlows[i]);
          }
          out.writeInt(snapLand4m.length);
          for (int i = 0; snapLand4m.length != i; i++) out.writeLong(snapLand4m[i]);
        }
      } catch (Throwable ignored) {
      } finally {
        saveInFlight = false;
      }
    });
  }


  private static void loadFromDisk() {
    if (activeCacheFile == null || !Files.exists(activeCacheFile)) return;
    try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(activeCacheFile)))) {
      int magic = in.readInt();
      if (magic != 0x48435733 && magic != 0x48435734 && magic != 0x48435735) return;
      hasOrigin = in.readBoolean();
      originX = in.readInt();
      originZ = in.readInt();
      int markerCount = in.readInt();
      for (int i = 0; markerCount != i; i++) {
        int id = in.readInt();
        int x = in.readInt();
        int z = in.readInt();
        boolean dyn;
        boolean valid = false;
        if (magic == 0x48435735) {
          int fl = in.readUnsignedByte();
          dyn = (fl & 1) != 0;
          valid = (fl & 2) != 0;
        } else {
          dyn = in.readBoolean();
          if (magic == 0x48435734) valid = in.readBoolean();
        }
        OceanMarker m = new OceanMarker(id, x, z, dyn);
        m.setValidOceanMarker(valid);
        if (valid) m.setResolvedSourceMarkerId(id);
        MARKERS.put(id, m);
        if (dyn && nextDynamicId >= id) nextDynamicId = id - 1;
      }
      int cellCount = in.readInt();
      for (int i = 0; cellCount != i; i++) EVALUATED_GRID_CELLS.add(in.readLong());
      int chunkCount = in.readInt();
      for (int i = 0; chunkCount != i; i++) {
        long key = in.readLong();
        long mask = in.readLong();
        if (magic == 0x48435735) {
          long fl = in.readLong();
          if (fl != 0L) CHUNK_FLOW_PACKED.put(key, fl);
        } else if (magic == 0x48435734) {
          float d1 = in.readFloat();
          float d2 = in.readFloat();
          float bl = in.readFloat();
          if (d1 >= 0.0f) CHUNK_FLOW_PACKED.put(key, packFlowData(d1, d2, bl));
        } else if ((mask & MASK_OCEAN_REACHABLE) != 0L) {
          CHUNK_FLOW_PACKED.put(key, packFlowData(unpackDist(mask), -1.0f, 0.0f));
        }
        if ((mask & MASK_IS_CORE) != 0L) LANDMASS_CORE_CHUNKS.add(key);
        LOCKED_CHUNK_MASKS.put(key, mask);
        SCANNED_CHUNKS.add(key);
      }
      int landCellCount = in.readInt();
      for (int i = 0; landCellCount != i; i++) LANDMASS_CELLS_4M.add(in.readLong());
    } catch (Throwable ignored) {}
  }


  public static void stampLandmassBlock(int wx, int wz) {
    int gx = wx >> 2;
    int gz = wz >> 2;
    boolean added;
    synchronized (LANDMASS_CELLS_4M) {
      added = LANDMASS_CELLS_4M.add(packChunk(gx, gz));
    }
    if (added) {
      for (int dz = -8; 8 >= dz; dz++) {
        for (int dx = -8; 8 >= dx; dx++) {
          int nx = gx + dx;
          int nz = gz + dz;
          SMOOTH_LAND_DIST_4M.remove(packChunk(nx, nz));
          LAND_CACHE_KEYS[((nz & LAND_CACHE_MASK) << 8) | (nx & LAND_CACHE_MASK)] = Long.MIN_VALUE;
        }
      }
      invalidateFastWaveGrid();
    }
  }

  public static float sampleSmoothLandmassDist(float wx, float wz) {
    if (LANDMASS_CELLS_4M.isEmpty()) return 64.0f;
    float fx = wx * 0.25f - 0.5f;
    float fz = wz * 0.25f - 0.5f;
    int gx0 = Mth.floor(fx);
    int gz0 = Mth.floor(fz);
    float tx = fx - gx0;
    float tz = fz - gz0;

    float d00 = getOrComputeCellDist4m(gx0, gz0);
    float d10 = getOrComputeCellDist4m(gx0 + 1, gz0);
    float d01 = getOrComputeCellDist4m(gx0, gz0 + 1);
    float d11 = getOrComputeCellDist4m(gx0 + 1, gz0 + 1);
    return Mth.lerp(tz, Mth.lerp(tx, d00, d10), Mth.lerp(tx, d01, d11));
  }

  private static float getOrComputeCellDist4m(int gx, int gz) {
    long key = packChunk(gx, gz);
    int slot = ((gz & LAND_CACHE_MASK) << 8) | (gx & LAND_CACHE_MASK);
    if (LAND_CACHE_KEYS[slot] == key) {
      return LAND_CACHE_VALS[slot];
    }
    float cached = SMOOTH_LAND_DIST_4M.get(key);
    if (cached >= 0.0f) {
      LAND_CACHE_KEYS[slot] = key;
      LAND_CACHE_VALS[slot] = cached;
      return cached;
    }
    if (LANDMASS_CELLS_4M.contains(key)) {
      SMOOTH_LAND_DIST_4M.put(key, 0.0f);
      LAND_CACHE_KEYS[slot] = key;
      LAND_CACHE_VALS[slot] = 0.0f;
      return 0.0f;
    }
    float distBlocks = 32.0f;
    byte[] lutX = SPIRAL_4M_DX;
    byte[] lutZ = SPIRAL_4M_DZ;
    for (int i = 0, n = lutX.length; i != n; i++) {
      if (LANDMASS_CELLS_4M.contains(packChunk(gx + lutX[i], gz + lutZ[i]))) {
        distBlocks = SPIRAL_4M_DIST[i];
        break;
      }
    }
    SMOOTH_LAND_DIST_4M.put(key, distBlocks);
    LAND_CACHE_KEYS[slot] = key;
    LAND_CACHE_VALS[slot] = distBlocks;
    return distBlocks;
  }


  public static OceanMarker getMarker(int markerId) {
    return MARKERS.get(markerId);
  }

  private static float evalChunkFlowWave(int cx, int cz, float wx, float wz, float t) {
    long mask = LOCKED_CHUNK_MASKS.get(packChunk(cx, cz));
    if ((mask & MASK_VALID) == 0L || (mask & MASK_OCEAN_REACHABLE) == 0L) {
      float fallbackPhase = ((wx * 0.7071f + wz * 0.7071f) * 0.25f - t * 1.15f) * RAD_TO_LUT;
      return SIN_LUT[((int) fallbackPhase) & 511] * 1.60f + 0.28f;
    }

    float dirX = unpackDirX(mask);
    float dirZ = unpackDirZ(mask);
    float baseDist = unpackDist(mask);

    float localX = wx - ((cx << 4) + 8.0f);
    float localZ = wz - ((cz << 4) + 8.0f);
    float along = localX * dirX + localZ * dirZ;
    float perp = -localX * dirZ + localZ * dirX;

    float travelDist = baseDist + along;
    float a1 = (perp * 0.045f + travelDist * 0.02f) * RAD_TO_LUT;
    float a2 = (perp * 0.028f - travelDist * 0.015f) * RAD_TO_LUT;
    float organicWarp = SIN_LUT[((int) a1) & 511] * 1.35f + COS_LUT[((int) a2) & 511] * 0.90f;
    float phase = ((travelDist + organicWarp) * 0.25f - t * 1.15f) * RAD_TO_LUT;
    return SIN_LUT[((int) phase) & 511] * 1.60f + 0.28f;
  }


  private static float evalWaveFromTravelDist(float travelDist, float wx, float wz, float t) {
    float a1 = (wx * 0.032f + wz * 0.028f + travelDist * 0.018f) * RAD_TO_LUT;
    float a2 = (wx * 0.024f - wz * 0.035f - travelDist * 0.014f) * RAD_TO_LUT;
    float organicWarp = SIN_LUT[((int) a1) & 511] * 1.35f + COS_LUT[((int) a2) & 511] * 0.90f;
    float phase = ((travelDist + organicWarp) * 0.25f - t * 1.15f) * RAD_TO_LUT;
    return SIN_LUT[((int) phase) & 511] * 1.60f + 0.28f;
  }

  public static boolean evaluateChunkDeltas16x16(int cx, int cz, float t, float waveAmp, byte[] outDeltas) {
    int slot = getOrBuildWaveGridSlot(cx, cz);
    long mask = GRID_MASKS[slot];
    if ((mask & MASK_VALID) == 0L || (mask & MASK_OCEAN_REACHABLE) == 0L) return false;
    if ((mask & (MASK_IN_BUFFER | MASK_IS_CORE | MASK_HAS_LAND)) != 0L) return false;

    float d00 = GRID_D00[slot];
    if (0.0f > d00) return false;
    if (LANDMASS_BUFFER_BLOCKS > GRID_LAND_D00[slot]
    || LANDMASS_BUFFER_BLOCKS > GRID_LAND_D10[slot]
    || LANDMASS_BUFFER_BLOCKS > GRID_LAND_D01[slot]
    || LANDMASS_BUFFER_BLOCKS > GRID_LAND_D11[slot]) {
      return false;
    }

    float d10 = GRID_D10[slot], d01 = GRID_D01[slot], d11 = GRID_D11[slot];
    float b00 = GRID_B00[slot], b10 = GRID_B10[slot], b01 = GRID_B01[slot], b11 = GRID_B11[slot];
    float s00 = GRID_S00[slot], s10 = GRID_S10[slot], s01 = GRID_S01[slot], s11 = GRID_S11[slot];
    boolean hasBlend = (b00 > 0.01f || b10 > 0.01f || b01 > 0.01f || b11 > 0.01f);

    int baseX = cx << 4;
    int baseZ = cz << 4;
    float tShift = t * 1.15f;

    for (int lz = 0; 16 != lz; lz++) {
      float tz = (lz - 7.5f) * 0.0625f;
      int rowSlot = slot;
      float tzLocal = tz;
      if (0.0f > tz) {
        rowSlot = getOrBuildWaveGridSlot(cx, cz - 1);
        tzLocal = tz + 1.0f;
      }
      float wz = baseZ + lz + 0.5f;
      int rowBase = lz << 4;

      for (int lx = 0; 16 != lx; lx++) {
        float tx = (lx - 7.5f) * 0.0625f;
        int cSlot = rowSlot;
        float txLocal = tx;
        if (0.0f > tx) {
          cSlot = getOrBuildWaveGridSlot(cx - 1, (0.0f > tz) ? (cz - 1) : cz);
          txLocal = tx + 1.0f;
        }
        float cd00 = GRID_D00[cSlot];
        if (0.0f > cd00) return false;

        float dTop = cd00 + (GRID_D10[cSlot] - cd00) * txLocal;
        float dBot = GRID_D01[cSlot] + (GRID_D11[cSlot] - GRID_D01[cSlot]) * txLocal;
        float travel = dTop + (dBot - dTop) * tzLocal;

        if (hasBlend) {
          float cb00 = GRID_B00[cSlot];
          float bTop = cb00 + (GRID_B10[cSlot] - cb00) * txLocal;
          float bBot = GRID_B01[cSlot] + (GRID_B11[cSlot] - GRID_B01[cSlot]) * txLocal;
          float blend2 = bTop + (bBot - bTop) * tzLocal;
          if (blend2 > 0.01f) {
            float cs00 = GRID_S00[cSlot];
            float sTop = cs00 + (GRID_S10[cSlot] - cs00) * txLocal;
            float sBot = GRID_S01[cSlot] + (GRID_S11[cSlot] - GRID_S01[cSlot]) * txLocal;
            float travel2 = sTop + (sBot - sTop) * tzLocal;
            float h = Mth.clamp(0.5f + 0.5f * (travel2 - travel) * 0.035714287f, 0.0f, 1.0f);
            travel = Mth.lerp(h, travel2, travel) - 28.0f * h * (1.0f - h);
          }
        }

        float wx = baseX + lx + 0.5f;
        float a1 = (wx * 0.032f + wz * 0.028f + travel * 0.018f) * RAD_TO_LUT;
        float a2 = (wx * 0.024f - wz * 0.035f - travel * 0.014f) * RAD_TO_LUT;
        float warp = SIN_LUT[((int) a1) & 511] * 1.35f + COS_LUT[((int) a2) & 511] * 0.90f;
        float phase = ((travel + warp) * 0.25f - tShift) * RAD_TO_LUT;
        float h = (SIN_LUT[((int) phase) & 511] * 1.60f + 0.28f) * waveAmp;
        outDeltas[rowBase + lx] = (byte) ((h > 1.35f) ? 2 : ((h > 0.58f) ? 1 : ((-0.58f > h) ? -1 : 0)));
      }
    }
    return true;
  }

  public static float evaluateOpenOceanMarkerField(int cx, int cz, float wx, float wz, float t) {
    float fx = (wx - 8.0f) * 0.0625f;
    float fz = (wz - 8.0f) * 0.0625f;
    int cx0 = (int) fx;
    if (fx < cx0) cx0--;
    int cz0 = (int) fz;
    if (fz < cz0) cz0--;

    int slot = ((cz0 & WAVE_GRID_MASK) << 6) | (cx0 & WAVE_GRID_MASK);
    long key = packChunk(cx0, cz0);
    if (GRID_CHUNK_KEYS[slot] != key || GRID_SLOT_EPOCH[slot] != waveGridEpoch) {
      slot = getOrBuildWaveGridSlot(cx0, cz0);
    }

    float d00 = GRID_D00[slot];
    if (0.0f > d00) {
      return evalChunkFlowWave(cx, cz, wx, wz, t);
    }

    float tx = fx - cx0;
    float tz = fz - cz0;

    float dTop = d00 + (GRID_D10[slot] - d00) * tx;
    float dBot = GRID_D01[slot] + (GRID_D11[slot] - GRID_D01[slot]) * tx;
    float travel1 = dTop + (dBot - dTop) * tz;

    float b00 = GRID_B00[slot];
    if (b00 > 0.01f || GRID_B10[slot] > 0.01f || GRID_B01[slot] > 0.01f || GRID_B11[slot] > 0.01f) {
      float bTop = b00 + (GRID_B10[slot] - b00) * tx;
      float bBot = GRID_B01[slot] + (GRID_B11[slot] - GRID_B01[slot]) * tx;
      float blend2 = bTop + (bBot - bTop) * tz;
      if (blend2 > 0.01f) {
        float s00 = GRID_S00[slot];
        float sTop = s00 + (GRID_S10[slot] - s00) * tx;
        float sBot = GRID_S01[slot] + (GRID_S11[slot] - GRID_S01[slot]) * tx;
        float travel2 = sTop + (sBot - sTop) * tz;
        float h = Mth.clamp(0.5f + 0.5f * (travel2 - travel1) * 0.035714287f, 0.0f, 1.0f);
        travel1 = Mth.lerp(h, travel2, travel1) - 28.0f * h * (1.0f - h);
      }
    }

    return evalWaveFromTravelDist(travel1, wx, wz, t);
  }


  public static float evaluateOceanOrCoastHeightFast(
    int cx, int cz, float wx, float wz, float contourPhase, int waterDepth, float t, float waveAmp
  ) {
    float ringWave = evaluateOpenOceanMarkerField(cx, cz, wx, wz, t);
    float landDist = (0.0f > contourPhase)
      ? (contourPhase * (1.0f / 0.78f))
      : sampleFastChunkLandDist(cx, cz, wx, wz);

    if (landDist >= LANDMASS_BUFFER_BLOCKS) {
      return ringWave * waveAmp;
    }

    float u = Mth.clamp(landDist * INV_LANDMASS_BUFFER, 0.0f, 1.0f);
    float orangeBlend = u * u * (3.0f - 2.0f * u);

    float shorePhase = ((20.0f - landDist) * 0.42f - t * 1.15f) * RAD_TO_LUT;
    float depthNorm = Mth.clamp((waterDepth - 1.0f) * 0.25f, 0.0f, 1.0f);
    float shoreAmp = 0.72f + 0.63f * depthNorm;
    float shoreWave = SIN_LUT[((int) shorePhase) & 511] * shoreAmp + 0.25f;

    return (shoreWave + (ringWave - shoreWave) * orangeBlend) * waveAmp;
  }


  public static long packChunkMask(
    int markerId, float dirX, float dirZ, float distFromMarker,
    boolean inLandmassBuffer, boolean isLandmassCore, boolean hasLandOrShallow,
    boolean oceanReachable
  ) {
    double ang = Math.atan2(dirZ, dirX);
    if (0.0 > ang) ang += Math.PI * 2.0;
    int angleIdx = ((int) Math.round((ang * 512.0) / (Math.PI * 2.0))) & 511;
    int distBits = Mth.clamp(Math.round(distFromMarker), 0, 1023);

    long mask = MASK_VALID
      | (markerId & 0xFFFFFFFFL)
      | (((long) angleIdx) << 32)
      | (((long) distBits) << 41);
    if (inLandmassBuffer) mask |= MASK_IN_BUFFER;
    if (isLandmassCore) mask |= MASK_IS_CORE;
    if (hasLandOrShallow) mask |= MASK_HAS_LAND;
    if (oceanReachable) mask |= MASK_OCEAN_REACHABLE;
    return mask;
  }

  public static int unpackMarkerId(long mask) { return (int) (mask & 0xFFFFFFFFL); }
  public static float unpackDirX(long mask) { return COS_LUT[(int) ((mask >>> 32) & 511L)]; }
  public static float unpackDirZ(long mask) { return SIN_LUT[(int) ((mask >>> 32) & 511L)]; }
  public static float unpackDist(long mask) { return (float) ((mask >>> 41) & 1023L); }
  public static boolean unpackInBuffer(long mask) { return (mask & MASK_IN_BUFFER) != 0L; }
  public static boolean unpackIsCore(long mask) { return (mask & MASK_IS_CORE) != 0L; }
  public static long getChunkMask(int cx, int cz) { return LOCKED_CHUNK_MASKS.get(packChunk(cx, cz)); }

  public static boolean isOceanReachableChunk(int cx, int cz) {
    long mask = LOCKED_CHUNK_MASKS.get(packChunk(cx, cz));
    return (mask & MASK_VALID) != 0L && (mask & MASK_OCEAN_REACHABLE) != 0L;
  }

  public static boolean isPureOpenOceanChunk(int cx, int cz) {
    long mask = LOCKED_CHUNK_MASKS.get(packChunk(cx, cz));
    return (mask & MASK_VALID) != 0L
      && (mask & MASK_OCEAN_REACHABLE) != 0L
      && (mask & (MASK_IN_BUFFER | MASK_IS_CORE | MASK_HAS_LAND)) == 0L;
  }

  public static boolean applyCachedFieldToBrick(
    com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick b
  ) {
    long mask = LOCKED_CHUNK_MASKS.get(packChunk(b.bx >> 4, b.bz >> 4));
    if ((mask & MASK_VALID) == 0L) return false;
    if ((mask & MASK_OCEAN_REACHABLE) == 0L) {
      b.flags &= ~com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick.FLAG_OCEAN;
      return false;
    }

    int clearMask = com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick.FLAG_RIVER
      | com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick.FLAG_SWAMP
      | com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick.FLAG_CAVE
      | com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick.FLAG_NARROW;
    b.flags = (b.flags & ~clearMask) | com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick.FLAG_OCEAN;
    b.shoreDirX = unpackDirX(mask);
    b.shoreDirZ = unpackDirZ(mask);

    float landDist = sampleSmoothLandmassDist(b.bx + 0.5f, b.bz + 0.5f);
    if ((mask & (MASK_IN_BUFFER | MASK_IS_CORE | MASK_HAS_LAND)) == 0L && landDist >= LANDMASS_BUFFER_BLOCKS) {
      b.exactShoreDist = 32.0f;
      b.shoreDist = 32;
      b.baseTidePhase = 32.0f * 0.78f;
      b.seabedElevation = 0.0f;
      b.basinSize = 256;
      return true;
    }

    b.exactShoreDist = landDist;
    b.shoreDist = (byte) Mth.clamp(Math.round(landDist), 0, 64);
    b.baseTidePhase = landDist * 0.78f;
    b.seabedElevation = Math.max(0.0f, 6.0f - b.waterDepth);
    b.basinSize = 256;
    return false;
  }


  private static boolean debugShowMarkers = false;

  public static boolean isDebugShowMarkers() { return debugShowMarkers; }
  public static void setDebugShowMarkers(boolean show) { debugShowMarkers = show; }
  public static int getMarkerCount() { return MARKERS.size(); }

  public static void renderDebugMarkers(
    com.mojang.blaze3d.vertex.VertexConsumer vc,
    org.joml.Matrix4f mat,
    ClientLevel level,
    double camX, double camY, double camZ
  ) {
    if (!debugShowMarkers || MARKERS.isEmpty()) return;

    float seaY = level.getSeaLevel() - (float) camY;
    float fCamX = (float) camX;
    float fCamZ = (float) camZ;

    for (OceanMarker m : MARKERS.values()) {
      float dx = (m.x + 0.5f) - fCamX;
      float dz = (m.z + 0.5f) - fCamZ;
      if ((dx * dx + dz * dz) > 900.0f * 900.0f) continue;

      int col = m.isDynamic()
        ? 0xE6FF55FF
        : (m.isValidOceanMarker() ? 0xE6FFE622 : (m.getResolvedSourceMarkerId() != -1 ? 0xE6FF8822 : 0xE6FF3333));

      float halfW = 0.65f;
      float x0 = dx - halfW, x1 = dx + halfW;
      float z0 = dz - halfW, z1 = dz + halfW;
      float y0 = seaY - 2.0f;
      float y1 = seaY + 96.0f;

      com.genesiz.hexacreatecore.threedified.volumetrics.renderers.UnifiedVolumetricEngine.renderColorVoxelQuad(
        vc, mat, x1, y1, z1, x1, y1, z0, x1, y0, z0, x1, y0, z1, col
      );
      com.genesiz.hexacreatecore.threedified.volumetrics.renderers.UnifiedVolumetricEngine.renderColorVoxelQuad(
        vc, mat, x0, y1, z0, x0, y1, z1, x0, y0, z1, x0, y0, z0, col
      );
      com.genesiz.hexacreatecore.threedified.volumetrics.renderers.UnifiedVolumetricEngine.renderColorVoxelQuad(
        vc, mat, x0, y1, z1, x1, y1, z1, x1, y0, z1, x0, y0, z1, col
      );
      com.genesiz.hexacreatecore.threedified.volumetrics.renderers.UnifiedVolumetricEngine.renderColorVoxelQuad(
        vc, mat, x1, y1, z0, x0, y1, z0, x0, y0, z0, x1, y0, z0, col
      );
    }

    int centerCx = Mth.floor(camX) >> 4;
    int centerCz = Mth.floor(camZ) >> 4;
    for (int dz = -10; 10 >= dz; dz++) {
      for (int dx = -10; 10 >= dx; dx++) {
        int cx = centerCx + dx;
        int cz = centerCz + dz;
        long mask = LOCKED_CHUNK_MASKS.get(packChunk(cx, cz));
        if ((mask & MASK_VALID) == 0L) continue;
        float bx = (cx << 4) + 8.0f - fCamX;
        float bz = (cz << 4) + 8.0f - fCamZ;
        float y = seaY + 0.35f;
        boolean isCore = (mask & MASK_IS_CORE) != 0L;
        boolean inBuffer = (mask & MASK_IN_BUFFER) != 0L;
        int rayCol = isCore ? 0xCCFF3333 : (inBuffer ? 0xCCFF9911 : 0xCC33EEFF);
        float dirX = unpackDirX(mask);
        float dirZ = unpackDirZ(mask);
        float len = 6.5f;
        float ex = bx + dirX * len;
        float ez = bz + dirZ * len;
        float px = -dirZ * 0.25f;
        float pz = dirX * 0.25f;
        com.genesiz.hexacreatecore.threedified.volumetrics.renderers.UnifiedVolumetricEngine.renderColorVoxelQuad(
          vc, mat, ex + px, y, ez + pz, bx + px, y, bz + pz, bx - px, y, bz - pz, ex - px, y, ez - pz, rayCol
        );
      }
    }
  }


  private static boolean pregenActive = false;
  private static volatile boolean pregenBatchInFlight = false;
  private static int pregenCenterCx = 0, pregenCenterCz = 0, pregenOriginY = 63, pregenRadius = 0;
  private static int pregenSpiralX = 0, pregenSpiralZ = 0, pregenStepDx = 1, pregenStepDz = 0;
  private static int pregenSegmentLen = 1, pregenSegmentPassed = 0, pregenProcessed = 0, pregenTotal = 0;
  private static long pregenStartMillis = 0L, pregenLastReportMillis = 0L;

  public static boolean isPregenActive() { return pregenActive; }
  public static int getPregenProcessed() { return pregenProcessed; }
  public static int getPregenTotal() { return pregenTotal; }

  public static long getPregenEtaSeconds() {
    if (!pregenActive || pregenProcessed == 0 || pregenProcessed >= pregenTotal) return 0L;
    long elapsedMs = Math.max(1L, System.currentTimeMillis() - pregenStartMillis);
    return (Math.max(0, pregenTotal - pregenProcessed) * elapsedMs) / (pregenProcessed * 1000L);
  }

  public static int startPregeneration(ClientLevel level, int originXBlock, int originYBlock, int originZBlock, int radiusChunks) {
    if (level == null) return 0;
    if (!hasOrigin || MARKERS.isEmpty()) initializeOriginAndInitialGrid(level);
    populateGridInRadius(level, originXBlock, originZBlock, (radiusChunks + 2) * 16 + MARKER_SPACING);

    pregenCenterCx = originXBlock >> 4;
    pregenCenterCz = originZBlock >> 4;
    pregenOriginY = originYBlock;
    pregenRadius = radiusChunks;
    pregenSpiralX = 0;
    pregenSpiralZ = 0;
    pregenStepDx = 1;
    pregenStepDz = 0;
    pregenSegmentLen = 1;
    pregenSegmentPassed = 0;
    pregenProcessed = 0;
    int side = radiusChunks * 2 + 1;
    pregenTotal = side * side;
    pregenStartMillis = System.currentTimeMillis();
    pregenLastReportMillis = pregenStartMillis;
    pregenBatchInFlight = false;
    pregenActive = true;
    OceanPregenHudRenderer.setVisible(true);
    return pregenTotal;
  }

  public static void cancelPregeneration() {
    pregenActive = false;
    pregenBatchInFlight = false;
    flushSaveIfDirty();
  }

  private static void tickPregeneration(ClientLevel level) {
    if (!pregenActive || pregenBatchInFlight || level == null) return;
    if (pregenProcessed >= pregenTotal) {
      finishPregeneration();
      return;
    }

    int batchCap = 16;
    long[] batchCoords = new long[batchCap];
    int batchCount = 0;
    while (batchCap != batchCount && pregenTotal > pregenProcessed) {
      int cx = pregenCenterCx + pregenSpiralX;
      int cz = pregenCenterCz + pregenSpiralZ;
      pregenSpiralX += pregenStepDx;
      pregenSpiralZ += pregenStepDz;
      if (++pregenSegmentPassed == pregenSegmentLen) {
        pregenSegmentPassed = 0;
        int tmp = pregenStepDx;
        pregenStepDx = -pregenStepDz;
        pregenStepDz = tmp;
        if (pregenStepDz == 0) pregenSegmentLen++;
      }
      pregenProcessed++;
      long key = packChunk(cx, cz);
      if ((LOCKED_CHUNK_MASKS.get(key) & MASK_VALID) == 0L) batchCoords[batchCount++] = key;
    }

    if (batchCount == 0) {
      if (pregenProcessed >= pregenTotal) finishPregeneration();
      else pregenLastReportMillis = System.currentTimeMillis();
      return;
    }

    final int count = batchCount;
    final long[] coords = batchCoords;
    var server = Minecraft.getInstance().getSingleplayerServer();
    if (server != null) {
      var serverLevel = server.getLevel(level.dimension());
      if (serverLevel != null) {
        pregenBatchInFlight = true;
        server.execute(() -> {
          try {
            long deadline = System.nanoTime() + 10_000_000L;
            for (int i = 0; count != i; i++) {
              long key = coords[i];
              scanAndLockChunk(serverLevel, serverLevel.getChunk((int) (key >> 32), (int) key));
              if (i > 0 && System.nanoTime() > deadline) {
                for (int rem = i + 1; count != rem; rem++) {
                  long rKey = coords[rem];
                  registerAndResolveFromCoords(serverLevel, (int) (rKey >> 32), (int) rKey, false);
                }
                break;
              }
            }
          } finally {
            pregenBatchInFlight = false;
          }
        });
      }
    } else {
      for (int i = 0; count != i; i++) {
        long key = coords[i];
        int cx = (int) (key >> 32);
        int cz = (int) key;
        if (level.hasChunk(cx, cz)) scanAndLockChunk(level, level.getChunk(cx, cz));
        else registerAndResolveFromCoords(level, cx, cz, false);
      }
    }

    if (pregenProcessed >= pregenTotal && !pregenBatchInFlight) finishPregeneration();
    else pregenLastReportMillis = System.currentTimeMillis();
  }

  private static void finishPregeneration() {
    pregenActive = false;
    pregenBatchInFlight = false;
    Minecraft mc = Minecraft.getInstance();
    if (mc.level != null) resolveMarkerFlowGraph(mc.level);
    saveToDisk();
    if (mc.player != null) {
      float elapsedSec = (System.currentTimeMillis() - pregenStartMillis) * 0.001f;
      mc.player.displayClientMessage(
        Component.literal(String.format("Ocean wave pregeneration complete: %d chunks saved in %.1fs.", pregenTotal, elapsedSec)),
        false
      );
    }
  }


  public static long registerAndResolveChunk(ClientLevel level, LevelChunk chunk, boolean hasLandOrShallow) {
    int cx = chunk.getPos().x;
    int cz = chunk.getPos().z;
    long key = packChunk(cx, cz);

    long existing = LOCKED_CHUNK_MASKS.get(key);
    if ((existing & MASK_VALID) != 0L) {
      return existing;
    }

    synchronized (SCANNED_CHUNKS) {
      SCANNED_CHUNKS.add(key);
    }
    if (hasLandOrShallow) {
      synchronized (LANDMASS_CORE_CHUNKS) {
        LANDMASS_CORE_CHUNKS.add(key);
      }
    }

    long res = registerAndResolveFromCoords(level, cx, cz, hasLandOrShallow);
    if ((res & MASK_VALID) == 0L) {
      flowGraphDirty = true;
      if (!pregenActive && !flowSolveInFlight) {
        long now = System.currentTimeMillis();
        if ((now - lastFlowGraphSolveMs) > 120L) {
          lastFlowGraphSolveMs = now;
          flowGraphDirty = false;
          scheduleAsyncFlowGraphSolve(level, cx, cz);
        }
      }
    }
    return res;
  }

  private static boolean validateMarkerAndGenerateChunk(Level anyLevel, OceanMarker m) {
    int cx = m.x >> 4;
    int cz = m.z >> 4;
    long centerKey = packChunk(cx, cz);

    Level lookupLevel = anyLevel;
    Minecraft mc = Minecraft.getInstance();
    var server = mc.getSingleplayerServer();
    if (server != null && anyLevel != null) {
      var serverLevel = server.getLevel(anyLevel.dimension());
      if (serverLevel != null) {
        lookupLevel = serverLevel;
        if (!SCANNED_CHUNKS.contains(centerKey)) {
          LevelChunk genChunk = serverLevel.getChunk(cx, cz);
          scanAndLockChunkInternal(serverLevel, genChunk, false);
        }
      }
    } else if (anyLevel != null && !SCANNED_CHUNKS.contains(centerKey) && anyLevel.hasChunk(cx, cz)) {
      scanAndLockChunkInternal(anyLevel, anyLevel.getChunk(cx, cz), false);
    }

    boolean valid = isMarkerInWater(lookupLevel, m);
    m.setValidOceanMarker(valid);
    m.setResolvedSourceMarkerId(valid ? m.id : -1);
    return valid;
  }

  private static boolean validateMarkerNonBlocking(Level anyLevel, OceanMarker m) {
    int cx = m.x >> 4;
    int cz = m.z >> 4;
    long centerKey = packChunk(cx, cz);

    if (anyLevel != null && !SCANNED_CHUNKS.contains(centerKey) && anyLevel.hasChunk(cx, cz)) {
      scanAndLockChunkInternal(anyLevel, anyLevel.getChunk(cx, cz), false);
    }

    boolean valid = isMarkerInWater(anyLevel, m);
    m.setValidOceanMarker(valid);
    m.setResolvedSourceMarkerId(valid ? m.id : -1);
    return valid;
  }

  private static void validateMarkersInRadius(Level anyLevel, int centerX, int centerZ, int radiusBlocks) {
    if (anyLevel == null || MARKERS.isEmpty()) return;
    float maxRangeSq = (float) radiusBlocks * (float) radiusBlocks;
    for (OceanMarker m : MARKERS.values()) {
      float dx = m.x - centerX;
      float dz = m.z - centerZ;
      if ((dx * dx + dz * dz) <= maxRangeSq) {
        validateMarkerNonBlocking(anyLevel, m);
      }
    }
  }


  private static void scanAndLockChunk(Level anyLevel, LevelChunk chunk) {
    scanAndLockChunkInternal(anyLevel, chunk, true);
  }

  private static void scanAndLockChunkInternal(Level anyLevel, LevelChunk chunk, boolean triggerSolve) {
    int cx = chunk.getPos().x;
    int cz = chunk.getPos().z;
    int baseX = cx << 4;
    int baseZ = cz << 4;
    int seaLevel = anyLevel.getSeaLevel();
    int minBuild = anyLevel.getMinBuildHeight() + 1;
    int dryLandBlocks = 0;

    BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();

    for (int lz = 0; 16 != lz; lz++) {
      int wz = baseZ + lz;
      for (int lx = 0; 16 != lx; lx++) {
        int wx = baseX + lx;
        int topY = Math.max(seaLevel + 4, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz));
        int minScanY = Math.max(minBuild, Math.min(seaLevel - 16, topY - 40));
        boolean foundWater = false;

        for (int wy = topY; wy >= minScanY; wy--) {
          probe.set(wx, wy, wz);
          var state = chunk.getBlockState(probe);
          if (state.isAir()) continue;
          if (state.getFluidState().is(net.minecraft.tags.FluidTags.WATER)) {
            if (state.getFluidState().isSource()) {
              foundWater = true;
            }
            break;
          }
          if (state.is(net.minecraft.tags.BlockTags.LEAVES) || state.is(net.minecraft.tags.BlockTags.LOGS)) continue;
          break;
        }

        if (!foundWater) {
          dryLandBlocks++;
          stampLandmassBlock(wx, wz);
        }
      }
    }

    boolean hasLand = dryLandBlocks >= 12;
    long key = packChunk(cx, cz);
    boolean newlyScanned;
    synchronized (SCANNED_CHUNKS) {
      newlyScanned = SCANNED_CHUNKS.add(key);
    }
    if (hasLand) {
      synchronized (LANDMASS_CORE_CHUNKS) {
        LANDMASS_CORE_CHUNKS.add(key);
      }
    }
    registerAndResolveFromCoords(anyLevel, cx, cz, hasLand);

    if (newlyScanned && triggerSolve) {
      flowGraphDirty = true;
      if (!pregenActive && !flowSolveInFlight) {
        long now = System.currentTimeMillis();
        if ((now - lastFlowGraphSolveMs) > 250L) {
          lastFlowGraphSolveMs = now;
          flowGraphDirty = false;
          scheduleAsyncFlowGraphSolve(anyLevel, cx, cz);
        }
      }
    }
  }


  private static long registerAndResolveFromCoords(Level anyLevel, int cx, int cz, boolean hasLandOrShallow) {
    long key = packChunk(cx, cz);
    long existing = LOCKED_CHUNK_MASKS.get(key);
    if ((existing & MASK_VALID) != 0L) {
      return existing;
    }
    if (hasLandOrShallow) {
      synchronized (LANDMASS_CORE_CHUNKS) {
        LANDMASS_CORE_CHUNKS.add(key);
      }
    }
    if (MARKERS.isEmpty()) return 0L;

    if (isStrictLandChunk(anyLevel, cx, cz)) {
      long landMask = packChunkMask(0, 0.7071f, 0.7071f, 0.0f, false, true, true, false);
      LOCKED_CHUNK_MASKS.put(key, landMask);
      dirty = true;
      return landMask;
    }

    return 0L;
  }

  private static float computeDistanceToLandmassAnyLevel(Level anyLevel, int cx, int cz) {
    if (LANDMASS_CORE_CHUNKS.contains(packChunk(cx, cz))) return 0.0f;
    float minBlocks = 64.0f;
    for (int dz = -2; 2 >= dz; dz++) {
      for (int dx = -2; 2 >= dx; dx++) {
        if (dx == 0 && dz == 0) continue;
        int ncx = cx + dx;
        int ncz = cz + dz;
        long nKey = packChunk(ncx, ncz);
        boolean isLand = LANDMASS_CORE_CHUNKS.contains(nKey);
        if (!isLand && anyLevel != null && anyLevel.hasChunk(ncx, ncz)) {
          var nc = anyLevel.getChunk(ncx, ncz);
          if (nc.getHeight(Heightmap.Types.WORLD_SURFACE, 8, 8) >= anyLevel.getSeaLevel()) {
            isLand = true;
            LANDMASS_CORE_CHUNKS.add(nKey);
          }
        }
        if (isLand) {
          float dist = Mth.sqrt(dx * dx + dz * dz) * 16.0f - 8.0f;
          if (minBlocks > dist) minBlocks = Math.max(0.0f, dist);
        }
      }
    }
    return minBlocks;
  }

  private static boolean isMarkerInWater(Level anyLevel, OceanMarker m) {
    int gx = m.x >> 2;
    int gz = m.z >> 2;
    if (!LANDMASS_CELLS_4M.isEmpty()) {
      for (int dz = -4; 4 >= dz; dz++) {
        for (int dx = -4; 4 >= dx; dx++) {
          if (LANDMASS_CELLS_4M.contains(packChunk(gx + dx, gz + dz))) {
            return false;
          }
        }
      }
    }

    int cx = m.x >> 4;
    int cz = m.z >> 4;
    for (int dz = -1; 1 >= dz; dz++) {
      for (int dx = -1; 1 >= dx; dx++) {
        if (isStrictLandChunk(anyLevel, cx + dx, cz + dz)) {
          return false;
        }
      }
    }

    if (anyLevel != null && anyLevel.hasChunk(cx, cz)) {
      var chunk = anyLevel.getChunk(cx, cz);
      int seaY = anyLevel.getSeaLevel();
      BlockPos waterPos = new BlockPos(m.x, seaY - 1, m.z);
      BlockPos abovePos = new BlockPos(m.x, seaY, m.z);
      var biome = anyLevel.getBiome(waterPos);
      if (!biome.is(net.minecraft.tags.BiomeTags.IS_OCEAN)) {
        return false;
      }
      boolean hasWater = chunk.getBlockState(waterPos).getFluidState().is(net.minecraft.tags.FluidTags.WATER);
      boolean dryAbove = !chunk.getBlockState(abovePos).isAir()
        && !chunk.getBlockState(abovePos).getFluidState().is(net.minecraft.tags.FluidTags.WATER);
      return hasWater && !dryAbove;
    }

    return SCANNED_CHUNKS.contains(packChunk(cx, cz)) && !LANDMASS_CORE_CHUNKS.contains(packChunk(cx, cz));
  }

  private static boolean isMarkerInWaterSnapshot(
    OceanMarker m, LongOpenHashSet scannedChunks, LongOpenHashSet landChunks, LongOpenHashSet land4m
  ) {
    if (!m.isValidOceanMarker()) return false;
    int cx = m.x >> 4;
    int cz = m.z >> 4;
    long centerKey = packChunk(cx, cz);
    if (!scannedChunks.contains(centerKey) || landChunks.contains(centerKey)) return false;

    for (int dz = -1; 1 >= dz; dz++) {
      for (int dx = -1; 1 >= dx; dx++) {
        if (isStrictLandSnapshot(cx + dx, cz + dz, landChunks, land4m)) return false;
      }
    }

    int gx = m.x >> 2;
    int gz = m.z >> 2;
    if (!land4m.isEmpty()) {
      for (int dz = -4; 4 >= dz; dz++) {
        for (int dx = -4; 4 >= dx; dx++) {
          if (land4m.contains(packChunk(gx + dx, gz + dz))) return false;
        }
      }
    }
    return true;
  }


  private static boolean isStrictLandChunk(Level anyLevel, int cx, int cz) {
    long key = packChunk(cx, cz);
    if (LANDMASS_CORE_CHUNKS.contains(key)) {
      if (!LANDMASS_CELLS_4M.isEmpty()) {
        int gx0 = cx << 2;
        int gz0 = cz << 2;
        int landCells = 0;
        for (int dz = 0; 4 != dz; dz++) {
          for (int dx = 0; 4 != dx; dx++) {
            if (LANDMASS_CELLS_4M.contains(packChunk(gx0 + dx, gz0 + dz))) landCells++;
          }
        }
        return landCells >= 13;
      }
      return true;
    }
    if (anyLevel != null && anyLevel.hasChunk(cx, cz)) {
      var chunk = anyLevel.getChunk(cx, cz);
      if (chunk.getHeight(Heightmap.Types.WORLD_SURFACE, 8, 8) >= anyLevel.getSeaLevel()) {
        LANDMASS_CORE_CHUNKS.add(key);
        return true;
      }
    }
    return false;
  }

  private static void preScanLoadedMarkerChunksOnMainThread(Level level, OceanMarker[] markers, int centerCx, int centerCz) {
    if (level == null) return;
    int centerX = (centerCx << 4) + 8;
    int centerZ = (centerCz << 4) + 8;
    populateGridInRadius(level, centerX, centerZ, 1200);
    float maxMarkerRangeSq = 1200.0f * 1200.0f;
    for (OceanMarker m : MARKERS.values()) {
      float mdx = m.x - centerX;
      float mdz = m.z - centerZ;
      if ((mdx * mdx + mdz * mdz) > maxMarkerRangeSq) continue;
      validateMarkerNonBlocking(level, m);
    }
  }

  private static void scheduleAsyncFlowGraphSolve(Level level, int centerCx, int centerCz) {
    if (level == null || flowSolveInFlight) return;
    flowSolveInFlight = true;
    final int seaLevel = level.getSeaLevel();
    final var dim = level.dimension();
    preScanLoadedMarkerChunksOnMainThread(level, null, centerCx, centerCz);
    final OceanMarker[] markerSnapshot = MARKERS.values().toArray(new OceanMarker[0]);
    final LongOpenHashSet scannedSnapshot;
    final LongOpenHashSet landChunksSnapshot;
    final LongOpenHashSet land4mSnapshot;
    final Long2LongOpenHashMap lockedSnapshot;
    final Long2LongOpenHashMap flowSnapshot;
    synchronized (SCANNED_CHUNKS) {
      scannedSnapshot = new LongOpenHashSet(SCANNED_CHUNKS);
    }
    synchronized (LANDMASS_CORE_CHUNKS) {
      landChunksSnapshot = new LongOpenHashSet(LANDMASS_CORE_CHUNKS);
    }
    synchronized (LANDMASS_CELLS_4M) {
      land4mSnapshot = new LongOpenHashSet(LANDMASS_CELLS_4M);
    }
    lockedSnapshot = new Long2LongOpenHashMap(LOCKED_CHUNK_MASKS);
    flowSnapshot = new Long2LongOpenHashMap(CHUNK_FLOW_PACKED);
    flowSnapshot.defaultReturnValue(0L);

    var server = Minecraft.getInstance().getSingleplayerServer();
    var serverLevel = (server != null) ? server.getLevel(dim) : null;

    if (serverLevel != null) {
      server.execute(() -> {
        try {
          int checked = 0;
          for (OceanMarker m : markerSnapshot) {
            int cx = m.x >> 4;
            int cz = m.z >> 4;
            long k = packChunk(cx, cz);
            if (!scannedSnapshot.contains(k) && checked < 6) {
              checked++;
              LevelChunk sc = serverLevel.getChunk(cx, cz);
              int baseX = cx << 4;
              int baseZ = cz << 4;
              int dryLand = 0;
              BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
              for (int lz = 0; 16 != lz; lz += 2) {
                for (int lx = 0; 16 != lx; lx += 2) {
                  int topY = Math.max(seaLevel + 4, sc.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz));
                  boolean water = false;
                  for (int wy = topY; wy >= seaLevel - 8; wy--) {
                    p.set(baseX + lx, wy, baseZ + lz);
                    var st = sc.getBlockState(p);
                    if (st.isAir()) continue;
                    if (st.getFluidState().is(net.minecraft.tags.FluidTags.WATER)) { water = true; break; }
                    if (st.is(net.minecraft.tags.BlockTags.LEAVES) || st.is(net.minecraft.tags.BlockTags.LOGS)) continue;
                    break;
                  }
                  if (!water) dryLand++;
                }
              }
              scannedSnapshot.add(k);
              boolean isOceanBiome = serverLevel.getBiome(new BlockPos(m.x, seaLevel - 1, m.z)).is(net.minecraft.tags.BiomeTags.IS_OCEAN);
              boolean isValid = dryLand < 4 && isOceanBiome;
              if (!isValid) landChunksSnapshot.add(k);
              m.setValidOceanMarker(isValid);
            }
          }
        } finally {
          FLOW_SOLVER_EXEC.execute(() -> {
            try {
              solveLocalFlowGraphAsync(
                markerSnapshot, scannedSnapshot, landChunksSnapshot, land4mSnapshot,
                lockedSnapshot, flowSnapshot, centerCx, centerCz, seaLevel
              );
            } finally {
              flowSolveInFlight = false;
            }
          });
        }
      });
    } else {
      FLOW_SOLVER_EXEC.execute(() -> {
        try {
          solveLocalFlowGraphAsync(
            markerSnapshot, scannedSnapshot, landChunksSnapshot, land4mSnapshot,
            lockedSnapshot, flowSnapshot, centerCx, centerCz, seaLevel
          );
        } finally {
          flowSolveInFlight = false;
        }
      });
    }
  }

  private static void solveLocalFlowGraphAsync(
    OceanMarker[] markers, LongOpenHashSet scannedChunks, LongOpenHashSet landChunks, LongOpenHashSet land4m,
    Long2LongOpenHashMap existingLocked, Long2LongOpenHashMap existingFlow,
    int centerCx, int centerCz, int seaLevel
  ) {
    int maxChunkRadius = 75;
    int minCx = centerCx - maxChunkRadius;
    int maxCx = centerCx + maxChunkRadius;
    int minCz = centerCz - maxChunkRadius;
    int maxCz = centerCz + maxChunkRadius;

    Long2FloatOpenHashMap dist1 = new Long2FloatOpenHashMap(4096);
    dist1.defaultReturnValue(Float.POSITIVE_INFINITY);
    Long2FloatOpenHashMap dist2 = new Long2FloatOpenHashMap(4096);
    dist2.defaultReturnValue(Float.POSITIVE_INFINITY);
    Long2IntOpenHashMap src1 = new Long2IntOpenHashMap(4096);
    Long2IntOpenHashMap src2 = new Long2IntOpenHashMap(4096);

    PriorityQueue<long[]> pq = new PriorityQueue<>(
      Comparator.comparingDouble(a -> Float.intBitsToFloat((int) a[1]))
    );

    float maxMarkerRangeSq = 1200.0f * 1200.0f;
    float playerX = (centerCx << 4) + 8.0f;
    float playerZ = (centerCz << 4) + 8.0f;
    boolean hasAnyValidOceanSource = false;

    for (var entry : existingLocked.long2LongEntrySet()) {
      long key = entry.getLongKey();
      long mask = entry.getLongValue();
      if ((mask & MASK_VALID) == 0L || (mask & MASK_OCEAN_REACHABLE) == 0L || (mask & MASK_IS_CORE) != 0L) continue;
      int cx = (int) (key >> 32);
      int cz = (int) key;
      if (minCx > cx || cx > maxCx || minCz > cz || cz > maxCz) continue;
      float d = unpackFlowD1(existingFlow.get(key));
      if (0.0f > d) d = unpackDist(mask);
      int sid = unpackMarkerId(mask);
      dist1.put(key, d);
      src1.put(key, sid);
      pq.add(new long[] { key, Float.floatToRawIntBits(d), sid });
      hasAnyValidOceanSource = true;
    }

    for (OceanMarker m : markers) {
      float mdx = m.x - playerX;
      float mdz = m.z - playerZ;
      if ((mdx * mdx + mdz * mdz) > maxMarkerRangeSq) continue;

      boolean valid = isMarkerInWaterSnapshot(m, scannedChunks, landChunks, land4m);
      m.setValidOceanMarker(valid);
      if (!valid) {
        m.setResolvedSourceMarkerId(-1);
        continue;
      }
      m.setResolvedSourceMarkerId(m.id);
      hasAnyValidOceanSource = true;

      int mcx = m.x >> 4;
      int mcz = m.z >> 4;
      for (int dz = -2; 2 >= dz; dz++) {
        for (int dx = -2; 2 >= dx; dx++) {
          int scx = mcx + dx;
          int scz = mcz + dz;
          if (minCx > scx || scx > maxCx || minCz > scz || scz > maxCz) continue;
          if (isStrictLandSnapshot(scx, scz, landChunks, land4m)) continue;
          long sKey = packChunk(scx, scz);
          float rx = ((scx << 4) + 8.0f) - m.x;
          float rz = ((scz << 4) + 8.0f) - m.z;
          float rLen = Mth.sqrt(rx * rx + rz * rz);
          if (dist1.get(sKey) > rLen) {
            dist1.put(sKey, rLen);
            src1.put(sKey, m.id);
            pq.add(new long[] { sKey, Float.floatToRawIntBits(rLen), m.id });
          }
        }
      }
    }

    int[] ox = { -1, 1, 0, 0, -1, -1, 1, 1 };
    int[] oz = { 0, 0, -1, 1, -1, 1, -1, 1 };
    float[] stepCost = { 16.0f, 16.0f, 16.0f, 16.0f, 22.627417f, 22.627417f, 22.627417f, 22.627417f };

    while (!pq.isEmpty()) {
      long[] node = pq.poll();
      long key = node[0];
      float d = Float.intBitsToFloat((int) node[1]);
      int waveSrc = (int) node[2];
      if (d > dist2.get(key) + 1.0f) continue;

      int cx = (int) (key >> 32);
      int cz = (int) key;

      for (int i = 0; 8 != i; i++) {
        int ncx = cx + ox[i];
        int ncz = cz + oz[i];
        if (minCx > ncx || ncx > maxCx || minCz > ncz || ncz > maxCz) continue;
        if (i >= 4 && (isStrictLandSnapshot(cx + ox[i], cz, landChunks, land4m) || isStrictLandSnapshot(cx, cz + oz[i], landChunks, land4m))) continue;
        if (isStrictLandSnapshot(ncx, ncz, landChunks, land4m)) continue;

        long nKey = packChunk(ncx, ncz);
        float nd = d + stepCost[i];
        int nSrc1 = src1.get(nKey);
        int nSrc2 = src2.get(nKey);
        float nd1 = dist1.get(nKey);
        float nd2 = dist2.get(nKey);

        if (waveSrc == nSrc1) {
          if (nd1 > nd + 0.5f) {
            dist1.put(nKey, nd);
            pq.add(new long[] { nKey, Float.floatToRawIntBits(nd), waveSrc });
          }
        } else if (nd1 > nd + 0.5f) {
          if (nSrc1 != 0) { dist2.put(nKey, nd1); src2.put(nKey, nSrc1); }
          dist1.put(nKey, nd);
          src1.put(nKey, waveSrc);
          pq.add(new long[] { nKey, Float.floatToRawIntBits(nd), waveSrc });
        } else if (waveSrc == nSrc2) {
          if (nd2 > nd + 0.5f) { dist2.put(nKey, nd); pq.add(new long[] { nKey, Float.floatToRawIntBits(nd), waveSrc }); }
        } else if (nd2 > nd + 0.5f && (nd1 + 120.0f) > nd) {
          dist2.put(nKey, nd);
          src2.put(nKey, waveSrc);
          pq.add(new long[] { nKey, Float.floatToRawIntBits(nd), waveSrc });
        }
      }
    }

    applySolvedFlowResults(
      dist1, dist2, src1, scannedChunks, landChunks, land4m,
      existingLocked, existingFlow, minCx, maxCx, minCz, maxCz, hasAnyValidOceanSource
    );
  }


  private static void applySolvedFlowResults(
    Long2FloatOpenHashMap dist1, Long2FloatOpenHashMap dist2, Long2IntOpenHashMap src1,
    LongOpenHashSet scannedChunks, LongOpenHashSet landChunks, LongOpenHashSet land4m,
    Long2LongOpenHashMap existingLocked, Long2LongOpenHashMap existingFlow,
    int minCx, int maxCx, int minCz, int maxCz, boolean hasAnyValidOceanSource
  ) {
    Long2LongOpenHashMap newFlows = new Long2LongOpenHashMap();
    Long2LongOpenHashMap newLocks = new Long2LongOpenHashMap();

    for (var entry : dist1.long2FloatEntrySet()) {
      long cKey = entry.getLongKey();
      float dA = entry.getFloatValue();
      long prevMask = existingLocked.get(cKey);
      float prevDist = unpackFlowD1(existingFlow.get(cKey));
      if ((prevMask & MASK_VALID) != 0L && (prevMask & MASK_OCEAN_REACHABLE) != 0L && prevDist >= 0.0f && dA >= prevDist - 1.0f) {
        continue;
      }

      int cx = (int) (cKey >> 32);
      int cz = (int) cKey;
      float dB = dist2.get(cKey);

      float dW = dist1.get(packChunk(cx - 1, cz));
      float dE = dist1.get(packChunk(cx + 1, cz));
      float dN = dist1.get(packChunk(cx, cz - 1));
      float dS = dist1.get(packChunk(cx, cz + 1));

      float gradX = 0.0f;
      if (Float.isFinite(dE) && Float.isFinite(dW)) gradX = (dE - dW) * 0.5f;
      else if (Float.isFinite(dE)) gradX = dE - dA;
      else if (Float.isFinite(dW)) gradX = dA - dW;

      float gradZ = 0.0f;
      if (Float.isFinite(dS) && Float.isFinite(dN)) gradZ = (dS - dN) * 0.5f;
      else if (Float.isFinite(dS)) gradZ = dS - dA;
      else if (Float.isFinite(dN)) gradZ = dA - dN;

      float vLen = Mth.sqrt(gradX * gradX + gradZ * gradZ);
      float fdx = vLen > 1.0e-3f ? (gradX / vLen) : 0.7071f;
      float fdz = vLen > 1.0e-3f ? (gradZ / vLen) : 0.7071f;

      float blend2 = (9000.0f > dB) ? Mth.clamp(0.5f * (1.0f - (dB - dA) / 96.0f), 0.0f, 0.5f) : 0.0f;
      newFlows.put(cKey, packFlowData(dA, dB, blend2));

      boolean hasLand = landChunks.contains(cKey);
      newLocks.put(cKey, packChunkMask(src1.get(cKey), fdx, fdz, dA, hasLand, false, hasLand, true));
    }

    if (hasAnyValidOceanSource) {
      for (long sKey : scannedChunks) {
        if ((existingLocked.get(sKey) & MASK_VALID) != 0L || newLocks.containsKey(sKey)) continue;
        int cx = (int) (sKey >> 32);
        int cz = (int) (sKey & 0xFFFFFFFFL);
        if (minCx > cx || cx > maxCx || minCz > cz || cz > maxCz) continue;
        boolean isLand = isStrictLandSnapshot(cx, cz, landChunks, land4m);
        newLocks.put(sKey, packChunkMask(0, 0.7071f, 0.7071f, 0.0f, false, isLand, isLand || landChunks.contains(sKey), false));
      }
    }

    Minecraft.getInstance().execute(() -> {
      boolean changed = false;
      for (var entry : newLocks.long2LongEntrySet()) {
        long k = entry.getLongKey();
        LOCKED_CHUNK_MASKS.put(k, entry.getLongValue());
        long fl = newFlows.get(k);
        if (fl != 0L) CHUNK_FLOW_PACKED.put(k, fl);
        changed = true;
      }
      if (changed) {
        dirty = true;
        saveToDisk();
        com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVolumetricHook.onFlowFieldUpdated();
      }
    });
  }

  private static boolean isStrictLandSnapshot(int cx, int cz, LongOpenHashSet landChunks, LongOpenHashSet land4m) {
    long key = packChunk(cx, cz);
    if (!landChunks.contains(key)) return false;
    if (!land4m.isEmpty()) {
      int gx0 = cx << 2;
      int gz0 = cz << 2;
      int landCells = 0;
      for (int dz = 0; 4 != dz; dz++) {
        for (int dx = 0; 4 != dx; dx++) {
          if (land4m.contains(packChunk(gx0 + dx, gz0 + dz))) landCells++;
        }
      }
      return landCells >= 13;
    }
    return true;
  }

  private static boolean isNearLandSnapshot(int cx, int cz, LongOpenHashSet landChunks) {
    for (int dz = -1; 1 >= dz; dz++) {
      for (int dx = -1; 1 >= dx; dx++) {
        if (landChunks.contains(packChunk(cx + dx, cz + dz))) return true;
      }
    }
    return false;
  }


  private static int getOrBuildWaveGridSlot(int cx, int cz) {
    int slot = ((cz & WAVE_GRID_MASK) << 6) | (cx & WAVE_GRID_MASK);
    long key = packChunk(cx, cz);
    int ep = waveGridEpoch;

    if (GRID_CHUNK_KEYS[slot] == key && GRID_SLOT_EPOCH[slot] == ep) {
      return slot;
    }

    long mask = LOCKED_CHUNK_MASKS.get(key);
    GRID_MASKS[slot] = mask;
    float d00 = sampleTravelDistAtChunk(cx, cz, -1.0f);

    if (d00 >= 0.0f) {

      GRID_D00[slot] = d00;
      GRID_D10[slot] = sampleTravelDistAtChunk(cx + 1, cz, d00);
      GRID_D01[slot] = sampleTravelDistAtChunk(cx, cz + 1, d00);
      GRID_D11[slot] = sampleTravelDistAtChunk(cx + 1, cz + 1, d00);

      long f00 = CHUNK_FLOW_PACKED.get(key);
      long f10 = CHUNK_FLOW_PACKED.get(packChunk(cx + 1, cz));
      long f01 = CHUNK_FLOW_PACKED.get(packChunk(cx, cz + 1));
      long f11 = CHUNK_FLOW_PACKED.get(packChunk(cx + 1, cz + 1));

      GRID_B00[slot] = unpackFlowBlend(f00);
      GRID_B10[slot] = unpackFlowBlend(f10);
      GRID_B01[slot] = unpackFlowBlend(f01);
      GRID_B11[slot] = unpackFlowBlend(f11);

      float s00 = unpackFlowD2(f00);
      float fb = (s00 >= 0.0f) ? s00 : d00;
      float s10 = unpackFlowD2(f10);
      float s01 = unpackFlowD2(f01);
      float s11 = unpackFlowD2(f11);

      GRID_S00[slot] = (s00 >= 0.0f) ? s00 : fb;
      GRID_S10[slot] = (s10 >= 0.0f) ? s10 : fb;
      GRID_S01[slot] = (s01 >= 0.0f) ? s01 : fb;
      GRID_S11[slot] = (s11 >= 0.0f) ? s11 : fb;

    } else {
      GRID_D00[slot] = -1.0f;
    }

    float bx = (cx << 4) + 8.0f;
    float bz = (cz << 4) + 8.0f;

    GRID_LAND_D00[slot] = sampleSmoothLandmassDist(bx, bz);
    GRID_LAND_D10[slot] = sampleSmoothLandmassDist(bx + 16.0f, bz);
    GRID_LAND_D01[slot] = sampleSmoothLandmassDist(bx, bz + 16.0f);
    GRID_LAND_D11[slot] = sampleSmoothLandmassDist(bx + 16.0f, bz + 16.0f);

    GRID_CHUNK_KEYS[slot] = key;
    GRID_SLOT_EPOCH[slot] = ep;
    return slot;
  }

  public static float sampleFastChunkLandDist(int cx, int cz, float wx, float wz) {
    float fx = (wx - 8.0f) * 0.0625f;
    float fz = (wz - 8.0f) * 0.0625f;
    int cx0 = Mth.floor(fx);
    int cz0 = Mth.floor(fz);
    int slot = getOrBuildWaveGridSlot(cx0, cz0);
    float d00 = GRID_LAND_D00[slot];
    if (d00 >= 32.0f && GRID_LAND_D10[slot] >= 32.0f && GRID_LAND_D01[slot] >= 32.0f && GRID_LAND_D11[slot] >= 32.0f) {
      return 32.0f;
    }
    float tx = fx - cx0;
    float tz = fz - cz0;
    float top = d00 + (GRID_LAND_D10[slot] - d00) * tx;
    float bot = GRID_LAND_D01[slot] + (GRID_LAND_D11[slot] - GRID_LAND_D01[slot]) * tx;
    return top + (bot - top) * tz;
  }



}

