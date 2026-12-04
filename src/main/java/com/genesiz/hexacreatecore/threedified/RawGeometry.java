/*
 * THIS PART OF THE CODE IS MEANT FOR DEVELOPERS
 * */
package com.genesiz.hexacreatecore.threedified;

import com.genesiz.hexacreatecore.decorators.annotations.Overload;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix4f;

import java.util.Collections;
import java.util.List;

public class RawGeometry {
  private RawGeometry() {}

  public static final RenderType DIALOGUE_SOLID = RenderType.create(
    "dialogue_solid",
    DefaultVertexFormat.POSITION_COLOR,
    VertexFormat.Mode.QUADS,
    65536,
    false,
    true,
    RenderType.CompositeState.builder()
      .setShaderState(RenderStateShard.POSITION_COLOR_SHADER)
      .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
      .setCullState(RenderStateShard.NO_CULL)
      .createCompositeState(false)
  );

  public static final RenderType AMBIANCE_VOLUMETRIC = RenderType.create(
    "ambiance_volumetric",
    DefaultVertexFormat.POSITION_COLOR,
    VertexFormat.Mode.QUADS,
    262144,
    false,
    false,
    RenderType.CompositeState.builder()
      .setShaderState(RenderStateShard.POSITION_COLOR_SHADER)
      .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
      .setWriteMaskState(RenderStateShard.COLOR_WRITE)
      .setCullState(RenderStateShard.NO_CULL)
      .createCompositeState(false)
  );

  public static final RenderType SKY_CONSTELLATION = RenderType.create(
    "sky_constellation",
    DefaultVertexFormat.POSITION_COLOR,
    VertexFormat.Mode.QUADS,
    262144,
    false,
    false,
    RenderType.CompositeState.builder()
      .setShaderState(RenderStateShard.POSITION_COLOR_SHADER)
      .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
      .setDepthTestState(RenderStateShard.NO_DEPTH_TEST)
      .setWriteMaskState(RenderStateShard.COLOR_WRITE)
      .setCullState(RenderStateShard.NO_CULL)
      .createCompositeState(false)
  );

  public static final RenderType ASTRAL_VOLUMETRIC = RenderType.create(
    "astral_volumetric",
    DefaultVertexFormat.POSITION_COLOR,
    VertexFormat.Mode.QUADS,
    262144,
    false,
    false,
    RenderType.CompositeState.builder()
      .setShaderState(RenderStateShard.POSITION_COLOR_SHADER)
      .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
      .setDepthTestState(RenderStateShard.LEQUAL_DEPTH_TEST)
      .setWriteMaskState(RenderStateShard.COLOR_WRITE)
      .setCullState(RenderStateShard.NO_CULL)
      .createCompositeState(false)
  );

  public static final RenderType ASTRAL_SOLID = RenderType.create(
    "astral_solid",
    DefaultVertexFormat.POSITION_COLOR,
    VertexFormat.Mode.QUADS,
    131072,
    false,
    false,
    RenderType.CompositeState.builder()
      .setShaderState(RenderStateShard.POSITION_COLOR_SHADER)
      .setDepthTestState(RenderStateShard.LEQUAL_DEPTH_TEST)
      .setWriteMaskState(RenderStateShard.COLOR_DEPTH_WRITE)
      .setCullState(RenderStateShard.CULL)
    .createCompositeState(false)
  );

  public static final RenderType AMBIANCE_WATER = RenderType.entityTranslucent(
    TextureAtlas.LOCATION_BLOCKS
  );

  public static final RenderType AMBIANCE_VOLUMETRIC_FLUID = RenderType.create(
    "ambiance_volumetric_fluid",
    DefaultVertexFormat.NEW_ENTITY,
    VertexFormat.Mode.QUADS,
    262144,
    false,
    false,
    RenderType.CompositeState.builder()
    .setShaderState(RenderStateShard.RENDERTYPE_ENTITY_TRANSLUCENT_SHADER)
    .setTextureState(new RenderStateShard.TextureStateShard(TextureAtlas.LOCATION_BLOCKS, false, false))
    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
    .setLightmapState(RenderStateShard.LIGHTMAP)
    .setOverlayState(RenderStateShard.OVERLAY)
    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
    .setCullState(RenderStateShard.NO_CULL)
    .createCompositeState(false)
  );


