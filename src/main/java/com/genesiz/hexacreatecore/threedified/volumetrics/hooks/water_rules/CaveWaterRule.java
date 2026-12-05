package com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules;

import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick;
import net.minecraft.util.Mth;

public final class CaveWaterRule implements WaterWaveRule {

  @Override
  public int priority() {
    return 80;
  }

  @Override
  public boolean matches(VoxelBrick brick) {
    return (brick.flags & VoxelBrick.FLAG_CAVE) != 0;
  }

  @Override
  public float evaluateHeight(VoxelBrick brick, float wx, float wz, float contourDist, float timeSeconds) {
    if (0.05f >= brick.basinWakeEnergy) return 0.0f;
    float wakeAxis = wx * brick.basinWakeDirX + wz * brick.basinWakeDirZ;
    return Mth.clamp(Mth.sin(wakeAxis * 0.85f - timeSeconds * 2.6f) * brick.basinWakeEnergy * 0.75f, -0.75f, 0.75f);
  }

  @Override
  public int evaluateFlowTint(VoxelBrick brick, float wx, float wz, float timeSeconds) {
    float swirl = Mth.sin(wx * 0.11f + Mth.cos(wz * 0.11f - timeSeconds * 0.22f) * 1.4f + timeSeconds * 0.18f);
    return (swirl > 0.82f) ? 2 : 0;
  }

  @Override
  public boolean allowsBeachSwash(VoxelBrick brick) {
    return false;
  }
}

