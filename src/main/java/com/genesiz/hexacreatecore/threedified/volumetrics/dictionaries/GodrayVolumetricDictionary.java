package com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries;

import net.minecraft.util.Mth;

public final class GodrayVolumetricDictionary implements VolumetricDictionary {

  public static final GodrayVolumetricDictionary INSTANCE = new GodrayVolumetricDictionary();

  private GodrayVolumetricDictionary() {}

  @Override
  public int sampleShellArgb(float normX, float normY, float normZ, float shellT, float timeSeconds) {
    float beamT = Mth.clamp(normX, 0.0f, 1.0f);
    float dayMix = Mth.clamp((normY + 1.0f) * 0.5f, 0.0f, 1.0f);
    float phaseRad = normZ * Mth.TWO_PI;

    // Smooth root entry + long soft fade toward the oscillating tip
    float entryFade = Mth.clamp(beamT * 5.2f, 0.0f, 1.0f);
    float tipFade = 1.0f - beamT;
    tipFade = tipFade * tipFade;

    // Slow cloud/canopy drift + travelling shimmer waves so light is never static
    float cloudDrift = 0.52f + 0.48f * Mth.sin(timeSeconds * 0.55f + phaseRad);
    float waveRipple = 0.72f + 0.28f * Mth.sin(beamT * 6.0f - timeSeconds * 1.65f + phaseRad * 1.7f);
    float shellWeight = (shellT < 0.5f) ? 1.0f : 0.40f;

    // Subtle, natural opacity (faint silvery moonlight at night, soft golden sunbeams by day)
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
}
