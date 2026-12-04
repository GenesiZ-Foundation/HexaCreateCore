package com.genesiz.hexacreatecore.threedified.shaders.hooks;

import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVolumetricHook;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;

public final class WaterTideSurfaceHook {

  private WaterTideSurfaceHook() {}

  public static void clear() {
    WaterTideVolumetricHook.clear();
  }

  public static void invalidateChunk(int cx, int cz) {
    WaterTideVolumetricHook.invalidateChunk(cx, cz);
  }

  public static float computeTideOffset(ClientLevel level, float partialTick) {
    return WaterTideVolumetricHook.computeTideOffset(level, partialTick);
  }

  public static void recordThreadBlockPos(int x, int y, int z) {}

  public static boolean hasActiveRenderedSections() {
    return WaterTideVolumetricHook.hasActiveRenderedSections();
  }

  public static boolean isSectionActivelyRendered(int sectionX, int sectionY, int sectionZ) {
    return WaterTideVolumetricHook.isSectionActivelyRendered(sectionX, sectionY, sectionZ);
  }

  public static boolean isWaterSuppressed(long packedBlockPos) {
    return false;
  }

  public static boolean isWaterSuppressed(BlockPos pos) {
    return false;
  }

  public static boolean isCurrentThreadWaterSuppressed() {
    return WaterTideVolumetricHook.checkAndNotifyThreadWaterSuppressed();
  }

  public static boolean checkAndNotifyThreadWaterSuppressed() {
    return WaterTideVolumetricHook.checkAndNotifyThreadWaterSuppressed();
  }

  public static boolean checkAndNotifyWaterSuppressed(BlockPos pos) {
    return false;
  }

  public static void render(
    PoseStack poseStack,
    MultiBufferSource bufferSource,
    ClientLevel level,
    Camera camera,
    float partialTick,
    float timeSeconds
  ) {
    WaterTideVolumetricHook.render(poseStack, bufferSource, level, camera, partialTick, timeSeconds);
  }

  public static boolean isTideVisualActiveAt(double wx, double wz) {
    return WaterTideVolumetricHook.isTideVisualActiveAt(wx, wz);
  }

  public static float sampleTideCornerExact(int cornerX, int cornerZ, float baseWaterY) {
    return WaterTideVolumetricHook.sampleTideCornerExact(cornerX, cornerZ, baseWaterY);
  }

  public static float sampleTideRenderY(double wx, double baseWaterY, double wz) {
    if (!isTideVisualActiveAt(wx, wz)) return (float) baseWaterY;
    int x0 = Mth.floor(wx);
    int z0 = Mth.floor(wz);
    float fx = (float) (wx - x0);
    float fz = (float) (wz - z0);
    float bY = (float) baseWaterY;
    float top = Mth.lerp(fx, sampleTideCornerExact(x0, z0, bY), sampleTideCornerExact(x0 + 1, z0, bY));
    float bot = Mth.lerp(fx, sampleTideCornerExact(x0, z0 + 1, bY), sampleTideCornerExact(x0 + 1, z0 + 1, bY));
    return Mth.lerp(fz, top, bot) + 0.015f;
  }
}
