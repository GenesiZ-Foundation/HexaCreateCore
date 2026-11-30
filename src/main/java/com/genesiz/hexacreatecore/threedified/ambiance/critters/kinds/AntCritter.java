package com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.ambiance.NaturalGroundClassifier;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.CritterPool;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class AntCritter implements CritterKind {

  public static final AntCritter INSTANCE = new AntCritter();
  private static final int[] COLORS = { 0x16110E, 0x241712, 0x331B12 };

  private AntCritter() {}

  @Override
  public void trySpawn(
    ClientLevel level, Vec3 eyePos, RandomSource rng,
    CritterPool pool, int cap, Holder<Biome> biomeHolder,
    boolean isDuskOrNight, boolean isRaining, float temp
  ) {
    if (isDuskOrNight || isRaining || temp < 0.20f || temp >= 1.85f) return;

    float angle = rng.nextFloat() * Mth.TWO_PI;
    float dist = Mth.lerp(rng.nextFloat(), 3.0f, 13.0f);
    int startX = Mth.floor(eyePos.x + Mth.cos(angle) * dist);
    int startZ = Mth.floor(eyePos.z + Mth.sin(angle) * dist);

    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    int startGroundY = NaturalGroundClassifier.findNaturalSurfaceY(level, startX, startZ, 24, cursor);
    if (startGroundY == Integer.MIN_VALUE) return;

    float trailHeading = rng.nextFloat() * Mth.TWO_PI;
    float trailLen = Mth.lerp(rng.nextFloat(), 4.5f, 8.5f);
    int endX = Mth.floor(startX + Mth.cos(trailHeading) * trailLen);
    int endZ = Mth.floor(startZ + Mth.sin(trailHeading) * trailLen);

    int endGroundY = NaturalGroundClassifier.findNaturalSurfaceY(level, endX, endZ, 24, cursor);
    if (endGroundY == Integer.MIN_VALUE || Math.abs(endGroundY - startGroundY) > 3) return;

    int antCount = Mth.nextInt(rng, 6, 11);
    int color = COLORS[rng.nextInt(COLORS.length)];
    for (int i = 0; i < antCount; i++) {
      int slot = pool.allocSlot(this, cap);
      if (slot < 0) return;

      float startProg = (i / (float) antCount) * 0.65f;
      boolean reverse = (i & 1) == 1 && rng.nextFloat() < 0.35f;
      pool.startX[slot] = reverse ? (endX + 0.5f) : (startX + 0.5f);
      pool.startZ[slot] = reverse ? (endZ + 0.5f) : (startZ + 0.5f);
      pool.endX[slot] = reverse ? (startX + 0.5f) : (endX + 0.5f);
      pool.endZ[slot] = reverse ? (startZ + 0.5f) : (endZ + 0.5f);
      pool.progress[slot] = startProg;
      pool.speed[slot] = Mth.lerp(rng.nextFloat(), 0.0045f, 0.0072f);

      float initX = Mth.lerp(startProg, pool.startX[slot], pool.endX[slot]);
      float initZ = Mth.lerp(startProg, pool.startZ[slot], pool.endZ[slot]);
      pool.px[slot] = pool.prevX[slot] = initX;
      pool.py[slot] = pool.prevY[slot] = startGroundY + 1.015f;
      pool.pz[slot] = pool.prevZ[slot] = initZ;
      pool.vx[slot] = (pool.endX[slot] - pool.startX[slot]) * 0.01f;
      pool.vy[slot] = 0.0f;
      pool.vz[slot] = (pool.endZ[slot] - pool.startZ[slot]) * 0.01f;
      pool.phase[slot] = rng.nextFloat() * Mth.TWO_PI;
      pool.size[slot] = Mth.lerp(rng.nextFloat(), 0.016f, 0.022f);
      pool.rgb[slot] = color;
      pool.age[slot] = 0;
      pool.maxAge[slot] = Mth.nextInt(rng, 220, 380);
    }
  }

  @Override
  public void tick(
    CritterPool pool, int i, ClientLevel level, Vec3 eyePos,
    RandomSource rng, float simTicks,
    boolean hasWake, float wakeX, float wakeY, float wakeZ, float wakeSpeed
  ) {
    float p = pool.progress[i] + pool.speed[i];
    if (p >= 1.0f) {
      pool.maxAge[i] = 0;
      return;
    }
    pool.progress[i] = p;

    float dx = pool.endX[i] - pool.startX[i];
    float dz = pool.endZ[i] - pool.startZ[i];
    float len = Math.max(0.1f, Mth.sqrt(dx * dx + dz * dz));
    float wiggle = Mth.sin(pool.age[i] * 0.32f + pool.phase[i]) * 0.16f;
    float nextX = Mth.lerp(p, pool.startX[i], pool.endX[i]) + (-dz / len) * wiggle;
    float nextZ = Mth.lerp(p, pool.startZ[i], pool.endZ[i]) + (dx / len) * wiggle;

    int surfY = NaturalGroundClassifier.findNaturalSurfaceY(
      level, Mth.floor(nextX), Mth.floor(nextZ), 20, pool.groundProbe
    );
    if (surfY == Integer.MIN_VALUE || Math.abs((surfY + 1.016f) - pool.py[i]) > 1.35f) {
      pool.maxAge[i] = 0;
      return;
    }

    pool.vx[i] = nextX - pool.px[i];
    pool.vz[i] = nextZ - pool.pz[i];
    pool.px[i] = nextX;
    pool.py[i] = Mth.lerp(0.45f, pool.py[i], surfY + 1.016f);
    pool.pz[i] = nextZ;
  }

  @Override
  public void render(
    CritterPool pool, int i, VertexConsumer consumer, Matrix4f poseMat,
    Vector3f camRight, Vector3f camUp,
    float rx, float ry, float rz, float animAge, float envFade
  ) {
    int alpha = Math.round(235.0f * envFade);
    if (alpha <= 4) return;

    int col = (alpha << 24) | pool.rgb[i];
    float s = pool.size[i];
    float hLenSq = pool.vx[i] * pool.vx[i] + pool.vz[i] * pool.vz[i];
    float invH = (hLenSq > 1.0e-8f) ? Mth.invSqrt(hLenSq) : 0.0f;
    float dirX = (invH > 0.0f) ? (pool.vx[i] * invH) : 1.0f;
    float dirZ = (invH > 0.0f) ? (pool.vz[i] * invH) : 0.0f;
    float sideX = -dirZ * (s * 0.65f);
    float sideZ = dirX * (s * 0.65f);
    float fwdX = dirX * (s * 1.45f);
    float fwdZ = dirZ * (s * 1.45f);

    RawGeometry.vertex(consumer, poseMat, rx - fwdX - sideX, ry, rz - fwdZ - sideZ, col);
    RawGeometry.vertex(consumer, poseMat, rx - fwdX + sideX, ry, rz - fwdZ + sideZ, col);
    RawGeometry.vertex(consumer, poseMat, rx + fwdX + sideX, ry, rz + fwdZ + sideZ, col);
    RawGeometry.vertex(consumer, poseMat, rx + fwdX - sideX, ry, rz + fwdZ - sideZ, col);
  }
}
