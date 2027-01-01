package com.projectnemesis.commands;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.BrainReport;
import com.projectnemesis.brain.Learning;
import com.projectnemesis.brain.memory.MobProfile;
import com.projectnemesis.brain.memory.PlayerProfile;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.customization.CommanderItem;
import com.projectnemesis.hunt.Hunter;
import com.projectnemesis.kit.GearKit;
import com.projectnemesis.kit.Kits;
import com.projectnemesis.networking.CommanderPacket;
import com.projectnemesis.networking.DirectorPacket;
import com.projectnemesis.networking.ModNetwork;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import com.projectnemesis.rival.StarterGear;
import com.projectnemesis.squad.Duty;
import com.projectnemesis.squad.GearChoice;
import com.projectnemesis.squad.Group;
import com.projectnemesis.squad.Loadout;
import com.projectnemesis.squad.Match;
import com.projectnemesis.squad.Order;
import com.projectnemesis.squad.Squad;
import com.projectnemesis.squad.Squads;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import javax.annotation.Nullable;
import java.util.Comparator;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * {@code /nemesis}, for operators. Everything can be written with the name of a Nemesis at the end, without it the first
 * one is meant.
 */
public final class NemesisCommand {
    private static final String NAME = "nemesis";
    private static final int OPERATOR = 2;

    private static final SuggestionProvider<CommandSourceStack> NAMES = (context, builder) -> SharedSuggestionProvider.suggest(
            Rivals.get(context.getSource().getServer()).all().stream().map(rival -> StringArgumentType.escapeIfRequired(rival.name())), builder);

    private interface Action {
        int run(CommandSourceStack source, Rival rival);
    }

