package com.genesiz.hexacreatecore.mixins.compat;

import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Field;
import java.util.Collection;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Mixin(targets = "net.caffeinemc.mods.sodium.client.config.builder.ConfigBuilderImpl", remap = false)
public abstract class SodiumConfigBuilderMixin {

  @Inject(method = "build", at = @At("HEAD"), require = 0)
  private void hexacreatecore$pruneEmptyModBuilders(CallbackInfoReturnable<Object> cir) {
    try {
      for (Field f : this.getClass().getDeclaredFields()) {
        f.setAccessible(true);
        if (f.get(this) instanceof Collection<?> col) {
          Iterator<?> it = col.iterator();
          while (it.hasNext()) {
            if (hexacreatecore$isModBuilderEmpty(it.next())) it.remove();
          }
        }
      }
    } catch (Throwable ignored) {}
  }

  @Unique
  private static boolean hexacreatecore$isModBuilderEmpty(Object modBuilder) {
    if (modBuilder == null) return true;
    try {
      for (Field f : modBuilder.getClass().getDeclaredFields()) {
        f.setAccessible(true);
        Object val = f.get(modBuilder);
        if (val instanceof Collection<?> col && !col.isEmpty()) return false;
        if (val instanceof Map<?, ?> map && !map.isEmpty()) return false;
      }
      return true;
    } catch (Throwable t) {
      return false;
    }
  }

  @Inject(
    method = "registerModOptions(Ljava/lang/String;)Lnet/caffeinemc/mods/sodium/api/config/structure/ModOptionsBuilder;",
    at = @At("HEAD"),
    cancellable = true,
    require = 0
  )
  private void hexacreatecore$registerModOptionsSafely(String modId, CallbackInfoReturnable<Object> cir) {
    Optional<? extends ModContainer> container = hexacreatecore$findContainerFuzzy(ModList.get(), modId);
    String safeId = (modId != null && !modId.isBlank()) ? modId : "unknown";
    String displayName = container.map(c -> c.getModInfo().getDisplayName()).orElse(safeId);
    String version = container.map(c -> c.getModInfo().getVersion().toString()).orElse("1.0.0");
    try {
      var threeArg = this.getClass().getMethod("registerModOptions", String.class, String.class, String.class);
      cir.setReturnValue(threeArg.invoke(this, safeId, displayName, version));
    } catch (ReflectiveOperationException e) {
      throw new RuntimeException(e);
    }
  }

  @Unique
  private static Optional<? extends ModContainer> hexacreatecore$findContainerFuzzy(ModList modList, String modId) {
    if (modList == null || modId == null || modId.isEmpty()) return Optional.empty();
    Optional<? extends ModContainer> exact = modList.getModContainerById(modId);
    if (exact.isPresent()) return exact;
    String lower = modId.toLowerCase(Locale.ROOT);
    Optional<? extends ModContainer> byLower = modList.getModContainerById(lower);
    if (byLower.isPresent()) return byLower;
    Optional<? extends ModContainer> byHyphen = modList.getModContainerById(lower.replace('_', '-'));
    return byHyphen.isPresent() ? byHyphen : modList.getModContainerById(lower.replace('-', '_'));
  }
}

