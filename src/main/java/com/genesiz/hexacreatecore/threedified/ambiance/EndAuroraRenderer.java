package com.genesiz.hexacreatecore.threedified.ambiance;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

public final class EndAuroraRenderer {

  private static final float AURORA_BASE_Y = 400.0f;
  private static final float AURORA_HEIGHT = 140.0f;
  private static final float CORE_BAND_HEIGHT = 36.0f;
  private static final int SEGMENTS = 112;

  private EndAuroraRenderer() {}

  public static void render(VertexConsumer consumer, Matrix4f poseMat, Camera camera, float timeTicks) {
    Vec3 camPos = camera.getPosition();
    float baseY = AURORA_BASE_Y - (float) camPos.y;
    float midY = baseY + CORE_BAND_HEIGHT;
    float topY = baseY + AURORA_HEIGHT;

    float depthFar = Minecraft.getInstance().gameRenderer.getDepthFar();
    float skyProjectionRadius = Math.max(120.0f, depthFar * 0.88f);

    float t = timeTicks * 0.012f;

    // 3 massive, 8x+ wider volumetric aurora ribbons sweeping across the entire End sky dome
    renderVolumetricRibbon(
      consumer, poseMat, skyProjectionRadius,
      baseY, midY, topY,
      1050.0f, 260.0f, 52.0f,
      t, 0.0f, 135
    );
    renderVolumetricRibbon(
      consumer, poseMat, skyProjectionRadius,
      baseY + 18.0f, midY + 24.0f, topY + 32.0f,
      1650.0f, 380.0f, 74.0f,
      -t * 0.78f, 2.09f, 115
    );
    renderVolumetricRibbon(
      consumer, poseMat, skyProjectionRadius,
      baseY + 36.0f, midY + 46.0f, topY + 60.0f,
      2300.0f, 490.0f, 92.0f,
      t * 0.62f, 4.18f, 95
    );
  }

  /**
   * Renders a thick 3D volumetric aurora ribbon composed of 3 nested shells
   * (outer glow halo, mid translucent volume, bright inner core) + volumetric base cap
   * for genuine 3D depth and parallax.
   */
  private static void renderVolumetricRibbon(
    VertexConsumer consumer, Matrix4f mat, float skyProjectionRadius,
    float baseY, float midY, float topY,
    float centerRadius, float waveAmp, float radialHalfThickness,
    float time, float phaseOffset,
    int peakCoreAlpha
  ) {
    // Shell 1: Wide outer volumetric aura (front & back walls)
    renderCurtainShell(
      consumer, mat, skyProjectionRadius,
      baseY - 10.0f, midY, topY + 24.0f,
      centerRadius - radialHalfThickness, waveAmp,
      time, phaseOffset,
      Math.round(peakCoreAlpha * 0.34f), false
    );
    renderCurtainShell(
      consumer, mat, skyProjectionRadius,
      baseY - 10.0f, midY, topY + 24.0f,
      centerRadius + radialHalfThickness, waveAmp,
      time, phaseOffset,
      Math.round(peakCoreAlpha * 0.34f), false
    );

    // Shell 2: Mid volumetric plasma body (front & back walls)
    float midThickness = radialHalfThickness * 0.48f;
    renderCurtainShell(
      consumer, mat, skyProjectionRadius,
      baseY - 4.0f, midY, topY + 10.0f,
      centerRadius - midThickness, waveAmp * 1.02f,
      time * 1.04f, phaseOffset + 0.03f,
      Math.round(peakCoreAlpha * 0.58f), false
    );
    renderCurtainShell(
      consumer, mat, skyProjectionRadius,
      baseY - 4.0f, midY, topY + 10.0f,
      centerRadius + midThickness, waveAmp * 1.02f,
      time * 1.04f, phaseOffset + 0.03f,
      Math.round(peakCoreAlpha * 0.58f), false
    );

    // Shell 3: Incandescent inner core filament + volumetric bottom ribbon cap
    renderCurtainShell(
      consumer, mat, skyProjectionRadius,
      baseY, midY, topY,
      centerRadius, waveAmp * 1.04f,
      time * 1.08f, phaseOffset + 0.06f,
      peakCoreAlpha, true
    );
    renderVolumetricBaseCap(
      consumer, mat, skyProjectionRadius,
      baseY,
      centerRadius - midThickness, centerRadius + midThickness,
      waveAmp, time, phaseOffset,
      Math.round(peakCoreAlpha * 0.48f)
    );
  }

