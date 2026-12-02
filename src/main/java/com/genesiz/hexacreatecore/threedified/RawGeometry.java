/*
 * THIS PART OF THE CODE IS MEANT FOR DEVELOPERS
 * */
package com.genesiz.hexacreatecore.threedified;

import com.genesiz.hexacreatecore.decorators.annotations.Overload;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

import org.joml.Matrix4f;

/* FULL BREAKDOWN:
 *
 * -> Core low-level geometry & UI box rendering primitives (quads, 3D prisms, bordered panels, progress bars)
 *
 * [.drawRectangle()] is self explanatory
 * [.drawPrism()] draws a 6-sided 3D box centered at the origin
 * [.drawBorderedPanel()] draws a background rectangle framed by 4 extruded 3D border prisms
 * [.drawDialogueNode()] draws a bordered panel plus optional centered/left-aligned lines or DialoguePlaybackState
 * [.drawProgressBar()] is self explanatory
 * [.drawArcaneNodePrism()] draws a flat-colored 3D cube marker using RenderType.gui()
 * [.vertex()] pushes a single colored vertex to a VertexConsumer
 *
 * */
public class RawGeometry {
  private RawGeometry() {} // Prevent instantiation
  public static final  RenderType  DIALOGUE_SOLID = RenderType.create(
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
    65536,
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
    65536,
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
    65536,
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
    65536,
    false,
    false,
    RenderType.CompositeState.builder()
    .setShaderState(RenderStateShard.POSITION_COLOR_SHADER)
    .setDepthTestState(RenderStateShard.LEQUAL_DEPTH_TEST)
    .setWriteMaskState(RenderStateShard.COLOR_DEPTH_WRITE)
    .setCullState(RenderStateShard.CULL)
    .createCompositeState(false)
  );


  public static void drawRectangle(VertexConsumer consumer, Matrix4f matrix, float width, float height, int hexColor) {
    float halfW = width / 2.0f;
    float halfH = height / 2.0f;

    int a = (hexColor >> 24) & 0xFF;
    int r = (hexColor >> 16) & 0xFF;
    int g = (hexColor >> 8) & 0xFF;
    int b = hexColor & 0xFF;

    // Counter-clockwise quad mapping
    vertex(consumer, matrix,  halfW,  halfH, 0.0f, r, g, b, a);
    vertex(consumer, matrix, -halfW,  halfH, 0.0f, r, g, b, a);
    vertex(consumer, matrix, -halfW, -halfH, 0.0f, r, g, b, a);
    vertex(consumer, matrix,  halfW, -halfH, 0.0f, r, g, b, a);
  }

