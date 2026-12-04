package com.genesiz.hexacreatecore.threedified.volumetrics.hooks.water_rules;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

@EventBusSubscriber(modid = "hexacreatecore", value = Dist.CLIENT)
public final class OceanMarkerDebugCommand {

  private OceanMarkerDebugCommand() {}

  @SubscribeEvent
  public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
    event.getDispatcher().register(
      Commands.literal("threedified")
        .then(Commands.literal("oceanmarker")
          .then(Commands.literal("show")
            .executes(ctx -> {
              OceanWaveMarkerField.setDebugShowMarkers(true);
              ctx.getSource().sendSuccess(
                () -> Component.literal("Ocean wave markers shown (" + OceanWaveMarkerField.getMarkerCount() + " loaded)."),
                false
              );
              return 1;
            })
          )
          .then(Commands.literal("hide")
            .executes(ctx -> {
              OceanWaveMarkerField.setDebugShowMarkers(false);
              ctx.getSource().sendSuccess(
                () -> Component.literal("Ocean wave markers hidden."),
                false
              );
              return 1;
            })
          )
          .then(Commands.literal("regenerate")
            .executes(ctx -> {
              int count = OceanWaveMarkerField.regenerateMarkers(Minecraft.getInstance().level);
              ctx.getSource().sendSuccess(
                () -> Component.literal("Regenerated ocean wave markers (" + count + " markers, origin at " + OceanWaveMarkerField.getOriginX() + ", " + OceanWaveMarkerField.getOriginZ() + ")."),
                false
              );
              return 1;
            })
          )
          .then(Commands.literal("pregenerate")
            .then(Commands.literal("show")
              .executes(ctx -> {
                OceanPregenHudRenderer.setVisible(true);
                ctx.getSource().sendSuccess(
                  () -> Component.literal("§b[Threedified] §aOcean pregen HUD shown."),
                  false
                );
                return 1;
              })
            )
            .then(Commands.literal("hide")
              .executes(ctx -> {
                OceanPregenHudRenderer.setVisible(false);
                ctx.getSource().sendSuccess(
                  () -> Component.literal("§b[Threedified] §7Ocean pregen HUD hidden."),
                  false
                );
                return 1;
              })
            )
            .then(Commands.literal("anchored")
              .executes(ctx -> {
                OceanPregenHudRenderer.setAnchored(true);
                ctx.getSource().sendSuccess(
                  () -> Component.literal("§b[Threedified] §eOcean pregen HUD anchored in world."),
                  false
                );
                return 1;
              })
            )
            .then(Commands.literal("follow")
              .executes(ctx -> {
                OceanPregenHudRenderer.setAnchored(false);
                ctx.getSource().sendSuccess(
                  () -> Component.literal("§b[Threedified] §aOcean pregen HUD following player."),
                  false
                );
                return 1;
              })
            )
            .then(Commands.literal("cancel")
              .executes(ctx -> {
                OceanWaveMarkerField.cancelPregeneration();
                ctx.getSource().sendSuccess(
                  () -> Component.literal("Ocean wave pregeneration cancelled."),
                  false
                );
                return 1;
              })
            )
            .then(Commands.argument("originX", IntegerArgumentType.integer())
              .then(Commands.argument("originY", IntegerArgumentType.integer())
                .then(Commands.argument("originZ", IntegerArgumentType.integer())
                  .then(Commands.argument("radius", IntegerArgumentType.integer(1, 512))
                    .executes(ctx -> {
                      int ox = IntegerArgumentType.getInteger(ctx, "originX");
                      int oy = IntegerArgumentType.getInteger(ctx, "originY");
                      int oz = IntegerArgumentType.getInteger(ctx, "originZ");
                      int radius = IntegerArgumentType.getInteger(ctx, "radius");
                      int total = OceanWaveMarkerField.startPregeneration(
                        Minecraft.getInstance().level, ox, oy, oz, radius
                      );
                      ctx.getSource().sendSuccess(
                        () -> Component.literal("Started ocean wave pregeneration around (" + ox + ", " + oy + ", " + oz + ") with radius " + radius + " chunks (" + total + " chunks)."),
                        false
                      );
                      return 1;
                    })
                  )
                )
              )
            )
          )
        )
    );
  }
}

