package com.genesiz.hexacreatecore.mixins.compat;

import com.genesiz.hexacreatecore.threedified.threedishapes_hooks.EmptyLeafBakedModel;
import com.genesiz.hexacreatecore.threedified.threedishapes_hooks.LeafPatchSwayHook;
import com.genesiz.hexacreatecore.threedified.threedishapes_hooks.PlantSwayHook;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockModelShaper.class)
public abstract class VanillaLeafSkipMixin {

  @Inject(method = "getBlockModel", at = @At("HEAD"), cancellable = true)
  private void hexacreatecore$skipStaticFoliageModel(BlockState state, CallbackInfoReturnable<BakedModel> cir) {
    if (state.is(BlockTags.LEAVES) && LeafPatchSwayHook.isCurrentThreadLeafSuppressed()) {
      cir.setReturnValue(EmptyLeafBakedModel.INSTANCE);
    } else if (PlantSwayHook.isSwayingPlant(state) && PlantSwayHook.isCurrentThreadPlantSuppressed()) {
      cir.setReturnValue(EmptyLeafBakedModel.INSTANCE);
    }
  }
}
