package com.projectnemesis.client.screen;

import com.projectnemesis.ProjectNemesis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.TooltipFlag;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Every item of the game and of all mods, the same as in the search of the creative inventory. */
final class ItemCatalog {
    private record Entry(ItemStack stack, String mod, String words) {
    }

    private static ItemCatalog last;

    private final ClientLevel level;
    private final String language;
    private final List<Entry> entries;

    private ItemCatalog(ClientLevel level, String language, List<Entry> entries) {
        this.level = level;
        this.language = language;
        this.entries = entries;
    }

    static ItemCatalog get() {
        Minecraft minecraft = Minecraft.getInstance();
        String language = minecraft.getLanguageManager().getSelected();
        if (last == null || last.level != minecraft.level || !last.language.equals(language)) {
            last = new ItemCatalog(minecraft.level, language, collect(minecraft));
        }
        return last;
    }

    private static List<Entry> collect(Minecraft minecraft) {
        List<ItemStack> stacks = new ArrayList<>();
        try {
            CreativeModeTabs.tryRebuildTabContents(minecraft.level.enabledFeatures(), true, minecraft.level.registryAccess());
            stacks.addAll(CreativeModeTabs.searchTab().getDisplayItems());
        } catch (RuntimeException e) {
            ProjectNemesis.LOGGER.error("The creative inventory could not be read, so the list only has one of each item", e);
        }
        if (stacks.isEmpty()) {
            ForgeRegistries.ITEMS.forEach(item -> stacks.add(new ItemStack(item)));
        }
        sort(stacks);
        List<Entry> entries = new ArrayList<>(stacks.size());
        for (ItemStack stack : stacks) {
            if (!stack.isEmpty()) {
                ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
                entries.add(new Entry(stack, id == null ? "" : id.getNamespace(), words(minecraft, stack)));
            }
        }
        return entries;
    }

    /** What one fights with comes first, and blocks at the very end. The creative inventory does it the other way around. */
    private static void sort(List<ItemStack> stacks) {
        Map<Item, Integer> places = new IdentityHashMap<>();
        int place = 0;
        for (ResourceKey<CreativeModeTab> key : List.of(CreativeModeTabs.COMBAT, CreativeModeTabs.FOOD_AND_DRINKS, CreativeModeTabs.TOOLS_AND_UTILITIES)) {
            CreativeModeTab tab = BuiltInRegistries.CREATIVE_MODE_TAB.get(key);
            if (tab != null) {
                for (ItemStack stack : tab.getDisplayItems()) {
                    places.putIfAbsent(stack.getItem(), place);
                }
            }
            place += 2;
        }
        stacks.sort(Comparator.comparingInt(stack -> places.getOrDefault(stack.getItem(), isWeaponOrArmor(stack) ? 1 : stack.getItem() instanceof BlockItem ? 9 : 7)));
    }

    /** Things of other mods, which have their own pages in the creative inventory. */
    private static boolean isWeaponOrArmor(ItemStack stack) {
        try {
            EquipmentSlot slot = LivingEntity.getEquipmentSlotForItem(stack);
            return slot.isArmor() ? stack.getAttributeModifiers(slot).containsKey(Attributes.ARMOR)
                    : stack.getItem() instanceof ProjectileWeaponItem || stack.getAttributeModifiers(EquipmentSlot.MAINHAND).containsKey(Attributes.ATTACK_DAMAGE);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** What one can search for: the name, the mod, and everything that is written below the name of books and potions. */
    private static String words(Minecraft minecraft, ItemStack stack) {
        StringBuilder words = new StringBuilder();
        try {
            if (stack.hasTag()) {
                for (Component line : stack.getTooltipLines(minecraft.player, TooltipFlag.NORMAL)) {
                    words.append(line.getString()).append('\n');
                }
            } else {
                words.append(stack.getHoverName().getString()).append('\n');
            }
        } catch (RuntimeException e) {
            // A broken item of another mod must not take the whole list away
            words.append(stack.getDescriptionId()).append('\n');
        }
        words.append(ForgeRegistries.ITEMS.getKey(stack.getItem()));
        return words.toString().toLowerCase(Locale.ROOT);
    }

    /** Everything that contains all of these words. "@" in front of a word means the name of a mod. */
    List<ItemStack> find(String search) {
        String[] wanted = search.toLowerCase(Locale.ROOT).strip().split("\\s+");
        List<ItemStack> found = new ArrayList<>();
        for (Entry entry : this.entries) {
            boolean fits = true;
            for (String word : wanted) {
                fits &= word.startsWith("@") ? entry.mod.contains(word.substring(1)) : entry.words.contains(word);
            }
            if (fits) {
                found.add(entry.stack);
            }
        }
        return found;
    }
}
