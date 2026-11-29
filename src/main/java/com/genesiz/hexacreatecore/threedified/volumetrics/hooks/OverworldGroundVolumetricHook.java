package com.genesiz.hexacreatecore.threedified.volumetrics.hooks;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings;
import com.genesiz.hexacreatecore.threedified.volumetrics.renderers.UnifiedVolumetricEngine;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

public final class OverworldGroundVolumetricHook {

  private static final float BASE_MAX_CAM_DIST = 36.0f;

  private OverworldGroundVolumetricHook() {}

  public static void render(
    PoseStack poseStack,
    MultiBufferSource bufferSource,
    ClientLevel level,
    Camera camera,
    float timeSeconds
  ) {
    float distMult = AmbianceClientSettings.getVolumetricDistanceMultiplier();
    float maxCamDist = BASE_MAX_CAM_DIST * distMult;
    float maxCamDistSq = maxCamDist * maxCamDist;
    int gridRadius = Mth.ceil(maxCamDist / GroundCellCache.CELL_SPACING) + 1;

    Vec3 camPos = camera.getPosition();
    int centerCellX = Mth.floor(camPos.x / GroundCellCache.CELL_SPACING);
    int centerCellZ = Mth.floor(camPos.z / GroundCellCache.CELL_SPACING);

    Vector3f look = camera.getLookVector();
    float lookHorizSq = look.x * look.x + look.z * look.z;
    boolean checkCone = lookHorizSq > 0.08f;
    float invLookHoriz = checkCone ? Mth.invSqrt(lookHorizSq) : 0.0f;
    float fwdX = look.x * invLookHoriz;
    float fwdZ = look.z * invLookHoriz;

    GroundCellCache.beginFrame(level, 48);
    double maxYDelta = Math.max(96.0, maxCamDist * 0.65);
    float halfCell = GroundCellCache.CELL_SPACING * 0.5f;
    float outerBoundSq = (maxCamDist + 16.0f) * (maxCamDist + 16.0f);
    boolean anyRendered = false;

    for (int dz = -gridRadius; dz <= gridRadius; dz++) {
      int cellZ = centerCellZ + dz;
      float approxRelZ = (cellZ * GroundCellCache.CELL_SPACING + halfCell) - (float) camPos.z;

      for (int dx = -gridRadius; dx <= gridRadius; dx++) {
        int cellX = centerCellX + dx;
        float approxRelX = (cellX * GroundCellCache.CELL_SPACING + halfCell) - (float) camPos.x;

        float distSq = approxRelX * approxRelX + approxRelZ * approxRelZ;
        if (distSq >= outerBoundSq) continue;

        // Wide ~125-degree view-cone cull so peripheral patches at high FOV never pop out
        if (checkCone && distSq > 625.0f) {
          float dot = approxRelX * fwdX + approxRelZ * fwdZ;
          if (dot < 0.0f && (dot * dot) > (0.33f * distSq)) {
            continue;
          }
        }

        GroundCellCache.CachedCell cell = GroundCellCache.getOrBuild(level, cellX, cellZ);
        if (cell == null || cell.isEmpty()) continue;

        float relX = (float) (cell.worldX - camPos.x);
        float relZ = (float) (cell.worldZ - camPos.z);
        if ((relX * relX + relZ * relZ) >= maxCamDistSq) continue;
        if (Math.abs(cell.surfaceY - camPos.y) > maxYDelta) continue;

        if (!anyRendered) {
          anyRendered = true;
          RenderSystem.enableDepthTest();
          RenderSystem.enableBlend();
          RenderSystem.defaultBlendFunc();
          RenderSystem.disableCull();
          RenderSystem.depthMask(false);
        }

        UnifiedVolumetricEngine.renderCachedGroundVolume(
          poseStack, bufferSource,
          camPos.x, camPos.y, camPos.z,
          cell, maxCamDist,
          timeSeconds + cell.timeOffset,
          false
        );
      }
    }

    if (anyRendered) {
      if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
        bs.endBatch(RawGeometry.AMBIANCE_VOLUMETRIC);
      }
      RenderSystem.depthMask(true);
      RenderSystem.enableCull();
    }
  }
}
