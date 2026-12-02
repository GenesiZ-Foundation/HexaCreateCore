/*
 * THIS PART OF THE CODE IS MEANT FOR DEVELOPERS
 * */
package com.genesiz.hexacreatecore.threedified.volumetrics.hooks;

import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.VolumetricDictionary;
import com.genesiz.hexacreatecore.threedified.volumetrics.renderers.UnifiedVolumetricEngine;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;

/* FULL BREAKDOWN:
 *
 * -> Fluent builder hook for rendering multi-shell 3D volumetric envelopes via UnifiedVolumetricEngine
 *
 * [.bind()] is self explanatory
 * [.at()/.coreSize()/.eventHorizon()/.autoFlush()/.spherical()] fluent configuration setters
 * [.render()/.renderCoreOnly()/.renderHorizonOnly()] renders box or spherical volumetric shells
 * [.renderCrown()] renders a rift crown volumetric envelope
 * [.renderOilFire()] renders a layered oil-fire flame volume
 *
 * */
public final class VolumetricHook {

  private final  VolumetricDictionary  dictionary;
  private        float                 centerX = 0.0f;
  private        float                 centerY = 0.0f;
  private        float                 centerZ = 0.0f;
  private        float                 coreHalfW = 0.32f;
  private        float                 coreHalfH = 0.32f;
  private        float                 coreHalfD = 0.14f;
  private        float                 horizonThickness = 0.11f;
  private        int                   shellCount = 4;
  private        boolean               autoFlush = true;
  private        boolean               spherical = false;

  private VolumetricHook(VolumetricDictionary dictionary) {
    this.dictionary = dictionary;
  }

  public static VolumetricHook bind(VolumetricDictionary dictionary) {
    return new VolumetricHook(dictionary);
  }

  public VolumetricHook at(float x, float y, float z) {
    this.centerX = x;
    this.centerY = y;
    this.centerZ = z;
    return this;
  }

  public VolumetricHook coreSize(float halfW, float halfH, float halfD) {
    this.coreHalfW = halfW;
    this.coreHalfH = halfH;
    this.coreHalfD = halfD;
    return this;
  }

  public VolumetricHook eventHorizon(float thickness, int shellCount) {
    this.horizonThickness = thickness;
    this.shellCount = shellCount;
    return this;
  }

  public VolumetricHook autoFlush(boolean autoFlush) {
    this.autoFlush = autoFlush;
    return this;
  }

  public VolumetricHook spherical(boolean spherical) {
    this.spherical = spherical;
    return this;
  }

  public void render(PoseStack poseStack, MultiBufferSource bufferSource, float timeSeconds) {
    UnifiedVolumetricEngine.renderBoxVolume(
      poseStack, bufferSource,
      centerX, centerY, centerZ,
      coreHalfW, coreHalfH, coreHalfD,
      horizonThickness, shellCount,
      timeSeconds, dictionary, spherical
    );
  }

  public void renderCoreOnly(PoseStack poseStack, MultiBufferSource bufferSource, float timeSeconds) {
    UnifiedVolumetricEngine.renderBoxCoreOnly(
      poseStack, bufferSource,
      centerX, centerY, centerZ,
      coreHalfW, coreHalfH, coreHalfD,
      timeSeconds, dictionary, spherical
    );
  }

  public void renderHorizonOnly(PoseStack poseStack, MultiBufferSource bufferSource, float timeSeconds) {
    UnifiedVolumetricEngine.renderBoxHorizonOnly(
      poseStack, bufferSource,
      centerX, centerY, centerZ,
      coreHalfW, coreHalfH, coreHalfD,
      horizonThickness, shellCount,
      timeSeconds, dictionary, spherical
    );
  }

  public void renderCrown(
    PoseStack poseStack, MultiBufferSource bufferSource,
    float wallThickness, float crownDepth, int slices, float timeSeconds
  ) {
    UnifiedVolumetricEngine.renderRiftCrownVolume(
      poseStack, bufferSource,
      centerX, centerY, centerZ,
      coreHalfW, coreHalfH,
      wallThickness, crownDepth, slices,
      timeSeconds, dictionary, autoFlush
    );
  }

  public void renderOilFire(
    PoseStack poseStack, MultiBufferSource bufferSource,
    float radius, float flameHeight, int radialRings, float timeSeconds
  ) {
    UnifiedVolumetricEngine.renderOilFireVolume(
      poseStack, bufferSource,
      centerX, centerY, centerZ,
      radius, flameHeight, radialRings,
      timeSeconds, dictionary, autoFlush
    );
  }

