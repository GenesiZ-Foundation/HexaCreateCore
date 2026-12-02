package com.genesiz.hexacreatecore.threedified.shaders.hooks;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings;
import com.genesiz.hexacreatecore.threedified.ambiance.AmbiancePlayerWake;
import com.genesiz.hexacreatecore.threedified.shaders.dictionaries.ShaderDictionary;
import com.genesiz.hexacreatecore.threedified.shaders.dictionaries.WaterTideShaderDictionary;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

public final class WaterTideSurfaceHook {

  private static final int CHUNK_SIZE = 16;
  private static final double WAVE_HEADING = 0.62;
  private static final ResourceLocation WATER_STILL_TEX = ResourceLocation.withDefaultNamespace("block/water_still");
  private static final ResourceLocation WATER_FLOW_TEX = ResourceLocation.withDefaultNamespace("block/water_flow");

  private static final int CORNER_STRIDE = 17;
  private static final int CORNER_COUNT = CORNER_STRIDE * CORNER_STRIDE;
  private static final int[] CORNER_STAMP = new int[CORNER_COUNT];
  private static final int[] CORNER_Y_KEY = new int[CORNER_COUNT];
  private static final int[] CORNER_COL = new int[CORNER_COUNT];
  private static final float[] CORNER_REL_Y = new float[CORNER_COUNT];
  private static int cornerEvalStamp = 1;

  private static final Map<Long, PackedTideChunk> CHUNKS = new HashMap<>(256);
  private static final LongOpenHashSet RENDER_CHUNK_KEYS = new LongOpenHashSet(128);
  private static final BlockPos.MutableBlockPos LIGHT_PROBE = new BlockPos.MutableBlockPos();
  private static final LongOpenHashSet PENDING_DIRTY_SECTIONS = new LongOpenHashSet(64);
  private static final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap DELAYED_DIRTY_SECTIONS =
    new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap(64);
  private static final ThreadLocal<Long> THREAD_WORLD_POS = ThreadLocal.withInitial(() -> Long.MIN_VALUE);
  private static final java.util.concurrent.ConcurrentHashMap<Long, Long> SECTION_MESH_STATUS =
    new java.util.concurrent.ConcurrentHashMap<>(128);

  private static volatile Thread mainRenderThread = null;
  private static volatile int renderFrameCount = 0;
  private static volatile LongSet trackedTideSections = LongSets.EMPTY_SET;
  private static volatile LongSet activeRenderedSections = LongSets.EMPTY_SET;

  private static ClientLevel cachedLevel = null;
  private static double lastEvalX = Double.NaN;
  private static double lastEvalZ = Double.NaN;
  private static float lastTideRadius = 0.0f;
  private static volatile LongSet suppressedWaterBlocks = LongSets.EMPTY_SET;



  private WaterTideSurfaceHook() {}

  public static void clear() {
    CHUNKS.clear();
    RENDER_CHUNK_KEYS.clear();
    PENDING_DIRTY_SECTIONS.clear();
    DELAYED_DIRTY_SECTIONS.clear();
    SECTION_MESH_STATUS.clear();
    suppressedWaterBlocks = LongSets.EMPTY_SET;
    trackedTideSections = LongSets.EMPTY_SET;
    activeRenderedSections = LongSets.EMPTY_SET;
    cachedLevel = null;
    lastEvalX = Double.NaN;
    lastEvalZ = Double.NaN;
    lastTideRadius = 0.0f;
  }