  public static void drawRectangle(VertexConsumer consumer, Matrix4f matrix, float width, float height, int hexColor) {
    float halfW = width * 0.5f;
    float halfH = height * 0.5f;
    int a = (hexColor >>> 24) & 0xFF;
    int r = (hexColor >> 16) & 0xFF;
    int g = (hexColor >> 8) & 0xFF;
    int b = hexColor & 0xFF;

    consumer.addVertex(matrix,  halfW,  halfH, 0.0f).setColor(r, g, b, a);
    consumer.addVertex(matrix, -halfW,  halfH, 0.0f).setColor(r, g, b, a);
    consumer.addVertex(matrix, -halfW, -halfH, 0.0f).setColor(r, g, b, a);
    consumer.addVertex(matrix,  halfW, -halfH, 0.0f).setColor(r, g, b, a);
  }

  public static void drawPrism(VertexConsumer consumer, Matrix4f matrix, float width, float height, float depth, int hexColor) {
    drawOffsetPrism(consumer, matrix, 0.0f, 0.0f, 0.0f, width * 0.5f, height * 0.5f, depth * 0.5f, hexColor);
  }

  private static void drawOffsetPrism(
    VertexConsumer c, Matrix4f m,
    float cx, float cy, float cz,
    float hW, float hH, float hD,
    int hexColor
  ) {
    int a = (hexColor >>> 24) & 0xFF;
    int r = (hexColor >> 16) & 0xFF;
    int g = (hexColor >> 8) & 0xFF;
    int b = hexColor & 0xFF;

    float x0 = cx - hW, x1 = cx + hW;
    float y0 = cy - hH, y1 = cy + hH;
    float z0 = cz - hD, z1 = cz + hD;

    // Pre-transform all 8 corners once instead of 24 matrix multiplies
    float m00 = m.m00(), m01 = m.m01(), m02 = m.m02();
    float m10 = m.m10(), m11 = m.m11(), m12 = m.m12();
    float m20 = m.m20(), m21 = m.m21(), m22 = m.m22();
    float m30 = m.m30(), m31 = m.m31(), m32 = m.m32();

    float x0m00 = x0 * m00 + m30, x1m00 = x1 * m00 + m30;
    float x0m01 = x0 * m01 + m31, x1m01 = x1 * m01 + m31;
    float x0m02 = x0 * m02 + m32, x1m02 = x1 * m02 + m32;

    float y0m10 = y0 * m10, y1m10 = y1 * m10;
    float y0m11 = y0 * m11, y1m11 = y1 * m11;
    float y0m12 = y0 * m12, y1m12 = y1 * m12;

    float z0m20 = z0 * m20, z1m20 = z1 * m20;
    float z0m21 = z0 * m21, z1m21 = z1 * m21;
    float z0m22 = z0 * m22, z1m22 = z1 * m22;

    float p000x = x0m00 + y0m10 + z0m20, p000y = x0m01 + y0m11 + z0m21, p000z = x0m02 + y0m12 + z0m22;
    float p100x = x1m00 + y0m10 + z0m20, p100y = x1m01 + y0m11 + z0m21, p100z = x1m02 + y0m12 + z0m22;
    float p010x = x0m00 + y1m10 + z0m20, p010y = x0m01 + y1m11 + z0m21, p010z = x0m02 + y1m12 + z0m22;
    float p110x = x1m00 + y1m10 + z0m20, p110y = x1m01 + y1m11 + z0m21, p110z = x1m02 + y1m12 + z0m22;
    float p001x = x0m00 + y0m10 + z1m20, p001y = x0m01 + y0m11 + z1m21, p001z = x0m02 + y0m12 + z1m22;
    float p101x = x1m00 + y0m10 + z1m20, p101y = x1m01 + y0m11 + z1m21, p101z = x1m02 + y0m12 + z1m22;
    float p011x = x0m00 + y1m10 + z1m20, p011y = x0m01 + y1m11 + z1m21, p011z = x0m02 + y1m12 + z1m22;
    float p111x = x1m00 + y1m10 + z1m20, p111y = x1m01 + y1m11 + z1m21, p111z = x1m02 + y1m12 + z1m22;

    c.addVertex(p111x, p111y, p111z).setColor(r, g, b, a);
    c.addVertex(p011x, p011y, p011z).setColor(r, g, b, a);
    c.addVertex(p001x, p001y, p001z).setColor(r, g, b, a);
    c.addVertex(p101x, p101y, p101z).setColor(r, g, b, a);

    c.addVertex(p100x, p100y, p100z).setColor(r, g, b, a);
    c.addVertex(p000x, p000y, p000z).setColor(r, g, b, a);
    c.addVertex(p010x, p010y, p010z).setColor(r, g, b, a);
    c.addVertex(p110x, p110y, p110z).setColor(r, g, b, a);

    c.addVertex(p110x, p110y, p110z).setColor(r, g, b, a);
    c.addVertex(p010x, p010y, p010z).setColor(r, g, b, a);
    c.addVertex(p011x, p011y, p011z).setColor(r, g, b, a);
    c.addVertex(p111x, p111y, p111z).setColor(r, g, b, a);

    c.addVertex(p101x, p101y, p101z).setColor(r, g, b, a);
    c.addVertex(p001x, p001y, p001z).setColor(r, g, b, a);
    c.addVertex(p000x, p000y, p000z).setColor(r, g, b, a);
    c.addVertex(p100x, p100y, p100z).setColor(r, g, b, a);

    c.addVertex(p110x, p110y, p110z).setColor(r, g, b, a);
    c.addVertex(p111x, p111y, p111z).setColor(r, g, b, a);
    c.addVertex(p101x, p101y, p101z).setColor(r, g, b, a);
    c.addVertex(p100x, p100y, p100z).setColor(r, g, b, a);

    c.addVertex(p011x, p011y, p011z).setColor(r, g, b, a);
    c.addVertex(p010x, p010y, p010z).setColor(r, g, b, a);
    c.addVertex(p000x, p000y, p000z).setColor(r, g, b, a);
    c.addVertex(p001x, p001y, p001z).setColor(r, g, b, a);
  }
  public static void drawBorderedPanel(
    PoseStack poseStack,
    VertexConsumer consumer,
    float width,
    float height,
    float borderThickness,
    float borderDepth,
    int bgColor,
    int borderColor
  ) {
    Matrix4f mat = poseStack.last().pose();
    drawRectangle(consumer, mat, width, height, bgColor);
    if (borderThickness <= 0.0f || ((borderColor >>> 24) & 0xFF) == 0) return;

    float halfW = width * 0.5f;
    float halfH = height * 0.5f;
    float halfBorder = borderThickness * 0.5f;
    float halfHorizSpan = halfW + borderThickness;
    float halfDepth = borderDepth * 0.5f;

    drawOffsetPrism(consumer, mat, 0.0f, -(halfH + halfBorder), 0.0f, halfHorizSpan, halfBorder, halfDepth, borderColor);
    drawOffsetPrism(consumer, mat, 0.0f,  (halfH + halfBorder), 0.0f, halfHorizSpan, halfBorder, halfDepth, borderColor);
    drawOffsetPrism(consumer, mat, -(halfW + halfBorder), 0.0f, 0.0f, halfBorder, halfH, halfDepth, borderColor);
    drawOffsetPrism(consumer, mat,  (halfW + halfBorder), 0.0f, 0.0f, halfBorder, halfH, halfDepth, borderColor);
  }

