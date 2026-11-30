package com.genesiz.hexacreatecore.threedified.volumetrics.hooks;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings;
import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.UnderwaterCausticDictionary;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

public final class UnderwaterCausticVolumetricHook {

  private static final int MAX_CAUSTIC_DEPTH = 30;
  private static final Map<Long, PackedWaterFloorChunk> CHUNKS = new HashMap<>(256);
  private static ClientLevel cachedLevel = null;
  private static final int CORNER_STRIDE = 17;
  private static final int[] CORNER_STAMP = new int[CORNER_STRIDE * CORNER_STRIDE];
  private static final float[] CORNER_SURF_REL_Y = new float[CORNER_STRIDE * CORNER_STRIDE];
  private static final int[] CORNER_SURF_COL = new int[CORNER_STRIDE * CORNER_STRIDE];
  private static final int[] CORNER_FLOOR_COL = new int[CORNER_STRIDE * CORNER_STRIDE];
  private static int cornerEvalStamp = 1;


  private UnderwaterCausticVolumetricHook() {}

  public static void clear() {
    CHUNKS.clear();
    cachedLevel = null;
  }

  public static void invalidateChunk(int cx, int cz) {
    long key = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
    CHUNKS.remove(key);
  }

  public static void render(
    PoseStack poseStack,
    MultiBufferSource bufferSource,
    ClientLevel level,
    Camera camera,
    float partialTick,
    float timeSeconds
  ) {
    if (!level.dimensionType().hasSkyLight()) return;
    boolean cameraSubmerged = (camera.getFluidInCamera() == FogType.WATER);
    float tideRadius = AmbianceClientSettings.getTideRadius();
    if (!cameraSubmerged && tideRadius <= 0.0f) return;

    if (level != cachedLevel) {
      clear();
      cachedLevel = level;
    }
    if (CHUNKS.size() > 512) {
      CHUNKS.clear();
    }

    float maxDist = cameraSubmerged
      ? Math.min(64.0f, 32.0f * AmbianceClientSettings.getVolumetricDistanceMultiplier())
      : Math.min(24.0f, tideRadius);

    float maxDistSq = maxDist * maxDist;
    int chunkRadius = Math.max(1, Mth.ceil(maxDist / 16.0f));

    Vec3 camPos = camera.getPosition();
    int centerChunkX = Mth.floor(camPos.x) >> 4;
    int centerChunkZ = Mth.floor(camPos.z) >> 4;

    float tideOffset = (tideRadius > 0.0f)
      ? com.genesiz.hexacreatecore.threedified.shaders.hooks.WaterTideSurfaceHook.computeTideOffset(level, partialTick)
      : 0.0f;
    boolean animateWaves = tideRadius > 0.0f;

    float sunAngle = level.getSunAngle(partialTick);
    float sunX = -Mth.sin(sunAngle);
    float sunY = Mth.cos(sunAngle);
    float sunZ = 0.28f;
    float dayFactor = Mth.clamp(sunY * 3.2f, -1.0f, 1.0f);

    float skyDirX = ((sunY >= 0.0f) ? sunX : -sunX) * 0.72f;
    float skyDirY = Math.max(0.55f, Math.abs(sunY));
    float skyDirZ = ((sunY >= 0.0f) ? sunZ : -sunZ) * 0.72f;
    float invLen = Mth.invSqrt(skyDirX * skyDirX + skyDirY * skyDirY + skyDirZ * skyDirZ);
    float rayDx = -skyDirX * invLen;
    float rayDy = -skyDirY * invLen;
    float rayDz = -skyDirZ * invLen;

    Vector3f look = camera.getLookVector();
    float lookHorizSq = look.x * look.x + look.z * look.z;
    boolean checkCone = lookHorizSq > 0.08f;
    float invLookHoriz = checkCone ? Mth.invSqrt(lookHorizSq) : 0.0f;
    float fwdX = look.x * invLookHoriz;
    float fwdZ = look.z * invLookHoriz;

    int buildBudget = 4;
    boolean anyRendered = false;
    Matrix4f mat = poseStack.last().pose();
    VertexConsumer vc = null;
    UnderwaterCausticDictionary dict = UnderwaterCausticDictionary.INSTANCE;

    for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
      int cz = centerChunkZ + dz;
      float chunkRelZ = (cz * 16 + 8.0f) - (float) camPos.z;
      for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
        int cx = centerChunkX + dx;
        float chunkRelX = (cx * 16 + 8.0f) - (float) camPos.x;
        float chunkDistSq = chunkRelX * chunkRelX + chunkRelZ * chunkRelZ;
        if (chunkDistSq > (maxDist + 16.0f) * (maxDist + 16.0f)) continue;
        if (checkCone && chunkDistSq > 256.0f) {
          float dot = chunkRelX * fwdX + chunkRelZ * fwdZ;
          if (dot < 0.0f && (dot * dot) > (0.25f * chunkDistSq)) continue;
        }

        long key = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
        PackedWaterFloorChunk chunk = CHUNKS.get(key);
        if (chunk == null) {
          if (buildBudget <= 0) continue;
          if (level.getChunkSource().getChunkNow(cx, cz) == null) continue;
          buildBudget--;
          chunk = buildChunk(level, cx, cz);
          CHUNKS.put(key, chunk);
        }
        if (chunk.count == 0) continue;

        if (!anyRendered) {
          anyRendered = true;
          RenderSystem.enableDepthTest();
          RenderSystem.enableBlend();
          RenderSystem.defaultBlendFunc();
          RenderSystem.disableCull();
          RenderSystem.depthMask(false);
          vc = bufferSource.getBuffer(RawGeometry.AMBIANCE_VOLUMETRIC);
        }

        emitUnderwaterChunk(
          vc, mat, chunk, camPos.x, camPos.y, camPos.z,
          maxDist, maxDistSq, cameraSubmerged,
          tideOffset, animateWaves,
          rayDx, rayDy, rayDz, dayFactor, timeSeconds, dict
        );
      }
    }

    if (anyRendered) {
      if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
        bs.endBatch(RawGeometry.AMBIANCE_VOLUMETRIC);
      }
      RenderSystem.depthMask(true);
      RenderSystem.enableCull();
    }
  }

  private static float evalLiveWaterSurfaceRelY(
    int cornerX, int cornerZ,
    float baseWaterY, float tideOffset, boolean animateWaves,
    double camY, float timeSeconds
  ) {
    if (!animateWaves) {
      return (float) (baseWaterY - camY);
    }
    float swash = Mth.sin((cornerX + cornerZ) * 0.34f - timeSeconds * 2.0f) * 0.036f;
    float dynamicY = baseWaterY + tideOffset + swash;
    float minFloorY = Mth.floor(baseWaterY) + 0.05f;
    float maxCeilY = Mth.floor(baseWaterY) + 0.985f;
    if (dynamicY < minFloorY) dynamicY = minFloorY;
    if (dynamicY > maxCeilY) dynamicY = maxCeilY;
    return (float) (dynamicY - camY);
  }

  private static void emitUnderwaterChunk(
    VertexConsumer vc, Matrix4f mat,
    PackedWaterFloorChunk chunk,
    double camX, double camY, double camZ,
    float maxDist, float maxDistSq, boolean cameraSubmerged,
    float tideOffset, boolean animateWaves,
    float rayDx, float rayDy, float rayDz,
    float dayFactor, float timeSeconds,
    UnderwaterCausticDictionary dict
  ) {
    int[] wxArr = chunk.wx;
    int[] wzArr = chunk.wz;
    float[] surfYArr = chunk.surfaceY;
    float[] floorYArr = chunk.floorY;
    byte[] depthArr = chunk.depth;
    int count = chunk.count;

    float rightX = rayDz;
    float rightZ = -rayDx;
    float rLenSq = rightX * rightX + rightZ * rightZ;
    if (rLenSq < 1.0e-4f) {
      rightX = 1.0f;
      rightZ = 0.0f;
    } else {
      float invR = Mth.invSqrt(rLenSq);
      rightX *= invR;
      rightZ *= invR;
    }

    int stamp = ++cornerEvalStamp;
    if (stamp == 0) {
      java.util.Arrays.fill(CORNER_STAMP, 0);
      stamp = cornerEvalStamp = 1;
    }

    float fadeStart = maxDist * 0.55f;
    float invFadeSpan = 1.0f / Math.max(1.0f, maxDist - fadeStart);

    for (int i = 0; i < count; i++) {
      int wx = wxArr[i];
      int wz = wzArr[i];
      float x0 = (float) (wx - camX);
      float z0 = (float) (wz - camZ);
      float dSq = x0 * x0 + z0 * z0;
      if (dSq >= maxDistSq) continue;

      float dist = Mth.sqrt(dSq);
      float rawFade = Mth.clamp((maxDist - dist) * invFadeSpan, 0.0f, 1.0f);
      float distFade = rawFade * rawFade * (3.0f - 2.0f * rawFade);
      if (distFade <= 0.01f) continue;

      int depth = depthArr[i] & 0xFF;
      float depthFade = Mth.clamp(1.0f - (depth / (float) MAX_CAUSTIC_DEPTH), 0.0f, 1.0f);
      depthFade = depthFade * (0.40f + 0.60f * depthFade) * distFade;

      int lx = wx & 15;
      int lz = wz & 15;
      int i00 = lz * CORNER_STRIDE + lx;
      int i10 = i00 + 1;
      int i01 = i00 + CORNER_STRIDE;
      int i11 = i01 + 1;
      float baseWaterY = surfYArr[i];

      evalCausticCorner(i00, stamp, wx,     wz,     baseWaterY, tideOffset, animateWaves, camX, camY, camZ, maxDist, fadeStart, invFadeSpan, cameraSubmerged, dayFactor, timeSeconds, dict);
      evalCausticCorner(i10, stamp, wx + 1, wz,     baseWaterY, tideOffset, animateWaves, camX, camY, camZ, maxDist, fadeStart, invFadeSpan, cameraSubmerged, dayFactor, timeSeconds, dict);
      evalCausticCorner(i01, stamp, wx,     wz + 1, baseWaterY, tideOffset, animateWaves, camX, camY, camZ, maxDist, fadeStart, invFadeSpan, cameraSubmerged, dayFactor, timeSeconds, dict);
      evalCausticCorner(i11, stamp, wx + 1, wz + 1, baseWaterY, tideOffset, animateWaves, camX, camY, camZ, maxDist, fadeStart, invFadeSpan, cameraSubmerged, dayFactor, timeSeconds, dict);

      float x1 = x0 + 1.0f;
      float z1 = z0 + 1.0f;

      if (cameraSubmerged && CORNER_SURF_REL_Y[i00] > 0.02f) {
        int sc00 = CORNER_SURF_COL[i00];
        int sc10 = CORNER_SURF_COL[i10];
        int sc01 = CORNER_SURF_COL[i01];
        int sc11 = CORNER_SURF_COL[i11];
        if (((sc00 | sc10 | sc01 | sc11) >>> 24) > 1) {
          RawGeometry.vertex(vc, mat, x1, CORNER_SURF_REL_Y[i11] - 0.012f, z1, sc11);
          RawGeometry.vertex(vc, mat, x0, CORNER_SURF_REL_Y[i01] - 0.012f, z1, sc01);
          RawGeometry.vertex(vc, mat, x0, CORNER_SURF_REL_Y[i00] - 0.012f, z0, sc00);
          RawGeometry.vertex(vc, mat, x1, CORNER_SURF_REL_Y[i10] - 0.012f, z0, sc10);
        }
      }

      float floorY = floorYArr[i];
      if (!Float.isNaN(floorY) && depthFade > 0.02f) {
        float floorRelY = (float) (floorY - camY) + 0.014f;
        float dScale = depthFade / Math.max(0.01f, distFade);
        int fc00 = scaleAlpha(CORNER_FLOOR_COL[i00], dScale);
        int fc10 = scaleAlpha(CORNER_FLOOR_COL[i10], dScale);
        int fc01 = scaleAlpha(CORNER_FLOOR_COL[i01], dScale);
        int fc11 = scaleAlpha(CORNER_FLOOR_COL[i11], dScale);
        if (((fc00 | fc10 | fc01 | fc11) >>> 24) > 1) {
          RawGeometry.vertex(vc, mat, x1, floorRelY, z1, fc11);
          RawGeometry.vertex(vc, mat, x0, floorRelY, z1, fc01);
          RawGeometry.vertex(vc, mat, x0, floorRelY, z0, fc00);
          RawGeometry.vertex(vc, mat, x1, floorRelY, z0, fc10);
        }
      }

      if (cameraSubmerged && dSq < 400.0f && ((wx & 3) == 0) && ((wz & 3) == 0)) {
        long hash = (wx * 73428767L) ^ (wz * 83492791L);
        float phase = ((hash >>> 8) & 0xFF) / 255.0f;
        float shaftLen = Math.min(18.0f, Math.max(3.5f, depth * 0.90f));
        float midSurfY = (CORNER_SURF_REL_Y[i00] + CORNER_SURF_REL_Y[i10] + CORNER_SURF_REL_Y[i01] + CORNER_SURF_REL_Y[i11]) * 0.25f;
        emitRefractedBeam(vc, mat, x0 + 0.5f, midSurfY - 0.03f, z0 + 0.5f, rayDx, rayDy, rayDz, rightX, rightZ, shaftLen, dayFactor, phase, distFade, timeSeconds, dict);
      }
    }
  }

  private static void evalCausticCorner(
    int cacheIdx, int stamp,
    int cornerX, int cornerZ,
    float baseWaterY, float tideOffset, boolean animateWaves,
    double camX, double camY, double camZ,
    float maxDist, float fadeStart, float invFadeSpan,
    boolean cameraSubmerged, float dayFactor, float timeSeconds,
    UnderwaterCausticDictionary dict
  ) {
    if (CORNER_STAMP[cacheIdx] == stamp) return;
    CORNER_STAMP[cacheIdx] = stamp;

    float relY = evalLiveWaterSurfaceRelY(cornerX, cornerZ, baseWaterY, tideOffset, animateWaves, camY, timeSeconds);
    CORNER_SURF_REL_Y[cacheIdx] = relY;

    float dx = (float) (cornerX - camX);
    float dz = (float) (cornerZ - camZ);
    float dist = Mth.sqrt(dx * dx + dz * dz);
    float rawFade = Mth.clamp((maxDist - dist) * invFadeSpan, 0.0f, 1.0f);
    float smoothFade = rawFade * rawFade * (3.0f - 2.0f * rawFade);

    CORNER_SURF_COL[cacheIdx] = cameraSubmerged
    ? dict.sampleCausticPatternArgb(cornerX, cornerZ, dayFactor, smoothFade * 0.88f, timeSeconds)
    : 0;
    CORNER_FLOOR_COL[cacheIdx] = dict.sampleCausticPatternArgb(cornerX, cornerZ, dayFactor, smoothFade, timeSeconds);
  }

  private static int scaleAlpha(int argb, float mult) {
    int a = (argb >>> 24) & 0xFF;
    if (a == 0) return 0;
    return (argb & 0x00FFFFFF) | (Math.round(a * mult) << 24);
  }


  private static void emitRefractedBeam(
    VertexConsumer vc, Matrix4f mat,
    float sx, float sy, float sz,
    float rdx, float rdy, float rdz,
    float rightX, float rightZ,
    float length, float dayFactor, float phase, float distFade, float timeSeconds,
    UnderwaterCausticDictionary dict
  ) {
    float mx = sx + rdx * (length * 0.28f);
    float my = sy + rdy * (length * 0.28f);
    float mz = sz + rdz * (length * 0.28f);
    float ex = sx + rdx * length;
    float ey = sy + rdy * length;
    float ez = sz + rdz * length;

    int peakRaw = dict.sampleRefractedShaftArgb(0.28f, dayFactor, phase, timeSeconds);
    int peakA = Math.round(((peakRaw >>> 24) & 0xFF) * distFade);
    if (peakA <= 2) return;
    int peakCol = (peakRaw & 0x00FFFFFF) | (peakA << 24);
    int zeroCol = peakRaw & 0x00FFFFFF;

    float w0 = 0.55f;
    float wMid = 0.95f;
    float wEnd = 1.45f;

    RawGeometry.vertex(vc, mat, sx + rightX * w0,   sy, sz + rightZ * w0,   zeroCol);
    RawGeometry.vertex(vc, mat, sx,                 sy, sz,                 zeroCol);
    RawGeometry.vertex(vc, mat, mx,                 my, mz,                 peakCol);
    RawGeometry.vertex(vc, mat, mx + rightX * wMid, my, mz + rightZ * wMid, zeroCol);

    RawGeometry.vertex(vc, mat, sx,                 sy, sz,                 zeroCol);
    RawGeometry.vertex(vc, mat, sx - rightX * w0,   sy, sz - rightZ * w0,   zeroCol);
    RawGeometry.vertex(vc, mat, mx - rightX * wMid, my, mz - rightZ * wMid, zeroCol);
    RawGeometry.vertex(vc, mat, mx,                 my, mz,                 peakCol);

    RawGeometry.vertex(vc, mat, mx + rightX * wMid, my, mz + rightZ * wMid, zeroCol);
    RawGeometry.vertex(vc, mat, mx,                 my, mz,                 peakCol);
    RawGeometry.vertex(vc, mat, ex,                 ey, ez,                 zeroCol);
    RawGeometry.vertex(vc, mat, ex + rightX * wEnd, ey, ez + rightZ * wEnd, zeroCol);

    RawGeometry.vertex(vc, mat, mx,                 my, mz,                 peakCol);
    RawGeometry.vertex(vc, mat, mx - rightX * wMid, my, mz - rightZ * wMid, zeroCol);
    RawGeometry.vertex(vc, mat, ex - rightX * wEnd, ey, ez - rightZ * wEnd, zeroCol);
    RawGeometry.vertex(vc, mat, ex,                 ey, ez,                 zeroCol);
  }

  private static PackedWaterFloorChunk buildChunk(ClientLevel level, int cx, int cz) {
    int baseX = cx << 4;
    int baseZ = cz << 4;
    final int maxCells = 256;
    int[] wxArr = new int[maxCells];
    int[] wzArr = new int[maxCells];
    float[] surfYArr = new float[maxCells];
    float[] floorYArr = new float[maxCells];
    byte[] depthArr = new byte[maxCells];
    int count = 0;

    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    BlockPos.MutableBlockPos above = new BlockPos.MutableBlockPos();

    for (int lz = 0; lz < 16; lz++) {
      int wz = baseZ + lz;
      for (int lx = 0; lx < 16; lx++) {
        int wx = baseX + lx;
        int topY = level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz);
        if (topY <= level.getMinBuildHeight() + 2) continue;

        int waterTopY = Integer.MIN_VALUE;
        int scanStart = topY - 1;
        int scanMin = Math.max(level.getMinBuildHeight() + 1, topY - 24);
        for (int wy = scanStart; wy >= scanMin; wy--) {
          cursor.set(wx, wy, wz);
          BlockState st = level.getBlockState(cursor);
          if (st.getFluidState().is(FluidTags.WATER)) {
            above.set(wx, wy + 1, wz);
            if (!level.getBlockState(above).getFluidState().is(FluidTags.WATER)) {
              waterTopY = wy;
            }
            break;
          }
          if (st.isSolidRender(level, cursor)) break;
        }
        if (waterTopY == Integer.MIN_VALUE) continue;

        float floorY = Float.NaN;
        int depth = MAX_CAUSTIC_DEPTH;
        int floorScanMin = Math.max(level.getMinBuildHeight() + 1, waterTopY - MAX_CAUSTIC_DEPTH);
        for (int wy = waterTopY - 1; wy >= floorScanMin; wy--) {
          cursor.set(wx, wy, wz);
          BlockState st = level.getBlockState(cursor);
          if (st.isFaceSturdy(level, cursor, Direction.UP)) {
            double maxShapeY = st.getShape(level, cursor).max(Direction.Axis.Y);
            floorY = wy + (float) ((maxShapeY <= 0.0 || Double.isInfinite(maxShapeY)) ? 1.0 : maxShapeY);
            depth = Math.max(1, waterTopY - wy);
            break;
          }
        }

        wxArr[count] = wx;
        wzArr[count] = wz;
        surfYArr[count] = waterTopY + 0.888f;
        floorYArr[count] = floorY;
        depthArr[count] = (byte) depth;
        count++;
      }
    }

    if (count == 0) return PackedWaterFloorChunk.EMPTY;
    return new PackedWaterFloorChunk(count, wxArr, wzArr, surfYArr, floorYArr, depthArr);
  }

  private record PackedWaterFloorChunk(
    int count, int[] wx, int[] wz, float[] surfaceY, float[] floorY, byte[] depth
  ) {
    static final PackedWaterFloorChunk EMPTY = new PackedWaterFloorChunk(0, null, null, null, null, null);
  }
}

