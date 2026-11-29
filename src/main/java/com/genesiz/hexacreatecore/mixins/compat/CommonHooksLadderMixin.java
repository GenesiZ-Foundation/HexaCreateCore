package com.genesiz.hexacreatecore.mixins.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.CommonHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

@Mixin(value = CommonHooks.class, remap = false)
public abstract class CommonHooksLadderMixin {

  @Inject(method = "isLivingOnLadder", at = @At("HEAD"), cancellable = true, require = 0)
  private static void hexacreatecore$guardUnloadedServerConfig(
    BlockState state, net.minecraft.world.level.Level level, BlockPos pos, LivingEntity entity,
    CallbackInfoReturnable<Optional<BlockPos>> cir
  ) {
    // FancyMenu's PlayerEntityElement ticks/renders a fake player on the title screen before SERVER configs load
    if (level == null || entity == null) {
      cir.setReturnValue(Optional.empty());
      return;
    }
    try {
      // Touch NeoForge's SERVER config spec state; if not loaded yet (title screen), return empty instead of crashing
      if (net.neoforged.neoforge.common.NeoForgeConfig.SERVER.fullBoundingBoxLadders.getRaw() == null) {
        cir.setReturnValue(Optional.empty());
      }
    } catch (IllegalStateException e) {
      cir.setReturnValue(Optional.empty());
    }
  }
}

