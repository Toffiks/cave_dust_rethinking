// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

@Mod(value = CaveDustMod.MOD_ID, dist = Dist.CLIENT)
public final class CaveDustClient {
    private static final String CATEGORY = "key.category.cavedust.spook";
    private static final KeyMapping TOGGLE_KEY = new KeyMapping(
            "key.cavedust.toggle", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_KP_ADD, CATEGORY);
    private static final KeyMapping RELOAD_KEY = new KeyMapping(
            "key.cavedust.reload", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_KP_ENTER, CATEGORY);
    private static CaveDustConfig config;

    public CaveDustClient(IEventBus modEventBus, ModContainer container) {
        modEventBus.addListener(this::onClientSetup);
        modEventBus.addListener(this::registerKeyMappings);
        NeoForge.EVENT_BUS.addListener(this::onClientTick);
        container.registerExtensionPoint(IConfigScreenFactory.class,
                (ignored, parent) -> new CaveDustConfigScreen(parent));
    }

    private void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> config = CaveDustConfig.load(FMLPaths.CONFIGDIR.get().resolve("cavedust.json")));
    }

    private void registerKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(TOGGLE_KEY);
        event.register(RELOAD_KEY);
    }

    private void onClientTick(ClientTickEvent.Post event) {
        if (config == null) return;
        Minecraft client = Minecraft.getInstance();
        // Vanilla only advances its ParticleEngine on a normal (or stepped) world tick.
        // Do not queue new dust during /tick freeze; still let the runtime clear disconnected worlds.
        if (client.level != null && client.player != null && !client.level.tickRateManager().runsNormally()) return;
        CaveDustRuntime.tick(client, config, TOGGLE_KEY, RELOAD_KEY);
    }

    static CaveDustConfig config() { return config; }
}
