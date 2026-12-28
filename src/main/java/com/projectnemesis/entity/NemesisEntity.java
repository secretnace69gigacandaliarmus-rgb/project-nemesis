package com.projectnemesis.entity;

import com.projectnemesis.customization.Appearance;
import com.projectnemesis.customization.GearTags;
import com.projectnemesis.customization.StarterTemplate;
import com.projectnemesis.entity.ai.NemesisMeleeGoal;
import com.projectnemesis.registry.ModSounds;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.OpenDoorGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;

import javax.annotation.Nullable;

/**
 * The body of a Nemesis: attributes, movement, senses, equipment and the few actions he can perform.
 *
 * <p>The body plays by the rules of the game. It has a limited reach, needs a clear line to its target and has to wait
 * for its weapon like a player does. Whoever decides, vanilla goals now and the brain later, can only ask for an action
 * and is told whether it worked.
 */
public class NemesisEntity extends Monster {
    /** Pursuit is faster than a walking player and slower than a sprinting one, so running away stays possible. */
    public static final double PURSUIT_SPEED = 1.15;
    private static final double STROLL_SPEED = 0.7;

    /** Blocks from his eyes to the closest point of the target. A player reaches 3. */
    public static final double MELEE_REACH = 2.2;
    /** How much slower he recovers from a swing than a player with the same weapon. 1.0 would be equal. */
    private static final double ATTACK_RECOVERY = 1.6;

    /** How long he keeps a player in mind whom he can no longer see. */
    private static final int LAST_SEEN_MEMORY_TICKS = 200;
    private static final int ALERT_SOUND_PAUSE_TICKS = 100;
    private static final float ALERT_SOUND_VOLUME = 2.0F;

    public static final int BAG_SIZE = 27;

