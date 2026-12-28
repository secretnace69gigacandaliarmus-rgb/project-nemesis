package com.projectnemesis.registry;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.customization.GearMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModMenus {
    private static final DeferredRegister<MenuType<?>> MENU_TYPES =
            DeferredRegister.create(ForgeRegistries.MENU_TYPES, ProjectNemesis.MOD_ID);

    public static final RegistryObject<MenuType<GearMenu>> GEAR = MENU_TYPES.register("gear",
            () -> IForgeMenuType.create(GearMenu::new));

    private ModMenus() {
    }

    public static void register(IEventBus modBus) {
        MENU_TYPES.register(modBus);
    }
}
