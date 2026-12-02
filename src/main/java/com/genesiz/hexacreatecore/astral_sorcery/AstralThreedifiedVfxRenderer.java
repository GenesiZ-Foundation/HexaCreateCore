package com.genesiz.hexacreatecore.astral_sorcery;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.AltarSixBranchStarDictionary;
import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.ConstellationRayVolumetricDictionary;
import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.LumenLightPillarDictionary;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.VolumetricHook;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import hellfirepvp.astralsorcery.client.effect.EffectTemplate;
import hellfirepvp.astralsorcery.client.effect.EntityVisualFX;
import hellfirepvp.astralsorcery.client.effect.vfx.VFXColorSphere;
import hellfirepvp.astralsorcery.client.effect.vfx.VFXCube;
import hellfirepvp.astralsorcery.client.effect.vfx.VFXFacingParticle;
import hellfirepvp.astralsorcery.client.effect.vfx.VFXLightBeam;
import hellfirepvp.astralsorcery.client.effect.vfx.VFXLightning;
import hellfirepvp.astralsorcery.client.util.SphereBuilder;
import hellfirepvp.astralsorcery.common.util.data.ColorWrapper;
import hellfirepvp.astralsorcery.common.util.data.Vector3;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;

public final class AstralThreedifiedVfxRenderer {

  private static final Matrix4f IDENTITY = new Matrix4f();
  private static final Vector3 OFFSET_SCRATCH = new Vector3();

  private static final Long2IntOpenHashMap BEAM_RGB_CACHE = new Long2IntOpenHashMap(64);
  private static long cachedBeamRgbTick = Long.MIN_VALUE;

  private static Field beamFromSizeField;
  private static Field beamToSizeField;
  private static Field cubeRotField;
  private static Field cubePrevRotField;
  private static Field sphereFacesField;
  private static Field lightningRootField;
  private static Field lightningBuildTimeField;
  private static Field segPosField;
  private static Field segNextField;
  private static Field segDepthField;
  private static Field rollField;
  private static Field ageField;
  private static Field maxAgeField;
  private static boolean reflectionInit = false;

  private AstralThreedifiedVfxRenderer() {}

  private static void initReflection() {
    if (reflectionInit) return;
    reflectionInit = true;
    try {
      beamFromSizeField = VFXLightBeam.class.getDeclaredField("fromSize");
      beamFromSizeField.setAccessible(true);
      beamToSizeField = VFXLightBeam.class.getDeclaredField("toSize");
      beamToSizeField.setAccessible(true);

      cubeRotField = VFXCube.class.getDeclaredField("rotationDegreeAxis");
      cubeRotField.setAccessible(true);
      cubePrevRotField = VFXCube.class.getDeclaredField("prevRotationDegreeAxis");
      cubePrevRotField.setAccessible(true);

      sphereFacesField = VFXColorSphere.class.getDeclaredField("sphereFaces");
      sphereFacesField.setAccessible(true);

      lightningRootField = VFXLightning.class.getDeclaredField("root");
      lightningRootField.setAccessible(true);
      lightningBuildTimeField = VFXLightning.class.getDeclaredField("buildTime");
      lightningBuildTimeField.setAccessible(true);

      Class<?> segClass = Class.forName("hellfirepvp.astralsorcery.client.effect.vfx.VFXLightning$Segment");
      segPosField = segClass.getDeclaredField("pos");
      segPosField.setAccessible(true);
      segNextField = segClass.getDeclaredField("next");
      segNextField.setAccessible(true);
      segDepthField = segClass.getDeclaredField("followingDepth");
      segDepthField.setAccessible(true);

      Class<?> fxBaseClass = Class.forName("hellfirepvp.astralsorcery.client.effect.EntityFX");
      ageField = fxBaseClass.getDeclaredField("age");
      ageField.setAccessible(true);
      maxAgeField = fxBaseClass.getDeclaredField("maxAge");
      maxAgeField.setAccessible(true);
    } catch (Throwable ignored) {}
  }

