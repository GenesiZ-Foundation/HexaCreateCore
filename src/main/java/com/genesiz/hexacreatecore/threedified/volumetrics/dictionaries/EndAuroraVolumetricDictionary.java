package com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries;

import net.minecraft.util.Mth;

public final class EndAuroraVolumetricDictionary implements VolumetricDictionary {

  public static final EndAuroraVolumetricDictionary INSTANCE = new EndAuroraVolumetricDictionary();

  private EndAuroraVolumetricDictionary() {}

  @Override
  public int sampleShellArgb(float normX, float normY, float normZ, float shellT, float timeSeconds) {
    float u = Mth.clamp(normX, 0.0f, 1.0f);
    float seed = normZ * 17.3f;

    // Smooth taper at both open ends of the ribbon
    float endTaper = Mth.sin(u * Mth.PI);
    endTaper = endTaper * endTaper;
    if (endTaper <= 0.005f) return 0x00000000;

    // Soft organic vertical ray striations
    float rayPhase = u * 44.0f + seed;
    float ray1 = 0.5f + 0.5f * Mth.sin(rayPhase + timeSeconds * 1.15f);
    float ray2 = 0.5f + 0.5f * Mth.cos(rayPhase * 2.15f - timeSeconds * 1.75f + 1.4f);
    float ray3 = 0.5f + 0.5f * Mth.sin(u * 96.0f + timeSeconds * 2.2f - seed);
    float rayStreaks = Mth.clamp(ray1 * 0.52f + ray2 * 0.33f + ray3 * 0.15f, 0.0f, 1.0f);
    rayStreaks = 0.28f + 0.72f * (rayStreaks * rayStreaks);

    float cluster = 0.55f + 0.45f * Mth.sin(u * 7.5f - timeSeconds * 0.40f + seed);

    // Soft vertical envelope: smooth lower entry (no sharp bottom line) + tall violet fade
    float heightNorm = Mth.clamp((normY + 1.0f) * 0.5f, 0.0f, 1.0f);
    float bottomEdge = Mth.clamp(heightNorm * 4.2f, 0.0f, 1.0f);
    bottomEdge = bottomEdge * bottomEdge;
    float rayReach = 0.74f + 0.26f * rayStreaks;
    float topFade = Mth.clamp((rayReach - heightNorm * 0.94f) / Math.max(0.15f, rayReach), 0.0f, 1.0f);
    float verticalProfile = bottomEdge * (topFade * topFade);

    // Outer shell (shellT -> 1.0) fades completely to 0 alpha like SiftRiftVolumetricDictionary
    float invShell = Mth.clamp(1.0f - shellT, 0.0f, 1.0f);
    float shellFalloff = invShell * (0.45f + 0.55f * invShell);

    float intensity = Mth.clamp(endTaper * rayStreaks * cluster * verticalProfile * shellFalloff, 0.0f, 1.0f);
    int alpha = Math.round(165.0f * intensity);
    if (alpha <= 2) return 0x00000000;

    // Vertical aurora spectrum: emerald-green base -> turquoise-cyan -> tall violet-magenta rays
    float shift = Mth.sin(u * 6.0f + timeSeconds * 0.30f + seed) * 0.05f;
    float h = Mth.clamp(heightNorm + shift, 0.0f, 1.0f);

    int r;
    int g;
    int b;
    if (h < 0.24f) {
      float t = h / 0.24f;
      r = Math.round(Mth.lerp(t, 0x24, 0x38));
      g = Math.round(Mth.lerp(t, 0xFF, 0xE4));
      b = Math.round(Mth.lerp(t, 0x96, 0xFF));
    } else if (h < 0.52f) {
      float t = (h - 0.24f) / 0.28f;
      r = Math.round(Mth.lerp(t, 0x38, 0xB8));
      g = Math.round(Mth.lerp(t, 0xE4, 0x4D));
      b = Math.round(Mth.lerp(t, 0xFF, 0xFF));
    } else {
      float t = (h - 0.52f) / 0.48f;
      r = Math.round(Mth.lerp(t, 0xB8, 0xE0));
      g = Math.round(Mth.lerp(t, 0x4D, 0x40));
      b = Math.round(Mth.lerp(t, 0xFF, 0xFF));
    }

    if (shellT < 0.35f) {
      float coreBoost = (1.0f - shellT / 0.35f) * rayStreaks;
      int boost = Math.round(coreBoost * 42.0f);
      r = Math.min(255, r + boost);
      g = Math.min(255, g + boost);
      b = Math.min(255, b + boost);
    }

    return (alpha << 24) | (r << 16) | (g << 8) | b;
  }
}
