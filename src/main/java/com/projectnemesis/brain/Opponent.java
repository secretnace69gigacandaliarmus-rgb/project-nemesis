package com.projectnemesis.brain;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.fight.ActionReader;
import com.projectnemesis.brain.fight.FighterState;
import com.projectnemesis.brain.fight.Kit;
import com.projectnemesis.brain.fight.Situation;
import com.projectnemesis.brain.fight.Surroundings;
import com.projectnemesis.brain.fight.Traits;
import com.projectnemesis.brain.fight.Watcher;
import com.projectnemesis.brain.memory.Knowledge;
import com.projectnemesis.brain.memory.MobProfile;
import com.projectnemesis.brain.memory.PlayerProfile;
import com.projectnemesis.brain.plan.Approach;
import com.projectnemesis.brain.sense.MobLook;
import com.projectnemesis.brain.sense.StateReader;
import com.projectnemesis.brain.sense.Surveyor;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;

import javax.annotation.Nullable;

/** Somebody he keeps an eye on right now, together with everything about the current encounter. */
final class Opponent {
    final LivingEntity entity;
    /** Set for everybody who fights like a player, also other Nemesis. {@link #mob} for everyone else. */
    @Nullable
    final PlayerProfile player;
    @Nullable
    final MobProfile mob;
    /** A human sits behind it, so it is worth remembering every move. */
    final boolean real;
    /** Name of the region in his brain. */
    final String key;

    final FighterState state = new FighterState();
    final Kit kit = new Kit();
    final Traits traits = new Traits();
    final Watcher view = new Watcher();
    private final StateReader reader = new StateReader();

    final HabitObserver habits = new HabitObserver();

    // The view of the player on him, to learn how this player decides
    final FighterState own = new FighterState();
    final Watcher theirView = new Watcher();
    final ActionReader actions = new ActionReader();
    final Situation theirs = new Situation();
    final Surroundings theirGround = new Surroundings();
    boolean theirsReady;
    private final StateReader ownReader = new StateReader();

    // The encounter
    boolean sees;
    /** Nothing is in the way, he can simply run there. */
    boolean direct;
    int lastSeen;
    /** For how many ticks he has seen this one without a break. */
    int sighted;
    /** At least one of the two has had a gun in his hands. */
    boolean guns;
    int lastContact = -10_000;
    int began;
    boolean engaged;
    float dealt;
    float taken;
    int hitsTaken;
    int hitsDealt;
    int lastHitOnMe = -10_000;
    int lastBlow = -10_000;
    /** Has just hit him, no matter whether an arm could be seen. Many monsters from other mods have none. */
    boolean struck;
    int lastShot = -10_000;
    int lastArea = -10_000;
    Approach approach = Approach.CHARGE;
    float lowestHealth = 1.0F;
    boolean ended;

    Opponent(LivingEntity entity, Knowledge knowledge, FighterState me, int now, int delay) {
        this.entity = entity;
        this.real = Surveyor.isRealPlayer(entity);
        if (entity instanceof Player other) {
            String name = other instanceof NemesisPlayer nemesis ? nemesis.rival().name() : other.getGameProfile().getName();
            this.player = knowledge.player(other.getUUID(), name);
            this.mob = null;
            // What he learns about one of his own kind helps him against all of them
            this.key = this.real ? Knowledge.playerKey(other.getUUID()) : Knowledge.OWN_KIND;
            if (this.player.kitKnown && this.real) {
                this.kit.set(this.player.kit);
            }
        } else {
            String id = MobLook.key(entity.getType());
            this.player = null;
            this.mob = knowledge.mob(id);
            this.mob.firstLook(MobLook.firstImpression(entity));
            this.key = Knowledge.mobKey(id);
        }
        this.lastSeen = now;
        this.began = now;
        this.view.delay = delay;
        this.theirView.delay = 4;
        this.read(now, true);
        this.view.reset(me, this.state);
        this.theirView.reset(this.own, me);
    }

    boolean isPlayer() {
        return this.player != null;
    }

    /** Once per tick: what can be seen of him from the outside. */
    void read(int now, boolean equipment) {
        this.reader.read(this.entity, this.state, false);
        this.state.swung |= this.struck;
        this.struck = false;
        if (this.player != null) {
            this.ownReader.read(this.entity, this.own, true);
        }
        if (equipment) {
            StateReader.lookAt(this.entity, this.kit);
            if (this.player != null) {
                this.traits.describePlayer(this.kit, this.entity.getMaxHealth());
                this.player.kit.set(this.kit);
                this.player.kitKnown = true;
            } else {
                this.traits.set(this.mob.traits);
                // The individual in front of him may be larger, stronger or a baby
                this.traits.width = this.entity.getBbWidth();
                this.traits.height = this.entity.getBbHeight();
                this.traits.maxHealth = this.entity.getMaxHealth();
                this.traits.speed *= this.haste();
                this.kit.swordDamage = Math.max(0.0F, this.traits.meleeDamage);
                this.kit.swordSpeed = 20.0F / Math.max(5.0F, this.traits.meleeInterval);
            }
        }
        this.sighted = this.sees ? this.sighted + 1 : 0;
        if (this.sees) {
            this.lastSeen = now;
        }
    }

    /** How much faster than usual this one is. Babies, anger and potions change that, walking speed grows with the square. */
    float haste() {
        AttributeInstance speed = this.entity.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null || speed.getBaseValue() <= 0.0) {
            return 1.0F;
        }
        double ratio = speed.getValue() / speed.getBaseValue();
        return (float) Mth.clamp(ratio * ratio, 0.2, 5.0);
    }

    /** After both have moved. */
    void remember(FighterState me) {
        this.view.tick(me, this.state);
        if (this.player != null) {
            this.theirView.tick(this.own, me);
            this.actions.tick(this.own);
        }
        this.lowestHealth = Math.min(this.lowestHealth, this.state.health / Math.max(1.0F, this.state.maxHealth));
    }

    /** Horizontal gap between the hitboxes. */
    double gap(LivingEntity other) {
        double dx = Math.max(0.0, Math.abs(this.entity.getX() - other.getX()) - (this.entity.getBbWidth() + other.getBbWidth()) * 0.5);
        double dz = Math.max(0.0, Math.abs(this.entity.getZ() - other.getZ()) - (this.entity.getBbWidth() + other.getBbWidth()) * 0.5);
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** How far a blow has just reached, from hitbox to hitbox. Monsters measure from middle to middle, so corners do not count. */
    double reached(LivingEntity other) {
        double range = Math.sqrt((this.entity.getX() - other.getX()) * (this.entity.getX() - other.getX())
                + (this.entity.getZ() - other.getZ()) * (this.entity.getZ() - other.getZ()));
        return Math.max(0.0, range - (this.entity.getBbWidth() + other.getBbWidth()) * 0.5);
    }

    void contact(int now) {
        if (!this.engaged) {
            this.engaged = true;
            this.began = now;
        }
        this.lastContact = now;
    }
}
