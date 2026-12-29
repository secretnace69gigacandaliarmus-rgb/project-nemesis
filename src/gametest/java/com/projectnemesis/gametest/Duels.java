package com.projectnemesis.gametest;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.fight.Style;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Locale;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Several duels in a row between a Nemesis and a player who always fights in the same style. Both start healthy and with
 * iron gear.
 */
final class Duels {
    static final ItemStack[] IRON = {new ItemStack(Items.IRON_SWORD), new ItemStack(Items.SHIELD), new ItemStack(Items.IRON_CHESTPLATE),
            new ItemStack(Items.IRON_LEGGINGS), new ItemStack(Items.IRON_HELMET), new ItemStack(Items.IRON_BOOTS), new ItemStack(Items.GOLDEN_APPLE, 2)};
    private static final int LONGEST = 1500;

    private final Arena arena;
    private final Style style;
    private final String name;
    private final int fights;
    private final Rival rival;
    /** What the Nemesis has. */
    private final ItemStack[] gear;
    private Puppet puppet;
    private NemesisPlayer nemesis;
    private int won;
    private int lost;
    private int open;
    private int clock;
    private int pause;
    private float dealt;
    private float taken;

    Duels(Arena arena, Style style, String name, int fights, ItemStack... more) {
        this.arena = arena;
        this.style = style;
        this.name = name;
        this.fights = fights;
        this.puppet = this.enter();
        this.gear = Stream.concat(Stream.of(IRON), Stream.of(more)).toArray(ItemStack[]::new);
        this.nemesis = arena.nemesis(6, 12, this.gear);
        this.rival = this.nemesis.rival();
        this.puppet.fight(this.nemesis);
    }

    /** Goes on with a Nemesis who has already fought. */
    Duels(Duels before, int fights) {
        this.arena = before.arena;
        this.style = before.style;
        this.name = before.name;
        this.fights = fights;
        this.rival = before.rival;
        this.gear = before.gear;
        this.puppet = before.puppet;
        this.nemesis = before.nemesis;
        this.next();
    }

    Rival rival() {
        return this.rival;
    }

    UUID player() {
        return this.puppet.getUUID();
    }

    int won() {
        return this.won;
    }

    double winRate() {
        return this.won / (double) Math.max(1, this.won + this.lost + this.open);
    }

    boolean over() {
        return this.won + this.lost + this.open >= this.fights;
    }

    private Puppet enter() {
        Puppet next = Puppet.join(this.arena.level, this.arena.at(18, 12), this.style, this.name);
        next.getInventory().clearContent();
        Arena.fill(next, IRON);
        next.setHealth(20.0F);
        next.getFoodData().setFoodLevel(20);
        return next;
    }

    /** @return true when the last fight is over */
    boolean tick() {
        if (this.pause > 0) {
            if (--this.pause == 0) {
                this.next();
            }
            return false;
        }
        boolean puppetDead = this.puppet.isDeadOrDying();
        boolean nemesisDead = this.nemesis.isDeadOrDying();
        if (!puppetDead && !nemesisDead && ++this.clock < LONGEST) {
            return false;
        }
        this.won += puppetDead && !nemesisDead ? 1 : 0;
        this.lost += nemesisDead ? 1 : 0;
        this.open += !puppetDead && !nemesisDead ? 1 : 0;
        this.dealt += 20.0F - Math.max(0.0F, this.puppet.getHealth());
        this.taken += 20.0F - Math.max(0.0F, this.nemesis.getHealth());
        if (this.over()) {
            return true;
        }
        this.pause = 30;
        return false;
    }

    private void next() {
        this.arena.server().getPlayerList().remove(this.puppet);
        Rivals rivals = Rivals.get(this.arena.server());
        rivals.dismiss(this.rival);
        this.arena.itemsAround(this.arena.at(12, 12)).forEach(Entity::discard);
        this.puppet = this.enter();
        this.nemesis = rivals.summon(this.arena.level, this.arena.at(6, 12), null);
        this.arena.equip(this.nemesis, this.gear);
        this.nemesis.setHealth(20.0F);
        this.nemesis.removeAllEffects();
        this.nemesis.getFoodData().setFoodLevel(20);
        this.puppet.fight(this.nemesis);
        this.clock = 0;
    }

    String result() {
        return String.format(Locale.ROOT, "%d won, %d lost, %d open, dealt %.1f and took %.1f per fight", this.won, this.lost, this.open,
                this.dealt / this.fights, this.taken / this.fights);
    }
}
