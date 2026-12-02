package com.genesiz.hexacreatecore.mixins.compat;

import com.genesiz.hexacreatecore.threedified.shaders.hooks.WaterTideSurfaceHook;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FluidState.class)
public abstract class VanillaWaterSkipMixin {

  @Shadow
  public abstract boolean is(net.minecraft.tags.TagKey<net.minecraft.world.level.material.Fluid> tag);

  @Inject(method = "isEmpty", at = @At("HEAD"), cancellable = true)
  private void hexacreatecore$skipStaticTidalWater(CallbackInfoReturnable<Boolean> cir) {
    if (this.is(FluidTags.WATER) && WaterTideSurfaceHook.checkAndNotifyThreadWaterSuppressed()) {
      cir.setReturnValue(true);
    }
  }
}
