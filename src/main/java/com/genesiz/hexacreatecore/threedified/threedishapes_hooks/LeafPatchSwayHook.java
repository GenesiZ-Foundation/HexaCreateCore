package com.genesiz.hexacreatecore.threedified.threedishapes_hooks;

import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings;
import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceFluidField;
import com.genesiz.hexacreatecore.threedified.ambiance.AmbiancePlayerWake;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.ShaderInstance;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

public final class LeafPatchSwayHook {

  private static final ThreadLocal<Long> THREAD_WORLD_POS = ThreadLocal.withInitial(() -> Long.MIN_VALUE);
  private static final Map<BlockState, TextureAtlasSprite> SPRITE_CACHE = new IdentityHashMap<>(64);
  private static final Vector3f FLUID_SAMPLE = new Vector3f();
  private static final Matrix4f VBO_MODEL_VIEW = new Matrix4f();

  private static final LeafPatchMesh[] EMPTY_PATCHES =
(LeafPatchMesh[]) java.lang.reflect.Array.newInstance(LeafPatchMesh.class, 0);

  private static final int DIR_COUNT = Direction.values().length;
  private static final float[][] FACE_COORDS_TEMPLATE = new float[DIR_COUNT][];
  private static final float[][] FACE_NORMALS_TEMPLATE = new float[DIR_COUNT][];
  static {
    for (Direction d : Direction.values()) {
      int ord = d.ordinal();
      FACE_COORDS_TEMPLATE[ord] = buildFaceCoords(0.0f, 0.0f, 0.0f, d);
      FACE_NORMALS_TEMPLATE[ord] = new float[] { d.getStepX(), d.getStepY(), d.getStepZ() };
    }
  }

  private static RenderType leafRenderType = null;

  private static RenderType getLeafRenderType() {
    if (leafRenderType == null) {
      leafRenderType = RenderType.entityCutout(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS);
    }
    return leafRenderType;
  }

  private static final Map<TextureAtlasSprite, float[]> SPRITE_UV_CACHE = new IdentityHashMap<>(64);

  private static final Map<Long, CachedChunkPatches> CHUNK_CACHE = new HashMap<>(128);
  private static volatile LongSet suppressedLeafBlocks = LongSets.EMPTY_SET;
  private static LongSet dirtySections = new LongOpenHashSet();

  private static final LongOpenHashSet PENDING_DIRTY_SECTIONS = new LongOpenHashSet();
  private static final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap DELAYED_DIRTY_SECTIONS =
  new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap(64);

  private static ClientLevel cachedLevel = null;
  private static double lastEvalX = Double.NaN;
  private static double lastEvalY = Double.NaN;
  private static double lastEvalZ = Double.NaN;
  private static float lastLookX = Float.NaN;
  private static float lastLookZ = Float.NaN;
  private static float lastLeafRadius = -1.0f;
  private static int lastClusterLimit = -1;
  private static int lastCanopyDepth = -1;

  private LeafPatchSwayHook() {}

  public static void recordThreadBlockPos(int x, int y, int z) {
    if ((x & ~15) == 0 && (y & ~15) == 0 && (z & ~15) == 0) {
      long prev = THREAD_WORLD_POS.get();
      if (prev != Long.MIN_VALUE) {
        int px = BlockPos.getX(prev);
        int py = BlockPos.getY(prev);
        int pz = BlockPos.getZ(prev);
        if ((px & 15) == x && (py & 15) == y && (pz & 15) == z) {
          return;
        }
      }
    }
    THREAD_WORLD_POS.set(BlockPos.asLong(x, y, z));
  }

  public static long getThreadMeshPos() {
    return THREAD_WORLD_POS.get();
  }

  public static boolean isCurrentThreadLeafSuppressed() {
    LongSet set = suppressedLeafBlocks;
    if (set.isEmpty()) return false;
    long packed = THREAD_WORLD_POS.get();
    return packed != Long.MIN_VALUE && set.contains(packed);
  }

  private static void flushPendingSectionRebuilds(int maxPerFrame) {
    if (!DELAYED_DIRTY_SECTIONS.isEmpty()) {
      var delayedIt = DELAYED_DIRTY_SECTIONS.long2IntEntrySet().fastIterator();
      while (delayedIt.hasNext()) {
        var entry = delayedIt.next();
        int timer = entry.getIntValue() - 1;
        if (timer <= 0) {
          PENDING_DIRTY_SECTIONS.add(entry.getLongKey());
          delayedIt.remove();
        } else {
          entry.setValue(timer);
        }
      }
    }

    if (PENDING_DIRTY_SECTIONS.isEmpty()) return;
    var it = PENDING_DIRTY_SECTIONS.iterator();
    int rebuilt = 0;
    while (it.hasNext() && rebuilt < maxPerFrame) {
      long sec = it.nextLong();
      it.remove();
      SodiumSectionRebuildHelper.markSectionDirtyImmediate(SectionPos.x(sec), SectionPos.y(sec), SectionPos.z(sec));
      rebuilt++;
    }
  }

  public static void invalidateChunk(int cx, int cz) {
    removeCachedChunk(cx, cz);
    removeCachedChunk(cx - 1, cz);
    removeCachedChunk(cx + 1, cz);
    removeCachedChunk(cx, cz - 1);
    removeCachedChunk(cx, cz + 1);
    lastEvalX = Double.NaN;
  }

