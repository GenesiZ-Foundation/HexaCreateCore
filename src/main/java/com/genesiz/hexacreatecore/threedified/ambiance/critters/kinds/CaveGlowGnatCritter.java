package com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds;

import com.genesiz.hexacreatecore.threedified.ambiance.critters.CritterPool;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class CaveGlowGnatCritter implements CritterKind {

  public static final CaveGlowGnatCritter INSTANCE = new CaveGlowGnatCritter();

  private static final int[] LUSH_COLORS = { 0x62F5C8, 0x88FF9E, 0x48D8E8 };
  private static final int[] DEEP_CAVE_COLORS = { 0x4898FF, 0x7A78FF, 0x5CE0D8 };

  private CaveGlowGnatCritter() {}

  @Override
  public void trySpawn(
    ClientLevel level, Vec3 eyePos, RandomSource rng,
    CritterPool pool, int cap, Holder<Biome> biomeHolder,
    boolean isDuskOrNight, boolean isRaining, float temp
  ) {
    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    for (int attempt = 0; attempt < 5; attempt++) {
      int wx = Mth.floor(eyePos.x) + rng.nextInt(25) - 12;
      int wy = Mth.floor(eyePos.y) + rng.nextInt(13) - 6;
      int wz = Mth.floor(eyePos.z) + rng.nextInt(25) - 12;
      cursor.set(wx, wy, wz);

      // Must be underground / sheltered from sky light in an open air pocket
      if (level.getBrightness(LightLayer.SKY, cursor) > 2) continue;
      if (!level.getBlockState(cursor).isAir()) continue;

      Holder<Biome> localBiome = level.getBiome(cursor);
      boolean isLush = localBiome.is(Biomes.LUSH_CAVES);
      int[] palette = isLush ? LUSH_COLORS : DEEP_CAVE_COLORS;

      int swarmCount = Mth.nextInt(rng, 4, 8);
      int baseColor = palette[rng.nextInt(palette.length)];
      float ax = wx + 0.5f;
      float ay = wy + 0.5f;
      float az = wz + 0.5f;

      for (int i = 0; i < swarmCount; i++) {
        int slot = pool.allocSlot(this, cap);
        if (slot < 0) return;

        float gx = ax + (rng.nextFloat() - 0.5f) * 2.2f;
        float gy = ay + (rng.nextFloat() - 0.5f) * 1.6f;
        float gz = az + (rng.nextFloat() - 0.5f) * 2.2f;

        pool.px[slot] = pool.prevX[slot] = pool.startX[slot] = gx;
        pool.py[slot] = pool.prevY[slot] = pool.startY[slot] = gy;
        pool.pz[slot] = pool.prevZ[slot] = pool.startZ[slot] = gz;
        pool.vx[slot] = pool.vy[slot] = pool.vz[slot] = 0.0f;
        pool.phase[slot] = rng.nextFloat() * Mth.TWO_PI;
        pool.speed[slot] = Mth.lerp(rng.nextFloat(), 0.16f, 0.28f);
        pool.size[slot] = Mth.lerp(rng.nextFloat(), 0.015f, 0.024f);
        pool.rgb[slot] = baseColor;
        pool.age[slot] = 0;
        pool.maxAge[slot] = Mth.nextInt(rng, 220, 400);
      }
      return;
    }
  }

  @Override
  public void tick(
    CritterPool pool, int i, ClientLevel level, Vec3 eyePos,
    RandomSource rng, float simTicks,
    boolean hasWake, float wakeX, float wakeY, float wakeZ, float wakeSpeed
  ) {
    float t = simTicks * pool.speed[i] + pool.phase[i];

    // Tight, jittery cloud orbit around anchor point
    float targetVx = Mth.cos(t) * 0.022f + Mth.sin(t * 2.7f) * 0.014f + (pool.startX[i] - pool.px[i]) * 0.018f;
    float targetVy = Mth.sin(t * 1.9f) * 0.018f + (pool.startY[i] - pool.py[i]) * 0.018f;
    float targetVz = Mth.sin(t * 1.15f) * 0.022f + Mth.cos(t * 2.4f) * 0.014f + (pool.startZ[i] - pool.pz[i]) * 0.018f;

    pool.vx[i] = Mth.lerp(0.22f, pool.vx[i], targetVx);
    pool.vy[i] = Mth.lerp(0.22f, pool.vy[i], targetVy);
    pool.vz[i] = Mth.lerp(0.22f, pool.vz[i], targetVz);

    if (hasWake) {
      pool.applyWakeScatter(i, wakeX, wakeY, wakeZ, wakeSpeed, 6.25f, 0.045f);
    }

    pool.px[i] += pool.vx[i];
    pool.py[i] += pool.vy[i];
    pool.pz[i] += pool.vz[i];
  }

  @Override
  public void render(
    CritterPool pool, int i, VertexConsumer consumer, Matrix4f poseMat,
    Vector3f camRight, Vector3f camUp,
    float rx, float ry, float rz, float animAge, float envFade
  ) {
    float shimmer = 0.62f + 0.38f * Mth.sin(animAge * 0.24f + pool.phase[i]);
    int coreAlpha = Math.round(230.0f * shimmer * envFade);
    if (coreAlpha <= 3) return;

    int haloAlpha = Math.round(58.0f * shimmer * envFade);
    float s = pool.size[i];
    int color = pool.rgb[i];

    CritterPool.pushBillboardQuad(consumer, poseMat, rx, ry, rz, camRight, camUp, s * 2.4f, s * 2.4f, (haloAlpha << 24) | color);
    CritterPool.pushBillboardQuad(consumer, poseMat, rx, ry, rz, camRight, camUp, s, s, (coreAlpha << 24) | color);
  }
}
