package com.genesiz.hexacreatecore.hexcasting.everbook;

import com.genesiz.hexacreatecore.HexaCreateCore;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import punchy.api.PunchyApi;

@EventBusSubscriber(modid = HexaCreateCore.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class PunchyEverbookCompat {
  private static final Logger LOG = LoggerFactory.getLogger("HexaCreateCore/PunchyCompat");
  private static final String CLOSED_CLIP = "everbook_player";
  private static final String OPEN_CLIP = "my_animation_2";
  private static volatile boolean punchyAvailable = false;

  @SubscribeEvent
  public static void onClientSetup(FMLClientSetupEvent event) {
    if (!ModList.get().isLoaded("punchy")) return;

    event.enqueueWork(() -> {
      try {
        PunchyHookBridge.register();
        punchyAvailable = true;
      } catch (LinkageError | RuntimeException e) {
        punchyAvailable = false;
        LOG.warn("[Compat] Punchy API mismatch ({}); skipping Everbook clip remap.", e.toString());
      }
    });
  }

  public static boolean isPunchyControllingBook() {
    if (!punchyAvailable) return false;
    try {
      return PunchyHookBridge.isActive();
    } catch (LinkageError | RuntimeException e) {
      punchyAvailable = false;
      return false;
    }
  }

  private static final class PunchyHookBridge {
    private static void register() {
      PunchyApi.remapClips(HexaCreateCore.MODID, (clipName, mainHand) -> {
        if (CLOSED_CLIP.equals(clipName)) {
          var player = Minecraft.getInstance().player;
          if (player != null && EverbookPlayerAnimController.isPlayerBookOpen(player)) {
            return OPEN_CLIP;
          }
        }
        return clipName;
      });
    }

    private static boolean isActive() {
      return PunchyApi.isActive();
    }
  }
}
