package com.projectnemesis.body;

import com.google.common.collect.Multimap;
import com.projectnemesis.brain.fight.Kit;
import com.projectnemesis.compat.Firearms;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobType;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PotionItem;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.SplashPotionItem;
import net.minecraft.world.item.ThrowablePotionItem;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.Tags;
import net.minecraftforge.common.ToolActions;

/**
 * Knows what is worth something in his inventory. Everything is judged by what it does, not by its name, so weapons, armor
 * and food from other mods count as well.
 */
public final class Backpack {
    public static final int NONE = -1;
    private static final int CARRIED = 36;

    private final ServerPlayer player;

    // Slots in the inventory, looked up again whenever something has changed
    private int sword = NONE;
    private int axe = NONE;
    private int bow = NONE;
    private int gun = NONE;
    private int heal = NONE;
    private int food = NONE;
    private int block = NONE;
    private int arrows;
    private int bullets;
    private int blocks;
    private int heals;
    private int seen = -1;
    private int age;
    private final Kit kit = new Kit();

    Backpack(ServerPlayer player) {
        this.player = player;
    }

    private void refresh() {
        Inventory inventory = this.player.getInventory();
        if (this.seen == inventory.getTimesChanged() && this.player.tickCount - this.age < 10) {
            return;
        }
        this.seen = inventory.getTimesChanged();
        this.age = this.player.tickCount;
        this.sword = this.axe = this.bow = this.gun = this.heal = this.food = this.block = NONE;
        this.arrows = this.bullets = this.blocks = this.heals = 0;
        double bestSword = 0.0;
        double bestAxe = 0.0;
        double bestBow = 0.0;
        double bestGun = 0.0;
        double bestHeal = 0.0;
        double bestFood = 0.0;
        double bestBlock = 0.0;
        for (int slot = 0; slot < CARRIED; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty()) {
                continue;
            }
            if (stack.getItem() instanceof ArrowItem) {
                this.arrows += stack.getCount();
                continue;
            }
            if (Firearms.get().isGun(stack)) {
                double firepower = this.firepower(stack);
                if (firepower > bestGun) {
                    bestGun = firepower;
                    this.gun = slot;
                }
                continue;
            }
            double damage = damage(stack);
            if (stack.canPerformAction(ToolActions.AXE_DIG) && !stack.canPerformAction(ToolActions.SWORD_SWEEP)) {
                if (damage > bestAxe) {
                    bestAxe = damage;
                    this.axe = slot;
                }
            } else if (damage > 1.0) {
                // More than two hits per second do not count, because of the short invulnerability after each one
                double perSecond = damage * Math.min(2.0, speed(stack));
                if (perSecond > bestSword) {
                    bestSword = perSecond;
                    this.sword = slot;
                }
            }
            if (stack.getItem() instanceof ProjectileWeaponItem) {
                double shot = shotDamage(stack);
                if (shot > bestBow) {
                    bestBow = shot;
                    this.bow = slot;
                }
            }
            double healing = healing(stack);
            if (healing > 0.0) {
                this.heals += stack.getCount();
                if (healing > bestHeal) {
                    bestHeal = healing;
                    this.heal = slot;
                }
            }
            double eating = eating(stack);
            if (eating > bestFood) {
                bestFood = eating;
                this.food = slot;
            }
            double building = building(stack);
            if (building > 0.0) {
                this.blocks += stack.getCount();
                if (building > bestBlock) {
                    bestBlock = building;
                    this.block = slot;
                }
            }
        }
        if (this.gun != NONE) {
            this.bullets = Firearms.get().reserve(this.player, inventory.getItem(this.gun));
        }
        if (this.player.getOffhandItem().getItem() instanceof ArrowItem) {
            this.arrows += this.player.getOffhandItem().getCount();
        }
        this.describe();
    }

    /** What a gun is worth at a usual distance. Without a single bullet it is worth nothing. */
    private double firepower(ItemStack stack) {
        Firearms firearms = Firearms.get();
        int bullets = firearms.loaded(stack) + firearms.reserve(this.player, stack);
        if (bullets == 0) {
            return 0.0;
        }
        Kit probe = new Kit();
        firearms.describe(stack, this.player, probe.gun);
        double perSecond = 20.0 * probe.gun.taken(12.0, new Kit()) / Math.max(1.0F, probe.gun.interval);
        // A magazine that is empty after a moment is worth less than one that lasts for the whole fight
        double lasts = Math.min(1.0, bullets * probe.gun.taken(12.0, new Kit()) / 40.0);
        return Math.sqrt(perSecond) * (0.3 + 0.7 * lasts) + (stack == this.player.getMainHandItem() ? 0.5 : 0.0);
    }

    public void forget() {
        this.seen = -1;
    }

    public int sword() {
        this.refresh();
        return this.sword;
    }

    public int axe() {
        this.refresh();
        return this.axe;
    }

    public int bow() {
        this.refresh();
        return this.arrows > 0 ? this.bow : NONE;
    }

    /** A gun with bullets, or {@link #NONE}. */
    public int gun() {
        this.refresh();
        return this.gun;
    }

    /** Bullets in the magazine of his gun, also while it is in the backpack. */
    public int loaded() {
        int slot = this.gun();
        return slot == NONE ? 0 : Firearms.get().loaded(this.player.getInventory().getItem(slot));
    }

    /** Whether he can hit somebody who is far away. */
    public boolean shoots() {
        return this.gun() != NONE || this.bow() != NONE;
    }

    /** Works in the middle of a fight, for example a golden apple. Without one of those, any food. */
    public int heal() {
        this.refresh();
        return this.heal != NONE ? this.heal : this.food;
    }

    /** He has something that heals at once, and not only food. */
    public boolean hasMedicine() {
        this.refresh();
        return this.heal != NONE;
    }

    public int food() {
        this.refresh();
        return this.food;
    }

    public int block() {
        this.refresh();
        return this.block;
    }

    public int blockCount() {
        this.refresh();
        return this.blocks;
    }

    /** Everything about his equipment that the brain needs to know. */
    public Kit kit() {
        this.refresh();
        return this.kit;
    }

    private void describe() {
        Inventory inventory = this.player.getInventory();
        Kit k = this.kit;
        k.set(new Kit());
        worn(this.player, k);
        double strength = strength(this.player);
        k.swordDamage = (float) ((this.sword == NONE ? 1.0 : damage(inventory.getItem(this.sword))) + strength);
        k.swordSpeed = (float) (this.sword == NONE ? 4.0 : speed(inventory.getItem(this.sword)));
        if (this.sword != NONE) {
            ItemStack stack = inventory.getItem(this.sword);
            k.knockback = EnchantmentHelper.getTagEnchantmentLevel(Enchantments.KNOCKBACK, stack);
            k.burns = EnchantmentHelper.getTagEnchantmentLevel(Enchantments.FIRE_ASPECT, stack) > 0;
        }
        if (this.axe != NONE) {
            k.axeDamage = (float) (damage(inventory.getItem(this.axe)) + strength);
            k.axeSpeed = (float) speed(inventory.getItem(this.axe));
        }
        k.shield = isShield(this.player.getOffhandItem());
        if (this.gun != NONE) {
            Firearms.get().describe(inventory.getItem(this.gun), this.player, k.gun);
            k.bullets = this.bullets;
        } else if (this.bow != NONE && this.arrows > 0) {
            describeBow(inventory.getItem(this.bow), k);
            k.arrows = this.arrows;
        }
        int slot = this.heal != NONE ? this.heal : this.food;
        if (slot != NONE) {
            describeHeal(inventory.getItem(slot), k);
            k.heals = this.heal != NONE ? this.heals : inventory.getItem(slot).getCount();
        }
    }

    // ------------------------------------------------------------------ What things are worth

    /** Armor of anyone, together with everything else that is visible from outside. */
    public static void worn(LivingEntity entity, Kit k) {
        k.armor = entity.getArmorValue();
        k.toughness = (float) entity.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
        k.protection = EnchantmentHelper.getDamageProtection(entity.getArmorSlots(), entity.damageSources().generic());
        MobEffectInstance resistance = entity.getEffect(MobEffects.DAMAGE_RESISTANCE);
        if (resistance != null) {
            k.protection = Math.min(20.0F, k.protection + 5.0F * (resistance.getAmplifier() + 1));
        }
        double base = entity.getAttributeBaseValue(Attributes.MOVEMENT_SPEED);
        double now = entity.getAttributeValue(Attributes.MOVEMENT_SPEED) / (entity.isSprinting() ? 1.3 : 1.0);
        k.speed = base <= 0.0 ? 1.0F : (float) Math.max(0.2, Math.min(3.0, now / base));
    }

    public static double strength(LivingEntity entity) {
        MobEffectInstance strength = entity.getEffect(MobEffects.DAMAGE_BOOST);
        MobEffectInstance weakness = entity.getEffect(MobEffects.WEAKNESS);
        return (strength == null ? 0.0 : 3.0 * (strength.getAmplifier() + 1)) - (weakness == null ? 0.0 : 4.0 * (weakness.getAmplifier() + 1));
    }

    public static double attribute(ItemStack stack, Attribute attribute, EquipmentSlot slot, double base) {
        Multimap<Attribute, AttributeModifier> all = stack.getAttributeModifiers(slot);
        double sum = base;
        for (AttributeModifier modifier : all.get(attribute)) {
            if (modifier.getOperation() == AttributeModifier.Operation.ADDITION) {
                sum += modifier.getAmount();
            }
        }
        double result = sum;
        for (AttributeModifier modifier : all.get(attribute)) {
            if (modifier.getOperation() == AttributeModifier.Operation.MULTIPLY_BASE) {
                result += sum * modifier.getAmount();
            } else if (modifier.getOperation() == AttributeModifier.Operation.MULTIPLY_TOTAL) {
                result *= 1.0 + modifier.getAmount();
            }
        }
        return result;
    }

    /** Damage of a full hit by a player. */
    public static double damage(ItemStack stack) {
        return attribute(stack, Attributes.ATTACK_DAMAGE, EquipmentSlot.MAINHAND, 1.0) + EnchantmentHelper.getDamageBonus(stack, MobType.UNDEFINED);
    }

    public static double speed(ItemStack stack) {
        return Math.max(0.1, attribute(stack, Attributes.ATTACK_SPEED, EquipmentSlot.MAINHAND, 4.0));
    }

    public static boolean isShield(ItemStack stack) {
        return stack.canPerformAction(ToolActions.SHIELD_BLOCK);
    }

    private static double shotDamage(ItemStack stack) {
        int power = EnchantmentHelper.getTagEnchantmentLevel(Enchantments.POWER_ARROWS, stack);
        if (stack.getItem() instanceof CrossbowItem) {
            return 9.0;
        }
        return stack.getItem() instanceof BowItem ? 8.0 + (power > 0 ? 1.9 * (power + 1) : 0.0) : 0.0;
    }

    public static void describeBow(ItemStack stack, Kit k) {
        k.shotDamage = (float) shotDamage(stack);
        k.keepsCharge = stack.getItem() instanceof CrossbowItem;
        k.shotSpeed = k.keepsCharge ? 3.15F : 3.0F;
        k.drawTicks = k.keepsCharge ? CrossbowItem.getChargeDuration(stack) : 20;
    }

    /** Health this gives back during a fight, 0 for ordinary food. */
    private static double healing(ItemStack stack) {
        double sum = 0.0;
        for (MobEffectInstance effect : effects(stack)) {
            sum += healing(effect);
        }
        return sum;
    }

    private static double healing(MobEffectInstance effect) {
        int level = effect.getAmplifier() + 1;
        if (effect.getEffect() == MobEffects.HEAL) {
            return 4.0 * (1 << effect.getAmplifier());
        }
        if (effect.getEffect() == MobEffects.REGENERATION) {
            return Math.min(20.0, effect.getDuration() / Math.max(1.0, 50.0 / level));
        }
        if (effect.getEffect() == MobEffects.ABSORPTION) {
            return 4.0 * level;
        }
        return effect.getEffect().isBeneficial() ? 0.0 : -4.0;
    }

    private static Iterable<MobEffectInstance> effects(ItemStack stack) {
        if (stack.getItem() instanceof PotionItem) {
            return stack.getItem() instanceof ThrowablePotionItem && !(stack.getItem() instanceof SplashPotionItem)
                    ? java.util.List.of() : PotionUtils.getMobEffects(stack);
        }
        FoodProperties food = stack.getFoodProperties(null);
        if (food == null) {
            return java.util.List.of();
        }
        return food.getEffects().stream().map(com.mojang.datafixers.util.Pair::getFirst).toList();
    }

    public static void describeHeal(ItemStack stack, Kit k) {
        float instant = 0.0F;
        float later = 0.0F;
        int duration = 1;
        for (MobEffectInstance effect : effects(stack)) {
            double health = healing(effect);
            if (effect.getEffect() == MobEffects.HEAL) {
                instant += (float) health;
            } else if (effect.getEffect() == MobEffects.REGENERATION) {
                later += (float) health;
                duration = Math.max(duration, effect.getDuration());
            } else if (effect.getEffect() == MobEffects.ABSORPTION) {
                k.healAbsorption += (float) health;
            }
        }
        k.healTicks = stack.getItem() instanceof SplashPotionItem ? 4 : Math.max(1, stack.getUseDuration());
        k.healHealth = instant + later;
        k.healDuration = later > instant ? duration : 1;
        if (k.healHealth <= 0.0F && k.healAbsorption <= 0.0F) {
            FoodProperties food = stack.getFoodProperties(null);
            k.healHealth = food == null ? 0.0F : Math.min(6.0F, food.getNutrition() * 0.6F + 1.0F);
            k.healDuration = 80;
            k.healNeedsHunger = food == null || !food.canAlwaysEat();
        }
    }

    /** How well this fills him, 0 for everything that is no food or would harm him. */
    private static double eating(ItemStack stack) {
        FoodProperties food = stack.getFoodProperties(null);
        if (food == null || stack.is(Items.CHORUS_FRUIT)) {
            return 0.0;
        }
        for (com.mojang.datafixers.util.Pair<MobEffectInstance, Float> effect : food.getEffects()) {
            if (!effect.getFirst().getEffect().isBeneficial() && effect.getFirst().getEffect() != MobEffects.HUNGER) {
                return 0.0;
            }
            if (healing(effect.getFirst()) > 0.0) {
                // Golden apples are for fights
                return 0.01;
            }
        }
        return food.getNutrition() * (1.0 + food.getSaturationModifier());
    }

    /** Blocks to build with: plain, solid and nothing anyone would miss. */
    private static double building(ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem item)) {
            return 0.0;
        }
        BlockState state = item.getBlock().defaultBlockState();
        if (item.getBlock() instanceof FallingBlock || item.getBlock() instanceof EntityBlock
                || !Block.isShapeFullBlock(state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO))) {
            return 0.0;
        }
        Holder<Block> holder = state.getBlockHolder();
        if (holder.is(Tags.Blocks.ORES) || holder.is(Tags.Blocks.STORAGE_BLOCKS) || holder.is(BlockTags.BEACON_BASE_BLOCKS)) {
            return 0.0;
        }
        float hardness = state.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        return hardness <= 0.0F || hardness > 5.0F ? 0.0 : holder.is(Tags.Blocks.COBBLESTONE) || holder.is(BlockTags.DIRT) ? 3.0 : 1.0;
    }

    // ------------------------------------------------------------------ Tools

    /** The slot that breaks this block fastest, or {@link #NONE} if every item is as good as the hand. */
    public int tool(BlockState state) {
        Inventory inventory = this.player.getInventory();
        int best = NONE;
        double bestSpeed = digSpeed(ItemStack.EMPTY, state);
        for (int slot = 0; slot < CARRIED; slot++) {
            ItemStack stack = inventory.getItem(slot);
            // The sword is too good for digging, but nothing else cuts a cobweb as fast
            if (stack.isEmpty() || slot == this.sword && !state.is(Blocks.COBWEB)) {
                continue;
            }
            double speed = digSpeed(stack, state);
            if (speed > bestSpeed * 1.05) {
                bestSpeed = speed;
                best = slot;
            }
        }
        return best;
    }

    /** Share of the hardness that is worn away per tick. */
    private static double digSpeed(ItemStack stack, BlockState state) {
        double speed = stack.isEmpty() ? 1.0 : stack.getDestroySpeed(state);
        if (speed > 1.0) {
            int efficiency = EnchantmentHelper.getTagEnchantmentLevel(Enchantments.BLOCK_EFFICIENCY, stack);
            speed += efficiency > 0 ? efficiency * efficiency + 1 : 0;
        }
        boolean drops = !state.requiresCorrectToolForDrops() || stack.isCorrectToolForDrops(state);
        return speed / (drops ? 30.0 : 100.0);
    }

    /** How long he needs for a block with his best tool, in ticks. Below zero if it cannot be broken. */
    public double digTicks(BlockState state, float hardness) {
        if (hardness < 0.0F) {
            return -1.0;
        }
        if (hardness == 0.0F) {
            return 1.0;
        }
        int slot = this.tool(state);
        double speed = digSpeed(slot == NONE ? ItemStack.EMPTY : this.player.getInventory().getItem(slot), state);
        return Math.ceil(hardness / speed);
    }

    /** Natural ground, and what falls out of it is good to build with. Without a pickaxe nothing falls out of stone. */
    public boolean canDigUp(BlockState state) {
        boolean ground = state.is(BlockTags.DIRT) || state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.BASE_STONE_NETHER) || state.is(BlockTags.TERRACOTTA)
                || state.is(Tags.Blocks.SANDSTONE) || state.is(Tags.Blocks.END_STONES);
        int tool = ground && state.requiresCorrectToolForDrops() ? this.tool(state) : NONE;
        return ground && (!state.requiresCorrectToolForDrops() || tool != NONE && this.player.getInventory().getItem(tool).isCorrectToolForDrops(state));
    }

    // ------------------------------------------------------------------ Armor and other things to wear

    private static double worth(ItemStack stack, EquipmentSlot slot) {
        if (stack.isEmpty() || LivingEntity.getEquipmentSlotForItem(stack) != slot) {
            return 0.0;
        }
        double armor = attribute(stack, Attributes.ARMOR, slot, 0.0) + attribute(stack, Attributes.ARMOR_TOUGHNESS, slot, 0.0) * 0.6;
        return armor <= 0.0 ? 0.0 : armor + EnchantmentHelper.getTagEnchantmentLevel(Enchantments.ALL_DAMAGE_PROTECTION, stack) * 0.8
                + stack.getHoverName().getString().length() * 1.0E-6;
    }

    /** Puts on the best armor and takes a shield into the other hand. */
    public boolean dress() {
        Inventory inventory = this.player.getInventory();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (!slot.isArmor()) {
                continue;
            }
            ItemStack worn = this.player.getItemBySlot(slot);
            if (EnchantmentHelper.hasBindingCurse(worn)) {
                continue;
            }
            int best = NONE;
            double bestWorth = worth(worn, slot) + 0.01;
            for (int i = 0; i < CARRIED; i++) {
                double worth = worth(inventory.getItem(i), slot);
                if (worth > bestWorth) {
                    bestWorth = worth;
                    best = i;
                }
            }
            if (best != NONE) {
                ItemStack better = inventory.getItem(best);
                inventory.setItem(best, worn);
                this.player.setItemSlot(slot, better);
                this.forget();
                return true;
            }
        }
        ItemStack other = this.player.getOffhandItem();
        if (!isShield(other) && !(other.is(Items.TOTEM_OF_UNDYING) && this.inDanger())) {
            for (int i = 0; i < CARRIED; i++) {
                ItemStack stack = inventory.getItem(i);
                if (isShield(stack) || other.isEmpty() && stack.is(Items.TOTEM_OF_UNDYING)) {
                    inventory.setItem(i, other);
                    this.player.setItemSlot(EquipmentSlot.OFFHAND, stack);
                    this.forget();
                    return true;
                }
            }
        }
        return false;
    }

    /** The next blows could be the last ones. */
    private boolean inDanger() {
        return this.player.getHealth() + this.player.getAbsorptionAmount() <= Mth.clamp(this.player.getMaxHealth() * 0.4F, 8.0F, 40.0F);
    }

    /** When it gets dangerous, a totem is worth more than the shield. */
    public void holdTotem() {
        ItemStack other = this.player.getOffhandItem();
        if (!this.inDanger() || other.is(Items.TOTEM_OF_UNDYING)) {
            return;
        }
        Inventory inventory = this.player.getInventory();
        for (int i = 0; i < CARRIED; i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack.is(Items.TOTEM_OF_UNDYING)) {
                if (this.player.isUsingItem() && this.player.getUsedItemHand() == InteractionHand.OFF_HAND) {
                    this.player.stopUsingItem();
                }
                inventory.setItem(i, other);
                this.player.setItemSlot(EquipmentSlot.OFFHAND, stack);
                this.forget();
                return;
            }
        }
    }

    /** Whether he would pick this up. He takes what helps him and leaves the rest where it lies. */
    public boolean wants(ItemStack stack) {
        EquipmentSlot slot = LivingEntity.getEquipmentSlotForItem(stack);
        if (slot.isArmor()) {
            double worth = worth(stack, slot);
            if (worth <= worth(this.player.getItemBySlot(slot), slot)) {
                return false;
            }
            for (int i = 0; i < CARRIED; i++) {
                if (worth(this.player.getInventory().getItem(i), slot) >= worth) {
                    return false;
                }
            }
            return worth > 0.0;
        }
        this.refresh();
        Inventory inventory = this.player.getInventory();
        if (isShield(stack)) {
            return !this.kit.shield && !inventory.hasAnyMatching(Backpack::isShield);
        }
        if (stack.getItem() instanceof ArrowItem) {
            return this.arrows < 128;
        }
        if (stack.getItem() instanceof ProjectileWeaponItem) {
            return this.bow == NONE || shotDamage(stack) > shotDamage(inventory.getItem(this.bow));
        }
        if (Firearms.get().isGun(stack)) {
            return this.gun == NONE || this.firepower(stack) > this.firepower(inventory.getItem(this.gun)) * 1.15;
        }
        if (Firearms.get().isAmmo(stack)) {
            return this.gun != NONE && this.bullets < this.kit.gun.magazine * 8 && Firearms.get().isAmmoFor(inventory.getItem(this.gun), stack);
        }
        if (stack.is(Items.TOTEM_OF_UNDYING) || stack.is(Items.ENDER_PEARL) || stack.getItem() instanceof PotionItem && !PotionUtils.getMobEffects(stack).isEmpty() || healing(stack) > 0.0) {
            return true;
        }
        if (eating(stack) >= 2.0) {
            return this.foodPoints() < 160.0;
        }
        if (building(stack) > 0.0) {
            return this.blocks < 128;
        }
        double damage = damage(stack);
        if (stack.canPerformAction(ToolActions.AXE_DIG)) {
            return this.axe == NONE || damage > damage(inventory.getItem(this.axe));
        }
        if (stack.canPerformAction(ToolActions.PICKAXE_DIG) || stack.canPerformAction(ToolActions.SHOVEL_DIG)) {
            BlockState sample = (stack.canPerformAction(ToolActions.PICKAXE_DIG) ? net.minecraft.world.level.block.Blocks.STONE
                    : net.minecraft.world.level.block.Blocks.DIRT).defaultBlockState();
            int tool = this.tool(sample);
            return tool == NONE || digSpeed(stack, sample) > digSpeed(inventory.getItem(tool), sample);
        }
        if (damage > 1.0) {
            return this.sword == NONE || damage * Math.min(2.0, speed(stack)) > damage(inventory.getItem(this.sword)) * Math.min(2.0, speed(inventory.getItem(this.sword)));
        }
        return false;
    }

    public double foodPoints() {
        double sum = 0.0;
        for (int i = 0; i < CARRIED; i++) {
            ItemStack stack = this.player.getInventory().getItem(i);
            sum += eating(stack) * stack.getCount();
        }
        return sum;
    }
}
