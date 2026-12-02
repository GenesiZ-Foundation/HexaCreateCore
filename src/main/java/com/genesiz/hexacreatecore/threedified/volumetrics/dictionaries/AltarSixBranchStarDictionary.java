package com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries;

import com.genesiz.hexacreatecore.threedified.shaders.dictionaries.ShaderDictionary;
import net.minecraft.util.Mth;

public final class AltarSixBranchStarDictionary implements VolumetricDictionary {

  private final int coreRgb;
  private final int armRgb;
  private final float phaseSeed;
  private final float alphaMult;

  public AltarSixBranchStarDictionary(int baseRgb, float phaseSeed) {
    this(baseRgb, phaseSeed, 1.0f);
  }

  public AltarSixBranchStarDictionary(int baseRgb, float phaseSeed, float alphaMult) {
    int clean = baseRgb & 0x00FFFFFF;
    this.armRgb = ShaderDictionary.lerpArgb(0xFF000000 | clean, 0xFFFFFFFF, 0.52f) & 0x00FFFFFF;
    this.coreRgb = ShaderDictionary.lerpArgb(0xFF000000 | clean, 0xFFFFFFFF, 0.88f) & 0x00FFFFFF;
    this.phaseSeed = phaseSeed;
    this.alphaMult = Mth.clamp(alphaMult, 0.0f, 1.0f);
  }

  @Override
  public int sampleShellArgb(float radialT, float branchT, float normZ, float shellT, float timeSeconds) {
    if (alphaMult <= 0.005f) return armRgb;

    float rT = Mth.clamp(radialT, 0.0f, 1.0f);
    float sT = Mth.clamp(shellT, 0.0f, 1.0f);
    float twinkle = 0.88f + 0.12f * Mth.sin(timeSeconds * 3.8f + phaseSeed * Mth.TWO_PI);

    float hotMix = Mth.clamp((1.0f - rT * 0.65f) * (1.0f - sT * 0.75f), 0.0f, 1.0f);
    int rgb = ShaderDictionary.lerpArgb(0xFF000000 | armRgb, 0xFF000000 | coreRgb, hotMix) & 0x00FFFFFF;

    float branchFalloff = 1.0f - rT * 0.36f;
    float shellAlpha = (sT <= 0.01f)
      ? (238.0f * branchFalloff)
      : (68.0f * (1.0f - sT * 0.55f) * (1.0f - rT * 0.45f));

    int alpha = Mth.clamp(Math.round(shellAlpha * twinkle * alphaMult), 0, 248);
    return (alpha << 24) | rgb;
  }
}
