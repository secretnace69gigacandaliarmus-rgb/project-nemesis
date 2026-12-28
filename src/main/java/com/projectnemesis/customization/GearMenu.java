package com.projectnemesis.customization;

import com.projectnemesis.entity.NemesisEntity;
import com.projectnemesis.registry.ModMenus;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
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

import java.util.List;

/** What a Nemesis wears, holds and carries: six slots for gear, 27 for his bag, then the inventory of the player. */
public class GearMenu extends AbstractContainerMenu {
    public static final int WIDTH = 200;
    public static final int HEIGHT = 186;
    public static final int GEAR_X = 8;
    public static final int GRID_X = 30;
    public static final int TOP_Y = 18;
    public static final int PLAYER_Y = 104;

    public static final List<EquipmentSlot> GEAR_SLOTS = List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
            EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND);

    private static final ResourceLocation EMPTY_WEAPON_SLOT = new ResourceLocation("item/empty_slot_sword");
    private static final int SLOT_SIZE = 18;
    private static final int BAG_START = GEAR_SLOTS.size();
    private static final int PLAYER_START = BAG_START + NemesisEntity.BAG_SIZE;
    private static final double MAX_DISTANCE_SQR = 10.0 * 10.0;

    private final Container gear;

    /** Client side. The server fills the slots over the network. */
    public GearMenu(int id, Inventory playerInventory, FriendlyByteBuf ignored) {
        this(id, playerInventory, new SimpleContainer(GEAR_SLOTS.size()), new SimpleContainer(NemesisEntity.BAG_SIZE));
    }

    /** Server side, working directly on the entity. */
    public GearMenu(int id, Inventory playerInventory, NemesisEntity nemesis) {
        this(id, playerInventory, new WornGear(nemesis), nemesis.getBag());
    }

    private GearMenu(int id, Inventory playerInventory, Container gear, Container bag) {
        super(ModMenus.GEAR.get(), id);
        this.gear = gear;
        for (int i = 0; i < GEAR_SLOTS.size(); i++) {
            this.addSlot(new GearSlot(gear, i, GEAR_X, TOP_Y + i * SLOT_SIZE));
        }
        this.addGrid(bag, 0, TOP_Y, 3);
        this.addGrid(playerInventory, 9, PLAYER_Y, 3);
        this.addGrid(playerInventory, 0, PLAYER_Y + 58, 1);
    }

    private void addGrid(Container container, int firstIndex, int y, int rows) {
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < 9; column++) {
                this.addSlot(new Slot(container, firstIndex + row * 9 + column, GRID_X + column * SLOT_SIZE, y + row * SLOT_SIZE));
            }
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return this.gear.stillValid(player);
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
        boolean moved;
        if (index < PLAYER_START) {
            moved = this.moveItemStackTo(stack, PLAYER_START, this.slots.size(), true);
        } else {
            EquipmentSlot wanted = LivingEntity.getEquipmentSlotForItem(stack);
            int gearSlot = GEAR_SLOTS.indexOf(wanted);
            moved = wanted.isArmor() && !this.slots.get(gearSlot).hasItem()
                    && this.moveItemStackTo(stack, gearSlot, gearSlot + 1, false);
            moved = moved || this.moveItemStackTo(stack, BAG_START, PLAYER_START, false);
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

    private static final class GearSlot extends Slot {
        private final EquipmentSlot type;

        private GearSlot(Container gear, int index, int x, int y) {
            super(gear, index, x, y);
            this.type = GEAR_SLOTS.get(index);
            switch (this.type) {
                case HEAD -> this.setBackground(InventoryMenu.BLOCK_ATLAS, InventoryMenu.EMPTY_ARMOR_SLOT_HELMET);
                case CHEST -> this.setBackground(InventoryMenu.BLOCK_ATLAS, InventoryMenu.EMPTY_ARMOR_SLOT_CHESTPLATE);
                case LEGS -> this.setBackground(InventoryMenu.BLOCK_ATLAS, InventoryMenu.EMPTY_ARMOR_SLOT_LEGGINGS);
                case FEET -> this.setBackground(InventoryMenu.BLOCK_ATLAS, InventoryMenu.EMPTY_ARMOR_SLOT_BOOTS);
                case OFFHAND -> this.setBackground(InventoryMenu.BLOCK_ATLAS, InventoryMenu.EMPTY_ARMOR_SLOT_SHIELD);
                case MAINHAND -> this.setBackground(InventoryMenu.BLOCK_ATLAS, EMPTY_WEAPON_SLOT);
            }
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

    /** Shows the equipment of the entity as a container. */
    private record WornGear(NemesisEntity nemesis) implements Container {
        @Override
        public int getContainerSize() {
            return GEAR_SLOTS.size();
        }

        @Override
        public boolean isEmpty() {
            return GEAR_SLOTS.stream().allMatch(slot -> this.nemesis.getItemBySlot(slot).isEmpty());
        }

        @Override
        public ItemStack getItem(int index) {
            return this.nemesis.getItemBySlot(GEAR_SLOTS.get(index));
        }

        @Override
        public ItemStack removeItem(int index, int count) {
            ItemStack rest = this.getItem(index).copy();
            ItemStack taken = rest.split(count);
            this.setItem(index, rest);
            return taken;
        }

        @Override
        public ItemStack removeItemNoUpdate(int index) {
            ItemStack stack = this.getItem(index);
            this.setItem(index, ItemStack.EMPTY);
            return stack;
        }

        @Override
        public void setItem(int index, ItemStack stack) {
            this.nemesis.setGear(GEAR_SLOTS.get(index), stack);
        }

        @Override
        public void setChanged() {
        }

        @Override
        public boolean stillValid(Player player) {
            return this.nemesis.isAlive() && this.nemesis.canBeEditedBy(player) && player.distanceToSqr(this.nemesis) <= MAX_DISTANCE_SQR;
        }

        @Override
        public void clearContent() {
            GEAR_SLOTS.forEach(slot -> this.nemesis.setGear(slot, ItemStack.EMPTY));
        }
    }
}
