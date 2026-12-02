package com.genesiz.hexacreatecore.mixins.compat;

import com.genesiz.hexacreatecore.astral_sorcery.SkyConstellationThreedifiedRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import hellfirepvp.astralsorcery.client.helper.RenderAstrolabeOverlay;
import hellfirepvp.astralsorcery.client.sky.AstralSkyRenderer;
import hellfirepvp.astralsorcery.client.sky.constellation.SkyConstellationRenderer;
import hellfirepvp.astralsorcery.common.util.data.FloatPoint;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

public final class AstralSkyUnhookMixin {

  @Mixin(value = AstralSkyRenderer.class, remap = false)
  public static abstract class DisableCustomSkyboxMixin {

    @Inject(method = "shouldRenderSpecialSky", at = @At("HEAD"), cancellable = true)
    private void hexacreatecore$disableAstralSkybox(ClientLevel level, CallbackInfoReturnable<Boolean> cir) {
      cir.setReturnValue(false);
    }

    @Inject(method = "shouldRenderConstellationOverlay", at = @At("HEAD"), cancellable = true)
    private void hexacreatecore$enableConstellationOverlay(ClientLevel level, CallbackInfoReturnable<Boolean> cir) {
      if (level != null && level.dimension() == Level.OVERWORLD) {
        cir.setReturnValue(true);
      }
    }
  }

  @Mixin(value = SkyConstellationRenderer.class, remap = false)
  public static abstract class ThreedifySkyConstellationsMixin {

    @Inject(method = "renderSkyConstellations", at = @At("HEAD"), cancellable = true)
    private static void hexacreatecore$render3dSkyConstellations(
        PoseStack pose,
        ClientLevel level,
        float partialTick,
        Runnable skyFogSetup,
        CallbackInfo ci) {
      SkyConstellationThreedifiedRenderer.render(pose, level, partialTick, skyFogSetup);
      ci.cancel();
    }

    @Inject(method = "getConstellationMappings", at = @At("HEAD"), cancellable = true)
    private static void hexacreatecore$provide3dMappings(
        CallbackInfoReturnable<List<SkyConstellationRenderer.ConstellationMapping>> cir) {
      List<SkyConstellationRenderer.ConstellationMapping> list = SkyConstellationThreedifiedRenderer.getLatestMappings();
      if (!list.isEmpty()) {
        cir.setReturnValue(list);
      }
    }
  }

  @Mixin(value = RenderAstrolabeOverlay.class, remap = false)
  public static abstract class AstrolabeLineMatchMixin {

    @Inject(method = "hasProjectedLine", at = @At("HEAD"), cancellable = true)
    private static void hexacreatecore$match3dConstellationStars(
        List<RenderAstrolabeOverlay.DrawnConstellationLine> projectedLines,
        FloatPoint drawnFrom,
        FloatPoint drawnTo,
        CallbackInfoReturnable<Boolean> cir) {
      float tol = 1.25f;
      for (RenderAstrolabeOverlay.DrawnConstellationLine line : projectedLines) {
        FloatPoint l = line.getLeft();
        FloatPoint r = line.getRight();
        if ((l.distance(drawnFrom) < tol && r.distance(drawnTo) < tol)
            || (l.distance(drawnFrom.add(360, 0)) < tol && r.distance(drawnTo.add(360, 0)) < tol)
            || (l.distance(drawnTo) < tol && r.distance(drawnFrom) < tol)
            || (l.distance(drawnTo.add(360, 0)) < tol && r.distance(drawnFrom.add(360, 0)) < tol)) {
          cir.setReturnValue(true);
          return;
        }
      }
    }
  }
}

