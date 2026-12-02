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

  private LumenBasinLiquidRenderer() {}

  public static void render(
    VertexConsumer vc, Matrix4f mat,
    float minXZ, float maxXZ, float yBot, float yTop,
    float worldSeedX, float worldSeedZ,
    float timeSeconds, ShaderDictionary dictionary
  ) {
    @SuppressWarnings("deprecation")
    TextureAtlasSprite sprite = Minecraft.getInstance()
      .getTextureAtlas(TextureAtlas.LOCATION_BLOCKS)
      .apply(WATER_STILL_TEX);
    float u0 = sprite.getU0();
    float v0 = sprite.getV0();
    float u1 = sprite.getU1();
    float v1 = sprite.getV1();

    int grid = 6;
    float stepXZ = (maxXZ - minXZ) / grid;
    float scrollU = ((timeSeconds * 0.08f) % 1.0f + 1.0f) % 1.0f;
    float scrollV = ((timeSeconds * 0.055f) % 1.0f + 1.0f) % 1.0f;
    float uSpan = (u1 - u0) * 0.6f;
    float vSpan = (v1 - v0) * 0.6f;

    for (int gz = 0; gz < grid; gz++) {
      float zA = minXZ + gz * stepXZ;
      float zB = zA + stepXZ;
      float fzA = (float) gz / grid;
      float fzB = (float) (gz + 1) / grid;

      for (int gx = 0; gx < grid; gx++) {
        float xA = minXZ + gx * stepXZ;
        float xB = xA + stepXZ;
        float fxA = (float) gx / grid;
        float fxB = (float) (gx + 1) / grid;

        float y00 = sampleRippleY(yTop, worldSeedX + xA, worldSeedZ + zA, timeSeconds);
        float y10 = sampleRippleY(yTop, worldSeedX + xB, worldSeedZ + zA, timeSeconds);
        float y01 = sampleRippleY(yTop, worldSeedX + xA, worldSeedZ + zB, timeSeconds);
        float y11 = sampleRippleY(yTop, worldSeedX + xB, worldSeedZ + zB, timeSeconds);

        int c00 = sampleCell(dictionary, xA, zA, timeSeconds);
        int c10 = sampleCell(dictionary, xB, zA, timeSeconds);
        int c01 = sampleCell(dictionary, xA, zB, timeSeconds);
        int c11 = sampleCell(dictionary, xB, zB, timeSeconds);

        float tuA = u0 + ((fxA * 0.5f + scrollU * 0.5f) % 1.0f) * uSpan;
        float tuB = u0 + ((fxB * 0.5f + scrollU * 0.5f) % 1.0f) * uSpan;
        float tvA = v0 + ((fzA * 0.5f + scrollV * 0.5f) % 1.0f) * vSpan;
        float tvB = v0 + ((fzB * 0.5f + scrollV * 0.5f) % 1.0f) * vSpan;

        RawGeometry.texturedVertex(vc, mat, xB, y11, zB, tuB, tvB, c11, FULLBRIGHT);
        RawGeometry.texturedVertex(vc, mat, xA, y01, zB, tuA, tvB, c01, FULLBRIGHT);
        RawGeometry.texturedVertex(vc, mat, xA, y00, zA, tuA, tvA, c00, FULLBRIGHT);
        RawGeometry.texturedVertex(vc, mat, xB, y10, zA, tuB, tvA, c10, FULLBRIGHT);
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