  public static void renderAllBatched(
    Map<EffectTemplate<?>, List<EntityVisualFX>> effects,
    Camera camera,
    Frustum frustum,
    float partialTick
  ) {
    if (effects == null || effects.isEmpty()) return;
    initReflection();

    Minecraft mc = Minecraft.getInstance();
    if (mc == null || mc.level == null) return;

    float distScale = com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings.getAstralVfxDistanceScale();
    float fadeStartDist = 28.0f * distScale;
    float fadeEndDist = 44.0f * distScale;
    float fadeStartSq = fadeStartDist * fadeStartDist;
    float fadeEndSq = fadeEndDist * fadeEndDist;
    float maxBeamDistSq = (128.0f * distScale) * (128.0f * distScale);

    Vec3 camPos = camera.getPosition();
    double camX = camPos.x;
    double camY = camPos.y;
    double camZ = camPos.z;
    float timeSec = (mc.level.getGameTime() + partialTick) * 0.05f;

    MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();
    PoseStack poseStack = new PoseStack();

    Long2FloatOpenHashMap peakBeamAlpha = new Long2FloatOpenHashMap(32);
    peakBeamAlpha.defaultReturnValue(-1.0f);
    for (List<EntityVisualFX> list : effects.values()) {
      if (list == null || list.isEmpty()) continue;
      for (int i = 0, len = list.size(); i < len; i++) {
        EntityVisualFX fx = list.get(i);
        if (!(fx instanceof VFXLightBeam beam) || fx.isRemoved()) continue;
        Vector3 p0 = fx.getInterpolatedPos(partialTick);
        Vector3 p1 = beam.getInterpolatedToPos(partialTick);
        if (p0 == null || p1 == null) continue;
        long key = computeBeamPairKey(p0.getX(), p0.getY(), p0.getZ(), p1.getX(), p1.getY(), p1.getZ());
        float a = Mth.clamp(fx.getAlpha(partialTick) * computeLifetimeFade(fx, partialTick), 0.0f, 1.0f);
        if (a > peakBeamAlpha.get(key)) {
          peakBeamAlpha.put(key, a);
        }
      }
    }
    LongOpenHashSet renderedBeamPairs = new LongOpenHashSet(32);

    RenderSystem.enableDepthTest();
    RenderSystem.enableBlend();
    RenderSystem.defaultBlendFunc();
    RenderSystem.disableCull();
    RenderSystem.depthMask(false);

    for (List<EntityVisualFX> list : effects.values()) {
      if (list == null || list.isEmpty()) continue;
      for (int i = 0, len = list.size(); len > i; i++) {
        EntityVisualFX fx = list.get(i);
        if (fx == null || fx.isRemoved()) continue;

        Vector3 interpPos = fx.getInterpolatedPos(partialTick);
        if (interpPos == null) continue;

        OFFSET_SCRATCH.zero();
        Vector3 off = fx.getRenderOffset(OFFSET_SCRATCH, partialTick);
        double wx = interpPos.getX() + (off != null ? off.getX() : 0.0);
        double wy = interpPos.getY() + (off != null ? off.getY() : 0.0);
        double wz = interpPos.getZ() + (off != null ? off.getZ() : 0.0);

        if (frustum != null) {
          if (fx instanceof VFXLightBeam beam) {
            Vector3 toPos = beam.getInterpolatedToPos(partialTick);
            if (toPos == null) continue;
            AABB beamBox = new AABB(wx, wy, wz, toPos.getX(), toPos.getY(), toPos.getZ()).inflate(0.5);
            if (!frustum.isVisible(beamBox)) continue;
          } else {
            AABB box = fx.getRenderBoundingBox();
            if (box != null && !frustum.isVisible(box)) continue;
          }
        }

        float rx = (float) (wx - camX);
        float ry = (float) (wy - camY);
        float rz = (float) (wz - camZ);
        float distSq = rx * rx + ry * ry + rz * rz;

        float distFade = 1.0f;
        if (fx instanceof VFXFacingParticle) {
          if (distSq >= fadeEndSq) continue;
          if (distSq > fadeStartSq) {
            float t = Mth.clamp((fadeEndSq - distSq) / (fadeEndSq - fadeStartSq), 0.0f, 1.0f);
            distFade = t * t * (3.0f - 2.0f * t);
          }
        } else {
          if (distSq >= maxBeamDistSq) continue;
          float beamFadeStartSq = maxBeamDistSq * 0.65f;
          if (distSq > beamFadeStartSq) {
            float t = Mth.clamp((maxBeamDistSq - distSq) / (maxBeamDistSq - beamFadeStartSq), 0.0f, 1.0f);
            distFade = t * t * (3.0f - 2.0f * t);
          }
        }

        float alphaF = Mth.clamp(fx.getAlpha(partialTick), 0.0f, 1.0f);
        if (!(alphaF > 0.008f)) continue;

        ColorWrapper cw = fx.getColor(partialTick);
        int rgb = (cw != null) ? (cw.getColor() & 0x00FFFFFF) : 0x78B8FF;
        float cwAlpha = (cw != null) ? (cw.getAlpha() / 255.0f) : 1.0f;
        float finalAlpha = Mth.clamp(alphaF * cwAlpha * distFade, 0.0f, 1.0f);
        if (!(finalAlpha > 0.008f)) continue;

        float scale = fx.getScale(partialTick);
        int seedHash = System.identityHashCode(fx);

        if (fx instanceof VFXLightBeam beam) {
          renderVolumetricBeam(poseStack, bufferSource, renderedBeamPairs, peakBeamAlpha, beam, rx, ry, rz, camX, camY, camZ, scale, rgb, cwAlpha * distFade, seedHash, timeSec, partialTick);
        } else if (fx instanceof VFXLightning lightning) {
          VertexConsumer vc = bufferSource.getBuffer(RawGeometry.ASTRAL_VOLUMETRIC);
          renderLightning(vc, lightning, camX, camY, camZ, scale, rgb, finalAlpha, partialTick);
        } else if (fx instanceof VFXColorSphere sphere) {
          VertexConsumer vc = bufferSource.getBuffer(RawGeometry.ASTRAL_VOLUMETRIC);
          renderColorSphere(vc, sphere, rx, ry, rz, scale, rgb, finalAlpha);
        } else if (fx instanceof VFXCube cube) {
          VertexConsumer vc = bufferSource.getBuffer(RawGeometry.ASTRAL_VOLUMETRIC);
          renderCube(vc, cube, rx, ry, rz, scale, rgb, finalAlpha, partialTick);
        } else {
          float roll = (fx instanceof VFXFacingParticle fp) ? extractRoll(fp) : 0.0f;
          int shells = (distSq > 64.0f || 0.38f > scale) ? 1 : 3;
          float effectiveAlpha = finalAlpha * computeLifetimeFade(fx, partialTick);
          renderVolumetricStar(bufferSource, rx, ry, rz, scale, roll, rgb, effectiveAlpha, shells, seedHash, timeSec);
        }
      }
    }

    bufferSource.endBatch(RawGeometry.ASTRAL_VOLUMETRIC);
    RenderSystem.depthMask(true);
    RenderSystem.enableCull();
  }

