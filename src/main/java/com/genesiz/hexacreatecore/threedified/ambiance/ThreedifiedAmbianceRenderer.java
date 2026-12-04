package com.genesiz.hexacreatecore.threedified.ambiance;

import com.genesiz.hexacreatecore.HexaCreateCore;
import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.shaders.hooks.GrassWindSurfaceHook;
import com.genesiz.hexacreatecore.threedified.shaders.hooks.WaterTideSurfaceHook;
import com.genesiz.hexacreatecore.threedified.threedishapes_hooks.LeafPatchSwayHook;
import com.genesiz.hexacreatecore.threedified.threedishapes_hooks.PlantSwayHook;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.EndAuroraVolumetricHook;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.GodrayVolumetricHook;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.GroundCellCache;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.OverworldGroundVolumetricHook;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.UnderwaterCausticVolumetricHook;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVolumetricHook;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

@EventBusSubscriber(modid = HexaCreateCore.MODID, value = Dist.CLIENT)
public final class ThreedifiedAmbianceRenderer {

  private static final AmbiancePool POOL = new AmbiancePool();
  private static Level lastLevel = null;

  private ThreedifiedAmbianceRenderer() {}

  @SubscribeEvent
  public static void onClientTick(ClientTickEvent.Post event) {
    Minecraft mc = Minecraft.getInstance();
    if (mc.level == null || mc.player == null || mc.isPaused()) return;

    if (mc.level != lastLevel) {
      lastLevel = mc.level;
      POOL.clear();
      AmbiancePlayerWake.reset();
    }

    AmbiancePlayerWake.tick(mc.player);
    POOL.tick(mc.level, mc.player.getEyePosition(), mc.level.getRandom());
  }

  @SubscribeEvent
  public static void onRenderLevelStage(RenderLevelStageEvent event) {
    if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;

    Minecraft mc = Minecraft.getInstance();
    if (mc.level == null || mc.player == null) return;

    PoseStack poseStack = event.getPoseStack();
    MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();
    float partialTick = mc.getTimer().getGameTimeDeltaPartialTick(true);
    var camera = mc.gameRenderer.getMainCamera();
    float timeSeconds = ((mc.level.getGameTime() % 12000L) + partialTick) * 0.05f;

    AmbiancePlayerWake.updateFrame(mc.player, partialTick);

    long t;
    if (mc.level.dimension() == Level.END) {
      t = com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler.start();
      EndAuroraVolumetricHook.render(poseStack, bufferSource, camera, timeSeconds);
      com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler.stop("EndAurora", t);
    } else if (mc.level.dimension() == Level.OVERWORLD) {
      float simTicks = (mc.level.getGameTime() % 12000L) + partialTick;

      t = com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler.start();
      OverworldGroundVolumetricHook.render(poseStack, bufferSource, mc.level, camera, timeSeconds);
      com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler.stop("GroundVol", t);

      t = com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler.start();
      GrassWindSurfaceHook.render(poseStack, bufferSource, mc.level, camera, timeSeconds);
      com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler.stop("GrassWind", t);

      t = com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler.start();
      UnderwaterCausticVolumetricHook.render(poseStack, bufferSource, mc.level, camera, partialTick, timeSeconds);
      com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler.stop("Caustics", t);

      t = com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler.start();
      LeafPatchSwayHook.render(poseStack, bufferSource, mc.level, camera, simTicks);
      com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler.stop("LeafSway", t);

      t = com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler.start();
      PlantSwayHook.render(poseStack, bufferSource, mc.level, camera, simTicks);
      com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler.stop("PlantSway", t);

      t = com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler.start();
      WaterTideVolumetricHook.render(poseStack, bufferSource, mc.level, camera, partialTick, timeSeconds);
      com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler.stop("WaterTide", t);

      t = com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler.start();
      GodrayVolumetricHook.render(poseStack, bufferSource, mc.level, camera, partialTick, timeSeconds);
      com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler.stop("Godrays", t);
    }

    t = com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler.start();
    FootprintTrackerHook.render(poseStack, bufferSource, mc.level, camera, partialTick);
    com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler.stop("Footprints", t);

    t = com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler.start();
    com.mojang.blaze3d.systems.RenderSystem.enableDepthTest();
    com.mojang.blaze3d.systems.RenderSystem.enableBlend();
    com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
    com.mojang.blaze3d.systems.RenderSystem.disableCull();
    com.mojang.blaze3d.systems.RenderSystem.depthMask(false);

    VertexConsumer consumer = bufferSource.getBuffer(RawGeometry.AMBIANCE_VOLUMETRIC);
    POOL.render(consumer, poseStack.last().pose(), camera, partialTick);
    bufferSource.endBatch(RawGeometry.AMBIANCE_VOLUMETRIC);

    com.mojang.blaze3d.systems.RenderSystem.depthMask(true);
    com.mojang.blaze3d.systems.RenderSystem.enableCull();
    com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler.stop("AmbiancePool", t);
  }

  @SubscribeEvent
  public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
    lastLevel = null;
    POOL.clear();
    AmbiancePlayerWake.reset();
    GroundCellCache.clear();
    GrassWindSurfaceHook.clear();
    WaterTideVolumetricHook.clear();
    WaterTideSurfaceHook.clear();
    UnderwaterCausticVolumetricHook.clear();
    GodrayVolumetricHook.clear();
    LeafPatchSwayHook.clear();
    PlantSwayHook.clear();
    FootprintTrackerHook.clear();
  }
}
