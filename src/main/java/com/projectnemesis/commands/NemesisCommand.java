package com.projectnemesis.commands;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.brain.BrainReport;
import com.projectnemesis.brain.Learning;
import com.projectnemesis.brain.memory.MobProfile;
import com.projectnemesis.brain.memory.PlayerProfile;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.hunt.Hunter;
import com.projectnemesis.rival.Rival;
import com.projectnemesis.rival.Rivals;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.LivingEntity;

import java.util.Comparator;
import java.util.Locale;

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
        dispatcher.register(root);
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
        if (rival == null || !(EntityArgument.getEntity(context, "target") instanceof LivingEntity target) || target instanceof NemesisPlayer) {
            source.sendFailure(Component.translatable("message.projectnemesis.nobody"));
            return 0;
        }
        rival.hunt(target);
        Rivals.get(source.getServer()).setDirty();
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
