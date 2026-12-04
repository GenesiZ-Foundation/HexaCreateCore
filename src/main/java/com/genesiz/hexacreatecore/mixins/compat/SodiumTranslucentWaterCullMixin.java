package com.genesiz.hexacreatecore.mixins.compat;

import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVolumetricHook;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch;
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.LocalSectionIndex;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.WeakHashMap;

@Pseudo
@Mixin(value = DefaultChunkRenderer.class, remap = false)
public abstract class SodiumTranslucentWaterCullMixin {

  @Unique
  private static final WeakHashMap<MultiDrawBatch, Integer> HEXACREATECORE$BATCH_REVISIONS = new WeakHashMap<>();

  @WrapOperation(
      method = "render(Lnet/caffeinemc/mods/sodium/client/render/chunk/ChunkRenderMatrices;Lnet/caffeinemc/mods/sodium/client/gl/device/CommandList;Lnet/caffeinemc/mods/sodium/client/render/chunk/lists/ChunkRenderListIterable;Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;Lnet/caffeinemc/mods/sodium/client/render/viewport/CameraTransform;Z)V",
      at = @At(
          value = "INVOKE",
          target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/region/RenderRegion;getCachedBatch(Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;)Lnet/caffeinemc/mods/sodium/client/gl/device/MultiDrawBatch;"
      ),
      remap = false
  )
  private MultiDrawBatch hexacreatecore$bypassCachedTranslucentBatch(
      RenderRegion region,
      TerrainRenderPass pass,
      Operation<MultiDrawBatch> original) {
    MultiDrawBatch batch = original.call(region, pass);
    if (batch != null && pass.isTranslucent()) {
      int rev = WaterTideVolumetricHook.getActiveSectionRevision();
      Integer prev = HEXACREATECORE$BATCH_REVISIONS.get(batch);
      if (prev == null || prev != rev) {
        HEXACREATECORE$BATCH_REVISIONS.put(batch, rev);
        batch.clear();
      }
    }
    return batch;
  }

  @WrapOperation(
      method = "fillCommandBuffer(Lnet/caffeinemc/mods/sodium/client/gl/device/MultiDrawBatch;Lnet/caffeinemc/mods/sodium/client/render/chunk/region/RenderRegion;Lnet/caffeinemc/mods/sodium/client/render/chunk/data/SectionRenderDataStorage;Lnet/caffeinemc/mods/sodium/client/render/chunk/lists/ChunkRenderList;Lnet/caffeinemc/mods/sodium/client/render/viewport/CameraTransform;Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;ZZ)V",
      at = {
          @At(
              value = "INVOKE",
              target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/DefaultChunkRenderer;addLocalIndexedDrawCommands(Lnet/caffeinemc/mods/sodium/client/gl/device/MultiDrawBatch;JI)V"
          ),
          @At(
              value = "INVOKE",
              target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/DefaultChunkRenderer;addSharedIndexedDrawCommands(Lnet/caffeinemc/mods/sodium/client/gl/device/MultiDrawBatch;JI)V"
          )
      },
      remap = false
  )
  private static void hexacreatecore$cullSuppressedWaterSectionDraw(
      MultiDrawBatch batch,
      long dataPtr,
      int visibleFaces,
      Operation<Void> original,
      @Local(argsOnly = true) RenderRegion region,
      @Local(argsOnly = true) TerrainRenderPass pass,
      @Local(ordinal = 3) int sectionIdx) {
    if (pass.isTranslucent()) {
      int sectionX = region.getChunkX() + LocalSectionIndex.unpackX(sectionIdx);
      int sectionY = region.getChunkY() + LocalSectionIndex.unpackY(sectionIdx);
      int sectionZ = region.getChunkZ() + LocalSectionIndex.unpackZ(sectionIdx);
      if (WaterTideVolumetricHook.isSectionActivelyRendered(sectionX, sectionY, sectionZ)) {
        return;
      }
    }
    original.call(batch, dataPtr, visibleFaces);
  }
}
