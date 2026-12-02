package com.genesiz.hexacreatecore.threedified;

import com.genesiz.hexacreatecore.HexaCreateCore;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

@EventBusSubscriber(modid = HexaCreateCore.MODID, value = Dist.CLIENT)
public final class ThreedifiedClientCommands {

  private ThreedifiedClientCommands() {}

  @SubscribeEvent
  public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
    event.getDispatcher().register(
      Commands.literal("threedified")
        .then(Commands.literal("profiler")
          .then(Commands.literal("show").executes(ctx -> {
            ThreedifiedProfiler.setVisible(true);
            ctx.getSource().sendSuccess(() -> Component.literal("§b[Threedified] §aProfiler HUD shown."), false);
            return 1;
          }))
          .then(Commands.literal("hide").executes(ctx -> {
            ThreedifiedProfiler.setVisible(false);
            ctx.getSource().sendSuccess(() -> Component.literal("§b[Threedified] §7Profiler HUD hidden."), false);
            return 1;
          }))
          .then(Commands.literal("anchored").executes(ctx -> {
            ThreedifiedProfiler.setAnchored(true);
            ctx.getSource().sendSuccess(() -> Component.literal("§b[Threedified] §eProfiler HUD anchored in world."), false);
            return 1;
          }))
          .then(Commands.literal("follow").executes(ctx -> {
            ThreedifiedProfiler.setAnchored(false);
            ctx.getSource().sendSuccess(() -> Component.literal("§b[Threedified] §aProfiler HUD following player."), false);
            return 1;
          }))
          .then(Commands.literal("blame")
            .executes(ctx -> {
              if (ThreedifiedBlameSampler.startBlame(ThreedifiedBlameSampler.TargetSide.CLIENT)) {
                ctx.getSource().sendSuccess(() -> Component.literal("§b[Threedified] §eSampling Client thread & resource packs for 8s..."), false);
              } else {
                ctx.getSource().sendSuccess(() -> Component.literal("§b[Threedified] §cBlame scan already running."), false);
              }
              return 1;
            })
            .then(Commands.literal("client").executes(ctx -> {
              if (ThreedifiedBlameSampler.startBlame(ThreedifiedBlameSampler.TargetSide.CLIENT)) {
                ctx.getSource().sendSuccess(() -> Component.literal("§b[Threedified] §eSampling Client thread & resource packs for 8s..."), false);
              } else {
                ctx.getSource().sendSuccess(() -> Component.literal("§b[Threedified] §cBlame scan already running."), false);
              }
              return 1;
            }))
            .then(Commands.literal("server").executes(ctx -> {
              if (ThreedifiedBlameSampler.startBlame(ThreedifiedBlameSampler.TargetSide.SERVER)) {
                ctx.getSource().sendSuccess(() -> Component.literal("§b[Threedified] §eSampling Server tick thread for 8s..."), false);
              } else {
                ctx.getSource().sendSuccess(() -> Component.literal("§b[Threedified] §cBlame scan already running or no local server."), false);
              }
              return 1;
            }))
          )
        )
    );
  }
}
