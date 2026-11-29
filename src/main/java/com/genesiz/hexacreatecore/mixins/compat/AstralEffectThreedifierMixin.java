package com.genesiz.hexacreatecore.mixins.compat;

import com.genesiz.hexacreatecore.threedified.ThreedifiedLod;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;

@Mixin(targets = "hellfirepvp.astralsorcery.client.effect.EffectHandler", remap = false)
public abstract class AstralEffectThreedifierMixin {

  @Unique
  private static final Matrix4f HEXA_IDENTITY = new Matrix4f();

  @Unique
  private static int hexacreatecore$particleCounter = 0;

  @Redirect(
    method = "lambda$queueParticle$4",
    at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z"),
    require = 0
  )
  @SuppressWarnings({ "rawtypes", "unchecked" })
  private boolean hexacreatecore$throttleAstralParticles(List list, Object fxObj) {
    Minecraft mc = Minecraft.getInstance();
    if (mc == null || mc.player == null || fxObj == null) {
      return false;
    }

    try {
      var getBox = fxObj.getClass().getMethod("getRenderBoundingBox");
      if (getBox.invoke(fxObj) instanceof AABB box) {
        Vec3 camPos = mc.gameRenderer.getMainCamera().getPosition();
        float dx = (float) (box.getCenter().x - camPos.x);
        float dy = (float) (box.getCenter().y - camPos.y);
        float dz = (float) (box.getCenter().z - camPos.z);

        float lod = ThreedifiedLod.computeScreenLod(HEXA_IDENTITY, dx, dy, dz, 0.45f);
        if (lod <= 0.0f) {
          return false;
        }

        int stride = ThreedifiedLod.gridStep(lod);
        if (stride > 1 && (++hexacreatecore$particleCounter % stride) != 0) {
          return false;
        }
      }
    } catch (ReflectiveOperationException ignored) {
    }

    return list.add(fxObj);
  }
}
