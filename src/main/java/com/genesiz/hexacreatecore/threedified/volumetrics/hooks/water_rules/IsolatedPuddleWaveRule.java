package com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules;

import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick;
import net.minecraft.util.Mth;

public final class IsolatedPuddleWaveRule implements WaterWaveRule {

  private static final int EXCLUDED_BIOME_MASK =
    VoxelBrick.FLAG_OCEAN | VoxelBrick.FLAG_RIVER | VoxelBrick.FLAG_CAVE | VoxelBrick.FLAG_SWAMP;

  @Override
  public int priority() {
    return 10;
  }

  @Override
  public boolean matches(VoxelBrick brick) {
    return (brick.flags & EXCLUDED_BIOME_MASK) == 0
      && brick.basinSize > 0
      && 48 > brick.basinSize
      && !OceanWaveMarkerField.isOceanReachableChunk(brick.bx >> 4, brick.bz >> 4);
  }

  @Override
  public float evaluateHeight(VoxelBrick brick, float wx, float wz, float contourPhase, float timeSeconds) {
    float base = WaterRuleRegistry.evaluateCarrierWave(brick, wx, wz, contourPhase, timeSeconds, 0.52f, 0.90f, 0.0f);
    if (brick.basinWakeEnergy > 0.01f) {
      float t = timeSeconds * AmbianceClientSettings.getDeepWaveSpeed();
      float proj = wx * brick.basinWakeDirX + wz * brick.basinWakeDirZ;
      base += Mth.sin(proj * 1.35f - t * 3.4f) * brick.basinWakeEnergy * 0.55f * AmbianceClientSettings.getDeepWaveAmplitude();
    }
    return base;
  }

  @Override
  public boolean allowsBeachSwash(VoxelBrick brick) {
    return brick.basinSize >= 24;
  }

  @Override
  public int evaluateFlowTint(VoxelBrick brick, float wx, float wz, float timeSeconds) {
    return 0;
  }
}

