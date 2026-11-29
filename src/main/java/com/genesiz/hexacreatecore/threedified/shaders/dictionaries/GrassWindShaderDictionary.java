package com.genesiz.hexacreatecore.threedified.shaders.dictionaries;

import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;

public final class GrassWindShaderDictionary implements ShaderDictionary {

  public static final GrassWindShaderDictionary INSTANCE = new GrassWindShaderDictionary();

  // Soft sunlit meadow-gold highlight & fresh spring-emerald breeze tint
  private static final int BREEZE_EMERALD = FastColor.ARGB32.color(0, 0x8C, 0xF0, 0x7A);
  private static final int SUNLIT_CREST   = FastColor.ARGB32.color(0, 0xE8, 0xFF, 0x9C);

  private GrassWindShaderDictionary() {}

  /**
   * @param localX World-space X coordinate
   * @param localY World-space Z coordinate
   * @param angleRad Wind travel heading in radians
   * @param radialT Normalized distance fade [0 (close) .. 1 (outer edge)]
   * @param timeSeconds Elapsed wind animation time in seconds
   */
  @Override
  public int sampleArgb(float localX, float localY, double angleRad, float radialT, float timeSeconds) {
    float cosW = Mth.cos((float) angleRad);
    float sinW = Mth.sin((float) angleRad);

    // Project world (X, Z) onto the wind travel axis + cross-breeze axis
    float alongWind = localX * cosW + localY * sinW;
    float crossWind = -localX * sinW + localY * cosW;

    // Primary rolling wind gust band + secondary diagonal ripple
    float wave1 = Mth.sin(alongWind * 0.24f - timeSeconds * 2.15f + Mth.sin(crossWind * 0.11f) * 1.35f);
    float wave2 = Mth.cos(alongWind * 0.52f + crossWind * 0.34f - timeSeconds * 3.10f);
    float combined = wave1 * 0.68f + wave2 * 0.32f;

    // Shape into soft, sweeping wind crests (faint glow on the wave peak, transparent in the trough)
    float crest = Mth.clamp((combined + 0.15f) / 1.15f, 0.0f, 1.0f);
    crest = crest * crest * (3.0f - 2.0f * crest);

    float distFade = Mth.clamp(1.0f - radialT * radialT, 0.0f, 1.0f);
    int alpha = Math.round(42.0f * crest * distFade);
    if (alpha <= 1) return 0x00000000;

    int baseRgb = ShaderDictionary.lerpArgb(BREEZE_EMERALD, SUNLIT_CREST, crest);
    return (baseRgb & 0x00FFFFFF) | (alpha << 24);
  }
}
