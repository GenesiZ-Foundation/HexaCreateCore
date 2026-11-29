package com.genesiz.hexacreatecore.threedified.shaders.hooks;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.shaders.dictionaries.GrassWindShaderDictionary;
import com.genesiz.hexacreatecore.threedified.shaders.dictionaries.ShaderDictionary;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

public final class GrassWindSurfaceHook {

  private static final int CHUNK_SIZE = 16;
  private static final float MAX_DIST = 44.0f;
  private static final float MAX_DIST_SQ = MAX_DIST * MAX_DIST;
  private static final double WIND_ANGLE = 0.58; // Matches Overworld prevailing wind direction

  private static final Map<Long, CachedGrassChunk> CHUNKS = new HashMap<>(128);
  private static ClientLevel cachedLevel = null;

  private GrassWindSurfaceHook() {}

  public static void clear() {
    CHUNKS.clear();
    cachedLevel = null;
  }

  public static void render(
    PoseStack poseStack,
    MultiBufferSource bufferSource,
    ClientLevel level,
    Camera camera,
    float timeSeconds
  ) {
    if (level != cachedLevel) {
      CHUNKS.clear();
      cachedLevel = level;
    }
    if (CHUNKS.size() > 256) {
      CHUNKS.clear();
    }

    // Speed up wind ripples slightly during rain/storms
    float windTime = timeSeconds;
    if (level.isRaining()) windTime *= 1.35f;
    if (level.isThundering()) windTime *= 1.25f;

    Vec3 camPos = camera.getPosition();
    int centerChunkX = Mth.floor(camPos.x) >> 4;
    int centerChunkZ = Mth.floor(camPos.z) >> 4;
    int chunkRadius = Mth.ceil(MAX_DIST / CHUNK_SIZE);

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
    ShaderDictionary dict = GrassWindShaderDictionary.INSTANCE;

    for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
      int cz = centerChunkZ + dz;
      float chunkRelZ = (cz * CHUNK_SIZE + 8.0f) - (float) camPos.z;

      for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
        int cx = centerChunkX + dx;
        float chunkRelX = (cx * CHUNK_SIZE + 8.0f) - (float) camPos.x;

        float chunkDistSq = chunkRelX * chunkRelX + chunkRelZ * chunkRelZ;
        if (chunkDistSq > (MAX_DIST + 12.0f) * (MAX_DIST + 12.0f)) continue;

        if (checkCone && chunkDistSq > 324.0f) {
          float dot = chunkRelX * fwdX + chunkRelZ * fwdZ;
          if (dot < 0.0f && (dot * dot) > (0.28f * chunkDistSq)) continue;
        }

        long key = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
        CachedGrassChunk chunk = CHUNKS.get(key);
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

        int baseWorldX = cx << 4;
        int baseWorldZ = cz << 4;
        short[] packed = chunk.packedBlocks;

        for (int i = 0; i < chunk.count; i++) {
          int entry = packed[i] & 0xFFFF;
          int lx = entry & 0xF;
          int lz = (entry >> 4) & 0xF;
          int wy = chunk.minY + ((entry >> 8) & 0xFF);

          int wx = baseWorldX + lx;
          int wz = baseWorldZ + lz;

          float x0 = (float) (wx - camPos.x);
          float z0 = (float) (wz - camPos.z);
          float dSq = x0 * x0 + z0 * z0;
          if (dSq >= MAX_DIST_SQ) continue;

          float yTop = (float) ((wy + 1) - camPos.y) + 0.008f;
          if (Math.abs(yTop) > 28.0f) continue;

          float radialT = Mth.sqrt(dSq) / MAX_DIST;
          int col = dict.sampleArgb(wx + 0.5f, wz + 0.5f, WIND_ANGLE, radialT, windTime);
          int halfAlpha = (col >>> 25);
          if (halfAlpha == 0) continue;
          col = (col & 0x00FFFFFF) | (halfAlpha << 24);

          float x1 = x0 + 1.0f;
          float z1 = z0 + 1.0f;

          RawGeometry.vertex(vc, mat, x1, yTop, z1, col);
          RawGeometry.vertex(vc, mat, x0, yTop, z1, col);
          RawGeometry.vertex(vc, mat, x0, yTop, z0, col);
          RawGeometry.vertex(vc, mat, x1, yTop, z0, col);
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

  private static CachedGrassChunk buildChunk(ClientLevel level, int cx, int cz) {
    int baseX = cx << 4;
    int baseZ = cz << 4;
    int[] tempY = new int[256];
    int minY = Integer.MAX_VALUE;
    int maxY = Integer.MIN_VALUE;
    int validCount = 0;

    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

    for (int lz = 0; lz < 16; lz++) {
      int wz = baseZ + lz;
      for (int lx = 0; lx < 16; lx++) {
        int wx = baseX + lx;
        int topY = level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz);
        cursor.set(wx, topY - 1, wz);

        int foundY = Integer.MIN_VALUE;
        int steps = 0;
        while (steps < 5 && cursor.getY() > level.getMinBuildHeight()) {
          BlockState state = level.getBlockState(cursor);
          if (state.is(Blocks.GRASS_BLOCK)) {
            foundY = cursor.getY();
            break;
          }
          if (state.isSolidRender(level, cursor) || !state.getFluidState().isEmpty()) {
            break;
          }
          cursor.move(0, -1, 0);
          steps++;
        }

        int idx = (lz << 4) | lx;
        tempY[idx] = foundY;
        if (foundY != Integer.MIN_VALUE) {
          if (foundY < minY) minY = foundY;
          if (foundY > maxY) maxY = foundY;
          validCount++;
        }
      }
    }

    if (validCount == 0 || (maxY - minY) > 255) {
      return CachedGrassChunk.EMPTY;
    }

    short[] packed = new short[validCount];
    int ptr = 0;
    for (int lz = 0; lz < 16; lz++) {
      for (int lx = 0; lx < 16; lx++) {
        int y = tempY[(lz << 4) | lx];
        if (y != Integer.MIN_VALUE) {
          int dy = y - minY;
          packed[ptr++] = (short) (lx | (lz << 4) | (dy << 8));
        }
      }
    }

    return new CachedGrassChunk(minY, validCount, packed);
  }

  private static final class CachedGrassChunk {
    static final CachedGrassChunk EMPTY = new CachedGrassChunk(0, 0, new short[0]);

    final int minY;
    final int count;
    final short[] packedBlocks;

    CachedGrassChunk(int minY, int count, short[] packedBlocks) {
      this.minY = minY;
      this.count = count;
      this.packedBlocks = packedBlocks;
    }
  }
}