  public static void recordThreadBlockPos(int x, int y, int z) {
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

  public static boolean hasActiveRenderedSections() {
    return !activeRenderedSections.isEmpty();
  }

  public static boolean isSectionActivelyRendered(int sectionX, int sectionY, int sectionZ) {
    LongSet set = activeRenderedSections;
    return !set.isEmpty() && set.contains(SectionPos.asLong(sectionX, sectionY, sectionZ));
  }

  public static boolean isWaterSuppressed(long packedBlockPos) {
    return suppressedWaterBlocks.contains(packedBlockPos);
  }

  public static boolean isWaterSuppressed(BlockPos pos) {
    return suppressedWaterBlocks.contains(pos.asLong());
  }

  public static boolean isCurrentThreadWaterSuppressed() {
    long pos = THREAD_WORLD_POS.get();
    return pos != Long.MIN_VALUE && suppressedWaterBlocks.contains(pos);
  }

  public static boolean checkAndNotifyThreadWaterSuppressed() {
    long pos = THREAD_WORLD_POS.get();
    if (pos == Long.MIN_VALUE) return false;
    boolean suppressed = suppressedWaterBlocks.contains(pos);

    if (Thread.currentThread() != mainRenderThread) {
      long secKey = SectionPos.blockToSection(pos);
      if (trackedTideSections.contains(secKey)) {
        long packedStatus = (suppressed ? 1L : 0L) | (((long) (renderFrameCount + 1)) << 1);
        SECTION_MESH_STATUS.put(secKey, packedStatus);
      }
    }
    return suppressed;
  }

  public static void invalidateChunk(int cx, int cz) {
    markChunkDirtyAndQueueSections(cx, cz);
    markChunkDirtyAndQueueSections(cx - 1, cz);
    markChunkDirtyAndQueueSections(cx + 1, cz);
    markChunkDirtyAndQueueSections(cx, cz - 1);
    markChunkDirtyAndQueueSections(cx, cz + 1);
    lastEvalX = Double.NaN;
  }

  private static void markChunkDirtyAndQueueSections(int cx, int cz) {
    long key = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
    PackedTideChunk existing = CHUNKS.get(key);
    if (existing != null) {
      existing.needsRebuild = true;
      for (long secKey : existing.dirtySections) {
        PENDING_DIRTY_SECTIONS.add(secKey);
        DELAYED_DIRTY_SECTIONS.put(secKey, 12);
      }
    }
  }

  public static float computeTideOffset(ClientLevel level, float partialTick) {
    float dayTime = level.getTimeOfDay(partialTick);
    return Mth.sin(dayTime * Mth.TWO_PI * 2.0f) * 0.11f;
  }

  private static void flushPendingSectionRebuilds(int budget) {
    if (!DELAYED_DIRTY_SECTIONS.isEmpty()) {
      var delayedIt = DELAYED_DIRTY_SECTIONS.long2IntEntrySet().fastIterator();
      while (delayedIt.hasNext()) {
        var entry = delayedIt.next();
        int timer = entry.getIntValue() - 1;
        if (timer <= 0) {
          PENDING_DIRTY_SECTIONS.add(entry.getLongKey());
          delayedIt.remove();
        } else {
          entry.setValue(timer);
        }
      }
    }

    if (PENDING_DIRTY_SECTIONS.isEmpty() || budget <= 0) return;
    Iterator<Long> it = PENDING_DIRTY_SECTIONS.iterator();
    int rebuilt = 0;
    while (it.hasNext() && rebuilt < budget) {
      long secKey = it.next();
      it.remove();
      com.genesiz.hexacreatecore.threedified.threedishapes_hooks.SodiumSectionRebuildHelper
        .markSectionDirtyImmediate(SectionPos.x(secKey), SectionPos.y(secKey), SectionPos.z(secKey));
      rebuilt++;
    }
  }

  private static void deactivateAllTides() {
    if (!suppressedWaterBlocks.isEmpty()) {
      LongIterator it = RENDER_CHUNK_KEYS.iterator();
      while (it.hasNext()) {
        PackedTideChunk chunk = CHUNKS.get(it.nextLong());
        if (chunk != null && (chunk.active || chunk.visualActive)) {
          chunk.active = false;
          chunk.visualActive = false;
          chunk.transitionFrames = 0;
          chunk.warmupFrames = 0;
          for (long secKey : chunk.dirtySections) {
            PENDING_DIRTY_SECTIONS.add(secKey);
          }
        }
      }
      suppressedWaterBlocks = LongSets.EMPTY_SET;
      activeRenderedSections = LongSets.EMPTY_SET;
      DELAYED_DIRTY_SECTIONS.clear();
      lastEvalX = Double.NaN;
    }
  }

  private static void evictFarChunks(int centerChunkX, int centerChunkZ, int keepRadius) {
    Iterator<Map.Entry<Long, PackedTideChunk>> it = CHUNKS.entrySet().iterator();
    while (it.hasNext()) {
      Map.Entry<Long, PackedTideChunk> entry = it.next();
      long key = entry.getKey();
      int cx = (int) (key >> 32);
      int cz = (int) key;
      PackedTideChunk chunk = entry.getValue();
      if (!chunk.active && !chunk.visualActive
          && (Math.abs(cx - centerChunkX) > keepRadius || Math.abs(cz - centerChunkZ) > keepRadius)) {
        it.remove();
        RENDER_CHUNK_KEYS.remove(key);
        for (long secKey : chunk.waterSections) {
          SECTION_MESH_STATUS.remove(secKey);
        }
      }
    }
  }

  public static void render(
    PoseStack poseStack,
    MultiBufferSource bufferSource,
    ClientLevel level,
    Camera camera,
    float partialTick,
    float timeSeconds
  ) {
    if (mainRenderThread == null) {
      mainRenderThread = Thread.currentThread();
    }
    int currentFrame = ++renderFrameCount;

    float rawTideRadius = AmbianceClientSettings.getTideRadius();
    if (rawTideRadius <= 0.0f || !level.dimensionType().hasSkyLight()) {
      deactivateAllTides();
      flushPendingSectionRebuilds(24);
      lastTideRadius = 0.0f;
      return;
    }

    if (level != cachedLevel) {
      clear();
      cachedLevel = level;
    }

    Vec3 camPos = camera.getPosition();
    LIGHT_PROBE.set(Mth.floor(camPos.x), Mth.floor(camPos.y), Mth.floor(camPos.z));
    if (camPos.y < (level.getSeaLevel() - 4.0) && level.getBrightness(LightLayer.SKY, LIGHT_PROBE) == 0) {
      deactivateAllTides();
      flushPendingSectionRebuilds(24);
      return;
    }

    float tideRadius = Math.min(rawTideRadius, 48.0f);
    int chunkRadius = Math.max(1, Mth.ceil((tideRadius + 8.0f) / CHUNK_SIZE));
    int centerChunkX = Mth.floor(camPos.x) >> 4;
    int centerChunkZ = Mth.floor(camPos.z) >> 4;

    if (CHUNKS.size() > 256) {
      evictFarChunks(centerChunkX, centerChunkZ, chunkRadius + 3);
    }

    float tideOffset = computeTideOffset(level, partialTick);
    int buildBudget = 64;
    boolean builtOrRebuiltAny = false;

    for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
      int cz = centerChunkZ + dz;
      for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
        int cx = centerChunkX + dx;
        long key = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
        PackedTideChunk existing = CHUNKS.get(key);
        if (existing == null || existing.needsRebuild) {
          if (buildBudget <= 0) continue;
          var chunkSource = level.getChunkSource();
          if (chunkSource.getChunkNow(cx, cz) == null) continue;
          boolean neighborsReady = chunkSource.getChunkNow(cx - 1, cz) != null
              && chunkSource.getChunkNow(cx + 1, cz) != null
              && chunkSource.getChunkNow(cx, cz - 1) != null
              && chunkSource.getChunkNow(cx, cz + 1) != null;
          if (existing != null && !neighborsReady) continue;

          buildBudget--;
          PackedTideChunk built = buildPackedChunk(level, cx, cz);
          built.needsRebuild = !neighborsReady;
          if (existing != null) {
            built.active = existing.active;
            built.visualActive = existing.visualActive;
            built.transitionFrames = existing.transitionFrames;
            built.warmupFrames = existing.warmupFrames;
          }
          CHUNKS.put(key, built);
          if (built.count > 0 && (built.active || built.visualActive)) {
            RENDER_CHUNK_KEYS.add(key);
          }
          builtOrRebuiltAny = true;
        }
      }
    }

    double moveDx = camPos.x - lastEvalX;
    double moveDz = camPos.z - lastEvalZ;
    if (builtOrRebuiltAny || Double.isNaN(lastEvalX) || lastTideRadius != tideRadius || (moveDx * moveDx + moveDz * moveDz) >= 16.0) {
      lastEvalX = camPos.x;
      lastEvalZ = camPos.z;
      lastTideRadius = tideRadius;
      updateActiveWaterSuppression(centerChunkX, centerChunkZ, chunkRadius, camPos.x, camPos.z, tideRadius);
    }

