package com.projectnemesis.compat;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.brain.fight.Gun;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;

import java.util.List;

/**
 * Guns of another mod, seen through the eyes of Nemesis. He uses them by the rules of that mod: bullets, reloading, recoil
 * and spread are the same as for everybody else. Without such a mod nobody has a gun, and nothing in here does anything.
 */
public interface Firearms {
    /** Bullets for a gun that never runs dry. */
    int ENDLESS = 9999;

    Firearms NONE = new Firearms() {
    };

    /** Found once the game has loaded all mods. */
    final class Found {
        private static Firearms firearms = NONE;

        private Found() {
        }
    }

    static Firearms get() {
        return Found.firearms;
    }

    /** Looks for a gun mod. A version with a different inner life only means that he does without guns. */
    static void find() {
        if (ModList.get().isLoaded("tacz")) {
            try {
                Found.firearms = (Firearms) Class.forName("com.projectnemesis.compat.tacz.TaczFirearms").getDeclaredConstructor().newInstance();
                ProjectNemesis.LOGGER.info("Found Timeless and Classics Zero, Nemesis can use its guns");
            } catch (ReflectiveOperationException | LinkageError e) {
                ProjectNemesis.LOGGER.error("This version of Timeless and Classics Zero is not supported, Nemesis goes without guns", e);
            }
        }
    }

    /** Something in the other mod has changed. Better no guns than a crash in every tick. */
    static void giveUp(Throwable reason) {
        if (Found.firearms != NONE) {
            Found.firearms = NONE;
            ProjectNemesis.LOGGER.error("Using guns went wrong, Nemesis goes without them from now on", reason);
        }
    }

    // ------------------------------------------------------------------ Looking

    default boolean available() {
        return false;
    }

    default boolean isGun(ItemStack stack) {
        return false;
    }

    /** Tells two kinds of guns apart. */
    default String name(ItemStack stack) {
        return "";
    }

    /** Writes everything that counts in a fight, with all attachments. */
    default void describe(ItemStack stack, LivingEntity holder, Gun into) {
        into.set(new Gun());
    }

    /** Bullets that can be fired without reloading. */
    default int loaded(ItemStack stack) {
        return 0;
    }

    /** Bullets for this gun in the backpack. */
    default int reserve(Player player, ItemStack gun) {
        return 0;
    }

    default boolean isAmmoFor(ItemStack gun, ItemStack stack) {
        return false;
    }

    default boolean isAmmo(ItemStack stack) {
        return false;
    }

    default boolean aiming(LivingEntity shooter) {
        return false;
    }

    /** How far the sights are up, 0 to 1. */
    default float sights(LivingEntity shooter) {
        return 0.0F;
    }

    default boolean reloading(LivingEntity shooter) {
        return false;
    }

    /** Ticks until this one could shoot, because the gun is still being drawn or because of the last shot. */
    default float wait(LivingEntity shooter) {
        return 0.0F;
    }

    /** Whether this one has fired within the last tick. */
    default boolean justFired(LivingEntity shooter) {
        return false;
    }

    /** How many ticks ago somebody was at the place where a bullet meets him now. */
    default double bulletLag(boolean mob) {
        return 0.0;
    }

    // ------------------------------------------------------------------ Doing

    /** Takes the gun in the main hand into use. Has to be called after changing to it. */
    default void draw(ServerPlayer shooter) {
    }

    default void aim(ServerPlayer shooter, boolean sights) {
    }

    /**
     * Pulls the trigger for this tick. A fast gun may fire more than once.
     *
     * @return number of shots
     */
    default int shoot(ServerPlayer shooter) {
        return 0;
    }

    default void reload(ServerPlayer shooter) {
    }

    /** Everything that a player's own game does by itself, for example working the bolt. Every tick while he holds a gun. */
    default void handle(ServerPlayer shooter) {
    }

    // ------------------------------------------------------------------ Getting

    /** The same gun with the same attachments, but new and loaded. */
    default ItemStack copy(ItemStack gun) {
        return ItemStack.EMPTY;
    }

    /** Bullets for this gun, in as many stacks as needed. */
    default List<ItemStack> ammo(ItemStack gun, int bullets) {
        return List.of();
    }

    /** Any gun of the installed gun packs, loaded, from the usual kinds that work well in a fight. */
    default ItemStack random(RandomSource random) {
        return ItemStack.EMPTY;
    }
}
