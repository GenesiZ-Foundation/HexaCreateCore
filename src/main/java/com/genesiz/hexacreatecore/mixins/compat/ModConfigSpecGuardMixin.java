package com.genesiz.hexacreatecore.mixins.compat;

import net.neoforged.neoforge.common.ModConfigSpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Mixin(value = ModConfigSpec.ConfigValue.class, remap = false)
public abstract class ModConfigSpecGuardMixin<T> {

  @Unique
  private static final Logger HEXA_COMPAT_LOG = LoggerFactory.getLogger("HexaCreateCore/Compat");

  @Unique
  private static final Set<String> WARNED_PATHS = ConcurrentHashMap.newKeySet();

  @Shadow
  public abstract T getDefault();

  @Shadow
  public abstract java.util.List<String> getPath();

  @Inject(method = "get", at = @At("HEAD"), cancellable = true, require = 0)
  private void hexacreatecore$fallbackToDefaultIfUnloaded(CallbackInfoReturnable<T> cir) {
    try {
      // Probe getRaw() indirectly via reflection/field check or let get() run if loaded;
      // checking getDefault() first ensures we have a valid fallback ready.
      if (!hexacreatecore$isLoaded()) {
        String path = String.valueOf(this.getPath());
        if (WARNED_PATHS.add(path)) {
          HEXA_COMPAT_LOG.warn(
            "[Compat] Config value '{}' was read before config loaded; returning default value.",
            path
          );
        }
        cir.setReturnValue(this.getDefault());
      }
    } catch (Throwable ignored) {
    }
  }

  @Unique
  private boolean hexacreatecore$isLoaded() {
    try {
      var specField = ModConfigSpec.ConfigValue.class.getDeclaredField("spec");
      specField.setAccessible(true);
      Object spec = specField.get(this);
      if (spec instanceof ModConfigSpec mcs) {
        return mcs.isLoaded();
      }
    } catch (ReflectiveOperationException ignored) {
    }
    return true;
  }
}

