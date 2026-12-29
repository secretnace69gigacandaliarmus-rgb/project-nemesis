package com.projectnemesis.rival;

import com.projectnemesis.body.Backpack;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.memory.Habit;
import com.projectnemesis.brain.memory.PlayerProfile;
import com.projectnemesis.config.NemesisConfig;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ItemLike;
import net.minecraftforge.common.ToolActions;

import javax.annotation.Nullable;
import java.util.function.Predicate;

/**
 * What he brings along when he joins. If nobody has chosen his gear, he brings the same as his prey has, so the fight is
 * even. Everything from here is marked and vanishes when he dies, otherwise he would be a source of endless loot.
 */
public final class StarterGear {
    private static final String MARK = "projectnemesis_starter";
    private static final int OFFHAND_SLOT = 40;
    private static final int ARMOR_SLOT = 36;
    /** Whoever blocks for a larger share of the fights hides behind his shield. */
    private static final double SHIELD_USER = 0.2;

    private StarterGear() {
    }

    public static void give(NemesisPlayer body, Rival rival, @Nullable ServerPlayer prey) {
        ListTag wanted = rival.gear() != null ? rival.gear() : matching(body, rival, prey);
        ListTag current = marked(body.getInventory());
        if (sameItems(current, wanted)) {
            return;
        }
        clearMarked(body.getInventory());
        for (Tag entry : wanted) {
            CompoundTag tag = (CompoundTag) entry;
            ItemStack stack = ItemStack.of(tag.copy());
            if (stack.isEmpty()) {
                continue;
            }
            mark(stack);
            int slot = index(tag.getByte("Slot") & 255);
            if (slot >= 0 && slot < body.getInventory().getContainerSize() && body.getInventory().getItem(slot).isEmpty()) {
                body.getInventory().setItem(slot, stack);
            } else {
                body.getInventory().add(stack);
            }
        }
        body.hands().backpack().forget();
        body.hands().backpack().dress();
    }

    /** From the numbers Minecraft uses in files (armor from 100, second hand 150) to the position in the inventory. */
    private static int index(int saved) {
        return saved >= 150 ? OFFHAND_SLOT : saved >= 100 ? ARMOR_SLOT + saved - 100 : saved;
    }

    private static int saved(int index) {
        return index == OFFHAND_SLOT ? 150 : index >= ARMOR_SLOT ? 100 + index - ARMOR_SLOT : index;
    }

    // ------------------------------------------------------------------ Marks

    public static void mark(ItemStack stack) {
        stack.getOrCreateTag().putBoolean(MARK, true);
    }

    public static boolean isMarked(ItemStack stack) {
        return stack.getTag() != null && stack.getTag().getBoolean(MARK);
    }

    public static ItemStack unmark(ItemStack stack) {
        if (isMarked(stack)) {
            stack.removeTagKey(MARK);
        }
        return stack;
    }

    private static ListTag marked(Inventory inventory) {
        return list(inventory, StarterGear::isMarked);
    }

