package com.projectnemesis.compat.tacz;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.fight.Gun;
import com.projectnemesis.compat.Firearms;
import com.projectnemesis.events.WorldEvents;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.entity.ShootResult;
import com.tacz.guns.api.event.common.EntityHurtByGunEvent;
import com.tacz.guns.api.event.common.GunFireEvent;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAmmoBox;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.item.gun.AbstractGunItem;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.api.modifier.ParameterizedCachePair;
import com.tacz.guns.config.common.AmmoConfig;
import com.tacz.guns.config.common.OtherConfig;
import com.tacz.guns.config.sync.SyncConfig;
import com.tacz.guns.entity.shooter.ShooterDataHolder;
import com.tacz.guns.resource.index.CommonAmmoIndex;
import com.tacz.guns.resource.index.CommonGunIndex;
import com.tacz.guns.resource.modifier.AttachmentCacheProperty;
import com.tacz.guns.resource.modifier.custom.AdsModifier;
import com.tacz.guns.resource.modifier.custom.AmmoSpeedModifier;
import com.tacz.guns.resource.modifier.custom.ArmorIgnoreModifier;
import com.tacz.guns.resource.modifier.custom.DamageModifier;
import com.tacz.guns.resource.modifier.custom.EffectiveRangeModifier;
import com.tacz.guns.resource.modifier.custom.ExplosionModifier;
import com.tacz.guns.resource.modifier.custom.ExtraMovementModifier;
import com.tacz.guns.resource.modifier.custom.HeadShotModifier;
import com.tacz.guns.resource.modifier.custom.InaccuracyModifier;
import com.tacz.guns.resource.modifier.custom.RecoilModifier;
import com.tacz.guns.resource.modifier.custom.RpmModifier;
import com.tacz.guns.resource.modifier.custom.WeightModifier;
import com.tacz.guns.resource.pojo.data.gun.Bolt;
import com.tacz.guns.resource.pojo.data.gun.BurstData;
import com.tacz.guns.resource.pojo.data.gun.ExplosionData;
import com.tacz.guns.resource.pojo.data.gun.ExtraDamage;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import com.tacz.guns.resource.pojo.data.gun.InaccuracyType;
import com.tacz.guns.resource.pojo.data.gun.MoveSpeed;
import com.tacz.guns.util.AttachmentDataUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/**
 * The guns of Timeless and Classics Zero. He pulls the trigger through the same functions the server calls when the message
 * of a real player arrives, so magazine, cooldown, spread, damage and scripts of gun packs all work as usual.
 */
public final class TaczFirearms implements Firearms {
    private static final double TICK = 50.0;
    /** Nobody clicks faster than this, in ticks. */
    private static final float CLICK = 2.6F;
    private static final int REMEMBERED = 256;
    private static final List<String> USUAL = List.of("pistol", "smg", "rifle", "dmr", "shotgun", "mg", "sniper");

