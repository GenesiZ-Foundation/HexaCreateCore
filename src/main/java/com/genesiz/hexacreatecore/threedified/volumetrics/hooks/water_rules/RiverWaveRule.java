package com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules;

import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick;
import net.minecraft.util.Mth;

public final class RiverWaveRule implements WaterWaveRule {

  @Override
  public int priority() {
    return 60;
  }

  @Override
  public boolean matches(VoxelBrick brick) {
    return brick.isRiverBiome && !brick.isCaveWater && !brick.isSwampBiome;
  }

  @Override
  public float evaluateHeight(VoxelBrick brick, float wx, float wz, float contourPhase, float timeSeconds) {
    // Bounded downstream phase shift so river crests angle smoothly into banks while connecting to ocean waves
    float dirX = brick.flowDirX;
    float dirZ = brick.flowDirZ;
    float flowShift = 0.0f;
    if ((dirX * dirX + dirZ * dirZ) > 0.01f) {
      flowShift = Mth.sin((wx * dirX + wz * dirZ) * 0.22f) * 0.65f;
    }
    return WaterRuleRegistry.evaluateCarrierWave(brick, wx, wz, contourPhase, timeSeconds, 0.68f, 1.15f, flowShift);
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
    float streak = Mth.sin((wx * dirX + wz * dirZ) * 0.65f - timeSeconds * 2.4f)
                 + Mth.cos((wx * -dirZ + wz * dirX) * 1.15f) * 0.5f;
    return (streak > 1.25f) ? 2 : 0;
  }
}

