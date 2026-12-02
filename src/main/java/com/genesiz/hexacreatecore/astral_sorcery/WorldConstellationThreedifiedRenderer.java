package com.genesiz.hexacreatecore.astral_sorcery;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.AltarSixBranchStarDictionary;
import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.ConstellationRayVolumetricDictionary;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.VolumetricHook;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import hellfirepvp.astralsorcery.common.constellation.BaseConstellation;
import hellfirepvp.astralsorcery.common.constellation.star.StarConnection;
import hellfirepvp.astralsorcery.common.constellation.star.StarLocation;
import hellfirepvp.astralsorcery.common.util.data.ColorWrapper;
import hellfirepvp.astralsorcery.common.util.data.Vector3;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;

public final class WorldConstellationThreedifiedRenderer {

  private WorldConstellationThreedifiedRenderer() {}

  public static void render(
    ColorWrapper color, BaseConstellation cst, PoseStack poseStack, MultiBufferSource buffers,
    Vector3 pos, float scale, float lineWidth, float alpha
  ) {
    float clampedAlpha = Mth.clamp(alpha, 0.0f, 1.0f);
    if (cst == null || clampedAlpha <= 0.01f) return;

    Minecraft mc = Minecraft.getInstance();
    float timeSec = (mc.level != null)
      ? (mc.level.getGameTime() + mc.getTimer().getGameTimeDeltaPartialTick(true)) * 0.05f
      : 0.0f;

    int rgb = (color != null) ? (color.getColor() & 0x00FFFFFF) : 0x8CC8FF;
    float starSize = (1.0f / BaseConstellation.STAR_GRID_WIDTH_HEIGHT) * scale;
    float offX = (float) pos.getX() - 0.5f * BaseConstellation.STAR_GRID_WIDTH_HEIGHT * starSize;
    float offY = (float) pos.getY() + 0.04f;
    float offZ = (float) pos.getZ() - 0.5f * BaseConstellation.STAR_GRID_WIDTH_HEIGHT * starSize;

    RenderSystem.enableDepthTest();
    RenderSystem.enableBlend();
    RenderSystem.defaultBlendFunc();
    RenderSystem.disableCull();
    RenderSystem.depthMask(false);

    // 1) 3D Volumetric Constellation Rays with smooth alpha & radius fade
    float rayRadius = Math.max(0.025f, lineWidth * starSize * 0.42f) * (0.45f + 0.55f * clampedAlpha);
    int rayIdx = 0;
    for (StarConnection conn : cst.getStarConnections()) {
      Vector3 l = conn.getLeft().asLevelVector();
      Vector3 r = conn.getRight().asLevelVector();
      float x0 = offX + (float) l.getX() * starSize;
      float z0 = offZ + (float) l.getZ() * starSize;
      float x1 = offX + (float) r.getX() * starSize;
      float z1 = offZ + (float) r.getZ() * starSize;

      var rayDict = new ConstellationRayVolumetricDictionary(rgb, (rayIdx++) * 0.29f, clampedAlpha);
      VolumetricHook.bind(rayDict)
        .autoFlush(false)
        .renderConstellationRay(poseStack, buffers, x0, offY, z0, x1, offY, z1, rayRadius, 3, 6, timeSec);
    }

    // 2) Individually Tumbling 3D 6-Branch Volumetric Stars with smooth alpha & scale fade
    float branchLen = Math.max(0.11f, starSize * 1.45f) * (0.45f + 0.55f * clampedAlpha);
    float baseRad = branchLen * 0.25f;
    for (StarLocation star : cst.getStars()) {
      Vector3 sv = star.asLevelVector();
      float sx = offX + (float) sv.getX() * starSize;
      float sz = offZ + (float) sv.getZ() * starSize;

      int h = (star.x() * 73856093) ^ (star.y() * 19349663) ^ cst.hashCode();
      float seedPhase = (h & 0xFFFF) / 65535.0f;
      float speedX = (((h >>> 4) & 0xFF) / 127.5f - 1.0f) * 1.25f;
      float speedY = (((h >>> 12) & 0xFF) / 127.5f - 1.0f) * 1.45f;
      float speedZ = (((h >>> 20) & 0xFF) / 127.5f - 1.0f) * 1.15f;
      if (Math.abs(speedY) < 0.35f) speedY = (speedY >= 0 ? 0.6f : -0.6f);

      poseStack.pushPose();
      poseStack.translate(sx, offY + Mth.sin(timeSec * 2.2f + seedPhase * 6.28f) * 0.015f, sz);
      poseStack.mulPose(Axis.YP.rotation(seedPhase * Mth.TWO_PI + timeSec * speedY));
      poseStack.mulPose(Axis.XP.rotation(seedPhase * 3.1f + timeSec * speedX));
      poseStack.mulPose(Axis.ZP.rotation(seedPhase * 5.2f + timeSec * speedZ));

      var starDict = new AltarSixBranchStarDictionary(rgb, seedPhase, clampedAlpha);
      VolumetricHook.bind(starDict)
        .at(0.0f, 0.0f, 0.0f)
        .autoFlush(false)
        .renderSixBranchStar(poseStack, buffers, branchLen, baseRad, 3, timeSec);
      poseStack.popPose();
    }

    if (buffers instanceof MultiBufferSource.BufferSource bs) {
      bs.endBatch(RawGeometry.DIALOGUE_SOLID);
    }
    RenderSystem.depthMask(true);
    RenderSystem.enableCull();
  }
}
