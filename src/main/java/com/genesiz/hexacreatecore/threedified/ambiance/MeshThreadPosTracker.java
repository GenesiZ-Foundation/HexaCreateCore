package com.genesiz.hexacreatecore.threedified.ambiance;

import net.minecraft.core.BlockPos;
import net.neoforged.fml.loading.FMLEnvironment;

public final class MeshThreadPosTracker {

  private static final boolean IS_CLIENT = FMLEnvironment.dist.isClient();

  private static volatile boolean trackingEnabled = false;

  private static final ThreadLocal<Boolean> IS_MESH_THREAD = ThreadLocal.withInitial(() -> {
    if (!IS_CLIENT) return Boolean.FALSE;
    String name = Thread.currentThread().getName();
    return name.equals("Render thread")
        || name.startsWith("Chunk Render")
        || name.startsWith("Sodium")
        || name.startsWith("Worker-Main");
  });

  private static final ThreadLocal<Long> THREAD_WORLD_POS =
      ThreadLocal.withInitial(() -> Long.MIN_VALUE);

  private MeshThreadPosTracker() {}

  public static void setTrackingEnabled(boolean enabled) {
    trackingEnabled = enabled;
  }

  public static boolean isTrackingEnabled() {
    return trackingEnabled;
  }

  public static void record(int x, int y, int z) {
    if (!trackingEnabled || IS_MESH_THREAD.get() != Boolean.TRUE) {
      return;
    }
    if ((x & ~15) == 0 && (y & ~15) == 0 && (z & ~15) == 0) {
      long prev = THREAD_WORLD_POS.get();
      if (prev != Long.MIN_VALUE) {
        int px = BlockPos.getX(prev);
        int py = BlockPos.getY(prev);
        int pz = BlockPos.getZ(prev);
        if ((px & 15) == x && (py & 15) == y && (pz & 15) == z) {
          return;
        }
      }
    }
    THREAD_WORLD_POS.set(BlockPos.asLong(x, y, z));
  }

  public static long get() {
    return trackingEnabled ? THREAD_WORLD_POS.get() : Long.MIN_VALUE;
  }
}
