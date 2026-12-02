package com.genesiz.hexacreatecore.astral_sorcery;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.shaders.dictionaries.ShaderDictionary;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

public final class LumenSolarCubeRenderer {

  private static final ResourceLocation SOLAR_PLASMA_TEX =
    ResourceLocation.fromNamespaceAndPath("hexacreatecore", "dynamic/solar_plasma_fbm_v3");
  private static final int FULLBRIGHT = 15728880;
  private static boolean plasmaTextureReady = false;

  private LumenSolarCubeRenderer() {}

  private static void ensureSolarPlasmaTexture() {
    if (plasmaTextureReady) return;
    plasmaTextureReady = true;

    int size = 64;
    NativeImage img = new NativeImage(size, size, false);
    for (int y = 0; y < size; y++) {
      float ny = (float) y / size;
      for (int x = 0; x < size; x++) {
        float nx = (float) x / size;

        // 1) 3-Octave Tileable fBm (cohesive, flowing solar plasma)
        float fbm = 0.56f * tileableSmoothNoise(nx, ny, 4)
        + 0.29f * tileableSmoothNoise(nx + 0.31f, ny + 0.17f, 8)
        + 0.15f * tileableSmoothNoise(nx + 0.73f, ny + 0.59f, 16);

        // 2) Fine Tileable Worley Granulation (subtle convection texture without big white spots)
        float cells = tileableWorleyCells(nx, ny, 8);

        float plasma = Mth.clamp(fbm * 0.74f + cells * 0.26f, 0.0f, 1.0f);
        // Gentle tone curve so highlights blend naturally into the base color
        plasma = Mth.clamp(0.24f + plasma * 0.68f, 0.0f, 1.0f);
        plasma = plasma * plasma * (3.0f - 2.0f * plasma);

        int lum = Mth.clamp(Math.round(plasma * 255.0f), 45, 255);
        int alpha = Mth.clamp(Math.round(45.0f + plasma * 155.0f), 35, 205);
        int abgr = (alpha << 24) | (lum << 16) | (lum << 8) | lum;
        img.setPixelRGBA(x, y, abgr);
      }
    }
    Minecraft.getInstance().getTextureManager().register(SOLAR_PLASMA_TEX, new DynamicTexture(img));
  }

  private static float tileableSmoothNoise(float u, float v, int period) {
    float x = u * period;
    float y = v * period;
    int ix0 = Mth.floor(x) % period;
    int iy0 = Mth.floor(y) % period;
    int ix1 = (ix0 + 1) % period;
    int iy1 = (iy0 + 1) % period;

    float fx = x - Mth.floor(x);
    float fy = y - Mth.floor(y);
    float sx = fx * fx * (3.0f - 2.0f * fx);
    float sy = fy * fy * (3.0f - 2.0f * fy);

    float n00 = hash2D(ix0, iy0, period);
    float n10 = hash2D(ix1, iy0, period);
    float n01 = hash2D(ix0, iy1, period);
    float n11 = hash2D(ix1, iy1, period);

    return Mth.lerp(sy, Mth.lerp(sx, n00, n10), Mth.lerp(sx, n01, n11));
  }

  private static float tileableWorleyCells(float u, float v, int grid) {
    float x = u * grid;
    float y = v * grid;
    int gx = Mth.floor(x);
    int gy = Mth.floor(y);
    float minDist = 2.0f;

    for (int dy = -1; dy <= 1; dy++) {
      for (int dx = -1; dx <= 1; dx++) {
        int cx = gx + dx;
        int cy = gy + dy;
        int wx = ((cx % grid) + grid) % grid;
        int wy = ((cy % grid) + grid) % grid;
        float px = cx + 0.15f + 0.70f * hash2D(wx, wy, 101);
        float py = cy + 0.15f + 0.70f * hash2D(wx, wy, 211);
        float d = Mth.sqrt((px - x) * (px - x) + (py - y) * (py - y));
        if (d < minDist) minDist = d;
      }
    }
    return Mth.clamp(1.0f - minDist * 1.15f, 0.0f, 1.0f);
  }

