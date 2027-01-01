package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.kit.GearKit;
import com.projectnemesis.kit.Kits;
import com.projectnemesis.networking.CommandPacket;
import com.projectnemesis.networking.SaveGearPacket;
import com.projectnemesis.rival.StarterGear;
import com.projectnemesis.squad.GearChoice;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Loadout;
import com.projectnemesis.squad.Overview;
import com.projectnemesis.squad.Squad;
import com.projectnemesis.squad.Squads;
import io.netty.buffer.Unpooled;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;
import java.util.function.Consumer;

/** Starter kits somebody puts together himself, and changing what one of them has with him. */
@GameTestHolder(ProjectNemesis.MOD_ID)
@PrefixGameTestTemplate(false)
public final class KitTests {
    private KitTests() {
    }

    private static ListTag things(Object... slotsAndStacks) {
        ListTag list = new ListTag();
        for (int i = 0; i < slotsAndStacks.length; i += 2) {
            CompoundTag tag = ((ItemStack) slotsAndStacks[i + 1]).save(new CompoundTag());
            tag.putByte("Slot", (byte) (int) (Integer) slotsAndStacks[i]);
            list.add(tag);
        }
        return list;
    }

    private static void press(ServerPlayer player, CommandPacket.Action action, Consumer<CompoundTag> fill) {
        CompoundTag tag = new CompoundTag();
        fill.accept(tag);
        new CommandPacket(action, tag).carryOut(player);
    }

