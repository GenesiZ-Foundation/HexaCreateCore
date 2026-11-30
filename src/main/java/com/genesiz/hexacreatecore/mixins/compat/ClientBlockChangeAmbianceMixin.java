package com.genesiz.hexacreatecore.mixins.compat;

import com.genesiz.hexacreatecore.threedified.shaders.hooks.WaterTideSurfaceHook;
import com.genesiz.hexacreatecore.threedified.threedishapes_hooks.LeafPatchSwayHook;
import com.genesiz.hexacreatecore.threedified.threedishapes_hooks.PlantSwayHook;
import com.genesiz.hexacreatecore.threedified.threedishapes_hooks.SodiumSectionRebuildHelper;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.UnderwaterCausticVolumetricHook;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
public abstract class ClientBlockChangeAmbianceMixin {

  @Inject(method = "setBlocksDirty", at = @At("HEAD"))
  private void hexacreatecore$onClientBlockUpdated(BlockPos pos, BlockState oldState, BlockState newState, CallbackInfo ci) {
    if (SodiumSectionRebuildHelper.isInternalRebuild || oldState == newState) return;

    boolean affectLeaves = oldState.is(BlockTags.LEAVES) || newState.is(BlockTags.LEAVES)
      || (oldState.canOcclude() != newState.canOcclude());
    boolean affectPlants = PlantSwayHook.isSwayingPlant(oldState) || PlantSwayHook.isSwayingPlant(newState);
    boolean affectWater = oldState.getFluidState().is(FluidTags.WATER) || newState.getFluidState().is(FluidTags.WATER)
      || (oldState.canOcclude() != newState.canOcclude());

    if (!affectLeaves && !affectPlants && !affectWater) return;

    int cx = pos.getX() >> 4;
    int cz = pos.getZ() >> 4;
    invalidateSelected(cx, cz, affectLeaves, affectPlants, affectWater);

    int lx = pos.getX() & 15;
    int lz = pos.getZ() & 15;
    if (lx == 0) invalidateSelected(cx - 1, cz, affectLeaves, affectPlants, affectWater);
    else if (lx == 15) invalidateSelected(cx + 1, cz, affectLeaves, affectPlants, affectWater);

    if (lz == 0) invalidateSelected(cx, cz - 1, affectLeaves, affectPlants, affectWater);
    else if (lz == 15) invalidateSelected(cx, cz + 1, affectLeaves, affectPlants, affectWater);
  }

  private static void invalidateSelected(int cx, int cz, boolean leaves, boolean plants, boolean water) {
    if (leaves) LeafPatchSwayHook.invalidateChunk(cx, cz);
    if (plants) PlantSwayHook.invalidateChunk(cx, cz);
    if (water) WaterTideSurfaceHook.invalidateChunk(cx, cz);
    if (water) UnderwaterCausticVolumetricHook.invalidateChunk(cx, cz);
  }
}
