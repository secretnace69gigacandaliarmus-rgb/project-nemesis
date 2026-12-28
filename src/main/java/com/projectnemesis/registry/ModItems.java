package com.projectnemesis.registry;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.customization.NemesisToolItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModItems {
    private static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, ProjectNemesis.MOD_ID);

    private static final int EGG_BACKGROUND = 0x1D1B24;
    private static final int EGG_SPOTS = 0xE0263C;

    public static final RegistryObject<ForgeSpawnEggItem> NEMESIS_SPAWN_EGG = ITEMS.register("nemesis_spawn_egg",
            () -> new ForgeSpawnEggItem(ModEntities.NEMESIS, EGG_BACKGROUND, EGG_SPOTS, new Item.Properties()));

    public static final RegistryObject<NemesisToolItem> NEMESIS_TOOL = ITEMS.register("nemesis_tool",
            () -> new NemesisToolItem(new Item.Properties().stacksTo(1).rarity(Rarity.RARE)));

    private ModItems() {
    }

    public static void register(IEventBus modBus) {
        ITEMS.register(modBus);
    }
}