  private static void renderCurtainShell(
    VertexConsumer consumer, Matrix4f mat, float skyProjectionRadius,
    float baseY, float midY, float topY,
    float baseRadius, float waveAmp,
    float time, float phaseOffset,
    int peakAlpha, boolean coreBright
  ) {
    float step = Mth.TWO_PI / SEGMENTS;

    float prevAngle = phaseOffset;
    float prevR = evalRadius(baseRadius, waveAmp, prevAngle, time);
    float prevX = Mth.cos(prevAngle) * prevR;
    float prevZ = Mth.sin(prevAngle) * prevR;
    float prevWaveY = evalHeightOffset(prevAngle, time);
    float prevRay = evalRayIntensity(prevAngle, time);
    int prevColor = evalAuroraColor(prevAngle, time, coreBright);

    for (int i = 1; i <= SEGMENTS; i++) {
      float angle = phaseOffset + i * step;
      float r = evalRadius(baseRadius, waveAmp, angle, time);
      float x = Mth.cos(angle) * r;
      float z = Mth.sin(angle) * r;
      float waveY = evalHeightOffset(angle, time);
      float ray = evalRayIntensity(angle, time);
      int color = evalAuroraColor(angle, time, coreBright);

      int rA = (prevColor >> 16) & 0xFF;
      int gA = (prevColor >> 8) & 0xFF;
      int bA = prevColor & 0xFF;

      int rB = (color >> 16) & 0xFF;
      int gB = (color >> 8) & 0xFF;
      int bB = color & 0xFF;

      int midAlphaA = Math.round(peakAlpha * prevRay);
      int midAlphaB = Math.round(peakAlpha * ray);
      int botAlphaA = Math.round(midAlphaA * 0.18f);
      int botAlphaB = Math.round(midAlphaB * 0.18f);

      float yBotA = baseY + prevWaveY;
      float yBotB = baseY + waveY;
      float yMidA = midY + prevWaveY * 1.15f;
      float yMidB = midY + waveY * 1.15f;
      float yTopA = topY + prevWaveY * 1.35f;
      float yTopB = topY + waveY * 1.35f;

      // Lower glowing fringe
      pushSkyVertex(consumer, mat, skyProjectionRadius, prevX, yMidA, prevZ, rA, gA, bA, midAlphaA);
      pushSkyVertex(consumer, mat, skyProjectionRadius, x,     yMidB, z,     rB, gB, bB, midAlphaB);
      pushSkyVertex(consumer, mat, skyProjectionRadius, x,     yBotB, z,     rB, gB, bB, botAlphaB);
      pushSkyVertex(consumer, mat, skyProjectionRadius, prevX, yBotA, prevZ, rA, gA, bA, botAlphaA);

      // Tall upper curtain fading smoothly to 0 alpha
      int topRA = Math.min(255, rA + 40);
      int topGA = Math.max(0, gA - 20);
      int topBA = Math.min(255, bA + 50);

      int topRB = Math.min(255, rB + 40);
      int topGB = Math.max(0, gB - 20);
      int topBB = Math.min(255, bB + 50);

      pushSkyVertex(consumer, mat, skyProjectionRadius, prevX, yTopA, prevZ, topRA, topGA, topBA, 0);
      pushSkyVertex(consumer, mat, skyProjectionRadius, x,     yTopB, z,     topRB, topGB, topBB, 0);
      pushSkyVertex(consumer, mat, skyProjectionRadius, x,     yMidB, z,     rB, gB, bB, midAlphaB);
      pushSkyVertex(consumer, mat, skyProjectionRadius, prevX, yMidA, prevZ, rA, gA, bA, midAlphaA);

      prevX = x;
      prevZ = z;
      prevWaveY = waveY;
      prevRay = ray;
      prevColor = color;
    }
  }

