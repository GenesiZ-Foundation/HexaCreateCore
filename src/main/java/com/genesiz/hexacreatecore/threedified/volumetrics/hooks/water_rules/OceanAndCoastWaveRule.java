package com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules;

import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick;
import net.minecraft.util.Mth;

public final class OceanAndCoastWaveRule implements WaterWaveRule {

  public static float frameWaveSpeed = 1.0f;
  public static float frameWaveAmp = 1.0f;
  public static boolean frameDeepEnabled = true;



  @Override
  public int priority() {
    // Above NarrowChannelFlowRule (70) and RiverWaveRule (60), below CaveWaterRule (80)
    return 75;
  }

  @Override
  public boolean matches(VoxelBrick brick) {
    if (brick.isCaveWater || brick.isSwampBiome) {
      return false;
    }
    int cx = brick.bx >> 4;
    int cz = brick.bz >> 4;
    long mask = OceanWaveMarkerField.getChunkMask(cx, cz);
    if ((mask & OceanWaveMarkerField.MASK_VALID) != 0L) {
      return (mask & OceanWaveMarkerField.MASK_OCEAN_REACHABLE) != 0L;
    }
    if (brick.isOceanBiome || brick.basinSize >= 120) {
      return true;
    }
    if (brick.isRiverBiome) {
      for (int dz = -2; 2 >= dz; dz++) {
        for (int dx = -2; 2 >= dx; dx++) {
          if (dx == 0 && dz == 0) continue;
          if (OceanWaveMarkerField.isOceanReachableChunk(cx + dx, cz + dz)) {
            return true;
          }
        }
      }
      return false;
    }
    return false;
  }

  public static void syncFrameSettings() {
    frameWaveSpeed = AmbianceClientSettings.getDeepWaveSpeed();
    frameWaveAmp = AmbianceClientSettings.getDeepWaveAmplitude();
    frameDeepEnabled = AmbianceClientSettings.isDeepTideEnabled();
  }

  @Override
  public float evaluateHeight(VoxelBrick brick, float wx, float wz, float contourPhase, float timeSeconds) {
    float t = timeSeconds * frameWaveSpeed;
    int cx = brick.bx >> 4;
    int cz = brick.bz >> 4;

    float ringWave = OceanWaveMarkerField.evaluateOpenOceanMarkerField(cx, cz, wx, wz, t);

    float landDist = (0.0f > contourPhase)
      ? (contourPhase / 0.78f)
      : OceanWaveMarkerField.sampleFastChunkLandDist(cx, cz, wx, wz);

    if (landDist >= OceanWaveMarkerField.LANDMASS_BUFFER_BLOCKS) {
      return ringWave * frameWaveAmp;
    }

    float u = Mth.clamp(landDist / OceanWaveMarkerField.LANDMASS_BUFFER_BLOCKS, 0.0f, 1.0f);
    float orangeBlend = u * u * (3.0f - 2.0f * u);

    float shorePhase = (20.0f - landDist) * 0.42f - t * 1.15f;
    float depth = WaterRuleRegistry.sampleSmoothDepth(brick);
    float depthNorm = Mth.clamp((depth - 1.0f) / 4.0f, 0.0f, 1.0f);
    float shoreAmp = Mth.lerp(depthNorm, 0.72f, 1.35f);
    float shoreWave = Mth.sin(shorePhase) * shoreAmp + 0.25f;

    return (shoreWave + (ringWave - shoreWave) * orangeBlend) * frameWaveAmp;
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

