package com.genesiz.hexacreatecore.threedified;

import com.genesiz.hexacreatecore.HexaCreateCore;
import com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler.Bucket;
import com.genesiz.hexacreatecore.threedified.text.TextEffectStyle;
import com.genesiz.hexacreatecore.threedified.text.ThreeDifiedTextRenderer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.List;

@EventBusSubscriber(modid = HexaCreateCore.MODID, value = Dist.CLIENT)
public final class ThreedifiedProfilerHudRenderer {

  private static Vec3 smoothedHudPos = null;
  private static float smoothedHudYaw = 0.0f;
  private static float smoothedHudPitch = 0.0f;

  private static final float[] GRAPH_SAMPLES = new float[ThreedifiedProfiler.FPS_HISTORY_CAPACITY];

  private static final TextEffectStyle TITLE_STYLE = TextEffectStyle.outline(0xFF38BDF8, 0xFFFFFFFF);
  private static final TextEffectStyle SUBTLE_STYLE = TextEffectStyle.outline(0xFF94A3B8, 0xFFE2E8F0);
  private static final TextEffectStyle GOOD_STYLE = TextEffectStyle.outline(0xFF4ADE80, 0xFFFFFFFF);
  private static final TextEffectStyle WARN_STYLE = TextEffectStyle.outline(0xFFFACC15, 0xFFFFFFFF);
  private static final TextEffectStyle HOT_STYLE = TextEffectStyle.outline(0xFFF87171, 0xFFFFFFFF);

  private ThreedifiedProfilerHudRenderer() {}

  public static void resetSmoothing() {
    smoothedHudPos = null;
  }

  @SubscribeEvent
  public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
    if (!ThreedifiedProfiler.isVisible()) return;
    Minecraft mc = Minecraft.getInstance();
    if (mc.screen != null || mc.player == null || smoothedHudPos == null) return;

