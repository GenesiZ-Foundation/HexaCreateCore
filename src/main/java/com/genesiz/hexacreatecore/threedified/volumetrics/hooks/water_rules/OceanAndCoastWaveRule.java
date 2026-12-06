package com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules;

import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick;
import net.minecraft.util.Mth;

public final class OceanAndCoastWaveRule implements WaterWaveRule {

  private static final int EXCLUDED_MASK = VoxelBrick.FLAG_CAVE | VoxelBrick.FLAG_SWAMP;
  private static final float INV_LANDMASS_BUFFER = 1.0f / OceanWaveMarkerField.LANDMASS_BUFFER_BLOCKS;
  private static final byte[] RIVER_RING_OFFSETS = {
    -1, 0,  1, 0,  0, -1,  0, 1,
    -1, -1, 1, -1, -1, 1,  1, 1,
    -2, 0,  2, 0,  0, -2,  0, 2,
    -2, -1, 2, -1, -2, 1,  2, 1,
    -1, -2, 1, -2, -1, 2,  1, 2,
    -2, -2, 2, -2, -2, 2,  2, 2
  };

  public static float frameWaveSpeed = 1.0f;
  public static float frameWaveAmp = 1.0f;
  public static boolean frameDeepEnabled = true;

  @Override
  public int priority() {
    return 75;
  }

  @Override
  public boolean matches(VoxelBrick brick) {
    int f = brick.flags;
    if ((f & EXCLUDED_MASK) != 0) return false;

    int cx = brick.bx >> 4;
    int cz = brick.bz >> 4;
    long mask = OceanWaveMarkerField.getChunkMask(cx, cz);
    if ((mask & OceanWaveMarkerField.MASK_VALID) != 0L) {
      return (mask & OceanWaveMarkerField.MASK_OCEAN_REACHABLE) != 0L;
    }
    if ((f & VoxelBrick.FLAG_OCEAN) != 0 || brick.basinSize >= 120) {
      return true;
    }
    if ((f & VoxelBrick.FLAG_RIVER) != 0) {
      byte[] lut = RIVER_RING_OFFSETS;
      for (int i = 0; i != 48; i += 2) {
        if (OceanWaveMarkerField.isOceanReachableChunk(cx + lut[i], cz + lut[i + 1])) {
          return true;
        }
      }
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
    return evaluateHeightWithDepth(brick, wx, wz, contourPhase, timeSeconds, WaterRuleRegistry.sampleSmoothDepth(brick));
  }

  public float evaluateHeightWithDepth(
    VoxelBrick brick, float wx, float wz, float contourPhase, float timeSeconds, float smoothDepth
  ) {
    float t = timeSeconds * frameWaveSpeed;
    int cx = brick.bx >> 4;
    int cz = brick.bz >> 4;

    float ringWave = OceanWaveMarkerField.evaluateOpenOceanMarkerField(cx, cz, wx, wz, t);

    float landDist = (0.0f > contourPhase)
      ? (contourPhase * (1.0f / 0.78f))
      : OceanWaveMarkerField.sampleFastChunkLandDist(cx, cz, wx, wz);

    if (landDist >= OceanWaveMarkerField.LANDMASS_BUFFER_BLOCKS) {
      return ringWave * frameWaveAmp;
    }

    float u = (0.0f >= landDist) ? 0.0f : (landDist * INV_LANDMASS_BUFFER);
    float orangeBlend = u * u * (3.0f - 2.0f * u);

    float shorePhase = ((20.0f - landDist) * 0.42f - t * 1.15f) * OceanWaveMarkerField.RAD_TO_LUT;
    float depthNorm = Mth.clamp((smoothDepth - 1.0f) * 0.25f, 0.0f, 1.0f);
    float shoreAmp = 0.72f + depthNorm * 0.63f;
    float shoreWave = OceanWaveMarkerField.SIN_LUT[((int) shorePhase) & 511] * shoreAmp + 0.25f;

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

