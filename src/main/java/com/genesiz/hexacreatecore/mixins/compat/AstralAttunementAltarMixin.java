package com.genesiz.hexacreatecore.mixins.compat;

import com.genesiz.hexacreatecore.astral_sorcery.AttunementAltarThreedifiedRenderer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import hellfirepvp.astralsorcery.client.lib.RenderTypesAS;
import hellfirepvp.astralsorcery.client.tile.TileAttunementAltarRenderer;
import hellfirepvp.astralsorcery.common.tile.TileAttunementAltar;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = TileAttunementAltarRenderer.class, remap = false)
public abstract class AstralAttunementAltarMixin {

  @Inject(method = "getRenderBoundingBox", at = @At("RETURN"), cancellable = true)
  private void hexacreatecore$expandAltarBoundsForConstellation(
    TileAttunementAltar blockEntity, CallbackInfoReturnable<AABB> cir
  ) {
    cir.setReturnValue(cir.getReturnValue().inflate(8.0, 2.0, 8.0));
  }

  @Inject(method = "render", at = @At("HEAD"))
  private void hexacreatecore$disableCullForAltarLattice(
    TileAttunementAltar tile,
    float partialTick,
    PoseStack poseStack,
    MultiBufferSource bufferSource,
    int packedLight,
    int packedOverlay,
    CallbackInfo ci
  ) {
    RenderSystem.disableCull();
  }

  @Inject(method = "render", at = @At("TAIL"))
  private void hexacreatecore$renderAttunementGalaxies(
    TileAttunementAltar tile,
    float partialTick,
    PoseStack poseStack,
    MultiBufferSource bufferSource,
    int packedLight,
    int packedOverlay,
    CallbackInfo ci
  ) {
    if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
      bs.endBatch(RenderTypesAS.MODEL_ATTUNEMENT_ALTAR);
    }
    RenderSystem.enableCull();
    AttunementAltarThreedifiedRenderer.renderAttunementGalaxies(tile, partialTick, poseStack, bufferSource);
  }
}

