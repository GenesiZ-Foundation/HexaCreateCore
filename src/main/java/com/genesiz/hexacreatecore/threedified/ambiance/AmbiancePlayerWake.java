package com.genesiz.hexacreatecore.threedified.ambiance;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

public final class AmbiancePlayerWake {

  public static double posX;
  public static double posY; // Feet Y
  public static double posZ;

  public static float vx;
  public static float vy;
  public static float vz;
  public static float horizSpeed;
  public static float speed;
  public static boolean valid = false;

  private static double prevX;
  private static double prevY;
  private static double prevZ;
  private static boolean hasPrev = false;

  private AmbiancePlayerWake() {}

  public static void reset() {
    valid = false;
    hasPrev = false;
    vx = vy = vz = horizSpeed = speed = 0.0f;
  }

  public static void tick(LocalPlayer player) {
    if (player == null) {
      reset();
      return;
    }

    double nx = player.getX();
    double ny = player.getY();
    double nz = player.getZ();

    if (!hasPrev) {
      prevX = nx;
      prevY = ny;
      prevZ = nz;
      hasPrev = true;
    }

    float rawVx = (float) (nx - prevX);
    float rawVy = (float) (ny - prevY);
    float rawVz = (float) (nz - prevZ);

    // Clamp teleport spikes while preserving sprint/jump/elytra impulses
    if (rawVx * rawVx + rawVy * rawVy + rawVz * rawVz > 9.0f) {
      rawVx = rawVy = rawVz = 0.0f;
    }

    vx = Mth.lerp(0.55f, vx, rawVx);
    vy = Mth.lerp(0.55f, vy, rawVy);
    vz = Mth.lerp(0.55f, vz, rawVz);
    horizSpeed = Mth.sqrt(vx * vx + vz * vz);
    speed = Mth.sqrt(vx * vx + vy * vy + vz * vz);

    posX = nx;
    posY = ny;
    posZ = nz;
    prevX = nx;
    prevY = ny;
    prevZ = nz;
    valid = true;
  }

  /**
   * Applies aerodynamic slipstream deflection, trailing wake swirl, and dust scatter
   * to an individual ambient particle near the player.
   */
  public static void applyParticleWake(
    byte kind,
    float px, float py, float pz,
    float phase,
    Vector3f inOutVel
  ) {
    if (!valid || kind == AmbiancePreset.KIND_METEOR) return;

    // Distance from player's torso/body center (feet + 0.95m)
    float dx = px - (float) posX;
    float dy = py - (float) (posY + 0.95);
    float dz = pz - (float) posZ;

    // Interaction radius expands when sprinting/flying
    float wakeRadius = (kind == AmbiancePreset.KIND_LEAF) ? 3.4f : 2.8f + Math.min(2.2f, horizSpeed * 6.5f);
    float rSq = dx * dx + dy * dy + dz * dz;
    if (rSq >= wakeRadius * wakeRadius || rSq < 1.0e-4f) return;

    float dist = Mth.sqrt(rSq);
    float invDist = 1.0f / dist;
    float nx = dx * invDist;
    float ny = dy * invDist;
    float nz = dz * invDist;

    float proximity = 1.0f - (dist / wakeRadius);
    float falloff = proximity * proximity;
    float moveBoost = 0.12f + Math.min(1.6f, speed * 4.2f);

    if (kind == AmbiancePreset.KIND_LEAF) {
      // Leaves get pushed aside and caught in a swirling updraft when you brush past
      float push = 0.055f * falloff * moveBoost;
      float swirlX = -nz * (0.032f * falloff * moveBoost);
      float swirlZ =  nx * (0.032f * falloff * moveBoost);
      inOutVel.x += nx * push + vx * (0.28f * falloff) + swirlX;
      inOutVel.y += (0.024f + Math.abs(vy) * 0.35f) * falloff * moveBoost;
      inOutVel.z += nz * push + vz * (0.28f * falloff) + swirlZ;
    } else if (kind == AmbiancePreset.KIND_CUBE) {
      // Distinguish low ground dust (near feet) vs floating pollen (head/chest height)
      boolean nearGround = (py - (float) posY) < 0.85f;
      if (nearGround) {
        // Scatter ground dust outward and kick it upward in a turbulent plume
        float scatter = 0.075f * falloff * moveBoost;
        float kickUp = (0.038f + Math.max(0.0f, -vy) * 0.45f) * falloff * moveBoost;
        float jitter = Mth.sin(phase * 3.0f + dist * 4.0f) * 0.018f * falloff * moveBoost;
        inOutVel.x += nx * scatter + vx * (0.22f * falloff) - nz * jitter;
        inOutVel.y += kickUp;
        inOutVel.z += nz * scatter + vz * (0.22f * falloff) + nx * jitter;
      } else {
        // Pollen flows smoothly around the player's slipstream (bow-wave + trailing vortex)
        float deflect = 0.048f * falloff * moveBoost;
        float slipSign = ((dx * vz - dz * vx) >= 0.0f) ? 1.0f : -1.0f;
        float streamX = -nz * slipSign * (0.042f * falloff * moveBoost);
        float streamZ =  nx * slipSign * (0.042f * falloff * moveBoost);
        inOutVel.x += nx * deflect + streamX + vx * (0.18f * falloff);
        inOutVel.y += ny * (deflect * 0.55f) + 0.012f * falloff * moveBoost;
        inOutVel.z += nz * deflect + streamZ + vz * (0.18f * falloff);
      }
    } else if (kind == AmbiancePreset.KIND_SNOW) {
      // Light snowflakes swirl gently in the player's draft
      float swirl = 0.036f * falloff * moveBoost;
      inOutVel.x += nx * swirl - nz * (swirl * 0.7f);
      inOutVel.y += 0.014f * falloff * moveBoost;
      inOutVel.z += nz * swirl + nx * (swirl * 0.7f);
    }
  }

  public static void updateFrame(LocalPlayer player, float partialTick) {
    if (player == null) {
      valid = false;
      return;
    }
    var interp = player.getPosition(partialTick);
    posX = interp.x;
    posY = interp.y;
    posZ = interp.z;
    valid = true;
  }

}
