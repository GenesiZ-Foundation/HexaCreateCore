package com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries;

import net.minecraft.util.Mth;

public final class UnderwaterCausticDictionary implements VolumetricDictionary {

  public static final UnderwaterCausticDictionary INSTANCE = new UnderwaterCausticDictionary();
  private static final float COS_W = 0.813878f; // cos(0.62) matching WaterTideSurfaceHook.WAVE_HEADING
  private static final float SIN_W = 0.581035f; // sin(0.62) matching WaterTideSurfaceHook.WAVE_HEADING

  private UnderwaterCausticDictionary() {}

  @Override
  public int sampleShellArgb(float normX, float normY, float normZ, float shellT, float timeSeconds) {
    return sampleCausticPatternArgb(normX, normY, normZ, shellT, timeSeconds);
  }

  public int sampleCausticPatternArgb(float worldX, float worldZ, float dayFactor, float fade, float timeSeconds) {
    float dayMix = Mth.clamp((dayFactor + 1.0f) * 0.5f, 0.0f, 1.0f);

    // Exact wave coordinates & speeds from WaterTideShaderDictionary
    float onshore = worldX * COS_W + worldZ * SIN_W;
    float alongShore = -worldX * SIN_W + worldZ * COS_W;

    float swell1 = Mth.sin(onshore * 0.42f - timeSeconds * 2.10f + Mth.sin(alongShore * 0.22f) * 1.1f);
    float swell2 = Mth.cos(onshore * 0.85f + alongShore * 0.48f - timeSeconds * 3.05f);
    float wave = swell1 * 0.68f + swell2 * 0.32f;

    // Secondary cross-refraction web riding the primary wave crests
    float web = 1.0f - Math.abs(Mth.sin(alongShore * 0.52f + swell1 * 0.85f - timeSeconds * 1.45f));
    float caustic = Mth.clamp((wave * 0.55f + 0.45f) * web, 0.0f, 1.0f);
    caustic = caustic * caustic * (3.0f - 2.0f * caustic);

    float baseAlpha = Mth.lerp(dayMix, 24.0f, 48.0f);
    int alpha = Math.round(baseAlpha * caustic * fade);
    if (alpha <= 1) return 0x00000000;

    int moonR = Math.round(Mth.lerp(caustic, 0x56, 0xB8));
    int moonG = Math.round(Mth.lerp(caustic, 0xA4, 0xEE));
    int moonB = 0xFF;

    int sunR = Math.round(Mth.lerp(caustic, 0x68, 0xF4));
    int sunG = Math.round(Mth.lerp(caustic, 0xDC, 0xFF));
    int sunB = Math.round(Mth.lerp(caustic, 0xF2, 0xE6));

    int r = Math.round(Mth.lerp(dayMix, moonR, sunR));
    int g = Math.round(Mth.lerp(dayMix, moonG, sunG));
    int b = Math.round(Mth.lerp(dayMix, moonB, sunB));

    return (alpha << 24) | (r << 16) | (g << 8) | b;
  }

  public int sampleRefractedShaftArgb(float beamT, float dayFactor, float phase, float timeSeconds) {
    float dayMix = Mth.clamp((dayFactor + 1.0f) * 0.5f, 0.0f, 1.0f);
    float phaseRad = phase * Mth.TWO_PI;

    float entryFade = Mth.clamp(beamT * 4.2f, 0.0f, 1.0f);
    float tipFade = 1.0f - beamT;
    tipFade = tipFade * tipFade;

    float shimmer = 0.62f + 0.38f * Mth.sin(timeSeconds * 1.15f + phaseRad + beamT * 3.5f);
    float baseAlpha = Mth.lerp(dayMix, 20.0f, 38.0f);
    int alpha = Math.round(baseAlpha * entryFade * tipFade * shimmer);
    if (alpha <= 1) return 0x00000000;

    int r = Math.round(Mth.lerp(dayMix, 0x7A, 0x98));
    int g = Math.round(Mth.lerp(dayMix, 0xC8, 0xEC));
    int b = 0xFF;

    return (alpha << 24) | (r << 16) | (g << 8) | b;
  }
}