  private static float extractRoll(VFXFacingParticle fp) {
    try {
      if (rollField == null) {
        rollField = VFXFacingParticle.class.getDeclaredField("roll");
        rollField.setAccessible(true);
      }
      return rollField.getFloat(fp);
    } catch (Throwable t) {
      return 0.0f;
    }
  }

  private static final Matrix4f STAR_MAT = new Matrix4f();
  private static final org.joml.Vector3f STAR_VIEW_DIR = new org.joml.Vector3f();
  private static final MutableStarDictionary REUSABLE_STAR_DICT = new MutableStarDictionary();

  private static final class MutableStarDictionary implements com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.VolumetricDictionary {
    int coreRgb;
    int armRgb;
    float phaseSeed;
    float alphaMult;

    void set(int baseRgb, float phaseSeed, float alphaMult) {
      int clean = baseRgb & 0x00FFFFFF;
      this.armRgb = com.genesiz.hexacreatecore.threedified.shaders.dictionaries.ShaderDictionary.lerpArgb(0xFF000000 | clean, 0xFFFFFFFF, 0.52f) & 0x00FFFFFF;
      this.coreRgb = com.genesiz.hexacreatecore.threedified.shaders.dictionaries.ShaderDictionary.lerpArgb(0xFF000000 | clean, 0xFFFFFFFF, 0.88f) & 0x00FFFFFF;
      this.phaseSeed = phaseSeed;
      this.alphaMult = Mth.clamp(alphaMult, 0.0f, 1.0f);
    }

