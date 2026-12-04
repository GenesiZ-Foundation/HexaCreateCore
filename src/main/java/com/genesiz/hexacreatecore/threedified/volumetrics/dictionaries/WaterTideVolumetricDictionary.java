package com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.Mth;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Optional;

public final class WaterTideVolumetricDictionary implements VolumetricDictionary {

  public static final WaterTideVolumetricDictionary INSTANCE = new WaterTideVolumetricDictionary();

  private static final ResourceLocation WATER_STILL_TEX = ResourceLocation.withDefaultNamespace("textures/block/water_still.png");
  private static Field lightPixelsField;
  private static boolean lightFieldChecked;

  private final int[] lightmapLut = new int[256];
  private int lightingEpoch = 1;
  private int frameThrottle = 0;
  private int lastCornerKey = 0;

  private int texMulR = 107, texMulG = 115, texMulB = 128, texAlpha = 184;
  private boolean texSampled = false;

  private WaterTideVolumetricDictionary() {
    Arrays.fill(lightmapLut, 0x00FFFFFF);
  }

  public int getLightingEpoch() { return lightingEpoch; }

  public void invalidateSample() {
    texSampled = false;
    frameThrottle = 0;
    lastCornerKey = 0;
    lightingEpoch++;
  }

  public void updateFrameLighting(ClientLevel level, float partialTick) {
    if ((frameThrottle++ & 15) != 0) return;
    if (!texSampled) sampleWaterTexture();

    try {
      Minecraft mc = Minecraft.getInstance();
      LightTexture lt = (mc != null && mc.gameRenderer != null) ? mc.gameRenderer.lightTexture() : null;
      if (lt == null) return;

      if (!lightFieldChecked) {
        lightFieldChecked = true;
        for (Field f : LightTexture.class.getDeclaredFields()) {
          if (f.getType() == NativeImage.class) {
            f.setAccessible(true);
            lightPixelsField = f;
            break;
          }
        }
      }
      if (lightPixelsField == null) return;

      NativeImage img = (NativeImage) lightPixelsField.get(lt);
      if (img == null || img.getWidth() < 16 || img.getHeight() < 16) return;

      int pSky = img.getPixelRGBA(0, 15);
      int pBlk = img.getPixelRGBA(15, 0);
      int key = (((pSky & 0xFC) << 16) | (((pSky >>> 8) & 0xFC) << 8) | ((pSky >>> 16) & 0xFC)) ^ (pBlk & 0xFCFCFC);
      if (key == lastCornerKey) return;
      lastCornerKey = key;
      lightingEpoch++;

      for (int skyL = 0; skyL < 16; skyL++) {
        int row = skyL << 4;
        for (int blockL = 0; blockL < 16; blockL++) {
          int abgr = img.getPixelRGBA(blockL, skyL);
          lightmapLut[row | blockL] = ((abgr & 0xFF) << 16) | (abgr & 0x0000FF00) | ((abgr >>> 16) & 0xFF);
        }
      }
    } catch (Throwable ignored) {}
  }

  private void sampleWaterTexture() {
    texSampled = true;
    try {
      Minecraft mc = Minecraft.getInstance();
      Optional<Resource> res = (mc != null && mc.getResourceManager() != null)
        ? mc.getResourceManager().getResource(WATER_STILL_TEX) : Optional.empty();
      if (res.isEmpty()) return;
      try (InputStream in = res.get().open(); NativeImage img = NativeImage.read(in)) {
        int w = img.getWidth(), h = Math.min(img.getHeight(), w);
        long sumR = 0, sumG = 0, sumB = 0, sumA = 0;
        int count = 0;
        for (int y = 0; y < h; y++) {
          for (int x = 0; x < w; x++) {
            int abgr = img.getPixelRGBA(x, y);
            int a = (abgr >>> 24) & 0xFF;
            if (a == 0) continue;
            sumR += (abgr & 0xFF);
            sumG += ((abgr >>> 8) & 0xFF);
            sumB += ((abgr >>> 16) & 0xFF);
            sumA += a;
            count++;
          }
        }
        if (count > 0) {
          texMulR = (int) (sumR / count);
          texMulG = (int) (sumG / count);
          texMulB = (int) (sumB / count);
          texAlpha = Mth.clamp((int) (sumA / count), 145, 215);
        }
      }
    } catch (Throwable ignored) {}
  }

