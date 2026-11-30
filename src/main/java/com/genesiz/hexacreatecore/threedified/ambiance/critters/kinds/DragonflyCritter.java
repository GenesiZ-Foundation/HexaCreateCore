package com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.CritterPool;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class DragonflyCritter implements CritterKind {

  public static final DragonflyCritter INSTANCE = new DragonflyCritter();
  private static final int[] COLORS = { 0x1EE8D8, 0x36F59B, 0x48B8FF, 0xD8D438 };

  private DragonflyCritter() {}

  @Override
  public void trySpawn(
    ClientLevel level, Vec3 eyePos, RandomSource rng,
    CritterPool pool, int cap, Holder<Biome> biomeHolder,
    boolean isDuskOrNight, boolean isRaining, float temp
  ) {
    if (isDuskOrNight || isRaining || temp < 0.20f) return;

    float angle = rng.nextFloat() * Mth.TWO_PI;
    float dist = Mth.lerp(rng.nextFloat(), 3.0f, 16.0f);
    int wx = Mth.floor(eyePos.x + Mth.cos(angle) * dist);
    int wz = Mth.floor(eyePos.z + Mth.sin(angle) * dist);

    int topY = level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz);
    if (topY <= level.getMinBuildHeight() + 2) return;

    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    int scanMin = Math.max(level.getMinBuildHeight() + 1, topY - 18);
    for (int wy = topY - 1; wy >= scanMin; wy--) {
      cursor.set(wx, wy, wz);
      BlockState st = level.getBlockState(cursor);
      if (st.isAir()) continue;
      if (st.getFluidState().is(FluidTags.WATER)) {
        int slot = pool.allocSlot(this, cap);
        if (slot < 0) return;

        float dx = wx + 0.5f;
        float dy = wy + 1.0f + Mth.lerp(rng.nextFloat(), 0.35f, 1.15f);
        float dz = wz + 0.5f;

        pool.px[slot] = pool.prevX[slot] = pool.startX[slot] = pool.endX[slot] = dx;
        pool.py[slot] = pool.prevY[slot] = pool.startY[slot] = pool.endY[slot] = dy;
        pool.pz[slot] = pool.prevZ[slot] = pool.startZ[slot] = pool.endZ[slot] = dz;
        pool.vx[slot] = 0.02f;
        pool.vy[slot] = 0.0f;
        pool.vz[slot] = 0.0f;
        pool.stateTimer[slot] = 18;
        pool.phase[slot] = rng.nextFloat() * Mth.TWO_PI;
        pool.size[slot] = Mth.lerp(rng.nextFloat(), 0.075f, 0.105f);
        pool.rgb[slot] = COLORS[rng.nextInt(COLORS.length)];
        pool.age[slot] = 0;
        pool.maxAge[slot] = Mth.nextInt(rng, 180, 340);
      }
      break;
    }
  }

  @Override
  public void tick(
    CritterPool pool, int i, ClientLevel level, Vec3 eyePos,
    RandomSource rng, float simTicks,
    boolean hasWake, float wakeX, float wakeY, float wakeZ, float wakeSpeed
  ) {
    if (hasWake) {
      pool.applyWakeScatter(i, wakeX, wakeY, wakeZ, wakeSpeed, 12.25f, 0.095f);
    }

    if (pool.stateTimer[i] > 0) {
      pool.stateTimer[i]--;
      pool.vx[i] *= 0.72f;
      pool.vy[i] = Mth.sin(pool.age[i] * 0.35f + pool.phase[i]) * 0.006f;
      pool.vz[i] *= 0.72f;

      if (pool.stateTimer[i] == 0) {
        float ang = rng.nextFloat() * Mth.TWO_PI;
        float r = Mth.lerp(rng.nextFloat(), 2.0f, 5.2f);
        pool.endX[i] = pool.startX[i] + Mth.cos(ang) * r;
        pool.endZ[i] = pool.startZ[i] + Mth.sin(ang) * r;
        pool.endY[i] = pool.startY[i] + (rng.nextFloat() - 0.5f) * 0.7f;
      }
    } else {
      float toX = pool.endX[i] - pool.px[i];
      float toY = pool.endY[i] - pool.py[i];
      float toZ = pool.endZ[i] - pool.pz[i];
      float distSq = toX * toX + toY * toY + toZ * toZ;

      if (distSq < 0.18f) {
        pool.stateTimer[i] = Mth.nextInt(rng, 16, 36);
      } else {
        float invD = Mth.invSqrt(distSq);
        pool.vx[i] = Mth.lerp(0.24f, pool.vx[i], toX * invD * 0.145f);
        pool.vy[i] = Mth.lerp(0.24f, pool.vy[i], toY * invD * 0.085f);
        pool.vz[i] = Mth.lerp(0.24f, pool.vz[i], toZ * invD * 0.145f);
      }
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
    int alpha = Math.round(235.0f * envFade);
    if (alpha <= 4) return;

    float s = pool.size[i];
    float shimmer = 0.22f + 0.25f * Math.abs(Mth.sin(animAge * 2.4f + pool.phase[i]));
    int wingAlpha = Math.round(135.0f * envFade);
    int bodyCol = (alpha << 24) | pool.rgb[i];
    int wingCol = (wingAlpha << 24) | 0xE8FAFF;

    float hSq = pool.vx[i] * pool.vx[i] + pool.vz[i] * pool.vz[i];
    float invH = (hSq > 1.0e-8f) ? Mth.invSqrt(hSq) : 0.0f;
    float fwdX = (invH > 0.0f) ? (pool.vx[i] * invH) : 1.0f;
    float fwdZ = (invH > 0.0f) ? (pool.vz[i] * invH) : 0.0f;
    float rightX = -fwdZ;
    float rightZ = fwdX;

    float bLen = s * 1.35f;
    float bHalfW = s * 0.14f;
    RawGeometry.vertex(consumer, poseMat, rx - fwdX * bLen - rightX * bHalfW, ry, rz - fwdZ * bLen - rightZ * bHalfW, bodyCol);
    RawGeometry.vertex(consumer, poseMat, rx - fwdX * bLen + rightX * bHalfW, ry, rz - fwdZ * bLen + rightZ * bHalfW, bodyCol);
    RawGeometry.vertex(consumer, poseMat, rx + fwdX * bLen + rightX * bHalfW, ry, rz + fwdZ * bLen + rightZ * bHalfW, bodyCol);
    RawGeometry.vertex(consumer, poseMat, rx + fwdX * bLen - rightX * bHalfW, ry, rz + fwdZ * bLen - rightZ * bHalfW, bodyCol);

    float wx = rightX * (s * 1.15f);
    float wz = rightZ * (s * 1.15f);
    float wy = shimmer * s;
    float front = s * 0.45f;
    float back = -s * 0.10f;
    RawGeometry.vertex(consumer, poseMat, rx + fwdX * back - wx,  ry + wy, rz + fwdZ * back - wz,  wingCol);
    RawGeometry.vertex(consumer, poseMat, rx + fwdX * front - wx, ry + wy, rz + fwdZ * front - wz, wingCol);
    RawGeometry.vertex(consumer, poseMat, rx + fwdX * front + wx, ry + wy, rz + fwdZ * front + wz, wingCol);
    RawGeometry.vertex(consumer, poseMat, rx + fwdX * back + wx,  ry + wy, rz + fwdZ * back + wz,  wingCol);
  }
}
