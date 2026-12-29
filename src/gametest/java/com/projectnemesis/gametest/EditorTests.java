package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.BrainReport;
import com.projectnemesis.customization.Appearance;
import com.projectnemesis.customization.GearMenu;
import com.projectnemesis.customization.StarterTemplate;
import com.projectnemesis.rival.Rivals;
import com.projectnemesis.rival.StarterGear;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** The server side of the editor: who may use it, gear, and the template for new ones. */
@GameTestHolder(ProjectNemesis.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EditorTests {
    private static final int HEAD = 0;
    private static final int CHEST = 1;
    /** Menu index of the first slot that belongs to the player who looks. */
    private static final int VIEWER_SLOTS = 5 + 36;

    private EditorTests() {
    }

    @GameTest(template = Arena.TEMPLATE, batch = "editor_rights")
    public static void onlyCreativePlayersAndOperatorsMayEdit(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisPlayer nemesis = arena.nemesis(12, 12);
        ServerPlayer survivor = arena.player(10, 12, GameType.SURVIVAL);
        arena.check(!GearMenu.mayEdit(survivor), "A survival player may edit him");
        arena.check(GearMenu.mayEdit(arena.player(14, 12, GameType.CREATIVE)), "A creative player may not edit him");
        GearMenu menu = new GearMenu(1, survivor.getInventory(), nemesis);
        arena.check(!menu.stillValid(survivor), "A survival player can keep the gear menu open");
        helper.succeed();
    }

    @GameTest(template = Arena.TEMPLATE, batch = "gear_menu")
    public static void gearMenuChangesHisStarterGear(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisPlayer nemesis = arena.nemesis(12, 12);
        nemesis.getInventory().clearContent();
        nemesis.rival().setGear(null);
        ServerPlayer player = arena.player(10, 12, GameType.CREATIVE);
        // The menu shows the main inventory first, which starts at index 9
        player.getInventory().setItem(9, new ItemStack(Items.IRON_CHESTPLATE));
        player.getInventory().setItem(10, new ItemStack(Items.GOLDEN_APPLE, 5));
        GearMenu menu = new GearMenu(1, player.getInventory(), nemesis);
        arena.check(menu.stillValid(player), "The menu closes right away");

        menu.quickMoveStack(player, VIEWER_SLOTS);
        arena.check(nemesis.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE), "Shift-click does not put on the chestplate");
        menu.quickMoveStack(player, VIEWER_SLOTS + 1);
        arena.check(nemesis.getInventory().countItem(Items.GOLDEN_APPLE) == 5, "Shift-click does not give him the apples");
        arena.check(!menu.getSlot(HEAD).mayPlace(new ItemStack(Items.IRON_BOOTS)) && menu.getSlot(HEAD).mayPlace(new ItemStack(Items.IRON_HELMET)), "Boots fit on the head");
        menu.removed(player);
        arena.check(nemesis.rival().gear() != null && nemesis.rival().gear().size() == 2, "The change did not become his starter gear");
        arena.check(StarterGear.isMarked(nemesis.getItemBySlot(EquipmentSlot.CHEST)), "The chestplate could be farmed");

        GearMenu again = new GearMenu(2, player.getInventory(), nemesis);
        again.quickMoveStack(player, CHEST);
        arena.check(nemesis.getItemBySlot(EquipmentSlot.CHEST).isEmpty(), "Shift-click does not take off the chestplate");
        ItemStack back = player.getInventory().items.stream().filter(stack -> stack.is(Items.IRON_CHESTPLATE)).findFirst().orElse(ItemStack.EMPTY);
        arena.check(!back.isEmpty() && !StarterGear.isMarked(back), "The chestplate was lost or is still marked");
        helper.succeed();
    }

    @GameTest(template = Arena.TEMPLATE, batch = "starter_template")
    public static void newOnesStartLikeTheTemplate(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        StarterTemplate template = StarterTemplate.get(arena.server());
        NemesisPlayer model = arena.nemesis(6, 4, new ItemStack(Items.IRON_AXE), new ItemStack(Items.GOLDEN_BOOTS));
        Appearance appearance = new Appearance("Varok", "#FF5555", true, "file:knight.png", Appearance.Arms.WIDE);
        model.rival().setAppearance(appearance);
        template.capture(model.rival());
        Rivals rivals = Rivals.get(arena.server());
        rivals.forget(model.rival());
        NemesisPlayer copy = rivals.summon(arena.level, arena.at(12, 12), null);
        arena.check(copy.rival().appearance().equals(appearance), "Wrong look: " + copy.rival().appearance());
        arena.check(copy.getGameProfile().getName().equals("Varok") && copy.getDisplayName().getString().equals("Varok"), "Wrong name");
        arena.check(copy.getInventory().countItem(Items.IRON_AXE) == 1 && copy.getItemBySlot(EquipmentSlot.FEET).is(Items.GOLDEN_BOOTS), "Wrong gear");
        NemesisPlayer second = rivals.summon(arena.level, arena.at(16, 12), null);
        arena.check(second.rival().name().equals("Varok 2"), "Two of them have the same name: " + second.rival().name());
        copy.rival().setAppearance(Appearance.DEFAULT);
        copy.rival().setGear(null);
        template.capture(copy.rival());
        helper.succeed();
    }

    @GameTest(template = Arena.TEMPLATE, batch = "brain_report")
    public static void theBrainPageHasSomethingToShow(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisPlayer nemesis = arena.nemesis(12, 12);
        nemesis.nemesisBrain().learning().knowledge().player(java.util.UUID.randomUUID(), "Alex").fights = 2;
        CompoundTag report = BrainReport.write(nemesis.rival(), arena.server());
        arena.check(report.getInt("Instinct") > 2_000_000 && report.getInt("Level") == 1, "Wrong numbers: " + report);
        arena.check(report.getList("Players", 10).size() == 1, "The profile is missing");
        helper.succeed();
    }
}