    private static final EntityDataAccessor<String> SKIN = SynchedEntityData.defineId(NemesisEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Byte> SKIN_ARMS = SynchedEntityData.defineId(NemesisEntity.class, EntityDataSerializers.BYTE);

    /** Everything this mod saves lies in one compound, so it cannot collide with vanilla or other mods. */
    private static final String SAVE_KEY = "Nemesis";
    private static final int DATA_VERSION = 1;

    /** What he carries without wearing it. He drops it when he dies. */
    private final SimpleContainer bag = new SimpleContainer(BAG_SIZE);

    private int attackCooldown;
    private int alertSoundPause;

    /** Client only: blends between the relaxed and the fighting pose, 0 to 1. */
    private float combatStance;
    private float combatStanceO;

    public NemesisEntity(EntityType<? extends NemesisEntity> type, Level level) {
        super(type, level);
        this.xpReward = 40;
        this.setCanPickUpLoot(true);
        if (this.getNavigation() instanceof GroundPathNavigation navigation) {
            navigation.setCanOpenDoors(true);
        }
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 40.0)
                .add(Attributes.ARMOR, 2.0)
                .add(Attributes.ATTACK_DAMAGE, 4.0)
                // Same base value as a player. Weapons bring their own penalty.
                .add(Attributes.ATTACK_SPEED, 4.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.2)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.FOLLOW_RANGE, 40.0);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(SKIN, "");
        this.entityData.define(SKIN_ARMS, (byte) 0);
    }

    /** Runs for every new Nemesis, whether he comes from an egg, a command or anywhere else. */
    @Nullable
    @Override
    @SuppressWarnings("deprecation") // Forge marks the method as override-only, which is what happens here.
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, MobSpawnType reason,
                                        @Nullable SpawnGroupData groupData, @Nullable CompoundTag tag) {
        SpawnGroupData result = super.finalizeSpawn(level, difficulty, reason, groupData, tag);
        StarterTemplate.get(level.getLevel().getServer()).applyTo(this);
        return result;
    }

    // ------------------------------------------------------------------ Behavior

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new OpenDoorGoal(this, true));
        this.goalSelector.addGoal(2, new NemesisMeleeGoal(this, PURSUIT_SPEED));
        this.goalSelector.addGoal(6, new WaterAvoidingRandomStrollGoal(this, STROLL_SPEED));
        this.goalSelector.addGoal(7, new LookAtPlayerGoal(this, Player.class, 16.0F));
        this.goalSelector.addGoal(8, new RandomLookAroundGoal(this));

        this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
        NearestAttackableTargetGoal<Player> visiblePlayers = new NearestAttackableTargetGoal<>(this, Player.class, true);
        visiblePlayers.setUnseenMemoryTicks(LAST_SEEN_MEMORY_TICKS);
        this.targetSelector.addGoal(2, visiblePlayers);
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (this.level().isClientSide) {
            this.combatStanceO = this.combatStance;
            this.combatStance += ((this.isAggressive() ? 1.0F : 0.0F) - this.combatStance) * 0.2F;
            return;
        }
        if (this.attackCooldown > 0) {
            this.attackCooldown--;
        }
        if (this.alertSoundPause > 0) {
            this.alertSoundPause--;
        }
    }

    @Override
    public void setTarget(@Nullable LivingEntity target) {
        LivingEntity before = this.getTarget();
        super.setTarget(target);
        // Another mod may have replaced or refused the target, so look at what was really set.
        LivingEntity now = this.getTarget();
        if (now != null && now != before && this.alertSoundPause == 0) {
            this.alertSoundPause = ALERT_SOUND_PAUSE_TICKS;
            this.playSound(ModSounds.NEMESIS_ALERT.get(), ALERT_SOUND_VOLUME, this.getVoicePitch());
        }
    }

    /** Several Nemesis are on the same side, unless a scoreboard team says otherwise. */
    @Override
    public boolean isAlliedTo(Entity other) {
        if (super.isAlliedTo(other)) {
            return true;
        }
        return other instanceof NemesisEntity && this.getTeam() == null && other.getTeam() == null;
    }

    // ------------------------------------------------------------------ Actions

    public boolean isAttackReady() {
        return this.attackCooldown <= 0;
    }

    /** Pause after a swing with the weapon he is holding right now. */
    public int getAttackInterval() {
        return AttackTiming.intervalTicks(this.getAttributeValue(Attributes.ATTACK_SPEED), ATTACK_RECOVERY);
    }

    /** Measured to the hitbox instead of the center, so it also works against huge bosses. */
    @Override
    public boolean isWithinMeleeAttackRange(LivingEntity target) {
        return target.getBoundingBox().distanceToSqr(this.getEyePosition()) <= MELEE_REACH * MELEE_REACH;
    }

    /**
     * Swings at the target if the weapon is ready, the target is in reach and nothing is in between.
     *
     * @return true if the target was hurt
     */
    public boolean tryMeleeAttack(LivingEntity target) {
        if (!this.isAttackReady() || !this.isWithinMeleeAttackRange(target) || !this.getSensing().hasLineOfSight(target)) {
            return false;
        }
        this.attackCooldown = this.getAttackInterval();
        this.swing(InteractionHand.MAIN_HAND);
        return this.doHurtTarget(target);
    }

    // ------------------------------------------------------------------ Equipment

    /** He only takes what helps in a fight. Reading the attributes covers items from other mods as well. */
    @Override
    public boolean wantsToPickUp(ItemStack stack) {
        EquipmentSlot slot = getEquipmentSlotForItem(stack);
        Attribute useful = slot.isArmor() ? Attributes.ARMOR : Attributes.ATTACK_DAMAGE;
        double bonus = 0.0;
        for (AttributeModifier modifier : stack.getAttributeModifiers(slot).get(useful)) {
            bonus += modifier.getAmount();
        }
        return bonus > 0.0 && super.wantsToPickUp(stack);
    }

    public SimpleContainer getBag() {
        return this.bag;
    }

    /** Puts on or takes off a piece of gear. Whatever he got this way, he also drops when he dies. */
    public void setGear(EquipmentSlot slot, ItemStack stack) {
        if (stack.isEmpty()) {
            this.setItemSlot(slot, ItemStack.EMPTY);
        } else {
            this.setItemSlotAndDropWhenKilled(slot, stack);
        }
    }

    @Override
    protected void dropEquipment() {
        super.dropEquipment();
        this.bag.removeAllItems().forEach(this::spawnAtLocation);
    }

    // ------------------------------------------------------------------ Editor

    /** The editor is for builders and admins. In survival nobody disarms his rival with a menu. */
    public boolean canBeEditedBy(Player player) {
        return player.isCreative() || player.hasPermissions(2);
    }

    /** Where his skin comes from, empty for his own look. See {@link com.projectnemesis.customization.SkinSource}. */
    public String getSkin() {
        return this.entityData.get(SKIN);
    }

    public Appearance.Arms getSkinArms() {
        return Appearance.Arms.byId(this.entityData.get(SKIN_ARMS));
    }

    public Appearance getAppearance() {
        Component name = this.getCustomName();
        TextColor color = name == null ? null : name.getStyle().getColor();
        return new Appearance(name == null ? "" : name.getString(), color == null ? Appearance.DEFAULT_COLOR : Appearance.toHex(color),
                this.isCustomNameVisible(), this.getSkin(), this.getSkinArms());
    }

    /** On the server this changes him for everyone. On the client it is only a preview. */
    public void setAppearance(Appearance appearance) {
        this.setCustomName(appearance.styledName());
        this.setCustomNameVisible(appearance.nameVisible());
        this.entityData.set(SKIN, appearance.skin());
        this.entityData.set(SKIN_ARMS, (byte) appearance.arms().ordinal());
    }

    // ------------------------------------------------------------------ Persistence

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        CompoundTag data = new CompoundTag();
        data.putInt("DataVersion", DATA_VERSION);
        data.putString("Skin", this.getSkin());
        data.putByte("SkinArms", (byte) this.getSkinArms().ordinal());
        data.put("Bag", GearTags.saveBag(this.bag));
        tag.put(SAVE_KEY, data);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        // Missing or damaged entries turn into defaults, name and gear are handled by vanilla.
        CompoundTag data = tag.getCompound(SAVE_KEY);
        Appearance saved = new Appearance("", "", false, data.getString("Skin"), Appearance.Arms.byId(data.getByte("SkinArms")));
        this.entityData.set(SKIN, saved.skin());
        this.entityData.set(SKIN_ARMS, (byte) saved.arms().ordinal());
        GearTags.loadBag(this.bag, data.getList("Bag", Tag.TAG_COMPOUND));
    }

    /** A rival does not vanish because the player walked away. */
    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayerSqr) {
        return false;
    }

    @Override
    public boolean requiresCustomPersistence() {
        return true;
    }

    /** On peaceful he stays and leaves players alone. Removing him would also erase what he has become. */
    @Override
    protected boolean shouldDespawnInPeaceful() {
        return false;
    }

    // ------------------------------------------------------------------ Appearance and sound

    @Override
    protected float getStandingEyeHeight(Pose pose, EntityDimensions dimensions) {
        return 1.74F;
    }

    /** Client only: how far he has raised his guard, from 0 (calm) to 1 (fighting). */
    public float getCombatStance(float partialTick) {
        return Mth.lerp(partialTick, this.combatStanceO, this.combatStance);
    }

    @Override
    public int getAmbientSoundInterval() {
        return 200;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return ModSounds.NEMESIS_AMBIENT.get();
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return ModSounds.NEMESIS_HURT.get();
    }

    @Override
    protected SoundEvent getDeathSound() {
        return ModSounds.NEMESIS_DEATH.get();
    }
}
