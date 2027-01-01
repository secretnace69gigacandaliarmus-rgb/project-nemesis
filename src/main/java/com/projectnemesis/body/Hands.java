package com.projectnemesis.body;

import com.projectnemesis.brain.fight.Hand;
import com.projectnemesis.brain.fight.Watcher;
import com.projectnemesis.brain.fight.FighterState;
import com.projectnemesis.compat.Firearms;
import com.projectnemesis.config.NemesisConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SplashPotionItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.entity.PartEntity;

import javax.annotation.Nullable;
import java.util.Optional;

/**
 * Both mouse buttons and the number keys. He can only do what a player could do at this moment: hit what is in his
 * crosshair and in reach, one item in the hand, and everything takes as long as it takes for a player.
 */
public final class Hands {
    private static final int HOTBAR = 9;
    private static final double BLOCK_REACH = 4.5;

    private final ServerPlayer player;
    private final Legs legs;
    private final Backpack backpack;

    @Nullable
    private BlockPos digging;
    private float dug;
    private int digTicks;
    private int switchedAt = -100;
    /** Hits that did damage, for statistics and tests. */
    private int hits;
    private int swings;
    /** Shots with a gun. */
    private int shots;
    /** The gun he has drawn, so he does it again after changing to something else. */
    private ItemStack drawn = ItemStack.EMPTY;

    public Hands(ServerPlayer player, Legs legs) {
        this.player = player;
        this.legs = legs;
        this.backpack = new Backpack(player);
    }

    public Backpack backpack() {
        return this.backpack;
    }

    public int hits() {
        return this.hits;
    }

    public int swings() {
        return this.swings;
    }

    public int shots() {
        return this.shots;
    }

    // ------------------------------------------------------------------ Holding things

    /** Takes something from the inventory into the main hand. */
    public boolean hold(int slot) {
        Inventory inventory = this.player.getInventory();
        if (slot < 0) {
            return this.holdNothing();
        }
        if (slot < HOTBAR) {
            this.select(slot);
            return true;
        }
        // Not on the hotbar, so it changes places with the thing he needs least
        int free = this.leastUseful();
        ItemStack stack = inventory.getItem(slot);
        inventory.setItem(slot, inventory.getItem(free));
        inventory.setItem(free, stack);
        this.backpack.forget();
        this.select(free);
        return true;
    }

    private int leastUseful() {
        Inventory inventory = this.player.getInventory();
        int best = 8;
        for (int i = HOTBAR - 1; i >= 0; i--) {
            if (inventory.getItem(i).isEmpty()) {
                return i;
            }
            if (i != this.backpack.sword() && i != this.backpack.axe() && i != this.backpack.bow() && i != this.backpack.gun() && i != this.backpack.heal()) {
                best = i;
            }
        }
        return best;
    }

    /** An empty hand, or anything that is no weapon if there is none. */
    private boolean holdNothing() {
        Inventory inventory = this.player.getInventory();
        for (int i = 0; i < HOTBAR; i++) {
            if (inventory.getItem(i).isEmpty()) {
                this.select(i);
                return true;
            }
        }
        return true;
    }

    private void select(int slot) {
        Inventory inventory = this.player.getInventory();
        if (inventory.selected == slot) {
            return;
        }
        ItemStack before = inventory.getSelected();
        if (this.player.isUsingItem() && this.player.getUsedItemHand() == InteractionHand.MAIN_HAND) {
            this.player.stopUsingItem();
        }
        inventory.selected = slot;
        this.stopDigging();
        if (!ItemStack.isSameItem(before, inventory.getSelected())) {
            this.player.resetAttackStrengthTicker();
            this.switchedAt = this.player.tickCount;
        }
    }

    private boolean justSwitched() {
        return this.player.tickCount - this.switchedAt < 1;
    }

    // ------------------------------------------------------------------ Fighting