    @Override
    public int sampleShellArgb(float radialT, float branchT, float normZ, float shellT, float timeSeconds) {
      if (!(alphaMult > 0.005f)) return armRgb;
      float rT = Mth.clamp(radialT, 0.0f, 1.0f);
      float sT = Mth.clamp(shellT, 0.0f, 1.0f);
      float twinkle = 0.88f + 0.12f * Mth.sin(timeSeconds * 3.8f + phaseSeed * Mth.TWO_PI);
      float hotMix = Mth.clamp((1.0f - rT * 0.65f) * (1.0f - sT * 0.75f), 0.0f, 1.0f);
      int rgb = com.genesiz.hexacreatecore.threedified.shaders.dictionaries.ShaderDictionary.lerpArgb(0xFF000000 | armRgb, 0xFF000000 | coreRgb, hotMix) & 0x00FFFFFF;
      float branchFalloff = 1.0f - rT * 0.36f;
      float shellAlpha = (0.01f >= sT)
        ? (238.0f * branchFalloff)
        : (68.0f * (1.0f - sT * 0.55f) * (1.0f - rT * 0.45f));
      int alpha = Mth.clamp(Math.round(shellAlpha * twinkle * alphaMult), 0, 248);
      return (alpha << 24) | rgb;
    }
  }

  private static void renderVolumetricStar(
    MultiBufferSource bufferSource,
    float rx, float ry, float rz,
    float scale, float rollRad, int rgb, float alpha,
    int shells, int seedHash, float timeSec
  ) {
    if (!(alpha > 0.01f)) return;

    float branchLen = Math.max(0.055f, scale * 0.42f) * (0.35f + 0.65f * alpha);
    float baseRad = branchLen * 0.25f;

    float phase = (seedHash & 0xFFFF) / 65535.0f;
    float speedX = ((Integer.rotateRight(seedHash, 4) & 0xFF) / 127.5f - 1.0f) * 1.25f;
    float speedY = ((Integer.rotateRight(seedHash, 12) & 0xFF) / 127.5f - 1.0f) * 1.45f;
    float speedZ = ((Integer.rotateRight(seedHash, 20) & 0xFF) / 127.5f - 1.0f) * 1.15f;
    if (0.35f > Math.abs(speedY)) speedY = (speedY >= 0.0f ? 0.60f : -0.60f);

    STAR_MAT.translation(rx, ry, rz)
      .rotateY(phase * Mth.TWO_PI + timeSec * speedY)
      .rotateX((phase * 3.1f) + timeSec * speedX + rollRad)
      .rotateZ((phase * 5.2f) + timeSec * speedZ);

    float invLen = Mth.invSqrt(Math.max(1.0e-6f, rx * rx + ry * ry + rz * rz));
    STAR_VIEW_DIR.set(-rx * invLen, -ry * invLen, -rz * invLen);
    // Transform world view direction into star-local space via transpose of 3x3 rotation
    float lx = STAR_MAT.m00() * STAR_VIEW_DIR.x + STAR_MAT.m01() * STAR_VIEW_DIR.y + STAR_MAT.m02() * STAR_VIEW_DIR.z;
    float ly = STAR_MAT.m10() * STAR_VIEW_DIR.x + STAR_MAT.m11() * STAR_VIEW_DIR.y + STAR_MAT.m12() * STAR_VIEW_DIR.z;
    float lz = STAR_MAT.m20() * STAR_VIEW_DIR.x + STAR_MAT.m21() * STAR_VIEW_DIR.y + STAR_MAT.m22() * STAR_VIEW_DIR.z;
    STAR_VIEW_DIR.set(lx, ly, lz);

    REUSABLE_STAR_DICT.set(rgb, phase, alpha);
    VertexConsumer vc = bufferSource.getBuffer(RawGeometry.ASTRAL_VOLUMETRIC);
    com.genesiz.hexacreatecore.threedified.volumetrics.renderers.UnifiedVolumetricEngine.emitSixBranchStarVolume(
      vc, STAR_MAT, STAR_VIEW_DIR, 0.0f, 0.0f, 0.0f, branchLen, baseRad, shells, 8, timeSec, REUSABLE_STAR_DICT
    );
  }


