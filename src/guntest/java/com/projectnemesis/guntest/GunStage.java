package com.projectnemesis.guntest;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.fight.Gun;
import com.projectnemesis.compat.Firearms;
import com.projectnemesis.kit.GearKit;
import com.projectnemesis.rival.StarterGear;
import com.projectnemesis.squad.Duty;
import com.projectnemesis.squad.GearChoice;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Loadout;
import com.projectnemesis.squad.Order;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingDamageEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Runs on a real Forge server together with the finished jar and the real gun mod. The normal tests cannot do that, because
 * the gun mod only exists for finished games.
 */
final class GunStage extends Stage {
    // What happens in the current scene
    private final Map<Entity, Float> dealt = new HashMap<>();
    private final Map<Entity, Integer> hits = new HashMap<>();
    private final Map<NemesisPlayer, Integer> loaded = new HashMap<>();
    private float friendly;
    private int reloads;
    private int allReloads;
    private final Map<String, Integer> causes = new TreeMap<>();

    GunStage() {
        super("guntest.txt");
        MinecraftForge.EVENT_BUS.addListener(this::onDamage);
    }

    private void onDamage(LivingDamageEvent event) {
        Entity attacker = event.getSource().getEntity();
        if (this.scene == null || !(attacker instanceof NemesisPlayer nemesis) || event.getAmount() <= 0.0F) {
            return;
        }
        this.dealt.merge(attacker, Math.min(event.getAmount(), event.getEntity().getHealth()), Float::sum);
        this.hits.merge(attacker, 1, Integer::sum);
        this.causes.merge(event.getSource().getMsgId(), 1, Integer::sum);
        if (event.getEntity() != attacker && nemesis.isAlliedTo(event.getEntity())) {
            this.friendly += event.getAmount();
        }
    }

    @Override
    void watch() {
        for (NemesisPlayer body : this.rivals.bodies()) {
            int now = Firearms.get().loaded(body.getMainHandItem());
            Integer before = this.loaded.put(body, now);
            boolean reloaded = before != null && now > before + 1;
            this.reloads += reloaded ? 1 : 0;
            this.allReloads += reloaded ? 1 : 0;
        }
    }

    @Override
    void clear() {
        super.clear();
        this.dealt.clear();
        this.hits.clear();
        this.loaded.clear();
        this.causes.clear();
        this.friendly = 0.0F;
        this.reloads = 0;
    }

    /** Exactly this gun, with enough bullets. */
    private void arm(NemesisPlayer body, ItemStack gun) {
        body.getInventory().clearContent();
        body.getInventory().setItem(0, Firearms.get().copy(gun));
        int slot = 9;
        for (ItemStack ammo : Firearms.get().ammo(gun, Math.max(60, Firearms.get().loaded(body.getInventory().getItem(0)) * 8))) {
            body.getInventory().setItem(slot++, ammo);
        }
        body.rival().setGear(StarterGear.capture(body.getInventory()));
        body.hands().backpack().forget();
    }

    private int kits;

    /** Everybody gets a starter kit with another gun in it, like somebody would put it together in the game. */
    private void hand(Group group) {
        for (NemesisPlayer body : List.copyOf(this.rivals.bodies())) {
            if (!group.contains(body.rival())) {
                continue;
            }
            Inventory bag = new Inventory(body);
            ItemStack gun = Firearms.get().random(RandomSource.create(7919L * ++this.kits));
            bag.setItem(0, gun);
            bag.setItem(1, new ItemStack(Items.IRON_SWORD));
            bag.setItem(3, new ItemStack(Items.GOLDEN_APPLE, 3));
            bag.setItem(4, new ItemStack(Items.COOKED_BEEF, 24));
            bag.setItem(5, new ItemStack(Items.IRON_PICKAXE));
            bag.setItem(6, new ItemStack(Items.COBBLESTONE, 64));
            int slot = 18;
            for (ItemStack ammo : Firearms.get().ammo(gun, Math.max(24, Firearms.get().loaded(gun) * 6))) {
                bag.setItem(slot++, ammo);
            }
            bag.setItem(39, new ItemStack(Items.IRON_HELMET));
            bag.setItem(38, new ItemStack(Items.IRON_CHESTPLATE));
            bag.setItem(37, new ItemStack(Items.IRON_LEGGINGS));
            bag.setItem(36, new ItemStack(Items.IRON_BOOTS));
            this.squads.equip(Group.of(body.rival()), GearChoice.of(new GearKit("Gun " + this.kits, StarterGear.capture(bag))));
        }
    }

