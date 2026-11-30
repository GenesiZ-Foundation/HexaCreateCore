package com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.ambiance.NaturalGroundClassifier;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.CritterPool;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class SandCrabCritter implements CritterKind {

  public static final SandCrabCritter INSTANCE = new SandCrabCritter();
  private static final int[] COLORS = { 0xC89B6E, 0xD4825A, 0xB88B64, 0xDFB78C, 0xB5684C };

  private SandCrabCritter() {}

  @Override
  public void trySpawn(
    ClientLevel level, Vec3 eyePos, RandomSource rng,
    CritterPool pool, int cap, Holder<Biome> biomeHolder,
    boolean isDuskOrNight, boolean isRaining, float temp
  ) {
    if (isRaining || temp < 0.15f) return;

    float angle = rng.nextFloat() * Mth.TWO_PI;
    float dist = Mth.lerp(rng.nextFloat(), 3.0f, 15.0f);
    int wx = Mth.floor(eyePos.x + Mth.cos(angle) * dist);
    int wz = Mth.floor(eyePos.z + Mth.sin(angle) * dist);

    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    int groundY = NaturalGroundClassifier.findNaturalSurfaceY(level, wx, wz, 20, cursor);
    if (groundY == Integer.MIN_VALUE) return;

    cursor.set(wx, groundY, wz);
    BlockState groundState = level.getBlockState(cursor);
    boolean isShoreBiome = biomeHolder.is(BiomeTags.IS_BEACH) || biomeHolder.is(Biomes.STONY_SHORE);
    boolean isSandOrGravel = groundState.is(BlockTags.SAND)
      || groundState.is(net.minecraft.world.level.block.Blocks.GRAVEL)
      || groundState.is(net.minecraft.world.level.block.Blocks.SUSPICIOUS_GRAVEL);
    if (!isShoreBiome && !isSandOrGravel) return;

    // Require water within 5 blocks horizontally so crabs stay along shorelines
    boolean nearWater = false;
    for (Direction dir : Direction.Plane.HORIZONTAL) {
      for (int step = 1; step <= 5; step++) {
        cursor.set(wx + dir.getStepX() * step, groundY, wz + dir.getStepZ() * step);
        if (level.getFluidState(cursor).is(FluidTags.WATER)) {
          nearWater = true;
          break;
        }
      }
      if (nearWater) break;
    }
    if (!nearWater) return;

    int count = Mth.nextInt(rng, 2, 4);
    for (int i = 0; i < count; i++) {
      int slot = pool.allocSlot(this, cap);
      if (slot < 0) return;

      float cx = wx + 0.5f + (rng.nextFloat() - 0.5f) * 2.2f;
      float cz = wz + 0.5f + (rng.nextFloat() - 0.5f) * 2.2f;
      float facing = rng.nextFloat() * Mth.TWO_PI;

      pool.px[slot] = pool.prevX[slot] = cx;
      pool.py[slot] = pool.prevY[slot] = groundY + 1.015f;
      pool.pz[slot] = pool.prevZ[slot] = cz;
      // Store facing direction in startX/startZ
      pool.startX[slot] = Mth.cos(facing);
      pool.startZ[slot] = Mth.sin(facing);
      pool.vx[slot] = 0.0f;
      pool.vy[slot] = 0.0f;
      pool.vz[slot] = 0.0f;
      pool.speed[slot] = rng.nextBoolean() ? 1.0f : -1.0f;
      pool.stateTimer[slot] = Mth.nextInt(rng, 10, 28);
      pool.phase[slot] = rng.nextFloat() * Mth.TWO_PI;
      pool.size[slot] = Mth.lerp(rng.nextFloat(), 0.042f, 0.058f);
      pool.rgb[slot] = COLORS[rng.nextInt(COLORS.length)];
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
    float fwdX = pool.startX[i];
    float fwdZ = pool.startZ[i];
    float sideX = -fwdZ;
    float sideZ = fwdX;

    // Flee sideways if player walks near
    boolean fleeing = false;
    if (hasWake && Math.abs(pool.py[i] - wakeY) < 1.8f) {
      float dx = pool.px[i] - wakeX;
      float dz = pool.pz[i] - wakeZ;
      float dSq = dx * dx + dz * dz;
      if (dSq < 16.0f && dSq > 1.0e-4f) {
        fleeing = true;
        float sideDot = dx * sideX + dz * sideZ;
        pool.speed[i] = (sideDot >= 0.0f) ? 1.0f : -1.0f;
        pool.stateTimer[i] = 16;
      }
    }

    if (pool.stateTimer[i] > 0) {
      pool.stateTimer[i]--;
      float moveSpeed = fleeing ? 0.085f : 0.036f;
      float nextX = pool.px[i] + sideX * pool.speed[i] * moveSpeed;
      float nextZ = pool.pz[i] + sideZ * pool.speed[i] * moveSpeed;

      int surfY = NaturalGroundClassifier.findNaturalSurfaceY(
        level, Mth.floor(nextX), Mth.floor(nextZ), 20, pool.groundProbe
      );
      if (surfY == Integer.MIN_VALUE || Math.abs((surfY + 1.015f) - pool.py[i]) > 1.25f) {
        pool.speed[i] = -pool.speed[i];
        pool.stateTimer[i] = 0;
        pool.vx[i] = pool.vz[i] = 0.0f;
      } else {
        pool.vx[i] = nextX - pool.px[i];
        pool.vz[i] = nextZ - pool.pz[i];
        pool.px[i] = nextX;
        pool.py[i] = Mth.lerp(0.5f, pool.py[i], surfY + 1.015f);
        pool.pz[i] = nextZ;
      }
    } else {
      pool.vx[i] *= 0.4f;
      pool.vz[i] *= 0.4f;
      if (rng.nextFloat() < 0.08f) {
        if (rng.nextFloat() < 0.45f) pool.speed[i] = -pool.speed[i];
        pool.stateTimer[i] = Mth.nextInt(rng, 8, 22);
      }
    }
  }
  @Override
  public void render(
    CritterPool pool, int i, VertexConsumer consumer, Matrix4f poseMat,
    Vector3f camRight, Vector3f camUp,
    float rx, float ry, float rz, float animAge, float envFade
  ) {
    int alpha = Math.round(245.0f * envFade);
    if (alpha <= 4) return;

    int shellCol = (alpha << 24) | pool.rgb[i];
    int clawCol = (alpha << 24) | 0xE6C49E;
    int eyeCol = (alpha << 24) | 0x14100E;

    float fwdX = pool.startX[i];
    float fwdZ = pool.startZ[i];
    boolean moving = (pool.vx[i] * pool.vx[i] + pool.vz[i] * pool.vz[i]) > 1.0e-6f;
    float legCycle = moving ? Mth.sin(animAge * 1.8f + pool.phase[i]) : 0.0f;

    pushCrab3D(consumer, poseMat, rx, ry, rz, fwdX, fwdZ, pool.size[i], legCycle, shellCol, clawCol, eyeCol);
  }

  private static void pushCrab3D(
    VertexConsumer vc, Matrix4f mat,
    float cx, float cy, float cz,
    float fwdX, float fwdZ, float s, float legCycle,
    int shellCol, int clawCol, int eyeCol
  ) {
    float rightX = -fwdZ;
    float rightZ = fwdX;

    // Wide, flat 3D crab carapace
    float halfLen = s * 0.58f;
    float halfW = s * 0.85f;
    float halfH = s * 0.24f;
    pushFlatBox(vc, mat, cx, cy + halfH, cz, fwdX, fwdZ, rightX, rightZ, halfLen, halfW, halfH, shellCol);

    // Two tiny dark eyes on front edge
    float eyeY = cy + halfH * 2.25f;
    float eyeFwd = halfLen * 0.75f;
    float eyeSide = halfW * 0.35f;
    float es = s * 0.10f;
    pushFlatBox(vc, mat, cx + fwdX * eyeFwd + rightX * eyeSide, eyeY, cz + fwdZ * eyeFwd + rightZ * eyeSide, fwdX, fwdZ, rightX, rightZ, es, es, es, eyeCol);
    pushFlatBox(vc, mat, cx + fwdX * eyeFwd - rightX * eyeSide, eyeY, cz + fwdZ * eyeFwd - rightZ * eyeSide, fwdX, fwdZ, rightX, rightZ, es, es, es, eyeCol);

    // Front pincers
    float clawY = cy + halfH * 0.9f;
    float clawFwd = halfLen * 1.25f;
    float clawSide = halfW * 0.65f;
    pushFlatBox(vc, mat, cx + fwdX * clawFwd + rightX * clawSide, clawY, cz + fwdZ * clawFwd + rightZ * clawSide, fwdX, fwdZ, rightX, rightZ, s * 0.28f, s * 0.18f, s * 0.14f, clawCol);
    pushFlatBox(vc, mat, cx + fwdX * clawFwd - rightX * clawSide, clawY, cz + fwdZ * clawFwd - rightZ * clawSide, fwdX, fwdZ, rightX, rightZ, s * 0.28f, s * 0.18f, s * 0.14f, clawCol);

    // Scuttling side legs (left & right quads)
    float legShift = legCycle * (s * 0.22f);
    float legSpan = halfW * 1.48f;
    float legLen = halfLen * 0.72f;
    float legY = cy + halfH * 0.45f;

    RawGeometry.vertex(vc, mat, cx - fwdX * legLen + rightX * halfW + fwdX * legShift, legY, cz - fwdZ * legLen + rightZ * halfW + fwdZ * legShift, clawCol);
    RawGeometry.vertex(vc, mat, cx + fwdX * legLen + rightX * halfW + fwdX * legShift, legY, cz + fwdZ * legLen + rightZ * halfW + fwdZ * legShift, clawCol);
    RawGeometry.vertex(vc, mat, cx + fwdX * legLen + rightX * legSpan - fwdX * legShift, cy, cz + fwdZ * legLen + rightZ * legSpan - fwdZ * legShift, clawCol);
    RawGeometry.vertex(vc, mat, cx - fwdX * legLen + rightX * legSpan - fwdX * legShift, cy, cz - fwdZ * legLen + rightZ * legSpan - fwdZ * legShift, clawCol);

    RawGeometry.vertex(vc, mat, cx - fwdX * legLen - rightX * halfW - fwdX * legShift, legY, cz - fwdZ * legLen - rightZ * halfW - fwdZ * legShift, clawCol);
    RawGeometry.vertex(vc, mat, cx - fwdX * legLen - rightX * legSpan + fwdX * legShift, cy, cz - fwdZ * legLen - rightZ * legSpan + fwdZ * legShift, clawCol);
    RawGeometry.vertex(vc, mat, cx + fwdX * legLen - rightX * legSpan + fwdX * legShift, cy, cz + fwdZ * legLen - rightZ * legSpan + fwdZ * legShift, clawCol);
    RawGeometry.vertex(vc, mat, cx + fwdX * legLen - rightX * halfW - fwdX * legShift, legY, cz + fwdZ * legLen - rightZ * halfW - fwdZ * legShift, clawCol);
  }

  private static void pushFlatBox(
    VertexConsumer vc, Matrix4f mat,
    float cx, float cy, float cz,
    float fwdX, float fwdZ, float rightX, float rightZ,
    float halfLen, float halfW, float halfH, int col
  ) {
    float fx = fwdX * halfLen, fz = fwdZ * halfLen;
    float rx = rightX * halfW, rz = rightZ * halfW;
    float y0 = cy - halfH, y1 = cy + halfH;

    RawGeometry.vertex(vc, mat, cx - fx - rx, y1, cz - fz - rz, col);
    RawGeometry.vertex(vc, mat, cx - fx + rx, y1, cz - fz + rz, col);
    RawGeometry.vertex(vc, mat, cx + fx + rx, y1, cz + fz + rz, col);
    RawGeometry.vertex(vc, mat, cx + fx - rx, y1, cz + fz - rz, col);

    RawGeometry.vertex(vc, mat, cx - fx + rx, y0, cz - fz + rz, col);
    RawGeometry.vertex(vc, mat, cx + fx + rx, y0, cz + fz + rz, col);
    RawGeometry.vertex(vc, mat, cx + fx + rx, y1, cz + fz + rz, col);
    RawGeometry.vertex(vc, mat, cx - fx + rx, y1, cz - fz + rz, col);

    RawGeometry.vertex(vc, mat, cx - fx - rx, y0, cz - fz - rz, col);
    RawGeometry.vertex(vc, mat, cx - fx - rx, y1, cz - fz - rz, col);
    RawGeometry.vertex(vc, mat, cx + fx - rx, y1, cz + fz - rz, col);
    RawGeometry.vertex(vc, mat, cx + fx - rx, y0, cz + fz - rz, col);

    RawGeometry.vertex(vc, mat, cx + fx - rx, y0, cz + fz - rz, col);
    RawGeometry.vertex(vc, mat, cx + fx + rx, y0, cz + fz + rz, col);
    RawGeometry.vertex(vc, mat, cx + fx + rx, y1, cz + fz + rz, col);
    RawGeometry.vertex(vc, mat, cx + fx - rx, y1, cz + fz - rz, col);

    RawGeometry.vertex(vc, mat, cx - fx - rx, y0, cz - fz - rz, col);
    RawGeometry.vertex(vc, mat, cx - fx - rx, y1, cz - fz - rz, col);
    RawGeometry.vertex(vc, mat, cx - fx + rx, y1, cz - fz + rz, col);
    RawGeometry.vertex(vc, mat, cx - fx + rx, y0, cz - fz + rz, col);
  }
}

