package dev.overlaydeck;

import com.mojang.blaze3d.platform.InputConstants;
import dev.overlaydeck.render.OverlayRenderer;
import dev.overlaydeck.ui.DeckScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

public class OverlayDeckClient implements ClientModInitializer {
    public static KeyMapping OPEN_KEY, HIDE_ALL_KEY;

    @Override
    public void onInitializeClient() {
        Deck.I.load();

        // 1.21.9+ keybindings need a Category object.
        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("overlaydeck", "main"));
        OPEN_KEY = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.overlaydeck.open", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_GRAVE_ACCENT, category));
        HIDE_ALL_KEY = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.overlaydeck.hide_all", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, category));

        // Two HUD layers; the config decides which one actually draws (below or above the vanilla HUD).
        HudElementRegistry.attachElementBefore(VanillaHudElements.HOTBAR,
                Identifier.fromNamespaceAndPath("overlaydeck", "below_hud"),
                (g, dt) -> OverlayRenderer.renderHud(g, dt, false));
        HudElementRegistry.attachElementAfter(VanillaHudElements.CHAT,
                Identifier.fromNamespaceAndPath("overlaydeck", "above_hud"),
                (g, dt) -> OverlayRenderer.renderHud(g, dt, true));

        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> Deck.I.onJoin());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> Deck.I.shutdown());
    }

    private void tick(Minecraft mc) {
        while (OPEN_KEY.consumeClick()) {
            if (mc.screen == null && mc.level != null) mc.setScreen(new DeckScreen());
        }
        while (HIDE_ALL_KEY.consumeClick()) {
            Deck.I.cfg.globalHidden = !Deck.I.cfg.globalHidden;
            Deck.I.markDirty();
        }
        Deck.I.tick();
    }
}
