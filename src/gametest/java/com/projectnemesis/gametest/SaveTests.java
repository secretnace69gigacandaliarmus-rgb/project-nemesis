package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.customization.Appearance;
import com.projectnemesis.entity.NemesisEntity;
import com.projectnemesis.registry.ModEntities;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Saving and loading. The restart of a whole server is tested by tools/server-test.sh. */
@GameTestHolder(ProjectNemesis.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SaveTests {
    private SaveTests() {
    }

    @GameTest(template = Arena.TEMPLATE, batch = "save_and_load")
    public static void everythingSurvivesSavingAndLoading(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisEntity original = arena.nemesis(12, 12);
        Appearance appearance = new Appearance("Varok", "gold", true, "Notch", Appearance.Arms.SLIM);
        original.setAppearance(appearance);
        original.setHealth(17.0F);
        original.setGear(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
        original.setGear(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        original.getBag().setItem(5, new ItemStack(Items.GOLDEN_APPLE, 3));
        original.getBag().setItem(26, new ItemStack(Items.ENDER_PEARL, 16));

        NemesisEntity copy = reload(arena, original.saveWithoutId(new CompoundTag()));
        arena.check(copy.getAppearance().equals(appearance), "Name or skin changed: " + copy.getAppearance());
        arena.check(copy.getHealth() == 17.0F, "Health changed: " + copy.getHealth());
        arena.check(copy.getMainHandItem().is(Items.DIAMOND_SWORD), "The sword is gone");
        arena.check(copy.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET), "The helmet is gone");
        arena.check(copy.getBag().getItem(5).is(Items.GOLDEN_APPLE) && copy.getBag().getItem(5).getCount() == 3, "The apples are gone or moved");
        arena.check(copy.getBag().getItem(26).is(Items.ENDER_PEARL) && copy.getBag().getItem(26).getCount() == 16, "The pearls are gone or moved");
        helper.succeed();
    }

    @GameTest(template = Arena.TEMPLATE, batch = "damaged_data")
    public static void damagedDataDoesNotStopTheLoading(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        CompoundTag healthy = arena.nemesis(12, 12).saveWithoutId(new CompoundTag());

        CompoundTag wrongType = healthy.copy();
        wrongType.put("Nemesis", StringTag.valueOf("garbage"));
        arena.check(reload(arena, wrongType).getAppearance().equals(Appearance.DEFAULT), "Garbage was read as an appearance");

        CompoundTag missing = healthy.copy();
        missing.remove("Nemesis");
        arena.check(reload(arena, missing).getBag().isEmpty(), "Items out of nowhere");

        CompoundTag broken = healthy.copy();
        CompoundTag data = broken.getCompound("Nemesis");
        data.put("Skin", IntTag.valueOf(7));
        data.putByte("SkinArms", (byte) 99);
        ListTag bag = new ListTag();
        bag.add(entry(200, "minecraft:diamond"));
        bag.add(entry(3, "some_removed_mod:sword"));
        bag.add(entry(4, "not a valid name"));
        bag.add(new CompoundTag());
        bag.add(entry(8, "minecraft:emerald"));
        data.put("Bag", bag);
        NemesisEntity repaired = reload(arena, broken);
        arena.check(repaired.getAppearance().equals(Appearance.DEFAULT), "Broken appearance: " + repaired.getAppearance());
        arena.check(repaired.getBag().getItem(8).is(Items.EMERALD), "The intact item was lost with the broken ones");
        arena.check(repaired.getBag().countItem(Items.DIAMOND) == 0, "An item from an impossible slot appeared");
        helper.succeed();
    }

    private static CompoundTag entry(int slot, String id) {
        CompoundTag tag = new CompoundTag();
        tag.putByte("Slot", (byte) slot);
        tag.putString("id", id);
        tag.putByte("Count", (byte) 1);
        return tag;
    }

    private static NemesisEntity reload(Arena arena, CompoundTag tag) {
        NemesisEntity copy = ModEntities.NEMESIS.get().create(arena.level);
        copy.load(tag);
        return copy;
    }
}
