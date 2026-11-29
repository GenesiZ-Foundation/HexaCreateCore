package com.genesiz.hexacreatecore.mixins.compat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;

@Mixin(targets = "com.astemir.astemirlib.re.client.model.AstemirModelLoader", remap = false)
public abstract class AstemirModelLoaderMixin {

  @Unique
  private static final Logger HEXA_COMPAT_LOG = LoggerFactory.getLogger("HexaCreateCore/Compat");

  @Redirect(
    method = "lambda$reload$2",
    at = @At(value = "INVOKE", target = "Ljava/util/List;isEmpty()Z"),
    require = 0
  )
  private static boolean hexacreatecore$ignoreMissingVirtualModels(List<?> failedModels) {
    if (!failedModels.isEmpty()) {
      HEXA_COMPAT_LOG.warn(
        "[Compat] AstemirModelLoader skipped missing/virtual models instead of crashing: {}",
        failedModels
      );
      failedModels.clear();
    }
    return true;
  }
}
