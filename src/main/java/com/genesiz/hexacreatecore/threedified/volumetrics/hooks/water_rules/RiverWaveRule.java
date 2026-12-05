package com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules;

import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick;
import net.minecraft.util.Mth;

public final class RiverWaveRule implements WaterWaveRule {

  private static final int RIVER_MATCH_MASK =
    VoxelBrick.FLAG_RIVER | VoxelBrick.FLAG_CAVE | VoxelBrick.FLAG_SWAMP;

  @Override
  public int priority() {
    return 60;
  }

  @Override
  public boolean matches(VoxelBrick brick) {
    return (brick.flags & RIVER_MATCH_MASK) == VoxelBrick.FLAG_RIVER;
  }

  @Override
  public float evaluateHeight(VoxelBrick brick, float wx, float wz, float contourPhase, float timeSeconds) {
    float dirX = brick.flowDirX;
    float dirZ = brick.flowDirZ;
    float flowShift = ((dirX * dirX + dirZ * dirZ) > 0.01f)
      ? Mth.sin((wx * dirX + wz * dirZ) * 0.22f) * 0.65f
      : 0.0f;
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