  public static void drawDialogueNode(
    PoseStack poseStack,
    MultiBufferSource bufferSource,
    Font font,
    float localX,
    float localY,
    float localZ,
    float width,
    float height,
    float borderThickness,
    float borderDepth,
    int bgColor,
    int borderColor,
    List<FormattedCharSequence> lines,
    boolean centerText
  ) {
    poseStack.pushPose();
    if (localX != 0.0f || localY != 0.0f || localZ != 0.0f) {
      poseStack.translate(localX, localY, localZ);
    }

    VertexConsumer consumer = bufferSource.getBuffer(DIALOGUE_SOLID);
    drawBorderedPanel(poseStack, consumer, width, height, borderThickness, borderDepth, bgColor, borderColor);

    if (lines != null && !lines.isEmpty()) {
      poseStack.translate(0.0f, 0.0f, 0.5f);
      float textStartY = -(height * 0.5f) + 6.0f;
      Matrix4f textMatrix = poseStack.last().pose();

      for (int i = 0; i < lines.size(); i++) {
        FormattedCharSequence line = lines.get(i);
        float textStartX = centerText
          ? -(font.width(line) * 0.5f)
          : -(width * 0.5f) + 8.0f;

        font.drawInBatch(
          line,
          textStartX,
          textStartY + (i * font.lineHeight),
          0xFFFFFF,
          false,
          textMatrix,
          bufferSource,
          Font.DisplayMode.NORMAL,
          0,
          15728880
        );
      }
    }

    poseStack.popPose();
  }