  public static void drawPrism(VertexConsumer consumer, Matrix4f matrix, float width, float height, float depth, int hexColor) {
    float hW = width / 2.0f;
    float hH = height / 2.0f;
    float hD = depth / 2.0f;

    int a = (hexColor >> 24) & 0xFF;
    int r = (hexColor >> 16) & 0xFF;
    int g = (hexColor >> 8) & 0xFF;
    int b = hexColor & 0xFF;

    // Front Face
    vertex(consumer, matrix,  hW,  hH,  hD, r, g, b, a);
    vertex(consumer, matrix, -hW,  hH,  hD, r, g, b, a);
    vertex(consumer, matrix, -hW, -hH,  hD, r, g, b, a);
    vertex(consumer, matrix,  hW, -hH,  hD, r, g, b, a);

    // Back Face
    vertex(consumer, matrix,  hW, -hH, -hD, r, g, b, a);
    vertex(consumer, matrix, -hW, -hH, -hD, r, g, b, a);
    vertex(consumer, matrix, -hW,  hH, -hD, r, g, b, a);
    vertex(consumer, matrix,  hW,  hH, -hD, r, g, b, a);

    // Top Face
    vertex(consumer, matrix,  hW,  hH, -hD, r, g, b, a);
    vertex(consumer, matrix, -hW,  hH, -hD, r, g, b, a);
    vertex(consumer, matrix, -hW,  hH,  hD, r, g, b, a);
    vertex(consumer, matrix,  hW,  hH,  hD, r, g, b, a);

    // Bottom Face
    vertex(consumer, matrix,  hW, -hH,  hD, r, g, b, a);
    vertex(consumer, matrix, -hW, -hH,  hD, r, g, b, a);
    vertex(consumer, matrix, -hW, -hH, -hD, r, g, b, a);
    vertex(consumer, matrix,  hW, -hH, -hD, r, g, b, a);

    // Right Face
    vertex(consumer, matrix,  hW,  hH, -hD, r, g, b, a);
    vertex(consumer, matrix,  hW,  hH,  hD, r, g, b, a);
    vertex(consumer, matrix,  hW, -hH,  hD, r, g, b, a);
    vertex(consumer, matrix,  hW, -hH, -hD, r, g, b, a);

    // Left Face
    vertex(consumer, matrix, -hW,  hH,  hD, r, g, b, a);
    vertex(consumer, matrix, -hW,  hH, -hD, r, g, b, a);
    vertex(consumer, matrix, -hW, -hH, -hD, r, g, b, a);
    vertex(consumer, matrix, -hW, -hH,  hD, r, g, b, a);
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
    drawRectangle(consumer, poseStack.last().pose(), width, height, bgColor);

    float halfW = width * 0.5f;
    float halfH = height * 0.5f;
    float halfBorder = borderThickness * 0.5f;
    float horizSpan = width + (borderThickness * 2.0f);

    poseStack.pushPose();
    poseStack.translate(0.0f, -(halfH + halfBorder), 0.0f);
    drawPrism(consumer, poseStack.last().pose(), horizSpan, borderThickness, borderDepth, borderColor);
    poseStack.popPose();

    poseStack.pushPose();
    poseStack.translate(0.0f, (halfH + halfBorder), 0.0f);
    drawPrism(consumer, poseStack.last().pose(), horizSpan, borderThickness, borderDepth, borderColor);
    poseStack.popPose();

    poseStack.pushPose();
    poseStack.translate(-(halfW + halfBorder), 0.0f, 0.0f);
    drawPrism(consumer, poseStack.last().pose(), borderThickness, height, borderDepth, borderColor);
    poseStack.popPose();

    poseStack.pushPose();
    poseStack.translate((halfW + halfBorder), 0.0f, 0.0f);
    drawPrism(consumer, poseStack.last().pose(), borderThickness, height, borderDepth, borderColor);
    poseStack.popPose();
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
    // Different here
    List<FormattedCharSequence> lines,
    boolean centerText
  ) {
    poseStack.pushPose();
    poseStack.translate(localX, localY, localZ);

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
    // Different here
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
    com.mojang.blaze3d.vertex.PoseStack poseStack,
    net.minecraft.client.renderer.MultiBufferSource bufferSource,
    float x, float y, float z,
    float width, float height,
    float borderWidth,
    int bgColor, int borderColor, int progressColor,
    float progressRatio
  ) {
    drawDialogueNode(
      poseStack, bufferSource, net.minecraft.client.Minecraft.getInstance().font,
      x, y, z, width, height, borderWidth, 0.0f,
      bgColor, borderColor, java.util.Collections.emptyList(), false
    );
    //Compute inner boundary coordinates for progress tracking strip
    float padding = borderWidth + 2.0f;
    float innerW = width - (padding * 2.0f);
    float innerH = height - (padding * 2.0f);

    float activeBarW = innerW * Math.max(0.0f, Math.min(1.0f, progressRatio));
    if (activeBarW <= 0.0f) return;

    float startX = x - (innerW * 0.5f) + (activeBarW * 0.5f);

    drawDialogueNode(
      poseStack, bufferSource, net.minecraft.client.Minecraft.getInstance().font,
      startX, y, z + 0.5f, activeBarW, innerH, 0.0f, 0.0f,
      progressColor, 0, java.util.Collections.emptyList(), false
    );
  }

