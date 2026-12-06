package com.genesiz.hexacreatecore.threedified.volumetrics.hooks;

import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings;
import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.WaterTideVolumetricDictionary;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules.OceanWaveMarkerField;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules.WaterRuleRegistry;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules.WaterTopologyAnalyzer;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules.WaterWaveRule;
import com.genesiz.hexacreatecore.threedified.volumetrics.renderers.UnifiedVolumetricEngine;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class WaterTideVoxelSimulator {

  public static final float VOXEL_STEP = 0.0625f;

  private static final float WAKE_ALPHA = 0.5776f;
  private static final float WAKE_BETA = 0.9039f;
  private static final float INITIAL_STRENGTH = 20.0f;
  private static final float PADDLE_STRENGTH = 100.0f;
  private static final float SPLASH_STRENGTH = 100.0f;


  private static final int[] GREEDY_EXP_MASK = new int[16];
  private static final int[] GREEDY_WEST_BY_Z = new int[16];
  private static final int[] GREEDY_EAST_BY_Z = new int[16];
  private final List<ChunkRenderBatch> batchList = new ArrayList<>(512);


  private static final int MAX_BRICK_POOL = 8192;
  private static final ArrayDeque<VoxelBrick> BRICK_POOL = new ArrayDeque<>(MAX_BRICK_POOL);

  private static final int[] SCRATCH_WATER_Y = new int[256];
  private static final int[] SCRATCH_DEPTH = new int[256];
  private static final int[] SCRATCH_BIOME = new int[256];
  private static final int[] SCRATCH_LIGHT = new int[256];
  private static final boolean[] SCRATCH_USED = new boolean[256];
  private static final LongArrayList SCRATCH_SUPPRESSED = new LongArrayList(256);
  private static final LongOpenHashSet SCRATCH_WATER_SECS = new LongOpenHashSet(8);
  private static final LongOpenHashSet SCRATCH_DIRTY_SECS = new LongOpenHashSet(16);
  private static final FloatArrayList SCRATCH_QUADS = new FloatArrayList(64);

  private int renderEpoch = 1;
  private ChunkRenderBatch[] reusableJobArray = new ChunkRenderBatch[512];
  private int waveDispatchCounter = 0;

  private static final int[] SPAN_MASKS = {
    0x0000, 0x0001, 0x0003, 0x0007, 0x000F, 0x001F, 0x003F, 0x007F,
    0x00FF, 0x01FF, 0x03FF, 0x07FF, 0x0FFF, 0x1FFF, 0x3FFF, 0x7FFF, 0xFFFF
  };

  private static final float[] STEP_LUT = {
    0.0f, 0.0625f, 0.125f, 0.1875f, 0.25f, 0.3125f, 0.375f, 0.4375f,
    0.5f, 0.5625f, 0.625f, 0.6875f, 0.75f, 0.8125f, 0.875f, 0.9375f, 1.0f
  };

  private static final byte[] CHUNK_DELTA_SCRATCH = new byte[256];
  private static final boolean[] CHUNK_USED_SCRATCH = new boolean[256];
  private static boolean frameDeepEnabled = true;
  private static int frameWaveStep = 0;


  private static final java.util.concurrent.ExecutorService CHUNK_SCAN_EXEC =
  java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "HexaCreate-ChunkScanWorker");
    t.setDaemon(true);
    t.setPriority(Thread.NORM_PRIORITY);
    return t;
  });

  private final java.util.concurrent.ConcurrentHashMap<Long, BufferedChunkData> asyncReadyBuffer = new java.util.concurrent.ConcurrentHashMap<>(512);
  private final LongOpenHashSet asyncScanInFlight = new LongOpenHashSet(256);


  private static final class EntityWakeState {
    double prevX, prevY, prevZ;
    boolean wasOnSurface;
    int lastSeenEpoch;
    EntityWakeState(double x, double y, double z, boolean onSurface) {
      this.prevX = x; this.prevY = y; this.prevZ = z; this.wasOnSurface = onSurface;
    }
  }

  private static final class CoastalWavePulse {
    int waterY;
    float x, z;
    float vx, vz;
    float crestHalfWidth;
    float shrinkPerTick;
    float contourElev;
    float strength;
    int maxWaveLandBlocks;
    int maxWakeLandBlocks;
    boolean isShoreWave;
    int life;
  }

  private final Long2ObjectOpenHashMap<VoxelBrick> brickMap = new Long2ObjectOpenHashMap<>(16384);
  private final Long2ObjectOpenHashMap<ArrayList<VoxelBrick>> bricksByChunk = new Long2ObjectOpenHashMap<>(512);
  private final Long2ObjectOpenHashMap<BufferedChunkData> chunkBrickBuffer = new Long2ObjectOpenHashMap<>(1024);
  private final List<VoxelBrick> brickList = new ArrayList<>(16384);
  private final Int2ObjectOpenHashMap<EntityWakeState> entityStates = new Int2ObjectOpenHashMap<>(64);
  private final List<CoastalWavePulse> coastalPulses = new ArrayList<>(24);
  private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
  private final BlockPos.MutableBlockPos aboveProbe = new BlockPos.MutableBlockPos();
  private final List<VoxelBrick> activePhysicsBricks = new ArrayList<>(512);
  private final List<VoxelBrick> dirtyTopologyBricks = new ArrayList<>(1024);




  private static final class BufferedChunkData {
    final ChunkScanResult scan;
    final VoxelBrick[] bricks;
    BufferedChunkData(ChunkScanResult scan, VoxelBrick[] bricks) {
      this.scan = scan;
      this.bricks = bricks;
    }
  }

  private float lastTime = Float.NaN;
  private float currentTideTime = 0.0f;
  private float stepAccum = 0.0f;
  private int tickParity = 0;
  private int trackerEpoch = 1;
  private int tidePulseCounter = 0;
  private int lastSwashStep = Integer.MIN_VALUE;
  private boolean neighborsDirty = false;

  public static void prewarmPools() {
    while (3072 > BRICK_POOL.size()) {
      BRICK_POOL.addLast(new VoxelBrick());
    }
  }

  private static VoxelBrick acquireBrick(
    int bx, int by, int bz, int biomeRgb, int packedLight,
    boolean isAirBrick, boolean isShore, boolean isBeachSwash, int waterDepth
  ) {
    VoxelBrick b = BRICK_POOL.pollLast();
    if (b == null) b = new VoxelBrick();
    b.reinit(bx, by, bz, biomeRgb, packedLight, isAirBrick, isShore, isBeachSwash, waterDepth);
    return b;
  }

  private static void recycleBrick(VoxelBrick b) {
    b.above = null; b.below = null;
    b.north = null; b.south = null;
    b.west = null; b.east = null;
    b.wakeField = null;
    b.activeRule = null;
    if (MAX_BRICK_POOL > BRICK_POOL.size()) {
      BRICK_POOL.addLast(b);
    }
  }

  private void markBatchAndNeighborsDirty(int cx, int cz) {
    ChunkRenderBatch c = chunkBatches.get((((long) cx) << 32) ^ (cz & 0xFFFFFFFFL));
    if (c != null) c.metadataDirty = true;
    ChunkRenderBatch n = chunkBatches.get((((long) cx) << 32) ^ ((cz - 1) & 0xFFFFFFFFL));
    if (n != null) n.metadataDirty = true;
    ChunkRenderBatch s = chunkBatches.get((((long) cx) << 32) ^ ((cz + 1) & 0xFFFFFFFFL));
    if (s != null) s.metadataDirty = true;
    ChunkRenderBatch w = chunkBatches.get((((long) (cx - 1)) << 32) ^ (cz & 0xFFFFFFFFL));
    if (w != null) w.metadataDirty = true;
    ChunkRenderBatch e = chunkBatches.get((((long) (cx + 1)) << 32) ^ (cz & 0xFFFFFFFFL));
    if (e != null) e.metadataDirty = true;
  }


  public static final class ChunkScanResult {
    public final long[] suppressedPacked;
    public final long[] waterSections;
    public final long[] dirtySections;
    public final float minY;
    public final float maxY;
    public final float[] farQuads;
    public final int[] oceanGrid;
    public final int[] farWaterY;
    public final int[] farBiome;
    public final int[] farLight;

    public final int uniformWy;
    public final boolean hasMixedWy;
    public final long suppMask0, suppMask1, suppMask2, suppMask3;

    public volatile int cachedPhaseStep = Integer.MIN_VALUE;
    public volatile float[] cachedOceanQuads = null;
    public volatile int cachedOceanQuadLen = 0;
    public float[] backOceanQuads = null;
    public volatile boolean oceanUpdateInFlight = false;

    public ChunkScanResult(long[] suppressedPacked, long[] waterSections, long[] dirtySections, float minY, float maxY) {
      this(suppressedPacked, waterSections, dirtySections, minY, maxY, null, null, null, null, null);
    }

    public ChunkScanResult(long[] suppressedPacked, long[] waterSections, long[] dirtySections, float minY, float maxY, float[] farQuads) {
      this(suppressedPacked, waterSections, dirtySections, minY, maxY, farQuads, null, null, null, null);
    }

    public ChunkScanResult(long[] suppressedPacked, long[] waterSections, long[] dirtySections, float minY, float maxY, float[] farQuads, int[] oceanGrid) {
      this(suppressedPacked, waterSections, dirtySections, minY, maxY, farQuads, oceanGrid, null, null, null);
    }

    public ChunkScanResult(
      long[] suppressedPacked, long[] waterSections, long[] dirtySections, float minY, float maxY,
      float[] farQuads, int[] oceanGrid, int[] farWaterY, int[] farBiome, int[] farLight
    ) {
      this.suppressedPacked = suppressedPacked;
      this.waterSections = waterSections;
      this.dirtySections = dirtySections;
      this.minY = minY;
      this.maxY = maxY;
      this.farQuads = farQuads;
      this.oceanGrid = oceanGrid;
      this.farWaterY = farWaterY;
      this.farBiome = farBiome;
      this.farLight = farLight;

      int uWy = Integer.MIN_VALUE;
      boolean mixed = false;
      long m0 = 0L, m1 = 0L, m2 = 0L, m3 = 0L;

      for (int i = 0, n = suppressedPacked.length; i != n; i++) {
        long p = suppressedPacked[i];
        int wy = BlockPos.getY(p);
        if (uWy == Integer.MIN_VALUE) {
          uWy = wy;
        } else if (wy != uWy) {
          mixed = true;
          break;
        }
        int cell = ((BlockPos.getZ(p) & 15) << 4) | (BlockPos.getX(p) & 15);
        int word = cell >>> 6;
        long bit = 1L << (cell & 63);
        if (word == 0) m0 |= bit;
        else if (word == 1) m1 |= bit;
        else if (word == 2) m2 |= bit;
        else m3 |= bit;
      }

      this.uniformWy = uWy;
      this.hasMixedWy = mixed;
      this.suppMask0 = m0;
      this.suppMask1 = m1;
      this.suppMask2 = m2;
      this.suppMask3 = m3;
    }

    public boolean isSuppressedAt(int wx, int wy, int wz, long packedPos) {
      if (suppressedPacked.length == 0) return false;
      if (!hasMixedWy) {
        if (wy != uniformWy) return false;
        int cell = ((wz & 15) << 4) | (wx & 15);
        int word = cell >>> 6;
        long mask = (word == 0) ? suppMask0 : ((word == 1) ? suppMask1 : ((word == 2) ? suppMask2 : suppMask3));
        return ((mask >>> (cell & 63)) & 1L) != 0L;
      }
      for (int i = 0, n = suppressedPacked.length; i != n; i++) {
        if (suppressedPacked[i] == packedPos) return true;
      }
      return false;
    }
  }

  public static void submitAsyncRenderTask(Runnable task) {
    WAVE_MESH_EXEC.execute(task);
  }


  public void clear() {
    for (int i = 0, n = brickList.size(); i != n; i++) {
      recycleBrick(brickList.get(i));
    }
    brickMap.clear();
    bricksByChunk.clear();
    chunkBrickBuffer.clear();
    asyncReadyBuffer.clear();
    asyncScanInFlight.clear();
    chunkBatches.clear();
    batchList.clear();
    brickList.clear();
    dirtyTopologyBricks.clear();
    activePhysicsBricks.clear();
    coastalPulses.clear();
    entityStates.clear();
    lastTime = Float.NaN;
    stepAccum = 0.0f;
    lastSwashStep = Integer.MIN_VALUE;
    lastAsyncWaveTick = Long.MIN_VALUE;
    neighborsDirty = false;
  }


  public void invalidateBufferedChunk(int cx, int cz) {
    long cKey = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
    BufferedChunkData removed = chunkBrickBuffer.remove(cKey);
    if (removed != null && !bricksByChunk.containsKey(cKey)) {
      for (VoxelBrick b : removed.bricks) {
        recycleBrick(b);
      }
    }
  }

  public void trimBufferToRenderDistance(int centerCx, int centerCz, int totalChunkRadius) {
    if (chunkBrickBuffer.isEmpty()) return;
    int maxAllowed = (totalChunkRadius * 2 + 3) * (totalChunkRadius * 2 + 3);
    if (maxAllowed >= chunkBrickBuffer.size()) return;
    var it = chunkBrickBuffer.long2ObjectEntrySet().fastIterator();
    while (it.hasNext()) {
      var entry = it.next();
      long k = entry.getLongKey();
      int cx = (int) (k >> 32);
      int cz = (int) k;
      if (Math.abs(cx - centerCx) > totalChunkRadius || Math.abs(cz - centerCz) > totalChunkRadius) {
        if (!bricksByChunk.containsKey(k)) {
          for (VoxelBrick b : entry.getValue().bricks) {
            recycleBrick(b);
          }
        }
        it.remove();
      }
    }
  }


  public ChunkScanResult restoreBufferedChunk(int cx, int cz) {
    long cKey = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
    BufferedChunkData cached = chunkBrickBuffer.get(cKey);
    if (cached == null) return null;
    if (bricksByChunk.containsKey(cKey)) return cached.scan;

    VoxelBrick[] arr = cached.bricks;
    ArrayList<VoxelBrick> chunkList = new ArrayList<>(arr.length);
    ChunkRenderBatch batch = chunkBatches.get(cKey);
    if (batch == null) {
      batch = new ChunkRenderBatch(cx, cz);
      batch.listIndex = batchList.size();
      batchList.add(batch);
      chunkBatches.put(cKey, batch);
    }
    Arrays.fill(batch.surfaceBricks, null);
    batch.activeWaterCount = 0;

    for (int i = 0, n = arr.length; i != n; i++) {
      VoxelBrick b = arr[i];
      b.setFlag(VoxelBrick.FLAG_LINKED, false);
      b.setFlag(VoxelBrick.FLAG_ACTIVE_PHYS, false);
      b.renderedStamp = 0;
      b.tideDeltaStamp = 0;
      b.activeRule = null;
      b.listIndex = brickList.size();
      brickList.add(b);
      brickMap.put(b.packedPos, b);
      dirtyTopologyBricks.add(b);
      chunkList.add(b);
      if (b.isBeachSwash()) {
        registerActivePhysicsBrick(b);
      } else if (!b.isAirBrick()) {
        int cell = ((b.bz & 15) << 4) | (b.bx & 15);
        batch.surfaceBricks[cell] = b;
        batch.baseY = b.by;
        batch.activeWaterCount++;
      }
    }
    markBatchAndNeighborsDirty(cx, cz);
    bricksByChunk.put(cKey, chunkList);
    neighborsDirty = true;
    lastAsyncWaveTick = Long.MIN_VALUE;
    return cached.scan;
  }

  public void removeChunkBricks(int cx, int cz) {
    long cKey = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
    ChunkRenderBatch removedBatch = chunkBatches.remove(cKey);
    if (removedBatch != null) {
      int bIdx = removedBatch.listIndex;
      int lastBIdx = batchList.size() - 1;
      if (bIdx >= 0 && lastBIdx >= bIdx) {
        if (bIdx != lastBIdx) {
          ChunkRenderBatch tailB = batchList.get(lastBIdx);
          batchList.set(bIdx, tailB);
          tailB.listIndex = bIdx;
        }
        batchList.remove(lastBIdx);
      }
      removedBatch.listIndex = -1;
      if (removedBatch.northBatch != null) { removedBatch.northBatch.southBatch = null; removedBatch.northBatch.metadataDirty = true; }
      if (removedBatch.southBatch != null) { removedBatch.southBatch.northBatch = null; removedBatch.southBatch.metadataDirty = true; }
      if (removedBatch.westBatch  != null) { removedBatch.westBatch.eastBatch   = null; removedBatch.westBatch.metadataDirty  = true; }
      if (removedBatch.eastBatch  != null) { removedBatch.eastBatch.westBatch   = null; removedBatch.eastBatch.metadataDirty  = true; }
    }
    ArrayList<VoxelBrick> list = bricksByChunk.remove(cKey);
    if (list == null || list.isEmpty()) return;

    boolean keepInBuffer = chunkBrickBuffer.containsKey(cKey);
    for (int i = 0, n = list.size(); i != n; i++) {
      VoxelBrick b = list.get(i);
      if (b.north != null) { b.north.south = null; b.north.setFlag(VoxelBrick.FLAG_LINKED, false); }
      if (b.south != null) { b.south.north = null; b.south.setFlag(VoxelBrick.FLAG_LINKED, false); }
      if (b.west  != null) { b.west.east   = null; b.west.setFlag(VoxelBrick.FLAG_LINKED, false); }
      if (b.east  != null) { b.east.west   = null; b.east.setFlag(VoxelBrick.FLAG_LINKED, false); }
      brickMap.remove(b.packedPos);

      int idx = b.listIndex;
      int lastIdx = brickList.size() - 1;
      if (idx >= 0 && lastIdx >= idx) {
        if (idx != lastIdx) {
          VoxelBrick tail = brickList.get(lastIdx);
          brickList.set(idx, tail);
          tail.listIndex = idx;
        }
        brickList.remove(lastIdx);
      }
      b.listIndex = -1;
      if (!keepInBuffer) {
        recycleBrick(b);
      }
    }
    neighborsDirty = true;
  }

  private VoxelBrick getBrick(int bx, int by, int bz) {
    return brickMap.get(BlockPos.asLong(bx, by, bz));
  }

  public ChunkScanResult scanVanillaChunk(ClientLevel level, LevelChunk chunk, WaterTideVolumetricDictionary dict) {
    ChunkPos cpos = chunk.getPos();
    long cKey = (((long) cpos.x) << 32) ^ (cpos.z & 0xFFFFFFFFL);
    int baseX = cpos.getMinBlockX(), baseZ = cpos.getMinBlockZ();
    if (bricksByChunk.containsKey(cKey)) removeChunkBricks(cpos.x, cpos.z);

    SCRATCH_SUPPRESSED.clear();
    SCRATCH_WATER_SECS.clear();
    SCRATCH_DIRTY_SECS.clear();
    Arrays.fill(SCRATCH_WATER_Y, Integer.MIN_VALUE);

    boolean pureOceanFastPath = OceanWaveMarkerField.isPureOpenOceanChunk(cpos.x, cpos.z);
    float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
    int seaY = level.getSeaLevel();
    int seaFloorScan = Math.max(level.getMinBuildHeight() + 1, seaY - 16);

    int cBiome00 = sampleCornerBiome(level, baseX + 2, seaY - 1, baseZ + 2);
    int cBiome10 = sampleCornerBiome(level, baseX + 13, seaY - 1, baseZ + 2);
    int cBiome01 = sampleCornerBiome(level, baseX + 2, seaY - 1, baseZ + 13);
    int cBiome11 = sampleCornerBiome(level, baseX + 13, seaY - 1, baseZ + 13);
    int cLight00 = sampleSurfaceLight(level, baseX + 2, seaY - 1, baseZ + 2);
    int cLight10 = sampleSurfaceLight(level, baseX + 13, seaY - 1, baseZ + 2);
    int cLight01 = sampleSurfaceLight(level, baseX + 2, seaY - 1, baseZ + 13);
    int cLight11 = sampleSurfaceLight(level, baseX + 13, seaY - 1, baseZ + 13);

    if (pureOceanFastPath) {
      for (int lz = 0; 16 != lz; lz++) {
        int wz = baseZ + lz;
        int rowBase = lz << 4;
        boolean south = lz >= 8;
        for (int lx = 0; 16 != lx; lx++) {
          int wx = baseX + lx;
          int wy = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz) - 1;
          if (wy != seaY - 1) { pureOceanFastPath = false; break; }
          probe.set(wx, wy, wz);
          if (!chunk.getBlockState(probe).getFluidState().is(FluidTags.WATER)) { pureOceanFastPath = false; break; }
          if (minY > wy) minY = wy;
          if ((wy + 1) > maxY) maxY = wy + 1;
          SCRATCH_SUPPRESSED.add(BlockPos.asLong(wx, wy, wz));
          recordSections(wx, wy, wz, SCRATCH_WATER_SECS, SCRATCH_DIRTY_SECS);
          int cell = rowBase + lx;
          boolean east = lx >= 8;
          SCRATCH_WATER_Y[cell] = wy;
          SCRATCH_DEPTH[cell] = 6;
          SCRATCH_BIOME[cell] = south ? (east ? cBiome11 : cBiome01) : (east ? cBiome10 : cBiome00);
          int l = south ? (east ? cLight11 : cLight01) : (east ? cLight10 : cLight00);
          SCRATCH_LIGHT[cell] = (l == 0) ? 0x00F000F0 : l;
        }
        if (!pureOceanFastPath) break;
      }
    }

    if (pureOceanFastPath && SCRATCH_SUPPRESSED.size() == 256) {
      for (int lz = 0; 16 != lz; lz++) {
        int wz = baseZ + lz;
        int rowBase = lz << 4;
        for (int lx = 0; 16 != lx; lx++) {
          int wx = baseX + lx;
          int cell = rowBase + lx;
          createBrick(level, wx, SCRATCH_WATER_Y[cell], wz, 14, SCRATCH_BIOME[cell], SCRATCH_LIGHT[cell], false, false, false, 6);
        }
      }
      neighborsDirty = true;
      ChunkScanResult res = new ChunkScanResult(SCRATCH_SUPPRESSED.toLongArray(), SCRATCH_WATER_SECS.toLongArray(), SCRATCH_DIRTY_SECS.toLongArray(), minY, maxY, null, null);
      ArrayList<VoxelBrick> created = bricksByChunk.get(cKey);
      if (created != null) chunkBrickBuffer.put(cKey, new BufferedChunkData(res, created.toArray(new VoxelBrick[0])));
      return res;
    }

    SCRATCH_SUPPRESSED.clear();
    SCRATCH_WATER_SECS.clear();
    SCRATCH_DIRTY_SECS.clear();
    Arrays.fill(SCRATCH_WATER_Y, Integer.MIN_VALUE);
    minY = Float.POSITIVE_INFINITY;
    maxY = Float.NEGATIVE_INFINITY;
    int[] offX = { 0, 0, -1, 1 }, offZ = { -1, 1, 0, 0 };

    for (int lz = 0; 16 != lz; lz++) {
      int wz = baseZ + lz;
      int rowBase = lz << 4;
      boolean south = lz >= 8;
      for (int lx = 0; 16 != lx; lx++) {
        int wx = baseX + lx;
        boolean east = lx >= 8;
        int topY = Math.max(seaY + 4, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz));
        int minScanY = Math.max(level.getMinBuildHeight() + 1, Math.min(seaFloorScan, topY - 40));

        for (int wy = topY; wy >= minScanY; wy--) {
          probe.set(wx, wy, wz);
          BlockState state = chunk.getBlockState(probe);
          if (state.isAir()) continue;
          if (state.getFluidState().is(FluidTags.WATER)) {
            if (state.getFluidState().isSource() && !state.isFaceSturdy(level, probe, Direction.UP)) {
              aboveProbe.set(wx, wy + 1, wz);
              if (!chunk.getBlockState(aboveProbe).getFluidState().is(FluidTags.WATER)) {
                if (minY > wy) minY = wy;
                if ((wy + 1) > maxY) maxY = wy + 1;
                SCRATCH_SUPPRESSED.add(BlockPos.asLong(wx, wy, wz));
                recordSections(wx, wy, wz, SCRATCH_WATER_SECS, SCRATCH_DIRTY_SECS);
                int depth = 1;
                for (int d = 1; 6 != d; d++) {
                  aboveProbe.set(wx, wy - d, wz);
                  if (!chunk.getBlockState(aboveProbe).getFluidState().is(FluidTags.WATER)) break;
                  depth++;
                }
                int cell = rowBase + lx;
                SCRATCH_WATER_Y[cell] = wy;
                SCRATCH_DEPTH[cell] = depth;
                SCRATCH_BIOME[cell] = south ? (east ? cBiome11 : cBiome01) : (east ? cBiome10 : cBiome00);
                int l = (wy == seaY - 1) ? (south ? (east ? cLight11 : cLight01) : (east ? cLight10 : cLight00)) : sampleSurfaceLight(level, wx, wy, wz);
                SCRATCH_LIGHT[cell] = (l == 0) ? 0x00F000F0 : l;
              }
            }
            break;
          }
          if (state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) || state.is(BlockTags.REPLACEABLE_BY_TREES)) continue;
          break;
        }
      }
    }

    if (SCRATCH_SUPPRESSED.isEmpty()) {
      ChunkScanResult emptyRes = new ChunkScanResult(SCRATCH_SUPPRESSED.toLongArray(), SCRATCH_WATER_SECS.toLongArray(), SCRATCH_DIRTY_SECS.toLongArray(), minY, maxY, null, null);
      chunkBrickBuffer.put(cKey, new BufferedChunkData(emptyRes, new VoxelBrick[0]));
      return emptyRes;
    }

    buildCoastalAndSwashBricks(level, chunk, cKey, baseX, baseZ, seaY, seaFloorScan, offX, offZ, minY, maxY);
    neighborsDirty = true;
    ChunkScanResult res = new ChunkScanResult(SCRATCH_SUPPRESSED.toLongArray(), SCRATCH_WATER_SECS.toLongArray(), SCRATCH_DIRTY_SECS.toLongArray(), minY, maxY, null, null);
    ArrayList<VoxelBrick> created = bricksByChunk.get(cKey);
    chunkBrickBuffer.put(cKey, new BufferedChunkData(res, created != null ? created.toArray(new VoxelBrick[0]) : new VoxelBrick[0]));
    return res;
  }

  private int sampleCornerBiome(ClientLevel level, int wx, int wy, int wz) {
    probe.set(wx, wy, wz);
    return BiomeColors.getAverageWaterColor(level, probe) & 0x00FFFFFF;
  }

  private void buildCoastalAndSwashBricks(
    ClientLevel level, LevelChunk chunk, long cKey, int baseX, int baseZ,
    int seaY, int seaFloorScan, int[] offX, int[] offZ, float minY, float maxY
  ) {
    int maxSwash = AmbianceClientSettings.isCoastalWavesEnabled() ? AmbianceClientSettings.getMaxSwashReachBlocks() : 0;
    for (int lz = 0; 16 != lz; lz++) {
      int wz = baseZ + lz;
      int rowBase = lz << 4;
      for (int lx = 0; 16 != lx; lx++) {
        int wx = baseX + lx;
        int cell = rowBase + lx;
        int wy = SCRATCH_WATER_Y[cell];
        if (wy != Integer.MIN_VALUE) {
          int depth = SCRATCH_DEPTH[cell];
          boolean touchesRealLand = false;
          for (int d = 0; 4 != d; d++) {
            aboveProbe.set(wx + offX[d], wy, wz + offZ[d]);
            BlockState adjState = level.getBlockState(aboveProbe);
            if (!adjState.isAir() && !adjState.getFluidState().is(FluidTags.WATER) && adjState.isFaceSturdy(level, aboveProbe, Direction.UP)) {
              touchesRealLand = true;
              break;
            }
          }
          if (1 >= depth || touchesRealLand) OceanWaveMarkerField.stampLandmassBlock(wx, wz);
          int biome = SCRATCH_BIOME[cell], light = SCRATCH_LIGHT[cell];
          createBrick(level, wx, wy, wz, 14, biome, light, false, touchesRealLand, false, depth);
          createBrick(level, wx, wy + 1, wz, 0, biome, light, true, touchesRealLand, false, depth);
          continue;
        }
        if (0 >= maxSwash) continue;
        int topY = Math.max(seaY + 4, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz));
        int minScanY = Math.max(level.getMinBuildHeight() + 1, Math.min(seaFloorScan, topY - 16));
        for (int sy = topY; sy >= minScanY; sy--) {
          probe.set(wx, sy, wz);
          BlockState state = chunk.getBlockState(probe);
          if (state.isAir() || state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS)) continue;
          if (state.isCollisionShapeFullBlock(level, probe)) {
            aboveProbe.set(wx, sy + 1, wz);
            if (level.getBlockState(aboveProbe).isAir()) {
              int foundWaterY = Integer.MIN_VALUE, foundWaterDist = 1;
              for (int r = 1; maxSwash >= r && foundWaterY == Integer.MIN_VALUE; r++) {
                for (int d = 0; 4 != d; d++) {
                  aboveProbe.set(wx + offX[d] * r, sy, wz + offZ[d] * r);
                  BlockState adj = level.getBlockState(aboveProbe);
                  if (adj.getFluidState().is(FluidTags.WATER) && adj.getFluidState().isSource()) {
                    foundWaterY = sy; foundWaterDist = r; break;
                  }
                }
              }
              if (foundWaterY != Integer.MIN_VALUE) {
                OceanWaveMarkerField.stampLandmassBlock(wx, wz);
                int biome = BiomeColors.getAverageWaterColor(level, probe) & 0x00FFFFFF;
                int light = sampleSurfaceLight(level, wx, sy, wz);
                int swashY = sy + 1;
                createBrick(level, wx, swashY, wz, 0, biome, (light == 0) ? 0x00F000F0 : light, false, true, true, 0);
                VoxelBrick sb = getBrick(wx, swashY, wz);
                if (sb != null) sb.swashDepth = (byte) foundWaterDist;
              }
            }
          }
          break;
        }
      }
    }
  }


  public ChunkScanResult scanFarWaterChunk(ClientLevel level, LevelChunk chunk, WaterTideVolumetricDictionary dict) {
    ChunkPos cpos = chunk.getPos();
    int baseX = cpos.getMinBlockX(), baseZ = cpos.getMinBlockZ();
    SCRATCH_SUPPRESSED.clear();
    SCRATCH_WATER_SECS.clear();
    SCRATCH_DIRTY_SECS.clear();
    Arrays.fill(SCRATCH_WATER_Y, Integer.MIN_VALUE);

    int seaY = level.getSeaLevel();
    int seaFloorScan = Math.max(level.getMinBuildHeight() + 1, seaY - 16);
    float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;

    int cBiome00 = sampleCornerBiome(level, baseX + 2, seaY - 1, baseZ + 2);
    int cBiome10 = sampleCornerBiome(level, baseX + 13, seaY - 1, baseZ + 2);
    int cBiome01 = sampleCornerBiome(level, baseX + 2, seaY - 1, baseZ + 13);
    int cBiome11 = sampleCornerBiome(level, baseX + 13, seaY - 1, baseZ + 13);
    int cLight00 = sampleSurfaceLight(level, baseX + 2, seaY - 1, baseZ + 2);
    int cLight10 = sampleSurfaceLight(level, baseX + 13, seaY - 1, baseZ + 2);
    int cLight01 = sampleSurfaceLight(level, baseX + 2, seaY - 1, baseZ + 13);
    int cLight11 = sampleSurfaceLight(level, baseX + 13, seaY - 1, baseZ + 13);

    for (int lz = 0; 16 != lz; lz++) {
      int wz = baseZ + lz;
      int rowBase = lz << 4;
      boolean south = lz >= 8;
      for (int lx = 0; 16 != lx; lx++) {
        int wx = baseX + lx;
        boolean east = lx >= 8;
        int topY = Math.max(seaY + 4, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz));
        int minScanY = Math.max(level.getMinBuildHeight() + 1, Math.min(seaFloorScan, topY - 32));

        for (int wy = topY; wy >= minScanY; wy--) {
          probe.set(wx, wy, wz);
          BlockState state = chunk.getBlockState(probe);
          if (state.isAir()) continue;
          if (state.getFluidState().is(FluidTags.WATER)) {
            if (state.getFluidState().isSource() && !state.isFaceSturdy(level, probe, Direction.UP)) {
              aboveProbe.set(wx, wy + 1, wz);
              if (!chunk.getBlockState(aboveProbe).getFluidState().is(FluidTags.WATER)) {
                if (minY > wy) minY = wy;
                if ((wy + 1) > maxY) maxY = wy + 1;
                SCRATCH_SUPPRESSED.add(BlockPos.asLong(wx, wy, wz));
                recordSections(wx, wy, wz, SCRATCH_WATER_SECS, SCRATCH_DIRTY_SECS);
                int cell = rowBase + lx;
                SCRATCH_WATER_Y[cell] = wy;
                SCRATCH_BIOME[cell] = south ? (east ? cBiome11 : cBiome01) : (east ? cBiome10 : cBiome00);
                int l = (wy == seaY - 1) ? (south ? (east ? cLight11 : cLight01) : (east ? cLight10 : cLight00)) : sampleSurfaceLight(level, wx, wy, wz);
                SCRATCH_LIGHT[cell] = (l == 0) ? 0x00F000F0 : l;
              }
            }
            break;
          }
          if (state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) || state.is(BlockTags.REPLACEABLE_BY_TREES)) continue;
          break;
        }
      }
    }

    if (SCRATCH_SUPPRESSED.isEmpty()) {
      return new ChunkScanResult(
        SCRATCH_SUPPRESSED.toLongArray(), SCRATCH_WATER_SECS.toLongArray(), SCRATCH_DIRTY_SECS.toLongArray(),
        minY, maxY, null, null
      );
    }

    if (SCRATCH_SUPPRESSED.size() == 256 && minY == maxY - 1.0f && cBiome00 == cBiome10 && cBiome00 == cBiome01 && cBiome00 == cBiome11) {
      int avgLight = (cLight00 == 0) ? 0x00F000F0 : cLight00;
      int[] oceanGrid = new int[] { baseX, baseZ, (int) minY, cBiome00, avgLight };
      return new ChunkScanResult(
        SCRATCH_SUPPRESSED.toLongArray(), SCRATCH_WATER_SECS.toLongArray(), SCRATCH_DIRTY_SECS.toLongArray(),
        minY, maxY, null, oceanGrid
      );
    }

    Arrays.fill(SCRATCH_USED, false);
    SCRATCH_QUADS.clear();
    for (int lz = 0; 16 != lz; lz++) {
      int rBase = lz << 4;
      for (int lx = 0; 16 != lx; lx++) {
        int idx = rBase + lx;
        int wy = SCRATCH_WATER_Y[idx];
        if (wy == Integer.MIN_VALUE || SCRATCH_USED[idx]) continue;
        int biome = SCRATCH_BIOME[idx];
        int light = SCRATCH_LIGHT[idx];

        int w = 1;
        while (16 > (lx + w)) {
          int nIdx = idx + w;
          if (SCRATCH_USED[nIdx] || SCRATCH_WATER_Y[nIdx] != wy || SCRATCH_BIOME[nIdx] != biome || SCRATCH_LIGHT[nIdx] != light) break;
          w++;
        }

        int d = 1;
        outer:
        while (16 > (lz + d)) {
          int nrBase = (lz + d) << 4;
          for (int dx = 0; dx != w; dx++) {
            int nIdx = nrBase + lx + dx;
            if (SCRATCH_USED[nIdx] || SCRATCH_WATER_Y[nIdx] != wy || SCRATCH_BIOME[nIdx] != biome || SCRATCH_LIGHT[nIdx] != light) break outer;
          }
          d++;
        }

        for (int dz = 0; dz != d; dz++) {
          int nrBase = (lz + dz) << 4;
          for (int dx = 0; dx != w; dx++) SCRATCH_USED[nrBase + lx + dx] = true;
        }

        SCRATCH_QUADS.add((float) (baseX + lx));
        SCRATCH_QUADS.add((float) wy);
        SCRATCH_QUADS.add((float) (baseZ + lz));
        SCRATCH_QUADS.add((float) (baseX + lx + w));
        SCRATCH_QUADS.add((float) (baseZ + lz + d));
        SCRATCH_QUADS.add(Float.intBitsToFloat(biome));
        SCRATCH_QUADS.add(Float.intBitsToFloat(light));
        SCRATCH_QUADS.add(0.0f);
      }
    }

    int[] oceanGrid = new int[] { baseX, baseZ, (int) minY, cBiome00, (cLight00 == 0) ? 0x00F000F0 : cLight00 };
    return new ChunkScanResult(
      SCRATCH_SUPPRESSED.toLongArray(), SCRATCH_WATER_SECS.toLongArray(), SCRATCH_DIRTY_SECS.toLongArray(),
      minY, maxY, SCRATCH_QUADS.toFloatArray(), oceanGrid,
      Arrays.copyOf(SCRATCH_WATER_Y, 256), Arrays.copyOf(SCRATCH_BIOME, 256), Arrays.copyOf(SCRATCH_LIGHT, 256)
    );
  }


  private void createBrick(
    ClientLevel level, int wx, int wy, int wz, int fillLayers,
    int biomeRgb, int packedLight, boolean isAirBrick, boolean isShore, boolean isBeachSwash, int waterDepth
  ) {
    VoxelBrick b = acquireBrick(wx, wy, wz, biomeRgb, packedLight, isAirBrick, isShore, isBeachSwash, waterDepth);
    probe.set(wx, wy, wz);
    BlockState state = level.getBlockState(probe);
    if (!state.isAir() && !state.getFluidState().is(FluidTags.WATER)) {
      VoxelShape shape = state.getCollisionShape(level, probe);
      if (!shape.isEmpty()) {
        double maxY = shape.max(Direction.Axis.Y);
        int solidLayers = Mth.clamp(Mth.ceil(maxY * 16.0), 0, 16);
        if (solidLayers > 0) {
          short[] sArr = b.ensureSolid();
          for (int y = 0; y != solidLayers; y++) {
            Arrays.fill(sArr, y << 4, (y + 1) << 4, (short) 0xFFFF);
          }
        }
      }
    }
    if (!isAirBrick) {
      Holder<Biome> biome = level.getBiome(probe);
      boolean isRiver = biome.is(BiomeTags.IS_RIVER);
      b.setFlag(VoxelBrick.FLAG_RIVER, isRiver);
      b.setFlag(VoxelBrick.FLAG_OCEAN, biome.is(BiomeTags.IS_OCEAN) && !isRiver);
      b.setFlag(VoxelBrick.FLAG_SWAMP, biome.is(Biomes.SWAMP) || biome.is(Biomes.MANGROVE_SWAMP));
      aboveProbe.set(wx, wy + 1, wz);
      b.setFlag(VoxelBrick.FLAG_CAVE, !level.canSeeSky(aboveProbe) && !biome.is(BiomeTags.IS_OCEAN) && !isRiver);
    }
    if (!isAirBrick && !isBeachSwash && fillLayers >= 0) {
      b.topLayer = (byte) fillLayers;
      short[] bArr = b.ensureBits();
      short[] sArr = b.solid;
      for (int y = 0; fillLayers >= y; y++) {
        int rBase = y << 4;
        if (sArr == null) {
          Arrays.fill(bArr, rBase, rBase + 16, (short) 0xFFFF);
        } else {
          for (int z = 0; z != 16; z++) {
            bArr[rBase + z] = (short) (0xFFFF & ~sArr[rBase + z]);
          }
        }
      }
      b.setFlag(VoxelBrick.FLAG_EMPTY, false);
    }
    b.listIndex = brickList.size();
    brickMap.put(b.packedPos, b);
    brickList.add(b);
    dirtyTopologyBricks.add(b);
    if (isBeachSwash) {
      registerActivePhysicsBrick(b);
    }
    int cx = wx >> 4;
    int cz = wz >> 4;
    long cKey = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
    bricksByChunk.computeIfAbsent(cKey, k -> new ArrayList<>(256)).add(b);
    if (!isAirBrick && !isBeachSwash) {
      ChunkRenderBatch batch = chunkBatches.get(cKey);
      if (batch == null) {
        batch = new ChunkRenderBatch(cx, cz);
        batch.listIndex = batchList.size();
        batchList.add(batch);
        chunkBatches.put(cKey, batch);
      }
      int cell = ((wz & 15) << 4) | (wx & 15);
      if (batch.surfaceBricks[cell] == null) batch.activeWaterCount++;
      batch.surfaceBricks[cell] = b;
      batch.baseY = wy;
      markBatchAndNeighborsDirty(cx, cz);
    }
  }

  private static void recordSections(int wx, int wy, int wz, LongOpenHashSet waterSecs, LongOpenHashSet dirtySecs) {
    int sx = wx >> 4, sy = wy >> 4, sz = wz >> 4;
    waterSecs.add(SectionPos.asLong(sx, sy, sz));
    for (int dz = -1; 1 >= dz; dz++) {
      for (int dy = -1; 1 >= dy; dy++) {
        for (int dx = -1; 1 >= dx; dx++) {
          dirtySecs.add(SectionPos.asLong(sx + dx, sy + dy, sz + dz));
        }
      }
    }
  }

  private int sampleSurfaceLight(ClientLevel level, int wx, int wy, int wz) {
    aboveProbe.set(wx, wy + 1, wz);
    return LevelRenderer.getLightColor(level, aboveProbe);
  }

  private void registerActivePhysicsBrick(VoxelBrick b) {
    if (!b.isInActivePhys()) {
      b.setFlag(VoxelBrick.FLAG_ACTIVE_PHYS, true);
      activePhysicsBricks.add(b);
    }
  }


  public void stepAndRenderAll(
    VertexConsumer vc, Matrix4f mat, ClientLevel level,
    double camX, double camY, double camZ,
    float lookX, float lookZ, boolean cullBehind,
    int centerCx, int centerCz, int chunkRadius,
    float tideOffset, float timeSeconds,
    boolean hasWake, float wakeX, float wakeY, float wakeZ, float wakeSpeed,
    WaterTideVolumetricDictionary dict
  ) {
    if (brickList.isEmpty()) return;
    com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules.OceanAndCoastWaveRule.syncFrameSettings();
    frameDeepEnabled = com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules.OceanAndCoastWaveRule.frameDeepEnabled;
    frameWaveStep = Math.round(timeSeconds * 20.0f);

    if (neighborsDirty) {
      if (!dirtyTopologyBricks.isEmpty()) {
        WaterTopologyAnalyzer.analyze(level, dirtyTopologyBricks, brickMap);
        dirtyTopologyBricks.clear();
      }
      neighborsDirty = false;
      lastAsyncWaveTick = Long.MIN_VALUE;
    }

    this.currentTideTime = timeSeconds;
    if (Float.isNaN(lastTime)) lastTime = timeSeconds;
    float dt = Mth.clamp(timeSeconds - lastTime, 0.0f, 0.08f);
    lastTime = timeSeconds;
    stepAccum += dt;

    float stepDt = 1.0f / AmbianceClientSettings.getWaterSimTps();
    int steps = 0;
    while (stepAccum >= stepDt && steps != 2) {
      stepAccum -= stepDt;
      steps++;
      stepProceduralTideRules(camX, camZ);
      processWakesInteractions(level, camX, camZ);
      if (!activePhysicsBricks.isEmpty()) {
        stepWaveAndVoxelPhysics(level);
      }
    }

    int epoch = dict.getLightingEpoch();
    long gameTick = level.getGameTime();
    if (gameTick != lastAsyncWaveTick || epoch != lastAsyncLightingEpoch || frameDeepEnabled != lastAsyncDeepEnabled) {
      if (asyncMeshInFlight.compareAndSet(false, true)) {
        lastAsyncWaveTick = gameTick;
        lastAsyncLightingEpoch = epoch;
        lastAsyncDeepEnabled = frameDeepEnabled;
        dispatchAsyncChunkWaveBuild(frameWaveStep * 0.05f, frameDeepEnabled, centerCx, centerCz, dict);
      }
    }

    float fCamX = (float) camX, fCamY = (float) camY, fCamZ = (float) camZ;
    int renderStamp = ++renderEpoch;
    int maxChunkDist = chunkRadius + 1;
    float frustumBias = fCamX * lookX + fCamZ * lookZ - 20.0f;

    for (int i = 0, n = activePhysicsBricks.size(); i != n; i++) {
      VoxelBrick brick = activePhysicsBricks.get(i);
      if ((brick.flags & VoxelBrick.FLAG_EMPTY) != 0 || brick.renderedStamp == renderStamp) continue;
      if (brick.canFastRender()) continue;
      if (brick.colorEpoch != epoch) brick.refreshColors(dict);
      brick.renderedStamp = renderStamp;
      emitBrickGreedyMesh(vc, mat, brick, brick.bx - fCamX, brick.by - fCamY, brick.bz - fCamZ);
    }

    for (int bIdx = 0, bCount = batchList.size(); bIdx != bCount; bIdx++) {
      ChunkRenderBatch batch = batchList.get(bIdx);
      if (batch.activeWaterCount == 0) continue;
      if (Math.abs(batch.cx - centerCx) > maxChunkDist || Math.abs(batch.cz - centerCz) > maxChunkDist) continue;
      if (cullBehind && frustumBias > (((batch.cx << 4) + 8.0f) * lookX + ((batch.cz << 4) + 8.0f) * lookZ)) continue;

      long hm0 = batch.holeMask0, hm1 = batch.holeMask1, hm2 = batch.holeMask2, hm3 = batch.holeMask3;
      if ((hm0 | hm1 | hm2 | hm3) != 0L) {
        emitBatchHoleBricks(vc, mat, batch.surfaceBricks, hm0, 0, fCamX, fCamY, fCamZ, epoch, renderStamp, dict);
        emitBatchHoleBricks(vc, mat, batch.surfaceBricks, hm1, 64, fCamX, fCamY, fCamZ, epoch, renderStamp, dict);
        emitBatchHoleBricks(vc, mat, batch.surfaceBricks, hm2, 128, fCamX, fCamY, fCamZ, epoch, renderStamp, dict);
        emitBatchHoleBricks(vc, mat, batch.surfaceBricks, hm3, 192, fCamX, fCamY, fCamZ, epoch, renderStamp, dict);
      }

      int len = batch.frontQuadLen;
      float[] quads = batch.frontQuads;
      if (len >= 8 && quads != null && quads.length >= len) {
        for (int i = 0; (len - 7) > i; i += 8) {
          float ft = quads[i + 7];
          int col = Float.floatToRawIntBits(quads[i + 6]);
          float x0 = quads[i] - fCamX, y0 = quads[i + 1] - fCamY, z0 = quads[i + 2] - fCamZ;
          float x1 = quads[i + 3] - fCamX, y1 = quads[i + 4] - fCamY, z1 = quads[i + 5] - fCamZ;
          if (ft == 0.0f) {
            UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, x1, y0, z1, x0, y0, z1, x0, y0, z0, x1, y0, z0, col);
          } else {
            int faceType = Float.floatToRawIntBits(ft);
            if (faceType == 1) UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, x0, y0, z1, x0, y0, z0, x0, y1, z0, x0, y1, z1, col);
            else if (faceType == 2) UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, col);
            else if (faceType == 3) UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, col);
            else UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, col);
          }
        }
      } else {
        VoxelBrick[] sBricks = batch.surfaceBricks;
        for (int cell = 0; 256 != cell; cell++) {
          VoxelBrick b = sBricks[cell];
          if (b == null || (b.flags & VoxelBrick.FLAG_EMPTY) != 0 || b.renderedStamp == renderStamp) continue;
          if (b.colorEpoch != epoch) b.refreshColors(dict);
          b.renderedStamp = renderStamp;
          int col = b.cachedBodyCol;
          float x0 = b.bx - fCamX, z0 = b.bz - fCamZ;
          float yTop = (b.by - fCamY) + 15.0f * VOXEL_STEP;
          UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, x0 + 1.0f, yTop, z0 + 1.0f, x0, yTop, z0 + 1.0f, x0, yTop, z0, x0 + 1.0f, yTop, z0, col);
        }
      }
    }
  }

  private void emitBatchHoleBricks(
    VertexConsumer vc, Matrix4f mat, VoxelBrick[] surfaceBricks, long mask, int baseCell,
    float fCamX, float fCamY, float fCamZ, int epoch, int renderStamp, WaterTideVolumetricDictionary dict
  ) {
    while (mask != 0L) {
      int bit = Long.numberOfTrailingZeros(mask);
      mask &= (mask - 1L);
      VoxelBrick b = surfaceBricks[baseCell + bit];
      if (b == null || (b.flags & VoxelBrick.FLAG_EMPTY) != 0 || b.renderedStamp == renderStamp) continue;
      if (b.colorEpoch != epoch) b.refreshColors(dict);
      b.renderedStamp = renderStamp;
      emitBrickGreedyMesh(vc, mat, b, b.bx - fCamX, b.by - fCamY, b.bz - fCamZ);
    }
  }

  private void dispatchAsyncChunkWaveBuild(
    float timeSeconds, boolean deepEnabled, int centerCx, int centerCz, WaterTideVolumetricDictionary dict
  ) {
    boolean updateOuterRing = ((waveDispatchCounter++ & 1) == 0);
    int jobCount = 0;

    for (int bIdx = 0, bCount = batchList.size(); bIdx != bCount; bIdx++) {
      ChunkRenderBatch batch = batchList.get(bIdx);
      if (batch.activeWaterCount == 0) continue;
      if (batch.metadataDirty) {
        ChunkRenderBatch nbN = chunkBatches.get((((long) batch.cx) << 32) ^ ((batch.cz - 1) & 0xFFFFFFFFL));
        ChunkRenderBatch nbS = chunkBatches.get((((long) batch.cx) << 32) ^ ((batch.cz + 1) & 0xFFFFFFFFL));
        ChunkRenderBatch nbW = chunkBatches.get((((long) (batch.cx - 1)) << 32) ^ (batch.cz & 0xFFFFFFFFL));
        ChunkRenderBatch nbE = chunkBatches.get((((long) (batch.cx + 1)) << 32) ^ (batch.cz & 0xFFFFFFFFL));
        batch.northBatch = nbN; if (nbN != null) nbN.southBatch = batch;
        batch.southBatch = nbS; if (nbS != null) nbS.northBatch = batch;
        batch.westBatch  = nbW; if (nbW != null) nbW.eastBatch  = batch;
        batch.eastBatch  = nbE; if (nbE != null) nbE.westBatch  = batch;

        long hw0 = 0L, hw1 = 0L, hw2 = 0L, hw3 = 0L;
        long or0 = 0L, or1 = 0L, or2 = 0L, or3 = 0L;
        for (int i = 0; 256 != i; i++) {
          VoxelBrick b = batch.surfaceBricks[i];
          if (b == null || (b.flags & VoxelBrick.FLAG_EMPTY) != 0) continue;
          int w = i >>> 6;
          long bit = 1L << (i & 63);
          if (w == 0) hw0 |= bit; else if (w == 1) hw1 |= bit; else if (w == 2) hw2 |= bit; else hw3 |= bit;

          batch.cellBiome[i] = b.biomeRgb;
          batch.cellLight[i] = b.packedLight;
          batch.cellBasePhase[i] = b.baseTidePhase;
          batch.cellDepth[i] = b.waterDepth;
          if (b.activeRule instanceof com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules.OceanAndCoastWaveRule) {
            if (w == 0) or0 |= bit; else if (w == 1) or1 |= bit; else if (w == 2) or2 |= bit; else or3 |= bit;
          }
        }
        batch.hasWater0 = hw0; batch.hasWater1 = hw1; batch.hasWater2 = hw2; batch.hasWater3 = hw3;
        batch.oceanRule0 = or0; batch.oceanRule1 = or1; batch.oceanRule2 = or2; batch.oceanRule3 = or3;
        batch.metadataDirty = false;
      } else if (!updateOuterRing && batch.frontQuadLen > 0) {
        int dist = Math.max(Math.abs(batch.cx - centerCx), Math.abs(batch.cz - centerCz));
        if (dist > 3) continue;
      }

      if (jobCount == reusableJobArray.length) {
        reusableJobArray = Arrays.copyOf(reusableJobArray, jobCount * 2);
      }
      reusableJobArray[jobCount++] = batch;
    }

    if (jobCount == 0) {
      asyncMeshInFlight.set(false);
      return;
    }

    final ChunkRenderBatch[] jobs = reusableJobArray;
    final int sliceSize = 8;
    final int taskCount = (jobCount + sliceSize - 1) / sliceSize;
    final float waveSpeed = com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules.OceanAndCoastWaveRule.frameWaveSpeed;
    final float waveAmp = com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules.OceanAndCoastWaveRule.frameWaveAmp;
    final java.util.concurrent.atomic.AtomicInteger remaining = new java.util.concurrent.atomic.AtomicInteger(taskCount);

    for (int start = 0; jobCount > start; start += sliceSize) {
      final int s = start;
      final int e = Math.min(jobCount, start + sliceSize);
      WAVE_MESH_EXEC.execute(() -> {
        try {
          for (int i = s; i != e; i++) {
            buildChunkQuadsAsync(jobs[i], timeSeconds, waveSpeed, waveAmp, deepEnabled, dict);
          }
        } finally {
          if (remaining.decrementAndGet() == 0) {
            asyncMeshInFlight.set(false);
          }
        }
      });
    }
  }


  private static void buildChunkQuadsAsync(
    ChunkRenderBatch batch, float timeSeconds, float waveSpeed, float waveAmp,
    boolean deepEnabled, WaterTideVolumetricDictionary dict
  ) {
    byte[] deltas = batch.backDeltas;
    byte[] tints = batch.workTints;
    long used0 = 0L, used1 = 0L, used2 = 0L, used3 = 0L;
    float t = timeSeconds * waveSpeed;

    if (!deepEnabled) {
      Arrays.fill(deltas, (byte) 0);
      Arrays.fill(tints, (byte) 0);
    } else {
      int baseX = batch.cx << 4;
      int baseZ = batch.cz << 4;
      for (int i = 0; 256 != i; i++) {
        if (!batch.hasWater(i)) continue;
        if (!batch.isOceanRule(i)) {
          VoxelBrick b = batch.surfaceBricks[i];
          if (b == null) {
            deltas[i] = 0;
            tints[i] = 0;
          } else {
            float h = WaterRuleRegistry.evaluateBlendedHeight(b, b.bx + 0.5f, b.bz + 0.5f, batch.cellBasePhase[i], timeSeconds);
            deltas[i] = (byte) ((1 >= batch.cellDepth[i]) ? ((h > 0.72f) ? 1 : 0) : Mth.clamp(Math.round(h), -1, 2));
            int tint = (b.activeRule != null) ? b.activeRule.evaluateFlowTint(b, b.bx + 0.5f, b.bz + 0.5f, timeSeconds) : 0;
            tints[i] = (byte) tint;
          }
          continue;
        }
        int lx = i & 15;
        int lz = i >> 4;
        float h = OceanWaveMarkerField.evaluateOceanOrCoastHeightFast(
          batch.cx, batch.cz, baseX + lx + 0.5f, baseZ + lz + 0.5f, batch.cellBasePhase[i], batch.cellDepth[i], t, waveAmp
        );
        deltas[i] = (byte) ((1 >= batch.cellDepth[i]) ? ((h > 0.72f) ? 1 : 0) : Mth.clamp(Math.round(h), -1, 2));
        tints[i] = 0;
      }
    }

    long hm0 = 0L, hm1 = 0L, hm2 = 0L, hm3 = 0L;
    float[] out = batch.backQuads;
    int outLen = 0;
    float wxBase = batch.cx << 4;
    float wzBase = batch.cz << 4;
    float wyBase = batch.baseY;

    for (int lz = 0; 16 != lz; lz++) {
      int rBase = lz << 4;
      for (int lx = 0; 16 != lx; lx++) {
        int idx = rBase + lx;
        if (!batch.hasWater(idx)) continue;
        VoxelBrick sb = batch.surfaceBricks[idx];
        int wIdx = idx >>> 6;
        long bit = 1L << (idx & 63);
        if (sb != null && !sb.canFastRender()) {
          if (wIdx == 0) hm0 |= bit; else if (wIdx == 1) hm1 |= bit; else if (wIdx == 2) hm2 |= bit; else hm3 |= bit;
          continue;
        }
        long uWord = (wIdx == 0) ? used0 : ((wIdx == 1) ? used1 : ((wIdx == 2) ? used2 : used3));
        if ((uWord & bit) != 0L) continue;

        int delta = deltas[idx];
        int tint = tints[idx];
        int biome = batch.cellBiome[idx];
        int light = batch.cellLight[idx];

        int w = 1;
        while (16 > (lx + w)) {
          int nIdx = idx + w;
          VoxelBrick nb = batch.surfaceBricks[nIdx];
          int nw = nIdx >>> 6;
          long nBit = 1L << (nIdx & 63);
          long nu = (nw == 0) ? used0 : ((nw == 1) ? used1 : ((nw == 2) ? used2 : used3));
          if (!batch.hasWater(nIdx) || (nb != null && !nb.canFastRender()) || (nu & nBit) != 0L || deltas[nIdx] != delta || tints[nIdx] != tint || batch.cellBiome[nIdx] != biome || batch.cellLight[nIdx] != light) break;
          w++;
        }

        int d = 1;
        outer:
        while (16 > (lz + d)) {
          int nrBase = (lz + d) << 4;
          for (int dx = 0; dx != w; dx++) {
            int nIdx = nrBase + lx + dx;
            VoxelBrick nb = batch.surfaceBricks[nIdx];
            int nw = nIdx >>> 6;
            long nBit = 1L << (nIdx & 63);
            long nu = (nw == 0) ? used0 : ((nw == 1) ? used1 : ((nw == 2) ? used2 : used3));
            if (!batch.hasWater(nIdx) || (nb != null && !nb.canFastRender()) || (nu & nBit) != 0L || deltas[nIdx] != delta || tints[nIdx] != tint || batch.cellBiome[nIdx] != biome || batch.cellLight[nIdx] != light) break outer;
          }
          d++;
        }

        for (int dz = 0; dz != d; dz++) {
          int nrBase = (lz + dz) << 4;
          for (int dx = 0; dx != w; dx++) {
            int sIdx = nrBase + lx + dx;
            int sw = sIdx >>> 6;
            long sBit = 1L << (sIdx & 63);
            if (sw == 0) used0 |= sBit; else if (sw == 1) used1 |= sBit; else if (sw == 2) used2 |= sBit; else used3 |= sBit;
          }
        }

        int topCol = (delta > 0)
          ? dict.sampleVoxelColorFast(biome, light, 286, 12, 188)
          : ((0 > delta)
            ? dict.sampleVoxelColorFast(biome, light, 224, 0, 178)
            : ((tint == 2)
              ? dict.sampleVoxelColorFast(biome, light, 272, 8, 188)
              : dict.sampleVoxelColorFast(biome, light, 256, 0, 184)));

        float x0 = wxBase + lx, z0 = wzBase + lz, x1 = x0 + w, z1 = z0 + d;
        float yTop = wyBase + (15 + delta) * VOXEL_STEP;

        if ((outLen + 160) > out.length) out = Arrays.copyOf(out, out.length * 2);
        out[outLen++] = x0; out[outLen++] = yTop; out[outLen++] = z0;
        out[outLen++] = x1; out[outLen++] = yTop; out[outLen++] = z1;
        out[outLen++] = Float.intBitsToFloat(topCol); out[outLen++] = 0.0f;

        if (-1 >= delta) continue;
        int sideCol = dict.sampleVoxelColorFast(biome, light, 218, 0, 168);
        outLen = emitBatchSideFaces(batch, deltas, delta, lx, lz, w, d, x0, z0, x1, z1, wyBase, yTop, sideCol, deepEnabled, t, waveAmp, out, outLen);
        if ((outLen + 160) > out.length) out = Arrays.copyOf(out, out.length * 2);
      }
    }

    float[] prevFront = batch.frontQuads;
    byte[] prevDeltas = batch.frontDeltas;
    batch.backDeltas = prevDeltas;
    batch.frontDeltas = deltas;
    batch.backQuads = (prevFront != null && prevFront.length >= 256) ? prevFront : new float[Math.max(outLen, 1024)];
    batch.holeMask0 = hm0;
    batch.holeMask1 = hm1;
    batch.holeMask2 = hm2;
    batch.holeMask3 = hm3;
    batch.frontQuads = out;
    batch.frontQuadLen = outLen;

  }


  private int getBatchCommittedDelta(VoxelBrick nb, float syncTime, boolean deepEnabled) {
    long cKey = (((long) (nb.bx >> 4)) << 32) ^ ((nb.bz >> 4) & 0xFFFFFFFFL);
    ChunkRenderBatch batch = chunkBatches.get(cKey);
    if (batch != null && batch.frontQuadLen > 0) {
      int cell = ((nb.bz & 15) << 4) | (nb.bx & 15);
      return batch.frontDeltas[cell];
    }
    return nb.getDeepTideDelta(frameWaveStep, syncTime, deepEnabled);
  }


  private static int sampleBatchNeighborDelta(
    ChunkRenderBatch nbBatch, int ncx, int ncz, int nlx, int nlz,
    int selfDelta, boolean deepEnabled, float t, float waveAmp
  ) {
    if (nbBatch != null && nbBatch.activeWaterCount > 0) {
      int nIdx = (nlz << 4) | nlx;
      if (!nbBatch.hasWater(nIdx)) return -1;
      if (!deepEnabled) return 0;
      VoxelBrick nb = nbBatch.surfaceBricks[nIdx];
      if (nb != null && !nb.canFastRender()) return 0;
      if (nbBatch.isOceanRule(nIdx)) {
        float h = OceanWaveMarkerField.evaluateOceanOrCoastHeightFast(
          ncx, ncz, (ncx << 4) + nlx + 0.5f, (ncz << 4) + nlz + 0.5f,
          nbBatch.cellBasePhase[nIdx], nbBatch.cellDepth[nIdx], t, waveAmp
        );
        return (1 >= nbBatch.cellDepth[nIdx]) ? ((h > 0.72f) ? 1 : 0) : Mth.clamp(Math.round(h), -1, 2);
      }
      VoxelBrick b = nbBatch.surfaceBricks[nIdx];
      if (b == null) return 0;
      float h = WaterRuleRegistry.evaluateBlendedHeight(b, b.bx + 0.5f, b.bz + 0.5f, nbBatch.cellBasePhase[nIdx], t);
      return (1 >= nbBatch.cellDepth[nIdx]) ? ((h > 0.72f) ? 1 : 0) : Mth.clamp(Math.round(h), -1, 2);
    }
    if (OceanWaveMarkerField.isOceanReachableChunk(ncx, ncz)) {
      return Math.max(-1, selfDelta - 1);
    }
    return -1;
  }


  private static int emitBatchSideFaces(
    ChunkRenderBatch batch, byte[] deltas, int delta, int lx, int lz, int w, int d,
    float x0, float z0, float x1, float z1, float wyBase, float yTop, int sideCol,
    boolean deepEnabled, float t, float waveAmp, float[] out, int outLen
  ) {
    for (int dz = 0; dz != d; ) {
      int ed;
      if (16 > (lx + w)) {
        int cIdx = ((lz + dz) << 4) + lx + w;
        VoxelBrick eb = batch.surfaceBricks[cIdx];
        ed = batch.hasWater(cIdx) ? ((eb != null && !eb.canFastRender()) ? 0 : deltas[cIdx]) : -1;
      } else {
        ed = sampleBatchNeighborDelta(batch.eastBatch, batch.cx + 1, batch.cz, 0, lz + dz, delta, deepEnabled, t, waveAmp);
      }
      int eBot = (delta > ed) ? ed : 99;
      int run = 1;
      while (d > (dz + run)) {
        int nd;
        if (16 > (lx + w)) {
          int nIdx = ((lz + dz + run) << 4) + lx + w;
          VoxelBrick neb = batch.surfaceBricks[nIdx];
          nd = batch.hasWater(nIdx) ? ((neb != null && !neb.canFastRender()) ? 0 : deltas[nIdx]) : -1;
        } else {
          nd = sampleBatchNeighborDelta(batch.eastBatch, batch.cx + 1, batch.cz, 0, lz + dz + run, delta, deepEnabled, t, waveAmp);
        }
        if (((delta > nd) ? nd : 99) != eBot) break;
        run++;
      }
      if (eBot != 99) {
        float yBot = wyBase + (15 + eBot) * VOXEL_STEP;
        out[outLen++] = x1; out[outLen++] = yTop; out[outLen++] = z0 + dz;
        out[outLen++] = x1; out[outLen++] = yBot; out[outLen++] = z0 + dz + run;
        out[outLen++] = Float.intBitsToFloat(sideCol); out[outLen++] = Float.intBitsToFloat(1);
      }
      dz += run;
    }

    for (int dz = 0; dz != d; ) {
      int wd;
      if (lx > 0) {
        int cIdx = ((lz + dz) << 4) + lx - 1;
        VoxelBrick wb = batch.surfaceBricks[cIdx];
        wd = batch.hasWater(cIdx) ? ((wb != null && !wb.canFastRender()) ? 0 : deltas[cIdx]) : -1;
      } else {
        wd = sampleBatchNeighborDelta(batch.westBatch, batch.cx - 1, batch.cz, 15, lz + dz, delta, deepEnabled, t, waveAmp);
      }
      int wBot = (delta > wd) ? wd : 99;
      int run = 1;
      while (d > (dz + run)) {
        int nd;
        if (lx > 0) {
          int nIdx = ((lz + dz + run) << 4) + lx - 1;
          VoxelBrick nwb = batch.surfaceBricks[nIdx];
          nd = batch.hasWater(nIdx) ? ((nwb != null && !nwb.canFastRender()) ? 0 : deltas[nIdx]) : -1;
        } else {
          nd = sampleBatchNeighborDelta(batch.westBatch, batch.cx - 1, batch.cz, 15, lz + dz + run, delta, deepEnabled, t, waveAmp);
        }
        if (((delta > nd) ? nd : 99) != wBot) break;
        run++;
      }
      if (wBot != 99) {
        float yBot = wyBase + (15 + wBot) * VOXEL_STEP;
        out[outLen++] = x0; out[outLen++] = yTop; out[outLen++] = z0 + dz;
        out[outLen++] = x0; out[outLen++] = yBot; out[outLen++] = z0 + dz + run;
        out[outLen++] = Float.intBitsToFloat(sideCol); out[outLen++] = Float.intBitsToFloat(2);
      }
      dz += run;
    }

    for (int dx = 0; dx != w; ) {
      int sd;
      if (16 > (lz + d)) {
        int cIdx = ((lz + d) << 4) + lx + dx;
        VoxelBrick sb = batch.surfaceBricks[cIdx];
        sd = batch.hasWater(cIdx) ? ((sb != null && !sb.canFastRender()) ? 0 : deltas[cIdx]) : -1;
      } else {
        sd = sampleBatchNeighborDelta(batch.southBatch, batch.cx, batch.cz + 1, lx + dx, 0, delta, deepEnabled, t, waveAmp);
      }
      int sBot = (delta > sd) ? sd : 99;
      int run = 1;
      while (w > (dx + run)) {
        int nd;
        if (16 > (lz + d)) {
          int nIdx = ((lz + d) << 4) + lx + dx + run;
          VoxelBrick nsb = batch.surfaceBricks[nIdx];
          nd = batch.hasWater(nIdx) ? ((nsb != null && !nsb.canFastRender()) ? 0 : deltas[nIdx]) : -1;
        } else {
          nd = sampleBatchNeighborDelta(batch.southBatch, batch.cx, batch.cz + 1, lx + dx + run, 0, delta, deepEnabled, t, waveAmp);
        }
        if (((delta > nd) ? nd : 99) != sBot) break;
        run++;
      }
      if (sBot != 99) {
        float yBot = wyBase + (15 + sBot) * VOXEL_STEP;
        out[outLen++] = x0 + dx; out[outLen++] = yTop; out[outLen++] = z1;
        out[outLen++] = x0 + dx + run; out[outLen++] = yBot; out[outLen++] = z1;
        out[outLen++] = Float.intBitsToFloat(sideCol); out[outLen++] = Float.intBitsToFloat(3);
      }
      dx += run;
    }

    for (int dx = 0; dx != w; ) {
      int nd0;
      if (lz > 0) {
        int cIdx = ((lz - 1) << 4) + lx + dx;
        VoxelBrick nb = batch.surfaceBricks[cIdx];
        nd0 = batch.hasWater(cIdx) ? ((nb != null && !nb.canFastRender()) ? 0 : deltas[cIdx]) : -1;
      } else {
        nd0 = sampleBatchNeighborDelta(batch.northBatch, batch.cx, batch.cz - 1, lx + dx, 15, delta, deepEnabled, t, waveAmp);
      }
      int nBot = (delta > nd0) ? nd0 : 99;
      int run = 1;
      while (w > (dx + run)) {
        int nd;
        if (lz > 0) {
          int nIdx = ((lz - 1) << 4) + lx + dx + run;
          VoxelBrick nnb = batch.surfaceBricks[nIdx];
          nd = batch.hasWater(nIdx) ? ((nnb != null && !nnb.canFastRender()) ? 0 : deltas[nIdx]) : -1;
        } else {
          nd = sampleBatchNeighborDelta(batch.northBatch, batch.cx, batch.cz - 1, lx + dx + run, 15, delta, deepEnabled, t, waveAmp);
        }
        if (((delta > nd) ? nd : 99) != nBot) break;
        run++;
      }
      if (nBot != 99) {
        float yBot = wyBase + (15 + nBot) * VOXEL_STEP;
        out[outLen++] = x0 + dx; out[outLen++] = yTop; out[outLen++] = z0;
        out[outLen++] = x0 + dx + run; out[outLen++] = yBot; out[outLen++] = z0;
        out[outLen++] = Float.intBitsToFloat(sideCol); out[outLen++] = Float.intBitsToFloat(4);
      }
      dx += run;
    }
    return outLen;
  }


  private void stepProceduralTideRules(double camX, double camZ) {
    if (!AmbianceClientSettings.isCoastalWavesEnabled() || 0 >= AmbianceClientSettings.getMaxCoastalWaves()) {
      coastalPulses.clear();
      return;
    }
    if (brickList.isEmpty()) return;

    int baseWaterY = Integer.MIN_VALUE;
    for (int i = 0, n = brickList.size(); i != n; i++) {
      VoxelBrick b = brickList.get(i);
      if (!b.isAirBrick() && !b.isBeachSwash()) {
        baseWaterY = b.by;
        break;
      }
    }
    if (baseWaterY == Integer.MIN_VALUE) return;

    tidePulseCounter++;
    int maxParentWaves = AmbianceClientSettings.getMaxCoastalWaves();
    int maxTotalPulses = Math.max(4, maxParentWaves * 2);
    float spawnDiameter = AmbianceClientSettings.getCoastalSpawnRadiusMeters() * 2.0f;
    int maxSwash = AmbianceClientSettings.getMaxSwashReachBlocks();
    int maxSplit = AmbianceClientSettings.getShoreWaveMaxSplit();

    if ((tidePulseCounter % 6) == 0 && maxParentWaves > coastalPulses.size()) {
      int seed = tidePulseCounter * 1103515245 + 12345;
      for (int attempt = 0; attempt != 32; attempt++) {
        seed = seed * 1664525 + 1013904223;
        float ox = (((seed >>> 8) & 1023) / 1023.0f - 0.5f) * spawnDiameter;
        float oz = (((seed >>> 18) & 1023) / 1023.0f - 0.5f) * spawnDiameter;
        VoxelBrick greenBrick = getBrick(Mth.floor(camX + ox), baseWaterY, Mth.floor(camZ + oz));
        if (greenBrick == null || greenBrick.isAirBrick() || greenBrick.isBeachSwash()) continue;
        if (greenBrick.waveLockTimer > 0) continue;
        if (2.0f > greenBrick.exactShoreDist || greenBrick.exactShoreDist > 3.5f) continue;
        if (0.01f >= (greenBrick.shoreDirX * greenBrick.shoreDirX + greenBrick.shoreDirZ * greenBrick.shoreDirZ)) continue;

        seed = seed * 1664525 + 1013904223;
        float fullWidth = 4.0f + (((seed >>> 8) & 1023) / 1023.0f) * 10.0f;
        int rawWaveReach = (7.0f >= fullWidth) ? 1 : 2;
        CoastalWavePulse p = new CoastalWavePulse();
        p.waterY = greenBrick.by;
        p.x = greenBrick.bx + 0.5f;
        p.z = greenBrick.bz + 0.5f;
        p.vx = greenBrick.shoreDirX * 0.18f;
        p.vz = greenBrick.shoreDirZ * 0.18f;
        p.crestHalfWidth = fullWidth * 0.5f;
        p.contourElev = greenBrick.seabedElevation;
        p.strength = 2.4f;
        p.maxWaveLandBlocks = Math.min(maxSwash, rawWaveReach);
        p.maxWakeLandBlocks = Math.min(maxSwash, rawWaveReach + 1);
        p.life = 28;
        coastalPulses.add(p);
        lockCoastalZone(p.waterY, p.x, p.z, p.crestHalfWidth + 2.0f, 65);
        break;
      }
    }

    int seed = tidePulseCounter * 747796405 + 289133645;
    for (int i = coastalPulses.size() - 1; i >= 0; i--) {
      CoastalWavePulse p = coastalPulses.get(i);
      p.x += p.vx;
      p.z += p.vz;
      p.life--;
      if (p.isShoreWave && p.shrinkPerTick > 0.0f) p.crestHalfWidth -= p.shrinkPerTick;
      if (0 >= p.life || 0.25f > p.crestHalfWidth) {
        coastalPulses.remove(i);
        continue;
      }

      int bx = Mth.floor(p.x), bz = Mth.floor(p.z);
      VoxelBrick cur = getBrick(bx, p.waterY, bz);
      if (cur == null || cur.isAirBrick()) cur = getBrick(bx, p.waterY + 1, bz);
      if (cur == null || cur.isAirBrick() || cur.exactShoreDist > 4.0f) {
        coastalPulses.remove(i);
        continue;
      }
      if (p.isShoreWave && cur.isBeachSwash() && cur.swashDepth > p.maxWaveLandBlocks) {
        coastalPulses.remove(i);
        continue;
      }

      lockCoastalZone(p.waterY, p.x, p.z, p.crestHalfWidth + 1.5f, 14);
      if (!p.isShoreWave && (cur.shoreDirX * cur.shoreDirX + cur.shoreDirZ * cur.shoreDirZ) > 0.01f) {
        float spd = Mth.sqrt(p.vx * p.vx + p.vz * p.vz);
        p.vx = Mth.lerp(0.30f, p.vx, cur.shoreDirX * spd);
        p.vz = Mth.lerp(0.30f, p.vz, cur.shoreDirZ * spd);
      }

      if (!p.isShoreWave && (cur.isShore() || 1.5f >= cur.exactShoreDist) && !cur.isBeachSwash()) {
        coastalPulses.remove(i);
        seed = seed * 1664525 + 1013904223;
        int splitCount = 1 + (((seed >>> 16) & 7) % maxSplit);
        float tangentX = -p.vz, tangentZ = p.vx;
        float tLen = Mth.sqrt(tangentX * tangentX + tangentZ * tangentZ);
        if (tLen > 1e-4f) {
          tangentX /= tLen;
          tangentZ /= tLen;
        }

        for (int s = 0; s != splitCount && maxTotalPulses > coastalPulses.size(); s++) {
          seed = seed * 1664525 + 1013904223; float rStart = ((seed >>> 8) & 1023) / 1023.0f;
          seed = seed * 1664525 + 1013904223; float rEnd = ((seed >>> 8) & 1023) / 1023.0f;
          seed = seed * 1664525 + 1013904223; float rSpeed = ((seed >>> 8) & 1023) / 1023.0f;
          float frac = (splitCount == 1) ? ((rStart - 0.5f) * 0.4f) : ((s / (float) (splitCount - 1)) - 0.5f);
          float startHalfW = Mth.clamp(p.crestHalfWidth * (0.25f + rStart * 0.50f), 0.65f, Math.max(0.70f, p.crestHalfWidth * 0.80f));
          float endHalfW = Mth.clamp(startHalfW * (0.15f + rEnd * 0.45f), 0.25f, startHalfW * 0.75f);
          int childLife = 12 + p.maxWaveLandBlocks * 4 + Math.round(rSpeed * 6.0f);
          float speedMult = 1.02f + rSpeed * 0.22f;

          CoastalWavePulse sw = new CoastalWavePulse();
          sw.waterY = p.waterY;
          sw.x = p.x + tangentX * (frac * p.crestHalfWidth * 1.15f);
          sw.z = p.z + tangentZ * (frac * p.crestHalfWidth * 1.15f);
          sw.vx = p.vx * speedMult;
          sw.vz = p.vz * speedMult;
          sw.crestHalfWidth = startHalfW;
          sw.shrinkPerTick = (startHalfW - endHalfW) / childLife;
          sw.strength = 3.8f;
          sw.maxWaveLandBlocks = p.maxWaveLandBlocks;
          sw.maxWakeLandBlocks = p.maxWakeLandBlocks;
          sw.isShoreWave = true;
          sw.life = childLife;
          coastalPulses.add(sw);
        }
        continue;
      }
      stampWavePulse(p);
    }
  }

  private void lockCoastalZone(int baseWaterY, float wx, float wz, float radius, int lockTicks) {
    int minBx = Mth.floor(wx - radius), maxBx = Mth.floor(wx + radius);
    int minBz = Mth.floor(wz - radius), maxBz = Mth.floor(wz + radius);
    float rSq = radius * radius;
    for (int bx = minBx; maxBx >= bx; bx++) {
      for (int bz = minBz; maxBz >= bz; bz++) {
        float dx = (bx + 0.5f) - wx, dz = (bz + 0.5f) - wz;
        if ((dx * dx + dz * dz) > rSq) continue;
        VoxelBrick b = getBrick(bx, baseWaterY, bz);
        if (b != null && !b.isAirBrick() && lockTicks > b.waveLockTimer) {
          b.waveLockTimer = (short) lockTicks;
          registerActivePhysicsBrick(b);
        }
      }
    }
  }

  private static float getEffectiveContourElev(VoxelBrick b) {
    if (b == null || b.isAirBrick()) return 6.4f;
    if (b.isBeachSwash()) return 6.0f + Math.max(1, b.swashDepth) * 0.42f;
    return b.seabedElevation;
  }


  private void stampWavePulse(CoastalWavePulse p) {
    float forwardReach = p.isShoreWave ? (0.75f + p.maxWakeLandBlocks * 0.45f) : 0.75f;
    float radius = p.crestHalfWidth + forwardReach + 0.75f;
    int minBx = Mth.floor(p.x - radius), maxBx = Mth.floor(p.x + radius);
    int minBz = Mth.floor(p.z - radius), maxBz = Mth.floor(p.z + radius);
    float len = Mth.sqrt(p.vx * p.vx + p.vz * p.vz);
    float nx = len > 1e-4f ? p.vx / len : 1.0f, nz = len > 1e-4f ? p.vz / len : 0.0f;
    float tx = -nz, tz = nx;

    for (int bx = minBx; maxBx >= bx; bx++) {
      for (int bz = minBz; maxBz >= bz; bz++) {
        VoxelBrick b = getBrick(bx, p.waterY, bz);
        if (b == null || b.isAirBrick()) b = getBrick(bx, p.waterY + 1, bz);
        if (b == null || b.isAirBrick()) continue;

        if (!b.isBeachSwash() && b.exactShoreDist > 3.5f) continue;
        if (b.isBeachSwash() && b.swashDepth > p.maxWakeLandBlocks) continue;

        float centerElev = getEffectiveContourElev(b);
        float dElevDx = (getEffectiveContourElev(b.east) - getEffectiveContourElev(b.west)) * 0.5f;
        float dElevDz = (getEffectiveContourElev(b.south) - getEffectiveContourElev(b.north)) * 0.5f;
        WakeWaveField wf = null;

        for (int z = 0; z != 16; z++) {
          float fz = ((z + 0.5f) * VOXEL_STEP) - 0.5f;
          float dz = (bz + 0.5f + fz) - p.z;
          for (int x = 0; x != 16; x++) {
            float fx = ((x + 0.5f) * VOXEL_STEP) - 0.5f;
            float dx = (bx + 0.5f + fx) - p.x;
            float alongRatio = Math.abs(dx * tx + dz * tz) / p.crestHalfWidth;
            if (alongRatio > 1.0f) continue;

            float widthFalloff = (1.0f - alongRatio * alongRatio);
            widthFalloff *= widthFalloff;

            float val;
            if (p.isShoreWave) {
              float bowLag = alongRatio * alongRatio * (forwardReach * 0.55f);
              float signedForward = (dx * nx + dz * nz) + bowLag;
              if (-0.55f > signedForward || signedForward > forwardReach) continue;
              float normDist = (signedForward >= 0.0f) ? (signedForward / forwardReach) : (-signedForward / 0.55f);
              val = p.strength * (1.0f - normDist * normDist) * widthFalloff;
            } else {
              float elevDiff = Math.abs((centerElev + fx * dElevDx + fz * dElevDz) - p.contourElev);
              if (elevDiff > 0.85f) continue;
              val = p.strength * (1.0f - elevDiff / 0.85f) * widthFalloff;
            }
            if (0.35f >= val) continue;
            if (wf == null) {
              wf = b.getOrCreateWakeField();
              b.wakeUp(14);
            }
            int idx = (z + 1) * 18 + (x + 1);
            if (val > wf.initialValues[idx]) wf.initialValues[idx] = val;
          }
        }
      }
    }
  }

  private void processWakesInteractions(ClientLevel level, double camX, double camZ) {
    float wakeDist = AmbianceClientSettings.getEntityWakeDistMeters();
    float wakeMult = AmbianceClientSettings.getPlayerWakeMultiplier();
    if (0.0f >= wakeDist || 0.0f >= wakeMult) return;
    float maxWakeDistSq = wakeDist * wakeDist;
    boolean allowSplash = AmbianceClientSettings.isSplashDropletsEnabled();
    int epoch = ++trackerEpoch;
    for (Entity entity : level.entitiesForRendering()) {
      if (entity.isSpectator() || entity instanceof FishingHook) continue;
      double ex = entity.getX(), ez = entity.getZ();
      if (((ex - camX) * (ex - camX) + (ez - camZ) * (ez - camZ)) > maxWakeDistSq) continue;
      AABB box = entity.getBoundingBox();
      int bx = Mth.floor(ex), bz = Mth.floor(ez);
      VoxelBrick surfaceBrick = null;
      int minBy = Mth.floor(box.minY - 0.35);
      int maxBy = Mth.floor(box.maxY + 0.25);
      for (int by = minBy; maxBy >= by; by++) {
        VoxelBrick b = getBrick(bx, by, bz);
        if (b != null && !b.isAirBrick() && !b.isBeachSwash() && !b.isEmpty()) {
          float wy = b.by + (b.topLayer + 1) * VOXEL_STEP;
          if (box.maxY >= b.by && (wy + 0.35f) >= box.minY) {
            surfaceBrick = b;
            break;
          }
        }
      }
      EntityWakeState st = entityStates.get(entity.getId());
      if (st == null) {
        st = new EntityWakeState(ex, entity.getY(), ez, surfaceBrick != null);
        entityStates.put(entity.getId(), st);
      }
      st.lastSeenEpoch = epoch;
      double numVx = ex - st.prevX, numVy = entity.getY() - st.prevY, numVz = ez - st.prevZ;
      double distSq = numVx * numVx + numVz * numVz;
      if (surfaceBrick != null && 16.0 >= distSq) {
        int waterY = surfaceBrick.by;
        double horizVel = Math.sqrt(distSq);
        double vertVel = Math.abs(numVy);
        if (!st.wasOnSurface) {
          injectWakeSplashNodes(entity, waterY, SPLASH_STRENGTH * wakeMult, Math.max(0.15, vertVel));
          if (allowSplash && vertVel > 0.12) launchAirSplashDroplets(surfaceBrick, ex, ez, (float) vertVel * wakeMult);
        }
        if (entity instanceof Boat boat) {
          injectWakeBoatPaddles(boat, waterY, horizVel * wakeMult);
        }
        if (horizVel > 1.0e-3) {
          injectWakeThickTrail(st.prevX, st.prevZ, ex, ez, waterY, INITIAL_STRENGTH * wakeMult, horizVel, entity.getBbWidth());
          float dirX = (float) (numVx / horizVel);
          float dirZ = (float) (numVz / horizVel);
          injectBasinWakeWave(surfaceBrick, dirX, dirZ, (float) (horizVel * wakeMult * 0.65));
        }
      } else if (st.wasOnSurface && surfaceBrick == null && Math.abs(numVy) > 0.1) {
        int waterY = Mth.floor(st.prevY);
        injectWakeSplashNodes(entity, waterY, SPLASH_STRENGTH * wakeMult, Math.abs(numVy));
      }
      st.prevX = ex; st.prevY = entity.getY(); st.prevZ = ez;
      st.wasOnSurface = (surfaceBrick != null);
    }
    if ((epoch & 31) == 0 && !entityStates.isEmpty()) {
      var it = entityStates.int2ObjectEntrySet().fastIterator();
      while (it.hasNext()) if (it.next().getValue().lastSeenEpoch != epoch) it.remove();
    }
  }

  private void injectBasinWakeWave(VoxelBrick center, float dirX, float dirZ, float addedEnergy) {
    for (int dz = -6; 6 >= dz; dz++) {
      for (int dx = -6; 6 >= dx; dx++) {
        VoxelBrick b = getBrick(center.bx + dx, center.by, center.bz + dz);
        if (b != null && !b.isAirBrick() && !b.isBeachSwash() && b.basinStamp == center.basinStamp) {
          b.basinWakeEnergy = Math.min(1.0f, b.basinWakeEnergy + addedEnergy);
          b.basinWakeDirX = dirX;
          b.basinWakeDirZ = dirZ;
          registerActivePhysicsBrick(b);
        }
      }
    }
  }


  private void setWakeSubPixel(int px, int waterY, int pz, float value) {
    int bx = px >> 4;
    int bz = pz >> 4;
    int lx = px & 15;
    int lz = pz & 15;
    for (int oz = -1; 1 >= oz; oz++) {
      int spz = lz + oz;
      int tbx = bx;
      int tbz = bz;
      if (0 > spz) { tbz--; spz += 16; }
      else if (spz >= 16) { tbz++; spz -= 16; }
      for (int ox = -1; 1 >= ox; ox++) {
        int spx = lx + ox;
        int fbx = tbx;
        if (0 > spx) { fbx--; spx += 16; }
        else if (spx >= 16) { fbx++; spx -= 16; }
        VoxelBrick b = getBrick(fbx, waterY, tbz);
        if (b == null || b.isAirBrick() || b.isBeachSwash()) continue;
        boolean newlyWoken = (b.wakeField == null && b.awakeTimer == 0);
        WakeWaveField wf = b.getOrCreateWakeField();
        b.wakeUp(20);
        registerActivePhysicsBrick(b);
        wf.initialValues[(spz + 1) * 18 + (spx + 1)] = value;
        if (newlyWoken) {
          long cKey = (((long) fbx) << 32) ^ (tbz & 0xFFFFFFFFL);
          ChunkRenderBatch batch = chunkBatches.get(cKey);
          if (batch != null) {
            int cell = ((tbz & 15) << 4) | (fbx & 15);
            VoxelBrick sb = batch.surfaceBricks[cell];
            if (sb != null) sb.wakeUp(20);
          }
          lastAsyncWaveTick = Long.MIN_VALUE;
        }
      }
    }
  }


  private void injectBresenhamSubPixels(int x1, int z1, int x2, int z2, int waterY, float strength, double velocity) {
    float val = (float) (strength * velocity);
    if (1.0f > val) return;
    int dx = x2 - x1;
    int dz = z2 - z1;
    int stepX = dx >= 0 ? 1 : -1;
    int stepZ = dz >= 0 ? 1 : -1;
    int absX = Math.abs(dx);
    int absZ = Math.abs(dz);
    if (absX >= absZ) {
      int err = 0;
      int z = z1;
      for (int x = x1; x != x2 + stepX; x += stepX) {
        setWakeSubPixel(x, waterY, z, val);
        err += absZ * 2;
        if (err >= absX) {
          z += stepZ;
          err -= absX * 2;
        }
      }
    } else {
      int err = 0;
      int x = x1;
      for (int z = z1; z != z2 + stepZ; z += stepZ) {
        setWakeSubPixel(x, waterY, z, val);
        err += absX * 2;
        if (err >= absZ) {
          x += stepX;
          err -= absZ * 2;
        }
      }
    }
  }

  private void injectWakeThickTrail(double fromX, double fromZ, double toX, double toZ, int waterY, float strength, double velocity, float width) {
    double dx = toX - fromX;
    double dz = toZ - fromZ;
    if ((dx * dx + dz * dz) > 16.0) return;
    int x1 = Mth.floor(fromX * 16.0);
    int z1 = Mth.floor(fromZ * 16.0);
    int x2 = Mth.floor(toX * 16.0);
    int z2 = Mth.floor(toZ * 16.0);
    int w = (int) (0.8f * width * 16.0f * 0.5f);
    double len = Math.sqrt(dx * dx + dz * dz);
    if (1.0e-5 > len) return;
    double nx = -dz / len;
    double nz = dx / len;
    for (int i = -w; w >= i; i++) {
      int ox = Mth.floor(nx * i);
      int oz = Mth.floor(nz * i);
      injectBresenhamSubPixels(x1 + ox, z1 + oz, x2 + ox, z2 + oz, waterY, strength, velocity);
    }
  }

  private void injectWakeSplashNodes(Entity entity, int waterY, float strength, double verticalVel) {
    int w = (int) (0.8f * entity.getBbWidth() * 16.0f * 0.5f);
    int cx = (int) (entity.getX() * 16.0);
    int cz = (int) (entity.getZ() * 16.0);
    float val = (float) (strength * verticalVel);
    if (1.0f > val) return;
    for (int dz = -w; w >= dz; dz++) {
      for (int dx = -w; w >= dx; dx++) {
        if ((w * w) >= (dx * dx + dz * dz)) {
          setWakeSubPixel(cx + dx, waterY, cz + dz, val);
        }
      }
    }
  }

  private void injectWakeBoatPaddles(Boat boat, int waterY, double velocity) {
    float paddleSpeed = Mth.PI / 8.0f;
    float paddleSoundTime = Mth.PI / 4.0f;
    for (int i = 0; 2 > i; i++) {
      if (boat.getPaddleState(i)) {
        double phase = boat.getRowingTime(i, 1.0f) % (2.0 * Math.PI);
        if (phase >= paddleSpeed * 0.5f && (paddleSoundTime + paddleSpeed) >= phase) {
          var rot = boat.getViewVector(1.0f);
          double px = boat.getX() + (i == 1 ? -rot.z : rot.z);
          double pz = boat.getZ() + (i == 1 ? rot.x : -rot.x);
          double toX = px + rot.x * velocity * 2.0;
          double toZ = pz + rot.z * velocity * 2.0;
          injectBresenhamSubPixels(
            Mth.floor(px * 16.0), Mth.floor(pz * 16.0),
            Mth.floor(toX * 16.0), Mth.floor(toZ * 16.0),
            waterY, PADDLE_STRENGTH, velocity
          );
        }
      }
    }
  }


  private void launchAirSplashDroplets(VoxelBrick surface, double wx, double wz, float speed) {
    VoxelBrick air = surface.above;
    if (air == null || !air.isAirBrick()) return;
    air.ensureDetailArrays();
    int drops = Mth.clamp(Math.round(speed * 18.0f), 4, 18);
    int seed = Float.floatToRawIntBits((float) wx) ^ Float.floatToRawIntBits((float) wz) ^ tickParity;
    for (int i = 0; i != drops; i++) {
      seed = seed * 1664525 + 1013904223;
      int lx = ((Mth.floor((wx - surface.bx) * 16.0f) + ((seed >>> 8) & 7) - 3) & 15);
      int lz = ((Mth.floor((wz - surface.bz) * 16.0f) + ((seed >>> 12) & 7) - 3) & 15);
      int ly = Mth.clamp(1 + ((seed >>> 16) % Math.max(2, Math.round(speed * 12.0f))), 1, 8);
      int rowIdx = (ly << 4) + lz, bit = 1 << lx;
      if ((air.solid[rowIdx] & bit) == 0) {
        air.bits[rowIdx] |= bit;
        air.setFlag(VoxelBrick.FLAG_EMPTY, false);
        air.wakeUp(16);
        registerActivePhysicsBrick(air);
      }
    }
  }

  private void stepWaveAndVoxelPhysics(ClientLevel level) {
    tickParity = (tickParity + 1) & 3;
    int[] dirX = { -1, 1, 0, 0 };
    int swashStep = Math.round(currentTideTime * 6.0f);
    boolean swashDirty = (swashStep != lastSwashStep);
    if (swashDirty) lastSwashStep = swashStep;

    for (int i = 0; activePhysicsBricks.size() > i; i++) {
      VoxelBrick b = activePhysicsBricks.get(i);
      WakeWaveField wf = b.wakeField;
      if (wf == null) continue;
      wf.advance();
      if (!b.isAirBrick()) {
        if (b.north != null && !b.north.isAirBrick() && b.north.wakeField == null && wf.hasNorthEnergy()) { b.north.getOrCreateWakeField(); b.north.wakeUp(10); registerActivePhysicsBrick(b.north); }
        if (b.south != null && !b.south.isAirBrick() && b.south.wakeField == null && wf.hasSouthEnergy()) { b.south.getOrCreateWakeField(); b.south.wakeUp(10); registerActivePhysicsBrick(b.south); }
        if (b.west  != null && !b.west.isAirBrick()  && b.west.wakeField  == null && wf.hasWestEnergy())  { b.west.getOrCreateWakeField();  b.west.wakeUp(10);  registerActivePhysicsBrick(b.west); }
        if (b.east  != null && !b.east.isAirBrick()  && b.east.wakeField  == null && wf.hasEastEnergy())  { b.east.getOrCreateWakeField();  b.east.wakeUp(10);  registerActivePhysicsBrick(b.east); }
      }
    }
    for (int i = 0, n = activePhysicsBricks.size(); i != n; i++) {
      VoxelBrick b = activePhysicsBricks.get(i);
      if (b.wakeField != null) {
        b.wakeField.syncHalos(
          b.north != null ? b.north.wakeField : null, b.south != null ? b.south.wakeField : null,
          b.east  != null ? b.east.wakeField  : null, b.west  != null ? b.west.wakeField  : null
        );
      }
    }

    int baseTop = 14;
    boolean allowBackwash = AmbianceClientSettings.isBeachBackwashEnabled();
    boolean allowSplash = AmbianceClientSettings.isSplashDropletsEnabled();

    for (int i = activePhysicsBricks.size() - 1; i >= 0; i--) {
      VoxelBrick brick = activePhysicsBricks.get(i);
      if (brick.listIndex < 0) {
        brick.setFlag(VoxelBrick.FLAG_ACTIVE_PHYS, false);
        activePhysicsBricks.remove(i);
        continue;
      }

      boolean wasAwake = brick.awakeTimer > 0;
      if (wasAwake) brick.awakeTimer--;
      if (brick.waveLockTimer > 0) brick.waveLockTimer--;

      if (!brick.isAirBrick()) {
        if (brick.basinWakeEnergy > 0.001f) {
          brick.basinWakeEnergy *= 0.965f;
          if (0.01f >= brick.basinWakeEnergy) brick.basinWakeEnergy = 0.0f;
        }

        WakeWaveField wf = brick.wakeField;
        if (wf != null) {
          wf.solve(WAKE_ALPHA, WAKE_BETA);
          if (wf.isQuiet(0.22f)) {
            brick.wakeField = null; brick.awakeTimer = 0;
            if (brick.isBeachSwash()) {
              if (brick.hasSwashWater() && allowBackwash) brick.tickSwashRetraction(); else brick.clearSwashBits();
              continue;
            }
          } else {
            brick.wakeUp(6);
            if (!brick.isBeachSwash()) brick.topLayer = (byte) baseTop;
            brick.setFlag(VoxelBrick.FLAG_EMPTY, false);
            wf.applyToVoxelBrick(brick, brick.topLayer);
            continue;
          }
        }
        if (brick.isBeachSwash()) {
          if (brick.hasSwashWater() && brick.swashWetTimer != null) {
            if (allowBackwash) brick.tickSwashRetraction();
            else brick.clearSwashBits();
          } else if (swashDirty) {
            updateSmoothBeachSwash(brick, currentTideTime);
          }
          continue;
        }

        if (brick.awakeTimer == 0 && !wasAwake && brick.topLayer == baseTop) {
          if (brick.waveLockTimer == 0 && brick.basinWakeEnergy == 0.0f) {
            brick.setFlag(VoxelBrick.FLAG_ACTIVE_PHYS, false);
            activePhysicsBricks.remove(i);
          }
          continue;
        }
        brick.topLayer = (byte) baseTop;
        brick.setFlag(VoxelBrick.FLAG_EMPTY, false);
        short[] bArr = brick.ensureBits();
        short[] sArr = brick.solid;
        for (int y = 11; 15 >= y; y++) {
          int rowBase = y << 4;
          if (baseTop >= y) {
            if (sArr == null) Arrays.fill(bArr, rowBase, rowBase + 16, (short) 0xFFFF);
            else for (int z = 0; 16 != z; z++) bArr[rowBase + z] |= (short) (0xFFFF & ~sArr[rowBase + z]);
          } else {
            Arrays.fill(bArr, rowBase, rowBase + 16, (short) 0);
          }
        }
        continue;
      }

      if (!allowSplash) {
        if (!brick.isEmpty()) {
          if (brick.bits != null) Arrays.fill(brick.bits, (short) 0);
          brick.setFlag(VoxelBrick.FLAG_EMPTY, true);
        }
        brick.awakeTimer = 0;
        brick.setFlag(VoxelBrick.FLAG_ACTIVE_PHYS, false);
        activePhysicsBricks.remove(i);
        continue;
      }
      if (brick.awakeTimer == 0 || brick.isEmpty() || brick.bits == null) {
        brick.setFlag(VoxelBrick.FLAG_ACTIVE_PHYS, false);
        activePhysicsBricks.remove(i);
        continue;
      }
      boolean anyBit = false;
      short[] bArr = brick.bits;
      short[] sArr = brick.ensureSolid();
      for (int y = 0; 16 != y; y++) {
        for (int z = 0; 16 != z; z++) {
          int rowIdx = (y << 4) + z, row = bArr[rowIdx] & 0xFFFF;
          if (row == 0) continue;
          anyBit = true;
          if (y > 0) {
            int belowIdx = ((y - 1) << 4) + z;
            int fall = row & ~((bArr[belowIdx] | sArr[belowIdx]) & 0xFFFF);
            if (fall != 0) {
              bArr[rowIdx] &= ~fall; bArr[belowIdx] |= fall; row &= ~fall;
            }
          } else if (brick.below != null) { bArr[rowIdx] = 0; row = 0; }
          if (row != 0 && 15 > y) {
            int d = (y + z + tickParity) & 3;
            if (dirX[d] != 0) {
              int shifted = (dirX[d] > 0) ? ((row << 1) & 0xFFFE) : ((row >>> 1) & 0x7FFF);
              int move = shifted & ~((bArr[rowIdx] | sArr[rowIdx]) & 0xFFFF);
              if (move != 0) bArr[rowIdx] = (short) ((bArr[rowIdx] & ~((dirX[d] > 0) ? (move >>> 1) : (move << 1))) | move);
            }
          }
        }
      }
      brick.setFlag(VoxelBrick.FLAG_EMPTY, !anyBit);
    }
  }



  public static void updateSmoothBeachSwash(VoxelBrick brick, float timeSeconds) {
    if ((brick.flags & VoxelBrick.FLAG_SWASH) == 0) return;
    brick.ensureDetailArrays();

    VoxelBrick waterAdj = (brick.north != null && (brick.north.flags & (VoxelBrick.FLAG_AIR | VoxelBrick.FLAG_SWASH)) == 0) ? brick.north
                        : (brick.south != null && (brick.south.flags & (VoxelBrick.FLAG_AIR | VoxelBrick.FLAG_SWASH)) == 0) ? brick.south
                        : (brick.east  != null && (brick.east.flags  & (VoxelBrick.FLAG_AIR | VoxelBrick.FLAG_SWASH)) == 0) ? brick.east : brick.west;
    if (waterAdj != null) {
      WaterWaveRule adjRule = (waterAdj.activeRule != null) ? waterAdj.activeRule : WaterRuleRegistry.resolve(waterAdj);
      if (!adjRule.allowsBeachSwash(waterAdj)) {
        brick.clearSwashBits();
        return;
      }
    }

    int swashFloorY = 0;
    while (14 > swashFloorY && (brick.solid[swashFloorY << 4] & 0xFFFF) == 0xFFFF) swashFloorY++;

    int rBase = swashFloorY << 4;
    Arrays.fill(brick.bits, rBase, rBase + 16, (short) 0);
    Arrays.fill(brick.tone0, rBase, rBase + 16, (short) 0);
    Arrays.fill(brick.tone1, rBase, rBase + 16, (short) 0);
    Arrays.fill(brick.tone2, rBase, rBase + 16, (short) 0);

    int maxSwash = AmbianceClientSettings.getMaxSwashReachBlocks();
    if (brick.swashDepth > Math.max(1, Math.min(2, maxSwash))) {
      brick.flags = (brick.flags & ~VoxelBrick.FLAG_HAS_SWASH) | VoxelBrick.FLAG_EMPTY;
      return;
    }

    VoxelBrick sampleBrick = (waterAdj != null) ? waterAdj : brick;
    float bx0 = brick.bx + 0.03125f, bx1 = brick.bx + 0.96875f;
    float bz0 = brick.bz + 0.03125f, bz1 = brick.bz + 0.96875f;
    float dirX = brick.shoreDirX, dirZ = brick.shoreDirZ;
    float baseInland = brick.swashDepth - 0.5f;

    float d00 = Math.max(0.0f, baseInland - (-0.46875f * dirX - 0.46875f * dirZ));
    float d10 = Math.max(0.0f, baseInland - ( 0.46875f * dirX - 0.46875f * dirZ));
    float d01 = Math.max(0.0f, baseInland - (-0.46875f * dirX + 0.46875f * dirZ));
    float d11 = Math.max(0.0f, baseInland - ( 0.46875f * dirX + 0.46875f * dirZ));

    float h00 = WaterRuleRegistry.evaluateBlendedHeight(sampleBrick, bx0, bz0, -d00 * 0.78f, timeSeconds);
    float h10 = WaterRuleRegistry.evaluateBlendedHeight(sampleBrick, bx1, bz0, -d10 * 0.78f, timeSeconds);
    float h01 = WaterRuleRegistry.evaluateBlendedHeight(sampleBrick, bx0, bz1, -d01 * 0.78f, timeSeconds);
    float h11 = WaterRuleRegistry.evaluateBlendedHeight(sampleBrick, bx1, bz1, -d11 * 0.78f, timeSeconds);

    float maxSwashF = (float) maxSwash;
    boolean anyActive = false;
    for (int z = 0; z != 16; z++) {
      float tz = z * (1.0f / 15.0f);
      float fz = ((z + 0.5f) * VOXEL_STEP) - 0.5f;
      float hTop = h00 + (h10 - h00) * tz;
      float hBot = h01 + (h11 - h01) * tz;
      int rowIdx = rBase + z;
      int rowBits = 0, rowT1 = 0, rowT2 = 0;

      for (int x = 0; x != 16; x++) {
        int bit = 1 << x;
        if ((brick.solid[rowIdx] & bit) != 0) continue;

        float tx = x * (1.0f / 15.0f);
        float fx = ((x + 0.5f) * VOXEL_STEP) - 0.5f;
        float inlandDist = Math.max(0.0f, baseInland - (fx * dirX + fz * dirZ));
        float waveH = hTop + (hBot - hTop) * tx;

        float runUp = Math.min(maxSwashF, 0.12f + Math.max(0.0f, waveH + 0.55f) * 0.52f);
        float margin = runUp - inlandDist;
        if (margin > 0.0f) {
          anyActive = true;
          rowBits |= bit;
          if (0.14f >= margin) rowT2 |= bit;
          else if (0.28f >= margin) rowT1 |= bit;
        }
      }
      brick.bits[rowIdx] = (short) rowBits;
      brick.tone1[rowIdx] = (short) rowT1;
      brick.tone2[rowIdx] = (short) rowT2;
    }
    brick.setFlag(VoxelBrick.FLAG_HAS_SWASH, anyActive);
    brick.setFlag(VoxelBrick.FLAG_EMPTY, !anyActive);
  }


  private static void emitRowSideRuns(VertexConsumer vc, Matrix4f mat, int mask, float baseX, float vy0, float vy1, float fz, boolean isNorth, int col) {
    float[] step = STEP_LUT;
    int[] spans = SPAN_MASKS;
    while (mask != 0) {
      int x0 = Integer.numberOfTrailingZeros(mask);
      int w = Integer.numberOfTrailingZeros(~(mask >>> x0));
      mask &= ~(spans[w] << x0);
      float fx0 = baseX + step[x0];
      float fx1 = baseX + step[x0 + w];
      if (isNorth) {
        UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, fx1, vy1, fz, fx0, vy1, fz, fx0, vy0, fz, fx1, vy0, fz, col);
      } else {
        UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, fx0, vy1, fz, fx1, vy1, fz, fx1, vy0, fz, fx0, vy0, fz, col);
      }
    }
  }

  private void emitBrickGreedyMesh(VertexConsumer vc, Matrix4f mat, VoxelBrick brick, float baseX, float baseY, float baseZ) {
    short[] bits = brick.bits;
    if (bits == null) return;
    brick.ensureDetailArrays();
    short[] solid = brick.solid;
    short[] tone0 = brick.tone0;
    short[] tone1 = brick.tone1;
    short[] tone2 = brick.tone2;

    int flags = brick.flags;
    boolean isAir = (flags & VoxelBrick.FLAG_AIR) != 0;
    boolean isSwash = (flags & VoxelBrick.FLAG_SWASH) != 0;
    int minY = (isAir || isSwash) ? 0 : 13;
    int maxY = isSwash ? 2 : 16;
    int[] palette = brick.wakePalette;
    int sideCol = isSwash ? palette[2] : brick.cachedSideCol;
    int[] expMask = GREEDY_EXP_MASK;
    float[] step = STEP_LUT;
    int[] spans = SPAN_MASKS;

    for (int y = minY; y != maxY; y++) {
      int rowOffset = y << 4;
      int any = 0;
      if (15 > y) {
        int aboveOffset = (y + 1) << 4;
        for (int z = 0; z != 16; z++) {
          int exp = (bits[rowOffset + z] & ~((bits[aboveOffset + z] | solid[aboveOffset + z]))) & 0xFFFF;
          expMask[z] = exp;
          any |= exp;
        }
      } else {
        for (int z = 0; z != 16; z++) {
          int exp = bits[rowOffset + z] & 0xFFFF;
          expMask[z] = exp;
          any |= exp;
        }
      }
      if (any == 0) continue;

      float vy = baseY + step[y + 1];
      float fz0 = baseZ;
      for (int z = 0; z != 16; z++, fz0 += VOXEL_STEP) {
        int mask = expMask[z];
        if (mask == 0) continue;
        if (isAir) {
          int airCol = palette[6];
          while (mask != 0) {
            int x0 = Integer.numberOfTrailingZeros(mask);
            int w = Integer.numberOfTrailingZeros(~(mask >>> x0));
            int spanMask = spans[w] << x0;
            int d = 1;
            while (16 > (z + d) && (expMask[z + d] & spanMask) == spanMask) {
              expMask[z + d] &= ~spanMask;
              d++;
            }
            expMask[z] &= ~spanMask;
            UnifiedVolumetricEngine.renderColorVoxelQuad(
              vc, mat, baseX + step[x0 + w], vy, baseZ + step[z + d],
              baseX + step[x0], vy, baseZ + step[z + d],
              baseX + step[x0], vy, fz0,
              baseX + step[x0 + w], vy, fz0, airCol
            );
            mask = expMask[z];
          }
          continue;
        }

        int b0 = tone0[rowOffset + z] & 0xFFFF;
        int b1 = tone1[rowOffset + z] & 0xFFFF;
        int b2 = tone2[rowOffset + z] & 0xFFFF;
        while (mask != 0) {
          int x0 = Integer.numberOfTrailingZeros(mask);
          int bit0 = 1 << x0;
          int t0 = (b0 & bit0) != 0 ? 0xFFFF : 0;
          int t1 = (b1 & bit0) != 0 ? 0xFFFF : 0;
          int t2 = (b2 & bit0) != 0 ? 0xFFFF : 0;
          int tone = (t0 & 1) | (t1 & 2) | (t2 & 4);

          int sameRow = mask & ~(b0 ^ t0) & ~(b1 ^ t1) & ~(b2 ^ t2);
          int w = Integer.numberOfTrailingZeros(~(sameRow >>> x0));
          int spanMask = spans[w] << x0;
          int exp0 = t0 & spanMask;
          int exp1 = t1 & spanMask;
          int exp2 = t2 & spanMask;

          int d = 1;
          while (16 > (z + d)) {
            int nz = rowOffset + z + d;
            if ((expMask[z + d] & spanMask) != spanMask) break;
            if (((tone0[nz] & spanMask) != exp0) || ((tone1[nz] & spanMask) != exp1) || ((tone2[nz] & spanMask) != exp2)) break;
            expMask[z + d] &= ~spanMask;
            d++;
          }
          expMask[z] &= ~spanMask;
          float fx0 = baseX + step[x0], fx1 = baseX + step[x0 + w];
          float fz1 = baseZ + step[z + d];
          UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, fx1, vy, fz1, fx0, vy, fz1, fx0, vy, fz0, fx1, vy, fz0, palette[tone]);
          mask = expMask[z];
        }
      }
    }
    int[] westByZ = GREEDY_WEST_BY_Z, eastByZ = GREEDY_EAST_BY_Z;
    boolean deepEnabled = frameDeepEnabled;
    float syncTime = frameWaveStep * 0.05f;

    VoxelBrick bn = brick.north, bs = brick.south, bw = brick.west, be = brick.east;
    int nMode = (bn == null || (bn.flags & VoxelBrick.FLAG_AIR) != 0) ? 0
              : ((bn.flags & VoxelBrick.FLAG_SWASH) != 0 ? 1 : (bn.canFastRender() ? 2 : 3));
    int sMode = (bs == null || (bs.flags & VoxelBrick.FLAG_AIR) != 0) ? 0
              : ((bs.flags & VoxelBrick.FLAG_SWASH) != 0 ? 1 : (bs.canFastRender() ? 2 : 3));
    int wMode = (bw == null || (bw.flags & VoxelBrick.FLAG_AIR) != 0) ? 0
              : ((bw.flags & VoxelBrick.FLAG_SWASH) != 0 ? 1 : (bw.canFastRender() ? 2 : 3));
    int eMode = (be == null || (be.flags & VoxelBrick.FLAG_AIR) != 0) ? 0
              : ((be.flags & VoxelBrick.FLAG_SWASH) != 0 ? 1 : (be.canFastRender() ? 2 : 3));

    int nFastTop = (nMode == 2) ? (14 + getBatchCommittedDelta(bn, syncTime, deepEnabled)) : -1;
    int sFastTop = (sMode == 2) ? (14 + getBatchCommittedDelta(bs, syncTime, deepEnabled)) : -1;
    int wFastTop = (wMode == 2) ? (14 + getBatchCommittedDelta(bw, syncTime, deepEnabled)) : -1;
    int eFastTop = (eMode == 2) ? (14 + getBatchCommittedDelta(be, syncTime, deepEnabled)) : -1;

    for (int y = minY; y != maxY; y++) {
      int rowOffset = y << 4;
      int northBorderOcc = (nMode == 0) ? 0
        : (nMode == 2 ? (nFastTop >= y ? 0xFFFF : 0)
        : (nMode == 1 ? (bn.bits != null ? (bn.bits[rowOffset + 15] & 0xFFFF) : 0)
        : (((bn.bits != null ? bn.bits[rowOffset + 15] : 0) | (bn.solid != null ? bn.solid[rowOffset + 15] : 0)) & 0xFFFF)));

      int southBorderOcc = (sMode == 0) ? 0
        : (sMode == 2 ? (sFastTop >= y ? 0xFFFF : 0)
        : (sMode == 1 ? (bs.bits != null ? (bs.bits[rowOffset] & 0xFFFF) : 0)
        : (((bs.bits != null ? bs.bits[rowOffset] : 0) | (bs.solid != null ? bs.solid[rowOffset] : 0)) & 0xFFFF)));

      boolean westFastClosed = (wMode == 2) && (wFastTop >= y);
      boolean westHasBits = (wMode == 1 || wMode == 3) && (bw.bits != null || bw.solid != null);
      boolean eastFastClosed = (eMode == 2) && (eFastTop >= y);
      boolean eastHasBits = (eMode == 1 || eMode == 3) && (be.bits != null || be.solid != null);

      if (northBorderOcc == 0xFFFF && southBorderOcc == 0xFFFF && westFastClosed && eastFastClosed) {
        boolean fullSolid = true;
        for (int z = 0; 16 != z; z++) {
          if ((bits[rowOffset + z] & 0xFFFF) != 0xFFFF) { fullSolid = false; break; }
        }
        if (fullSolid) continue;
      }

      float vy0 = baseY + step[y], vy1 = baseY + step[y + 1];
      int anyWE = 0;
      float fzRow = baseZ;

      for (int z = 0; z != 16; z++, fzRow += VOXEL_STEP) {
        int row = bits[rowOffset + z] & 0xFFFF;
        if (row == 0) { westByZ[z] = 0; eastByZ[z] = 0; continue; }
        int nOcc = (z > 0) ? ((bits[rowOffset + z - 1] | solid[rowOffset + z - 1]) & 0xFFFF) : northBorderOcc;
        int sOcc = (15 > z) ? ((bits[rowOffset + z + 1] | solid[rowOffset + z + 1]) & 0xFFFF) : southBorderOcc;
        int nRun = row & ~nOcc;
        if (nRun != 0) emitRowSideRuns(vc, mat, nRun, baseX, vy0, vy1, fzRow, true, sideCol);
        int sRun = row & ~sOcc;
        if (sRun != 0) emitRowSideRuns(vc, mat, sRun, baseX, vy0, vy1, fzRow + VOXEL_STEP, false, sideCol);

        boolean wClosed = westHasBits ? ((((bw.bits != null ? bw.bits[rowOffset + z] : 0) | (bw.solid != null ? bw.solid[rowOffset + z] : 0)) & 0x8000) != 0) : westFastClosed;
        boolean eClosed = eastHasBits ? ((((be.bits != null ? be.bits[rowOffset + z] : 0) | (be.solid != null ? be.solid[rowOffset + z] : 0)) & 1) != 0) : eastFastClosed;
        int wm = row & ~(((row << 1) & 0xFFFE) | (wClosed ? 1 : 0));
        int em = row & ~(((row >>> 1) & 0x7FFF) | (eClosed ? 0x8000 : 0));
        westByZ[z] = wm;
        eastByZ[z] = em;
        anyWE |= (wm | em);
      }
      if (anyWE == 0) continue;

      for (int z = 0; z != 16; z++) {
        int wm = westByZ[z];
        while (wm != 0) {
          int x = Integer.numberOfTrailingZeros(wm), bit = 1 << x, d = 1;
          while (16 > (z + d) && (westByZ[z + d] & bit) != 0) { westByZ[z + d] &= ~bit; d++; }
          westByZ[z] &= ~bit;
          float fx = baseX + step[x], fz0 = baseZ + step[z], fz1 = baseZ + step[z + d];
          UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, fx, vy1, fz0, fx, vy1, fz1, fx, vy0, fz1, fx, vy0, fz0, sideCol);
          wm = westByZ[z];
        }
        int em = eastByZ[z];
        while (em != 0) {
          int x = Integer.numberOfTrailingZeros(em), bit = 1 << x, d = 1;
          while (16 > (z + d) && (eastByZ[z + d] & bit) != 0) { eastByZ[z + d] &= ~bit; d++; }
          eastByZ[z] &= ~bit;
          float fx = baseX + step[x + 1], fz0 = baseZ + step[z], fz1 = baseZ + step[z + d];
          UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, fx, vy1, fz1, fx, vy1, fz0, fx, vy0, fz0, fx, vy0, fz1, sideCol);
          em = eastByZ[z];
        }
      }
    }
  }



  private static final class WakeWaveField {
    float[] u0 = new float[324];
    float[] u1 = new float[324];
    float[] u2 = new float[324];
    final float[] initialValues = new float[324];

    void advance() {
      for (int z = 1; 16 >= z; z++) {
        int r = z * 18;
        for (int x = 1; 16 >= x; x++) {
          int i = r + x;
          u0[i] += initialValues[i];
          initialValues[i] = 0.0f;
          u2[i] = u1[i];
          u1[i] = u0[i];
        }
      }
    }

    boolean hasNorthEnergy() {
      for (int x = 1; 16 >= x; x++) if (Math.abs(u1[18 + x]) > 0.35f) return true;
      return false;
    }

    boolean hasSouthEnergy() {
      for (int x = 1; 16 >= x; x++) if (Math.abs(u1[16 * 18 + x]) > 0.35f) return true;
      return false;
    }

    boolean hasWestEnergy() {
      for (int z = 1; 16 >= z; z++) if (Math.abs(u1[z * 18 + 1]) > 0.35f) return true;
      return false;
    }

    boolean hasEastEnergy() {
      for (int z = 1; 16 >= z; z++) if (Math.abs(u1[z * 18 + 16]) > 0.35f) return true;
      return false;
    }

    void syncHalos(WakeWaveField north, WakeWaveField south, WakeWaveField east, WakeWaveField west) {
      for (int x = 1; 16 >= x; x++) {
        u1[x] = (north != null) ? north.u1[16 * 18 + x] : 0.0f;
        u1[17 * 18 + x] = (south != null) ? south.u1[18 + x] : 0.0f;
        u2[x] = (north != null) ? north.u2[16 * 18 + x] : 0.0f;
        u2[17 * 18 + x] = (south != null) ? south.u2[18 + x] : 0.0f;
      }
      for (int z = 1; 16 >= z; z++) {
        int r = z * 18;
        u1[r] = (west != null) ? west.u1[r + 16] : 0.0f;
        u1[r + 17] = (east != null) ? east.u1[r + 1] : 0.0f;
        u2[r] = (west != null) ? west.u2[r + 16] : 0.0f;
        u2[r + 17] = (east != null) ? east.u2[r + 1] : 0.0f;
      }
      u1[0] = (north != null && west != null) ? north.u1[16 * 18 + 16] : 0.0f;
      u1[17] = (north != null && east != null) ? north.u1[16 * 18 + 1] : 0.0f;
      u1[17 * 18] = (south != null && west != null) ? south.u1[18 + 16] : 0.0f;
      u1[17 * 18 + 17] = (south != null && east != null) ? south.u1[18 + 1] : 0.0f;
    }

    void solve(float alpha, float beta) {
      for (int z = 1; 16 >= z; z++) {
        int rAbove = (z - 1) * 18;
        int r = z * 18;
        int rBelow = (z + 1) * 18;
        for (int x = 1; 16 >= x; x++) {
          int i = r + x;
          float center = u1[i];
          float val =
          0.5f * u1[rAbove + x] +
          0.25f * u1[rAbove + x + 1] +
          0.5f * u1[i + 1] +
          0.25f * u1[rBelow + x + 1] +
          0.5f * u1[rBelow + x] +
          0.25f * u1[rBelow + x - 1] +
          0.5f * u1[i - 1] +
          0.25f * u1[rAbove + x - 1] -
          3.0f * center;
          u0[i] = (alpha * val + 2.0f * center - u2[i]) * beta;
        }
      }
    }

    boolean isQuiet(float eps) {
      for (int z = 1; 16 >= z; z++) {
        int r = z * 18;
        for (int x = 1; 16 >= x; x++) {
          int i = r + x;
          if (Math.abs(u0[i]) > eps || Math.abs(u1[i]) > eps || Math.abs(initialValues[i]) > 0.01f) return false;
        }
      }
      return true;
    }

    void applyToVoxelBrick(VoxelBrick brick, int baseTop) {
      brick.ensureDetailArrays();
      boolean isSwash = brick.isBeachSwash();
      int minClearY = isSwash ? 0 : 13;
      int maxClearY = 15;
      for (int y = minClearY; maxClearY >= y; y++) {
        int rBase = y << 4;
        Arrays.fill(brick.bits, rBase, rBase + 16, (short) 0);
        Arrays.fill(brick.tone0, rBase, rBase + 16, (short) 0);
        Arrays.fill(brick.tone1, rBase, rBase + 16, (short) 0);
        Arrays.fill(brick.tone2, rBase, rBase + 16, (short) 0);
      }

      boolean allowBackwash = isSwash && AmbianceClientSettings.isBeachBackwashEnabled();
      byte[] prevHeights = brick.prevColTop;
      byte[] wetTimers = allowBackwash ? brick.swashWetTimer : null;
      boolean anySwashActive = false;

      int swashFloorY = 0;
      if (isSwash) {
        while (14 > swashFloorY && (brick.solid[swashFloorY << 4] & 0xFFFF) == 0xFFFF) swashFloorY++;
      }

      for (int z = 0; z != 16; z++) {
        int wRow = (z + 1) * 18, cellRow = z << 4;
        float fz = ((z + 0.5f) * VOXEL_STEP) - 0.5f;
        for (int x = 0; x != 16; x++) {
          int wIdx = wRow + x + 1, cellIdx = cellRow + x;
          float waveEqAvg = (u0[wIdx] + u1[wIdx] + u2[wIdx]) * 0.3333f;

          if (isSwash) {
            boolean activeWake = waveEqAvg > 3.60f;
            int timer = (allowBackwash && wetTimers != null) ? (wetTimers[cellIdx] & 0xFF) : 0;
            if (!activeWake && timer == 0) {
              prevHeights[cellIdx] = (byte) swashFloorY;
              continue;
            }
            anySwashActive = true;
            if (activeWake) {
              if (allowBackwash) {
                if (wetTimers == null) wetTimers = brick.getOrCreateSwashWetTimer();
                float fx = ((x + 0.5f) * VOXEL_STEP) - 0.5f;
                float exactInland = Math.max(0.0f, (brick.swashDepth - 0.5f) - (fx * brick.shoreDirX + fz * brick.shoreDirZ));
                int holdTicks = Mth.clamp(Math.round(76.0f - exactInland * 13.0f), 10, 76);
                if (holdTicks > timer) {
                  timer = holdTicks;
                  wetTimers[cellIdx] = (byte) timer;
                }
              }
            } else {
              timer--;
              wetTimers[cellIdx] = (byte) timer;
            }

            int colTop = activeWake ? Math.min(15, swashFloorY + (waveEqAvg > 7.40f ? 1 : 0)) : swashFloorY;
            prevHeights[cellIdx] = (byte) colTop;

            int tone;
            if (activeWake) {
              tone = (4.55f >= waveEqAvg) ? 4 : ((waveEqAvg > 7.40f) ? 3 : 2);
            } else {
              tone = (4 >= timer) ? 4 : ((10 >= timer) ? 2 : 0);
            }

            int bit = 1 << x;
            for (int y = swashFloorY; colTop >= y; y++) {
              int rowIdx = (y << 4) + z;
              if ((brick.solid[rowIdx] & bit) == 0) {
                brick.bits[rowIdx] |= bit;
                if (y == colTop) {
                  if ((tone & 1) != 0) brick.tone0[rowIdx] |= bit;
                  if ((tone & 2) != 0) brick.tone1[rowIdx] |= bit;
                  if ((tone & 4) != 0) brick.tone2[rowIdx] |= bit;
                }
              }
            }
            continue;
          }

          int deltaY = (waveEqAvg > 2.60f) ? 1 : ((-2.00f > waveEqAvg) ? -1 : 0);
          int colTop = Mth.clamp(baseTop + deltaY, 13, 15);
          int prevTop = prevHeights[cellIdx];
          prevHeights[cellIdx] = (byte) colTop;
          int tone = (waveEqAvg > 7.20f) ? 4 : ((waveEqAvg > 4.60f) ? 3 : ((colTop > prevTop || deltaY > 0 || waveEqAvg > 1.50f) ? 2 : ((prevTop > colTop || 0 > deltaY || -1.50f > waveEqAvg) ? 1 : 0)));
          int bit = 1 << x;
          for (int y = 13; colTop >= y; y++) {
            int rowIdx = (y << 4) + z;
            if ((brick.solid[rowIdx] & bit) == 0) {
              brick.bits[rowIdx] |= bit;
              if (y == colTop) {
                if ((tone & 1) != 0) brick.tone0[rowIdx] |= bit;
                if ((tone & 2) != 0) brick.tone1[rowIdx] |= bit;
                if ((tone & 4) != 0) brick.tone2[rowIdx] |= bit;
              }
            }
          }
        }
      }
      if (isSwash) {
        brick.setFlag(VoxelBrick.FLAG_HAS_SWASH, anySwashActive);
        brick.setFlag(VoxelBrick.FLAG_EMPTY, !anySwashActive);
      }
    }
  }


  public void markTopologyDirty() {
    this.neighborsDirty = true;
    dirtyTopologyBricks.clear();
    for (int i = 0, n = brickList.size(); i != n; i++) {
      VoxelBrick b = brickList.get(i);
      b.tideDeltaStamp = 0;
      b.activeRule = null;
      dirtyTopologyBricks.add(b);
    }
    for (var batch : chunkBatches.values()) {
      batch.metadataDirty = true;
    }
    lastAsyncWaveTick = Long.MIN_VALUE;
  }

  private static final java.util.concurrent.ExecutorService WAVE_MESH_EXEC =
  java.util.concurrent.Executors.newFixedThreadPool(
    Math.max(2, Math.min(6, Runtime.getRuntime().availableProcessors() - 2)),
    r -> {
      Thread t = new Thread(r, "HexaCreate-WaveMeshWorker");
      t.setDaemon(true);
      t.setPriority(Thread.NORM_PRIORITY - 1);
      return t;
    }
  );

  private static final class ChunkRenderBatch {
    final int cx;
    final int cz;
    final VoxelBrick[] surfaceBricks = new VoxelBrick[256];
    final int[] cellBiome = new int[256];
    final int[] cellLight = new int[256];
    final float[] cellBasePhase = new float[256];
    final byte[] cellDepth = new byte[256];
    final byte[] workTints = new byte[256];
    long hasWater0, hasWater1, hasWater2, hasWater3;
    long oceanRule0, oceanRule1, oceanRule2, oceanRule3;
    volatile byte[] frontDeltas = new byte[256];
    byte[] backDeltas = new byte[256];
    ChunkRenderBatch northBatch, southBatch, westBatch, eastBatch;
    int listIndex = -1;
    int activeWaterCount = 0;
    int baseY = 0;
    volatile boolean metadataDirty = true;
    volatile float[] frontQuads = new float[0];
    volatile int frontQuadLen = 0;
    volatile long holeMask0 = 0L, holeMask1 = 0L, holeMask2 = 0L, holeMask3 = 0L;
    float[] backQuads = new float[1024];

    ChunkRenderBatch(int cx, int cz) {
      this.cx = cx;
      this.cz = cz;
    }

    boolean hasWater(int cell) {
      int w = cell >>> 6;
      long m = (w == 0) ? hasWater0 : ((w == 1) ? hasWater1 : ((w == 2) ? hasWater2 : hasWater3));
      return ((m >>> (cell & 63)) & 1L) != 0L;
    }

    boolean isOceanRule(int cell) {
      int w = cell >>> 6;
      long m = (w == 0) ? oceanRule0 : ((w == 1) ? oceanRule1 : ((w == 2) ? oceanRule2 : oceanRule3));
      return ((m >>> (cell & 63)) & 1L) != 0L;
    }

    boolean isCellInFrontHole(int cell) {
      int word = cell >>> 6;
      long m = (word == 0) ? holeMask0 : ((word == 1) ? holeMask1 : ((word == 2) ? holeMask2 : holeMask3));
      return ((m >>> (cell & 63)) & 1L) != 0L;
    }
  }

  private final Long2ObjectOpenHashMap<ChunkRenderBatch> chunkBatches = new Long2ObjectOpenHashMap<>(512);
  private final java.util.concurrent.atomic.AtomicBoolean asyncMeshInFlight = new java.util.concurrent.atomic.AtomicBoolean(false);
  private long lastAsyncWaveTick = Long.MIN_VALUE;
  private int lastAsyncLightingEpoch = Integer.MIN_VALUE;
  private boolean lastAsyncDeepEnabled = true;


  public static final class VoxelBrick {
    public static final int FLAG_AIR            = 1 << 0;
    public static final int FLAG_SHORE          = 1 << 1;
    public static final int FLAG_SWASH          = 1 << 2;
    public static final int FLAG_EMPTY          = 1 << 3;
    public static final int FLAG_HAS_SWASH      = 1 << 4;
    public static final int FLAG_LINKED         = 1 << 5;
    public static final int FLAG_OCEAN          = 1 << 6;
    public static final int FLAG_RIVER          = 1 << 7;
    public static final int FLAG_SWAMP          = 1 << 8;
    public static final int FLAG_CAVE           = 1 << 9;
    public static final int FLAG_NARROW         = 1 << 10;
    public static final int FLAG_CONFLUENCE     = 1 << 11;
    public static final int FLAG_ACTIVE_PHYS    = 1 << 12;

    public long packedPos;
    public int bx, by, bz, biomeRgb, packedLight;
    public int flags;
    public byte waterDepth;
    public byte shoreDist = 8;
    public byte swashDepth = 0;
    public byte topLayer = -1;
    public short waveLockTimer = 0;
    public short awakeTimer = 0;

    public short[] bits;
    public short[] solid;
    public short[] tone0;
    public short[] tone1;
    public short[] tone2;
    public byte[] prevColTop;
    public byte[] swashWetTimer;
    public int[] wakePalette;

    public VoxelBrick above, below, north, south, west, east;
    WakeWaveField wakeField;

    int cachedBodyCol, cachedSideCol;
    int colorEpoch = -1;
    public float exactShoreDist = 8.0f;
    public float shoreDirX = 0.0f, shoreDirZ = 0.0f;
    public float seabedElevation = 0.0f;
    public float baseTidePhase = 0.0f;
    int cachedTideDelta = 0;
    int tideDeltaStamp = 0;
    int renderedStamp = 0;

    public int listIndex = -1;
    public int basinSize = 0;
    public int basinStamp = 0;
    public float basinCenterX = 0.0f, basinCenterZ = 0.0f;
    public float flowDirX = 0.0f, flowDirZ = 0.0f;
    public float basinWakeEnergy = 0.0f;
    public float basinWakeDirX = 0.0f, basinWakeDirZ = 0.0f;
    public WaterWaveRule activeRule = null;

    VoxelBrick() {}

    VoxelBrick(int bx, int by, int bz, int biomeRgb, int packedLight, boolean isAirBrick, boolean isShore, boolean isBeachSwash, int waterDepth) {
      reinit(bx, by, bz, biomeRgb, packedLight, isAirBrick, isShore, isBeachSwash, waterDepth);
    }

    void reinit(int bx, int by, int bz, int biomeRgb, int packedLight, boolean isAirBrick, boolean isShore, boolean isBeachSwash, int waterDepth) {
      this.packedPos = BlockPos.asLong(bx, by, bz);
      this.bx = bx; this.by = by; this.bz = bz;
      this.biomeRgb = biomeRgb; this.packedLight = packedLight;
      this.waterDepth = (byte) waterDepth;

      int f = 0;
      if (isAirBrick) f |= FLAG_AIR | FLAG_EMPTY;
      if (isShore) f |= FLAG_SHORE;
      if (isBeachSwash) f |= FLAG_SWASH | FLAG_EMPTY;
      this.flags = f;

      if (this.bits != null) Arrays.fill(this.bits, (short) 0);
      if (this.solid != null) Arrays.fill(this.solid, (short) 0);
      if (this.tone0 != null) Arrays.fill(this.tone0, (short) 0);
      if (this.tone1 != null) Arrays.fill(this.tone1, (short) 0);
      if (this.tone2 != null) Arrays.fill(this.tone2, (short) 0);
      if (this.prevColTop != null) Arrays.fill(this.prevColTop, (byte) ((isAirBrick || isBeachSwash) ? 0 : 14));
      if (this.swashWetTimer != null) Arrays.fill(this.swashWetTimer, (byte) 0);

      this.above = null; this.below = null;
      this.north = null; this.south = null;
      this.west = null; this.east = null;
      this.wakeField = null;
      this.activeRule = null;

      this.colorEpoch = -1;
      this.topLayer = -1;
      this.shoreDist = 8;
      this.swashDepth = 0;
      this.basinSize = 0;
      this.basinStamp = 0;
      this.cachedTideDelta = 0;
      this.tideDeltaStamp = 0;
      this.awakeTimer = 0;
      this.renderedStamp = 0;
      this.exactShoreDist = 8.0f;
      this.waveLockTimer = 0;
      this.shoreDirX = 0.0f;
      this.shoreDirZ = 0.0f;
      this.seabedElevation = 0.0f;
      this.baseTidePhase = 0.0f;
      this.basinCenterX = 0.0f;
      this.basinCenterZ = 0.0f;
      this.flowDirX = 0.0f;
      this.flowDirZ = 0.0f;
      this.basinWakeEnergy = 0.0f;
      this.basinWakeDirX = 0.0f;
      this.basinWakeDirZ = 0.0f;
    }

    public boolean isAirBrick()       { return (flags & FLAG_AIR) != 0; }
    public boolean isShore()          { return (flags & FLAG_SHORE) != 0; }
    public boolean isBeachSwash()     { return (flags & FLAG_SWASH) != 0; }
    public boolean isEmpty()          { return (flags & FLAG_EMPTY) != 0; }
    public boolean hasSwashWater()    { return (flags & FLAG_HAS_SWASH) != 0; }
    public boolean isLinked()         { return (flags & FLAG_LINKED) != 0; }
    public boolean isOceanBiome()     { return (flags & FLAG_OCEAN) != 0; }
    public boolean isRiverBiome()     { return (flags & FLAG_RIVER) != 0; }
    public boolean isSwampBiome()     { return (flags & FLAG_SWAMP) != 0; }
    public boolean isCaveWater()      { return (flags & FLAG_CAVE) != 0; }
    public boolean isNarrowChannel()  { return (flags & FLAG_NARROW) != 0; }
    public boolean isConfluence()     { return (flags & FLAG_CONFLUENCE) != 0; }
    public boolean isInActivePhys()   { return (flags & FLAG_ACTIVE_PHYS) != 0; }
    public void setFlag(int bit, boolean v) { if (v) flags |= bit; else flags &= ~bit; }

    short[] ensureBits()  { if (bits == null) bits = new short[256]; return bits; }
    short[] ensureSolid() { if (solid == null) solid = new short[256]; return solid; }
    void ensureDetailArrays() {
      ensureBits();
      ensureSolid();
      if (tone0 == null) tone0 = new short[256];
      if (tone1 == null) tone1 = new short[256];
      if (tone2 == null) tone2 = new short[256];
      if (prevColTop == null) {
        prevColTop = new byte[256];
        Arrays.fill(prevColTop, (byte) Math.max(0, this.topLayer));
      }
    }

    WakeWaveField getOrCreateWakeField() {
      if (wakeField == null) {
        ensureDetailArrays();
        wakeField = new WakeWaveField();
      }
      return wakeField;
    }

    byte[] getOrCreateSwashWetTimer() {
      if (swashWetTimer == null) swashWetTimer = new byte[256];
      return swashWetTimer;
    }

    public void clearSwashBits() {
      if (bits != null) Arrays.fill(bits, (short) 0);
      if (tone0 != null) Arrays.fill(tone0, (short) 0);
      if (tone1 != null) Arrays.fill(tone1, (short) 0);
      if (tone2 != null) Arrays.fill(tone2, (short) 0);
      flags = (flags & ~FLAG_HAS_SWASH) | FLAG_EMPTY;
    }

    void tickSwashRetraction() {
      if (swashWetTimer == null) { clearSwashBits(); return; }
      ensureDetailArrays();
      int swashFloorY = 0;
      while (14 > swashFloorY && (solid[swashFloorY << 4] & 0xFFFF) == 0xFFFF) swashFloorY++;
      int rBase = swashFloorY << 4, nextBase = (swashFloorY + 1) << 4;
      Arrays.fill(bits, rBase, rBase + 16, (short) 0);
      Arrays.fill(tone0, rBase, rBase + 16, (short) 0);
      Arrays.fill(tone1, rBase, rBase + 16, (short) 0);
      Arrays.fill(tone2, rBase, rBase + 16, (short) 0);
      if (15 >= swashFloorY + 1) {
        Arrays.fill(bits, nextBase, nextBase + 16, (short) 0);
        Arrays.fill(tone0, nextBase, nextBase + 16, (short) 0);
        Arrays.fill(tone1, nextBase, nextBase + 16, (short) 0);
        Arrays.fill(tone2, nextBase, nextBase + 16, (short) 0);
      }
      boolean anyLeft = false;
      for (int z = 0; z != 16; z++) {
        int cellRow = z << 4, rowIdx = rBase + z, rowBits = 0, rowTone1 = 0;
        for (int x = 0; x != 16; x++) {
          int cellIdx = cellRow + x;
          int t = swashWetTimer[cellIdx] & 0xFF;
          if (t == 0) continue;
          t--;
          swashWetTimer[cellIdx] = (byte) t;
          if (t == 0) continue;
          int bit = 1 << x;
          if ((solid[rowIdx] & bit) == 0) {
            anyLeft = true;
            rowBits |= bit;
            if (5 >= t) rowTone1 |= bit;
          }
        }
        bits[rowIdx] = (short) rowBits;
        tone1[rowIdx] = (short) rowTone1;
      }
      setFlag(FLAG_HAS_SWASH, anyLeft);
      setFlag(FLAG_EMPTY, !anyLeft);
    }

    void refreshColors(WaterTideVolumetricDictionary dict) {
      int bodyCol = dict.sampleVoxelColorFast(biomeRgb, packedLight, 256, 0, 184);
      this.cachedBodyCol = bodyCol;
      this.cachedSideCol = dict.sampleVoxelColorFast(biomeRgb, packedLight, 218, 0, 168);
      if (this.wakePalette == null) this.wakePalette = new int[7];
      int sinkCol = dict.sampleBiomeWakeTintFast(biomeRgb, packedLight, 0x246BCE, 64, 192);
      int riseCol = dict.sampleBiomeWakeTintFast(biomeRgb, packedLight, 0x9EEEFF, 108, 198);
      int crestCol = dict.sampleBiomeWakeTintFast(biomeRgb, packedLight, 0xE2FAFF, 178, 220);
      int foamCol = dict.sampleBiomeWakeTintFast(biomeRgb, packedLight, 0xFAFEFF, 236, 242);
      this.wakePalette[0] = bodyCol; this.wakePalette[1] = sinkCol; this.wakePalette[2] = riseCol;
      this.wakePalette[3] = crestCol; this.wakePalette[4] = foamCol; this.wakePalette[5] = foamCol; this.wakePalette[6] = foamCol;
      this.colorEpoch = dict.getLightingEpoch();
    }

    void wakeUp(int frames) { if (frames > awakeTimer) awakeTimer = (short) frames; }
    public boolean isDeepWater() { return waterDepth >= 4 || shoreDist >= 6; }

    int getDeepTideDelta(int frameStamp, float timeSeconds, boolean deepTideEnabled) {
      if (!deepTideEnabled) return 0;
      int wStep = frameWaveStep;
      if (tideDeltaStamp == wStep) return cachedTideDelta;
      tideDeltaStamp = wStep;

      float h = WaterRuleRegistry.evaluateBlendedHeight(this, bx + 0.5f, bz + 0.5f, baseTidePhase, wStep * 0.05f);
      if (1 >= waterDepth) {
        cachedTideDelta = (h > 0.72f) ? 1 : 0;
      } else {
        cachedTideDelta = Mth.clamp(Math.round(h), -1, 2);
      }
      return cachedTideDelta;
    }

    boolean canFastRender() {
      return (flags & (FLAG_AIR | FLAG_SWASH)) == 0 && wakeField == null && awakeTimer == 0 && (above == null || above.isAirBrick() || above.isEmpty());
    }
  }

  public boolean isChunkScanInFlight(int cx, int cz) {
    return asyncScanInFlight.contains((((long) cx) << 32) ^ (cz & 0xFFFFFFFFL));
  }

  public ChunkScanResult pollAsyncReadyChunk(int cx, int cz) {
    long cKey = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
    asyncScanInFlight.remove(cKey);
    BufferedChunkData ready = asyncReadyBuffer.remove(cKey);
    if (ready == null) return null;
    chunkBrickBuffer.put(cKey, ready);
    return restoreBufferedChunk(cx, cz);
  }

  public void scheduleAsyncChunkScan(ClientLevel level, LevelChunk chunk) {
    ChunkPos cpos = chunk.getPos();
    long cKey = (((long) cpos.x) << 32) ^ (cpos.z & 0xFFFFFFFFL);
    if (chunkBrickBuffer.containsKey(cKey) || !asyncScanInFlight.add(cKey)) return;

    int baseX = cpos.getMinBlockX(), baseZ = cpos.getMinBlockZ();
    int seaY = level.getSeaLevel();
    int minBuild = level.getMinBuildHeight() + 1;
    int seaFloorScan = Math.max(minBuild, seaY - 16);

    int cBiome00 = sampleCornerBiome(level, baseX + 2, seaY - 1, baseZ + 2);
    int cBiome10 = sampleCornerBiome(level, baseX + 13, seaY - 1, baseZ + 2);
    int cBiome01 = sampleCornerBiome(level, baseX + 2, seaY - 1, baseZ + 13);
    int cBiome11 = sampleCornerBiome(level, baseX + 13, seaY - 1, baseZ + 13);
    int cLight00 = sampleSurfaceLight(level, baseX + 2, seaY - 1, baseZ + 2);
    int cLight10 = sampleSurfaceLight(level, baseX + 13, seaY - 1, baseZ + 2);
    int cLight01 = sampleSurfaceLight(level, baseX + 2, seaY - 1, baseZ + 13);
    int cLight11 = sampleSurfaceLight(level, baseX + 13, seaY - 1, baseZ + 13);

    Holder<Biome> h00 = level.getBiome(probe.set(baseX + 2, seaY - 1, baseZ + 2));
    Holder<Biome> h10 = level.getBiome(probe.set(baseX + 13, seaY - 1, baseZ + 2));
    Holder<Biome> h01 = level.getBiome(probe.set(baseX + 2, seaY - 1, baseZ + 13));
    Holder<Biome> h11 = level.getBiome(probe.set(baseX + 13, seaY - 1, baseZ + 13));

    int maxSwash = AmbianceClientSettings.isCoastalWavesEnabled() ? AmbianceClientSettings.getMaxSwashReachBlocks() : 0;
    boolean pureOcean = OceanWaveMarkerField.isPureOpenOceanChunk(cpos.x, cpos.z);

    CHUNK_SCAN_EXEC.execute(() -> {
      try {
        BufferedChunkData built = buildChunkDataOffThread(
          level, chunk, cpos.x, cpos.z, baseX, baseZ, seaY, minBuild, seaFloorScan,
          cBiome00, cBiome10, cBiome01, cBiome11,
          cLight00, cLight10, cLight01, cLight11,
          h00, h10, h01, h11, maxSwash, pureOcean
        );
        asyncReadyBuffer.put(cKey, built);
      } catch (Throwable t) {
        asyncScanInFlight.remove(cKey);
      }
    });
  }

  private static BufferedChunkData buildChunkDataOffThread(
    ClientLevel level, LevelChunk chunk, int cx, int cz, int baseX, int baseZ,
    int seaY, int minBuild, int seaFloorScan,
    int cBiome00, int cBiome10, int cBiome01, int cBiome11,
    int cLight00, int cLight10, int cLight01, int cLight11,
    Holder<Biome> h00, Holder<Biome> h10, Holder<Biome> h01, Holder<Biome> h11,
    int maxSwash, boolean pureOceanFastPath
  ) {
    LongArrayList suppressed = new LongArrayList(256);
    LongOpenHashSet waterSecs = new LongOpenHashSet(8);
    LongOpenHashSet dirtySecs = new LongOpenHashSet(16);
    int[] waterY = new int[256];
    int[] waterDepth = new int[256];
    int[] waterBiome = new int[256];
    int[] waterLight = new int[256];
    Arrays.fill(waterY, Integer.MIN_VALUE);

    BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
    BlockPos.MutableBlockPos ap = new BlockPos.MutableBlockPos();
    float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;

    if (pureOceanFastPath) {
      for (int lz = 0; 16 != lz; lz++) {
        int wz = baseZ + lz, rBase = lz << 4;
        boolean south = lz >= 8;
        for (int lx = 0; 16 != lx; lx++) {
          int wx = baseX + lx;
          int wy = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz) - 1;
          if (wy != seaY - 1) { pureOceanFastPath = false; break; }
          p.set(wx, wy, wz);
          if (!chunk.getBlockState(p).getFluidState().is(FluidTags.WATER)) { pureOceanFastPath = false; break; }
          if (minY > wy) minY = wy;
          if ((wy + 1) > maxY) maxY = wy + 1;
          suppressed.add(BlockPos.asLong(wx, wy, wz));
          recordSections(wx, wy, wz, waterSecs, dirtySecs);
          int cell = rBase + lx;
          boolean east = lx >= 8;
          waterY[cell] = wy;
          waterDepth[cell] = 6;
          waterBiome[cell] = south ? (east ? cBiome11 : cBiome01) : (east ? cBiome10 : cBiome00);
          int l = south ? (east ? cLight11 : cLight01) : (east ? cLight10 : cLight00);
          waterLight[cell] = (l == 0) ? 0x00F000F0 : l;
        }
        if (!pureOceanFastPath) break;
      }
    }

    if (!pureOceanFastPath) {
      suppressed.clear();
      waterSecs.clear();
      dirtySecs.clear();
      Arrays.fill(waterY, Integer.MIN_VALUE);
      minY = Float.POSITIVE_INFINITY;
      maxY = Float.NEGATIVE_INFINITY;

      for (int lz = 0; 16 != lz; lz++) {
        int wz = baseZ + lz, rBase = lz << 4;
        boolean south = lz >= 8;
        for (int lx = 0; 16 != lx; lx++) {
          int wx = baseX + lx;
          boolean east = lx >= 8;
          int topY = Math.max(seaY + 4, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz));
          int minScanY = Math.max(minBuild, Math.min(seaFloorScan, topY - 40));
          for (int wy = topY; wy >= minScanY; wy--) {
            p.set(wx, wy, wz);
            BlockState state = chunk.getBlockState(p);
            if (state.isAir()) continue;
            if (state.getFluidState().is(FluidTags.WATER)) {
              if (state.getFluidState().isSource() && !state.isFaceSturdy(level, p, Direction.UP)) {
                ap.set(wx, wy + 1, wz);
                if (!chunk.getBlockState(ap).getFluidState().is(FluidTags.WATER)) {
                  if (minY > wy) minY = wy;
                  if ((wy + 1) > maxY) maxY = wy + 1;
                  suppressed.add(BlockPos.asLong(wx, wy, wz));
                  recordSections(wx, wy, wz, waterSecs, dirtySecs);
                  int depth = 1;
                  for (int d = 1; 6 != d; d++) {
                    ap.set(wx, wy - d, wz);
                    if (!chunk.getBlockState(ap).getFluidState().is(FluidTags.WATER)) break;
                    depth++;
                  }
                  int cell = rBase + lx;
                  waterY[cell] = wy;
                  waterDepth[cell] = depth;
                  waterBiome[cell] = south ? (east ? cBiome11 : cBiome01) : (east ? cBiome10 : cBiome00);
                  int l = south ? (east ? cLight11 : cLight01) : (east ? cLight10 : cLight00);
                  waterLight[cell] = (l == 0) ? 0x00F000F0 : l;
                }
              }
              break;
            }
            if (state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) || state.is(BlockTags.REPLACEABLE_BY_TREES)) continue;
            break;
          }
        }
      }
    }

    if (suppressed.isEmpty()) {
      ChunkScanResult emptyRes = new ChunkScanResult(suppressed.toLongArray(), waterSecs.toLongArray(), dirtySecs.toLongArray(), minY, maxY, null, null);
      return new BufferedChunkData(emptyRes, new VoxelBrick[0]);
    }

    ArrayList<VoxelBrick> builtBricks = buildOffThreadBrickList(
      level, chunk, baseX, baseZ, seaY, minBuild, seaFloorScan,
      h00, h10, h01, h11, waterY, waterDepth, waterBiome, waterLight,
      cBiome00, cLight00, maxSwash, pureOceanFastPath, p, ap
    );

    int[] oceanGrid = new int[] { baseX, baseZ, (int) minY, cBiome00, (cLight00 == 0) ? 0x00F000F0 : cLight00 };
    ChunkScanResult res = new ChunkScanResult(
      suppressed.toLongArray(), waterSecs.toLongArray(), dirtySecs.toLongArray(),
      minY, maxY, null, oceanGrid, waterY, waterBiome, waterLight
    );
    return new BufferedChunkData(res, builtBricks.toArray(new VoxelBrick[0]));
  }

  private static ArrayList<VoxelBrick> buildOffThreadBrickList(
    ClientLevel level, LevelChunk chunk, int baseX, int baseZ, int seaY, int minBuild, int seaFloorScan,
    Holder<Biome> h00, Holder<Biome> h10, Holder<Biome> h01, Holder<Biome> h11,
    int[] waterY, int[] waterDepth, int[] waterBiome, int[] waterLight,
    int cBiome00, int cLight00, int maxSwash, boolean pureOceanFastPath,
    BlockPos.MutableBlockPos p, BlockPos.MutableBlockPos ap
  ) {
    ArrayList<VoxelBrick> builtBricks = new ArrayList<>(pureOceanFastPath ? 256 : 512);
    int[] offX = { 0, 0, -1, 1 }, offZ = { -1, 1, 0, 0 };

    for (int lz = 0; 16 != lz; lz++) {
      int wz = baseZ + lz, rBase = lz << 4;
      boolean south = lz >= 8;
      for (int lx = 0; 16 != lx; lx++) {
        int wx = baseX + lx, cell = rBase + lx;
        boolean east = lx >= 8;
        Holder<Biome> bh = south ? (east ? h11 : h01) : (east ? h10 : h00);
        int wy = waterY[cell];
        if (wy != Integer.MIN_VALUE) {
          int depth = waterDepth[cell];
          boolean touchesRealLand = false;
          if (!pureOceanFastPath) {
            for (int d = 0; 4 != d; d++) {
              ap.set(wx + offX[d], wy, wz + offZ[d]);
              BlockState adjState = chunk.getBlockState(ap);
              if (!adjState.isAir() && !adjState.getFluidState().is(FluidTags.WATER) && adjState.isFaceSturdy(level, ap, Direction.UP)) {
                touchesRealLand = true;
                break;
              }
            }
            if (1 >= depth || touchesRealLand) OceanWaveMarkerField.stampLandmassBlock(wx, wz);
          }
          builtBricks.add(buildSingleBrickOffThread(chunk, p, ap, bh, wx, wy, wz, 14, waterBiome[cell], waterLight[cell], false, touchesRealLand, false, depth));
          if (!pureOceanFastPath) {
            builtBricks.add(buildSingleBrickOffThread(chunk, p, ap, bh, wx, wy + 1, wz, 0, waterBiome[cell], waterLight[cell], true, touchesRealLand, false, depth));
          }
          continue;
        }
        if (0 >= maxSwash) continue;
        int topY = Math.max(seaY + 4, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz));
        int minScanY = Math.max(minBuild, Math.min(seaFloorScan, topY - 16));
        for (int sy = topY; sy >= minScanY; sy--) {
          p.set(wx, sy, wz);
          BlockState state = chunk.getBlockState(p);
          if (state.isAir() || state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS)) continue;
          if (state.isCollisionShapeFullBlock(level, p)) {
            ap.set(wx, sy + 1, wz);
            if (chunk.getBlockState(ap).isAir()) {
              int foundWaterY = Integer.MIN_VALUE, foundWaterDist = 1;
              for (int r = 1; maxSwash >= r && foundWaterY == Integer.MIN_VALUE; r++) {
                for (int d = 0; 4 != d; d++) {
                  ap.set(wx + offX[d] * r, sy, wz + offZ[d] * r);
                  BlockState adj = chunk.getBlockState(ap);
                  if (adj.getFluidState().is(FluidTags.WATER) && adj.getFluidState().isSource()) {
                    foundWaterY = sy; foundWaterDist = r; break;
                  }
                }
              }
              if (foundWaterY != Integer.MIN_VALUE) {
                OceanWaveMarkerField.stampLandmassBlock(wx, wz);
                int swashY = sy + 1;
                VoxelBrick sb = buildSingleBrickOffThread(chunk, p, ap, bh, wx, swashY, wz, 0, cBiome00, (cLight00 == 0) ? 0x00F000F0 : cLight00, false, true, true, 0);
                sb.swashDepth = (byte) foundWaterDist;
                builtBricks.add(sb);
              }
            }
          }
          break;
        }
      }
    }
    return builtBricks;
  }


  private static VoxelBrick buildSingleBrickOffThread(
    LevelChunk chunk, BlockPos.MutableBlockPos p, BlockPos.MutableBlockPos ap, Holder<Biome> biome,
    int wx, int wy, int wz, int fillLayers, int biomeRgb, int packedLight,
    boolean isAirBrick, boolean isShore, boolean isBeachSwash, int waterDepth
  ) {
    VoxelBrick b = new VoxelBrick(wx, wy, wz, biomeRgb, packedLight, isAirBrick, isShore, isBeachSwash, waterDepth);
    p.set(wx, wy, wz);
    BlockState state = chunk.getBlockState(p);
    if (!state.isAir() && !state.getFluidState().is(FluidTags.WATER)) {
      VoxelShape shape = state.getCollisionShape(chunk, p);
      if (!shape.isEmpty()) {
        double maxY = shape.max(Direction.Axis.Y);
        int solidLayers = Mth.clamp(Mth.ceil(maxY * 16.0), 0, 16);
        if (solidLayers > 0) {
          short[] sArr = b.ensureSolid();
          for (int y = 0; y != solidLayers; y++) {
            Arrays.fill(sArr, y << 4, (y + 1) << 4, (short) 0xFFFF);
          }
        }
      }
    }
    if (!isAirBrick) {
      boolean isRiver = biome.is(BiomeTags.IS_RIVER);
      b.setFlag(VoxelBrick.FLAG_RIVER, isRiver);
      b.setFlag(VoxelBrick.FLAG_OCEAN, biome.is(BiomeTags.IS_OCEAN) && !isRiver);
      b.setFlag(VoxelBrick.FLAG_SWAMP, biome.is(Biomes.SWAMP) || biome.is(Biomes.MANGROVE_SWAMP));
      b.setFlag(VoxelBrick.FLAG_CAVE, (wy < chunk.getHeight(Heightmap.Types.WORLD_SURFACE, wx & 15, wz & 15) - 1) && !biome.is(BiomeTags.IS_OCEAN) && !isRiver);
    }
    if (!isAirBrick && !isBeachSwash && fillLayers >= 0) {
      b.topLayer = (byte) fillLayers;
      short[] bArr = b.ensureBits();
      short[] sArr = b.solid;
      for (int y = 0; fillLayers >= y; y++) {
        int rBase = y << 4;
        if (sArr == null) {
          Arrays.fill(bArr, rBase, rBase + 16, (short) 0xFFFF);
        } else {
          for (int z = 0; z != 16; z++) {
            bArr[rBase + z] = (short) (0xFFFF & ~sArr[rBase + z]);
          }
        }
      }
      b.setFlag(VoxelBrick.FLAG_EMPTY, false);
    }
    return b;
  }
}


