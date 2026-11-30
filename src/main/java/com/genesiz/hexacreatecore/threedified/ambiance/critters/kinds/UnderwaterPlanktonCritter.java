package com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds;

import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceFluidField;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.CritterPool;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class UnderwaterPlanktonCritter implements CritterKind {

  public static final UnderwaterPlanktonCritter INSTANCE = new UnderwaterPlanktonCritter();

  private static final int[] WARM_OCEAN_COLORS = { 0x6EF7E8, 0x8AFFC8, 0x72E4FF };
  private static final int[] DEEP_OCEAN_COLORS = { 0x3C88FF, 0x4CE0D2, 0x6A78FF };
  private static final int[] RIVER_SWAMP_COLORS = { 0x9CB870, 0xB8C98A, 0x7FA668 };

  private UnderwaterPlanktonCritter() {}

  @Override
  public void trySpawn(
    ClientLevel level, Vec3 eyePos, RandomSource rng,
    CritterPool pool, int cap, Holder<Biome> biomeHolder,
    boolean isDuskOrNight, boolean isRaining, float temp
  ) {
    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    for (int attempt = 0; attempt < 6; attempt++) {
      int wx = Mth.floor(eyePos.x) + rng.nextInt(25) - 12;
      int wy = Mth.floor(eyePos.y) + rng.nextInt(15) - 7;
      int wz = Mth.floor(eyePos.z) + rng.nextInt(25) - 12;
      cursor.set(wx, wy, wz);

      // Must be submerged inside water (and at least 1 block below the water surface)
      if (!level.getFluidState(cursor).is(FluidTags.WATER)) continue;
      if (!level.getFluidState(cursor.above()).is(FluidTags.WATER)) continue;

      Holder<Biome> localBiome = level.getBiome(cursor);
      int[] palette;
      if (localBiome.is(Biomes.WARM_OCEAN) || localBiome.is(Biomes.LUKEWARM_OCEAN) || localBiome.is(Biomes.DEEP_LUKEWARM_OCEAN)) {
        palette = WARM_OCEAN_COLORS;
      } else if (localBiome.is(BiomeTags.IS_DEEP_OCEAN) || localBiome.is(BiomeTags.IS_OCEAN)) {
        palette = DEEP_OCEAN_COLORS;
      } else {
        palette = RIVER_SWAMP_COLORS;
      }

      int skyLight = level.getBrightness(LightLayer.SKY, cursor);
      int blockLight = level.getBrightness(LightLayer.BLOCK, cursor);
      boolean bioluminescent = (isDuskOrNight || skyLight <= 4)
        && (localBiome.is(BiomeTags.IS_OCEAN) || localBiome.is(BiomeTags.IS_DEEP_OCEAN));

      int count = Mth.nextInt(rng, 3, 6);
      int color = palette[rng.nextInt(palette.length)];

      for (int i = 0; i < count; i++) {
        int slot = pool.allocSlot(this, cap);
        if (slot < 0) return;

        float px = wx + 0.5f + (rng.nextFloat() - 0.5f) * 2.4f;
        float py = wy + 0.5f + (rng.nextFloat() - 0.5f) * 1.8f;
        float pz = wz + 0.5f + (rng.nextFloat() - 0.5f) * 2.4f;

        pool.px[slot] = pool.prevX[slot] = px;
        pool.py[slot] = pool.prevY[slot] = py;
        pool.pz[slot] = pool.prevZ[slot] = pz;
        pool.vx[slot] = pool.vy[slot] = pool.vz[slot] = 0.0f;
        pool.phase[slot] = rng.nextFloat() * Mth.TWO_PI;
        pool.speed[slot] = Mth.lerp(rng.nextFloat(), 0.03f, 0.06f);
        pool.size[slot] = Mth.lerp(rng.nextFloat(), 0.012f, 0.022f);
        // Store bioluminescence flag in top byte of rgb
        int glowTag = bioluminescent ? 255 : Math.max(90, Math.max(skyLight, blockLight) * 16);
        pool.rgb[slot] = (glowTag << 24) | color;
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
    AmbianceFluidField.sampleVelocity(level, pool.px[i], pool.py[i], pool.pz[i], simTicks, false, true, pool.fluidSample);

    float driftX = pool.fluidSample.x * 0.45f + Mth.cos(t) * 0.006f;
    float driftY = pool.fluidSample.y * 0.45f + Mth.sin(t * 1.3f) * 0.005f;
    float driftZ = pool.fluidSample.z * 0.45f + Mth.sin(t * 0.85f) * 0.006f;

    pool.vx[i] = Mth.lerp(0.10f, pool.vx[i], driftX);
    pool.vy[i] = Mth.lerp(0.10f, pool.vy[i], driftY);
    pool.vz[i] = Mth.lerp(0.10f, pool.vz[i], driftZ);

    // Swimming through plankton swirls them gently in the water current
    if (hasWake) {
      pool.applyWakeScatter(i, wakeX, wakeY, wakeZ, wakeSpeed, 8.0f, 0.032f);
    }

    float nextX = pool.px[i] + pool.vx[i];
    float nextY = pool.py[i] + pool.vy[i];
    float nextZ = pool.pz[i] + pool.vz[i];

    // Despawn smoothly if plankton drifts out of water
    if ((pool.age[i] & 3) == 0) {
      pool.groundProbe.set(Mth.floor(nextX), Mth.floor(nextY), Mth.floor(nextZ));
      if (!level.getFluidState(pool.groundProbe).is(FluidTags.WATER)) {
        pool.maxAge[i] = Math.min(pool.maxAge[i], pool.age[i] + 12);
        return;
      }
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
    int packed = pool.rgb[i];
    int glowTag = (packed >>> 24) & 0xFF;
    boolean bioluminescent = glowTag >= 250;

    float pulse = bioluminescent
      ? (0.45f + 0.55f * Math.max(0.0f, Mth.sin(animAge * 0.11f + pool.phase[i])))
      : (glowTag / 255.0f) * (0.75f + 0.25f * Mth.sin(animAge * 0.08f + pool.phase[i]));

    int coreAlpha = Math.round((bioluminescent ? 215.0f : 155.0f) * pulse * envFade);
    if (coreAlpha <= 3) return;

    float s = pool.size[i];
    int color = packed & 0x00FFFFFF;

    if (bioluminescent) {
      int haloAlpha = Math.round(52.0f * pulse * envFade);
      CritterPool.pushBillboardQuad(consumer, poseMat, rx, ry, rz, camRight, camUp, s * 2.5f, s * 2.5f, (haloAlpha << 24) | color);
    }
    CritterPool.pushBillboardQuad(consumer, poseMat, rx, ry, rz, camRight, camUp, s, s, (coreAlpha << 24) | color);
  }
}
