package com.genesiz.hexacreatecore.threedified.shaders.dictionaries;

import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;

public final class WaterTideShaderDictionary implements ShaderDictionary {

  public static final WaterTideShaderDictionary INSTANCE = new WaterTideShaderDictionary();

  private static final int SHALLOW_TURQUOISE = FastColor.ARGB32.color(0, 0x3A, 0xB8, 0xD4);
  private static final int DEEP_TIDAL_BLUE   = FastColor.ARGB32.color(0, 0x1E, 0x72, 0xB8);
  private static final int SEA_FOAM_CREST    = FastColor.ARGB32.color(0, 0xD6, 0xF4, 0xFF);
  private static final int WET_SHORE_TINT    = FastColor.ARGB32.color(0, 0x1A, 0x28, 0x34);

  private WaterTideShaderDictionary() {}

  @Override
  public int sampleArgb(float localX, float localY, double angleRad, float radialT, float timeSeconds) {
    float cosW = Mth.cos((float) angleRad);
    float sinW = Mth.sin((float) angleRad);

    float onshore = localX * cosW + localY * sinW;
    float alongShore = -localX * sinW + localY * cosW;

    float swell1 = Mth.sin(onshore * 0.42f - timeSeconds * 2.10f + Mth.sin(alongShore * 0.22f) * 1.1f);
    float swell2 = Mth.cos(onshore * 0.85f + alongShore * 0.48f - timeSeconds * 3.05f);
    float wave = swell1 * 0.68f + swell2 * 0.32f;

    // Exposed wet tide-line left behind as the tide recedes
    if (radialT > 0.82f) {
      float wetFactor = Mth.clamp((radialT - 0.82f) / 0.18f, 0.0f, 1.0f);
      int wetAlpha = Math.round(54.0f * wetFactor);
      return (WET_SHORE_TINT & 0x00FFFFFF) | (wetAlpha << 24);
    }

    float shoreProximity = Mth.clamp(radialT / 0.78f, 0.0f, 1.0f);
    float foamTrigger = Mth.clamp((wave + 0.15f) * 0.75f + shoreProximity * 0.55f - 0.32f, 0.0f, 1.0f);
    float foam = foamTrigger * foamTrigger * (3.0f - 2.0f * foamTrigger);

    int waterRgb = ShaderDictionary.lerpArgb(DEEP_TIDAL_BLUE, SHALLOW_TURQUOISE, Mth.clamp(0.45f + wave * 0.35f + shoreProximity * 0.35f, 0.0f, 1.0f));
    int finalRgb = ShaderDictionary.lerpArgb(waterRgb, SEA_FOAM_CREST, foam * 0.72f);

    float baseAlpha = Mth.lerp(shoreProximity, 55.0f, 88.0f);
    int alpha = Math.round(Mth.clamp(baseAlpha + foam * 55.0f, 0.0f, 150.0f));
    return (finalRgb & 0x00FFFFFF) | (alpha << 24);
  }
}