    public static void drawArcaneNodePrism(
      com.mojang.blaze3d.vertex.PoseStack poseStack,
      net.minecraft.client.renderer.MultiBufferSource bufferSource,
      float x, float y, float z,
      float size,
      int color
  ) {
    // Use a clean, non-textured GUI or flat color layout to bypass atlas sheets entirely
    VertexConsumer buffer = bufferSource.getBuffer(net.minecraft.client.renderer.RenderType.gui());
    org.joml.Matrix4f matrix = poseStack.last().pose();

    int a = (color >> 24) & 0xFF;
    int r = (color >> 16) & 0xFF;
    int g = (color >> 8) & 0xFF;
    int b = color & 0xFF;

    float rS = size * 0.5f;

    // Front Face
    buffer.addVertex(matrix, x - rS, y - rS, z + rS).setColor(r, g, b, a);
    buffer.addVertex(matrix, x + rS, y - rS, z + rS).setColor(r, g, b, a);
    buffer.addVertex(matrix, x + rS, y + rS, z + rS).setColor(r, g, b, a);
    buffer.addVertex(matrix, x - rS, y + rS, z + rS).setColor(r, g, b, a);

    // Back Face
    buffer.addVertex(matrix, x - rS, y - rS, z - rS).setColor(r, g, b, a);
    buffer.addVertex(matrix, x - rS, y + rS, z - rS).setColor(r, g, b, a);
    buffer.addVertex(matrix, x + rS, y + rS, z - rS).setColor(r, g, b, a);
    buffer.addVertex(matrix, x + rS, y - rS, z - rS).setColor(r, g, b, a);

    // Top Face
    buffer.addVertex(matrix, x - rS, y + rS, z - rS).setColor(r, g, b, a);
    buffer.addVertex(matrix, x - rS, y + rS, z + rS).setColor(r, g, b, a);
    buffer.addVertex(matrix, x + rS, y + rS, z + rS).setColor(r, g, b, a);
    buffer.addVertex(matrix, x + rS, y + rS, z - rS).setColor(r, g, b, a);

    // Bottom Face
    buffer.addVertex(matrix, x - rS, y - rS, z - rS).setColor(r, g, b, a);
    buffer.addVertex(matrix, x + rS, y - rS, z - rS).setColor(r, g, b, a);
    buffer.addVertex(matrix, x + rS, y - rS, z + rS).setColor(r, g, b, a);
    buffer.addVertex(matrix, x - rS, y - rS, z + rS).setColor(r, g, b, a);

    // Right Face
    buffer.addVertex(matrix, x + rS, y - rS, z - rS).setColor(r, g, b, a);
    buffer.addVertex(matrix, x + rS, y + rS, z - rS).setColor(r, g, b, a);
    buffer.addVertex(matrix, x + rS, y + rS, z + rS).setColor(r, g, b, a);
    buffer.addVertex(matrix, x + rS, y - rS, z + rS).setColor(r, g, b, a);

    // Left Face
    buffer.addVertex(matrix, x - rS, y - rS, z - rS).setColor(r, g, b, a);
    buffer.addVertex(matrix, x - rS, y - rS, z + rS).setColor(r, g, b, a);
    buffer.addVertex(matrix, x - rS, y + rS, z + rS).setColor(r, g, b, a);
    buffer.addVertex(matrix, x - rS, y + rS, z - rS).setColor(r, g, b, a);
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

  public static final RenderType AMBIANCE_WATER = RenderType.entityTranslucent(
    net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS
  );

  public static void texturedVertex(
    VertexConsumer vc,
    Matrix4f m,
    float x, float y, float z,
    float u, float v,
    int argb,
    int light
  ) {
    int a = (argb >>> 24) & 0xFF;
    int r = (argb >> 16) & 0xFF;
    int g = (argb >> 8) & 0xFF;
    int b = argb & 0xFF;
    vc.addVertex(m, x, y, z)
      .setColor(r, g, b, a)
      .setUv(u, v)
      .setOverlay(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY)
      .setLight(light)
      .setNormal(0.0f, 1.0f, 0.0f);
  }

}