    @Override
    String everybody() {
        return this.rivals.bodies().stream().map(body -> body.getGameProfile().getName() + " " + body.nemesisBrain().keys() + " health " + Math.round(body.getHealth()) + " shots "
                + body.hands().shots() + " holds " + Firearms.get().name(body.getMainHandItem()) + " " + Firearms.get().loaded(body.getMainHandItem()) + "+"
                + Firearms.get().reserve(body, body.getMainHandItem())).toList().toString();
    }

    private static Map<String, ItemStack> arsenal() {
        Map<String, ItemStack> guns = new LinkedHashMap<>();
        for (int i = 0; i < 3000; i++) {
            ItemStack gun = Firearms.get().random(RandomSource.create(i));
            if (!gun.isEmpty()) {
                guns.putIfAbsent(Firearms.get().name(gun), gun);
            }
        }
        return guns;
    }

    // ------------------------------------------------------------------ Scenes

    @Override
    void script() {
        this.scenes.add(Arsenal::new);
        List<ItemStack> guns = new ArrayList<>(arsenal().values());
        for (int i = 0; i < 10 && i < guns.size(); i++) {
            ItemStack gun = guns.get(i * guns.size() / Math.min(10, guns.size()));
            this.scenes.add(() -> new Target(gun));
        }
        this.scenes.add(Restrained::new);
        for (int i = 0; i < 5; i++) {
            boolean pvp = i != 4;
            this.scenes.add(() -> new Battle(pvp));
        }
        this.scenes.add(Horde::new);
        this.scenes.add(Horde::new);
        for (int i = 0; i < 6; i++) {
            this.scenes.add(SwordAgainstGun::new);
        }
        this.scenes.add(Summary::new);
    }

    /** Whether he understands the numbers of every gun. */
    private final class Arsenal extends Scene {
        private Arsenal() {
            super("arsenal", 10);
        }

        @Override
        void begin() {
            GunStage.this.summon(0, 0);
        }

        @Override
        String look() {
            Firearms firearms = Firearms.get();
            GunStage.this.result(firearms.available(), "The gun mod was found");
            NemesisPlayer body = GunStage.this.rivals.bodies().get(0);
            int broken = 0;
            Map<String, ItemStack> guns = arsenal();
            for (Map.Entry<String, ItemStack> entry : guns.entrySet()) {
                Gun g = new Gun();
                firearms.describe(entry.getValue(), body, g);
                ItemStack copy = firearms.copy(entry.getValue());
                int bullets = firearms.ammo(copy, 60).stream().mapToInt(ItemStack::getCount).sum();
                boolean fine = g.exists() && g.damage > 0.5F && g.interval >= 0.5F && g.interval < 80.0F && g.magazine > 0 && g.reload >= 5 && g.reload < 400 && g.speed > 1.0F
                        && g.hip >= g.aimed && g.zoom >= 1.0F && firearms.loaded(copy) >= g.magazine && bullets >= 60 && firearms.isGun(copy)
                        && firearms.ammo(copy, 60).stream().allMatch(ammo -> firearms.isAmmoFor(copy, ammo) && firearms.isAmmo(ammo));
                broken += fine ? 0 : 1;
                note("%-28s damage %.1f x%d pierce %.2f head %.1f, range %.0f (%.2f), every %.1f ticks, %d bullets (%d loaded, %d as ammo), reload %d, scatter %.1f/%.2f, %.1f blocks/tick, zoom %.1f draw %.1f sprint %.1f kick %.2f weight %.2f slow %.2f%s",
                        entry.getKey(), g.damage, g.pellets, g.pierce, g.head, g.range, g.far, g.interval, g.magazine, firearms.loaded(copy), bullets, g.reload, g.hip, g.aimed, g.speed,
                        g.zoom, g.draw, g.sprint, g.kick, g.weight, g.slow, fine ? "" : "   <-- strange");
            }
            GunStage.this.result(guns.size() >= 10 && broken == 0, "He understands " + (guns.size() - broken) + " of " + guns.size() + " guns");
            return "done";
        }
    }

