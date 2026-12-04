package com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules;

import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick;
import net.minecraft.util.Mth;

public final class NarrowChannelFlowRule implements WaterWaveRule {

  @Override
  public int priority() {
    return 75;
  }

  @Override
  public boolean matches(VoxelBrick brick) {
    return brick.isNarrowChannel && !brick.isOceanBiome && !brick.isCaveWater && !brick.isSwampBiome && 48 > brick.basinSize;
  }

  @Override
  public float evaluateHeight(VoxelBrick brick, float wx, float wz, float contourPhase, float timeSeconds) {
    float dirX = brick.flowDirX;
    float dirZ = brick.flowDirZ;
    float flowShift = 0.0f;
    if ((dirX * dirX + dirZ * dirZ) > 0.01f) {
      flowShift = Mth.sin((wx * dirX + wz * dirZ) * 0.28f) * 0.55f;
    }
    return WaterRuleRegistry.evaluateCarrierWave(brick, wx, wz, contourPhase, timeSeconds, 0.60f, 1.20f, flowShift);
  }

  @Override
  public boolean allowsBeachSwash(VoxelBrick brick) {
    return true;
  }

  @Override
  public int evaluateFlowTint(VoxelBrick brick, float wx, float wz, float timeSeconds) {
    float dirX = brick.flowDirX;
    float dirZ = brick.flowDirZ;
    if (0.01f >= (dirX * dirX + dirZ * dirZ)) return 0;
    float shimmer = Mth.sin((wx * dirX + wz * dirZ) * 0.85f - timeSeconds * 2.9f);
    return (shimmer > 0.88f) ? 2 : 0;
  }
}

