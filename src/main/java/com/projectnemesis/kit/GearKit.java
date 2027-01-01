package com.projectnemesis.kit;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

/**
 * A starter kit somebody has put together: a name and the things in it, stored like an inventory of a player in his file
 * (36 places, armor from 100, second hand 150).
 */
public record GearKit(String name, ListTag items) {
    public static final int MAX_NAME = 24;

    /** What a name may look like: nothing invisible, no line breaks, not too long. */
    public static String clean(String name) {
        String plain = net.minecraft.SharedConstants.filterText(name).strip();
        return plain.length() > MAX_NAME ? plain.substring(0, MAX_NAME).strip() : plain;
    }

    /** What stands for it in a list: the weapon, otherwise whatever comes first. */
    public ItemStack icon() {
        ItemStack first = ItemStack.EMPTY;
        for (Tag entry : this.items) {
            CompoundTag tag = (CompoundTag) entry;
            ItemStack stack = ItemStack.of(tag.copy());
            if (stack.isEmpty()) {
                continue;
            }
            if (tag.getByte("Slot") == 0) {
                return stack;
            }
            first = first.isEmpty() ? stack : first;
        }
        return first;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Name", this.name);
        tag.put("Items", this.items);
        return tag;
    }

    public static GearKit load(CompoundTag tag) {
        return new GearKit(clean(tag.getString("Name")), tag.getList("Items", Tag.TAG_COMPOUND));
    }
}
