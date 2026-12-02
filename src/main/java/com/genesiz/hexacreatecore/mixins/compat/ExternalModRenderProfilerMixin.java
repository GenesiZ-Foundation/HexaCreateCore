package com.genesiz.hexacreatecore.mixins.compat;

import com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.IdentityHashMap;
import java.util.Set;

public final class ExternalModRenderProfilerMixin {

  public record ModEntry(boolean external, String category, String simpleName) {}

  public static final Set<String> CORE_MODULES = Set.of(
    "minecraft", "neoforge", "hexacreatecore", "java.base"
  );

  public static final IdentityHashMap<Class<?>, ModEntry> CLASS_CACHE = new IdentityHashMap<>(256);

  public static ModEntry resolve(Class<?> cls) {
    ModEntry cached = CLASS_CACHE.get(cls);
    if (cached != null) return cached;

    String modName = cls.getModule().getName();
    if (modName == null || CORE_MODULES.contains(modName)) {
      ModEntry entry = new ModEntry(false, "", "");
      CLASS_CACHE.put(cls, entry);
      return entry;
    }

    String category = ThreedifiedProfiler.resolveModCategory(modName);
    String simple = cls.getSimpleName();
    if (simple.isEmpty()) simple = modName;
    ModEntry entry = new ModEntry(true, category, simple);
    CLASS_CACHE.put(cls, entry);
    return entry;
  }

  @Mixin(BlockEntityRenderDispatcher.class)
  public static abstract class BlockEntityModProf {

    @Unique private static long hexacreatecore$beStart;
    @Unique private static ModEntry hexacreatecore$beActive;
    @Unique private static String hexacreatecore$beWatchedName;

    @Inject(method = "render", at = @At("HEAD"))
    private <E extends BlockEntity> void hexacreatecore$preRenderBe(
      E blockEntity, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, CallbackInfo ci
    ) {
      if (blockEntity == null) return;
      var block = blockEntity.getBlockState().getBlock();
      boolean watched = ThreedifiedProfiler.isWatched(block);
      ModEntry entry = resolve(blockEntity.getClass());
      if (entry.external() || watched) {
        hexacreatecore$beActive = entry.external() ? entry : null;
        hexacreatecore$beWatchedName = watched ? block.getName().getString() : null;
        hexacreatecore$beStart = ThreedifiedProfiler.start();
      } else {
        hexacreatecore$beActive = null;
        hexacreatecore$beWatchedName = null;
      }
    }

    @Inject(method = "render", at = @At("RETURN"))
    private <E extends BlockEntity> void hexacreatecore$postRenderBe(
      E blockEntity, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, CallbackInfo ci
    ) {
      ModEntry active = hexacreatecore$beActive;
      String watchedName = hexacreatecore$beWatchedName;
      if (active != null || watchedName != null) {
        long start = hexacreatecore$beStart;
        hexacreatecore$beActive = null;
        hexacreatecore$beWatchedName = null;
        if (active != null) {
          ThreedifiedProfiler.stop(active.simpleName(), active.category(), start);
        }
        if (watchedName != null) {
          ThreedifiedProfiler.stop(watchedName, ThreedifiedProfiler.CAT_WATCHED, start);
        }
      }
    }
  }

  @Mixin(EntityRenderDispatcher.class)
  public static abstract class EntityModProf {

    @Unique private static long hexacreatecore$entStart;
    @Unique private static ModEntry hexacreatecore$entActive;
    @Unique private static String hexacreatecore$entWatchedName;

    @Inject(method = "render", at = @At("HEAD"))
    private <E extends Entity> void hexacreatecore$preRenderEntity(
      E entity, double x, double y, double z, float rotationYaw, float partialTicks,
      PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, CallbackInfo ci
    ) {
      if (entity == null) return;
      var type = entity.getType();
      boolean watched = ThreedifiedProfiler.isWatched(type);
      ModEntry entry = resolve(entity.getClass());
      if (entry.external() || watched) {
        hexacreatecore$entActive = entry.external() ? entry : null;
        hexacreatecore$entWatchedName = watched ? type.getDescription().getString() : null;
        hexacreatecore$entStart = ThreedifiedProfiler.start();
      } else {
        hexacreatecore$entActive = null;
        hexacreatecore$entWatchedName = null;
      }
    }

    @Inject(method = "render", at = @At("RETURN"))
    private <E extends Entity> void hexacreatecore$postRenderEntity(
      E entity, double x, double y, double z, float rotationYaw, float partialTicks,
      PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, CallbackInfo ci
    ) {
      ModEntry active = hexacreatecore$entActive;
      String watchedName = hexacreatecore$entWatchedName;
      if (active != null || watchedName != null) {
        long start = hexacreatecore$entStart;
        hexacreatecore$entActive = null;
        hexacreatecore$entWatchedName = null;
        if (active != null) {
          ThreedifiedProfiler.stop(active.simpleName(), active.category(), start);
        }
        if (watchedName != null) {
          ThreedifiedProfiler.stop(watchedName, ThreedifiedProfiler.CAT_WATCHED, start);
        }
      }
    }
  }
}
