package com.projectnemesis.squad;

import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.memory.Skill;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.hunt.Hunter;
import com.projectnemesis.kit.GearKit;
import com.projectnemesis.kit.Kits;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;

import java.util.Comparator;
import java.util.List;

/** Puts together what the screen of the commander tool shows to somebody. */
public final class Overview {
    private static final int MOST_MOBS = 14;
    private static final double SEES_MOBS = 64.0;

    private Overview() {
    }

    public static CompoundTag write(ServerPlayer viewer) {
        Squads squads = Squads.get(viewer.server);
        Rivals rivals = squads.rivals();
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("Paused", squads.paused());
        tag.putInt("Most", NemesisConfig.MOST_AT_ONCE.get());
        tag.put("Everybody", group(squads.standing(), squads.gear()));
        ListTag kits = new ListTag();
        for (GearKit kit : Kits.get().all()) {
            CompoundTag entry = new CompoundTag();
            entry.putString("Name", kit.name());
            entry.put("Icon", icon(kit.icon()));
            entry.putInt("Things", kit.items().size());
            kits.add(entry);
        }
        tag.put("Kits", kits);

        ListTag nemesis = new ListTag();
        rivals.all().forEach(rival -> nemesis.add(nemesis(rival, squads, viewer)));
        tag.put("Nemesis", nemesis);
        ListTag teams = new ListTag();
        squads.all().forEach(squad -> teams.add(team(squad)));
        tag.put("Teams", teams);
        ListTag players = new ListTag();
        for (ServerPlayer player : viewer.server.getPlayerList().getPlayers()) {
            if (!(player instanceof NemesisPlayer)) {
                CompoundTag entry = new CompoundTag();
                entry.putUUID("Id", player.getUUID());
                entry.putString("Name", player.getGameProfile().getName());
                Squad squad = squads.ofPlayer(player.getUUID());
                entry.putInt("Team", squad == null ? 0 : squad.id());
                players.add(entry);
            }
        }
        tag.put("Players", players);
        ListTag treasures = new ListTag();
        for (Treasure treasure : squads.treasures().all()) {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("Id", treasure.id());
            entry.putString("Name", text(treasure.name()));
            entry.putString("Place", treasure.home().pos().toShortString());
            entry.putString("State", treasure.state().name());
            entry.putInt("Team", treasure.squad());
            treasures.add(entry);
        }
        tag.put("Treasures", treasures);
        tag.put("Mobs", mobs(viewer));
        if (squads.match() != null) {
            tag.put("Match", squads.match().rules().save());
        }
        return tag;
    }

    public static String text(Component component) {
        return Component.Serializer.toJson(component);
    }

    /** Only what it looks like. A whole shulker box would be too much twice per second. */
    private static CompoundTag icon(ItemStack stack) {
        CompoundTag tag = stack.save(new CompoundTag());
        return tag.toString().length() < 300 ? tag : new ItemStack(stack.getItem()).save(new CompoundTag());
    }

    private static CompoundTag group(Order order, GearChoice gear) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Duty", order.duty().name());
        if (order.target() != null) {
            tag.putUUID("Target", order.target());
        }
        tag.putString("Order", text(order.describe()));
        tag.putString("Loadout", gear.loadout().name());
        tag.putString("Kit", gear.kit());
        return tag;
    }

    private static CompoundTag team(Squad squad) {
        CompoundTag tag = group(squad.order(), squad.gear());
        tag.putInt("Id", squad.id());
        tag.putString("OwnName", squad.ownName());
        tag.putString("Name", text(squad.plainName()));
        tag.putString("Color", squad.color().getName());
        GlobalPos base = squad.base();
        tag.putString("Base", base == null ? "" : base.pos().toShortString());
        ListTag players = new ListTag();
        squad.players().forEach((id, name) -> {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("Id", id);
            entry.putString("Name", name);
            players.add(entry);
        });
        tag.put("Players", players);
        return tag;
    }

    private static CompoundTag nemesis(Rival rival, Squads squads, ServerPlayer viewer) {
        CompoundTag tag = group(squads.orderOf(rival), squads.gearOf(rival));
        tag.putBoolean("OwnGear", rival.choice() != null);
        tag.putUUID("Id", rival.id());
        tag.putString("Name", text(Rivals.displayName(rival)));
        tag.putInt("Team", rival.squad());
        tag.putBoolean("OwnOrder", rival.order() != null);
        tag.putBoolean("Awake", squads.awake(rival));
        tag.putInt("Level", Skill.level(rival.learning(viewer.server).knowledge().experience));
        tag.putInt("Kills", rival.kills());
        tag.putInt("Deaths", rival.deaths());
        tag.putString("Character", rival.personality().name());
        tag.put("Physique", rival.physique().save());
        NemesisPlayer body = squads.rivals().body(rival);
        if (body == null) {
            tag.putString("Activity", rival.state() == Rival.State.AWAY ? "DEAD" : "GONE");
            return tag;
        }
        Hunter.Activity activity = body.nemesisBrain().hunter().activity();
        tag.putString("Activity", !squads.awake(rival) ? Hunter.Activity.OFF.name() : activity.name());
        tag.putFloat("Health", body.getHealth());
        tag.putFloat("MaxHealth", body.getMaxHealth());
        tag.putInt("Food", body.getFoodData().getFoodLevel());
        tag.putInt("Armor", body.getArmorValue());
        tag.putString("Place", body.blockPosition().toShortString());
        tag.putString("World", body.level().dimension().location().toString());
        ListTag worn = new ListTag();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            worn.add(icon(body.getItemBySlot(slot)));
        }
        tag.put("Worn", worn);
        tag.putInt("Distance", body.level() == viewer.level() ? Math.round(body.distanceTo(viewer)) : -1);
        LivingEntity target = body.nemesisBrain().isFighting() ? body.nemesisBrain().target() : body.nemesisBrain().prey();
        if (target != null && squads.awake(rival)) {
            tag.putString("Against", text(target.getName()));
        }
        return tag;
    }

    /** What is around, so somebody in spectator mode can choose a target without touching it. The strongest come first. */
    private static ListTag mobs(ServerPlayer viewer) {
        List<Mob> found = viewer.level().getEntitiesOfClass(Mob.class, viewer.getBoundingBox().inflate(SEES_MOBS), LivingEntity::isAlive);
        ListTag list = new ListTag();
        found.stream().sorted(Comparator.comparingDouble((Mob mob) -> -mob.getMaxHealth()).thenComparingDouble(mob -> mob.distanceToSqr(viewer)))
                .limit(MOST_MOBS).forEach(mob -> {
                    CompoundTag entry = new CompoundTag();
                    entry.putUUID("Id", mob.getUUID());
                    entry.putString("Name", text(mob.getName()));
                    entry.putInt("Distance", Math.round(mob.distanceTo(viewer)));
                    entry.putInt("Health", Math.round(mob.getHealth()));
                    list.add(entry);
                });
        return list;
    }
}