  @Overload
  public static void drawDialogueNode(
    PoseStack poseStack,
    MultiBufferSource bufferSource,
    Font font,
    float localX,
    float localY,
    float localZ,
    float width,
    float height,
    float borderThickness,
    float borderDepth,
    int bgColor,
    int borderColor,
    DialoguePlaybackState playback,
    boolean typewriter,
    boolean centerText
  ) {
    List<FormattedCharSequence> linesToDraw = typewriter
      ? playback.getVisibleLines()
      : playback.getFullLines();

    drawDialogueNode(
      poseStack,
      bufferSource,
      font,
      localX,
      localY,
      localZ,
      width,
      height,
      borderThickness,
      borderDepth,
      bgColor,
      borderColor,
      linesToDraw,
      centerText
    );
  }

  public static void drawProgressBar(
    PoseStack poseStack,
    MultiBufferSource bufferSource,
    float x, float y, float z,
    float width, float height,
    float borderWidth,
    int bgColor, int borderColor, int progressColor,
    float progressRatio
  ) {
    Font font = Minecraft.getInstance().font;
    drawDialogueNode(
      poseStack, bufferSource, font,
      x, y, z, width, height, borderWidth, 0.0f,
      bgColor, borderColor, Collections.emptyList(), false
    );
    float padding = borderWidth + 2.0f;
    float innerW = width - (padding * 2.0f);
    float innerH = height - (padding * 2.0f);

    float activeBarW = innerW * Math.max(0.0f, Math.min(1.0f, progressRatio));
    if (activeBarW <= 0.0f) return;

    float startX = x - (innerW * 0.5f) + (activeBarW * 0.5f);
    drawDialogueNode(
      poseStack, bufferSource, font,
      startX, y, z + 0.5f, activeBarW, innerH, 0.0f, 0.0f,
      progressColor, 0, Collections.emptyList(), false
    );
  }

  public static void drawArcaneNodePrism(
    PoseStack poseStack,
    MultiBufferSource bufferSource,
    float x, float y, float z,
    float size,
    int color
  ) {
    VertexConsumer buffer = bufferSource.getBuffer(RenderType.gui());
    float half = size * 0.5f;
    drawOffsetPrism(buffer, poseStack.last().pose(), x, y, z, half, half, half, color);
  }

  public static void vertex(VertexConsumer c, Matrix4f m, float x, float y, float z, int argb) {
    c.addVertex(m, x, y, z).setColor(
      (argb >> 16) & 0xFF,
      (argb >> 8) & 0xFF,
      argb & 0xFF,
      (argb >>> 24) & 0xFF
    );
  }

  public static void vertex(VertexConsumer c, Matrix4f m, float x, float y, float z, int r, int g, int b, int a) {
    c.addVertex(m, x, y, z).setColor(r, g, b, a);
  }