    private static void clearMarked(Inventory inventory) {
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (isMarked(inventory.getItem(i))) {
                inventory.setItem(i, ItemStack.EMPTY);
            }
        }
    }

    /** Everything he carries, as the new starter gear. */
    public static ListTag capture(Inventory inventory) {
        return list(inventory, stack -> true);
    }

    private static ListTag list(Inventory inventory, Predicate<ItemStack> which) {
        ListTag list = new ListTag();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (!stack.isEmpty() && which.test(stack)) {
                CompoundTag tag = unmark(stack.copy()).save(new CompoundTag());
                tag.putByte("Slot", (byte) saved(i));
                list.add(tag);
            }
        }
        return list;
    }

    /** He moves things around in his inventory, so only kinds and amounts are compared. */
    private static boolean sameItems(ListTag a, ListTag b) {
        return describe(a).equals(describe(b));
    }

    private static java.util.Map<String, Integer> describe(ListTag list) {
        java.util.Map<String, Integer> sums = new java.util.HashMap<>();
        for (Tag entry : list) {
            ItemStack stack = ItemStack.of(((CompoundTag) entry).copy());
            if (!stack.isEmpty()) {
                CompoundTag extra = stack.getTag() == null ? new CompoundTag() : stack.getTag().copy();
                extra.remove("Damage");
                sums.merge(stack.getItem().getDescriptionId() + extra, stack.getCount(), Integer::sum);
            }
        }
        return sums;
    }

    // ------------------------------------------------------------------ Gear like that of his prey

    private static ListTag matching(NemesisPlayer body, Rival rival, @Nullable ServerPlayer prey) {
        Inventory gear = new Inventory(body);
        boolean known = prey != null && NemesisConfig.GEAR_LIKE_PREY.get() && hasAnything(prey);
        if (known) {
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                if (slot.isArmor()) {
                    gear.setItem(ARMOR_SLOT + slot.getIndex(), copy(prey.getItemBySlot(slot)));
                }
            }
            Inventory theirs = prey.getInventory();
            ItemStack sword = best(theirs, stack -> !isAxe(stack) && Backpack.damage(stack) > 1.0, stack -> Backpack.damage(stack) * Math.min(2.0, Backpack.speed(stack)));
            ItemStack axe = best(theirs, StarterGear::isAxe, Backpack::damage);
            gear.setItem(0, copy(sword));
            gear.setItem(1, axe.isEmpty() && hidesBehindShield(rival, prey) ? new ItemStack(axeLike(sword)) : copy(axe));
            ItemStack bow = best(theirs, stack -> stack.getItem() instanceof BowItem || stack.getItem() instanceof CrossbowItem, stack -> 1.0 + stack.getEnchantmentTags().size());
            gear.setItem(2, copy(bow));
            if (!bow.isEmpty()) {
                gear.setItem(9, new ItemStack(Items.ARROW, 32));
            }
            ItemStack apple = best(theirs, stack -> stack.is(Items.GOLDEN_APPLE) || stack.is(Items.ENCHANTED_GOLDEN_APPLE), ItemStack::getCount);
            if (!apple.isEmpty()) {
                gear.setItem(3, new ItemStack(Items.GOLDEN_APPLE, Math.min(8, apple.getCount())));
            }
            boolean shield = !best(theirs, Backpack::isShield, stack -> 1.0).isEmpty();
            if (shield) {
                gear.setItem(OFFHAND_SLOT, new ItemStack(Items.SHIELD));
            }
        } else {
            gear.setItem(0, new ItemStack(Items.IRON_SWORD));
            gear.setItem(OFFHAND_SLOT, new ItemStack(Items.SHIELD));
        }
        // What every player has with him on a journey
        gear.setItem(4, new ItemStack(Items.COOKED_BEEF, 24));
        gear.setItem(5, new ItemStack(Items.IRON_PICKAXE));
        gear.setItem(6, new ItemStack(Items.IRON_SHOVEL));
        gear.setItem(7, new ItemStack(Items.COBBLESTONE, 64));
        return capture(gear);
    }

    /** An axe is the answer to a shield, so he brings one if he remembers that this player blocks a lot. */
    private static boolean hidesBehindShield(Rival rival, ServerPlayer prey) {
        PlayerProfile profile = rival.learning(prey.server).knowledge().knownPlayer(prey.getUUID());
        return profile != null && profile.fights > 0 && profile.rate(Habit.SHIELD) > SHIELD_USER;
    }

    /** Not better than what the other one fights with. */
    private static Item axeLike(ItemStack sword) {
        if (sword.getItem() instanceof TieredItem tiered && tiered.getTier() instanceof Tiers tier) {
            return switch (tier) {
                case WOOD -> Items.WOODEN_AXE;
                case STONE -> Items.STONE_AXE;
                case IRON -> Items.IRON_AXE;
                case GOLD -> Items.GOLDEN_AXE;
                case DIAMOND -> Items.DIAMOND_AXE;
                case NETHERITE -> Items.NETHERITE_AXE;
            };
        }
        return sword.isEmpty() ? Items.STONE_AXE : Items.IRON_AXE;
    }

    private static boolean hasAnything(ServerPlayer prey) {
        if (prey.getArmorValue() > 0) {
            return true;
        }
        return !best(prey.getInventory(), stack -> Backpack.damage(stack) > 1.0, Backpack::damage).isEmpty();
    }

    private static boolean isAxe(ItemStack stack) {
        return stack.canPerformAction(ToolActions.AXE_DIG);
    }

    /** The same item with the same enchantments, but new and without anything that is personal. */
    private static ItemStack copy(ItemStack stack) {
        if (stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack copy = new ItemStack((ItemLike) stack.getItem());
        EnchantmentHelper.setEnchantments(EnchantmentHelper.getEnchantments(stack), copy);
        return copy;
    }

    private static ItemStack best(Inventory inventory, Predicate<ItemStack> which, java.util.function.ToDoubleFunction<ItemStack> value) {
        ItemStack best = ItemStack.EMPTY;
        double bestValue = 0.0;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (!stack.isEmpty() && which.test(stack) && value.applyAsDouble(stack) > bestValue) {
                bestValue = value.applyAsDouble(stack);
                best = stack;
            }
        }
        return best;
    }
}
