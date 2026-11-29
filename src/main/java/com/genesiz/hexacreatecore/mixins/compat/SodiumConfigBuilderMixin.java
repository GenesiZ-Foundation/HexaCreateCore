package com.genesiz.hexacreatecore.mixins.compat;

import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Locale;
import java.util.Optional;

@Mixin(targets = "net.caffeinemc.mods.sodium.client.config.builder.ConfigBuilderImpl", remap = false)
public abstract class SodiumConfigBuilderMixin {

  @Unique
  private static final Logger HEXA_COMPAT_LOG = LoggerFactory.getLogger("HexaCreateCore/Compat");

  @Inject(
    method = "registerModOptions(Ljava/lang/String;)Lnet/caffeinemc/mods/sodium/api/config/structure/ModOptionsBuilder;",
    at = @At("HEAD"),
    cancellable = true,
    require = 0
  )
  private void hexacreatecore$registerModOptionsSafely(String modId, CallbackInfoReturnable<Object> cir) {
    ModList modList = ModList.get();
    Optional<? extends ModContainer> container = hexacreatecore$findContainerFuzzy(modList, modId);

    String safeId = (modId != null && !modId.isBlank()) ? modId : "unknown";
    String displayName;
    String version;

    if (container.isPresent()) {
      IModInfo info = container.get().getModInfo();
      displayName = info.getDisplayName();
      version = info.getVersion().toString();
    } else {
      displayName = hexacreatecore$prettifyModId(safeId);
      version = "1.0.0";
      HEXA_COMPAT_LOG.warn(
        "[Compat] Mod '{}' not found in NeoForge ModList during Sodium config registration; registering fallback tab '{}'.",
        safeId, displayName
      );
    }

    try {
      var threeArg = this.getClass().getMethod("registerModOptions", String.class, String.class, String.class);
      cir.setReturnValue(threeArg.invoke(this, safeId, displayName, version));
    } catch (ReflectiveOperationException e) {
      throw new RuntimeException("Failed to invoke ConfigBuilderImpl.registerModOptions(String, String, String)", e);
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
    if (byHyphen.isPresent()) return byHyphen;

    return modList.getModContainerById(lower.replace('-', '_'));
  }

  @Unique
  private static String hexacreatecore$prettifyModId(String modId) {
    String[] parts = modId.replace('-', '_').split("_");
    StringBuilder sb = new StringBuilder();
    for (String part : parts) {
      if (part.isEmpty()) continue;
      if (!sb.isEmpty()) sb.append(' ');
      sb.append(Character.toUpperCase(part.charAt(0)));
      if (part.length() > 1) sb.append(part.substring(1));
    }
    return sb.isEmpty() ? modId : sb.toString();
  }
}
