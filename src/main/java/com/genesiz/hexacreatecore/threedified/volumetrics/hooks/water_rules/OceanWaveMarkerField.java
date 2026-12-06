package com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.fml.loading.FMLPaths;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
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

  private static volatile int waveGridEpoch = 1;
  private static final int[] GRID_SLOT_EPOCH = new int[WAVE_GRID_SIZE];

  private static final int LAND_CACHE_SIZE = 16384;
  private static final int LAND_CACHE_MASK = 16383;
  private static final long[] LAND_CACHE_KEYS = new long[LAND_CACHE_SIZE];
  private static final float[] LAND_CACHE_VALS = new float[LAND_CACHE_SIZE];
  private static final int[] LAND_CACHE_EPOCH = new int[LAND_CACHE_SIZE];
  private static volatile int landCacheEpoch = 1;
  private static final int LAND_CACHE_DIM = 256;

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
    private static final int STATE_REGISTERED   = 1 << 28;
    private static final int STATE_ID_MASK      = 0x0FFFFFFF;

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
    public boolean isRegistered()       { return (state & STATE_REGISTERED) != 0; }

    public void setRegistered(boolean registered) {
      state = registered ? (state | STATE_REGISTERED) : (state & ~STATE_REGISTERED);
    }

    public void setValidOceanMarker(boolean valid) {
      state = valid ? (state | STATE_VALID_OCEAN) : (state & ~STATE_VALID_OCEAN);
    }

    public int getResolvedSourceMarkerId() {
      if ((state & STATE_HAS_RESOLVED) == 0) return -1;
      int rawId = state & STATE_ID_MASK;
      return ((rawId & (1 << 27)) != 0) ? (rawId | ~STATE_ID_MASK) : rawId;
    }

    public void setResolvedSourceMarkerId(int sourceId) {
      if (sourceId == -1) state &= ~(STATE_HAS_RESOLVED | STATE_ID_MASK);
      else state = (state & ~STATE_ID_MASK) | STATE_HAS_RESOLVED | (sourceId & STATE_ID_MASK);
    }
  }

  private static final Int2ObjectOpenHashMap<OceanMarker> MARKERS = new Int2ObjectOpenHashMap<>(128);
  private static final Long2ObjectOpenHashMap<OceanMarker> MARKERS_BY_GRID = new Long2ObjectOpenHashMap<>(128);
  private static final ArrayDeque<OceanMarker> MARKER_REG_QUEUE = new ArrayDeque<>(64);
  private static volatile boolean markerRegInFlight = false;
  private static final int[] NEIGHBOR_8_GX = { -1, 0, 1, -1, 1, -1, 0, 1 };
  private static final int[] NEIGHBOR_8_GZ = { -1, -1, -1, 0, 0, 1, 1, 1 };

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
    CHUNK_FLOW_PACKED.defaultReturnValue(0L);

    for (int idx = 0; 512 != idx; idx++) {
      double rad = (idx * (Math.PI * 2.0)) / 512.0;
      COS_LUT[idx] = (float) Math.cos(rad);
      SIN_LUT[idx] = (float) Math.sin(rad);
    }

    int count = 0;
    for (int dz = -7; 7 >= dz; dz++) {
      for (int dx = -7; 7 >= dx; dx++) {
        int distSq = dx * dx + dz * dz;
        if (distSq > 0 && 64 > distSq) count++;
      }
    }
    int[] packed = new int[count];
    int writeIdx = 0;
    for (int dz = -7; 7 >= dz; dz++) {
      for (int dx = -7; 7 >= dx; dx++) {
        int distSq = dx * dx + dz * dz;
        if (distSq > 0 && 64 > distSq) {
          packed[writeIdx++] = (distSq << 16) | ((dz & 0xFF) << 8) | (dx & 0xFF);
        }
      }
    }
    java.util.Arrays.sort(packed);
    SPIRAL_4M_DX = new byte[count];
    SPIRAL_4M_DZ = new byte[count];
    SPIRAL_4M_DIST = new float[count];
    for (int idx = 0; count != idx; idx++) {
      SPIRAL_4M_DX[idx] = (byte) (packed[idx] & 0xFF);
      SPIRAL_4M_DZ[idx] = (byte) ((packed[idx] >>> 8) & 0xFF);
      SPIRAL_4M_DIST[idx] = Mth.sqrt(packed[idx] >>> 16) * 4.0f;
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
    java.util.concurrent.Executors.newSingleThreadExecutor(runnable -> {
      Thread thread = new Thread(runnable, "HexaCreate-WaveFlowSolver");
      thread.setDaemon(true);
      return thread;
    });
  private static volatile boolean saveInFlight = false;

  public static int getOriginX() { return originX; }
  public static int getOriginZ() { return originZ; }

  private OceanWaveMarkerField() {}

  public static long packChunk(int chunkX, int chunkZ) {
    return (((long) chunkX) << 32) ^ (chunkZ & 0xFFFFFFFFL);
  }

  private static final long FLOW_VALID_BIT = 1L << 63;

  private static long packFlowData(float dist1, float dist2, float blend) {
    int quant1 = Mth.clamp(Math.round(dist1 * 4.0f), 0, 65534);
    int quant2 = (0.0f > dist2 || dist2 >= 16383.0f) ? 65535 : Mth.clamp(Math.round(dist2 * 4.0f), 0, 65534);
    int quantBlend = Mth.clamp(Math.round(blend * 255.0f), 0, 255);
    return FLOW_VALID_BIT | (quant1 & 0xFFFFL) | ((quant2 & 0xFFFFL) << 16) | ((quantBlend & 0xFFL) << 32);
  }

  private static float unpackFlowD1(long packed)    { return (packed & FLOW_VALID_BIT) != 0L ? ((packed & 0xFFFFL) * 0.25f) : -1.0f; }
  private static float unpackFlowD2(long packed)    { int quant = (int) ((packed >>> 16) & 0xFFFFL); return ((packed & FLOW_VALID_BIT) != 0L && quant != 65535) ? (quant * 0.25f) : -1.0f; }
  private static float unpackFlowBlend(long packed) { return (packed & FLOW_VALID_BIT) != 0L ? (((packed >>> 32) & 0xFFL) * (1.0f / 255.0f)) : 0.0f; }

  public static void onWorldChanged(ClientLevel level) {
    if (dirty && activeCacheFile != null) saveToDisk();
    MARKERS.clear();
    MARKERS_BY_GRID.clear();
    MARKER_REG_QUEUE.clear();
    markerRegInFlight = false;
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

    if (!hasOrigin || MARKERS.isEmpty()) {
      initializeOriginAndInitialGrid(level);
    } else {
      BlockPos spawn = level.getSharedSpawnPos();
      populateGridInRadius(level, spawn.getX(), spawn.getZ(), 1200);
      queueMarkerAnd8Neighbors(level, spawn.getX(), spawn.getZ());
      scheduleAsyncFlowGraphSolve(level, spawn.getX() >> 4, spawn.getZ() >> 4);
    }
  }

  public static int regenerateMarkers(ClientLevel level) {
    MARKERS.clear();
    MARKERS_BY_GRID.clear();
    MARKER_REG_QUEUE.clear();
    markerRegInFlight = false;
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
      queueMarkerAnd8Neighbors(level, centerX, centerZ);

      int scanRadius = Math.min(12, Math.max(6, mc.options.getEffectiveRenderDistance()));
      for (int dz = -scanRadius; scanRadius >= dz; dz++) {
        for (int dx = -scanRadius; scanRadius >= dx; dx++) {
          int chunkX = centerCx + dx;
          int chunkZ = centerCz + dz;
          if (level.hasChunk(chunkX, chunkZ)) {
            scanAndLockChunkInternal(level, level.getChunk(chunkX, chunkZ), false);
          }
        }
      }

      scheduleAsyncFlowGraphSolve(level, centerCx, centerCz);
      com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVolumetricHook.onFlowFieldUpdated();
    }
    return MARKERS.size();
  }
  private static void initializeOriginAndInitialGrid(ClientLevel level) {
    long seed = Mth.getSeed(0, 1337, 0) ^ activeWorldSeed;
    double angle = (((seed >>> 8) & 0xFFFF) / 65535.0) * (Math.PI * 2.0);
    double radius = Math.sqrt(((seed >>> 24) & 0xFFFF) / 65535.0) * 200.0;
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

    for (int gz = minGz; maxGz >= gz; gz++) {
      for (int gx = minGx; maxGx >= gx; gx++) {
        long gridKey = packChunk(gx, gz);
        if (EVALUATED_GRID_CELLS.contains(gridKey)) continue;
        EVALUATED_GRID_CELLS.add(gridKey);

        int markerX = originX + gx * MARKER_SPACING;
        int markerZ = originZ + gz * MARKER_SPACING;
        long markerHash = Mth.getSeed(gx, 0, gz) ^ activeWorldSeed;
        int markerId = (int) (markerHash ^ (markerHash >>> 32));
        if (markerId == 0) markerId = 1;
        while (MARKERS.containsKey(markerId)) markerId++;

        OceanMarker marker = new OceanMarker(markerId, markerX, markerZ, false);
        MARKERS.put(markerId, marker);
        MARKERS_BY_GRID.put(gridKey, marker);
        dirty = true;
      }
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
      String serverIp = mc.getCurrentServer().ip;
      long hash = 1125899906842597L;
      for (int idx = 0; serverIp.length() != idx; idx++) hash = 31L * hash + serverIp.charAt(idx);
      return hash;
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
    queueMarkerAnd8Neighbors(level, centerX, centerZ);
    drainMarkerRegistrationQueue(level);
    tickPregeneration(level);

    boolean registrationSettled = MARKER_REG_QUEUE.isEmpty() && !markerRegInFlight;
    if (flowGraphDirty && registrationSettled && !pregenActive && !flowSolveInFlight) {
      long nowMs = System.currentTimeMillis();
      if ((nowMs - lastFlowGraphSolveMs) > 350L) {
        lastFlowGraphSolveMs = nowMs;
        flowGraphDirty = false;
        scheduleAsyncFlowGraphSolve(level, centerCx, centerCz);
      }
    }
  }

  private static void queueMarkerAnd8Neighbors(ClientLevel level, int playerX, int playerZ) {
    if (level == null || MARKERS.isEmpty()) return;
    int centerGx = Math.round((float) (playerX - originX) / MARKER_SPACING);
    int centerGz = Math.round((float) (playerZ - originZ) / MARKER_SPACING);

    OceanMarker centerMarker = MARKERS_BY_GRID.get(packChunk(centerGx, centerGz));
    if (centerMarker != null && !centerMarker.isRegistered() && !MARKER_REG_QUEUE.contains(centerMarker)) {
      MARKER_REG_QUEUE.addFirst(centerMarker);
    }
    for (int dir = 0; 8 != dir; dir++) {
      OceanMarker neighbor = MARKERS_BY_GRID.get(packChunk(centerGx + NEIGHBOR_8_GX[dir], centerGz + NEIGHBOR_8_GZ[dir]));
      if (neighbor != null && !neighbor.isRegistered() && !MARKER_REG_QUEUE.contains(neighbor)) {
        MARKER_REG_QUEUE.addLast(neighbor);
      }
    }
  }

  private static void drainMarkerRegistrationQueue(ClientLevel level) {
    if (MARKER_REG_QUEUE.isEmpty() || markerRegInFlight || level == null) return;
    Minecraft mc = Minecraft.getInstance();
    var server = mc.getSingleplayerServer();
    if (server == null) return;
    ServerLevel serverLevel = server.getLevel(level.dimension());
    if (serverLevel == null) return;

    ArrayList<OceanMarker> batch = new ArrayList<>(4);
    while (4 > batch.size() && !MARKER_REG_QUEUE.isEmpty()) {
      OceanMarker next = MARKER_REG_QUEUE.pollFirst();
      if (next != null && !next.isRegistered() && MARKERS.containsKey(next.id)) {
        batch.add(next);
      }
    }
    if (batch.isEmpty()) return;

    markerRegInFlight = true;
    server.execute(() -> {
      try {
        int newlyRegisteredCount = 0;
        for (OceanMarker target : batch) {
          if (target.isRegistered() || !MARKERS.containsKey(target.id)) continue;
          int chunkX = target.x >> 4;
          int chunkZ = target.z >> 4;
          serverLevel.setChunkForced(chunkX, chunkZ, true);
          try {
            var chunkAccess = serverLevel.getChunkSource().getChunk(chunkX, chunkZ, ChunkStatus.FULL, true);
            if (chunkAccess instanceof LevelChunk fullChunk) {
              registerSingleMarkerFromServerChunk(serverLevel, fullChunk, target);
              newlyRegisteredCount++;
            }
          } finally {
            serverLevel.setChunkForced(chunkX, chunkZ, false);
          }
        }
        if (newlyRegisteredCount > 0) {
          flowGraphDirty = true;
          dirty = true;
        }
      } finally {
        markerRegInFlight = false;
      }
    });
  }


  private static boolean registerSingleMarkerFromServerChunk(ServerLevel serverLevel, LevelChunk chunk, OceanMarker marker) {
    int chunkX = chunk.getPos().x;
    int chunkZ = chunk.getPos().z;
    long chunkKey = packChunk(chunkX, chunkZ);
    int seaLevel = serverLevel.getSeaLevel();
    int baseX = chunkX << 4;
    int baseZ = chunkZ << 4;
    int dryLandCount = 0;
    BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();

    for (int localZ = 0; 16 != localZ; localZ += 2) {
      for (int localX = 0; 16 != localX; localX += 2) {
        int topY = Math.max(seaLevel + 4, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, localX, localZ));
        boolean hasWater = false;
        for (int worldY = topY; worldY >= seaLevel - 8; worldY--) {
          probe.set(baseX + localX, worldY, baseZ + localZ);
          var state = chunk.getBlockState(probe);
          if (state.isAir()) continue;
          if (state.getFluidState().is(FluidTags.WATER)) {
            hasWater = true;
            break;
          }
          if (state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS)) continue;
          break;
        }
        if (!hasWater) dryLandCount++;
      }
    }

    synchronized (SCANNED_CHUNKS) {
      SCANNED_CHUNKS.add(chunkKey);
    }
    var biome = serverLevel.getBiome(new BlockPos(marker.x, seaLevel - 1, marker.z));
    boolean isOceanBiome = biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_DEEP_OCEAN);
    boolean isValid = 4 > dryLandCount && isOceanBiome;
    if (!isValid) {
      synchronized (LANDMASS_CORE_CHUNKS) {
        LANDMASS_CORE_CHUNKS.add(chunkKey);
      }
    }

    marker.setValidOceanMarker(isValid);
    marker.setResolvedSourceMarkerId(isValid ? marker.id : -1);
    marker.setRegistered(true);
    return isValid;
  }

  public static int addDynamicMarker(int worldX, int worldZ) {
    int markerId = nextDynamicId--;
    OceanMarker marker = new OceanMarker(markerId, worldX, worldZ, true);
    marker.setValidOceanMarker(true);
    marker.setRegistered(true);
    marker.setResolvedSourceMarkerId(markerId);
    MARKERS.put(markerId, marker);
    Minecraft mc = Minecraft.getInstance();
    if (mc.level != null) resolveMarkerFlowGraph(mc.level);
    dirty = true;
    return markerId;
  }

  public static void removeMarker(int markerId) {
    OceanMarker removed = MARKERS.remove(markerId);
    if (removed == null) return;
    if (!removed.isDynamic()) {
      int gx = Math.floorDiv(removed.x - originX, MARKER_SPACING);
      int gz = Math.floorDiv(removed.z - originZ, MARKER_SPACING);
      MARKERS_BY_GRID.remove(packChunk(gx, gz));
    }
    var iter = LOCKED_CHUNK_MASKS.long2LongEntrySet().fastIterator();
    while (iter.hasNext()) {
      if (unpackMarkerId(iter.next().getLongValue()) == markerId) iter.remove();
    }
    Minecraft mc = Minecraft.getInstance();
    if (mc.level != null) resolveMarkerFlowGraph(mc.level);
    dirty = true;
  }

  private static void saveToDisk() {
    final Path file = activeCacheFile;
    if (file == null || saveInFlight) return;
    saveInFlight = true;
    dirty = false;

    final boolean snapHasOrigin = hasOrigin;
    final int snapOriginX = originX;
    final int snapOriginZ = originZ;

    final int markerCount = MARKERS.size();
    final int[] markerIds = new int[markerCount];
    final int[] markerXs = new int[markerCount];
    final int[] markerZs = new int[markerCount];
    final byte[] markerFlags = new byte[markerCount];
    int idx = 0;
    for (OceanMarker marker : MARKERS.values()) {
      markerIds[idx] = marker.id;
      markerXs[idx] = marker.x;
      markerZs[idx] = marker.z;
      markerFlags[idx] = (byte) ((marker.isDynamic() ? 1 : 0)
        | (marker.isValidOceanMarker() ? 2 : 0)
        | (marker.isRegistered() ? 4 : 0));
      idx++;
    }

    final long[] snapCells = EVALUATED_GRID_CELLS.toLongArray();
    final int chunkCount = LOCKED_CHUNK_MASKS.size();
    final long[] chunkKeys = new long[chunkCount];
    final long[] chunkMasks = new long[chunkCount];
    final long[] chunkFlows = new long[chunkCount];
    int chunkIdx = 0;
    for (var entry : LOCKED_CHUNK_MASKS.long2LongEntrySet()) {
      long key = entry.getLongKey();
      chunkKeys[chunkIdx] = key;
      chunkMasks[chunkIdx] = entry.getLongValue();
      chunkFlows[chunkIdx] = CHUNK_FLOW_PACKED.get(key);
      chunkIdx++;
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
          out.writeInt(markerCount);
          for (int i = 0; markerCount != i; i++) {
            out.writeInt(markerIds[i]);
            out.writeInt(markerXs[i]);
            out.writeInt(markerZs[i]);
            out.writeByte(markerFlags[i]);
          }
          out.writeInt(snapCells.length);
          for (int i = 0; snapCells.length != i; i++) out.writeLong(snapCells[i]);
          out.writeInt(chunkCount);
          for (int i = 0; chunkCount != i; i++) {
            out.writeLong(chunkKeys[i]);
            out.writeLong(chunkMasks[i]);
            out.writeLong(chunkFlows[i]);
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
        int wx = in.readInt();
        int wz = in.readInt();
        boolean dyn;
        boolean valid = false;
        boolean registered = false;
        if (magic == 0x48435735) {
          int flags = in.readUnsignedByte();
          dyn = (flags & 1) != 0;
          valid = (flags & 2) != 0;
          registered = (flags & 4) != 0 || valid;
        } else {
          dyn = in.readBoolean();
          if (magic == 0x48435734) {
            valid = in.readBoolean();
            registered = valid;
          }
        }
        OceanMarker marker = new OceanMarker(id, wx, wz, dyn);
        marker.setValidOceanMarker(valid);
        marker.setRegistered(registered);
        if (valid) marker.setResolvedSourceMarkerId(id);
        MARKERS.put(id, marker);
        if (!dyn && hasOrigin) {
          int gx = Math.floorDiv(wx - originX, MARKER_SPACING);
          int gz = Math.floorDiv(wz - originZ, MARKER_SPACING);
          MARKERS_BY_GRID.put(packChunk(gx, gz), marker);
        }
        if (dyn && nextDynamicId >= id) nextDynamicId = id - 1;
      }
      int cellCount = in.readInt();
      for (int i = 0; cellCount != i; i++) EVALUATED_GRID_CELLS.add(in.readLong());
      int chunkCount = in.readInt();
      for (int i = 0; chunkCount != i; i++) {
        long key = in.readLong();
        long mask = in.readLong();
        if (magic == 0x48435735) {
          long flow = in.readLong();
          if (flow != 0L) CHUNK_FLOW_PACKED.put(key, flow);
        } else if (magic == 0x48435734) {
          float dist1 = in.readFloat();
          float dist2 = in.readFloat();
          float blend = in.readFloat();
          if (dist1 >= 0.0f) CHUNK_FLOW_PACKED.put(key, packFlowData(dist1, dist2, blend));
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

  public static void stampLandmassBlock(int worldX, int worldZ) {
    int cellX = worldX >> 2;
    int cellZ = worldZ >> 2;
    boolean added;
    synchronized (LANDMASS_CELLS_4M) {
      added = LANDMASS_CELLS_4M.add(packChunk(cellX, cellZ));
    }
    if (added) {
      landCacheEpoch++;
      invalidateFastWaveGrid();
    }
  }


  public static float sampleSmoothLandmassDist(float worldX, float worldZ) {
    if (LANDMASS_CELLS_4M.isEmpty()) return 64.0f;
    float fracX = worldX * 0.25f - 0.5f;
    float fracZ = worldZ * 0.25f - 0.5f;
    int cellX0 = Mth.floor(fracX);
    int cellZ0 = Mth.floor(fracZ);
    float lerpX = fracX - cellX0;
    float lerpZ = fracZ - cellZ0;

    float d00 = getOrComputeCellDist4m(cellX0, cellZ0);
    float d10 = getOrComputeCellDist4m(cellX0 + 1, cellZ0);
    float d01 = getOrComputeCellDist4m(cellX0, cellZ0 + 1);
    float d11 = getOrComputeCellDist4m(cellX0 + 1, cellZ0 + 1);
    return Mth.lerp(lerpZ, Mth.lerp(lerpX, d00, d10), Mth.lerp(lerpX, d01, d11));
  }

  private static float getOrComputeCellDist4m(int cellX, int cellZ) {
    long key = packChunk(cellX, cellZ);
    int slot = ((cellX * 73856093) ^ (cellZ * 19349663)) & LAND_CACHE_MASK;
    int epoch = landCacheEpoch;
    if (LAND_CACHE_KEYS[slot] == key && LAND_CACHE_EPOCH[slot] == epoch) {
      return LAND_CACHE_VALS[slot];
    }

    boolean isLandCell;
    synchronized (LANDMASS_CELLS_4M) {
      isLandCell = LANDMASS_CELLS_4M.contains(key);
    }
    if (isLandCell) {
      LAND_CACHE_VALS[slot] = 0.0f;
      LAND_CACHE_KEYS[slot] = key;
      LAND_CACHE_EPOCH[slot] = epoch;
      return 0.0f;
    }

    float distBlocks = 32.0f;
    byte[] lutX = SPIRAL_4M_DX;
    byte[] lutZ = SPIRAL_4M_DZ;
    synchronized (LANDMASS_CELLS_4M) {
      for (int idx = 0, len = lutX.length; idx != len; idx++) {
        if (LANDMASS_CELLS_4M.contains(packChunk(cellX + lutX[idx], cellZ + lutZ[idx]))) {
          distBlocks = SPIRAL_4M_DIST[idx];
          break;
        }
      }
    }

    LAND_CACHE_VALS[slot] = distBlocks;
    LAND_CACHE_KEYS[slot] = key;
    LAND_CACHE_EPOCH[slot] = epoch;
    return distBlocks;
  }


  public static OceanMarker getMarker(int markerId) {
    return MARKERS.get(markerId);
  }
  private static float evalChunkFlowWave(int chunkX, int chunkZ, float worldX, float worldZ, float timeScaled) {
    long mask = LOCKED_CHUNK_MASKS.get(packChunk(chunkX, chunkZ));
    if ((mask & MASK_VALID) == 0L || (mask & MASK_OCEAN_REACHABLE) == 0L) {
      float fallbackPhase = ((worldX * 0.7071f + worldZ * 0.7071f) * 0.25f - timeScaled * 1.15f) * RAD_TO_LUT;
      return SIN_LUT[((int) fallbackPhase) & 511] * 1.60f + 0.28f;
    }

    float dirX = unpackDirX(mask);
    float dirZ = unpackDirZ(mask);
    float baseDist = unpackDist(mask);

    float localX = worldX - ((chunkX << 4) + 8.0f);
    float localZ = worldZ - ((chunkZ << 4) + 8.0f);
    float alongDist = localX * dirX + localZ * dirZ;
    float perpDist = -localX * dirZ + localZ * dirX;

    float travelDist = baseDist + alongDist;
    float angle1 = (perpDist * 0.045f + travelDist * 0.02f) * RAD_TO_LUT;
    float angle2 = (perpDist * 0.028f - travelDist * 0.015f) * RAD_TO_LUT;
    float organicWarp = SIN_LUT[((int) angle1) & 511] * 1.35f + COS_LUT[((int) angle2) & 511] * 0.90f;
    float phase = ((travelDist + organicWarp) * 0.25f - timeScaled * 1.15f) * RAD_TO_LUT;
    return SIN_LUT[((int) phase) & 511] * 1.60f + 0.28f;
  }

  private static float evalWaveFromTravelDist(float travelDist, float worldX, float worldZ, float timeScaled) {
    float angle1 = (worldX * 0.032f + worldZ * 0.028f + travelDist * 0.018f) * RAD_TO_LUT;
    float angle2 = (worldX * 0.024f - worldZ * 0.035f - travelDist * 0.014f) * RAD_TO_LUT;
    float organicWarp = SIN_LUT[((int) angle1) & 511] * 1.35f + COS_LUT[((int) angle2) & 511] * 0.90f;
    float phase = ((travelDist + organicWarp) * 0.25f - timeScaled * 1.15f) * RAD_TO_LUT;
    return SIN_LUT[((int) phase) & 511] * 1.60f + 0.28f;
  }

  public static boolean evaluateChunkDeltas16x16(int chunkX, int chunkZ, float timeScaled, float waveAmp, byte[] outDeltas) {
    int slot = getOrBuildWaveGridSlot(chunkX, chunkZ);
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

    float b00 = GRID_B00[slot], b10 = GRID_B10[slot], b01 = GRID_B01[slot], b11 = GRID_B11[slot];
    boolean hasBlend = (b00 > 0.01f || b10 > 0.01f || b01 > 0.01f || b11 > 0.01f);

    int baseX = chunkX << 4;
    int baseZ = chunkZ << 4;
    float timeShift = timeScaled * 1.15f;

    for (int localZ = 0; 16 != localZ; localZ++) {
      float fracZ = (localZ - 7.5f) * 0.0625f;
      int rowSlot = slot;
      float lerpZ = fracZ;
      if (0.0f > fracZ) {
        rowSlot = getOrBuildWaveGridSlot(chunkX, chunkZ - 1);
        lerpZ = fracZ + 1.0f;
      }
      float worldZ = baseZ + localZ + 0.5f;
      int rowBase = localZ << 4;

      for (int localX = 0; 16 != localX; localX++) {
        float fracX = (localX - 7.5f) * 0.0625f;
        int cellSlot = rowSlot;
        float lerpX = fracX;
        if (0.0f > fracX) {
          cellSlot = getOrBuildWaveGridSlot(chunkX - 1, (0.0f > fracZ) ? (chunkZ - 1) : chunkZ);
          lerpX = fracX + 1.0f;
        }
        float cellD00 = GRID_D00[cellSlot];
        if (0.0f > cellD00) return false;

        float dTop = cellD00 + (GRID_D10[cellSlot] - cellD00) * lerpX;
        float dBot = GRID_D01[cellSlot] + (GRID_D11[cellSlot] - GRID_D01[cellSlot]) * lerpX;
        float travel = dTop + (dBot - dTop) * lerpZ;

        if (hasBlend) {
          float cellB00 = GRID_B00[cellSlot];
          float bTop = cellB00 + (GRID_B10[cellSlot] - cellB00) * lerpX;
          float bBot = GRID_B01[cellSlot] + (GRID_B11[cellSlot] - GRID_B01[cellSlot]) * lerpX;
          float blend2 = bTop + (bBot - bTop) * lerpZ;
          if (blend2 > 0.01f) {
            float cellS00 = GRID_S00[cellSlot];
            float sTop = cellS00 + (GRID_S10[cellSlot] - cellS00) * lerpX;
            float sBot = GRID_S01[cellSlot] + (GRID_S11[cellSlot] - GRID_S01[cellSlot]) * lerpX;
            float travel2 = sTop + (sBot - sTop) * lerpZ;
            float smoothFactor = Mth.clamp(0.5f + 0.5f * (travel2 - travel) * 0.035714287f, 0.0f, 1.0f);
            travel = Mth.lerp(smoothFactor, travel2, travel) - 28.0f * smoothFactor * (1.0f - smoothFactor);
          }
        }

        float worldX = baseX + localX + 0.5f;
        float angle1 = (worldX * 0.032f + worldZ * 0.028f + travel * 0.018f) * RAD_TO_LUT;
        float angle2 = (worldX * 0.024f - worldZ * 0.035f - travel * 0.014f) * RAD_TO_LUT;
        float warp = SIN_LUT[((int) angle1) & 511] * 1.35f + COS_LUT[((int) angle2) & 511] * 0.90f;
        float phase = ((travel + warp) * 0.25f - timeShift) * RAD_TO_LUT;
        float height = (SIN_LUT[((int) phase) & 511] * 1.60f + 0.28f) * waveAmp;
        outDeltas[rowBase + localX] = (byte) ((height > 1.35f) ? 2 : ((height > 0.58f) ? 1 : ((-0.58f > height) ? -1 : 0)));
      }
    }
    return true;
  }

  public static float evaluateOpenOceanMarkerField(int chunkX, int chunkZ, float worldX, float worldZ, float timeScaled) {
    float fracX = (worldX - 8.0f) * 0.0625f;
    float fracZ = (worldZ - 8.0f) * 0.0625f;
    int chunkX0 = (int) fracX;
    if (fracX < chunkX0) chunkX0--;
    int chunkZ0 = (int) fracZ;
    if (fracZ < chunkZ0) chunkZ0--;

    int slot = ((chunkZ0 & WAVE_GRID_MASK) << 6) | (chunkX0 & WAVE_GRID_MASK);
    long key = packChunk(chunkX0, chunkZ0);
    if (GRID_CHUNK_KEYS[slot] != key || GRID_SLOT_EPOCH[slot] != waveGridEpoch) {
      slot = getOrBuildWaveGridSlot(chunkX0, chunkZ0);
    }

    float d00 = GRID_D00[slot];
    if (0.0f > d00) {
      return evalChunkFlowWave(chunkX, chunkZ, worldX, worldZ, timeScaled);
    }

    float lerpX = fracX - chunkX0;
    float lerpZ = fracZ - chunkZ0;

    float dTop = d00 + (GRID_D10[slot] - d00) * lerpX;
    float dBot = GRID_D01[slot] + (GRID_D11[slot] - GRID_D01[slot]) * lerpX;
    float travel1 = dTop + (dBot - dTop) * lerpZ;

    float b00 = GRID_B00[slot];
    if (b00 > 0.01f || GRID_B10[slot] > 0.01f || GRID_B01[slot] > 0.01f || GRID_B11[slot] > 0.01f) {
      float bTop = b00 + (GRID_B10[slot] - b00) * lerpX;
      float bBot = GRID_B01[slot] + (GRID_B11[slot] - GRID_B01[slot]) * lerpX;
      float blend2 = bTop + (bBot - bTop) * lerpZ;
      if (blend2 > 0.01f) {
        float s00 = GRID_S00[slot];
        float sTop = s00 + (GRID_S10[slot] - s00) * lerpX;
        float sBot = GRID_S01[slot] + (GRID_S11[slot] - GRID_S01[slot]) * lerpX;
        float travel2 = sTop + (sBot - sTop) * lerpZ;
        float smoothFactor = Mth.clamp(0.5f + 0.5f * (travel2 - travel1) * 0.035714287f, 0.0f, 1.0f);
        travel1 = Mth.lerp(smoothFactor, travel2, travel1) - 28.0f * smoothFactor * (1.0f - smoothFactor);
      }
    }

    return evalWaveFromTravelDist(travel1, worldX, worldZ, timeScaled);
  }
  public static float evaluateOceanOrCoastHeightFast(
    int chunkX, int chunkZ, float worldX, float worldZ, float contourPhase, int waterDepth, float timeScaled, float waveAmp
  ) {
    float ringWave = evaluateOpenOceanMarkerField(chunkX, chunkZ, worldX, worldZ, timeScaled);
    float landDist = (0.0f > contourPhase)
      ? (contourPhase * (1.0f / 0.78f))
      : sampleFastChunkLandDist(chunkX, chunkZ, worldX, worldZ);

    if (landDist >= LANDMASS_BUFFER_BLOCKS) {
      return ringWave * waveAmp;
    }

    float normDist = Mth.clamp(landDist * INV_LANDMASS_BUFFER, 0.0f, 1.0f);
    float orangeBlend = normDist * normDist * (3.0f - 2.0f * normDist);

    float shorePhase = ((20.0f - landDist) * 0.42f - timeScaled * 1.15f) * RAD_TO_LUT;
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
    double angle = Math.atan2(dirZ, dirX);
    if (0.0 > angle) angle += Math.PI * 2.0;
    int angleIdx = ((int) Math.round((angle * 512.0) / (Math.PI * 2.0))) & 511;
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
  public static long getChunkMask(int chunkX, int chunkZ) { return LOCKED_CHUNK_MASKS.get(packChunk(chunkX, chunkZ)); }

  public static boolean isOceanReachableChunk(int chunkX, int chunkZ) {
    long mask = LOCKED_CHUNK_MASKS.get(packChunk(chunkX, chunkZ));
    return (mask & MASK_VALID) != 0L && (mask & MASK_OCEAN_REACHABLE) != 0L;
  }

  public static boolean isPureOpenOceanChunk(int chunkX, int chunkZ) {
    long mask = LOCKED_CHUNK_MASKS.get(packChunk(chunkX, chunkZ));
    return (mask & MASK_VALID) != 0L
      && (mask & MASK_OCEAN_REACHABLE) != 0L
      && (mask & (MASK_IN_BUFFER | MASK_IS_CORE | MASK_HAS_LAND)) == 0L;
  }

  public static boolean applyCachedFieldToBrick(
    com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick brick
  ) {
    long mask = LOCKED_CHUNK_MASKS.get(packChunk(brick.bx >> 4, brick.bz >> 4));
    if ((mask & MASK_VALID) == 0L) return false;
    if ((mask & MASK_OCEAN_REACHABLE) == 0L) {
      brick.flags &= ~com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick.FLAG_OCEAN;
      return false;
    }

    int clearMask = com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick.FLAG_RIVER
      | com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick.FLAG_SWAMP
      | com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick.FLAG_CAVE
      | com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick.FLAG_NARROW;
    brick.flags = (brick.flags & ~clearMask) | com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick.FLAG_OCEAN;
    brick.shoreDirX = unpackDirX(mask);
    brick.shoreDirZ = unpackDirZ(mask);

    float landDist = sampleSmoothLandmassDist(brick.bx + 0.5f, brick.bz + 0.5f);
    if ((mask & (MASK_IN_BUFFER | MASK_IS_CORE | MASK_HAS_LAND)) == 0L && landDist >= LANDMASS_BUFFER_BLOCKS) {
      brick.exactShoreDist = 32.0f;
      brick.shoreDist = 32;
      brick.baseTidePhase = 32.0f * 0.78f;
      brick.seabedElevation = 0.0f;
      brick.basinSize = 256;
      return true;
    }

    brick.exactShoreDist = landDist;
    brick.shoreDist = (byte) Mth.clamp(Math.round(landDist), 0, 64);
    brick.baseTidePhase = landDist * 0.78f;
    brick.seabedElevation = Math.max(0.0f, 6.0f - brick.waterDepth);
    brick.basinSize = 256;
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

    for (OceanMarker marker : MARKERS.values()) {
      float dx = (marker.x + 0.5f) - fCamX;
      float dz = (marker.z + 0.5f) - fCamZ;
      if ((dx * dx + dz * dz) > 900.0f * 900.0f) continue;

      int color = marker.isDynamic()
        ? 0xE6FF55FF
        : (marker.isValidOceanMarker() ? 0xE6FFE622 : (marker.getResolvedSourceMarkerId() != -1 ? 0xE6FF8822 : 0xE6FF3333));

      float halfWidth = 0.65f;
      float x0 = dx - halfWidth, x1 = dx + halfWidth;
      float z0 = dz - halfWidth, z1 = dz + halfWidth;
      float y0 = seaY - 2.0f;
      float y1 = seaY + 96.0f;

      com.genesiz.hexacreatecore.threedified.volumetrics.renderers.UnifiedVolumetricEngine.renderColorVoxelQuad(
        vc, mat, x1, y1, z1, x1, y1, z0, x1, y0, z0, x1, y0, z1, color
      );
      com.genesiz.hexacreatecore.threedified.volumetrics.renderers.UnifiedVolumetricEngine.renderColorVoxelQuad(
        vc, mat, x0, y1, z0, x0, y1, z1, x0, y0, z1, x0, y0, z0, color
      );
      com.genesiz.hexacreatecore.threedified.volumetrics.renderers.UnifiedVolumetricEngine.renderColorVoxelQuad(
        vc, mat, x0, y1, z1, x1, y1, z1, x1, y0, z1, x0, y0, z1, color
      );
      com.genesiz.hexacreatecore.threedified.volumetrics.renderers.UnifiedVolumetricEngine.renderColorVoxelQuad(
        vc, mat, x1, y1, z0, x0, y1, z0, x0, y0, z0, x1, y0, z0, color
      );
    }

    int centerCx = Mth.floor(camX) >> 4;
    int centerCz = Mth.floor(camZ) >> 4;
    for (int dz = -10; 10 >= dz; dz++) {
      for (int dx = -10; 10 >= dx; dx++) {
        int chunkX = centerCx + dx;
        int chunkZ = centerCz + dz;
        long mask = LOCKED_CHUNK_MASKS.get(packChunk(chunkX, chunkZ));
        if ((mask & MASK_VALID) == 0L) continue;
        float bx = (chunkX << 4) + 8.0f - fCamX;
        float bz = (chunkZ << 4) + 8.0f - fCamZ;
        float y = seaY + 0.35f;
        boolean isCore = (mask & MASK_IS_CORE) != 0L;
        boolean inBuffer = (mask & MASK_IN_BUFFER) != 0L;
        int rayColor = isCore ? 0xCCFF3333 : (inBuffer ? 0xCCFF9911 : 0xCC33EEFF);
        float dirX = unpackDirX(mask);
        float dirZ = unpackDirZ(mask);
        float rayLen = 6.5f;
        float ex = bx + dirX * rayLen;
        float ez = bz + dirZ * rayLen;
        float perpX = -dirZ * 0.25f;
        float perpZ = dirX * 0.25f;
        com.genesiz.hexacreatecore.threedified.volumetrics.renderers.UnifiedVolumetricEngine.renderColorVoxelQuad(
          vc, mat, ex + perpX, y, ez + perpZ, bx + perpX, y, bz + perpZ, bx - perpX, y, bz - perpZ, ex - perpX, y, ez - perpZ, rayColor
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
    int radiusBlocks = (radiusChunks + 2) * 16 + MARKER_SPACING;
    populateGridInRadius(level, originXBlock, originZBlock, radiusBlocks);

    long maxRangeSq = (long) radiusBlocks * (long) radiusBlocks;
    for (OceanMarker marker : MARKERS.values()) {
      long dx = (long) marker.x - originXBlock;
      long dz = (long) marker.z - originZBlock;
      if ((dx * dx + dz * dz) <= maxRangeSq && !marker.isRegistered() && !MARKER_REG_QUEUE.contains(marker)) {
        MARKER_REG_QUEUE.addLast(marker);
      }
    }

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
      int chunkX = pregenCenterCx + pregenSpiralX;
      int chunkZ = pregenCenterCz + pregenSpiralZ;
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
      long key = packChunk(chunkX, chunkZ);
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
      ServerLevel serverLevel = server.getLevel(level.dimension());
      if (serverLevel != null) {
        pregenBatchInFlight = true;
        server.execute(() -> {
          try {
            long deadline = System.nanoTime() + 10_000_000L;
            for (int idx = 0; count != idx; idx++) {
              long key = coords[idx];
              scanAndLockChunk(serverLevel, serverLevel.getChunk((int) (key >> 32), (int) key));
              if (idx > 0 && System.nanoTime() > deadline) {
                for (int rem = idx + 1; count != rem; rem++) {
                  long remKey = coords[rem];
                  registerAndResolveFromCoords(serverLevel, (int) (remKey >> 32), (int) remKey, false);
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
      for (int idx = 0; count != idx; idx++) {
        long key = coords[idx];
        int chunkX = (int) (key >> 32);
        int chunkZ = (int) key;
        if (level.hasChunk(chunkX, chunkZ)) scanAndLockChunk(level, level.getChunk(chunkX, chunkZ));
        else registerAndResolveFromCoords(level, chunkX, chunkZ, false);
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
    int chunkX = chunk.getPos().x;
    int chunkZ = chunk.getPos().z;
    long key = packChunk(chunkX, chunkZ);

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

    long res = registerAndResolveFromCoords(level, chunkX, chunkZ, hasLandOrShallow);
    if ((res & MASK_VALID) == 0L) {
      flowGraphDirty = true;
      if (!pregenActive && !flowSolveInFlight) {
        long nowMs = System.currentTimeMillis();
        if ((nowMs - lastFlowGraphSolveMs) > 120L) {
          lastFlowGraphSolveMs = nowMs;
          flowGraphDirty = false;
          scheduleAsyncFlowGraphSolve(level, chunkX, chunkZ);
        }
      }
    }
    return res;
  }

  private static void scanAndLockChunk(Level anyLevel, LevelChunk chunk) {
    scanAndLockChunkInternal(anyLevel, chunk, true);
  }

  private static void scanAndLockChunkInternal(Level anyLevel, LevelChunk chunk, boolean triggerSolve) {
    int chunkX = chunk.getPos().x;
    int chunkZ = chunk.getPos().z;
    int baseX = chunkX << 4;
    int baseZ = chunkZ << 4;
    int seaLevel = anyLevel.getSeaLevel();
    int minBuild = anyLevel.getMinBuildHeight() + 1;
    int dryLandBlocks = 0;
    BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();

    for (int localZ = 0; 16 != localZ; localZ++) {
      int worldZ = baseZ + localZ;
      for (int localX = 0; 16 != localX; localX++) {
        int worldX = baseX + localX;
        int topY = Math.max(seaLevel + 4, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, localX, localZ));
        int minScanY = Math.max(minBuild, Math.min(seaLevel - 16, topY - 40));
        boolean foundWater = false;

        for (int worldY = topY; worldY >= minScanY; worldY--) {
          probe.set(worldX, worldY, worldZ);
          var state = chunk.getBlockState(probe);
          if (state.isAir()) continue;
          if (state.getFluidState().is(FluidTags.WATER)) {
            if (state.getFluidState().isSource()) foundWater = true;
            break;
          }
          if (state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS)) continue;
          break;
        }

        if (!foundWater) {
          dryLandBlocks++;
          stampLandmassBlock(worldX, worldZ);
        }
      }
    }

    boolean hasLand = dryLandBlocks >= 12;
    long key = packChunk(chunkX, chunkZ);
    boolean newlyScanned;
    synchronized (SCANNED_CHUNKS) {
      newlyScanned = SCANNED_CHUNKS.add(key);
    }
    if (hasLand) {
      synchronized (LANDMASS_CORE_CHUNKS) {
        LANDMASS_CORE_CHUNKS.add(key);
      }
    }
    registerAndResolveFromCoords(anyLevel, chunkX, chunkZ, hasLand);

    if (newlyScanned && triggerSolve) {
      flowGraphDirty = true;
      if (!pregenActive && !flowSolveInFlight) {
        long nowMs = System.currentTimeMillis();
        if ((nowMs - lastFlowGraphSolveMs) > 250L) {
          lastFlowGraphSolveMs = nowMs;
          flowGraphDirty = false;
          scheduleAsyncFlowGraphSolve(anyLevel, chunkX, chunkZ);
        }
      }
    }
  }

  private static long registerAndResolveFromCoords(Level anyLevel, int chunkX, int chunkZ, boolean hasLandOrShallow) {
    long key = packChunk(chunkX, chunkZ);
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

    if (isStrictLandChunk(anyLevel, chunkX, chunkZ)) {
      long landMask = packChunkMask(0, 0.7071f, 0.7071f, 0.0f, false, true, true, false);
      LOCKED_CHUNK_MASKS.put(key, landMask);
      dirty = true;
      return landMask;
    }
    return 0L;
  }

  private static boolean isStrictLandChunk(Level anyLevel, int chunkX, int chunkZ) {
    long key = packChunk(chunkX, chunkZ);
    if (LANDMASS_CORE_CHUNKS.contains(key)) {
      if (!LANDMASS_CELLS_4M.isEmpty()) {
        int cellX0 = chunkX << 2;
        int cellZ0 = chunkZ << 2;
        int landCells = 0;
        for (int dz = 0; 4 != dz; dz++) {
          for (int dx = 0; 4 != dx; dx++) {
            if (LANDMASS_CELLS_4M.contains(packChunk(cellX0 + dx, cellZ0 + dz))) landCells++;
          }
        }
        return landCells >= 13;
      }
      return true;
    }
    if (anyLevel != null && anyLevel.hasChunk(chunkX, chunkZ)) {
      var chunk = anyLevel.getChunk(chunkX, chunkZ);
      if (chunk.getHeight(Heightmap.Types.WORLD_SURFACE, 8, 8) >= anyLevel.getSeaLevel()) {
        LANDMASS_CORE_CHUNKS.add(key);
        return true;
      }
    }
    return false;
  }

  public static void resolveMarkerFlowGraph(Level anyLevel) {
    Minecraft mc = Minecraft.getInstance();
    if (MARKERS.isEmpty()) return;
    int centerCx = (mc.player != null) ? mc.player.chunkPosition().x : (originX >> 4);
    int centerCz = (mc.player != null) ? mc.player.chunkPosition().z : (originZ >> 4);
    scheduleAsyncFlowGraphSolve(anyLevel != null ? anyLevel : mc.level, centerCx, centerCz);
  }

  private static void scheduleAsyncFlowGraphSolve(Level level, int centerCx, int centerCz) {
    if (level == null || flowSolveInFlight) return;
    if (!MARKER_REG_QUEUE.isEmpty() || markerRegInFlight) {
      flowGraphDirty = true;
      return;
    }

    flowSolveInFlight = true;
    final int seaLevel = level.getSeaLevel();
    final var dim = level.dimension();
    int centerX = (centerCx << 4) + 8;
    int centerZ = (centerCz << 4) + 8;
    populateGridInRadius(level, centerX, centerZ, 1200);

    final OceanMarker[] markerSnapshot = MARKERS.values().toArray(new OceanMarker[0]);
    final LongOpenHashSet scannedSnapshot;
    final LongOpenHashSet landChunksSnapshot;
    final LongOpenHashSet land4mSnapshot;
    final Long2LongOpenHashMap lockedSnapshot;
    final Long2LongOpenHashMap flowSnapshot;
    synchronized (SCANNED_CHUNKS) { scannedSnapshot = new LongOpenHashSet(SCANNED_CHUNKS); }
    synchronized (LANDMASS_CORE_CHUNKS) { landChunksSnapshot = new LongOpenHashSet(LANDMASS_CORE_CHUNKS); }
    synchronized (LANDMASS_CELLS_4M) { land4mSnapshot = new LongOpenHashSet(LANDMASS_CELLS_4M); }
    lockedSnapshot = new Long2LongOpenHashMap(LOCKED_CHUNK_MASKS);
    flowSnapshot = new Long2LongOpenHashMap(CHUNK_FLOW_PACKED);
    flowSnapshot.defaultReturnValue(0L);

    boolean hasRegisteredValidNear = false;
    float nearRadiusSq = 900.0f * 900.0f;
    for (OceanMarker marker : markerSnapshot) {
      if (!marker.isRegistered() || !marker.isValidOceanMarker()) continue;
      float dx = marker.x - centerX;
      float dz = marker.z - centerZ;
      if (nearRadiusSq >= (dx * dx + dz * dz)) {
        hasRegisteredValidNear = true;
        break;
      }
    }

    var server = Minecraft.getInstance().getSingleplayerServer();
    ServerLevel serverLevel = (server != null) ? server.getLevel(dim) : null;

    if (!hasRegisteredValidNear && serverLevel != null) {
      server.execute(() -> {
        try {
          seekValidMarkerAlongWaterFlow(serverLevel, markerSnapshot, scannedSnapshot, landChunksSnapshot, centerCx, centerCz, seaLevel);
        } finally {
          FLOW_SOLVER_EXEC.execute(() -> {
            try {
              solveLocalFlowGraphAsync(
                markerSnapshot, scannedSnapshot, landChunksSnapshot, land4mSnapshot,
                lockedSnapshot, flowSnapshot, centerCx, centerCz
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
            lockedSnapshot, flowSnapshot, centerCx, centerCz
          );
        } finally {
          flowSolveInFlight = false;
        }
      });
    }
  }

  private static void seekValidMarkerAlongWaterFlow(
    ServerLevel serverLevel, OceanMarker[] markers,
    LongOpenHashSet scannedSnapshot, LongOpenHashSet landChunksSnapshot,
    int centerCx, int centerCz, int seaLevel
  ) {
    int centerX = (centerCx << 4) + 8;
    int centerZ = (centerCz << 4) + 8;
    float seekRadiusSq = 1200.0f * 1200.0f;

    ArrayList<OceanMarker> candidates = new ArrayList<>(32);
    for (OceanMarker marker : markers) {
      if (marker.isRegistered()) continue;
      float dx = marker.x - centerX;
      float dz = marker.z - centerZ;
      if (seekRadiusSq >= (dx * dx + dz * dz)) {
        candidates.add(marker);
      }
    }
    if (candidates.isEmpty()) return;

    candidates.sort((first, second) -> {
      long d1 = ((long) first.x - centerX) * ((long) first.x - centerX) + ((long) first.z - centerZ) * ((long) first.z - centerZ);
      long d2 = ((long) second.x - centerX) * ((long) second.x - centerX) + ((long) second.z - centerZ) * ((long) second.z - centerZ);
      return Long.compare(d1, d2);
    });

    int soughtCount = 0;
    for (OceanMarker target : candidates) {
      if (soughtCount >= 6) break;
      soughtCount++;
      int chunkX = target.x >> 4;
      int chunkZ = target.z >> 4;
      long chunkKey = packChunk(chunkX, chunkZ);
      serverLevel.setChunkForced(chunkX, chunkZ, true);
      try {
        var chunkAccess = serverLevel.getChunkSource().getChunk(chunkX, chunkZ, ChunkStatus.FULL, true);
        if (chunkAccess instanceof LevelChunk fullChunk) {
          boolean valid = registerSingleMarkerFromServerChunk(serverLevel, fullChunk, target);
          scannedSnapshot.add(chunkKey);
          if (!valid) landChunksSnapshot.add(chunkKey);
          dirty = true;
          if (valid) break;
        }
      } finally {
        serverLevel.setChunkForced(chunkX, chunkZ, false);
      }
    }
  }

  private static void solveLocalFlowGraphAsync(
    OceanMarker[] markers, LongOpenHashSet scannedChunks, LongOpenHashSet landChunks, LongOpenHashSet land4m,
    Long2LongOpenHashMap existingLocked, Long2LongOpenHashMap existingFlow,
    int centerCx, int centerCz
  ) {
    int maxChunkRadius = 75;
    int minCx = centerCx - maxChunkRadius, maxCx = centerCx + maxChunkRadius;
    int minCz = centerCz - maxChunkRadius, maxCz = centerCz + maxChunkRadius;

    Long2FloatOpenHashMap dist1 = new Long2FloatOpenHashMap(4096);
    dist1.defaultReturnValue(Float.POSITIVE_INFINITY);
    Long2FloatOpenHashMap dist2 = new Long2FloatOpenHashMap(4096);
    dist2.defaultReturnValue(Float.POSITIVE_INFINITY);
    Long2IntOpenHashMap src1 = new Long2IntOpenHashMap(4096);
    Long2IntOpenHashMap src2 = new Long2IntOpenHashMap(4096);

    PriorityQueue<long[]> openQueue = new PriorityQueue<>(
      Comparator.comparingDouble(node -> Float.intBitsToFloat((int) node[1]))
    );

    IntOpenHashSet validMarkerIds = new IntOpenHashSet(markers.length);
    for (OceanMarker marker : markers) {
      if (marker.isRegistered() && marker.isValidOceanMarker()) {
        marker.setResolvedSourceMarkerId(marker.id);
        validMarkerIds.add(marker.id);
      } else {
        marker.setResolvedSourceMarkerId(-1);
      }
    }
    if (validMarkerIds.isEmpty()) return;

    float maxMarkerRangeSq = 1200.0f * 1200.0f;
    float playerX = (centerCx << 4) + 8.0f;
    float playerZ = (centerCz << 4) + 8.0f;

    for (var entry : existingLocked.long2LongEntrySet()) {
      long key = entry.getLongKey();
      long mask = entry.getLongValue();
      if ((mask & MASK_VALID) == 0L || (mask & MASK_OCEAN_REACHABLE) == 0L || (mask & MASK_IS_CORE) != 0L) continue;
      int sourceId = unpackMarkerId(mask);
      if (!validMarkerIds.contains(sourceId)) continue;
      int chunkX = (int) (key >> 32), chunkZ = (int) key;
      if (minCx > chunkX || chunkX > maxCx || minCz > chunkZ || chunkZ > maxCz) continue;
      float travelDist = unpackFlowD1(existingFlow.get(key));
      if (0.0f > travelDist) travelDist = unpackDist(mask);
      dist1.put(key, travelDist);
      src1.put(key, sourceId);
      openQueue.add(new long[] { key, Float.floatToRawIntBits(travelDist), sourceId });
    }

    for (OceanMarker marker : markers) {
      if (!validMarkerIds.contains(marker.id)) continue;
      float dx = marker.x - playerX, dz = marker.z - playerZ;
      if ((dx * dx + dz * dz) > maxMarkerRangeSq) continue;

      int mcx = marker.x >> 4, mcz = marker.z >> 4;
      for (int offZ = -2; 2 >= offZ; offZ++) {
        for (int offX = -2; 2 >= offX; offX++) {
          int seedCx = mcx + offX, seedCz = mcz + offZ;
          if (minCx > seedCx || seedCx > maxCx || minCz > seedCz || seedCz > maxCz) continue;
          if (isStrictLandSnapshot(seedCx, seedCz, landChunks, land4m)) continue;
          long seedKey = packChunk(seedCx, seedCz);
          float rx = ((seedCx << 4) + 8.0f) - marker.x;
          float rz = ((seedCz << 4) + 8.0f) - marker.z;
          float radialLen = Mth.sqrt(rx * rx + rz * rz);
          if (dist1.get(seedKey) > radialLen) {
            dist1.put(seedKey, radialLen);
            src1.put(seedKey, marker.id);
            openQueue.add(new long[] { seedKey, Float.floatToRawIntBits(radialLen), marker.id });
          }
        }
      }
    }
        int[] stepX = { -1, 1, 0, 0, -1, -1, 1, 1 };
    int[] stepZ = { 0, 0, -1, 1, -1, 1, -1, 1 };
    float[] stepCost = { 16.0f, 16.0f, 16.0f, 16.0f, 22.627417f, 22.627417f, 22.627417f, 22.627417f };

    while (!openQueue.isEmpty()) {
      long[] node = openQueue.poll();
      long key = node[0];
      float currentDist = Float.intBitsToFloat((int) node[1]);
      int waveSrc = (int) node[2];
      if (currentDist > dist2.get(key) + 1.0f) continue;

      int chunkX = (int) (key >> 32), chunkZ = (int) key;
      for (int dir = 0; 8 != dir; dir++) {
        int nextCx = chunkX + stepX[dir], nextCz = chunkZ + stepZ[dir];
        if (minCx > nextCx || nextCx > maxCx || minCz > nextCz || nextCz > maxCz) continue;
        if (dir >= 4 && (isStrictLandSnapshot(chunkX + stepX[dir], chunkZ, landChunks, land4m) || isStrictLandSnapshot(chunkX, chunkZ + stepZ[dir], landChunks, land4m))) continue;
        if (isStrictLandSnapshot(nextCx, nextCz, landChunks, land4m)) continue;

        long neighborKey = packChunk(nextCx, nextCz);
        float candidateDist = currentDist + stepCost[dir];
        int prevSrc1 = src1.get(neighborKey), prevSrc2 = src2.get(neighborKey);
        float prevDist1 = dist1.get(neighborKey), prevDist2 = dist2.get(neighborKey);

        if (waveSrc == prevSrc1) {
          if (prevDist1 > candidateDist + 0.5f) {
            dist1.put(neighborKey, candidateDist);
            openQueue.add(new long[] { neighborKey, Float.floatToRawIntBits(candidateDist), waveSrc });
          }
        } else if (prevDist1 > candidateDist + 0.5f) {
          if (prevSrc1 != 0) { dist2.put(neighborKey, prevDist1); src2.put(neighborKey, prevSrc1); }
          dist1.put(neighborKey, candidateDist);
          src1.put(neighborKey, waveSrc);
          openQueue.add(new long[] { neighborKey, Float.floatToRawIntBits(candidateDist), waveSrc });
        } else if (waveSrc == prevSrc2) {
          if (prevDist2 > candidateDist + 0.5f) {
            dist2.put(neighborKey, candidateDist);
            openQueue.add(new long[] { neighborKey, Float.floatToRawIntBits(candidateDist), waveSrc });
          }
        } else if (prevDist2 > candidateDist + 0.5f && (prevDist1 + 120.0f) > candidateDist) {
          dist2.put(neighborKey, candidateDist);
          src2.put(neighborKey, waveSrc);
          openQueue.add(new long[] { neighborKey, Float.floatToRawIntBits(candidateDist), waveSrc });
        }
      }
    }

    applySolvedFlowResults(dist1, dist2, src1, scannedChunks, landChunks, land4m, existingLocked, existingFlow, minCx, maxCx, minCz, maxCz);
  }


  private static void applySolvedFlowResults(
    Long2FloatOpenHashMap dist1, Long2FloatOpenHashMap dist2, Long2IntOpenHashMap src1,
    LongOpenHashSet scannedChunks, LongOpenHashSet landChunks, LongOpenHashSet land4m,
    Long2LongOpenHashMap existingLocked, Long2LongOpenHashMap existingFlow,
    int minCx, int maxCx, int minCz, int maxCz
  ) {
    Long2LongOpenHashMap newFlows = new Long2LongOpenHashMap();
    Long2LongOpenHashMap newLocks = new Long2LongOpenHashMap();

    for (var entry : dist1.long2FloatEntrySet()) {
      long chunkKey = entry.getLongKey();
      float distA = entry.getFloatValue();
      long prevMask = existingLocked.get(chunkKey);
      if ((prevMask & MASK_VALID) != 0L && (prevMask & MASK_OCEAN_REACHABLE) != 0L) {
        float prevDist = unpackFlowD1(existingFlow.get(chunkKey));
        if (0.0f > prevDist) prevDist = unpackDist(prevMask);
        if (distA >= prevDist - 8.0f) continue;
      }

      int chunkX = (int) (chunkKey >> 32);
      int chunkZ = (int) chunkKey;
      float distB = dist2.get(chunkKey);

      float distW = dist1.get(packChunk(chunkX - 1, chunkZ));
      float distE = dist1.get(packChunk(chunkX + 1, chunkZ));
      float distN = dist1.get(packChunk(chunkX, chunkZ - 1));
      float distS = dist1.get(packChunk(chunkX, chunkZ + 1));

      float gradX = 0.0f;
      if (Float.isFinite(distE) && Float.isFinite(distW)) gradX = (distE - distW) * 0.5f;
      else if (Float.isFinite(distE)) gradX = distE - distA;
      else if (Float.isFinite(distW)) gradX = distA - distW;

      float gradZ = 0.0f;
      if (Float.isFinite(distS) && Float.isFinite(distN)) gradZ = (distS - distN) * 0.5f;
      else if (Float.isFinite(distS)) gradZ = distS - distA;
      else if (Float.isFinite(distN)) gradZ = distA - distN;

      float vecLen = Mth.sqrt(gradX * gradX + gradZ * gradZ);
      float dirX = vecLen > 1.0e-3f ? (gradX / vecLen) : 0.7071f;
      float dirZ = vecLen > 1.0e-3f ? (gradZ / vecLen) : 0.7071f;

      float blend2 = (9000.0f > distB) ? Mth.clamp(0.5f * (1.0f - (distB - distA) / 96.0f), 0.0f, 0.5f) : 0.0f;
      newFlows.put(chunkKey, packFlowData(distA, distB, blend2));

      boolean hasLand = landChunks.contains(chunkKey);
      newLocks.put(chunkKey, packChunkMask(src1.get(chunkKey), dirX, dirZ, distA, hasLand, false, hasLand, true));
    }

    for (long scanKey : scannedChunks) {
      if ((existingLocked.get(scanKey) & MASK_VALID) != 0L || newLocks.containsKey(scanKey)) continue;
      int chunkX = (int) (scanKey >> 32);
      int chunkZ = (int) (scanKey & 0xFFFFFFFFL);
      if (minCx > chunkX || chunkX > maxCx || minCz > chunkZ || chunkZ > maxCz) continue;
      if (isStrictLandSnapshot(chunkX, chunkZ, landChunks, land4m)) {
        newLocks.put(scanKey, packChunkMask(0, 0.7071f, 0.7071f, 0.0f, false, true, true, false));
      }
    }

    if (newLocks.isEmpty()) return;

    Minecraft.getInstance().execute(() -> {
      boolean changed = false;
      for (var entry : newLocks.long2LongEntrySet()) {
        long key = entry.getLongKey();
        LOCKED_CHUNK_MASKS.put(key, entry.getLongValue());
        long flow = newFlows.get(key);
        if (flow != 0L) CHUNK_FLOW_PACKED.put(key, flow);
        changed = true;
      }
      if (changed) {
        invalidateFastWaveGrid();
        dirty = true;
        saveToDisk();
        com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVolumetricHook.onFlowFieldUpdated();
      }
    });
  }

  private static boolean isStrictLandSnapshot(int chunkX, int chunkZ, LongOpenHashSet landChunks, LongOpenHashSet land4m) {
    long key = packChunk(chunkX, chunkZ);
    if (!landChunks.contains(key)) return false;
    if (!land4m.isEmpty()) {
      int cellX0 = chunkX << 2;
      int cellZ0 = chunkZ << 2;
      int landCells = 0;
      for (int dz = 0; 4 != dz; dz++) {
        for (int dx = 0; 4 != dx; dx++) {
          if (land4m.contains(packChunk(cellX0 + dx, cellZ0 + dz))) landCells++;
        }
      }
      return landCells >= 13;
    }
    return true;
  }

  private static int getOrBuildWaveGridSlot(int chunkX, int chunkZ) {
    int slot = ((chunkZ & WAVE_GRID_MASK) << 6) | (chunkX & WAVE_GRID_MASK);
    long key = packChunk(chunkX, chunkZ);
    int epoch = waveGridEpoch;

    if (GRID_CHUNK_KEYS[slot] == key && GRID_SLOT_EPOCH[slot] == epoch) {
      return slot;
    }

    long mask = LOCKED_CHUNK_MASKS.get(key);
    GRID_MASKS[slot] = mask;
    float d00 = sampleTravelDistAtChunk(chunkX, chunkZ, -1.0f);

    if (d00 >= 0.0f) {
      GRID_D00[slot] = d00;
      GRID_D10[slot] = sampleTravelDistAtChunk(chunkX + 1, chunkZ, d00);
      GRID_D01[slot] = sampleTravelDistAtChunk(chunkX, chunkZ + 1, d00);
      GRID_D11[slot] = sampleTravelDistAtChunk(chunkX + 1, chunkZ + 1, d00);

      long f00 = CHUNK_FLOW_PACKED.get(key);
      long f10 = CHUNK_FLOW_PACKED.get(packChunk(chunkX + 1, chunkZ));
      long f01 = CHUNK_FLOW_PACKED.get(packChunk(chunkX, chunkZ + 1));
      long f11 = CHUNK_FLOW_PACKED.get(packChunk(chunkX + 1, chunkZ + 1));

      GRID_B00[slot] = unpackFlowBlend(f00);
      GRID_B10[slot] = unpackFlowBlend(f10);
      GRID_B01[slot] = unpackFlowBlend(f01);
      GRID_B11[slot] = unpackFlowBlend(f11);

      float s00 = unpackFlowD2(f00);
      float fallback = (s00 >= 0.0f) ? s00 : d00;
      float s10 = unpackFlowD2(f10);
      float s01 = unpackFlowD2(f01);
      float s11 = unpackFlowD2(f11);

      GRID_S00[slot] = (s00 >= 0.0f) ? s00 : fallback;
      GRID_S10[slot] = (s10 >= 0.0f) ? s10 : fallback;
      GRID_S01[slot] = (s01 >= 0.0f) ? s01 : fallback;
      GRID_S11[slot] = (s11 >= 0.0f) ? s11 : fallback;
    } else {
      GRID_D00[slot] = -1.0f;
    }

    float baseX = (chunkX << 4) + 8.0f;
    float baseZ = (chunkZ << 4) + 8.0f;

    GRID_LAND_D00[slot] = sampleSmoothLandmassDist(baseX, baseZ);
    GRID_LAND_D10[slot] = sampleSmoothLandmassDist(baseX + 16.0f, baseZ);
    GRID_LAND_D01[slot] = sampleSmoothLandmassDist(baseX, baseZ + 16.0f);
    GRID_LAND_D11[slot] = sampleSmoothLandmassDist(baseX + 16.0f, baseZ + 16.0f);

    GRID_CHUNK_KEYS[slot] = key;
    GRID_SLOT_EPOCH[slot] = epoch;
    return slot;
  }

  public static float sampleFastChunkLandDist(int chunkX, int chunkZ, float worldX, float worldZ) {
    float fracX = (worldX - 8.0f) * 0.0625f;
    float fracZ = (worldZ - 8.0f) * 0.0625f;
    int chunkX0 = Mth.floor(fracX);
    int chunkZ0 = Mth.floor(fracZ);
    int slot = getOrBuildWaveGridSlot(chunkX0, chunkZ0);
    float d00 = GRID_LAND_D00[slot];
    if (d00 >= 32.0f && GRID_LAND_D10[slot] >= 32.0f && GRID_LAND_D01[slot] >= 32.0f && GRID_LAND_D11[slot] >= 32.0f) {
      return 32.0f;
    }
    float lerpX = fracX - chunkX0;
    float lerpZ = fracZ - chunkZ0;
    float top = d00 + (GRID_LAND_D10[slot] - d00) * lerpX;
    float bot = GRID_LAND_D01[slot] + (GRID_LAND_D11[slot] - GRID_LAND_D01[slot]) * lerpX;
    return top + (bot - top) * lerpZ;
  }

  private static float sampleTravelDistAtChunk(int chunkX, int chunkZ, float fallbackDist) {
    long key = packChunk(chunkX, chunkZ);
    float dist = unpackFlowD1(CHUNK_FLOW_PACKED.get(key));
    if (dist >= 0.0f) return dist;
    long mask = LOCKED_CHUNK_MASKS.get(key);
    if ((mask & MASK_VALID) != 0L && (mask & MASK_OCEAN_REACHABLE) != 0L) {
      return unpackDist(mask);
    }
    return fallbackDist;
  }

}