    private int targets;
    private int targetsDown;

    /** Every kind of gun against something large that does not shoot back. */
    private final class Target extends Scene {
        private final ItemStack gun;
        private NemesisPlayer body;
        private Mob golem;

        private Target(ItemStack gun) {
            super("target practice with " + Firearms.get().name(gun), 60);
            this.gun = gun;
        }

        @Override
        void begin() {
            this.body = GunStage.this.summon(0, 0);
            GunStage.this.arm(this.body, this.gun);
            this.golem = GunStage.this.spawn(EntityType.IRON_GOLEM, 24, 0);
            GunStage.this.squads.command(Group.ALL, Order.about(Duty.ATTACK, this.golem));
            GunStage.this.targets++;
        }

        @Override
        String look() {
            if (this.golem.isAlive() && this.body.isAlive()) {
                return null;
            }
            int shots = this.body.hands().shots();
            note("%s: %s after %.1f s, %d shots, %d hits, %d reloads, health left %.0f, causes %s", this.name, this.golem.isAlive() ? "LOST" : "golem dead", this.clock / 20.0, shots,
                    GunStage.this.hits.getOrDefault(this.body, 0), GunStage.this.reloads, this.body.getHealth(), GunStage.this.causes);
            GunStage.this.targetsDown += !this.golem.isAlive() && shots > 0 ? 1 : 0;
            return "done";
        }
    }

    /** Switched off, nobody shoots. */
    private final class Restrained extends Scene {
        private Restrained() {
            super("switched off with a gun", 30);
        }

        @Override
        void begin() {
            GunStage.this.summon(0, 0);
            GunStage.this.hand(Group.ALL);
            Mob zombie = GunStage.this.spawn(EntityType.ZOMBIE, 12, 0);
            GunStage.this.squads.command(Group.ALL, Order.about(Duty.ATTACK, zombie));
            GunStage.this.squads.wake(Group.ALL, false);
        }

        @Override
        String look() {
            NemesisPlayer body = GunStage.this.rivals.bodies().get(0);
            if (this.clock < 100) {
                return null;
            }
            GunStage.this.result(body.hands().shots() == 0 && Firearms.get().isGun(body.getInventory().getItem(0)), "Switched off he has a gun but does not shoot");
            return "done";
        }
    }

    private int battles;
    private int decided;
    private int battleShots;
    private int battleHits;

    private final class Battle extends Scene {
        private final boolean pvp;
        private List<NemesisPlayer> all;
        private int after;

        private Battle(boolean pvp) {
            super("three against three with guns" + (pvp ? "" : ", pvp=false"), 180);
            this.pvp = pvp;
        }

        @Override
        void begin() {
            GunStage.this.server.setPvpAllowed(this.pvp);
            for (int i = 0; i < 6; i++) {
                GunStage.this.summon(i % 2 == 0 ? -18 : 18, i * 2 - 5);
            }
            GunStage.this.squads.split(2);
            GunStage.this.hand(Group.ALL);
            GunStage.this.squads.command(Group.ALL, Order.of(Duty.BATTLE));
            this.all = List.copyOf(GunStage.this.rivals.bodies());
            GunStage.this.battles++;
        }

        @Override
        String look() {
            int first = this.all.get(0).rival().squad();
            long ours = this.all.stream().filter(body -> body.isAlive() && body.rival().squad() == first).count();
            long theirs = this.all.stream().filter(body -> body.isAlive() && body.rival().squad() != first).count();
            if (ours > 0 && theirs > 0 || ++this.after < 3) {
                // The setting of the server is back before the next tick begins
                return null;
            }
            int shots = this.all.stream().mapToInt(body -> body.hands().shots()).sum();
            int hits = GunStage.this.hits.values().stream().mapToInt(Integer::intValue).sum();
            note("%s: %d to %d after %.1f s, %d shots, %d hits, %d reloads, causes %s", this.name, ours, theirs, this.clock / 20.0, shots, hits, GunStage.this.reloads, GunStage.this.causes);
            GunStage.this.battleShots += shots;
            GunStage.this.battleHits += hits;
            GunStage.this.decided++;
            if (GunStage.this.friendly > 0.0F) {
                GunStage.this.result(false, "Friends have shot each other: " + GunStage.this.friendly);
            }
            if (!this.pvp) {
                GunStage.this.result(!GunStage.this.server.isPvpAllowed(), "With pvp=false they can fight as well, and the setting stays as it is");
                GunStage.this.server.setPvpAllowed(true);
            }
            return "done";
        }
    }