    flushPendingSectionRebuilds(32);

    if (RENDER_CHUNK_KEYS.isEmpty()) {
      return;
    }

    float wakeMult = AmbianceClientSettings.getPlayerWakeMultiplier();
    boolean hasWake = AmbiancePlayerWake.valid && wakeMult > 0.0f;
    float wakeX = (float) AmbiancePlayerWake.posX;
    float wakeY = (float) AmbiancePlayerWake.posY;
    float wakeZ = (float) AmbiancePlayerWake.posZ;
    float wakeSpeed = AmbiancePlayerWake.horizSpeed * wakeMult;
    float wakeRadiusSq = Math.min(tideRadius * tideRadius, 28.0f * 28.0f);

    @SuppressWarnings("deprecation")
    var blockAtlas = Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS);
    TextureAtlasSprite waterSprite = blockAtlas.apply(WATER_STILL_TEX);
    TextureAtlasSprite flowSprite = blockAtlas.apply(WATER_FLOW_TEX);
    float u0 = waterSprite.getU0();
    float v0 = waterSprite.getV0();
    float u1 = waterSprite.getU1();
    float v1 = waterSprite.getV1();
    float fu0 = flowSprite.getU0();
    float fv0 = flowSprite.getV0();
    float fu1 = (flowSprite.getU0() + flowSprite.getU1()) * 0.5f;
    float fv1 = (flowSprite.getV0() + flowSprite.getV1()) * 0.5f;

    boolean anyRendered = false;
    Matrix4f mat = poseStack.last().pose();
    VertexConsumer vc = null;
    ShaderDictionary dict = WaterTideShaderDictionary.INSTANCE;

    LongIterator keyIt = RENDER_CHUNK_KEYS.iterator();
    while (keyIt.hasNext()) {
      long key = keyIt.nextLong();
      PackedTideChunk chunk = CHUNKS.get(key);
      if (chunk == null || chunk.count == 0) {
        keyIt.remove();
        continue;
      }

      float alphaMult = 1.0f;
      float yBias = 0.0f;

      if (chunk.active) {
        chunk.transitionFrames = 0;
        if (chunk.warmupFrames == 0) {
          chunk.warmupFrames = 1;
          chunk.visualActive = false;
          continue;
        }
        chunk.visualActive = true;
      } else if (chunk.visualActive) {
        boolean anySectionRestored = false;
        for (long secKey : chunk.waterSections) {
          Long status = SECTION_MESH_STATUS.get(secKey);
          if (status != null) {
            boolean meshedSuppressed = (status & 1L) != 0L;
            int readyFrame = (int) (status >>> 1);
            if (!meshedSuppressed && currentFrame >= readyFrame) {
              anySectionRestored = true;
              break;
            }
          }
        }
        if (anySectionRestored || chunk.transitionFrames > 0) {
          chunk.transitionFrames++;
          if (chunk.transitionFrames >= 2) {
            chunk.visualActive = false;
            chunk.transitionFrames = 0;
            chunk.warmupFrames = 0;
          } else {
            alphaMult = 0.35f;
            yBias = -0.004f;
          }
        } else {
          chunk.warmupFrames++;
          if (chunk.warmupFrames >= 6) {
            chunk.transitionFrames = 1;
          }
        }
      }

      if (!chunk.visualActive) {
        keyIt.remove();
        continue;
      }

      if (camPos.y < (chunk.minWaterY - 28.0) || camPos.y > (chunk.maxWaterY + 56.0)) {
        continue;
      }
      int cx = (int) (key >> 32);
      int cz = (int) key;
      float chunkRelX = (cx * CHUNK_SIZE + 8.0f) - (float) camPos.x;
      float chunkRelZ = (cz * CHUNK_SIZE + 8.0f) - (float) camPos.z;
      float chunkDistSq = chunkRelX * chunkRelX + chunkRelZ * chunkRelZ;
      if (!anyRendered) {
        anyRendered = true;
        vc = bufferSource.getBuffer(RawGeometry.AMBIANCE_WATER);
      }
      emitChunkWater(
        vc, mat, level, chunk,
        camPos.x, camPos.y - yBias, camPos.z,
        tideRadius, tideOffset, timeSeconds,
        hasWake && chunkDistSq < wakeRadiusSq,
        wakeX, wakeY, wakeZ, wakeSpeed,
        u0, v0, u1, v1,
        fu0, fv0, fu1, fv1,
        alphaMult,
        dict
      );
    }
    if (anyRendered && bufferSource instanceof MultiBufferSource.BufferSource bs) {
      bs.endBatch(RawGeometry.AMBIANCE_WATER);
    }
  }

  private static void updateActiveWaterSuppression(
    int centerChunkX,
    int centerChunkZ,
    int chunkRadius,
    double camX,
    double camZ,
    float tideRadius
  ) {
    LongOpenHashSet nextSuppressed = new LongOpenHashSet(2048);
    LongOpenHashSet nextDirtySections = new LongOpenHashSet(64);
    LongOpenHashSet nextTrackedSections = new LongOpenHashSet(128);
    LongOpenHashSet nextActiveSections = new LongOpenHashSet(128);
    float maxChunkDistSq = (tideRadius + 16.0f) * (tideRadius + 16.0f);

    for (var entry : CHUNKS.entrySet()) {
      PackedTideChunk chunk = entry.getValue();
      if (chunk == null || chunk.count == 0) continue;

      long key = entry.getKey();
      int cx = (int) (key >> 32);
      int cz = (int) key;

      boolean inRange = Math.abs(cx - centerChunkX) <= chunkRadius
          && Math.abs(cz - centerChunkZ) <= chunkRadius;

      if (inRange) {
        float relX = (cx * CHUNK_SIZE + 8.0f) - (float) camX;
        float relZ = (cz * CHUNK_SIZE + 8.0f) - (float) camZ;
        inRange = (relX * relX + relZ * relZ) <= maxChunkDistSq;
      }

      if (inRange != chunk.active) {
        chunk.active = inRange;
        chunk.transitionFrames = 0;
        chunk.warmupFrames = 0;
        RENDER_CHUNK_KEYS.add(key);
        for (long secKey : chunk.waterSections) {
          SECTION_MESH_STATUS.remove(secKey);
        }
        for (long secKey : chunk.dirtySections) {
          nextDirtySections.add(secKey);
          if (inRange) {
            DELAYED_DIRTY_SECTIONS.put(secKey, 3);
          }
        }
      }

      if (inRange || chunk.visualActive) {
        for (long secKey : chunk.waterSections) {
          nextTrackedSections.add(secKey);
        }
      }

      if (inRange) {
        RENDER_CHUNK_KEYS.add(key);
        for (long secKey : chunk.waterSections) {
          nextActiveSections.add(secKey);
        }
        long[] packed = chunk.suppressedPacked;
        for (int i = 0; i < packed.length; i++) {
          nextSuppressed.add(packed[i]);
        }
      }
    }

    activeRenderedSections = nextActiveSections;
    trackedTideSections = nextTrackedSections;
    suppressedWaterBlocks = nextSuppressed;
    PENDING_DIRTY_SECTIONS.addAll(nextDirtySections);
  }

  private static int applyAlphaScale(int argb, float alphaMult) {
    if (alphaMult >= 0.999f) return argb;
    int a = Math.round(((argb >>> 24) & 0xFF) * alphaMult);
    return (a << 24) | (argb & 0x00FFFFFF);
  }

  private static int sampleSurfaceLight(ClientLevel level, int wx, int wy, int wz) {
    LIGHT_PROBE.set(wx, wy + 1, wz);
    if (!level.getBlockState(LIGHT_PROBE).isSolidRender(level, LIGHT_PROBE)) {
      return LevelRenderer.getLightColor(level, LIGHT_PROBE);
    }
    int bestLight = 0;
    int[] ox = { -1, 1, 0, 0 };
    int[] oz = { 0, 0, -1, 1 };
    for (int d = 0; d < 4; d++) {
      LIGHT_PROBE.set(wx + ox[d], wy + 1, wz + oz[d]);
      if (!level.getBlockState(LIGHT_PROBE).isSolidRender(level, LIGHT_PROBE)) {
        int l = LevelRenderer.getLightColor(level, LIGHT_PROBE);
        if (l > bestLight) bestLight = l;
      }
    }
    if (bestLight != 0) return bestLight;
    LIGHT_PROBE.set(wx, wy, wz);
    return LevelRenderer.getLightColor(level, LIGHT_PROBE);
  }

  private static int shadeSideWaterColor(int topArgb) {
    int a = (topArgb >>> 24) & 0xFF;
    int r = Math.round(((topArgb >> 16) & 0xFF) * 0.84f);
    int g = Math.round(((topArgb >> 8) & 0xFF) * 0.86f);
    int b = Math.round((topArgb & 0xFF) * 0.88f);
    return (a << 24) | (r << 16) | (g << 8) | b;
  }

  private static void emitChunkWater(
    VertexConsumer vc,
    Matrix4f mat,
    ClientLevel level,
    PackedTideChunk chunk,
    double camX, double camY, double camZ,
    float tideRadius,
    float tideOffset,
    float timeSeconds,
    boolean checkWake,
    float wakeX, float wakeY, float wakeZ, float wakeSpeed,
    float u0, float v0, float u1, float v1,
    float fu0, float fv0, float fu1, float fv1,
    float alphaMult,
    ShaderDictionary dict
  ) {
    int[] wxArr = chunk.wx;
    int[] wzArr = chunk.wz;

    float[] baseYArr = chunk.baseWaterY;
    float[] groundYArr = chunk.groundTopY;
    float[] dropBotArr = chunk.dropBottomY;

    int[] biomeArr = chunk.biomeRgb;
    int[] lightArr = chunk.light;
    byte[] flagArr = chunk.flags;
    int count = chunk.count;

    if (!chunk.lightRefreshed && count > 0) {
      int firstIdx = 0;

      if (sampleSurfaceLight(level, wxArr[firstIdx], Mth.floor(baseYArr[firstIdx]), wzArr[firstIdx]) != 0) {
        chunk.lightRefreshed = true;

        for (int k = 0; k < count; k++) {
          int wy = Mth.floor(baseYArr[k]);
          int refreshed = sampleSurfaceLight(level, wxArr[k], wy, wzArr[k]);

          if (refreshed != 0) lightArr[k] = refreshed;
          LIGHT_PROBE.set(wxArr[k], wy, wzArr[k]);
          biomeArr[k] = BiomeColors.getAverageWaterColor(level, LIGHT_PROBE) & 0x00FFFFFF;
        }
      }
    }

    int stamp = ++cornerEvalStamp;

    if (stamp == 0) {
      Arrays.fill(CORNER_STAMP, 0);
      stamp = cornerEvalStamp = 1;
    }

    for (int i = 0; i < count; i++) {
      byte flags = flagArr[i];
      boolean isBeach = (flags & 1) != 0;
      boolean nearShore = (flags & 2) != 0;
      int dropMask = flags & 0x3C;
      boolean dropToWater = (flags & 64) != 0;
      int wx = wxArr[i];
      int wz = wzArr[i];

      float baseWaterY = baseYArr[i];
      float groundTopY = groundYArr[i];
      float x0 = (float) (wx - camX);
      float z0 = (float) (wz - camZ);
      float x1 = x0 + 1.0f;
      float z1 = z0 + 1.0f;

      int biomeRgb = biomeArr[i];
      int light = lightArr[i];

      if (isBeach) {
        long p00 = sampleWaterCorner(dict, wx,     wz,     baseWaterY, groundTopY, biomeRgb, true, true, camX, camY, camZ, tideRadius, tideOffset, timeSeconds, checkWake, wakeX, wakeY, wakeZ, wakeSpeed);
        long p10 = sampleWaterCorner(dict, wx + 1, wz,     baseWaterY, groundTopY, biomeRgb, true, true, camX, camY, camZ, tideRadius, tideOffset, timeSeconds, checkWake, wakeX, wakeY, wakeZ, wakeSpeed);
        long p01 = sampleWaterCorner(dict, wx,     wz + 1, baseWaterY, groundTopY, biomeRgb, true, true, camX, camY, camZ, tideRadius, tideOffset, timeSeconds, checkWake, wakeX, wakeY, wakeZ, wakeSpeed);
        long p11 = sampleWaterCorner(dict, wx + 1, wz + 1, baseWaterY, groundTopY, biomeRgb, true, true, camX, camY, camZ, tideRadius, tideOffset, timeSeconds, checkWake, wakeX, wakeY, wakeZ, wakeSpeed);

        int c11 = applyAlphaScale((int) (p11 >>> 32), alphaMult);
        int c01 = applyAlphaScale((int) (p01 >>> 32), alphaMult);
        int c00 = applyAlphaScale((int) (p00 >>> 32), alphaMult);
        int c10 = applyAlphaScale((int) (p10 >>> 32), alphaMult);

        if (((c11 | c01 | c00 | c10) >>> 24) <= 2) continue;

        RawGeometry.texturedVertex(vc, mat, x1, Float.intBitsToFloat((int) p11), z1, u1, v1, c11, light);
        RawGeometry.texturedVertex(vc, mat, x0, Float.intBitsToFloat((int) p01), z1, u0, v1, c01, light);
        RawGeometry.texturedVertex(vc, mat, x0, Float.intBitsToFloat((int) p00), z0, u0, v0, c00, light);
        RawGeometry.texturedVertex(vc, mat, x1, Float.intBitsToFloat((int) p10), z0, u1, v0, c10, light);
        continue;
      }
      int lx = wx & 15;
      int lz = wz & 15;

      int i00 = lz * CORNER_STRIDE + lx;
      int i10 = i00 + 1;
      int i01 = i00 + CORNER_STRIDE;
      int i11 = i01 + 1;
      int yKey = Mth.floor(baseWaterY * 8.0f);

      evalCachedCorner(i00, stamp, yKey, dict, wx,     wz,     baseWaterY, groundTopY, biomeRgb, nearShore, camX, camY, camZ, tideRadius, tideOffset, timeSeconds, checkWake, wakeX, wakeY, wakeZ, wakeSpeed);
      evalCachedCorner(i10, stamp, yKey, dict, wx + 1, wz,     baseWaterY, groundTopY, biomeRgb, nearShore, camX, camY, camZ, tideRadius, tideOffset, timeSeconds, checkWake, wakeX, wakeY, wakeZ, wakeSpeed);
      evalCachedCorner(i01, stamp, yKey, dict, wx,     wz + 1, baseWaterY, groundTopY, biomeRgb, nearShore, camX, camY, camZ, tideRadius, tideOffset, timeSeconds, checkWake, wakeX, wakeY, wakeZ, wakeSpeed);
      evalCachedCorner(i11, stamp, yKey, dict, wx + 1, wz + 1, baseWaterY, groundTopY, biomeRgb, nearShore, camX, camY, camZ, tideRadius, tideOffset, timeSeconds, checkWake, wakeX, wakeY, wakeZ, wakeSpeed);

      float y00 = CORNER_REL_Y[i00];
      float y10 = CORNER_REL_Y[i10];
      float y01 = CORNER_REL_Y[i01];
      float y11 = CORNER_REL_Y[i11];

      int c00 = applyAlphaScale(CORNER_COL[i00], alphaMult);
      int c10 = applyAlphaScale(CORNER_COL[i10], alphaMult);
      int c01 = applyAlphaScale(CORNER_COL[i01], alphaMult);
      int c11 = applyAlphaScale(CORNER_COL[i11], alphaMult);

      RawGeometry.texturedVertex(vc, mat, x1, y11, z1, u1, v1, c11, light);
      RawGeometry.texturedVertex(vc, mat, x0, y01, z1, u0, v1, c01, light);
      RawGeometry.texturedVertex(vc, mat, x0, y00, z0, u0, v0, c00, light);
      RawGeometry.texturedVertex(vc, mat, x1, y10, z0, u1, v0, c10, light);
      if (dropMask != 0) {
        float lowerWaterY = dropBotArr[i];
        float b00, b10, b01, b11;
        if (dropToWater) {
          b00 = Float.intBitsToFloat((int) sampleWaterCorner(dict, wx,     wz,     lowerWaterY, lowerWaterY, biomeRgb, false, true, camX, camY, camZ, tideRadius, tideOffset, timeSeconds, checkWake, wakeX, wakeY, wakeZ, wakeSpeed));
          b10 = Float.intBitsToFloat((int) sampleWaterCorner(dict, wx + 1, wz,     lowerWaterY, lowerWaterY, biomeRgb, false, true, camX, camY, camZ, tideRadius, tideOffset, timeSeconds, checkWake, wakeX, wakeY, wakeZ, wakeSpeed));
          b01 = Float.intBitsToFloat((int) sampleWaterCorner(dict, wx,     wz + 1, lowerWaterY, lowerWaterY, biomeRgb, false, true, camX, camY, camZ, tideRadius, tideOffset, timeSeconds, checkWake, wakeX, wakeY, wakeZ, wakeSpeed));
          b11 = Float.intBitsToFloat((int) sampleWaterCorner(dict, wx + 1, wz + 1, lowerWaterY, lowerWaterY, biomeRgb, false, true, camX, camY, camZ, tideRadius, tideOffset, timeSeconds, checkWake, wakeX, wakeY, wakeZ, wakeSpeed));
        } else {
          b00 = b10 = b01 = b11 = (float) (lowerWaterY - camY);
        }
        int sc00 = shadeSideWaterColor(c00);
        int sc10 = shadeSideWaterColor(c10);
        int sc01 = shadeSideWaterColor(c01);
        int sc11 = shadeSideWaterColor(c11);
        if ((dropMask & 4) != 0) {
          emitVerticalWaterEdge(vc, mat, x0, z0, y00, b00, sc00, x1, z0, y10, b10, sc10, fu0, fv0, fu1, fv1, light);
        }
        if ((dropMask & 8) != 0) {
          emitVerticalWaterEdge(vc, mat, x1, z1, y11, b11, sc11, x0, z1, y01, b01, sc01, fu0, fv0, fu1, fv1, light);
        }
        if ((dropMask & 16) != 0) {
          emitVerticalWaterEdge(vc, mat, x0, z1, y01, b01, sc01, x0, z0, y00, b00, sc00, fu0, fv0, fu1, fv1, light);
        }
        if ((dropMask & 32) != 0) {
          emitVerticalWaterEdge(vc, mat, x1, z0, y10, b10, sc10, x1, z1, y11, b11, sc11, fu0, fv0, fu1, fv1, light);
        }
      }
    }
  }


  private static void emitVerticalWaterEdge(
    VertexConsumer vc, Matrix4f mat,
    float ax, float az, float ayA, float byA, int colA,
    float bx, float bz, float ayB, float byB, int colB,
    float fu0, float fv0, float fu1, float fv1, int light
  ) {
    float diffA = ayA - byA;
    float diffB = ayB - byB;
    if (Math.abs(diffA) <= 0.002f && Math.abs(diffB) <= 0.002f) return;
    float span = Math.max(Math.abs(diffA), Math.abs(diffB));
    float fvEnd = Mth.lerp(Mth.clamp(span, 0.0f, 1.0f), fv0, fv1);
    if (diffA >= 0.0f && diffB >= 0.0f) {
      RawGeometry.texturedVertex(vc, mat, ax, ayA, az, fu0, fv0, colA, light);
      RawGeometry.texturedVertex(vc, mat, bx, ayB, bz, fu1, fv0, colB, light);
      RawGeometry.texturedVertex(vc, mat, bx, byB, bz, fu1, fvEnd, colB, light);
      RawGeometry.texturedVertex(vc, mat, ax, byA, az, fu0, fvEnd, colA, light);
    } else {
      RawGeometry.texturedVertex(vc, mat, ax, byA, az, fu0, fv0, colA, light);
      RawGeometry.texturedVertex(vc, mat, bx, byB, bz, fu1, fv0, colB, light);
      RawGeometry.texturedVertex(vc, mat, bx, ayB, bz, fu1, fvEnd, colB, light);
      RawGeometry.texturedVertex(vc, mat, ax, ayA, az, fu0, fvEnd, colA, light);
    }
  }
  private static void evalCachedCorner(
    int cacheIdx, int stamp, int yKey,
    ShaderDictionary dict,
    int cornerX, int cornerZ,
    float baseWaterY, float groundTopY,
    int biomeWaterRgb, boolean isNearShore,
    double camX, double camY, double camZ,
    float tideRadius, float tideOffset, float timeSeconds,
    boolean hasWake, float wakeX, float wakeY, float wakeZ, float wakeSpeed
  ) {
    if (CORNER_STAMP[cacheIdx] == stamp && CORNER_Y_KEY[cacheIdx] == yKey) {
      return;
    }
    long packed = sampleWaterCorner(
      dict, cornerX, cornerZ, baseWaterY, groundTopY,
      biomeWaterRgb, false, isNearShore,
      camX, camY, camZ, tideRadius, tideOffset, timeSeconds,
      hasWake, wakeX, wakeY, wakeZ, wakeSpeed
    );
    CORNER_COL[cacheIdx] = (int) (packed >>> 32);
    CORNER_REL_Y[cacheIdx] = Float.intBitsToFloat((int) packed);
    CORNER_STAMP[cacheIdx] = stamp;
    CORNER_Y_KEY[cacheIdx] = yKey;
  }
  private static long sampleWaterCorner(
    ShaderDictionary dict,
    int cornerX, int cornerZ,
    float baseWaterY, float groundTopY,
    int biomeWaterRgb, boolean isShoreBeach, boolean isNearShore,
    double camX, double camY, double camZ,
    float tideRadius, float tideOffset, float timeSeconds,
    boolean hasWake, float wakeX, float wakeY, float wakeZ, float wakeSpeed
  ) {
    float dx = (float) (cornerX - camX);
    float dz = (float) (cornerZ - camZ);
    float distSq = dx * dx + dz * dz;
    float fadeStart = Math.max(24.0f, tideRadius - 18.0f);
    float fadeEnd = Math.max(fadeStart + 4.0f, tideRadius - 3.0f);
    // Zero-trig fast-path for outer rim corners where tide & waves have tapered to 0
    if (!isShoreBeach && !hasWake && distSq >= fadeEnd * fadeEnd) {
      float renderY = (float) (baseWaterY + 0.004f - camY);
      int col = (biomeWaterRgb & 0x00FFFFFF) | 0xFF000000;
      return (((long) col) << 32) | (Float.floatToRawIntBits(renderY) & 0xFFFFFFFFL);
    }
    float dist = Mth.sqrt(distSq);
    float edgeT = Mth.clamp(1.0f - (dist - fadeStart) / (fadeEnd - fadeStart), 0.0f, 1.0f);
    edgeT = edgeT * edgeT * (3.0f - 2.0f * edgeT);
    float swash = Mth.sin((cornerX + cornerZ) * 0.34f - timeSeconds * 2.0f) * (0.036f * edgeT);
    float dynamicWaterY = baseWaterY + 0.004f + (tideOffset + swash) * edgeT;
    float minFloorY = Mth.floor(baseWaterY) + 0.05f;
    float maxCeilY = Mth.floor(baseWaterY) + 0.985f;
    if (dynamicWaterY < minFloorY) dynamicWaterY = minFloorY;
    if (dynamicWaterY > maxCeilY) dynamicWaterY = maxCeilY;
    float renderY;
    int baseRgb;
    int alpha;
    if (!isShoreBeach) {
      renderY = (float) (dynamicWaterY - camY);
      if (edgeT <= 0.001f) {
        baseRgb = biomeWaterRgb;
      } else {
        float radialT = isNearShore ? 0.56f : 0.14f;
        int foamSample = dict.sampleArgb((float) cornerX, (float) cornerZ, WAVE_HEADING, radialT, timeSeconds);
        float foamMix = (((foamSample >>> 24) & 0xFF) / 255.0f) * (isNearShore ? 0.55f : 0.14f) * edgeT;
        baseRgb = ShaderDictionary.lerpArgb(biomeWaterRgb, foamSample & 0x00FFFFFF, foamMix);
      }
      alpha = 255;
    } else {
      float submerge = dynamicWaterY - groundTopY;
      if (submerge >= 0.0f) {
        renderY = (float) (dynamicWaterY - camY);
        float radialT = Mth.clamp(0.76f - submerge * 0.65f, 0.44f, 0.78f);
        int foamSample = dict.sampleArgb((float) cornerX, (float) cornerZ, WAVE_HEADING, radialT, timeSeconds);
        float foamMix = (((foamSample >>> 24) & 0xFF) / 255.0f) * 0.65f;
        baseRgb = ShaderDictionary.lerpArgb(biomeWaterRgb, foamSample & 0x00FFFFFF, foamMix);
        alpha = Math.round(Mth.clamp(65.0f + submerge * 480.0f, 65.0f, 240.0f));
      } else if (submerge > -0.34f) {
        renderY = (float) (groundTopY + 0.006f - camY);
        int wetTint = dict.sampleArgb((float) cornerX, (float) cornerZ, WAVE_HEADING, 0.92f, timeSeconds);
        baseRgb = wetTint & 0x00FFFFFF;
        alpha = (wetTint >>> 24) & 0xFF;
      } else {
        renderY = (float) (groundTopY + 0.006f - camY);
        return Float.floatToRawIntBits(renderY) & 0xFFFFFFFFL;
      }
    }
    if (hasWake && Math.abs(baseWaterY - wakeY) < 2.2f) {
      float pdx = cornerX - wakeX;
      float pdz = cornerZ - wakeZ;
      float pDistSq = pdx * pdx + pdz * pdz;
      if (pDistSq < 12.25f) {
        float pDist = Mth.sqrt(pDistSq);
        float ring = Mth.sin(pDist * 4.5f - timeSeconds * 6.5f);
        float falloff = (1.0f - (pDist / 3.5f)) * (0.25f + Math.min(1.25f, wakeSpeed * 4.0f));
        renderY += ring * 0.024f * falloff;
        if (ring > 0.0f) {
          baseRgb = ShaderDictionary.lerpArgb(baseRgb, 0xD8F4FF, Math.min(0.45f, ring * falloff * 0.35f));
        }
      }
    }
    int col = (baseRgb & 0x00FFFFFF) | (alpha << 24);
    return (((long) col) << 32) | (Float.floatToRawIntBits(renderY) & 0xFFFFFFFFL);
  }


  private static PackedTideChunk buildPackedChunk(ClientLevel level, int cx, int cz) {
    int baseX = cx << 4;
    int baseZ = cz << 4;
    final int haloSize = 18 * 18;
    float[] waterSurface = new float[haloSize];
    int[] waterBlockYArr = new int[haloSize];
    float[] solidTop = new float[haloSize];
    boolean[] isWater = new boolean[haloSize];
    boolean[] isBeach = new boolean[haloSize];
    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    BlockPos.MutableBlockPos above = new BlockPos.MutableBlockPos();
    for (int pz = 0; pz < 18; pz++) {
      int wz = baseZ + pz - 1;

      for (int px = 0; px < 18; px++) {
        int wx = baseX + px - 1;
        if (!level.hasChunk(wx >> 4, wz >> 4)) continue;

        int idx = pz * 18 + px;
        int topY = level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz);
        if (topY <= level.getMinBuildHeight() + 1) continue;
        int minScanY = Math.max(level.getMinBuildHeight() + 1, topY - 24);
        for (int wy = topY - 1; wy >= minScanY; wy--) {
          cursor.set(wx, wy, wz);
          BlockState state = level.getBlockState(cursor);
          if (state.isAir()) continue;

          if (state.getFluidState().is(FluidTags.WATER)) {
            if (state.getFluidState().isSource()
                && !state.isFaceSturdy(level, cursor, Direction.UP)) {
              above.set(wx, wy + 1, wz);
              BlockState aboveState = level.getBlockState(above);
              if (!aboveState.getFluidState().is(FluidTags.WATER)) {
                isWater[idx] = true;
                waterBlockYArr[idx] = wy;
                waterSurface[idx] = wy + 0.888f;
              }
            }
            break;
          }

          if (state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS)) {
            continue;
          }
          if (state.isFaceSturdy(level, cursor, Direction.UP)) {
            above.set(wx, wy + 1, wz);
            BlockState aboveState = level.getBlockState(above);
            if (!aboveState.isFaceSturdy(level, above, Direction.DOWN)) {
              isBeach[idx] = true;
              double shapeMax = state.getShape(level, cursor).max(Direction.Axis.Y);
              solidTop[idx] = wy + (float) ((shapeMax <= 0.0 || Double.isInfinite(shapeMax)) ? 1.0 : shapeMax);
            }
            break;
          }
        }
      }
    }
    final int maxCells = 256;
    int[] wxArr = new int[maxCells];
    int[] wzArr = new int[maxCells];
    float[] baseYArr = new float[maxCells];
    float[] groundYArr = new float[maxCells];
    float[] dropBotArr = new float[maxCells];
    int[] biomeArr = new int[maxCells];
    int[] lightArr = new int[maxCells];
    byte[] flagArr = new byte[maxCells];
    long[] tempPacked = new long[maxCells];
    int count = 0;
    int supCount = 0;
    float minWaterY = Float.POSITIVE_INFINITY;
    float maxWaterY = Float.NEGATIVE_INFINITY;
    int[] offX = { 0, 0, -1, 1 };
    int[] offZ = { -1, 1, 0, 0 };
    for (int lz = 0; lz < 16; lz++) {
      int pz = lz + 1;
      for (int lx = 0; lx < 16; lx++) {
        int px = lx + 1;
        int idx = pz * 18 + px;
        int wx = baseX + lx;
        int wz = baseZ + lz;
        if (isWater[idx]) {
          boolean nearShore = false;
          int dropMask = 0;
          boolean dropToWater = false;
          float targetEdgeY = waterSurface[idx];
          boolean hasEdgeTarget = false;
          int wy = waterBlockYArr[idx];
          if (waterSurface[idx] < minWaterY) minWaterY = waterSurface[idx];
          if (waterSurface[idx] > maxWaterY) maxWaterY = waterSurface[idx];
          for (int d = 0; d < 4; d++) {
            int nIdx = (pz + offZ[d]) * 18 + (px + offX[d]);
            if (isWater[nIdx]) {
              float diff = waterSurface[idx] - waterSurface[nIdx];
              if (Math.abs(diff) > 0.04f) {
                nearShore = true;
                if (diff > 0.04f) {
                  dropMask |= (1 << (2 + d));
                  dropToWater = true;
                  if (!hasEdgeTarget || waterSurface[nIdx] < targetEdgeY) {
                    targetEdgeY = waterSurface[nIdx];
                    hasEdgeTarget = true;
                  }
                }
              }
            } else {
              nearShore = true;
              cursor.set(wx + offX[d], wy, wz + offZ[d]);
              BlockState adjState = level.getBlockState(cursor);
              if (adjState.getFluidState().is(FluidTags.WATER)) {
                dropMask |= (1 << (2 + d));
                float vanillaY = wy + adjState.getFluidState().getOwnHeight();
                if (!hasEdgeTarget || vanillaY < targetEdgeY) {
                  targetEdgeY = vanillaY;
                  hasEdgeTarget = true;
                }
              } else if (adjState.isAir()) {
                dropMask |= (1 << (2 + d));
                float pitFloorY = wy - 0.12f;
                if (!hasEdgeTarget || pitFloorY < targetEdgeY) {
                  targetEdgeY = pitFloorY;
                  hasEdgeTarget = true;
                }
              }
            }
          }
          cursor.set(wx, wy, wz);
          wxArr[count] = wx;
          wzArr[count] = wz;
          baseYArr[count] = waterSurface[idx];
          groundYArr[count] = waterSurface[idx];
          dropBotArr[count] = targetEdgeY;
          biomeArr[count] = BiomeColors.getAverageWaterColor(level, cursor) & 0x00FFFFFF;
          lightArr[count] = sampleSurfaceLight(level, wx, wy, wz);
          flagArr[count] = (byte) ((nearShore ? 2 : 0) | dropMask | (dropToWater ? 64 : 0));
          count++;
          tempPacked[supCount++] = BlockPos.asLong(wx, wy, wz);
        } else if (isBeach[idx]) {
          float adjWaterY = Float.NaN;
          for (int d = 0; d < 4; d++) {
            int nIdx = (pz + offZ[d]) * 18 + (px + offX[d]);
            if (isWater[nIdx] && Math.abs(waterSurface[nIdx] - solidTop[idx]) <= 0.45f) {
              adjWaterY = waterSurface[nIdx];
              break;
            }
          }
          if (!Float.isNaN(adjWaterY)) {
            if (adjWaterY < minWaterY) minWaterY = adjWaterY;
            if (adjWaterY > maxWaterY) maxWaterY = adjWaterY;
            cursor.set(wx, Mth.floor(solidTop[idx]), wz);
            wxArr[count] = wx;
            wzArr[count] = wz;
            baseYArr[count] = adjWaterY;
            groundYArr[count] = solidTop[idx];
            dropBotArr[count] = solidTop[idx];
            biomeArr[count] = BiomeColors.getAverageWaterColor(level, cursor) & 0x00FFFFFF;
            lightArr[count] = sampleSurfaceLight(level, wx, Mth.floor(solidTop[idx]), wz);
            flagArr[count] = (byte) 3;
            count++;
          }
        }
      }
    }
    if (count == 0) {
      return PackedTideChunk.EMPTY;
    }
    long[] supArr = new long[supCount];
    System.arraycopy(tempPacked, 0, supArr, 0, supCount);
    return new PackedTideChunk(count, minWaterY, maxWaterY, wxArr, wzArr, baseYArr, groundYArr, dropBotArr, biomeArr, lightArr, flagArr, supArr);
  }
  

  private static final class PackedTideChunk {
    static final PackedTideChunk EMPTY = new PackedTideChunk(
      0, 0.0f, 0.0f, null, null, null, null, null, null, null, null,
      new long[0]
    );
    final int count;
    final float minWaterY;
    final float maxWaterY;
    final int[] wx;
    final int[] wz;
    final float[] baseWaterY;
    final float[] groundTopY;
    final float[] dropBottomY;
    final int[] biomeRgb;
    final int[] light;
    final byte[] flags;
    final long[] suppressedPacked;
    final long[] waterSections;
    final long[] dirtySections;
    boolean lightRefreshed;
    boolean active;
    boolean needsRebuild;
    boolean visualActive;
    int transitionFrames;
    int warmupFrames;
    int graceFrames;

    PackedTideChunk(
      int count, float minWaterY, float maxWaterY,
      int[] wx, int[] wz,
      float[] baseWaterY, float[] groundTopY, float[] dropBottomY,
      int[] biomeRgb, int[] light, byte[] flags,
      long[] suppressedPacked
    ) {
      this.count = count;
      this.minWaterY = minWaterY;
      this.maxWaterY = maxWaterY;
      this.wx = wx;
      this.wz = wz;
      this.baseWaterY = baseWaterY;
      this.groundTopY = groundTopY;
      this.dropBottomY = dropBottomY;
      this.biomeRgb = biomeRgb;
      this.light = light;
      this.flags = flags;
      this.suppressedPacked = suppressedPacked;

      LongOpenHashSet waterSecSet = new LongOpenHashSet(4);
      LongOpenHashSet dirtySecSet = new LongOpenHashSet(8);
      for (int i = 0; i < suppressedPacked.length; i++) {
        long packed = suppressedPacked[i];
        int bx = BlockPos.getX(packed);
        int by = BlockPos.getY(packed);
        int bz = BlockPos.getZ(packed);
        int sx = bx >> 4;
        int sy = by >> 4;
        int sz = bz >> 4;
        long centerSec = SectionPos.asLong(sx, sy, sz);
        waterSecSet.add(centerSec);
        dirtySecSet.add(centerSec);

        int lx = bx & 15;
        int ly = by & 15;
        int lz = bz & 15;
        if (lx == 0) dirtySecSet.add(SectionPos.asLong(sx - 1, sy, sz));
        else if (lx == 15) dirtySecSet.add(SectionPos.asLong(sx + 1, sy, sz));

        if (ly == 0) dirtySecSet.add(SectionPos.asLong(sx, sy - 1, sz));
        else if (ly == 15) dirtySecSet.add(SectionPos.asLong(sx, sy + 1, sz));

        if (lz == 0) dirtySecSet.add(SectionPos.asLong(sx, sy, sz - 1));
        else if (lz == 15) dirtySecSet.add(SectionPos.asLong(sx, sy, sz + 1));
      }
      this.waterSections = waterSecSet.toLongArray();
      this.dirtySections = dirtySecSet.toLongArray();
    }
  }
}
