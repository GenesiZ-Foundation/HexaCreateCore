package com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.ambiance.NaturalGroundClassifier;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.CritterPool;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class ButterflyCritter implements CritterKind {

  public static final ButterflyCritter INSTANCE = new ButterflyCritter();

  private static final int[] BODY_COLORS = {
    0x181512, // Soft charcoal black
    0x181512, // Soft charcoal black (weighted)
    0x36261B, // Earthy dark brown
    0x36261B, // Earthy dark brown (weighted)
    0x4A4744, // Muted gray
    0xB89F48, // Soft ochre yellow
    0xCFCBC0, // Warm cream-white
    0x275761  // Muted slate teal
  };

  private ButterflyCritter() {}

  @Override
  public void trySpawn(
    ClientLevel level, Vec3 eyePos, RandomSource rng,
    CritterPool pool, int cap, Holder<Biome> biomeHolder,
    boolean isDuskOrNight, boolean isRaining, float temp
  ) {
    if (isDuskOrNight || isRaining || temp < 0.20f || temp >= 1.85f) return;

    float angle = rng.nextFloat() * Mth.TWO_PI;
    float dist = Mth.lerp(rng.nextFloat(), 3.0f, 15.0f);
    int wx = Mth.floor(eyePos.x + Mth.cos(angle) * dist);
    int wz = Mth.floor(eyePos.z + Mth.sin(angle) * dist);

    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    int groundY = NaturalGroundClassifier.findNaturalSurfaceY(level, wx, wz, 24, cursor);
    if (groundY == Integer.MIN_VALUE) return;

    int count = Mth.nextInt(rng, 1, 3);
    for (int i = 0; i < count; i++) {
      int slot = pool.allocSlot(this, cap);
      if (slot < 0) return;

      // Muted, natural saturation and brightness to blend with vanilla textures
      float hue = rng.nextFloat();
      float sat = Mth.lerp(rng.nextFloat(), 0.42f, 0.66f);
      float val = Mth.lerp(rng.nextFloat(), 0.66f, 0.84f);
      int baseRgb = Mth.hsvToRgb(hue, sat, val) & 0x00FFFFFF;

      float bx = wx + 0.5f + (rng.nextFloat() - 0.5f) * 2.5f;
      float bz = wz + 0.5f + (rng.nextFloat() - 0.5f) * 2.5f;
      float by = groundY + 1.0f + Mth.lerp(rng.nextFloat(), 0.6f, 2.2f);

      pool.px[slot] = pool.prevX[slot] = pool.startX[slot] = pool.endX[slot] = bx;
      pool.py[slot] = pool.prevY[slot] = pool.startY[slot] = pool.endY[slot] = by;
      pool.pz[slot] = pool.prevZ[slot] = pool.startZ[slot] = pool.endZ[slot] = bz;
      pool.vx[slot] = (rng.nextFloat() - 0.5f) * 0.04f;
      pool.vy[slot] = 0.0f;
      pool.vz[slot] = (rng.nextFloat() - 0.5f) * 0.04f;
      pool.stateTimer[slot] = 0;
      pool.phase[slot] = rng.nextFloat() * Mth.TWO_PI;
      pool.speed[slot] = Mth.lerp(rng.nextFloat(), 0.65f, 0.90f);
      pool.size[slot] = Mth.lerp(rng.nextFloat(), 0.068f, 0.094f);
      pool.rgb[slot] = (200 << 24) | baseRgb;
      pool.age[slot] = 0;
      pool.maxAge[slot] = Mth.nextInt(rng, 220, 420);
    }
  }

  @Override
  public void tick(
    CritterPool pool, int i, ClientLevel level, Vec3 eyePos,
    RandomSource rng, float simTicks,
    boolean hasWake, float wakeX, float wakeY, float wakeZ, float wakeSpeed
  ) {
    if (hasWake) {
      pool.applyWakeScatter(i, wakeX, wakeY, wakeZ, wakeSpeed, 9.0f, 0.055f);
    }

    // Update local sky/block shade factor every 4 ticks so shaded canopies dim the butterfly naturally
    if ((pool.age[i] & 3) == 0) {
      pool.groundProbe.set(Mth.floor(pool.px[i]), Mth.floor(pool.py[i]), Mth.floor(pool.pz[i]));
      int sky = level.getBrightness(LightLayer.SKY, pool.groundProbe);
      int block = level.getBrightness(LightLayer.BLOCK, pool.groundProbe);
      int maxLight = Math.max(sky, block);
      int shadeByte = Math.round(Mth.lerp(maxLight / 15.0f, 110.0f, 235.0f));
      pool.rgb[i] = (shadeByte << 24) | (pool.rgb[i] & 0x00FFFFFF);
    }

    if (pool.stateTimer[i] > 0) {
      pool.stateTimer[i]--;
      pool.vx[i] *= 0.6f;
      pool.vy[i] *= 0.6f;
      pool.vz[i] *= 0.6f;
      return;
    }

    float toX = pool.endX[i] - pool.px[i];
    float toY = pool.endY[i] - pool.py[i];
    float toZ = pool.endZ[i] - pool.pz[i];
    float distSq = toX * toX + toY * toY + toZ * toZ;

    if (distSq < 0.25f) {
      pool.groundProbe.set(Mth.floor(pool.px[i]), Mth.floor(pool.py[i] - 0.35f), Mth.floor(pool.pz[i]));
      BlockState below = level.getBlockState(pool.groundProbe);
      if (below.is(BlockTags.FLOWERS) || below.is(BlockTags.LEAVES)) {
        pool.stateTimer[i] = Mth.nextInt(rng, 35, 75);
      }
      float ang = rng.nextFloat() * Mth.TWO_PI;
      float r = Mth.lerp(rng.nextFloat(), 1.5f, 4.5f);
      pool.endX[i] = pool.startX[i] + Mth.cos(ang) * r;
      pool.endZ[i] = pool.startZ[i] + Mth.sin(ang) * r;
      pool.endY[i] = pool.startY[i] + (rng.nextFloat() - 0.4f) * 1.6f;
    } else {
      float invD = Mth.invSqrt(distSq);
      float flutter = Mth.sin(pool.age[i] * pool.speed[i] + pool.phase[i]);
      float sideX = -toZ * invD;
      float sideZ = toX * invD;
      pool.vx[i] = Mth.lerp(0.10f, pool.vx[i], toX * invD * 0.048f + sideX * flutter * 0.032f);
      pool.vy[i] = Mth.lerp(0.14f, pool.vy[i], toY * invD * 0.035f + Math.abs(flutter) * 0.018f - 0.006f);
      pool.vz[i] = Mth.lerp(0.10f, pool.vz[i], toZ * invD * 0.048f + sideZ * flutter * 0.032f);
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
    int alpha = Math.round(238.0f * envFade);
    if (alpha <= 4) return;

    int packed = pool.rgb[i];
    float shade = ((packed >>> 24) & 0xFF) / 255.0f;
    if (shade <= 0.01f) shade = 0.80f;

    float flapFreq = (pool.stateTimer[i] > 0) ? 0.18f : pool.speed[i];
    float flapAngle = Mth.sin(animAge * flapFreq + pool.phase[i]) * 1.05f + 0.25f;

    int shadedWingRgb = scaleRgb(packed & 0x00FFFFFF, shade);
    int wingCol = (alpha << 24) | shadedWingRgb;

    int bodyIdx = Math.abs(Math.round(pool.phase[i] * 100.0f)) % BODY_COLORS.length;
    int shadedBodyRgb = scaleRgb(BODY_COLORS[bodyIdx], shade);
    int bodyCol = (alpha << 24) | shadedBodyRgb;

    pushButterfly3D(consumer, poseMat, rx, ry, rz, pool.vx[i], pool.vz[i], pool.size[i], flapAngle, bodyCol, wingCol);
  }

  private static int scaleRgb(int rgb, float mult) {
    int r = Mth.clamp(Math.round(((rgb >> 16) & 0xFF) * mult), 0, 255);
    int g = Mth.clamp(Math.round(((rgb >> 8) & 0xFF) * mult), 0, 255);
    int b = Mth.clamp(Math.round((rgb & 0xFF) * mult), 0, 255);
    return (r << 16) | (g << 8) | b;
  }

  private static void pushButterfly3D(
    VertexConsumer vc, Matrix4f mat,
    float cx, float cy, float cz,
    float velX, float velZ, float s, float flapAngle,
    int bodyCol, int wingCol
  ) {
    float hSq = velX * velX + velZ * velZ;
    float invH = (hSq > 1.0e-8f) ? Mth.invSqrt(hSq) : 0.0f;
    float fwdX = (invH > 0.0f) ? (velX * invH) : 1.0f;
    float fwdZ = (invH > 0.0f) ? (velZ * invH) : 0.0f;
    float rightX = -fwdZ;
    float rightZ = fwdX;

    float bodyHalfLen = s * 0.65f;
    float bodyHalfW = s * 0.11f;
    float bodyHalfH = s * 0.11f;
    pushBodyBox(vc, mat, cx, cy, cz, fwdX, fwdZ, rightX, rightZ, bodyHalfLen, bodyHalfW, bodyHalfH, bodyCol);

    float span = Mth.cos(flapAngle) * s;
    float lift = Mth.sin(flapAngle) * s;
    float wingHalfLen = s * 0.85f;

    float fx = fwdX * wingHalfLen;
    float fz = fwdZ * wingHalfLen;
    float hingeRX = rightX * bodyHalfW;
    float hingeRZ = rightZ * bodyHalfW;
    float tipRX = rightX * (bodyHalfW + span);
    float tipRZ = rightZ * (bodyHalfW + span);

    // Right wing
    RawGeometry.vertex(vc, mat, cx - fx + hingeRX, cy,        cz - fz + hingeRZ, wingCol);
    RawGeometry.vertex(vc, mat, cx + fx + hingeRX, cy,        cz + fz + hingeRZ, wingCol);
    RawGeometry.vertex(vc, mat, cx + fx + tipRX,   cy + lift, cz + fz + tipRZ,   wingCol);
    RawGeometry.vertex(vc, mat, cx - fx + tipRX,   cy + lift, cz - fz + tipRZ,   wingCol);

    // Left wing
    RawGeometry.vertex(vc, mat, cx - fx - hingeRX, cy,        cz - fz - hingeRZ, wingCol);
    RawGeometry.vertex(vc, mat, cx - fx - tipRX,   cy + lift, cz - fz - tipRZ,   wingCol);
    RawGeometry.vertex(vc, mat, cx + fx - tipRX,   cy + lift, cz + fz - tipRZ,   wingCol);
    RawGeometry.vertex(vc, mat, cx + fx - hingeRX, cy,        cz + fz - hingeRZ, wingCol);
  }

  private static void pushBodyBox(
    VertexConsumer vc, Matrix4f mat,
    float cx, float cy, float cz,
    float fwdX, float fwdZ, float rightX, float rightZ,
    float halfLen, float halfW, float halfH, int col
  ) {
    float fx = fwdX * halfLen, fz = fwdZ * halfLen;
    float rx = rightX * halfW, rz = rightZ * halfW;
    float y0 = cy - halfH;
    float y1 = cy + halfH;

    RawGeometry.vertex(vc, mat, cx - fx - rx, y1, cz - fz - rz, col);
    RawGeometry.vertex(vc, mat, cx - fx + rx, y1, cz - fz + rz, col);
    RawGeometry.vertex(vc, mat, cx + fx + rx, y1, cz + fz + rz, col);
    RawGeometry.vertex(vc, mat, cx + fx - rx, y1, cz + fz - rz, col);

    RawGeometry.vertex(vc, mat, cx - fx - rx, y0, cz - fz - rz, col);
    RawGeometry.vertex(vc, mat, cx + fx - rx, y0, cz + fz - rz, col);
    RawGeometry.vertex(vc, mat, cx + fx + rx, y0, cz + fz + rz, col);
    RawGeometry.vertex(vc, mat, cx - fx + rx, y0, cz - fz + rz, col);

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

