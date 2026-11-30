package com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds;

import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceFluidField;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.CritterPool;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class FireflyCritter implements CritterKind {

  public static final FireflyCritter INSTANCE = new FireflyCritter();
  private static final int[] COLORS = { 0xC8FF4A, 0xD8FF68, 0xFFE25A };

  private FireflyCritter() {}

  @Override
  public void trySpawn(
    ClientLevel level, Vec3 eyePos, RandomSource rng,
    CritterPool pool, int cap, Holder<Biome> biomeHolder,
    boolean isDuskOrNight, boolean isRaining, float temp
  ) {
    if (!isDuskOrNight || isRaining || temp < 0.15f || biomeHolder.is(BiomeTags.IS_BADLANDS)) return;

    float angle = rng.nextFloat() * Mth.TWO_PI;
    float dist = Mth.lerp(rng.nextFloat(), 4.0f, 18.0f);
    int ax = Mth.floor(eyePos.x + Mth.cos(angle) * dist);
    int az = Mth.floor(eyePos.z + Mth.sin(angle) * dist);

    int topY = level.getHeight(Heightmap.Types.WORLD_SURFACE, ax, az);
    if (topY <= level.getMinBuildHeight() + 2) return;

    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    float anchorY = Float.NaN;
    boolean nearWaterOrFoliage = biomeHolder.is(Biomes.SWAMP)
      || biomeHolder.is(Biomes.MANGROVE_SWAMP)
      || biomeHolder.is(BiomeTags.HAS_SWAMP_HUT)
      || biomeHolder.is(BiomeTags.IS_RIVER)
      || biomeHolder.is(BiomeTags.IS_FOREST)
      || biomeHolder.is(BiomeTags.IS_JUNGLE);

    int scanMin = Math.max(level.getMinBuildHeight() + 1, topY - 18);
    for (int wy = topY - 1; wy >= scanMin; wy--) {
      cursor.set(ax, wy, az);
      BlockState st = level.getBlockState(cursor);
      if (st.isAir()) continue;
      if (!st.getFluidState().isEmpty()) {
        if (st.getFluidState().is(FluidTags.WATER)) {
          anchorY = wy + 1.0f;
          nearWaterOrFoliage = true;
        }
        break;
      }
      if (st.is(BlockTags.LEAVES) || st.is(BlockTags.FLOWERS) || st.is(BlockTags.REPLACEABLE_BY_TREES)) {
        nearWaterOrFoliage = true;
        continue;
      }
      if (st.isSolidRender(level, cursor)) {
        anchorY = wy + 1.0f;
        break;
      }
    }

    if (Float.isNaN(anchorY) || !nearWaterOrFoliage) return;

    int swarmCount = Mth.nextInt(rng, 3, 6);
    int color = COLORS[rng.nextInt(COLORS.length)];
    for (int i = 0; i < swarmCount; i++) {
      int slot = pool.allocSlot(this, cap);
      if (slot < 0) return;

      float fx = ax + (rng.nextFloat() - 0.5f) * 4.5f;
      float fz = az + (rng.nextFloat() - 0.5f) * 4.5f;
      float fy = anchorY + Mth.lerp(rng.nextFloat(), 0.45f, 2.4f);

      pool.px[slot] = pool.prevX[slot] = pool.startX[slot] = fx;
      pool.py[slot] = pool.prevY[slot] = pool.startY[slot] = fy;
      pool.pz[slot] = pool.prevZ[slot] = pool.startZ[slot] = fz;
      pool.vx[slot] = pool.vy[slot] = pool.vz[slot] = 0.0f;
      pool.phase[slot] = rng.nextFloat() * Mth.TWO_PI;
      pool.size[slot] = Mth.lerp(rng.nextFloat(), 0.024f, 0.036f);
      pool.rgb[slot] = color;
      pool.age[slot] = 0;
      pool.maxAge[slot] = Mth.nextInt(rng, 180, 340);
    }
  }

  @Override
  public void tick(
    CritterPool pool, int i, ClientLevel level, Vec3 eyePos,
    RandomSource rng, float simTicks,
    boolean hasWake, float wakeX, float wakeY, float wakeZ, float wakeSpeed
  ) {
    float t = simTicks * 0.06f + pool.phase[i];
    AmbianceFluidField.sampleVelocity(level, pool.px[i], pool.py[i], pool.pz[i], simTicks, true, false, pool.fluidSample);
    float targetVx = pool.fluidSample.x * 0.35f + Mth.cos(t) * 0.018f + (pool.startX[i] - pool.px[i]) * 0.004f;
    float targetVy = Mth.sin(t * 1.45f) * 0.014f;
    float targetVz = pool.fluidSample.z * 0.35f + Mth.sin(t * 0.85f) * 0.018f + (pool.startZ[i] - pool.pz[i]) * 0.004f;

    pool.vx[i] = Mth.lerp(0.12f, pool.vx[i], targetVx);
    pool.vy[i] = Mth.lerp(0.14f, pool.vy[i], targetVy);
    pool.vz[i] = Mth.lerp(0.12f, pool.vz[i], targetVz);
    if (hasWake) pool.applyWakeScatter(i, wakeX, wakeY, wakeZ, wakeSpeed, 7.5f, 0.035f);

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
    float pulseWave = Mth.sin(animAge * 0.14f + pool.phase[i]);
    float glow = Mth.clamp((pulseWave - 0.10f) / 0.90f, 0.0f, 1.0f);
    glow = glow * glow;
    int coreAlpha = Math.round(245.0f * glow * envFade);
    if (coreAlpha <= 3) return;

    int haloAlpha = Math.round(68.0f * glow * envFade);
    float s = pool.size[i];
    int color = pool.rgb[i];
    CritterPool.pushBillboardQuad(consumer, poseMat, rx, ry, rz, camRight, camUp, s * 2.6f, s * 2.6f, (haloAlpha << 24) | color);
    CritterPool.pushBillboardQuad(consumer, poseMat, rx, ry, rz, camRight, camUp, s, s, (coreAlpha << 24) | color);
  }
}
