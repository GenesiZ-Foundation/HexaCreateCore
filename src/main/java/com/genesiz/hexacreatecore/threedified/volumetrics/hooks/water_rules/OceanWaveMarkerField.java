package com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.fml.loading.FMLPaths;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

public final class OceanWaveMarkerField {

  public static final int MARKER_SPACING = 300;
  public static final float LANDMASS_BUFFER_BLOCKS = 20.0f;

  public static final class OceanMarker {
    public final int id;
    public final int x;
    public final int z;
    public final boolean dynamic;

    public OceanMarker(int id, int x, int z, boolean dynamic) {
      this.id = id;
      this.x = x;
      this.z = z;
      this.dynamic = dynamic;
    }
  }

  public static final class ChunkWaveInfo {
    public final int markerId;
    public final float dirX;
    public final float dirZ;
    public final float distFromMarker;
    public final boolean inLandmassBuffer;
    public final boolean isLandmassCore;

    public ChunkWaveInfo(
      int markerId, float dirX, float dirZ,
      float distFromMarker, boolean inLandmassBuffer, boolean isLandmassCore
    ) {
      this.markerId = markerId;
      this.dirX = dirX;
      this.dirZ = dirZ;
      this.distFromMarker = distFromMarker;
      this.inLandmassBuffer = inLandmassBuffer;
      this.isLandmassCore = isLandmassCore;
    }
  }

  private static final Int2ObjectOpenHashMap<OceanMarker> MARKERS = new Int2ObjectOpenHashMap<>(128);
  private static final LongOpenHashSet EVALUATED_GRID_CELLS = new LongOpenHashSet(256);
  private static final Long2ObjectOpenHashMap<ChunkWaveInfo> LOCKED_CHUNKS = new Long2ObjectOpenHashMap<>(2048);
  private static final LongOpenHashSet LANDMASS_CORE_CHUNKS = new LongOpenHashSet(2048);

  // 4x4-block (4m) resolution landmass mask & Euclidean distance field so the 20m orange envelope is smooth across chunks
  private static final LongOpenHashSet LANDMASS_CELLS_4M = new LongOpenHashSet(8192);
  private static final it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap SMOOTH_LAND_DIST_4M = new it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap(16384);

  static {
    SMOOTH_LAND_DIST_4M.defaultReturnValue(-1.0f);
  }



  private static long activeWorldSeed = Long.MIN_VALUE;
  private static Path activeCacheFile = null;
  private static boolean dirty = false;
  private static int nextDynamicId = -1;
  private static boolean hasOrigin = false;
  private static int originX = 0;
  private static int originZ = 0;

  public static int getOriginX() { return originX; }
  public static int getOriginZ() { return originZ; }


  private OceanWaveMarkerField() {}

  public static long packChunk(int cx, int cz) {
    return (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
  }

  public static void onWorldChanged(ClientLevel level) {
    if (dirty && activeCacheFile != null) saveToDisk();
    MARKERS.clear();
    EVALUATED_GRID_CELLS.clear();
    LOCKED_CHUNK_MASKS.clear();
    LANDMASS_CORE_CHUNKS.clear();
    LANDMASS_CELLS_4M.clear();
    SMOOTH_LAND_DIST_4M.clear();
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
    }
  }

