package com.genesiz.hexacreatecore.threedified.volumetrics.hooks;

import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.EndAuroraVolumetricDictionary;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

public final class EndAuroraVolumetricHook {

  private static final float AURORA_BASE_Y = 300.0f;
  // Shared magnetic field orientation so all aurora curtains flow in the exact same direction
  private static final float FIELD_YAW = 0.48f;

  private EndAuroraVolumetricHook() {}

  public static void render(
    PoseStack poseStack,
    MultiBufferSource bufferSource,
    Camera camera,
    float timeSeconds
  ) {
    Vec3 camPos = camera.getPosition();
    float relBaseY = AURORA_BASE_Y - (float) camPos.y;

    // Uniformly scale the sky dome into the camera's far plane so geometry never warps when turning
    float depthFar = Minecraft.getInstance().gameRenderer.getDepthFar();
    float safeMaxExtent = Math.max(115.0f, depthFar * 0.86f);
    float worldMaxExtent = 2400.0f;
    float scale = Math.min(1.0f, safeMaxExtent / worldMaxExtent);

    float nx = -Mth.sin(FIELD_YAW);
    float nz = Mth.cos(FIELD_YAW);

    // 4 parallel magnetic field curtains spaced cleanly along the normal vector (never intersect)
    float[] laneOffsets = { -680.0f, -190.0f, 310.0f, 840.0f };
    float[] spans       = { 2900.0f, 3200.0f, 3400.0f, 3700.0f };
    float[] heights     = { 440.0f,  490.0f,  520.0f,  560.0f };
    float[] thicknesses = { 46.0f,   56.0f,   64.0f,   74.0f };
    float[] waveAmps    = { 150.0f,  175.0f,  195.0f,  215.0f };
    float[] yBoosts     = { 15.0f,   0.0f,    18.0f,   36.0f };
    float[] phases      = { 0.10f,   0.35f,   0.62f,   0.88f };

    poseStack.pushPose();
    poseStack.scale(scale, scale, scale);

    for (int i = 0; i < laneOffsets.length; i++) {
      float offset = laneOffsets[i];
      boolean isLast = (i == laneOffsets.length - 1);

      VolumetricHook.bind(EndAuroraVolumetricDictionary.INSTANCE)
        .at(nx * offset, relBaseY + yBoosts[i], nz * offset)
        .autoFlush(isLast)
        .renderAuroraCurtain(
          poseStack, bufferSource,
          spans[i], heights[i],
          thicknesses[i], waveAmps[i],
          FIELD_YAW, phases[i],
          112, 3,
          safeMaxExtent, timeSeconds + i * 0.45f
        );
    }

    poseStack.popPose();
  }
}
