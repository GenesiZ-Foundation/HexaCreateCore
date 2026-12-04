package com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules;

import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick;

public interface WaterWaveRule {
  int priority();

  boolean matches(VoxelBrick brick);

  /** Returns vertical wave height (-1.0 to +2.0 voxel steps). Return 0.0f for flat rules. */
  float evaluateHeight(VoxelBrick brick, float wx, float wz, float contourDist, float timeSeconds);

  /** Returns subtle surface current tint (0 = calm, 1 = flow streak, 2 = crest/foam) for flow-only rules. */
  default int evaluateFlowTint(VoxelBrick brick, float wx, float wz, float timeSeconds) {
    return 0;
  }

  /** Whether beach swash run-up is allowed next to bricks governed by this rule. */
  default boolean allowsBeachSwash(VoxelBrick brick) {
    return true;
  }
}

