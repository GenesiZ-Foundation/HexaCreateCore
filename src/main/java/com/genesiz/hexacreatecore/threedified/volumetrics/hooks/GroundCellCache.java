package com.genesiz.hexacreatecore.threedified.volumetrics.hooks;

import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.GroundDustVolumetricDictionary;
import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.JungleMistVolumetricDictionary;
import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.VolumetricDictionary;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

public final class GroundCellCache {

  public static final int CELL_SPACING = 20;
  public static final int MAX_BLOCK_RADIUS = 14;
  public static final int GRID_SPAN = MAX_BLOCK_RADIUS * 2 + 1; // 29x29 max footprint

  public static final byte LEDGE_POS_Z = 1;
  public static final byte LEDGE_NEG_Z = 2;
  public static final byte LEDGE_POS_X = 4;
  public static final byte LEDGE_NEG_X = 8;

  private static final Map<Long, CachedCell> CELLS = new HashMap<>(4096);
  private static ClientLevel cachedLevel = null;
  private static long worldSeed = 0L;
  private static float seedOffsetX = 0.0f;
  private static float seedOffsetZ = 0.0f;
  private static int frameBuildBudget = 48;

  private GroundCellCache() {}

  public static void clear() {
    CELLS.clear();
    cachedLevel = null;
  }

  public static void beginFrame(ClientLevel level, int maxNewCells) {
    if (level != cachedLevel) {
      CELLS.clear();
      cachedLevel = level;
      worldSeed = extractClientWorldSeed(level);
      seedOffsetX = ((worldSeed & 0xFFFFL) - 32768L) * 0.031f;
      seedOffsetZ = (((worldSeed >>> 16) & 0xFFFFL) - 32768L) * 0.031f;
    }
    if (CELLS.size() > 16000) {
      CELLS.clear();
    }
    frameBuildBudget = maxNewCells;
  }

  public static CachedCell getOrBuild(ClientLevel level, int cellX, int cellZ) {
    long key = (((long) cellX) << 32) ^ (cellZ & 0xFFFFFFFFL);
    CachedCell existing = CELLS.get(key);
    if (existing != null) {
      return existing;
    }

    if (frameBuildBudget <= 0) {
      return null;
    }

    long hash = cellHash(cellX, cellZ);
    int worldX = cellWorldX(cellX, hash);
    int worldZ = cellWorldZ(cellZ, hash);

    if (level.getChunkSource().getChunkNow(worldX >> 4, worldZ >> 4) == null) {
      return null;
    }

    int surfaceY = level.getHeight(Heightmap.Types.WORLD_SURFACE, worldX, worldZ);
    if (surfaceY <= level.getMinBuildHeight() + 1) {
      // Chunk heightmap hasn't synced yet — retry next frame without caching EMPTY
      return null;
    }

    frameBuildBudget--;
    CachedCell built = buildCell(level, cellX, cellZ, hash, worldX, worldZ, surfaceY);
    CELLS.put(key, built);
    return built;
  }

  private static long extractClientWorldSeed(ClientLevel level) {
    try {
      BiomeManager bm = level.getBiomeManager();
      for (Field f : BiomeManager.class.getDeclaredFields()) {
        if (f.getType() == long.class) {
          f.setAccessible(true);
          return f.getLong(bm);
        }
      }
    } catch (Throwable ignored) {
    }
    return level.dimension().location().hashCode() * 6364136223846793005L;
  }

  private static long cellHash(int cellX, int cellZ) {
    long h = (cellX * 73428767L) ^ (cellZ * 912931L) ^ (worldSeed * 1442695040888963407L);
    h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
    h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
    return h ^ (h >>> 31);
  }

  private static int cellWorldX(int cellX, long hash) {
    float jitterX = (((hash & 0xFF) / 255.0f) - 0.5f) * 12.0f;
    return cellX * CELL_SPACING + (CELL_SPACING / 2) + Math.round(jitterX);
  }

  private static int cellWorldZ(int cellZ, long hash) {
    float jitterZ = ((((hash >> 8) & 0xFF) / 255.0f) - 0.5f) * 12.0f;
    return cellZ * CELL_SPACING + (CELL_SPACING / 2) + Math.round(jitterZ);
  }

  private static float cellMacroNoise(int worldX, int worldZ) {
    return seededFbm2D(worldX * 0.022f + seedOffsetX, worldZ * 0.022f + seedOffsetZ);
  }

