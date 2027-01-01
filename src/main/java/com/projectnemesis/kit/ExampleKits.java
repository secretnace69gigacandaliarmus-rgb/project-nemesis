package com.projectnemesis.kit;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;

import java.util.List;

/** Four kits to begin with. They are there the first time the mod runs and can be changed or deleted like any other. */
final class ExampleKits {
    private static final int OFFHAND = 150;
    private static final int FEET = 100;

    private ExampleKits() {
    }

    static List<GearKit> all() {
        return List.of(archer(), berserk(), alchemist(), tank());
    }

    private static final class Packer {
        private final ListTag items = new ListTag();

        private Packer put(int slot, ItemStack stack) {
            CompoundTag tag = stack.save(new CompoundTag());
            tag.putByte("Slot", (byte) slot);
            this.items.add(tag);
            return this;
        }

        private Packer put(int slot, Item item, int count) {
            return this.put(slot, new ItemStack(item, count));
        }

        private Packer wear(Item head, Item chest, Item legs, Item feet) {
            return this.put(FEET + 3, head, 1).put(FEET + 2, chest, 1).put(FEET + 1, legs, 1).put(FEET, feet, 1);
        }

        private GearKit as(String name) {
            return new GearKit(name, this.items);
        }
    }

    private static ItemStack with(Item item, Object... enchantments) {
        ItemStack stack = new ItemStack(item);
        for (int i = 0; i < enchantments.length; i += 2) {
            stack.enchant((Enchantment) enchantments[i], (Integer) enchantments[i + 1]);
        }
        return stack;
    }

    private static ItemStack potion(Item kind, Potion potion) {
        return PotionUtils.setPotion(new ItemStack(kind), potion);
    }

    private static GearKit archer() {
        return new Packer().wear(Items.LEATHER_HELMET, Items.CHAINMAIL_CHESTPLATE, Items.CHAINMAIL_LEGGINGS, Items.LEATHER_BOOTS)
                .put(0, with(Items.BOW, Enchantments.POWER_ARROWS, 3, Enchantments.PUNCH_ARROWS, 1)).put(1, Items.STONE_SWORD, 1)
                .put(2, Items.ENDER_PEARL, 4).put(3, Items.GOLDEN_APPLE, 2).put(4, Items.COOKED_BEEF, 16).put(5, Items.IRON_PICKAXE, 1).put(8, Items.COBBLESTONE, 64)
                .put(9, Items.ARROW, 64).put(10, Items.ARROW, 64).as("Archer");
    }

    private static GearKit berserk() {
        return new Packer().wear(Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS)
                .put(0, with(Items.DIAMOND_AXE, Enchantments.SHARPNESS, 2)).put(1, with(Items.DIAMOND_SWORD, Enchantments.SHARPNESS, 1))
                .put(2, potion(Items.POTION, Potions.STRENGTH)).put(3, potion(Items.POTION, Potions.SWIFTNESS)).put(4, Items.COOKED_BEEF, 16)
                .put(5, Items.IRON_PICKAXE, 1).put(6, Items.GOLDEN_APPLE, 1).put(8, Items.COBBLESTONE, 64).put(OFFHAND, Items.TOTEM_OF_UNDYING, 1).as("Berserk");
    }

    private static GearKit alchemist() {
        return new Packer().wear(Items.GOLDEN_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.GOLDEN_BOOTS)
                .put(0, with(Items.IRON_SWORD, Enchantments.SHARPNESS, 1)).put(1, potion(Items.SPLASH_POTION, Potions.STRONG_HARMING))
                .put(2, potion(Items.SPLASH_POTION, Potions.STRONG_HARMING)).put(3, potion(Items.SPLASH_POTION, Potions.POISON))
                .put(4, Items.COOKED_BEEF, 16).put(5, Items.IRON_PICKAXE, 1).put(6, potion(Items.SPLASH_POTION, Potions.STRONG_HEALING))
                .put(7, potion(Items.SPLASH_POTION, Potions.STRONG_HEALING)).put(8, Items.COBBLESTONE, 64)
                .put(9, potion(Items.SPLASH_POTION, Potions.STRONG_HEALING)).put(10, potion(Items.SPLASH_POTION, Potions.SLOWNESS))
                .put(11, potion(Items.POTION, Potions.FIRE_RESISTANCE)).put(OFFHAND, Items.SHIELD, 1).as("Alchemist");
    }

    private static GearKit tank() {
        return new Packer().put(FEET + 3, with(Items.DIAMOND_HELMET, Enchantments.ALL_DAMAGE_PROTECTION, 2))
                .put(FEET + 2, with(Items.DIAMOND_CHESTPLATE, Enchantments.ALL_DAMAGE_PROTECTION, 2))
                .put(FEET + 1, with(Items.DIAMOND_LEGGINGS, Enchantments.ALL_DAMAGE_PROTECTION, 2))
                .put(FEET, with(Items.DIAMOND_BOOTS, Enchantments.ALL_DAMAGE_PROTECTION, 2))
                .put(0, Items.IRON_SWORD, 1).put(3, Items.GOLDEN_APPLE, 4).put(4, Items.COOKED_BEEF, 24).put(5, Items.IRON_PICKAXE, 1).put(8, Items.COBBLESTONE, 64)
                .put(OFFHAND, Items.SHIELD, 1).as("Tank");
    }
}
