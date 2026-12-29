package com.projectnemesis.config;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;

/** All settings, in {@code config/projectnemesis-common.toml}. Changes in the file take effect while the game is running. */
public final class NemesisConfig {
    public enum Difficulty { EASY, NORMAL, HARD, NIGHTMARE }

    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();

    // ------------------------------------------------------------------ Fight
    public static final ForgeConfigSpec.EnumValue<Difficulty> DIFFICULTY;
    public static final ForgeConfigSpec.DoubleValue COURAGE;
    public static final ForgeConfigSpec.DoubleValue CALM;

    // ------------------------------------------------------------------ Learning
    public static final ForgeConfigSpec.BooleanValue LEARNING;
    public static final ForgeConfigSpec.IntValue DREAM_DECISIONS;
    public static final ForgeConfigSpec.DoubleValue DREAM_CPU_SHARE;
    public static final ForgeConfigSpec.DoubleValue EXPERIENCE_FACTOR;
    public static final ForgeConfigSpec.IntValue MOMENTS_PER_PLAYER;
    public static final ForgeConfigSpec.IntValue MAX_PLAYERS_REMEMBERED;
    public static final ForgeConfigSpec.IntValue MAX_MOBS_REMEMBERED;

    // ------------------------------------------------------------------ Hunt
    public static final ForgeConfigSpec.BooleanValue HUNTING;
    public static final ForgeConfigSpec.BooleanValue OTHER_DIMENSIONS;
    public static final ForgeConfigSpec.BooleanValue DIGGING;
    public static final ForgeConfigSpec.BooleanValue BUILDING;
    public static final ForgeConfigSpec.IntValue PEACE_AFTER_WIN;
    public static final ForgeConfigSpec.IntValue LOADED_CHUNKS;

    // ------------------------------------------------------------------ Return
    public static final ForgeConfigSpec.BooleanValue RETURNS;
    public static final ForgeConfigSpec.IntValue MIN_RETURN;
    public static final ForgeConfigSpec.IntValue MAX_RETURN;
    public static final ForgeConfigSpec.IntValue RETURN_DISTANCE;
    public static final ForgeConfigSpec.BooleanValue STARTER_GEAR_DROPS;
    public static final ForgeConfigSpec.BooleanValue GEAR_LIKE_PREY;

    // ------------------------------------------------------------------ World
    public static final ForgeConfigSpec.IntValue MOST_AT_ONCE;
    public static final ForgeConfigSpec.BooleanValue TOOL_FOR_EVERYONE;
    public static final ForgeConfigSpec.BooleanValue GUARDS_CATCH_UP;
    public static final ForgeConfigSpec.IntValue TREASURE_DISTANCE;
    public static final ForgeConfigSpec.DoubleValue SEARCH_BUDGET;
    public static final ForgeConfigSpec.BooleanValue PLAYS_ALONE;
    public static final ForgeConfigSpec.BooleanValue APPEARS_BY_HIMSELF;
    public static final ForgeConfigSpec.IntValue APPEARS_AFTER;
    public static final ForgeConfigSpec.BooleanValue CHAT;
    public static final ForgeConfigSpec.BooleanValue DEBUG;

