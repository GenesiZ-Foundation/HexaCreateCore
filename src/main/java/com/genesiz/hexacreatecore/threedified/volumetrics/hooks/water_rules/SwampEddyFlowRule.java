package com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules;

import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick;
import net.minecraft.util.Mth;

public final class SwampEddyFlowRule implements WaterWaveRule {
  @Override
  public int priority() { return 60; }

  @Override
  public boolean matches(VoxelBrick brick) {
    return brick.isSwampBiome;
  }

  @Override
  public float evaluateHeight(VoxelBrick brick, float wx, float wz, float contourDist, float timeSeconds) {
    return 0.0f; // Rule #3: Shallow, calm surface with zero vertical waves
  }

  @Override
  public int evaluateFlowTint(VoxelBrick brick, float wx, float wz, float timeSeconds) {
    // Slow, large-scale swirling eddies guided by shoreline & biome edges
    float swirl = Mth.sin(wx * 0.14f + Mth.cos(wz * 0.14f - timeSeconds * 0.45f) * 1.8f + timeSeconds * 0.35f)
                + Mth.cos(wz * 0.14f + Mth.sin(wx * 0.14f + timeSeconds * 0.40f) * 1.8f);
    return (swirl > 1.35f) ? 2 : 0;
  }

  @Override
  public boolean allowsBeachSwash(VoxelBrick brick) {
    return false;
  }
}
