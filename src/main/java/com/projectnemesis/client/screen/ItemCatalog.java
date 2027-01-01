package com.projectnemesis.client.screen;

import com.projectnemesis.ProjectNemesis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Every item of the game and of all mods, the same as in the search of the creative inventory. */
final class ItemCatalog {
    private record Entry(ItemStack stack, String words) {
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
            BuiltInRegistries.ITEM.forEach(item -> stacks.add(new ItemStack(item)));
        }
        List<Entry> entries = new ArrayList<>(stacks.size());
        for (ItemStack stack : stacks) {
            if (!stack.isEmpty()) {
                entries.add(new Entry(stack, words(minecraft, stack)));
            }
        }
        return entries;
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
        words.append(BuiltInRegistries.ITEM.getKey(stack.getItem()));
        return words.toString().toLowerCase(Locale.ROOT);
    }

    /** Everything that contains all of these words. "@" in front of a word means the name of a mod. */
    List<ItemStack> find(String search) {
        String[] wanted = search.toLowerCase(Locale.ROOT).strip().split("\\s+");
        List<ItemStack> found = new ArrayList<>();
        for (Entry entry : this.entries) {
            boolean fits = true;
            for (String word : wanted) {
                fits &= word.startsWith("@") ? BuiltInRegistries.ITEM.getKey(entry.stack.getItem()).getNamespace().contains(word.substring(1)) : entry.words.contains(word);
            }
            if (fits) {
                found.add(entry.stack);
            }
        }
        return found;
    }
}
