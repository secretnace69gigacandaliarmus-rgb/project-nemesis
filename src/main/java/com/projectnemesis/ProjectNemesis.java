package com.projectnemesis;

import com.mojang.logging.LogUtils;
import com.projectnemesis.registry.ModCreativeTabs;
import com.projectnemesis.registry.ModEntities;
import com.projectnemesis.registry.ModItems;
import com.projectnemesis.registry.ModMenus;
import com.projectnemesis.registry.ModSounds;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

/**
 * Entry point. It only connects the registries to the mod event bus.
 * Everything else reacts to events, see {@code com.projectnemesis.events}.
 */
@Mod(ProjectNemesis.MOD_ID)
public final class ProjectNemesis {
    public static final String MOD_ID = "projectnemesis";
    public static final Logger LOGGER = LogUtils.getLogger();

    public ProjectNemesis() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        ModEntities.register(modBus);
        ModItems.register(modBus);
        ModMenus.register(modBus);
        ModCreativeTabs.register(modBus);
        ModSounds.register(modBus);
    }

    /** A resource name inside this mod, for example {@code projectnemesis:nemesis}. */
    public static ResourceLocation id(String path) {
        return new ResourceLocation(MOD_ID, path);
    }
}
