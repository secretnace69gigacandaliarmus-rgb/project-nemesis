package com.projectnemesis.customization;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.registry.ModMenus;
import com.projectnemesis.rival.Rivals;
import com.projectnemesis.rival.StarterGear;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/**
 * The inventory of a Nemesis: armor and second hand on the left, everything else beside it, then the inventory of the one
 * who looks. If something was changed, it becomes his starter gear when the window closes.
 */
public class GearMenu extends AbstractContainerMenu {
    public static final int WIDTH = 200;
    public static final int HEIGHT = 208;
    public static final int GEAR_X = 8;
    public static final int GRID_X = 30;
    public static final int TOP_Y = 18;
    public static final int BELT_Y = TOP_Y + 3 * 18 + 4;
    public static final int PLAYER_Y = 126;

    /** The order on the screen, from the head down. */
    private static final EquipmentSlot[] WORN = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.OFFHAND};
    private static final int INVENTORY_SIZE = 41;
    private static final int SLOT_SIZE = 18;
    private static final int GRID_START = WORN.length;
    private static final int PLAYER_START = GRID_START + 36;
    private static final double MAX_DISTANCE_SQR = 24.0 * 24.0;

    @Nullable
    private final NemesisPlayer nemesis;
    @Nullable
    private final ListTag before;

    /** Client side. The server fills the slots over the network. */
    public GearMenu(int id, Inventory viewer, FriendlyByteBuf ignored) {
        this(id, viewer, new SimpleContainer(INVENTORY_SIZE), null);
    }

    /** Server side, working directly on his inventory. */
    public GearMenu(int id, Inventory viewer, NemesisPlayer nemesis) {
        this(id, viewer, nemesis.getInventory(), nemesis);
    }

    private GearMenu(int id, Inventory viewer, Container carried, @Nullable NemesisPlayer nemesis) {
        super(ModMenus.GEAR.get(), id);
        this.nemesis = nemesis;
        this.before = nemesis == null ? null : StarterGear.capture(nemesis.getInventory());
        for (int i = 0; i < WORN.length; i++) {
            this.addSlot(new WornSlot(carried, WORN[i], GEAR_X, TOP_Y + i * SLOT_SIZE));
        }
        this.addGrid(carried, 9, TOP_Y, 3);
        this.addGrid(carried, 0, BELT_Y, 1);
        this.addGrid(viewer, 9, PLAYER_Y, 3);
        this.addGrid(viewer, 0, PLAYER_Y + 58, 1);
    }

    private void addGrid(Container container, int firstIndex, int y, int rows) {
        boolean his = this.slots.size() < PLAYER_START;
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < 9; column++) {
                int index = firstIndex + row * 9 + column;
                int x = GRID_X + column * SLOT_SIZE;
                int slotY = y + row * SLOT_SIZE;
                this.addSlot(his ? new HisSlot(container, index, x, slotY) : new Slot(container, index, x, slotY));
            }
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return this.nemesis == null || this.nemesis.isAlive() && !this.nemesis.isRemoved() && mayEdit(player)
                && player.level() == this.nemesis.level() && player.distanceToSqr(this.nemesis) <= MAX_DISTANCE_SQR;
    }

    /** The editor is for builders and admins. In survival nobody disarms his rival with a menu. */
    public static boolean mayEdit(Player player) {
        return player.isCreative() || player.hasPermissions(2)
                // In director mode he is a spectator, but he has been asked already
                || player instanceof ServerPlayer director && Rivals.get(director.server).directors().directs(director);
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (this.nemesis != null && this.before != null) {
            this.nemesis.hands().backpack().forget();
            ListTag after = StarterGear.capture(this.nemesis.getInventory());
            if (!after.equals(this.before)) {
                this.nemesis.rival().setGear(after);
                Rivals.get(this.nemesis.server).setDirty();
                for (int i = 0; i < this.nemesis.getInventory().getContainerSize(); i++) {
                    ItemStack stack = this.nemesis.getInventory().getItem(i);
                    if (!stack.isEmpty()) {
                        StarterGear.mark(stack);
                    }
                }
            }
        }
    }

    /** Shift-click. Armor goes straight to the matching slot if it is free. */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = this.slots.get(index);
        ItemStack stack = slot.getItem();
        if (stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack before = stack.copy();
        boolean moved = false;
        if (index < PLAYER_START) {
            StarterGear.unmark(stack);
            moved = this.moveItemStackTo(stack, PLAYER_START, this.slots.size(), true);
        } else {
            EquipmentSlot wanted = LivingEntity.getEquipmentSlotForItem(stack);
            for (int i = 0; i < WORN.length && !moved; i++) {
                if (WORN[i] == wanted && !this.slots.get(i).hasItem()) {
                    moved = this.moveItemStackTo(stack, i, i + 1, false);
                }
            }
            moved = moved || this.moveItemStackTo(stack, GRID_START, PLAYER_START, false);
        }
        if (!moved) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) {
            slot.set(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        slot.onTake(player, stack);
        return before;
    }

    /** Things that leave his inventory are ordinary things again. */
    private static class HisSlot extends Slot {
        private HisSlot(Container container, int index, int x, int y) {
            super(container, index, x, y);
        }

        @Override
        public void onTake(Player player, ItemStack stack) {
            StarterGear.unmark(stack);
            super.onTake(player, stack);
        }
    }

    private static final class WornSlot extends HisSlot {
        private static final int FIRST_ARMOR = 36;
        private static final int OFFHAND = 40;
        private final EquipmentSlot type;

        private WornSlot(Container container, EquipmentSlot type, int x, int y) {
            super(container, type == EquipmentSlot.OFFHAND ? OFFHAND : FIRST_ARMOR + type.getIndex(), x, y);
            this.type = type;
            ResourceLocation empty = switch (type) {
                case HEAD -> InventoryMenu.EMPTY_ARMOR_SLOT_HELMET;
                case CHEST -> InventoryMenu.EMPTY_ARMOR_SLOT_CHESTPLATE;
                case LEGS -> InventoryMenu.EMPTY_ARMOR_SLOT_LEGGINGS;
                case FEET -> InventoryMenu.EMPTY_ARMOR_SLOT_BOOTS;
                default -> InventoryMenu.EMPTY_ARMOR_SLOT_SHIELD;
            };
            this.setBackground(InventoryMenu.BLOCK_ATLAS, empty);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return !this.type.isArmor() || LivingEntity.getEquipmentSlotForItem(stack) == this.type;
        }

        @Override
        public int getMaxStackSize() {
            return this.type.isArmor() ? 1 : super.getMaxStackSize();
        }
    }
}
