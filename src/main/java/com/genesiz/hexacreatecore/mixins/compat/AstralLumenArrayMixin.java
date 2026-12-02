package com.genesiz.hexacreatecore.mixins.compat;

import com.genesiz.hexacreatecore.astral_sorcery.LumenArrayThreedifiedRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import hellfirepvp.astralsorcery.client.tile.TileLumenArrayRenderer;
import hellfirepvp.astralsorcery.common.tile.TileLumenArray;
import hellfirepvp.astralsorcery.common.tile.base.TileEntityTick;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

public final class AstralLumenArrayMixin {

  @Mixin(value = TileLumenArray.class, remap = false)
  public static abstract class SuppressArrayParticleSpamMixin extends TileEntityTick<TileLumenArray.Data> {
    protected SuppressArrayParticleSpamMixin() {
      super(null, null, null);
    }

    @Inject(method = "clientTick", at = @At("HEAD"), cancellable = true)
    private void hexacreatecore$cancelLumenArrayParticles(Level level, CallbackInfo ci) {
      super.clientTick(level);
      ci.cancel();
    }
  }

  @Mixin(value = TileLumenArrayRenderer.class, remap = false)
  public static abstract class ReplaceArrayVisualsMixin {

    @Inject(method = "renderFluid", at = @At("HEAD"), cancellable = true)
    private void hexacreatecore$replaceBasinFluidWithLumenLiquid(
      TileLumenArray lumenArray,
      PoseStack poseStack,
      MultiBufferSource bufferSource,
      int packedLight,
      int packedOverlay,
      CallbackInfo ci
    ) {
      // If Lumen is present alongside Starlight, our Threedified wavy chromatic liquid replaces the static starlight quad
      if (LumenArrayThreedifiedRenderer.hasLumen(lumenArray)) {
        ci.cancel();
      }
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void hexacreatecore$renderThreedifiedLumenArray(
      TileLumenArray lumenArray,
      float partialTick,
      PoseStack poseStack,
      MultiBufferSource bufferSource,
      int packedLight,
      int packedOverlay,
      CallbackInfo ci
    ) {
      LumenArrayThreedifiedRenderer.renderArrayVisuals(lumenArray, partialTick, poseStack, bufferSource, packedLight);
    }
  }
}