  private static CachedCell buildCell(
    ClientLevel level, int cellX, int cellZ,
    long hash, int worldX, int worldZ, int surfaceY
  ) {

    float macroNoise = cellMacroNoise(worldX, worldZ);
    if (macroNoise < 0.32f) {
      return CachedCell.EMPTY;
    }

    if (surfaceY <= level.getMinBuildHeight() + 1) {
      return CachedCell.EMPTY;
    }

    BlockPos samplePos = new BlockPos(worldX, surfaceY, worldZ);
    Holder<Biome> biomeHolder = level.getBiome(samplePos);
    Biome biome = biomeHolder.value();

    float sizeRoll = ((hash >>> 24) & 0xFF) / 255.0f;
    float sizeBoost = Mth.clamp((macroNoise - 0.32f) * 1.5f, 0.0f, 1.0f);
    float sizeMix = Mth.clamp(sizeRoll * 0.65f + sizeBoost * 0.35f, 0.0f, 1.0f);
    sizeMix = sizeMix * sizeMix * (0.45f + 0.55f * sizeMix);

    VolumetricDictionary dict = null;
    float radius = 6.5f;
    float height = 1.35f;

    if (biomeHolder.is(BiomeTags.IS_JUNGLE)) {
      if (macroNoise < 0.36f) return CachedCell.EMPTY;
      dict = JungleMistVolumetricDictionary.INSTANCE;
      radius = Mth.lerp(sizeMix, 4.0f, 13.5f);
      height = Mth.lerp(sizeMix, 1.15f, 2.25f);
    } else {
      float temp = biome.getBaseTemperature();
      boolean isDesert = biomeHolder.is(BiomeTags.IS_BADLANDS) || (temp >= 1.8f && !biome.hasPrecipitation());
      if (isDesert) {
        if (macroNoise < 0.33f) return CachedCell.EMPTY;
        dict = GroundDustVolumetricDictionary.DESERT;
        radius = Mth.lerp(sizeMix, 3.6f, 13.5f);
        height = Mth.lerp(sizeMix, 0.95f, 1.95f);
      } else if (temp >= 1.0f) {
        if (macroNoise < 0.42f) return CachedCell.EMPTY;
        dict = GroundDustVolumetricDictionary.HOT_BIOME;
        radius = Mth.lerp(sizeMix, 3.5f, 10.5f);
        height = Mth.lerp(sizeMix, 0.85f, 1.45f);
      }
    }

    if (dict == null) {
      return CachedCell.EMPTY;
    }

    // Find up to 2 active neighboring cells and randomly bridge toward them so drifts merge into ribbons
    float bridge1Dx = 0.0f;
    float bridge1Dz = 0.0f;
    float bridge1Strength = 0.0f;
    float bridge2Dx = 0.0f;
    float bridge2Dz = 0.0f;
    float bridge2Strength = 0.0f;

    int[] nOffsetsX = { 1, -1, 0, 0, 1, -1 };
    int[] nOffsetsZ = { 0, 0, 1, -1, 1, -1 };
    for (int n = 0; n < nOffsetsX.length; n++) {
      int ncx = cellX + nOffsetsX[n];
      int ncz = cellZ + nOffsetsZ[n];
      long nh = cellHash(ncx, ncz);
      int nwx = cellWorldX(ncx, nh);
      int nwz = cellWorldZ(ncz, nh);
      if (cellMacroNoise(nwx, nwz) < 0.34f) continue;

      // Deterministic ~55% chance to form a connecting sand/mist bridge to this active neighbor
      long pairHash = hash ^ nh;
      if (((pairHash >>> 12) & 0xFF) > 140) continue;

      float toNx = (nwx - worldX) * 0.5f;
      float toNz = (nwz - worldZ) * 0.5f;
      float strength = 0.55f + (((pairHash >>> 20) & 0xFF) / 255.0f) * 0.35f;

      if (bridge1Strength == 0.0f) {
        bridge1Dx = toNx;
        bridge1Dz = toNz;
        bridge1Strength = strength;
      } else if (bridge2Strength == 0.0f) {
        bridge2Dx = toNx;
        bridge2Dz = toNz;
        bridge2Strength = strength;
        break;
      }
    }

    // Expand radius enough to reach midpoint bridges when connected
    float effectiveRadius = radius;
    if (bridge1Strength > 0.0f) {
      float b1Len = Mth.sqrt(bridge1Dx * bridge1Dx + bridge1Dz * bridge1Dz) + 4.5f;
      effectiveRadius = Math.max(effectiveRadius, Math.min((float) MAX_BLOCK_RADIUS, b1Len));
    }
    if (bridge2Strength > 0.0f) {
      float b2Len = Mth.sqrt(bridge2Dx * bridge2Dx + bridge2Dz * bridge2Dz) + 4.5f;
      effectiveRadius = Math.max(effectiveRadius, Math.min((float) MAX_BLOCK_RADIUS, b2Len));
    }

    int blockRadius = Math.min(MAX_BLOCK_RADIUS, Math.max(2, Mth.ceil(effectiveRadius)));
    short[] groundY = new short[GRID_SPAN * GRID_SPAN];
    byte[] ledges = new byte[GRID_SPAN * GRID_SPAN];
    float[] shapeMask = new float[GRID_SPAN * GRID_SPAN];
    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

    float stretchAngle = 0.65f + (seededNoise2D(worldX * 0.008f, worldZ * 0.008f) - 0.5f) * 1.1f;
    float cosA = Mth.cos(stretchAngle);
    float sinA = Mth.sin(stretchAngle);
    float invCoreRadius = 1.0f / Math.max(0.5f, radius);

    for (int dz = -blockRadius; dz <= blockRadius; dz++) {
      int row = (dz + MAX_BLOCK_RADIUS) * GRID_SPAN;
      for (int dx = -blockRadius; dx <= blockRadius; dx++) {
        int col = dx + MAX_BLOCK_RADIUS;
        int idx = row + col;

        int wx = worldX + dx;
        int wz = worldZ + dz;

        float warpX = (seededFbm2D(wx * 0.12f + seedOffsetX, wz * 0.12f + seedOffsetZ) - 0.5f) * 0.95f;
        float warpZ = (seededFbm2D(wx * 0.12f - seedOffsetZ, wz * 0.12f + seedOffsetX) - 0.5f) * 0.95f;

        // Primary organic drift lobe
        float rx = (dx * cosA - dz * sinA) * invCoreRadius;
        float rz = (dx * sinA + dz * cosA) * invCoreRadius;
        float sx = rx * 0.78f + warpX;
        float sz = rz * 1.28f + warpZ;
        float coreDensity = Mth.clamp(1.0f - (sx * sx + sz * sz), 0.0f, 1.0f);

        // Optional connecting bridge tendrils toward neighboring drifts
        float bridgeDensity = 0.0f;
        if (bridge1Strength > 0.0f) {
          bridgeDensity = Math.max(bridgeDensity, evalCapsuleDensity(dx, dz, bridge1Dx, bridge1Dz, 4.6f, warpX * 3.2f, warpZ * 3.2f) * bridge1Strength);
        }
        if (bridge2Strength > 0.0f) {
          bridgeDensity = Math.max(bridgeDensity, evalCapsuleDensity(dx, dz, bridge2Dx, bridge2Dz, 4.6f, warpX * 3.2f, warpZ * 3.2f) * bridge2Strength);
        }

        float combined = Math.max(coreDensity, bridgeDensity);
        float wisp = seededFbm2D(wx * 0.21f + seedOffsetX * 1.7f, wz * 0.21f - seedOffsetZ * 1.3f);
        float mask = Mth.clamp(combined * (0.55f + 0.75f * wisp), 0.0f, 1.0f);
        mask = mask * mask;

        if (mask <= 0.02f) {
          groundY[idx] = Short.MIN_VALUE;
          shapeMask[idx] = 0.0f;
        } else {
          groundY[idx] = findSolidGroundY(level, wx, wz, cursor);
          shapeMask[idx] = mask;
        }
      }
    }
    for (int dz = -blockRadius; dz <= blockRadius; dz++) {
      int gz = dz + MAX_BLOCK_RADIUS;
      int row = gz * GRID_SPAN;
      for (int dx = -blockRadius; dx <= blockRadius; dx++) {
        int gx = dx + MAX_BLOCK_RADIUS;
        int idx = row + gx;
        short y = groundY[idx];
        if (y == Short.MIN_VALUE) continue;
        byte mask = 0;
        short yPosZ = (gz + 1 < GRID_SPAN) ? groundY[idx + GRID_SPAN] : Short.MIN_VALUE;
        short yNegZ = (gz - 1 >= 0) ? groundY[idx - GRID_SPAN] : Short.MIN_VALUE;
        short yPosX = (gx + 1 < GRID_SPAN) ? groundY[idx + 1] : Short.MIN_VALUE;
        short yNegX = (gx - 1 >= 0) ? groundY[idx - 1] : Short.MIN_VALUE;
        if (yPosZ != Short.MIN_VALUE && yPosZ < y) mask |= LEDGE_POS_Z;
        if (yNegZ != Short.MIN_VALUE && yNegZ < y) mask |= LEDGE_NEG_Z;
        if (yPosX != Short.MIN_VALUE && yPosX < y) mask |= LEDGE_POS_X;
        if (yNegX != Short.MIN_VALUE && yNegX < y) mask |= LEDGE_NEG_X;
        ledges[idx] = mask;
      }
    }
    float timeOffset = (hash & 0x3F) * 0.1f;
    return new CachedCell(dict, worldX, surfaceY, worldZ, effectiveRadius, height, timeOffset, groundY, ledges, shapeMask);
  }
  /** Evaluates distance to a connecting wind-bridge segment from (0,0) to (bx,bz). */
  private static float evalCapsuleDensity(
    float px, float pz,
    float bx, float bz,
    float halfWidth,
    float warpX, float warpZ
  ) {
    float wx = px + warpX;
    float wz = pz + warpZ;
    float bLenSq = bx * bx + bz * bz;
    if (bLenSq < 1.0e-3f) return 0.0f;
    float t = Mth.clamp((wx * bx + wz * bz) / bLenSq, 0.0f, 1.0f);
    float closestX = bx * t;
    float closestZ = bz * t;
    float dx = wx - closestX;
    float dz = wz - closestZ;
    float dSq = (dx * dx + dz * dz) / (halfWidth * halfWidth);
    return Mth.clamp(1.0f - dSq, 0.0f, 1.0f);
  }
  private static float seededFbm2D(float x, float z) {
    float n0 = seededNoise2D(x, z) * 0.62f;
    float n1 = seededNoise2D(x * 2.13f + 19.4f, z * 2.13f - 11.7f) * 0.38f;
    return n0 + n1;
  }
  private static float seededNoise2D(float x, float z) {
    int xi = Mth.floor(x);
    int zi = Mth.floor(z);
    float xf = x - xi;
    float zf = z - zi;
    float u = xf * xf * (3.0f - 2.0f * xf);
    float v = zf * zf * (3.0f - 2.0f * zf);
    float c00 = hash2D(xi, zi);
    float c10 = hash2D(xi + 1, zi);
    float c01 = hash2D(xi, zi + 1);
    float c11 = hash2D(xi + 1, zi + 1);
    float nx0 = Mth.lerp(u, c00, c10);
    float nx1 = Mth.lerp(u, c01, c11);
    return Mth.lerp(v, nx0, nx1);
  }
  private static float hash2D(int x, int z) {
    long h = worldSeed ^ (x * 341873128712L) ^ (z * 132897987541L);
    h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
    h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
    h = h ^ (h >>> 31);
    return ((h >>> 40) & 0xFFFFFFL) / (float) 0x1000000L;
  }
  private static short findSolidGroundY(ClientLevel level, int wx, int wz, BlockPos.MutableBlockPos cursor) {
    int topY = level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz);
    cursor.set(wx, topY - 1, wz);
    int steps = 0;
    while (steps < 5 && cursor.getY() > level.getMinBuildHeight()) {
      BlockState state = level.getBlockState(cursor);
      if (state.isSolidRender(level, cursor)) {
        return (short) cursor.getY();
      }
      if (!state.getFluidState().isEmpty()) {
        return Short.MIN_VALUE;
      }
      cursor.move(0, -1, 0);
      steps++;
    }
    return Short.MIN_VALUE;
  }
  public static final class CachedCell {
    public static final CachedCell EMPTY = new CachedCell(null, 0, 0, 0, 0.0f, 0.0f, 0.0f, null, null, null);
    public final VolumetricDictionary dictionary;
    public final int worldX;
    public final int surfaceY;
    public final int worldZ;
    public final float radius;
    public final float height;
    public final float timeOffset;
    public final short[] groundY;
    public final byte[] ledges;
    public final float[] shapeMask;
    public CachedCell(
      VolumetricDictionary dictionary,
      int worldX, int surfaceY, int worldZ,
      float radius, float height, float timeOffset,
      short[] groundY, byte[] ledges, float[] shapeMask
    ) {
      this.dictionary = dictionary;
      this.worldX = worldX;
      this.surfaceY = surfaceY;
      this.worldZ = worldZ;
      this.radius = radius;
      this.height = height;
      this.timeOffset = timeOffset;
      this.groundY = groundY;
      this.ledges = ledges;
      this.shapeMask = shapeMask;
    }
    public boolean isEmpty() {
      return dictionary == null;
    }
  }
}