    /** Working out all attachments takes a moment, and most guns look the same for a whole fight. */
    private final Map<String, Gun> known = new LinkedHashMap<>(64, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Gun> eldest) {
            return this.size() > REMEMBERED;
        }
    };
    private final Map<LivingEntity, Integer> lastShots = new WeakHashMap<>();
    /** When the current trigger pull of somebody is due for its next bullet. */
    private final Map<LivingEntity, Trigger> triggers = new WeakHashMap<>();

    private static final class Trigger {
        /** Time of the last bullet on the clock of the gun mod, and what our own clock showed then. */
        private long shot;
        private long nanos;
        private int tick = -1000;
    }

    public TaczFirearms() {
        MinecraftForge.EVENT_BUS.addListener((GunFireEvent event) -> {
            if (event.getLogicalSide().isServer()) {
                this.lastShots.put(event.getShooter(), event.getShooter().tickCount);
            }
        });
        MinecraftForge.EVENT_BUS.addListener((EntityHurtByGunEvent.Pre event) -> {
            if (event.getAttacker() instanceof NemesisPlayer nemesis) {
                if (event.getHurtEntity() instanceof LivingEntity hit && nemesis.isAlliedTo(hit)) {
                    // A friend has run into the line of fire
                    event.setCanceled(true);
                } else {
                    WorldEvents.allowHarm(nemesis.server);
                }
            }
        });
    }

    private static Optional<CommonGunIndex> index(ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        return gun == null ? Optional.empty() : TimelessAPI.getCommonGunIndex(gun.getGunId(stack));
    }

    // ------------------------------------------------------------------ Looking

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public boolean isGun(ItemStack stack) {
        return stack.getItem() instanceof IGun && index(stack).isPresent();
    }

    @Override
    public String name(ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        return gun == null ? "" : "gun " + gun.getGunId(stack);
    }

    private static String kind(IGun gun, ItemStack stack) {
        StringBuilder key = new StringBuilder(gun.getGunId(stack).toString()).append(gun.getFireMode(stack));
        for (AttachmentType type : AttachmentType.values()) {
            if (type != AttachmentType.NONE) {
                key.append(' ').append(gun.getAttachmentId(stack, type));
            }
        }
        return key.toString();
    }

    @Override
    public void describe(ItemStack stack, LivingEntity holder, Gun into) {
        IGun gun = IGun.getIGunOrNull(stack);
        CommonGunIndex index = index(stack).orElse(null);
        if (gun == null || index == null) {
            into.set(new Gun());
            return;
        }
        into.set(this.known.computeIfAbsent(kind(gun, stack), key -> measure(gun, stack, index)));
    }

    private static Gun measure(IGun gun, ItemStack stack, CommonGunIndex index) {
        GunData data = index.getGunData();
        AttachmentCacheProperty values = new AttachmentCacheProperty();
        values.eval(stack, data);
        Gun g = new Gun();
        List<ExtraDamage.DistanceDamagePair> damages = values.<List<ExtraDamage.DistanceDamagePair>>getCache(DamageModifier.ID);
        g.damage = damages.isEmpty() ? data.getBulletData().getDamageAmount() : damages.get(0).getDamage();
        g.far = damages.size() < 2 || g.damage <= 0.0F ? 1.0F : damages.get(1).getDamage() / g.damage;
        g.range = Math.min(200.0F, values.<Float>getCache(EffectiveRangeModifier.ID));
        g.pellets = Math.max(1, data.getBulletData().getBulletAmount());
        g.pierce = Math.max(0.0F, Math.min(1.0F, values.<Float>getCache(ArmorIgnoreModifier.ID)));
        g.head = Math.max(0.0F, values.<Float>getCache(HeadShotModifier.ID));
        g.speed = Math.max(0.5F, (float) (values.<Float>getCache(AmmoSpeedModifier.ID) / 20.0F * speedFactor()));
        g.interval = interval(gun.getFireMode(stack), data, Math.max(1, values.<Integer>getCache(RpmModifier.ID)));
        g.magazine = feedsFromBackpack(data) ? 200 : Math.max(1, AttachmentDataUtils.getAmmoCountWithAttachment(stack, data));
        float reload = data.getReloadData().getCooldown().getTacticalTime();
        // Guns that are loaded bullet by bullet have a script instead of a time
        g.reload = Math.round(20.0F * (reload > 0.3F ? reload : Math.min(8.0F, 1.2F + 0.6F * g.magazine)));
        Map<InaccuracyType, Float> scatter = values.getCache(InaccuracyModifier.ID);
        g.hip = (scatter.getOrDefault(InaccuracyType.STAND, 5.0F) + scatter.getOrDefault(InaccuracyType.MOVE, 5.5F)) * 0.5F;
        g.aimed = scatter.getOrDefault(InaccuracyType.AIM, 0.15F);
        g.zoom = Math.max(1.0F, values.<Float>getCache(AdsModifier.ID) * 20.0F);
        g.draw = data.getDrawTime() * 20.0F;
        g.sprint = data.getSprintTime() * 20.0F;
        ParameterizedCachePair<Float, Float> recoil = values.getCache(RecoilModifier.ID);
        g.kick = (float) recoil.left().eval(recoil.left().getDefaultValue());
        g.weight = (float) Math.max(0.0, Math.min(0.6, values.<Float>getCache(WeightModifier.ID) * SyncConfig.WEIGHT_SPEED_MULTIPLIER.get()));
        MoveSpeed moving = values.getCache(ExtraMovementModifier.ID);
        g.slow = moving == null ? 0.0F : Math.max(0.0F, Math.min(0.9F, -moving.getAimMultiplier()));
        ExplosionData blast = values.getCache(ExplosionModifier.ID);
        if (blast != null && blast.isExplode()) {
            g.blast = (float) (blast.getDamage() * SyncConfig.DAMAGE_BASE_MULTIPLIER.get());
            g.blastRadius = blast.getRadius();
        }
        return g;
    }

    /** Average ticks between two bullets. */
    private static float interval(FireMode mode, GunData data, int perMinute) {
        float plain = 1200.0F / perMinute;
        if (data.getBolt() == Bolt.MANUAL_ACTION) {
            return plain + Math.max(4.0F, data.getBoltActionTime() * 20.0F);
        }
        if (mode == FireMode.BURST) {
            BurstData burst = data.getBurstData();
            int count = Math.max(1, burst.getCount());
            return (float) (Math.max(burst.getMinInterval() * 20.0, (count - 1) * 1200.0 / Math.max(1, burst.getBpm())) / count);
        }
        return mode == FireMode.SEMI ? Math.max(CLICK, plain) : plain;
    }

    /** Older versions of the gun mod do not have this setting yet. */
    private static double speedFactor() {
        try {
            return AmmoConfig.GLOBAL_BULLET_SPEED_MODIFIER.get();
        } catch (LinkageError e) {
            return 1.0;
        }
    }

    /** Guns without a magazine, for example a minigun. Not every version knows them, so the name has to do. */
    private static boolean feedsFromBackpack(GunData data) {
        return "INVENTORY".equals(data.getReloadData().getType().name());
    }

    private static boolean fromBackpack(ItemStack stack) {
        return index(stack).map(index -> feedsFromBackpack(index.getGunData())).orElse(false);
    }

    private static boolean explodes(GunData data) {
        ExplosionData blast = data.getBulletData().getExplosionData();
        return blast != null && blast.isExplode();
    }

    @Override
    public int loaded(ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        CommonGunIndex index = index(stack).orElse(null);
        if (gun == null || index == null) {
            return 0;
        }
        boolean chambered = gun.hasBulletInBarrel(stack) && index.getGunData().getBolt() != Bolt.OPEN_BOLT;
        return gun.getCurrentAmmoCount(stack) + (chambered ? 1 : 0);
    }

    @Override
    public int reserve(Player player, ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null) {
            return 0;
        }
        if (gun.useDummyAmmo(stack)) {
            return gun.getDummyAmmoAmount(stack);
        }
        int sum = 0;
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack other = inventory.getItem(i);
            if (other.getItem() instanceof IAmmo ammo && ammo.isAmmoOfGun(stack, other)) {
                sum += other.getCount();
            } else if (other.getItem() instanceof IAmmoBox box && box.isAmmoBoxOfGun(stack, other)) {
                sum += box.isCreative(other) || box.isAllTypeCreative(other) ? ENDLESS : box.getAmmoCount(other);
            }
        }
        if (sum == 0 && !fromBackpack(stack) && this.loaded(stack) == 0 && stack.getItem() instanceof AbstractGunItem item && item.canReload(player, stack)) {
            // Some guns of gun packs never need bullets
            return ENDLESS;
        }
        return Math.min(ENDLESS, sum);
    }

    @Override
    public boolean isAmmoFor(ItemStack gun, ItemStack stack) {
        return stack.getItem() instanceof IAmmo ammo ? ammo.isAmmoOfGun(gun, stack)
                : stack.getItem() instanceof IAmmoBox box && box.isAmmoBoxOfGun(gun, stack);
    }

    @Override
    public boolean isAmmo(ItemStack stack) {
        return stack.getItem() instanceof IAmmo || stack.getItem() instanceof IAmmoBox;
    }

    @Override
    public boolean aiming(LivingEntity shooter) {
        return IGunOperator.fromLivingEntity(shooter).getSynIsAiming();
    }

    @Override
    public float sights(LivingEntity shooter) {
        return IGunOperator.fromLivingEntity(shooter).getSynAimingProgress();
    }

    @Override
    public boolean reloading(LivingEntity shooter) {
        return IGunOperator.fromLivingEntity(shooter).getSynReloadState().getStateType().isReloading();
    }

    @Override
    public float wait(LivingEntity shooter) {
        IGunOperator operator = IGunOperator.fromLivingEntity(shooter);
        float wait = (float) (Math.max(operator.getSynDrawCoolDown(), operator.getSynShootCoolDown()) / TICK);
        return Math.max(wait, Math.max(operator.getSynIsBolting() ? 8.0F : 0.0F, operator.getSynSprintTime() * 20.0F));
    }

    @Override
    public boolean justFired(LivingEntity shooter) {
        Integer last = this.lastShots.get(shooter);
        return last != null && shooter.tickCount - last <= 1;
    }

    @Override
    public double bulletLag(boolean mob) {
        // The gun mod moves the hitbox back by five ticks and for players forward again by a number from its settings
        return 4.5 - (mob ? 0.0 : OtherConfig.SERVER_HITBOX_OFFSET.get());
    }

    // ------------------------------------------------------------------ Doing

    @Override
    public void draw(ServerPlayer shooter) {
        ItemStack stack = shooter.getMainHandItem();
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun != null) {
            CommonGunIndex index = index(stack).orElse(null);
            if (index != null && gun.getFireMode(stack) != FireMode.AUTO && index.getGunData().getFireModeSet().contains(FireMode.AUTO)) {
                gun.setFireMode(stack, FireMode.AUTO);
            }
        }
        IGunOperator.fromLivingEntity(shooter).draw(shooter::getMainHandItem);
    }

    @Override
    public void aim(ServerPlayer shooter, boolean sights) {
        IGunOperator operator = IGunOperator.fromLivingEntity(shooter);
        if (operator.getSynIsAiming() != sights || operator.getDataHolder().isAiming != sights) {
            operator.aim(sights);
        }
    }

    @Override
    public int shoot(ServerPlayer shooter) {
        IGunOperator operator = IGunOperator.fromLivingEntity(shooter);
        ItemStack stack = shooter.getMainHandItem();
        IGun gun = IGun.getIGunOrNull(stack);
        CommonGunIndex index = index(stack).orElse(null);
        if (gun == null || index == null) {
            return 0;
        }
        if (operator.getSynReloadState().getStateType().isReloading()) {
            // Guns that are loaded bullet by bullet can be fired in between
            operator.cancelReload();
            return 0;
        }
        ShooterDataHolder data = operator.getDataHolder();
        Trigger trigger = this.triggers.computeIfAbsent(shooter, key -> new Trigger());
        FireMode mode = gun.getFireMode(stack);
        Gun values = new Gun();
        this.describe(stack, shooter, values);
        double interval = values.interval * TICK;
        boolean held = shooter.tickCount - trigger.tick <= 2 && trigger.shot == data.shootTimestamp && data.shootTimestamp >= 0L;
        trigger.tick = shooter.tickCount;
        int shots = 0;
        if (held && mode == FireMode.AUTO) {
            // A tick is longer than the time between two bullets of a fast gun. A real player's game keeps the rhythm and sends the exact times.
            long now = trigger.shot + (System.nanoTime() - trigger.nanos) / 1_000_000L;
            for (int i = 0; i < 3; i++) {
                long due = data.shootTimestamp + Math.round(interval);
                if (due > now) {
                    break;
                }
                long time = now - due > 100L ? now : due;
                long before = data.shootTimestamp;
                if (operator.shoot(shooter::getXRot, shooter::getYRot, time) != ShootResult.SUCCESS) {
                    break;
                }
                trigger.nanos += (data.shootTimestamp - before) * 1_000_000L;
                trigger.shot = data.shootTimestamp;
                shots++;
            }
            return shots;
        }
        if (held && System.nanoTime() - trigger.nanos < interval * 1_000_000.0) {
            return 0;
        }
        if (operator.shoot(shooter::getXRot, shooter::getYRot) == ShootResult.SUCCESS) {
            trigger.shot = data.shootTimestamp;
            trigger.nanos = System.nanoTime();
            shots = 1;
        }
        return shots;
    }

    @Override
    public void reload(ServerPlayer shooter) {
        IGunOperator operator = IGunOperator.fromLivingEntity(shooter);
        if (!operator.getSynReloadState().getStateType().isReloading()) {
            operator.reload();
        }
    }

    @Override
    public void handle(ServerPlayer shooter) {
        ItemStack stack = shooter.getMainHandItem();
        IGun gun = IGun.getIGunOrNull(stack);
        CommonGunIndex index = index(stack).orElse(null);
        if (gun != null && index != null && index.getGunData().getBolt() == Bolt.MANUAL_ACTION && !gun.hasBulletInBarrel(stack)
                && gun.getCurrentAmmoCount(stack) > 0) {
            IGunOperator.fromLivingEntity(shooter).bolt();
        }
    }

    // ------------------------------------------------------------------ Getting

    private static void fill(ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        CommonGunIndex index = index(stack).orElse(null);
        if (gun != null && index != null && !fromBackpack(stack)) {
            gun.setCurrentAmmoCount(stack, AttachmentDataUtils.getAmmoCountWithAttachment(stack, index.getGunData()));
            gun.setBulletInBarrel(stack, index.getGunData().getBolt() != Bolt.OPEN_BOLT);
        }
    }

    @Override
    public ItemStack copy(ItemStack gun) {
        ItemStack copy = gun.copy();
        copy.setCount(1);
        copy.resetHoverName();
        fill(copy);
        return copy;
    }

    @Override
    public List<ItemStack> ammo(ItemStack gun, int bullets) {
        List<ItemStack> stacks = new ArrayList<>();
        index(gun).ifPresent(index -> {
            ResourceLocation id = index.getGunData().getAmmoId();
            int size = Math.max(1, Math.min(64, TimelessAPI.getCommonAmmoIndex(id).map(CommonAmmoIndex::getStackSize).orElse(30)));
            for (int left = bullets; left > 0 && stacks.size() < 9; left -= size) {
                stacks.add(AmmoItemBuilder.create().setId(id).setCount(Math.min(left, size)).build());
            }
        });
        return stacks;
    }

    @Override
    public ItemStack random(RandomSource random) {
        List<Map.Entry<ResourceLocation, CommonGunIndex>> guns = new ArrayList<>();
        for (Map.Entry<ResourceLocation, CommonGunIndex> entry : TimelessAPI.getAllCommonGunIndex()) {
            GunData data = entry.getValue().getGunData();
            if (USUAL.contains(entry.getValue().getType()) && data.getBulletData().getDamageAmount() > 0.0F && !explodes(data) && !feedsFromBackpack(data)) {
                guns.add(entry);
            }
        }
        if (guns.isEmpty()) {
            return ItemStack.EMPTY;
        }
        guns.sort(Comparator.comparing(entry -> entry.getKey().toString()));
        // Every kind is equally likely, whatever number of guns it has
        String kind = guns.get(random.nextInt(guns.size())).getValue().getType();
        List<String> kinds = guns.stream().map(entry -> entry.getValue().getType()).distinct().toList();
        String chosen = random.nextBoolean() ? kind : kinds.get(random.nextInt(kinds.size()));
        guns.removeIf(entry -> !entry.getValue().getType().equals(chosen));
        Map.Entry<ResourceLocation, CommonGunIndex> pick = guns.get(random.nextInt(guns.size()));
        ItemStack stack = GunItemBuilder.create().setId(pick.getKey()).setFireMode(pick.getValue().getGunData().getFireModeSet().get(0))
                .setAmmoCount(pick.getValue().getGunData().getAmmoAmount()).setAmmoInBarrel(true).build();
        fill(stack);
        return stack;
    }
}
