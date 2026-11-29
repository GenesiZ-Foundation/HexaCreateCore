package com.genesiz.hexacreatecore.mixins.compat;

import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.ClientHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Mixin(value = ClientHooks.class, remap = false)
public abstract class ClientTickGuardMixin {

  @Unique
  private static final Logger HEXA_COMPAT_LOG = LoggerFactory.getLogger("HexaCreateCore/Compat");

  @Unique
  private static final Set<String> WARNED_CLASSES = ConcurrentHashMap.newKeySet();

  @Redirect(
    method = { "fireClientTickPre", "fireClientTickPost", "onKeyInput" },
    at = @At(value = "INVOKE", target = "Lnet/neoforged/bus/api/IEventBus;post(Lnet/neoforged/bus/api/Event;)Lnet/neoforged/bus/api/Event;"),
    require = 0
  )
  private static Event hexacreatecore$guardClientEvents(IEventBus bus, Event event) throws Throwable {
    try {
      return bus.post(event);
    } catch (Throwable t) {
      if (t instanceof VirtualMachineError) throw t;
      Minecraft mc = Minecraft.getInstance();
      if (mc == null || mc.level == null || mc.player == null) {
        StackTraceElement[] stack = t.getStackTrace();
        String culprit = (stack.length > 0) ? stack[0].getClassName() : "unknown";
        if (WARNED_CLASSES.add(culprit)) {
          HEXA_COMPAT_LOG.warn(
            "[Compat] Suppressed title-screen client event crash from '{}' ({}: {}).",
            culprit, t.getClass().getSimpleName(), t.getMessage()
          );
        }
        return event;
      }
      throw t;
    }
  }
}
