package com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries;

import net.minecraft.util.Mth;

public final class JungleMistVolumetricDictionary implements VolumetricDictionary {

  public static final JungleMistVolumetricDictionary INSTANCE = new JungleMistVolumetricDictionary();

  private JungleMistVolumetricDictionary() {}

  @Override
  public int sampleShellArgb(float normX, float normY, float normZ, float shellT, float timeSeconds) {
    float rSq = normX * normX + normY * normY;
    float edgeFade = Mth.clamp(1.0f - rSq, 0.0f, 1.0f);
    edgeFade = edgeFade * edgeFade;

    float heightFade = Mth.clamp(1.0f - shellT * 0.88f, 0.0f, 1.0f);
    float drift = 0.68f + 0.32f * Mth.cos(normX * 2.6f - normY * 2.9f + timeSeconds * 0.65f);

    int alpha = Math.round(125.0f * edgeFade * heightFade * drift);
    if (alpha <= 2) return 0x00000000;

    // Humid pale mint-white rainforest mist
    int r = Math.round(Mth.lerp(shellT, 0xC4, 0xE4));
    int g = Math.round(Mth.lerp(shellT, 0xE8, 0xF6));
    int b = Math.round(Mth.lerp(shellT, 0xDC, 0xEE));

    return (alpha << 24) | (r << 16) | (g << 8) | b;
  }
}
