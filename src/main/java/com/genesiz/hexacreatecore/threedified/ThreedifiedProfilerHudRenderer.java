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

    private static int hoveredBlameRow = -1;
  private static boolean hoveredBackButton = false;

  private static final float HUD_SCALE = 0.0085F;
  private static final float LEFT_W = 148.0f;
  private static final float RIGHT_W = 216.0f;
  private static final float PANEL_GAP = 10.0f;
  private static final float TOTAL_W = LEFT_W + PANEL_GAP + RIGHT_W;
  private static final float HEADER_H = 22.0f;
  private static final float BODY_H = 146.0f;
  private static final float HEADER_CENTER_Y = -66.0f;
  private static final float BODY_CENTER_Y = HEADER_CENTER_Y + (HEADER_H * 0.5f) + 6.0f + (BODY_H * 0.5f);
  private static final float BLAME_W = 296.0f;
  private static final float BLAME_TOP_Y = HEADER_CENTER_Y - (HEADER_H * 0.5f);
  private static final float BLAME_BOTTOM_Y = BODY_CENTER_Y + (BODY_H * 0.5f);
  private static final float BLAME_H = BLAME_BOTTOM_Y - BLAME_TOP_Y;
  private static final float BLAME_CENTER_Y = (BLAME_TOP_Y + BLAME_BOTTOM_Y) * 0.5f;
  private static final float RIGHT_CENTER_X = (TOTAL_W * 0.5f) - (RIGHT_W * 0.5f);
  private static final float BLAME_CENTER_X = RIGHT_CENTER_X + (RIGHT_W * 0.5f) + PANEL_GAP + (BLAME_W * 0.5f);

  private static float getActiveBlameWidth(Font font) {
    if (ThreedifiedBlameSampler.isRunning()) return BLAME_W;
    var list = ThreedifiedBlameSampler.getResults();
    int sel = ThreedifiedBlameSampler.getSelectedIndex();
    if (sel >= 0 && list.size() > sel) {
      var detail = list.get(sel);
      float needed = Math.max(BLAME_W, font.width(detail.name()) + 76.0f);
      String summary = String.format(
        "Type: %s | Share: %.1f%% (~%.2f ms/frame) | Hits: %d",
        "PACK".equals(detail.tag()) ? "Resource Pack" : "Mod",
        detail.sharePct(), detail.estMs(), detail.hits()
      );
      needed = Math.max(needed, font.width(summary) + 18.0f);
      var spots = detail.hotspots();
      for (int s = 0; spots.size() > s; s++) {
        var sp = spots.get(s);
        String line = String.format(
          "%d. %s  (%.1f%% | %.2fms | x%d)",
          s + 1, sp.target(), sp.sharePct(), sp.estMs(), sp.hits()
        );
        needed = Math.max(needed, font.width(line) + 18.0f);
      }
      return Math.min(460.0f, needed);
    }
    return BLAME_W;
  }

  private static Vec3 projectEyeOntoHud(Minecraft mc) {
    if (smoothedHudPos == null || mc.player == null) return null;
    Vec3 camPos = mc.gameRenderer.getMainCamera().getPosition();
    Vec3 rayDir = mc.player.getViewVector(1.0f);

    double yawRad = Math.toRadians(-smoothedHudYaw - 180.0f);
    double pitchRad = Math.toRadians(-smoothedHudPitch);
    double cy = Math.cos(yawRad), sy = Math.sin(yawRad);
    double cp = Math.cos(pitchRad), sp = Math.sin(pitchRad);

    Vec3 axisX = new Vec3(cy, 0.0, -sy);
    Vec3 axisY = new Vec3(-sy * sp, -cp, -cy * sp);
    Vec3 normal = new Vec3(sy * cp, -sp, cy * cp);

    double denom = rayDir.dot(normal);
    if (1.0e-4 > Math.abs(denom)) return null;
    double t = smoothedHudPos.subtract(camPos).dot(normal) / denom;
    if (!(t > 0.1) || t > 14.0) return null;

    Vec3 hitWorld = camPos.add(rayDir.scale(t));
    Vec3 rel = hitWorld.subtract(smoothedHudPos);
    return new Vec3(rel.dot(axisX) / HUD_SCALE, rel.dot(axisY) / HUD_SCALE, 0.0);
  }

  private static boolean isAimingAtCategoryOrBreakdown(Minecraft mc) {
    Vec3 hud = projectEyeOntoHud(mc);
    if (hud == null) return false;

    String cat = ThreedifiedProfiler.getActiveCategory();
    String modeTag = ThreedifiedProfiler.isAnchored() ? " [PIN]" : "";
    int catIdx = ThreedifiedProfiler.getActiveCategoryIndex() + 1;
    int catTotal = ThreedifiedProfiler.getCategoryCount();
    String headerText = "< " + cat + " (" + catIdx + "/" + catTotal + ")" + modeTag + " >";
    float headerW = Math.max(LEFT_W, mc.font.width(headerText) + 16.0f);

    float leftEdge = -(TOTAL_W * 0.5f);
    float headerTop = HEADER_CENTER_Y - (HEADER_H * 0.5f);
    float headerBot = HEADER_CENTER_Y + (HEADER_H * 0.5f);
    boolean inRedHeader = hud.x >= leftEdge && (leftEdge + headerW) >= hud.x
    && hud.y >= headerTop && headerBot >= hud.y;

    float bodyTop = BODY_CENTER_Y - (BODY_H * 0.5f);
    float bodyBot = BODY_CENTER_Y + (BODY_H * 0.5f);
    boolean inGreenBox = hud.x >= leftEdge && (leftEdge + LEFT_W) >= hud.x
    && hud.y >= bodyTop && bodyBot >= hud.y;

    return inRedHeader || inGreenBox;
  }

  private static Vec3 projectEyeOntoBlamePanel(Minecraft mc) {
    Vec3 hud = projectEyeOntoHud(mc);
    if (hud == null) return null;

    float activeW = getActiveBlameWidth(mc.font);
    float activeCenterX = RIGHT_CENTER_X + (RIGHT_W * 0.5f) + PANEL_GAP + (activeW * 0.5f);
    double localX = hud.x - activeCenterX;
    double localY = hud.y - BLAME_CENTER_Y;
    if (Math.abs(localX) > activeW * 0.5 || Math.abs(localY) > BLAME_H * 0.5) return null;
    return new Vec3(localX, localY, 0.0);
  }

  @SubscribeEvent
  public static void onRightClickBlamePanel(InputEvent.InteractionKeyMappingTriggered event) {
    if (!event.isUseItem() || !ThreedifiedProfiler.isVisible()) return;
    if (ThreedifiedBlameSampler.isRunning() || ThreedifiedBlameSampler.getResults().isEmpty()) return;

    Minecraft mc = Minecraft.getInstance();
    if (mc.screen != null || mc.player == null) return;

    Vec3 hit = projectEyeOntoBlamePanel(mc);
    if (hit == null) return;

    int sel = ThreedifiedBlameSampler.getSelectedIndex();
    if (sel >= 0) {
      if (hoveredBackButton || (-(BLAME_H * 0.5f) + 24.0) > hit.y) {
        ThreedifiedBlameSampler.clearSelection();
        event.setSwingHand(true);
        event.setCanceled(true);
      }
    } else if (hoveredBlameRow >= 0) {
      ThreedifiedBlameSampler.selectEntry(hoveredBlameRow);
      event.setSwingHand(true);
      event.setCanceled(true);
    }
  }


  @SubscribeEvent
  public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
    if (!ThreedifiedProfiler.isVisible()) return;
    Minecraft mc = Minecraft.getInstance();
    if (mc.screen != null || mc.player == null) return;

    if (isAimingAtCategoryOrBreakdown(mc) || net.minecraft.client.gui.screens.Screen.hasAltDown()) {
      int dir = event.getScrollDeltaY() > 0 ? -1 : 1;
      ThreedifiedProfiler.cycleCategory(dir);
      event.setCanceled(true);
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
    
    // 4) YELLOW BOX: Top 20 Mods & Resource Packs Blame Panel (auto-widens for full detail view)
    boolean blameRunning = ThreedifiedBlameSampler.isRunning();
    var blameList = ThreedifiedBlameSampler.getResults();
    if (blameRunning || !blameList.isEmpty()) {
      float blameTopY = headerCenterY - (headerH * 0.5f);
      float blameBottomY = bodyCenterY + (bodyH * 0.5f);
      float blameH = blameBottomY - blameTopY;
      float blameCenterY = (blameTopY + blameBottomY) * 0.5f;
      float blameW = getActiveBlameWidth(font);
      float blameCenterX = rightCenterX + (rightW * 0.5f) + gap + (blameW * 0.5f);

      poseStack.pushPose();
      poseStack.translate(blameCenterX, blameCenterY, 0.0f);
      RawGeometry.drawDialogueNode(
        poseStack, bufferSource, font,
        0.0f, 0.0f, 0.0f,
        blameW, blameH, 3.0f, 3.0f,
        0xC8181408, 0xE6FACC15, List.of(), false
      );

      float leftPad = -(blameW * 0.5f) + 8.0f;
      float topPad = -(blameH * 0.5f) + 7.0f;

      if (blameRunning) {
        float progress = ThreedifiedBlameSampler.getProgress();
        int pct = Math.round(progress * 100.0f);

        // Centered "Top 20 Blame" title
        poseStack.pushPose();
        poseStack.translate(0.0f, 0.0f, 0.25f);
        String title = "Top 20 Blame [" + ThreedifiedBlameSampler.getActiveSide().label + "]";
        ThreeDifiedTextRenderer.draw3D(
          poseStack, bufferSource, font, title,
          -(font.width(title) * 0.5f), topPad, WARN_STYLE
        );
        poseStack.popPose();

        // Boss-HP-style animated loading bar centered below title
        float barW = blameW - 28.0f;
        float barH = 13.0f;
        float barLeft = -(barW * 0.5f);
        float barTop = topPad + 13.0f;
        float barBot = barTop + barH;
        float fillW = barW * Mth.clamp(progress, 0.0f, 1.0f);
        float pulse = 0.82f + 0.18f * Mth.sin((System.currentTimeMillis() % 6000L) * 0.008f);

        VertexConsumer barVc = bufferSource.getBuffer(RawGeometry.DIALOGUE_SOLID);
        Matrix4f bm = poseStack.last().pose();
        // Dark bar track + gold border
        RawGeometry.vertex(barVc, bm, barLeft, barTop, 0.18f, 0xD00B0904);
        RawGeometry.vertex(barVc, bm, barLeft + barW, barTop, 0.18f, 0xD00B0904);
        RawGeometry.vertex(barVc, bm, barLeft + barW, barBot, 0.18f, 0xD00B0904);
        RawGeometry.vertex(barVc, bm, barLeft, barBot, 0.18f, 0xD00B0904);

        if (fillW > 0.5f) {
          int r = Math.min(255, Math.round(250 * pulse));
          int g = Math.min(255, Math.round(190 * pulse));
          int b = Math.min(255, Math.round(24 * pulse));
          int fillCol = (0xE8 << 24) | (r << 16) | (g << 8) | b;
          RawGeometry.vertex(barVc, bm, barLeft + 1.0f, barTop + 1.0f, 0.21f, fillCol);
          RawGeometry.vertex(barVc, bm, barLeft + fillW - 1.0f, barTop + 1.0f, 0.21f, fillCol);
          RawGeometry.vertex(barVc, bm, barLeft + fillW - 1.0f, barBot - 1.0f, 0.21f, fillCol);
          RawGeometry.vertex(barVc, bm, barLeft + 1.0f, barBot - 1.0f, 0.21f, fillCol);
        }

        // Centered "[Sampling X%]" inside the loading bar + status header + bottom-to-top log feed
        poseStack.pushPose();
        poseStack.translate(0.0f, 0.0f, 0.28f);
        String barLabel = "[Sampling " + pct + "%]";
        ThreeDifiedTextRenderer.draw3D(
          poseStack, bufferSource, font, barLabel,
          -(font.width(barLabel) * 0.5f), barTop + 2.5f, TITLE_STYLE
        );

        float statusY = barBot + 6.0f;
        ThreeDifiedTextRenderer.draw3D(
          poseStack, bufferSource, font,
          "Scanning mods & resource packs...",
          leftPad, statusY, SUBTLE_STYLE
        );

        // Bottom-to-top log stack: newest at bottom, top 2 lines faded to 40% and 70% opacity
        List<String> logs = ThreedifiedBlameSampler.getLogSnapshot();
        float bottomY = (blameH * 0.5f) - 14.0f;
        float lineStep = 11.5f;
        int count = logs.size();

        for (int idx = 0; idx < count; idx++) {
          int fromBottom = (count - 1) - idx;
          float logY = bottomY - fromBottom * lineStep;
          if (statusY + 12.0f > logY) continue;

          int alpha = 255;
          if (idx == 0 && count >= 3) {
            alpha = Math.round(255 * 0.40f); // 40% opacity closest to status header
          } else if ((idx == 1 && count >= 3) || (idx == 0 && count == 2)) {
            alpha = Math.round(255 * 0.70f); // 70% opacity second closest
          }
          int textColor = (alpha << 24) | 0xE2E8F0;
          int outlineColor = (Math.round(alpha * 0.85f) << 24) | 0x0F172A;
          TextEffectStyle logStyle = TextEffectStyle.outline(textColor, outlineColor);

          String msg = logs.get(idx);
          while (font.width(msg) > blameW - 18.0f && msg.length() > 8) {
            msg = msg.substring(0, msg.length() - 4) + "...";
          }
          ThreeDifiedTextRenderer.draw3D(poseStack, bufferSource, font, msg, leftPad, logY, logStyle);
        }

        poseStack.popPose();
      } else {
        hoveredBlameRow = -1;
        hoveredBackButton = false;
        Vec3 hoverHit = projectEyeOntoBlamePanel(mc);
        int selectedIdx = ThreedifiedBlameSampler.getSelectedIndex();

        poseStack.translate(0.0f, 0.0f, 0.25f);

        if (selectedIdx >= 0 && blameList.size() > selectedIdx) {
          var detail = blameList.get(selectedIdx);

          String fullHeader = detail.name();
          while (font.width(fullHeader) > blameW - 56.0f && fullHeader.length() > 6) {
            fullHeader = fullHeader.substring(0, fullHeader.length() - 4) + "...";
          }
          ThreeDifiedTextRenderer.draw3D(
            poseStack, bufferSource, font, fullHeader,
            -(font.width(fullHeader) * 0.5f), topPad, WARN_STYLE
          );

          if (hoverHit != null && (topPad + 14.0) > hoverHit.y && (-(blameW * 0.5f) + 52.0) > hoverHit.x) {
            hoveredBackButton = true;
          }
          TextEffectStyle backStyle = hoveredBackButton ? HOT_STYLE : TITLE_STYLE;
          ThreeDifiedTextRenderer.draw3D(
            poseStack, bufferSource, font, "< Back",
            leftPad, topPad, backStyle
          );

          var side = ThreedifiedBlameSampler.getActiveSide();
          String summary = String.format(
            "Side: %s | Share: %.1f%% (~%.2f %s) | Hits: %d",
            side.label, detail.sharePct(), detail.estMs(), side.unit, detail.hits()
          );

          ThreeDifiedTextRenderer.draw3D(
            poseStack, bufferSource, font, summary,
            leftPad, topPad + 15.0f, TITLE_STYLE
          );

          float dy = topPad + 30.0f;
          var spots = detail.hotspots();
          for (int s = 0; spots.size() > s; s++) {
            var sp = spots.get(s);
            String spotLine = String.format(
              "%d. %s  (%.1f%% | %.2fms | x%d)",
              s + 1, sp.target(), sp.sharePct(), sp.estMs(), sp.hits()
            );
            while (font.width(spotLine) > blameW - 16.0f && spotLine.length() > 14) {
              int paren = spotLine.lastIndexOf("  (");
              if (paren > 10) {
                spotLine = spotLine.substring(0, paren - 3) + ".." + spotLine.substring(paren);
              } else {
                break;
              }
            }
            TextEffectStyle spStyle = (sp.sharePct() >= 10.0) ? HOT_STYLE
              : ((sp.sharePct() >= 3.0) ? WARN_STYLE : GOOD_STYLE);
            ThreeDifiedTextRenderer.draw3D(poseStack, bufferSource, font, spotLine, leftPad, dy, spStyle);
            dy += 13.0f;
          }
        } else {
          var side = ThreedifiedBlameSampler.getActiveSide();
          String title = (side == ThreedifiedBlameSampler.TargetSide.SERVER)
          ? "Top 20 Server Blame (ms/tick)"
          : "Top 20 Client Blame (Mods & Packs)";

          ThreeDifiedTextRenderer.draw3D(
            poseStack, bufferSource, font, title,
            -(font.width(title) * 0.5f), topPad, WARN_STYLE
          );

          float colW = (blameW - 20.0f) * 0.5f;
          if (hoverHit != null && hoverHit.y >= topPad + 14.0) {
            int hCol = (hoverHit.x >= 0.0) ? 1 : 0;
            int hRow = (int) Math.floor((hoverHit.y - (topPad + 15.0)) / 14.5);
            if (hRow >= 0 && 10 > hRow) {
              int candidate = hCol * 10 + hRow;
              if (blameList.size() > candidate) {
                hoveredBlameRow = candidate;
              }
            }
          }

          for (int i = 0; blameList.size() > i; i++) {
            var item = blameList.get(i);
            int col = i / 10;
            int row = i % 10;
            float cx = leftPad + col * (colW + 4.0f);
            float cy = topPad + 16.0f + row * 14.5f;

            boolean isHovered = (i == hoveredBlameRow);
            TextEffectStyle st = isHovered ? TITLE_STYLE
              : ((item.estMs() >= 2.0 || item.sharePct() >= 18.0) ? HOT_STYLE
                : ((item.estMs() >= 0.7 || item.sharePct() >= 7.0) ? WARN_STYLE : GOOD_STYLE));
            String tag = "PACK".equals(item.tag()) ? "[P]" : "[M]";
            String rawName = item.name();
            String suffix = String.format(" %.1f%% (%.1fms)", item.sharePct(), item.estMs());
            String prefix = (isHovered ? "> " : "") + (i + 1) + "." + tag + " ";
            String line = prefix + rawName + suffix;
            while (font.width(line) > colW - 2.0f && rawName.length() > 4) {
              rawName = rawName.substring(0, rawName.length() - 1);
              line = prefix + rawName + ".." + suffix;
            }
            ThreeDifiedTextRenderer.draw3D(poseStack, bufferSource, font, line, cx, cy, st);
          }

        }
      }

      poseStack.popPose();
    }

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
