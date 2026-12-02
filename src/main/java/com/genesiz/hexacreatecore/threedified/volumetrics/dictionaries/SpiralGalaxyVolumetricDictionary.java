package com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries;

import com.genesiz.hexacreatecore.threedified.shaders.dictionaries.ShaderDictionary;
import net.minecraft.util.Mth;

public final class SpiralGalaxyVolumetricDictionary implements VolumetricDictionary {

  private final int lumenRgb;
  private final int brightLumenRgb;
  private final int coreRgb;
  private final int armOuterRgb;
  private final boolean prismatic;
  private final int armCount;
  private final float alphaMult;

  public SpiralGalaxyVolumetricDictionary(int lumenRgb, boolean prismatic, int tier) {
    this(lumenRgb, prismatic, tier, 1.0f);
  }

  public SpiralGalaxyVolumetricDictionary(int lumenRgb, boolean prismatic, int tier, float alphaMult) {
    this.lumenRgb = lumenRgb & 0x00FFFFFF;
    this.prismatic = prismatic;
    this.armCount = (tier >= 3) ? 4 : 2;
    this.alphaMult = Mth.clamp(alphaMult, 0.0f, 1.0f);
    this.brightLumenRgb = ShaderDictionary.lerpArgb(0xFF000000 | this.lumenRgb, 0xFFFFFFFF, 0.54f) & 0x00FFFFFF;
    this.coreRgb = ShaderDictionary.lerpArgb(0xFF000000 | this.lumenRgb, 0xFFFFFFFF, 0.92f) & 0x00FFFFFF;
    this.armOuterRgb = ShaderDictionary.lerpArgb(0xFF000000 | this.lumenRgb, 0xFF2B1962, 0.22f) & 0x00FFFFFF;
  }

  @Override
  public int sampleShellArgb(float normX, float normY, float normZ, float shellT, float timeSeconds) {
    float r = Mth.clamp(normX, 0.0f, 1.0f);
    float angle = normZ;
    float spin = timeSeconds * 0.52f;

    float meander = Mth.sin(r * 8.0f - timeSeconds * 2.2f) * 0.18f
                  + Mth.cos(angle * 2.0f + timeSeconds * 1.6f) * 0.10f;
    float twist = (float) Math.log(1.0D + r * 8.2D) * 2.90f + meander;
    float armPhase = (angle - spin + twist) * armCount;

    float armWave = 0.5f + 0.5f * Mth.cos(armPhase);
    float armRidge = armWave * armWave * (3.0f - 2.0f * armWave);

    float stream1 = 0.5f + 0.5f * Mth.sin(armPhase * 1.5f - r * 14.0f + timeSeconds * 3.2f);
    float stream2 = 0.5f + 0.5f * Mth.cos(armPhase * 2.0f + r * 10.0f - timeSeconds * 2.4f);
    float armDensity = Mth.clamp(armRidge * (0.68f + 0.20f * stream1 + 0.12f * stream2), 0.0f, 1.0f);

    int armRgb = prismatic
      ? (Mth.hsvToRgb((((angle / Mth.TWO_PI) + r * 0.45f + timeSeconds * 0.16f) % 1.0f + 1.0f) % 1.0f, 0.82f, 1.0f) & 0x00FFFFFF)
      : brightLumenRgb;

    float innerGlow = Mth.clamp(1.0f - (r / 0.36f), 0.0f, 1.0f);
    innerGlow = innerGlow * innerGlow * (3.0f - 2.0f * innerGlow);

    int midColored = ShaderDictionary.lerpArgb(0xFF000000 | armOuterRgb, 0xFF000000 | armRgb, Mth.clamp(armDensity * 1.25f, 0.0f, 1.0f)) & 0x00FFFFFF;
    float hotMix = Mth.clamp(innerGlow * 0.86f + armDensity * stream1 * 0.50f * (1.0f - r * 0.55f), 0.0f, 1.0f);
    int finalRgb = ShaderDictionary.lerpArgb(0xFF000000 | midColored, 0xFF000000 | coreRgb, hotMix) & 0x00FFFFFF;

    if (r >= 0.995f || alphaMult <= 0.005f) return finalRgb;

    float outerFade = 1.0f - r;
    outerFade = outerFade * outerFade * (3.0f - 2.0f * outerFade);
    float vertFade = 1.0f - Math.min(1.0f, Math.abs(normY) * 0.85f);
    float shellFade = 1.0f - shellT * 0.48f;

    float intensity = Mth.clamp((innerGlow * 0.92f + armDensity * outerFade * 1.22f) * vertFade * shellFade, 0.0f, 1.0f);
    int alpha = Math.round(248.0f * intensity * alphaMult);
    return (alpha << 24) | finalRgb;
  }
}