  private static void renderColorSphere(
    VertexConsumer vc, VFXColorSphere sphere,
    float rx, float ry, float rz,
    float scale, int rgb, float alpha
  ) {
    int col = (Math.round(165.0f * alpha) << 24) | rgb;
    try {
      if (sphereFacesField != null && sphereFacesField.get(sphere) instanceof List<?> faces && !faces.isEmpty()) {
        for (int i = 0, len = faces.size(); i < len; i++) {
          SphereBuilder.TriangleFace face = (SphereBuilder.TriangleFace) faces.get(i);
          Vector3 v1 = face.getV1(), v2 = face.getV2(), v3 = face.getV3();
          RawGeometry.vertex(vc, IDENTITY, rx + (float) v1.getX() * scale, ry + (float) v1.getY() * scale, rz + (float) v1.getZ() * scale, col);
          RawGeometry.vertex(vc, IDENTITY, rx + (float) v2.getX() * scale, ry + (float) v2.getY() * scale, rz + (float) v2.getZ() * scale, col);
          RawGeometry.vertex(vc, IDENTITY, rx + (float) v3.getX() * scale, ry + (float) v3.getY() * scale, rz + (float) v3.getZ() * scale, col);
          RawGeometry.vertex(vc, IDENTITY, rx + (float) v3.getX() * scale, ry + (float) v3.getY() * scale, rz + (float) v3.getZ() * scale, col);
        }
      }
    } catch (Throwable ignored) {}
  }

  private static void renderCube(
    VertexConsumer vc, VFXCube cube,
    float rx, float ry, float rz,
    float scale, int rgb, float alpha, float partialTick
  ) {
    float half = Math.max(0.03f, scale * 0.5f);
    int a = Math.round(230.0f * alpha);
    int col = (a << 24) | rgb;
    float x0 = rx - half, x1 = rx + half, y0 = ry - half, y1 = ry + half, z0 = rz - half, z1 = rz + half;
    RawGeometry.vertex(vc, IDENTITY, x0, y1, z0, col); RawGeometry.vertex(vc, IDENTITY, x1, y1, z0, col);
    RawGeometry.vertex(vc, IDENTITY, x1, y1, z1, col); RawGeometry.vertex(vc, IDENTITY, x0, y1, z1, col);
    RawGeometry.vertex(vc, IDENTITY, x0, y0, z1, col); RawGeometry.vertex(vc, IDENTITY, x1, y0, z1, col);
    RawGeometry.vertex(vc, IDENTITY, x1, y0, z0, col); RawGeometry.vertex(vc, IDENTITY, x0, y0, z0, col);
    RawGeometry.vertex(vc, IDENTITY, x0, y0, z1, col); RawGeometry.vertex(vc, IDENTITY, x1, y0, z1, col);
    RawGeometry.vertex(vc, IDENTITY, x1, y1, z1, col); RawGeometry.vertex(vc, IDENTITY, x0, y1, z1, col);
    RawGeometry.vertex(vc, IDENTITY, x1, y0, z0, col); RawGeometry.vertex(vc, IDENTITY, x0, y0, z0, col);
    RawGeometry.vertex(vc, IDENTITY, x0, y1, z0, col); RawGeometry.vertex(vc, IDENTITY, x1, y1, z0, col);
  }

  private static void renderLightning(
    VertexConsumer vc, VFXLightning lightning,
    double camX, double camY, double camZ,
    float scale, int rgb, float alpha, float partialTick
  ) {
    try {
      if (lightningRootField == null || segPosField == null || segNextField == null) return;
      Object rootSeg = lightningRootField.get(lightning);
      if (rootSeg == null) return;

      int buildTime = (lightningBuildTimeField != null) ? lightningBuildTimeField.getInt(lightning) : 1;
      float ageF = lightning.getAge() + partialTick;
      float progress = (buildTime <= 0) ? 1.0f : Mth.clamp(ageF / buildTime, 0.0f, 1.0f);

      int col = (Math.round(220.0f * alpha) << 24) | rgb;
      float t = Math.max(0.018f, 0.032f * Math.max(0.4f, scale));
      renderLightningRecursive(vc, rootSeg, camX, camY, camZ, progress, 0, t, col);
    } catch (Throwable ignored) {}
  }

