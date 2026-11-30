package com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.CritterPool;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class AnnoyingBug implements CritterKind {

  public static final AnnoyingBug INSTANCE = new AnnoyingBug();
  private static final int[] COLORS = { 0x26211D, 0x332A22, 0x1E1B18 };

  private AnnoyingBug() {}

  @Override
  public void trySpawn(
    ClientLevel level, Vec3 eyePos, RandomSource rng,
    CritterPool pool, int cap, Holder<Biome> biomeHolder,
    boolean isDuskOrNight, boolean isRaining, float temp
  ) {
    if (isRaining || temp < 0.35f) return;

    boolean isSwampOrJungle = biomeHolder.is(Biomes.SWAMP)
      || biomeHolder.is(Biomes.MANGROVE_SWAMP)
      || biomeHolder.is(BiomeTags.HAS_SWAMP_HUT)
      || biomeHolder.is(BiomeTags.IS_JUNGLE);
    if (!isSwampOrJungle) return;

    float angle = rng.nextFloat() * Mth.TWO_PI;
    float dist = Mth.lerp(rng.nextFloat(), 2.5f, 10.0f);
    int wx = Mth.floor(eyePos.x + Mth.cos(angle) * dist);
    int wz = Mth.floor(eyePos.z + Mth.sin(angle) * dist);

    int topY = level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz);
    if (topY <= level.getMinBuildHeight() + 2) return;

    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(wx, topY - 1, wz);
    float spawnY = topY + Mth.lerp(rng.nextFloat(), 0.4f, 1.8f);
    if (level.getFluidState(cursor).is(FluidTags.WATER)) {
      spawnY = topY + Mth.lerp(rng.nextFloat(), 0.3f, 1.4f);
    }

    int count = Mth.nextInt(rng, 2, 4);
    for (int i = 0; i < count; i++) {
      int slot = pool.allocSlot(this, cap);
      if (slot < 0) return;

      float mx = wx + 0.5f + (rng.nextFloat() - 0.5f) * 1.8f;
      float my = spawnY + (rng.nextFloat() - 0.5f) * 0.6f;
      float mz = wz + 0.5f + (rng.nextFloat() - 0.5f) * 1.8f;

      pool.px[slot] = pool.prevX[slot] = mx;
      pool.py[slot] = pool.prevY[slot] = my;
      pool.pz[slot] = pool.prevZ[slot] = mz;
      pool.vx[slot] = pool.vy[slot] = pool.vz[slot] = 0.0f;
      // progress stores preferred orbit radius around the player's head
      pool.progress[slot] = Mth.lerp(rng.nextFloat(), 0.65f, 1.35f);
      pool.speed[slot] = (rng.nextBoolean() ? 1.0f : -1.0f) * Mth.lerp(rng.nextFloat(), 0.14f, 0.24f);
      pool.phase[slot] = rng.nextFloat() * Mth.TWO_PI;
      pool.size[slot] = Mth.lerp(rng.nextFloat(), 0.022f, 0.030f);
      pool.rgb[slot] = COLORS[rng.nextInt(COLORS.length)];
      pool.age[slot] = 0;
      pool.maxAge[slot] = Mth.nextInt(rng, 180, 320);
    }
  }

  @Override
  public void tick(
    CritterPool pool, int i, ClientLevel level, Vec3 eyePos,
    RandomSource rng, float simTicks,
    boolean hasWake, float wakeX, float wakeY, float wakeZ, float wakeSpeed
  ) {
    // Actively homes in on the player's head and orbits erratically around ear/eye level
    float orbitAng = pool.phase[i] + pool.age[i] * pool.speed[i];
    float jitterR = pool.progress[i] + Mth.sin(pool.age[i] * 0.41f + pool.phase[i]) * 0.28f;
    float targetX = (float) eyePos.x + Mth.cos(orbitAng) * jitterR;
    float targetY = (float) eyePos.y + Mth.sin(pool.age[i] * 0.33f + pool.phase[i] * 1.7f) * 0.38f;
    float targetZ = (float) eyePos.z + Mth.sin(orbitAng) * jitterR;

    float toX = targetX - pool.px[i];
    float toY = targetY - pool.py[i];
    float toZ = targetZ - pool.pz[i];

    // High-frequency erratic zig-zag micro-darts
    float buzzX = Mth.cos(pool.age[i] * 0.95f + pool.phase[i]) * 0.026f;
    float buzzY = Mth.sin(pool.age[i] * 1.15f + pool.phase[i]) * 0.020f;
    float buzzZ = Mth.sin(pool.age[i] * 0.88f + pool.phase[i]) * 0.026f;

    pool.vx[i] = Mth.lerp(0.16f, pool.vx[i], Mth.clamp(toX * 0.08f, -0.11f, 0.11f) + buzzX);
    pool.vy[i] = Mth.lerp(0.16f, pool.vy[i], Mth.clamp(toY * 0.08f, -0.08f, 0.08f) + buzzY);
    pool.vz[i] = Mth.lerp(0.16f, pool.vz[i], Mth.clamp(toZ * 0.08f, -0.11f, 0.11f) + buzzZ);

    // Swatting / sprinting knocks them back briefly before they come right back
    if (hasWake && wakeSpeed > 0.16f) {
      pool.applyWakeScatter(i, wakeX, wakeY, wakeZ, wakeSpeed, 4.0f, 0.08f);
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
    int bodyCol = (alpha << 24) | pool.rgb[i];
    int wingAlpha = Math.round(140.0f * envFade);
    int wingCol = (wingAlpha << 24) | 0xDCE8EE;

    float hSq = pool.vx[i] * pool.vx[i] + pool.vz[i] * pool.vz[i];
    float invH = (hSq > 1.0e-8f) ? Mth.invSqrt(hSq) : 0.0f;
    float fwdX = (invH > 0.0f) ? (pool.vx[i] * invH) : 1.0f;
    float fwdZ = (invH > 0.0f) ? (pool.vz[i] * invH) : 0.0f;
    float rightX = -fwdZ;
    float rightZ = fwdX;

    // Slender mosquito body + proboscis needle
    float bLen = s * 1.25f;
    float bHalfW = s * 0.14f;
    RawGeometry.vertex(consumer, poseMat, rx - fwdX * bLen - rightX * bHalfW, ry, czOrZero(rz) - fwdZ * bLen - rightZ * bHalfW, bodyCol);
    RawGeometry.vertex(consumer, poseMat, rx - fwdX * bLen + rightX * bHalfW, ry, czOrZero(rz) - fwdZ * bLen + rightZ * bHalfW, bodyCol);
    RawGeometry.vertex(consumer, poseMat, rx + fwdX * bLen + rightX * bHalfW, ry, czOrZero(rz) + fwdZ * bLen + rightZ * bHalfW, bodyCol);
    RawGeometry.vertex(consumer, poseMat, rx + fwdX * bLen - rightX * bHalfW, ry, czOrZero(rz) + fwdZ * bLen - rightZ * bHalfW, bodyCol);

    // High-frequency buzzing wings
    float flapAngle = Mth.sin(animAge * 3.1f + pool.phase[i]) * 0.95f + 0.30f;
    CritterPool.pushFlappingWings(consumer, poseMat, rx, ry, rz, pool.vx[i], pool.vz[i], s * 1.15f, flapAngle, wingCol);
  }

  private static float czOrZero(float v) {
    return v;
  }
}
