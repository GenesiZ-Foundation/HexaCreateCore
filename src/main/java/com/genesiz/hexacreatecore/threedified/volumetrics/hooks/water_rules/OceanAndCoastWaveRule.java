package com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules;

import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick;
import net.minecraft.util.Mth;

public final class OceanAndCoastWaveRule implements WaterWaveRule {

  @Override
  public int priority() {
    return 50;
  }

  @Override
  public boolean matches(VoxelBrick brick) {
    if (brick.isCaveWater || brick.isSwampBiome || brick.isRiverBiome) {
      return false;
    }
    long mask = OceanWaveMarkerField.getChunkMask(brick.bx >> 4, brick.bz >> 4);
    return (mask & OceanWaveMarkerField.MASK_VALID) != 0L || brick.isOceanBiome || brick.basinSize >= 48;
  }

  @Override
  public float evaluateHeight(VoxelBrick brick, float wx, float wz, float contourPhase, float timeSeconds) {
    float waveSpeed = AmbianceClientSettings.getDeepWaveSpeed();
    float ampScale = AmbianceClientSettings.getDeepWaveAmplitude();
    float t = timeSeconds * waveSpeed;

    int cx = brick.bx >> 4;
    int cz = brick.bz >> 4;

    float ringWave = OceanWaveMarkerField.evaluateOpenOceanMarkerField(cx, cz, wx, wz, t);

    float landDist = (0.0f > contourPhase)
      ? (contourPhase / 0.78f)
      : OceanWaveMarkerField.sampleSmoothLandmassDist(wx, wz);

    if (landDist >= OceanWaveMarkerField.LANDMASS_BUFFER_BLOCKS) {
      return ringWave * ampScale;
    }

    float u = Mth.clamp(landDist / OceanWaveMarkerField.LANDMASS_BUFFER_BLOCKS, 0.0f, 1.0f);
    float orangeBlend = u * u * (3.0f - 2.0f * u);

    float shorePhase = (20.0f - landDist) * 0.48f - t * 1.35f;
    float depth = WaterRuleRegistry.sampleSmoothDepth(brick);
    float depthNorm = Mth.clamp((depth - 1.0f) / 4.0f, 0.0f, 1.0f);
    float shoreAmp = Mth.lerp(depthNorm, 0.68f, 1.35f);
    float shoreWave = Mth.sin(shorePhase) * shoreAmp + 0.25f;

    return Mth.lerp(orangeBlend, shoreWave, ringWave) * ampScale;
  }

  @Override
  public boolean allowsBeachSwash(VoxelBrick brick) {
    return true;
  }

  @Override
  public int evaluateFlowTint(VoxelBrick brick, float wx, float wz, float timeSeconds) {
    return 0;
  }
}
