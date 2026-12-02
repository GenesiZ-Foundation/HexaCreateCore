package com.genesiz.hexacreatecore.threedified.shaders.dictionaries;

import net.minecraft.util.Mth;

public final class LumenLiquidDictionary implements ShaderDictionary {

  private final int lumenRgb;
  private final boolean prismatic;

  public LumenLiquidDictionary(int lumenRgb, boolean prismatic) {
    this.lumenRgb = lumenRgb & 0x00FFFFFF;
    this.prismatic = prismatic;
  }

  @Override
  public int sampleArgb(float localX, float localY, double angleRad, float radialT, float timeSeconds) {
    int base = prismatic
      ? Mth.hsvToRgb(((((float) angleRad) / Mth.TWO_PI) + 1.0f + timeSeconds * 0.22f) % 1.0f, 0.82f, 1.0f)
      : lumenRgb;

    // 3 overlapping directional caustic masks moving at distinct angles & speeds
    float m1 = 0.5f + 0.5f * Mth.sin((localX * 11.5f + localY * 6.2f) - timeSeconds * 3.1f);
    float m2 = 0.5f + 0.5f * Mth.cos((-localX * 8.4f + localY * 13.1f) + timeSeconds * 4.4f);
    float m3 = 0.5f + 0.5f * Mth.sin((localX * 15.8f - localY * 14.3f) - timeSeconds * 5.8f);

    // Constructive caustic web interference for bright starlight-infused shimmer
    float caustic = Mth.clamp((m1 * m2 * 1.45f) + (m3 * 0.38f), 0.0f, 1.0f);
    float highlight = Mth.clamp(0.22f + caustic * caustic * 0.74f, 0.0f, 0.96f);

    int brightColor = ShaderDictionary.lerpArgb(base, 0xFFFFFFFF, highlight);
    int alpha = Mth.clamp(Math.round(Mth.lerp(caustic, 212.0f, 250.0f)), 200, 252);
    return (alpha << 24) | (brightColor & 0x00FFFFFF);
  }
}
