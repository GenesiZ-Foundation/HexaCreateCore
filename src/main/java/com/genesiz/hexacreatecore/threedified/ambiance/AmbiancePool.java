package com.genesiz.hexacreatecore.threedified.ambiance;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.ThreedifiedLod;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class AmbiancePool {

  public static final int MAX_PARTICLES = 840;
  private static final float SPAWN_RADIUS = 15.0f;
  private static final float CULL_RADIUS_SQ = 21.0f * 21.0f;
  private static final float METEOR_SPAWN_RADIUS = 240.0f;
  private static final float METEOR_MIN_RADIUS = 180.0f;
  private static final float METEOR_MAX_RADIUS = 520.0f;
  private static final float METEOR_HORIZON_MIN_RADIUS = 300.0f;
  private static final float METEOR_HORIZON_MAX_RADIUS = 800.0f;
  private static final float METEOR_CULL_RADIUS_SQ = 1800.0f * 1800.0f;
  private static final int[] METEOR_PALETTE = {
    0x4DA6FF, // Electric Blue
    0x4DF7FF, // Bright Cyan
    0xB85CFF, // Vivid Purple
    0xF5FAFF  // Starlight White
  };
  private static final int SPAWNS_PER_TICK = 12;
  private static final float DESPAWN_RADIUS_SQ = (SPAWN_RADIUS + 4.5f) * (SPAWN_RADIUS + 4.5f);

  private final float[] px = new float[MAX_PARTICLES];
  private final float[] py = new float[MAX_PARTICLES];
  private final float[] pz = new float[MAX_PARTICLES];
  private final float[] prevX = new float[MAX_PARTICLES];
  private final float[] prevY = new float[MAX_PARTICLES];
  private final float[] prevZ = new float[MAX_PARTICLES];

  private final float[] vx = new float[MAX_PARTICLES];
  private final float[] vy = new float[MAX_PARTICLES];
  private final float[] vz = new float[MAX_PARTICLES];

  private final float[] size = new float[MAX_PARTICLES];
  private final float[] phase = new float[MAX_PARTICLES];
  private final float[] coupling = new float[MAX_PARTICLES];
  private final float[] tailScale = new float[MAX_PARTICLES];

  private final int[] rgb = new int[MAX_PARTICLES];
  private final int[] age = new int[MAX_PARTICLES];
  private final int[] maxAge = new int[MAX_PARTICLES];
  private final byte[] renderKind = new byte[MAX_PARTICLES]; // 0 = mote, 1 = tumbling leaf, 2 = shooting-star meteor

  private final Vector3f fieldSample = new Vector3f();
  private final com.genesiz.hexacreatecore.threedified.ambiance.critters.CritterPool critters = new com.genesiz.hexacreatecore.threedified.ambiance.critters.CritterPool();
  private int cursor = 0;
  private float simTicks = 0.0f;

  public void clear() {
    for (int i = 0; i < MAX_PARTICLES; i++) {
      maxAge[i] = 0;
    }
    critters.clear();
    cursor = 0;
    simTicks = 0.0f;
  }


  public void tick(ClientLevel level, Vec3 playerEyePos, RandomSource rng) {
    int totalCap = Math.min(MAX_PARTICLES, AmbianceClientSettings.getMaxAmbianceParticles());
    if (totalCap <= 0) {
      clear();
      return;
    }
    int critterCap = totalCap / 4;
    int activeCap = totalCap - critterCap;
    critters.tick(level, playerEyePos, rng, critterCap);

    for (int i = activeCap; i < MAX_PARTICLES; i++) {
      maxAge[i] = 0;
    }

    simTicks += 1.0f;
    BlockPos centerBlock = BlockPos.containing(playerEyePos);
    boolean canSeeSky = level.canSeeSky(centerBlock);
    int spawnsPerTick = Math.max(1, Math.round(SPAWNS_PER_TICK * (activeCap / 420.0f)));
    int spawnedThisTick = 0;

    for (int i = 0; i < activeCap; i++) {
      if (age[i] >= maxAge[i]) {
        maxAge[i] = 0;
        if (spawnedThisTick < spawnsPerTick) {
          AmbiancePreset preset = AmbiancePreset.resolve(level, centerBlock, rng);
          spawnOne(level, playerEyePos, canSeeSky, preset, rng, activeCap);
          spawnedThisTick++;
        }
        continue;
      }
      prevX[i] = px[i];
      prevY[i] = py[i];
      prevZ[i] = pz[i];
      int nextAge = age[i] + 1;
      age[i] = nextAge;
      byte kind = renderKind[i];
      boolean isMeteor = (kind == AmbiancePreset.KIND_METEOR);
      if (isMeteor) {
        vy[i] -= 0.0045f;
        px[i] += vx[i];
        py[i] += vy[i];
        pz[i] += vz[i];
        float maxMeteorDistSq = (METEOR_MAX_RADIUS + 200.0f) * (METEOR_MAX_RADIUS + 200.0f);
        double dx = px[i] - playerEyePos.x;
        double dz = pz[i] - playerEyePos.z;
        if ((dx * dx + dz * dz) > maxMeteorDistSq) {
          maxAge[i] = 0;
        }
        continue;
      }
      AmbianceFluidField.sampleVelocity(level, px[i], py[i], pz[i], simTicks + phase[i] * 10.0f, canSeeSky, false, fieldSample);
      float drag = coupling[i];
      float targetVx = fieldSample.x;
      float targetVy = fieldSample.y;
      float targetVz = fieldSample.z;
      if (kind == AmbiancePreset.KIND_LEAF) {
        float flutterT = (nextAge * 0.21f) + phase[i];
        targetVx += Mth.cos(flutterT) * 0.026f;
        targetVy += -0.022f + Mth.sin(flutterT * 1.3f) * 0.016f;
        targetVz += Mth.sin(flutterT * 0.9f) * 0.026f;
      } else if (kind == AmbiancePreset.KIND_RAINDROP) {
        targetVx = fieldSample.x * 0.35f;
        targetVy = Math.max(-0.48f, vy[i] - 0.036f);
        targetVz = fieldSample.z * 0.35f;
      } else if (kind == AmbiancePreset.KIND_SNOW) {
        float swayT = (nextAge * 0.11f) + phase[i];
        targetVx = fieldSample.x * 0.75f + Mth.cos(swayT) * 0.010f;
        targetVy = -0.034f + fieldSample.y * 0.35f;
        targetVz = fieldSample.z * 0.75f + Mth.sin(swayT) * 0.010f;
      }
      fieldSample.set(targetVx, targetVy, targetVz);
      AmbiancePlayerWake.applyParticleWake(kind, px[i], py[i], pz[i], phase[i], fieldSample);
      vx[i] = Mth.lerp(drag, vx[i], fieldSample.x);
      vy[i] = (kind == AmbiancePreset.KIND_RAINDROP) ? fieldSample.y : Mth.lerp(drag, vy[i], fieldSample.y);
      vz[i] = Mth.lerp(drag, vz[i], fieldSample.z);
      px[i] += vx[i];
      py[i] += vy[i];
      pz[i] += vz[i];
      if (kind == AmbiancePreset.KIND_RAINDROP || kind == AmbiancePreset.KIND_SNOW) {
        BlockPos hitPos = BlockPos.containing(px[i], py[i], pz[i]);
        BlockState hitState = level.getBlockState(hitPos);
        if (hitState.isSolidRender(level, hitPos) || !hitState.getFluidState().isEmpty()) {
          maxAge[i] = 0;
        }
      }
      double dx = px[i] - playerEyePos.x;
      double dy = py[i] - playerEyePos.y;
      double dz = pz[i] - playerEyePos.z;
      if ((dx * dx + dy * dy + dz * dz) > DESPAWN_RADIUS_SQ) {
        maxAge[i] = 0;
      }
    }
    while (spawnedThisTick < spawnsPerTick) {
      AmbiancePreset preset = AmbiancePreset.resolve(level, centerBlock, rng);
      spawnOne(level, playerEyePos, canSeeSky, preset, rng, activeCap);
      spawnedThisTick++;
    }
  }

  private void spawnOne(ClientLevel level, Vec3 center, boolean canSeeSky, AmbiancePreset preset, RandomSource rng, int activeCap) {
    if (preset.renderKind == AmbiancePreset.KIND_SNOW && rng.nextFloat() < 0.65f) return;
    if (preset.renderKind == AmbiancePreset.KIND_RAINDROP && rng.nextFloat() < 0.55f) return;
    int slot = findOrRecycleSlot((float) center.x, (float) center.y, (float) center.z, activeCap);
    if (slot < 0) return;
    float sx;
    float sy;
    float sz;
    if (preset.isMeteor()) {
      float angle = rng.nextFloat() * Mth.TWO_PI;
      float bandRoll = rng.nextFloat();
      float horizDist;
      float oy;
      if (bandRoll < 0.20f) {
        horizDist = Mth.lerp(rng.nextFloat(), METEOR_HORIZON_MIN_RADIUS, METEOR_HORIZON_MAX_RADIUS);
        oy = Mth.lerp(rng.nextFloat(), -75.0f, 75.0f);
      } else if (bandRoll < 0.60f) {
        horizDist = Mth.lerp(rng.nextFloat(), METEOR_MIN_RADIUS, METEOR_MAX_RADIUS);
        oy = Mth.lerp(rng.nextFloat(), 220.0f, 420.0f);
      } else {
        horizDist = Mth.lerp(rng.nextFloat(), METEOR_MIN_RADIUS, METEOR_MAX_RADIUS);
        oy = -Mth.lerp(rng.nextFloat(), 200.0f, 380.0f);
      }
      sx = (float) center.x + Mth.cos(angle) * horizDist;
      sy = (float) center.y + oy;
      sz = (float) center.z + Mth.sin(angle) * horizDist;
    } else {
      var player = net.minecraft.client.Minecraft.getInstance().player;
      float ox;
      float oz;
      if (player != null && rng.nextFloat() < 0.70f) {
        float yawRad = (float) Math.toRadians(player.getYRot());
        float spread = (rng.nextFloat() - 0.5f) * 2.4f;
        float dirAngle = yawRad + spread;
        float dist = Mth.lerp(rng.nextFloat(), 3.0f, SPAWN_RADIUS);
        ox = -Mth.sin(dirAngle) * dist;
        oz = Mth.cos(dirAngle) * dist;
      } else {
        ox = (rng.nextFloat() * 2.0f - 1.0f) * SPAWN_RADIUS;
        oz = (rng.nextFloat() * 2.0f - 1.0f) * SPAWN_RADIUS;
      }
      float oy = (rng.nextFloat() * 2.0f - 0.55f) * (SPAWN_RADIUS * 0.65f);
      if (preset == AmbiancePreset.HOT_GROUND_DUST || preset == AmbiancePreset.DESERT_SAND) {
        oy = Mth.lerp(rng.nextFloat(), -3.0f, preset == AmbiancePreset.DESERT_SAND ? 6.5f : 3.2f);
      } else if (preset.renderKind == AmbiancePreset.KIND_SNOW) {
        oy = Mth.lerp(rng.nextFloat(), 3.0f, 15.0f);
      }
      sx = (float) center.x + ox;
      sy = (float) center.y + oy;
      sz = (float) center.z + oz;
    }
    if (preset.isLeaf() || preset.isCanopyRain()) {
      BlockPos probe = BlockPos.containing(sx, sy + 3.0f, sz);
      boolean foundLeaf = false;
      for (int dy = 0; dy <= 12; dy++) {
        BlockPos check = probe.above(dy);
        BlockState state = level.getBlockState(check);
        if (state.is(BlockTags.LEAVES)) {
          sx = check.getX() + rng.nextFloat();
          sy = check.getY() - 0.14f;
          sz = check.getZ() + rng.nextFloat();
          foundLeaf = true;
          break;
        }
      }
      if (!foundLeaf) {
        if (preset.isCanopyRain()) return;
        preset = AmbiancePreset.OVERWORLD_MOTES;
      }
    } else if (!preset.isMeteor()) {
      BlockPos pos = BlockPos.containing(sx, sy, sz);
      if (level.getBlockState(pos).isSolidRender(level, pos)) {
        return;
      }
    }
    px[slot] = prevX[slot] = sx;
    py[slot] = prevY[slot] = sy;
    pz[slot] = prevZ[slot] = sz;
    AmbianceFluidField.sampleVelocity(level, sx, sy, sz, simTicks, canSeeSky, preset.isMeteor(), fieldSample);
    if (preset.isMeteor()) {
      float speedScale = Mth.lerp(rng.nextFloat(), 0.90f, 1.30f);
      float yawJitter = (rng.nextFloat() - 0.5f) * 0.12f;
      float cosJ = Mth.cos(yawJitter);
      float sinJ = Mth.sin(yawJitter);
      vx[slot] = (fieldSample.x * cosJ - fieldSample.z * sinJ) * speedScale;
      vy[slot] = fieldSample.y * Mth.lerp(rng.nextFloat(), 0.85f, 1.20f);
      vz[slot] = (fieldSample.x * sinJ + fieldSample.z * cosJ) * speedScale;
      rgb[slot] = METEOR_PALETTE[rng.nextInt(METEOR_PALETTE.length)];
      tailScale[slot] = Mth.lerp(rng.nextFloat(), 1.0f, 5.0f);
    } else if (preset.isCanopyRain()) {
      vx[slot] = fieldSample.x * 0.25f;
      vy[slot] = -0.14f;
      vz[slot] = fieldSample.z * 0.25f;
      rgb[slot] = (rng.nextBoolean() ? preset.primaryColor : preset.secondaryColor) & 0x00FFFFFF;
      tailScale[slot] = 1.0f;
    } else {
      vx[slot] = fieldSample.x;
      vy[slot] = fieldSample.y;
      vz[slot] = fieldSample.z;
      rgb[slot] = (rng.nextBoolean() ? preset.primaryColor : preset.secondaryColor) & 0x00FFFFFF;
      tailScale[slot] = 1.0f;
    }
    int baseLife = Mth.nextInt(rng, preset.minLifeTicks, preset.maxLifeTicks);
    if (preset.isMeteor()) {
      float lifeMultiplier = Mth.lerp(rng.nextFloat(), 1.0f, 3.0f);
      baseLife = Math.round(baseLife * lifeMultiplier);
    }
    float baseSize = Mth.lerp(rng.nextFloat(), preset.minSize, preset.maxSize);
    size[slot] = preset.isMeteor() ? baseSize : Math.max(0.013f, baseSize * 0.5f);
    phase[slot] = rng.nextFloat() * Mth.TWO_PI;
    coupling[slot] = preset.fluidCoupling * (0.8f + rng.nextFloat() * 0.4f);
    age[slot] = 0;
    maxAge[slot] = baseLife;
    renderKind[slot] = preset.renderKind;
  }

  private int findOrRecycleSlot(float cx, float cy, float cz, int activeCap) {
    int furthestIdx = -1;
    float furthestDistSq = -1.0f;
    for (int k = 0; k < activeCap; k++) {
      int idx = (cursor + k) % activeCap;
      if (maxAge[idx] <= 0) {
        cursor = (idx + 1) % activeCap;
        return idx;
      }
      if (renderKind[idx] != AmbiancePreset.KIND_METEOR) {
        float dx = px[idx] - cx;
        float dy = py[idx] - cy;
        float dz = pz[idx] - cz;
        float dSq = dx * dx + dy * dy + dz * dz;
        if (dSq > furthestDistSq) {
          furthestDistSq = dSq;
          furthestIdx = idx;
        }
      }
    }
    return furthestIdx;
  }

  public void render(VertexConsumer consumer, Matrix4f poseMat, Camera camera, float partialTick) {
    int totalCap = Math.min(MAX_PARTICLES, AmbianceClientSettings.getMaxAmbianceParticles());
    if (totalCap <= 0) return;
    int critterCap = totalCap / 4;
    int activeCap = totalCap - critterCap;

    critters.render(consumer, poseMat, camera, partialTick, critterCap);

    Vec3 camPos = camera.getPosition();
    Quaternionf camRot = camera.rotation();
    Quaternionf cubeRot = new Quaternionf();
    Vector3f right = new Vector3f(1.0f, 0.0f, 0.0f).rotate(camRot);
    Vector3f axisA = new Vector3f();
    Vector3f axisB = new Vector3f();
    Vector3f velDir = new Vector3f();
    Vector3f sideVec = new Vector3f();

    for (int i = 0; i < activeCap; i++) {
      int life = maxAge[i];
      if (life <= 0) continue;
      float rx = Mth.lerp(partialTick, prevX[i], px[i]) - (float) camPos.x;
      float ry = Mth.lerp(partialTick, prevY[i], py[i]) - (float) camPos.y;
      float rz = Mth.lerp(partialTick, prevZ[i], pz[i]) - (float) camPos.z;
      float s = size[i];
      byte kind = renderKind[i];
      float lodRadius = (kind == 2) ? (4.5f * tailScale[i]) : (s * 2.5f);
      float lod = ThreedifiedLod.computeScreenLod(poseMat, rx, ry, rz, lodRadius);
      if (lod <= 0.0f) continue;
      float lifeProg = (age[i] + partialTick) / (float) life;
      float fadeIn = Mth.clamp(lifeProg * 7.0f, 0.0f, 1.0f);
      float fadeOut = Mth.clamp((1.0f - lifeProg) * 3.5f, 0.0f, 1.0f);
      if (kind == 2) {
        velDir.set(vx[i], vy[i], vz[i]);
        float speed = velDir.length();
        if (speed < 1.0e-4f) continue;
        velDir.div(speed);
        sideVec.set(rx, ry, rz).cross(velDir);
        if (sideVec.lengthSquared() < 1.0e-5f) {
          sideVec.set(right);
        } else {
          sideVec.normalize();
        }
        float flashEnvelope = fadeIn * fadeOut;
        int headAlpha = Math.round(255.0f * flashEnvelope);
        if (headAlpha <= 4) continue;
        float dist = Mth.sqrt(rx * rx + ry * ry + rz * rz);
        float distScale = Mth.clamp(dist / 220.0f, 1.0f, 2.6f);
        float baseTail = Mth.clamp(speed * (2.6f + flashEnvelope * 2.2f), 3.2f, 6.5f) * distScale;
        float tailLength = baseTail * tailScale[i];
        float minScreenWidth = dist * 0.0024f;
        float headHalfW = Math.max(s * (1.15f + 0.55f * flashEnvelope), minScreenWidth);
        float tailHalfW = headHalfW * 0.10f;
        pushTaperedMeteor(
          consumer, poseMat,
          rx, ry, rz,
          velDir, sideVec,
          tailLength, headHalfW, tailHalfW,
          rgb[i], headAlpha
        );
      } else if (kind == 1) {
        int alpha = Math.round(210.0f * fadeIn * fadeOut * Mth.clamp(lod * 1.4f, 0.25f, 1.0f));
        if (alpha <= 4) continue;
        int color = (alpha << 24) | rgb[i];
        float spin = (age[i] + partialTick) * 0.18f + phase[i];
        float tilt = Mth.sin(spin * 0.7f) * 0.85f;
        float cosS = Mth.cos(spin);
        float sinS = Mth.sin(spin);
        float cosT = Mth.cos(tilt);
        float sinT = Mth.sin(tilt);
        axisA.set(cosS * s, sinT * (s * 0.65f), sinS * s);
        axisB.set(-sinS * cosT * (s * 0.75f), cosT * (s * 0.75f), cosS * cosT * (s * 0.75f));
        pushQuad(consumer, poseMat, rx, ry, rz, axisA, axisB, color);
      } else if (kind == AmbiancePreset.KIND_RAINDROP) {
        int alpha = Math.round(185.0f * fadeIn * fadeOut * Mth.clamp(lod * 1.4f, 0.30f, 1.0f));
        if (alpha <= 4) continue;
        int color = (alpha << 24) | rgb[i];
        velDir.set(vx[i], vy[i], vz[i]);
        float speed = velDir.length();
        if (speed < 1.0e-4f) continue;
        velDir.div(speed);
        sideVec.set(rx, ry, rz).cross(velDir);
        if (sideVec.lengthSquared() < 1.0e-5f) {
          sideVec.set(right);
        } else {
          sideVec.normalize();
        }
        float dropHalfLen = Mth.clamp(speed * 0.65f, 0.08f, 0.24f);
        axisA.set(sideVec).mul(s * 0.55f);
        axisB.set(velDir).mul(dropHalfLen);
        pushQuad(consumer, poseMat, rx, ry, rz, axisA, axisB, color);
      } else {
        int alpha = Math.round(185.0f * fadeIn * fadeOut * Mth.clamp(lod * 1.4f, 0.25f, 1.0f));
        if (alpha <= 4) continue;
        float rotY = (age[i] + partialTick) * 0.045f + phase[i];
        float rotX = Mth.sin(rotY * 0.75f + phase[i]) * 0.65f;
        cubeRot.identity().rotateY(rotY).rotateX(rotX);
        axisA.set(s, 0.0f, 0.0f).rotate(cubeRot);
        axisB.set(0.0f, s, 0.0f).rotate(cubeRot);
        velDir.set(0.0f, 0.0f, s).rotate(cubeRot);
        pushCube(consumer, poseMat, rx, ry, rz, axisA, axisB, velDir, rgb[i], alpha);
      }
    }
  }

  private static void pushTaperedMeteor(
    VertexConsumer consumer, Matrix4f mat,
    float hx, float hy, float hz,
    Vector3f velDir, Vector3f sideVec,
    float tailLength, float headHalfW, float tailHalfW,
    int baseRgb, int headAlpha
  ) {
    int baseR = (baseRgb >> 16) & 0xFF;
    int baseG = (baseRgb >> 8) & 0xFF;
    int baseB = baseRgb & 0xFF;

    int headR = Math.min(255, baseR + 90);
    int headG = Math.min(255, baseG + 90);
    int headB = Math.min(255, baseB + 90);

    float tx = hx - velDir.x * tailLength;
    float ty = hy - velDir.y * tailLength;
    float tz = hz - velDir.z * tailLength;

    RawGeometry.vertex(consumer, mat, hx + sideVec.x * headHalfW, hy + sideVec.y * headHalfW, hz + sideVec.z * headHalfW, headR, headG, headB, headAlpha);
    RawGeometry.vertex(consumer, mat, hx - sideVec.x * headHalfW, hy - sideVec.y * headHalfW, hz - sideVec.z * headHalfW, headR, headG, headB, headAlpha);
    RawGeometry.vertex(consumer, mat, tx - sideVec.x * tailHalfW, ty - sideVec.y * tailHalfW, tz - sideVec.z * tailHalfW, baseR, baseG, baseB, 0);
    RawGeometry.vertex(consumer, mat, tx + sideVec.x * tailHalfW, ty + sideVec.y * tailHalfW, tz + sideVec.z * tailHalfW, baseR, baseG, baseB, 0);
  }

  private static void pushQuad(
    VertexConsumer consumer, Matrix4f mat,
    float cx, float cy, float cz,
    Vector3f axisA, Vector3f axisB,
    int hexColor
  ) {
    int a = (hexColor >> 24) & 0xFF;
    int r = (hexColor >> 16) & 0xFF;
    int g = (hexColor >> 8) & 0xFF;
    int b = hexColor & 0xFF;

    RawGeometry.vertex(consumer, mat, cx + axisA.x + axisB.x, cy + axisA.y + axisB.y, cz + axisA.z + axisB.z, r, g, b, a);
    RawGeometry.vertex(consumer, mat, cx - axisA.x + axisB.x, cy - axisA.y + axisB.y, cz - axisA.z + axisB.z, r, g, b, a);
    RawGeometry.vertex(consumer, mat, cx - axisA.x - axisB.x, cy - axisA.y - axisB.y, cz - axisA.z - axisB.z, r, g, b, a);
    RawGeometry.vertex(consumer, mat, cx + axisA.x - axisB.x, cy + axisA.y - axisB.y, cz + axisA.z - axisB.z, r, g, b, a);
  }

  private static void pushCube(
    VertexConsumer consumer, Matrix4f mat,
    float cx, float cy, float cz,
    Vector3f ax, Vector3f ay, Vector3f az,
    int baseRgb, int alpha
  ) {
    int baseR = (baseRgb >> 16) & 0xFF;
    int baseG = (baseRgb >> 8) & 0xFF;
    int baseB = baseRgb & 0xFF;

    int topR = baseR, topG = baseG, topB = baseB;
    int sideR = (baseR * 224) >> 8, sideG = (baseG * 224) >> 8, sideB = (baseB * 224) >> 8;
    int botR = (baseR * 190) >> 8, botG = (baseG * 190) >> 8, botB = (baseB * 190) >> 8;

    RawGeometry.vertex(consumer, mat, cx + ax.x + ay.x + az.x, cy + ax.y + ay.y + az.y, cz + ax.z + ay.z + az.z, sideR, sideG, sideB, alpha);
    RawGeometry.vertex(consumer, mat, cx - ax.x + ay.x + az.x, cy - ax.y + ay.y + az.y, cz - ax.z + ay.z + az.z, sideR, sideG, sideB, alpha);
    RawGeometry.vertex(consumer, mat, cx - ax.x - ay.x + az.x, cy - ax.y - ay.y + az.y, cz - ax.z - ay.z + az.z, sideR, sideG, sideB, alpha);
    RawGeometry.vertex(consumer, mat, cx + ax.x - ay.x + az.x, cy + ax.y - ay.y + az.y, cz + ax.z - ay.z + az.z, sideR, sideG, sideB, alpha);

    RawGeometry.vertex(consumer, mat, cx - ax.x + ay.x - az.x, cy - ax.y + ay.y - az.y, cz - ax.z + ay.z - az.z, sideR, sideG, sideB, alpha);
    RawGeometry.vertex(consumer, mat, cx + ax.x + ay.x - az.x, cy + ax.y + ay.y - az.y, cz + ax.z + ay.z - az.z, sideR, sideG, sideB, alpha);
    RawGeometry.vertex(consumer, mat, cx + ax.x - ay.x - az.x, cy + ax.y - ay.y - az.y, cz + ax.z - ay.z - az.z, sideR, sideG, sideB, alpha);
    RawGeometry.vertex(consumer, mat, cx - ax.x - ay.x - az.x, cy - ax.y - ay.y - az.y, cz - ax.z - ay.z - az.z, sideR, sideG, sideB, alpha);

    RawGeometry.vertex(consumer, mat, cx + ax.x + ay.x - az.x, cy + ax.y + ay.y - az.y, cz + ax.z + ay.z - az.z, topR, topG, topB, alpha);
    RawGeometry.vertex(consumer, mat, cx - ax.x + ay.x - az.x, cy - ax.y + ay.y - az.y, cz - ax.z + ay.z - az.z, topR, topG, topB, alpha);
    RawGeometry.vertex(consumer, mat, cx - ax.x + ay.x + az.x, cy - ax.y + ay.y + az.y, cz - ax.z + ay.z + az.z, topR, topG, topB, alpha);
    RawGeometry.vertex(consumer, mat, cx + ax.x + ay.x + az.x, cy + ax.y + ay.y + az.y, cz + ax.z + ay.z + az.z, topR, topG, topB, alpha);

    RawGeometry.vertex(consumer, mat, cx + ax.x - ay.x + az.x, cy + ax.y - ay.y + az.y, cz + ax.z - ay.z + az.z, botR, botG, botB, alpha);
    RawGeometry.vertex(consumer, mat, cx - ax.x - ay.x + az.x, cy - ax.y - ay.y + az.y, cz - ax.z - ay.z + az.z, botR, botG, botB, alpha);
    RawGeometry.vertex(consumer, mat, cx - ax.x - ay.x - az.x, cy - ax.y - ay.y - az.y, cz - ax.z - ay.z - az.z, botR, botG, botB, alpha);
    RawGeometry.vertex(consumer, mat, cx + ax.x - ay.x - az.x, cy + ax.y - ay.y - az.y, cz + ax.z - ay.z - az.z, botR, botG, botB, alpha);

    RawGeometry.vertex(consumer, mat, cx + ax.x + ay.x - az.x, cy + ax.y + ay.y - az.y, cz + ax.z + ay.z - az.z, sideR, sideG, sideB, alpha);
    RawGeometry.vertex(consumer, mat, cx + ax.x + ay.x + az.x, cy + ax.y + ay.y + az.y, cz + ax.z + ay.z + az.z, sideR, sideG, sideB, alpha);
    RawGeometry.vertex(consumer, mat, cx + ax.x - ay.x + az.x, cy + ax.y - ay.y + az.y, cz + ax.z - ay.z + az.z, sideR, sideG, sideB, alpha);
    RawGeometry.vertex(consumer, mat, cx + ax.x - ay.x - az.x, cy + ax.y - ay.y - az.y, cz + ax.z - ay.z - az.z, sideR, sideG, sideB, alpha);

    RawGeometry.vertex(consumer, mat, cx - ax.x + ay.x + az.x, cy - ax.y + ay.y + az.y, cz - ax.z + ay.z + az.z, sideR, sideG, sideB, alpha);
    RawGeometry.vertex(consumer, mat, cx - ax.x + ay.x - az.x, cy - ax.y + ay.y - az.y, cz - ax.z + ay.z - az.z, sideR, sideG, sideB, alpha);
    RawGeometry.vertex(consumer, mat, cx - ax.x - ay.x - az.x, cy - ax.y - ay.y - az.y, cz - ax.z - ay.z - az.z, sideR, sideG, sideB, alpha);
    RawGeometry.vertex(consumer, mat, cx - ax.x - ay.x + az.x, cy - ax.y - ay.y + az.y, cz - ax.z - ay.z + az.z, sideR, sideG, sideB, alpha);
  }
}

