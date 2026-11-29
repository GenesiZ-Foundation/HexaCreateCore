package com.genesiz.hexacreatecore.mixins.compat;

import com.genesiz.hexacreatecore.threedified.shaders.hooks.WaterTideSurfaceHook;
import com.genesiz.hexacreatecore.threedified.threedishapes_hooks.LeafPatchSwayHook;
import com.genesiz.hexacreatecore.threedified.threedishapes_hooks.PlantSwayHook;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
public abstract class ClientBlockChangeAmbianceMixin {

  @Inject(method = "setBlocksDirty", at = @At("HEAD"))
  private void hexacreatecore$onClientBlockUpdated(BlockPos pos, BlockState oldState, BlockState newState, CallbackInfo ci) {
    int cx = pos.getX() >> 4;
    int cz = pos.getZ() >> 4;
    LeafPatchSwayHook.invalidateChunk(cx, cz);
    PlantSwayHook.invalidateChunk(cx, cz);
    WaterTideSurfaceHook.invalidateChunk(cx, cz);

    int lx = pos.getX() & 15;
    int lz = pos.getZ() & 15;
    if (lx == 0) {
      LeafPatchSwayHook.invalidateChunk(cx - 1, cz);
      PlantSwayHook.invalidateChunk(cx - 1, cz);
      WaterTideSurfaceHook.invalidateChunk(cx - 1, cz);
    } else if (lx == 15) {
      LeafPatchSwayHook.invalidateChunk(cx + 1, cz);
      PlantSwayHook.invalidateChunk(cx + 1, cz);
      WaterTideSurfaceHook.invalidateChunk(cx + 1, cz);
    }
    if (lz == 0) {
      LeafPatchSwayHook.invalidateChunk(cx, cz - 1);
      PlantSwayHook.invalidateChunk(cx, cz - 1);
      WaterTideSurfaceHook.invalidateChunk(cx, cz - 1);
    } else if (lz == 15) {
      LeafPatchSwayHook.invalidateChunk(cx, cz + 1);
      PlantSwayHook.invalidateChunk(cx, cz + 1);
      WaterTideSurfaceHook.invalidateChunk(cx, cz + 1);
    }
  }
}