    // Allow scrolling to switch category when looking toward the floating header box (or holding Alt)
    Vec3 camPos = mc.gameRenderer.getMainCamera().getPosition();
    Vec3 look = mc.player.getLookAngle();
    Vec3 headerWorld = smoothedHudPos.add(0.0, 0.72, 0.0);
    Vec3 toHeader = headerWorld.subtract(camPos);
    double dist = toHeader.length();
    if (dist > 0.25 && dist < 12.0) {
      double dot = toHeader.normalize().dot(look);
      if (dot >= 0.94 || net.minecraft.client.gui.screens.Screen.hasAltDown()) {
        int dir = event.getScrollDeltaY() > 0 ? -1 : 1;
        ThreedifiedProfiler.cycleCategory(dir);
        event.setCanceled(true);
      }
    }
  }

  @SubscribeEvent
  public static void onRenderLevelStage(RenderLevelStageEvent event) {
    if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
    if (!ThreedifiedProfiler.isVisible()) return;

    Minecraft mc = Minecraft.getInstance();
    if (mc.level == null || mc.player == null) return;

    Vec3 camPos = mc.gameRenderer.getMainCamera().getPosition();
    float camYaw = mc.player.getYRot();
    float camPitch = mc.player.getXRot();

    double yawRad = Math.toRadians(camYaw);
    double lookX = -Math.sin(yawRad);
    double lookZ = Math.cos(yawRad);

    double sineBob = Math.sin(System.currentTimeMillis() / 950.0D) * 0.025D;
    double followDist = 2.65D;
    Vec3 goalPos = new Vec3(
      camPos.x + lookX * followDist,
      camPos.y - 0.12D + sineBob,
      camPos.z + lookZ * followDist
    );

    if (smoothedHudPos == null) {
      smoothedHudPos = goalPos;
      smoothedHudYaw = camYaw;
      smoothedHudPitch = Mth.clamp(camPitch * 0.35f, -18.0f, 18.0f);
    } else if (!ThreedifiedProfiler.isAnchored()) {
      float dt = mc.getTimer().getRealtimeDeltaTicks() / 20.0f;
      double linearAlpha = Math.min(1.0D, dt * 3.2D);
      double sineEase = Math.sin(linearAlpha * (Math.PI / 2.0D));

      if (smoothedHudPos.distanceToSqr(goalPos) > 144.0D) {
        smoothedHudPos = goalPos;
        smoothedHudYaw = camYaw;
      } else {
        smoothedHudPos = smoothedHudPos.lerp(goalPos, sineEase);
        float yawDiff = Mth.wrapDegrees(camYaw - smoothedHudYaw);
        smoothedHudYaw += yawDiff * (float) sineEase;
        float targetPitch = Mth.clamp(camPitch * 0.35f, -18.0f, 18.0f);
        smoothedHudPitch += (targetPitch - smoothedHudPitch) * (float) sineEase;
      }
    }

    PoseStack poseStack = event.getPoseStack();
    MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();
    Font font = mc.font;

    RenderSystem.disableDepthTest();
    RenderSystem.enableBlend();
    RenderSystem.defaultBlendFunc();
    RenderSystem.disableCull();

    poseStack.pushPose();
    poseStack.translate(
      smoothedHudPos.x - camPos.x,
      smoothedHudPos.y - camPos.y,
      smoothedHudPos.z - camPos.z
    );
    poseStack.mulPose(Axis.YP.rotationDegrees(-smoothedHudYaw - 180.0F));
    poseStack.mulPose(Axis.XP.rotationDegrees(-smoothedHudPitch));
    poseStack.scale(0.0085F, -0.0085F, 0.0085F);

    // Layout dimensions matching mockup (Red header above Green left panel, Blue FPS graph on right)
    float leftW = 148.0f;
    float rightW = 216.0f;
    float gap = 10.0f;
    float totalW = leftW + gap + rightW;

    float leftCenterX = -(totalW * 0.5f) + (leftW * 0.5f);
    float rightCenterX = (totalW * 0.5f) - (rightW * 0.5f);

    float headerH = 22.0f;
    float bodyH = 146.0f;
    float headerCenterY = -66.0f;
    float bodyCenterY = headerCenterY + (headerH * 0.5f) + 6.0f + (bodyH * 0.5f);

    String cat = ThreedifiedProfiler.getActiveCategory();
    List<Bucket> buckets = ThreedifiedProfiler.getFilteredBuckets(cat);

    double totalCatMs = 0.0;
    for (Bucket b : buckets) {
      totalCatMs += b.emaNs / 1_000_000.0;
    }

    // 1) RED BOX: Category Header (auto-extends horizontally for long mod names)
    String modeTag = ThreedifiedProfiler.isAnchored() ? " [PIN]" : "";
    int catIdx = ThreedifiedProfiler.getActiveCategoryIndex() + 1;
    int catTotal = ThreedifiedProfiler.getCategoryCount();
    String headerText = "< " + cat + " (" + catIdx + "/" + catTotal + ")" + modeTag + " >";

    float textW = font.width(headerText);
    float headerW = Math.max(leftW, textW + 16.0f);
    float headerCenterX = -(totalW * 0.5f) + (headerW * 0.5f);

    poseStack.pushPose();
    poseStack.translate(headerCenterX, headerCenterY, 0.0f);
    RawGeometry.drawDialogueNode(
      poseStack, bufferSource, font,
      0.0f, 0.0f, 0.0f,
      headerW, headerH, 3.0f, 3.0f,
      0xC8140B14, 0xE6EF4444, List.of(), false
    );
    poseStack.translate(0.0f, 0.0f, 0.25f);
    ThreeDifiedTextRenderer.draw3D(
      poseStack, bufferSource, font, headerText,
      -(headerW * 0.5f) + 8.0f, -4.0f, TITLE_STYLE
    );
    poseStack.popPose();

    // 2) GREEN BOX: Measured Systems Breakdown
    poseStack.pushPose();
    poseStack.translate(leftCenterX, bodyCenterY, 0.0f);
    RawGeometry.drawDialogueNode(
      poseStack, bufferSource, font,
      0.0f, 0.0f, 0.0f,
      leftW, bodyH, 3.0f, 3.0f,
      0xC80A1610, 0xE622C55E, List.of(), false
    );
    poseStack.translate(0.0f, 0.0f, 0.25f);

    float lx = -(leftW * 0.5f) + 7.0f;
    float ly = -(bodyH * 0.5f) + 7.0f;
    ThreeDifiedTextRenderer.draw3D(
      poseStack, bufferSource, font,
      String.format("Total: %.2f ms", totalCatMs),
      lx, ly, GOOD_STYLE
    );
    ly += 13.0f;

    int maxRows = 10;
    int shown = 0;
    for (Bucket b : buckets) {
      if (shown >= maxRows) break;
      double avgMs = b.emaNs / 1_000_000.0;
      double pkMs = b.peakNs / 1_000_000.0;
      boolean pinnedWatch = ThreedifiedProfiler.CAT_WATCHED.equals(cat) || ThreedifiedProfiler.isWatchedLabel(b.name);
      if (!pinnedWatch && avgMs < 0.002 && pkMs < 0.01) continue;

      TextEffectStyle rowStyle = pinnedWatch ? TITLE_STYLE
        : ((avgMs >= 2.0) ? HOT_STYLE : ((avgMs >= 0.6) ? WARN_STYLE : GOOD_STYLE));
      String rowText = (b.emaCalls > 0)
        ? String.format("%s: %.2fms (x%d)", b.name, avgMs, b.emaCalls)
        : String.format("%s: %.2fms", b.name, avgMs);
      if (font.width(rowText) > leftW - 14.0f) {
        rowText = String.format("%s: %.2fms", b.name, avgMs);
      }
      ThreeDifiedTextRenderer.draw3D(poseStack, bufferSource, font, rowText, lx, ly, rowStyle);
      ly += 12.0f;
      shown++;
    }
    if (shown == 0) {
      ThreeDifiedTextRenderer.draw3D(poseStack, bufferSource, font, "No active samples", lx, ly, SUBTLE_STYLE);
    }
    poseStack.popPose();

    // 3) BLUE BOX: 30-Second FPS History Graph
    poseStack.pushPose();
    poseStack.translate(rightCenterX, bodyCenterY, 0.0f);
    RawGeometry.drawDialogueNode(
      poseStack, bufferSource, font,
      0.0f, 0.0f, 0.0f,
      rightW, bodyH, 3.0f, 3.0f,
      0xC80A1122, 0xE63B82F6, List.of(), false
    );

    int sampleCount = ThreedifiedProfiler.copyFpsHistory(GRAPH_SAMPLES);
    float minFps = 9999.0f;
    float maxFps = 0.0f;
    float sumFps = 0.0f;
    for (int i = 0; i < sampleCount; i++) {
      float f = GRAPH_SAMPLES[i];
      if (f < minFps) minFps = f;
      if (f > maxFps) maxFps = f;
      sumFps += f;
    }
    if (sampleCount == 0) {
      minFps = 0.0f;
    }
    float avgFps = (sampleCount > 0) ? (sumFps / sampleCount) : 0.0f;
    float nowFps = ThreedifiedProfiler.getCurrentFps();
    float yCeiling = Math.max(180.0f, Mth.ceil(maxFps / 30.0f) * 30.0f);

    poseStack.pushPose();
    poseStack.translate(0.0f, 0.0f, 0.25f);
    float gxLeft = -(rightW * 0.5f) + 26.0f;
    float gxRight = (rightW * 0.5f) - 8.0f;
    float gyTop = -(bodyH * 0.5f) + 22.0f;
    float gyBot = (bodyH * 0.5f) - 14.0f;

    String fpsHeader = String.format("FPS %.0f | Avg %.0f | Min %.0f", nowFps, avgFps, minFps);
    ThreeDifiedTextRenderer.draw3D(poseStack, bufferSource, font, fpsHeader, -(rightW * 0.5f) + 8.0f, -(bodyH * 0.5f) + 7.0f, TITLE_STYLE);

    // Y-axis labels (FPS) & X-axis labels (30s)
    ThreeDifiedTextRenderer.draw3D(poseStack, bufferSource, font, String.valueOf((int) yCeiling), -(rightW * 0.5f) + 4.0f, gyTop - 3.0f, SUBTLE_STYLE);
    ThreeDifiedTextRenderer.draw3D(poseStack, bufferSource, font, "60", -(rightW * 0.5f) + 8.0f, Mth.lerp(60.0f / yCeiling, gyBot, gyTop) - 3.0f, SUBTLE_STYLE);
    ThreeDifiedTextRenderer.draw3D(poseStack, bufferSource, font, "0", -(rightW * 0.5f) + 12.0f, gyBot - 3.0f, SUBTLE_STYLE);
    ThreeDifiedTextRenderer.draw3D(poseStack, bufferSource, font, "-30s", gxLeft, gyBot + 3.0f, SUBTLE_STYLE);
    ThreeDifiedTextRenderer.draw3D(poseStack, bufferSource, font, "Now", gxRight - 18.0f, gyBot + 3.0f, SUBTLE_STYLE);
    poseStack.popPose();
    // Draw Graph Grid + FPS Polyline Ribbon inside DIALOGUE_SOLID
    VertexConsumer vc = bufferSource.getBuffer(RawGeometry.DIALOGUE_SOLID);
    Matrix4f m = poseStack.last().pose();
    float zPlot = 0.20f;
    // Axes & 60 FPS reference line
    emitThickLine(vc, m, gxLeft, gyTop, gxLeft, gyBot, zPlot, 0.6f, 0x8094A3B8);
    emitThickLine(vc, m, gxLeft, gyBot, gxRight, gyBot, zPlot, 0.6f, 0x8094A3B8);
    float y60 = Mth.lerp(Mth.clamp(60.0f / yCeiling, 0.0f, 1.0f), gyBot, gyTop);
    emitThickLine(vc, m, gxLeft, y60, gxRight, y60, zPlot, 0.45f, 0x55FACC15);
    if (sampleCount >= 2) {
      float plotW = gxRight - gxLeft;
      int cap = ThreedifiedProfiler.FPS_HISTORY_CAPACITY;
      for (int i = 0; i < sampleCount - 1; i++) {
        float t0 = (float) (cap - sampleCount + i) / (cap - 1);
        float t1 = (float) (cap - sampleCount + i + 1) / (cap - 1);
        float x0 = gxLeft + t0 * plotW;
        float x1 = gxLeft + t1 * plotW;
        float f0 = GRAPH_SAMPLES[i];
        float f1 = GRAPH_SAMPLES[i + 1];
        float py0 = Mth.lerp(Mth.clamp(f0 / yCeiling, 0.0f, 1.0f), gyBot, gyTop);
        float py1 = Mth.lerp(Mth.clamp(f1 / yCeiling, 0.0f, 1.0f), gyBot, gyTop);
        int segColor = (f1 >= 100.0f) ? 0xFF38BDF8 : ((f1 >= 60.0f) ? 0xFFFACC15 : 0xFFF87171);
        emitThickLine(vc, m, x0, py0, x1, py1, zPlot + 0.04f, 0.85f, segColor);
      }
    }
    poseStack.popPose();
    poseStack.popPose();
    bufferSource.endBatch(RawGeometry.DIALOGUE_SOLID);
    bufferSource.endBatch();
    RenderSystem.enableDepthTest();
    RenderSystem.enableCull();
  }
  private static void emitThickLine(
    VertexConsumer vc, Matrix4f m,
    float x0, float y0, float x1, float y1, float z,
    float halfThick, int argb
  ) {
    float dx = x1 - x0;
    float dy = y1 - y0;
    float lenSq = dx * dx + dy * dy;
    if (lenSq < 1.0e-5f) return;
    float inv = Mth.invSqrt(lenSq) * halfThick;
    float nx = -dy * inv;
    float ny = dx * inv;
    RawGeometry.vertex(vc, m, x0 - nx, y0 - ny, z, argb);
    RawGeometry.vertex(vc, m, x0 + nx, y0 + ny, z, argb);
    RawGeometry.vertex(vc, m, x1 + nx, y1 + ny, z, argb);
    RawGeometry.vertex(vc, m, x1 - nx, y1 - ny, z, argb);
  }
}
