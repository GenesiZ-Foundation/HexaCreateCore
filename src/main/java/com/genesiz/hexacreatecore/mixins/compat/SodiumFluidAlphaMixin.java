package com.genesiz.hexacreatecore.mixins.compat;

import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVolumetricHook;
import net.caffeinemc.mods.sodium.client.model.color.ColorProvider;
import net.caffeinemc.mods.sodium.client.model.light.LightPipeline;
import net.caffeinemc.mods.sodium.client.model.quad.ModelQuadViewMutable;
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.buffers.ChunkModelBuilder;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.DefaultFluidRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.material.Material;
import net.caffeinemc.mods.sodium.client.render.chunk.translucent_sorting.TranslucentGeometryCollector;
import net.caffeinemc.mods.sodium.client.world.LevelSlice;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(value = DefaultFluidRenderer.class, remap = false)
public abstract class SodiumFluidAlphaMixin {

  @Shadow(remap = false)
  private int[] quadColors;

  @Unique
  private boolean hexacreatecore$suppressFluidAlpha;

  @Inject(method = "render", at = @At("HEAD"), remap = false)
  private void hexacreatecore$beginFluidAlphaCheck(
      LevelSlice level,
      BlockState blockState,
      FluidState fluidState,
      BlockPos blockPos,
      BlockPos offsetPos,
      TranslucentGeometryCollector collector,
      ChunkModelBuilder buffers,
      Material material,
      ColorProvider<FluidState> colorProvider,
      TextureAtlasSprite[] sprites,
      CallbackInfo ci) {
    this.hexacreatecore$suppressFluidAlpha =
        fluidState.is(FluidTags.WATER)
            && WaterTideVolumetricHook.checkAndNotifyThreadWaterSuppressed();
  }

  @Inject(method = "updateQuad", at = @At("TAIL"), remap = false)
  private void hexacreatecore$zeroSuppressedFluidAlpha(
      ModelQuadViewMutable quad,
      LevelSlice level,
      BlockPos pos,
      LightPipeline lighter,
      Direction dir,
      ModelQuadFacing facing,
      float brightness,
      ColorProvider<FluidState> colorProvider,
      FluidState fluidState,
      CallbackInfo ci) {
    if (!this.hexacreatecore$suppressFluidAlpha) {
      return;
    }
    int[] colors = this.quadColors;
    for (int i = 0; i < colors.length; i++) {
      colors[i] &= 0x00FFFFFF;
    }
  }

  @Inject(method = "render", at = @At("RETURN"), remap = false)
  private void hexacreatecore$endFluidAlphaCheck(CallbackInfo ci) {
    this.hexacreatecore$suppressFluidAlpha = false;
  }
}