  private static float hash2D(int x, int y, int salt) {
    int h = x * 374761393 + y * 668265263 + salt * 1442695041;
    h = (h ^ (h >>> 13)) * 1274126177;
    return ((h ^ (h >>> 16)) & 0x00FFFFFF) / (float) 0x01000000;
  }
  public static void render(
    PoseStack ps,
    MultiBufferSource bufferSource,
    float coreHalf,
    float coronaThickness,
    int tier,
    int baseRgb,
    float timeSeconds
  ) {
    ensureSolarPlasmaTexture();
    Matrix4f m = ps.last().pose();

    int cleanRgb = baseRgb & 0x00FFFFFF;
    int flareRgb;
    int basePhotosphereRgb;
    int sunspotRgb;

    if (tier == 1) {
      basePhotosphereRgb = ShaderDictionary.lerpArgb(0xFF000000 | cleanRgb, 0xFFB06636, 0.45f) & 0x00FFFFFF;
      flareRgb = ShaderDictionary.lerpArgb(0xFF000000 | cleanRgb, 0xFFFFF4E0, 0.56f) & 0x00FFFFFF;
      sunspotRgb = ShaderDictionary.lerpArgb(0xFF000000 | basePhotosphereRgb, 0xFF4A220E, 0.32f) & 0x00FFFFFF;
    } else if (tier == 4) {
      int rainbow = Mth.hsvToRgb((timeSeconds * 0.22f) % 1.0f, 0.90f, 1.0f) & 0x00FFFFFF;
      basePhotosphereRgb = rainbow;
      flareRgb = ShaderDictionary.lerpArgb(0xFF000000 | rainbow, 0xFFFFFFFF, 0.52f) & 0x00FFFFFF;
      sunspotRgb = Mth.hsvToRgb(((timeSeconds * 0.22f) + 0.28f) % 1.0f, 0.92f, 0.82f) & 0x00FFFFFF;
    } else {
      // Keep the lumen's true hue vibrant and dominant across the photosphere
      basePhotosphereRgb = ShaderDictionary.lerpArgb(0xFF000000 | cleanRgb, 0xFFFFFFFF, 0.14f) & 0x00FFFFFF;
      flareRgb = ShaderDictionary.lerpArgb(0xFF000000 | cleanRgb, 0xFFFFFFFF, 0.54f) & 0x00FFFFFF;
      sunspotRgb = ShaderDictionary.lerpArgb(0xFF000000 | cleanRgb, 0xFF1E1035, 0.24f) & 0x00FFFFFF;
    }

    // MASK 1: Vibrant Base Photosphere Cube (writes depth cleanly)
    RenderSystem.enableDepthTest();
    RenderSystem.enableCull();
    RenderSystem.depthMask(true);
    RenderSystem.disableBlend();

    VertexConsumer solidVc = bufferSource.getBuffer(RawGeometry.DIALOGUE_SOLID);
    emitColoredCube(solidVc, m, coreHalf,
      ShaderDictionary.lerpArgb(0xFF000000 | basePhotosphereRgb, 0xFFFFFFFF, 0.12f) & 0x00FFFFFF,
      basePhotosphereRgb, 255);
    if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
      bs.endBatch(RawGeometry.DIALOGUE_SOLID);
    }

    // MASK 2 & 3: Subtle Convection Shading & Soft Luminous Solar Flares
    RenderSystem.enableBlend();
    RenderSystem.defaultBlendFunc();
    RenderSystem.depthMask(false);

    VertexConsumer plasmaVc = bufferSource.getBuffer(RenderType.text(SOLAR_PLASMA_TEX));
    float warpX = Mth.sin(timeSeconds * 1.15f) * 0.08f;
    float warpY = Mth.cos(timeSeconds * 0.95f) * 0.08f;
    float u1 = ((timeSeconds * 0.052f + warpX) % 1.0f + 1.0f) % 1.0f;
    float v1 = ((timeSeconds * 0.036f + warpY) % 1.0f + 1.0f) % 1.0f;
    float u2 = ((-timeSeconds * 0.044f - warpY) % 1.0f + 1.0f) % 1.0f;
    float v2 = ((timeSeconds * 0.058f - warpX) % 1.0f + 1.0f) % 1.0f;

    int gentleShadeTint = (88 << 24) | sunspotRgb;
    int softFlareTint = (125 << 24) | flareRgb;
    emitTexturedPlasmaCube(plasmaVc, m, coreHalf + 0.002f, u1, v1, 1.15f, gentleShadeTint);
    emitTexturedPlasmaCube(plasmaVc, m, coreHalf + 0.004f, u2, v2, 0.95f, softFlareTint);

