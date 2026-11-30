package com.genesiz.hexacreatecore.threedified.volumetrics.hooks;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings;
import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.GodrayVolumetricDictionary;
import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.VolumetricDictionary;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.BeaconBeamBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class GodrayVolumetricHook {

  private static final int CHUNK_SIZE = 16;
  private static final float BASE_MAX_DIST = 44.0f;
  private static final int MAX_GODRAYS_PER_FRAME = 48;

  private static final Map<Long, CachedGodrayChunk> CHUNKS = new HashMap<>(128);
  private static ClientLevel cachedLevel = null;
  private static int lastRayBucket = Integer.MIN_VALUE;

  private GodrayVolumetricHook() {}

  public static void clear() {
    CHUNKS.clear();
    cachedLevel = null;
    lastRayBucket = Integer.MIN_VALUE;
  }

  private static final float[] SHAFT_T = { 0.0f, 0.18f, 0.45f, 0.72f, 1.0f };
  private static final float[] SHAFT_PX = new float[5];
  private static final float[] SHAFT_PY = new float[5];
  private static final float[] SHAFT_PZ = new float[5];
  private static final float[] SHAFT_W_SCALE = new float[5];
  private static final int[] SHAFT_CORE_COL = new int[5];
  private static final int[] SHAFT_HALO_COL = new int[5];
  private static final int MAX_SELECT_CAP = 128;
  private static final GodrayEmitter[] SELECTED_EMITTERS = new GodrayEmitter[MAX_SELECT_CAP];
  private static final float[] SELECTED_DIST_SQ = new float[MAX_SELECT_CAP];


  public static void render(
    PoseStack poseStack,
    MultiBufferSource bufferSource,
    ClientLevel level,
    Camera camera,
    float partialTick,
    float timeSeconds
  ) {
    int maxShafts = Math.min(MAX_SELECT_CAP, AmbianceClientSettings.getGodrayMaxShafts());
    if (maxShafts <= 0 || !level.dimensionType().hasSkyLight()) return;
    if (level != cachedLevel) {
      CHUNKS.clear();
      cachedLevel = level;
      lastRayBucket = Integer.MIN_VALUE;
    }
    float sunAngle = level.getSunAngle(partialTick);
    float sunX = -Mth.sin(sunAngle);
    float sunY = Mth.cos(sunAngle);
    float sunZ = 0.28f;
    float dayFactor = Mth.clamp(sunY * 3.2f, -1.0f, 1.0f);
    float skyDirX = (sunY >= 0.0f) ? sunX : -sunX;
    float skyDirY = Math.max(0.38f, Math.abs(sunY));
    float skyDirZ = (sunY >= 0.0f) ? sunZ : -sunZ;
    float invSkyLen = Mth.invSqrt(skyDirX * skyDirX + skyDirY * skyDirY + skyDirZ * skyDirZ);
    float rayDx = -skyDirX * invSkyLen;
    float rayDy = -skyDirY * invSkyLen;
    float rayDz = -skyDirZ * invSkyLen;

    int rayBucket = Math.round(sunAngle * 10.0f);
    if (rayBucket != lastRayBucket || CHUNKS.size() > 256) {
      CHUNKS.clear();
      lastRayBucket = rayBucket;
    }
    Direction incomingHorizDir = Direction.getNearest(skyDirX, 0.0f, skyDirZ);
    float weatherMult = 1.0f;
    if (level.isRaining()) weatherMult *= 0.60f;
    if (level.isThundering()) weatherMult *= 0.50f;

    float distMult = AmbianceClientSettings.getVolumetricDistanceMultiplier();
    float maxDist = Math.min(84.0f, 36.0f * distMult);
    float maxDistSq = maxDist * maxDist;
    float haloCutoffSq = (maxDist * 0.55f) * (maxDist * 0.55f);
    int chunkRadius = Mth.ceil(maxDist / CHUNK_SIZE);

    Vec3 camPos = camera.getPosition();
    int centerChunkX = Mth.floor(camPos.x) >> 4;
    int centerChunkZ = Mth.floor(camPos.z) >> 4;

    int buildBudget = 4;
    int selectedCount = 0;
    float worstSelectedDistSq = maxDistSq;

    for (int ring = 0; ring <= chunkRadius; ring++) {
      float minRingDist = Math.max(0.0f, (ring - 1) * CHUNK_SIZE);
      if (selectedCount >= maxShafts && (minRingDist * minRingDist) >= worstSelectedDistSq) {
        break;
      }
      for (int dz = -ring; dz <= ring; dz++) {
        int cz = centerChunkZ + dz;
        for (int dx = -ring; dx <= ring; dx++) {
          if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) continue;

          int cx = centerChunkX + dx;
          long key = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
          CachedGodrayChunk chunk = CHUNKS.get(key);
          if (chunk == null) {
            if (buildBudget <= 0) continue;
            if (level.getChunkSource().getChunkNow(cx, cz) == null) continue;
            buildBudget--;
            chunk = buildChunk(level, cx, cz, rayDx, rayDy, rayDz);
            CHUNKS.put(key, chunk);
          }
          if (chunk.emitters == null) continue;

          for (GodrayEmitter emitter : chunk.emitters) {
            if (emitter.sideLitMask != 0 && (emitter.sideLitMask & (1 << incomingHorizDir.ordinal())) == 0) {
              continue;
            }
            float sx = (float) (emitter.startX - camPos.x);
            float sy = (float) (emitter.startY - camPos.y);
            float sz = (float) (emitter.startZ - camPos.z);
            float dSq = sx * sx + sy * sy + sz * sz;
            if (dSq >= worstSelectedDistSq) continue;

            if (selectedCount < maxShafts) {
              SELECTED_EMITTERS[selectedCount] = emitter;
              SELECTED_DIST_SQ[selectedCount] = dSq;
              selectedCount++;
              if (selectedCount == maxShafts) {
                worstSelectedDistSq = findMaxDistSq(selectedCount);
              }
            } else {
              int worstIdx = findMaxDistIndex(selectedCount);
              SELECTED_EMITTERS[worstIdx] = emitter;
              SELECTED_DIST_SQ[worstIdx] = dSq;
              worstSelectedDistSq = findMaxDistSq(selectedCount);
            }
          }
        }
      }
    }

    if (selectedCount == 0) return;

    renderSelectedEmitters(
      poseStack, bufferSource, camPos, camera.getLookVector(),
      selectedCount, maxDistSq, haloCutoffSq,
      rayDx, rayDy, rayDz, dayFactor, weatherMult, timeSeconds
    );
  }

    private static int findMaxDistIndex(int count) {
    int maxIdx = 0;
    float maxVal = SELECTED_DIST_SQ[0];
    for (int i = 1; i < count; i++) {
      if (SELECTED_DIST_SQ[i] > maxVal) {
        maxVal = SELECTED_DIST_SQ[i];
        maxIdx = i;
      }
    }
    return maxIdx;
  }

  private static float findMaxDistSq(int count) {
    float maxVal = SELECTED_DIST_SQ[0];
    for (int i = 1; i < count; i++) {
      if (SELECTED_DIST_SQ[i] > maxVal) {
        maxVal = SELECTED_DIST_SQ[i];
      }
    }
    return maxVal;
  }

  private static void renderSelectedEmitters(
    PoseStack poseStack,
    MultiBufferSource bufferSource,
    Vec3 camPos,
    Vector3f look,
    int selectedCount,
    float maxDistSq,
    float haloCutoffSq,
    float rayDx, float rayDy, float rayDz,
    float dayFactor, float weatherMult, float timeSeconds
  ) {
    float lookHorizSq = look.x * look.x + look.z * look.z;
    boolean checkCone = lookHorizSq > 0.08f;
    float invLookHoriz = checkCone ? Mth.invSqrt(lookHorizSq) : 0.0f;
    float fwdX = look.x * invLookHoriz;
    float fwdZ = look.z * invLookHoriz;

    float rightX = rayDz;
    float rightZ = -rayDx;
    float rightLenSq = rightX * rightX + rightZ * rightZ;
    if (rightLenSq < 1.0e-4f) {
      rightX = 1.0f;
      rightZ = 0.0f;
    } else {
      float invR = Mth.invSqrt(rightLenSq);
      rightX *= invR;
      rightZ *= invR;
    }
    float orthoX = rayDy * rightZ;
    float orthoY = rayDz * rightX - rayDx * rightZ;
    float orthoZ = -rayDy * rightX;

    Matrix4f mat = poseStack.last().pose();
    VertexConsumer vc = null;
    GodrayVolumetricDictionary dict = GodrayVolumetricDictionary.INSTANCE;

    for (int i = 0; i < selectedCount; i++) {
      GodrayEmitter emitter = SELECTED_EMITTERS[i];
      SELECTED_EMITTERS[i] = null;
      float dSq = SELECTED_DIST_SQ[i];

      float sx = (float) (emitter.startX - camPos.x);
      float sy = (float) (emitter.startY - camPos.y);
      float sz = (float) (emitter.startZ - camPos.z);

      float phaseRad = emitter.phase * Mth.TWO_PI;
      float lenOsc = 0.5f + 0.35f * Mth.sin(timeSeconds * 0.85f + phaseRad)
                          + 0.15f * Mth.cos(timeSeconds * 1.45f - phaseRad * 1.3f);
      float activeLen = emitter.beamLength * Mth.lerp(Mth.clamp(lenOsc, 0.0f, 1.0f), 0.65f, 1.0f);
      if (activeLen < 1.5f) continue;

      if (checkCone && dSq > 25.0f) {
        float dot = sx * fwdX + sz * fwdZ;
        if (dot < -(activeLen + 3.0f)) continue;
      }

      float midX = sx + rayDx * (activeLen * 0.45f);
      float midY = sy + rayDy * (activeLen * 0.45f);
      float midZ = sz + rayDz * (activeLen * 0.45f);
      float toMidSq = midX * midX + midY * midY + midZ * midZ;
      if (toMidSq < 1.0e-3f) continue;
      float invToMid = Mth.invSqrt(toMidSq);
      float vx = -midX * invToMid;
      float vy = -midY * invToMid;
      float vz = -midZ * invToMid;
      float cosRayView = vx * rayDx + vy * rayDy + vz * rayDz;
      float sinRayView = Mth.sqrt(Math.max(0.0f, 1.0f - cosRayView * cosRayView));
      float axisAngleFade = Mth.clamp(0.32f + sinRayView * 1.45f, 0.32f, 1.0f);

      float distFade = Mth.clamp(1.0f - (dSq / maxDistSq), 0.0f, 1.0f);
      distFade = distFade * distFade;
      float totalFade = distFade * weatherMult * axisAngleFade;
      if (totalFade <= 0.02f) continue;

      if (vc == null) {
        RenderSystem.enableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        vc = bufferSource.getBuffer(RawGeometry.AMBIANCE_VOLUMETRIC);
      }

      boolean includeHalo = dSq <= haloCutoffSq;
      for (int k = 0; k < 5; k++) {
        float t = SHAFT_T[k];
        float distAlong = activeLen * t;
        float waveEnv = t * (0.45f + 0.55f * t);
        float wave1 = Mth.sin(t * 4.6f - timeSeconds * 1.55f + phaseRad) * (0.28f * waveEnv);
        float wave2 = Mth.cos(t * 6.2f - timeSeconds * 2.10f + phaseRad * 1.6f) * (0.20f * waveEnv);
        SHAFT_PX[k] = sx + rayDx * distAlong + rightX * wave1 + orthoX * wave2;
        SHAFT_PY[k] = sy + rayDy * distAlong + orthoY * wave2;
        SHAFT_PZ[k] = sz + rayDz * distAlong + rightZ * wave1 + orthoZ * wave2;
        float pulseW = 1.0f + 0.14f * Mth.sin(t * 5.0f - timeSeconds * 1.8f + phaseRad);
        SHAFT_W_SCALE[k] = Mth.lerp(t, 0.65f, 1.65f) * pulseW;
        if (k == 0 || k == 4) {
          SHAFT_CORE_COL[k] = 0;
          SHAFT_HALO_COL[k] = 0;
        } else {
          int coreRaw = emitter.isNatural
            ? dict.sampleNaturalArgb(t, dayFactor, emitter.phase, 0.0f, timeSeconds)
            : dict.sampleArchitecturalArgb(t, dayFactor, emitter.phase, 0.0f, timeSeconds);
          SHAFT_CORE_COL[k] = applyTintAndFade(coreRaw, emitter.tintRgb, totalFade);
          if (includeHalo) {
            int haloRaw = emitter.isNatural
              ? dict.sampleNaturalArgb(t, dayFactor, emitter.phase, 1.0f, timeSeconds)
              : dict.sampleArchitecturalArgb(t, dayFactor, emitter.phase, 1.0f, timeSeconds);
            SHAFT_HALO_COL[k] = applyTintAndFade(haloRaw, emitter.tintRgb, totalFade);
          } else {
            SHAFT_HALO_COL[k] = 0;
          }
        }
      }

      float rightViewWeight = 0.42f + 0.58f * Math.abs(vx * orthoX + vy * orthoY + vz * orthoZ);
      float orthoViewWeight = 0.42f + 0.58f * Math.abs(vx * rightX + vz * rightZ);
      emitWavyCrossPlane(vc, mat, rightX, 0.0f, rightZ, emitter.halfWidth, rightViewWeight, includeHalo);
      emitWavyCrossPlane(vc, mat, orthoX, orthoY, orthoZ, emitter.halfWidth, orthoViewWeight, includeHalo);
    }

    if (vc != null) {
      if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
        bs.endBatch(RawGeometry.AMBIANCE_VOLUMETRIC);
      }
      RenderSystem.depthMask(true);
      RenderSystem.enableCull();
    }
  }

  private static int renderChunkEmitters(
    VertexConsumer vc, Matrix4f mat,
    GodrayEmitter[] emitters, Vec3 camPos, Direction incomingHorizDir,
    boolean checkCone, float fwdX, float fwdZ,
    float maxDistSq, float haloCutoffSq,
    float rayDx, float rayDy, float rayDz,
    float rightX, float rightZ,
    float orthoX, float orthoY, float orthoZ,
    float dayFactor, float weatherMult, float timeSeconds,
    VolumetricDictionary dict, int renderedRays, int maxShafts
  ) {
    for (GodrayEmitter emitter : emitters) {
      if (renderedRays >= maxShafts) break;
      if (emitter.sideLitMask != 0 && (emitter.sideLitMask & (1 << incomingHorizDir.ordinal())) == 0) {
        continue;
      }
      float sx = (float) (emitter.startX - camPos.x);
      float sy = (float) (emitter.startY - camPos.y);
      float sz = (float) (emitter.startZ - camPos.z);
      float dSq = sx * sx + sy * sy + sz * sz;
      if (dSq >= maxDistSq) continue;
      if (checkCone && dSq > 16.0f) {
        float dot = sx * fwdX + sz * fwdZ;
        if (dot < -4.0f) continue;
      }
      float phaseRad = emitter.phase * Mth.TWO_PI;
      float lenOsc = 0.5f + 0.35f * Mth.sin(timeSeconds * 0.85f + phaseRad)
                          + 0.15f * Mth.cos(timeSeconds * 1.45f - phaseRad * 1.3f);
      float activeLen = emitter.beamLength * Mth.lerp(Mth.clamp(lenOsc, 0.0f, 1.0f), 0.65f, 1.0f);
      if (activeLen < 1.5f) continue;

      float midX = sx + rayDx * (activeLen * 0.45f);
      float midY = sy + rayDy * (activeLen * 0.45f);
      float midZ = sz + rayDz * (activeLen * 0.45f);
      float toMidSq = midX * midX + midY * midY + midZ * midZ;
      if (toMidSq < 1.0e-3f) continue;
      float invToMid = Mth.invSqrt(toMidSq);
      float vx = -midX * invToMid;
      float vy = -midY * invToMid;
      float vz = -midZ * invToMid;
      float cosRayView = vx * rayDx + vy * rayDy + vz * rayDz;
      float sinRayView = Mth.sqrt(Math.max(0.0f, 1.0f - cosRayView * cosRayView));
      float axisAngleFade = Mth.clamp(0.32f + sinRayView * 1.45f, 0.32f, 1.0f);

      float distFade = Mth.clamp(1.0f - (dSq / maxDistSq), 0.0f, 1.0f);
      float totalFade = distFade * (0.65f + 0.35f * distFade) * weatherMult * axisAngleFade;
      boolean includeHalo = dSq <= haloCutoffSq;

      for (int k = 0; k < 5; k++) {
        float t = SHAFT_T[k];
        float distAlong = activeLen * t;
        float waveEnv = t * (0.45f + 0.55f * t);
        float wave1 = Mth.sin(t * 4.6f - timeSeconds * 1.55f + phaseRad) * (0.28f * waveEnv);
        float wave2 = Mth.cos(t * 6.2f - timeSeconds * 2.10f + phaseRad * 1.6f) * (0.20f * waveEnv);
        SHAFT_PX[k] = sx + rayDx * distAlong + rightX * wave1 + orthoX * wave2;
        SHAFT_PY[k] = sy + rayDy * distAlong + orthoY * wave2;
        SHAFT_PZ[k] = sz + rayDz * distAlong + rightZ * wave1 + orthoZ * wave2;
        float pulseW = 1.0f + 0.14f * Mth.sin(t * 5.0f - timeSeconds * 1.8f + phaseRad);
        SHAFT_W_SCALE[k] = Mth.lerp(t, 0.65f, 1.65f) * pulseW;
        if (k == 0 || k == 4) {
          SHAFT_CORE_COL[k] = 0;
          SHAFT_HALO_COL[k] = 0;
        } else {
          SHAFT_CORE_COL[k] = applyTintAndFade(dict.sampleShellArgb(t, dayFactor, emitter.phase, 0.0f, timeSeconds), emitter.tintRgb, totalFade);
          SHAFT_HALO_COL[k] = includeHalo
            ? applyTintAndFade(dict.sampleShellArgb(t, dayFactor, emitter.phase, 1.0f, timeSeconds), emitter.tintRgb, totalFade)
            : 0;
        }
      }

      float rightViewWeight = 0.42f + 0.58f * Math.abs(vx * orthoX + vy * orthoY + vz * orthoZ);
      float orthoViewWeight = 0.42f + 0.58f * Math.abs(vx * rightX + vz * rightZ);
      emitWavyCrossPlane(vc, mat, rightX, 0.0f, rightZ, emitter.halfWidth, rightViewWeight, includeHalo);
      emitWavyCrossPlane(vc, mat, orthoX, orthoY, orthoZ, emitter.halfWidth, orthoViewWeight, includeHalo);
      renderedRays++;
    }
    return renderedRays;
  }

  private static void emitWavyCrossPlane(
    VertexConsumer vc, Matrix4f mat,
    float sideX, float sideY, float sideZ,
    float baseHalfW, float viewWeight,
    boolean includeHalo
  ) {
    int startShell = includeHalo ? 0 : 1;
    for (int shell = startShell; shell < 2; shell++) {
      float widthMult = (shell == 0) ? 1.55f : 0.72f;
      int[] cols = (shell == 0) ? SHAFT_HALO_COL : SHAFT_CORE_COL;
      for (int k = 0; k < 4; k++) {
        int c0 = scaleAlpha(cols[k], viewWeight);
        int c1 = scaleAlpha(cols[k + 1], viewWeight);
        if (((c0 | c1) >>> 24) <= 1) continue;
        int z0 = c0 & 0x00FFFFFF;
        int z1 = c1 & 0x00FFFFFF;
        float w0 = baseHalfW * SHAFT_W_SCALE[k] * widthMult;
        float w1 = baseHalfW * SHAFT_W_SCALE[k + 1] * widthMult;
        float x0 = SHAFT_PX[k], y0 = SHAFT_PY[k], pz0 = SHAFT_PZ[k];
        float x1 = SHAFT_PX[k + 1], y1 = SHAFT_PY[k + 1], pz1 = SHAFT_PZ[k + 1];

        RawGeometry.vertex(vc, mat, x0 + sideX * w0, y0 + sideY * w0, pz0 + sideZ * w0, z0);
        RawGeometry.vertex(vc, mat, x0,              y0,              pz0,              c0);
        RawGeometry.vertex(vc, mat, x1,              y1,              pz1,              c1);
        RawGeometry.vertex(vc, mat, x1 + sideX * w1, y1 + sideY * w1, pz1 + sideZ * w1, z1);

        RawGeometry.vertex(vc, mat, x0,              y0,              pz0,              c0);
        RawGeometry.vertex(vc, mat, x0 - sideX * w0, y0 - sideY * w0, pz0 - sideZ * w0, z0);
        RawGeometry.vertex(vc, mat, x1 - sideX * w1, y1 - sideY * w1, pz1 - sideZ * w1, z1);
        RawGeometry.vertex(vc, mat, x1,              y1,              pz1,              c1);
      }
    }
  }

  private static int scaleAlpha(int argb, float mult) {
    int a = (argb >>> 24) & 0xFF;
    if (a == 0) return 0;
    return (argb & 0x00FFFFFF) | (Math.round(a * mult) << 24);
  }

  private static float traceRayLength(
    ClientLevel level,
    float wx, float wy, float wz,
    float rdx, float rdy, float rdz,
    float maxLen,
    BlockPos.MutableBlockPos probe
  ) {
    float step = 0.85f;
    for (float dist = step; dist <= maxLen; dist += step) {
      int bx = Mth.floor(wx + rdx * dist);
      int by = Mth.floor(wy + rdy * dist);
      int bz = Mth.floor(wz + rdz * dist);
      probe.set(bx, by, bz);
      if (level.getBlockState(probe).isSolidRender(level, probe)) {
        return dist;
      }
    }
    return maxLen;
  }

  private static int applyTintAndFade(int argb, int tintRgb, float fade) {
    int a = (argb >>> 24) & 0xFF;
    if (a == 0) return 0;
    int finalA = Math.round(a * fade);
    if (finalA <= 1) return 0;
    if (tintRgb == 0xFFFFFF) {
      return (argb & 0x00FFFFFF) | (finalA << 24);
    }
    int r = (((argb >> 16) & 0xFF) * ((tintRgb >> 16) & 0xFF)) / 255;
    int g = (((argb >> 8) & 0xFF) * ((tintRgb >> 8) & 0xFF)) / 255;
    int b = ((argb & 0xFF) * (tintRgb & 0xFF)) / 255;
    return (finalA << 24) | (r << 16) | (g << 8) | b;
  }

  private static CachedGodrayChunk buildChunk(
    ClientLevel level, int cx, int cz,
    float rayDx, float rayDy, float rayDz
  ) {
    int baseX = cx << 4;
    int baseZ = cz << 4;
    final int subCellCount = 16;
    GodrayEmitter[] bestPerSubCell = new GodrayEmitter[subCellCount];
    long[] bestScorePerSubCell = new long[subCellCount];

    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    BlockPos.MutableBlockPos neighbor = new BlockPos.MutableBlockPos();
    BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
    Direction[] horizDirs = { Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST };

    for (int lz = 0; lz < 16; lz++) {
      int wz = baseZ + lz;
      for (int lx = 0; lx < 16; lx++) {
        int wx = baseX + lx;
        int topY = level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz);
        if (topY <= level.getMinBuildHeight() + 2) continue;

        int subIdx = ((lz >> 2) << 2) | (lx >> 2);
        int minScanY = Math.max(level.getMinBuildHeight() + 2, topY - 32);

        for (int wy = topY - 1; wy >= minScanY; wy--) {
          cursor.set(wx, wy, wz);
          BlockState state = level.getBlockState(cursor);
          if (state.isAir() || state.isSolidRender(level, cursor)) continue;
          if (!state.getFluidState().isEmpty()) continue;
          if (!isTransparentGodrayCaster(state)) continue;

          boolean isLeaf = state.is(BlockTags.LEAVES);
          long hash = (wx * 73428767L) ^ (wy * 19349663L) ^ (wz * 83492791L);
          long score = (hash >>> 1) + (isLeaf ? 0L : (1L << 61));
          if (bestPerSubCell[subIdx] != null && score <= bestScorePerSubCell[subIdx]) {
            continue;
          }

          int tintRgb = resolveTransparentTint(state);
          float phase = ((hash >>> 8) & 0xFF) / 255.0f;

          neighbor.set(wx, wy + 1, wz);
          boolean skyExposed = level.canSeeSky(neighbor)
            || (isLeaf && level.getBrightness(net.minecraft.world.level.LightLayer.SKY, neighbor) >= 6);

          if (skyExposed) {
            neighbor.set(wx, wy - 1, wz);
            BlockState belowState = level.getBlockState(neighbor);
            boolean openBelow = belowState.isAir()
              || (!belowState.canOcclude() && !belowState.is(BlockTags.LEAVES) && belowState.getFluidState().isEmpty());

            if (openBelow) {
              float sx = wx + 0.5f;
              float sy = wy + 0.05f;
              float sz = wz + 0.5f;
              float len = traceRayLength(level, sx, sy, sz, rayDx, rayDy, rayDz, 20.0f, probe);
              if (len >= 2.2f) {
                float halfWidth = isLeaf ? 1.15f : 1.25f;
                bestPerSubCell[subIdx] = new GodrayEmitter(sx, sy, sz, len, halfWidth, tintRgb, phase, 0, isLeaf);
                bestScorePerSubCell[subIdx] = score;
              }
              continue;
            }
          }

          if (!isLeaf) {
            int sideMask = 0;
            for (Direction dir : horizDirs) {
              neighbor.setWithOffset(cursor, dir);
              if (level.canSeeSky(neighbor)) {
                BlockPos insidePos = cursor.relative(dir.getOpposite());
                if (level.getBlockState(insidePos).isAir()) {
                  sideMask |= (1 << dir.ordinal());
                }
              }
            }
            if (sideMask != 0) {
              float sx = wx + 0.5f + rayDx * 0.52f;
              float sy = wy + 0.5f;
              float sz = wz + 0.5f + rayDz * 0.52f;
              float len = traceRayLength(level, sx, sy, sz, rayDx, rayDy, rayDz, 16.0f, probe);
              if (len >= 2.0f) {
                bestPerSubCell[subIdx] = new GodrayEmitter(sx, sy, sz, len, 1.05f, tintRgb, phase, sideMask, false);
                bestScorePerSubCell[subIdx] = score;
              }
            }
          }
        }
      }
    }

    int count = 0;
    for (int i = 0; i < subCellCount; i++) {
      if (bestPerSubCell[i] != null) count++;
    }
    if (count == 0) {
      return CachedGodrayChunk.EMPTY;
    }
    GodrayEmitter[] arr = new GodrayEmitter[count];
    int out = 0;
    for (int i = 0; i < subCellCount; i++) {
      if (bestPerSubCell[i] != null) arr[out++] = bestPerSubCell[i];
    }
    return new CachedGodrayChunk(arr);
  }

  private static boolean isTransparentGodrayCaster(BlockState state) {
    if (!state.getFluidState().isEmpty()) return false;
    Block block = state.getBlock();
    if (block instanceof StainedGlassBlock || block instanceof StainedGlassPaneBlock) return true;
    if (block instanceof HalfTransparentBlock || block instanceof LeavesBlock) return true;
    if (state.is(BlockTags.IMPERMEABLE) || state.is(BlockTags.ICE) || state.is(BlockTags.LEAVES)) return true;
    return state.is(Blocks.TINTED_GLASS);
  }

  private record GodrayEmitter(
    float startX, float startY, float startZ,
    float beamLength,
    float halfWidth,
    int tintRgb,
    float phase,
    int sideLitMask,
    boolean isNatural
  ) {}


  private static int resolveTransparentTint(BlockState state) {
    Block block = state.getBlock();
    if (block instanceof BeaconBeamBlock beamBlock) {
      return beamBlock.getColor().getTextureDiffuseColor() & 0x00FFFFFF;
    }
    if (state.is(Blocks.WATER)) {
      return 0x88D8FF;
    }
    if (state.is(BlockTags.ICE)) {
      return 0xBDE8FF;
    }
    if (state.is(BlockTags.LEAVES)) {
      return 0xD8FFBA;
    }
    return 0xFFFFFF;
  }


  private static final class CachedGodrayChunk {
    static final CachedGodrayChunk EMPTY = new CachedGodrayChunk(null);
    final GodrayEmitter[] emitters;
    CachedGodrayChunk(GodrayEmitter[] emitters) {
      this.emitters = emitters;
    }
  }

  /**
   * Renders a soft 3D volumetric light shaft whose top root, bottom tip, and left/right borders
   * all fade to 0 alpha around a glowing central core spine (zero hard lines from any angle).
   */
  private static void pushFeatheredVolumetricShaft(
    VertexConsumer vc, Matrix4f mat,
    float sx, float sy, float sz,
    float rdx, float rdy, float rdz,
    float length, float baseHalfW,
    int peakCoreCol, int peakHaloCol
  ) {
    if (((peakCoreCol | peakHaloCol) >>> 24) <= 1) return;

    // Peak brightness sits 18% down from the leaves/window so the top edge fades smoothly from 0 alpha
    float peakDist = length * 0.18f;
    float px = sx + rdx * peakDist;
    float py = sy + rdy * peakDist;
    float pz = sz + rdz * peakDist;

    float ex = sx + rdx * length;
    float ey = sy + rdy * length;
    float ez = sz + rdz * length;

    float midX = (sx + ex) * 0.5f;
    float midY = (sy + ey) * 0.5f;
    float midZ = (sz + ez) * 0.5f;

    float sideX = midY * rdz - midZ * rdy;
    float sideY = midZ * rdx - midX * rdz;
    float sideZ = midX * rdy - midY * rdx;
    float sideLenSq = sideX * sideX + sideY * sideY + sideZ * sideZ;
    if (sideLenSq < 1.0e-5f) return;

    float invSideLen = Mth.invSqrt(sideLenSq);
    sideX *= invSideLen;
    sideY *= invSideLen;
    sideZ *= invSideLen;

    // 1) Outer wide volumetric halo (0 alpha at root, tip, and outer left/right edges)
    if ((peakHaloCol >>> 24) > 1) {
      emitFeatheredRibbon(
        vc, mat,
        sx, sy, sz,
        px, py, pz,
        ex, ey, ez,
        sideX, sideY, sideZ,
        baseHalfW * 1.10f, baseHalfW * 1.35f, baseHalfW * 2.10f,
        peakHaloCol
      );
    }

    // 2) Inner bright volumetric core (0 alpha at root, tip, and outer left/right edges)
    if ((peakCoreCol >>> 24) > 1) {
      emitFeatheredRibbon(
        vc, mat,
        sx, sy, sz,
        px, py, pz,
        ex, ey, ez,
        sideX, sideY, sideZ,
        baseHalfW * 0.45f, baseHalfW * 0.62f, baseHalfW * 0.95f,
        peakCoreCol
      );
    }
  }

  private static void emitFeatheredRibbon(
    VertexConsumer vc, Matrix4f mat,
    float sx, float sy, float sz,
    float px, float py, float pz,
    float ex, float ey, float ez,
    float sideX, float sideY, float sideZ,
    float startW, float peakW, float endW,
    int peakCenterCol
  ) {
    int zeroCol = peakCenterCol & 0x00FFFFFF;

    // Upper entry segment: root (0 alpha) -> peak spine (full alpha), outer edges = 0 alpha
    // Left half
    RawGeometry.vertex(vc, mat, sx + sideX * startW, sy + sideY * startW, sz + sideZ * startW, zeroCol);
    RawGeometry.vertex(vc, mat, sx,                  sy,                  sz,                  zeroCol);
    RawGeometry.vertex(vc, mat, px,                  py,                  pz,                  peakCenterCol);
    RawGeometry.vertex(vc, mat, px + sideX * peakW,  py + sideY * peakW,  pz + sideZ * peakW,  zeroCol);
    // Right half
    RawGeometry.vertex(vc, mat, sx,                  sy,                  sz,                  zeroCol);
    RawGeometry.vertex(vc, mat, sx - sideX * startW, sy - sideY * startW, sz - sideZ * startW, zeroCol);
    RawGeometry.vertex(vc, mat, px - sideX * peakW,  py - sideY * peakW,  pz - sideZ * peakW,  zeroCol);
    RawGeometry.vertex(vc, mat, px,                  py,                  pz,                  peakCenterCol);

    // Lower shaft segment: peak spine (full alpha) -> tip (0 alpha), outer edges = 0 alpha
    // Left half
    RawGeometry.vertex(vc, mat, px + sideX * peakW,  py + sideY * peakW,  pz + sideZ * peakW,  zeroCol);
    RawGeometry.vertex(vc, mat, px,                  py,                  pz,                  peakCenterCol);
    RawGeometry.vertex(vc, mat, ex,                  ey,                  ez,                  zeroCol);
    RawGeometry.vertex(vc, mat, ex + sideX * endW,   ey + sideY * endW,   ez + sideZ * endW,   zeroCol);
    // Right half
    RawGeometry.vertex(vc, mat, px,                  py,                  pz,                  peakCenterCol);
    RawGeometry.vertex(vc, mat, px - sideX * peakW,  py - sideY * peakW,  pz - sideZ * peakW,  zeroCol);
    RawGeometry.vertex(vc, mat, ex - sideX * endW,   ey - sideY * endW,   ez - sideZ * endW,   zeroCol);
    RawGeometry.vertex(vc, mat, ex,                  ey,                  ez,                  zeroCol);
  }
}
