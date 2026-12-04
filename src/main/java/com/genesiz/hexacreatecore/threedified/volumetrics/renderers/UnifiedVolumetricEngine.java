package com.genesiz.hexacreatecore.threedified.volumetrics.renderers;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.BlackHoleVolumetricDictionary;
import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.VolumetricDictionary;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class UnifiedVolumetricEngine {

  private UnifiedVolumetricEngine() {}

  public static void renderBoxVolume(
    PoseStack ps,
    MultiBufferSource bufferSource,
    float centerX, float centerY, float centerZ,
    float coreHalfW, float coreHalfH, float coreHalfD,
    float horizonThickness,
    int shellCount,
    float timeSeconds,
    VolumetricDictionary dictionary
  ) {
    renderBoxVolume(
      ps, bufferSource, centerX, centerY, centerZ,
      coreHalfW, coreHalfH, coreHalfD, horizonThickness, shellCount,
      timeSeconds, dictionary, false
    );
  }

  public static void renderBoxVolume(
    PoseStack ps,
    MultiBufferSource bufferSource,
    float centerX, float centerY, float centerZ,
    float coreHalfW, float coreHalfH, float coreHalfD,
    float horizonThickness,
    int shellCount,
    float timeSeconds,
    VolumetricDictionary dictionary,
    boolean spherical
  ) {
    RenderSystem.enableDepthTest();
    RenderSystem.enableCull();

    RenderSystem.disableBlend();
    RenderSystem.depthMask(true);
    renderBoxCoreOnly(ps, bufferSource, centerX, centerY, centerZ, coreHalfW, coreHalfH, coreHalfD, timeSeconds, dictionary, spherical);
    if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
      bs.endBatch(RawGeometry.DIALOGUE_SOLID);
    }

    RenderSystem.enableBlend();
    RenderSystem.defaultBlendFunc();
    RenderSystem.depthMask(false);
    renderBoxHorizonOnly(ps, bufferSource, centerX, centerY, centerZ, coreHalfW, coreHalfH, coreHalfD, horizonThickness, shellCount, timeSeconds, dictionary, spherical);
    if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
      bs.endBatch(RawGeometry.DIALOGUE_SOLID);
    }

    RenderSystem.depthMask(true);
  }

  public static void renderBoxCoreOnly(
    PoseStack ps,
    MultiBufferSource bufferSource,
    float centerX, float centerY, float centerZ,
    float coreHalfW, float coreHalfH, float coreHalfD,
    float timeSeconds,
    VolumetricDictionary dictionary
  ) {
    renderBoxCoreOnly(ps, bufferSource, centerX, centerY, centerZ, coreHalfW, coreHalfH, coreHalfD, timeSeconds, dictionary, false);
  }

  public static void renderBoxCoreOnly(
    PoseStack ps,
    MultiBufferSource bufferSource,
    float centerX, float centerY, float centerZ,
    float coreHalfW, float coreHalfH, float coreHalfD,
    float timeSeconds,
    VolumetricDictionary dictionary,
    boolean spherical
  ) {
    ps.pushPose();
    ps.translate(centerX, centerY, centerZ);

    Matrix4f poseMat = ps.last().pose();
    Matrix3f normMat = ps.last().normal();
    Vector3f viewDir = computeViewDir(poseMat);

    int coreArgb = (dictionary instanceof BlackHoleVolumetricDictionary bh) ? bh.coreColor() : 0xFF020205;
    VertexConsumer coreVc = bufferSource.getBuffer(RawGeometry.DIALOGUE_SOLID);
    drawFeatheredSuperellipsoid(
      coreVc, poseMat, normMat, viewDir,
      coreHalfW * 0.92f, coreHalfH * 0.92f, coreHalfD * 0.92f,
      0.0f, timeSeconds, coreArgb | 0xFF000000, true, spherical, null
    );
    ps.popPose();
  }

  public static void renderBoxHorizonOnly(
    PoseStack ps,
    MultiBufferSource bufferSource,
    float centerX, float centerY, float centerZ,
    float coreHalfW, float coreHalfH, float coreHalfD,
    float horizonThickness,
    int shellCount,
    float timeSeconds,
    VolumetricDictionary dictionary
  ) {
    renderBoxHorizonOnly(ps, bufferSource, centerX, centerY, centerZ, coreHalfW, coreHalfH, coreHalfD, horizonThickness, shellCount, timeSeconds, dictionary, false);
  }

  public static void renderBoxHorizonOnly(
    PoseStack ps,
    MultiBufferSource bufferSource,
    float centerX, float centerY, float centerZ,
    float coreHalfW, float coreHalfH, float coreHalfD,
    float horizonThickness,
    int shellCount,
    float timeSeconds,
    VolumetricDictionary dictionary,
    boolean spherical
  ) {
    ps.pushPose();
    ps.translate(centerX, centerY, centerZ);

    Matrix4f poseMat = ps.last().pose();
    Matrix3f normMat = ps.last().normal();
    Vector3f viewDir = computeViewDir(poseMat);

    int coreArgb = (dictionary instanceof BlackHoleVolumetricDictionary bh) ? bh.coreColor() : 0xFF020205;

    float maxR = Math.max(coreHalfW, Math.max(coreHalfH, coreHalfD)) + horizonThickness;
    float lod = com.genesiz.hexacreatecore.threedified.ThreedifiedLod.computeScreenLod(poseMat, 0.0f, 0.0f, 0.0f, maxR);
    if (lod <= 0.0f) { ps.popPose(); return; }
    int shells = com.genesiz.hexacreatecore.threedified.ThreedifiedLod.scaleSegments(Math.max(3, shellCount), 2, lod);

    VertexConsumer shellVc = bufferSource.getBuffer(RawGeometry.DIALOGUE_SOLID);

    for (int i = 1; shells >= i; i++) {
      float shellT = (float) i / shells;
      float expand = horizonThickness * shellT;
      float pulse = 1.0f + 0.02f * (float) Math.sin(timeSeconds * 3.6D - shellT * 2.4D);

      float hw = (coreHalfW + expand) * pulse;
      float hh = (coreHalfH + expand) * pulse;
      float hd = (coreHalfD + expand * 0.95f) * pulse;

      drawFeatheredSuperellipsoid(
        shellVc, poseMat, normMat, viewDir,
        hw, hh, hd,
        shellT, timeSeconds, coreArgb, false, spherical, dictionary
      );
    }
    ps.popPose();
  }


  private static Vector3f computeViewDir(Matrix4f poseMat) {
    Vector3f viewDir = new Vector3f(-poseMat.m30(), -poseMat.m31(), -poseMat.m32());
    if (viewDir.lengthSquared() > 1.0e-6f) {
      viewDir.normalize();
    } else {
      viewDir.set(0.0f, 0.0f, 1.0f);
    }
    return viewDir;
  }

  private static final int SE_STACKS = 12;
  private static final int SE_SLICES = 20;
  private static final float[] SE_COS_PHI = new float[SE_STACKS + 1];
  private static final float[] SE_SIN_PHI = new float[SE_STACKS + 1];
  private static final float[] SE_COS_THETA = new float[SE_SLICES + 1];
  private static final float[] SE_SIN_THETA = new float[SE_SLICES + 1];
  private static final float[] SPH_COS_PHI = new float[SE_STACKS + 1];
  private static final float[] SPH_SIN_PHI = new float[SE_STACKS + 1];
  private static final float[] SPH_COS_THETA = new float[SE_SLICES + 1];
  private static final float[] SPH_SIN_THETA = new float[SE_SLICES + 1];

  static {
    final float exp = 0.48f;
    for (int i = 0; SE_STACKS >= i; i++) {
      double phi = -Math.PI * 0.5D + (Math.PI * i) / SE_STACKS;
      SE_COS_PHI[i] = signedPow(Math.cos(phi), exp);
      SE_SIN_PHI[i] = signedPow(Math.sin(phi), exp);
      SPH_COS_PHI[i] = (float) Math.cos(phi);
      SPH_SIN_PHI[i] = (float) Math.sin(phi);
    }
    for (int j = 0; SE_SLICES >= j; j++) {
      double theta = (Math.PI * 2.0D * j) / SE_SLICES;
      SE_COS_THETA[j] = signedPow(Math.cos(theta), exp);
      SE_SIN_THETA[j] = signedPow(Math.sin(theta), exp);
      SPH_COS_THETA[j] = (float) Math.cos(theta);
      SPH_SIN_THETA[j] = (float) Math.sin(theta);
    }
  }

  private static void drawFeatheredSuperellipsoid(
    VertexConsumer vc,
    Matrix4f poseMat,
    Matrix3f normMat,
    Vector3f viewDir,
    float hw, float hh, float hd,
    float shellT,
    float timeSeconds,
    int coreArgb,
    boolean isCore,
    boolean spherical,
    VolumetricDictionary dict
  ) {
    float[] cosPhiArr = spherical ? SPH_COS_PHI : SE_COS_PHI;
    float[] sinPhiArr = spherical ? SPH_SIN_PHI : SE_SIN_PHI;
    float[] cosThetaArr = spherical ? SPH_COS_THETA : SE_COS_THETA;
    float[] sinThetaArr = spherical ? SPH_SIN_THETA : SE_SIN_THETA;

    Vector3f tmpNorm = new Vector3f();
    int stride = SE_SLICES + 1;
    int[] cols = new int[(SE_STACKS + 1) * stride];

    for (int i = 0; SE_STACKS >= i; i++) {
      float cosPhi = cosPhiArr[i];
      float sinPhi = sinPhiArr[i];
      int row = i * stride;
      for (int j = 0; SE_SLICES >= j; j++) {
        float nx = cosPhi * cosThetaArr[j];
        float nz = cosPhi * sinThetaArr[j];
        cols[row + j] = shadeVertex(nx, sinPhi, nz, shellT, timeSeconds, coreArgb, isCore, dict, normMat, viewDir, tmpNorm);
      }
    }

    for (int i = 0; SE_STACKS > i; i++) {
      float cosPhi0 = cosPhiArr[i];
      float sinPhi0 = sinPhiArr[i];
      float cosPhi1 = cosPhiArr[i + 1];
      float sinPhi1 = sinPhiArr[i + 1];
      int r0 = i * stride;
      int r1 = (i + 1) * stride;

      for (int j = 0; SE_SLICES > j; j++) {
        int c00 = cols[r0 + j];
        int c10 = cols[r0 + j + 1];
        int c11 = cols[r1 + j + 1];
        int c01 = cols[r1 + j];
        if (((c00 | c10 | c11 | c01) >>> 24) == 0) continue;

        float cosT0 = cosThetaArr[j];
        float sinT0 = sinThetaArr[j];
        float cosT1 = cosThetaArr[j + 1];
        float sinT1 = sinThetaArr[j + 1];

        RawGeometry.vertex(vc, poseMat, cosPhi0 * cosT0 * hw, sinPhi0 * hh, cosPhi0 * sinT0 * hd, c00);
        RawGeometry.vertex(vc, poseMat, cosPhi1 * cosT0 * hw, sinPhi1 * hh, cosPhi1 * sinT0 * hd, c01);
        RawGeometry.vertex(vc, poseMat, cosPhi1 * cosT1 * hw, sinPhi1 * hh, cosPhi1 * sinT1 * hd, c11);
        RawGeometry.vertex(vc, poseMat, cosPhi0 * cosT1 * hw, sinPhi0 * hh, cosPhi0 * sinT1 * hd, c10);
      }
    }
  }

  private static int shadeVertex(
    float nx, float ny, float nz,
    float shellT, float timeSeconds,
    int coreArgb, boolean isCore,
    VolumetricDictionary dict,
    Matrix3f normMat, Vector3f viewDir, Vector3f tmpNorm
  ) {
    tmpNorm.set(nx, ny, nz);
    normMat.transform(tmpNorm);
    float lenSq = tmpNorm.lengthSquared();
    float signedDot = (lenSq > 1.0e-6f) ? (tmpNorm.dot(viewDir) * Mth.invSqrt(lenSq)) : 1.0f;

    if (-0.22f > signedDot) {
      return 0x00000000;
    }

    float ndotv = Math.abs(signedDot);

    if (isCore) {
      float coreFade = (float) Math.sqrt(ndotv);
      int alpha = (int) (255.0f * Mth.clamp(0.45f + coreFade * 0.55f, 0.0f, 1.0f));
      return (coreArgb & 0x00FFFFFF) | (alpha << 24);
    }

    float rimMask = Mth.clamp(1.0f - (ndotv * 1.48f), 0.0f, 1.0f);
    if (0.004f >= rimMask) {
      return 0x00000000;
    }

    float shellFade = (rimMask * (0.82f + 0.18f * rimMask)) * (1.0f - shellT * 0.72f);
    int sampled = dict.sampleShellArgb(nx, ny, nz, shellT, timeSeconds);
    int baseAlpha = (sampled >>> 24) & 0xFF;
    int featheredAlpha = (int) (baseAlpha * Mth.clamp(shellFade * 1.35f, 0.0f, 1.0f));
    return (sampled & 0x00FFFFFF) | (featheredAlpha << 24);
  }

  private static float signedPow(double val, float exp) {
    return (float) (Math.signum(val) * Math.pow(Math.abs(val), exp));
  }

  private static final int CROWN_SEGS = 32;
  private static final float[] CROWN_SX = new float[CROWN_SEGS + 1];
  private static final float[] CROWN_SY = new float[CROWN_SEGS + 1];
  private static final float[] CROWN_ANG = new float[CROWN_SEGS + 1];

  static {
    final float sqExp = 0.46f;
    for (int i = 0; CROWN_SEGS >= i; i++) {
      double a = (i * Math.PI * 2.0D) / CROWN_SEGS;
      CROWN_ANG[i] = (float) a;
      CROWN_SX[i] = signedPow(Math.cos(a), sqExp);
      CROWN_SY[i] = signedPow(Math.sin(a), sqExp);
    }
  }

  public static void renderRiftCrownVolume(
    PoseStack ps,
    MultiBufferSource bufferSource,
    float centerX, float centerY, float centerZ,
    float innerHalfW, float innerHalfH,
    float wallThickness,
    float crownDepth,
    int depthSlices,
    float timeSeconds,
    VolumetricDictionary dictionary
  ) {
    renderRiftCrownVolume(
      ps, bufferSource, centerX, centerY, centerZ,
      innerHalfW, innerHalfH, wallThickness, crownDepth, depthSlices,
      timeSeconds, dictionary, true
    );
  }

  public static void renderRiftCrownVolume(
    PoseStack ps,
    MultiBufferSource bufferSource,
    float centerX, float centerY, float centerZ,
    float innerHalfW, float innerHalfH,
    float wallThickness,
    float crownDepth,
    int depthSlices,
    float timeSeconds,
    VolumetricDictionary dictionary,
    boolean autoFlush
  ) {
    ps.pushPose();
    ps.translate(centerX, centerY, centerZ);

    Matrix4f m = ps.last().pose();
    float maxR = Math.max(innerHalfW, innerHalfH) + wallThickness + crownDepth;
    float lod = com.genesiz.hexacreatecore.threedified.ThreedifiedLod.computeScreenLod(m, 0.0f, 0.0f, 0.0f, maxR);
    if (lod <= 0.0f) {
      if (autoFlush) {
        if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
          bs.endBatch(RawGeometry.DIALOGUE_SOLID);
        }
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
      }
      ps.popPose();
      return;
    }

    final int segments = CROWN_SEGS;
    final int segStep = com.genesiz.hexacreatecore.threedified.ThreedifiedLod.gridStep(lod); // 1, 2, or 3
    final int slices = com.genesiz.hexacreatecore.threedified.ThreedifiedLod.scaleSegments(Math.max(4, depthSlices), 2, lod);

    if (autoFlush) {
      RenderSystem.enableDepthTest();
      RenderSystem.enableBlend();
      RenderSystem.defaultBlendFunc();
      RenderSystem.disableCull();
      RenderSystem.depthMask(false);
    }

    VertexConsumer vc = bufferSource.getBuffer(RawGeometry.DIALOGUE_SOLID);

    float[] wArr = new float[segments + 1];
    for (int i = 0; segments > i; i += segStep) {
      float a = CROWN_ANG[i];
      wArr[i] = (float) (Math.sin(timeSeconds * 4.2D + a * 4.0D) * 0.55D + Math.cos(timeSeconds * 2.9D - a * 6.0D) * 0.45D);
    }
    wArr[segments] = wArr[0];

    for (int zStep = 0; slices > zStep; zStep++) {
      float tZ0 = (float) zStep / slices;
      float tZ1 = (float) (zStep + 1) / slices;

      for (int i = 0; segments > i; i += segStep) {
        int iNext = Math.min(segments, i + segStep);

        float sx0 = CROWN_SX[i];
        float sy0 = CROWN_SY[i];
        float sx1 = CROWN_SX[iNext];
        float sy1 = CROWN_SY[iNext];

        float w0 = wArr[i];
        float w1 = wArr[iNext];

        float z0_a = tZ0 * crownDepth * (0.86f + 0.22f * w0);
        float z0_b = tZ0 * crownDepth * (0.86f + 0.22f * w1);
        float z1_a = tZ1 * crownDepth * (0.86f + 0.22f * w0);
        float z1_b = tZ1 * crownDepth * (0.86f + 0.22f * w1);

        float inW0 = innerHalfW + w0 * 0.014f * tZ0;
        float inH0 = innerHalfH + w0 * 0.014f * tZ0;
        float inW1 = innerHalfW + w1 * 0.014f * tZ0;
        float inH1 = innerHalfH + w1 * 0.014f * tZ0;

        float inW0_next = innerHalfW + w0 * 0.014f * tZ1;
        float inH0_next = innerHalfH + w0 * 0.014f * tZ1;
        float inW1_next = innerHalfW + w1 * 0.014f * tZ1;
        float inH1_next = innerHalfH + w1 * 0.014f * tZ1;

        float thick0 = wallThickness * (1.0f - tZ0 * 0.25f) + w0 * 0.024f * tZ0;
        float thick1 = wallThickness * (1.0f - tZ1 * 0.25f) + w0 * 0.024f * tZ1;
        float thick0_b = wallThickness * (1.0f - tZ0 * 0.25f) + w1 * 0.024f * tZ0;
        float thick1_b = wallThickness * (1.0f - tZ1 * 0.25f) + w1 * 0.024f * tZ1;

        int col0 = dictionary.sampleShellArgb(sx0, sy0, tZ0, tZ0, timeSeconds);
        int col1 = dictionary.sampleShellArgb(sx0, sy0, tZ1, tZ1, timeSeconds);
        int col0_b = dictionary.sampleShellArgb(sx1, sy1, tZ0, tZ0, timeSeconds);
        int col1_b = dictionary.sampleShellArgb(sx1, sy1, tZ1, tZ1, timeSeconds);

        RawGeometry.vertex(vc, m, sx0 * (inW0 + thick0),         sy0 * (inH0 + thick0),         z0_a, col0);
        RawGeometry.vertex(vc, m, sx1 * (inW1 + thick0_b),       sy1 * (inH1 + thick0_b),       z0_b, col0_b);
        RawGeometry.vertex(vc, m, sx1 * (inW1_next + thick1_b),  sy1 * (inH1_next + thick1_b),  z1_b, col1_b);
        RawGeometry.vertex(vc, m, sx0 * (inW0_next + thick1),    sy0 * (inH0_next + thick1),    z1_a, col1);

        RawGeometry.vertex(vc, m, sx0 * inW0,      sy0 * inH0,      z0_a, col0);
        RawGeometry.vertex(vc, m, sx1 * inW1,      sy1 * inH1,      z0_b, col0_b);
        RawGeometry.vertex(vc, m, sx1 * inW1_next, sy1 * inH1_next, z1_b, col1_b);
        RawGeometry.vertex(vc, m, sx0 * inW0_next, sy0 * inH0_next, z1_a, col1);

        if (zStep == slices - 1) {
          RawGeometry.vertex(vc, m, sx0 * inW0_next,             sy0 * inH0_next,             z1_a, col1);
          RawGeometry.vertex(vc, m, sx1 * inW1_next,             sy1 * inH1_next,             z1_b, col1_b);
          RawGeometry.vertex(vc, m, sx1 * (inW1_next + thick1_b), sy1 * (inH1_next + thick1_b), z1_b, col1_b);
          RawGeometry.vertex(vc, m, sx0 * (inW0_next + thick1),   sy0 * (inH0_next + thick1),   z1_a, col1);
        }
      }
    }

    if (autoFlush) {
      if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
        bs.endBatch(RawGeometry.DIALOGUE_SOLID);
      }
      RenderSystem.depthMask(true);
      RenderSystem.enableCull();
    }
    ps.popPose();
  }

  private static final int[] PERLIN_PERM = new int[256 + 256];
  private static final int OIL_GRID = 24;
  private static final int OIL_STRIDE = OIL_GRID + 1;
  private static final float[] OIL_GRID_Y = new float[OIL_STRIDE * OIL_STRIDE];
  private static final int[] OIL_GRID_COL = new int[OIL_STRIDE * OIL_STRIDE];

  static {
    int[] p = new int[16 * 16];
    for (int i = 0; 256 > i; i++) p[i] = i;
    int seed = 133742;
    for (int i = 255; i > 0; i--) {
      seed = (seed * 1664525) + 1013904223;
      int j = (seed >>> 16) % (i + 1);
      int tmp = p[i];
      p[i] = p[j];
      p[j] = tmp;
    }
    for (int i = 0; 512 > i; i++) {
      PERLIN_PERM[i] = p[i & 255];
    }
  }

  private static float fade(float t) {
    return t * t * t * (t * (t * 6.0f - 15.0f) + 10.0f);
  }

  private static float grad3(int hash, float x, float y, float z) {
    int h = hash & 15;
    float u = (8 > h) ? x : y;
    float v = (4 > h) ? y : ((h == 12 || h == 14) ? x : z);
    return (((h & 1) == 0) ? u : -u) + (((h & 2) == 0) ? v : -v);
  }

  private static float perlin3D(float x, float y, float z) {
    int X = Mth.floor(x) & 255;
    int Y = Mth.floor(y) & 255;
    int Z = Mth.floor(z) & 255;

    float fx = x - Mth.floor(x);
    float fy = y - Mth.floor(y);
    float fz = z - Mth.floor(z);

    float u = fade(fx);
    float v = fade(fy);
    float w = fade(fz);

    int A  = PERLIN_PERM[X] + Y;
    int AA = PERLIN_PERM[A] + Z;
    int AB = PERLIN_PERM[A + 1] + Z;
    int B  = PERLIN_PERM[X + 1] + Y;
    int BA = PERLIN_PERM[B] + Z;
    int BB = PERLIN_PERM[B + 1] + Z;

    float x1 = Mth.lerp(u, grad3(PERLIN_PERM[AA], fx, fy, fz),         grad3(PERLIN_PERM[BA], fx - 1.0f, fy, fz));
    float x2 = Mth.lerp(u, grad3(PERLIN_PERM[AB], fx, fy - 1.0f, fz),  grad3(PERLIN_PERM[BB], fx - 1.0f, fy - 1.0f, fz));
    float y1 = Mth.lerp(v, x1, x2);

    float x3 = Mth.lerp(u, grad3(PERLIN_PERM[AA + 1], fx, fy, fz - 1.0f),        grad3(PERLIN_PERM[BA + 1], fx - 1.0f, fy, fz - 1.0f));
    float x4 = Mth.lerp(u, grad3(PERLIN_PERM[AB + 1], fx, fy - 1.0f, fz - 1.0f), grad3(PERLIN_PERM[BB + 1], fx - 1.0f, fy - 1.0f, fz - 1.0f));
    float y2 = Mth.lerp(v, x3, x4);

    return Mth.clamp(0.5f + 0.5f * Mth.lerp(w, y1, y2), 0.0f, 1.0f);
  }

  private static float fbm3D(float x, float y, float z) {
    float n0 = perlin3D(x, y, z) * 0.54f;
    float n1 = perlin3D(x * 2.07f + 17.3f, y * 2.07f - 9.1f, z * 2.07f + 5.7f) * 0.31f;
    float n2 = perlin3D(x * 4.19f - 11.4f, y * 4.19f + 23.8f, z * 4.19f - 19.2f) * 0.15f;
    return Mth.clamp(n0 + n1 + n2, 0.0f, 1.0f);
  }

  public static void renderOilFireVolume(
    PoseStack ps,
    MultiBufferSource bufferSource,
    float centerX, float centerY, float centerZ,
    float radius,
    float flameHeight,
    int radialRings,
    float timeSeconds,
    VolumetricDictionary dictionary
  ) {
    renderOilFireVolume(
      ps, bufferSource, centerX, centerY, centerZ,
      radius, flameHeight, radialRings, timeSeconds, dictionary, true
    );
  }

  public static void renderOilFireVolume(
    PoseStack ps,
    MultiBufferSource bufferSource,
    float centerX, float centerY, float centerZ,
    float radius,
    float flameHeight,
    int radialRings,
    float timeSeconds,
    VolumetricDictionary dictionary,
    boolean autoFlush
  ) {
    ps.pushPose();
    ps.translate(centerX, centerY, centerZ);

    Matrix4f m = ps.last().pose();
    float lod = com.genesiz.hexacreatecore.threedified.ThreedifiedLod.computeScreenLod(
      m, 0.0f, 0.0f, 0.0f, Math.max(radius, flameHeight * 0.6f)
    );
    if (lod <= 0.0f) {
      if (autoFlush) {
        if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
          bs.endBatch(RawGeometry.DIALOGUE_SOLID);
        }
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
      }
      ps.popPose();
      return;
    }

    final int grid = OIL_GRID;
    final int stride = OIL_STRIDE;
    final int step = com.genesiz.hexacreatecore.threedified.ThreedifiedLod.gridStep(lod); // 1 (24x24), 2 (12x12), or 3 (8x8)
    final int layers = (lod < 0.35f) ? 2 : ((lod < 0.70f) ? 3 : 4);
    final float maxSpan = radius * 1.12f;
    final float invGrid = 2.0f / (float) grid;
    final float invRadius = 1.0f / Math.max(0.001f, radius);

    if (autoFlush) {
      RenderSystem.enableDepthTest();
      RenderSystem.enableBlend();
      RenderSystem.defaultBlendFunc();
      RenderSystem.disableCull();
      RenderSystem.depthMask(false);
    }

    VertexConsumer vc = bufferSource.getBuffer(RawGeometry.DIALOGUE_SOLID);

    for (int layer = 0; layers > layer; layer++) {
      float layerT = (layers == 1) ? 0.0f : ((float) layer / (float) (layers - 1));
      float freq = 1.15f + layerT * 0.95f;
      float scrollSpeed = 1.65f + layerT * 2.15f;
      float seedOffset = layer * 31.7f;
      float timeScrollA = (timeSeconds * scrollSpeed) + seedOffset;
      float timeScrollB = (timeSeconds * (scrollSpeed * 1.3f)) + 7.2f;
      float timeWarp = timeSeconds * 0.7f;
      float layerWeight = (layer == 0) ? 0.95f : (0.74f * (1.0f - layerT * 0.38f));
      float baseOffset = 0.02f + layerT * 0.14f;
      float layerAmp = flameHeight * (0.28f + 0.85f * layerT);
      float cutoutThreshold = 0.18f + layerT * 0.24f;

      for (int gz = 0; stride > gz; gz += step) {
        float vz = (gz * invGrid - 1.0f) * maxSpan;
        float nz = vz * invRadius;
        float nz2 = nz * nz;

        for (int gx = 0; stride > gx; gx += step) {
          int idx = gz * stride + gx;
          float vx = (gx * invGrid - 1.0f) * maxSpan;
          float nx = vx * invRadius;
          float nx2 = nx * nx;

          if ((nx2 * nx2 + nz2 * nz2) > 1.75f) {
            OIL_GRID_COL[idx] = 0;
            continue;
          }

          float warpX = (perlin3D(vx * 0.85f + 4.1f, timeWarp, vz * 0.85f) - 0.5f) * 0.24f;
          float warpZ = (perlin3D(vx * 0.85f, timeWarp, vz * 0.85f + 13.7f) - 0.5f) * 0.24f;
          float ax = Math.abs(nx + warpX);
          float az = Math.abs(nz + warpZ);
          float ax2 = ax * ax;
          float az2 = az * az;
          float pNorm = (ax2 * ax2 * ax) + (az2 * az2 * az);
          if (pNorm >= 1.0f) {
            OIL_GRID_COL[idx] = 0;
            continue;
          }

          float invNorm = 1.0f - pNorm;
          float edgeMask = invNorm * invNorm;

          float nHeight = fbm3D(vx * freq + seedOffset, timeScrollA, vz * freq - seedOffset);
          float nDetail = perlin3D(
            vx * (freq * 2.3f) - timeSeconds * 1.4f,
            timeScrollB,
            vz * (freq * 2.3f) + timeSeconds * 1.1f
          );

          float spike = nHeight * (0.55f + 0.45f * nHeight) * (0.65f + 0.55f * nDetail);
          float y = (baseOffset + spike * layerAmp) * edgeMask;

          float cutout = (layer == 0)
            ? 1.0f
            : Mth.clamp((nHeight - cutoutThreshold) * 2.6f, 0.0f, 1.0f);
          if (0.004f >= cutout) {
            OIL_GRID_COL[idx] = 0;
            continue;
          }

          float radialDistSq = Mth.clamp(nx2 + nz2, 0.0f, 1.0f);
          float coreDarkening = 0.45f + 0.55f * radialDistSq;
          float localShellT = Mth.clamp(((layerT * 0.58f) + (spike * 0.52f)) * coreDarkening, 0.0f, 1.0f);

          int sampled = dictionary.sampleShellArgb(nx, nz, localShellT, localShellT, timeSeconds);
          int baseAlpha = (sampled >>> 24) & 0xFF;

          float density = Mth.clamp(edgeMask * cutout * layerWeight * (0.58f + 0.62f * nHeight), 0.0f, 1.0f);
          int finalAlpha = Mth.clamp((int) (baseAlpha * density), 0, 255);

          OIL_GRID_Y[idx] = y;
          OIL_GRID_COL[idx] = (sampled & 0x00FFFFFF) | (finalAlpha << 24);
        }
      }

      for (int gz = 0; grid > gz; gz += step) {
        int gzNext = Math.min(grid, gz + step);
        float vz0 = (gz * invGrid - 1.0f) * maxSpan;
        float vz1 = (gzNext * invGrid - 1.0f) * maxSpan;

        for (int gx = 0; grid > gx; gx += step) {
          int gxNext = Math.min(grid, gx + step);
          int i00 = gz * stride + gx;
          int i10 = gz * stride + gxNext;
          int i01 = gzNext * stride + gx;
          int i11 = gzNext * stride + gxNext;

          int c00 = OIL_GRID_COL[i00];
          int c10 = OIL_GRID_COL[i10];
          int c11 = OIL_GRID_COL[i11];
          int c01 = OIL_GRID_COL[i01];
          if (((c00 | c10 | c11 | c01) >>> 24) == 0) continue;

          float vx0 = (gx * invGrid - 1.0f) * maxSpan;
          float vx1 = (gxNext * invGrid - 1.0f) * maxSpan;

          RawGeometry.vertex(vc, m, vx0, OIL_GRID_Y[i00], vz0, c00);
          RawGeometry.vertex(vc, m, vx1, OIL_GRID_Y[i10], vz0, c10);
          RawGeometry.vertex(vc, m, vx1, OIL_GRID_Y[i11], vz1, c11);
          RawGeometry.vertex(vc, m, vx0, OIL_GRID_Y[i01], vz1, c01);
        }
      }
    }

    if (autoFlush) {
      if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
        bs.endBatch(RawGeometry.DIALOGUE_SOLID);
      }
      RenderSystem.depthMask(true);
      RenderSystem.enableCull();
    }
    ps.popPose();
  }

  private static int sampleOilPoolColor(
    VolumetricDictionary dictionary,
    float normX, float normZ,
    float radialT, float heightT, float turb, float cutoutMask,
    float timeSeconds
  ) {
    int base = dictionary.sampleShellArgb(normX, normZ, heightT, heightT, timeSeconds);
    int baseAlpha = (base >>> 24) & 0xFF;
    float heightFade = (float) Math.pow(1.0f - heightT, 1.25D);
    float edgeFade = 1.0f - (float) Math.pow(radialT, 2.8D) * 0.78f;
    float density = Mth.clamp(heightFade * edgeFade * cutoutMask * (0.55f + 0.65f * turb), 0.0f, 1.0f);
    int finalAlpha = Mth.clamp((int) (baseAlpha * density), 0, 255);
    return (base & 0x00FFFFFF) | (finalAlpha << 24);
  }

  private static final int MAX_GEYSER_VERTS = 32 * 24;
  private static final float[] GEYSER_PX = new float[MAX_GEYSER_VERTS];
  private static final float[] GEYSER_PY = new float[MAX_GEYSER_VERTS];
  private static final float[] GEYSER_PZ = new float[MAX_GEYSER_VERTS];
  private static final int[] GEYSER_COL = new int[MAX_GEYSER_VERTS];
  private static final float[] GEYSER_COS = new float[32];
  private static final float[] GEYSER_SIN = new float[32];

  public static void renderGeyserPillarVolume(
    PoseStack ps,
    MultiBufferSource bufferSource,
    float centerX, float centerY, float centerZ,
    float baseRadius,
    float pillarHeight,
    int radialSegments,
    int heightSlices,
    float timeSeconds,
    VolumetricDictionary dictionary
  ) {
    renderGeyserPillarVolume(
      ps, bufferSource, centerX, centerY, centerZ,
      baseRadius, pillarHeight, radialSegments, heightSlices,
      timeSeconds, dictionary, true
    );
  }

  public static void renderGeyserPillarVolume(
    PoseStack ps,
    MultiBufferSource bufferSource,
    float centerX, float centerY, float centerZ,
    float baseRadius,
    float pillarHeight,
    int radialSegments,
    int heightSlices,
    float timeSeconds,
    VolumetricDictionary dictionary,
    boolean autoFlush
  ) {
    if (pillarHeight <= 0.05f || baseRadius <= 0.02f) return;

    ps.pushPose();
    ps.translate(centerX, centerY, centerZ);

    Matrix4f m = ps.last().pose();
    float lod = com.genesiz.hexacreatecore.threedified.ThreedifiedLod.computeScreenLod(
      m, 0.0f, pillarHeight * 0.5f, 0.0f, Math.max(baseRadius, pillarHeight * 0.55f)
    );
    if (lod <= 0.0f) {
      if (autoFlush) {
        if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
          bs.endBatch(RawGeometry.DIALOGUE_SOLID);
        }
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
      }
      ps.popPose();
      return;
    }

    // 2 shells up close, 1 shell at mid/far distance (cuts overdraw & noise in half)
    final int shells = (lod >= 0.65f) ? 2 : 1;
    final int activeSegs = Math.min(28, com.genesiz.hexacreatecore.threedified.ThreedifiedLod.scaleSegments(Math.max(6, radialSegments), 6, lod));
    final int activeSlices = Math.min(20, com.genesiz.hexacreatecore.threedified.ThreedifiedLod.scaleSegments(Math.max(3, heightSlices), 3, lod));

    if (autoFlush) {
      RenderSystem.enableDepthTest();
      RenderSystem.enableBlend();
      RenderSystem.defaultBlendFunc();
      RenderSystem.disableCull();
      RenderSystem.depthMask(false);
    }

    VertexConsumer vc = bufferSource.getBuffer(RawGeometry.DIALOGUE_SOLID);

    final float twoPi = (float) (Math.PI * 2.0D);
    final float invSegs = 1.0f / (float) activeSegs;
    final float invSlices = 1.0f / (float) activeSlices;
    final int stride = activeSegs + 1;

    // Compute trig table once for all slices and shells
    for (int ia = 0; activeSegs >= ia; ia++) {
      float a = (ia * invSegs) * twoPi;
      GEYSER_COS[ia] = Mth.cos(a);
      GEYSER_SIN[ia] = Mth.sin(a);
    }

    for (int s = 0; shells > s; s++) {
      float shellT = (shells == 1) ? 0.35f : (float) s;
      float shellRadiusScale = (shells == 1) ? 0.90f : (0.52f + shellT * 0.48f);
      float shellHeightScale = 1.0f - (shellT * 0.12f);
      float shellOpacity = (s == 0) ? 0.96f : 0.64f;
      float freq = 1.35f + (shellT * 1.15f);
      float riseSpeed = 5.8f + (shellT * 3.2f);
      float seed = s * 41.3f;
      float timeOffset = timeSeconds * riseSpeed;

      // 1) Evaluate each shared vertex ONCE
      for (int iy = 0; activeSlices >= iy; iy++) {
        float v = iy * invSlices;
        float y = v * pillarHeight * shellHeightScale;
        float profile = geyserRadiusProfile(v) * baseRadius * shellRadiusScale;
        float vAlpha = geyserVerticalAlpha(v) * shellOpacity;
        float vCoord = (v * 3.4f) - timeOffset;
        int row = iy * stride;

        for (int ia = 0; activeSegs >= ia; ia++) {
          float cosA = GEYSER_COS[ia];
          float sinA = GEYSER_SIN[ia];
          int idx = row + ia;

          // Use fast 2-octave noise (perlin3D + harmonic) instead of 4-octave fbm3D
          float n1 = perlin3D(cosA * freq + seed, vCoord, sinA * freq - seed);
          float n2 = perlin3D(cosA * (freq * 2.1f) - seed, vCoord * 1.8f, sinA * (freq * 2.1f) + seed);
          float turb = (n1 * 0.68f) + (n2 * 0.32f);

          float r = profile * (0.72f + (turb * 0.68f));
          float cut = (s == 0) ? 1.0f : Mth.clamp((turb - 0.32f) * 2.8f, 0.0f, 1.0f);

          GEYSER_PX[idx] = cosA * r;
          GEYSER_PY[idx] = y;
          GEYSER_PZ[idx] = sinA * r;
          GEYSER_COL[idx] = sampleGeyserVertexColor(dictionary, cosA, sinA, v, turb, vAlpha * cut, timeSeconds);
        }
      }

      // 2) Emit quads from the cached grid
      for (int iy = 0; activeSlices > iy; iy++) {
        int r0 = iy * stride;
        int r1 = (iy + 1) * stride;
        for (int ia = 0; activeSegs > ia; ia++) {
          int i00 = r0 + ia;
          int i10 = i00 + 1;
          int i01 = r1 + ia;
          int i11 = i01 + 1;

          int c00 = GEYSER_COL[i00];
          int c10 = GEYSER_COL[i10];
          int c11 = GEYSER_COL[i11];
          int c01 = GEYSER_COL[i01];
          if (((c00 | c10 | c11 | c01) >>> 24) == 0) continue;

          RawGeometry.vertex(vc, m, GEYSER_PX[i00], GEYSER_PY[i00], GEYSER_PZ[i00], c00);
          RawGeometry.vertex(vc, m, GEYSER_PX[i10], GEYSER_PY[i10], GEYSER_PZ[i10], c10);
          RawGeometry.vertex(vc, m, GEYSER_PX[i11], GEYSER_PY[i11], GEYSER_PZ[i11], c11);
          RawGeometry.vertex(vc, m, GEYSER_PX[i01], GEYSER_PY[i01], GEYSER_PZ[i01], c01);
        }
      }
    }

    if (autoFlush) {
      if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
        bs.endBatch(RawGeometry.DIALOGUE_SOLID);
      }
      RenderSystem.depthMask(true);
      RenderSystem.enableCull();
    }
    ps.popPose();
  }

  private static float geyserRadiusProfile(float v) {
    if (v < 0.25f) {
      float t = v / 0.25f;
      return Mth.lerp(t * t, 1.15f, 0.68f);
    } else if (v < 0.70f) {
      float t = (v - 0.25f) / 0.45f;
      return Mth.lerp(Mth.sin(t * (float) (Math.PI * 0.5D)), 0.68f, 0.84f);
    } else {
      float t = (v - 0.70f) / 0.30f;
      return Mth.lerp(t * t, 0.84f, 0.16f);
    }
  }

  private static float geyserVerticalAlpha(float v) {
    float bottomIn = Mth.clamp(v / 0.08f, 0.0f, 1.0f);
    float topOut = (v > 0.72f) ? Mth.clamp((1.0f - v) / 0.28f, 0.0f, 1.0f) : 1.0f;
    return bottomIn * (topOut * topOut);
  }

  private static int sampleGeyserVertexColor(
    VolumetricDictionary dictionary,
    float nx, float nz,
    float v, float turb, float alphaFactor,
    float timeSeconds
  ) {
    float heatT = Mth.clamp((v * 0.65f) + (turb * 0.55f), 0.0f, 1.0f);
    int sampled = dictionary.sampleShellArgb(nx, nz, heatT, heatT, timeSeconds);
    int baseAlpha = (sampled >>> 24) & 0xFF;
    int finalAlpha = Mth.clamp((int) (baseAlpha * alphaFactor), 0, 255);
    return (sampled & 0x00FFFFFF) | (finalAlpha << 24);
  }


  private static final int MAX_AURORA_SEGS = 128;
  private static final float[] AURORA_PX = new float[MAX_AURORA_SEGS + 1];
  private static final float[] AURORA_PZ = new float[MAX_AURORA_SEGS + 1];
  private static final float[] AURORA_NX = new float[MAX_AURORA_SEGS + 1];
  private static final float[] AURORA_NZ = new float[MAX_AURORA_SEGS + 1];
  private static final float[] AURORA_LIFT = new float[MAX_AURORA_SEGS + 1];

  public static void renderAuroraCurtainVolume(
    PoseStack ps,
    MultiBufferSource bufferSource,
    float centerX, float baseY, float centerZ,
    float ribbonSpan,
    float curtainHeight,
    float radialHalfThickness,
    float waveAmp,
    float yawRadians,
    float seedPhase,
    int radialSegments,
    int shellCount,
    float maxProjectionDist,
    float timeSeconds,
    VolumetricDictionary dictionary,
    boolean autoFlush
  ) {
    ps.pushPose();
    ps.translate(centerX, baseY, centerZ);

    Matrix4f m = ps.last().pose();

    final int segs = Math.min(MAX_AURORA_SEGS, Math.max(48, radialSegments));
    final int shells = Math.max(3, shellCount);
    final float invSegs = 1.0f / (float) segs;

    final float cosYaw = Mth.cos(yawRadians);
    final float sinYaw = Mth.sin(yawRadians);
    final float tx = cosYaw;
    final float tz = sinYaw;
    final float nx = -sinYaw;
    final float nz = cosYaw;

    if (autoFlush) {
      RenderSystem.enableDepthTest();
      RenderSystem.enableBlend();
      RenderSystem.defaultBlendFunc();
      RenderSystem.disableCull();
      RenderSystem.depthMask(false);
    }

    VertexConsumer vc = bufferSource.getBuffer(RawGeometry.DIALOGUE_SOLID);

    for (int i = 0; i <= segs; i++) {
      float u = i * invSegs;
      float sCoord = (u - 0.5f) * ribbonSpan;

      float sharedS = Mth.sin(u * Mth.TWO_PI * 1.25f + timeSeconds * 0.12f) * (waveAmp * 0.78f)
                    + Mth.cos(u * Mth.TWO_PI * 2.40f - timeSeconds * 0.18f + seedPhase * 0.45f) * (waveAmp * 0.26f);
      float n1 = perlin3D(u * 4.0f + seedPhase * 0.6f, timeSeconds * 0.07f, 1.3f) - 0.5f;
      float n2 = perlin3D(u * 9.5f - timeSeconds * 0.14f, timeSeconds * 0.10f, 4.7f) - 0.5f;
      float lateral = sharedS + (n1 * 0.55f + n2 * 0.25f) * waveAmp;

      AURORA_PX[i] = tx * sCoord + nx * lateral;
      AURORA_PZ[i] = tz * sCoord + nz * lateral;
      AURORA_LIFT[i] = (n1 * 32.0f + n2 * 14.0f) + Mth.sin(u * Mth.PI) * 24.0f;
    }

    for (int i = 0; i <= segs; i++) {
      int iPrev = Math.max(0, i - 1);
      int iNext = Math.min(segs, i + 1);
      float dx = AURORA_PX[iNext] - AURORA_PX[iPrev];
      float dz = AURORA_PZ[iNext] - AURORA_PZ[iPrev];
      float lenSq = dx * dx + dz * dz;
      if (lenSq > 1.0e-4f) {
        float invL = Mth.invSqrt(lenSq);
        AURORA_NX[i] = -dz * invL;
        AURORA_NZ[i] = dx * invL;
      } else {
        AURORA_NX[i] = nx;
        AURORA_NZ[i] = nz;
      }
    }

    float leanX = nx * (curtainHeight * 0.24f);
    float leanZ = nz * (curtainHeight * 0.24f);

    // 1) Feathered 3D volumetric base cross-section (4 lateral strips across -thickness..+thickness)
    //    Fades to 0 alpha at both outer edges so looking up from below sees a soft 3D volume, never a line
    final int latStrips = 4;
    final float invLat = 2.0f / (float) latStrips;
    for (int ls = 0; ls < latStrips; ls++) {
      float lat0 = -1.0f + ls * invLat;
      float lat1 = lat0 + invLat;
      float shellT0 = Math.abs(lat0);
      float shellT1 = Math.abs(lat1);

      for (int i = 0; i < segs; i++) {
        int iNext = i + 1;
        float u0 = i * invSegs;
        float u1 = iNext * invSegs;

        int c00 = dictionary.sampleShellArgb(u0, -0.72f, seedPhase, shellT0, timeSeconds);
        int c10 = dictionary.sampleShellArgb(u1, -0.72f, seedPhase, shellT0, timeSeconds);
        int c11 = dictionary.sampleShellArgb(u1, -0.72f, seedPhase, shellT1, timeSeconds);
        int c01 = dictionary.sampleShellArgb(u0, -0.72f, seedPhase, shellT1, timeSeconds);
        if (((c00 | c10 | c11 | c01) >>> 24) == 0) continue;

        float off0_a = lat0 * radialHalfThickness;
        float off0_b = lat1 * radialHalfThickness;

        // Slight pillow curve underneath so the base volume has true 3D thickness
        float dip0 = (1.0f - shellT0 * shellT0) * (radialHalfThickness * 0.28f);
        float dip1 = (1.0f - shellT1 * shellT1) * (radialHalfThickness * 0.28f);

        float x00 = AURORA_PX[i] + AURORA_NX[i] * off0_a;
        float z00 = AURORA_PZ[i] + AURORA_NZ[i] * off0_a;
        float x10 = AURORA_PX[iNext] + AURORA_NX[iNext] * off0_a;
        float z10 = AURORA_PZ[iNext] + AURORA_NZ[iNext] * off0_a;

        float x11 = AURORA_PX[iNext] + AURORA_NX[iNext] * off0_b;
        float z11 = AURORA_PZ[iNext] + AURORA_NZ[iNext] * off0_b;
        float x01 = AURORA_PX[i] + AURORA_NX[i] * off0_b;
        float z01 = AURORA_PZ[i] + AURORA_NZ[i] * off0_b;

        RawGeometry.vertex(vc, m, x00, AURORA_LIFT[i] - dip0,     z00, c00);
        RawGeometry.vertex(vc, m, x10, AURORA_LIFT[iNext] - dip0, z10, c10);
        RawGeometry.vertex(vc, m, x11, AURORA_LIFT[iNext] - dip1, z11, c11);
        RawGeometry.vertex(vc, m, x01, AURORA_LIFT[i] - dip1,     z01, c01);
      }
    }

    // 2) Nested volumetric curtain walls with grazing-angle (ndotv) feathering
    final int vTiers = 5;
    final float invVTiers = 1.0f / (float) vTiers;

    for (int s = 0; s < shells; s++) {
      float shellT = (float) s / (float) (shells - 1);
      if (shellT >= 0.99f) continue; // Outermost boundary is 0 alpha
      float rOffset = radialHalfThickness * shellT;
      float yPad = rOffset * 0.14f;

      for (int side = -1; side <= 1; side += 2) {
        if (s == 0 && side == 1) continue;

        for (int i = 0; i < segs; i++) {
          int iNext = i + 1;
          float u0 = i * invSegs;
          float u1 = iNext * invSegs;

          float baseX0 = AURORA_PX[i] + AURORA_NX[i] * (side * rOffset);
          float baseZ0 = AURORA_PZ[i] + AURORA_NZ[i] * (side * rOffset);
          float baseX1 = AURORA_PX[iNext] + AURORA_NX[iNext] * (side * rOffset);
          float baseZ1 = AURORA_PZ[iNext] + AURORA_NZ[iNext] * (side * rOffset);

          // Grazing-angle fade: when camera views the vertical sheet edge-on from below,
          // fade alpha smoothly to 0 so vertical walls never stack into razor-sharp lines
          float midX = 0.5f * (baseX0 + baseX1) + centerX;
          float midZ = 0.5f * (baseZ0 + baseZ1) + centerZ;
          float midY = 0.5f * (AURORA_LIFT[i] + AURORA_LIFT[iNext]) + baseY + curtainHeight * 0.35f;
          float toCamSq = midX * midX + midY * midY + midZ * midZ;
          float grazeFade = 1.0f;
          if (toCamSq > 1.0e-3f) {
            float invToCam = Mth.invSqrt(toCamSq);
            float avgNx = 0.5f * (AURORA_NX[i] + AURORA_NX[iNext]);
            float avgNz = 0.5f * (AURORA_NZ[i] + AURORA_NZ[iNext]);
            float ndotv = Math.abs((avgNx * (-midX) + avgNz * (-midZ)) * invToCam);
            grazeFade = Mth.clamp((ndotv - 0.14f) * 2.1f, 0.0f, 1.0f);
          }
          if (grazeFade <= 0.01f) continue;

          float yStart0 = AURORA_LIFT[i] - yPad;
          float yStart1 = AURORA_LIFT[iNext] - yPad;
          float totalH = curtainHeight + yPad * 2.0f;

          for (int vt = 0; vt < vTiers; vt++) {
            float vt0 = vt * invVTiers;
            float vt1 = (vt + 1) * invVTiers;

            float hFrac0 = vt0 * (0.50f + 0.50f * vt0);
            float hFrac1 = vt1 * (0.50f + 0.50f * vt1);

            float normY0 = hFrac0 * 2.0f - 1.0f;
            float normY1 = hFrac1 * 2.0f - 1.0f;

            int c00 = applyGrazeFade(dictionary.sampleShellArgb(u0, normY0, seedPhase, shellT, timeSeconds), grazeFade);
            int c10 = applyGrazeFade(dictionary.sampleShellArgb(u1, normY0, seedPhase, shellT, timeSeconds), grazeFade);
            int c11 = applyGrazeFade(dictionary.sampleShellArgb(u1, normY1, seedPhase, shellT, timeSeconds), grazeFade);
            int c01 = applyGrazeFade(dictionary.sampleShellArgb(u0, normY1, seedPhase, shellT, timeSeconds), grazeFade);
            if (((c00 | c10 | c11 | c01) >>> 24) == 0) continue;

            RawGeometry.vertex(vc, m, baseX0 + leanX * hFrac1, yStart0 + totalH * hFrac1, baseZ0 + leanZ * hFrac1, c01);
            RawGeometry.vertex(vc, m, baseX1 + leanX * hFrac1, yStart1 + totalH * hFrac1, baseZ1 + leanZ * hFrac1, c11);
            RawGeometry.vertex(vc, m, baseX1 + leanX * hFrac0, yStart1 + totalH * hFrac0, baseZ1 + leanZ * hFrac0, c10);
            RawGeometry.vertex(vc, m, baseX0 + leanX * hFrac0, yStart0 + totalH * hFrac0, baseZ0 + leanZ * hFrac0, c00);
          }
        }
      }
    }

    if (autoFlush) {
      if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
        bs.endBatch(RawGeometry.DIALOGUE_SOLID);
      }
      RenderSystem.depthMask(true);
      RenderSystem.enableCull();
    }
    ps.popPose();
  }

  private static int applyGrazeFade(int argb, float fade) {
    int a = (argb >>> 24) & 0xFF;
    if (a == 0) return 0;
    int scaledA = Math.round(a * fade);
    return (argb & 0x00FFFFFF) | (scaledA << 24);
  }

  private static void pushProjectedSkyVertex(
    VertexConsumer vc, Matrix4f m, float maxDist, float maxDistSq,
    float x, float y, float z, int argb
  ) {
    float distSq = x * x + y * y + z * z;
    if (distSq > maxDistSq && distSq > 1.0e-4f) {
      float scale = maxDist * Mth.invSqrt(distSq);
      x *= scale;
      y *= scale;
      z *= scale;
    }
    RawGeometry.vertex(vc, m, x, y, z, argb);
  }

  public static void renderCachedGroundVolume(
    PoseStack ps,
    MultiBufferSource bufferSource,
    double camX, double camY, double camZ,
    com.genesiz.hexacreatecore.threedified.volumetrics.hooks.GroundCellCache.CachedCell cell,
    float maxCamDist,
    float timeSeconds,
    boolean autoFlush
  ) {
    float centerX = (float) (cell.worldX - camX);
    float centerZ = (float) (cell.worldZ - camZ);
    float distSq = centerX * centerX + centerZ * centerZ;
    float maxDistSq = maxCamDist * maxCamDist;
    if (distSq >= maxDistSq) return;

    float fadeStart = maxCamDist * 0.75f;
    float fadeStartSq = fadeStart * fadeStart;
    float cameraFade;
    if (distSq <= fadeStartSq) {
      cameraFade = 1.0f;
    } else {
      float dist = Mth.sqrt(distSq);
      float t = Mth.clamp((maxCamDist - dist) / (maxCamDist - fadeStart), 0.0f, 1.0f);
      cameraFade = t * t * (3.0f - 2.0f * t);
    }
    if (cameraFade <= 0.01f) return;

    float lod1Dist = Math.min(32.0f, maxCamDist * 0.55f);
    float lod2Dist = Math.min(64.0f, maxCamDist * 0.78f);
    float lod3Dist = Math.min(108.0f, maxCamDist * 0.90f);
    int step;
    int layers;
    boolean drawLedges;
    if (distSq < lod1Dist * lod1Dist) {
      step = 1;
      layers = 3;
      drawLedges = true;
    } else if (distSq < lod2Dist * lod2Dist) {
      step = 2;
      layers = 2;
      drawLedges = true;
    } else if (distSq < lod3Dist * lod3Dist) {
      step = 4;
      layers = 1;
      drawLedges = false;
    } else {
      step = 6;
      layers = 1;
      drawLedges = false;
    }

    if (autoFlush) {
      RenderSystem.enableDepthTest();
      RenderSystem.enableBlend();
      RenderSystem.defaultBlendFunc();
      RenderSystem.disableCull();
      RenderSystem.depthMask(false);
    }

    emitCachedGroundCells(
      bufferSource.getBuffer(RawGeometry.AMBIANCE_VOLUMETRIC),
      ps.last().pose(),
      camX, camY, camZ,
      cell, step, layers, drawLedges, cameraFade, timeSeconds
    );

    if (autoFlush) {
      if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
        bs.endBatch(RawGeometry.AMBIANCE_VOLUMETRIC);
      }
      RenderSystem.depthMask(true);
      RenderSystem.enableCull();
    }
  }

  private static void emitCachedGroundCells(
    VertexConsumer vc,
    Matrix4f m,
    double camX, double camY, double camZ,
    com.genesiz.hexacreatecore.threedified.volumetrics.hooks.GroundCellCache.CachedCell cell,
    int step, int layers, boolean drawLedges,
    float cameraFade, float timeSeconds
  ) {
    float radius = cell.radius;
    float invRadius = 1.0f / Math.max(0.5f, radius);
    int blockRadius = Math.min(
      com.genesiz.hexacreatecore.threedified.volumetrics.hooks.GroundCellCache.MAX_BLOCK_RADIUS,
      Math.max(2, Mth.ceil(radius))
    );
    int snappedRadius = (blockRadius / step) * step;
    int maxR = com.genesiz.hexacreatecore.threedified.volumetrics.hooks.GroundCellCache.MAX_BLOCK_RADIUS;
    int span = com.genesiz.hexacreatecore.threedified.volumetrics.hooks.GroundCellCache.GRID_SPAN;
    short[] groundYArr = cell.groundY;
    byte[] ledgesArr = cell.ledges;
    float[] shapeMaskArr = cell.shapeMask;
    var dict = cell.dictionary;
    float volumeHeight = cell.height;
    float timeX = timeSeconds * 1.15f;
    float timeY = timeSeconds * 0.16f;
    float timeZ = timeSeconds * 0.45f;
    float cellWind = perlin3D(cell.worldX * 0.13f + timeX, timeY, cell.worldZ * 0.13f - timeZ);

    boolean hasWake = com.genesiz.hexacreatecore.threedified.ambiance.AmbiancePlayerWake.valid;
    float wakeX = (float) com.genesiz.hexacreatecore.threedified.ambiance.AmbiancePlayerWake.posX;
    float wakeY = (float) com.genesiz.hexacreatecore.threedified.ambiance.AmbiancePlayerWake.posY;
    float wakeZ = (float) com.genesiz.hexacreatecore.threedified.ambiance.AmbiancePlayerWake.posZ;
    float wakeSpeed = com.genesiz.hexacreatecore.threedified.ambiance.AmbiancePlayerWake.horizSpeed;

    int prevMacroKey = Integer.MIN_VALUE;
    float cachedWind = cellWind;

    for (int layer = 0; layer < layers; layer++) {
      float shellT = (float) (layer + 1) / (float) layers;
      float heightScale = 1.0f - shellT * 0.86f;
      boolean emitLedgesThisLayer = drawLedges && (layer == layers - 1);

      for (int dz = -snappedRadius; dz <= snappedRadius; dz += step) {
        int wz = cell.worldZ + dz;
        float nz = (dz + step * 0.5f - 0.5f) * invRadius;
        int row = (dz + maxR) * span;
        int macroZ = (wz >> 1) << 16;
        float z0 = (float) (wz - camZ);
        float z1 = z0 + step;

        boolean hasRun = false;
        float runX0 = 0.0f;
        float runX1 = 0.0f;
        float runYTop = 0.0f;
        int runCol = 0;
        short runGroundY = Short.MIN_VALUE;

        for (int dx = -snappedRadius; dx <= snappedRadius; dx += step) {
          int gridIdx = row + (dx + maxR);
          float radialEnvelope = shapeMaskArr[gridIdx];
          short groundBlockY = (radialEnvelope > 0.02f) ? groundYArr[gridIdx] : Short.MIN_VALUE;

          if (groundBlockY == Short.MIN_VALUE) {
            if (hasRun) {
              RawGeometry.vertex(vc, m, runX1, runYTop, z1, runCol);
              RawGeometry.vertex(vc, m, runX0, runYTop, z1, runCol);
              RawGeometry.vertex(vc, m, runX0, runYTop, z0, runCol);
              RawGeometry.vertex(vc, m, runX1, runYTop, z0, runCol);
              hasRun = false;
            }
            continue;
          }

          float nx = (dx + step * 0.5f - 0.5f) * invRadius;
          int wx = cell.worldX + dx;
          float groundRelY = (float) ((groundBlockY + 1) - camY);
          float x0 = (float) (wx - camX);
          float x1 = x0 + step;

          float windWave;
          if (step <= 2) {
            int macroKey = macroZ | ((wx >> 1) & 0xFFFF);
            if (macroKey != prevMacroKey) {
              prevMacroKey = macroKey;
              cachedWind = perlin3D((wx & ~1) * 0.13f + timeX, timeY, (wz & ~1) * 0.13f - timeZ);
            }
            windWave = cachedWind;
          } else {
            windWave = cellWind;
          }
          float swell = 0.35f + 0.65f * windWave;

          float wakeAlphaMult = 1.0f;
          float wakeRimLift = 0.0f;
          if (hasWake && step <= 2) {
            float pdx = (wx + 0.5f) - wakeX;
            float pdz = (wz + 0.5f) - wakeZ;
            float pdy = Math.abs((groundBlockY + 1.0f) - wakeY);
            if (pdy < 2.8f) {
              float wakeR = 2.1f + Math.min(2.6f, wakeSpeed * 7.5f);
              float pDistSq = pdx * pdx + pdz * pdz;
              if (pDistSq < wakeR * wakeR) {
                float normD = Mth.sqrt(pDistSq) / wakeR;
                wakeAlphaMult = Mth.clamp(normD * normD * 1.25f, 0.12f, 1.0f);
                float rimBell = Mth.sin(normD * Mth.PI);
                float speedFactor = 0.25f + Math.min(1.35f, wakeSpeed * 4.5f);
                wakeRimLift = rimBell * rimBell * 0.42f * speedFactor;
              }
            }
          }

          int baseSampled = dict.sampleShellArgb(nx, nz, 0.0f, 0.0f, timeSeconds);
          int baseRgb = baseSampled & 0x00FFFFFF;
          int alpha = Math.round(((baseSampled >>> 24) & 0xFF) * swell * radialEnvelope * cameraFade * wakeAlphaMult * heightScale);
          if (alpha <= 2) {
            if (hasRun) {
              RawGeometry.vertex(vc, m, runX1, runYTop, z1, runCol);
              RawGeometry.vertex(vc, m, runX0, runYTop, z1, runCol);
              RawGeometry.vertex(vc, m, runX0, runYTop, z0, runCol);
              RawGeometry.vertex(vc, m, runX1, runYTop, z0, runCol);
              hasRun = false;
            }
            continue;
          }

          int col = baseRgb | (alpha << 24);
          float yTop = groundRelY + (volumeHeight * shellT) + (wakeRimLift * shellT) + 0.015f;

          if (hasRun && groundBlockY == runGroundY && Math.abs(yTop - runYTop) < 0.002f && col == runCol) {
            runX1 = x1;
          } else {
            if (hasRun) {
              RawGeometry.vertex(vc, m, runX1, runYTop, z1, runCol);
              RawGeometry.vertex(vc, m, runX0, runYTop, z1, runCol);
              RawGeometry.vertex(vc, m, runX0, runYTop, z0, runCol);
              RawGeometry.vertex(vc, m, runX1, runYTop, z0, runCol);
            }
            hasRun = true;
            runX0 = x0;
            runX1 = x1;
            runYTop = yTop;
            runCol = col;
            runGroundY = groundBlockY;
          }

          if (emitLedgesThisLayer) {
            byte mask = ledgesArr[gridIdx];
            if (mask != 0) {
              if ((mask & com.genesiz.hexacreatecore.threedified.volumetrics.hooks.GroundCellCache.LEDGE_POS_Z) != 0) {
                RawGeometry.vertex(vc, m, x1, yTop, z1, col);
                RawGeometry.vertex(vc, m, x0, yTop, z1, col);
                RawGeometry.vertex(vc, m, x0, groundRelY + 0.01f, z1, baseRgb);
                RawGeometry.vertex(vc, m, x1, groundRelY + 0.01f, z1, baseRgb);
              }
              if ((mask & com.genesiz.hexacreatecore.threedified.volumetrics.hooks.GroundCellCache.LEDGE_NEG_Z) != 0) {
                RawGeometry.vertex(vc, m, x0, yTop, z0, col);
                RawGeometry.vertex(vc, m, x1, yTop, z0, col);
                RawGeometry.vertex(vc, m, x1, groundRelY + 0.01f, z0, baseRgb);
                RawGeometry.vertex(vc, m, x0, groundRelY + 0.01f, z0, baseRgb);
              }
              if ((mask & com.genesiz.hexacreatecore.threedified.volumetrics.hooks.GroundCellCache.LEDGE_POS_X) != 0) {
                RawGeometry.vertex(vc, m, x1, yTop, z0, col);
                RawGeometry.vertex(vc, m, x1, yTop, z1, col);
                RawGeometry.vertex(vc, m, x1, groundRelY + 0.01f, z1, baseRgb);
                RawGeometry.vertex(vc, m, x1, groundRelY + 0.01f, z0, baseRgb);
              }
              if ((mask & com.genesiz.hexacreatecore.threedified.volumetrics.hooks.GroundCellCache.LEDGE_NEG_X) != 0) {
                RawGeometry.vertex(vc, m, x0, yTop, z1, col);
                RawGeometry.vertex(vc, m, x0, yTop, z0, col);
                RawGeometry.vertex(vc, m, x0, groundRelY + 0.01f, z0, baseRgb);
                RawGeometry.vertex(vc, m, x0, groundRelY + 0.01f, z1, baseRgb);
              }
            }
          }
        }

        if (hasRun) {
          RawGeometry.vertex(vc, m, runX1, runYTop, z1, runCol);
          RawGeometry.vertex(vc, m, runX0, runYTop, z1, runCol);
          RawGeometry.vertex(vc, m, runX0, runYTop, z0, runCol);
          RawGeometry.vertex(vc, m, runX1, runYTop, z0, runCol);
        }
      }
    }
  }

  public static void renderSolarCubeVolume(
    PoseStack ps,
    MultiBufferSource bufferSource,
    float centerX, float centerY, float centerZ,
    float coreHalf,
    float coronaThickness,
    int coronaShells,
    float timeSeconds,
    VolumetricDictionary dictionary,
    boolean autoFlush
  ) {
    ps.pushPose();
    ps.translate(centerX, centerY, centerZ);

    Matrix4f m = ps.last().pose();
    if (autoFlush) {
      RenderSystem.enableDepthTest();
      RenderSystem.enableBlend();
      RenderSystem.defaultBlendFunc();
      RenderSystem.disableCull();
      RenderSystem.depthMask(false);
    }

    VertexConsumer vc = bufferSource.getBuffer(RawGeometry.DIALOGUE_SOLID);
    int res = 4;

    // 1) Subdivided 3D Solar Photosphere Cube (shellT = 0.0)
    emitSubdividedVolumetricCube(vc, m, coreHalf, res, 0.0f, timeSeconds, dictionary);

    // 2) Concentric Feathered Volumetric Corona Cubes (shellT = 1/N .. 1.0)
    int shells = Math.max(2, coronaShells);
    for (int s = 1; s <= shells; s++) {
      float shellT = (float) s / shells;
      float pulse = 1.0f + 0.03f * Mth.sin(timeSeconds * 3.2f - shellT * 2.5f);
      float h = (coreHalf + coronaThickness * shellT) * pulse;
      emitSubdividedVolumetricCube(vc, m, h, 3, shellT, timeSeconds, dictionary);
    }

    if (autoFlush) {
      if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
        bs.endBatch(RawGeometry.DIALOGUE_SOLID);
      }
      RenderSystem.depthMask(true);
      RenderSystem.enableCull();
    }
    ps.popPose();
  }

  private static void emitSubdividedVolumetricCube(
    VertexConsumer vc, Matrix4f m, float half, int res, float shellT, float timeSeconds, VolumetricDictionary dict
  ) {
    float invRes = 2.0f / res;
    for (int face = 0; face < 6; face++) {
      for (int iv = 0; iv < res; iv++) {
        float v0 = -1.0f + iv * invRes;
        float v1 = v0 + invRes;
        for (int iu = 0; iu < res; iu++) {
          float u0 = -1.0f + iu * invRes;
          float u1 = u0 + invRes;

          int c00 = sampleCubeFaceVertex(dict, face, u0, v0, shellT, timeSeconds);
          int c10 = sampleCubeFaceVertex(dict, face, u1, v0, shellT, timeSeconds);
          int c11 = sampleCubeFaceVertex(dict, face, u1, v1, shellT, timeSeconds);
          int c01 = sampleCubeFaceVertex(dict, face, u0, v1, shellT, timeSeconds);
          if (((c00 | c10 | c11 | c01) >>> 24) == 0) continue;

          pushCubePatchCorner(vc, m, half, face, u0, v0, c00);
          pushCubePatchCorner(vc, m, half, face, u1, v0, c10);
          pushCubePatchCorner(vc, m, half, face, u1, v1, c11);
          pushCubePatchCorner(vc, m, half, face, u0, v1, c01);
        }
      }
    }
  }

  private static int sampleCubeFaceVertex(VolumetricDictionary dict, int face, float u, float v, float shellT, float t) {
    float nx, ny, nz;
    if (face == 0)      { nx = u;  ny = 1.0f;  nz = v;  }
    else if (face == 1) { nx = u;  ny = -1.0f; nz = -v; }
    else if (face == 2) { nx = u;  ny = v;     nz = 1.0f; }
    else if (face == 3) { nx = -u; ny = v;     nz = -1.0f; }
    else if (face == 4) { nx = 1.0f;  ny = v;  nz = -u; }
    else                { nx = -1.0f; ny = v;  nz = u;  }
    return dict.sampleShellArgb(nx, ny, nz, shellT, t);
  }

  private static void pushCubePatchCorner(VertexConsumer vc, Matrix4f m, float half, int face, float u, float v, int col) {
    float x, y, z;
    if (face == 0)      { x = u;  y = 1.0f;  z = v;  }
    else if (face == 1) { x = u;  y = -1.0f; z = -v; }
    else if (face == 2) { x = u;  y = v;     z = 1.0f; }
    else if (face == 3) { x = -u; y = v;     z = -1.0f; }
    else if (face == 4) { x = 1.0f;  y = v;  z = -u; }
    else                { x = -1.0f; y = v;  z = u;  }
    RawGeometry.vertex(vc, m, x * half, y * half, z * half, col);
  }

  public static void renderLightPillarVolume(
    PoseStack ps,
    MultiBufferSource bufferSource,
    float centerX, float baseY, float centerZ,
    float halfWidth,
    float pillarHeight,
    int shellCount,
    int heightSlices,
    float timeSeconds,
    VolumetricDictionary dictionary,
    boolean autoFlush
  ) {
    renderLightPillarVolume(
      ps, bufferSource, RawGeometry.DIALOGUE_SOLID,
      centerX, baseY, centerZ,
      halfWidth, pillarHeight, shellCount, heightSlices,
      timeSeconds, dictionary, autoFlush
    );
  }

  private static float[] pillarPx = new float[256];
  private static float[] pillarPy = new float[256];
  private static float[] pillarPz = new float[256];
  private static int[] pillarCol = new int[256];

  public static void renderLightPillarVolume(
    PoseStack ps,
    MultiBufferSource bufferSource,
    net.minecraft.client.renderer.RenderType renderType,
    float centerX, float baseY, float centerZ,
    float halfWidth,
    float pillarHeight,
    int shellCount,
    int heightSlices,
    float timeSeconds,
    VolumetricDictionary dictionary,
    boolean autoFlush
  ) {
    ps.pushPose();
    ps.translate(centerX, baseY, centerZ);
    Matrix4f m = ps.last().pose();
    Vector3f viewDir = computeViewDir(m);

    if (autoFlush) {
      RenderSystem.enableDepthTest();
      RenderSystem.enableBlend();
      RenderSystem.defaultBlendFunc();
      RenderSystem.disableCull();
      RenderSystem.depthMask(false);
    }

    VertexConsumer vc = bufferSource.getBuffer(renderType);
    int shells = Math.max(3, shellCount + 1);
    int slices = Math.max(4, heightSlices);
    int segs = 8;
    int stride = segs + 1;
    int needed = (slices + 1) * stride;
    if (pillarPx.length < needed) {
      pillarPx = new float[needed];
      pillarPy = new float[needed];
      pillarPz = new float[needed];
      pillarCol = new int[needed];
    }

    float[] cosA = { 1.0f, 0.70710677f, 0.0f, -0.70710677f, -1.0f, -0.70710677f, 0.0f, 0.70710677f, 1.0f };
    float[] sinA = { 0.0f, 0.70710677f, 1.0f, 0.70710677f, 0.0f, -0.70710677f, -1.0f, -0.70710677f, 0.0f };

    for (int s = 0; s < shells; s++) {
      float shellT = (float) s / (shells - 1);
      if (shellT >= 0.99f) continue;

      float shellRadiusScale = 0.36f + 0.86f * shellT;
      float shellHeightScale = 0.64f + 0.42f * shellT;
      float h = pillarHeight * shellHeightScale;

      for (int iy = 0; iy <= slices; iy++) {
        float v = (float) iy / slices;
        float y = v * h;

        float baseBulb = Mth.sin(Mth.clamp(v * 1.15f, 0.05f, 1.0f) * Mth.HALF_PI);
        float invV = Math.max(0.0f, 1.0f - v);
        float tipTaper = invV * Mth.sqrt(invV);
        float profileR = halfWidth * shellRadiusScale * (0.42f + 0.68f * baseBulb) * (0.12f + 0.88f * tipTaper);

        float lick = v * v * 0.024f * (0.4f + 0.6f * shellT);
        float swayX = Mth.sin(timeSeconds * 4.4f - v * 5.2f) * lick;
        float swayZ = Mth.cos(timeSeconds * 3.7f - v * 4.8f) * lick;
        int row = iy * stride;

        for (int ia = 0; ia <= segs; ia++) {
          float nx = cosA[ia];
          float nz = sinA[ia];
          float ripple = 1.0f + 0.08f * Mth.sin(ia * 2.0f + timeSeconds * 4.0f - v * 6.0f);
          float r = profileR * ripple;

          int idx = row + ia;
          pillarPx[idx] = swayX + nx * r;
          pillarPy[idx] = y;
          pillarPz[idx] = swayZ + nz * r;

          float ndotv = Math.abs(nx * viewDir.x + nz * viewDir.z);
          float edgeSoft = Mth.clamp((ndotv - 0.12f) * 1.65f, 0.0f, 1.0f);
          edgeSoft = edgeSoft * (0.65f + 0.35f * edgeSoft);

          int sampled = dictionary.sampleShellArgb(nx, v, nz, shellT, timeSeconds);
          int a = Math.round(((sampled >>> 24) & 0xFF) * edgeSoft);
          pillarCol[idx] = (sampled & 0x00FFFFFF) | (a << 24);
        }
      }

      for (int iy = 0; iy < slices; iy++) {
        int r0 = iy * stride;
        int r1 = (iy + 1) * stride;
        for (int ia = 0; ia < segs; ia++) {
          int i00 = r0 + ia, i10 = i00 + 1;
          int i01 = r1 + ia, i11 = i01 + 1;
          int c00 = pillarCol[i00], c10 = pillarCol[i10], c11 = pillarCol[i11], c01 = pillarCol[i01];
          if (((c00 | c10 | c11 | c01) >>> 24) == 0) continue;

          RawGeometry.vertex(vc, m, pillarPx[i00], pillarPy[i00], pillarPz[i00], c00);
          RawGeometry.vertex(vc, m, pillarPx[i10], pillarPy[i10], pillarPz[i10], c10);
          RawGeometry.vertex(vc, m, pillarPx[i11], pillarPy[i11], pillarPz[i11], c11);
          RawGeometry.vertex(vc, m, pillarPx[i01], pillarPy[i01], pillarPz[i01], c01);
        }
      }
    }

    if (autoFlush) {
      if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
        bs.endBatch(renderType);
      }
      RenderSystem.depthMask(true);
      RenderSystem.enableCull();
    }
    ps.popPose();
  }

  private static void emitPillarWall(
    VertexConsumer vc, Matrix4f m, float x0, float x1, float z0, float z1, float y0, float y1, int cBot, int cTop
  ) {
    RawGeometry.vertex(vc, m, x0, y0, z0, cBot);
    RawGeometry.vertex(vc, m, x1, y0, z1, cBot);
    RawGeometry.vertex(vc, m, x1, y1, z1, cTop);
    RawGeometry.vertex(vc, m, x0, y1, z0, cTop);
  }


  public static void renderSpiralGalaxyVolume(
    PoseStack ps,
    MultiBufferSource bufferSource,
    float centerX, float centerY, float centerZ,
    float radiusX, float radiusZ,
    float diskThickness,
    int angularSegments,
    int radialRings,
    int shellCount,
    int maxStarGrains,
    float timeSeconds,
    VolumetricDictionary dictionary,
    boolean autoFlush
  ) {
    renderSpiralGalaxyVolume(
      ps, bufferSource, RawGeometry.DIALOGUE_SOLID,
      centerX, centerY, centerZ,
      radiusX, radiusZ, diskThickness,
      angularSegments, radialRings, shellCount,
      maxStarGrains, timeSeconds, dictionary, autoFlush
    );
  }

  private static float[] galaxyCosA = new float[128];
  private static float[] galaxySinA = new float[128];
  private static float[] galaxyAng = new float[128];
  private static float[] galaxyGx = new float[2048];
  private static float[] galaxyGy = new float[2048];
  private static float[] galaxyGz = new float[2048];
  private static int[] galaxyCol = new int[2048];

  public static void renderSpiralGalaxyVolume(
    PoseStack ps,
    MultiBufferSource bufferSource,
    net.minecraft.client.renderer.RenderType renderType,
    float centerX, float centerY, float centerZ,
    float radiusX, float radiusZ,
    float diskThickness,
    int angularSegments,
    int radialRings,
    int shellCount,
    int maxStarGrains,
    float timeSeconds,
    VolumetricDictionary dictionary,
    boolean autoFlush
  ) {
    ps.pushPose();
    ps.translate(centerX, centerY, centerZ);
    Matrix4f m = ps.last().pose();
    Vector3f viewDir = computeViewDir(m);

    if (autoFlush) {
      RenderSystem.enableDepthTest();
      RenderSystem.enableBlend();
      RenderSystem.defaultBlendFunc();
      RenderSystem.disableCull();
      RenderSystem.depthMask(false);
    }

    VertexConsumer vc = bufferSource.getBuffer(renderType);
    int segs = Math.max(32, angularSegments);
    int rings = Math.max(6, radialRings);
    int shells = Math.max(2, shellCount);
    int stride = rings + 1;

    if (galaxyCosA.length <= segs) {
      galaxyCosA = new float[segs + 1];
      galaxySinA = new float[segs + 1];
      galaxyAng = new float[segs + 1];
    }
    int gridNeeded = (segs + 1) * stride;
    if (galaxyGx.length < gridNeeded) {
      galaxyGx = new float[gridNeeded];
      galaxyGy = new float[gridNeeded];
      galaxyGz = new float[gridNeeded];
      galaxyCol = new int[gridNeeded];
    }

    for (int ia = 0; segs >= ia; ia++) {
      float a = (ia * Mth.TWO_PI) / segs;
      galaxyAng[ia] = a;
      galaxyCosA[ia] = Mth.cos(a);
      galaxySinA[ia] = Mth.sin(a);
    }

    float absVy = Math.abs(viewDir.y);
    float topViewFactor = Mth.clamp((absVy - 0.14f) / 0.38f, 0.0f, 1.0f);
    float sideViewFactor = 1.0f - Mth.clamp((absVy - 0.14f) / 0.48f, 0.0f, 1.0f);

    if (topViewFactor > 0.01f) {
      for (int s = 0; shells > s; s++) {
        float shellT = (shells == 1) ? 0.0f : ((float) s / (shells - 1));
        float ySign = (s == 0) ? 0.0f : (((s & 1) == 1) ? 1.0f : -1.0f);
        float yOffset = ySign * diskThickness * (0.35f + 0.65f * shellT);

        for (int ia = 0; segs >= ia; ia++) {
          float c = galaxyCosA[ia], sn = galaxySinA[ia], a = galaxyAng[ia];
          int row = ia * stride;
          for (int ir = 0; rings >= ir; ir++) {
            float rNorm = (float) ir / rings;
            float fluidWave = Mth.sin(a * 2.0f + rNorm * 7.5f - timeSeconds * 2.2f) * (diskThickness * 0.24f * rNorm)
                            + Mth.cos(a * 3.0f - rNorm * 5.0f + timeSeconds * 1.6f) * (diskThickness * 0.14f * rNorm);
            int idx = row + ir;
            galaxyGx[idx] = c * radiusX * rNorm;
            galaxyGy[idx] = yOffset * (0.45f + 0.55f * (1.0f - rNorm)) + fluidWave;
            galaxyGz[idx] = sn * radiusZ * rNorm;
            int sampled = dictionary.sampleShellArgb(rNorm, ySign * shellT, a, shellT, timeSeconds);
            galaxyCol[idx] = (sampled & 0x00FFFFFF) | (Math.round(((sampled >>> 24) & 0xFF) * topViewFactor) << 24);
          }
        }

        for (int ia = 0; segs > ia; ia++) {
          int r0 = ia * stride, r1 = (ia + 1) * stride;
          for (int ir = 0; rings > ir; ir++) {
            int i00 = r0 + ir, i10 = r1 + ir, i11 = i10 + 1, i01 = i00 + 1;
            int c00 = galaxyCol[i00], c10 = galaxyCol[i10], c11 = galaxyCol[i11], c01 = galaxyCol[i01];
            if (((c00 | c10 | c11 | c01) >>> 24) == 0) continue;
            RawGeometry.vertex(vc, m, galaxyGx[i00], galaxyGy[i00], galaxyGz[i00], c00);
            RawGeometry.vertex(vc, m, galaxyGx[i10], galaxyGy[i10], galaxyGz[i10], c10);
            RawGeometry.vertex(vc, m, galaxyGx[i11], galaxyGy[i11], galaxyGz[i11], c11);
            RawGeometry.vertex(vc, m, galaxyGx[i01], galaxyGy[i01], galaxyGz[i01], c01);
          }
        }
      }
    }

    int coreRgb = dictionary.sampleShellArgb(0.05f, 0.0f, 0.0f, 0.0f, timeSeconds) & 0x00FFFFFF;
    int armRgb = dictionary.sampleShellArgb(0.45f, 0.0f, timeSeconds * 0.52f, 0.0f, timeSeconds) & 0x00FFFFFF;
    int dustRgb = com.genesiz.hexacreatecore.threedified.shaders.dictionaries.ShaderDictionary
      .lerpArgb(0xFF000000 | armRgb, 0xFF1A0E30, 0.62f) & 0x00FFFFFF;

    float spin = timeSeconds * 0.52f;
    if (sideViewFactor > 0.02f) {
      float bulgeR = Math.min(radiusX, radiusZ) * 0.44f;
      float bulgeH = diskThickness * 1.55f;
      for (int b = 1; 3 >= b; b++) {
        float bt = b / 3.0f;
        int ba = Math.round(58.0f * (1.0f - bt * 0.62f) * sideViewFactor);
        emitFeathered3DCube(vc, m, viewDir, 0.0f, 0.0f, 0.0f,
          bulgeR * (0.45f + bt * 0.70f), bulgeH * (0.45f + bt * 0.70f), bulgeR * (0.45f + bt * 0.70f),
          (ba << 24) | coreRgb);
      }

      for (int d = 1; 3 >= d; d++) {
        float dt = d / 3.0f;
        float sx = radiusX * (0.60f + dt * 0.42f);
        float sz = radiusZ * (0.60f + dt * 0.42f);
        float sy = diskThickness * (0.28f + dt * 0.36f);
        int diskA = Math.round(44.0f * (1.0f - dt * 0.60f) * sideViewFactor);
        emitFeathered3DCube(vc, m, viewDir, 0.0f, 0.0f, 0.0f, sx, sy, sz, (diskA << 24) | armRgb);
      }
      int dustA = Math.round(48.0f * sideViewFactor);
      emitFeathered3DCube(vc, m, viewDir, 0.0f, 0.0f, 0.0f, radiusX * 0.92f, diskThickness * 0.16f, radiusZ * 0.92f, (dustA << 24) | dustRgb);
    }

    int autoCount = Math.min(72, Math.max(32, Math.round((radiusX + radiusZ) * 12.0f)));
    int starCount = (maxStarGrains >= 0) ? maxStarGrains : autoCount;
    for (int i = 0; starCount > i; i++) {
      float h1 = hashUnit(i * 73 + 11);
      float h2 = hashUnit(i * 137 + 29);
      float h3 = hashUnit(i * 251 + 53);
      float h4 = hashUnit(i * 389 + 97);

      float rNorm = 0.16f + 0.80f * Mth.sqrt(h1);
      float twist = ((rNorm * 14.5f) / (1.0f + rNorm * 1.45f));
      float theta = ((i & 3) * Mth.HALF_PI) - twist + spin + (h2 - 0.5f) * (0.52f + 0.44f * rNorm);

      float sx = Mth.cos(theta) * radiusX * rNorm;
      float sz = Mth.sin(theta) * radiusZ * rNorm;
      float vertSpread = diskThickness * (0.65f + 0.85f * (1.0f - rNorm * 0.45f));
      float sy = (h3 * 2.0f - 1.0f) * vertSpread
               + Mth.sin(theta * 2.0f + rNorm * 7.5f - timeSeconds * 2.2f) * (diskThickness * 0.25f * rNorm);

      boolean superBright = (h4 > 0.68f);
      float halfCube = superBright ? (0.022f + 0.012f * h2) : (0.012f + 0.008f * h1);
      int armColRgb = dictionary.sampleShellArgb(rNorm, 0.0f, theta, 0.0f, timeSeconds) & 0x00FFFFFF;
      int grainRgb = superBright ? 0xFFFFFF : armColRgb;
      int grainAlpha = superBright ? 255 : Math.round(190.0f + 62.0f * h4);

      emitCubicStarGrain(vc, m, sx, sy, sz, halfCube, (grainAlpha << 24) | grainRgb);
      if (superBright) {
        emitCubicStarGrain(vc, m, sx, sy, sz, halfCube * 2.15f, (95 << 24) | armColRgb);
      }
    }

    if (autoFlush) {
      if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
        bs.endBatch(renderType);
      }
      RenderSystem.depthMask(true);
      RenderSystem.enableCull();
    }
    ps.popPose();
  }

  private static void emitFeathered3DCube(
    VertexConsumer vc, Matrix4f m, Vector3f viewDir,
    float cx, float cy, float cz, float hx, float hy, float hz, int argb
  ) {
    int baseA = (argb >>> 24) & 0xFF;
    if (baseA <= 1) return;
    int rgb = argb & 0x00FFFFFF;

    emitSoftBoxFace(vc, m, viewDir, cx, cy + hy, cz, 0.0f, 1.0f, 0.0f, 1.0f, 0.0f, 0.0f, hx, 0.0f, 0.0f, 1.0f, hz, baseA, rgb);
    emitSoftBoxFace(vc, m, viewDir, cx, cy - hy, cz, 0.0f, -1.0f, 0.0f, 1.0f, 0.0f, 0.0f, hx, 0.0f, 0.0f, -1.0f, hz, baseA, rgb);
    emitSoftBoxFace(vc, m, viewDir, cx, cy, cz + hz, 0.0f, 0.0f, 1.0f, 1.0f, 0.0f, 0.0f, hx, 0.0f, 1.0f, 0.0f, hy, baseA, rgb);
    emitSoftBoxFace(vc, m, viewDir, cx, cy, cz - hz, 0.0f, 0.0f, -1.0f, -1.0f, 0.0f, 0.0f, hx, 0.0f, 1.0f, 0.0f, hy, baseA, rgb);
    emitSoftBoxFace(vc, m, viewDir, cx + hx, cy, cz, 1.0f, 0.0f, 0.0f, 0.0f, 0.0f, -1.0f, hz, 0.0f, 1.0f, 0.0f, hy, baseA, rgb);
    emitSoftBoxFace(vc, m, viewDir, cx - hx, cy, cz, -1.0f, 0.0f, 0.0f, 0.0f, 0.0f, 1.0f, hz, 0.0f, 1.0f, 0.0f, hy, baseA, rgb);
  }

  private static void emitSoftBoxFace(
    VertexConsumer vc, Matrix4f m, Vector3f viewDir,
    float fcx, float fcy, float fcz, float nx, float ny, float nz,
    float ux, float uy, float uz, float hu,
    float vx, float vy, float vz, float hv, int baseA, int rgb
  ) {
    float ndotv = Math.abs(nx * viewDir.x + ny * viewDir.y + nz * viewDir.z);
    float feather = Mth.clamp((ndotv - 0.14f) * 1.45f, 0.0f, 1.0f);
    int peakA = Math.round(baseA * feather * feather);
    if (peakA <= 1) return;

    int coreCol = (peakA << 24) | rgb;
    int edgeCol = rgb;

    float[] t = { -1.0f, -0.32f, 0.32f, 1.0f };
    int[] w = { 0, 1, 1, 0 };
    for (int iy = 0; iy < 3; iy++) {
      for (int ix = 0; ix < 3; ix++) {
        int c00 = (w[ix] != 0 && w[iy] != 0) ? coreCol : edgeCol;
        int c10 = (w[ix + 1] != 0 && w[iy] != 0) ? coreCol : edgeCol;
        int c11 = (w[ix + 1] != 0 && w[iy + 1] != 0) ? coreCol : edgeCol;
        int c01 = (w[ix] != 0 && w[iy + 1] != 0) ? coreCol : edgeCol;
        if (((c00 | c10 | c11 | c01) >>> 24) == 0) continue;

        emitFaceGridVertex(vc, m, fcx, fcy, fcz, ux, uy, uz, t[ix] * hu, vx, vy, vz, t[iy] * hv, c00);
        emitFaceGridVertex(vc, m, fcx, fcy, fcz, ux, uy, uz, t[ix + 1] * hu, vx, vy, vz, t[iy] * hv, c10);
        emitFaceGridVertex(vc, m, fcx, fcy, fcz, ux, uy, uz, t[ix + 1] * hu, vx, vy, vz, t[iy + 1] * hv, c11);
        emitFaceGridVertex(vc, m, fcx, fcy, fcz, ux, uy, uz, t[ix] * hu, vx, vy, vz, t[iy + 1] * hv, c01);
      }
    }
  }

  private static void emitFaceGridVertex(
    VertexConsumer vc, Matrix4f m, float fcx, float fcy, float fcz,
    float ux, float uy, float uz, float du,
    float vx, float vy, float vz, float dv, int col
  ) {
    RawGeometry.vertex(vc, m, fcx + ux * du + vx * dv, fcy + uy * du + vy * dv, fcz + uz * du + vz * dv, col);
  }

  private static float hashUnit(int seed) {
    int x = seed * 747796405 + 0xAC564B05;
    x = ((x >>> ((x >>> 28) + 4)) ^ x) * 277803737;
    x = (x >>> 22) ^ x;
    return (x & 0x00FFFFFF) / (float) 0x01000000;
  }

  private static void emitCubicStarGrain(
    VertexConsumer vc, Matrix4f m, float cx, float cy, float cz, float h, int col
  ) {
    float x0 = cx - h, x1 = cx + h;
    float y0 = cy - h, y1 = cy + h;
    float z0 = cz - h, z1 = cz + h;

    // Top (+Y) & Bottom (-Y)
    RawGeometry.vertex(vc, m, x0, y1, z0, col); RawGeometry.vertex(vc, m, x1, y1, z0, col);
    RawGeometry.vertex(vc, m, x1, y1, z1, col); RawGeometry.vertex(vc, m, x0, y1, z1, col);
    RawGeometry.vertex(vc, m, x0, y0, z1, col); RawGeometry.vertex(vc, m, x1, y0, z1, col);
    RawGeometry.vertex(vc, m, x1, y0, z0, col); RawGeometry.vertex(vc, m, x0, y0, z0, col);

    // Front (+Z) & Back (-Z)
    RawGeometry.vertex(vc, m, x0, y0, z1, col); RawGeometry.vertex(vc, m, x1, y0, z1, col);
    RawGeometry.vertex(vc, m, x1, y1, z1, col); RawGeometry.vertex(vc, m, x0, y1, z1, col);
    RawGeometry.vertex(vc, m, x1, y0, z0, col); RawGeometry.vertex(vc, m, x0, y0, z0, col);
    RawGeometry.vertex(vc, m, x0, y1, z0, col); RawGeometry.vertex(vc, m, x1, y1, z0, col);

    // Right (+X) & Left (-X)
    RawGeometry.vertex(vc, m, x1, y0, z1, col); RawGeometry.vertex(vc, m, x1, y0, z0, col);
    RawGeometry.vertex(vc, m, x1, y1, z0, col); RawGeometry.vertex(vc, m, x1, y1, z1, col);
    RawGeometry.vertex(vc, m, x0, y0, z0, col); RawGeometry.vertex(vc, m, x0, y0, z1, col);
    RawGeometry.vertex(vc, m, x0, y1, z1, col); RawGeometry.vertex(vc, m, x0, y1, z0, col);
  }




  private static final float[] STAR_DIR_X = { 1, -1, 0,  0, 0,  0 };
  private static final float[] STAR_DIR_Y = { 0,  0, 1, -1, 0,  0 };
  private static final float[] STAR_DIR_Z = { 0,  0, 0,  0, 1, -1 };

  public static void renderSixBranchStarVolume(
    PoseStack ps,
    MultiBufferSource bufferSource,
    float centerX, float centerY, float centerZ,
    float branchLength,
    float baseRadius,
    int shellCount,
    float timeSeconds,
    VolumetricDictionary dictionary,
    boolean autoFlush
  ) {
    renderSixBranchStarVolume(
      ps, bufferSource, RawGeometry.DIALOGUE_SOLID,
      centerX, centerY, centerZ,
      branchLength, baseRadius, shellCount,
      timeSeconds, dictionary, autoFlush
    );
  }

  public static void renderSixBranchStarVolume(
    PoseStack ps,
    MultiBufferSource bufferSource,
    net.minecraft.client.renderer.RenderType renderType,
    float centerX, float centerY, float centerZ,
    float branchLength,
    float baseRadius,
    int shellCount,
    float timeSeconds,
    VolumetricDictionary dictionary,
    boolean autoFlush
  ) {
    ps.pushPose();
    ps.translate(centerX, centerY, centerZ);
    Matrix4f m = ps.last().pose();
    Vector3f viewDir = computeViewDir(m);

    if (autoFlush) {
      RenderSystem.enableDepthTest();
      RenderSystem.enableBlend();
      RenderSystem.defaultBlendFunc();
      RenderSystem.disableCull();
      RenderSystem.depthMask(false);
    }

    VertexConsumer vc = bufferSource.getBuffer(renderType);
    emitSixBranchStarVolume(vc, m, viewDir, 0.0f, 0.0f, 0.0f, branchLength, baseRadius, shellCount, 8, timeSeconds, dictionary);

    if (autoFlush) {
      if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
        bs.endBatch(renderType);
      }
      RenderSystem.depthMask(true);
      RenderSystem.enableCull();
    }
    ps.popPose();
  }

  public static void emitSixBranchStarVolume(
    VertexConsumer vc, Matrix4f m, Vector3f viewDir,
    float cx, float cy, float cz,
    float branchLength, float baseRadius,
    int shellCount, int radialSegs,
    float timeSeconds, VolumetricDictionary dictionary
  ) {
    int shells = Math.max(2, shellCount);

    float softX = Mth.clamp((Math.abs(viewDir.x) - 0.12f) * 1.45f, 0.0f, 1.0f);
    float softY = Mth.clamp((Math.abs(viewDir.y) - 0.12f) * 1.45f, 0.0f, 1.0f);
    float softZ = Mth.clamp((Math.abs(viewDir.z) - 0.12f) * 1.45f, 0.0f, 1.0f);

    for (int s = 0; shells > s; s++) {
      float shellT = (float) s / (shells - 1);
      if (shellT >= 0.99f) continue;

      boolean softenOuter = (shellT > 0.01f);
      float fX = softenOuter ? softX : 1.0f;
      float fY = softenOuter ? softY : 1.0f;
      float fZ = softenOuter ? softZ : 1.0f;

      float pad = shellT * baseRadius * 0.28f;
      float len = branchLength * (0.86f + 0.22f * shellT);
      float wCore = baseRadius * 0.52f + pad;
      float wStep1 = baseRadius * 0.40f + pad * 0.85f;
      float wStep2 = baseRadius * 0.25f + pad * 0.70f;
      float wTip = baseRadius * 0.13f + pad * 0.55f;

      int cCore = dictionary.sampleShellArgb(0.0f, 0.0f, 0.0f, shellT, timeSeconds);
      int cStep1 = dictionary.sampleShellArgb(0.32f, 0.0f, 0.0f, shellT, timeSeconds);
      int cStep2 = dictionary.sampleShellArgb(0.64f, 0.0f, 0.0f, shellT, timeSeconds);
      int cTip = dictionary.sampleShellArgb(0.92f, 0.0f, 0.0f, shellT, timeSeconds);

      // 1) Compact Central Voxel Core Cube
      emitVoxelStarBoxFast(vc, m, cx, cy, cz, wCore, wCore, wCore, cCore, fX, fY, fZ);

      // 2) 6 Prominent Stepped Orthogonal Cubic Arms (+X, -X, +Y, -Y, +Z, -Z)
      float d1Start = wCore;
      float d1End = Math.max(d1Start + 0.004f, len * 0.44f);
      float d2End = Math.max(d1End + 0.004f, len * 0.74f);
      float d3End = Math.max(d2End + 0.004f, len);

      for (int b = 0; 6 > b; b++) {
        float dx = STAR_DIR_X[b];
        float dy = STAR_DIR_Y[b];
        float dz = STAR_DIR_Z[b];

        emitVoxelArmSegmentFast(vc, m, cx, cy, cz, dx, dy, dz, d1Start, d1End, wStep1, cStep1, fX, fY, fZ);
        emitVoxelArmSegmentFast(vc, m, cx, cy, cz, dx, dy, dz, d1End, d2End, wStep2, cStep2, fX, fY, fZ);
        emitVoxelArmSegmentFast(vc, m, cx, cy, cz, dx, dy, dz, d2End, d3End, wTip, cTip, fX, fY, fZ);
      }
    }
  }

  private static void emitVoxelArmSegmentFast(
    VertexConsumer vc, Matrix4f m,
    float cx, float cy, float cz,
    float dx, float dy, float dz,
    float dStart, float dEnd, float halfCross,
    int col, float fX, float fY, float fZ
  ) {
    float mid = (dStart + dEnd) * 0.5f;
    float halfAlong = (dEnd - dStart) * 0.5f;
    float hx = (dx != 0.0f) ? halfAlong : halfCross;
    float hy = (dy != 0.0f) ? halfAlong : halfCross;
    float hz = (dz != 0.0f) ? halfAlong : halfCross;
    emitVoxelStarBoxFast(vc, m, cx + dx * mid, cy + dy * mid, cz + dz * mid, hx, hy, hz, col, fX, fY, fZ);
  }

  private static void emitVoxelStarBoxFast(
    VertexConsumer vc, Matrix4f m,
    float cx, float cy, float cz, float hx, float hy, float hz,
    int argb, float fX, float fY, float fZ
  ) {
    int baseA = (argb >>> 24) & 0xFF;
    if (2 >= baseA) return;
    int rgb = argb & 0x00FFFFFF;

    int colY = (Math.round(baseA * fY) << 24) | rgb;
    int colZ = (Math.round(baseA * fZ) << 24) | rgb;
    int colX = (Math.round(baseA * fX) << 24) | rgb;

    float x0 = cx - hx, x1 = cx + hx;
    float y0 = cy - hy, y1 = cy + hy;
    float z0 = cz - hz, z1 = cz + hz;

    float m00 = m.m00(), m01 = m.m01(), m02 = m.m02();
    float m10 = m.m10(), m11 = m.m11(), m12 = m.m12();
    float m20 = m.m20(), m21 = m.m21(), m22 = m.m22();
    float m30 = m.m30(), m31 = m.m31(), m32 = m.m32();

    // Pre-transform the 8 box corners once instead of 24 times
    float x0m00 = x0 * m00 + m30, x0m01 = x0 * m01 + m31, x0m02 = x0 * m02 + m32;
    float x1m00 = x1 * m00 + m30, x1m01 = x1 * m01 + m31, x1m02 = x1 * m02 + m32;
    float y0m10 = y0 * m10, y0m11 = y0 * m11, y0m12 = y0 * m12;
    float y1m10 = y1 * m10, y1m11 = y1 * m11, y1m12 = y1 * m12;
    float z0m20 = z0 * m20, z0m21 = z0 * m21, z0m22 = z0 * m22;
    float z1m20 = z1 * m20, z1m21 = z1 * m21, z1m22 = z1 * m22;

    // 000, 100, 010, 110, 001, 101, 011, 111
    float vx000 = x0m00 + y0m10 + z0m20, vy000 = x0m01 + y0m11 + z0m21, vz000 = x0m02 + y0m12 + z0m22;
    float vx100 = x1m00 + y0m10 + z0m20, vy100 = x1m01 + y0m11 + z0m21, vz100 = x1m02 + y0m12 + z0m22;
    float vx010 = x0m00 + y1m10 + z0m20, vy010 = x0m01 + y1m11 + z0m21, vz010 = x0m02 + y1m12 + z0m22;
    float vx110 = x1m00 + y1m10 + z0m20, vy110 = x1m01 + y1m11 + z0m21, vz110 = x1m02 + y1m12 + z0m22;
    float vx001 = x0m00 + y0m10 + z1m20, vy001 = x0m01 + y0m11 + z1m21, vz001 = x0m02 + y0m12 + z1m22;
    float vx101 = x1m00 + y0m10 + z1m20, vy101 = x1m01 + y0m11 + z1m21, vz101 = x1m02 + y0m12 + z1m22;
    float vx011 = x0m00 + y1m10 + z1m20, vy011 = x0m01 + y1m11 + z1m21, vz011 = x0m02 + y1m12 + z1m22;
    float vx111 = x1m00 + y1m10 + z1m20, vy111 = x1m01 + y1m11 + z1m21, vz111 = x1m02 + y1m12 + z1m22;

    // +Y / -Y
    vc.addVertex(vx010, vy010, vz010).setColor(colY); vc.addVertex(vx110, vy110, vz110).setColor(colY);
    vc.addVertex(vx111, vy111, vz111).setColor(colY); vc.addVertex(vx011, vy011, vz011).setColor(colY);
    vc.addVertex(vx001, vy001, vz001).setColor(colY); vc.addVertex(vx101, vy101, vz101).setColor(colY);
    vc.addVertex(vx100, vy100, vz100).setColor(colY); vc.addVertex(vx000, vy000, vz000).setColor(colY);

    // +Z / -Z
    vc.addVertex(vx001, vy001, vz001).setColor(colZ); vc.addVertex(vx101, vy101, vz101).setColor(colZ);
    vc.addVertex(vx111, vy111, vz111).setColor(colZ); vc.addVertex(vx011, vy011, vz011).setColor(colZ);
    vc.addVertex(vx100, vy100, vz100).setColor(colZ); vc.addVertex(vx000, vy000, vz000).setColor(colZ);
    vc.addVertex(vx010, vy010, vz010).setColor(colZ); vc.addVertex(vx110, vy110, vz110).setColor(colZ);

    // +X / -X
    vc.addVertex(vx101, vy101, vz101).setColor(colX); vc.addVertex(vx100, vy100, vz100).setColor(colX);
    vc.addVertex(vx110, vy110, vz110).setColor(colX); vc.addVertex(vx111, vy111, vz111).setColor(colX);
    vc.addVertex(vx000, vy000, vz000).setColor(colX); vc.addVertex(vx001, vy001, vz001).setColor(colX);
    vc.addVertex(vx011, vy011, vz011).setColor(colX); vc.addVertex(vx010, vy010, vz010).setColor(colX);
  }

  private static void emitVoxelStarBox(
    VertexConsumer vc, Matrix4f m, Vector3f viewDir,
    float cx, float cy, float cz, float hx, float hy, float hz,
    int argb, boolean softenOuter
  ) {
    int baseA = (argb >>> 24) & 0xFF;
    if (baseA <= 2) return;
    int rgb = argb & 0x00FFFFFF;

    float x0 = cx - hx, x1 = cx + hx;
    float y0 = cy - hy, y1 = cy + hy;
    float z0 = cz - hz, z1 = cz + hz;

    emitVoxelFace(vc, m, viewDir, 0.0f, 1.0f, 0.0f, baseA, rgb, softenOuter, x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1);
    emitVoxelFace(vc, m, viewDir, 0.0f, -1.0f, 0.0f, baseA, rgb, softenOuter, x0, y0, z1, x1, y0, z1, x1, y0, z0, x0, y0, z0);
    emitVoxelFace(vc, m, viewDir, 0.0f, 0.0f, 1.0f, baseA, rgb, softenOuter, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1);
    emitVoxelFace(vc, m, viewDir, 0.0f, 0.0f, -1.0f, baseA, rgb, softenOuter, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0);
    emitVoxelFace(vc, m, viewDir, 1.0f, 0.0f, 0.0f, baseA, rgb, softenOuter, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1);
    emitVoxelFace(vc, m, viewDir, -1.0f, 0.0f, 0.0f, baseA, rgb, softenOuter, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0);
  }

  private static void emitVoxelFace(
    VertexConsumer vc, Matrix4f m, Vector3f viewDir,
    float nx, float ny, float nz, int baseA, int rgb, boolean softenOuter,
    float x0, float y0, float z0, float x1, float y1, float z1,
    float x2, float y2, float z2, float x3, float y3, float z3
  ) {
    float mult = 1.0f;
    if (softenOuter) {
      float ndotv = Math.abs(nx * viewDir.x + ny * viewDir.y + nz * viewDir.z);
      mult = Mth.clamp((ndotv - 0.12f) * 1.45f, 0.0f, 1.0f);
    }
    int a = Math.round(baseA * mult);
    if (a <= 2) return;
    int col = (a << 24) | rgb;
    RawGeometry.vertex(vc, m, x0, y0, z0, col);
    RawGeometry.vertex(vc, m, x1, y1, z1, col);
    RawGeometry.vertex(vc, m, x2, y2, z2, col);
    RawGeometry.vertex(vc, m, x3, y3, z3, col);
  }

  public static void renderConstellationRayVolume(
    PoseStack ps,
    MultiBufferSource bufferSource,
    float x0, float y0, float z0,
    float x1, float y1, float z1,
    float radius,
    int shellCount,
    int lengthSlices,
    float timeSeconds,
    VolumetricDictionary dictionary,
    boolean autoFlush
  ) {
    renderConstellationRayVolume(
      ps, bufferSource, RawGeometry.DIALOGUE_SOLID,
      x0, y0, z0, x1, y1, z1,
      radius, shellCount, lengthSlices,
      timeSeconds, dictionary, autoFlush
    );
  }

  public static void renderConstellationRayVolume(
    PoseStack ps,
    MultiBufferSource bufferSource,
    net.minecraft.client.renderer.RenderType renderType,
    float x0, float y0, float z0,
    float x1, float y1, float z1,
    float radius,
    int shellCount,
    int lengthSlices,
    float timeSeconds,
    VolumetricDictionary dictionary,
    boolean autoFlush
  ) {
    float dx = x1 - x0;
    float dy = y1 - y0;
    float dz = z1 - z0;
    float lenSq = dx * dx + dy * dy + dz * dz;
    if (lenSq < 1.0e-5f) return;

    float invLen = Mth.invSqrt(lenSq);
    float dirX = dx * invLen, dirY = dy * invLen, dirZ = dz * invLen;

    float refX = (Math.abs(dirY) < 0.9f) ? 0.0f : 1.0f;
    float refY = (Math.abs(dirY) < 0.9f) ? 1.0f : 0.0f;
    float uX = -dirZ * refY;
    float uY = dirZ * refX;
    float uZ = dirX * refY - dirY * refX;
    float uInv = Mth.invSqrt(Math.max(1.0e-8f, uX * uX + uY * uY + uZ * uZ));
    uX *= uInv; uY *= uInv; uZ *= uInv;
    float vX = dirY * uZ - dirZ * uY;
    float vY = dirZ * uX - dirX * uZ;
    float vZ = dirX * uY - dirY * uX;

    Matrix4f m = ps.last().pose();
    org.joml.Vector4f midWorld = new org.joml.Vector4f((x0 + x1) * 0.5f, (y0 + y1) * 0.5f, (z0 + z1) * 0.5f, 1.0f).mul(m);
    float toCamLenSq = midWorld.x * midWorld.x + midWorld.y * midWorld.y + midWorld.z * midWorld.z;
    float vxCam, vyCam, vzCam;
    if (toCamLenSq > 1.0e-6f) {
      float invCam = Mth.invSqrt(toCamLenSq);
      vxCam = -midWorld.x * invCam;
      vyCam = -midWorld.y * invCam;
      vzCam = -midWorld.z * invCam;
    } else {
      Vector3f fallback = computeViewDir(m);
      vxCam = fallback.x;
      vyCam = fallback.y;
      vzCam = fallback.z;
    }

    if (autoFlush) {
      RenderSystem.enableDepthTest();
      RenderSystem.enableBlend();
      RenderSystem.defaultBlendFunc();
      RenderSystem.disableCull();
      RenderSystem.depthMask(false);
    }

    VertexConsumer vc = bufferSource.getBuffer(renderType);
    int shells = Math.max(3, shellCount);
    int slices = Math.max(4, lengthSlices);
    int segs = 12;
    float stepAngle = Mth.TWO_PI / segs;
    float cosStep = Mth.cos(stepAngle);
    float sinStep = Mth.sin(stepAngle);

    for (int s = 0; s < shells; s++) {
      float shellT = (float) s / (shells - 1);
      if (shellT >= 0.99f) continue;
      float r = radius * (0.32f + 0.78f * shellT);

      for (int il = 0; il < slices; il++) {
        float t0 = (float) il / slices;
        float t1 = (float) (il + 1) / slices;
        float bx0 = x0 + dx * t0, by0 = y0 + dy * t0, bz0 = z0 + dz * t0;
        float bx1 = x0 + dx * t1, by1 = y0 + dy * t1, bz1 = z0 + dz * t1;

        int rawC0 = dictionary.sampleShellArgb(t0, 0.0f, 0.0f, shellT, timeSeconds);
        int rawC1 = dictionary.sampleShellArgb(t1, 0.0f, 0.0f, shellT, timeSeconds);

        float c0 = 1.0f;
        float s0 = 0.0f;
        for (int ia = 0; ia < segs; ia++) {
          float c1 = c0 * cosStep - s0 * sinStep;
          float s1 = s0 * cosStep + c0 * sinStep;

          float nx0 = uX * c0 + vX * s0;
          float ny0 = uY * c0 + vY * s0;
          float nz0 = uZ * c0 + vZ * s0;
          float nx1 = uX * c1 + vX * s1;
          float ny1 = uY * c1 + vY * s1;
          float nz1 = uZ * c1 + vZ * s1;

          c0 = c1;
          s0 = s1;

          float ndotv = Math.abs(((nx0 + nx1) * 0.5f) * vxCam + ((ny0 + ny1) * 0.5f) * vyCam + ((nz0 + nz1) * 0.5f) * vzCam);
          float edgeSoft = Mth.clamp((ndotv - 0.12f) * 1.55f, 0.0f, 1.0f);
          if (edgeSoft <= 0.02f) continue;

          int cStart = applyAlphaScale(rawC0, edgeSoft);
          int cEnd = applyAlphaScale(rawC1, edgeSoft);

          RawGeometry.vertex(vc, m, bx0 + nx0 * r, by0 + ny0 * r, bz0 + nz0 * r, cStart);
          RawGeometry.vertex(vc, m, bx0 + nx1 * r, by0 + ny1 * r, bz0 + nz1 * r, cStart);
          RawGeometry.vertex(vc, m, bx1 + nx1 * r, by1 + ny1 * r, bz1 + nz1 * r, cEnd);
          RawGeometry.vertex(vc, m, bx1 + nx0 * r, by1 + ny0 * r, bz1 + nz0 * r, cEnd);
        }
      }
    }

    if (autoFlush) {
      if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
        bs.endBatch(renderType);
      }
      RenderSystem.depthMask(true);
      RenderSystem.enableCull();
    }
  }

  private static int applyAlphaScale(int argb, float mult) {
    int a = Math.round(((argb >>> 24) & 0xFF) * mult);
    return (a << 24) | (argb & 0x00FFFFFF);
  }

  public static void renderPolarFluidQuad(
    VertexConsumer vc, Matrix4f m,
    float x00, float y00, float z00, int c00,
    float x10, float y10, float z10, int c10,
    float x11, float y11, float z11, int c11,
    float x01, float y01, float z01, int c01
  ) {
    if (((c00 | c10 | c11 | c01) >>> 24) <= 2) return;
    RawGeometry.vertex(vc, m, x11, y11, z11, c11);
    RawGeometry.vertex(vc, m, x01, y01, z01, c01);
    RawGeometry.vertex(vc, m, x00, y00, z00, c00);
    RawGeometry.vertex(vc, m, x10, y10, z10, c10);
  }

  public static void renderColorVoxelQuad(
    VertexConsumer vc, Matrix4f m,
    float x0, float y0, float z0,
    float x1, float y1, float z1,
    float x2, float y2, float z2,
    float x3, float y3, float z3,
    int argb
  ) {
    if ((argb >>> 24) <= 2) return;
    RawGeometry.vertex(vc, m, x0, y0, z0, argb);
    RawGeometry.vertex(vc, m, x1, y1, z1, argb);
    RawGeometry.vertex(vc, m, x2, y2, z2, argb);
    RawGeometry.vertex(vc, m, x3, y3, z3, argb);
  }

}
