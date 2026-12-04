package com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules;

import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;

public final class WaterTopologyAnalyzer {
  public static void analyze(ClientLevel level, List<VoxelBrick> brickList, Long2ObjectOpenHashMap<VoxelBrick> brickMap) {
    // 1. Link 6-neighbors & compute loaded-chunk-safe shore gradients
    for (int i = 0, n = brickList.size(); i != n; i++) {
      VoxelBrick b = brickList.get(i);
      b.above = brickMap.get(net.minecraft.core.BlockPos.asLong(b.bx, b.by + 1, b.bz));
      b.below = brickMap.get(net.minecraft.core.BlockPos.asLong(b.bx, b.by - 1, b.bz));
      b.north = brickMap.get(net.minecraft.core.BlockPos.asLong(b.bx, b.by, b.bz - 1));
      b.south = brickMap.get(net.minecraft.core.BlockPos.asLong(b.bx, b.by, b.bz + 1));
      b.west  = brickMap.get(net.minecraft.core.BlockPos.asLong(b.bx - 1, b.by, b.bz));
      b.east  = brickMap.get(net.minecraft.core.BlockPos.asLong(b.bx + 1, b.by, b.bz));

      if (b.isAirBrick || b.isBeachSwash) {
        b.shoreDist = 0;
        b.exactShoreDist = 0.0f;
        b.shoreDirX = 0.0f;
        b.shoreDirZ = 0.0f;
        b.seabedElevation = 6.0f;
        continue;
      }

      b.exactShoreDist = 64.0f;
      int minDist = 8;
      float gx = 0.0f, gz = 0.0f;

      for (int dz = -4; 4 >= dz; dz++) {
        for (int dx = -4; 4 >= dx; dx++) {
          if (dx == 0 && dz == 0) continue;
          int nx = b.bx + dx, nz = b.bz + dz;
          // Rule #6 Fix: Ignore unloaded chunks so chunk borders never spawn false waves
          if (level != null && !level.hasChunk(nx >> 4, nz >> 4)) continue;

          VoxelBrick nb = brickMap.get(net.minecraft.core.BlockPos.asLong(nx, b.by, nz));
          float targetWeight = 0.0f;
          if (nb == null || nb.isAirBrick || nb.isBeachSwash) {
            int d = Math.abs(dx) + Math.abs(dz);
            if (minDist > d) minDist = d;
            targetWeight = 3.0f;
          } else if (1 >= nb.waterDepth && b.waterDepth > nb.waterDepth && 5 >= b.waterDepth) {
            targetWeight = 1.4f; // Ignore deep sinkholes (>5 deep) so holes don't spawn false crests
          }

          if (targetWeight > 0.0f) {
            float invD2 = targetWeight / (dx * dx + dz * dz);
            gx += dx * invD2;
            gz += dz * invD2;
          }
        }
      }

      b.shoreDist = minDist;
      float gLen = Mth.sqrt(gx * gx + gz * gz);
      b.shoreDirX = (gLen > 1.0e-4f) ? (gx / gLen) : 0.0f;
      b.shoreDirZ = (gLen > 1.0e-4f) ? (gz / gLen) : 0.0f;

      // Rule #2: Universal 1-4 block narrow channel detector
      int spanNS = measureOpenSpan(b, 0, -1, 5) + measureOpenSpan(b, 0, 1, 5) + 1;
      int spanEW = measureOpenSpan(b, -1, 0, 5) + measureOpenSpan(b, 1, 0, 5) + 1;
      b.isNarrowChannel = (4 >= spanNS && spanEW > 5) || (4 >= spanEW && spanNS > 5);
      if (b.isNarrowChannel) {
        if (spanEW > spanNS) { b.flowDirX = 1.0f; b.flowDirZ = 0.0f; }
        else { b.flowDirX = 0.0f; b.flowDirZ = 1.0f; }
      }
    }

    // 2. 28-pass Euclidean distance transform (propagates across loaded chunk borders seamlessly)
    for (int pass = 0; 28 > pass; pass++) {
      boolean changed = false;
      for (int i = 0, n = brickList.size(); i != n; i++) {
        VoxelBrick b = brickList.get(i);
        if (b.isAirBrick || b.isBeachSwash) continue;
        float best = b.exactShoreDist;
        if (b.north != null && best > b.north.exactShoreDist + 1.0f) best = b.north.exactShoreDist + 1.0f;
        if (b.south != null && best > b.south.exactShoreDist + 1.0f) best = b.south.exactShoreDist + 1.0f;
        if (b.west  != null && best > b.west.exactShoreDist  + 1.0f) best = b.west.exactShoreDist  + 1.0f;
        if (b.east  != null && best > b.east.exactShoreDist  + 1.0f) best = b.east.exactShoreDist  + 1.0f;
        if (b.exactShoreDist - best > 0.01f) { b.exactShoreDist = best; changed = true; }
      }
      if (!changed) break;
    }

    // 3. Connected-component flood fill for Basin Size (puddles vs rivers) & Confluence detection
    int[] visited = new int[brickList.size()];
    List<VoxelBrick> queue = new ArrayList<>(256);
    int stamp = 1;
    for (int i = 0, n = brickList.size(); i != n; i++) {
      VoxelBrick root = brickList.get(i);
      if (root.isAirBrick || root.isBeachSwash || root.basinStamp == stamp) continue;
      queue.clear();
      queue.add(root);
      root.basinStamp = stamp;
      double sumX = 0.0, sumZ = 0.0;
      float maxDist = 0.0f;

      for (int head = 0; queue.size() > head; head++) {
        VoxelBrick cur = queue.get(head);
        sumX += cur.bx + 0.5;
        sumZ += cur.bz + 0.5;
        if (cur.exactShoreDist > maxDist) maxDist = cur.exactShoreDist;
        VoxelBrick[] adj = { cur.north, cur.south, cur.east, cur.west };
        for (VoxelBrick nb : adj) {
          if (nb != null && !nb.isAirBrick && !nb.isBeachSwash && nb.basinStamp != stamp) {
            nb.basinStamp = stamp;
            queue.add(nb);
          }
        }
      }

      int size = queue.size();
      float cx = (float) (sumX / size);
      float cz = (float) (sumZ / size);
      boolean confluence = (size >= 140 && maxDist >= 5.5f);
      for (int k = 0; k != size; k++) {
        VoxelBrick member = queue.get(k);
        member.basinSize = size;
        member.basinCenterX = cx;
        member.basinCenterZ = cz;
        member.isConfluence = confluence && member.exactShoreDist >= 3.5f;
        member.baseTidePhase = member.exactShoreDist * 0.78f;
        member.activeRule = WaterRuleRegistry.resolve(member);
      }
    }

    // 4. 3-pass contour smooth & Rule #2 Beach Swash cutoff near narrow channels
    for (int pass = 0; 3 > pass; pass++) {
      for (int i = 0, n = brickList.size(); i != n; i++) {
        VoxelBrick b = brickList.get(i);
        if (b.isAirBrick || b.isBeachSwash) continue;
        float sum = b.baseTidePhase * 2.0f, w = 2.0f;
        if (b.north != null && !b.north.isAirBrick && !b.north.isBeachSwash) { sum += b.north.baseTidePhase; w += 1.0f; }
        if (b.south != null && !b.south.isAirBrick && !b.south.isBeachSwash) { sum += b.south.baseTidePhase; w += 1.0f; }
        if (b.east  != null && !b.east.isAirBrick  && !b.east.isBeachSwash)  { sum += b.east.baseTidePhase;  w += 1.0f; }
        if (b.west  != null && !b.west.isAirBrick  && !b.west.isBeachSwash)  { sum += b.west.baseTidePhase;  w += 1.0f; }
        b.baseTidePhase = sum / w;
      }
    }
  }

  private static int measureOpenSpan(VoxelBrick start, int dx, int dz, int maxSteps) {
    int count = 0;
    VoxelBrick cur = start;
    for (int s = 0; maxSteps > s; s++) {
      cur = (dx == 1) ? cur.east : (dx == -1) ? cur.west : (dz == 1) ? cur.south : cur.north;
      if (cur == null || cur.isAirBrick || cur.isBeachSwash) break;
      count++;
    }
    return count;
  }
}
