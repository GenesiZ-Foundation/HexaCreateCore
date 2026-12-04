package com.genesiz.hexacreatecore.mixins.compat;

import com.genesiz.hexacreatecore.threedified.shaders.hooks.WaterTideSurfaceHook;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.particle.Particle;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "com.leclowndu93150.wakes.particle.custom.SplashPlaneParticle", remap = false)
public abstract class WakesSplashPlaneCompatMixin {

  @Redirect(
    method = "translateMatrix(Lnet/neoforged/neoforge/client/event/RenderLevelStageEvent;Lcom/mojang/blaze3d/vertex/PoseStack;)V",
    at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V"),
    require = 0
  )
  private void hexacreatecore$snapSplashPlaneToTide(
    PoseStack poseStack, float relX, float relY, float relZ,
    RenderLevelStageEvent event, PoseStack ignored
  ) {
    if ((Object) this instanceof Particle particle) {
      Vec3 camPos = event.getCamera().getPosition();
      double wx = camPos.x + relX;
      double baseWaterY = camPos.y + relY;
      double wz = camPos.z + relZ;
      float tideY = WaterTideSurfaceHook.sampleTideRenderY(wx, baseWaterY, wz);
      poseStack.translate(relX, (float) (tideY - camPos.y), relZ);
      return;
    }
    poseStack.translate(relX, relY, relZ);
  }
}
