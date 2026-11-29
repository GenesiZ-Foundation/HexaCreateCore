package com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries;

import net.minecraft.util.Mth;

public final class GroundDustVolumetricDictionary implements VolumetricDictionary {

  public static final GroundDustVolumetricDictionary HOT_BIOME = new GroundDustVolumetricDictionary(false);
  public static final GroundDustVolumetricDictionary DESERT    = new GroundDustVolumetricDictionary(true);

  private final boolean desert;

  private GroundDustVolumetricDictionary(boolean desert) {
    this.desert = desert;
  }

  @Override
  public int sampleShellArgb(float normX, float normY, float normZ, float shellT, float timeSeconds) {
    float rSq = normX * normX + normY * normY;
    float edgeFade = Mth.clamp(1.0f - rSq, 0.0f, 1.0f);
    edgeFade = edgeFade * (0.55f + 0.45f * edgeFade);

    float heightFade = Mth.clamp(1.0f - shellT * 0.85f, 0.0f, 1.0f);
    float windStreak = 0.72f + 0.28f * Mth.sin((normX * 3.4f + normY * 2.2f) - timeSeconds * (desert ? 2.6f : 1.5f));

    float peakAlpha = desert ? 148.0f : 108.0f;
    int alpha = Math.round(peakAlpha * edgeFade * heightFade * windStreak);
    if (alpha <= 2) return 0x00000000;

    int baseR = desert ? 0xEB : 0xDC;
    int baseG = desert ? 0xCA : 0xBC;
    int baseB = desert ? 0x8A : 0x84;

    int r = Math.min(255, baseR + Math.round(shellT * 14.0f));
    int g = Math.min(255, baseG + Math.round(shellT * 12.0f));
    int b = Math.min(255, baseB + Math.round(shellT * 10.0f));

    return (alpha << 24) | (r << 16) | (g << 8) | b;
  }
}

