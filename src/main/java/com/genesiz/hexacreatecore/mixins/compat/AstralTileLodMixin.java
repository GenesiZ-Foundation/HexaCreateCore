package com.genesiz.hexacreatecore.mixins.compat;

import com.genesiz.hexacreatecore.threedified.ThreedifiedLod;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockEntityRenderDispatcher.class)
public abstract class AstralTileLodMixin {

  @Inject(method = "render", at = @At("HEAD"), cancellable = true)
  private <E extends BlockEntity> void hexacreatecore$cullDistantAstralMultiblocks(
    E blockEntity, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, CallbackInfo ci
  ) {
    if (blockEntity == null) return;
    String className = blockEntity.getClass().getName();
    if (!className.startsWith("hellfirepvp.astralsorcery.")) return;

    // Evaluate projected screen size of the multiblock centerpiece (~1.25m radius)
    // PoseStack is already translated relative to the camera in BlockEntityRenderDispatcher.render
    float lod = ThreedifiedLod.computeScreenLod(poseStack.last().pose(), 0.5f, 0.75f, 0.5f, 1.25f);
    if (lod <= 0.05f) {
      ci.cancel();
    }
  }
}

