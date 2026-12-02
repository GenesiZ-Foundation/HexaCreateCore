package com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries;

import com.genesiz.hexacreatecore.threedified.shaders.dictionaries.ShaderDictionary;
import net.minecraft.util.Mth;

public final class SkyConstellationStarDictionary implements VolumetricDictionary {

  private final int coreRgb;
  private final int armRgb;
  private final float phaseSeed;
  private final float alphaMult;

  public SkyConstellationStarDictionary(int baseRgb, float phaseSeed, float alphaMult) {
    int clean = baseRgb & 0x00FFFFFF;
    this.armRgb = ShaderDictionary.lerpArgb(0xFF000000 | clean, 0xFFFFFFFF, 0.34f) & 0x00FFFFFF;
    this.coreRgb = ShaderDictionary.lerpArgb(0xFF000000 | clean, 0xFFFFFFFF, 0.85f) & 0x00FFFFFF;
    this.phaseSeed = phaseSeed;
    this.alphaMult = Mth.clamp(alphaMult, 0.0f, 1.0f);
  }

  @Override
  public int sampleShellArgb(float radialT, float branchT, float normZ, float shellT, float timeSeconds) {
    if (alphaMult <= 0.005f) return armRgb;

    float rT = Mth.clamp(radialT, 0.0f, 1.0f);
    float sT = Mth.clamp(shellT, 0.0f, 1.0f);
    float twinkle = 0.86f + 0.14f * Mth.sin(timeSeconds * 3.2f + phaseSeed * Mth.TWO_PI);

    float hotMix = Mth.clamp((1.0f - rT * 0.60f) * (1.0f - sT * 0.72f), 0.0f, 1.0f);
    int rgb = ShaderDictionary.lerpArgb(0xFF000000 | armRgb, 0xFF000000 | coreRgb, hotMix) & 0x00FFFFFF;

    float branchFalloff = 1.0f - rT * 0.30f;
    float shellAlpha = (sT <= 0.01f)
      ? (250.0f * branchFalloff)
      : (82.0f * (1.0f - sT * 0.50f) * (1.0f - rT * 0.40f));

    int alpha = Mth.clamp(Math.round(shellAlpha * twinkle * alphaMult), 0, 255);
    return (alpha << 24) | rgb;
  }
}