    static {
        BUILDER.comment("How he fights").push("fight");
        DIFFICULTY = BUILDER.comment("How quick and steady he is. His reach, health and damage are always those of a player.")
                .defineEnum("difficulty", Difficulty.NORMAL);
        COURAGE = BUILDER.comment("Above 1 he attacks more boldly, below 1 more carefully.").defineInRange("courage", 1.0, 0.6, 1.6);
        CALM = BUILDER.comment("Above 1 he sticks to his best ideas, below 1 he tries out more.").defineInRange("calm", 1.4, 0.5, 5.0);
        BUILDER.pop();

        BUILDER.comment("How he learns").push("learning");
        LEARNING = BUILDER.comment("Without this he only uses his instinct and what he has learned so far.").define("learning", true);
        DREAM_DECISIONS = BUILDER.comment("How long he thinks about an opponent after a fight, counted in imagined decisions.",
                "250000 are about 1500 imagined fights and take two to five minutes on one processor core.")
                .defineInRange("dreamDecisions", 250_000, 10_000, 5_000_000);
        DREAM_CPU_SHARE = BUILDER.comment("Share of one processor core he may use for that. 1.0 is one full core with the lowest priority.")
                .defineInRange("dreamCpuShare", 0.8, 0.05, 1.0);
        EXPERIENCE_FACTOR = BUILDER.comment("How fast he gains experience. 0 switches it off.").defineInRange("experienceFactor", 1.0, 0.0, 20.0);
        MOMENTS_PER_PLAYER = BUILDER.comment("How many moments of a player he keeps to copy the way that player fights. Ten moments are one second.")
                .defineInRange("momentsPerPlayer", 4000, 500, 20_000);
        MAX_PLAYERS_REMEMBERED = BUILDER.defineInRange("maxPlayersRemembered", 32, 1, 1000);
        MAX_MOBS_REMEMBERED = BUILDER.defineInRange("maxMobsRemembered", 48, 1, 1000);
        BUILDER.pop();

        BUILDER.comment("How he hunts").push("hunt");
        HUNTING = BUILDER.comment("Without this he only fights whoever comes close.").define("hunting", true);
        OTHER_DIMENSIONS = BUILDER.comment("Whether he follows into the Nether, the End and other dimensions.").define("otherDimensions", true);
        DIGGING = BUILDER.comment("Whether he may break blocks that are in his way. He never breaks chests, beds and the like.").define("digging", true);
        BUILDING = BUILDER.comment("Whether he may place blocks to cross gaps and to climb.").define("building", true);
        PEACE_AFTER_WIN = BUILDER.comment("Seconds he leaves a player alone after he has killed him.").defineInRange("peaceAfterWin", 60, 0, 86_400);
        LOADED_CHUNKS = BUILDER.comment("How many chunks around him keep running when no player is near. Higher values cost performance.")
                .defineInRange("loadedChunks", 3, 1, 10);
        BUILDER.pop();

        BUILDER.comment("What happens after he dies").push("return");
        RETURNS = BUILDER.comment("Whether he joins the game again.").define("returns", true);
        MIN_RETURN = BUILDER.comment("Seconds until he returns at the earliest. He uses the time to think about the fight he has lost.")
                .defineInRange("minSeconds", 60, 0, 86_400);
        MAX_RETURN = BUILDER.comment("At the latest after this many seconds he returns, whether he has finished thinking or not.")
                .defineInRange("maxSeconds", 600, 1, 86_400);
        RETURN_DISTANCE = BUILDER.comment("How far away from his prey he returns, in blocks.").defineInRange("distance", 120, 16, 2000);
        STARTER_GEAR_DROPS = BUILDER.comment("Whether his starter gear drops when he dies. What he has collected himself always drops.")
                .define("starterGearDrops", false);
        GEAR_LIKE_PREY = BUILDER.comment("Without starter gear of his own he brings gear about as good as that of the player he hunts.")
                .define("gearLikePrey", true);
        BUILDER.pop();

        BUILDER.comment("Teams, orders and games").push("teams");
        TOOL_FOR_EVERYONE = BUILDER.comment("Whether players in survival mode without operator rights may use the commander tool as well.",
                "Changing his skin and his gear stays reserved for creative mode and operators.").define("commanderForEveryone", false);
        GUARDS_CATCH_UP = BUILDER.comment("Whether bodyguards who were left far behind appear next to the one they guard, like tamed wolves do.")
                .define("guardsCatchUp", true);
        TREASURE_DISTANCE = BUILDER.comment("So many blocks away from its place a treasure counts as stolen, if the thief has no base.")
                .defineInRange("treasureDistance", 60, 10, 1000);
        SEARCH_BUDGET = BUILDER.comment("Milliseconds per tick that all Nemesis together may spend on looking for ways. A tick has 50.")
                .defineInRange("searchMilliseconds", 5.0, 0.5, 40.0);
        BUILDER.pop();

        BUILDER.push("world");
        MOST_AT_ONCE = BUILDER.comment("Most Nemesis at the same time. Every one of them thinks and moves like a player, so many of them need a fast computer.")
                .defineInRange("mostAtOnce", 16, 1, 60);
        PLAYS_ALONE = BUILDER.comment("Whether he stays in the game when no real player is online. This costs performance on a server that would be idle otherwise.")
                .define("playsAlone", false);
        APPEARS_BY_HIMSELF = BUILDER.comment("Whether a Nemesis joins a world on his own, without a summoning item.").define("appearsByHimself", false);
        APPEARS_AFTER = BUILDER.comment("Minutes of play before that happens.").defineInRange("appearsAfterMinutes", 60, 0, 100_000);
        CHAT = BUILDER.comment("Whether he writes in the chat now and then.").define("chat", true);
        DEBUG = BUILDER.comment("Writes his decisions into the log.").define("debugLog", false);
        BUILDER.pop();
    }

    public static final ForgeConfigSpec SPEC = BUILDER.build();

    private NemesisConfig() {
    }

    public static void register() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, SPEC);
    }
}
