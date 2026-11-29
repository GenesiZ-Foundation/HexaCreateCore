package com.genesiz.hexacreatecore.threedified.ambiance;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import org.joml.Vector3f;

public final class AmbianceFluidField {

  private AmbianceFluidField() {}

  public static void sampleVelocity(
    ClientLevel level,
    float x, float y, float z,
    float timeTicks,
    boolean canSeeSky,
    boolean isMeteor,
    Vector3f outVel
  ) {
    var dim = level.dimension();

    if (dim == Level.END) {
      sampleEndSingularityField(x, y, z, timeTicks, isMeteor, outVel);
      return;
    }

    if (dim == Level.NETHER) {
      sampleVenusNetherField(x, y, z, timeTicks, outVel);
      return;
    }

    sampleEarthOverworldField(level, x, y, z, timeTicks, canSeeSky, outVel);
  }

  private static void sampleEarthOverworldField(
    ClientLevel level, float x, float y, float z, float timeTicks, boolean canSeeSky, Vector3f outVel
  ) {
    float t = timeTicks * 0.012f;

    float windAngle = 0.65f + Mth.sin(t * 0.18f) * 0.85f;
    float gust = 0.65f + 0.35f * Mth.sin(t * 0.55f + (x + z) * 0.02f);
    if (level.isRaining()) gust *= 1.65f;
    if (level.isThundering()) gust *= 1.35f;

    float shelter = canSeeSky ? 1.0f : (y < 54.0f ? 0.18f : 0.35f);
    float baseSpeed = 0.042f * gust * shelter;

    float windX = Mth.cos(windAngle) * baseSpeed;
    float windZ = Mth.sin(windAngle) * baseSpeed;

    sampleCurl3D(x * 0.085f, y * 0.085f, z * 0.085f, t * 0.9f, outVel);
    float eddyScale = (canSeeSky ? 0.026f : 0.011f) * gust;

    outVel.set(
      windX + outVel.x * eddyScale,
      (canSeeSky ? 0.004f : 0.002f) + outVel.y * (eddyScale * 0.65f),
      windZ + outVel.z * eddyScale
    );
  }

  private static void sampleVenusNetherField(
    float x, float y, float z, float timeTicks, Vector3f outVel
  ) {
    float t = timeTicks * 0.028f;

    float altitudeBand = 0.75f + 0.45f * Mth.sin(y * 0.06f + t * 0.25f);
    float jetAngle = 1.15f + Mth.sin(y * 0.035f + t * 0.15f) * 0.55f;
    float jetSpeed = 0.135f * altitudeBand;

    sampleCurl3D(x * 0.11f, y * 0.09f, z * 0.11f, t * 1.4f, outVel);
    float turbScale = 0.072f;
    float thermalUp = 0.032f + 0.024f * Mth.sin(x * 0.07f + z * 0.07f + t);

    outVel.set(
      Mth.cos(jetAngle) * jetSpeed + outVel.x * turbScale,
      thermalUp + outVel.y * (turbScale * 0.85f),
      Mth.sin(jetAngle) * jetSpeed + outVel.z * turbScale
    );
  }

  private static void sampleEndSingularityField(
    float x, float y, float z, float timeTicks, boolean isMeteor, Vector3f outVel
  ) {
    float t = timeTicks * 0.032f;

    float rSq = x * x + z * z;
    float invR = (rSq > 4.0f) ? Mth.invSqrt(rSq) : 0.5f;
    float radialX = -x * invR;
    float radialZ = -z * invR;
    // Unified counter-clockwise orbital direction around the void singularity
    float tangentX = -radialZ;
    float tangentZ = radialX;

    float voidProximity = Mth.clamp((96.0f - y) / 72.0f, 0.35f, 2.2f);
    sampleCurl3D(x * 0.12f, y * 0.10f, z * 0.12f, t * 1.6f, outVel);

    if (isMeteor) {
      // Pure 1-direction orbital accretion stream around the black-hole void (never reverses)
      float dirX = tangentX * 0.92f + radialX * 0.38f;
      float dirZ = tangentZ * 0.92f + radialZ * 0.38f;
      float horizNorm = Mth.invSqrt(Math.max(1.0e-4f, dirX * dirX + dirZ * dirZ));

      float meteorSpeed = 1.75f;
      outVel.set(
        dirX * horizNorm * meteorSpeed + outVel.x * 0.015f,
        -0.36f + outVel.y * 0.012f,
        dirZ * horizNorm * meteorSpeed + outVel.z * 0.015f
      );
    } else {
      float inwardPull = 0.055f * voidProximity;
      float swirlSpeed = 0.095f * voidProximity;
      float voidSiphon = -0.038f * voidProximity;

      outVel.set(
        radialX * inwardPull + tangentX * swirlSpeed + outVel.x * 0.068f,
        voidSiphon + outVel.y * 0.055f,
        radialZ * inwardPull + tangentZ * swirlSpeed + outVel.z * 0.068f
      );
    }
  }

  private static void sampleCurl3D(float x, float y, float z, float t, Vector3f out) {
    float s1x = Mth.sin(y * 1.31f + z * 0.87f + t);
    float c1x = Mth.cos(y * 1.31f + z * 0.87f + t);

    float s1y = Mth.sin(z * 1.27f + x * 0.93f - t * 0.83f);
    float c1y = Mth.cos(z * 1.27f + x * 0.93f - t * 0.83f);

    float s1z = Mth.sin(x * 1.37f + y * 0.89f + t * 1.11f);
    float c1z = Mth.cos(x * 1.37f + y * 0.89f + t * 1.11f);

    float x2 = x * 2.15f + 3.1f;
    float y2 = y * 2.15f - 1.7f;
    float z2 = z * 2.15f + 2.4f;
    float t2 = t * 1.75f;

    float c2x = Mth.cos(y2 * 1.19f - z2 * 1.07f + t2) * 0.45f;
    float c2y = Mth.cos(z2 * 1.23f - x2 * 1.03f - t2) * 0.45f;
    float c2z = Mth.cos(x2 * 1.13f - y2 * 1.29f + t2) * 0.45f;

    float curlX = (0.89f * c1z - 1.29f * c2z) - (1.27f * c1y + 1.23f * c2y);
    float curlY = (0.87f * c1x - 1.07f * c2x) - (1.37f * c1z + 1.13f * c2z);
    float curlZ = (0.93f * c1y - 1.03f * c2y) - (1.31f * c1x + 1.19f * c2x);

    out.set(
      curlX + 0.25f * (s1y - s1z),
      curlY + 0.25f * (s1z - s1x),
      curlZ + 0.25f * (s1x - s1y)
    );
  }
}
