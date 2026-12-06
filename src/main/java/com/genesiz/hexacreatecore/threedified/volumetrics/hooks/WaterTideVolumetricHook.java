package com.genesiz.hexacreatecore.threedified.volumetrics.hooks;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings;
import com.genesiz.hexacreatecore.threedified.ambiance.AmbiancePlayerWake;
import com.genesiz.hexacreatecore.threedified.ambiance.MeshThreadPosTracker;
import com.genesiz.hexacreatecore.threedified.threedishapes_hooks.SodiumSectionRebuildHelper;
import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.WaterTideVolumetricDictionary;
import com.genesiz.hexacreatecore.threedified.volumetrics.renderers.UnifiedVolumetricEngine;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules.OceanAndCoastWaveRule;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules.OceanWaveMarkerField;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class WaterTideVolumetricHook {

  private static final WaterTideVoxelSimulator VOXEL_SIM = new WaterTideVoxelSimulator();
  private static final ConcurrentHashMap<Long, WaterTideVoxelSimulator.ChunkScanResult> ACTIVE_VANILLA_CHUNKS = new ConcurrentHashMap<>(256);
  private static final List<WaterTideVoxelSimulator.ChunkScanResult> RENDERABLE_QUAD_CHUNKS = new ArrayList<>(256);
  private static final LongOpenHashSet FAR_LOD_CHUNKS = new LongOpenHashSet(256);
  private static final LongOpenHashSet DIRTY_VANILLA_CHUNKS = new LongOpenHashSet(32);
  private static final LongOpenHashSet PENDING_PROMOTION_SET = new LongOpenHashSet(128);
  private static final LongArrayList PENDING_PROMOTION_QUEUE = new LongArrayList(128);
  private static final BlockPos.MutableBlockPos LIGHT_PROBE = new BlockPos.MutableBlockPos();
  private static final LongOpenHashSet PENDING_DIRTY_SECTIONS = new LongOpenHashSet(64);
  private static final Long2IntOpenHashMap DELAYED_DIRTY_SECTIONS = new Long2IntOpenHashMap(64);
  private static final Set<Long> TRACKED_SECTIONS = ConcurrentHashMap.newKeySet(256);

  private static final ThreadLocal<byte[]> TLS_RING_DELTAS = ThreadLocal.withInitial(() -> new byte[256]);
  private static final ThreadLocal<FloatArrayList> TLS_QUAD_SCRATCH = ThreadLocal.withInitial(() -> new FloatArrayList(256));

  private static volatile int activeSectionRevision = 1;

  private static ClientLevel cachedLevel = null;
  private static long lastGameTickProcessed = Long.MIN_VALUE;
  private static int lastCenterCx = Integer.MIN_VALUE;
  private static int lastCenterCz = Integer.MIN_VALUE;
  private static int lastActiveChunkRadius = -1;
  private static int lastTotalChunkRadius = -1;
  private static float lastFrameTimeSeconds = 0.0f;
  private static float lastFrameTideOffset = 0.0f;

  private static double prevCamX = Double.NaN;
  private static double prevCamZ = Double.NaN;
  private static float smoothedHorizSpeed = 0.0f;


  private WaterTideVolumetricHook() {}

  public static int getActiveSectionRevision() { return activeSectionRevision; }
  public static boolean hasActiveRenderedSections() { return !TRACKED_SECTIONS.isEmpty(); }

  public static boolean isSectionActivelyRendered(int sectionX, int sectionY, int sectionZ) {
    if (TRACKED_SECTIONS.isEmpty()) return false;
    long secKey = SectionPos.asLong(sectionX, sectionY, sectionZ);
    if (!TRACKED_SECTIONS.contains(secKey)) return false;

    long chunkKey = (((long) sectionX) << 32) ^ (sectionZ & 0xFFFFFFFFL);
    WaterTideVoxelSimulator.ChunkScanResult scan = ACTIVE_VANILLA_CHUNKS.get(chunkKey);
    if (scan == null || !scan.readyToRender) return false;
    if (scan.oceanGrid != null || scan.farQuads != null) return true;

    int centerCx = lastCenterCx;
    int centerCz = lastCenterCz;
    int activeRadius = lastActiveChunkRadius;
    if (centerCx == Integer.MIN_VALUE || 0 >= activeRadius) return false;
    return VOXEL_SIM.isChunkBatchReady(sectionX, sectionZ, centerCx, centerCz, activeRadius + 1);
  }

  public static boolean checkAndNotifyThreadWaterSuppressed() {
    long pos = MeshThreadPosTracker.get();
    if (pos == Long.MIN_VALUE) return false;
    int worldX = BlockPos.getX(pos);
    int worldY = BlockPos.getY(pos);
    int worldZ = BlockPos.getZ(pos);
    int chunkX = worldX >> 4;
    int chunkZ = worldZ >> 4;
    long chunkKey = (((long) chunkX) << 32) ^ (chunkZ & 0xFFFFFFFFL);
    WaterTideVoxelSimulator.ChunkScanResult scan = ACTIVE_VANILLA_CHUNKS.get(chunkKey);
    if (scan == null || !scan.readyToRender) return false;
    if (!scan.isSuppressedAt(worldX, worldY, worldZ, pos)) return false;

    if (scan.oceanGrid != null || scan.farQuads != null) {
      return true;
    }
    int centerCx = lastCenterCx;
    int centerCz = lastCenterCz;
    int activeRadius = lastActiveChunkRadius;
    if (centerCx == Integer.MIN_VALUE || 0 >= activeRadius) return false;
    return VOXEL_SIM.isChunkBatchReady(chunkX, chunkZ, centerCx, centerCz, activeRadius + 1);
  }

  public static void clear() {
    VOXEL_SIM.clear();
    WaterTideVolumetricDictionary.INSTANCE.invalidateSample();
    ACTIVE_VANILLA_CHUNKS.clear();
    RENDERABLE_QUAD_CHUNKS.clear();
    FAR_LOD_CHUNKS.clear();
    DIRTY_VANILLA_CHUNKS.clear();
    PENDING_PROMOTION_SET.clear();
    PENDING_PROMOTION_QUEUE.clear();
    PENDING_DIRTY_SECTIONS.clear();
    DELAYED_DIRTY_SECTIONS.clear();
    if (!TRACKED_SECTIONS.isEmpty()) {
      TRACKED_SECTIONS.clear();
      activeSectionRevision++;
    }
    cachedLevel = null;
    lastGameTickProcessed = Long.MIN_VALUE;
    lastCenterCx = Integer.MIN_VALUE;
    lastCenterCz = Integer.MIN_VALUE;
    lastActiveChunkRadius = -1;
    lastTotalChunkRadius = -1;
    prevCamX = Double.NaN;
    prevCamZ = Double.NaN;
    smoothedHorizSpeed = 0.0f;
  }

  public static void invalidateChunk(int cx, int cz) {
    VOXEL_SIM.invalidateBufferedChunk(cx, cz);
    enqueueChunkAndNeighbors(cx, cz, true);
    lastCenterCx = Integer.MIN_VALUE;
  }

  private static void enqueueChunkAndNeighbors(int cx, int cz, boolean markDirty) {
    for (int dz = -1; dz <= 1; dz++) {
      for (int dx = -1; dx <= 1; dx++) {
        int ncx = cx + dx;
        int ncz = cz + dz;
        long key = (((long) ncx) << 32) ^ (ncz & 0xFFFFFFFFL);
        if (markDirty) DIRTY_VANILLA_CHUNKS.add(key);
        if (PENDING_PROMOTION_SET.add(key)) PENDING_PROMOTION_QUEUE.add(key);
      }
    }
  }

  public static float computeTideOffset(ClientLevel level, float partialTick) {
    float dayTime = level.getTimeOfDay(partialTick);
    return Mth.sin(dayTime * Mth.TWO_PI * 2.0f) * 0.14f;
  }

  public static boolean isTideVisualActiveAt(double wx, double wz) {
    if (cachedLevel == null || ACTIVE_VANILLA_CHUNKS.isEmpty() || AmbianceClientSettings.getTideRadius() <= 0.0f) return false;
    WaterTideVoxelSimulator.ChunkScanResult scan = ACTIVE_VANILLA_CHUNKS.get((((long) (Mth.floor(wx) >> 4)) << 32) ^ ((Mth.floor(wz) >> 4) & 0xFFFFFFFFL));
    return scan != null && scan.suppressedPacked.length > 0;
  }

  public static float sampleTideCornerExact(int cornerX, int cornerZ, float baseWaterY) {
    if (cachedLevel == null) return baseWaterY;
    float swell = WaterTideVolumetricDictionary.INSTANCE.sampleSwellHeight(cornerX, cornerZ, lastFrameTimeSeconds) + lastFrameTideOffset;
    return Mth.floor((baseWaterY + swell) * 16.0f) * 0.0625f;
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
      SodiumSectionRebuildHelper.markSectionDirtyImmediate(SectionPos.x(secKey), SectionPos.y(secKey), SectionPos.z(secKey));
      rebuilt++;
    }
  }

  private static void rebuildRenderableQuadList() {
    RENDERABLE_QUAD_CHUNKS.clear();
    for (var scan : ACTIVE_VANILLA_CHUNKS.values()) {
      if (scan.oceanGrid != null || scan.farQuads != null) {
        RENDERABLE_QUAD_CHUNKS.add(scan);
      }
    }
  }

  private static void tickChunkPromotionBatch(
    ClientLevel level, int centerCx, int centerCz,
    int activeChunkRadius, int totalChunkRadius,
    WaterTideVolumetricDictionary dict
  ) {
    boolean evictedAny = false;
    boolean sectionsChanged = false;

    if (centerCx != lastCenterCx || centerCz != lastCenterCz || totalChunkRadius != lastTotalChunkRadius) {
      VOXEL_SIM.trimBufferToRenderDistance(centerCx, centerCz, totalChunkRadius);
      var evictIt = ACTIVE_VANILLA_CHUNKS.entrySet().iterator();
      while (evictIt.hasNext()) {
        var entry = evictIt.next();
        long chunkKey = entry.getKey();
        int chunkX = (int) (chunkKey >> 32);
        int chunkZ = (int) chunkKey;
        if (Math.abs(chunkX - centerCx) > totalChunkRadius || Math.abs(chunkZ - centerCz) > totalChunkRadius) {
          if (!FAR_LOD_CHUNKS.remove(chunkKey)) {
            VOXEL_SIM.removeChunkBricks(chunkX, chunkZ);
          }
          VOXEL_SIM.invalidateBufferedChunk(chunkX, chunkZ);
          WaterTideVoxelSimulator.ChunkScanResult evictedScan = entry.getValue();
          for (long secKey : evictedScan.waterSections) {
            if (TRACKED_SECTIONS.remove(secKey)) sectionsChanged = true;
          }
          for (long secKey : evictedScan.dirtySections) PENDING_DIRTY_SECTIONS.add(secKey);
          evictIt.remove();
          evictedAny = true;
        }
      }
    }

    if (
      centerCx != lastCenterCx ||
      centerCz != lastCenterCz ||
      activeChunkRadius != lastActiveChunkRadius ||
      totalChunkRadius != lastTotalChunkRadius
    ) {
      if (centerCx != lastCenterCx || centerCz != lastCenterCz || activeChunkRadius != lastActiveChunkRadius) {
        sectionsChanged = true;
      }
      for (int ring = 0; ring <= totalChunkRadius; ring++) {
        boolean wantFullDetail = activeChunkRadius >= ring;
        for (int dz = -ring; dz <= ring; dz++) {
          for (int dx = -ring; dx <= ring; dx++) {
            if (Math.abs(dx) != ring && Math.abs(dz) != ring) continue;
            int chunkX = centerCx + dx;
            int chunkZ = centerCz + dz;
            long chunkKey = (((long) chunkX) << 32) ^ (chunkZ & 0xFFFFFFFFL);
            boolean alreadyScanned = ACTIVE_VANILLA_CHUNKS.containsKey(chunkKey);
            boolean isCurrentlyFar = FAR_LOD_CHUNKS.contains(chunkKey);
            if (!alreadyScanned || (wantFullDetail == isCurrentlyFar)) {
              enqueueChunkAndNeighbors(chunkX, chunkZ, false);
            }
          }
        }
      }
      lastCenterCx = centerCx;
      lastCenterCz = centerCz;
      lastActiveChunkRadius = activeChunkRadius;
      lastTotalChunkRadius = totalChunkRadius;
    }

    int promotedCount = 0;
    int freshScanCount = 0;
    int batchLimit = 64;
    int maxFreshScansPerFrame = (smoothedHorizSpeed > 0.70f) ? 8 : 14;
    long scanDeadlineNanos = System.nanoTime() + 1_200_000L;
    var chunkSource = level.getChunkSource();
    LongArrayList deferredKeys = null;

    while (!PENDING_PROMOTION_QUEUE.isEmpty() && batchLimit > promotedCount) {
      long chunkKey = PENDING_PROMOTION_QUEUE.removeLong(0);
      PENDING_PROMOTION_SET.remove(chunkKey);

      int chunkX = (int) (chunkKey >> 32);
      int chunkZ = (int) chunkKey;
      int distChebyshev = Math.max(Math.abs(chunkX - centerCx), Math.abs(chunkZ - centerCz));
      if (distChebyshev > totalChunkRadius) {
        DIRTY_VANILLA_CHUNKS.remove(chunkKey);
        continue;
      }

      boolean wantFullDetail = activeChunkRadius >= distChebyshev;
      boolean isDirty = DIRTY_VANILLA_CHUNKS.contains(chunkKey);
      boolean alreadyScanned = ACTIVE_VANILLA_CHUNKS.containsKey(chunkKey);
      boolean isCurrentlyFar = FAR_LOD_CHUNKS.contains(chunkKey);
      boolean needsLodSwitch = alreadyScanned && (wantFullDetail == isCurrentlyFar);

      if (!alreadyScanned || isDirty || needsLodSwitch) {
        if (wantFullDetail && !isDirty) {
          WaterTideVoxelSimulator.ChunkScanResult restored = VOXEL_SIM.restoreBufferedChunk(chunkX, chunkZ);
          if (restored != null) {
            FAR_LOD_CHUNKS.remove(chunkKey);
            ACTIVE_VANILLA_CHUNKS.put(chunkKey, restored);
            for (long secKey : restored.waterSections) {
              if (TRACKED_SECTIONS.add(secKey)) sectionsChanged = true;
            }
            promotedCount++;
            continue;
          }
        }

        if (freshScanCount >= maxFreshScansPerFrame || (freshScanCount > 0 && System.nanoTime() > scanDeadlineNanos)) {
          if (deferredKeys == null) deferredKeys = new LongArrayList(64);
          deferredKeys.add(chunkKey);
          continue;
        }

        LevelChunk vanillaChunk = chunkSource.getChunkNow(chunkX, chunkZ);
        if (vanillaChunk == null) {
          if (deferredKeys == null) deferredKeys = new LongArrayList(64);
          deferredKeys.add(chunkKey);
          continue;
        }

        promotedCount++;
        freshScanCount++;
        promoteSingleLoadedChunk(level, vanillaChunk, chunkKey, chunkX, chunkZ, wantFullDetail, dict);
      }
    }

    if (deferredKeys != null) {
      for (int idx = 0, len = deferredKeys.size(); idx != len; idx++) {
        long defKey = deferredKeys.getLong(idx);
        if (PENDING_PROMOTION_SET.add(defKey)) PENDING_PROMOTION_QUEUE.add(defKey);
      }
    }

    if (evictedAny || promotedCount > 0) rebuildRenderableQuadList();
    if (sectionsChanged) activeSectionRevision++;
    flushPendingSectionRebuilds(32);
  }

  public static void onFlowFieldUpdated() {
    OceanWaveMarkerField.invalidateFastWaveGrid();
    VOXEL_SIM.markTopologyDirty();
    for (var scan : ACTIVE_VANILLA_CHUNKS.values()) {
      scan.cachedPhaseStep = Integer.MIN_VALUE;
    }
  }


  public static void render(
    PoseStack poseStack, MultiBufferSource bufferSource, ClientLevel level,
    Camera camera, float partialTick, float timeSeconds
  ) {
    float rawTideRadius = AmbianceClientSettings.getTideRadius();
    if (rawTideRadius <= 0.0f || !level.dimensionType().hasSkyLight()) {
      if (!ACTIVE_VANILLA_CHUNKS.isEmpty()) {
        for (var scan : ACTIVE_VANILLA_CHUNKS.values()) {
          for (long secKey : scan.dirtySections) PENDING_DIRTY_SECTIONS.add(secKey);
        }
        clear();
      }
      flushPendingSectionRebuilds(8);
      return;
    }

    if (level != cachedLevel) {
      clear();
      WaterTideVoxelSimulator.prewarmPools();
      OceanWaveMarkerField.onWorldChanged(level);
      cachedLevel = level;
    }

    Vec3 camPos = camera.getPosition();
    if (Double.isNaN(prevCamX)) {
      prevCamX = camPos.x;
      prevCamZ = camPos.z;
    } else {
      double moveDx = camPos.x - prevCamX;
      double moveDz = camPos.z - prevCamZ;
      prevCamX = camPos.x;
      prevCamZ = camPos.z;
      float instSpeed = (float) Math.sqrt(moveDx * moveDx + moveDz * moveDz);
      if (16.0f > instSpeed) {
        smoothedHorizSpeed = smoothedHorizSpeed * 0.85f + instSpeed * 0.15f;
      }
    }

    LIGHT_PROBE.set(Mth.floor(camPos.x), Mth.floor(camPos.y), Mth.floor(camPos.z));
    if (camPos.y < (level.getSeaLevel() - 4.0) && level.getBrightness(LightLayer.SKY, LIGHT_PROBE) == 0) {
      flushPendingSectionRebuilds(8);
      return;
    }

    int renderDistChunks = Minecraft.getInstance().options.getEffectiveRenderDistance();
    int activeChunkRadius = Math.min(8, renderDistChunks);
    int totalChunkRadius = Math.max(activeChunkRadius, renderDistChunks);

    int centerCx = Mth.floor(camPos.x) >> 4;
    int centerCz = Mth.floor(camPos.z) >> 4;

    float tideOffset = computeTideOffset(level, partialTick);
    lastFrameTimeSeconds = timeSeconds;
    lastFrameTideOffset = tideOffset;

    WaterTideVolumetricDictionary dict = WaterTideVolumetricDictionary.INSTANCE;
    dict.updateFrameLighting(level, partialTick);

    long gameTick = level.getGameTime();
    if (gameTick != lastGameTickProcessed) {
      lastGameTickProcessed = gameTick;
      tickChunkPromotionBatch(level, centerCx, centerCz, activeChunkRadius, totalChunkRadius, dict);
      OceanWaveMarkerField.updateMarkersAround(level, centerCx, centerCz);
      if ((gameTick & 63L) == 0L) OceanWaveMarkerField.flushSaveIfDirty();
    } else if (!PENDING_PROMOTION_QUEUE.isEmpty()) {
      tickChunkPromotionBatch(level, centerCx, centerCz, activeChunkRadius, totalChunkRadius, dict);
    }

    if (ACTIVE_VANILLA_CHUNKS.isEmpty()) return;

    float wakeMult = AmbianceClientSettings.getPlayerWakeMultiplier();
    boolean hasWake = AmbiancePlayerWake.valid && wakeMult > 0.0f;

    Vector3f lookVec = camera.getLookVector();
    float lookX = lookVec.x, lookZ = lookVec.z;
    float lookLen = Mth.sqrt(lookX * lookX + lookZ * lookZ);
    if (lookLen > 1.0e-4f) { lookX /= lookLen; lookZ /= lookLen; }
    boolean cullBehind = (lookLen > 0.25f) && (camera.getXRot() > -65.0f);

    RenderSystem.enableDepthTest();
    RenderSystem.enableBlend();
    RenderSystem.defaultBlendFunc();
    RenderSystem.enableCull();
    RenderSystem.depthMask(false);

    Matrix4f mat = poseStack.last().pose();
    VertexConsumer vc = bufferSource.getBuffer(RawGeometry.AMBIANCE_VOLUMETRIC);
    VOXEL_SIM.stepAndRenderAll(
      vc, mat, level, camPos.x, camPos.y, camPos.z,
      lookX, lookZ, cullBehind,
      centerCx, centerCz, activeChunkRadius,
      tideOffset, timeSeconds, hasWake,
      (float) AmbiancePlayerWake.posX, (float) AmbiancePlayerWake.posY, (float) AmbiancePlayerWake.posZ,
      AmbiancePlayerWake.horizSpeed * wakeMult, dict
    );

    boolean deepEnabled = OceanAndCoastWaveRule.frameDeepEnabled;
    int phaseStep = Math.round(timeSeconds * 10.0f);
    float fCamX = (float) camPos.x, fCamY = (float) camPos.y, fCamZ = (float) camPos.z;
    float maxRingDist = Math.max(128.0f, (float) AmbianceClientSettings.getWaterDetailDistMeters());
    float maxRingDistSq = maxRingDist * maxRingDist;

    for (int chunkIdx = 0, chunkLen = RENDERABLE_QUAD_CHUNKS.size(); chunkIdx != chunkLen; chunkIdx++) {
      WaterTideVoxelSimulator.ChunkScanResult scan = RENDERABLE_QUAD_CHUNKS.get(chunkIdx);
      int[] oceanGrid = scan.oceanGrid;
      if (oceanGrid != null) {
        int baseX = oceanGrid[0], baseZ = oceanGrid[1];
        float dxChunk = (baseX + 8.0f) - fCamX, dzChunk = (baseZ + 8.0f) - fCamZ;
        if (cullBehind && -24.0f > (dxChunk * lookX + dzChunk * lookZ)) continue;
        float waterY = oceanGrid[2];
        int biome = oceanGrid[3], light = oceanGrid[4];
        boolean inRingRange = deepEnabled && (maxRingDistSq >= (dxChunk * dxChunk + dzChunk * dzChunk));
        if (!inRingRange) {
          emitFallbackFarQuads(vc, mat, scan, baseX, waterY, baseZ, biome, light, fCamX, fCamY, fCamZ, dict);
          continue;
        }
        if (scan.cachedPhaseStep != phaseStep || scan.cachedOceanQuads == null) {
          scheduleAsyncOceanQuadsUpdate(scan, oceanGrid, waterY, biome, light, phaseStep, dict);
        }
        float[] cachedQuads = scan.cachedOceanQuads;
        if (cachedQuads == null) {
          emitFallbackFarQuads(vc, mat, scan, baseX, waterY, baseZ, biome, light, fCamX, fCamY, fCamZ, dict);
          continue;
        }
        for (int idx = 0, len = scan.cachedOceanQuadLen; (len - 7) > idx; idx += 8) {
          int faceType = Float.floatToRawIntBits(cachedQuads[idx + 7]);
          int color = Float.floatToRawIntBits(cachedQuads[idx + 6]);
          float x0 = cachedQuads[idx] - fCamX, y0 = cachedQuads[idx + 1] - fCamY, z0 = cachedQuads[idx + 2] - fCamZ;
          float x1 = cachedQuads[idx + 3] - fCamX, y1 = cachedQuads[idx + 4] - fCamY, z1 = cachedQuads[idx + 5] - fCamZ;
          if (faceType == 0) UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, x1, y0, z1, x0, y0, z1, x0, y0, z0, x1, y0, z0, color);
          else if (faceType == 1) UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, x0, y0, z1, x0, y0, z0, x0, y1, z0, x0, y1, z1, color);
          else if (faceType == 2) UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, color);
          else if (faceType == 3) UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, color);
          else UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, color);
        }
        continue;
      }
      emitFallbackFarQuads(vc, mat, scan, 0, 0.0f, 0, 0, 0, fCamX, fCamY, fCamZ, dict);
    }
    OceanWaveMarkerField.renderDebugMarkers(vc, mat, level, camPos.x, camPos.y, camPos.z);
    if (bufferSource instanceof MultiBufferSource.BufferSource bufSrc) bufSrc.endBatch(RawGeometry.AMBIANCE_VOLUMETRIC);
    RenderSystem.depthMask(true);
    RenderSystem.enableCull();
  }


  private static void emitFallbackFarQuads(
    VertexConsumer vc, Matrix4f mat, WaterTideVoxelSimulator.ChunkScanResult scan,
    int baseX, float wy, int baseZ, int biome, int light,
    float fCamX, float fCamY, float fCamZ, WaterTideVolumetricDictionary dict
  ) {
    float[] fq = scan.farQuads;
    if (fq != null && fq.length >= 8) {
      int lastB = Integer.MIN_VALUE, lastL = Integer.MIN_VALUE, lastCol = 0;
      for (int i = 0, n = fq.length; (n - 7) > i; i += 8) {
        int b = Float.floatToRawIntBits(fq[i + 5]), l = Float.floatToRawIntBits(fq[i + 6]);
        if (b != lastB || l != lastL) {
          lastB = b;
          lastL = l;
          lastCol = dict.sampleVoxelColorFast(b, l, 256, 0, 184);
        }
        float x0 = fq[i] - fCamX, yTop = (fq[i + 1] - fCamY) + 14.0f * WaterTideVoxelSimulator.VOXEL_STEP, z0 = fq[i + 2] - fCamZ;
        float x1 = fq[i + 3] - fCamX, z1 = fq[i + 4] - fCamZ;
        UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, x1, yTop, z1, x0, yTop, z1, x0, yTop, z0, x1, yTop, z0, lastCol);
      }
      return;
    }
    int col = dict.sampleVoxelColorFast(biome, light, 256, 0, 184);
    float x0 = baseX - fCamX, yTop = (wy - fCamY) + 14.0f * WaterTideVoxelSimulator.VOXEL_STEP, z0 = baseZ - fCamZ;
    UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, x0 + 16.0f, yTop, z0 + 16.0f, x0, yTop, z0 + 16.0f, x0, yTop, z0, x0 + 16.0f, yTop, z0, col);
  }



  private static void scheduleAsyncOceanQuadsUpdate(
    WaterTideVoxelSimulator.ChunkScanResult scan, int[] og,
    float wy, int biome, int light, int targetPhaseStep, WaterTideVolumetricDictionary dict
  ) {
    if (scan.oceanUpdateInFlight) return;
    scan.oceanUpdateInFlight = true;
    final float waveSpeed = OceanAndCoastWaveRule.frameWaveSpeed;
    final float waveAmp = OceanAndCoastWaveRule.frameWaveAmp;
    final float timeSeconds = targetPhaseStep * 0.1f;

    WaterTideVoxelSimulator.submitAsyncRenderTask(() -> {
      try {
        updateCachedOceanQuadsAsync(scan, og, wy, biome, light, timeSeconds, waveSpeed, waveAmp, dict);
        scan.cachedPhaseStep = targetPhaseStep;
      } finally {
        scan.oceanUpdateInFlight = false;
      }
    });
  }

  private static void updateCachedOceanQuadsAsync(
    WaterTideVoxelSimulator.ChunkScanResult scan, int[] og,
    float wy, int biome, int light, float timeSeconds, float waveSpeed, float waveAmp,
    WaterTideVolumetricDictionary dict
  ) {
    int baseX = og[0], baseZ = og[1];
    int cx = baseX >> 4, cz = baseZ >> 4;
    float t = timeSeconds * waveSpeed;
    int[] cellWy = scan.farWaterY;
    int[] cellBiome = scan.farBiome;
    int[] cellLight = scan.farLight;
    boolean hasTerrainMask = (cellWy != null);

    int cachedBiome = biome;
    int cachedLight = light;
    int colSink = dict.sampleVoxelColorFast(biome, light, 224, 0, 178);
    int colBody = dict.sampleVoxelColorFast(biome, light, 256, 0, 184);
    int colRise = dict.sampleVoxelColorFast(biome, light, 286, 12, 188);
    int sideCol = dict.sampleVoxelColorFast(biome, light, 218, 0, 168);

    byte[] ringDeltas = TLS_RING_DELTAS.get();
    FloatArrayList scratch = TLS_QUAD_SCRATCH.get();
    long used0 = 0L, used1 = 0L, used2 = 0L, used3 = 0L;

    for (int lz = 0; lz != 16; lz++) {
      int rBase = lz << 4;
      float wz = baseZ + lz + 0.5f;
      for (int lx = 0; lx != 16; lx++) {
        int idx = rBase + lx;
        if (hasTerrainMask && cellWy[idx] == Integer.MIN_VALUE) {
          ringDeltas[idx] = -99;
          continue;
        }
        float wx = baseX + lx + 0.5f;
        float h = OceanWaveMarkerField.evaluateOceanOrCoastHeightFast(cx, cz, wx, wz, 1.0f, 5, t, waveAmp);
        ringDeltas[idx] = (byte) ((h > 1.35f) ? 2 : ((h > 0.58f) ? 1 : ((-0.58f > h) ? -1 : 0)));
      }
    }

    scratch.clear();
    float step = WaterTideVoxelSimulator.VOXEL_STEP;

    for (int lz = 0; lz != 16; lz++) {
      int rBase = lz << 4;
      for (int lx = 0; lx != 16; lx++) {
        int idx = rBase + lx;
        int delta = ringDeltas[idx];
        int wIdx = idx >>> 6;
        long bit = 1L << (idx & 63);
        long uWord = (wIdx == 0) ? used0 : ((wIdx == 1) ? used1 : ((wIdx == 2) ? used2 : used3));
        if (delta == -99 || (uWord & bit) != 0L) continue;

        int cWy = hasTerrainMask ? cellWy[idx] : (int) wy;
        int cBiome = hasTerrainMask ? cellBiome[idx] : biome;
        int cLight = hasTerrainMask ? cellLight[idx] : light;

        int w = 1;
        while (16 > (lx + w)) {
          int nIdx = idx + w;
          int nw = nIdx >>> 6;
          long nBit = 1L << (nIdx & 63);
          long nu = (nw == 0) ? used0 : ((nw == 1) ? used1 : ((nw == 2) ? used2 : used3));
          if ((nu & nBit) != 0L || ringDeltas[nIdx] != delta) break;
          if (hasTerrainMask && (cellWy[nIdx] != cWy || cellBiome[nIdx] != cBiome || cellLight[nIdx] != cLight)) break;
          w++;
        }

        int d = 1;
        outer:
        while (16 > (lz + d)) {
          int nrBase = (lz + d) << 4;
          for (int dx = 0; dx != w; dx++) {
            int nIdx = nrBase + lx + dx;
            int nw = nIdx >>> 6;
            long nBit = 1L << (nIdx & 63);
            long nu = (nw == 0) ? used0 : ((nw == 1) ? used1 : ((nw == 2) ? used2 : used3));
            if ((nu & nBit) != 0L || ringDeltas[nIdx] != delta) break outer;
            if (hasTerrainMask && (cellWy[nIdx] != cWy || cellBiome[nIdx] != cBiome || cellLight[nIdx] != cLight)) break outer;
          }
          d++;
        }

        for (int dz = 0; dz != d; dz++) {
          int nrBase = (lz + dz) << 4;
          for (int dx = 0; dx != w; dx++) {
            int sIdx = nrBase + lx + dx;
            int sw = sIdx >>> 6;
            long sBit = 1L << (sIdx & 63);
            if (sw == 0) used0 |= sBit; else if (sw == 1) used1 |= sBit; else if (sw == 2) used2 |= sBit; else used3 |= sBit;
          }
        }

        if (cBiome != cachedBiome || cLight != cachedLight) {
          cachedBiome = cBiome;
          cachedLight = cLight;
          colSink = dict.sampleVoxelColorFast(cBiome, cLight, 224, 0, 178);
          colBody = dict.sampleVoxelColorFast(cBiome, cLight, 256, 0, 184);
          colRise = dict.sampleVoxelColorFast(cBiome, cLight, 286, 12, 188);
          sideCol = dict.sampleVoxelColorFast(cBiome, cLight, 218, 0, 168);
        }

        int topCol = (delta > 0) ? colRise : ((0 > delta) ? colSink : colBody);
        float wx0 = baseX + lx, wz0 = baseZ + lz, wx1 = wx0 + w, wz1 = wz0 + d;
        float yTop = cWy + (14 + delta) * step;

        scratch.add(wx0); scratch.add(yTop); scratch.add(wz0);
        scratch.add(wx1); scratch.add(yTop); scratch.add(wz1);
        scratch.add(Float.intBitsToFloat(topCol)); scratch.add(Float.intBitsToFloat(0));

        if (-1 >= delta) continue;
                for (int dz = 0; dz != d; ) {
          int ed = sampleRingCellAsync(ringDeltas, lx + w, lz + dz, wx1, wz0 + dz, t, waveAmp);
          int eBot = (delta > ed) ? Math.max(-1, ed) : 99;
          int run = 1;
          while (d > (dz + run)) {
            int nd = sampleRingCellAsync(ringDeltas, lx + w, lz + dz + run, wx1, wz0 + dz + run, t, waveAmp);
            if (((delta > nd) ? Math.max(-1, nd) : 99) != eBot) break;
            run++;
          }
          if (eBot != 99) {
            float yBot = cWy + (14 + eBot) * step;
            scratch.add(wx1); scratch.add(yTop); scratch.add(wz0 + dz);
            scratch.add(wx1); scratch.add(yBot); scratch.add(wz0 + dz + run);
            scratch.add(Float.intBitsToFloat(sideCol)); scratch.add(Float.intBitsToFloat(2));
          }
          dz += run;
        }
        for (int dz = 0; dz != d; ) {
          int wd = sampleRingCellAsync(ringDeltas, lx - 1, lz + dz, wx0 - 1, wz0 + dz, t, waveAmp);
          int wBot = (delta > wd) ? Math.max(-1, wd) : 99;
          int run = 1;
          while (d > (dz + run)) {
            int nd = sampleRingCellAsync(ringDeltas, lx - 1, lz + dz + run, wx0 - 1, wz0 + dz + run, t, waveAmp);
            if (((delta > nd) ? Math.max(-1, nd) : 99) != wBot) break;
            run++;
          }
          if (wBot != 99) {
            float yBot = cWy + (14 + wBot) * step;
            scratch.add(wx0); scratch.add(yTop); scratch.add(wz0 + dz);
            scratch.add(wx0); scratch.add(yBot); scratch.add(wz0 + dz + run);
            scratch.add(Float.intBitsToFloat(sideCol)); scratch.add(Float.intBitsToFloat(1));
          }
          dz += run;
        }
        for (int dx = 0; dx != w; ) {
          int sd = sampleRingCellAsync(ringDeltas, lx + dx, lz + d, wx0 + dx, wz1, t, waveAmp);
          int sBot = (delta > sd) ? Math.max(-1, sd) : 99;
          int run = 1;
          while (w > (dx + run)) {
            int nd = sampleRingCellAsync(ringDeltas, lx + dx + run, lz + d, wx0 + dx + run, wz1, t, waveAmp);
            if (((delta > nd) ? Math.max(-1, nd) : 99) != sBot) break;
            run++;
          }
          if (sBot != 99) {
            float yBot = cWy + (14 + sBot) * step;
            scratch.add(wx0 + dx); scratch.add(yTop); scratch.add(wz1);
            scratch.add(wx0 + dx + run); scratch.add(yBot); scratch.add(wz1);
            scratch.add(Float.intBitsToFloat(sideCol)); scratch.add(Float.intBitsToFloat(4));
          }
          dx += run;
        }
        for (int dx = 0; dx != w; ) {
          int nd0 = sampleRingCellAsync(ringDeltas, lx + dx, lz - 1, wx0 + dx, wz0 - 1, t, waveAmp);
          int nBot = (delta > nd0) ? Math.max(-1, nd0) : 99;
          int run = 1;
          while (w > (dx + run)) {
            int nd = sampleRingCellAsync(ringDeltas, lx + dx + run, lz - 1, wx0 + dx + run, wz0 - 1, t, waveAmp);
            if (((delta > nd) ? Math.max(-1, nd) : 99) != nBot) break;
            run++;
          }
          if (nBot != 99) {
            float yBot = cWy + (14 + nBot) * step;
            scratch.add(wx0 + dx); scratch.add(yTop); scratch.add(wz0);
            scratch.add(wx0 + dx + run); scratch.add(yBot); scratch.add(wz0);
            scratch.add(Float.intBitsToFloat(sideCol)); scratch.add(Float.intBitsToFloat(3));
          }
          dx += run;
        }
      }
    }
    int needed = scratch.size();
    float[] dst = scan.backOceanQuads;
    if (dst == null || needed > dst.length) {
      dst = new float[Math.max(needed, 256)];
    }
    float[] prevFront = scan.cachedOceanQuads;
    System.arraycopy(scratch.elements(), 0, dst, 0, needed);
    scan.cachedOceanQuadLen = needed;
    scan.cachedOceanQuads = dst;
    scan.backOceanQuads = (prevFront != null && prevFront.length >= 256) ? prevFront : new float[Math.max(needed, 256)];
  }

  private static int sampleRingCellAsync(byte[] ringDeltas, int lx, int lz, float wx, float wz, float t, float waveAmp) {
    if (lx >= 0 && 16 > lx && lz >= 0 && 16 > lz) return ringDeltas[(lz << 4) + lx];
    int cx = Mth.floor(wx) >> 4;
    int cz = Mth.floor(wz) >> 4;
    float h = OceanWaveMarkerField.evaluateOceanOrCoastHeightFast(cx, cz, wx + 0.5f, wz + 0.5f, 1.0f, 5, t, waveAmp);
    return (h > 1.35f) ? 2 : ((h > 0.58f) ? 1 : ((-0.58f > h) ? -1 : 0));
  }


  public static void onChunkLoaded(ClientLevel level, LevelChunk chunk) {
    if (level == null || chunk == null || level != cachedLevel) return;
    if (AmbianceClientSettings.getTideRadius() <= 0.0f || !level.dimensionType().hasSkyLight()) return;

    int cx = chunk.getPos().x;
    int cz = chunk.getPos().z;
    long chunkKey = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
    if (ACTIVE_VANILLA_CHUNKS.containsKey(chunkKey) && !DIRTY_VANILLA_CHUNKS.contains(chunkKey)) return;

    Minecraft mc = Minecraft.getInstance();
    int centerCx = (mc.cameraEntity != null) ? (Mth.floor(mc.cameraEntity.getX()) >> 4) : lastCenterCx;
    int centerCz = (mc.cameraEntity != null) ? (Mth.floor(mc.cameraEntity.getZ()) >> 4) : lastCenterCz;
    if (centerCx == Integer.MIN_VALUE) return;

    int renderDist = mc.options.getEffectiveRenderDistance();
    int activeRadius = Math.min(8, renderDist);
    int totalRadius = Math.max(activeRadius, renderDist);
    int distChebyshev = Math.max(Math.abs(cx - centerCx), Math.abs(cz - centerCz));
    if (distChebyshev > totalRadius) return;

    WaterTideVolumetricDictionary dict = WaterTideVolumetricDictionary.INSTANCE;
    boolean wantFullDetail = activeRadius >= distChebyshev;
    promoteSingleLoadedChunk(level, chunk, chunkKey, cx, cz, wantFullDetail, dict);
    rebuildRenderableQuadList();
    flushPendingSectionRebuilds(32);
  }

  private static boolean promoteSingleLoadedChunk(
    ClientLevel level, LevelChunk vanillaChunk, long chunkKey, int cx, int cz,
    boolean wantFullDetail, WaterTideVolumetricDictionary dict
  ) {
    boolean isDirty = DIRTY_VANILLA_CHUNKS.remove(chunkKey);
    boolean alreadyScanned = ACTIVE_VANILLA_CHUNKS.containsKey(chunkKey);
    boolean isCurrentlyFar = FAR_LOD_CHUNKS.contains(chunkKey);

    WaterTideVoxelSimulator.ChunkScanResult scan = null;
    if (wantFullDetail && !isDirty) {
      scan = VOXEL_SIM.restoreBufferedChunk(cx, cz);
      if (scan != null) {
        FAR_LOD_CHUNKS.remove(chunkKey);
      }
    }

    if (scan == null) {
      if (wantFullDetail) {
        long existingMask = OceanWaveMarkerField.getChunkMask(cx, cz);
        if ((existingMask & OceanWaveMarkerField.MASK_VALID) == 0L) {
          OceanWaveMarkerField.registerAndResolveChunk(level, vanillaChunk, false);
        }
        scan = VOXEL_SIM.scanVanillaChunk(level, vanillaChunk, dict);
        FAR_LOD_CHUNKS.remove(chunkKey);
      } else {
        if (alreadyScanned && !isCurrentlyFar) {
          VOXEL_SIM.removeChunkBricks(cx, cz);
        }
        scan = VOXEL_SIM.scanFarWaterChunk(level, vanillaChunk, dict);
        FAR_LOD_CHUNKS.add(chunkKey);
        if (scan.oceanGrid != null && OceanAndCoastWaveRule.frameDeepEnabled) {
          int[] oceanGrid = scan.oceanGrid;
          int phaseStep = Math.round(lastFrameTimeSeconds * 10.0f);
          updateCachedOceanQuadsAsync(
            scan, oceanGrid, oceanGrid[2], oceanGrid[3], oceanGrid[4],
            phaseStep * 0.1f, OceanAndCoastWaveRule.frameWaveSpeed, OceanAndCoastWaveRule.frameWaveAmp, dict
          );
          scan.cachedPhaseStep = phaseStep;
        }
      }

      long existingMask = OceanWaveMarkerField.getChunkMask(cx, cz);
      boolean hasLandOrShallow = ((existingMask & OceanWaveMarkerField.MASK_VALID) != 0L)
        ? ((existingMask & OceanWaveMarkerField.MASK_HAS_LAND) != 0L)
        : (256 > scan.suppressedPacked.length);
      OceanWaveMarkerField.registerAndResolveChunk(level, vanillaChunk, hasLandOrShallow);
    }

    ACTIVE_VANILLA_CHUNKS.put(chunkKey, scan);
    boolean sectionsChanged = false;
    for (long secKey : scan.waterSections) {
      if (TRACKED_SECTIONS.add(secKey)) sectionsChanged = true;
    }
    if (sectionsChanged) activeSectionRevision++;

    if (!alreadyScanned || isDirty) {
      for (long secKey : scan.dirtySections) {
        PENDING_DIRTY_SECTIONS.add(secKey);
      }
    }
    return true;
  }


}