  public static void texturedVertex(
    VertexConsumer vc,
    Matrix4f m,
    float x, float y, float z,
    float u, float v,
    int argb,
    int light
  ) {
    vc.addVertex(m, x, y, z)
      .setColor((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF, (argb >>> 24) & 0xFF)
      .setUv(u, v)
      .setOverlay(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY)
      .setLight(light)
      .setNormal(0.0f, 1.0f, 0.0f);
  }

  public static void emitFlatWaterQuad(
    VertexConsumer vc, Matrix4f m,
    float x0, float z0, float x1, float z1,
    float y, float u0, float v0, float u1, float v1,
    int argb, int light
  ) {
    int a = (argb >>> 24) & 0xFF;
    int r = (argb >> 16) & 0xFF;
    int g = (argb >> 8) & 0xFF;
    int b = argb & 0xFF;

    float ym0 = y * m.m10() + m.m30();
    float ym1 = y * m.m11() + m.m31();
    float ym2 = y * m.m12() + m.m32();

    float x0m0 = x0 * m.m00() + ym0, x1m0 = x1 * m.m00() + ym0;
    float x0m1 = x0 * m.m01() + ym1, x1m1 = x1 * m.m01() + ym1;
    float x0m2 = x0 * m.m02() + ym2, x1m2 = x1 * m.m02() + ym2;

    float z0m0 = z0 * m.m20(), z1m0 = z1 * m.m20();
    float z0m1 = z0 * m.m21(), z1m1 = z1 * m.m21();
    float z0m2 = z0 * m.m22(), z1m2 = z1 * m.m22();

    int overlay = net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY;
    vc.addVertex(x1m0 + z1m0, x1m1 + z1m1, x1m2 + z1m2).setColor(r, g, b, a).setUv(u1, v1).setOverlay(overlay).setLight(light).setNormal(0.0f, 1.0f, 0.0f);
    vc.addVertex(x0m0 + z1m0, x0m1 + z1m1, x0m2 + z1m2).setColor(r, g, b, a).setUv(u0, v1).setOverlay(overlay).setLight(light).setNormal(0.0f, 1.0f, 0.0f);
    vc.addVertex(x0m0 + z0m0, x0m1 + z0m1, x0m2 + z0m2).setColor(r, g, b, a).setUv(u0, v0).setOverlay(overlay).setLight(light).setNormal(0.0f, 1.0f, 0.0f);
    vc.addVertex(x1m0 + z0m0, x1m1 + z0m1, x1m2 + z0m2).setColor(r, g, b, a).setUv(u1, v0).setOverlay(overlay).setLight(light).setNormal(0.0f, 1.0f, 0.0f);
  }

  public static void emitWaterQuad(
    VertexConsumer vc, Matrix4f m,
    float x0, float z0, float x1, float z1,
    float y00, float y10, float y01, float y11,
    int c00, int c10, int c01, int c11,
    float u0, float v0, float u1, float v1,
    int light
  ) {
    float m00 = m.m00(), m01 = m.m01(), m02 = m.m02();
    float m10 = m.m10(), m11 = m.m11(), m12 = m.m12();
    float m20 = m.m20(), m21 = m.m21(), m22 = m.m22();
    float m30 = m.m30(), m31 = m.m31(), m32 = m.m32();

    float x0m0 = x0 * m00 + m30, x1m0 = x1 * m00 + m30;
    float x0m1 = x0 * m01 + m31, x1m1 = x1 * m01 + m31;
    float x0m2 = x0 * m02 + m32, x1m2 = x1 * m02 + m32;

    float z0m0 = z0 * m20, z1m0 = z1 * m20;
    float z0m1 = z0 * m21, z1m1 = z1 * m21;
    float z0m2 = z0 * m22, z1m2 = z1 * m22;

    int overlay = net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY;
    vc.addVertex(x1m0 + y11 * m10 + z1m0, x1m1 + y11 * m11 + z1m1, x1m2 + y11 * m12 + z1m2)
      .setColor((c11 >> 16) & 0xFF, (c11 >> 8) & 0xFF, c11 & 0xFF, (c11 >>> 24) & 0xFF).setUv(u1, v1).setOverlay(overlay).setLight(light).setNormal(0.0f, 1.0f, 0.0f);
    vc.addVertex(x0m0 + y01 * m10 + z1m0, x0m1 + y01 * m11 + z1m1, x0m2 + y01 * m12 + z1m2)
      .setColor((c01 >> 16) & 0xFF, (c01 >> 8) & 0xFF, c01 & 0xFF, (c01 >>> 24) & 0xFF).setUv(u0, v1).setOverlay(overlay).setLight(light).setNormal(0.0f, 1.0f, 0.0f);
    vc.addVertex(x0m0 + y00 * m10 + z0m0, x0m1 + y00 * m11 + z0m1, x0m2 + y00 * m12 + z0m2)
      .setColor((c00 >> 16) & 0xFF, (c00 >> 8) & 0xFF, c00 & 0xFF, (c00 >>> 24) & 0xFF).setUv(u0, v0).setOverlay(overlay).setLight(light).setNormal(0.0f, 1.0f, 0.0f);
    vc.addVertex(x1m0 + y10 * m10 + z0m0, x1m1 + y10 * m11 + z0m1, x1m2 + y10 * m12 + z0m2)
      .setColor((c10 >> 16) & 0xFF, (c10 >> 8) & 0xFF, c10 & 0xFF, (c10 >>> 24) & 0xFF).setUv(u1, v0).setOverlay(overlay).setLight(light).setNormal(0.0f, 1.0f, 0.0f);
  }

}
