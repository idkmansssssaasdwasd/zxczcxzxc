package dev.overlaydeck;

import com.mojang.blaze3d.platform.InputConstants;
import dev.overlaydeck.render.OverlayRenderer;
import dev.overlaydeck.ui.DeckScreen;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

public class OverlayDeckClient implements ClientModInitializer {
   public static KeyMapping OPEN_KEY;
   public static KeyMapping HIDE_ALL_KEY;

   @Override
   public void onInitializeClient() {
      // Tell JavaCPP (FFmpeg natives) where to unpack its libraries - must happen before any FFmpeg class loads.
      try {
         Path natives = FabricLoader.getInstance().getGameDir().resolve("overlaydeck").resolve("natives");
         Files.createDirectories(natives);
         System.setProperty("org.bytedeco.javacpp.cachedir", natives.toAbsolutePath().toString());
      } catch (Throwable ignored) {
      }

      Deck.I.load();
      KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("overlaydeck", "main"));
      OPEN_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.overlaydeck.open", InputConstants.Type.KEYSYM, 96, category));
      HIDE_ALL_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.overlaydeck.hide_all", InputConstants.Type.KEYSYM, -1, category));
      HudElementRegistry.attachElementBefore(
         VanillaHudElements.HOTBAR, Identifier.fromNamespaceAndPath("overlaydeck", "below_hud"), (g, dt) -> OverlayRenderer.renderHud(g, dt, false)
      );
      HudElementRegistry.attachElementAfter(
         VanillaHudElements.CHAT, Identifier.fromNamespaceAndPath("overlaydeck", "above_hud"), (g, dt) -> OverlayRenderer.renderHud(g, dt, true)
      );
      ClientTickEvents.END_CLIENT_TICK.register(this::tick);
      ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> Deck.I.onJoin());
      ClientLifecycleEvents.CLIENT_STOPPING.register(client -> Deck.I.shutdown());
   }

   private void tick(Minecraft mc) {
      while (OPEN_KEY.consumeClick()) {
         if (mc.gui.screen() == null && mc.level != null) {
            mc.gui.setScreen(new DeckScreen());
         }
      }

      while (HIDE_ALL_KEY.consumeClick()) {
         Deck.I.cfg.globalHidden = !Deck.I.cfg.globalHidden;
         Deck.I.markDirty();
      }

      Deck.I.tick();
   }
}
