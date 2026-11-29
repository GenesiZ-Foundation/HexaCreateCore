package com.genesiz.hexacreatecore.mixins.compat;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Mixin(value = DeferredHolder.class, remap = false)
public abstract class DeferredHolderGuardMixin<R, T extends R> {

  @Unique
  private static final Logger HEXA_COMPAT_LOG = LoggerFactory.getLogger("HexaCreateCore/Compat");

  @Unique
  private static final Map<ResourceKey<?>, SoundEvent> FALLBACK_SOUNDS = new ConcurrentHashMap<>();

  @Shadow
  @Final
  protected ResourceKey<R> key;

  @Shadow
  public abstract boolean isBound();

  @Inject(method = "value", at = @At("HEAD"), cancellable = true, require = 0)
  @SuppressWarnings("unchecked")
  private void hexacreatecore$preventUnboundSoundCrash(CallbackInfoReturnable<T> cir) {
    if (!this.isBound() && this.key != null && Registries.SOUND_EVENT.equals(this.key.registryKey())) {
      SoundEvent fallback = FALLBACK_SOUNDS.computeIfAbsent(this.key, k -> {
        HEXA_COMPAT_LOG.warn(
          "[Compat] Mod accessed unbound SoundEvent DeferredHolder '{}'; providing fallback SoundEvent instead of crashing.",
          k.location()
        );
        return SoundEvent.createVariableRangeEvent(k.location());
      });
      cir.setReturnValue((T) fallback);
    }
  }
}
