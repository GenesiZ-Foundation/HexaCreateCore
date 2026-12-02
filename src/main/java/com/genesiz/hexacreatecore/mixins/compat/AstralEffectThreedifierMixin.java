package com.genesiz.hexacreatecore.mixins.compat;

import com.genesiz.hexacreatecore.astral_sorcery.AstralThreedifiedVfxRenderer;
import com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler;
import hellfirepvp.astralsorcery.client.effect.EffectHandler;
import hellfirepvp.astralsorcery.client.effect.EffectTemplate;
import hellfirepvp.astralsorcery.client.effect.EntityVisualFX;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

@Mixin(value = EffectHandler.class, remap = false)
public abstract class AstralEffectThreedifierMixin {

  @Shadow
  @Final
  private Map<EffectTemplate<?>, List<EntityVisualFX>> effects;

  @Unique
  private int hexacreatecore$lastRenderedFrame = -1;

  @Inject(method = "render", at = @At("HEAD"), cancellable = true)
  private void hexacreatecore$renderThreedifiedAstralVfx(
    Camera camera,
    Frustum frustum,
    Predicate<ParticleRenderType> renderTypePredicate,
    float partialTick,
    CallbackInfo ci
  ) {
    int frameId = System.identityHashCode(frustum) ^ Float.floatToIntBits(partialTick);
    if (this.hexacreatecore$lastRenderedFrame != frameId) {
      this.hexacreatecore$lastRenderedFrame = frameId;
      long t = ThreedifiedProfiler.start();
      try {
        AstralThreedifiedVfxRenderer.renderAllBatched(this.effects, camera, frustum, partialTick);
      } finally {
        ThreedifiedProfiler.stop("AstralVfx", t);
      }
    }
    ci.cancel();
  }
}