    if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
      bs.endBatch(RenderType.text(SOLAR_PLASMA_TEX));
    }

    // Saturated Outer Volumetric Corona Shell matching the Lumen color
    VertexConsumer coronaVc = bufferSource.getBuffer(RawGeometry.DIALOGUE_SOLID);
    emitColoredCube(coronaVc, m, coreHalf + coronaThickness * 0.45f, flareRgb, basePhotosphereRgb, 42);
    if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
      bs.endBatch(RawGeometry.DIALOGUE_SOLID);
    }
  }

  private static void emitColoredCube(VertexConsumer vc, Matrix4f m, float h, int topRgb, int sideRgb, int alpha) {
    int aBits = (alpha & 0xFF) << 24;
    int cTop = aBits | (topRgb & 0x00FFFFFF);
    int cSide = aBits | (sideRgb & 0x00FFFFFF);
    int cBot = aBits | (ShaderDictionary.lerpArgb(0xFF000000 | sideRgb, 0xFF200E06, 0.14f) & 0x00FFFFFF);

    RawGeometry.vertex(vc, m, -h,  h,  h, cTop);  RawGeometry.vertex(vc, m,  h,  h,  h, cTop);
    RawGeometry.vertex(vc, m,  h,  h, -h, cTop);  RawGeometry.vertex(vc, m, -h,  h, -h, cTop);
    RawGeometry.vertex(vc, m, -h, -h, -h, cBot);  RawGeometry.vertex(vc, m,  h, -h, -h, cBot);
    RawGeometry.vertex(vc, m,  h, -h,  h, cBot);  RawGeometry.vertex(vc, m, -h, -h,  h, cBot);
    RawGeometry.vertex(vc, m, -h, -h,  h, cSide); RawGeometry.vertex(vc, m,  h, -h,  h, cSide);
    RawGeometry.vertex(vc, m,  h,  h,  h, cSide); RawGeometry.vertex(vc, m, -h,  h,  h, cSide);
    RawGeometry.vertex(vc, m,  h, -h, -h, cSide); RawGeometry.vertex(vc, m, -h, -h, -h, cSide);
    RawGeometry.vertex(vc, m, -h,  h, -h, cSide); RawGeometry.vertex(vc, m,  h,  h, -h, cSide);
    RawGeometry.vertex(vc, m,  h, -h,  h, cSide); RawGeometry.vertex(vc, m,  h, -h, -h, cSide);
    RawGeometry.vertex(vc, m,  h,  h, -h, cSide); RawGeometry.vertex(vc, m,  h,  h,  h, cSide);
    RawGeometry.vertex(vc, m, -h, -h, -h, cSide); RawGeometry.vertex(vc, m, -h, -h,  h, cSide);
    RawGeometry.vertex(vc, m, -h,  h,  h, cSide); RawGeometry.vertex(vc, m, -h,  h, -h, cSide);
  }

  private static void emitTexturedPlasmaCube(
    VertexConsumer vc, Matrix4f m, float h, float uOff, float vOff, float uvScale, int argb
  ) {
    float u0 = uOff, u1 = uOff + uvScale;
    float v0 = vOff, v1 = vOff + uvScale;

    RawGeometry.texturedVertex(vc, m, -h,  h,  h, u0, v1, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m,  h,  h,  h, u1, v1, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m,  h,  h, -h, u1, v0, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m, -h,  h, -h, u0, v0, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m, -h, -h, -h, u0, v1, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m,  h, -h, -h, u1, v1, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m,  h, -h,  h, u1, v0, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m, -h, -h,  h, u0, v0, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m, -h, -h,  h, u0, v1, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m,  h, -h,  h, u1, v1, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m,  h,  h,  h, u1, v0, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m, -h,  h,  h, u0, v0, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m,  h, -h, -h, u0, v1, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m, -h, -h, -h, u1, v1, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m, -h,  h, -h, u1, v0, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m,  h,  h, -h, u0, v0, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m,  h, -h,  h, u0, v1, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m,  h, -h, -h, u1, v1, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m,  h,  h, -h, u1, v0, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m,  h,  h,  h, u0, v0, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m, -h, -h, -h, u0, v1, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m, -h, -h,  h, u1, v1, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m, -h,  h,  h, u1, v0, argb, FULLBRIGHT);
    RawGeometry.texturedVertex(vc, m, -h,  h, -h, u0, v0, argb, FULLBRIGHT);
  }
}

