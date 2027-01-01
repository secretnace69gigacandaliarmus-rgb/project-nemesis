package com.projectnemesis.client;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.client.screen.GearScreen;
import com.projectnemesis.registry.ModMenus;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.lwjgl.glfw.GLFW;

/** Everything in this package exists only on the client. A dedicated server never loads it. */
@Mod.EventBusSubscriber(modid = ProjectNemesis.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientModEvents {
    /** Opens the screen of the commander tool, also in spectator mode, where nobody can hold a tool. */
    public static final KeyMapping COMMANDER = new KeyMapping("key.projectnemesis.commander", GLFW.GLFW_KEY_N, "key.categories.projectnemesis");
    /** In and out of director mode. */
    public static final KeyMapping DIRECTOR = new KeyMapping("key.projectnemesis.director", GLFW.GLFW_KEY_K, "key.categories.projectnemesis");

    private ClientModEvents() {
    }

    @SubscribeEvent
    public static void onKeys(RegisterKeyMappingsEvent event) {
        event.register(COMMANDER);
        event.register(DIRECTOR);
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> MenuScreens.register(ModMenus.GEAR.get(), GearScreen::new));
    }
}
