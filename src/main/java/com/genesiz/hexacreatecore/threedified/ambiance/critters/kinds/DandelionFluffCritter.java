package com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceFluidField;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.CritterPool;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class DandelionFluffCritter implements CritterKind {

  public static final DandelionFluffCritter INSTANCE = new DandelionFluffCritter();

  private DandelionFluffCritter() {}

  @Override
  public void trySpawn(
    ClientLevel level, Vec3 eyePos, RandomSource rng,
    CritterPool pool, int cap, Holder<Biome> biomeHolder,
    boolean isDuskOrNight, boolean isRaining, float temp
  ) {
    if (isRaining || temp < 0.20f || temp >= 1.75f) return;
    if (biomeHolder.is(BiomeTags.IS_OCEAN) || biomeHolder.is(BiomeTags.IS_DEEP_OCEAN) || biomeHolder.is(BiomeTags.IS_BADLANDS)) {
      return;
    }

    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    for (int attempt = 0; attempt < 6; attempt++) {
      float angle = rng.nextFloat() * Mth.TWO_PI;
      float dist = Mth.lerp(rng.nextFloat(), 2.5f, 16.0f);
      int wx = Mth.floor(eyePos.x + Mth.cos(angle) * dist);
      int wz = Mth.floor(eyePos.z + Mth.sin(angle) * dist);

      int topY = level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz);
      if (topY <= level.getMinBuildHeight() + 2) continue;

      int minScan = Math.max(level.getMinBuildHeight() + 1, topY - 12);
      for (int wy = topY - 1; wy >= minScan; wy--) {
        cursor.set(wx, wy, wz);
        BlockState st = level.getBlockState(cursor);
        if (st.isAir()) continue;

        boolean isDandelionOrMeadow = st.is(Blocks.DANDELION)
          || st.is(BlockTags.FLOWERS)
          || (st.is(BlockTags.REPLACEABLE_BY_TREES) && rng.nextFloat() < 0.35f);

        if (isDandelionOrMeadow) {
          int puffCount = st.is(Blocks.DANDELION) ? Mth.nextInt(rng, 2, 4) : 1;
          for (int i = 0; i < puffCount; i++) {
            int slot = pool.allocSlot(this, cap);
            if (slot < 0) return;

            float sx = wx + 0.5f + (rng.nextFloat() - 0.5f) * 1.2f;
            float sy = wy + 0.65f + rng.nextFloat() * 0.8f;
            float sz = wz + 0.5f + (rng.nextFloat() - 0.5f) * 1.2f;

            pool.px[slot] = pool.prevX[slot] = sx;
            pool.py[slot] = pool.prevY[slot] = sy;
            pool.pz[slot] = pool.prevZ[slot] = sz;
            pool.vx[slot] = (rng.nextFloat() - 0.5f) * 0.015f;
            pool.vy[slot] = 0.012f;
            pool.vz[slot] = (rng.nextFloat() - 0.5f) * 0.015f;
            pool.phase[slot] = rng.nextFloat() * Mth.TWO_PI;
            pool.speed[slot] = Mth.lerp(rng.nextFloat(), 0.035f, 0.065f);
            pool.size[slot] = Mth.lerp(rng.nextFloat(), 0.042f, 0.064f);
            pool.rgb[slot] = 0xFAF7EE;
            pool.age[slot] = 0;
            pool.maxAge[slot] = Mth.nextInt(rng, 260, 460);
          }
          return;
        }
        break;
      }
    }
  }

  @Override
  public void tick(
    CritterPool pool, int i, ClientLevel level, Vec3 eyePos,
    RandomSource rng, float simTicks,
    boolean hasWake, float wakeX, float wakeY, float wakeZ, float wakeSpeed
  ) {
    float t = simTicks * pool.speed[i] + pool.phase[i];
    AmbianceFluidField.sampleVelocity(level, pool.px[i], pool.py[i], pool.pz[i], simTicks, true, false, pool.fluidSample);

    // Gentle wind drift with delicate upward thermal updrafts and slow parachute descent
    float swayX = Mth.cos(t) * 0.014f + Mth.sin(t * 0.55f) * 0.008f;
    float swayZ = Mth.sin(t * 0.9f) * 0.014f + Mth.cos(t * 0.48f) * 0.008f;
    float updraftY = Mth.sin(t * 0.72f + pool.phase[i]) * 0.011f + 0.0015f;

    pool.vx[i] = Mth.lerp(0.08f, pool.vx[i], pool.fluidSample.x * 0.65f + swayX);
    pool.vy[i] = Mth.lerp(0.08f, pool.vy[i], pool.fluidSample.y * 0.45f + updraftY);
    pool.vz[i] = Mth.lerp(0.08f, pool.vz[i], pool.fluidSample.z * 0.65f + swayZ);

    // Sprinting past swirls the dandelion seeds into the player's slipstream
    if (hasWake) {
      pool.applyWakeScatter(i, wakeX, wakeY, wakeZ, wakeSpeed, 10.0f, 0.065f);
    }

    float nextX = pool.px[i] + pool.vx[i];
    float nextY = pool.py[i] + pool.vy[i];
    float nextZ = pool.pz[i] + pool.vz[i];

    pool.groundProbe.set(Mth.floor(nextX), Mth.floor(nextY), Mth.floor(nextZ));
    if (!level.getBlockState(pool.groundProbe).isAir()) {
      pool.maxAge[i] = Math.min(pool.maxAge[i], pool.age[i] + 15);
      pool.vx[i] = pool.vy[i] = pool.vz[i] = 0.0f;
      return;
    }

    pool.px[i] = nextX;
    pool.py[i] = nextY;
    pool.pz[i] = nextZ;
  }

  @Override
  public void render(
    CritterPool pool, int i, VertexConsumer consumer, Matrix4f poseMat,
    Vector3f camRight, Vector3f camUp,
    float rx, float ry, float rz, float animAge, float envFade
  ) {
    int pappusAlpha = Math.round(185.0f * envFade);
    if (pappusAlpha <= 4) return;

    float s = pool.size[i];
    float tilt = Mth.sin(animAge * 0.05f + pool.phase[i]) * 0.24f;
    float spin = animAge * 0.03f + pool.phase[i];

    int fluffCol = (pappusAlpha << 24) | 0xFCFBF5;
    int seedCol = (Math.round(235.0f * envFade) << 24) | 0x7A6242;

    // 1) Tiny dark-tan seed tip hanging below the parachute
    float stemTopY = ry + s * 0.10f;
    float stemBotY = ry - s * 0.42f;
    float stemTiltX = Mth.cos(spin) * (s * 0.18f) * tilt;
    float stemTiltZ = Mth.sin(spin) * (s * 0.18f) * tilt;
    CritterPool.pushBillboardQuad(
      consumer, poseMat,
      rx + stemTiltX * 0.5f, (stemTopY + stemBotY) * 0.5f, rz + stemTiltZ * 0.5f,
      camRight, camUp, s * 0.07f, s * 0.24f, seedCol
    );

    // 2) Crossed 3D feathery pappus tuft radiating upward like a tiny white umbrella
    float topY = ry + s * 0.46f;
    float rOut = s * 0.62f;
    float rIn = s * 0.08f;

    for (int arm = 0; arm < 2; arm++) {
      float ang = spin + arm * Mth.HALF_PI;
      float ax = Mth.cos(ang);
      float az = Mth.sin(ang);
      float px = -az * (s * 0.07f);
      float pz = ax * (s * 0.07f);

      // Arm A
      RawGeometry.vertex(consumer, poseMat, rx + ax * rIn - px,  stemTopY, rz + az * rIn - pz,  fluffCol);
      RawGeometry.vertex(consumer, poseMat, rx + ax * rIn + px,  stemTopY, rz + az * rIn + pz,  fluffCol);
      RawGeometry.vertex(consumer, poseMat, rx + ax * rOut + px, topY,     rz + az * rOut + pz, fluffCol);
      RawGeometry.vertex(consumer, poseMat, rx + ax * rOut - px, topY,     rz + az * rOut - pz, fluffCol);

      // Arm B (opposite side)
      RawGeometry.vertex(consumer, poseMat, rx - ax * rIn - px,  stemTopY, rz - az * rIn - pz,  fluffCol);
      RawGeometry.vertex(consumer, poseMat, rx - ax * rOut - px, topY,     rz - az * rOut - pz, fluffCol);
      RawGeometry.vertex(consumer, poseMat, rx - ax * rOut + px, topY,     rz - az * rOut + pz, fluffCol);
      RawGeometry.vertex(consumer, poseMat, rx - ax * rIn + px,  stemTopY, rz - az * rIn + pz,  fluffCol);
    }
  }
}