  public float sampleSwellHeight(float wx, float wz, float timeSeconds) {
    return 0.0f;
  }

  /** Wakes-accurate sigmoid wave energy mapping: negative = darker trough, positive = aerated white foam */
  public static float fastSigmoid(float x) {
    float ax = 0.1f * x;
    if (ax > 6.0f) return 1.0f;
    if (ax < -6.0f) return 0.0f;
    return 1.0f / (1.0f + (float) Math.exp(-ax));
  }

  public int sampleVoxelColorFast(int biomeRgb, int packedLight, int scale256, int foam256, int alpha) {
    int lmRgb = lightmapLut[(((packedLight >>> 20) & 0xF) << 4) | ((packedLight >>> 4) & 0xF)];
    int lmR = (lmRgb >> 16) & 0xFF;
    int lmG = (lmRgb >> 8) & 0xFF;
    int lmB = lmRgb & 0xFF;

    int r = Math.min(255, ((((biomeRgb >> 16) & 0xFF) * texMulR * lmR) >> 16) * scale256 >> 8);
    int g = Math.min(255, ((((biomeRgb >> 8) & 0xFF) * texMulG * lmG) >> 16) * scale256 >> 8);
    int b = Math.min(255, (((biomeRgb & 0xFF) * texMulB * lmB) >> 16) * scale256 >> 8);

    if (foam256 > 0) {
      int inv = 256 - foam256;
      r = Math.min(255, (r * inv + ((238 * lmR) >> 8) * foam256) >> 8);
      g = Math.min(255, (g * inv + ((248 * lmG) >> 8) * foam256) >> 8);
      b = Math.min(255, (b * inv + ((255 * lmB) >> 8) * foam256) >> 8);
    }
    return (alpha << 24) | (r << 16) | (g << 8) | b;
  }

  /** Multiplies a wake tint color (cyan/aqua/white) by the live LightTexture LUT */
  public int sampleLitTintFast(int tintRgb, int packedLight, int alpha) {
    int lmRgb = lightmapLut[(((packedLight >>> 20) & 0xF) << 4) | ((packedLight >>> 4) & 0xF)];
    int lmR = (lmRgb >> 16) & 0xFF;
    int lmG = (lmRgb >> 8) & 0xFF;
    int lmB = lmRgb & 0xFF;

    int r = (((tintRgb >> 16) & 0xFF) * lmR) >> 8;
    int g = (((tintRgb >> 8) & 0xFF) * lmG) >> 8;
    int b = ((tintRgb & 0xFF) * lmB) >> 8;
    return (alpha << 24) | (r << 16) | (g << 8) | b;
  }

  /** Blends biome water color (biomeRgb * water_still) with a foam/ripple highlight (highlight256 in 0..256) */
  public int sampleBiomeWakeTintFast(int biomeRgb, int packedLight, int highlightRgb, int highlight256, int alpha) {
    int lmRgb = lightmapLut[(((packedLight >>> 20) & 0xF) << 4) | ((packedLight >>> 4) & 0xF)];
    int lmR = (lmRgb >> 16) & 0xFF;
    int lmG = (lmRgb >> 8) & 0xFF;
    int lmB = lmRgb & 0xFF;

    int waterR = (((biomeRgb >> 16) & 0xFF) * texMulR) >> 8;
    int waterG = (((biomeRgb >> 8) & 0xFF) * texMulG) >> 8;
    int waterB = ((biomeRgb & 0xFF) * texMulB) >> 8;

    int hiR = (highlightRgb >> 16) & 0xFF;
    int hiG = (highlightRgb >> 8) & 0xFF;
    int hiB = highlightRgb & 0xFF;

    int inv = 256 - highlight256;
    int mixR = (waterR * inv + hiR * highlight256) >> 8;
    int mixG = (waterG * inv + hiG * highlight256) >> 8;
    int mixB = (waterB * inv + hiB * highlight256) >> 8;

    int r = Math.min(255, (mixR * lmR) >> 8);
    int g = Math.min(255, (mixG * lmG) >> 8);
    int b = Math.min(255, (mixB * lmB) >> 8);
    return (alpha << 24) | (r << 16) | (g << 8) | b;
  }



  @Override
  public int sampleShellArgb(float worldX, float shoreState, float worldZ, float shellT, float timeSeconds) {
    return sampleVoxelColorFast(0x3F76E4, 0x00F000F0, 256, 0, texAlpha);
  }
}
