package com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries;

import com.genesiz.hexacreatecore.threedified.shaders.dictionaries.ShaderDictionary;
import net.minecraft.util.Mth;

public final class SkyConstellationRayDictionary implements VolumetricDictionary {

  private final int rayRgb;
  private final int coreRgb;
  private final float raySeed;
  private final float alphaMult;

  public SkyConstellationRayDictionary(int rayRgb, float raySeed, float alphaMult) {
    this.rayRgb = rayRgb & 0x00FFFFFF;
    this.coreRgb = ShaderDictionary.lerpArgb(0xFF000000 | this.rayRgb, 0xFFFFFFFF, 0.72f) & 0x00FFFFFF;
    this.raySeed = raySeed;
    this.alphaMult = Mth.clamp(alphaMult, 0.0f, 1.0f);
  }

  @Override
  public int sampleShellArgb(float alongT, float normY, float normZ, float shellT, float timeSeconds) {
    if (alphaMult <= 0.005f) return rayRgb;

    float t = Mth.clamp(alongT, 0.0f, 1.0f);
    float sT = Mth.clamp(shellT, 0.0f, 1.0f);

    float pulse = 0.5f + 0.5f * Mth.sin(t * 8.0f - timeSeconds * 3.6f + raySeed * Mth.TWO_PI);
    float coreHotness = Mth.clamp((1.0f - sT * 1.10f) * (0.76f + 0.24f * pulse), 0.0f, 1.0f);
    int rgb = ShaderDictionary.lerpArgb(0xFF000000 | rayRgb, 0xFF000000 | coreRgb, coreHotness) & 0x00FFFFFF;

    float endBlend = Mth.sin(Mth.clamp(t, 0.02f, 0.98f) * Mth.PI);
    float endEnvelope = 0.76f + 0.24f * endBlend;

    float invShell = 1.0f - sT;
    float radialFade = (sT >= 0.99f) ? 0.0f : invShell * invShell * (0.72f + 0.28f * invShell);
    float shimmer = 0.86f + 0.14f * pulse;

    int alpha = Mth.clamp(Math.round(244.0f * radialFade * endEnvelope * shimmer * alphaMult), 0, 252);
    return (alpha << 24) | rgb;
  }
}
