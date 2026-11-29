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

  public static void render(
    PoseStack poseStack,
    MultiBufferSource bufferSource,
    ClientLevel level,
    Camera camera,
    float partialTick,
    float timeSeconds
  ) {
    int maxShafts = AmbianceClientSettings.getGodrayMaxShafts();
    if (maxShafts <= 0 || !level.dimensionType().hasSkyLight()) return;

    if (!level.dimensionType().hasSkyLight()) return;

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
    if (rayBucket != lastRayBucket || CHUNKS.size() > 160) {
      CHUNKS.clear();
      lastRayBucket = rayBucket;
    }

    Direction incomingHorizDir = Direction.getNearest(skyDirX, 0.0f, skyDirZ);

    float weatherMult = 1.0f;
    if (level.isRaining()) weatherMult *= 0.60f;
    if (level.isThundering()) weatherMult *= 0.50f;

    float distMult = Mth.clamp(AmbianceClientSettings.getVolumetricDistanceMultiplier(), 1.0f, 1.35f);
    float maxDist = 36.0f * distMult;
    float maxDistSq = maxDist * maxDist;
    int chunkRadius = Mth.ceil(maxDist / CHUNK_SIZE);

    Vec3 camPos = camera.getPosition();
    int centerChunkX = Mth.floor(camPos.x) >> 4;
    int centerChunkZ = Mth.floor(camPos.z) >> 4;

    Vector3f look = camera.getLookVector();
    float lookHorizSq = look.x * look.x + look.z * look.z;
    boolean checkCone = lookHorizSq > 0.08f;
    float invLookHoriz = checkCone ? Mth.invSqrt(lookHorizSq) : 0.0f;
    float fwdX = look.x * invLookHoriz;
    float fwdZ = look.z * invLookHoriz;

    // Fixed world-locked orthogonal basis around the ray direction (prevents billboard twisting)
    float rightX = rayDz;
    float rightZ = -rayDx;
    float rightLenSq = rightX * rightX + rightZ * rightZ;
    float rightY = 0.0f;
    if (rightLenSq < 1.0e-4f) {
      rightX = 1.0f;
      rightZ = 0.0f;
    } else {
      float invR = Mth.invSqrt(rightLenSq);
      rightX *= invR;
      rightZ *= invR;
    }
    float orthoX = rayDy * rightZ - rayDz * rightY;
    float orthoY = rayDz * rightX - rayDx * rightZ;
    float orthoZ = rayDx * rightY - rayDy * rightX;

    int buildBudget = 2;
    int renderedRays = 0;
    boolean anyRendered = false;
    Matrix4f mat = poseStack.last().pose();
    VertexConsumer vc = null;
    VolumetricDictionary dict = GodrayVolumetricDictionary.INSTANCE;

    for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
      int cz = centerChunkZ + dz;
      float chunkRelZ = (cz * CHUNK_SIZE + 8.0f) - (float) camPos.z;

      for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
        int cx = centerChunkX + dx;
        float chunkRelX = (cx * CHUNK_SIZE + 8.0f) - (float) camPos.x;

        float chunkDistSq = chunkRelX * chunkRelX + chunkRelZ * chunkRelZ;
        if (chunkDistSq > (maxDist + 14.0f) * (maxDist + 14.0f)) continue;

        if (checkCone && chunkDistSq > 324.0f) {
          float dot = chunkRelX * fwdX + chunkRelZ * fwdZ;
          if (dot < 0.0f && (dot * dot) > (0.28f * chunkDistSq)) continue;
        }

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
          if (dSq >= maxDistSq) continue;

          if (checkCone && dSq > 25.0f) {
            float dot = sx * fwdX + sz * fwdZ;
            if (dot < 0.0f) continue;
          }

          if (renderedRays >= maxShafts) break;

          // Oscillate ray length smoothly between 52% (min) and 100% (max)
          float phaseRad = emitter.phase * Mth.TWO_PI;
          float lenOsc = 0.5f + 0.35f * Mth.sin(timeSeconds * 0.85f + phaseRad)
                              + 0.15f * Mth.cos(timeSeconds * 1.45f - phaseRad * 1.3f);
          float activeLen = emitter.beamLength * Mth.lerp(Mth.clamp(lenOsc, 0.0f, 1.0f), 0.52f, 1.0f);
          if (activeLen < 1.5f) continue;

          // Fade smoothly when viewing nearly parallel to the light ray so steep angles never look flat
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
          float axisAngleFade = Mth.clamp((sinRayView - 0.18f) * 2.4f, 0.0f, 1.0f);
          if (axisAngleFade <= 0.02f) continue;

          float distFade = Mth.clamp(1.0f - (dSq / maxDistSq), 0.0f, 1.0f);
          float totalFade = distFade * (0.55f + 0.45f * distFade) * weatherMult * axisAngleFade;

          if (!anyRendered) {
            anyRendered = true;
            RenderSystem.enableDepthTest();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableCull();
            RenderSystem.depthMask(false);
            vc = bufferSource.getBuffer(RawGeometry.AMBIANCE_VOLUMETRIC);
          }

          // Compute 5 wavy spine nodes along the oscillating shaft
          for (int k = 0; k < 5; k++) {
            float t = SHAFT_T[k];
            float distAlong = activeLen * t;

            // Organic sideways light-wave undulation (pinned at t=0, grows gently along beam)
            float waveEnv = t * (0.45f + 0.55f * t);
            float wave1 = Mth.sin(t * 4.6f - timeSeconds * 1.55f + phaseRad) * (0.28f * waveEnv);
            float wave2 = Mth.cos(t * 6.2f - timeSeconds * 2.10f + phaseRad * 1.6f) * (0.20f * waveEnv);

            SHAFT_PX[k] = sx + rayDx * distAlong + rightX * wave1 + orthoX * wave2;
            SHAFT_PY[k] = sy + rayDy * distAlong + rightY * wave1 + orthoY * wave2;
            SHAFT_PZ[k] = sz + rayDz * distAlong + rightZ * wave1 + orthoZ * wave2;

            float pulseW = 1.0f + 0.16f * Mth.sin(t * 5.0f - timeSeconds * 1.8f + phaseRad);
            SHAFT_W_SCALE[k] = Mth.lerp(t, 0.55f, 1.45f) * pulseW;

            if (k == 0 || k == 4) {
              SHAFT_CORE_COL[k] = 0;
              SHAFT_HALO_COL[k] = 0;
            } else {
              SHAFT_CORE_COL[k] = applyTintAndFade(dict.sampleShellArgb(t, dayFactor, emitter.phase, 0.0f, timeSeconds), emitter.tintRgb, totalFade);
              SHAFT_HALO_COL[k] = applyTintAndFade(dict.sampleShellArgb(t, dayFactor, emitter.phase, 1.0f, timeSeconds), emitter.tintRgb, totalFade);
            }
          }

          // Render 2 perpendicular 3D volumetric cross-planes weighted by view angle (zero camera-turn twisting)
          float rightViewWeight = 0.25f + 0.75f * Math.abs(vx * orthoX + vy * orthoY + vz * orthoZ);
          float orthoViewWeight = 0.25f + 0.75f * Math.abs(vx * rightX + vy * rightY + vz * rightZ);

          emitWavyCrossPlane(vc, mat, rightX, rightY, rightZ, emitter.halfWidth, rightViewWeight);
          emitWavyCrossPlane(vc, mat, orthoX, orthoY, orthoZ, emitter.halfWidth, orthoViewWeight);
          renderedRays++;
        }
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

    private static void emitWavyCrossPlane(
    VertexConsumer vc, Matrix4f mat,
    float sideX, float sideY, float sideZ,
    float baseHalfW, float viewWeight
  ) {
    // Outer soft halo + inner core across the 4 wavy segments
    for (int shell = 0; shell < 2; shell++) {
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

        // Left feathered half
        RawGeometry.vertex(vc, mat, x0 + sideX * w0, y0 + sideY * w0, pz0 + sideZ * w0, z0);
        RawGeometry.vertex(vc, mat, x0,              y0,              pz0,              c0);
        RawGeometry.vertex(vc, mat, x1,              y1,              pz1,              c1);
        RawGeometry.vertex(vc, mat, x1 + sideX * w1, y1 + sideY * w1, pz1 + sideZ * w1, z1);
        // Right feathered half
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
    List found = new ArrayList();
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
        int minScanY = Math.max(level.getMinBuildHeight() + 2, topY - 18);
        for (int wy = topY - 1; wy >= minScanY; wy--) {
          cursor.set(wx, wy, wz);
          BlockState state = level.getBlockState(cursor);
          if (state.isAir() || state.isSolidRender(level, cursor)) continue;
          if (!isTransparentGodrayCaster(state)) continue;
          long hash = (wx * 73428767L) ^ (wy * 19349663L) ^ (wz * 83492791L);
          int tintRgb = resolveTransparentTint(state);
          float phase = ((hash >>> 8) & 0xFF) / 255.0f;
          // Case A: Overhead transparent block exposed to sky (glass roofs, leaves, ice, water)
          neighbor.set(wx, wy + 1, wz);
          if (level.canSeeSky(neighbor)) {
            neighbor.set(wx, wy - 1, wz);
            BlockState belowState = level.getBlockState(neighbor);
            if (belowState.isAir() || belowState.is(Blocks.WATER)) {
              if (!state.is(BlockTags.LEAVES) || ((hash & 7L) == 0L)) {
                float sx = wx + 0.5f;
                float sy = wy + 0.05f;
                float sz = wz + 0.5f;
                float len = traceRayLength(level, sx, sy, sz, rayDx, rayDy, rayDz, 13.5f, probe);
                if (len >= 2.0f) {
                  float halfWidth = state.is(BlockTags.LEAVES) ? 0.55f : 0.65f;
                  found.add(new GodrayEmitter(sx, sy, sz, len, halfWidth, tintRgb, phase, 0));
                }
              }
              continue;
            }
          }
          // Case B: Vertical glass/stained-glass window exposed to sky on an exterior side
          if (!state.is(BlockTags.LEAVES) && !state.is(Blocks.WATER)) {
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
            if (sideMask != 0 && ((lx + lz + wy) & 1) == 0) {
              float sx = wx + 0.5f + rayDx * 0.52f;
              float sy = wy + 0.5f;
              float sz = wz + 0.5f + rayDz * 0.52f;
              float len = traceRayLength(level, sx, sy, sz, rayDx, rayDy, rayDz, 11.5f, probe);
              if (len >= 1.8f) {
                found.add(new GodrayEmitter(sx, sy, sz, len, 0.62f, tintRgb, phase, sideMask));
              }
            }
          }
        }
      }
    }
    if (found.isEmpty()) {
      return CachedGodrayChunk.EMPTY;
    }
    GodrayEmitter[] arr = new GodrayEmitter[found.size()];
    for (int i = 0; i < found.size(); i++) {
      arr[i] = (GodrayEmitter) found.get(i);
    }
    return new CachedGodrayChunk(arr);
  }
  private static boolean isTransparentGodrayCaster(BlockState state) {
    Block block = state.getBlock();
    if (block instanceof StainedGlassBlock || block instanceof StainedGlassPaneBlock) return true;
    if (block instanceof HalfTransparentBlock || block instanceof LeavesBlock) return true;
    if (state.is(BlockTags.IMPERMEABLE) || state.is(BlockTags.ICE) || state.is(BlockTags.LEAVES)) return true;
    return state.is(Blocks.WATER) || state.is(Blocks.TINTED_GLASS);
  }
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
  private record GodrayEmitter(
    float startX, float startY, float startZ,
    float beamLength,
    float halfWidth,
    int tintRgb,
    float phase,
    int sideLitMask
  ) {}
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
