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
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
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
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class WaterTideVolumetricHook {

  private static final WaterTideVoxelSimulator VOXEL_SIM = new WaterTideVoxelSimulator();
  private static final ConcurrentHashMap<Long, WaterTideVoxelSimulator.ChunkScanResult> ACTIVE_VANILLA_CHUNKS = new ConcurrentHashMap<>(512);
  private static final List<WaterTideVoxelSimulator.ChunkScanResult> RENDERABLE_QUAD_CHUNKS = new ArrayList<>(256);
  private static final LongOpenHashSet FAR_LOD_CHUNKS = new LongOpenHashSet(512);
  private static final LongOpenHashSet DIRTY_VANILLA_CHUNKS = new LongOpenHashSet(64);
  private static final LongOpenHashSet PENDING_PROMOTION_SET = new LongOpenHashSet(256);
  private static final LongArrayList PENDING_PROMOTION_QUEUE = new LongArrayList(256);
  private static final BlockPos.MutableBlockPos LIGHT_PROBE = new BlockPos.MutableBlockPos();
  private static final LongOpenHashSet PENDING_DIRTY_SECTIONS = new LongOpenHashSet(128);
  private static final Long2IntOpenHashMap DELAYED_DIRTY_SECTIONS = new Long2IntOpenHashMap(128);
  private static final ConcurrentHashMap<Long, Long> SECTION_MESH_STATUS = new ConcurrentHashMap<>(256);
  private static final Set<Long> TRACKED_SECTIONS = ConcurrentHashMap.newKeySet(512);

  // Reusable scratch buffers for 10 Hz ocean quad updates (zero heap allocations)
  private static final int[] OCEAN_RING_DELTAS = new int[256];
  private static final boolean[] OCEAN_RING_USED = new boolean[256];
  private static final FloatArrayList OCEAN_QUAD_SCRATCH = new FloatArrayList(256);
  private static final OceanAndCoastWaveRule FAR_OCEAN_RULE = new OceanAndCoastWaveRule();
  private static final WaterTideVoxelSimulator.VoxelBrick FAR_OCEAN_BRICK = new WaterTideVoxelSimulator.VoxelBrick();

  static {
    FAR_OCEAN_BRICK.isOceanBiome = true;
    FAR_OCEAN_BRICK.waterDepth = 5;
    FAR_OCEAN_BRICK.exactShoreDist = 28.0f;
    FAR_OCEAN_BRICK.shoreDirX = 0.7071f;
    FAR_OCEAN_BRICK.shoreDirZ = 0.7071f;
  }


  private static volatile Thread mainRenderThread = null;
  private static volatile int renderFrameCount = 0;
  private static volatile LongSet activeRenderedSections = LongSets.EMPTY_SET;
  private static volatile int activeSectionRevision = 1;

  private static ClientLevel cachedLevel = null;
  private static long lastGameTickProcessed = Long.MIN_VALUE;
  private static int lastCenterCx = Integer.MIN_VALUE;
  private static int lastCenterCz = Integer.MIN_VALUE;
  private static int lastActiveChunkRadius = -1;
  private static int lastTotalChunkRadius = -1;
  private static float lastFrameTimeSeconds = 0.0f;
  private static float lastFrameTideOffset = 0.0f;

  private WaterTideVolumetricHook() {}

  public static int getActiveSectionRevision() { return activeSectionRevision; }
  public static boolean hasActiveRenderedSections() { return !TRACKED_SECTIONS.isEmpty(); }

  public static boolean isSectionActivelyRendered(int sectionX, int sectionY, int sectionZ) {
    return !TRACKED_SECTIONS.isEmpty() && TRACKED_SECTIONS.contains(SectionPos.asLong(sectionX, sectionY, sectionZ));
  }

  public static boolean checkAndNotifyThreadWaterSuppressed() {
    long pos = MeshThreadPosTracker.get();
    if (pos == Long.MIN_VALUE) return false;
    int wx = BlockPos.getX(pos);
    int wy = BlockPos.getY(pos);
    int wz = BlockPos.getZ(pos);
    WaterTideVoxelSimulator.ChunkScanResult scan = ACTIVE_VANILLA_CHUNKS.get((((long) (wx >> 4)) << 32) ^ ((wz >> 4) & 0xFFFFFFFFL));
    boolean suppressed = (scan != null && scan.isSuppressedAt(wx, wy, wz, pos));
    if (Thread.currentThread() != mainRenderThread) {
      long secKey = SectionPos.blockToSection(pos);
      if (TRACKED_SECTIONS.contains(secKey)) {
        long packedStatus = (suppressed ? 1L : 0L) | (((long) (renderFrameCount + 1)) << 1);
        SECTION_MESH_STATUS.put(secKey, packedStatus);
      }
    }
    return suppressed;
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
    SECTION_MESH_STATUS.clear();
    if (!TRACKED_SECTIONS.isEmpty()) {
      TRACKED_SECTIONS.clear();
      activeRenderedSections = LongSets.EMPTY_SET;
      activeSectionRevision++;
    }
    cachedLevel = null;
    lastGameTickProcessed = Long.MIN_VALUE;
    lastCenterCx = Integer.MIN_VALUE;
    lastCenterCz = Integer.MIN_VALUE;
    lastActiveChunkRadius = -1;
    lastTotalChunkRadius = -1;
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
        long key = entry.getKey();
        int cx = (int) (key >> 32), cz = (int) key;
        if (Math.abs(cx - centerCx) > totalChunkRadius || Math.abs(cz - centerCz) > totalChunkRadius) {
          if (!FAR_LOD_CHUNKS.remove(key)) {
            VOXEL_SIM.removeChunkBricks(cx, cz);
          }
          VOXEL_SIM.invalidateBufferedChunk(cx, cz);
          for (long sec : entry.getValue().dirtySections) PENDING_DIRTY_SECTIONS.add(sec);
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
      for (int r = 0; r <= totalChunkRadius; r++) {
        boolean wantFullDetail = activeChunkRadius >= r;
        for (int dz = -r; dz <= r; dz++) {
          for (int dx = -r; dx <= r; dx++) {
            if (Math.abs(dx) != r && Math.abs(dz) != r) continue;
            int cx = centerCx + dx;
            int cz = centerCz + dz;
            long key = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
            boolean alreadyScanned = ACTIVE_VANILLA_CHUNKS.containsKey(key);
            boolean isCurrentlyFar = FAR_LOD_CHUNKS.contains(key);
            if (!alreadyScanned || (wantFullDetail == isCurrentlyFar)) {
              enqueueChunkAndNeighbors(cx, cz, false);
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
    int batchLimit = 24;
    int maxFreshScansPerTick = 3;
    var chunkSource = level.getChunkSource();
    LongArrayList deferredKeys = null;

    while (!PENDING_PROMOTION_QUEUE.isEmpty() && batchLimit > promotedCount) {
      long key = PENDING_PROMOTION_QUEUE.removeLong(0);
      PENDING_PROMOTION_SET.remove(key);

      int cx = (int) (key >> 32);
      int cz = (int) key;
      int distChebyshev = Math.max(Math.abs(cx - centerCx), Math.abs(cz - centerCz));
      if (distChebyshev > totalChunkRadius) {
        DIRTY_VANILLA_CHUNKS.remove(key);
        continue;
      }

      boolean wantFullDetail = activeChunkRadius >= distChebyshev;
      boolean isDirty = DIRTY_VANILLA_CHUNKS.contains(key);
      boolean alreadyScanned = ACTIVE_VANILLA_CHUNKS.containsKey(key);
      boolean isCurrentlyFar = FAR_LOD_CHUNKS.contains(key);
      boolean needsLodSwitch = alreadyScanned && (wantFullDetail == isCurrentlyFar);

      if (!alreadyScanned || isDirty || needsLodSwitch) {
        WaterTideVoxelSimulator.ChunkScanResult scan = null;
        if (wantFullDetail && !isDirty) {
          scan = VOXEL_SIM.restoreBufferedChunk(cx, cz);
          if (scan != null) {
            FAR_LOD_CHUNKS.remove(key);
            promotedCount++;
          }
        }

        if (scan == null) {
          if (freshScanCount >= maxFreshScansPerTick) {
            if (deferredKeys == null) deferredKeys = new LongArrayList(32);
            deferredKeys.add(key);
            continue;
          }

          LevelChunk vanillaChunk = chunkSource.getChunkNow(cx, cz);
          if (vanillaChunk == null) {
            if (deferredKeys == null) deferredKeys = new LongArrayList(32);
            deferredKeys.add(key);
            continue;
          }

          DIRTY_VANILLA_CHUNKS.remove(key);
          promotedCount++;
          freshScanCount++;

          if (wantFullDetail) {
            long existingMask = OceanWaveMarkerField.getChunkMask(vanillaChunk.getPos().x, vanillaChunk.getPos().z);
            if ((existingMask & OceanWaveMarkerField.MASK_VALID) == 0L) {
              OceanWaveMarkerField.registerAndResolveChunk(level, vanillaChunk, false);
            }
            scan = VOXEL_SIM.scanVanillaChunk(level, vanillaChunk, dict);
            FAR_LOD_CHUNKS.remove(key);
          } else {
            if (alreadyScanned && !isCurrentlyFar) {
              VOXEL_SIM.removeChunkBricks(cx, cz);
            }
            scan = VOXEL_SIM.scanFarWaterChunk(level, vanillaChunk, dict);
            FAR_LOD_CHUNKS.add(key);
          }

          long existingMask = OceanWaveMarkerField.getChunkMask(vanillaChunk.getPos().x, vanillaChunk.getPos().z);
          boolean hasLandOrShallow = ((existingMask & OceanWaveMarkerField.MASK_VALID) != 0L)
            ? ((existingMask & OceanWaveMarkerField.MASK_HAS_LAND) != 0L)
            : (256 > scan.suppressedPacked.length);
          OceanWaveMarkerField.registerAndResolveChunk(level, vanillaChunk, hasLandOrShallow);
        }

        ACTIVE_VANILLA_CHUNKS.put(key, scan);
        for (long sec : scan.waterSections) {
          if (TRACKED_SECTIONS.add(sec)) sectionsChanged = true;
        }

        if (!alreadyScanned || isDirty) {
          for (long sec : scan.dirtySections) {
            PENDING_DIRTY_SECTIONS.add(sec);
            DELAYED_DIRTY_SECTIONS.put(sec, 2);
          }
        }
      }
    }

    if (deferredKeys != null) {
      for (int i = 0, n = deferredKeys.size(); i != n; i++) {
        long k = deferredKeys.getLong(i);
        if (PENDING_PROMOTION_SET.add(k)) PENDING_PROMOTION_QUEUE.add(k);
      }
    }

    if (evictedAny || promotedCount > 0) rebuildRenderableQuadList();
    if (sectionsChanged) activeSectionRevision++;
    flushPendingSectionRebuilds(8);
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
    if (mainRenderThread == null) mainRenderThread = Thread.currentThread();
    renderFrameCount++;

    float rawTideRadius = AmbianceClientSettings.getTideRadius();
    if (rawTideRadius <= 0.0f || !level.dimensionType().hasSkyLight()) {
      if (!ACTIVE_VANILLA_CHUNKS.isEmpty()) {
        for (var scan : ACTIVE_VANILLA_CHUNKS.values()) {
          for (long sec : scan.dirtySections) PENDING_DIRTY_SECTIONS.add(sec);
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

    for (int c = 0, cn = RENDERABLE_QUAD_CHUNKS.size(); c != cn; c++) {
      WaterTideVoxelSimulator.ChunkScanResult scan = RENDERABLE_QUAD_CHUNKS.get(c);
      int[] og = scan.oceanGrid;
      if (og != null) {
        int baseX = og[0], baseZ = og[1];
        float dxChunk = (baseX + 8.0f) - fCamX, dzChunk = (baseZ + 8.0f) - fCamZ;
        if (cullBehind && -24.0f > (dxChunk * lookX + dzChunk * lookZ)) continue;
        float wy = og[2];
        int biome = og[3], light = og[4];
        boolean inRingRange = deepEnabled && (maxRingDistSq >= (dxChunk * dxChunk + dzChunk * dzChunk));
        if (!inRingRange) {
          emitFallbackFarQuads(vc, mat, scan, baseX, wy, baseZ, biome, light, fCamX, fCamY, fCamZ, dict);
          continue;
        }
        if (scan.cachedPhaseStep != phaseStep || scan.cachedOceanQuads == null) {
          scheduleAsyncOceanQuadsUpdate(scan, og, wy, biome, light, phaseStep, dict);
        }
        float[] cq = scan.cachedOceanQuads;
        if (cq == null) {
          emitFallbackFarQuads(vc, mat, scan, baseX, wy, baseZ, biome, light, fCamX, fCamY, fCamZ, dict);
          continue;
        }
        for (int i = 0, n = scan.cachedOceanQuadLen; (n - 7) > i; i += 8) {
          int faceType = Float.floatToRawIntBits(cq[i + 7]);
          int col = Float.floatToRawIntBits(cq[i + 6]);
          float x0 = cq[i] - fCamX, y0 = cq[i + 1] - fCamY, z0 = cq[i + 2] - fCamZ;
          float x1 = cq[i + 3] - fCamX, y1 = cq[i + 4] - fCamY, z1 = cq[i + 5] - fCamZ;
          if (faceType == 0) UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, x1, y0, z1, x0, y0, z1, x0, y0, z0, x1, y0, z0, col);
          else if (faceType == 1) UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, x0, y0, z1, x0, y0, z0, x0, y1, z0, x0, y1, z1, col);
          else if (faceType == 2) UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, col);
          else if (faceType == 3) UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, col);
          else UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, col);
        }
        continue;
      }
      emitFallbackFarQuads(vc, mat, scan, 0, 0.0f, 0, 0, 0, fCamX, fCamY, fCamZ, dict);
    }
    OceanWaveMarkerField.renderDebugMarkers(vc, mat, level, camPos.x, camPos.y, camPos.z);
    if (bufferSource instanceof MultiBufferSource.BufferSource bs) bs.endBatch(RawGeometry.AMBIANCE_VOLUMETRIC);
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
      for (int i = 0, n = fq.length; (n - 7) > i; i += 8) {
        int b = Float.floatToRawIntBits(fq[i + 5]), l = Float.floatToRawIntBits(fq[i + 6]);
        int col = dict.sampleVoxelColorFast(b, l, 256, 0, 184);
        float x0 = fq[i] - fCamX, yTop = (fq[i + 1] - fCamY) + 14.0f * WaterTideVoxelSimulator.VOXEL_STEP, z0 = fq[i + 2] - fCamZ;
        float x1 = fq[i + 3] - fCamX, z1 = fq[i + 4] - fCamZ;
        UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, x1, yTop, z1, x0, yTop, z1, x0, yTop, z0, x1, yTop, z0, col);
      }
      return;
    }
    int col = dict.sampleVoxelColorFast(biome, light, 256, 0, 184);
    float x0 = baseX - fCamX, yTop = (wy - fCamY) + 14.0f * WaterTideVoxelSimulator.VOXEL_STEP, z0 = baseZ - fCamZ;
    UnifiedVolumetricEngine.renderColorVoxelQuad(vc, mat, x0 + 16.0f, yTop, z0 + 16.0f, x0, yTop, z0 + 16.0f, x0, yTop, z0, x0 + 16.0f, yTop, z0, col);
  }


  private static final ThreadLocal<int[]> TLS_RING_DELTAS = ThreadLocal.withInitial(() -> new int[256]);
  private static final ThreadLocal<boolean[]> TLS_RING_USED = ThreadLocal.withInitial(() -> new boolean[256]);
  private static final ThreadLocal<FloatArrayList> TLS_QUAD_SCRATCH = ThreadLocal.withInitial(() -> new FloatArrayList(256));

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

    int colSink = dict.sampleVoxelColorFast(biome, light, 224, 0, 178);
    int colBody = dict.sampleVoxelColorFast(biome, light, 256, 0, 184);
    int colRise = dict.sampleVoxelColorFast(biome, light, 286, 12, 188);
    int sideCol = dict.sampleVoxelColorFast(biome, light, 218, 0, 168);

    int[] ringDeltas = TLS_RING_DELTAS.get();
    boolean[] ringUsed = TLS_RING_USED.get();
    FloatArrayList scratch = TLS_QUAD_SCRATCH.get();
    Arrays.fill(ringUsed, false);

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
        ringDeltas[idx] = (h > 1.35f) ? 2 : ((h > 0.58f) ? 1 : ((-0.58f > h) ? -1 : 0));
      }
    }

    scratch.clear();
    float step = WaterTideVoxelSimulator.VOXEL_STEP;

    for (int lz = 0; lz != 16; lz++) {
      int rBase = lz << 4;
      for (int lx = 0; lx != 16; lx++) {
        int idx = rBase + lx;
        int delta = ringDeltas[idx];
        if (delta == -99 || ringUsed[idx]) continue;

        int cWy = hasTerrainMask ? cellWy[idx] : (int) wy;
        int cBiome = hasTerrainMask ? cellBiome[idx] : biome;
        int cLight = hasTerrainMask ? cellLight[idx] : light;

        int w = 1;
        while (16 > (lx + w)) {
          int nIdx = idx + w;
          if (ringUsed[nIdx] || ringDeltas[nIdx] != delta) break;
          if (hasTerrainMask && (cellWy[nIdx] != cWy || cellBiome[nIdx] != cBiome || cellLight[nIdx] != cLight)) break;
          w++;
        }

        int d = 1;
        outer:
        while (16 > (lz + d)) {
          int nrBase = (lz + d) << 4;
          for (int dx = 0; dx != w; dx++) {
            int nIdx = nrBase + lx + dx;
            if (ringUsed[nIdx] || ringDeltas[nIdx] != delta) break outer;
            if (hasTerrainMask && (cellWy[nIdx] != cWy || cellBiome[nIdx] != cBiome || cellLight[nIdx] != cLight)) break outer;
          }
          d++;
        }

        for (int dz = 0; dz != d; dz++) {
          int nrBase = (lz + dz) << 4;
          for (int dx = 0; dx != w; dx++) ringUsed[nrBase + lx + dx] = true;
        }

        int topCol = hasTerrainMask
        ? ((delta > 0) ? dict.sampleVoxelColorFast(cBiome, cLight, 286, 12, 188)
        : ((0 > delta) ? dict.sampleVoxelColorFast(cBiome, cLight, 224, 0, 178)
        : dict.sampleVoxelColorFast(cBiome, cLight, 256, 0, 184)))
        : ((delta > 0) ? colRise : ((0 > delta) ? colSink : colBody));
        int sCol = hasTerrainMask ? dict.sampleVoxelColorFast(cBiome, cLight, 218, 0, 168) : sideCol;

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
            scratch.add(Float.intBitsToFloat(sCol)); scratch.add(Float.intBitsToFloat(2));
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
            scratch.add(Float.intBitsToFloat(sCol)); scratch.add(Float.intBitsToFloat(1));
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
            scratch.add(Float.intBitsToFloat(sCol)); scratch.add(Float.intBitsToFloat(4));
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
            scratch.add(Float.intBitsToFloat(sCol)); scratch.add(Float.intBitsToFloat(3));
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

  private static int sampleRingCellAsync(int[] ringDeltas, int lx, int lz, float wx, float wz, float t, float waveAmp) {
    if (lx >= 0 && 16 > lx && lz >= 0 && 16 > lz) return ringDeltas[(lz << 4) + lx];
    int cx = Mth.floor(wx) >> 4;
    int cz = Mth.floor(wz) >> 4;
    float h = OceanWaveMarkerField.evaluateOceanOrCoastHeightFast(cx, cz, wx + 0.5f, wz + 0.5f, 1.0f, 5, t, waveAmp);
    return (h > 1.35f) ? 2 : ((h > 0.58f) ? 1 : ((-0.58f > h) ? -1 : 0));
  }

}
