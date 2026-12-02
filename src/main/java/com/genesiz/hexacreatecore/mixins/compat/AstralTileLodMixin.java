package com.genesiz.hexacreatecore.mixins.compat;

import com.genesiz.hexacreatecore.threedified.ThreedifiedLod;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.IdentityHashMap;

@Mixin(BlockEntityRenderDispatcher.class)
public abstract class AstralTileLodMixin {

  @Unique
  private static final IdentityHashMap<Class<?>, Boolean> HEXA_ASTRAL_TILE_CACHE = new IdentityHashMap<>(64);

  @Inject(method = "render", at = @At("HEAD"), cancellable = true)
  private <E extends BlockEntity> void hexacreatecore$cullDistantAstralMultiblocks(
    E blockEntity, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, CallbackInfo ci
  ) {
    if (blockEntity == null) return;
    Class<?> cls = blockEntity.getClass();
    Boolean isAstral = HEXA_ASTRAL_TILE_CACHE.get(cls);
    if (isAstral == null) {
      isAstral = cls.getName().startsWith("hellfirepvp.astralsorcery.");
      HEXA_ASTRAL_TILE_CACHE.put(cls, isAstral);
    }
    if (!isAstral) return;

    float lod = ThreedifiedLod.computeScreenLod(poseStack.last().pose(), 0.5f, 0.75f, 0.5f, 1.25f);
    if (lod <= 0.05f) {
      ci.cancel();
    }
  }
}
