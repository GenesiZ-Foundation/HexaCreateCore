package com.genesiz.hexacreatecore.mixins.compat;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "punchymoves.client.animation.ItemAnimationBindings$BiomeBinding", remap = false)
public abstract class PunchyMovesBiomeCompatMixin {

  @Inject(method = "matches", at = @At("HEAD"), cancellable = true, require = 0)
  private void hexacreatecore$guardUnboundMockBiome(Holder<Biome> biome, CallbackInfoReturnable<Boolean> cir) {
    if (biome == null || !biome.isBound()) {
      cir.setReturnValue(false);
    }
  }
}
