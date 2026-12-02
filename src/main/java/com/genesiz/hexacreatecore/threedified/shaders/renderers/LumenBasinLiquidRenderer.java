package com.genesiz.hexacreatecore.threedified.shaders.renderers;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.shaders.dictionaries.ShaderDictionary;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

public final class LumenBasinLiquidRenderer {

  private static final ResourceLocation WATER_STILL_TEX = ResourceLocation.withDefaultNamespace("block/water_still");
  private static final int FULLBRIGHT = 15728880;
  private static final int MAX_GRID = 4;
  private static final int STRIDE = MAX_GRID + 1;

  private static final float[] GRID_Y = new float[STRIDE * STRIDE];
  private static final int[] GRID_COL = new int[STRIDE * STRIDE];
  private static final float[] GRID_U = new float[STRIDE];
  private static final float[] GRID_V = new float[STRIDE];

  private static TextureAtlasSprite cachedWaterSprite = null;

  private LumenBasinLiquidRenderer() {}

  public static void render(
    VertexConsumer vc, Matrix4f mat,
    float minXZ, float maxXZ, float yBot, float yTop,
    float worldSeedX, float worldSeedZ,
    float timeSeconds, ShaderDictionary dictionary
  ) {
    render(vc, mat, minXZ, maxXZ, yBot, yTop, worldSeedX, worldSeedZ, timeSeconds, dictionary, 4, true);
  }

  public static void render(
    VertexConsumer vc, Matrix4f mat,
    float minXZ, float maxXZ, float yBot, float yTop,
    float worldSeedX, float worldSeedZ,
    float timeSeconds, ShaderDictionary dictionary,
    int lodGrid, boolean drawTop
  ) {
    TextureAtlasSprite sprite = cachedWaterSprite;
    if (sprite == null) {
      @SuppressWarnings("deprecation")
      TextureAtlasSprite fetched = Minecraft.getInstance()
        .getTextureAtlas(TextureAtlas.LOCATION_BLOCKS)
        .apply(WATER_STILL_TEX);
      cachedWaterSprite = fetched;
      sprite = fetched;
    }
    float u0 = sprite.getU0();
    float v0 = sprite.getV0();
    float u1 = sprite.getU1();
    float v1 = sprite.getV1();

    if (drawTop) {
      int grid = Mth.clamp(lodGrid, 1, MAX_GRID);
      int count = grid + 1;
      float invGrid = 1.0f / grid;
      float spanXZ = maxXZ - minXZ;
      float scrollU = ((timeSeconds * 0.08f) % 1.0f + 1.0f) % 1.0f;
      float scrollV = ((timeSeconds * 0.055f) % 1.0f + 1.0f) % 1.0f;
      float uSpan = (u1 - u0) * 0.6f;
      float vSpan = (v1 - v0) * 0.6f;

      for (int i = 0; i < count; i++) {
        float f = i * invGrid;
        GRID_U[i] = u0 + ((f * 0.5f + scrollU * 0.5f) % 1.0f) * uSpan;
        GRID_V[i] = v0 + ((f * 0.5f + scrollV * 0.5f) % 1.0f) * vSpan;
      }

      for (int gz = 0; gz < count; gz++) {
        float lz = minXZ + (gz * invGrid) * spanXZ;
        int row = gz * STRIDE;
        for (int gx = 0; gx < count; gx++) {
          float lx = minXZ + (gx * invGrid) * spanXZ;
          int idx = row + gx;
          GRID_Y[idx] = sampleRippleY(yTop, worldSeedX + lx, worldSeedZ + lz, timeSeconds);
          GRID_COL[idx] = sampleCell(dictionary, lx, lz, timeSeconds);
        }
      }

      for (int gz = 0; gz < grid; gz++) {
        float zA = minXZ + (gz * invGrid) * spanXZ;
        float zB = minXZ + ((gz + 1) * invGrid) * spanXZ;
        float tvA = GRID_V[gz];
        float tvB = GRID_V[gz + 1];
        int r0 = gz * STRIDE;
        int r1 = (gz + 1) * STRIDE;

        for (int gx = 0; gx < grid; gx++) {
          float xA = minXZ + (gx * invGrid) * spanXZ;
          float xB = minXZ + ((gx + 1) * invGrid) * spanXZ;
          float tuA = GRID_U[gx];
          float tuB = GRID_U[gx + 1];
          int i00 = r0 + gx;
          int i10 = i00 + 1;
          int i01 = r1 + gx;
          int i11 = i01 + 1;

          RawGeometry.texturedVertex(vc, mat, xB, GRID_Y[i11], zB, tuB, tvB, GRID_COL[i11], FULLBRIGHT);
          RawGeometry.texturedVertex(vc, mat, xA, GRID_Y[i01], zB, tuA, tvB, GRID_COL[i01], FULLBRIGHT);
          RawGeometry.texturedVertex(vc, mat, xA, GRID_Y[i00], zA, tuA, tvA, GRID_COL[i00], FULLBRIGHT);
          RawGeometry.texturedVertex(vc, mat, xB, GRID_Y[i10], zA, tuB, tvA, GRID_COL[i10], FULLBRIGHT);
        }
      }
    }

    int sideTop = dictionary.sampleArgb(0.5f, 0.5f, 0.0, 0.2f, timeSeconds);
    int sideBot = (210 << 24) | (sideTop & 0x00FFFFFF);
    emitWall(vc, mat, minXZ, maxXZ, minXZ, minXZ, yTop, yBot, u0, v0, u1, v1, sideTop, sideBot);
    emitWall(vc, mat, maxXZ, minXZ, maxXZ, maxXZ, yTop, yBot, u0, v0, u1, v1, sideTop, sideBot);
    emitWall(vc, mat, minXZ, minXZ, maxXZ, minXZ, yTop, yBot, u0, v0, u1, v1, sideTop, sideBot);
    emitWall(vc, mat, maxXZ, maxXZ, minXZ, maxXZ, yTop, yBot, u0, v0, u1, v1, sideTop, sideBot);
  }

  private static float sampleRippleY(float baseY, float wx, float wz, float t) {
    return baseY
      + Mth.sin((wx + wz) * 10.5f - t * 3.4f) * 0.008f
      + Mth.cos((wx - wz) * 14.0f + t * 2.8f) * 0.005f;
  }

  private static int sampleCell(ShaderDictionary dict, float lx, float lz, float t) {
    float dx = lx - 0.5f;
    float dz = lz - 0.5f;
    double angle = Mth.atan2(dz, dx);
    float radialT = Mth.clamp(Mth.sqrt(dx * dx + dz * dz) * 3.2f, 0.0f, 1.0f);
    return dict.sampleArgb(lx, lz, angle, radialT, t);
  }

  private static void emitWall(
    VertexConsumer vc, Matrix4f mat,
    float x0, float x1, float z0, float z1, float yTop, float yBot,
    float u0, float v0, float u1, float v1, int topCol, int botCol
  ) {
    RawGeometry.texturedVertex(vc, mat, x0, yTop, z0, u0, v0, topCol, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, mat, x1, yTop, z1, u1, v0, topCol, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, mat, x1, yBot, z1, u1, v1, botCol, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, mat, x0, yBot, z0, u0, v1, botCol, FULLBRIGHT);
  }
}
