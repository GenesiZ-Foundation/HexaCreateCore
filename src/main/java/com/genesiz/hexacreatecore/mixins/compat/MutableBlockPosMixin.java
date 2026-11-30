package com.genesiz.hexacreatecore.mixins.compat;

import com.genesiz.hexacreatecore.threedified.shaders.hooks.WaterTideSurfaceHook;
import com.genesiz.hexacreatecore.threedified.threedishapes_hooks.LeafPatchSwayHook;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockPos.MutableBlockPos.class)
public abstract class MutableBlockPosMixin {

  @Inject(
    method = "set(III)Lnet/minecraft/core/BlockPos$MutableBlockPos;",
    at = @At("HEAD")
  )
  private void hexacreatecore$trackMeshingPos(int x, int y, int z, CallbackInfoReturnable<BlockPos.MutableBlockPos> cir) {
    LeafPatchSwayHook.recordThreadBlockPos(x, y, z);
    WaterTideSurfaceHook.setCurrentThreadWaterSuppressed(
      WaterTideSurfaceHook.isWaterSuppressed(BlockPos.asLong(x, y, z))
    );
  }
}

