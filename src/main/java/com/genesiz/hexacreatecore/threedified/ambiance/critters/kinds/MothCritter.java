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
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class MothCritter implements CritterKind {

  public static final MothCritter INSTANCE = new MothCritter();
  private static final int[] COLORS = { 0xDFC9A6, 0xC4A882, 0xEDE0C8, 0x9E8466 };

  private MothCritter() {}

  @Override
  public void trySpawn(
    ClientLevel level, Vec3 eyePos, RandomSource rng,
    CritterPool pool, int cap, Holder<Biome> biomeHolder,
    boolean isDuskOrNight, boolean isRaining, float temp
  ) {
    if (!isDuskOrNight || isRaining) return;

    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    for (int attempt = 0; attempt < 6; attempt++) {
      int wx = Mth.floor(eyePos.x) + rng.nextInt(25) - 12;
      int wy = Mth.floor(eyePos.y) + rng.nextInt(13) - 6;
      int wz = Mth.floor(eyePos.z) + rng.nextInt(25) - 12;
      cursor.set(wx, wy, wz);

      int blockLight = level.getBrightness(LightLayer.BLOCK, cursor);
      if (blockLight >= 10 && level.getBlockState(cursor).isAir()) {
        int count = Mth.nextInt(rng, 2, 4);
        for (int i = 0; i < count; i++) {
          int slot = pool.allocSlot(this, cap);
          if (slot < 0) return;

          float lx = wx + 0.5f;
          float ly = wy + 0.5f;
          float lz = wz + 0.5f;
          float mx = lx + (rng.nextFloat() - 0.5f) * 1.4f;
          float my = ly + (rng.nextFloat() - 0.5f) * 1.0f;
          float mz = lz + (rng.nextFloat() - 0.5f) * 1.4f;

          pool.px[slot] = pool.prevX[slot] = mx;
          pool.py[slot] = pool.prevY[slot] = my;
          pool.pz[slot] = pool.prevZ[slot] = mz;
          pool.startX[slot] = lx;
          pool.startY[slot] = ly;
          pool.startZ[slot] = lz;
          pool.progress[slot] = Mth.lerp(rng.nextFloat(), 0.35f, 1.15f);
          pool.speed[slot] = (rng.nextBoolean() ? 1.0f : -1.0f) * Mth.lerp(rng.nextFloat(), 0.07f, 0.13f);
          pool.phase[slot] = rng.nextFloat() * Mth.TWO_PI;
          pool.size[slot] = Mth.lerp(rng.nextFloat(), 0.042f, 0.062f);
          pool.rgb[slot] = COLORS[rng.nextInt(COLORS.length)];
          pool.age[slot] = 0;
          pool.maxAge[slot] = Mth.nextInt(rng, 200, 360);
        }
        return;
      }
    }
  }

  @Override
  public void tick(
    CritterPool pool, int i, ClientLevel level, Vec3 eyePos,
    RandomSource rng, float simTicks,
    boolean hasWake, float wakeX, float wakeY, float wakeZ, float wakeSpeed
  ) {
    float orbitAngle = pool.phase[i] + pool.age[i] * pool.speed[i];
    float r = pool.progress[i] + Mth.sin(pool.age[i] * 0.23f + pool.phase[i]) * 0.18f;
    float targetX = pool.startX[i] + Mth.cos(orbitAngle) * r;
    float targetY = pool.startY[i] + Mth.sin(pool.age[i] * 0.17f + pool.phase[i] * 2.0f) * 0.35f;
    float targetZ = pool.startZ[i] + Mth.sin(orbitAngle) * r;

    pool.vx[i] = Mth.lerp(0.18f, pool.vx[i], (targetX - pool.px[i]) * 0.22f);
    pool.vy[i] = Mth.lerp(0.18f, pool.vy[i], (targetY - pool.py[i]) * 0.22f);
    pool.vz[i] = Mth.lerp(0.18f, pool.vz[i], (targetZ - pool.pz[i]) * 0.22f);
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
    int alpha = Math.round(240.0f * envFade);
    if (alpha <= 4) return;

    float flapAngle = Mth.sin(animAge * 1.35f + pool.phase[i]) * 1.05f + 0.25f;
    CritterPool.pushFlappingWings(
      consumer, poseMat, rx, ry, rz,
      pool.vx[i], pool.vz[i], pool.size[i], flapAngle, (alpha << 24) | pool.rgb[i]
    );
  }
}