  @SuppressWarnings("unchecked")
  private static void renderLightningRecursive(
    VertexConsumer vc, Object seg, double camX, double camY, double camZ,
    float progress, int depth, float t, int col
  ) throws Exception {
    Vector3 p0 = (Vector3) segPosField.get(seg);
    List<Object> children = (List<Object>) segNextField.get(seg);
    if (p0 == null || children == null || children.isEmpty()) return;

    int remDepth = (segDepthField != null) ? segDepthField.getInt(seg) : 1;
    float total = depth + remDepth;
    if (total > 0.0f && (depth / total) > progress) return;

    float x0 = (float) (p0.getX() - camX), y0 = (float) (p0.getY() - camY), z0 = (float) (p0.getZ() - camZ);
    for (int i = 0, len = children.size(); i < len; i++) {
      Object child = children.get(i);
      Vector3 p1 = (Vector3) segPosField.get(child);
      if (p1 == null) continue;
      float x1 = (float) (p1.getX() - camX), y1 = (float) (p1.getY() - camY), z1 = (float) (p1.getZ() - camZ);
      RawGeometry.vertex(vc, IDENTITY, x0, y0 - t, z0, col); RawGeometry.vertex(vc, IDENTITY, x0, y0 + t, z0, col);
      RawGeometry.vertex(vc, IDENTITY, x1, y1 + t, z1, col); RawGeometry.vertex(vc, IDENTITY, x1, y1 - t, z1, col);
      renderLightningRecursive(vc, child, camX, camY, camZ, progress, depth + 1, t * 0.94f, col);
    }
  }

  private static float computeLifetimeFade(EntityVisualFX fx, float partialTick) {
    try {
      if (ageField != null && maxAgeField != null) {
        int maxAge = maxAgeField.getInt(fx);
        if (maxAge > 0) {
          float ageF = Math.max(0.0f, ageField.getInt(fx) + partialTick);
          float lifeT = Mth.clamp(ageF / maxAge, 0.0f, 1.0f);
          float inRaw = Mth.clamp(lifeT / 0.25f, 0.0f, 1.0f);
          float fadeIn = inRaw * inRaw * (3.0f - 2.0f * inRaw);
          float outRaw = Mth.clamp((1.0f - lifeT) / 0.35f, 0.0f, 1.0f);
          float fadeOut = outRaw * outRaw * (3.0f - 2.0f * outRaw);
          return fadeIn * fadeOut;
        }
      }
    } catch (Throwable ignored) {}
    return 1.0f;
  }

  private static long computeBeamPairKey(double x0, double y0, double z0, double x1, double y1, double z1) {
    long hA = (((long) Math.round(x0 * 4.0)) * 73856093L)
            ^ (((long) Math.round(y0 * 4.0)) * 19349663L)
            ^ (((long) Math.round(z0 * 4.0)) * 83492791L);
    long hB = (((long) Math.round(x1 * 4.0)) * 73856093L)
            ^ (((long) Math.round(y1 * 4.0)) * 19349663L)
            ^ (((long) Math.round(z1 * 4.0)) * 83492791L);
    long lo = Math.min(hA, hB);
    long hi = Math.max(hA, hB);
    return (lo * 0x9E3779B97F4A7C15L) + hi;
  }

