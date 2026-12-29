package com.projectnemesis.registry;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.customization.CommanderItem;
import com.projectnemesis.customization.NemesisToolItem;
import com.projectnemesis.customization.SummonItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModItems {
    private static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, ProjectNemesis.MOD_ID);

    /** The name is older than the player body. Keeping it means that nobody loses the item. */
    public static final RegistryObject<SummonItem> NEMESIS_SPAWN_EGG = ITEMS.register("nemesis_spawn_egg",
            () -> new SummonItem(new Item.Properties().rarity(Rarity.RARE)));

    public static final RegistryObject<NemesisToolItem> NEMESIS_TOOL = ITEMS.register("nemesis_tool",
            () -> new NemesisToolItem(new Item.Properties().stacksTo(1).rarity(Rarity.RARE)));

    /** Teams, orders, treasures and games. */
    public static final RegistryObject<CommanderItem> COMMANDER = ITEMS.register("commander",
            () -> new CommanderItem(new Item.Properties().stacksTo(1).rarity(Rarity.RARE)));

    private ModItems() {
    }

    public static void register(IEventBus modBus) {
        ITEMS.register(modBus);
    }
}
