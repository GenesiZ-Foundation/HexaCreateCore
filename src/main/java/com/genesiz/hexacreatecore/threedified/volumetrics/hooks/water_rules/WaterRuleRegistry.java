package com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules;

import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class WaterRuleRegistry {

  private static final List<WaterWaveRule> RULES = new ArrayList<>();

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
    RULES.add(rule);
    RULES.sort(Comparator.comparingInt(WaterWaveRule::priority).reversed());
  }

  public static WaterWaveRule resolve(VoxelBrick brick) {
    for (int i = 0, n = RULES.size(); i != n; i++) {
      WaterWaveRule r = RULES.get(i);
      if (r.matches(brick)) {
        brick.activeRule = r;
        return r;
      }
    }
    WaterWaveRule fallback = RULES.get(RULES.size() - 1);
    brick.activeRule = fallback;
    return fallback;
  }

  public static float sampleSmoothShoreDist(VoxelBrick brick, float contourPhase) {
    if (0.0f > contourPhase) {
      return contourPhase / 0.78f;
    }
    float sum = brick.exactShoreDist * 2.0f;
    float weight = 2.0f;
    if (brick.north != null && !brick.north.isAirBrick) { sum += brick.north.exactShoreDist; weight += 1.0f; }
    if (brick.south != null && !brick.south.isAirBrick) { sum += brick.south.exactShoreDist; weight += 1.0f; }
    if (brick.west  != null && !brick.west.isAirBrick)  { sum += brick.west.exactShoreDist;  weight += 1.0f; }
    if (brick.east  != null && !brick.east.isAirBrick)  { sum += brick.east.exactShoreDist;  weight += 1.0f; }
    return sum / weight;
  }

  public static float sampleSmoothDepth(VoxelBrick brick) {
    float sum = brick.waterDepth * 2.0f;
    float weight = 2.0f;
    if (brick.north != null && !brick.north.isAirBrick) { sum += brick.north.waterDepth; weight += 1.0f; }
    if (brick.south != null && !brick.south.isAirBrick) { sum += brick.south.waterDepth; weight += 1.0f; }
    if (brick.west  != null && !brick.west.isAirBrick)  { sum += brick.west.waterDepth;  weight += 1.0f; }
    if (brick.east  != null && !brick.east.isAirBrick)  { sum += brick.east.waterDepth;  weight += 1.0f; }
    return sum / weight;
  }

  /**
   * Continuous wave carrier shared by all water bodies:
   * - Waves always travel toward the nearest land (decreasing shoreDist as time advances).
   * - Deep water (5+) has wide, long, organically curved swells.
   * - Near-shore (2-4) and shore (0-1) compress smoothly into smaller, tighter contour waves.
   */
  public static float evaluateCarrierWave(
    VoxelBrick brick, float wx, float wz, float contourPhase,
    float timeSeconds, float ampMultiplier, float speedMultiplier, float flowPhaseShift
  ) {
    float waveSpeed = AmbianceClientSettings.getDeepWaveSpeed() * speedMultiplier;
    float ampScale = AmbianceClientSettings.getDeepWaveAmplitude() * ampMultiplier;
    float t = timeSeconds * waveSpeed;

    float d = sampleSmoothShoreDist(brick, contourPhase);
    float depth = sampleSmoothDepth(brick);

    // Gentle low-frequency warp in open water that fades to 0 at the shoreline so waves hug beaches cleanly
    float offshoreMask = Mth.clamp(d / 14.0f, 0.0f, 1.0f);
    float organicWarp = (Mth.sin(wx * 0.065f + wz * 0.055f) * 1.15f
                       + Mth.cos(wx * 0.045f - wz * 0.075f) * 0.95f) * offshoreMask;
    float effectiveD = d + organicWarp;

    // Monotonic wavelength stretch: tight near shore (0.62), wide & long in deep water (0.26)
    float nearPart = Math.min(effectiveD, 6.0f);
    float deepPart = Math.max(0.0f, effectiveD - 6.0f);
    float phase = nearPart * 0.62f + deepPart * 0.26f + flowPhaseShift + t * 1.35f;

    // Smooth amplitude scaling by true depth: Red (0-1) = 0.68, Green (2-4) = 1.02, Purple (5+) = 1.62
    float depthNorm = Mth.clamp((depth - 1.0f) / 4.0f, 0.0f, 1.0f);
    float smoothDepthNorm = depthNorm * depthNorm * (3.0f - 2.0f * depthNorm);
    float amp = Mth.lerp(smoothDepthNorm, 0.68f, 1.62f);

    return (Mth.sin(phase) * amp + 0.28f) * ampScale;
  }

  public static float evaluateBlendedHeight(
    VoxelBrick brick, float wx, float wz, float contourPhase, float timeSeconds
  ) {
    WaterWaveRule selfRule = (brick.activeRule != null) ? brick.activeRule : resolve(brick);
    float selfH = selfRule.evaluateHeight(brick, wx, wz, contourPhase, timeSeconds);

    VoxelBrick n = brick.north;
    VoxelBrick s = brick.south;
    VoxelBrick w = brick.west;
    VoxelBrick e = brick.east;
    if ((n == null || n.activeRule == selfRule || n.isAirBrick || n.isBeachSwash || n.empty)
      && (s == null || s.activeRule == selfRule || s.isAirBrick || s.isBeachSwash || s.empty)
      && (w == null || w.activeRule == selfRule || w.isAirBrick || w.isBeachSwash || w.empty)
      && (e == null || e.activeRule == selfRule || e.isAirBrick || e.isBeachSwash || e.empty)) {
      return selfH;
    }

    float totalWeight = 2.0f;
    float weightedSum = selfH * 2.0f;
    if (n != null && !n.isAirBrick && !n.isBeachSwash && !n.empty && n.activeRule != null && n.activeRule != selfRule) {
      weightedSum += n.activeRule.evaluateHeight(n, wx, wz, n.baseTidePhase, timeSeconds);
      totalWeight += 1.0f;
    }
    if (s != null && !s.isAirBrick && !s.isBeachSwash && !s.empty && s.activeRule != null && s.activeRule != selfRule) {
      weightedSum += s.activeRule.evaluateHeight(s, wx, wz, s.baseTidePhase, timeSeconds);
      totalWeight += 1.0f;
    }
    if (w != null && !w.isAirBrick && !w.isBeachSwash && !w.empty && w.activeRule != null && w.activeRule != selfRule) {
      weightedSum += w.activeRule.evaluateHeight(w, wx, wz, w.baseTidePhase, timeSeconds);
      totalWeight += 1.0f;
    }
    if (e != null && !e.isAirBrick && !e.isBeachSwash && !e.empty && e.activeRule != null && e.activeRule != selfRule) {
      weightedSum += e.activeRule.evaluateHeight(e, wx, wz, e.baseTidePhase, timeSeconds);
      totalWeight += 1.0f;
    }
    return weightedSum / totalWeight;
  }
}

