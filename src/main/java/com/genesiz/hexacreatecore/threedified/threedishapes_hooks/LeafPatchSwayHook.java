package com.genesiz.hexacreatecore.threedified.threedishapes_hooks;

import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings;
import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceFluidField;
import com.genesiz.hexacreatecore.threedified.ambiance.AmbiancePlayerWake;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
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
  private static final LeafPatchMesh[] EMPTY_PATCHES =
    (LeafPatchMesh[]) java.lang.reflect.Array.newInstance(LeafPatchMesh.class, 0);

  private static final Map<Long, CachedChunkPatches> CHUNK_CACHE = new HashMap<>(128);
  private static volatile LongSet suppressedLeafBlocks = LongSets.EMPTY_SET;
  private static LongSet dirtySections = new LongOpenHashSet();

  private static ClientLevel cachedLevel = null;
  private static double lastEvalX = Double.NaN;
  private static double lastEvalY = Double.NaN;
  private static double lastEvalZ = Double.NaN;
  private static float lastLeafRadius = -1.0f;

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

  public static void invalidateChunk(int cx, int cz) {
    long key = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
    if (CHUNK_CACHE.remove(key) != null) {
      lastEvalX = Double.NaN;
    }
  }

  public static void clear() {
    CHUNK_CACHE.clear();
    SPRITE_CACHE.clear();
    suppressedLeafBlocks = LongSets.EMPTY_SET;
    dirtySections.clear();
    cachedLevel = null;
    lastEvalX = Double.NaN;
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
        for (long sec : dirtySections) {
          SodiumSectionRebuildHelper.markSectionDirtyImmediate(SectionPos.x(sec), SectionPos.y(sec), SectionPos.z(sec));
        }
        dirtySections.clear();
      }
      lastLeafRadius = 0.0f;
      return;
    }

    int chunkRadius = Math.max(1, Mth.ceil(swayRadius / 16.0f) + 1);
    int maxCachedChunks = Math.max(256, (chunkRadius * 2 + 3) * (chunkRadius * 2 + 3));

    if (level != cachedLevel) {
      CHUNK_CACHE.clear();
      SPRITE_CACHE.clear();
      suppressedLeafBlocks = LongSets.EMPTY_SET;
      dirtySections.clear();
      cachedLevel = level;
      lastEvalX = Double.NaN;
    }
    if (CHUNK_CACHE.size() > maxCachedChunks) {
      CHUNK_CACHE.clear();
      lastEvalX = Double.NaN;
    }

    Vec3 camPos = camera.getPosition();
    int centerChunkX = Mth.floor(camPos.x) >> 4;
    int centerChunkZ = Mth.floor(camPos.z) >> 4;

    int buildBudget = 4;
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
    double evalThresholdSq = (moveSpeed > 0.65f) ? 36.0 : 6.25;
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

    BlockPos playerBlock = BlockPos.containing(camPos);
    boolean canSeeSky = level.canSeeSky(playerBlock);

    boolean anyRendered = false;
    VertexConsumer vc = null;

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

        // Pad chunk center culling by 12 blocks so chunk-border canopies are never culled early
        float chunkDistSq = chunkRelX * chunkRelX + chunkRelZ * chunkRelZ;
        if (checkCone && chunkDistSq > 576.0f) {
          float dot = chunkRelX * fwdX + chunkRelZ * fwdZ;
          if (dot < -12.0f && (dot * dot) > (0.35f * chunkDistSq)) continue;
        }

        long key = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
        CachedChunkPatches cached = CHUNK_CACHE.get(key);
        if (cached == null || cached.patches.length == 0) continue;

        AmbianceFluidField.sampleVelocity(
          level,
          (cx << 4) + 8.0f, (float) camPos.y + 4.0f, (cz << 4) + 8.0f,
          simTicks,
          canSeeSky, false,
          FLUID_SAMPLE
        );
        float chunkWindX = FLUID_SAMPLE.x;
        float chunkWindY = FLUID_SAMPLE.y;
        float chunkWindZ = FLUID_SAMPLE.z;

        for (LeafPatchMesh patch : cached.patches) {
          if (!patch.active) continue;

          float relX = (float) (patch.centerX - camPos.x);
          float relY = (float) (patch.centerY - camPos.y);
          float relZ = (float) (patch.centerZ - camPos.z);
          float patchDistSq = relX * relX + relY * relY + relZ * relZ;

          float cullMargin = patch.boundingRadius + 4.0f;
          if (checkCone && patchDistSq > (cullMargin * cullMargin)) {
            float dot = relX * fwdX + relZ * fwdZ;
            if (dot < -cullMargin && (dot * dot) > (0.35f * patchDistSq)) continue;
          }

          float windX;
          float windY;
          float windZ;
          if (patchDistSq < 256.0f) {
            AmbianceFluidField.sampleVelocity(
              level,
              patch.centerX, patch.centerY, patch.centerZ,
              simTicks + patch.phaseOffset,
              canSeeSky, false,
              FLUID_SAMPLE
            );
            windX = FLUID_SAMPLE.x;
            windY = FLUID_SAMPLE.y;
            windZ = FLUID_SAMPLE.z;
          } else {
            windX = chunkWindX;
            windY = chunkWindY;
            windZ = chunkWindZ;
          }

          float gustPulse = 0.65f + 0.35f * Mth.sin(simTicks * 0.09f + patch.phaseOffset);
          float swayX = Mth.clamp(windX * 0.85f * gustPulse, -0.075f, 0.075f);
          float swayY = Mth.clamp(windY * 0.45f * gustPulse, -0.032f, 0.032f);
          float swayZ = Mth.clamp(windZ * 0.85f * gustPulse, -0.075f, 0.075f);

          if (!anyRendered) {
            anyRendered = true;
            vc = bufferSource.getBuffer(RenderType.cutoutMipped());
          }

          float brushBound = 4.5f + patch.boundingRadius;
          boolean checkBrush = hasWake && (patchDistSq < brushBound * brushBound);
          float localPlayerX = 0.0f;
          float localPlayerY = 0.0f;
          float localPlayerZ = 0.0f;
          if (checkBrush) {
            localPlayerX = (float) (pX - patch.originX);
            localPlayerY = (float) (pBodyY - patch.originY);
            localPlayerZ = (float) (pZ - patch.originZ);
          }

          poseStack.pushPose();
          poseStack.translate(
            (patch.originX - camPos.x) + swayX,
            (patch.originY - camPos.y) + swayY,
            (patch.originZ - camPos.z) + swayZ
          );
          Matrix4f mat = poseStack.last().pose();

          emitPatchQuads(vc, mat, patch.fullMesh, checkBrush, localPlayerX, localPlayerY, localPlayerZ, pVx, pVz, pSpeed, wakeMult);
          poseStack.popPose();
        }
      }
    }

    if (anyRendered && bufferSource instanceof MultiBufferSource.BufferSource bs) {
      bs.endBatch(RenderType.cutoutMipped());
    }
  }


  private static void updateActivePatchesAndSuppressedSet(
    int centerChunkX, int centerChunkZ, int chunkRadius,
    double camX, double camY, double camZ,
    float swayRadius
  ) {
    LongOpenHashSet nextSuppressed = new LongOpenHashSet(512);
    LongOpenHashSet nextSections = new LongOpenHashSet(32);

    float swayRadiusSq = swayRadius * swayRadius;
    float keepRadius = swayRadius + 3.0f;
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
              long packed = blocks[i];
              nextSuppressed.add(packed);
              nextSections.add(SectionPos.blockToSection(packed));
            }
          }
        }
      }
    }

    LongSet prevSuppressed = suppressedLeafBlocks;
    if (!nextSuppressed.equals(prevSuppressed)) {
      suppressedLeafBlocks = nextSuppressed;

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

  private static void emitPatchQuads(
    VertexConsumer vc,
    Matrix4f mat,
    QuadBuffers mesh,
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
    byte[] norms = mesh.normals;

    final float brushRadius = 4.2f;
    final float brushRadiusSq = brushRadius * brushRadius;
    final float pushStrength = (0.28f + Math.min(0.24f, pSpeed * 0.60f)) * wakeMult;

    int quadCount = cols.length;
    for (int q = 0; q < quadCount; q++) {
      int pBase = q * 12;
      int uvBase = q * 8;
      int nBase = q * 3;

      float offX = 0.0f;
      float offY = 0.0f;
      float offZ = 0.0f;

      if (checkLocalBrush) {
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

          offX = (dx * invDist) * (pushStrength * falloff) + pVx * (0.35f * falloff);
          offY = (dy * invDist) * (pushStrength * 0.55f * falloff) + (0.04f * falloff * wakeMult);
          offZ = (dz * invDist) * (pushStrength * falloff) + pVz * (0.35f * falloff);
        }
      }

      int argb = cols[q];
      int r = (argb >> 16) & 0xFF;
      int g = (argb >> 8) & 0xFF;
      int b = argb & 0xFF;
      int light = lights[q];

      float nx = norms[nBase] / 127.0f;
      float ny = norms[nBase + 1] / 127.0f;
      float nz = norms[nBase + 2] / 127.0f;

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
    boolean[] visited = new boolean[totalCells];

    for (int wy = minY; wy <= maxY; wy++) {
      int yOff = (wy - minY) << 8;
      for (int lz = 0; lz < 16; lz++) {
        int wz = baseZ + lz;
        int zOff = yOff | (lz << 4);
        for (int lx = 0; lx < 16; lx++) {
          cursor.set(baseX + lx, wy, wz);
          if (level.getBlockState(cursor).is(BlockTags.LEAVES)) {
            isLeaf[zOff | lx] = true;
          }
        }
      }
    }

    List patches = new ArrayList();
    ArrayDeque queue = new ArrayDeque();
    Direction[] dirs = Direction.values();
    BlockPos.MutableBlockPos neighborPos = new BlockPos.MutableBlockPos();

    for (int startIdx = 0; startIdx < totalCells; startIdx++) {
      if (!isLeaf[startIdx] || visited[startIdx]) continue;

      List patchBlocks = new ArrayList();
      visited[startIdx] = true;
      queue.add(startIdx);

      double sumX = 0.0;
      double sumY = 0.0;
      double sumZ = 0.0;

      while (!queue.isEmpty()) {
        int curr = (Integer) queue.poll();
        patchBlocks.add(curr);

        int lx = curr & 0xF;
        int lz = (curr >> 4) & 0xF;
        int ly = curr >> 8;

        sumX += baseX + lx + 0.5;
        sumY += minY + ly + 0.5;
        sumZ += baseZ + lz + 0.5;

        for (Direction d : dirs) {
          int nlx = lx + d.getStepX();
          int nly = ly + d.getStepY();
          int nlz = lz + d.getStepZ();
          if (nlx < 0 || nlx >= 16 || nlz < 0 || nlz >= 16 || nly < 0 || nly >= heightSpan) continue;
          int nIdx = (nly << 8) | (nlz << 4) | nlx;
          if (isLeaf[nIdx] && !visited[nIdx]) {
            visited[nIdx] = true;
            queue.add(nIdx);
          }
        }
      }

      if (patchBlocks.isEmpty()) continue;

      float centerX = (float) (sumX / patchBlocks.size());
      float centerY = (float) (sumY / patchBlocks.size());
      float centerZ = (float) (sumZ / patchBlocks.size());

      int originX = Mth.floor(centerX);
      int originY = Mth.floor(centerY);
      int originZ = Mth.floor(centerZ);

      long[] packedArr = new long[patchBlocks.size()];
      float maxR = 1.5f;

      List fullCoords = new ArrayList();
      List fullUvs = new ArrayList();
      List fullCols = new ArrayList();
      List fullLights = new ArrayList();
      List fullNorms = new ArrayList();

      for (int p = 0; p < patchBlocks.size(); p++) {
        int idx = (Integer) patchBlocks.get(p);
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
        if (rawTint == -1) {
          rawTint = 0xFFFFFF;
        }
        int tintR = (rawTint >> 16) & 0xFF;
        int tintG = (rawTint >> 8) & 0xFF;
        int tintB = rawTint & 0xFF;

        float bx0 = (wx - originX);
        float by0 = (wy - originY);
        float bz0 = (wz - originZ);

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

          byte[] norm = new byte[] {
            (byte) (dir.getStepX() * 127),
            (byte) (dir.getStepY() * 127),
            (byte) (dir.getStepZ() * 127)
          };
          float[] uv = new float[] { sprite.getU0(), sprite.getV0(), sprite.getU0(), sprite.getV1(), sprite.getU1(), sprite.getV1(), sprite.getU1(), sprite.getV0() };
          float[] coords = buildFaceCoords(bx0, by0, bz0, dir);

          fullCoords.add(coords);
          fullUvs.add(uv);
          fullCols.add(shadedArgb);
          fullLights.add(light);
          fullNorms.add(norm);
        }
      }

      if (fullCols.isEmpty()) continue;

      long hash = (originX * 73428767L) ^ (originY * 19349663L) ^ (originZ * 83492791L);
      float phaseOffset = ((hash & 0xFF) / 255.0f) * 40.0f;

      patches.add(new LeafPatchMesh(
        originX, originY, originZ,
        centerX, centerY, centerZ,
        maxR, phaseOffset,
        packedArr,
        packBuffers(fullCoords, fullUvs, fullCols, fullLights, fullNorms)
      ));
    }

    if (patches.isEmpty()) {
      return EMPTY_PATCHES;
    }

    LeafPatchMesh[] arr = new LeafPatchMesh[patches.size()];
    for (int i = 0; i < patches.size(); i++) {
      arr[i] = (LeafPatchMesh) patches.get(i);
    }
    return arr;
  }

  private static QuadBuffers packBuffers(List coords, List uvs, List cols, List lights, List norms) {
    int qCount = cols.size();
    float[] posArr = new float[qCount * 12];
    float[] uvArr = new float[qCount * 8];
    int[] colArr = new int[qCount];
    int[] lightArr = new int[qCount];
    byte[] normArr = new byte[qCount * 3];
    for (int q = 0; q < qCount; q++) {
      System.arraycopy((float[]) coords.get(q), 0, posArr, q * 12, 12);
      System.arraycopy((float[]) uvs.get(q), 0, uvArr, q * 8, 8);
      colArr[q] = (Integer) cols.get(q);
      lightArr[q] = (Integer) lights.get(q);
      System.arraycopy((byte[]) norms.get(q), 0, normArr, q * 3, 3);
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
  private record QuadBuffers(
    float[] positions,
    float[] uvs,
    int[] colors,
    int[] lights,
    byte[] normals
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
    final QuadBuffers fullMesh;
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
      this.fullMesh = fullMesh;
    }
  }
  private record CachedChunkPatches(LeafPatchMesh[] patches) {}
}
