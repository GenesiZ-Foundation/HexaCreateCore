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
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class FishSchoolCritter implements CritterKind {

  public static final FishSchoolCritter INSTANCE = new FishSchoolCritter();

  private static final int[] WARM_SCHOOL_COLORS = { 0x4CE8D8, 0xFF9B54, 0x62D2FF, 0xFFE066 };
  private static final int[] OCEAN_SCHOOL_COLORS = { 0x7CA8CC, 0x6694BA, 0x8EB8D8 };
  private static final int[] RIVER_SCHOOL_COLORS = { 0x8FA876, 0xA4B586, 0x7D9668 };

  private FishSchoolCritter() {}

  @Override
  public void trySpawn(
    ClientLevel level, Vec3 eyePos, RandomSource rng,
    CritterPool pool, int cap, Holder<Biome> biomeHolder,
    boolean isDuskOrNight, boolean isRaining, float temp
  ) {
    // Only spawn synchronized fish schools when the player IS submerged underwater
    if (!level.getFluidState(BlockPos.containing(eyePos)).is(FluidTags.WATER)) return;

    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    for (int attempt = 0; attempt < 6; attempt++) {
      float angle = rng.nextFloat() * Mth.TWO_PI;
      float dist = Mth.lerp(rng.nextFloat(), 3.0f, 13.0f);
      int wx = Mth.floor(eyePos.x + Mth.cos(angle) * dist);
      int wy = Mth.floor(eyePos.y + (rng.nextFloat() - 0.5f) * 5.0f);
      int wz = Mth.floor(eyePos.z + Mth.sin(angle) * dist);

      cursor.set(wx, wy, wz);
      if (!level.getFluidState(cursor).is(FluidTags.WATER)) continue;
      if (!level.getFluidState(cursor.above()).is(FluidTags.WATER)) continue;

      Holder<Biome> localBiome = level.getBiome(cursor);
      int[] palette;
      if (localBiome.is(Biomes.WARM_OCEAN) || localBiome.is(Biomes.LUKEWARM_OCEAN) || localBiome.is(Biomes.DEEP_LUKEWARM_OCEAN)) {
        palette = WARM_SCHOOL_COLORS;
      } else if (localBiome.is(BiomeTags.IS_OCEAN) || localBiome.is(BiomeTags.IS_DEEP_OCEAN)) {
        palette = OCEAN_SCHOOL_COLORS;
      } else {
        palette = RIVER_SCHOOL_COLORS;
      }

      // Shared school parameters so all fish swim in tight synchronized unison (bait ball)
      int schoolCount = Mth.nextInt(rng, 14, 22);
      float schoolCenterX = wx + 0.5f;
      float schoolCenterY = wy + 0.5f;
      float schoolCenterZ = wz + 0.5f;
      float schoolHeading = rng.nextFloat() * Mth.TWO_PI;
      float schoolPhase = rng.nextFloat() * Mth.TWO_PI;
      float schoolSpeed = Mth.lerp(rng.nextFloat(), 0.042f, 0.058f);
      int schoolColor = palette[rng.nextInt(palette.length)];
      int maxLife = Mth.nextInt(rng, 280, 460);

      for (int i = 0; i < schoolCount; i++) {
        int slot = pool.allocSlot(this, cap);
        if (slot < 0) return;

        // Spherical bait-ball formation offset around the shared school center
        float u = rng.nextFloat() * 2.0f - 1.0f;
        float theta = rng.nextFloat() * Mth.TWO_PI;
        float r = 0.85f * (float) Math.cbrt(rng.nextFloat());
        float sHoriz = Mth.sqrt(Math.max(0.0f, 1.0f - u * u));

        float offX = r * sHoriz * Mth.cos(theta);
        float offY = r * u * 0.68f;
        float offZ = r * sHoriz * Mth.sin(theta);

        // startX/Y/Z stores each fish's formation offset inside the bait ball
        pool.startX[slot] = offX;
        pool.startY[slot] = offY;
        pool.startZ[slot] = offZ;

        // endX/Y/Z stores the shared school center anchor
        pool.endX[slot] = schoolCenterX;
        pool.endY[slot] = schoolCenterY;
        pool.endZ[slot] = schoolCenterZ;

        pool.px[slot] = pool.prevX[slot] = schoolCenterX + offX;
        pool.py[slot] = pool.prevY[slot] = schoolCenterY + offY;
        pool.pz[slot] = pool.prevZ[slot] = schoolCenterZ + offZ;

        pool.progress[slot] = schoolHeading;
        pool.speed[slot] = schoolSpeed;
        pool.phase[slot] = schoolPhase;
        pool.vx[slot] = Mth.cos(schoolHeading) * schoolSpeed;
        pool.vy[slot] = 0.0f;
        pool.vz[slot] = Mth.sin(schoolHeading) * schoolSpeed;
        pool.stateTimer[slot] = rng.nextInt(64);
        // 2.5x - 3x smaller than vanilla tropical fish (~0.11 - 0.14 blocks long)
        pool.size[slot] = Mth.lerp(rng.nextFloat(), 0.052f, 0.072f);
        pool.rgb[slot] = (180 << 24) | schoolColor;
        pool.age[slot] = 0;
        pool.maxAge[slot] = maxLife;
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
    // Despawn smoothly if player surfaces out of water
    if ((pool.age[i] & 7) == 0 && !level.getFluidState(BlockPos.containing(eyePos)).is(FluidTags.WATER)) {
      pool.maxAge[i] = Math.min(pool.maxAge[i], pool.age[i] + 15);
    }

    if ((pool.age[i] & 3) == 0) {
      pool.groundProbe.set(Mth.floor(pool.px[i]), Mth.floor(pool.py[i]), Mth.floor(pool.pz[i]));
      int rawSky = level.getBrightness(LightLayer.SKY, pool.groundProbe);
      int effectiveSky = Math.max(0, rawSky - level.getSkyDarken());
      int blockLight = level.getBrightness(LightLayer.BLOCK, pool.groundProbe);
      int lightLevel = Math.max(effectiveSky, blockLight);
      int shadeByte = Math.round(Mth.lerp(lightLevel / 15.0f, 55.0f, 225.0f));
      pool.rgb[i] = (shadeByte << 24) | (pool.rgb[i] & 0x00FFFFFF);
    }

    // Synchronized wheeling trajectory shared by every fish in the school
    float schoolTime = pool.age[i] * 0.055f + pool.phase[i];
    float turnRate = Mth.sin(schoolTime) * 0.042f + Mth.cos(schoolTime * 0.43f) * 0.018f;
    float heading = pool.progress[i] + turnRate;
    pool.progress[i] = heading;

    float schoolVx = Mth.cos(heading) * pool.speed[i];
    float schoolVy = Mth.sin(schoolTime * 0.85f) * 0.012f;
    float schoolVz = Mth.sin(heading) * pool.speed[i];

    // Advance shared school center
    float nextCenterX = pool.endX[i] + schoolVx;
    float nextCenterY = pool.endY[i] + schoolVy;
    float nextCenterZ = pool.endZ[i] + schoolVz;

    pool.groundProbe.set(Mth.floor(nextCenterX), Mth.floor(nextCenterY), Mth.floor(nextCenterZ));
    if (!level.getFluidState(pool.groundProbe).is(FluidTags.WATER)) {
      pool.progress[i] += Mth.PI;
      return;
    }

    pool.endX[i] = nextCenterX;
    pool.endY[i] = nextCenterY;
    pool.endZ[i] = nextCenterZ;

    // Rotate each fish's bait-ball formation offset smoothly with the school's heading
    float cosH = Mth.cos(heading);
    float sinH = Mth.sin(heading);
    float rotOffX = pool.startX[i] * cosH - pool.startZ[i] * sinH;
    float rotOffZ = pool.startX[i] * sinH + pool.startZ[i] * cosH;

    // Subtle breathing contraction/expansion of the bait ball
    float pulseScale = 1.0f + 0.14f * Mth.sin(schoolTime * 1.4f);
    float targetX = nextCenterX + rotOffX * pulseScale;
    float targetY = nextCenterY + pool.startY[i] * pulseScale;
    float targetZ = nextCenterZ + rotOffZ * pulseScale;

    // Avoid poking above water surface or into seabed blocks
    pool.groundProbe.set(Mth.floor(targetX), Mth.floor(targetY), Mth.floor(targetZ));
    if (!level.getFluidState(pool.groundProbe).is(FluidTags.WATER)) {
      targetX = nextCenterX;
      targetY = nextCenterY;
      targetZ = nextCenterZ;
    }

    float nextX = Mth.lerp(0.24f, pool.px[i], targetX);
    float nextY = Mth.lerp(0.24f, pool.py[i], targetY);
    float nextZ = Mth.lerp(0.24f, pool.pz[i], targetZ);

    pool.vx[i] = nextX - pool.px[i];
    pool.vy[i] = nextY - pool.py[i];
    pool.vz[i] = nextZ - pool.pz[i];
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
    int alpha = Math.round(240.0f * envFade);
    if (alpha <= 4) return;

    int packed = pool.rgb[i];
    float shade = ((packed >>> 24) & 0xFF) / 255.0f;
    if (shade <= 0.01f) shade = 0.72f;

    int base = packed & 0x00FFFFFF;
    int headCol = (alpha << 24) | scaleRgb(base, shade * 0.84f);
    int bodyCol = (alpha << 24) | scaleRgb(base, shade);
    int bellyCol = (alpha << 24) | scaleRgb(0xE8F4FA, shade * 0.92f);
    int finCol = (Math.round(195.0f * envFade) << 24) | scaleRgb(base, Math.min(1.0f, shade * 1.15f));

    float hSq = pool.vx[i] * pool.vx[i] + pool.vz[i] * pool.vz[i];
    float invH = (hSq > 1.0e-8f) ? Mth.invSqrt(hSq) : 0.0f;
    float fwdX = (invH > 0.0f) ? (pool.vx[i] * invH) : Mth.cos(pool.progress[i]);
    float fwdZ = (invH > 0.0f) ? (pool.vz[i] * invH) : Mth.sin(pool.progress[i]);
    float rightX = -fwdZ;
    float rightZ = fwdX;

    float s = pool.size[i];
    // Synchronized tail-beat frequency across the whole school with tiny phase stagger
    float tailWag = Mth.sin(animAge * 1.15f + pool.phase[i] + (pool.stateTimer[i] * 0.06f)) * (s * 0.28f);

    pushCubicFish(consumer, poseMat, rx, ry, rz, fwdX, fwdZ, rightX, rightZ, s, tailWag, headCol, bodyCol, bellyCol, finCol);
  }

  private static int scaleRgb(int rgb, float mult) {
    int r = Mth.clamp(Math.round(((rgb >> 16) & 0xFF) * mult), 0, 255);
    int g = Mth.clamp(Math.round(((rgb >> 8) & 0xFF) * mult), 0, 255);
    int b = Mth.clamp(Math.round((rgb & 0xFF) * mult), 0, 255);
    return (r << 16) | (g << 8) | b;
  }

  private static void pushCubicFish(
    VertexConsumer vc, Matrix4f mat,
    float cx, float cy, float cz,
    float fwdX, float fwdZ, float rightX, float rightZ,
    float s, float tailWag,
    int headCol, int bodyCol, int bellyCol, int finCol
  ) {
    // 1) Cubic rectangle box for the head (f: +0.34s .. +0.86s)
    pushBox(
      vc, mat, cx, cy, cz, fwdX, fwdZ, rightX, rightZ,
      s * 0.34f, s * 0.86f, s * 0.20f, -s * 0.22f, s * 0.24f,
      headCol, headCol, headCol
    );
    // 2) Cubic rectangle box for the body (f: -0.58s .. +0.34s)
    pushBox(
      vc, mat, cx, cy, cz, fwdX, fwdZ, rightX, rightZ,
      -s * 0.58f, s * 0.34f, s * 0.24f, -s * 0.30f, s * 0.30f,
      bodyCol, bellyCol, bodyCol
    );
    // 3) Oscillating triangle fin attached at the back of the body box (-0.58s -> -1.16s)
    float backF = -s * 0.58f;
    float tipF = -s * 1.16f;
    float finHalfH = s * 0.32f;
    float wagX = rightX * tailWag;
    float wagZ = rightZ * tailWag;
    float bx = cx + fwdX * backF;
    float bz = cz + fwdZ * backF;
    float tx = cx + fwdX * tipF + wagX;
    float tz = cz + fwdZ * tipF + wagZ;
    // Triangle rendered as a degenerate quad (apex at body rear, base at oscillating tail tip)
    RawGeometry.vertex(vc, mat, bx, cy,            bz, finCol);
    RawGeometry.vertex(vc, mat, bx, cy,            bz, finCol);
    RawGeometry.vertex(vc, mat, tx, cy + finHalfH, tz, finCol);
    RawGeometry.vertex(vc, mat, tx, cy - finHalfH, tz, finCol);
  }
  private static void pushBox(
    VertexConsumer vc, Matrix4f mat,
    float cx, float cy, float cz,
    float fwdX, float fwdZ, float rightX, float rightZ,
    float f0, float f1, float halfW, float y0, float y1,
    int topCol, int botCol, int sideCol
  ) {
    float rx = rightX * halfW;
    float rz = rightZ * halfW;
    float fx0 = fwdX * f0, fz0 = fwdZ * f0;
    float fx1 = fwdX * f1, fz1 = fwdZ * f1;
    float x00 = cx + fx0 - rx, z00 = cz + fz0 - rz;
    float x10 = cx + fx0 + rx, z10 = cz + fz0 + rz;
    float x11 = cx + fx1 + rx, z11 = cz + fz1 + rz;
    float x01 = cx + fx1 - rx, z01 = cz + fz1 - rz;
    // Top (+Y)
    RawGeometry.vertex(vc, mat, x00, cy + y1, z00, topCol);
    RawGeometry.vertex(vc, mat, x10, cy + y1, z10, topCol);
    RawGeometry.vertex(vc, mat, x11, cy + y1, z11, topCol);
    RawGeometry.vertex(vc, mat, x01, cy + y1, z01, topCol);
    // Bottom (-Y)
    RawGeometry.vertex(vc, mat, x01, cy + y0, z01, botCol);
    RawGeometry.vertex(vc, mat, x11, cy + y0, z11, botCol);
    RawGeometry.vertex(vc, mat, x10, cy + y0, z10, botCol);
    RawGeometry.vertex(vc, mat, x00, cy + y0, z00, botCol);
    // Right (+right)
    RawGeometry.vertex(vc, mat, x10, cy + y0, z10, sideCol);
    RawGeometry.vertex(vc, mat, x10, cy + y1, z10, sideCol);
    RawGeometry.vertex(vc, mat, x11, cy + y1, z11, sideCol);
    RawGeometry.vertex(vc, mat, x11, cy + y0, z11, sideCol);
    // Left (-right)
    RawGeometry.vertex(vc, mat, x01, cy + y0, z01, sideCol);
    RawGeometry.vertex(vc, mat, x01, cy + y1, z01, sideCol);
    RawGeometry.vertex(vc, mat, x00, cy + y1, z00, sideCol);
    RawGeometry.vertex(vc, mat, x00, cy + y0, z00, sideCol);
    // Front (+fwd)
    RawGeometry.vertex(vc, mat, x11, cy + y0, z11, sideCol);
    RawGeometry.vertex(vc, mat, x11, cy + y1, z11, sideCol);
    RawGeometry.vertex(vc, mat, x01, cy + y1, z01, sideCol);
    RawGeometry.vertex(vc, mat, x01, cy + y0, z01, sideCol);
    // Back (-fwd)
    RawGeometry.vertex(vc, mat, x00, cy + y0, z00, sideCol);
    RawGeometry.vertex(vc, mat, x00, cy + y1, z00, sideCol);
    RawGeometry.vertex(vc, mat, x10, cy + y1, z10, sideCol);
    RawGeometry.vertex(vc, mat, x10, cy + y0, z10, sideCol);
  }
}
