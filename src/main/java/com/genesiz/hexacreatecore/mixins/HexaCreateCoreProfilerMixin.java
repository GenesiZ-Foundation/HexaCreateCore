package com.genesiz.hexacreatecore.mixins;

import com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

public final class HexaCreateCoreProfilerMixin {

  @Mixin(value = com.genesiz.hexacreatecore.astral_sorcery.SkyConstellationThreedifiedRenderer.class, remap = false)
  public static abstract class SkyConstellationProf {
    @Unique private static long t;
    @Inject(method = "render", at = @At("HEAD")) private static void pre(CallbackInfo ci) { t = ThreedifiedProfiler.start(); }
    @Inject(method = "render", at = @At("RETURN")) private static void post(CallbackInfo ci) { ThreedifiedProfiler.stop("SkyConstellations", t); }
  }

  @Mixin(value = com.genesiz.hexacreatecore.astral_sorcery.WorldConstellationThreedifiedRenderer.class, remap = false)
  public static abstract class WorldConstellationProf {
    @Unique private static long t;
    @Inject(method = "render", at = @At("HEAD")) private static void pre(CallbackInfo ci) { t = ThreedifiedProfiler.start(); }
    @Inject(method = "render", at = @At("RETURN")) private static void post(CallbackInfo ci) { ThreedifiedProfiler.stop("WorldConstellations", t); }
  }

  @Mixin(value = com.genesiz.hexacreatecore.astral_sorcery.AttunementAltarThreedifiedRenderer.class, remap = false)
  public static abstract class AttunementAltarProf {
    @Unique private static long t;
    @Inject(method = "renderAttunementGalaxies", at = @At("HEAD")) private static void pre(CallbackInfo ci) { t = ThreedifiedProfiler.start(); }
    @Inject(method = "renderAttunementGalaxies", at = @At("RETURN")) private static void post(CallbackInfo ci) { ThreedifiedProfiler.stop("AttunementAltar", t); }
  }

