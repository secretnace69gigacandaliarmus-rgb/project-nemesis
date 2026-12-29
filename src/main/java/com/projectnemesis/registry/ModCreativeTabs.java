package com.projectnemesis.registry;

import com.projectnemesis.ProjectNemesis;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

public final class ModCreativeTabs {
    private static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, ProjectNemesis.MOD_ID);

    public static final RegistryObject<CreativeModeTab> MAIN = TABS.register("main", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.projectnemesis"))
            .icon(() -> ModItems.NEMESIS_TOOL.get().getDefaultInstance())
            .displayItems((parameters, output) -> {
                output.accept(ModItems.NEMESIS_SPAWN_EGG.get());
                output.accept(ModItems.NEMESIS_TOOL.get());
                output.accept(ModItems.COMMANDER.get());
            })
            .build());

    private ModCreativeTabs() {
    }

    public static void register(IEventBus modBus) {
        TABS.register(modBus);
    }
}