  /**
   * Renders the glowing horizontal underside of the volumetric ribbon so looking straight up
   * reveals full 3D ribbon width rather than an infinitely thin edge.
   */
  private static void renderVolumetricBaseCap(
    VertexConsumer consumer, Matrix4f mat, float skyProjectionRadius,
    float baseY,
    float innerRadius, float outerRadius,
    float waveAmp, float time, float phaseOffset,
    int peakAlpha
  ) {
    float step = Mth.TWO_PI / SEGMENTS;

    float prevAngle = phaseOffset;
    float prevInR = evalRadius(innerRadius, waveAmp, prevAngle, time);
    float prevOutR = evalRadius(outerRadius, waveAmp, prevAngle, time);
    float prevCos = Mth.cos(prevAngle);
    float prevSin = Mth.sin(prevAngle);
    float prevWaveY = evalHeightOffset(prevAngle, time);
    float prevRay = evalRayIntensity(prevAngle, time);
    int prevColor = evalAuroraColor(prevAngle, time, true);

    for (int i = 1; i <= SEGMENTS; i++) {
      float angle = phaseOffset + i * step;
      float inR = evalRadius(innerRadius, waveAmp, angle, time);
      float outR = evalRadius(outerRadius, waveAmp, angle, time);
      float cos = Mth.cos(angle);
      float sin = Mth.sin(angle);
      float waveY = evalHeightOffset(angle, time);
      float ray = evalRayIntensity(angle, time);
      int color = evalAuroraColor(angle, time, true);

      int rA = (prevColor >> 16) & 0xFF;
      int gA = (prevColor >> 8) & 0xFF;
      int bA = prevColor & 0xFF;

      int rB = (color >> 16) & 0xFF;
      int gB = (color >> 8) & 0xFF;
      int bB = color & 0xFF;

      int aA = Math.round(peakAlpha * prevRay);
      int aB = Math.round(peakAlpha * ray);

      float yA = baseY + prevWaveY;
      float yB = baseY + waveY;

      pushSkyVertex(consumer, mat, skyProjectionRadius, prevCos * outR, yA, prevSin * outR, rA, gA, bA, aA);
      pushSkyVertex(consumer, mat, skyProjectionRadius, cos * outR,     yB, sin * outR,     rB, gB, bB, aB);
      pushSkyVertex(consumer, mat, skyProjectionRadius, cos * inR,      yB, sin * inR,      rB, gB, bB, aB);
      pushSkyVertex(consumer, mat, skyProjectionRadius, prevCos * inR,  yA, prevSin * inR,  rA, gA, bA, aA);

      prevInR = inR;
      prevOutR = outR;
      prevCos = cos;
      prevSin = sin;
      prevWaveY = waveY;
      prevRay = ray;
      prevColor = color;
    }
  }

  /**
   * Projects huge world-space sky coordinates (1000m-2500m away at Y=400) onto the camera's
   * safe far-clip shell along the exact view ray so massive structures render with true 3D perspective
   * and zero far-plane clipping on any render distance.
   */
  private static void pushSkyVertex(
    VertexConsumer consumer, Matrix4f mat, float maxDist,
    float x, float y, float z,
    int r, int g, int b, int a
  ) {
    float distSq = x * x + y * y + z * z;
    float maxDistSq = maxDist * maxDist;
    if (distSq > maxDistSq) {
      float scale = maxDist * Mth.invSqrt(distSq);
      x *= scale;
      y *= scale;
      z *= scale;
    }
    RawGeometry.vertex(consumer, mat, x, y, z, r, g, b, a);
  }

  private static float evalRadius(float baseRadius, float amp, float angle, float time) {
    float fold1 = Mth.sin(angle * 3.0f + time * 0.85f) * amp;
    float fold2 = Mth.cos(angle * 7.0f - time * 1.25f) * (amp * 0.42f);
    return baseRadius + fold1 + fold2;
  }

  private static float evalHeightOffset(float angle, float time) {
    return Mth.sin(angle * 4.0f - time * 1.05f) * 22.0f
    + Mth.cos(angle * 9.0f + time * 1.60f) * 9.0f;
  }

  private static float evalRayIntensity(float angle, float time) {
    float pillar = 0.55f + 0.45f * Mth.sin(angle * 22.0f + time * 2.2f);
    float envelope = 0.55f + 0.45f * Mth.cos(angle * 2.0f - time * 0.45f);
    return Mth.clamp(pillar * envelope, 0.10f, 1.0f);
  }

  private static int evalAuroraColor(float angle, float time, boolean coreBright) {
    float wave = 0.5f + 0.5f * Mth.sin(angle * 2.0f + time * 0.65f);
    int r, g, b;
    if (wave < 0.5f) {
      float t = wave * 2.0f;
      r = Math.round(Mth.lerp(t, 0x38, 0x4D));
      g = Math.round(Mth.lerp(t, 0xFF, 0xA6));
      b = Math.round(Mth.lerp(t, 0xCC, 0xFF));
    } else {
      float t = (wave - 0.5f) * 2.0f;
      r = Math.round(Mth.lerp(t, 0x4D, 0xC8));
      g = Math.round(Mth.lerp(t, 0xA6, 0x5C));
      b = Math.round(Mth.lerp(t, 0xFF, 0xFF));
    }
    if (coreBright) {
      r = Math.min(255, r + 35);
      g = Math.min(255, g + 35);
      b = Math.min(255, b + 35);
    }
    return (r << 16) | (g << 8) | b;
  }
}