  @Mixin(value = com.genesiz.hexacreatecore.threedified.ThreeDifiedRenderer.class, remap = false)
  public static abstract class ThreeDifiedUiProf {
    @Unique private static long t;
    @Inject(method = "onRenderLevelStage", at = @At("HEAD"))
    private static void pre(RenderLevelStageEvent e, CallbackInfo ci) {
      if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) t = ThreedifiedProfiler.start();
    }
    @Inject(method = "onRenderLevelStage", at = @At("RETURN"))
    private static void post(RenderLevelStageEvent e, CallbackInfo ci) {
      if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) ThreedifiedProfiler.stop("3DifiedUI", t);
    }
  }

  @Mixin(value = com.genesiz.hexacreatecore.threedified.tooltip.CustomTooltipRenderer.class, remap = false)
  public static abstract class CustomTooltipProf {
    @Unique private static long t;
    @Inject(method = "onRenderTooltipPre", at = @At("HEAD")) private static void pre(CallbackInfo ci) { t = ThreedifiedProfiler.start(); }
    @Inject(method = "onRenderTooltipPre", at = @At("RETURN")) private static void post(CallbackInfo ci) { ThreedifiedProfiler.stop("3DifiedTooltips", t); }
  }

  @Mixin(value = com.genesiz.hexacreatecore.threedified.hologram.MultiblockHologramRenderer.class, remap = false)
  public static abstract class HologramProf {
    @Unique private static long t;
    @Inject(method = "onRenderLevelStage", at = @At("HEAD"))
    private static void pre(RenderLevelStageEvent e, CallbackInfo ci) {
      if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) t = ThreedifiedProfiler.start();
    }
    @Inject(method = "onRenderLevelStage", at = @At("RETURN"))
    private static void post(RenderLevelStageEvent e, CallbackInfo ci) {
      if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) ThreedifiedProfiler.stop("Holograms", t);
    }
  }

  @Mixin(value = com.genesiz.hexacreatecore.hexcasting.ArcaneGridRenderer.class, remap = false)
  public static abstract class HexArcaneGridProf {
    @Unique private static long t;
    @Inject(method = "onRenderLevelStage", at = @At("HEAD"))
    private static void pre(RenderLevelStageEvent e, CallbackInfo ci) {
      if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) t = ThreedifiedProfiler.start();
    }
    @Inject(method = "onRenderLevelStage", at = @At("RETURN"))
    private static void post(RenderLevelStageEvent e, CallbackInfo ci) {
      if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) ThreedifiedProfiler.stop("HexArcaneGrid", t);
    }
  }

  @Mixin(value = com.genesiz.hexacreatecore.hexcasting.ClientRenderSubscriber.class, remap = false)
  public static abstract class HexStackHudProf {
    @Unique private static long t;
    @Inject(method = "onRenderLevelStage", at = @At("HEAD"))
    private static void pre(RenderLevelStageEvent e, CallbackInfo ci) {
      if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) t = ThreedifiedProfiler.start();
    }
    @Inject(method = "onRenderLevelStage", at = @At("RETURN"))
    private static void post(RenderLevelStageEvent e, CallbackInfo ci) {
      if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) ThreedifiedProfiler.stop("HexStackHUD", t);
    }
  }

  @Mixin(value = com.genesiz.hexacreatecore.hexcasting.HexagonalGridManager.class, remap = false)
  public static abstract class HexGridTickProf {
    @Unique private static long t;
    @Inject(method = "onClientTick", at = @At("HEAD")) private static void pre(CallbackInfo ci) { t = ThreedifiedProfiler.start(); }
    @Inject(method = "onClientTick", at = @At("RETURN")) private static void post(CallbackInfo ci) { ThreedifiedProfiler.stop("HexGridTick", t); }
  }

  @Mixin(value = com.genesiz.hexacreatecore.hexcasting.everbook.EverbookRiftRenderer.class, remap = false)
  public static abstract class EverbookRiftProf {
    @Unique private static long t;
    @Inject(method = "onRenderWorld", at = @At("HEAD"))
    private static void pre(RenderLevelStageEvent e, CallbackInfo ci) {
      if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) t = ThreedifiedProfiler.start();
    }
    @Inject(method = "onRenderWorld", at = @At("RETURN"))
    private static void post(RenderLevelStageEvent e, CallbackInfo ci) {
      if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) ThreedifiedProfiler.stop("EverbookRift", t);
    }
  }

  @Mixin(value = com.genesiz.hexacreatecore.create.wonderum.wormhole.WormholeClientRenderer.class, remap = false)
  public static abstract class WormholeRenderProf {
    @Unique private static long t;
    @Inject(method = "onRenderWorld", at = @At("HEAD"))
    private static void pre(RenderLevelStageEvent e, CallbackInfo ci) {
      if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) t = ThreedifiedProfiler.start();
    }
    @Inject(method = "onRenderWorld", at = @At("RETURN"))
    private static void post(RenderLevelStageEvent e, CallbackInfo ci) {
      if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) ThreedifiedProfiler.stop("WormholeRender", t);
    }
  }

  @Mixin(value = com.genesiz.hexacreatecore.create.wonderum.blueprint.WonderumDraftingMenuRenderer.class, remap = false)
  public static abstract class WonderumDraftProf {
    @Unique private static long t;
    @Inject(method = "onRenderLevelStage", at = @At("HEAD"))
    private static void pre(RenderLevelStageEvent e, CallbackInfo ci) {
      if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) t = ThreedifiedProfiler.start();
    }
    @Inject(method = "onRenderLevelStage", at = @At("RETURN"))
    private static void post(RenderLevelStageEvent e, CallbackInfo ci) {
      if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) ThreedifiedProfiler.stop("WonderumDrafting", t);
    }
  }

  @Mixin(value = com.genesiz.hexacreatecore.bossrush.dragon.DragonArenaVisualRenderer.class, remap = false)
  public static abstract class DragonArenaProf {
    @Unique private static long t;
    @Inject(method = "onRenderWorld", at = @At("HEAD"))
    private static void pre(RenderLevelStageEvent e, CallbackInfo ci) {
      if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) t = ThreedifiedProfiler.start();
    }
    @Inject(method = "onRenderWorld", at = @At("RETURN"))
    private static void post(RenderLevelStageEvent e, CallbackInfo ci) {
      if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) ThreedifiedProfiler.stop("DragonArena", t);
    }
  }

  @Mixin(value = com.genesiz.hexacreatecore.difficulty.client.Difficulty3DRingRenderer.class, remap = false)
  public static abstract class DifficultyRingProf {
    @Unique private static long t;
    @Inject(method = "onRenderWorld", at = @At("HEAD"))
    private static void pre(RenderLevelStageEvent e, CallbackInfo ci) {
      if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) t = ThreedifiedProfiler.start();
    }
    @Inject(method = "onRenderWorld", at = @At("RETURN"))
    private static void post(RenderLevelStageEvent e, CallbackInfo ci) {
      if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) ThreedifiedProfiler.stop("DifficultyRing", t);
    }
  }
}
