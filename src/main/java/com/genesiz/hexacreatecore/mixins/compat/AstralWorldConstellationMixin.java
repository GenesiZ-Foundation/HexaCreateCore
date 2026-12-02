package com.genesiz.hexacreatecore.mixins.compat;

import com.genesiz.hexacreatecore.astral_sorcery.WorldConstellationThreedifiedRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import hellfirepvp.astralsorcery.client.util.RenderConstellationUtil;
import hellfirepvp.astralsorcery.common.constellation.BaseConstellation;
import hellfirepvp.astralsorcery.common.util.data.ColorWrapper;
import hellfirepvp.astralsorcery.common.util.data.Vector3;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = RenderConstellationUtil.class, remap = false)
public abstract class AstralWorldConstellationMixin {

  @Inject(
    method = "drawConstellationInWorld(Lhellfirepvp/astralsorcery/common/util/data/ColorWrapper;Lhellfirepvp/astralsorcery/common/constellation/BaseConstellation;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lhellfirepvp/astralsorcery/common/util/data/Vector3;FFF)V",
    at = @At("HEAD"),
    cancellable = true
  )
  private static void hexacreatecore$renderThreedifiedWorldConstellation(
    ColorWrapper color, BaseConstellation cst, PoseStack poseStack, MultiBufferSource buffers,
    Vector3 pos, float scale, float lineWidth, float alpha, CallbackInfo ci
  ) {
    WorldConstellationThreedifiedRenderer.render(color, cst, poseStack, buffers, pos, scale, lineWidth, alpha);
    ci.cancel();
  }
}