    /** Carries out one decision of the brain for one tick. */
    public void fight(int action, @Nullable LivingEntity target, @Nullable Watcher watcher, FighterState me, FighterState foe) {
        switch (action) {
            case Hand.STRIKE, Hand.AXE -> {
                this.stopUsing();
                this.hold(action == Hand.AXE && this.backpack.axe() != Backpack.NONE ? this.backpack.axe() : this.backpack.sword());
                if (target != null && !this.justSwitched() && this.mayHit(target, watcher, me, foe)) {
                    this.hit(target);
                }
            }
            case Hand.SHIELD -> this.block();
            case Hand.DRAW -> {
                if (!this.aim(true)) {
                    this.draw();
                }
            }
            case Hand.SHOOT -> {
                if (!this.aim(true)) {
                    this.shoot();
                }
            }
            case Hand.HIP -> this.aim(false);
            case Hand.RELOAD -> this.reload();
            case Hand.HEAL -> this.use(this.backpack.heal());
            default -> {
                this.stopUsing();
                this.lowerGun();
            }
        }
    }

    // ------------------------------------------------------------------ Guns

    /**
     * Takes the gun into his hands and raises or lowers the sights.
     *
     * @return false if he has none
     */
    public boolean aim(boolean sights) {
        int slot = this.backpack.gun();
        if (slot == Backpack.NONE) {
            return false;
        }
        this.stopUsing();
        this.hold(slot);
        Firearms.get().aim(this.player, sights);
        return true;
    }

    private void lowerGun() {
        if (Firearms.get().isGun(this.player.getMainHandItem())) {
            Firearms.get().aim(this.player, false);
        }
    }

    public void reload() {
        if (this.aim(false)) {
            Firearms.get().reload(this.player);
            this.backpack.forget();
        }
    }

    /**
     * Pulls the trigger. The gun mod decides whether a bullet comes out.
     *
     * @return number of bullets
     */
    public int fire() {
        int fired = Firearms.get().shoot(this.player);
        if (fired > 0) {
            this.shots += fired;
            this.backpack.forget();
        }
        return fired;
    }

    /** The gun mod has to know when he changes to a gun or away from it. For real players their own game tells it. */
    private void serviceGun() {
        Firearms firearms = Firearms.get();
        if (!firearms.available()) {
            return;
        }
        ItemStack held = this.player.getMainHandItem();
        boolean gun = firearms.isGun(held);
        if (held != this.drawn) {
            if (gun || firearms.isGun(this.drawn)) {
                firearms.draw(this.player);
            }
            this.drawn = held;
        }
        if (gun) {
            firearms.handle(this.player);
        }
    }

    /**
     * Whether a hit would count right now: in reach from his eyes, in reach from where the other sees him, in his
     * crosshair and with nothing in between.
     */
    public boolean mayHit(LivingEntity target, @Nullable Watcher watcher, FighterState me, FighterState foe) {
        // Whoever is larger than a player reaches further, and everybody can see why
        boolean large = this.player instanceof NemesisPlayer nemesis && nemesis.rival().physique().size() > 1.0F;
        if (watcher != null && target instanceof Player && !large && !watcher.fairReach(me, foe, true)) {
            return false;
        }
        return this.aimedAt(target) != null;
    }

    /** The entity in his crosshair if it belongs to the target. Large mobs consist of several parts. */
    @Nullable
    private Entity aimedAt(LivingEntity target) {
        PartEntity<?>[] parts = target.isMultipartEntity() ? target.getParts() : null;
        if (parts == null || parts.length == 0) {
            return this.inCrosshair(target) ? target : null;
        }
        for (PartEntity<?> part : parts) {
            if (part.isPickable() && this.inCrosshair(part)) {
                return part;
            }
        }
        return null;
    }

    private boolean inCrosshair(Entity target) {
        double reach = this.player.getEntityReach();
        Vec3 eye = this.player.getEyePosition();
        Vec3 end = eye.add(this.player.getLookAngle().scale(reach));
        AABB box = target.getBoundingBox().inflate(target.getPickRadius());
        Optional<Vec3> point = box.contains(eye) ? Optional.of(eye) : box.clip(eye, end);
        return point.isPresent() && this.clear(eye, point.get());
    }

