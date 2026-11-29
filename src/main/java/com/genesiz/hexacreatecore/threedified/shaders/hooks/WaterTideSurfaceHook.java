package com.genesiz.hexacreatecore.threedified.shaders.hooks;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings;
import com.genesiz.hexacreatecore.threedified.ambiance.AmbiancePlayerWake;
import com.genesiz.hexacreatecore.threedified.shaders.dictionaries.ShaderDictionary;
import com.genesiz.hexacreatecore.threedified.shaders.dictionaries.WaterTideShaderDictionary;
import com.genesiz.hexacreatecore.threedified.threedishapes_hooks.LeafPatchSwayHook;
import com.genesiz.hexacreatecore.threedified.threedishapes_hooks.SodiumSectionRebuildHelper;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

public final class WaterTideSurfaceHook {

  private static final int CHUNK_SIZE = 16;
  private static final double WAVE_HEADING = 0.62;
  private static final ResourceLocation WATER_STILL_TEX = ResourceLocation.withDefaultNamespace("block/water_still");
  private static final BlockPos.MutableBlockPos LIGHT_PROBE = new BlockPos.MutableBlockPos();


  private static final Map<Long, PackedTideChunk> CHUNKS = new HashMap<>(512);
  private static volatile LongSet suppressedWaterBlocks = LongSets.EMPTY_SET;
  private static LongSet dirtySections = new LongOpenHashSet();

  private static ClientLevel cachedLevel = null;
  private static double lastEvalX = Double.NaN;
  private static double lastEvalZ = Double.NaN;
  private static float lastTideRadius = -1.0f;

  private WaterTideSurfaceHook() {}

  public static boolean isCurrentThreadWaterSuppressed() {
    LongSet set = suppressedWaterBlocks;
    if (set.isEmpty()) return false;
    long packed = LeafPatchSwayHook.getThreadMeshPos();
    return packed != Long.MIN_VALUE && set.contains(packed);
  }

  public static void clear() {
    CHUNKS.clear();
    suppressedWaterBlocks = LongSets.EMPTY_SET;
    dirtySections.clear();
    cachedLevel = null;
    lastEvalX = Double.NaN;
    lastTideRadius = -1.0f;
  }

  public static void invalidateChunk(int cx, int cz) {
    long key = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
    if (CHUNKS.remove(key) != null) {
      lastEvalX = Double.NaN;
    }
  }

  public static float computeTideOffset(ClientLevel level, float partialTick) {
    float dayTime = level.getTimeOfDay(partialTick);
    int moonPhase = level.getMoonPhase();

    float lunarAlignment = Math.abs(Mth.cos(moonPhase * (Mth.PI * 0.25f)));
    float springNeapScale = 0.55f + 0.45f * lunarAlignment;

    float semiDiurnal = Mth.sin(dayTime * Mth.TWO_PI * 2.0f - 0.6f);
    float diurnal = 0.22f * Mth.cos(dayTime * Mth.TWO_PI);

    float rawTide = (semiDiurnal * 0.28f + diurnal * 0.08f) * springNeapScale + 0.04f;
    return Mth.clamp(rawTide, -0.26f, 0.38f);
  }

