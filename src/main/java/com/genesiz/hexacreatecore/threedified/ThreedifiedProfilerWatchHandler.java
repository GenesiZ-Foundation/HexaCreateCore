package com.genesiz.hexacreatecore.threedified;

import com.genesiz.hexacreatecore.HexaCreateCore;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

@EventBusSubscriber(modid = HexaCreateCore.MODID, value = Dist.CLIENT)
public final class ThreedifiedProfilerWatchHandler {

  private ThreedifiedProfilerWatchHandler() {}

  private static boolean canSelect(Player player) {
    return player != null
      && player.level().isClientSide()
      && ThreedifiedProfiler.isVisible()
      && player.isShiftKeyDown()
      && player.getMainHandItem().isEmpty();
  }

  @SubscribeEvent
  public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
    if (event.getHand() != InteractionHand.MAIN_HAND) return;
    Player player = event.getEntity();
    if (!canSelect(player)) return;

    BlockState state = event.getLevel().getBlockState(event.getPos());
    Block block = state.getBlock();
    boolean added = ThreedifiedProfiler.watchBlock(block);
    String name = block.getName().getString();

    player.displayClientMessage(
      Component.literal(added
        ? "§b[Threedified] §aWatching block: §f" + name
        : "§b[Threedified] §eAlready watching: §f" + name),
      true
    );

    event.setCanceled(true);
    event.setCancellationResult(InteractionResult.SUCCESS);
  }

  @SubscribeEvent
  public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
    if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
    Player player = event.getEntity();
    if (!canSelect(player)) return;

    BlockState state = event.getLevel().getBlockState(event.getPos());
    Block block = state.getBlock();
    boolean removed = ThreedifiedProfiler.unwatchBlock(block);
    String name = block.getName().getString();

    player.displayClientMessage(
      Component.literal(removed
        ? "§b[Threedified] §cRemoved block: §f" + name
        : "§b[Threedified] §7Not watched: §f" + name),
      true
    );

    event.setCanceled(true);
  }

  @SubscribeEvent
  public static void onRightClickEntity(PlayerInteractEvent.EntityInteract event) {
    if (event.getHand() != InteractionHand.MAIN_HAND) return;
    Player player = event.getEntity();
    if (!canSelect(player)) return;

    EntityType<?> type = event.getTarget().getType();
    boolean added = ThreedifiedProfiler.watchEntity(type);
    String name = type.getDescription().getString();

    player.displayClientMessage(
      Component.literal(added
        ? "§b[Threedified] §aWatching entity: §f" + name
        : "§b[Threedified] §eAlready watching: §f" + name),
      true
    );

    event.setCanceled(true);
    event.setCancellationResult(InteractionResult.SUCCESS);
  }

  @SubscribeEvent
  public static void onLeftClickEntity(AttackEntityEvent event) {
    Player player = event.getEntity();
    if (!canSelect(player)) return;

    EntityType<?> type = event.getTarget().getType();
    boolean removed = ThreedifiedProfiler.unwatchEntity(type);
    String name = type.getDescription().getString();

    player.displayClientMessage(
      Component.literal(removed
        ? "§b[Threedified] §cRemoved entity: §f" + name
        : "§b[Threedified] §7Not watched: §f" + name),
      true
    );

    event.setCanceled(true);
  }

  @net.neoforged.bus.api.SubscribeEvent
  public static void onClientTick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
    if (!ThreedifiedProfiler.isVisible() || !ThreedifiedProfiler.hasWatchedItems()) return;
    net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
    if (mc.level == null || mc.player == null) return;

    // Measure watched entities in the client level
    for (net.minecraft.world.entity.Entity entity : mc.level.entitiesForRendering()) {
      if (entity == null) continue;
      EntityType<?> type = entity.getType();
      if (ThreedifiedProfiler.isWatched(type)) {
        String label = type.getDescription().getString();
        String modCat = ThreedifiedProfiler.resolveBlockOrEntityMod(type);
        long t = ThreedifiedProfiler.start();
        // Record active instance presence & spatial check
        entity.distanceToSqr(mc.player);
        ThreedifiedProfiler.stopWatched(label, modCat, t);
      }
    }

    // Measure watched blocks in a 32-block radius around the player (covers Flywheel/Create blocks too)
    if (!ThreedifiedProfiler.hasWatchedBlocks()) return;
    net.minecraft.core.BlockPos center = mc.player.blockPosition();
    int r = 24;
    int minChunkX = (center.getX() - r) >> 4;
    int maxChunkX = (center.getX() + r) >> 4;
    int minChunkZ = (center.getZ() - r) >> 4;
    int maxChunkZ = (center.getZ() + r) >> 4;

    for (int cx = minChunkX; cx <= maxChunkX; cx++) {
      for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
        var chunk = mc.level.getChunkSource().getChunkNow(cx, cz);
        if (chunk == null) continue;
        for (var be : chunk.getBlockEntities().values()) {
          if (be == null) continue;
          Block block = be.getBlockState().getBlock();
          if (ThreedifiedProfiler.isWatched(block)) {
            String label = block.getName().getString();
            String modCat = ThreedifiedProfiler.resolveBlockMod(block);
            long t = ThreedifiedProfiler.start();
            be.getBlockState();
            ThreedifiedProfiler.stopWatched(label, modCat, t);
          }
        }
      }
    }
  }

}
