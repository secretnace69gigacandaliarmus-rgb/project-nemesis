package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.customization.Appearance;
import com.projectnemesis.customization.GearMenu;
import com.projectnemesis.customization.StarterTemplate;
import com.projectnemesis.entity.NemesisEntity;
import com.projectnemesis.registry.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** The server side of the editor: who may use it, gear, and the template for new ones. */
@GameTestHolder(ProjectNemesis.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EditorTests {
    /** Menu index of the first slot that belongs to the player. */
    private static final int PLAYER_SLOTS = GearMenu.GEAR_SLOTS.size() + NemesisEntity.BAG_SIZE;

    private EditorTests() {
    }

    @GameTest(template = Arena.TEMPLATE, batch = "editor_rights")
    public static void onlyCreativePlayersAndOperatorsMayEdit(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisEntity nemesis = arena.nemesis(12, 12);
        ServerPlayer survivor = arena.player(10, 12, GameType.SURVIVAL);
        arena.check(!nemesis.canBeEditedBy(survivor), "A survival player may edit him");
        arena.check(nemesis.canBeEditedBy(arena.player(14, 12, GameType.CREATIVE)), "A creative player may not edit him");
        GearMenu menu = new GearMenu(1, survivor.getInventory(), nemesis);
        arena.check(!menu.stillValid(survivor), "A survival player can keep the gear menu open");
        helper.succeed();
    }

    @GameTest(template = Arena.TEMPLATE, batch = "gear_menu")
    public static void gearMenuDressesHim(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisEntity nemesis = arena.nemesis(12, 12);
        ServerPlayer player = arena.player(10, 12, GameType.CREATIVE);
        // The menu shows the main inventory first, which starts at index 9.
        player.getInventory().setItem(9, new ItemStack(Items.IRON_CHESTPLATE));
        player.getInventory().setItem(10, new ItemStack(Items.GOLDEN_APPLE, 5));
        GearMenu menu = new GearMenu(1, player.getInventory(), nemesis);
        arena.check(menu.stillValid(player), "The menu closes right away");

        menu.quickMoveStack(player, PLAYER_SLOTS);
        arena.check(nemesis.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE), "Shift-click does not put on the chestplate");
        menu.quickMoveStack(player, PLAYER_SLOTS + 1);
        arena.check(nemesis.getBag().getItem(0).getCount() == 5, "Shift-click does not fill the bag");

        Slot head = menu.getSlot(GearMenu.GEAR_SLOTS.indexOf(EquipmentSlot.HEAD));
        Slot hand = menu.getSlot(GearMenu.GEAR_SLOTS.indexOf(EquipmentSlot.MAINHAND));
        arena.check(!head.mayPlace(new ItemStack(Items.IRON_BOOTS)) && head.mayPlace(new ItemStack(Items.IRON_HELMET)), "Boots fit on the head");
        hand.set(new ItemStack(Items.DIAMOND_SWORD));
        arena.check(nemesis.getMainHandItem().is(Items.DIAMOND_SWORD), "The sword does not get into his hand");

        menu.quickMoveStack(player, GearMenu.GEAR_SLOTS.indexOf(EquipmentSlot.CHEST));
        arena.check(nemesis.getItemBySlot(EquipmentSlot.CHEST).isEmpty(), "Shift-click does not take off the chestplate");
        arena.check(player.getInventory().countItem(Items.IRON_CHESTPLATE) == 1, "The chestplate was lost or doubled");
        helper.succeed();
    }

    @GameTest(template = Arena.TEMPLATE, batch = "starter_template")
    public static void newOnesStartLikeTheTemplate(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        StarterTemplate template = StarterTemplate.get(arena.level.getServer());
        NemesisEntity blank = arena.nemesis(4, 4);
        NemesisEntity model = arena.nemesis(6, 4);
        Appearance appearance = new Appearance("Varok", "#FF5555", true, "file:knight.png", Appearance.Arms.WIDE);
        model.setAppearance(appearance);
        model.setGear(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_AXE));
        model.setGear(EquipmentSlot.FEET, new ItemStack(Items.GOLDEN_BOOTS));
        model.getBag().setItem(3, new ItemStack(Items.ARROW, 12));
        template.capture(model);

        NemesisEntity first = spawnNew(arena, 12, 12);
        // What happens to one of them must not change the template.
        first.getMainHandItem().setDamageValue(100);
        first.getBag().clearContent();
        NemesisEntity second = spawnNew(arena, 16, 12);
        template.capture(blank);
        NemesisEntity third = spawnNew(arena, 20, 12);

        arena.check(second.getAppearance().equals(appearance), "Wrong look: " + second.getAppearance());
        arena.check(second.getMainHandItem().is(Items.IRON_AXE) && second.getMainHandItem().getDamageValue() == 0, "Wrong weapon");
        arena.check(second.getItemBySlot(EquipmentSlot.FEET).is(Items.GOLDEN_BOOTS), "Wrong boots");
        arena.check(second.getBag().getItem(3).getCount() == 12, "Wrong bag");
        arena.check(third.getAppearance().equals(Appearance.DEFAULT) && third.getMainHandItem().isEmpty() && third.getBag().isEmpty(),
                "An empty template still gives something");
        helper.succeed();
    }

    private static NemesisEntity spawnNew(Arena arena, int x, int z) {
        return ModEntities.NEMESIS.get().spawn(arena.level, arena.helper.absolutePos(new BlockPos(x, Arena.FLOOR, z)), MobSpawnType.SPAWN_EGG);
    }

    @GameTest(template = Arena.TEMPLATE, batch = "drops")
    public static void dropsHisGearAndBagWhenHeDies(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisEntity nemesis = arena.nemesis(12, 12);
        nemesis.setGear(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
        nemesis.setGear(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        nemesis.getBag().setItem(7, new ItemStack(Items.GOLDEN_APPLE, 2));
        nemesis.hurt(arena.level.damageSources().generic(), 10000.0F);
        arena.check(!nemesis.isAlive(), "He survived 10000 damage");
        for (Item item : new Item[]{Items.DIAMOND_SWORD, Items.IRON_CHESTPLATE, Items.GOLDEN_APPLE}) {
            arena.check(arena.itemsAround(nemesis).stream().anyMatch(drop -> drop.getItem().is(item)), "He did not drop " + item);
        }
        arena.check(nemesis.getBag().isEmpty(), "The bag is still full, items are doubled");
        helper.succeed();
    }
}