  public static void render(
    PoseStack poseStack,
    MultiBufferSource bufferSource,
    ClientLevel level,
    Camera camera,
    float partialTick,
    float timeSeconds
  ) {
    float tideRadius = AmbianceClientSettings.getTideRadius();
    if (tideRadius <= 0.0f || !level.dimensionType().hasSkyLight()) {
      if (!suppressedWaterBlocks.isEmpty()) {
        suppressedWaterBlocks = LongSets.EMPTY_SET;
        for (long sec : dirtySections) {
          SodiumSectionRebuildHelper.markSectionDirtyImmediate(SectionPos.x(sec), SectionPos.y(sec), SectionPos.z(sec));
        }
        dirtySections.clear();
      }
      lastTideRadius = 0.0f;
      return;
    }

    int chunkRadius = Math.max(1, Mth.ceil(tideRadius / CHUNK_SIZE));
    int maxCachedChunks = Math.max(1024, (chunkRadius * 2 + 4) * (chunkRadius * 2 + 4));

    if (level != cachedLevel) {
      clear();
      cachedLevel = level;
    }
    if (CHUNKS.size() > maxCachedChunks) {
      CHUNKS.clear();
    }

    float tideOffset = computeTideOffset(level, partialTick);
    Vec3 camPos = camera.getPosition();
    int centerChunkX = Mth.floor(camPos.x) >> 4;
    int centerChunkZ = Mth.floor(camPos.z) >> 4;

    int buildBudget = (tideRadius > 128.0f) ? 32 : 16;
    for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
      int cz = centerChunkZ + dz;
      for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
        int cx = centerChunkX + dx;
        long key = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
        if (!CHUNKS.containsKey(key)) {
          if (buildBudget <= 0) continue;
          if (level.getChunkSource().getChunkNow(cx, cz) == null) continue;
          buildBudget--;
          CHUNKS.put(key, buildPackedChunk(level, cx, cz));
          lastEvalX = Double.NaN;
        }
      }
    }

    double moveDx = camPos.x - lastEvalX;
    double moveDz = camPos.z - lastEvalZ;
    if (Double.isNaN(lastEvalX) || lastTideRadius != tideRadius || (moveDx * moveDx + moveDz * moveDz) >= 100.0) {
      lastEvalX = camPos.x;
      lastEvalZ = camPos.z;
      lastTideRadius = tideRadius;
      updateActiveWaterSuppression(centerChunkX, centerChunkZ, chunkRadius, camPos.x, camPos.z, tideRadius);
    }

    Vector3f look = camera.getLookVector();
    float lookHorizSq = look.x * look.x + look.z * look.z;
    boolean checkCone = lookHorizSq > 0.08f;
    float invLookHoriz = checkCone ? Mth.invSqrt(lookHorizSq) : 0.0f;
    float fwdX = look.x * invLookHoriz;
    float fwdZ = look.z * invLookHoriz;

    float wakeMult = AmbianceClientSettings.getPlayerWakeMultiplier();
    boolean hasWake = AmbiancePlayerWake.valid && wakeMult > 0.0f;
    float wakeX = (float) AmbiancePlayerWake.posX;
    float wakeY = (float) AmbiancePlayerWake.posY;
    float wakeZ = (float) AmbiancePlayerWake.posZ;
    float wakeSpeed = AmbiancePlayerWake.horizSpeed * wakeMult;

    @SuppressWarnings("deprecation")
    TextureAtlasSprite waterSprite = Minecraft.getInstance()
      .getTextureAtlas(TextureAtlas.LOCATION_BLOCKS)
      .apply(WATER_STILL_TEX);

    float u0 = waterSprite.getU0();
    float v0 = waterSprite.getV0();
    float u1 = waterSprite.getU1();
    float v1 = waterSprite.getV1();

    boolean anyRendered = false;
    Matrix4f mat = poseStack.last().pose();
    VertexConsumer vc = null;
    ShaderDictionary dict = WaterTideShaderDictionary.INSTANCE;

    for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
      int cz = centerChunkZ + dz;
      float chunkRelZ = (cz * CHUNK_SIZE + 8.0f) - (float) camPos.z;

      for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
        int cx = centerChunkX + dx;
        float chunkRelX = (cx * CHUNK_SIZE + 8.0f) - (float) camPos.x;

        float chunkDistSq = chunkRelX * chunkRelX + chunkRelZ * chunkRelZ;
        if (chunkDistSq > (tideRadius + 16.0f) * (tideRadius + 16.0f)) continue;

        if (checkCone && chunkDistSq > 256.0f) {
          float dot = chunkRelX * fwdX + chunkRelZ * fwdZ;
          if (dot < 0.0f && (dot * dot) > (0.24f * chunkDistSq)) continue;
        }

        long key = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
        PackedTideChunk chunk = CHUNKS.get(key);
        if (chunk == null || !chunk.active || chunk.count == 0) continue;

        if (!anyRendered) {
          anyRendered = true;
          vc = bufferSource.getBuffer(com.genesiz.hexacreatecore.threedified.RawGeometry.AMBIANCE_WATER);
        }

        boolean detailedWaves = chunkDistSq < (56.0f * 56.0f);
        emitChunkWater(
          vc, mat, level, chunk,
          camPos.x, camPos.y, camPos.z,
          tideOffset, timeSeconds,
          detailedWaves,
          hasWake && chunkDistSq < (36.0f * 36.0f),
          wakeX, wakeY, wakeZ, wakeSpeed,
          u0, v0, u1, v1,
          dict
        );
      }
    }

    if (anyRendered && bufferSource instanceof MultiBufferSource.BufferSource bs) {
      bs.endBatch(com.genesiz.hexacreatecore.threedified.RawGeometry.AMBIANCE_WATER);
    }
  }

  private static void emitChunkWater(
    VertexConsumer vc,
    Matrix4f mat,
    ClientLevel level,
    PackedTideChunk chunk,
    double camX, double camY, double camZ,
    float tideOffset,
    float timeSeconds,
    boolean detailedWaves,
    boolean checkWake,
    float wakeX, float wakeY, float wakeZ, float wakeSpeed,
    float u0, float v0, float u1, float v1,
    ShaderDictionary dict
  ) {
    int[] wxArr = chunk.wx;
    int[] wzArr = chunk.wz;
    float[] baseYArr = chunk.baseWaterY;
    float[] groundYArr = chunk.groundTopY;
    int[] biomeArr = chunk.biomeRgb;
    int[] lightArr = chunk.light;
    byte[] flagArr = chunk.flags;

    int count = chunk.count;

    for (int i = 0; i < count; i++) {
      byte flags = flagArr[i];
      boolean isBeach = (flags & 1) != 0;
      boolean nearShore = (flags & 2) != 0;

      if (!detailedWaves) {
        if (isBeach) continue;
        if (!nearShore && (((wxArr[i] & 1) != 0) || ((wzArr[i] & 1) != 0))) continue;
      }

      int wx = wxArr[i];
      int wz = wzArr[i];
      float baseWaterY = baseYArr[i];
      float x0 = (float) (wx - camX);
      float z0 = (float) (wz - camZ);
      int span = (!detailedWaves && !nearShore) ? 2 : 1;
      float x1 = x0 + span;
      float z1 = z0 + span;

      int biomeRgb = biomeArr[i];
      int light = lightArr[i];

      if (!chunk.lightRefreshed && chunk.count > 0) {
        LIGHT_PROBE.set(wxArr[0], Mth.floor(baseYArr[0]) + 1, wzArr[0]);
        if (LevelRenderer.getLightColor(level, LIGHT_PROBE) != 0) {
          chunk.lightRefreshed = true;
          for (int k = 0; k < chunk.count; k++) {
            LIGHT_PROBE.set(wxArr[k], Mth.floor(baseYArr[k]) + 1, wzArr[k]);
            int refreshed = LevelRenderer.getLightColor(level, LIGHT_PROBE);
            if (refreshed != 0) lightArr[k] = refreshed;
          }
        }
      }

      if (!detailedWaves) {
        float wy = Math.max(Mth.floor(baseWaterY) + 0.05f, baseWaterY + tideOffset);
        float relY = (float) (wy - camY);
        int col = (biomeRgb & 0x00FFFFFF) | (132 << 24);

        com.genesiz.hexacreatecore.threedified.RawGeometry.texturedVertex(vc, mat, x1, relY, z1, u1, v1, col, light);
        com.genesiz.hexacreatecore.threedified.RawGeometry.texturedVertex(vc, mat, x0, relY, z1, u0, v1, col, light);
        com.genesiz.hexacreatecore.threedified.RawGeometry.texturedVertex(vc, mat, x0, relY, z0, u0, v0, col, light);
        com.genesiz.hexacreatecore.threedified.RawGeometry.texturedVertex(vc, mat, x1, relY, z0, u1, v0, col, light);
        continue;
      }

      float groundTopY = groundYArr[i];
      long v11 = sampleWaterCorner(dict, wx + 1, wz + 1, baseWaterY, groundTopY, biomeRgb, isBeach, nearShore, camY, tideOffset, timeSeconds, checkWake, wakeX, wakeY, wakeZ, wakeSpeed);
      long v01 = sampleWaterCorner(dict, wx,     wz + 1, baseWaterY, groundTopY, biomeRgb, isBeach, nearShore, camY, tideOffset, timeSeconds, checkWake, wakeX, wakeY, wakeZ, wakeSpeed);
      long v00 = sampleWaterCorner(dict, wx,     wz,     baseWaterY, groundTopY, biomeRgb, isBeach, nearShore, camY, tideOffset, timeSeconds, checkWake, wakeX, wakeY, wakeZ, wakeSpeed);
      long v10 = sampleWaterCorner(dict, wx + 1, wz,     baseWaterY, groundTopY, biomeRgb, isBeach, nearShore, camY, tideOffset, timeSeconds, checkWake, wakeX, wakeY, wakeZ, wakeSpeed);

      int c11 = (int) (v11 >>> 32);
      int c01 = (int) (v01 >>> 32);
      int c00 = (int) (v00 >>> 32);
      int c10 = (int) (v10 >>> 32);
      if (isBeach && ((c11 | c01 | c00 | c10) >>> 24) <= 2) continue;

      float y11 = Float.intBitsToFloat((int) v11);
      float y01 = Float.intBitsToFloat((int) v01);
      float y00 = Float.intBitsToFloat((int) v00);
      float y10 = Float.intBitsToFloat((int) v10);

      com.genesiz.hexacreatecore.threedified.RawGeometry.texturedVertex(vc, mat, x1, y11, z1, u1, v1, c11, light);
      com.genesiz.hexacreatecore.threedified.RawGeometry.texturedVertex(vc, mat, x0, y01, z1, u0, v1, c01, light);
      com.genesiz.hexacreatecore.threedified.RawGeometry.texturedVertex(vc, mat, x0, y00, z0, u0, v0, c00, light);
      com.genesiz.hexacreatecore.threedified.RawGeometry.texturedVertex(vc, mat, x1, y10, z0, u1, v0, c10, light);
    }
  }

  private static long sampleWaterCorner(
    ShaderDictionary dict,
    int cornerX, int cornerZ,
    float baseWaterY, float groundTopY,
    int biomeWaterRgb, boolean isShoreBeach, boolean isNearShore,
    double camY, float tideOffset, float timeSeconds,
    boolean hasWake, float wakeX, float wakeY, float wakeZ, float wakeSpeed
  ) {
    float swash = Mth.sin((cornerX + cornerZ) * 0.34f - timeSeconds * 2.0f) * 0.045f;
    float dynamicWaterY = baseWaterY + tideOffset + swash;

    float minFloorY = Mth.floor(baseWaterY) + 0.05f;
    if (dynamicWaterY < minFloorY) dynamicWaterY = minFloorY;

    float renderY;
    int baseRgb;
    int alpha;

    if (!isShoreBeach) {
      renderY = (float) (dynamicWaterY - camY);
      float radialT = isNearShore ? 0.52f : 0.22f;
      int waveTint = dict.sampleArgb((float) cornerX, (float) cornerZ, WAVE_HEADING, radialT, timeSeconds);
      baseRgb = ShaderDictionary.lerpArgb(biomeWaterRgb, waveTint & 0x00FFFFFF, 0.58f);
      alpha = 142;
    } else {
      float submerge = dynamicWaterY - groundTopY;
      if (submerge > 0.004f) {
        renderY = (float) (dynamicWaterY - camY);
        float radialT = Mth.clamp(0.76f - submerge * 0.65f, 0.44f, 0.78f);
        int waveTint = dict.sampleArgb((float) cornerX, (float) cornerZ, WAVE_HEADING, radialT, timeSeconds);
        baseRgb = ShaderDictionary.lerpArgb(biomeWaterRgb, waveTint & 0x00FFFFFF, 0.75f);
        alpha = Math.round(Mth.clamp(submerge * 420.0f, 35.0f, 185.0f));
      } else if (submerge > -0.34f) {
        renderY = (float) (groundTopY + 0.006f - camY);
        int wetTint = dict.sampleArgb((float) cornerX, (float) cornerZ, WAVE_HEADING, 0.92f, timeSeconds);
        baseRgb = wetTint & 0x00FFFFFF;
        alpha = (wetTint >>> 24) & 0xFF;
      } else {
        renderY = (float) (groundTopY + 0.006f - camY);
        return Float.floatToRawIntBits(renderY) & 0xFFFFFFFFL;
      }
    }

    if (hasWake && Math.abs(baseWaterY - wakeY) < 2.2f) {
      float pdx = cornerX - wakeX;
      float pdz = cornerZ - wakeZ;
      float pDistSq = pdx * pdx + pdz * pdz;
      if (pDistSq < 12.25f) {
        float pDist = Mth.sqrt(pDistSq);
        float ring = Mth.sin(pDist * 4.5f - timeSeconds * 6.5f);
        float falloff = (1.0f - (pDist / 3.5f)) * (0.25f + Math.min(1.25f, wakeSpeed * 4.0f));
        renderY += ring * 0.024f * falloff;
        if (ring > 0.0f) {
          baseRgb = ShaderDictionary.lerpArgb(baseRgb, 0x86D4EC, Math.min(0.45f, ring * falloff * 0.35f));
        }
      }
    }

    int col = (baseRgb & 0x00FFFFFF) | (alpha << 24);
    return (((long) col) << 32) | (Float.floatToRawIntBits(renderY) & 0xFFFFFFFFL);
  }

  private static void updateActiveWaterSuppression(
    int centerChunkX, int centerChunkZ, int chunkRadius,
    double camX, double camZ,
    float tideRadius
  ) {
    LongOpenHashSet nextSuppressed = new LongOpenHashSet(2048);
    LongOpenHashSet nextSections = new LongOpenHashSet(64);

    double baseSq = tideRadius * tideRadius;
    double keepSq = (tideRadius + 16.0) * (tideRadius + 16.0);

    for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
      int cz = centerChunkZ + dz;
      float chunkRelZ = (cz * CHUNK_SIZE + 8.0f) - (float) camZ;
      for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
        int cx = centerChunkX + dx;
        float chunkRelX = (cx * CHUNK_SIZE + 8.0f) - (float) camX;

        long key = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
        PackedTideChunk chunk = CHUNKS.get(key);
        if (chunk == null || chunk.count == 0) continue;

        double cDistSq = chunkRelX * chunkRelX + chunkRelZ * chunkRelZ;
        boolean inRange = cDistSq <= (chunk.active ? keepSq : baseSq);
        chunk.active = inRange;

        if (inRange) {
          long[] packedArr = chunk.suppressedPacked;
          for (int i = 0; i < packedArr.length; i++) {
            long packed = packedArr[i];
            nextSuppressed.add(packed);
            nextSections.add(SectionPos.blockToSection(packed));
          }
        }
      }
    }

    LongSet prevSuppressed = suppressedWaterBlocks;
    if (!nextSuppressed.equals(prevSuppressed)) {
      suppressedWaterBlocks = nextSuppressed;

      for (long sec : nextSections) {
        if (!dirtySections.contains(sec)) {
          SodiumSectionRebuildHelper.markSectionDirtyImmediate(SectionPos.x(sec), SectionPos.y(sec), SectionPos.z(sec));
        }
      }
      for (long sec : dirtySections) {
        if (!nextSections.contains(sec)) {
          SodiumSectionRebuildHelper.markSectionDirtyImmediate(SectionPos.x(sec), SectionPos.y(sec), SectionPos.z(sec));
        }
      }
      dirtySections = nextSections;
    }
  }

  private static PackedTideChunk buildPackedChunk(ClientLevel level, int cx, int cz) {
    int baseX = cx << 4;
    int baseZ = cz << 4;

    float[] waterSurface = new float[18 * 18];
    int[] waterBlockYArr = new int[18 * 18];
    float[] solidTop = new float[18 * 18];
    boolean[] isWater = new boolean[18 * 18];
    boolean[] isBeach = new boolean[18 * 18];

    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    BlockPos.MutableBlockPos above = new BlockPos.MutableBlockPos();

    for (int pz = 0; pz < 18; pz++) {
      int wz = baseZ + pz - 1;
      for (int px = 0; px < 18; px++) {
        int wx = baseX + px - 1;
        int idx = pz * 18 + px;

        int topY = level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz);
        if (topY <= level.getMinBuildHeight() + 1) continue;

        // Scan down up to 6 blocks under tree leaves / cliff overhangs so river/shore water under overhangs isn't skipped
        int minScanY = Math.max(level.getMinBuildHeight() + 1, topY - 6);
        for (int wy = topY - 1; wy >= minScanY; wy--) {
          cursor.set(wx, wy, wz);
          BlockState state = level.getBlockState(cursor);
          if (state.isAir()) continue;

          if (state.getFluidState().is(FluidTags.WATER)) {
            if (state.getFluidState().isSource()) {
              above.set(wx, wy + 1, wz);
              if (!level.getBlockState(above).getFluidState().is(FluidTags.WATER)) {
                isWater[idx] = true;
                waterBlockYArr[idx] = wy;
                waterSurface[idx] = wy + 0.888f;
              }
            }
            break;
          } else if (state.isFaceSturdy(level, cursor, Direction.UP)) {
            isBeach[idx] = true;
            double shapeMax = state.getShape(level, cursor).max(Direction.Axis.Y);
            solidTop[idx] = wy + (float) ((shapeMax <= 0.0 || Double.isInfinite(shapeMax)) ? 1.0 : shapeMax);
            break;
          }
        }
      }
    }

    int maxCells = 256;
    int[] wxArr = new int[maxCells];
    int[] wzArr = new int[maxCells];
    float[] baseYArr = new float[maxCells];
    float[] groundYArr = new float[maxCells];
    int[] biomeArr = new int[maxCells];
    int[] lightArr = new int[maxCells];
    byte[] flagArr = new byte[maxCells];
    long[] tempPacked = new long[maxCells];

    int count = 0;
    int supCount = 0;
    int[] offX = { -1, 1, 0, 0 };
    int[] offZ = { 0, 0, -1, 1 };

    for (int lz = 0; lz < 16; lz++) {
      int pz = lz + 1;
      for (int lx = 0; lx < 16; lx++) {
        int px = lx + 1;
        int idx = pz * 18 + px;
        int wx = baseX + lx;
        int wz = baseZ + lz;

        if (isWater[idx]) {
          boolean nearShore = false;
          for (int d = 0; d < 4; d++) {
            int nIdx = (pz + offZ[d]) * 18 + (px + offX[d]);
            if (isBeach[nIdx]) {
              nearShore = true;
              break;
            }
          }
          cursor.set(wx, waterBlockYArr[idx], wz);
          wxArr[count] = wx;
          wzArr[count] = wz;
          baseYArr[count] = waterSurface[idx];
          groundYArr[count] = waterSurface[idx];
          biomeArr[count] = BiomeColors.getAverageWaterColor(level, cursor) & 0x00FFFFFF;
          lightArr[count] = LevelRenderer.getLightColor(level, cursor.above());
          flagArr[count] = (byte) (nearShore ? 2 : 0);
          count++;

          tempPacked[supCount++] = BlockPos.asLong(wx, waterBlockYArr[idx], wz);
        } else if (isBeach[idx]) {
          float adjWaterY = Float.NaN;
          for (int d = 0; d < 4; d++) {
            int nIdx = (pz + offZ[d]) * 18 + (px + offX[d]);
            if (isWater[nIdx] && Math.abs(waterSurface[nIdx] - solidTop[idx]) <= 0.45f) {
              adjWaterY = waterSurface[nIdx];
              break;
            }
          }
          if (!Float.isNaN(adjWaterY)) {
            cursor.set(wx, Mth.floor(solidTop[idx]), wz);
            wxArr[count] = wx;
            wzArr[count] = wz;
            baseYArr[count] = adjWaterY;
            groundYArr[count] = solidTop[idx];
            biomeArr[count] = BiomeColors.getAverageWaterColor(level, cursor) & 0x00FFFFFF;
            lightArr[count] = LevelRenderer.getLightColor(level, cursor.above());
            flagArr[count] = (byte) 3;
            count++;
          }
        }
      }
    }

    if (count == 0) {
      return PackedTideChunk.EMPTY;
    }

    long[] supArr = new long[supCount];
    System.arraycopy(tempPacked, 0, supArr, 0, supCount);
    return new PackedTideChunk(count, wxArr, wzArr, baseYArr, groundYArr, biomeArr, lightArr, flagArr, supArr);
  }

  private static final class PackedTideChunk {
    static final PackedTideChunk EMPTY = new PackedTideChunk(
      0, null, null, null, null, null, null, null,
      (long[]) java.lang.reflect.Array.newInstance(long.class, 0)
    );
    final int count;
    final int[] wx;
    final int[] wz;
    final float[] baseWaterY;
    final float[] groundTopY;
    final int[] biomeRgb;
    final int[] light;
    final byte[] flags;
    final long[] suppressedPacked;
    boolean lightRefreshed;
    boolean active;

    PackedTideChunk(
      int count, int[] wx, int[] wz,
      float[] baseWaterY, float[] groundTopY,
      int[] biomeRgb, int[] light, byte[] flags,
      long[] suppressedPacked
    ) {
      this.count = count;
      this.wx = wx;
      this.wz = wz;
      this.baseWaterY = baseWaterY;
      this.groundTopY = groundTopY;
      this.biomeRgb = biomeRgb;
      this.light = light;
      this.flags = flags;
      this.suppressedPacked = suppressedPacked;
    }
  }
}