    private final class Horde extends Scene {
        private final List<Mob> horde = new ArrayList<>();
        private List<NemesisPlayer> all;

        private Horde() {
            super("three with guns against twelve zombies", 120);
        }

        @Override
        void begin() {
            for (int i = 0; i < 3; i++) {
                GunStage.this.summon(0, i * 3 - 3);
            }
            GunStage.this.hand(Group.ALL);
            GunStage.this.squads.command(Group.ALL, Order.of(Duty.SURVIVE));
            this.all = List.copyOf(GunStage.this.rivals.bodies());
            for (int i = 0; i < 12; i++) {
                double angle = i * Math.PI / 6.0;
                Mob zombie = GunStage.this.spawn(EntityType.HUSK, Math.cos(angle) * 22.0, Math.sin(angle) * 22.0);
                zombie.setTarget(this.all.get(i % 3));
                this.horde.add(zombie);
            }
        }

        @Override
        String look() {
            long left = this.horde.stream().filter(LivingEntity::isAlive).count();
            long alive = this.all.stream().filter(LivingEntity::isAlive).count();
            if (left > 0 && alive > 0) {
                return null;
            }
            int shots = this.all.stream().mapToInt(body -> body.hands().shots()).sum();
            note("%s: %d of 3 alive, %d husks left after %.1f s, %d shots, causes %s", this.name, alive, left, this.clock / 20.0, shots, GunStage.this.causes);
            GunStage.this.result(left == 0 && GunStage.this.friendly == 0.0F && shots > 0, "Three with guns beat a horde together, " + alive + " of them survived");
            return "done";
        }
    }

    private int swords;
    private int guns;

    private final class SwordAgainstGun extends Scene {
        private NemesisPlayer sword;
        private NemesisPlayer gun;

        private SwordAgainstGun() {
            super("sword, shield and bow against a gun", 120);
        }

        @Override
        void begin() {
            this.sword = GunStage.this.summon(-14, 0);
            this.gun = GunStage.this.summon(14, 0);
            GunStage.this.squads.split(2);
            GunStage.this.squads.equip(Group.of(GunStage.this.squads.all().get(0)), GearChoice.of(Loadout.IRON));
            GunStage.this.hand(Group.of(GunStage.this.squads.all().get(1)));
            GunStage.this.squads.command(Group.ALL, Order.of(Duty.BATTLE));
        }

        @Override
        String look() {
            if (this.sword.isAlive() && this.gun.isAlive()) {
                return null;
            }
            note("%s (%s): %s wins after %.1f s, health %.0f, %d shots", this.name, Firearms.get().name(this.gun.getInventory().getItem(0)), this.gun.isAlive() ? "gun" : "sword",
                    this.clock / 20.0, Math.max(this.gun.getHealth(), this.sword.getHealth()), this.gun.hands().shots());
            GunStage.this.guns += this.gun.isAlive() ? 1 : 0;
            GunStage.this.swords += this.sword.isAlive() ? 1 : 0;
            return "done";
        }
    }

    private final class Summary extends Scene {
        private Summary() {
            super("summary", 5);
        }

        @Override
        void begin() {
        }

        @Override
        String look() {
            GunStage t = GunStage.this;
            t.result(t.targetsDown >= t.targets - 1, "He can use " + t.targetsDown + " of " + t.targets + " different guns");
            t.result(t.decided == t.battles, t.decided + " of " + t.battles + " gun battles were decided, " + t.battleShots + " shots, " + t.battleHits + " hits");
            t.result(t.battleHits > t.battleShots / 12 && t.battleHits > 20, "They hit something");
            t.result(t.allReloads > 0, "They reload, " + t.allReloads + " times in all scenes");
            note("Sword against gun: %d to %d", t.swords, t.guns);
            return "done";
        }
    }
}
