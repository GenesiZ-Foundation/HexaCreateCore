package com.genesiz.hexacreatecore.threedified.shaders.dictionaries;

import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;

public final class WaterTideShaderDictionary implements ShaderDictionary {

  public static final WaterTideShaderDictionary INSTANCE = new WaterTideShaderDictionary();

  private static final int CREST_HIGHLIGHT = FastColor.ARGB32.color(0, 0xD8, 0xF4, 0xFF);
  private static final int WET_SHORE_TINT  = FastColor.ARGB32.color(0, 0x1A, 0x28, 0x34);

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
      int wetAlpha = Math.round(52.0f * wetFactor);
      return (WET_SHORE_TINT & 0x00FFFFFF) | (wetAlpha << 24);
    }

    float shoreProximity = Mth.clamp(radialT / 0.78f, 0.0f, 1.0f);
    float foamTrigger = Mth.clamp((wave + 0.12f) * 0.72f + shoreProximity * 0.52f - 0.36f, 0.0f, 1.0f);
    float foam = foamTrigger * foamTrigger * (3.0f - 2.0f * foamTrigger);

    // Pack foam intensity into alpha so WaterTideSurfaceHook blends gently over the exact biome color
    int foamAlpha = Math.round(Mth.clamp(foam * 145.0f, 0.0f, 165.0f));
    return (CREST_HIGHLIGHT & 0x00FFFFFF) | (foamAlpha << 24);
  }
}
