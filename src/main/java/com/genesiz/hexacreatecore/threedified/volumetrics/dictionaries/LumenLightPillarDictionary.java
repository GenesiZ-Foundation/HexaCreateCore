package com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries;

import com.genesiz.hexacreatecore.threedified.shaders.dictionaries.ShaderDictionary;
import net.minecraft.util.Mth;

public final class LumenLightPillarDictionary implements VolumetricDictionary {

  private final int lumenRgb;
  private final boolean prismatic;
  private final float strength;
  private final float phaseOffset;
  private final float brightnessBoost;

  public LumenLightPillarDictionary(int lumenRgb, boolean prismatic, float strength, float phaseOffset) {
    this(lumenRgb, prismatic, strength, phaseOffset, 1.0f);
  }

  public LumenLightPillarDictionary(
    int lumenRgb, boolean prismatic, float strength, float phaseOffset, float brightnessBoost
  ) {
    this.lumenRgb = lumenRgb & 0x00FFFFFF;
    this.prismatic = prismatic;
    this.strength = Mth.clamp(strength, 0.25f, 1.0f);
    this.phaseOffset = phaseOffset;
    this.brightnessBoost = Math.max(1.0f, brightnessBoost);
  }

  @Override
  public int sampleShellArgb(float normX, float normY, float normZ, float shellT, float timeSeconds) {
    float heightT = Mth.clamp(normY, 0.0f, 1.0f);
    float sT = Mth.clamp(shellT, 0.0f, 1.0f);
    float phase = phaseOffset * Mth.TWO_PI;

    int base = prismatic
      ? (Mth.hsvToRgb((timeSeconds * 0.24f + phaseOffset + heightT * 0.32f) % 1.0f, 0.85f, 1.0f) & 0x00FFFFFF)
      : lumenRgb;

    // Upward-traveling light surges moving from the relay base toward the top
    float surge1 = 0.5f + 0.5f * Mth.sin(heightT * 7.5f - timeSeconds * 6.8f + phase);
    float surge2 = 0.5f + 0.5f * Mth.cos(heightT * 13.0f - timeSeconds * 10.5f - phase * 1.3f);
    float shimmer = 0.5f + 0.5f * Mth.sin((normX - normZ) * 4.2f + heightT * 5.0f - timeSeconds * 5.4f);
    float emitWave = Mth.clamp(surge1 * 0.55f + surge2 * 0.30f + shimmer * 0.15f, 0.0f, 1.0f);

    float coreHeat = Mth.clamp((1.0f - sT * 1.12f) * (1.0f - heightT * 0.45f), 0.0f, 1.0f);
    float whiteMix = Mth.clamp((coreHeat * 0.78f + emitWave * 0.34f * (1.0f - heightT * 0.45f)) * brightnessBoost, 0.0f, 0.98f);
    int rgb = ShaderDictionary.lerpArgb(0xFF000000 | base, 0xFFFFFFFF, whiteMix);

    float baseOp = Mth.lerp(surge1, 0.80f, 0.92f);
    float tipFade = 1.0f - heightT;
    float waveMod = 0.58f + 0.52f * (emitWave * emitWave);
    float sustain = (brightnessBoost > 1.0f) ? (0.65f + 0.35f * tipFade) : (0.48f + 0.52f * tipFade);
    float verticalOp = Mth.lerp(heightT, baseOp, 0.28f * brightnessBoost) * (tipFade * sustain) * waveMod;

    float invShell = 1.0f - sT;
    float radialOp = invShell * invShell * (0.65f + 0.35f * invShell);

    float finalOp = Math.min(1.0f, verticalOp * radialOp * strength * (0.85f + 0.15f * brightnessBoost));
    int alpha = Mth.clamp(Math.round(255.0f * finalOp), 0, 252);
    return (rgb & 0x00FFFFFF) | (alpha << 24);
  }
}