  public void renderGeyserPillar(
    PoseStack poseStack, MultiBufferSource bufferSource,
    float baseRadius, float pillarHeight,
    int radialSegments, int heightSlices,
    float timeSeconds
  ) {
    UnifiedVolumetricEngine.renderGeyserPillarVolume(
      poseStack, bufferSource,
      centerX, centerY, centerZ,
      baseRadius, pillarHeight,
      radialSegments, heightSlices,
      timeSeconds, dictionary, autoFlush
    );
  }

  public void renderAuroraCurtain(
    PoseStack poseStack, MultiBufferSource bufferSource,
    float ribbonSpan, float curtainHeight,
    float radialHalfThickness, float waveAmp,
    float yawRadians, float seedPhase,
    int radialSegments, int shellCount,
    float maxProjectionDist, float timeSeconds
  ) {
    UnifiedVolumetricEngine.renderAuroraCurtainVolume(
      poseStack, bufferSource,
      centerX, centerY, centerZ,
      ribbonSpan, curtainHeight,
      radialHalfThickness, waveAmp,
      yawRadians, seedPhase,
      radialSegments, shellCount,
      maxProjectionDist, timeSeconds, dictionary, autoFlush
    );
  }

  public void renderCachedGroundVolume(
    PoseStack poseStack, MultiBufferSource bufferSource,
    double camX, double camY, double camZ,
    GroundCellCache.CachedCell cell,
    float maxCamDist, float timeSeconds
  ) {
    UnifiedVolumetricEngine.renderCachedGroundVolume(
      poseStack, bufferSource,
      camX, camY, camZ,
      cell, maxCamDist,
      timeSeconds, autoFlush
    );
  }

  public void renderSolarCube(
    PoseStack poseStack, MultiBufferSource bufferSource,
    float coreHalf, float coronaThickness, int coronaShells,
    float timeSeconds
  ) {
    UnifiedVolumetricEngine.renderSolarCubeVolume(
      poseStack, bufferSource,
      centerX, centerY, centerZ,
      coreHalf, coronaThickness, coronaShells,
      timeSeconds, dictionary, autoFlush
    );
  }

  public void renderLightPillar(
    PoseStack poseStack, MultiBufferSource bufferSource,
    float halfWidth, float pillarHeight,
    int shellCount, int heightSlices,
    float timeSeconds
  ) {
    UnifiedVolumetricEngine.renderLightPillarVolume(
      poseStack, bufferSource,
      centerX, centerY, centerZ,
      halfWidth, pillarHeight,
      shellCount, heightSlices,
      timeSeconds, dictionary, autoFlush
    );
  }

  private int maxStars = -1;

  public VolumetricHook maxStars(int maxStars) {
    this.maxStars = maxStars;
    return this;
  }

  public void renderSpiralGalaxy(
    PoseStack poseStack, MultiBufferSource bufferSource,
    float radiusX, float radiusZ, float diskThickness,
    int angularSegments, int radialRings, int shellCount,
    float timeSeconds
  ) {
    UnifiedVolumetricEngine.renderSpiralGalaxyVolume(
      poseStack, bufferSource,
      centerX, centerY, centerZ,
      radiusX, radiusZ, diskThickness,
      angularSegments, radialRings, shellCount,
      maxStars, timeSeconds, dictionary, autoFlush
    );
  }

  public void renderSixBranchStar(
    PoseStack poseStack, MultiBufferSource bufferSource,
    float branchLength, float baseRadius, int shellCount,
    float timeSeconds
  ) {
    UnifiedVolumetricEngine.renderSixBranchStarVolume(
      poseStack, bufferSource,
      centerX, centerY, centerZ,
      branchLength, baseRadius, shellCount,
      timeSeconds, dictionary, autoFlush
    );
  }

  public void renderConstellationRay(
    PoseStack poseStack, MultiBufferSource bufferSource,
    float x0, float y0, float z0,
    float x1, float y1, float z1,
    float radius, int shellCount, int lengthSlices,
    float timeSeconds
  ) {
    UnifiedVolumetricEngine.renderConstellationRayVolume(
      poseStack, bufferSource,
      x0, y0, z0, x1, y1, z1,
      radius, shellCount, lengthSlices,
      timeSeconds, dictionary, autoFlush
    );
  }


}

