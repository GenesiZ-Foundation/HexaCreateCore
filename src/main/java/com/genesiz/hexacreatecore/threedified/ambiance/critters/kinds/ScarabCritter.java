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
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class ScarabCritter implements CritterKind {

  public static final ScarabCritter INSTANCE = new ScarabCritter();
  private static final int[] COLORS = {
    0x1D488A, // Royal lapis blue
    0x206E58, // Emerald-jade
    0x8A572A, // Burnished bronze
    0x3B2D54, // Amethyst-obsidian
    0xB5892E  // Desert gold
  };

  private ScarabCritter() {}

  @Override
  public void trySpawn(
    ClientLevel level, Vec3 eyePos, RandomSource rng,
    CritterPool pool, int cap, Holder<Biome> biomeHolder,
    boolean isDuskOrNight, boolean isRaining, float temp
  ) {
    if (isDuskOrNight || isRaining) return;

    boolean isDesertOrBadlands = biomeHolder.is(BiomeTags.IS_BADLANDS) || temp >= 1.6f;
    if (!isDesertOrBadlands) return;
    if (rng.nextFloat() >= 0.35f) return;

    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    BlockPos.MutableBlockPos wallPos = new BlockPos.MutableBlockPos();

    // 1) Scan UPWARD from the ground floor (floorAirY .. floorAirY + 12) for any vertical block side (1+ block tall)
    for (int attempt = 0; attempt < 24; attempt++) {
      float angle = rng.nextFloat() * Mth.TWO_PI;
      float dist = Mth.lerp(rng.nextFloat(), 3.0f, 18.0f);
      int wx = Mth.floor(eyePos.x + Mth.cos(angle) * dist);
      int wz = Mth.floor(eyePos.z + Mth.sin(angle) * dist);

      int floorAirY = level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz);
      if (floorAirY <= level.getMinBuildHeight() + 2) continue;

      int maxWallY = Math.min(level.getMaxBuildHeight() - 2, floorAirY + 12);
      for (int wy = floorAirY; wy <= maxWallY; wy++) {
        cursor.set(wx, wy, wz);
        if (!level.getBlockState(cursor).isAir()) break;

        for (Direction dir : Direction.Plane.HORIZONTAL) {
          wallPos.setWithOffset(cursor, dir);
          BlockState wallState = level.getBlockState(wallPos);

          if (!wallState.isFaceSturdy(level, wallPos, dir.getOpposite())) continue;

          boolean validWall = wallState.is(BlockTags.SAND)
            || wallState.is(BlockTags.TERRACOTTA)
            || wallState.is(BlockTags.BASE_STONE_OVERWORLD)
            || wallState.is(net.minecraft.world.level.block.Blocks.SANDSTONE)
            || wallState.is(net.minecraft.world.level.block.Blocks.RED_SANDSTONE)
            || NaturalGroundClassifier.isNaturalTerrainSurface(level, wallPos, wallState);
          if (!validWall) continue;

          int slot = pool.allocSlot(this, cap);
          if (slot < 0) return;

          float nx = -dir.getStepX();
          float nz = -dir.getStepZ();
          float sx = wx + 0.5f + dir.getStepX() * 0.492f;
          float sy = wy + 0.30f + rng.nextFloat() * 0.40f;
          float sz = wz + 0.5f + dir.getStepZ() * 0.492f;
          float wallAngle = Mth.HALF_PI + (rng.nextFloat() - 0.5f) * 1.4f;

          initScarabSlot(pool, slot, sx, sy, sz, nx, 0.0f, nz, wallAngle, rng);
          return;
        }
      }
    }

    // 2) Rare (~8%) fallback on flat open ground
    if (rng.nextFloat() >= 0.08f) return;

    float angle = rng.nextFloat() * Mth.TWO_PI;
    float dist = Mth.lerp(rng.nextFloat(), 4.0f, 16.0f);
    int gx = Mth.floor(eyePos.x + Mth.cos(angle) * dist);
    int gz = Mth.floor(eyePos.z + Mth.sin(angle) * dist);
    int groundY = NaturalGroundClassifier.findNaturalSurfaceY(level, gx, gz, 20, cursor);
    if (groundY == Integer.MIN_VALUE) return;

    cursor.set(gx, groundY, gz);
    BlockState st = level.getBlockState(cursor);
    if (!st.is(BlockTags.SAND) && !st.is(BlockTags.TERRACOTTA) && !st.is(BlockTags.BASE_STONE_OVERWORLD)) {
      return;
    }

    int slot = pool.allocSlot(this, cap);
    if (slot < 0) return;
    initScarabSlot(pool, slot, gx + 0.5f, groundY + 1.0f, gz + 0.5f, 0.0f, 1.0f, 0.0f, rng.nextFloat() * Mth.TWO_PI, rng);
  }

  private void initScarabSlot(
    CritterPool pool, int slot,
    float x, float y, float z,
    float nx, float ny, float nz,
    float heading, RandomSource rng
  ) {
    pool.px[slot] = pool.prevX[slot] = x;
    pool.py[slot] = pool.prevY[slot] = y;
    pool.pz[slot] = pool.prevZ[slot] = z;
    // startX/Y/Z stores surface outward normal (startY = 2.0f marks flying state)
    pool.startX[slot] = nx;
    pool.startY[slot] = ny;
    pool.startZ[slot] = nz;
    pool.progress[slot] = heading;
    pool.speed[slot] = 0.0f;
    pool.vx[slot] = pool.vy[slot] = pool.vz[slot] = 0.0f;
    // endX stores player-proximity reaction: 0 = stay still, 1 = scuttle away, 2 = fly away
    float roll = rng.nextFloat();
    pool.endX[slot] = (roll < 0.35f) ? 0.0f : ((roll < 0.70f) ? 1.0f : 2.0f);
    pool.stateTimer[slot] = 0;
    pool.phase[slot] = rng.nextFloat() * Mth.TWO_PI;
    pool.size[slot] = Mth.lerp(rng.nextFloat(), 0.115f, 0.155f);
    pool.rgb[slot] = (185 << 24) | COLORS[rng.nextInt(COLORS.length)];
    pool.age[slot] = 0;
    pool.maxAge[slot] = Mth.nextInt(rng, 320, 560);
  }
  @Override
  public void tick(
    CritterPool pool, int i, ClientLevel level, Vec3 eyePos,
    RandomSource rng, float simTicks,
    boolean hasWake, float wakeX, float wakeY, float wakeZ, float wakeSpeed
  ) {
    if ((pool.age[i] & 3) == 0) {
      pool.groundProbe.set(Mth.floor(pool.px[i]), Mth.floor(pool.py[i] + 0.2f), Mth.floor(pool.pz[i]));
      int rawSky = level.getBrightness(LightLayer.SKY, pool.groundProbe);
      int effectiveSky = Math.max(0, rawSky - level.getSkyDarken());
      int blockLight = level.getBrightness(LightLayer.BLOCK, pool.groundProbe);
      int lightLevel = Math.max(effectiveSky, blockLight);
      int shadeByte = Math.round(Mth.lerp(lightLevel / 15.0f, 38.0f, 195.0f));
      pool.rgb[i] = (shadeByte << 24) | (pool.rgb[i] & 0x00FFFFFF);
    }

    float ny = pool.startY[i];

    // State: Flying away with open elytra
    if (ny > 1.5f) {
      pool.vx[i] = Mth.lerp(0.08f, pool.vx[i], pool.endY[i] + Mth.sin(pool.age[i] * 0.25f + pool.phase[i]) * 0.04f);
      pool.vy[i] = Mth.lerp(0.08f, pool.vy[i], 0.085f);
      pool.vz[i] = Mth.lerp(0.08f, pool.vz[i], pool.endZ[i] + Mth.cos(pool.age[i] * 0.25f + pool.phase[i]) * 0.04f);
      pool.px[i] += pool.vx[i];
      pool.py[i] += pool.vy[i];
      pool.pz[i] += pool.vz[i];
      return;
    }

    // Check player proximity trigger
    if (hasWake && pool.endX[i] > 0.5f) {
      float dx = pool.px[i] - wakeX;
      float dy = pool.py[i] - (wakeY + 1.0f);
      float dz = pool.pz[i] - wakeZ;
      float dSq = dx * dx + dy * dy + dz * dz;
      if (dSq < 12.25f && dSq > 1.0e-4f) {
        if (pool.endX[i] > 1.5f) {
          // Reaction 2: Pop elytra and fly away!
          float invD = Mth.invSqrt(dSq);
          float outX = (ny < 0.5f) ? pool.startX[i] : (dx * invD);
          float outZ = (ny < 0.5f) ? pool.startZ[i] : (dz * invD);
          pool.startY[i] = 2.0f;
          pool.endY[i] = outX * 0.11f;
          pool.endZ[i] = outZ * 0.11f;
          pool.vx[i] = outX * 0.09f;
          pool.vy[i] = 0.07f;
          pool.vz[i] = outZ * 0.09f;
          pool.maxAge[i] = pool.age[i] + 55;
          return;
        } else if (pool.stateTimer[i] <= 0) {
          // Reaction 1: Scuttle away to a nearby spot
          pool.endX[i] = 0.0f; // Only startle once
          pool.stateTimer[i] = Mth.nextInt(rng, 28, 48);
          pool.speed[i] = 0.038f;
          pool.progress[i] = (ny < 0.5f)
            ? (Mth.HALF_PI + (rng.nextBoolean() ? 0.55f : -0.55f))
            : (float) Mth.atan2(dz, dx);
        }
      }
    }

    // Mostly non-moving; rare tiny idle shift
    if (pool.stateTimer[i] <= 0) {
      pool.vx[i] = pool.vy[i] = pool.vz[i] = 0.0f;
      if (rng.nextFloat() < 0.008f) {
        pool.stateTimer[i] = Mth.nextInt(rng, 8, 16);
        pool.speed[i] = 0.012f;
        pool.progress[i] += (rng.nextFloat() - 0.5f) * 0.7f;
      }
      return;
    }

    pool.stateTimer[i]--;
    float ang = pool.progress[i];

    if (ny < 0.5f) {
      // Crawling on vertical wall plane
      float nx = pool.startX[i];
      float nz = pool.startZ[i];
      float tRightX = -nz;
      float tRightZ = nx;
      float moveX = tRightX * Mth.cos(ang) * pool.speed[i];
      float moveY = Mth.sin(ang) * pool.speed[i];
      float moveZ = tRightZ * Mth.cos(ang) * pool.speed[i];

      float nextX = pool.px[i] + moveX;
      float nextY = pool.py[i] + moveY;
      float nextZ = pool.pz[i] + moveZ;

      pool.groundProbe.set(Mth.floor(nextX - nx * 0.25f), Mth.floor(nextY), Mth.floor(nextZ - nz * 0.25f));
      BlockState wallBehind = level.getBlockState(pool.groundProbe);
      BlockPos airInFront = BlockPos.containing(nextX + nx * 0.25f, nextY, nextZ + nz * 0.25f);
      if (!wallBehind.isSolidRender(level, pool.groundProbe) || !level.getBlockState(airInFront).isAir()) {
        pool.stateTimer[i] = 0;
        pool.vx[i] = pool.vy[i] = pool.vz[i] = 0.0f;
        return;
      }

      pool.vx[i] = moveX;
      pool.vy[i] = moveY;
      pool.vz[i] = moveZ;
      pool.px[i] = nextX;
      pool.py[i] = nextY;
      pool.pz[i] = nextZ;
    } else {
      // Crawling on ground
      float moveX = Mth.cos(ang) * pool.speed[i];
      float moveZ = Mth.sin(ang) * pool.speed[i];
      float nextX = pool.px[i] + moveX;
      float nextZ = pool.pz[i] + moveZ;
      int surfY = NaturalGroundClassifier.findNaturalSurfaceY(level, Mth.floor(nextX), Mth.floor(nextZ), 20, pool.groundProbe);
      if (surfY == Integer.MIN_VALUE || Math.abs((surfY + 1.0f) - pool.py[i]) > 1.25f) {
        pool.stateTimer[i] = 0;
        pool.vx[i] = pool.vy[i] = pool.vz[i] = 0.0f;
        return;
      }
      pool.vx[i] = moveX;
      pool.vy[i] = 0.0f;
      pool.vz[i] = moveZ;
      pool.px[i] = nextX;
      pool.py[i] = Mth.lerp(0.45f, pool.py[i], surfY + 1.0f);
      pool.pz[i] = nextZ;
    }
  }
  @Override
  public void render(
    CritterPool pool, int i, VertexConsumer consumer, Matrix4f poseMat,
    Vector3f camRight, Vector3f camUp,
    float rx, float ry, float rz, float animAge, float envFade
  ) {
    int alpha = Math.round(255.0f * envFade);
    if (alpha <= 4) return;

    int packed = pool.rgb[i];
    float lightShade = ((packed >>> 24) & 0xFF) / 255.0f;
    if (lightShade <= 0.01f) lightShade = 0.72f;

    float glint = (0.85f + 0.15f * Mth.sin(animAge * 0.16f + pool.phase[i])) * lightShade;
    int base = packed & 0x00FFFFFF;

    int shellCol = (alpha << 24) | scaleRgb(base, glint);
    int elytraCol = (alpha << 24) | scaleRgb(base, Math.min(1.0f, glint * 1.14f));
    int bodyCol = (alpha << 24) | scaleRgb(0x1E1612, lightShade);
    int headCol = (alpha << 24) | scaleRgb(0x120D0A, lightShade);
    int legCol = (alpha << 24) | scaleRgb(0x281D16, lightShade);

    float ny = pool.startY[i];
    boolean flying = ny > 1.5f;
    boolean moving = flying || pool.stateTimer[i] > 0;
    float walkCycle = moving ? Mth.sin(animAge * (flying ? 1.8f : 0.85f) + pool.phase[i]) : 0.0f;

    Vector3f fwd = new Vector3f();
    Vector3f right = new Vector3f();
    Vector3f up = new Vector3f();

    if (flying) {
      fwd.set(pool.vx[i], pool.vy[i], pool.vz[i]);
      if (fwd.lengthSquared() < 1.0e-6f) fwd.set(1.0f, 0.3f, 0.0f);
      fwd.normalize();
      right.set(-fwd.z, 0.0f, fwd.x);
      if (right.lengthSquared() < 1.0e-5f) right.set(1.0f, 0.0f, 0.0f);
      right.normalize();
      right.cross(fwd, up).normalize();
    } else if (ny < 0.5f) {
      // Clinging to vertical wall: up = wall outward normal
      up.set(pool.startX[i], 0.0f, pool.startZ[i]).normalize();
      float ang = pool.progress[i];
      float tRightX = -up.z;
      float tRightZ = up.x;
      fwd.set(tRightX * Mth.cos(ang), Mth.sin(ang), tRightZ * Mth.cos(ang)).normalize();
      up.cross(fwd, right).normalize();
    } else {
      // Ground surface
      up.set(0.0f, 1.0f, 0.0f);
      float ang = pool.progress[i];
      fwd.set(Mth.cos(ang), 0.0f, Mth.sin(ang));
      right.set(-fwd.z, 0.0f, fwd.x);
    }

    pushOrientedScarab(
      consumer, poseMat, rx, ry, rz,
      fwd, right, up, pool.size[i], walkCycle, flying, animAge,
      headCol, bodyCol, shellCol, elytraCol, legCol, Math.round(145.0f * envFade)
    );
  }

  private static int scaleRgb(int rgb, float mult) {
    int r = Mth.clamp(Math.round(((rgb >> 16) & 0xFF) * mult), 0, 255);
    int g = Mth.clamp(Math.round(((rgb >> 8) & 0xFF) * mult), 0, 255);
    int b = Mth.clamp(Math.round((rgb & 0xFF) * mult), 0, 255);
    return (r << 16) | (g << 8) | b;
  }

  private static void pushOrientedScarab(
    VertexConsumer vc, Matrix4f mat,
    float cx, float cy, float cz,
    Vector3f fwd, Vector3f right, Vector3f up,
    float s, float walkCycle, boolean flying, float animAge,
    int headCol, int bodyCol, int shellCol, int elytraCol, int legCol, int wingAlpha
  ) {
    // 1) Legs drawn first so solid body & shell occlude far-side legs
    float legW = s * 0.042f;
    float strideA = walkCycle * (s * 0.14f);
    float strideB = -walkCycle * (s * 0.14f);
    float hipUp = s * 0.22f;
    float kneeUp = s * 0.27f;

    // Front legs (4 planes)
    emitLegSeg(vc, mat, cx, cy, cz, fwd, right, up, s * 0.44f, s * 0.40f, hipUp, s * 0.72f + strideA, s * 0.74f, kneeUp, legW, legCol);
    emitLegSeg(vc, mat, cx, cy, cz, fwd, right, up, s * 0.72f + strideA, s * 0.74f, kneeUp, s * 0.98f + strideA * 1.3f, s * 0.88f, 0.004f, legW * 0.85f, legCol);
    emitLegSeg(vc, mat, cx, cy, cz, fwd, right, up, s * 0.44f, -s * 0.40f, hipUp, s * 0.72f + strideB, -s * 0.74f, kneeUp, legW, legCol);
    emitLegSeg(vc, mat, cx, cy, cz, fwd, right, up, s * 0.72f + strideB, -s * 0.74f, kneeUp, s * 0.98f + strideB * 1.3f, -s * 0.88f, 0.004f, legW * 0.85f, legCol);

    // Middle legs (2 planes)
    emitLegSeg(vc, mat, cx, cy, cz, fwd, right, up, -s * 0.02f, s * 0.42f, hipUp, -s * 0.02f + strideB, s * 0.86f, 0.004f, legW, legCol);
    emitLegSeg(vc, mat, cx, cy, cz, fwd, right, up, -s * 0.02f, -s * 0.42f, hipUp, -s * 0.02f + strideA, -s * 0.86f, 0.004f, legW, legCol);

    // Back legs (4 planes, longer)
    emitLegSeg(vc, mat, cx, cy, cz, fwd, right, up, -s * 0.46f, s * 0.38f, hipUp, -s * 0.80f + strideA, s * 0.80f, kneeUp, legW, legCol);
    emitLegSeg(vc, mat, cx, cy, cz, fwd, right, up, -s * 0.80f + strideA, s * 0.80f, kneeUp, -s * 1.18f + strideA * 1.35f, s * 0.98f, 0.004f, legW * 0.85f, legCol);
    emitLegSeg(vc, mat, cx, cy, cz, fwd, right, up, -s * 0.46f, -s * 0.38f, hipUp, -s * 0.80f + strideB, -s * 0.80f, kneeUp, legW, legCol);
    emitLegSeg(vc, mat, cx, cy, cz, fwd, right, up, -s * 0.80f + strideB, -s * 0.80f, kneeUp, -s * 1.18f + strideB * 1.35f, -s * 0.98f, 0.004f, legW * 0.85f, legCol);

    // 2) 1 3D box for body + 1 3D box for head
    emitLocalBox(vc, mat, cx, cy, cz, fwd, right, up, -s * 0.05f, 0.0f, s * 0.14f, s * 0.36f, s * 0.68f, s * 0.44f, bodyCol);
    emitLocalBox(vc, mat, cx, cy, cz, fwd, right, up, s * 0.78f, 0.0f, s * 0.12f, s * 0.32f, s * 0.24f, s * 0.28f, headCol);

    // 3) 2 3D boxes for left & right carapace shell halves
    emitLocalBox(vc, mat, cx, cy, cz, fwd, right, up, -s * 0.12f, s * 0.24f, s * 0.36f, s * 0.56f, s * 0.58f, s * 0.21f, shellCol);
    emitLocalBox(vc, mat, cx, cy, cz, fwd, right, up, -s * 0.12f, -s * 0.24f, s * 0.36f, s * 0.56f, s * 0.58f, s * 0.21f, shellCol);

    // 4) 2 elytra planes (closed when resting, flared open when flying!)
    float eLift = flying ? (s * 0.42f) : 0.0f;
    float eOut = flying ? (s * 0.82f) : (s * 0.48f);
    float eInY = s * 0.57f;
    float eOutY = s * 0.42f + eLift;
    emitLocalQuad(vc, mat, cx, cy, cz, fwd, right, up, -s * 0.66f, s * 0.04f, eInY, s * 0.42f, s * 0.04f, eInY, s * 0.42f, eOut, eOutY, -s * 0.66f, eOut, eOutY, elytraCol);
    emitLocalQuad(vc, mat, cx, cy, cz, fwd, right, up, -s * 0.66f, -s * 0.04f, eInY, -s * 0.66f, -eOut, eOutY, s * 0.42f, -eOut, eOutY, s * 0.42f, -s * 0.04f, eInY, elytraCol);

    if (flying && wingAlpha > 4) {
      int buzzCol = (wingAlpha << 24) | 0xE6F4FF;
      float buzzY = s * 0.48f + Mth.sin(animAge * 2.8f) * (s * 0.14f);
      emitLocalQuad(vc, mat, cx, cy, cz, fwd, right, up, -s * 0.55f, s * 0.06f, s * 0.44f, s * 0.25f, s * 0.06f, s * 0.44f, s * 0.25f, s * 1.15f, buzzY, -s * 0.55f, s * 1.15f, buzzY, buzzCol);
      emitLocalQuad(vc, mat, cx, cy, cz, fwd, right, up, -s * 0.55f, -s * 0.06f, s * 0.44f, -s * 0.55f, -s * 1.15f, buzzY, s * 0.25f, -s * 1.15f, buzzY, s * 0.25f, -s * 0.06f, s * 0.44f, buzzCol);
    }
  }

  private static void emitLegSeg(
    VertexConsumer vc, Matrix4f mat, float cx, float cy, float cz,
    Vector3f fwd, Vector3f right, Vector3f up,
    float f0, float r0, float u0, float f1, float r1, float u1,
    float halfThick, int col
  ) {
    emitLocalQuad(vc, mat, cx, cy, cz, fwd, right, up,
      f0 - halfThick, r0, u0, f0 + halfThick, r0, u0,
      f1 + halfThick, r1, u1, f1 - halfThick, r1, u1, col);
  }

  private static void emitLocalBox(
    VertexConsumer vc, Matrix4f mat, float cx, float cy, float cz,
    Vector3f fwd, Vector3f right, Vector3f up,
    float cf, float cr, float u0, float u1, float halfLen, float halfW, int col
  ) {
    float f0 = cf - halfLen, f1 = cf + halfLen;
    float r0 = cr - halfW, r1 = cr + halfW;
    emitLocalQuad(vc, mat, cx, cy, cz, fwd, right, up, f0, r0, u1, f0, r1, u1, f1, r1, u1, f1, r0, u1, col);
    emitLocalQuad(vc, mat, cx, cy, cz, fwd, right, up, f0, r0, u0, f1, r0, u0, f1, r1, u0, f0, r1, u0, col);
    emitLocalQuad(vc, mat, cx, cy, cz, fwd, right, up, f0, r1, u0, f1, r1, u0, f1, r1, u1, f0, r1, u1, col);
    emitLocalQuad(vc, mat, cx, cy, cz, fwd, right, up, f0, r0, u0, f0, r0, u1, f1, r0, u1, f1, r0, u0, col);
    emitLocalQuad(vc, mat, cx, cy, cz, fwd, right, up, f1, r0, u0, f1, r1, u0, f1, r1, u1, f1, r0, u1, col);
    emitLocalQuad(vc, mat, cx, cy, cz, fwd, right, up, f0, r0, u0, f0, r0, u1, f0, r1, u1, f0, r1, u0, col);
  }

  private static void emitLocalQuad(
    VertexConsumer vc, Matrix4f mat, float cx, float cy, float cz,
    Vector3f fwd, Vector3f right, Vector3f up,
    float f0, float r0, float u0, float f1, float r1, float u1,
    float f2, float r2, float u2, float f3, float r3, float u3, int col
  ) {
    RawGeometry.vertex(vc, mat, cx + fwd.x * f0 + right.x * r0 + up.x * u0, cy + fwd.y * f0 + right.y * r0 + up.y * u0, cz + fwd.z * f0 + right.z * r0 + up.z * u0, col);
    RawGeometry.vertex(vc, mat, cx + fwd.x * f1 + right.x * r1 + up.x * u1, cy + fwd.y * f1 + right.y * r1 + up.y * u1, cz + fwd.z * f1 + right.z * r1 + up.z * u1, col);
    RawGeometry.vertex(vc, mat, cx + fwd.x * f2 + right.x * r2 + up.x * u2, cy + fwd.y * f2 + right.y * r2 + up.y * u2, cz + fwd.z * f2 + right.z * r2 + up.z * u2, col);
    RawGeometry.vertex(vc, mat, cx + fwd.x * f3 + right.x * r3 + up.x * u3, cy + fwd.y * f3 + right.y * r3 + up.y * u3, cz + fwd.z * f3 + right.z * r3 + up.z * u3, col);
  }
}