  private static void removeCachedChunk(int cx, int cz) {
    long key = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
    CachedChunkPatches removed = CHUNK_CACHE.remove(key);
    if (removed != null) {
      for (LeafPatchMesh patch : removed.patches) {
        for (long sec : patch.uniqueSections) {
          PENDING_DIRTY_SECTIONS.add(sec);
          DELAYED_DIRTY_SECTIONS.put(sec, 12);
        }
      }
      removed.close();
    }
  }

  public static void clear() {
    for (CachedChunkPatches cached : CHUNK_CACHE.values()) {
      cached.close();
    }
    CHUNK_CACHE.clear();
    SPRITE_CACHE.clear();
    SPRITE_UV_CACHE.clear();
    suppressedLeafBlocks = LongSets.EMPTY_SET;
    dirtySections.clear();
    PENDING_DIRTY_SECTIONS.clear();
    DELAYED_DIRTY_SECTIONS.clear();
    cachedLevel = null;
    lastEvalX = Double.NaN;
    lastLookX = Float.NaN;
    lastLeafRadius = -1.0f;
  }

  public static void render(
    PoseStack poseStack,
    MultiBufferSource bufferSource,
    ClientLevel level,
    Camera camera,
    float simTicks
  ) {
    float swayRadius = AmbianceClientSettings.getLeafSwayRadius();
    if (swayRadius <= 0.0f) {
      if (!suppressedLeafBlocks.isEmpty()) {
        suppressedLeafBlocks = LongSets.EMPTY_SET;
        PENDING_DIRTY_SECTIONS.addAll(dirtySections);
        dirtySections.clear();
      }
      flushPendingSectionRebuilds(8);
      lastLeafRadius = 0.0f;
      return;
    }

    int chunkRadius = Math.max(1, Mth.ceil(swayRadius / 16.0f) + 1);
    int maxCachedChunks = Math.max(256, (chunkRadius * 2 + 3) * (chunkRadius * 2 + 3));
    int clusterLimit = AmbianceClientSettings.getMaxLeafClusterBlocks();
    int canopyDepth = AmbianceClientSettings.getLeafCanopyDepth();

    if (level != cachedLevel) {
      clear();
      cachedLevel = level;
    }
    if (lastClusterLimit != clusterLimit || lastCanopyDepth != canopyDepth || CHUNK_CACHE.size() > maxCachedChunks) {
      for (CachedChunkPatches cached : CHUNK_CACHE.values()) cached.close();
      CHUNK_CACHE.clear();
      lastClusterLimit = clusterLimit;
      lastCanopyDepth = canopyDepth;
      lastEvalX = Double.NaN;
    }

    flushPendingSectionRebuilds(6);

    Vec3 camPos = camera.getPosition();
    int centerChunkX = Mth.floor(camPos.x) >> 4;
    int centerChunkZ = Mth.floor(camPos.z) >> 4;

    int buildBudget = 3;
    for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
      int cz = centerChunkZ + dz;
      for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
        int cx = centerChunkX + dx;
        long key = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
        if (!CHUNK_CACHE.containsKey(key)) {
          if (buildBudget <= 0) continue;
          if (level.getChunkSource().getChunkNow(cx, cz) == null) continue;
          buildBudget--;
          CHUNK_CACHE.put(key, new CachedChunkPatches(buildChunkPatches(level, cx, cz)));
          lastEvalX = Double.NaN;
        }
      }
    }

    double moveDx = camPos.x - lastEvalX;
    double moveDy = camPos.y - lastEvalY;
    double moveDz = camPos.z - lastEvalZ;
    float moveSpeed = AmbiancePlayerWake.horizSpeed;
    double evalThresholdSq = (moveSpeed > 0.65f) ? 36.0 : 9.0;
    if (Double.isNaN(lastEvalX) || lastLeafRadius != swayRadius
        || (moveDx * moveDx + moveDy * moveDy + moveDz * moveDz) >= evalThresholdSq) {
      lastEvalX = camPos.x;
      lastEvalY = camPos.y;
      lastEvalZ = camPos.z;
      lastLeafRadius = swayRadius;
      updateActivePatchesAndSuppressedSet(centerChunkX, centerChunkZ, chunkRadius, camPos.x, camPos.y, camPos.z, swayRadius);
    }

    Vector3f look = camera.getLookVector();
    float lookHorizSq = look.x * look.x + look.z * look.z;
    boolean checkCone = lookHorizSq > 0.08f;
    float invLookHoriz = checkCone ? Mth.invSqrt(lookHorizSq) : 0.0f;
    float fwdX = look.x * invLookHoriz;
    float fwdZ = look.z * invLookHoriz;

    boolean canSeeSky = level.canSeeSky(BlockPos.containing(camPos));
    RenderType leafType = getLeafRenderType();
    VertexConsumer vc = null;
    Matrix4f baseMat = poseStack.last().pose();
    Matrix4f viewMat = RenderSystem.getModelViewMatrix();
    boolean vboStateBound = false;

    float wakeMult = AmbianceClientSettings.getPlayerWakeMultiplier();
    boolean hasWake = AmbiancePlayerWake.valid && wakeMult > 0.0f;
    double pX = AmbiancePlayerWake.posX;
    double pBodyY = AmbiancePlayerWake.posY + 1.1;
    double pZ = AmbiancePlayerWake.posZ;
    float pVx = AmbiancePlayerWake.vx * wakeMult;
    float pVz = AmbiancePlayerWake.vz * wakeMult;
    float pSpeed = AmbiancePlayerWake.speed * wakeMult;

    for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
      int cz = centerChunkZ + dz;
      float chunkRelZ = (cz * 16 + 8.0f) - (float) camPos.z;
      for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
        int cx = centerChunkX + dx;
        float chunkRelX = (cx * 16 + 8.0f) - (float) camPos.x;
        float chunkDistSq = chunkRelX * chunkRelX + chunkRelZ * chunkRelZ;
        if (checkCone && chunkDistSq > 576.0f) {
          float dot = chunkRelX * fwdX + chunkRelZ * fwdZ;
          if (dot < -12.0f && (dot * dot) > (0.35f * chunkDistSq)) continue;
        }
        long key = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
        CachedChunkPatches cached = CHUNK_CACHE.get(key);
        if (cached == null || cached.patches.length == 0) continue;

        AmbianceFluidField.sampleVelocity(
          level, (cx << 4) + 8.0f, (float) camPos.y + 4.0f, (cz << 4) + 8.0f,
          simTicks, canSeeSky, false, FLUID_SAMPLE
        );
        float chunkWindX = FLUID_SAMPLE.x;
        float chunkWindY = FLUID_SAMPLE.y;
        float chunkWindZ = FLUID_SAMPLE.z;

        for (LeafPatchMesh patch : cached.patches) {
          if (!patch.active) continue;
          float relX = (float) (patch.centerX - camPos.x);
          float relY = (float) (patch.centerY - camPos.y);
          float relZ = (float) (patch.centerZ - camPos.z);
          float horizDistSq = relX * relX + relZ * relZ;
          float patchDistSq = horizDistSq + relY * relY;

          float cullMargin = patch.boundingRadius + 6.0f;
          if (checkCone && horizDistSq > (cullMargin * cullMargin)) {
            float dot = relX * fwdX + relZ * fwdZ;
            if (dot < -cullMargin && (dot * dot) > (0.35f * horizDistSq)) continue;
          }

          float windX = chunkWindX;
          float windY = chunkWindY;
          float windZ = chunkWindZ;
          if (patchDistSq < 256.0f) {
            AmbianceFluidField.sampleVelocity(
              level, patch.centerX, patch.centerY, patch.centerZ,
              simTicks + patch.phaseOffset, canSeeSky, false, FLUID_SAMPLE
            );
            windX = FLUID_SAMPLE.x;
            windY = FLUID_SAMPLE.y;
            windZ = FLUID_SAMPLE.z;
          }

          float gustPulse = 0.65f + 0.35f * Mth.sin(simTicks * 0.09f + patch.phaseOffset);
          float swayX = Mth.clamp(windX * 0.85f * gustPulse, -0.075f, 0.075f);
          float swayY = Mth.clamp(windY * 0.45f * gustPulse, -0.032f, 0.032f);
          float swayZ = Mth.clamp(windZ * 0.85f * gustPulse, -0.075f, 0.075f);

          float baseX = (float) (patch.originX - camPos.x) + swayX;
          float baseY = (float) (patch.originY - camPos.y) + swayY;
          float baseZ = (float) (patch.originZ - camPos.z) + swayZ;

          float brushBound = 4.5f + patch.boundingRadius;
          boolean checkBrush = hasWake && (patchDistSq < brushBound * brushBound);
          if (checkBrush) {
            if (vc == null) vc = bufferSource.getBuffer(leafType);
            emitPatchQuads(
              vc, baseMat, patch.fullMesh, baseX, baseY, baseZ, true,
              (float) (pX - patch.originX), (float) (pBodyY - patch.originY), (float) (pZ - patch.originZ),
              pVx, pVz, pSpeed, wakeMult
            );
          } else {
            VertexBuffer vbo = patch.getOrBuildVbo();
            if (vbo != null) {
              if (!vboStateBound) {
                vboStateBound = true;
                leafType.setupRenderState();
              }
              ShaderInstance shader = RenderSystem.getShader();
              if (shader != null) {
                VBO_MODEL_VIEW.set(viewMat).mul(baseMat).translate(baseX, baseY, baseZ);
                vbo.bind();
                vbo.drawWithShader(VBO_MODEL_VIEW, RenderSystem.getProjectionMatrix(), shader);
              }
            }
          }
        }
      }
    }

    if (vboStateBound) {
      VertexBuffer.unbind();
      leafType.clearRenderState();
    }
    if (vc != null && bufferSource instanceof MultiBufferSource.BufferSource bs) {
      bs.endBatch(leafType);
    }
  }

  private static void addBlockAndBorderSections(long packed, LongOpenHashSet outSections) {
    int bx = BlockPos.getX(packed);
    int by = BlockPos.getY(packed);
    int bz = BlockPos.getZ(packed);
    int sx = bx >> 4;
    int sy = by >> 4;
    int sz = bz >> 4;
    outSections.add(SectionPos.asLong(sx, sy, sz));

    int lx = bx & 15;
    int ly = by & 15;
    int lz = bz & 15;
    if (lx == 0) outSections.add(SectionPos.asLong(sx - 1, sy, sz));
    else if (lx == 15) outSections.add(SectionPos.asLong(sx + 1, sy, sz));

    if (ly == 0) outSections.add(SectionPos.asLong(sx, sy - 1, sz));
    else if (ly == 15) outSections.add(SectionPos.asLong(sx, sy + 1, sz));

    if (lz == 0) outSections.add(SectionPos.asLong(sx, sy, sz - 1));
    else if (lz == 15) outSections.add(SectionPos.asLong(sx, sy, sz + 1));
  }

  private static void updateActivePatchesAndSuppressedSet(
    int centerChunkX, int centerChunkZ, int chunkRadius,
    double camX, double camY, double camZ,
    float swayRadius
  ) {
    LongOpenHashSet nextSuppressed = new LongOpenHashSet(512);
    LongOpenHashSet nextSections = new LongOpenHashSet(32);

    float swayRadiusSq = swayRadius * swayRadius;
    float keepRadius = swayRadius + 5.0f;
    float keepRadiusSq = keepRadius * keepRadius;

    for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
      int cz = centerChunkZ + dz;
      for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
        int cx = centerChunkX + dx;
        long key = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
        CachedChunkPatches cached = CHUNK_CACHE.get(key);
        if (cached == null || cached.patches.length == 0) continue;

        for (LeafPatchMesh patch : cached.patches) {
          double cDx = patch.centerX - camX;
          double cDy = patch.centerY - camY;
          double cDz = patch.centerZ - camZ;
          double radiusSq = patch.active ? keepRadiusSq : swayRadiusSq;
          double boundR = (patch.active ? keepRadius : swayRadius) + patch.boundingRadius;
          if ((cDx * cDx + cDy * cDy + cDz * cDz) > boundR * boundR) {
            patch.active = false;
            continue;
          }

          boolean touchesRadius = false;
          long[] blocks = patch.packedBlocks;
          for (int i = 0; i < blocks.length; i++) {
            long packed = blocks[i];
            double bdx = (BlockPos.getX(packed) + 0.5) - camX;
            double bdy = (BlockPos.getY(packed) + 0.5) - camY;
            double bdz = (BlockPos.getZ(packed) + 0.5) - camZ;
            if ((bdx * bdx + bdy * bdy + bdz * bdz) <= radiusSq) {
              touchesRadius = true;
              break;
            }
          }

          patch.active = touchesRadius;
          if (touchesRadius) {
            for (int i = 0; i < blocks.length; i++) {
              nextSuppressed.add(blocks[i]);
            }
            for (long sec : patch.uniqueSections) {
              nextSections.add(sec);
            }
          }
        }
      }
    }

    LongSet prevSuppressed = suppressedLeafBlocks;
    if (!nextSuppressed.equals(prevSuppressed)) {
      LongOpenHashSet changedSections = new LongOpenHashSet(16);

      // Find sections of newly suppressed leaf blocks (even if another patch in that section was already active)
      var nextIt = nextSuppressed.iterator();
      while (nextIt.hasNext()) {
        long packed = nextIt.nextLong();
        if (!prevSuppressed.contains(packed)) {
          addBlockAndBorderSections(packed, changedSections);
        }
      }

      // Find sections of newly restored leaf blocks
      var prevIt = prevSuppressed.iterator();
      while (prevIt.hasNext()) {
        long packed = prevIt.nextLong();
        if (!nextSuppressed.contains(packed)) {
          addBlockAndBorderSections(packed, changedSections);
        }
      }

      suppressedLeafBlocks = nextSuppressed;
      dirtySections = nextSections;

      var secIt = changedSections.iterator();
      while (secIt.hasNext()) {
        long sec = secIt.nextLong();
        PENDING_DIRTY_SECTIONS.add(sec);
        DELAYED_DIRTY_SECTIONS.put(sec, 12);
      }
    }
  }

  private static void emitPatchQuads(
    VertexConsumer vc,
    Matrix4f mat,
    QuadBuffers mesh,
    float baseX,
    float baseY,
    float baseZ,
    boolean checkLocalBrush,
    float localPlayerX,
    float localPlayerY,
    float localPlayerZ,
    float pVx,
    float pVz,
    float pSpeed,
    float wakeMult
  ) {
    float[] pos = mesh.positions;
    float[] uvs = mesh.uvs;
    int[] cols = mesh.colors;
    int[] lights = mesh.lights;
    float[] norms = mesh.normals;
    int quadCount = cols.length;

    if (!checkLocalBrush) {
      for (int q = 0; q < quadCount; q++) {
        int pBase = q * 12;
        int uvBase = q * 8;
        int nBase = q * 3;
        int argb = cols[q];
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        int light = lights[q];
        float nx = norms[nBase];
        float ny = norms[nBase + 1];
        float nz = norms[nBase + 2];

        vc.addVertex(mat, baseX + pos[pBase],     baseY + pos[pBase + 1],  baseZ + pos[pBase + 2]).setColor(r, g, b, 255).setUv(uvs[uvBase],     uvs[uvBase + 1]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        vc.addVertex(mat, baseX + pos[pBase + 3], baseY + pos[pBase + 4],  baseZ + pos[pBase + 5]).setColor(r, g, b, 255).setUv(uvs[uvBase + 2], uvs[uvBase + 3]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        vc.addVertex(mat, baseX + pos[pBase + 6], baseY + pos[pBase + 7],  baseZ + pos[pBase + 8]).setColor(r, g, b, 255).setUv(uvs[uvBase + 4], uvs[uvBase + 5]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        vc.addVertex(mat, baseX + pos[pBase + 9], baseY + pos[pBase + 10], baseZ + pos[pBase + 11]).setColor(r, g, b, 255).setUv(uvs[uvBase + 6], uvs[uvBase + 7]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
      }
      return;
    }

    final float brushRadius = 4.2f;
    final float brushRadiusSq = brushRadius * brushRadius;
    final float pushStrength = (0.28f + Math.min(0.24f, pSpeed * 0.60f)) * wakeMult;

    for (int q = 0; q < quadCount; q++) {
      int pBase = q * 12;
      int uvBase = q * 8;
      int nBase = q * 3;
      float offX = baseX;
      float offY = baseY;
      float offZ = baseZ;

      float qcx = (pos[pBase] + pos[pBase + 6]) * 0.5f;
      float qcy = (pos[pBase + 1] + pos[pBase + 7]) * 0.5f;
      float qcz = (pos[pBase + 2] + pos[pBase + 8]) * 0.5f;
      float dx = qcx - localPlayerX;
      float dy = qcy - localPlayerY;
      float dz = qcz - localPlayerZ;
      float dSq = dx * dx + dy * dy + dz * dz;

      if (dSq < brushRadiusSq && dSq > 1.0e-4f) {
        float dist = Mth.sqrt(dSq);
        float prox = 1.0f - (dist / brushRadius);
        float falloff = prox * prox;
        float invDist = 1.0f / dist;
        offX += (dx * invDist) * (pushStrength * falloff) + pVx * (0.35f * falloff);
        offY += (dy * invDist) * (pushStrength * 0.55f * falloff) + (0.04f * falloff * wakeMult);
        offZ += (dz * invDist) * (pushStrength * falloff) + pVz * (0.35f * falloff);
      }

      int argb = cols[q];
      int r = (argb >> 16) & 0xFF;
      int g = (argb >> 8) & 0xFF;
      int b = argb & 0xFF;
      int light = lights[q];
      float nx = norms[nBase];
      float ny = norms[nBase + 1];
      float nz = norms[nBase + 2];

      vc.addVertex(mat, pos[pBase] + offX,     pos[pBase + 1] + offY,  pos[pBase + 2] + offZ).setColor(r, g, b, 255).setUv(uvs[uvBase],     uvs[uvBase + 1]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
      vc.addVertex(mat, pos[pBase + 3] + offX, pos[pBase + 4] + offY,  pos[pBase + 5] + offZ).setColor(r, g, b, 255).setUv(uvs[uvBase + 2], uvs[uvBase + 3]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
      vc.addVertex(mat, pos[pBase + 6] + offX, pos[pBase + 7] + offY,  pos[pBase + 8] + offZ).setColor(r, g, b, 255).setUv(uvs[uvBase + 4], uvs[uvBase + 5]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
      vc.addVertex(mat, pos[pBase + 9] + offX, pos[pBase + 10] + offY, pos[pBase + 11] + offZ).setColor(r, g, b, 255).setUv(uvs[uvBase + 6], uvs[uvBase + 7]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
    }
  }

  private static LeafPatchMesh[] buildChunkPatches(ClientLevel level, int cx, int cz) {
    Minecraft mc = Minecraft.getInstance();
    int baseX = cx << 4;
    int baseZ = cz << 4;
    int maxClusterBlocks = AmbianceClientSettings.getMaxLeafClusterBlocks();
    int maxCanopyDepth = AmbianceClientSettings.getLeafCanopyDepth();

    int minY = Integer.MAX_VALUE;
    int maxY = Integer.MIN_VALUE;
    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

    for (int lz = 0; lz < 16; lz++) {
      int wz = baseZ + lz;
      for (int lx = 0; lx < 16; lx++) {
        int wx = baseX + lx;
        int topY = level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz);
        int scanBottom = Math.max(level.getMinBuildHeight(), topY - 48);
        for (int wy = topY - 1; wy >= scanBottom; wy--) {
          cursor.set(wx, wy, wz);
          if (level.getBlockState(cursor).is(BlockTags.LEAVES)) {
            if (wy < minY) minY = wy;
            if (wy > maxY) maxY = wy;
          }
        }
      }
    }

    if (minY > maxY || (maxY - minY) > 96) {
      return EMPTY_PATCHES;
    }

    int heightSpan = (maxY - minY) + 1;
    int totalCells = 256 * heightSpan;
    boolean[] isLeaf = new boolean[totalCells];
    byte[] shellDepth = new byte[totalCells];
    boolean[] visited = new boolean[totalCells];
    Direction[] dirs = Direction.values();
    BlockPos.MutableBlockPos neighborPos = new BlockPos.MutableBlockPos();
    ArrayDeque<Integer> queue = new ArrayDeque<>();

    for (int wy = minY; wy <= maxY; wy++) {
      int yOff = (wy - minY) << 8;
      for (int lz = 0; lz < 16; lz++) {
        int wz = baseZ + lz;
        int zOff = yOff | (lz << 4);
        for (int lx = 0; lx < 16; lx++) {
          int wx = baseX + lx;
          cursor.set(wx, wy, wz);
          if (level.getBlockState(cursor).is(BlockTags.LEAVES)) {
            int cellIdx = zOff | lx;
            isLeaf[cellIdx] = true;
            boolean exposed = false;
            for (Direction d : dirs) {
              neighborPos.setWithOffset(cursor, d);
              BlockState adj = level.getBlockState(neighborPos);
              if (!adj.is(BlockTags.LEAVES) && !adj.isSolidRender(level, neighborPos)) {
                exposed = true;
                break;
              }
            }
            if (exposed) {
              shellDepth[cellIdx] = 0;
              queue.add(cellIdx);
            } else {
              shellDepth[cellIdx] = 127;
            }
          }
        }
      }
    }

    // Multi-source BFS to compute exact 3D shell depth (0 = outer, 1 = 1 block inside, etc.)
    while (!queue.isEmpty()) {
      int curr = queue.poll();
      byte nextDepth = (byte) (shellDepth[curr] + 1);
      if (nextDepth > 8) continue;
      int lx = curr & 0xF;
      int lz = (curr >> 4) & 0xF;
      int ly = curr >> 8;
      for (Direction d : dirs) {
        int nlx = lx + d.getStepX();
        int nly = ly + d.getStepY();
        int nlz = lz + d.getStepZ();
        if (nlx < 0 || nlx >= 16 || nlz < 0 || nlz >= 16 || nly < 0 || nly >= heightSpan) continue;
        int nIdx = (nly << 8) | (nlz << 4) | nlx;
        if (isLeaf[nIdx] && shellDepth[nIdx] > nextDepth) {
          shellDepth[nIdx] = nextDepth;
          queue.add(nIdx);
        }
      }
    }

    List<LeafPatchMesh> patches = new ArrayList<>();
    for (int startIdx = 0; startIdx < totalCells; startIdx++) {
      if (!isLeaf[startIdx] || visited[startIdx]) continue;

      List<Integer> patchBlocks = new ArrayList<>(Math.min(maxClusterBlocks, 128));
      visited[startIdx] = true;
      queue.clear();
      queue.add(startIdx);

      double sumX = 0.0;
      double sumY = 0.0;
      double sumZ = 0.0;

      while (!queue.isEmpty() && patchBlocks.size() < maxClusterBlocks) {
        int curr = queue.poll();
        patchBlocks.add(curr);
        int lx = curr & 0xF;
        int lz = (curr >> 4) & 0xF;
        int ly = curr >> 8;
        sumX += baseX + lx + 0.5;
        sumY += minY + ly + 0.5;
        sumZ += baseZ + lz + 0.5;
        if (patchBlocks.size() >= maxClusterBlocks) break;

        for (Direction d : dirs) {
          int nlx = lx + d.getStepX();
          int nly = ly + d.getStepY();
          int nlz = lz + d.getStepZ();
          if (nlx < 0 || nlx >= 16 || nlz < 0 || nlz >= 16 || nly < 0 || nly >= heightSpan) continue;
          int nIdx = (nly << 8) | (nlz << 4) | nlx;
          if (isLeaf[nIdx] && !visited[nIdx]) {
            visited[nIdx] = true;
            queue.add(nIdx);
            if (patchBlocks.size() + queue.size() >= maxClusterBlocks) break;
          }
        }
      }

      LeafPatchMesh built = buildSingleLeafCluster(
        mc, level, baseX, minY, baseZ, patchBlocks, shellDepth, maxCanopyDepth, sumX, sumY, sumZ, dirs
      );
      if (built != null) {
        patches.add(built);
      }
    }

    return patches.isEmpty() ? EMPTY_PATCHES : patches.toArray(EMPTY_PATCHES);
  }

  private static LeafPatchMesh buildSingleLeafCluster(
    Minecraft mc, ClientLevel level,
    int baseX, int minY, int baseZ,
    List<Integer> patchBlocks,
    byte[] shellDepth,
    int maxCanopyDepth,
    double sumX, double sumY, double sumZ,
    Direction[] dirs
  ) {
    if (patchBlocks.isEmpty()) return null;

    float centerX = (float) (sumX / patchBlocks.size());
    float centerY = (float) (sumY / patchBlocks.size());
    float centerZ = (float) (sumZ / patchBlocks.size());
    int originX = Mth.floor(centerX);
    int originY = Mth.floor(centerY);
    int originZ = Mth.floor(centerZ);

    long[] packedArr = new long[patchBlocks.size()];
    float maxR = 1.5f;
    List<float[]> fullCoords = new ArrayList<>();
    List<float[]> fullUvs = new ArrayList<>();
    List<Integer> fullCols = new ArrayList<>();
    List<Integer> fullLights = new ArrayList<>();
    List<float[]> fullNorms = new ArrayList<>();

    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    BlockPos.MutableBlockPos neighborPos = new BlockPos.MutableBlockPos();

    for (int p = 0; p < patchBlocks.size(); p++) {
      int idx = patchBlocks.get(p);
      int lx = idx & 0xF;
      int lz = (idx >> 4) & 0xF;
      int ly = idx >> 8;

      int wx = baseX + lx;
      int wy = minY + ly;
      int wz = baseZ + lz;
      packedArr[p] = BlockPos.asLong(wx, wy, wz);

      float distFromCenter = Mth.sqrt(
        (wx + 0.5f - centerX) * (wx + 0.5f - centerX) +
        (wy + 0.5f - centerY) * (wy + 0.5f - centerY) +
        (wz + 0.5f - centerZ) * (wz + 0.5f - centerZ)
      ) + 1.0f;
      if (distFromCenter > maxR) maxR = distFromCenter;

      if ((shellDepth[idx] & 0xFF) > maxCanopyDepth) {
        continue;
      }

      cursor.set(wx, wy, wz);
      BlockState state = level.getBlockState(cursor);

      TextureAtlasSprite sprite = SPRITE_CACHE.get(state);
      if (sprite == null) {
        sprite = mc.getModelManager()
          .getModel(BlockModelShaper.stateToModelLocation(state))
          .getParticleIcon(ModelData.EMPTY);
        SPRITE_CACHE.put(state, sprite);
      }
      int rawTint = mc.getBlockColors().getColor(state, level, cursor, 0);
      if (rawTint == -1) rawTint = 0xFFFFFF;
      int tintR = (rawTint >> 16) & 0xFF;
      int tintG = (rawTint >> 8) & 0xFF;
      int tintB = rawTint & 0xFF;

      float bx0 = (wx - originX);
      float by0 = (wy - originY);
      float bz0 = (wz - originZ);
      float[] uv = SPRITE_UV_CACHE.computeIfAbsent(sprite, sp -> new float[] {
        sp.getU0(), sp.getV0(), sp.getU0(), sp.getV1(), sp.getU1(), sp.getV1(), sp.getU1(), sp.getV0()
      });

      for (Direction dir : dirs) {
        neighborPos.setWithOffset(cursor, dir);
        BlockState adjState = level.getBlockState(neighborPos);
        if (adjState.isSolidRender(level, neighborPos)) continue;

        boolean adjIsLeaf = adjState.is(BlockTags.LEAVES);
        float shade = level.getShade(dir, true);
        int r = Math.min(255, Math.round(tintR * shade));
        int g = Math.min(255, Math.round(tintG * shade));
        int b = Math.min(255, Math.round(tintB * shade));
        int shadedArgb = 0xFF000000 | (r << 16) | (g << 8) | b;
        int light = adjIsLeaf
          ? LevelRenderer.getLightColor(level, cursor)
          : LevelRenderer.getLightColor(level, neighborPos);

        int ord = dir.ordinal();
        fullCoords.add(new float[] { bx0, by0, bz0, ord });
        fullUvs.add(uv);
        fullCols.add(shadedArgb);
        fullLights.add(light);
        fullNorms.add(FACE_NORMALS_TEMPLATE[ord]);
      }
    }

    long hash = (originX * 73428767L) ^ (originY * 19349663L) ^ (originZ * 83492791L);
    float phaseOffset = ((hash & 0xFF) / 255.0f) * 40.0f;

    return new LeafPatchMesh(
      originX, originY, originZ,
      centerX, centerY, centerZ,
      maxR, phaseOffset,
      packedArr,
      packBuffers(fullCoords, fullUvs, fullCols, fullLights, fullNorms)
    );
  }



  private static QuadBuffers packBuffers(List coords, List uvs, List cols, List lights, List norms) {
    int qCount = cols.size();
    float[] posArr = new float[qCount * 12];
    float[] uvArr = new float[qCount * 8];
    int[] colArr = new int[qCount];
    int[] lightArr = new int[qCount];
    float[] normArr = new float[qCount * 3];

    int iX = 0;
    int iY = 1;
    int iZ = 2;
    int iOrd = 3;

    for (int q = 0; q < qCount; q++) {
      float[] meta = (float[]) coords.get(q);
      float bx0 = meta[iX];
      float by0 = meta[iY];
      float bz0 = meta[iZ];
      float[] tpl = FACE_COORDS_TEMPLATE[(int) meta[iOrd]];
      int pBase = q * 12;
      for (int v = 0; v < 4; v++) {
        int i = v * 3;
        posArr[pBase + i]     = bx0 + tpl[i];
        posArr[pBase + i + 1] = by0 + tpl[i + 1];
        posArr[pBase + i + 2] = bz0 + tpl[i + 2];
      }
      System.arraycopy((float[]) uvs.get(q), 0, uvArr, q * 8, 8);
      colArr[q] = (Integer) cols.get(q);
      lightArr[q] = (Integer) lights.get(q);
      System.arraycopy((float[]) norms.get(q), 0, normArr, q * 3, 3);
    }
    return new QuadBuffers(posArr, uvArr, colArr, lightArr, normArr);
  }

  private static float[] buildFaceCoords(float x0, float y0, float z0, Direction dir) {
    float x1 = x0 + 1.0f;
    float y1 = y0 + 1.0f;
    float z1 = z0 + 1.0f;
    return switch (dir) {
      case UP    -> new float[] { x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0 };
      case DOWN  -> new float[] { x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1 };
      case NORTH -> new float[] { x1, y1, z0, x1, y0, z0, x0, y0, z0, x0, y1, z0 };
      case SOUTH -> new float[] { x0, y1, z1, x0, y0, z1, x1, y0, z1, x1, y1, z1 };
      case WEST  -> new float[] { x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1 };
      case EAST  -> new float[] { x1, y1, z1, x1, y0, z1, x1, y0, z0, x1, y1, z0 };
    };
  }

  private static long[] extractUniqueSections(long[] packedBlocks) {
    LongOpenHashSet secSet = new LongOpenHashSet(8);
    for (int i = 0; i < packedBlocks.length; i++) {
      long packed = packedBlocks[i];
      int bx = BlockPos.getX(packed);
      int by = BlockPos.getY(packed);
      int bz = BlockPos.getZ(packed);
      int sx = bx >> 4;
      int sy = by >> 4;
      int sz = bz >> 4;
      secSet.add(SectionPos.asLong(sx, sy, sz));

      int lx = bx & 15;
      int ly = by & 15;
      int lz = bz & 15;
      if (lx == 0) secSet.add(SectionPos.asLong(sx - 1, sy, sz));
      else if (lx == 15) secSet.add(SectionPos.asLong(sx + 1, sy, sz));

      if (ly == 0) secSet.add(SectionPos.asLong(sx, sy - 1, sz));
      else if (ly == 15) secSet.add(SectionPos.asLong(sx, sy + 1, sz));

      if (lz == 0) secSet.add(SectionPos.asLong(sx, sy, sz - 1));
      else if (lz == 15) secSet.add(SectionPos.asLong(sx, sy, sz + 1));
    }
    return secSet.toLongArray();
  }

  private record QuadBuffers(
    float[] positions,
    float[] uvs,
    int[] colors,
    int[] lights,
    float[] normals
  ) {}

  private static final class LeafPatchMesh {
    final int originX;
    final int originY;
    final int originZ;
    final float centerX;
    final float centerY;
    final float centerZ;
    final float boundingRadius;
    final float phaseOffset;
    final long[] packedBlocks;
    final long[] uniqueSections;
    final QuadBuffers fullMesh;
    private VertexBuffer gpuVbo;
    private boolean vboFailed;
    boolean active;

    LeafPatchMesh(
      int originX, int originY, int originZ,
      float centerX, float centerY, float centerZ,
      float boundingRadius, float phaseOffset,
      long[] packedBlocks,
      QuadBuffers fullMesh
    ) {
      this.originX = originX;
      this.originY = originY;
      this.originZ = originZ;
      this.centerX = centerX;
      this.centerY = centerY;
      this.centerZ = centerZ;
      this.boundingRadius = boundingRadius;
      this.phaseOffset = phaseOffset;
      this.packedBlocks = packedBlocks;
      this.uniqueSections = extractUniqueSections(packedBlocks);
      this.fullMesh = fullMesh;
    }

    VertexBuffer getOrBuildVbo() {
      if (gpuVbo != null) return gpuVbo;
      if (vboFailed || fullMesh.colors.length == 0) return null;
      try {
        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
        float[] pos = fullMesh.positions;
        float[] uvs = fullMesh.uvs;
        int[] cols = fullMesh.colors;
        int[] lights = fullMesh.lights;
        float[] norms = fullMesh.normals;
        int quadCount = cols.length;
        for (int q = 0; q < quadCount; q++) {
          int pBase = q * 12;
          int uvBase = q * 8;
          int nBase = q * 3;
          int argb = cols[q];
          int r = (argb >> 16) & 0xFF;
          int g = (argb >> 8) & 0xFF;
          int b = argb & 0xFF;
          int light = lights[q];
          float nx = norms[nBase];
          float ny = norms[nBase + 1];
          float nz = norms[nBase + 2];

          builder.addVertex(pos[pBase],     pos[pBase + 1],  pos[pBase + 2]).setColor(r, g, b, 255).setUv(uvs[uvBase],     uvs[uvBase + 1]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
          builder.addVertex(pos[pBase + 3], pos[pBase + 4],  pos[pBase + 5]).setColor(r, g, b, 255).setUv(uvs[uvBase + 2], uvs[uvBase + 3]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
          builder.addVertex(pos[pBase + 6], pos[pBase + 7],  pos[pBase + 8]).setColor(r, g, b, 255).setUv(uvs[uvBase + 4], uvs[uvBase + 5]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
          builder.addVertex(pos[pBase + 9], pos[pBase + 10], pos[pBase + 11]).setColor(r, g, b, 255).setUv(uvs[uvBase + 6], uvs[uvBase + 7]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        }
        MeshData mesh = builder.build();
        if (mesh != null) {
          VertexBuffer vb = new VertexBuffer(VertexBuffer.Usage.STATIC);
          vb.bind();
          vb.upload(mesh);
          VertexBuffer.unbind();
          gpuVbo = vb;
        }
      } catch (Throwable t) {
        vboFailed = true;
      }
      return gpuVbo;
    }

    void close() {
      if (gpuVbo != null) {
        gpuVbo.close();
        gpuVbo = null;
      }
    }
  }

  private record CachedChunkPatches(LeafPatchMesh[] patches) {
    void close() {
      for (LeafPatchMesh p : patches) {
        p.close();
      }
    }
  }
}
