package com.projectnemesis.gametest;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.fight.Style;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.squad.Duty;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Order;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** He uses everything a kit can contain: potions to drink and to throw, ender pearls, and totems. */
@GameTestHolder(ProjectNemesis.MOD_ID)
@PrefixGameTestTemplate(false)
public final class TrickTests {
    private static final ItemStack SWORD = new ItemStack(Items.IRON_SWORD);

    private TrickTests() {
    }

    private static ItemStack drink(Potion potion) {
        return PotionUtils.setPotion(new ItemStack(Items.POTION), potion);
    }

    private static ItemStack splash(Potion potion) {
        return PotionUtils.setPotion(new ItemStack(Items.SPLASH_POTION), potion);
    }

    @GameTest(template = Arena.TEMPLATE, batch = "trick_drinks", timeoutTicks = 700)
    public static void drinksWhatMakesHimStrongerBeforeAFight(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer prey = arena.player(20, 20, GameType.SURVIVAL);
        Arena.toughen(prey);
        NemesisPlayer body = arena.nemesis(3, 3, SWORD, drink(Potions.STRENGTH), drink(Potions.SWIFTNESS), splash(Potions.STRONG_TURTLE_MASTER), drink(Potions.NIGHT_VISION));
        boolean[] strong = {false};
        boolean[] early = {false};
        helper.onEachTick(() -> {
            strong[0] |= body.hasEffect(MobEffects.DAMAGE_BOOST) && prey.getHealth() == prey.getMaxHealth();
            early[0] |= body.isUsingItem() && body.distanceTo(prey) < 4.0F;
        });
        helper.succeedWhen(() -> {
            arena.check(prey.getHealth() < prey.getMaxHealth(), "He has not attacked, effects: " + body.getActiveEffects() + ", " + SquadTests.state(body));
            arena.check(strong[0], "He went into the fight without his potion of strength");
            arena.check(!early[0], "He drinks while somebody stands in front of him");
            arena.check(body.getInventory().items.stream().anyMatch(stack -> PotionUtils.getPotion(stack) == Potions.NIGHT_VISION), "He drinks something that is of no use");
            arena.check(body.getInventory().items.stream().anyMatch(stack -> stack.is(Items.SPLASH_POTION)), "He makes himself slow");
        });
    }

    @GameTest(template = Arena.TEMPLATE, batch = "trick_throws", timeoutTicks = 900)
    public static void throwsPotionsThatHarm(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        Puppet puppet = arena.puppet(18, 12, new Style(), new ItemStack(Items.WOODEN_SWORD));
        Arena.toughen(puppet);
        float[] given = {0.0F};
        float[] own = {0.0F};
        List<String> broken = new ArrayList<>();
        // Nobody can be hurt in the first three seconds after he has joined
        helper.runAfterDelay(65, () -> {
            NemesisPlayer body = arena.nemesis(4, 12, SWORD, splash(Potions.STRONG_HARMING), splash(Potions.STRONG_HARMING), splash(Potions.POISON), splash(Potions.HEALING));
            Arena.listen(ProjectileImpactEvent.class, event -> {
                if (event.getProjectile().getOwner() == body) {
                    broken.add(String.format(Locale.ROOT, "%.1f", event.getRayTraceResult().getLocation().distanceTo(puppet.position())));
                }
            });
            Arena.listen(LivingDamageEvent.class, event -> {
                if (event.getSource().is(DamageTypes.INDIRECT_MAGIC) && event.getSource().getEntity() == body) {
                    given[0] += event.getEntity() == puppet ? event.getAmount() : 0.0F;
                    own[0] += event.getEntity() == body ? event.getAmount() : 0.0F;
                }
            });
        });
        helper.succeedWhen(() -> {
            arena.check(given[0] > 12.0F, "Both potions should have hit, damage " + given[0] + ", they broke so far away: " + broken);
            arena.check(own[0] < given[0] * 0.5F, "He has hurt himself: " + own[0] + ", and the other one: " + given[0]);
        });
    }

