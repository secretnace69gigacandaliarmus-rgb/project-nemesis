package com.projectnemesis.guntest;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.hunt.Hunter;
import com.projectnemesis.squad.Duty;
import com.projectnemesis.squad.GearChoice;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Loadout;
import com.projectnemesis.squad.Order;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.fml.ModList;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Lets them survive whatever other mods do to them. The commands of those mods start it. */
final class SurvivalStage extends Stage {
    private final Map<String, Float> suffered = new TreeMap<>();
    private final Map<Hunter.Activity, Integer> times = new EnumMap<>(Hunter.Activity.class);
    private final List<String> deaths = new ArrayList<>();
    private int kills;

    SurvivalStage() {
        super("survivaltest.txt");
        MinecraftForge.EVENT_BUS.addListener(this::onDamage);
        MinecraftForge.EVENT_BUS.addListener(this::onDeath);
    }

    private void onDamage(LivingDamageEvent event) {
        if (this.scene != null && event.getEntity() instanceof NemesisPlayer && event.getAmount() > 0.0F) {
            this.suffered.merge(event.getSource().getMsgId(), event.getAmount(), Float::sum);
        }
    }

    private void onDeath(LivingDeathEvent event) {
        if (this.scene == null) {
            return;
        }
        if (event.getEntity() instanceof NemesisPlayer body) {
            this.deaths.add(body.getGameProfile().getName() + " by " + event.getSource().getMsgId() + " after " + this.scene.clock / 20 + " s while " + body.nemesisBrain().hunter().activity());
        } else if (event.getSource().getEntity() instanceof NemesisPlayer) {
            this.kills++;
        }
    }

    @Override
    void watch() {
        for (NemesisPlayer body : this.rivals.bodies()) {
            this.times.merge(body.nemesisBrain().hunter().activity(), 1, Integer::sum);
        }
        if (this.scene.clock % 100 == 0) {
            LOGGER.info("{} s: {}", this.scene.clock / 20, this.everybody());
        }
    }

    @Override
    void clear() {
        super.clear();
        this.suffered.clear();
        this.times.clear();
        this.deaths.clear();
        this.kills = 0;
    }

    @Override
    String everybody() {
        return this.rivals.bodies().stream().map(body -> body.getGameProfile().getName() + " " + body.nemesisBrain().hunter().activity() + " health " + Math.round(body.getHealth())
                + " at " + body.blockPosition().toShortString() + (body.isAlive() ? "" : " dead")).toList().toString();
    }

    @Override
    void script() {
        this.server.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, this.server);
        this.server.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false, this.server);
        this.level.setDayTime(1000);
        String wanted = System.getProperty("nemesis.disasters", "");
        for (String entry : wanted.split(";")) {
            // people|seconds|start|command, and if needed |gear|order
            String[] parts = entry.trim().split("\\|");
            if (parts.length >= 4) {
                Loadout gear = parts.length > 4 ? Loadout.valueOf(parts[4].trim()) : Loadout.OWN;
                Duty duty = parts.length > 5 ? Duty.valueOf(parts[5].trim()) : Duty.SURVIVE;
                this.scenes.add(() -> new Disaster(Integer.parseInt(parts[0].trim()), Integer.parseInt(parts[1].trim()), Integer.parseInt(parts[2].trim()), parts[3].trim(), gear, duty));
            }
        }
        this.scenes.add(() -> new Scene("summary", 5) {
            @Override
            void begin() {
            }

            @Override
            String look() {
                SurvivalStage.this.result(true, "All scenes were played with " + ModList.get().getMods().stream().map(info -> info.getModId()).toList());
                return "done";
            }
        });
    }

    private final class Disaster extends Scene {
        private final int people;
        private final String command;
        private final Loadout gear;
        private final Duty duty;
        private final Vec3 middle;
        private List<NemesisPlayer> all;
        private int startedAt = -1;
        private boolean started;

        private Disaster(int people, int seconds, int start, String command, Loadout gear, Duty duty) {
            super(people + " with " + gear + " " + duty + " against: " + command, seconds + 5);
            this.people = people;
            this.command = command;
            this.gear = gear;
            this.duty = duty;
            // Every scene has land of its own, the last one may have been destroyed
            BlockPos spawn = SurvivalStage.this.level.getSharedSpawnPos();
            this.middle = SurvivalStage.this.ground(spawn.getX() + start, spawn.getZ());
        }

        @Override
        void begin() {
            this.load(true);
            for (int i = 0; i < this.people; i++) {
                SurvivalStage.this.summon(this.middle.x + i * 3 - 3, this.middle.z);
            }
            this.all = List.copyOf(SurvivalStage.this.rivals.bodies());
            SurvivalStage.this.squads.equip(Group.ALL, GearChoice.of(this.gear));
            SurvivalStage.this.squads.command(Group.ALL, Order.of(this.duty));
        }

        /** Like a real player who watches. They themselves only keep a little land loaded. */
        private void load(boolean on) {
            for (int x = -10; x <= 10; x++) {
                for (int z = -10; z <= 10; z++) {
                    SurvivalStage.this.level.setChunkForced((BlockPos.containing(this.middle).getX() >> 4) + x, (BlockPos.containing(this.middle).getZ() >> 4) + z, on);
                }
            }
        }

        private boolean loaded() {
            for (int i = 0; i < 16; i++) {
                double angle = Math.PI * i / 8.0;
                if (!SurvivalStage.this.level.isPositionEntityTicking(BlockPos.containing(this.middle.add(Math.cos(angle) * 140.0, 0.0, Math.sin(angle) * 140.0)))) {
                    return false;
                }
            }
            return true;
        }

        @Override
        String look() {
            if (this.startedAt < 0) {
                if (this.clock < 80 || !this.loaded() && this.clock < 1500) {
                    return null;
                }
                this.startedAt = this.clock;
                // The time until here does not count
                this.clock = 80;
                SurvivalStage.this.times.clear();
                CommandSourceStack source = this.all.get(0).createCommandSourceStack().withPermission(4);
                for (String line : this.command.split(" & ")) {
                    int answer = SurvivalStage.this.server.getCommands().performPrefixedCommand(source, line);
                    this.started = answer > 0;
                    LOGGER.info("{} -> {}", line, answer);
                }
            }
            long alive = this.all.stream().filter(LivingEntity::isAlive).count();
            if (!this.started) {
                note("%s: the command did not work", this.name);
                this.load(false);
                return "done";
            }
            if (alive > 0 && this.clock < this.limit - 100) {
                return null;
            }
            this.load(false);
            int total = Math.max(1, SurvivalStage.this.times.values().stream().mapToInt(Integer::intValue).sum());
            Map<String, String> shares = new TreeMap<>();
            SurvivalStage.this.times.forEach((activity, ticks) -> shares.put(activity.name(), ticks * 100 / total + "%"));
            note("%s: %d of %d alive after %d s, damage taken %s, %d kills, deaths %s, did %s", this.name, alive, this.people, this.clock / 20, SurvivalStage.this.suffered,
                    SurvivalStage.this.kills, SurvivalStage.this.deaths, shares);
            SurvivalStage.this.result(true, this.name + ": " + alive + " of " + this.people + " alive");
            return "done";
        }
    }
}
