package com.genesiz.hexacreatecore.threedified.threedishapes_hooks;

import net.minecraft.client.Minecraft;

public final class SodiumSectionRebuildHelper {
  public static volatile boolean isInternalRebuild = false;

  private SodiumSectionRebuildHelper() {}

  public static void markSectionDirtyImmediate(int sx, int sy, int sz) {
    Minecraft mc = Minecraft.getInstance();
    if (mc == null || mc.levelRenderer == null) return;

    int minX = sx << 4;
    int minY = sy << 4;
    int minZ = sz << 4;
    isInternalRebuild = true;
    try {
      mc.levelRenderer.setBlocksDirty(minX, minY, minZ, minX + 15, minY + 15, minZ + 15);
    } finally {
      isInternalRebuild = false;
    }
  }
}