    /** The same way over the network as in the game. */
    private static void save(ServerPlayer player, String name, String before, UUID nemesis, boolean keeps, ListTag things) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        new SaveGearPacket(name, before, nemesis, keeps, things).encode(buffer);
        SaveGearPacket.decode(buffer).carryOut(player);
        buffer.release();
    }

    private static boolean has(NemesisPlayer body, Item item) {
        return body.getInventory().countItem(item) > 0;
    }

    private static void clean(String... names) {
        for (String name : names) {
            Kits.get().remove(name);
        }
    }

    @GameTest(template = Arena.TEMPLATE, batch = "kit_making", timeoutTicks = 100)
    public static void aKitIsMadeChangedAndUsed(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        clean("Test kit", "Other kit", "Test kit 2");
        arena.check(Kits.get().all().size() >= 4, "There are no examples");
        ServerPlayer player = arena.player(12, 12, GameType.CREATIVE);
        Squads squads = SquadTests.squads(arena);
        NemesisPlayer one = arena.nemesis(8, 8);
        NemesisPlayer two = arena.nemesis(8, 14);
        Squad red = squads.create();
        squads.join(one.rival(), red);

        ItemStack trident = new ItemStack(Items.TRIDENT);
        trident.enchant(Enchantments.SHARPNESS, 7);
        save(player, "Test kit", "", null, false, things(0, trident, 3, new ItemStack(Items.ENDER_PEARL, 99), 102, new ItemStack(Items.ELYTRA), 150, new ItemStack(Items.TOTEM_OF_UNDYING),
                77, new ItemStack(Items.DIAMOND)));
        GearKit kit = Kits.get().byName("test KIT");
        arena.check(kit != null && kit.items().size() == 4, "The kit was not saved, or with something in a place that does not exist");
        press(player, CommandPacket.Action.EQUIP, tag -> {
            tag.putString("Group", Group.of(red).write());
            tag.putString("Loadout", Loadout.KIT.name());
            tag.putString("Kit", "Test kit");
        });
        arena.check(has(one, Items.TRIDENT) && !has(two, Items.TRIDENT), "The red team does not have it, or the others have it too");
        ItemStack his = one.getInventory().items.stream().filter(stack -> stack.is(Items.TRIDENT)).findFirst().orElse(ItemStack.EMPTY);
        arena.check(EnchantmentHelper.getTagEnchantmentLevel(Enchantments.SHARPNESS, his) == 7 && one.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)
                && one.getOffhandItem().is(Items.TOTEM_OF_UNDYING) && one.getInventory().countItem(Items.ENDER_PEARL) == 16, "He has something else than what is in the kit");

        save(player, "Other kit", "Test kit", null, false, things(0, new ItemStack(Items.NETHERITE_HOE)));
        arena.check(Kits.get().byName("Test kit") == null && Kits.get().byName("Other kit") != null && red.gear().kit().equals("Other kit"), "Renaming does not work");
        squads.rivals().equip(one);
        arena.check(has(one, Items.NETHERITE_HOE) && !has(one, Items.TRIDENT), "He still gets the old things");
        press(player, CommandPacket.Action.KIT_COPY, tag -> tag.putString("Kit", "Other kit"));
        arena.check(Kits.get().byName("Other kit 2") != null, "There is no copy");
        press(player, CommandPacket.Action.KIT_DELETE, tag -> tag.putString("Kit", "Other kit 2"));
        press(player, CommandPacket.Action.KIT_DELETE, tag -> tag.putString("Kit", "Other kit"));
        arena.check(Kits.get().byName("Other kit") == null && Kits.get().byName("Other kit 2") == null, "They cannot be deleted");
        squads.rivals().equip(one);
        arena.check(has(one, Items.NETHERITE_HOE), "Without the kit he has lost his things");

        press(player, CommandPacket.Action.EQUIP, tag -> {
            tag.putString("Group", Group.of(one.rival()).write());
            tag.putString("Loadout", Loadout.NETHERITE.name());
        });
        arena.check(has(one, Items.NETHERITE_SWORD) && red.gear().loadout() == Loadout.KIT, "A single one cannot have something else than his team");
        press(player, CommandPacket.Action.EQUIP, tag -> {
            tag.putString("Group", Group.of(one.rival()).write());
            tag.putBoolean("LikeTeam", true);
        });
        arena.check(has(one, Items.NETHERITE_HOE) && !has(one, Items.NETHERITE_SWORD), "He does not have the same as his team again");
        squads.equip(Group.ALL, GearChoice.of(Loadout.RANDOM));
        arena.check(!one.getInventory().isEmpty() && !two.getInventory().isEmpty(), "A random kit is empty");
        arena.check(!Overview.write(player).getList("Kits", Tag.TAG_COMPOUND).isEmpty(), "The screen has no kits");
        helper.succeed();
    }

    @GameTest(template = Arena.TEMPLATE, batch = "kit_inventory", timeoutTicks = 200)
    public static void hisInventoryCanBeChangedAtOnce(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisConfig.MIN_RETURN.set(1);
        ServerPlayer player = arena.player(12, 12, GameType.CREATIVE);
        Squads squads = SquadTests.squads(arena);
        squads.wake(Group.ALL, true);
        NemesisPlayer body = arena.nemesis(6, 6, Duels.IRON);
        press(player, CommandPacket.Action.INVENTORY, tag -> tag.putUUID("Nemesis", body.rival().id()));
        save(player, "", "", body.rival().id(), false, things(0, new ItemStack(Items.GOLDEN_SWORD), 20, new ItemStack(Items.BREAD, 5)));
        arena.check(has(body, Items.GOLDEN_SWORD) && !has(body, Items.IRON_SWORD) && body.getItemBySlot(EquipmentSlot.CHEST).isEmpty(), "His inventory has not changed");
        squads.rivals().equip(body);
        arena.check(has(body, Items.IRON_SWORD) && !has(body, Items.GOLDEN_SWORD), "It should only count until he dies");
        squads.equip(Group.ALL, GearChoice.of(Loadout.DIAMOND));
        save(player, "", "", body.rival().id(), true, things(0, new ItemStack(Items.GOLDEN_SWORD)));
        squads.rivals().equip(body);
        arena.check(has(body, Items.GOLDEN_SWORD) && !has(body, Items.DIAMOND_SWORD), "He does not keep it");

        // Somebody who may not do this, and nonsense
        ServerPlayer guest = arena.player(14, 12, GameType.SURVIVAL);
        save(guest, "Stolen", "", null, false, things(0, new ItemStack(Items.NETHERITE_SWORD)));
        save(guest, "", "", body.rival().id(), true, things(0, new ItemStack(Items.STICK)));
        arena.check(Kits.get().byName("Stolen") == null && !has(body, Items.STICK), "Everybody can do it");
        CompoundTag broken = new CompoundTag();
        broken.putString("id", "minecraft:does_not_exist");
        broken.putByte("Count", (byte) 1);
        ListTag nonsense = things(1, new ItemStack(Items.DIAMOND_SWORD, 64), 1, new ItemStack(Items.STICK), 103, new ItemStack(Items.DIAMOND_HELMET, 30));
        nonsense.add(broken);
        ListTag checked = StarterGear.check(nonsense);
        arena.check(checked.size() == 2 && ItemStack.of(checked.getCompound(0)).getCount() == 1 && ItemStack.of(checked.getCompound(1)).getCount() == 1, "Impossible things are not sorted out: " + checked);
        CompoundTag old = new CompoundTag();
        old.putString("Loadout", "GUNS");
        arena.check(GearChoice.load(old).loadout() == Loadout.OWN, "A world with the old choice for guns does not load");
        helper.succeed();
    }

    @GameTest(template = Arena.TEMPLATE, batch = "kit_commands", timeoutTicks = 100)
    public static void kitsHaveCommands(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        clean("From me");
        ServerPlayer player = arena.player(12, 12, GameType.CREATIVE);
        player.getInventory().setItem(4, new ItemStack(Items.BLAZE_ROD, 3));
        NemesisPlayer body = arena.nemesis(6, 6);
        int saved = arena.server().getCommands().performPrefixedCommand(player.createCommandSourceStack().withPermission(2), "nemesis kit save \"From me\"");
        arena.check(saved == 1 && Kits.get().byName("From me") != null, "The kit was not saved");
        arena.command("nemesis kit list");
        arena.command("nemesis kit give all \"From me\"");
        arena.check(body.getInventory().countItem(Items.BLAZE_ROD) == 3, "He did not get it");
        arena.command("nemesis kit gear all iron");
        arena.check(has(body, Items.IRON_SWORD) && !has(body, Items.BLAZE_ROD), "He did not get iron");
        arena.command("nemesis kit delete \"From me\"");
        arena.check(Kits.get().byName("From me") == null, "It is still there");
        helper.succeed();
    }
}
