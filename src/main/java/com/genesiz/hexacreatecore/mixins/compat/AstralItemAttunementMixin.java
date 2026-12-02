package com.genesiz.hexacreatecore.mixins.compat;

import hellfirepvp.astralsorcery.common.constellation.BaseConstellation;
import hellfirepvp.astralsorcery.common.recipe.attunement.ItemAttunementRecipe;
import hellfirepvp.astralsorcery.common.tile.TileAttunementAltar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ItemAttunementRecipe.Active.class, remap = false)
public abstract class AstralItemAttunementMixin {

  @Inject(method = "spawnActiveEffects", at = @At("HEAD"), cancellable = true)
  private void hexacreatecore$cancelItemAttunementParticleSpam(
    TileAttunementAltar altar, BaseConstellation cst, CallbackInfo ci
  ) {
    ci.cancel();
  }
}
