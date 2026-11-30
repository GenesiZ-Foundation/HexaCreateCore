package com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.CritterPool;
import com.genesiz.hexacreatecore.threedified.shaders.hooks.WaterTideSurfaceHook;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class FishShadowCritter implements CritterKind {

  public static final FishShadowCritter INSTANCE = new FishShadowCritter();

  private FishShadowCritter() {}

  @Override
  public void trySpawn(
    ClientLevel level, Vec3 eyePos, RandomSource rng,
    CritterPool pool, int cap, Holder<Biome> biomeHolder,
    boolean isDuskOrNight, boolean isRaining, float temp
  ) {
    // Only spawn fish shadows when the player is NOT submerged underwater
    if (level.getFluidState(BlockPos.containing(eyePos)).is(FluidTags.WATER)) return;

    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    for (int attempt = 0; attempt < 10; attempt++) {
      float angle = rng.nextFloat() * Mth.TWO_PI;
      float dist = Mth.lerp(rng.nextFloat(), 3.5f, 18.0f);
      int wx = Mth.floor(eyePos.x + Mth.cos(angle) * dist);
      int wz = Mth.floor(eyePos.z + Mth.sin(angle) * dist);

      int topY = level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz);
      int waterY = topY - 1;
      if (waterY <= level.getMinBuildHeight() + 2) continue;

      cursor.set(wx, waterY, wz);
      if (!level.getFluidState(cursor).is(FluidTags.WATER)) continue;
      // Require at least 2 blocks of water depth so shadows glide over deeper water
      cursor.set(wx, waterY - 1, wz);
      if (!level.getFluidState(cursor).is(FluidTags.WATER)) continue;

      float tideOffset = WaterTideSurfaceHook.computeTideOffset(level, 1.0f);
      float surfaceY = Mth.clamp(waterY + 0.888f + tideOffset, waterY + 0.05f, waterY + 0.985f);
      // Sit +0.042 above the live tide level so wave crests never slice or depth-cull the shadow
      float spawnY = surfaceY + 0.042f;

      int count = Mth.nextInt(rng, 1, 3);
      float centerX = wx + 0.5f;
      float centerZ = wz + 0.5f;

      for (int i = 0; i < count; i++) {
        int slot = pool.allocSlot(this, cap);
        if (slot < 0) return;

        float circleRadius = Mth.lerp(rng.nextFloat(), 1.15f, 3.4f);
        float orbitPhase = rng.nextFloat() * Mth.TWO_PI;
        float dirSign = rng.nextBoolean() ? 1.0f : -1.0f;
        float angularSpeed = dirSign * Mth.lerp(rng.nextFloat(), 0.016f, 0.028f) / Math.max(1.0f, circleRadius * 0.55f);

        float sx = centerX + Mth.cos(orbitPhase) * circleRadius;
        float sz = centerZ + Mth.sin(orbitPhase) * circleRadius;
        float tangentAngle = orbitPhase + (dirSign > 0.0f ? Mth.HALF_PI : -Mth.HALF_PI);

        // startX/Z stores the koi circle center; endX stores radius; endY stores water block Y
        pool.startX[slot] = centerX;
        pool.startZ[slot] = centerZ;
        pool.endX[slot] = circleRadius;
        pool.endY[slot] = waterY;

        pool.px[slot] = pool.prevX[slot] = sx;
        pool.py[slot] = pool.prevY[slot] = spawnY;
        pool.pz[slot] = pool.prevZ[slot] = sz;
        pool.progress[slot] = orbitPhase;
        pool.speed[slot] = angularSpeed;
        pool.vx[slot] = Mth.cos(tangentAngle) * 0.03f;
        pool.vz[slot] = Mth.sin(tangentAngle) * 0.03f;
        pool.vy[slot] = 0.0f;
        pool.stateTimer[slot] = 0;
        pool.phase[slot] = rng.nextFloat() * Mth.TWO_PI;
        pool.size[slot] = Mth.lerp(rng.nextFloat(), 0.28f, 0.46f);
        pool.rgb[slot] = 0x050E17;
        pool.age[slot] = 0;
        pool.maxAge[slot] = Mth.nextInt(rng, 320, 560);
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
    if ((pool.age[i] & 7) == 0 && level.getFluidState(BlockPos.containing(eyePos)).is(FluidTags.WATER)) {
      pool.maxAge[i] = Math.min(pool.maxAge[i], pool.age[i] + 15);
    }

    float angVel = pool.speed[i];
    if (pool.stateTimer[i] > 0) {
      pool.stateTimer[i]--;
      angVel *= 2.4f;
    }

    if (hasWake && Math.abs(pool.py[i] - wakeY) < 2.6f) {
      float dx = pool.px[i] - wakeX;
      float dz = pool.pz[i] - wakeZ;
      if ((dx * dx + dz * dz) < 20.0f && pool.stateTimer[i] == 0) {
        pool.stateTimer[i] = 32;
      }
    }

    float orbitAngle = pool.progress[i] + angVel;
    pool.progress[i] = orbitAngle;

    float baseRadius = pool.endX[i];
    float dynamicRadius = baseRadius + Mth.sin(pool.age[i] * 0.035f + pool.phase[i]) * (baseRadius * 0.16f);

    float targetX = pool.startX[i] + Mth.cos(orbitAngle) * dynamicRadius;
    float targetZ = pool.startZ[i] + Mth.sin(orbitAngle) * dynamicRadius;

    int waterBlockY = Mth.floor(pool.endY[i]);
    pool.groundProbe.set(Mth.floor(targetX), waterBlockY, Mth.floor(targetZ));
    if (!level.getFluidState(pool.groundProbe).is(FluidTags.WATER)) {
      pool.speed[i] = -pool.speed[i];
      pool.progress[i] += pool.speed[i] * 2.0f;
      return;
    }

    // Track live tide height + wave crest clearance so the shadow stays visible across high & low tide
    float tideOffset = WaterTideSurfaceHook.computeTideOffset(level, 1.0f);
    float liveSurfaceY = Mth.clamp(waterBlockY + 0.888f + tideOffset, waterBlockY + 0.05f, waterBlockY + 0.985f);
    float targetY = liveSurfaceY + 0.042f;

    float nextX = Mth.lerp(0.28f, pool.px[i], targetX);
    float nextY = Mth.lerp(0.35f, pool.py[i], targetY);
    float nextZ = Mth.lerp(0.28f, pool.pz[i], targetZ);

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
    // Translucent shadow alpha lets the animated water surface show through naturally
    int coreAlpha = Math.round(82.0f * envFade);
    if (coreAlpha <= 3) return;

    int coreCol = (coreAlpha << 24) | 0x040D16;
    int softEdgeCol = (Math.round(38.0f * envFade) << 24) | 0x071422;

    float hSq = pool.vx[i] * pool.vx[i] + pool.vz[i] * pool.vz[i];
    float invH = (hSq > 1.0e-9f) ? Mth.invSqrt(hSq) : 0.0f;
    float dirSign = (pool.speed[i] >= 0.0f) ? 1.0f : -1.0f;
    float fallbackAng = pool.progress[i] + dirSign * Mth.HALF_PI;
    float fwdX = (invH > 0.0f) ? (pool.vx[i] * invH) : Mth.cos(fallbackAng);
    float fwdZ = (invH > 0.0f) ? (pool.vz[i] * invH) : Mth.sin(fallbackAng);
    float rightX = -fwdZ;
    float rightZ = fwdX;

    float s = pool.size[i];
    float swimFreq = (pool.stateTimer[i] > 0) ? 1.25f : 0.42f;
    float turnBend = dirSign * (s * 0.14f);
    float tailWag = turnBend + Mth.sin(animAge * swimFreq + pool.phase[i]) * (s * 0.26f);

    // 1) Soft outer shadow penumbra
    pushKoiShadowSilhouette(consumer, poseMat, rx, ry - 0.002f, rz, fwdX, fwdZ, rightX, rightZ, s * 1.18f, turnBend * 0.5f, tailWag * 1.1f, softEdgeCol);

    // 2) Translucent inner koi shadow body + connected sweeping tail
    pushKoiShadowSilhouette(consumer, poseMat, rx, ry, rz, fwdX, fwdZ, rightX, rightZ, s, turnBend * 0.4f, tailWag, coreCol);
  }

  private static void pushKoiShadowSilhouette(
    VertexConsumer vc, Matrix4f mat,
    float cx, float cy, float cz,
    float fwdX, float fwdZ, float rightX, float rightZ,
    float s, float midBend, float tailWag, int col
  ) {
    float noseFwd = s * 1.08f;
    float headFwd = s * 0.50f;
    float midBackFwd = -s * 0.36f;
    float tailTipFwd = -s * 1.22f;

    float noseW = s * 0.08f;
    float maxW = s * 0.32f;
    float rearBodyW = maxW * 0.72f;
    float tailFinW = s * 0.28f;

    float bendX = rightX * midBend;
    float bendZ = rightZ * midBend;

    // 1) Front head taper quad
    RawGeometry.vertex(vc, mat, cx + fwdX * headFwd - rightX * maxW, cy, cz + fwdZ * headFwd - rightZ * maxW, col);
    RawGeometry.vertex(vc, mat, cx + fwdX * headFwd + rightX * maxW, cy, cz + fwdZ * headFwd + rightZ * maxW, col);
    RawGeometry.vertex(vc, mat, cx + fwdX * noseFwd + rightX * noseW, cy, cz + fwdZ * noseFwd + rightZ * noseW, col);
    RawGeometry.vertex(vc, mat, cx + fwdX * noseFwd - rightX * noseW, cy, cz + fwdZ * noseFwd - rightZ * noseW, col);

    // 2) Curved koi torso quad
    float backLeftX = cx + fwdX * midBackFwd - rightX * rearBodyW + bendX;
    float backLeftZ = cz + fwdZ * midBackFwd - rightZ * rearBodyW + bendZ;
    float backRightX = cx + fwdX * midBackFwd + rightX * rearBodyW + bendX;
    float backRightZ = cz + fwdZ * midBackFwd + rightZ * rearBodyW + bendZ;

    RawGeometry.vertex(vc, mat, backLeftX,  cy, backLeftZ,  col);
    RawGeometry.vertex(vc, mat, backRightX, cy, backRightZ, col);
    RawGeometry.vertex(vc, mat, cx + fwdX * headFwd + rightX * maxW, cy, cz + fwdZ * headFwd + rightZ * maxW, col);
    RawGeometry.vertex(vc, mat, cx + fwdX * headFwd - rightX * maxW, cy, cz + fwdZ * headFwd - rightZ * maxW, col);

    // 3) Connected tapering tail & fin quad sharing the exact rear torso vertices
    float wagX = rightX * tailWag;
    float wagZ = rightZ * tailWag;
    RawGeometry.vertex(vc, mat, cx + fwdX * tailTipFwd - rightX * tailFinW + wagX, cy, cz + fwdZ * tailTipFwd - rightZ * tailFinW + wagZ, col);
    RawGeometry.vertex(vc, mat, cx + fwdX * tailTipFwd + rightX * tailFinW + wagX, cy, cz + fwdZ * tailTipFwd + rightZ * tailFinW + wagZ, col);
    RawGeometry.vertex(vc, mat, backRightX, cy, backRightZ, col);
    RawGeometry.vertex(vc, mat, backLeftX,  cy, backLeftZ,  col);
  }
}