  private static int resolveConstellationBeamRgb(double wx, double wy, double wz, int fallbackRgb) {
    Minecraft mc = Minecraft.getInstance();
    if (mc == null || mc.level == null) return fallbackRgb;

    long gameTime = mc.level.getGameTime();
    if (gameTime != cachedBeamRgbTick) {
      cachedBeamRgbTick = gameTime;
      BEAM_RGB_CACHE.clear();
      BEAM_RGB_CACHE.defaultReturnValue(Integer.MIN_VALUE);
    }

    int bx = Mth.floor(wx);
    int by = Mth.floor(wy);
    int bz = Mth.floor(wz);
    long cacheKey = BlockPos.asLong(bx, by, bz);
    int cached = BEAM_RGB_CACHE.get(cacheKey);
    if (cached != Integer.MIN_VALUE) {
      return cached;
    }

    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    for (int dy = -2; dy <= 1; dy++) {
      for (int dz = -8; dz <= 8; dz++) {
        for (int dx = -8; dx <= 8; dx++) {
          cursor.set(bx + dx, by + dy, bz + dz);
          if (mc.level.getBlockEntity(cursor) instanceof hellfirepvp.astralsorcery.common.tile.TileAttunementAltar altar) {
            var optCst = altar.getTileData().getActiveConstellation();
            if (optCst.isPresent()) {
              ColorWrapper cstCol = optCst.get().getConstellationColor();
              if (cstCol != null) {
                int resolved = cstCol.getColor() & 0x00FFFFFF;
                BEAM_RGB_CACHE.put(cacheKey, resolved);
                return resolved;
              }
            }
          }
        }
      }
    }
    BEAM_RGB_CACHE.put(cacheKey, fallbackRgb);
    return fallbackRgb;
  }

  private static void renderVolumetricBeam(
    PoseStack ps, MultiBufferSource bufferSource,
    LongOpenHashSet renderedBeamPairs, Long2FloatOpenHashMap peakBeamAlpha,
    VFXLightBeam beam, float x0, float y0, float z0,
    double camX, double camY, double camZ,
    float scale, int rgb, float colorAndDistMult, int seedHash, float timeSec, float partialTick
  ) {
    Vector3 toPos = beam.getInterpolatedToPos(partialTick);
    if (toPos == null) return;

    double wx0 = x0 + camX;
    double wy0 = y0 + camY;
    double wz0 = z0 + camZ;
    long pairKey = computeBeamPairKey(wx0, wy0, wz0, toPos.getX(), toPos.getY(), toPos.getZ());
    if (!renderedBeamPairs.add(pairKey)) return;

    float peak = peakBeamAlpha.get(pairKey);
    float rawBeamAlpha = (peak >= 0.0f) ? peak : (beam.getAlpha(partialTick) * computeLifetimeFade(beam, partialTick));
    float effectiveAlpha = Mth.clamp(rawBeamAlpha * colorAndDistMult, 0.0f, 1.0f);
    if (effectiveAlpha <= 0.005f) return;

    int beamRgb = resolveConstellationBeamRgb(wx0, wy0, wz0, rgb);

    float x1 = (float) (toPos.getX() - camX);
    float y1 = (float) (toPos.getY() - camY);
    float z1 = (float) (toPos.getZ() - camZ);

    float rad = 0.08f * Math.max(0.25f, scale);
    try {
      if (beamFromSizeField != null) {
        rad = (float) (beamFromSizeField.getDouble(beam) * 0.25 * Math.max(0.25f, scale));
      }
    } catch (Throwable ignored) {}

    rad *= (0.45f + 0.55f * effectiveAlpha);
    float phase = (seedHash & 0xFFFF) / 65535.0f;

    float dx = x1 - x0;
    float dy = y1 - y0;
    float dz = z1 - z0;
    if (dy > 1.2f && (dx * dx + dz * dz) < 0.35f) {
      float pillarHalfW = Math.max(0.24f, rad * 2.5f);
      var pillarDict = new LumenLightPillarDictionary(beamRgb, false, effectiveAlpha, phase, 1.75f);
      VolumetricHook.bind(pillarDict)
        .renderType(RawGeometry.ASTRAL_VOLUMETRIC)
        .at(x0, y0, z0)
        .autoFlush(false)
        .renderLightPillar(ps, bufferSource, pillarHalfW, dy, 4, 8, timeSec);
      return;
    }

    var rayDict = new ConstellationRayVolumetricDictionary(beamRgb, phase, effectiveAlpha);
    VolumetricHook.bind(rayDict)
      .renderType(RawGeometry.ASTRAL_VOLUMETRIC)
      .autoFlush(false)
      .renderConstellationRay(ps, bufferSource, x0, y0, z0, x1, y1, z1, Math.max(0.025f, rad), 3, 6, timeSec);
  }
}