    private boolean clear(Vec3 from, Vec3 to) {
        return from.distanceToSqr(to) < 1.0E-4 || this.player.level().clip(
                new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, this.player)).getType() == HitResult.Type.MISS;
    }

    private void hit(LivingEntity target) {
        Entity aimed = this.aimedAt(target);
        if (aimed == null) {
            return;
        }
        float before = target.getHealth() + target.getAbsorptionAmount();
        // "pvp=false" protects people from each other. He is an opponent the server owner has let in, like any monster.
        boolean pvp = this.player.server.isPvpAllowed();
        this.player.server.setPvpAllowed(true);
        try {
            this.player.attack(aimed);
        } finally {
            this.player.server.setPvpAllowed(pvp);
        }
        this.player.swing(InteractionHand.MAIN_HAND);
        this.swings++;
        if (target.getHealth() + target.getAbsorptionAmount() < before) {
            this.hits++;
        }
    }

    public void stopUsing() {
        if (this.player.isUsingItem()) {
            // Without letting go, so a drawn bow does not shoot. A player does this by switching to another item.
            this.player.stopUsingItem();
        }
    }

    private void block() {
        ItemStack shield = this.player.getOffhandItem();
        if (!Backpack.isShield(shield) || this.player.getCooldowns().isOnCooldown(shield.getItem())) {
            this.stopUsing();
            return;
        }
        if (this.player.isUsingItem()) {
            if (this.player.getUsedItemHand() == InteractionHand.OFF_HAND) {
                return;
            }
            this.stopUsing();
        }
        if (this.player.getMainHandItem().getUseDuration() > 0) {
            // The main hand would come first
            this.hold(this.backpack.sword());
        }
        this.player.gameMode.useItem(this.player, this.player.level(), shield, InteractionHand.OFF_HAND);
    }

    private void draw() {
        int slot = this.backpack.bow();
        if (slot == Backpack.NONE) {
            this.stopUsing();
            return;
        }
        this.hold(slot);
        ItemStack bow = this.player.getMainHandItem();
        if (bow.getItem() instanceof CrossbowItem) {
            if (CrossbowItem.isCharged(bow)) {
                return;
            }
            if (this.player.isUsingItem() && this.player.getTicksUsingItem() >= CrossbowItem.getChargeDuration(bow)) {
                this.player.releaseUsingItem();
                return;
            }
        }
        if (!this.player.isUsingItem()) {
            this.player.gameMode.useItem(this.player, this.player.level(), bow, InteractionHand.MAIN_HAND);
        }
    }

    private void shoot() {
        ItemStack bow = this.player.getMainHandItem();
        if (bow.getItem() instanceof CrossbowItem) {
            if (CrossbowItem.isCharged(bow)) {
                this.player.gameMode.useItem(this.player, this.player.level(), bow, InteractionHand.MAIN_HAND);
                this.backpack.forget();
            }
        } else if (this.player.isUsingItem() && this.player.getUsedItemHand() == InteractionHand.MAIN_HAND) {
            this.player.releaseUsingItem();
            this.backpack.forget();
        }
    }

    /** Eats, drinks or throws something. Has to be repeated every tick until it is done. */
    public void use(int slot) {
        if (slot == Backpack.NONE) {
            this.stopUsing();
            return;
        }
        if (this.player.isUsingItem() && this.player.getUsedItemHand() == InteractionHand.OFF_HAND) {
            this.stopUsing();
        }
        this.hold(slot);
        if (this.player.isUsingItem()) {
            return;
        }
        ItemStack stack = this.player.getMainHandItem();
        if (stack.getItem() instanceof SplashPotionItem) {
            // Throws it at his own feet
            this.player.setXRot(90.0F);
        }
        InteractionResult result = this.player.gameMode.useItem(this.player, this.player.level(), stack, InteractionHand.MAIN_HAND);
        if (result.shouldSwing()) {
            this.player.swing(InteractionHand.MAIN_HAND);
        }
        this.backpack.forget();
    }

    /** Throws what he holds, in the direction he looks. */
    public boolean throwHeld() {
        ItemStack stack = this.player.getMainHandItem();
        InteractionResult result = this.player.gameMode.useItem(this.player, this.player.level(), stack, InteractionHand.MAIN_HAND);
        if (result.shouldSwing()) {
            this.player.swing(InteractionHand.MAIN_HAND);
        }
        this.backpack.forget();
        return result.consumesAction();
    }

    // ------------------------------------------------------------------ Digging and building

    /**
     * Digs for one tick. He has to look at the block, needs the right time for it and a free view.
     *
     * @return whether the block is gone
     */
    public boolean dig(BlockPos pos) {
        Level level = this.player.level();
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.getCollisionShape(level, pos).isEmpty() && state.getDestroySpeed(level, pos) < 0.0F) {
            this.stopDigging();
            return true;
        }
        Vec3 center = Vec3.atCenterOf(pos);
        this.legs.look(center, 45.0F);
        if (this.player.getEyePosition().distanceTo(center) > BLOCK_REACH + 0.8 || this.legs.offBy(center) > 25.0F) {
            return false;
        }
        this.stopUsing();
        if (!pos.equals(this.digging)) {
            this.stopDigging();
            int tool = this.backpack.tool(state);
            if (tool != Backpack.NONE) {
                this.hold(tool);
            }
            this.digging = pos.immutable();
            this.dug = 0.0F;
            this.digTicks = 0;
            this.act(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, pos);
            this.player.swing(InteractionHand.MAIN_HAND);
            return level.getBlockState(pos).isAir();
        }
        this.digTicks++;
        this.dug += state.getDestroyProgress(this.player, level, pos);
        if (this.digTicks % 4 == 0) {
            this.player.swing(InteractionHand.MAIN_HAND);
        }
        if (this.dug >= 1.0F) {
            this.act(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, pos);
            this.digging = null;
            this.backpack.forget();
            return level.getBlockState(pos).isAir();
        }
        return false;
    }

    public void stopDigging() {
        if (this.digging != null) {
            this.act(ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, this.digging);
            this.digging = null;
        }
    }

    private void act(ServerboundPlayerActionPacket.Action action, BlockPos pos) {
        Vec3 way = this.player.getEyePosition().subtract(Vec3.atCenterOf(pos));
        Direction side = Direction.getNearest(way.x, way.y, way.z);
        this.player.gameMode.handleBlockBreakAction(pos, action, side, this.player.level().getMaxBuildHeight(), 0);
    }

    /**
     * Places a building block next to an existing one.
     *
     * @param against the block he clicks, {@code side} the side of it where the new one appears
     */
    public boolean place(BlockPos against, Direction side) {
        if (!NemesisConfig.BUILDING.get()) {
            return false;
        }
        int slot = this.backpack.block();
        if (slot == Backpack.NONE) {
            return false;
        }
        this.stopUsing();
        this.hold(slot);
        Vec3 point = Vec3.atCenterOf(against).add(Vec3.atLowerCornerOf(side.getNormal()).scale(0.5));
        this.legs.look(point, 60.0F);
        boolean sneaked = this.player.isShiftKeyDown();
        // Without sneaking he would open the chest, the trapdoor or the crafting table instead of building on it
        this.player.setShiftKeyDown(true);
        InteractionResult result = this.player.gameMode.useItemOn(this.player, this.player.level(), this.player.getMainHandItem(),
                InteractionHand.MAIN_HAND, new BlockHitResult(point, side, against, false));
        this.player.setShiftKeyDown(sneaked);
        this.backpack.forget();
        if (result.consumesAction()) {
            this.player.swing(InteractionHand.MAIN_HAND);
            return true;
        }
        return false;
    }

    /** Clicks a block with whatever he holds, for example a door. */
    public void touch(BlockPos pos) {
        Vec3 center = Vec3.atCenterOf(pos);
        Vec3 way = this.player.getEyePosition().subtract(center);
        boolean sneaked = this.player.isShiftKeyDown();
        // On a ladder he sneaks to stay where he is, and then the thing in his hand would come first
        this.player.setShiftKeyDown(false);
        InteractionResult result = this.player.gameMode.useItemOn(this.player, this.player.level(), this.player.getMainHandItem(),
                InteractionHand.MAIN_HAND, new BlockHitResult(center, Direction.getNearest(way.x, way.y, way.z), pos, false));
        this.player.setShiftKeyDown(sneaked);
        if (result.shouldSwing()) {
            this.player.swing(InteractionHand.MAIN_HAND);
        }
    }

    /** Runs after his body has moved. */
    public void afterMove() {
        this.serviceGun();
        if (this.digging != null && this.player.getEyePosition().distanceTo(Vec3.atCenterOf(this.digging)) > BLOCK_REACH + 1.5) {
            this.stopDigging();
        }
    }
}
