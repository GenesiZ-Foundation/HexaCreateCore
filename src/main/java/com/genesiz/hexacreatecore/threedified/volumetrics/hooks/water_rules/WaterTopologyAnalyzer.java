package com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules;

import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.WaterTideVoxelSimulator.VoxelBrick;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;

public final class WaterTopologyAnalyzer {
  public static void analyze(ClientLevel level, List<VoxelBrick> brickList, Long2ObjectOpenHashMap<VoxelBrick> brickMap) {
    List<VoxelBrick> coastalBricks = new ArrayList<>(512);
    boolean anyUnresolvedCoastal = false;

    for (int i = 0, n = brickList.size(); i != n; i++) {
      VoxelBrick b = brickList.get(i);
      if (!b.neighborsLinked) {
        VoxelBrick up = brickMap.get(net.minecraft.core.BlockPos.asLong(b.bx, b.by + 1, b.bz));
        VoxelBrick dn = brickMap.get(net.minecraft.core.BlockPos.asLong(b.bx, b.by - 1, b.bz));
        VoxelBrick no = brickMap.get(net.minecraft.core.BlockPos.asLong(b.bx, b.by, b.bz - 1));
        VoxelBrick so = brickMap.get(net.minecraft.core.BlockPos.asLong(b.bx, b.by, b.bz + 1));
        VoxelBrick we = brickMap.get(net.minecraft.core.BlockPos.asLong(b.bx - 1, b.by, b.bz));
        VoxelBrick ea = brickMap.get(net.minecraft.core.BlockPos.asLong(b.bx + 1, b.by, b.bz));

        b.above = up; if (up != null) up.below = b;
        b.below = dn; if (dn != null) dn.above = b;
        b.north = no; if (no != null) no.south = b;
        b.south = so; if (so != null) so.north = b;
        b.west  = we; if (we != null) we.east  = b;
        b.east  = ea; if (ea != null) ea.west  = b;
        b.neighborsLinked = true;
        b.activeRule = null;
      }

      if (b.isAirBrick) continue;

      if (OceanWaveMarkerField.applyCachedFieldToBrick(b)) {
        b.isNarrowChannel = false;
        b.isConfluence = false;
        if (b.activeRule == null) b.activeRule = WaterRuleRegistry.resolve(b);
        continue;
      }

      coastalBricks.add(b);
      if (b.activeRule == null) {
        anyUnresolvedCoastal = true;
      }
    }

    int mCount = coastalBricks.size();
    if (mCount == 0 || !anyUnresolvedCoastal) return;

    for (int i = 0; i != mCount; i++) {
      VoxelBrick b = coastalBricks.get(i);
      if (b.isBeachSwash) {
        b.shoreDist = 0;
        b.exactShoreDist = 0.0f;
        b.shoreDirX = 0.0f;
        b.shoreDirZ = 0.0f;
        b.seabedElevation = 6.0f;
        continue;
      }

      boolean oceanReachable = OceanWaveMarkerField.isOceanReachableChunk(b.bx >> 4, b.bz >> 4);
      b.exactShoreDist = 32.0f;
      int minDist = 8;
      float gx = 0.0f, gz = 0.0f;

      for (int dz = -4; 4 >= dz; dz++) {
        for (int dx = -4; 4 >= dx; dx++) {
          if (dx == 0 && dz == 0) continue;
          int nx = b.bx + dx, nz = b.bz + dz;
          VoxelBrick nb = brickMap.get(net.minecraft.core.BlockPos.asLong(nx, b.by, nz));
          float targetWeight = 0.0f;
          if (nb == null || nb.isAirBrick || nb.isBeachSwash) {
            if (level != null && !level.hasChunk(nx >> 4, nz >> 4)) continue;
            int d = Math.abs(dx) + Math.abs(dz);
            if (minDist > d) minDist = d;
            targetWeight = 3.0f;
          } else if (1 >= nb.waterDepth && b.waterDepth > nb.waterDepth && 5 >= b.waterDepth) {
            targetWeight = 1.4f;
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
      if (!oceanReachable || gLen > 1.0e-4f) {
        b.shoreDirX = (gLen > 1.0e-4f) ? (gx / gLen) : 0.0f;
        b.shoreDirZ = (gLen > 1.0e-4f) ? (gz / gLen) : 0.0f;
      }

      int spanNS = measureOpenSpan(b, 0, -1, 5) + measureOpenSpan(b, 0, 1, 5) + 1;
      int spanEW = measureOpenSpan(b, -1, 0, 5) + measureOpenSpan(b, 1, 0, 5) + 1;
      b.isNarrowChannel = !oceanReachable && ((4 >= spanNS && spanEW > 5) || (4 >= spanEW && spanNS > 5));
      if (b.isNarrowChannel) {
        if (spanEW > spanNS) { b.flowDirX = 1.0f; b.flowDirZ = 0.0f; }
        else { b.flowDirX = 0.0f; b.flowDirZ = 1.0f; }
      }
    }

    for (int pass = 0; 14 > pass; pass++) {
      boolean changed = false;
      for (int i = 0; i != mCount; i++) {
        VoxelBrick b = coastalBricks.get(i);
        if (b.isBeachSwash) continue;
        float best = b.exactShoreDist;
        if (b.north != null && best > b.north.exactShoreDist + 1.0f) best = b.north.exactShoreDist + 1.0f;
        if (b.south != null && best > b.south.exactShoreDist + 1.0f) best = b.south.exactShoreDist + 1.0f;
        if (b.west  != null && best > b.west.exactShoreDist  + 1.0f) best = b.west.exactShoreDist  + 1.0f;
        if (b.east  != null && best > b.east.exactShoreDist  + 1.0f) best = b.east.exactShoreDist  + 1.0f;
        if (b.exactShoreDist - best > 0.01f) { b.exactShoreDist = best; changed = true; }
      }
      if (!changed) break;
    }

    List<VoxelBrick> queue = new ArrayList<>(256);
    for (int i = 0; i != mCount; i++) {
      coastalBricks.get(i).basinStamp = 0;
    }
    for (int i = 0; i != mCount; i++) {
      VoxelBrick root = coastalBricks.get(i);
      if (root.isBeachSwash || root.basinStamp == 1) continue;
      queue.clear();
      queue.add(root);
      root.basinStamp = 1;
      double sumX = 0.0, sumZ = 0.0;
      float maxDist = 0.0f;
      boolean basinTouchesOcean = false;

      for (int head = 0; queue.size() > head; head++) {
        VoxelBrick cur = queue.get(head);
        if (cur.isOceanBiome || OceanWaveMarkerField.isOceanReachableChunk(cur.bx >> 4, cur.bz >> 4)) {
          basinTouchesOcean = true;
        }
        sumX += cur.bx + 0.5;
        sumZ += cur.bz + 0.5;
        if (cur.exactShoreDist > maxDist) maxDist = cur.exactShoreDist;
        VoxelBrick[] adj = { cur.north, cur.south, cur.east, cur.west };
        for (VoxelBrick nb : adj) {
          if (nb != null && !nb.isAirBrick && !nb.isBeachSwash && nb.basinStamp != 1 && 32.0f > nb.exactShoreDist) {
            nb.basinStamp = 1;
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
        boolean memberOcean = basinTouchesOcean || OceanWaveMarkerField.isOceanReachableChunk(member.bx >> 4, member.bz >> 4);
        if (memberOcean) {
          member.isOceanBiome = true;
          member.isRiverBiome = false;
          member.isNarrowChannel = false;
        }
        member.basinSize = memberOcean ? Math.max(size, 256) : size;
        member.basinCenterX = cx;
        member.basinCenterZ = cz;
        member.isConfluence = confluence && member.exactShoreDist >= 3.5f;
        member.baseTidePhase = member.exactShoreDist * 0.78f;
        member.activeRule = WaterRuleRegistry.resolve(member);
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
