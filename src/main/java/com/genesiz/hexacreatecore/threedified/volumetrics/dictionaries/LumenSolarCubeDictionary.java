package com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries;

import com.genesiz.hexacreatecore.threedified.shaders.dictionaries.ShaderDictionary;
import net.minecraft.util.Mth;

public final class LumenSolarCubeDictionary implements VolumetricDictionary {

  private final int tier;
  private final int coreRgb;
  private final int midRgb;
  private final int rimRgb;

  public LumenSolarCubeDictionary(int tier, int baseRgb) {
    this.tier = tier;
    int clean = baseRgb & 0x00FFFFFF;
    if (tier == 1) {
      // Tier 1: Brown / White Dwarf photosphere palette
      this.coreRgb = ShaderDictionary.lerpArgb(0xFF000000 | clean, 0xFFFFF7EB, 0.78f) & 0x00FFFFFF;
      this.midRgb = ShaderDictionary.lerpArgb(0xFF000000 | clean, 0xFFB87344, 0.42f) & 0x00FFFFFF;
      this.rimRgb = ShaderDictionary.lerpArgb(0xFF000000 | clean, 0xFF6E3B1E, 0.55f) & 0x00FFFFFF;
    } else if (tier == 2) {
      // Tier 2: Radiant Main-Sequence Sun photosphere palette
      this.coreRgb = ShaderDictionary.lerpArgb(0xFF000000 | clean, 0xFFFFFFFF, 0.74f) & 0x00FFFFFF;
      this.midRgb = ShaderDictionary.lerpArgb(0xFF000000 | clean, 0xFFFFD166, 0.28f) & 0x00FFFFFF;
      this.rimRgb = clean;
    } else {
      // Tier 3 & 4: High-energy stellar plasma palette
      this.coreRgb = ShaderDictionary.lerpArgb(0xFF000000 | clean, 0xFFFFFFFF, 0.76f) & 0x00FFFFFF;
      this.midRgb = ShaderDictionary.lerpArgb(0xFF000000 | clean, 0xFFE0F7FF, 0.32f) & 0x00FFFFFF;
      this.rimRgb = clean;
    }
  }

  @Override
  public int sampleShellArgb(float normX, float normY, float normZ, float shellT, float timeSeconds) {
    double angle = Math.atan2(normZ, normX);

    if (tier == 4) {
      float hue = (float) (((angle / Mth.TWO_PI) + 1.0D + (timeSeconds * 0.24D) + (normY * 0.18D) + (shellT * 0.22D)) % 1.0D);
      int rainbow = Mth.hsvToRgb(hue, 0.86f, 1.0f) & 0x00FFFFFF;
      float flare = 0.5f + 0.5f * Mth.sin((normX * 7.0f - normY * 6.0f) + timeSeconds * 3.4f);
      int lit = ShaderDictionary.lerpArgb(0xFF000000 | rainbow, 0xFFFFFFFF, (1.0f - shellT) * (0.30f + 0.42f * flare));
      float alphaT = (shellT <= 0.01f) ? 1.0f : Mth.clamp((1.0f - shellT) * (1.0f - shellT * 0.45f), 0.0f, 1.0f);
      int alpha = (shellT <= 0.01f) ? 255 : Math.round(145.0f * alphaT);
      return (lit & 0x00FFFFFF) | (alpha << 24);
    }

    // Solar granulation cells + convective sunspots + bright magnetic filaments
    float cellA = 0.5f + 0.5f * Mth.sin(normX * 8.2f + timeSeconds * 2.5f) * Mth.cos(normZ * 8.2f - timeSeconds * 2.1f);
    float cellB = 0.5f + 0.5f * Mth.cos((normY * 9.5f - normX * 5.4f) + timeSeconds * 3.2f);
    float filament = 0.5f + 0.5f * Mth.sin((float) (angle * 5.0D + normY * 7.0D - timeSeconds * 3.8D));
    float temp = Mth.clamp(cellA * 0.46f + cellB * 0.34f + filament * 0.20f, 0.0f, 1.0f);

    int surfaceRgb = (temp < 0.48f)
      ? (ShaderDictionary.lerpArgb(0xFF000000 | rimRgb, 0xFF000000 | midRgb, temp / 0.48f) & 0x00FFFFFF)
      : (ShaderDictionary.lerpArgb(0xFF000000 | midRgb, 0xFF000000 | coreRgb, (temp - 0.48f) / 0.52f) & 0x00FFFFFF);

    if (shellT <= 0.01f) {
      // Opaque, incandescent photosphere cube core
      return 0xFF000000 | surfaceRgb;
    }

    // Outer volumetric corona shells fading smoothly to 0 alpha
    int coronaRgb = ShaderDictionary.lerpArgb(0xFF000000 | rimRgb, 0xFF000000 | coreRgb, (1.0f - shellT) * (0.55f + 0.45f * filament));
    float falloff = Mth.clamp((1.0f - shellT) * (1.0f - shellT * 0.50f), 0.0f, 1.0f);
    int alpha = Math.round(135.0f * falloff * (0.65f + 0.35f * filament));
    return (coronaRgb & 0x00FFFFFF) | (alpha << 24);
  }
}
