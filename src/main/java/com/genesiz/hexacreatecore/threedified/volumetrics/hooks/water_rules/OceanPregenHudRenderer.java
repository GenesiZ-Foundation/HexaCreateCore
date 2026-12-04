package com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules;

import com.genesiz.hexacreatecore.HexaCreateCore;
import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.text.TextEffectStyle;
import com.genesiz.hexacreatecore.threedified.text.ThreeDifiedTextRenderer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.Collections;

@EventBusSubscriber(modid = HexaCreateCore.MODID, value = Dist.CLIENT)
public final class OceanPregenHudRenderer {

  private static boolean visible = false;
  private static boolean anchored = false;

  private static Vec3 smoothedHudPos = null;
  private static float smoothedHudYaw = 0.0f;
  private static float smoothedHudPitch = 0.0f;

  private static final TextEffectStyle TITLE_STYLE = TextEffectStyle.outline(0xFF38BDF8, 0xFFFFFFFF);

  private OceanPregenHudRenderer() {}

  public static boolean isVisible() {
    return visible;
  }

  public static void setVisible(boolean show) {
    visible = show;
    if (show) {
      smoothedHudPos = null;
    }
  }

  public static boolean isAnchored() {
    return anchored;
  }

  public static void setAnchored(boolean pin) {
    anchored = pin;
  }

  public static void resetSmoothing() {
    smoothedHudPos = null;
  }

  @SubscribeEvent
  public static void onRenderLevelStage(RenderLevelStageEvent event) {
    if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
    if (!visible) return;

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
      camPos.y + 0.36D + sineBob,
      camPos.z + lookZ * followDist
    );

    if (smoothedHudPos == null) {
      smoothedHudPos = goalPos;
      smoothedHudYaw = camYaw;
      smoothedHudPitch = Mth.clamp(camPitch * 0.35f, -18.0f, 18.0f);
    } else if (!anchored) {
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

    String pinTag = anchored ? " [PIN]" : "";
    String text;
    if (OceanWaveMarkerField.isPregenActive()) {
      int done = OceanWaveMarkerField.getPregenProcessed();
      int total = Math.max(1, OceanWaveMarkerField.getPregenTotal());
      float pct = (done * 100.0f) / total;
      long eta = OceanWaveMarkerField.getPregenEtaSeconds();
      text = String.format("Ocean Pregen: %d/%d (%.1f%%) | ETA %ds%s", done, total, pct, eta, pinTag);
    } else if (OceanWaveMarkerField.getPregenTotal() > 0) {
      text = String.format("Ocean Pregen: Complete (%d chunks)%s", OceanWaveMarkerField.getPregenTotal(), pinTag);
    } else {
      text = "Ocean Pregen: Idle" + pinTag;
    }

    PoseStack poseStack = event.getPoseStack();
    MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();
    Font font = mc.font;

    float boxW = Math.max(148.0f, font.width(text) + 16.0f);
    float boxH = 22.0f;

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

    RawGeometry.drawDialogueNode(
      poseStack, bufferSource, font,
      0.0f, 0.0f, 0.0f,
      boxW, boxH, 3.0f, 3.0f,
      0xC8140B14, 0xE6EF4444, Collections.emptyList(), false
    );
    poseStack.translate(0.0f, 0.0f, 0.25f);
    ThreeDifiedTextRenderer.draw3D(
      poseStack, bufferSource, font, text,
      -(boxW * 0.5f) + 8.0f, -4.0f, TITLE_STYLE
    );

    poseStack.popPose();
    bufferSource.endBatch(RawGeometry.DIALOGUE_SOLID);
    bufferSource.endBatch();
    RenderSystem.enableDepthTest();
    RenderSystem.enableCull();
  }
}