  public static int regenerateMarkers(ClientLevel level) {
    MARKERS.clear();
    EVALUATED_GRID_CELLS.clear();
    LOCKED_CHUNK_MASKS.clear();
    nextDynamicId = -1;
    hasOrigin = false;
    if (level != null) {
      if (activeWorldSeed == Long.MIN_VALUE) {
        activeWorldSeed = resolveWorldKey(level);
      }
      initializeOriginAndInitialGrid(level);
      Minecraft mc = Minecraft.getInstance();
      if (mc.player != null) {
        updateMarkersAround(level, mc.player.chunkPosition().x, mc.player.chunkPosition().z);
      }
      saveToDisk();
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

    // Populate at least a 1000x1000 block area around (0,0) and around world spawn without needing chunks loaded
    populateGridInRadius(0, 0, 750);
    if (level != null) {
      BlockPos spawn = level.getSharedSpawnPos();
      populateGridInRadius(spawn.getX(), spawn.getZ(), 750);
    }
  }

  private static void populateGridInRadius(int centerX, int centerZ, int radiusBlocks) {
    int minGx = Math.floorDiv((centerX - radiusBlocks) - originX, MARKER_SPACING);
    int maxGx = Math.floorDiv((centerX + radiusBlocks) - originX, MARKER_SPACING);
    int minGz = Math.floorDiv((centerZ - radiusBlocks) - originZ, MARKER_SPACING);
    int maxGz = Math.floorDiv((centerZ + radiusBlocks) - originZ, MARKER_SPACING);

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

        MARKERS.put(markerId, new OceanMarker(markerId, mx, mz, false));
        dirty = true;
      }
    }
  }


  public static void flushSaveIfDirty() {
    if (dirty && activeCacheFile != null) {
      saveToDisk();
    }
  }

  private static long resolveWorldKey(ClientLevel level) {
    Minecraft mc = Minecraft.getInstance();
    if (mc.getSingleplayerServer() != null) {
      return mc.getSingleplayerServer().getWorldData().worldGenOptions().seed();
    }
    if (mc.getCurrentServer() != null) {
      String ip = mc.getCurrentServer().ip;
      long h = 1125899906842597L;
      for (int i = 0; i < ip.length(); i++) {
        h = 31L * h + ip.charAt(i);
      }
      return h;
    }
    return level.dimension().location().toString().hashCode();
  }

  /**
   * Evaluates the 300-block marker grid around (centerCx, centerCz) and dynamically registers
   * ocean markers using the world seed + loaded biome check.
   */
  public static void updateMarkersAround(ClientLevel level, int centerCx, int centerCz) {
    if (!hasOrigin || MARKERS.isEmpty()) {
      initializeOriginAndInitialGrid(level);
    }
    int centerX = (centerCx << 4) + 8;
    int centerZ = (centerCz << 4) + 8;
    populateGridInRadius(centerX, centerZ, 900);
    tickPregeneration(level);
  }

  /**
   * Dynamically adds a custom ocean wave marker at (wx, wz) and persists it.
   */
  public static int addDynamicMarker(int wx, int wz) {
    int id = nextDynamicId--;
    MARKERS.put(id, new OceanMarker(id, wx, wz, true));
    dirty = true;
    return id;
  }

  /**
   * Removes a marker and unlocks only the chunks that belonged to that marker so they can be reassigned.
   */
  public static void removeMarker(int markerId) {
    if (MARKERS.remove(markerId) == null) return;
    var it = LOCKED_CHUNK_MASKS.long2LongEntrySet().fastIterator();
    while (it.hasNext()) {
      if (unpackMarkerId(it.next().getLongValue()) == markerId) {
        it.remove();
      }
    }
    dirty = true;
  }

  /**
   * Registers whether a chunk is part of a landmass (Red zone: land or shallow 0-1 block shore)
   * and computes & locks its wave direction from the closest OceanMarker if not yet locked.
   */
  public static long registerAndResolveChunk(ClientLevel level, LevelChunk chunk, boolean hasLandOrShallow) {
    int cx = chunk.getPos().x;
    int cz = chunk.getPos().z;
    long key = packChunk(cx, cz);

    // Fast path: chunk already has a locked direction bitmask -> load state immediately
    long existing = LOCKED_CHUNK_MASKS.get(key);
    if ((existing & MASK_VALID) != 0L && MARKERS.containsKey(unpackMarkerId(existing))) {
      return existing;
    }

    if (hasLandOrShallow) {
      LANDMASS_CORE_CHUNKS.add(key);
    }

    if (MARKERS.isEmpty()) return 0L;

    float chunkCenterX = (cx << 4) + 8.0f;
    float chunkCenterZ = (cz << 4) + 8.0f;

    OceanMarker closest = null;
    float bestDistSq = Float.POSITIVE_INFINITY;
    for (OceanMarker m : MARKERS.values()) {
      float dx = chunkCenterX - m.x;
      float dz = chunkCenterZ - m.z;
      float d2 = dx * dx + dz * dz;
      if (bestDistSq > d2) {
        bestDistSq = d2;
        closest = m;
      }
    }
    if (closest == null) return 0L;

    float distFromMarker = Mth.sqrt(bestDistSq);
    float distToLandmass = computeDistanceToLandmassBlocks(level, cx, cz);
    boolean isCore = LANDMASS_CORE_CHUNKS.contains(key) || 1.0f >= distToLandmass;
    boolean inOrangeBuffer = !isCore && (LANDMASS_BUFFER_BLOCKS >= distToLandmass);

    float dirX = chunkCenterX - closest.x;
    float dirZ = chunkCenterZ - closest.z;
    float len = Mth.sqrt(dirX * dirX + dirZ * dirZ);
    if (len > 1.0e-3f) {
      dirX /= len;
      dirZ /= len;
    } else {
      dirX = 0.7071f;
      dirZ = 0.7071f;
    }

    if (inOrangeBuffer || (52.0f >= distToLandmass && distToLandmass > 1.0f)) {
      float edgeDirX = 0.0f;
      float edgeDirZ = 0.0f;
      for (int dz = -3; 3 >= dz; dz++) {
        for (int dx = -3; 3 >= dx; dx++) {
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
        float blend = inOrangeBuffer ? 0.75f : Mth.clamp(1.0f - (distToLandmass - 20.0f) / 32.0f, 0.0f, 0.55f);
        dirX = Mth.lerp(blend, dirX, edgeDirX);
        dirZ = Mth.lerp(blend, dirZ, edgeDirZ);
        float nLen = Mth.sqrt(dirX * dirX + dirZ * dirZ);
        if (nLen > 1.0e-3f) {
          dirX /= nLen;
          dirZ /= nLen;
        }
      }
    }

    long lockedMask = packChunkMask(closest.id, dirX, dirZ, distFromMarker, inOrangeBuffer, isCore, hasLandOrShallow);
    LOCKED_CHUNK_MASKS.put(key, lockedMask);
    dirty = true;
    return lockedMask;
  }

  public static ChunkWaveInfo getChunkWaveInfo(int cx, int cz) {
    return LOCKED_CHUNKS.get(packChunk(cx, cz));
  }

  private static float computeDistanceToLandmassBlocks(ClientLevel level, int cx, int cz) {
    long selfKey = packChunk(cx, cz);
    if (LANDMASS_CORE_CHUNKS.contains(selfKey)) return 0.0f;

    float minBlocks = 64.0f;
    for (int dz = -2; 2 >= dz; dz++) {
      for (int dx = -2; 2 >= dx; dx++) {
        if (dx == 0 && dz == 0) continue;
        int ncx = cx + dx;
        int ncz = cz + dz;
        long nKey = packChunk(ncx, ncz);
        boolean isLand = LANDMASS_CORE_CHUNKS.contains(nKey);
        if (!isLand && level.hasChunk(ncx, ncz)) {
          LevelChunk nc = level.getChunk(ncx, ncz);
          int surfY = nc.getHeight(Heightmap.Types.WORLD_SURFACE, 8, 8);
          if (surfY >= level.getSeaLevel()) {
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

  private static void saveToDisk() {
    if (activeCacheFile == null) return;
    try {
      Files.createDirectories(activeCacheFile.getParent());
      try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(activeCacheFile)))) {
        out.writeInt(0x48435733); // Magic "HCW3" bitmask format
        out.writeBoolean(hasOrigin);
        out.writeInt(originX);
        out.writeInt(originZ);
        out.writeInt(MARKERS.size());
        for (OceanMarker m : MARKERS.values()) {
          out.writeInt(m.id);
          out.writeInt(m.x);
          out.writeInt(m.z);
          out.writeBoolean(m.dynamic);
        }
        out.writeInt(EVALUATED_GRID_CELLS.size());
        for (long cell : EVALUATED_GRID_CELLS) {
          out.writeLong(cell);
        }
        out.writeInt(LOCKED_CHUNK_MASKS.size());
        for (var entry : LOCKED_CHUNK_MASKS.long2LongEntrySet()) {
          out.writeLong(entry.getLongKey());
          out.writeLong(entry.getLongValue());
        }
        out.writeInt(LANDMASS_CELLS_4M.size());
        for (long cell4m : LANDMASS_CELLS_4M) {
          out.writeLong(cell4m);
        }
      }
      dirty = false;
    } catch (Throwable ignored) {}
  }

  private static void loadFromDisk() {
    if (activeCacheFile == null || !Files.exists(activeCacheFile)) return;
    try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(activeCacheFile)))) {
      if (in.readInt() != 0x48435733) return;
      hasOrigin = in.readBoolean();
      originX = in.readInt();
      originZ = in.readInt();
      int markerCount = in.readInt();
      for (int i = 0; markerCount != i; i++) {
        int id = in.readInt();
        int x = in.readInt();
        int z = in.readInt();
        boolean dyn = in.readBoolean();
        MARKERS.put(id, new OceanMarker(id, x, z, dyn));
        if (dyn && nextDynamicId >= id) nextDynamicId = id - 1;
      }
      int cellCount = in.readInt();
      for (int i = 0; cellCount != i; i++) {
        EVALUATED_GRID_CELLS.add(in.readLong());
      }
      int chunkCount = in.readInt();
      for (int i = 0; chunkCount != i; i++) {
        long key = in.readLong();
        long mask = in.readLong();
        if ((mask & MASK_IS_CORE) != 0L) LANDMASS_CORE_CHUNKS.add(key);
        LOCKED_CHUNK_MASKS.put(key, mask);
      }
      int landCellCount = in.readInt();
      for (int i = 0; landCellCount != i; i++) {
        LANDMASS_CELLS_4M.add(in.readLong());
      }
    } catch (Throwable ignored) {}
  }

  /**
   * Stamps 4m sub-chunk cells that contain land or 0-1 block shallow shore (Red zone)
   * and invalidates nearby cached distance samples so the 20m orange envelope merges smoothly.
   */
  public static void stampLandmassBlock(int wx, int wz) {
    int gx = wx >> 2;
    int gz = wz >> 2;
    long cellKey = packChunk(gx, gz);
    if (LANDMASS_CELLS_4M.add(cellKey)) {
      for (int dz = -8; 8 >= dz; dz++) {
        for (int dx = -8; 8 >= dx; dx++) {
          SMOOTH_LAND_DIST_4M.remove(packChunk(gx + dx, gz + dz));
        }
      }
    }
  }

  /**
   * Returns smooth Euclidean distance (in blocks) from (wx, wz) to the combined Red landmass/shore.
   * 0.0 = Red landmass/shore, 0.0..20.0 = Orange landmass area, >20.0 = Open marker-driven ocean.
   */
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

    float d0 = Mth.lerp(tx, d00, d10);
    float d1 = Mth.lerp(tx, d01, d11);
    return Mth.lerp(tz, d0, d1);
  }

  private static float getOrComputeCellDist4m(int gx, int gz) {
    long key = packChunk(gx, gz);
    float cached = SMOOTH_LAND_DIST_4M.get(key);
    if (cached >= 0.0f) return cached;

    if (LANDMASS_CELLS_4M.contains(key)) {
      SMOOTH_LAND_DIST_4M.put(key, 0.0f);
      return 0.0f;
    }

    int bestSq = 64; // 8 cells * 4m = 32 blocks search radius
    for (int dz = -7; 7 >= dz; dz++) {
      int dz2 = dz * dz;
      if (dz2 >= bestSq) continue;
      for (int dx = -7; 7 >= dx; dx++) {
        int d2 = dx * dx + dz2;
        if (d2 >= bestSq) continue;
        if (LANDMASS_CELLS_4M.contains(packChunk(gx + dx, gz + dz))) {
          bestSq = d2;
        }
      }
    }

    float distBlocks = Mth.sqrt(bestSq) * 4.0f;
    SMOOTH_LAND_DIST_4M.put(key, distBlocks);
    return distBlocks;
  }


  private static boolean debugShowMarkers = false;

  public static boolean isDebugShowMarkers() {
    return debugShowMarkers;
  }

  public static void setDebugShowMarkers(boolean show) {
    debugShowMarkers = show;
  }

  public static int getMarkerCount() {
    return MARKERS.size();
  }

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

      int col = m.dynamic ? 0xE6FF55FF : 0xE6FFE622;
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


  public static OceanMarker getMarker(int markerId) {
    return MARKERS.get(markerId);
  }

  public static float evaluateMarkerRingWave(OceanMarker m, float wx, float wz, float t) {
    float dx = wx - (m.x + 0.5f);
    float dz = wz - (m.z + 0.5f);
    float r = Mth.sqrt(dx * dx + dz * dz);
    float angle = (float) Mth.atan2(dz, dx);
    float subBranchWarp = Mth.sin(angle * 6.0f + r * 0.025f) * 1.35f + Mth.cos(angle * 3.0f - r * 0.018f) * 0.95f;
    float phase = (r + subBranchWarp) * 0.25f - t * 1.15f;
    return Mth.sin(phase) * 1.65f + 0.30f;
  }

  public static float evaluateOpenOceanMarkerField(int cx, int cz, float wx, float wz, float t) {
    long mMask = LOCKED_CHUNK_MASKS.get(packChunk(cx, cz));
    OceanMarker m00 = ((mMask & MASK_VALID) != 0L) ? MARKERS.get(unpackMarkerId(mMask)) : null;
    if (m00 == null) {
      float fallbackPhase = (wx * 0.7071f + wz * 0.7071f) * 0.25f - t * 1.15f;
      return Mth.sin(fallbackPhase) * 1.65f + 0.30f;
    }

    float w00 = evaluateMarkerRingWave(m00, wx, wz, t);
    int selfId = m00.id;

    float lx = (wx - (cx << 4)) * 0.0625f;
    float lz = (wz - (cz << 4)) * 0.0625f;

    int ncx = (0.5f > lx) ? (cx - 1) : (cx + 1);
    int ncz = (0.5f > lz) ? (cz - 1) : (cz + 1);
    long xMask = LOCKED_CHUNK_MASKS.get(packChunk(ncx, cz));
    long zMask = LOCKED_CHUNK_MASKS.get(packChunk(cx, ncz));

    OceanMarker mx = ((xMask & MASK_VALID) != 0L && unpackMarkerId(xMask) != selfId) ? MARKERS.get(unpackMarkerId(xMask)) : null;
    OceanMarker mz = ((zMask & MASK_VALID) != 0L && unpackMarkerId(zMask) != selfId) ? MARKERS.get(unpackMarkerId(zMask)) : null;

    if (mx == null && mz == null) return w00;

    float res = w00;
    if (mx != null) {
      float bx = (0.5f > lx) ? (0.5f - lx) : (lx - 0.5f);
      res = Mth.lerp(bx, res, evaluateMarkerRingWave(mx, wx, wz, t));
    }
    if (mz != null) {
      float bz = (0.5f > lz) ? (0.5f - lz) : (lz - 0.5f);
      res = Mth.lerp(bz, res, evaluateMarkerRingWave(mz, wx, wz, t));
    }
    return res;
  }



  private static final float[] COS_LUT = new float[512];
  private static final float[] SIN_LUT = new float[512];

  static {
    for (int i = 0; 512 != i; i++) {
      double rad = (i * (Math.PI * 2.0)) / 512.0;
      COS_LUT[i] = (float) Math.cos(rad);
      SIN_LUT[i] = (float) Math.sin(rad);
    }
    SMOOTH_LAND_DIST_4M.defaultReturnValue(-1.0f);
  }

  // Packed 64-bit chunk state bitmask:
  // [0..31]  markerId (32 bits)
  // [32..40] quantized direction angle 0..511 (9 bits)
  // [41..50] quantized distance from marker 0..1023 (10 bits)
  // [51]     inLandmassBuffer (1 bit)
  // [52]     isLandmassCore (1 bit)
  // [53]     hasLandOrShallow (1 bit)
  // [63]     locked valid flag (1 bit)
  public static final long MASK_VALID = 1L << 63;
  public static final long MASK_IN_BUFFER = 1L << 51;
  public static final long MASK_IS_CORE = 1L << 52;
  public static final long MASK_HAS_LAND = 1L << 53;

  private static final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap LOCKED_CHUNK_MASKS = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap(4096);

  public static long packChunkMask(
    int markerId, float dirX, float dirZ, float distFromMarker,
    boolean inLandmassBuffer, boolean isLandmassCore, boolean hasLandOrShallow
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
    return mask;
  }

  public static int unpackMarkerId(long mask) {
    return (int) (mask & 0xFFFFFFFFL);
  }

  public static float unpackDirX(long mask) {
    return COS_LUT[(int) ((mask >>> 32) & 511L)];
  }

  public static float unpackDirZ(long mask) {
    return SIN_LUT[(int) ((mask >>> 32) & 511L)];
  }

  public static float unpackDist(long mask) {
    return (float) ((mask >>> 41) & 1023L);
  }

  public static boolean unpackInBuffer(long mask) {
    return (mask & MASK_IN_BUFFER) != 0L;
  }

  public static boolean unpackIsCore(long mask) {
    return (mask & MASK_IS_CORE) != 0L;
  }

  public static long getChunkMask(int cx, int cz) {
    return LOCKED_CHUNK_MASKS.get(packChunk(cx, cz));
  }

  public static boolean isPureOpenOceanChunk(int cx, int cz) {
    long mask = LOCKED_CHUNK_MASKS.get(packChunk(cx, cz));
    return (mask & MASK_VALID) != 0L
    && (mask & (MASK_IN_BUFFER | MASK_IS_CORE | MASK_HAS_LAND)) == 0L;
  }

  public static boolean applyCachedFieldToBrick(
    com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick b
  ) {
    long mask = LOCKED_CHUNK_MASKS.get(packChunk(b.bx >> 4, b.bz >> 4));
    if ((mask & MASK_VALID) == 0L) return false;

    b.isOceanBiome = true;
    b.shoreDirX = unpackDirX(mask);
    b.shoreDirZ = unpackDirZ(mask);

    if ((mask & (MASK_IN_BUFFER | MASK_IS_CORE | MASK_HAS_LAND)) == 0L) {
      b.exactShoreDist = 32.0f;
      b.shoreDist = 32;
      b.baseTidePhase = 32.0f * 0.78f;
      b.seabedElevation = 0.0f;
      b.basinSize = 256;
      return true;
    }

    float landDist = sampleSmoothLandmassDist(b.bx + 0.5f, b.bz + 0.5f);
    b.exactShoreDist = landDist;
    b.shoreDist = Mth.clamp(Math.round(landDist), 0, 64);
    b.baseTidePhase = landDist * 0.78f;
    b.seabedElevation = Math.max(0.0f, 6.0f - b.waterDepth);
    b.basinSize = 256;
    return false;
  }


  private static boolean pregenActive = false;
  private static volatile boolean pregenBatchInFlight = false;
  private static int pregenCenterCx = 0;
  private static int pregenCenterCz = 0;
  private static int pregenOriginY = 63;
  private static int pregenRadius = 0;
  private static int pregenSpiralX = 0;
  private static int pregenSpiralZ = 0;
  private static int pregenStepDx = 1;
  private static int pregenStepDz = 0;
  private static int pregenSegmentLen = 1;
  private static int pregenSegmentPassed = 0;
  private static int pregenProcessed = 0;
  private static int pregenTotal = 0;
  private static long pregenStartMillis = 0L;
  private static long pregenLastReportMillis = 0L;

  public static boolean isPregenActive() {
    return pregenActive;
  }

  public static int getPregenProcessed() {
    return pregenProcessed;
  }

  public static int getPregenTotal() {
    return pregenTotal;
  }

  public static long getPregenEtaSeconds() {
    if (!pregenActive || pregenProcessed == 0 || pregenProcessed >= pregenTotal) return 0L;
    long elapsedMs = Math.max(1L, System.currentTimeMillis() - pregenStartMillis);
    long remainingChunks = Math.max(0, pregenTotal - pregenProcessed);
    return (remainingChunks * elapsedMs) / (pregenProcessed * 1000L);
  }

  public static int startPregeneration(ClientLevel level, int originXBlock, int originYBlock, int originZBlock, int radiusChunks) {
    if (level == null) return 0;
    if (!hasOrigin || MARKERS.isEmpty()) {
      initializeOriginAndInitialGrid(level);
    }

    int blockRadius = (radiusChunks + 2) * 16 + MARKER_SPACING;
    populateGridInRadius(originXBlock, originZBlock, blockRadius);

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
      advanceSpiralCursor();
      pregenProcessed++;

      long key = packChunk(cx, cz);
      if ((LOCKED_CHUNK_MASKS.get(key) & MASK_VALID) == 0L) {
        batchCoords[batchCount++] = key;
      }
    }

    if (batchCount == 0) {
      if (pregenProcessed >= pregenTotal) {
        finishPregeneration();
      } else {
        reportPregenProgress();
      }
      return;
    }

    final int count = batchCount;
    final long[] coords = batchCoords;
    net.minecraft.server.MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();

    if (server != null) {
      net.minecraft.server.level.ServerLevel serverLevel = server.getLevel(level.dimension());
      if (serverLevel != null) {
        pregenBatchInFlight = true;
        server.execute(() -> {
          try {
            long deadline = System.nanoTime() + 10_000_000L;
            for (int i = 0; count != i; i++) {
              long key = coords[i];
              int cx = (int) (key >> 32);
              int cz = (int) key;
              LevelChunk chunk = serverLevel.getChunk(cx, cz);
              scanAndLockChunk(serverLevel, chunk);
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
        if (level.hasChunk(cx, cz)) {
          scanAndLockChunk(level, level.getChunk(cx, cz));
        } else {
          registerAndResolveFromCoords(level, cx, cz, false);
        }
      }
    }

    if (pregenProcessed >= pregenTotal && !pregenBatchInFlight) {
      finishPregeneration();
    } else {
      reportPregenProgress();
    }
  }

  private static void advanceSpiralCursor() {
    pregenSpiralX += pregenStepDx;
    pregenSpiralZ += pregenStepDz;
    pregenSegmentPassed++;
    if (pregenSegmentPassed == pregenSegmentLen) {
      pregenSegmentPassed = 0;
      int tmp = pregenStepDx;
      pregenStepDx = -pregenStepDz;
      pregenStepDz = tmp;
      if (pregenStepDz == 0) {
        pregenSegmentLen++;
      }
    }
  }

  private static void scanAndLockChunk(net.minecraft.world.level.Level anyLevel, LevelChunk chunk) {
    int cx = chunk.getPos().x;
    int cz = chunk.getPos().z;
    int baseX = cx << 4;
    int baseZ = cz << 4;
    int seaLevel = anyLevel.getSeaLevel();
    int minBuild = anyLevel.getMinBuildHeight() + 1;
    int waterSurfaceCount = 0;
    boolean hasLandOrShallow = false;

    BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
    BlockPos.MutableBlockPos belowProbe = new BlockPos.MutableBlockPos();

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
              waterSurfaceCount++;
              belowProbe.set(wx, wy - 1, wz);
              if (!chunk.getBlockState(belowProbe).getFluidState().is(net.minecraft.tags.FluidTags.WATER)) {
                hasLandOrShallow = true;
                stampLandmassBlock(wx, wz);
              }
            }
            break;
          }
          if (state.is(net.minecraft.tags.BlockTags.LEAVES) || state.is(net.minecraft.tags.BlockTags.LOGS)) continue;
          break;
        }

        if (!foundWater) {
          hasLandOrShallow = true;
          stampLandmassBlock(wx, wz);
        }
      }
    }

    if (256 > waterSurfaceCount) {
      hasLandOrShallow = true;
    }
    registerAndResolveFromCoords(anyLevel, cx, cz, hasLandOrShallow);
  }

  private static long registerAndResolveFromCoords(net.minecraft.world.level.Level anyLevel, int cx, int cz, boolean hasLandOrShallow) {
    long key = packChunk(cx, cz);
    long existing = LOCKED_CHUNK_MASKS.get(key);
    if ((existing & MASK_VALID) != 0L && MARKERS.containsKey(unpackMarkerId(existing))) {
      return existing;
    }

    if (hasLandOrShallow) {
      LANDMASS_CORE_CHUNKS.add(key);
    }

    if (MARKERS.isEmpty()) return 0L;

    float chunkCenterX = (cx << 4) + 8.0f;
    float chunkCenterZ = (cz << 4) + 8.0f;

    OceanMarker closest = null;
    float bestDistSq = Float.POSITIVE_INFINITY;
    for (OceanMarker m : MARKERS.values()) {
      float dx = chunkCenterX - m.x;
      float dz = chunkCenterZ - m.z;
      float d2 = dx * dx + dz * dz;
      if (bestDistSq > d2) {
        bestDistSq = d2;
        closest = m;
      }
    }
    if (closest == null) return 0L;

    float distFromMarker = Mth.sqrt(bestDistSq);
    float distToLandmass = computeDistanceToLandmassAnyLevel(anyLevel, cx, cz);
    boolean isCore = LANDMASS_CORE_CHUNKS.contains(key) || 1.0f >= distToLandmass;
    boolean inOrangeBuffer = !isCore && (LANDMASS_BUFFER_BLOCKS >= distToLandmass);

    float dirX = chunkCenterX - closest.x;
    float dirZ = chunkCenterZ - closest.z;
    float len = Mth.sqrt(dirX * dirX + dirZ * dirZ);
    if (len > 1.0e-3f) {
      dirX /= len;
      dirZ /= len;
    } else {
      dirX = 0.7071f;
      dirZ = 0.7071f;
    }

    if (inOrangeBuffer || (52.0f >= distToLandmass && distToLandmass > 1.0f)) {
      float edgeDirX = 0.0f;
      float edgeDirZ = 0.0f;
      for (int dz = -3; 3 >= dz; dz++) {
        for (int dx = -3; 3 >= dx; dx++) {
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
        float blend = inOrangeBuffer ? 0.75f : Mth.clamp(1.0f - (distToLandmass - 20.0f) / 32.0f, 0.0f, 0.55f);
        dirX = Mth.lerp(blend, dirX, edgeDirX);
        dirZ = Mth.lerp(blend, dirZ, edgeDirZ);
        float nLen = Mth.sqrt(dirX * dirX + dirZ * dirZ);
        if (nLen > 1.0e-3f) {
          dirX /= nLen;
          dirZ /= nLen;
        }
      }
    }

    long lockedMask = packChunkMask(closest.id, dirX, dirZ, distFromMarker, inOrangeBuffer, isCore, hasLandOrShallow);
    LOCKED_CHUNK_MASKS.put(key, lockedMask);
    dirty = true;
    return lockedMask;
  }

  private static float computeDistanceToLandmassAnyLevel(net.minecraft.world.level.Level anyLevel, int cx, int cz) {
    long selfKey = packChunk(cx, cz);
    if (LANDMASS_CORE_CHUNKS.contains(selfKey)) return 0.0f;
    float minBlocks = 64.0f;
    for (int dz = -2; 2 >= dz; dz++) {
      for (int dx = -2; 2 >= dx; dx++) {
        if (dx == 0 && dz == 0) continue;
        int ncx = cx + dx;
        int ncz = cz + dz;
        long nKey = packChunk(ncx, ncz);
        boolean isLand = LANDMASS_CORE_CHUNKS.contains(nKey);
        if (!isLand && anyLevel.hasChunk(ncx, ncz)) {
          var nc = anyLevel.getChunk(ncx, ncz);
          int surfY = nc.getHeight(Heightmap.Types.WORLD_SURFACE, 8, 8);
          if (surfY >= anyLevel.getSeaLevel()) {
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

  private static void reportPregenProgress() {
    pregenLastReportMillis = System.currentTimeMillis();
  }

  private static void finishPregeneration() {
    pregenActive = false;
    pregenBatchInFlight = false;
    saveToDisk();

    Minecraft mc = Minecraft.getInstance();
    if (mc.player != null) {
      float elapsedSec = (System.currentTimeMillis() - pregenStartMillis) * 0.001f;
      mc.player.displayClientMessage(
        Component.literal(String.format("Ocean wave pregeneration complete: %d chunks saved in %.1fs.", pregenTotal, elapsedSec)),
        false
      );
    }
  }

}
