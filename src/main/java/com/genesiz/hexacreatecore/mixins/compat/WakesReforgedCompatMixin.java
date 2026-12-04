package com.genesiz.hexacreatecore.mixins.compat;

import com.genesiz.hexacreatecore.threedified.shaders.hooks.WaterTideSurfaceHook;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

@Pseudo
@Mixin(targets = "com.leclowndu93150.wakes.render.WakeRenderer", remap = false)
public abstract class WakesReforgedCompatMixin {

  @Unique private static boolean hexacreatecore$init;
  @Unique private static Field hexacreatecore$posField;
  @Unique private static Field hexacreatecore$dimField;
  @Unique private static Method hexacreatecore$offsetMethod;

  @Redirect(
    method = "render(Lorg/joml/Matrix4f;Lnet/minecraft/client/Camera;Lcom/leclowndu93150/wakes/simulation/Brick;Lnet/minecraft/world/level/Level;F)V",
    at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/BufferUploader;drawWithShader(Lcom/mojang/blaze3d/vertex/MeshData;)V"),
    require = 0
  )
  private static void hexacreatecore$drawSubdividedWakeMesh(
    MeshData origMesh,
    Matrix4f mat, Camera camera, @Coerce Object brick, Level level, float partialTick
  ) {
    try {
      if (!hexacreatecore$init) {
        hexacreatecore$posField = brick.getClass().getField("pos");
        hexacreatecore$dimField = brick.getClass().getField("dim");
        Class<?> hCls = Class.forName("com.leclowndu93150.wakes.render.water.ShaderWaterHeight");
        hexacreatecore$offsetMethod = hCls.getMethod("offset");
        hexacreatecore$init = true;
      }

      Vec3 brickPos = (Vec3) hexacreatecore$posField.get(brick);
      int dim = hexacreatecore$dimField.getInt(brick);
      if (dim <= 0 || !WaterTideSurfaceHook.isTideVisualActiveAt(brickPos.x + dim * 0.5, brickPos.z + dim * 0.5)) {
        BufferUploader.drawWithShader(origMesh);
        return;
      }

      origMesh.close();

      Vec3 cam = camera.getPosition();
      int bx0 = Mth.floor(brickPos.x);
      int bz0 = Mth.floor(brickPos.z);
      float shaderOff = (float) hexacreatecore$offsetMethod.invoke(null);
      float baseWaterY = (float) (brickPos.y + 0.8888889f + shaderOff);
      float invDim = 1.0f / dim;
      float bias = 0.015f;

      BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
      for (int gz = 0; gz < dim; gz++) {
        int wz = bz0 + gz;
        float v0 = gz * invDim, v1 = (gz + 1) * invDim;
        float z0 = (float) (wz - cam.z), z1 = z0 + 1.0f;
        for (int gx = 0; gx < dim; gx++) {
          int wx = bx0 + gx;
          float u0 = gx * invDim, u1 = (gx + 1) * invDim;
          float x0 = (float) (wx - cam.x), x1 = x0 + 1.0f;

          float y00 = (float) (WaterTideSurfaceHook.sampleTideCornerExact(wx,     wz,     baseWaterY) + bias - cam.y);
          float y01 = (float) (WaterTideSurfaceHook.sampleTideCornerExact(wx,     wz + 1, baseWaterY) + bias - cam.y);
          float y11 = (float) (WaterTideSurfaceHook.sampleTideCornerExact(wx + 1, wz + 1, baseWaterY) + bias - cam.y);
          float y10 = (float) (WaterTideSurfaceHook.sampleTideCornerExact(wx + 1, wz,     baseWaterY) + bias - cam.y);

          bb.addVertex(mat, x0, y00, z0).setUv(u0, v0).setColor(255, 255, 255, 255);
          bb.addVertex(mat, x0, y01, z1).setUv(u0, v1).setColor(255, 255, 255, 255);
          bb.addVertex(mat, x1, y11, z1).setUv(u1, v1).setColor(255, 255, 255, 255);
          bb.addVertex(mat, x1, y10, z0).setUv(u1, v0).setColor(255, 255, 255, 255);
        }
      }

      MeshData subMesh = bb.build();
      if (subMesh != null) {
        BufferUploader.drawWithShader(subMesh);
      }
    } catch (Throwable ignored) {
      BufferUploader.drawWithShader(origMesh);
    }
  }
}
