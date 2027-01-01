package com.projectnemesis.rival;

import com.projectnemesis.body.Backpack;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.memory.Habit;
import com.projectnemesis.brain.memory.PlayerProfile;
import com.projectnemesis.compat.Firearms;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.kit.GearKit;
import com.projectnemesis.kit.Kits;
import com.projectnemesis.squad.GearChoice;
import com.projectnemesis.squad.Loadout;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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

    /**
     * @param model the player whose gear is the measure, if nobody has chosen anything else
     * @param fresh everything new, even if he still has it
     */
    public static void give(NemesisPlayer body, Rival rival, @Nullable ServerPlayer model, boolean fresh) {
        ListTag wanted = wanted(body, rival, model);
        ListTag current = marked(body.getInventory());
        if (!fresh && sameItems(current, wanted)) {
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

    /** What was chosen for him or his team, what is set in his editor, or the same as the other one has. */
    private static ListTag wanted(NemesisPlayer body, Rival rival, @Nullable ServerPlayer model) {
        GearChoice choice = Rivals.get(body.server).squads().gearOf(rival);
        ListTag things = switch (choice.loadout()) {
            case KIT, LIKE_ME -> choice.things();
            case RANDOM -> anyKit(rival);
            case IRON, DIAMOND, NETHERITE -> armed(body, choice.loadout());
            case OWN -> null;
        };
        return things != null ? things : rival.gear() != null ? rival.gear() : matching(body, rival, model);
    }

    /** It depends on him and on how often he has died, so it stays the same in between. */
    @Nullable
    private static ListTag anyKit(Rival rival) {
        List<GearKit> kits = List.copyOf(Kits.get().all());
        return kits.isEmpty() ? null : kits.get(RandomSource.create(rival.id().getLeastSignificantBits() * 31L + rival.deaths() * 7919L).nextInt(kits.size())).items();
    }

    /** From the numbers Minecraft uses in files (armor from 100, second hand 150) to the position in the inventory. */
    private static int index(int saved) {
        return saved >= 150 ? OFFHAND_SLOT : saved >= 100 ? ARMOR_SLOT + saved - 100 : saved;
    }

    private static int saved(int index) {
        return index == OFFHAND_SLOT ? 150 : index >= ARMOR_SLOT ? 100 + index - ARMOR_SLOT : index;
    }

    /** Everything he has is replaced by this, at once. */
    public static void replace(NemesisPlayer body, ListTag things) {
        Inventory inventory = body.getInventory();
        body.stopUsingItem();
        inventory.clearContent();
        for (Tag entry : things) {
            CompoundTag tag = (CompoundTag) entry;
            ItemStack stack = ItemStack.of(tag.copy());
            int slot = index(tag.getByte("Slot") & 255);
            if (!stack.isEmpty() && slot >= 0 && slot < inventory.getContainerSize()) {
                mark(stack);
                inventory.setItem(slot, stack);
            }
        }
        body.rival().fresh = false;
        body.hands().backpack().forget();
    }

    /** What a client has sent, without anything that cannot be: wrong places, things that do not exist, a thousand swords in one slot. */
    public static ListTag check(ListTag things) {
        ListTag good = new ListTag();
        Set<Integer> taken = new HashSet<>();
        for (Tag entry : things) {
            if (!(entry instanceof CompoundTag tag)) {
                continue;
            }
            int saved = tag.getByte("Slot") & 255;
            boolean place = saved < ARMOR_SLOT || saved >= 100 && saved < 104 || saved == 150;
            ItemStack stack = ItemStack.of(tag.copy());
            if (place && !stack.isEmpty() && taken.add(saved)) {
                stack.setCount(Math.min(stack.getCount(), saved >= 100 && saved < 104 ? 1 : stack.getMaxStackSize()));
                CompoundTag clean = unmark(stack).save(new CompoundTag());
                clean.putByte("Slot", (byte) saved);
                good.add(clean);
            }
        }
        return good;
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
            if (Firearms.get().isGun(stack)) {
                // Bullets and settings change all the time
                sums.merge(Firearms.get().name(stack), stack.getCount(), Integer::sum);
            } else if (!stack.isEmpty()) {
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
        if (prey != null && NemesisConfig.GEAR_LIKE_PREY.get() && hasAnything(prey)) {
            copyFrom(prey, gear, hidesBehindShield(rival, prey));
        } else {
            gear.setItem(0, new ItemStack(Items.IRON_SWORD));
            gear.setItem(OFFHAND_SLOT, new ItemStack(Items.SHIELD));
        }
        addProvisions(gear, 5);
        return capture(gear);
    }

    /** The same as this player has with him, for a whole team. Also works for somebody in creative mode. */
    public static ListTag like(ServerPlayer player) {
        Inventory gear = new Inventory(player);
        copyFrom(player, gear, false);
        addProvisions(gear, 5);
        return capture(gear);
    }

    private static void copyFrom(ServerPlayer other, Inventory gear, boolean axeNeeded) {
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot.isArmor()) {
                gear.setItem(ARMOR_SLOT + slot.getIndex(), copy(other.getItemBySlot(slot)));
            }
        }
        Inventory theirs = other.getInventory();
        ItemStack sword = best(theirs, stack -> !isAxe(stack) && !Firearms.get().isGun(stack) && Backpack.damage(stack) > 1.0,
                stack -> Backpack.damage(stack) * Math.min(2.0, Backpack.speed(stack)));
        ItemStack axe = best(theirs, StarterGear::isAxe, Backpack::damage);
        gear.setItem(0, copy(sword));
        gear.setItem(1, axe.isEmpty() && axeNeeded ? new ItemStack(axeLike(sword)) : copy(axe));
        ItemStack bow = best(theirs, stack -> stack.getItem() instanceof BowItem || stack.getItem() instanceof CrossbowItem, stack -> 1.0 + stack.getEnchantmentTags().size());
        gear.setItem(2, copy(bow));
        if (!bow.isEmpty()) {
            gear.setItem(9, new ItemStack(Items.ARROW, 32));
        }
        // The gun he is holding, or the one that lies closest to his hand
        ItemStack held = other.getMainHandItem();
        ItemStack gun = Firearms.get().isGun(held) ? held : best(theirs, Firearms.get()::isGun, stack -> 1.0);
        if (!gun.isEmpty()) {
            addGun(gear, gun, 8);
        }
        ItemStack apple = best(theirs, stack -> stack.is(Items.GOLDEN_APPLE) || stack.is(Items.ENCHANTED_GOLDEN_APPLE), ItemStack::getCount);
        if (!apple.isEmpty()) {
            gear.setItem(3, new ItemStack(Items.GOLDEN_APPLE, Math.min(8, apple.getCount())));
        }
        if (!best(theirs, Backpack::isShield, stack -> 1.0).isEmpty()) {
            gear.setItem(OFFHAND_SLOT, new ItemStack(Items.SHIELD));
        }
    }

    /** A gun with six magazines. */
    private static void addGun(Inventory gear, ItemStack gun, int slot) {
        ItemStack copy = Firearms.get().copy(gun);
        gear.setItem(slot, copy);
        int at = 18;
        for (ItemStack ammo : Firearms.get().ammo(copy, Math.max(24, Firearms.get().loaded(copy) * 6))) {
            if (at < ARMOR_SLOT) {
                gear.setItem(at++, ammo);
            }
        }
    }

    /** What every player has with him on a journey. */
    private static void addProvisions(Inventory gear, int slot) {
        gear.setItem(4, new ItemStack(Items.COOKED_BEEF, 24));
        gear.setItem(slot, new ItemStack(Items.IRON_PICKAXE));
        gear.setItem(slot + 1, new ItemStack(Items.IRON_SHOVEL));
        gear.setItem(slot + 2, new ItemStack(Items.COBBLESTONE, 64));
    }

    // ------------------------------------------------------------------ Gear for a whole team

    private static ListTag armed(NemesisPlayer body, Loadout loadout) {
        Item[] things = switch (loadout) {
            case NETHERITE -> new Item[]{Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS, Items.NETHERITE_SWORD, Items.NETHERITE_AXE};
            case DIAMOND -> new Item[]{Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS, Items.DIAMOND_SWORD, Items.DIAMOND_AXE};
            default -> new Item[]{Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS, Items.IRON_SWORD, Items.IRON_AXE};
        };
        Inventory gear = new Inventory(body);
        wear(gear, things);
        gear.setItem(0, new ItemStack(things[4]));
        gear.setItem(1, new ItemStack(things[5]));
        gear.setItem(2, new ItemStack(Items.BOW));
        gear.setItem(9, new ItemStack(Items.ARROW, 48));
        gear.setItem(3, new ItemStack(Items.GOLDEN_APPLE, 3));
        gear.setItem(OFFHAND_SLOT, new ItemStack(Items.SHIELD));
        addProvisions(gear, 5);
        return capture(gear);
    }

    private static void wear(Inventory gear, Item[] armor) {
        for (int i = 0; i < 4; i++) {
            gear.setItem(ARMOR_SLOT + 3 - i, new ItemStack(armor[i]));
        }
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
        if (prey.getArmorValue() > 0 || !best(prey.getInventory(), Firearms.get()::isGun, stack -> 1.0).isEmpty()) {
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
        if (Firearms.get().isGun(stack)) {
            return Firearms.get().copy(stack);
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
