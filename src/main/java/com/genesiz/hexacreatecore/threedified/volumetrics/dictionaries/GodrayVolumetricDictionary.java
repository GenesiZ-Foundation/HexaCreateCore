package com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries;

import net.minecraft.util.Mth;

public final class GodrayVolumetricDictionary implements VolumetricDictionary {

  public static final GodrayVolumetricDictionary INSTANCE = new GodrayVolumetricDictionary();

  private GodrayVolumetricDictionary() {}

  @Override
  public int sampleShellArgb(float normX, float normY, float normZ, float shellT, float timeSeconds) {
    return sampleNaturalArgb(normX, normY, normZ, shellT, timeSeconds);
  }

  public int sampleNaturalArgb(float normX, float normY, float normZ, float shellT, float timeSeconds) {
    float beamT = Mth.clamp(normX, 0.0f, 1.0f);
    float dayMix = Mth.clamp((normY + 1.0f) * 0.5f, 0.0f, 1.0f);
    float phaseRad = normZ * Mth.TWO_PI;

    float entryFade = Mth.clamp(beamT * 5.2f, 0.0f, 1.0f);
    float tipFade = 1.0f - beamT;
    tipFade = tipFade * tipFade;

    float cloudDrift = 0.52f + 0.48f * Mth.sin(timeSeconds * 0.55f + phaseRad);
    float waveRipple = 0.72f + 0.28f * Mth.sin(beamT * 6.0f - timeSeconds * 1.65f + phaseRad * 1.7f);
    float shellWeight = (shellT < 0.5f) ? 1.0f : 0.40f;

    float baseStrength = Mth.lerp(dayMix, 19.0f, 34.0f);
    int alpha = Math.round(baseStrength * entryFade * tipFade * cloudDrift * waveRipple * shellWeight);
    if (alpha <= 1) return 0x00000000;

    int moonR = Math.round(Mth.lerp(beamT, 0xA4, 0x72));
    int moonG = Math.round(Mth.lerp(beamT, 0xCC, 0x9E));
    int moonB = 0xFF;

    int sunR = 0xFF;
    int sunG = Math.round(Mth.lerp(beamT, 0xF4, 0xDF));
    int sunB = Math.round(Mth.lerp(beamT, 0xD4, 0x9E));

    int r = Math.round(Mth.lerp(dayMix, moonR, sunR));
    int g = Math.round(Mth.lerp(dayMix, moonG, sunG));
    int b = Math.round(Mth.lerp(dayMix, moonB, sunB));

    return (alpha << 24) | (r << 16) | (g << 8) | b;
  }

  public int sampleArchitecturalArgb(float normX, float normY, float normZ, float shellT, float timeSeconds) {
    float beamT = Mth.clamp(normX, 0.0f, 1.0f);
    float dayMix = Mth.clamp((normY + 1.0f) * 0.5f, 0.0f, 1.0f);
    float phaseRad = normZ * Mth.TWO_PI;

    float entryFade = Mth.clamp(beamT * 4.5f, 0.0f, 1.0f);
    float tipFade = 1.0f - beamT;
    tipFade = tipFade * (0.45f + 0.55f * tipFade);

    float cloudDrift = 0.68f + 0.32f * Mth.sin(timeSeconds * 0.55f + phaseRad);
    float waveRipple = 0.80f + 0.20f * Mth.sin(beamT * 5.0f - timeSeconds * 1.45f + phaseRad * 1.7f);
    float shellWeight = (shellT < 0.5f) ? 1.0f : 0.48f;

    float baseStrength = Mth.lerp(dayMix, 44.0f, 76.0f);
    int alpha = Math.round(baseStrength * entryFade * tipFade * cloudDrift * waveRipple * shellWeight);
    if (alpha <= 1) return 0x00000000;

    int moonR = Math.round(Mth.lerp(beamT, 0xB8, 0x82));
    int moonG = Math.round(Mth.lerp(beamT, 0xDC, 0xB4));
    int moonB = 0xFF;

    int sunR = 0xFF;
    int sunG = Math.round(Mth.lerp(beamT, 0xF5, 0xE2));
    int sunB = Math.round(Mth.lerp(beamT, 0xDA, 0xA6));

    int r = Math.round(Mth.lerp(dayMix, moonR, sunR));
    int g = Math.round(Mth.lerp(dayMix, moonG, sunG));
    int b = Math.round(Mth.lerp(dayMix, moonB, sunB));

    return (alpha << 24) | (r << 16) | (g << 8) | b;
  }
}