    /** Harm heals a zombie, and healing burns it. */
    @GameTest(template = Arena.TEMPLATE, batch = "trick_undead", timeoutTicks = 900)
    public static void knowsWhatPotionsDoToTheUndead(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        // Without a real player in the world he would not be there either
        arena.player(2, 2, GameType.CREATIVE);
        NemesisPlayer body = arena.nemesis(4, 12, SWORD, splash(Potions.STRONG_HARMING), splash(Potions.STRONG_HEALING), splash(Potions.STRONG_HEALING));
        Zombie zombie = arena.spawn(EntityType.ZOMBIE, 19, 12);
        zombie.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(60.0);
        zombie.setHealth(60.0F);
        SquadTests.squads(arena).command(Group.ALL, Order.about(Duty.ATTACK, zombie));
        float[] magic = {0.0F};
        Arena.listen(LivingDamageEvent.class, event -> magic[0] += event.getEntity() == zombie && event.getSource().is(DamageTypes.INDIRECT_MAGIC) ? event.getAmount() : 0.0F);
        helper.succeedWhen(() -> {
            arena.check(!zombie.isAlive(), "It is still alive with " + zombie.getHealth() + " at " + zombie.position().subtract(arena.at(0, 0, 0)) + ", " + SquadTests.state(body) + " at "
                    + body.position().subtract(arena.at(0, 0, 0)) + ", effects " + zombie.getActiveEffects() + ", " + body.getInventory().items.stream().filter(stack -> !stack.isEmpty()).toList());
            arena.check(magic[0] > 0.0F, "He has not thrown the healing potion at the zombie");
            arena.check(body.getInventory().items.stream().anyMatch(stack -> PotionUtils.getPotion(stack) == Potions.STRONG_HARMING), "He has healed the zombie");
        });
    }

    /** Nobody may dig or build, so without a pearl there is no way up. */
    @GameTest(template = Arena.TEMPLATE, batch = "trick_pearl", timeoutTicks = 700)
    public static void throwsAPearlToSomebodyOnATower(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        NemesisConfig.DEBUG.set(true);
        NemesisConfig.DIGGING.set(false);
        NemesisConfig.BUILDING.set(false);
        arena.fill(Blocks.BEDROCK, 15, 2, 11, 18, 8, 14);
        ServerPlayer prey = arena.player(16, 12, GameType.SURVIVAL);
        arena.move(prey, arena.at(17.0, 9.0, 13.0));
        Arena.toughen(prey);
        NemesisPlayer body = arena.nemesis(4, 12, SWORD, new ItemStack(Items.ENDER_PEARL, 8));
        helper.succeedWhen(() -> arena.check(prey.getHealth() < prey.getMaxHealth() && body.getY() > prey.getY() - 1.0, "He does not get up there: " + SquadTests.state(body) + " at "
                + body.position().subtract(arena.at(0, 0, 0)) + ", " + body.getInventory().countItem(Items.ENDER_PEARL) + " pearls left"));
    }

    @GameTest(template = Arena.TEMPLATE, batch = "trick_totem", timeoutTicks = 200)
    public static void holdsHisTotemWhenItGetsDangerous(GameTestHelper helper) {
        Arena arena = Arena.enter(helper);
        ServerPlayer prey = arena.player(20, 20, GameType.SURVIVAL);
        Arena.toughen(prey);
        NemesisPlayer body = arena.nemesis(3, 3, SWORD, new ItemStack(Items.SHIELD), new ItemStack(Items.TOTEM_OF_UNDYING));
        arena.check(body.getOffhandItem().is(Items.SHIELD), "He should begin with his shield: " + body.getOffhandItem());
        helper.runAfterDelay(70, () -> body.setHealth(5.0F));
        helper.runAfterDelay(80, () -> {
            arena.check(body.getOffhandItem().is(Items.TOTEM_OF_UNDYING), "He does not hold his totem: " + body.getOffhandItem());
            body.invulnerableTime = 0;
            body.hurt(arena.level.damageSources().magic(), 100.0F);
            arena.check(body.isAlive() && body.hasEffect(MobEffects.REGENERATION), "The totem has not helped");
            helper.succeed();
        });
    }
}