    private NemesisCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("nemesis").requires(source -> source.hasPermission(OPERATOR));
        root.then(Commands.literal("summon").executes(NemesisCommand::summon));
        root.then(about("status", NemesisCommand::status));
        root.then(about("brain", NemesisCommand::brain));
        root.then(about("memory", NemesisCommand::memory));
        root.then(about("profile", NemesisCommand::profiles));
        root.then(about("tactics", NemesisCommand::tactics));
        root.then(about("evolution", NemesisCommand::evolution));
        root.then(about("dismiss", (source, rival) -> {
            Rivals.get(source.getServer()).dismiss(rival);
            return tell(source, line("dismissed", Rivals.displayName(rival)));
        }));
        root.then(about("forget", (source, rival) -> {
            Rivals.get(source.getServer()).forget(rival);
            return tell(source, line("forgotten", Rivals.displayName(rival)));
        }));
        root.then(about("dream", NemesisCommand::dream));
        root.then(Commands.literal("hunt").then(Commands.argument("target", EntityArgument.entity())
                .executes(context -> hunt(context, first(context)))
                .then(Commands.argument(NAME, StringArgumentType.string()).suggests(NAMES).executes(context -> hunt(context, named(context))))));
        root.then(Commands.literal("reload").executes(context -> {
            Rivals.get(context.getSource().getServer()).saveMemories(false);
            return tell(context.getSource(), line("reloaded", NemesisConfig.DIFFICULTY.get().name().toLowerCase(Locale.ROOT)));
        }));
        root.then(Commands.literal("menu").executes(context -> {
            ServerPlayer player = context.getSource().getPlayerOrException();
            ModNetwork.sendToPlayer(player, CommanderPacket.open(player, CommanderItem.groupOf(player)));
            return 1;
        }));
        root.then(Commands.literal("director").executes(context -> {
            new DirectorPacket(DirectorPacket.Action.TOGGLE, new CompoundTag()).carryOut(context.getSource().getPlayerOrException());
            return 1;
        }));
        root.then(wake("off", false));
        root.then(wake("on", true));
        root.then(orders());
        root.then(teams());
        root.then(games());
        root.then(kits());
        dispatcher.register(root);
    }

    // ------------------------------------------------------------------ Teams, orders and games

    private static final String WHO = "who";
    private static final String ALL = "all";
    private static final SimpleCommandExceptionType NOBODY = new SimpleCommandExceptionType(Component.translatable("message.projectnemesis.nobody"));
    private static final SimpleCommandExceptionType NO_TEAM = new SimpleCommandExceptionType(Component.translatable("command.projectnemesis.no_team"));

    /** Everybody, a team or a single one. */
    private static final SuggestionProvider<CommandSourceStack> GROUPS = (context, builder) -> {
        Squads squads = Squads.get(context.getSource().getServer());
        return SharedSuggestionProvider.suggest(Stream.concat(Stream.of(ALL), Stream.concat(squads.all().stream().map(NemesisCommand::word),
                squads.rivals().all().stream().map(rival -> StringArgumentType.escapeIfRequired(rival.name())))), builder);
    };
    private static final SuggestionProvider<CommandSourceStack> TEAMS = (context, builder) -> SharedSuggestionProvider.suggest(
            Squads.get(context.getSource().getServer()).all().stream().map(NemesisCommand::word), builder);

    /** The server does not know the language of a player, so a team without a name of its own is called by the English name of its color. */
    private static String word(Squad squad) {
        return StringArgumentType.escapeIfRequired(squad.ownName().isEmpty() ? squad.color().getName() : squad.ownName());
    }

    private static Group group(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        String name = StringArgumentType.getString(context, WHO);
        Squads squads = Squads.get(context.getSource().getServer());
        if (name.equalsIgnoreCase(ALL)) {
            return Group.ALL;
        }
        Squad squad = squads.byName(name);
        if (squad != null) {
            return Group.of(squad);
        }
        Rival rival = squads.rivals().byName(name);
        if (rival == null) {
            throw NOBODY.create();
        }
        return Group.of(rival);
    }

    private static Squad team(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        Squad squad = Squads.get(context.getSource().getServer()).byName(StringArgumentType.getString(context, "team"));
        if (squad == null) {
            throw NO_TEAM.create();
        }
        return squad;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> wake(String word, boolean awake) {
        return Commands.literal(word).executes(context -> wake(context.getSource(), Group.ALL, awake))
                .then(Commands.argument(WHO, StringArgumentType.string()).suggests(GROUPS).executes(context -> wake(context.getSource(), group(context), awake)));
    }

    private static int wake(CommandSourceStack source, Group group, boolean awake) {
        Squads squads = Squads.get(source.getServer());
        squads.wake(group, awake);
        return tell(source, line(awake ? "on" : "off", CommanderItem.name(squads, group)));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> orders() {
        var who = Commands.argument(WHO, StringArgumentType.string()).suggests(GROUPS);
        for (Duty duty : Duty.values()) {
            var word = Commands.literal(duty.name().toLowerCase(Locale.ROOT));
            if (duty != Duty.ATTACK) {
                word.executes(context -> order(context, duty, null));
            }
            if (duty == Duty.HUNT || duty == Duty.ATTACK || duty == Duty.GUARD) {
                word.then(Commands.argument("target", EntityArgument.entity()).executes(context -> order(context, duty, EntityArgument.getEntity(context, "target"))));
            }
            who.then(word);
        }
        return Commands.literal("order").then(who);
    }

    private static int order(CommandContext<CommandSourceStack> context, Duty duty, @Nullable Entity target) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        Group group = group(context);
        if (target == null && duty == Duty.GUARD) {
            target = source.getPlayerOrException();
        }
        if (target != null && !(target instanceof LivingEntity)) {
            throw NOBODY.create();
        }
        Order order = target == null ? Order.of(duty) : Order.about(duty, target);
        Squads squads = Squads.get(source.getServer());
        squads.command(group, order);
        return tell(source, Component.translatable("message.projectnemesis.ordered", CommanderItem.name(squads, group), order.describe()));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> teams() {
        var root = Commands.literal("team");
        root.then(Commands.literal("list").executes(context -> {
            Squads squads = Squads.get(context.getSource().getServer());
            if (squads.all().isEmpty()) {
                return tell(context.getSource(), line("team.none"));
            }
            squads.all().forEach(squad -> tell(context.getSource(), line("team.line", squad.displayName(),
                    squads.rivals().all().stream().filter(rival -> rival.squad() == squad.id()).count(), squad.players().size(), squad.order().describe())));
            return squads.all().size();
        }));
        root.then(Commands.literal("new").executes(context -> {
            Squad squad = Squads.get(context.getSource().getServer()).create();
            return squad == null ? 0 : tell(context.getSource(), line("team.new", squad.displayName()));
        }));
        root.then(Commands.literal("split").then(Commands.argument("teams", IntegerArgumentType.integer(2, Squad.COLORS.size())).executes(context -> {
            int count = Squads.get(context.getSource().getServer()).split(IntegerArgumentType.getInteger(context, "teams")).size();
            return tell(context.getSource(), line("team.split", count));
        })));
        root.then(Commands.literal("remove").then(Commands.argument("team", StringArgumentType.string()).suggests(TEAMS).executes(context -> {
            Squad squad = team(context);
            Component name = squad.displayName();
            Squads.get(context.getSource().getServer()).remove(squad);
            return tell(context.getSource(), line("team.removed", name));
        })));
        root.then(Commands.literal("base").then(Commands.argument("team", StringArgumentType.string()).suggests(TEAMS).executes(context -> {
            Squad squad = team(context);
            BlockPos pos = BlockPos.containing(context.getSource().getPosition());
            Squads.get(context.getSource().getServer()).base(squad, GlobalPos.of(context.getSource().getLevel().dimension(), pos));
            return tell(context.getSource(), line("team.base", squad.displayName(), pos.toShortString()));
        })));
        root.then(Commands.literal("join").then(Commands.argument("team", StringArgumentType.string()).suggests(TEAMS)
                .then(Commands.argument("members", EntityArgument.players()).executes(context -> join(context, team(context))))));
        root.then(Commands.literal("leave").then(Commands.argument("members", EntityArgument.players()).executes(context -> join(context, null))));
        return root;
    }

    /** Nemesis are players as well, so both can be chosen the same way. */
    private static int join(CommandContext<CommandSourceStack> context, @Nullable Squad squad) throws CommandSyntaxException {
        Squads squads = Squads.get(context.getSource().getServer());
        for (ServerPlayer player : EntityArgument.getPlayers(context, "members")) {
            if (player instanceof NemesisPlayer nemesis) {
                squads.join(nemesis.rival(), squad);
            } else {
                squads.join(player, squad);
            }
            tell(context.getSource(), squad == null ? line("team.left", player.getDisplayName()) : line("team.joined", player.getDisplayName(), squad.displayName()));
        }
        return 1;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> games() {
        var start = Commands.literal("start");
        for (Match.Mode mode : Match.Mode.values()) {
            start.then(Commands.literal(mode.name().toLowerCase(Locale.ROOT)).executes(context -> play(context, mode, 10))
                    .then(Commands.argument("minutes", IntegerArgumentType.integer(0, 600))
                            .executes(context -> play(context, mode, IntegerArgumentType.getInteger(context, "minutes")))));
        }
        return Commands.literal("game").then(start).then(Commands.literal("stop").executes(context -> {
            Squads.get(context.getSource().getServer()).stopMatch();
            return tell(context.getSource(), line("game.stopped"));
        }));
    }

    private static int play(CommandContext<CommandSourceStack> context, Match.Mode mode, int minutes) {
        int goal = mode == Match.Mode.TREASURE ? 3 : mode == Match.Mode.SURVIVAL ? 0 : 10;
        Component problem = Match.start(Squads.get(context.getSource().getServer()), new Match.Rules(mode, minutes, goal, mode != Match.Mode.SURVIVAL, Group.ALL, "", false),
                context.getSource().getPlayer());
        if (problem != null) {
            context.getSource().sendFailure(problem);
            return 0;
        }
        return tell(context.getSource(), line("game.started", Component.translatable(mode.key())));
    }

    // ------------------------------------------------------------------ Starter kits

    private static final String KIT = "kit";
    private static final SimpleCommandExceptionType NO_KIT = new SimpleCommandExceptionType(Component.translatable("message.projectnemesis.kit.none"));
    private static final SuggestionProvider<CommandSourceStack> KITS = (context, builder) -> SharedSuggestionProvider.suggest(
            Kits.get().all().stream().map(kit -> StringArgumentType.escapeIfRequired(kit.name())), builder);

    private static LiteralArgumentBuilder<CommandSourceStack> kits() {
        var root = Commands.literal(KIT);
        root.then(Commands.literal("list").executes(context -> {
            Kits.get().all().forEach(kit -> tell(context.getSource(), line("kit.line", kit.name(), kit.items().size())));
            return Kits.get().all().size();
        }));
        root.then(Commands.literal("save").then(Commands.argument(KIT, StringArgumentType.string()).suggests(KITS).executes(context -> {
            GearKit kit = new GearKit(GearKit.clean(StringArgumentType.getString(context, KIT)), StarterGear.capture(context.getSource().getPlayerOrException().getInventory()));
            if (!Kits.get().put(kit)) {
                context.getSource().sendFailure(Component.translatable("message.projectnemesis.kit.too_many", Kits.MOST));
                return 0;
            }
            Squads.get(context.getSource().getServer()).kitChanged(kit.name(), kit);
            return tell(context.getSource(), Component.translatable("message.projectnemesis.kit.saved", kit.name()));
        })));
        root.then(Commands.literal("delete").then(Commands.argument(KIT, StringArgumentType.string()).suggests(KITS).executes(context -> {
            GearKit kit = kit(context);
            Kits.get().remove(kit.name());
            return tell(context.getSource(), line("kit.deleted", kit.name()));
        })));
        root.then(Commands.literal("give").then(Commands.argument(WHO, StringArgumentType.string()).suggests(GROUPS)
                .then(Commands.argument(KIT, StringArgumentType.string()).suggests(KITS).executes(context -> {
                    Squads squads = Squads.get(context.getSource().getServer());
                    Group group = group(context);
                    GearKit kit = kit(context);
                    squads.equip(group, GearChoice.of(kit));
                    return tell(context.getSource(), line("kit.given", CommanderItem.name(squads, group), kit.name()));
                }))));
        root.then(Commands.literal("gear").then(Commands.argument(WHO, StringArgumentType.string()).suggests(GROUPS).then(fixedGear())));
        return root;
    }

    /** The choices that are no kits: iron, the same as the player, a random kit and so on. */
    private static RequiredArgumentBuilder<CommandSourceStack, String> fixedGear() {
        return Commands.argument("gear", StringArgumentType.word()).suggests((context, builder) -> SharedSuggestionProvider.suggest(
                Stream.of(Loadout.values()).filter(loadout -> loadout != Loadout.KIT).map(loadout -> loadout.name().toLowerCase(Locale.ROOT)), builder)).executes(context -> {
                    Loadout loadout = Loadout.byName(StringArgumentType.getString(context, "gear"));
                    Squads squads = Squads.get(context.getSource().getServer());
                    Group group = group(context);
                    GearChoice choice = loadout == Loadout.LIKE_ME ? new GearChoice(loadout, "", StarterGear.like(context.getSource().getPlayerOrException())) : GearChoice.of(loadout);
                    squads.equip(group, choice);
                    return tell(context.getSource(), line("kit.given", CommanderItem.name(squads, group), choice.describe()));
                });
    }

    private static GearKit kit(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        GearKit kit = Kits.get().byName(StringArgumentType.getString(context, KIT));
        if (kit == null) {
            throw NO_KIT.create();
        }
        return kit;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> about(String word, Action action) {
        return Commands.literal(word)
                .executes(context -> run(context.getSource(), first(context), action))
                .then(Commands.argument(NAME, StringArgumentType.string()).suggests(NAMES)
                        .executes(context -> run(context.getSource(), named(context), action)));
    }

    private static int run(CommandSourceStack source, Rival rival, Action action) {
        if (rival == null) {
            source.sendFailure(Component.translatable("message.projectnemesis.nobody"));
            return 0;
        }
        return action.run(source, rival);
    }

    private static Rival first(CommandContext<CommandSourceStack> context) {
        return Rivals.get(context.getSource().getServer()).all().stream()
                .min(Comparator.comparing((Rival rival) -> rival.state().ordinal())).orElse(null);
    }

    private static Rival named(CommandContext<CommandSourceStack> context) {
        return Rivals.get(context.getSource().getServer()).byName(StringArgumentType.getString(context, NAME));
    }

    private static MutableComponent line(String key, Object... args) {
        return Component.translatable("command.projectnemesis." + key, args);
    }

    private static int tell(CommandSourceStack source, Component text) {
        source.sendSuccess(() -> text, false);
        return 1;
    }

    private static int percent(float share) {
        return Math.round(share * 100.0F);
    }

    // ------------------------------------------------------------------ Coming and going

    private static int summon(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        NemesisPlayer body = Rivals.get(source.getServer()).summon(source.getLevel(), source.getPosition(), source.getPlayer());
        if (body == null) {
            source.sendFailure(Component.translatable("message.projectnemesis.too_many"));
            return 0;
        }
        return tell(source, line("summoned", body.getDisplayName()));
    }

    private static int hunt(CommandContext<CommandSourceStack> context, Rival rival) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        if (rival == null || !(EntityArgument.getEntity(context, "target") instanceof LivingEntity target) || target.getUUID().equals(rival.id())) {
            source.sendFailure(Component.translatable("message.projectnemesis.nobody"));
            return 0;
        }
        rival.hunt(target);
        Squads.get(source.getServer()).changed();
        return tell(source, Component.translatable("message.projectnemesis.set_on", Rivals.displayName(rival), target.getDisplayName()));
    }

    // ------------------------------------------------------------------ Looking into his head

    private static int status(CommandSourceStack source, Rival rival) {
        CompoundTag report = BrainReport.write(rival, source.getServer());
        tell(source, line("status", Rivals.displayName(rival), Component.translatable("activity.projectnemesis." + report.getString("Activity").toLowerCase(Locale.ROOT)))
                .withStyle(ChatFormatting.GOLD));
        NemesisPlayer body = Rivals.get(source.getServer()).body(rival);
        if (body != null) {
            tell(source, line("status.body", Math.round(body.getHealth()), body.getFoodData().getFoodLevel(), body.blockPosition().toShortString(),
                    body.level().dimension().location().toString()));
            LivingEntity prey = body.nemesisBrain().prey();
            if (prey != null && prey.level() == body.level()) {
                tell(source, line("status.prey", prey.getDisplayName(), Math.round(prey.distanceTo(body)), Hunter.heading(body.position(), prey.position())));
            } else if (prey != null) {
                tell(source, line("status.prey_elsewhere", prey.getDisplayName(), prey.level().dimension().location().toString()));
            }
        }
        return 1;
    }

    private static int brain(CommandSourceStack source, Rival rival) {
        CompoundTag report = BrainReport.write(rival, source.getServer());
        tell(source, line("brain", Rivals.displayName(rival), report.getInt("Instinct") + report.getInt("Learned"), report.getInt("Learned")).withStyle(ChatFormatting.GOLD));
        tell(source, line("brain.numbers", report.getInt("Fights"), report.getInt("Wins"), report.getInt("Losses"), report.getLong("Dreams")));
        if (report.contains("Dream")) {
            CompoundTag dream = report.getCompound("Dream");
            tell(source, line("brain.dream", BrainReport.opponentName(dream.getString("About")), dream.getInt("Fights"), percent(dream.getFloat("Before")), percent(dream.getFloat("Now"))));
        }
        return 1;
    }

    private static int memory(CommandSourceStack source, Rival rival) {
        CompoundTag report = BrainReport.write(rival, source.getServer());
        tell(source, line("memory", Rivals.displayName(rival)).withStyle(ChatFormatting.GOLD));
        for (Tag entry : report.getList("Players", Tag.TAG_COMPOUND)) {
            CompoundTag p = (CompoundTag) entry;
            tell(source, line("memory.opponent", p.getString("Name"), p.getInt("Fights"), p.getInt("Wins"), p.getInt("Losses"), chance(p)));
        }
        for (Tag entry : report.getList("Mobs", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) entry;
            tell(source, line("memory.opponent", BrainReport.opponentName(m.getString("Key")), m.getInt("Fights"), m.getInt("Wins"), m.getInt("Losses"), chance(m)));
        }
        for (Tag entry : report.getList("Diary", Tag.TAG_COMPOUND)) {
            tell(source, BrainReport.diaryLine((CompoundTag) entry).withStyle(ChatFormatting.GRAY));
        }
        return 1;
    }

    private static Component chance(CompoundTag profile) {
        return profile.getInt("Dreams") == 0 ? line("chance.unknown")
                : line("chance", percent(profile.getFloat("ChanceAtFirst")), percent(profile.getFloat("Chance")), profile.getInt("Dreams"));
    }

    private static int profiles(CommandSourceStack source, Rival rival) {
        CompoundTag report = BrainReport.write(rival, source.getServer());
        ListTag players = report.getList("Players", Tag.TAG_COMPOUND);
        if (players.isEmpty()) {
            return tell(source, line("profile.empty", Rivals.displayName(rival)));
        }
        for (Tag entry : players) {
            CompoundTag p = (CompoundTag) entry;
            tell(source, line("profile", p.getString("Name"), percent(p.getFloat("Understanding"))).withStyle(ChatFormatting.GOLD));
            for (Tag habit : p.getList("Habits", Tag.TAG_COMPOUND)) {
                tell(source, BrainReport.habitLine((CompoundTag) habit));
            }
        }
        return 1;
    }

    private static int tactics(CommandSourceStack source, Rival rival) {
        CompoundTag report = BrainReport.write(rival, source.getServer());
        tell(source, line("tactics", Rivals.displayName(rival), Component.translatable("personality.projectnemesis." + rival.personality().name().toLowerCase(Locale.ROOT)))
                .withStyle(ChatFormatting.GOLD));
        if (report.contains("Approach")) {
            tell(source, line("tactics.now", approach(report.getString("Approach"))));
        }
        for (Tag entry : report.getList("Players", Tag.TAG_COMPOUND)) {
            CompoundTag p = (CompoundTag) entry;
            for (Tag a : p.getList("Approaches", Tag.TAG_COMPOUND)) {
                CompoundTag tried = (CompoundTag) a;
                tell(source, line("tactics.tried", p.getString("Name"), approach(tried.getString("Key")),
                        String.format(Locale.ROOT, "%+.2f", tried.getFloat("Value")), String.format(Locale.ROOT, "%.1f", tried.getFloat("Tries"))));
            }
        }
        return 1;
    }

    private static Component approach(String key) {
        return Component.translatable("approach.projectnemesis." + key.toLowerCase(Locale.ROOT));
    }

    private static int evolution(CommandSourceStack source, Rival rival) {
        CompoundTag report = BrainReport.write(rival, source.getServer());
        return tell(source, line("evolution", Rivals.displayName(rival), report.getInt("Level"), report.getInt("Reaction"), report.getInt("Deaths"), report.getInt("Kills")));
    }

    /** Lets him think about everybody he has met, without waiting for the next fight. */
    private static int dream(CommandSourceStack source, Rival rival) {
        Learning learning = rival.learning(source.getServer());
        int count = 0;
        for (PlayerProfile player : learning.knowledge().players()) {
            count += player.fights > 0 && learning.dreamAbout(player) ? 1 : 0;
        }
        for (MobProfile mob : learning.knowledge().mobs()) {
            count += mob.fights > 0 && learning.dreamAbout(mob) ? 1 : 0;
        }
        return tell(source, line("dreams", Rivals.displayName(rival), count));
    }
}
