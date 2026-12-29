// SPDX-License-Identifier: MPL-2.0
package net.lizistired.cavedust;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.loading.FMLPaths;
import org.lwjgl.glfw.GLFW;

@Mod.EventBusSubscriber(modid = CaveDustMod.MOD_ID, value = Dist.CLIENT)
public final class CaveDustClient {
    private static final String CATEGORY = "key.category.cavedust.spook";
    private static final KeyMapping TOGGLE_KEY = new KeyMapping(
            "key.cavedust.toggle", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_KP_ADD, CATEGORY);
    private static final KeyMapping RELOAD_KEY = new KeyMapping(
            "key.cavedust.reload", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_KP_ENTER, CATEGORY);
    private static CaveDustConfig config;

    private CaveDustClient() {}

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END && config != null) {
            CaveDustRuntime.tick(Minecraft.getInstance(), config, TOGGLE_KEY, RELOAD_KEY);
        }
    }

    static CaveDustConfig config() { return config; }

    @Mod.EventBusSubscriber(modid = CaveDustMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModEvents {
        private ModEvents() {}

        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> config = CaveDustConfig.load(FMLPaths.CONFIGDIR.get().resolve("cavedust.json")));
        }

        @SubscribeEvent
        public static void registerKeyMappings(RegisterKeyMappingsEvent event) {
            event.register(TOGGLE_KEY);
            event.register(RELOAD_KEY);
        }
    }
}
