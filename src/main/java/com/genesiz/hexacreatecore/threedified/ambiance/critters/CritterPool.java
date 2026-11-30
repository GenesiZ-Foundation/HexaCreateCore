package com.genesiz.hexacreatecore.threedified.ambiance.critters;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.ThreedifiedLod;
import com.genesiz.hexacreatecore.threedified.ambiance.AmbiancePlayerWake;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds.CritterKind;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class CritterPool {

  public static final int MAX_CRITTERS = 240;
  private static final float DESPAWN_RADIUS_SQ = 26.0f * 26.0f;

  public final CritterKind[] kind = new CritterKind[MAX_CRITTERS];
  public final float[] px = new float[MAX_CRITTERS];
  public final float[] py = new float[MAX_CRITTERS];
  public final float[] pz = new float[MAX_CRITTERS];
  public final float[] prevX = new float[MAX_CRITTERS];
  public final float[] prevY = new float[MAX_CRITTERS];
  public final float[] prevZ = new float[MAX_CRITTERS];
  public final float[] vx = new float[MAX_CRITTERS];
  public final float[] vy = new float[MAX_CRITTERS];
  public final float[] vz = new float[MAX_CRITTERS];

  public final float[] startX = new float[MAX_CRITTERS];
  public final float[] startY = new float[MAX_CRITTERS];
  public final float[] startZ = new float[MAX_CRITTERS];
  public final float[] endX = new float[MAX_CRITTERS];
  public final float[] endY = new float[MAX_CRITTERS];
  public final float[] endZ = new float[MAX_CRITTERS];
  public final float[] progress = new float[MAX_CRITTERS];
  public final float[] speed = new float[MAX_CRITTERS];
  public final int[] stateTimer = new int[MAX_CRITTERS];

  public final float[] phase = new float[MAX_CRITTERS];
  public final float[] size = new float[MAX_CRITTERS];
  public final int[] rgb = new int[MAX_CRITTERS];
  public final int[] age = new int[MAX_CRITTERS];
  public final int[] maxAge = new int[MAX_CRITTERS];

  public final Vector3f fluidSample = new Vector3f();
  public final BlockPos.MutableBlockPos groundProbe = new BlockPos.MutableBlockPos();
  private float simTicks = 0.0f;
  private int cursor = 0;

  public void clear() {
    for (int i = 0; i < MAX_CRITTERS; i++) {
      maxAge[i] = 0;
      kind[i] = null;
    }
    cursor = 0;
    simTicks = 0.0f;
  }

  public int allocSlot(CritterKind critterKind, int cap) {
    int limit = Math.min(MAX_CRITTERS, cap);
    for (int k = 0; k < limit; k++) {
      int idx = (cursor + k) % limit;
      if (maxAge[idx] <= 0) {
        cursor = (idx + 1) % limit;
        kind[idx] = critterKind;
        return idx;
      }
    }
    return -1;
  }

  public void applyWakeScatter(int i, float wakeX, float wakeY, float wakeZ, float wakeSpeed, float radiusSq, float push) {
    float dx = px[i] - wakeX;
    float dy = py[i] - (wakeY + 1.0f);
    float dz = pz[i] - wakeZ;
    float dSq = dx * dx + dy * dy + dz * dz;
    if (dSq < radiusSq && dSq > 1.0e-4f) {
      float invD = Mth.invSqrt(dSq);
      float strength = push * (1.0f + wakeSpeed * 2.2f);
      vx[i] += dx * invD * strength;
      vy[i] += 0.035f;
      vz[i] += dz * invD * strength;
      if (stateTimer[i] > 0) stateTimer[i] = 0;
    }
  }

  public void tick(ClientLevel level, Vec3 playerEyePos, RandomSource rng, int critterCap) {
    int limit = Math.min(MAX_CRITTERS, critterCap);
    if (limit <= 0) {
      clear();
      return;
    }
    for (int i = limit; i < MAX_CRITTERS; i++) maxAge[i] = 0;

    simTicks += 1.0f;
    CritterSpawner.trySpawnAmbientCritters(level, playerEyePos, rng, this, limit);

    boolean hasWake = AmbiancePlayerWake.valid;
    float wakeX = (float) AmbiancePlayerWake.posX;
    float wakeY = (float) AmbiancePlayerWake.posY;
    float wakeZ = (float) AmbiancePlayerWake.posZ;
    float wakeSpeed = AmbiancePlayerWake.horizSpeed;

    for (int i = 0; i < limit; i++) {
      int life = maxAge[i];
      CritterKind k = kind[i];
      if (life <= 0 || k == null) continue;

      int nextAge = age[i] + 1;
      if (nextAge >= life) {
        maxAge[i] = 0;
        continue;
      }
      age[i] = nextAge;
      prevX[i] = px[i];
      prevY[i] = py[i];
      prevZ[i] = pz[i];

      k.tick(this, i, level, playerEyePos, rng, simTicks, hasWake, wakeX, wakeY, wakeZ, wakeSpeed);

      if (maxAge[i] > 0) {
        double camDx = px[i] - playerEyePos.x;
        double camDz = pz[i] - playerEyePos.z;
        if ((camDx * camDx + camDz * camDz) > DESPAWN_RADIUS_SQ) {
          maxAge[i] = 0;
        }
      }
    }
  }

  public void render(VertexConsumer consumer, Matrix4f poseMat, Camera camera, float partialTick, int critterCap) {
    int limit = Math.min(MAX_CRITTERS, critterCap);
    if (limit <= 0) return;

    Vec3 camPos = camera.getPosition();
    Vector3f right = new Vector3f(1.0f, 0.0f, 0.0f).rotate(camera.rotation());
    Vector3f up = new Vector3f(0.0f, 1.0f, 0.0f).rotate(camera.rotation());

    for (int i = 0; i < limit; i++) {
      int life = maxAge[i];
      CritterKind k = kind[i];
      if (life <= 0 || k == null) continue;

      float rx = Mth.lerp(partialTick, prevX[i], px[i]) - (float) camPos.x;
      float ry = Mth.lerp(partialTick, prevY[i], py[i]) - (float) camPos.y;
      float rz = Mth.lerp(partialTick, prevZ[i], pz[i]) - (float) camPos.z;
      float s = size[i];

      float lod = ThreedifiedLod.computeScreenLod(poseMat, rx, ry, rz, s * 3.0f);
      if (lod <= 0.0f) continue;

      float animAge = age[i] + partialTick;
      float lifeProg = animAge / (float) life;
      float envFade = Mth.clamp(lifeProg * 8.0f, 0.0f, 1.0f) * Mth.clamp((1.0f - lifeProg) * 5.0f, 0.0f, 1.0f);

      k.render(this, i, consumer, poseMat, right, up, rx, ry, rz, animAge, envFade);
    }
  }

  public static void pushBillboardQuad(
    VertexConsumer vc, Matrix4f mat,
    float cx, float cy, float cz,
    Vector3f right, Vector3f up,
    float halfW, float halfH, int col
  ) {
    float rx = right.x * halfW, ry = right.y * halfW, rz = right.z * halfW;
    float ux = up.x * halfH,    uy = up.y * halfH,    uz = up.z * halfH;
    RawGeometry.vertex(vc, mat, cx - rx - ux, cy - ry - uy, cz - rz - uz, col);
    RawGeometry.vertex(vc, mat, cx - rx + ux, cy - ry + uy, cz - rz + uz, col);
    RawGeometry.vertex(vc, mat, cx + rx + ux, cy + ry + uy, cz + rz + uz, col);
    RawGeometry.vertex(vc, mat, cx + rx - ux, cy + ry - uy, cz + rz - uz, col);
  }

  public static void pushFlappingWings(
    VertexConsumer vc, Matrix4f mat,
    float cx, float cy, float cz,
    float velX, float velZ, float s, float flapAngle, int col
  ) {
    float hSq = velX * velX + velZ * velZ;
    float invH = (hSq > 1.0e-8f) ? Mth.invSqrt(hSq) : 0.0f;
    float fwdX = (invH > 0.0f) ? (velX * invH) : 1.0f;
    float fwdZ = (invH > 0.0f) ? (velZ * invH) : 0.0f;
    float rightX = -fwdZ;
    float rightZ = fwdX;

    float span = Mth.cos(flapAngle) * s;
    float lift = Mth.sin(flapAngle) * s;
    float halfLen = s * 0.78f;

    float fx = fwdX * halfLen, fz = fwdZ * halfLen;
    float rx = rightX * span,  rz = rightZ * span;

    RawGeometry.vertex(vc, mat, cx - fx,      cy,        cz - fz,      col);
    RawGeometry.vertex(vc, mat, cx + fx,      cy,        cz + fz,      col);
    RawGeometry.vertex(vc, mat, cx + fx + rx, cy + lift, cz + fz + rz, col);
    RawGeometry.vertex(vc, mat, cx - fx + rx, cy + lift, cz - fz + rz, col);

    RawGeometry.vertex(vc, mat, cx - fx,      cy,        cz - fz,      col);
    RawGeometry.vertex(vc, mat, cx - fx - rx, cy + lift, cz - fz - rz, col);
    RawGeometry.vertex(vc, mat, cx + fx - rx, cy + lift, cz + fz - rz, col);
    RawGeometry.vertex(vc, mat, cx + fx,      cy,        cz + fz,      col);
  }
}
