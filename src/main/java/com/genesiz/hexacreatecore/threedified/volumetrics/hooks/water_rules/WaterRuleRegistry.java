package com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules;

import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick;
import net.minecraft.util.Mth;

import java.util.Arrays;
import java.util.Comparator;

public final class WaterRuleRegistry {

  private static final int NON_WATER_MASK =
    VoxelBrick.FLAG_AIR | VoxelBrick.FLAG_SWASH | VoxelBrick.FLAG_EMPTY;

  private static final float INV_PHASE_SCALE = 1.0f / 0.78f;
  private static final float[] INV_WEIGHT_LUT = {
    0.0f, 1.0f, 0.5f, 1.0f / 3.0f, 0.25f, 0.2f, 1.0f / 6.0f
  };

  private static WaterWaveRule[] RULES = new WaterWaveRule[0];

  static {
    register(new CaveWaterRule());
    register(new SwampEddyFlowRule());
    register(new NarrowChannelFlowRule());
    register(new RiverWaveRule());
    register(new OceanAndCoastWaveRule());
    register(new IsolatedPuddleWaveRule());
  }

  private WaterRuleRegistry() {}

  public static void register(WaterWaveRule rule) {
    WaterWaveRule[] next = Arrays.copyOf(RULES, RULES.length + 1);
    next[RULES.length] = rule;
    Arrays.sort(next, Comparator.comparingInt(WaterWaveRule::priority).reversed());
    RULES = next;
  }

  public static WaterWaveRule resolve(VoxelBrick brick) {
    WaterWaveRule[] rules = RULES;
    for (int i = 0, n = rules.length; i != n; i++) {
      WaterWaveRule r = rules[i];
      if (r.matches(brick)) {
        brick.activeRule = r;
        return r;
      }
    }
    WaterWaveRule fallback = rules[rules.length - 1];
    brick.activeRule = fallback;
    return fallback;
  }

  public static float sampleSmoothShoreDist(VoxelBrick brick, float contourPhase) {
    if (0.0f > contourPhase) {
      return contourPhase * INV_PHASE_SCALE;
    }
    float sum = brick.exactShoreDist * 2.0f;
    int w = 2;
    VoxelBrick n = brick.north; if (n != null && (n.flags & VoxelBrick.FLAG_AIR) == 0) { sum += n.exactShoreDist; w++; }
    VoxelBrick s = brick.south; if (s != null && (s.flags & VoxelBrick.FLAG_AIR) == 0) { sum += s.exactShoreDist; w++; }
    VoxelBrick we = brick.west; if (we != null && (we.flags & VoxelBrick.FLAG_AIR) == 0) { sum += we.exactShoreDist; w++; }
    VoxelBrick ea = brick.east; if (ea != null && (ea.flags & VoxelBrick.FLAG_AIR) == 0) { sum += ea.exactShoreDist; w++; }
    return sum * INV_WEIGHT_LUT[w];
  }

  public static float sampleSmoothDepth(VoxelBrick brick) {
    int sum = brick.waterDepth << 1;
    int w = 2;
    VoxelBrick n = brick.north; if (n != null && (n.flags & VoxelBrick.FLAG_AIR) == 0) { sum += n.waterDepth; w++; }
    VoxelBrick s = brick.south; if (s != null && (s.flags & VoxelBrick.FLAG_AIR) == 0) { sum += s.waterDepth; w++; }
    VoxelBrick we = brick.west; if (we != null && (we.flags & VoxelBrick.FLAG_AIR) == 0) { sum += we.waterDepth; w++; }
    VoxelBrick ea = brick.east; if (ea != null && (ea.flags & VoxelBrick.FLAG_AIR) == 0) { sum += ea.waterDepth; w++; }
    return sum * INV_WEIGHT_LUT[w];
  }

  public static float evaluateCarrierWave(
    VoxelBrick brick, float wx, float wz, float contourPhase,
    float timeSeconds, float ampMultiplier, float speedMultiplier, float flowPhaseShift
  ) {
    float waveSpeed = AmbianceClientSettings.getDeepWaveSpeed() * speedMultiplier;
    float ampScale = AmbianceClientSettings.getDeepWaveAmplitude() * ampMultiplier;
    float t = timeSeconds * waveSpeed;

    float d = sampleSmoothShoreDist(brick, contourPhase);
    float depth = sampleSmoothDepth(brick);

    float offshoreMask = Mth.clamp(d * (1.0f / 14.0f), 0.0f, 1.0f);
    float organicWarp = (Mth.sin(wx * 0.065f + wz * 0.055f) * 1.15f
                       + Mth.cos(wx * 0.045f - wz * 0.075f) * 0.95f) * offshoreMask;
    float effectiveD = d + organicWarp;

    float nearPart = Math.min(effectiveD, 6.0f);
    float deepPart = Math.max(0.0f, effectiveD - 6.0f);
    float phase = nearPart * 0.62f + deepPart * 0.26f + flowPhaseShift + t * 1.35f;

    float depthNorm = Mth.clamp((depth - 1.0f) * 0.25f, 0.0f, 1.0f);
    float smoothDepthNorm = depthNorm * depthNorm * (3.0f - 2.0f * depthNorm);
    float amp = 0.68f + 0.94f * smoothDepthNorm;

    return (Mth.sin(phase) * amp + 0.28f) * ampScale;
  }

  public static float evaluateBlendedHeight(
    VoxelBrick brick, float wx, float wz, float contourPhase, float timeSeconds
  ) {
    WaterWaveRule selfRule = (brick.activeRule != null) ? brick.activeRule : resolve(brick);
    float selfH = selfRule.evaluateHeight(brick, wx, wz, contourPhase, timeSeconds);

    VoxelBrick n = brick.north;
    VoxelBrick s = brick.south;
    VoxelBrick we = brick.west;
    VoxelBrick ea = brick.east;

    boolean nBlend = n != null && (n.flags & NON_WATER_MASK) == 0 && n.activeRule != null && n.activeRule != selfRule;
    boolean sBlend = s != null && (s.flags & NON_WATER_MASK) == 0 && s.activeRule != null && s.activeRule != selfRule;
    boolean wBlend = we != null && (we.flags & NON_WATER_MASK) == 0 && we.activeRule != null && we.activeRule != selfRule;
    boolean eBlend = ea != null && (ea.flags & NON_WATER_MASK) == 0 && ea.activeRule != null && ea.activeRule != selfRule;

    if (!nBlend && !sBlend && !wBlend && !eBlend) {
      return selfH;
    }

    int totalWeight = 2;
    float weightedSum = selfH * 2.0f;
    if (nBlend) { weightedSum += n.activeRule.evaluateHeight(n, wx, wz, n.baseTidePhase, timeSeconds); totalWeight++; }
    if (sBlend) { weightedSum += s.activeRule.evaluateHeight(s, wx, wz, s.baseTidePhase, timeSeconds); totalWeight++; }
    if (wBlend) { weightedSum += we.activeRule.evaluateHeight(we, wx, wz, we.baseTidePhase, timeSeconds); totalWeight++; }
    if (eBlend) { weightedSum += ea.activeRule.evaluateHeight(ea, wx, wz, ea.baseTidePhase, timeSeconds); totalWeight++; }
    return weightedSum * INV_WEIGHT_LUT[totalWeight];
  }
}

