package com.projectnemesis.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.body.NemesisPlayer;
import com.projectnemesis.client.ClientModEvents;
import com.projectnemesis.client.RivalSkins;
import com.projectnemesis.client.SkinLoader;
import com.projectnemesis.client.director.DirectorProbe;
import com.projectnemesis.client.screen.BrainScreen;
import com.projectnemesis.client.screen.CommanderScreen;
import com.projectnemesis.client.screen.GearScreen;
import com.projectnemesis.client.screen.KitScreen;
import com.projectnemesis.client.screen.NemesisEditorScreen;
import com.projectnemesis.brain.plan.Personality;
import com.projectnemesis.config.NemesisConfig;
import com.projectnemesis.customization.Appearance;
import com.projectnemesis.networking.ModNetwork;
import com.projectnemesis.registry.ModItems;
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
import com.projectnemesis.squad.Treasure;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Plays through the visible parts in the real client and takes pictures: his look, a hunt, a fight that is measured on
 * the screen of the player, and the whole editor. Starts only with ./gradlew runPhotoClient.
 * Results: run-photo/result.txt and run-photo/screenshots.
 */
@Mod.EventBusSubscriber(modid = ProjectNemesis.MOD_ID, value = Dist.CLIENT)
public final class PhotoClient {
    private static final boolean ACTIVE = Boolean.getBoolean("projectnemesis.photo");
    private static final Minecraft MC = Minecraft.getInstance();
    private static final int GROUND = -60;
    private static final int NOON = 5000;

    private record Step(String name, int seconds, BooleanSupplier done) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> RESULTS = new ArrayList<>();
    private static int current;
    private static int age;
    private static long since;
    private static long frames;
    private static volatile int runningJobs;

    // What the player at the screen does by himself during the fight, and what he notices
    private static boolean playing;
    private static boolean fleeing;
    private static int lastHurt;
    private static int hitsTaken;
    private static int hitsGiven;
    private static double farthestHit;
    private static double fastestStep;
    private static Vec3 lastSeen;
    private static final double[] GAPS = {0.0, 0.0};
    private static final Set<String> HEARD = new TreeSet<>();

    private PhotoClient() {
    }

    // ------------------------------------------------------------------ The script

    private static void script() {
        step("title screen", 300, () -> MC.screen instanceof TitleScreen && MC.getOverlay() == null);
        act("create world", PhotoClient::createWorld);
        step("enter world", 300, () -> MC.player != null && MC.level != null && MC.screen == null && server() != null
                && !server().getPlayerList().getPlayers().isEmpty());
        pause(60);

        look();
        hunt();
        duel();
        editor();
        death();
        commander();
        director();
        pause(10);
    }

    private static void look() {
        act("skin files", () -> {
            Arena.settingsInMemory();
            copySkin("wide/steve");
            copySkin("slim/alex");
        });
        onServer("line-up", level -> {
            NemesisConfig.HUNTING.set(false);
            NemesisConfig.LEARNING.set(false);
            NemesisConfig.CHAT.set(false);
            level.setDayTime(NOON);
            statue(level, -3.3, 6.0, Appearance.DEFAULT);
            NemesisPlayer armed = statue(level, -1.1, 6.0, Appearance.DEFAULT);
            wear(armed, new ItemStack(Items.IRON_HELMET), new ItemStack(Items.DIAMOND_CHESTPLATE), new ItemStack(Items.IRON_LEGGINGS),
                    new ItemStack(Items.GOLDEN_BOOTS), new ItemStack(Items.SHIELD), new ItemStack(Items.NETHERITE_SWORD));
            statue(level, 1.1, 6.0, new Appearance("Steve", "gold", true, "file:steve.png", Appearance.Arms.AUTO));
            NemesisPlayer slim = statue(level, 3.3, 6.0, new Appearance("Alex", "#FF5555", true, "file:alex.png", Appearance.Arms.AUTO));
            wear(slim, new ItemStack(Items.IRON_SWORD));
        });
        camera(0.0, 0.0, 0.0F, 4.0F);
        step("skins loaded", 20, () -> ready("file:steve.png") && ready("file:alex.png"));
        act("arms are recognized", () -> {
            result(!SkinLoader.get("file:steve.png").isSlim(Appearance.Arms.AUTO), "Steve has wide arms");
            result(SkinLoader.get("file:alex.png").isSlim(Appearance.Arms.AUTO), "Alex has slim arms");
        });
        onServer("they look here", level -> bodies().forEach(body -> body.legs().face(180.0F, 0.0F)));
        photo("01_look_with_names");
        act("everybody sees the right skins", () -> {
            int own = 0;
            for (AbstractClientPlayer player : MC.level.players()) {
                if (player != MC.player) {
                    Appearance wanted = RivalSkins.of(player.getUUID());
                    result(wanted != null && player.getSkinTextureLocation().equals(RivalSkins.look(wanted).texture())
                            && player.getModelName().equals(RivalSkins.look(wanted).model()), player.getScoreboardName() + " wears " + player.getSkinTextureLocation());
                    own += wanted != null && wanted.skin().isEmpty() ? 1 : 0;
                    result(player.getBbHeight() == MC.player.getBbHeight() && player.getBbWidth() == MC.player.getBbWidth(),
                            player.getScoreboardName() + " is as tall and as wide as the player");
                }
            }
            result(own == 2, "Two of them wear their own skin");
            MC.options.keyPlayerList.setDown(true);
        });
        pause(5);
        photo("02_player_list_names");
        act("release the key", () -> MC.options.keyPlayerList.setDown(false));

        onServer("beside the player", level -> {
            clear(level);
            statue(level, 1.6, 0.0, Appearance.DEFAULT).legs().face(0.0F, 0.0F);
        });
        act("look at oneself", () -> MC.options.setCameraType(CameraType.THIRD_PERSON_FRONT));
        photo("03_beside_the_player");
        act("back to normal", () -> MC.options.setCameraType(CameraType.FIRST_PERSON));
    }

    /** The player runs away from him, then hides on a pillar. */
    private static void hunt() {
        onServer("he comes", level -> {
            clear(level);
            NemesisConfig.HUNTING.set(true);
            player().getInventory().clearContent();
            player().getAttribute(Attributes.MAX_HEALTH).setBaseValue(400.0);
            player().setHealth(400.0F);
            player().setGameMode(GameType.SURVIVAL);
            NemesisPlayer nemesis = Rivals.get(level.getServer()).summon(level, new Vec3(0.5, GROUND, 40.5), player());
            // Goes straight for the player instead of sneaking up
            nemesis.rival().setPersonality(Personality.BERSERKER);
            wear(nemesis, new ItemStack(Items.IRON_SWORD));
        });
        step("he is in sight", 30, () -> nemesisOnClient() != null && nemesisOnClient().distanceTo(MC.player) < 13.0F);
        photo("04_he_comes");
        act("run", () -> {
            MC.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
            fleeing = true;
        });
        pause(50);
        photo("05_he_chases");
        act("stop", () -> {
            fleeing = false;
            release();
            MC.options.setCameraType(CameraType.FIRST_PERSON);
        });

        onServer("on a pillar", level -> {
            clear(level);
            for (int y = 0; y < 7; y++) {
                level.setBlockAndUpdate(new BlockPos(0, GROUND + y, 0), Blocks.OBSIDIAN.defaultBlockState());
            }
            player().teleportTo(level, 0.5, GROUND + 7, 0.5, 0.0F, 60.0F);
            NemesisPlayer nemesis = Rivals.get(level.getServer()).summon(level, new Vec3(0.5, GROUND, 14.5), player());
            nemesis.rival().setPersonality(Personality.BERSERKER);
            wear(nemesis, new ItemStack(Items.IRON_SWORD), new ItemStack(Items.COBBLESTONE, 64));
        });
        spectator(new Vec3(7.5, GROUND + 1.5, 8.5), new Vec3(0.5, GROUND + 5.0, 0.5));
        step("he builds", 40, () -> nemesisOnClient() != null && nemesisOnClient().getY() > GROUND + 3.0);
        photo("06_he_builds");
        act("back to the player", () -> MC.setCameraEntity(MC.player));
        step("he is up", 40, () -> MC.player.hurtTime > 0);
        onServer("take the pillar away", level -> {
            clear(level);
            BlockPos.betweenClosed(-8, GROUND, -8, 8, GROUND + 12, 8).forEach(pos -> level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState()));
            player().teleportTo(level, 0.5, GROUND, 0.5, 0.0F, 0.0F);
        });
    }

    /** A real client fights against him. Everything is measured the way the player sees it on the screen. */
    private static void duel() {
        act("listen", () -> MC.getSoundManager().addListener((sound, events) -> HEARD.add(sound.getLocation().toString())));
        onServer("duel", level -> {
            NemesisConfig.LEARNING.set(true);
            NemesisConfig.DREAM_DECISIONS.set(40_000);
            NemesisConfig.DREAM_CPU_SHARE.set(1.0);
            ServerPlayer player = player();
            player.getInventory().clearContent();
            Arena.fill(player, new ItemStack(Items.IRON_SWORD), new ItemStack(Items.IRON_CHESTPLATE), new ItemStack(Items.IRON_LEGGINGS),
                    new ItemStack(Items.IRON_HELMET), new ItemStack(Items.IRON_BOOTS));
            player.setHealth(400.0F);
            // Without gear of his own he looks at the player and brings the same
            NemesisPlayer nemesis = Rivals.get(level.getServer()).summon(level, new Vec3(0.5, GROUND, 9.5), player);
            nemesis.rival().setPersonality(Personality.BERSERKER);
            nemesis.getAttribute(Attributes.MAX_HEALTH).setBaseValue(400.0);
            nemesis.setHealth(400.0F);
        });
        act("fight", () -> {
            result(nemesisOnServer().getInventory().countItem(Items.IRON_SWORD) == 1 && nemesisOnServer().getArmorValue() == 15,
                    "He brings the same gear as the player");
            playing = true;
        });
        step("first hits", 60, () -> hitsTaken >= 2);
        photo("07_duel");
        pause(100);
        act("watch from the side", () -> spectate(nemesisOnClient().position().add(MC.player.position()).scale(0.5).add(4.0, 0.6, 4.0),
                nemesisOnClient().position().add(MC.player.position()).scale(0.5).add(0.0, 1.0, 0.0)));
        photo("07_from_the_side");
        act("back to the player again", () -> MC.setCameraEntity(MC.player));
        pause(100);
        photo("08_duel_later");
        step("enough hits", 90, () -> hitsTaken >= 12 && hitsGiven >= 3);
        act("stop the fight", () -> {
            playing = false;
            release();
            result(farthestHit <= 3.4, String.format(Locale.ROOT, "He hit %d times, from at most %.2f blocks as seen on the screen", hitsTaken, farthestHit));
            result(hitsGiven >= 3, "The player hit him " + hitsGiven + " times");
            result(fastestStep < 0.9, String.format(Locale.ROOT, "Fastest movement on the screen: %.2f blocks in a tick", fastestStep));
            result(HEARD.stream().anyMatch(sound -> sound.startsWith("minecraft:entity.player.")), "He sounds like a player: " + HEARD);
            result(HEARD.stream().noneMatch(sound -> sound.contains("warden") || sound.contains("zombie") || sound.startsWith(ProjectNemesis.MOD_ID)), "No monster sounds");
            note(String.format(Locale.ROOT, "Server time per tick: %.1f ms", server().getAverageTickTime()));
        });
    }

    /** The way a player goes: tool in hand, right-click, type, save, gear, brain, use for new ones, send away, call again. */
    private static void editor() {
        onServer("creative mode and a tool", level -> {
            ServerPlayer player = player();
            player.setGameMode(GameType.CREATIVE);
            player.getInventory().clearContent();
            player.getInventory().setItem(0, new ItemStack(ModItems.NEMESIS_TOOL.get()));
            player.getInventory().setItem(1, new ItemStack(ModItems.NEMESIS_SPAWN_EGG.get()));
            player.getInventory().setItem(9, new ItemStack(Items.DIAMOND_CHESTPLATE));
            player.getInventory().setItem(10, new ItemStack(Items.IRON_HELMET));
            player.getInventory().setItem(11, new ItemStack(Items.GOLDEN_APPLE, 8));
            player.getInventory().setItem(12, new ItemStack(Items.NETHERITE_SWORD));
            player.teleportTo(level, 0.5, GROUND, 0.5, 0.0F, 0.0F);
            NemesisPlayer nemesis = nemesisOnServer();
            nemesis.teleportTo(level, 0.5, GROUND, 3.5, 180.0F, 0.0F);
        });
        step("client sees him", 20, () -> nemesisOnClient() != null && MC.player.getMainHandItem().is(ModItems.NEMESIS_TOOL.get())
                && nemesisOnClient().distanceTo(MC.player) < 8.0F);
        act("look at him", () -> lookAt(nemesisOnClient().getEyePosition()));
        photo("09_tool_in_hand");
        openEditor("");
        act("labels fit", PhotoClient::checkLabels);
        photo("10_editor");

        act("type", () -> {
            box(0).setValue("Varok");
            box(1).setValue("#FF5555");
            box(2).setValue("<img src=\"file:steve.png\">");
        });
        pause(20);
        photo("11_editor_with_skin");
        photo("12_editor_with_help");
        act("server does not know yet", () -> result(rival().appearance().skin().isEmpty(), "The preview stays on the client until it is saved"));
        act("save", () -> press("save"));
        step("server has it", 20, () -> rival().appearance().skin().equals("file:steve.png")
                && "Varok".equals(nemesisOnServer().getDisplayName().getString()) && MC.screen == null);
        step("client shows it", 20, () -> nemesisOnClient().getDisplayName().getString().equals("Varok")
                && nemesisOnClient().getSkinTextureLocation().equals(SkinLoader.get("file:steve.png").texture()));

        openEditor(" again");
        act("fields are filled in", () -> result(box(0).getValue().equals("Varok") && box(1).getValue().equals("#FF5555")
                && box(2).getValue().equals("file:steve.png"), "The editor shows the saved values"));
        act("bad input", () -> {
            box(1).setValue("no color");
            box(2).setValue("this is nothing");
        });
        pause(20);
        photo("13_editor_bad_input");
        act("cancel", () -> press("cancel"));
        pause(10);
        act("nothing was saved", () -> result(rival().appearance().skin().equals("file:steve.png"), "Cancel changes nothing"));

        openEditor(" for gear");
        act("press gear", () -> press("gear"));
        step("gear opens", 20, () -> MC.screen instanceof GearScreen);
        act("the hint fits", () -> {
            for (String language : new String[]{"en_us", "de_de"}) {
                String hint = texts(language).get("gui.projectnemesis.gear.hint").getAsString();
                result(MC.font.width(hint) <= 162, "The hint in the gear window fits in " + language);
            }
        });
        photo("14_gear");
        act("empty him and shift-click everything", () -> {
            for (int i = 0; i < 41; i++) {
                if (MC.player.containerMenu.getSlot(i).hasItem()) {
                    click(i, 1, ClickType.THROW);
                }
            }
            for (int i = 0; i < 4; i++) {
                click(41 + i, 0, ClickType.QUICK_MOVE);
            }
        });
        step("server has the gear", 20, () -> nemesisOnServer().getInventory().countItem(Items.NETHERITE_SWORD) == 1
                && nemesisOnServer().getInventory().getArmor(2).is(Items.DIAMOND_CHESTPLATE) && nemesisOnServer().getInventory().getArmor(3).is(Items.IRON_HELMET)
                && nemesisOnServer().getInventory().countItem(Items.GOLDEN_APPLE) == 8);
        photo("15_gear_filled");
        act("close", () -> MC.screen.onClose());
        step("it is his starter gear", 20, () -> rival().gear() != null && rival().gear().size() == 4);

        openEditor(" for the brain");
        step("the fight is over", 40, () -> rival().learning(server()).knowledge().players().stream().anyMatch(player -> player.fights > 0));
        act("press brain", () -> press("brain"));
        step("brain opens", 20, () -> MC.screen instanceof BrainScreen);
        act("labels of the brain page fit", PhotoClient::checkLabels);
        pause(30);
        photo("16_brain");
        onServer("he should think about the fight", level -> {
            var learning = rival().learning(level.getServer());
            learning.knowledge().players().forEach(learning::dreamAbout);
        });
        step("he is practicing", 60, () -> Rivals.get(server()).dreamer().progress().fights() > 0);
        pause(60);
        photo("17_brain_practicing");
        step("he has practiced", 400, () -> rival().learning(server()).knowledge().players().stream().anyMatch(player -> player.dreams > 0));
        pause(40);
        photo("18_brain_after_practice");
        act("numbers", () -> rival().learning(server()).knowledge().players().forEach(player -> note(player.name + ": " + player.dreams
                + " imagined fights, chance " + player.chanceAtFirst + " -> " + player.chance + ", predicts " + player.understanding)));
        act("back to the editor", () -> press("back"));
        step("editor is back", 20, () -> MC.screen instanceof NemesisEditorScreen);

        act("press use for new ones", () -> press("use_for_new_ones"));
        pause(20);
        photo("19_editor_with_gear");
        act("open the brain page again", () -> press("brain"));
        step("brain opens again", 20, () -> MC.screen instanceof BrainScreen);
        act("send away", () -> press("send_away"));
        step("question", 20, () -> MC.screen instanceof ConfirmScreen);
        photo("20_send_away");
        UUID[] id = {null};
        act("yes", () -> {
            id[0] = rival().id();
            MC.screen.children().stream().filter(child -> child instanceof Button button && button.getMessage().equals(net.minecraft.network.chat.CommonComponents.GUI_YES))
                    .map(Button.class::cast).findFirst().orElseThrow().onPress();
        });
        step("he is gone", 20, () -> nemesisOnClient() == null && nemesisOnServer() == null);
        challenge();
        step("he is back", 20, () -> nemesisOnClient() != null && nemesisOnServer() != null);
        act("he is the same one", () -> result(rival().id().equals(id[0]) && !rival().learning(server()).knowledge().players().isEmpty(), "The same one comes back and remembers the player"));
        onServer("erase him", level -> Rivals.get(level.getServer()).forget(rival()));
        step("he is gone again", 20, () -> nemesisOnClient() == null && nemesisOnServer() == null);
        challenge();
        step("a new one appears", 20, () -> nemesisOnClient() != null && nemesisOnServer() != null);
        act("he starts like the template", () -> {
            NemesisPlayer fresh = nemesisOnServer();
            result(fresh.rival().appearance().equals(new Appearance("Varok", "#FF5555", true, "file:steve.png", Appearance.Arms.AUTO)),
                    "A new one has the same name and skin: " + fresh.rival().appearance());
            result(fresh.getInventory().countItem(Items.NETHERITE_SWORD) == 1 && fresh.getInventory().countItem(Items.GOLDEN_APPLE) == 8, "A new one has the same gear");
            result(!fresh.rival().id().equals(id[0]), "A new one has a brain of his own");
        });
        pause(20);
        act("look at the new one", () -> lookAt(nemesisOnClient().getEyePosition()));
        photo("21_new_one_with_names");

        // Needs the internet, so a failure is only noted
        act("skin of a real player", () -> SkinLoader.get("Notch"));
        step("answer for the player skin", 40, () -> SkinLoader.get("Notch").state() != SkinLoader.State.LOADING);
        act("note the answer", () -> note("Skin of Notch: " + SkinLoader.get("Notch").state() + ", " + SkinLoader.get("Notch").message().getString()));
        onServer("wear it", level -> dress(rival(), new Appearance("Notch", "aqua", true, "Notch", Appearance.Arms.AUTO)));
        act("look at him", () -> lookAt(nemesisOnClient().getEyePosition()));
        photo("22_player_skin_with_names");
        act("private addresses", () -> SkinLoader.get("http://127.0.0.1/skin.png"));
        step("private address is refused", 20, () -> SkinLoader.get("http://127.0.0.1/skin.png").state() == SkinLoader.State.FAILED);
    }

    /** He dies, leaves the game, and joins again a few seconds later. */
    private static void death() {
        // Nobody can be hurt in the first three seconds after joining
        pause(70);
        onServer("kill him", level -> {
            NemesisConfig.MIN_RETURN.set(5);
            NemesisConfig.MAX_RETURN.set(8);
            NemesisConfig.RETURN_DISTANCE.set(16);
            NemesisConfig.CHAT.set(true);
            nemesisOnServer().hurt(level.damageSources().playerAttack(player()), 10000.0F);
        });
        photo("23_he_dies_with_names");
        step("he has left", 20, () -> nemesisOnServer() == null && nemesisOnClient() == null);
        step("he returns", 40, () -> nemesisOnServer() != null && nemesisOnClient() != null);
        onServer("the player is in creative mode, so he does not come by himself", level -> {
            Vec3 place = player().position().add(player().getLookAngle().multiply(1.0, 0.0, 1.0).normalize().scale(4.0));
            Rivals.get(level.getServer()).call(rival(), level, new Vec3(place.x, GROUND, place.z));
        });
        step("he is close", 20, () -> nemesisOnClient() != null && nemesisOnClient().distanceTo(MC.player) < 9.0F);
        act("look at him", () -> lookAt(nemesisOnClient().getEyePosition()));
        photo("24_he_is_back_with_names");
        onServer("clean up", PhotoClient::clear);
    }

    // ------------------------------------------------------------------ The commander tool

    private static Squads squads() {
        return Squads.get(server());
    }

    /** Presses a button of the commander screen by its text. */
    private static void pressTool(String key) {
        pressButton(Component.translatable("gui.projectnemesis.commander." + key));
    }

    private static void pressButton(Component label) {
        MC.screen.children().stream().filter(child -> child instanceof Button button && button.getMessage().equals(label))
                .map(Button.class::cast).findFirst().orElseThrow(() -> new IllegalStateException("No button " + label.getString())).onPress();
    }

    /** Clicks a row of the first or second list of the screen. */
    private static void clickRow(int list, int row, int rowHeight) {
        AbstractWidget rows = MC.screen.children().stream().filter(child -> child.getClass().getSimpleName().equals("RowList")).map(AbstractWidget.class::cast)
                .skip(list).findFirst().orElseThrow();
        rows.mouseClicked(rows.getX() + 12, rows.getY() + 6 + row * rowHeight, 0);
    }

    private static void openTool() {
        act("use the tool", () -> {
            MC.options.setCameraType(CameraType.FIRST_PERSON);
            MC.setCameraEntity(MC.player);
            MC.setScreen(null);
            MC.player.getInventory().selected = 0;
            MC.gameMode.useItem(MC.player, InteractionHand.MAIN_HAND);
        });
        step("the tool opens", 20, () -> MC.screen instanceof CommanderScreen);
        pause(12);
    }

    private static void language(String code) {
        act("language " + code, () -> {
            MC.setScreen(null);
            MC.getLanguageManager().setSelected(code);
            MC.options.languageCode = code;
            MC.reloadResourcePacks();
        });
        pause(5);
        step("texts loaded", 120, () -> MC.getOverlay() == null);
        pause(20);
    }

    /** Every page of the screen. */
    private static void pages(String prefix) {
        openTool();
        act("first page", () -> pressIfThere("page.nemesis"));
        pause(12);
        act("labels of the first page", PhotoClient::checkLabels);
        photo(prefix + "_1_nemesis");
        act("teams", () -> pressTool("page.teams"));
        pause(12);
        act("choose the first team", () -> clickRow(0, 1, 24));
        pause(12);
        act("labels of the teams", PhotoClient::checkLabels);
        photo(prefix + "_2_teams");
        act("orders", () -> pressTool("order"));
        pause(12);
        act("labels of the orders", PhotoClient::checkLabels);
        photo(prefix + "_3_orders");
        act("choose bodyguards", () -> pressButton(Component.translatable(Duty.GUARD.key())));
        pause(12);
        photo(prefix + "_4_bodyguards");
        act("back", () -> pressTool("back"));
        act("games", () -> pressTool("page.games"));
        pause(12);
        act("labels of the games", PhotoClient::checkLabels);
        photo(prefix + "_5_games");
        act("treasure game", () -> pressButton(Component.translatable(Match.Mode.TREASURE.key())));
        pause(12);
        photo(prefix + "_6_treasure");
        act("survival game", () -> pressButton(Component.translatable(Match.Mode.SURVIVAL.key())));
        pause(12);
        act("labels of the survival game", PhotoClient::checkLabels);
        photo(prefix + "_7_survival");
        act("boss game", () -> pressButton(Component.translatable(Match.Mode.BOSS.key())));
        pause(12);
        act("labels of the boss game", PhotoClient::checkLabels);
        photo(prefix + "_7_boss");
        act("team game", () -> pressButton(Component.translatable(Match.Mode.TEAMS.key())));
        pause(5);
        act("kits", () -> pressTool("page.kits"));
        pause(12);
        act("choose the first kit", () -> clickRow(0, 0, 24));
        pause(12);
        act("labels of the kits", PhotoClient::checkLabels);
        photo(prefix + "_8_kits");
        act("edit it", () -> pressTool("kit_edit"));
        step("the kit opens", 20, () -> MC.screen instanceof KitScreen);
        pause(12);
        act("labels of the kit", PhotoClient::checkLabels);
        photo(prefix + "_9_kit");
        act("close it", () -> MC.screen.onClose());
        pause(5);
    }

    private static void pressIfThere(String key) {
        Component label = Component.translatable("gui.projectnemesis.commander." + key);
        MC.screen.children().stream().filter(child -> child instanceof Button button && button.active && button.getMessage().equals(label))
                .map(Button.class::cast).findFirst().ifPresent(Button::onPress);
    }

    /** The commander tool: its screen, teams that fight, bodyguards, a treasure on its way, and a game. */
    private static void commander() {
        onServer("six of them", level -> {
            clear(level);
            NemesisConfig.HUNTING.set(true);
            NemesisConfig.LEARNING.set(false);
            NemesisConfig.CHAT.set(false);
            NemesisConfig.MIN_RETURN.set(600);
            ServerPlayer player = player();
            player.setGameMode(GameType.CREATIVE);
            player.getInventory().clearContent();
            player.getInventory().setItem(0, new ItemStack(ModItems.COMMANDER.get()));
            player.teleportTo(level, 0.5, GROUND, -4.5, 0.0F, 5.0F);
            String[] names = {"Varok", "Mira", "Odin", "Luna", "Rex", "Nova"};
            for (int i = 0; i < names.length; i++) {
                statue(level, i * 2.2 - 5.0, 4.0, new Appearance(names[i], "", true, i % 3 == 0 ? "file:steve.png" : i % 3 == 1 ? "file:alex.png" : "", Appearance.Arms.AUTO));
            }
            level.setBlockAndUpdate(new BlockPos(7, GROUND, 9), Blocks.CHEST.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(-8, GROUND, 9), Blocks.GOLD_BLOCK.defaultBlockState());
        });
        step("all six are here", 30, () -> MC.level.players().size() == 7);
        act("tool in the hand", () -> MC.player.getInventory().selected = 0);
        photo("25_commander_tool_with_names");
        openTool();
        act("teams", () -> pressTool("page.teams"));
        pause(12);
        act("two teams", () -> pressTool("split"));
        step("the server has two teams", 20, () -> squads().all().size() == 2 && bodies().stream().allMatch(body -> body.rival().squad() != 0));
        onServer("treasures", level -> {
            Squad red = squads().all().get(0);
            squads().treasures().mark(level, new BlockPos(7, GROUND, 9), player(), squads().all().get(1));
            squads().treasures().mark(level, new BlockPos(-8, GROUND, 9), player(), null);
            squads().base(red, GlobalPos.of(level.dimension(), new BlockPos(-6, GROUND, 14)));
        });
        pages("26_en");
        language("de_de");
        pages("27_de");
        language("en_us");

        act("nothing open", () -> MC.setScreen(null));
        onServer("iron for everybody, and they fight each other", level -> {
            squads().equip(Group.ALL, GearChoice.of(Loadout.IRON));
            squads().command(Group.ALL, Order.of(Duty.BATTLE));
        });
        spectator(new Vec3(0.5, GROUND + 3.2, -3.5), new Vec3(0.5, GROUND + 0.8, 4.5));
        step("they fight", 20, () -> bodies().stream().filter(body -> body.nemesisBrain().isFighting()).count() >= 4);
        pause(45);
        photo("30_team_battle_names");
        act("they leave the player alone", () -> result(bodies().stream().noneMatch(body -> body.nemesisBrain().prey() == player()), "Nobody runs after a player in creative mode"));

        onServer("bodyguards", level -> {
            Rivals.get(level.getServer()).all().forEach(rival -> Rivals.get(level.getServer()).dismiss(rival));
            player().teleportTo(level, 0.5, GROUND, 0.5, 0.0F, 0.0F);
            for (int i = 0; i < 4; i++) {
                Rivals.get(level.getServer()).call(Rivals.get(level.getServer()).all().get(i), level, new Vec3(i * 2 - 3, GROUND, -4.0));
            }
            squads().command(Group.ALL, Order.about(Duty.GUARD, player()));
        });
        act("look at them", () -> {
            MC.setCameraEntity(MC.player);
            MC.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
            MC.player.setXRot(8.0F);
        });
        step("they stand around the player", 30, () -> bodies().size() == 4 && bodies().stream().allMatch(body -> body.distanceTo(player()) < 7.0F));
        pause(40);
        photo("31_bodyguards_names");

        onServer("a thief", level -> {
            Squads squads = squads();
            squads.wake(Group.of(squads.all().get(1)), false);
            squads.command(Group.of(squads.all().get(0)), Order.about(Duty.STEAL, squads.treasures().all().get(0).id(), "Chest"));
            squads.rivals().bodies().forEach(body -> {
                if (body.rival().squad() == squads.all().get(0).id()) {
                    body.teleportTo(level, 5.5, GROUND, 4.5, 0.0F, 0.0F);
                }
            });
        });
        act("watch the chest", () -> MC.options.setCameraType(CameraType.FIRST_PERSON));
        spectator(new Vec3(1.5, GROUND + 2.0, 6.5), new Vec3(5.5, GROUND + 1.4, 10.0));
        step("somebody has it", 40, () -> squads().treasures().all().get(0).state() == Treasure.State.CARRIED);
        pause(3);
        photo("32_treasure_on_the_way_names");
        step("it is stolen", 40, () -> squads().treasures().all().get(0).state() == Treasure.State.HOME);
        act("it has a new home", () -> result(squads().treasures().all().get(0).squad() == squads().all().get(0).id(), "The treasure belongs to the thieves now"));

        onServer("all off", level -> {
            squads().command(Group.ALL, Order.HUNT);
            squads().wake(Group.ALL, false);
            player().teleportTo(level, 0.5, GROUND, 0.5, 0.0F, 0.0F);
            int[] i = {0};
            bodies().forEach(body -> body.teleportTo(level, i[0]++ * 2.0 - 2.5, GROUND, 5.5, 180.0F, 0.0F));
        });
        act("back to the player", () -> MC.setCameraEntity(MC.player));
        pause(40);
        photo("33_switched_off_names");
        onServer("a game", level -> {
            squads().wake(Group.ALL, true);
            Component problem = Match.start(squads(), new Match.Rules(Match.Mode.TEAMS, 5, 3, true, Group.ALL, "", false), player());
            MC.execute(() -> result(problem == null, "The game starts"));
        });
        step("countdown", 20, () -> squads().match() != null && !squads().match().started());
        pause(42);
        photo("34_countdown_names");
        step("it has started", 20, () -> squads().match() != null && squads().match().started());
        pause(80);
        photo("35_game_names");
        onServer("a boss fight", level -> {
            squads().stopMatch();
            Rivals rivals = Rivals.get(level.getServer());
            rivals.all().forEach(rival -> rivals.call(rival, level, new Vec3(rivals.all().indexOf(rival) * 2 - 4.5, GROUND, rivals.all().indexOf(rival) == 0 ? 14.5 : 6.5)));
            squads().equip(Group.ALL, GearChoice.of(Loadout.IRON));
            player().teleportTo(level, 0.5, GROUND, -3.5, 0.0F, 4.0F);
            Component problem = Match.start(squads(), new Match.Rules(Match.Mode.BOSS, 5, 0, false, Group.of(rivals.all().get(0)), "", false), player());
            MC.execute(() -> result(problem == null, "The boss fight starts"));
        });
        step("they fight the boss", 40, () -> squads().match() != null && squads().match().started() && bodies().stream().filter(body -> body.nemesisBrain().isFighting()).count() >= 4);
        pause(30);
        act("watch the giant from outside", () -> {
            Vec3 place = MC.level.getPlayerByUUID(squads().match().boss()).position();
            spectate(place.add(-6.5, 3.4, -7.5), place.add(0.0, 2.2, 0.0));
        });
        pause(4);
        photo("36_boss_names");
        act("back to my own eyes", () -> MC.setCameraEntity(MC.player));
        onServer("the end", level -> {
            squads().stopMatch();
            clear(level);
        });
    }

    // ------------------------------------------------------------------ Starter kits and the director mode

    private static Rival called(String name) {
        return Rivals.get(server()).all().stream().filter(rival -> rival.appearance().name().equals(name)).findFirst().orElseThrow();
    }

    /** Where he is on this client. */
    private static Vec3 chestOf(String name) {
        return MC.level.getPlayerByUUID(called(name).id()).position().add(0.0, 1.1, 0.0);
    }

    private static BlockPos spot(int x, int z) {
        return new BlockPos(x, GROUND, z);
    }

    private static void checkDirectorLabels() {
        for (String language : new String[]{"en_us", "de_de"}) {
            JsonObject texts = texts(language);
            List<String> tooWide = DirectorProbe.tooWide((key, args) -> {
                Object[] shown = new Object[args.length];
                for (int i = 0; i < args.length; i++) {
                    Component part = args[i] instanceof Component component ? component : Component.literal(String.valueOf(args[i]));
                    shown[i] = part.getContents() instanceof TranslatableContents inner && texts.has(inner.getKey()) ? texts.get(inner.getKey()).getAsString() : part.getString();
                }
                return texts.has(key) ? String.format(texts.get(key).getAsString(), shown) : null;
            });
            result(tooWide.isEmpty(), "All labels of the director mode fit in " + language + (tooWide.isEmpty() ? "" : ", except " + tooWide));
        }
    }

    /** Everything the director mode can do, with the mouse and the keys of the real client. */
    private static void director() {
        onServer("a battlefield", level -> {
            clear(level);
            squads().stopMatch();
            List.copyOf(squads().treasures().all()).forEach(squads().treasures()::unmark);
            List.copyOf(squads().all()).forEach(squads()::remove);
            NemesisConfig.HUNTING.set(true);
            NemesisConfig.LEARNING.set(false);
            NemesisConfig.CHAT.set(false);
            NemesisConfig.MIN_RETURN.set(600);
            ServerPlayer player = player();
            player.setGameMode(GameType.CREATIVE);
            player.teleportTo(level, 0.5, GROUND, -8.5, 0.0F, 10.0F);
            Squad red = squads().create();
            Squad blue = squads().create();
            String[] names = {"Varok", "Mira", "Odin", "Luna", "Rex", "Nova"};
            for (int i = 0; i < names.length; i++) {
                boolean left = i % 2 == 0;
                NemesisPlayer body = statue(level, left ? -9.5 : 9.5, 5.5 + i / 2 * 3, new Appearance(names[i], "", true, i % 3 == 0 ? "file:steve.png" : i % 3 == 1 ? "file:alex.png" : "", Appearance.Arms.AUTO));
                squads().join(body.rival(), left ? red : blue);
            }
            // A wall with a gate, a small tower, and carpets
            for (int z = 0; z <= 18; z++) {
                for (int y = 0; y < 3; y++) {
                    level.setBlockAndUpdate(new BlockPos(0, GROUND + y, z), z == 14 && y < 2 ? Blocks.AIR.defaultBlockState() : Blocks.STONE_BRICKS.defaultBlockState());
                }
            }
            BlockPos.betweenClosed(-6, GROUND, 6, -3, GROUND, 10).forEach(pos -> level.setBlockAndUpdate(pos, Blocks.RED_CARPET.defaultBlockState()));
            BlockPos.betweenClosed(3, GROUND, 6, 6, GROUND, 10).forEach(pos -> level.setBlockAndUpdate(pos, Blocks.STONE_SLAB.defaultBlockState()));
            for (int side = -1; side <= 1; side += 2) {
                level.setBlockAndUpdate(new BlockPos(side * 13, GROUND, 9), Blocks.GOLD_BLOCK.defaultBlockState());
                Squad team = side < 0 ? red : blue;
                squads().treasures().mark(level, new BlockPos(side * 13, GROUND, 9), player, team);
                squads().base(team, GlobalPos.of(level.dimension(), spot(side * 15, 9)));
            }
            squads().equip(Group.ALL, GearChoice.of(Loadout.IRON));
            squads().command(Group.ALL, Order.of(Duty.TREASURES));
            squads().wake(Group.ALL, false);
        });
        step("all of them are here", 30, () -> MC.level.players().size() == 7);
        act("nothing open", () -> {
            MC.setScreen(null);
            MC.setCameraEntity(MC.player);
            MC.options.setCameraType(CameraType.FIRST_PERSON);
        });
        act("the key for the director mode", () -> KeyMapping.click(ClientModEvents.DIRECTOR.getKey()));
        step("director mode is open", 20, () -> DirectorProbe.isOpen() && MC.player.isSpectator());
        onServer("a good place", level -> player().teleportTo(level, 0.5, GROUND + 11, -7.5, 0.0F, 38.0F));
        pause(20);
        act("labels of the director mode", PhotoClient::checkDirectorLabels);
        photo("40_director_mode");
        act("click on Varok", () -> DirectorProbe.click(chestOf("Varok"), 0));
        act("he is selected", () -> result(DirectorProbe.chosen().equals(Set.of(called("Varok").id())), "A click selects him: " + DirectorProbe.chosen().size() + " selected, this is "
                + DirectorProbe.at(chestOf("Varok"), List.of())));
        pause(15);
        act("labels of the details", PhotoClient::checkDirectorLabels);
        photo("41_director_info");
        act("his body", () -> DirectorProbe.press("tab.body"));
        pause(5);
        act("make him large and strong", () -> DirectorProbe.press("size", 0.75));
        pause(5);
        act("more health", () -> DirectorProbe.press("most_health", 0.8));
        step("the server has it", 20, () -> called("Varok").physique().size() > 2.0F && called("Varok").physique().health() > 100.0F);
        step("the client shows it", 20, () -> MC.level.getPlayerByUUID(called("Varok").id()).getBbHeight() > 4.0F);
        act("labels of the body page", PhotoClient::checkDirectorLabels);
        photo("42_director_body");
        act("as before", () -> DirectorProbe.press("normal"));
        step("he is normal again", 20, () -> called("Varok").physique().isNormal() && MC.level.getPlayerByUUID(called("Varok").id()).getBbHeight() == 1.8F);
        act("his orders", () -> DirectorProbe.press("tab.orders"));
        pause(12);
        act("labels of the orders page", PhotoClient::checkDirectorLabels);
        photo("43_director_orders");
        act("the menu with all orders", () -> DirectorProbe.press("give_order"));
        pause(3);
        photo("43_director_orders_menu");
        act("close the menu", () -> DirectorProbe.key(GLFW.GLFW_KEY_ESCAPE));

        act("his path", () -> DirectorProbe.press("tab.path"));
        pause(5);
        act("draw one", () -> DirectorProbe.press("draw"));
        for (BlockPos point : List.of(spot(-4, 2), spot(-3, 16), spot(5, 16))) {
            act("click at " + point.toShortString(), () -> DirectorProbe.click(Vec3.atBottomCenterOf(point), 0));
            pause(12);
        }
        act("the path has three points", () -> result(called("Varok").route() != null && called("Varok").route().points().equals(List.of(spot(-4, 2), spot(-3, 16), spot(5, 16))),
                "Clicks draw a path: " + called("Varok").route()));
        act("move the first point", () -> DirectorProbe.drag(DirectorProbe.above(spot(-4, 2)), Vec3.atBottomCenterOf(spot(-5, 3))));
        pause(12);
        act("bend the path between the second and the third", () -> DirectorProbe.drag(DirectorProbe.above(spot(-3, 16)).lerp(DirectorProbe.above(spot(5, 16)), 0.4), Vec3.atBottomCenterOf(spot(1, 14))));
        pause(12);
        act("the path has changed", () -> result(called("Varok").route() != null && called("Varok").route().points().equals(List.of(spot(-5, 3), spot(-3, 16), spot(1, 14), spot(5, 16))),
                "A path can be changed with the mouse: " + called("Varok").route()));
        act("labels of the path page", PhotoClient::checkDirectorLabels);
        photo("44_director_path");
        act("all of them go", () -> {
            DirectorProbe.key(GLFW.GLFW_KEY_ESCAPE);
            DirectorProbe.press("all_go");
        });
        step("he follows it", 20, () -> called("Varok").step() >= 1);
        pause(20);
        photo("45_director_on_the_way");
        act("menu on a place", () -> DirectorProbe.click(Vec3.atBottomCenterOf(spot(-5, 16)), 1));
        pause(3);
        act("what the menu offers", () -> result(DirectorProbe.menu().size() >= 6, "The menu on a place: " + DirectorProbe.menu()));
        photo("46_director_menu");
        act("close it", () -> DirectorProbe.key(GLFW.GLFW_KEY_ESCAPE));
        step("they fight for the treasures", 60, () -> bodies().stream().filter(body -> body.nemesisBrain().isFighting()).count() >= 3);
        pause(30);
        photo("47_director_battle");

        act("look through the eyes of somebody who fights", () -> {
            UUID id = bodies().stream().filter(body -> body.nemesisBrain().isFighting()).findFirst().orElse(bodies().get(0)).rival().id();
            if (!DirectorProbe.chosen().contains(id)) {
                DirectorProbe.key(GLFW.GLFW_KEY_ESCAPE);
                DirectorProbe.click(chestOf(Rivals.get(server()).byId(id).appearance().name()), 0);
            }
            DirectorProbe.key(GLFW.GLFW_KEY_V);
        });
        step("this is what he sees", 30, () -> MC.getCameraEntity() != MC.player && MC.getCameraEntity() instanceof AbstractClientPlayer && DirectorProbe.hasBelt());
        pause(25);
        photo("48_his_view");
        pause(40);
        photo("49_his_view_later");
        act("with the menu", () -> DirectorProbe.key(GLFW.GLFW_KEY_H));
        pause(5);
        photo("49_his_view_with_menu");
        act("without it", () -> DirectorProbe.key(GLFW.GLFW_KEY_H));
        act("from behind", () -> DirectorProbe.key(GLFW.GLFW_KEY_F5));
        pause(5);
        photo("49_his_view_from_behind");
        act("back to myself", () -> DirectorProbe.key(GLFW.GLFW_KEY_V));
        step("my own view", 20, () -> MC.getCameraEntity() == MC.player && MC.options.getCameraType().isFirstPerson());
        onServer("a good place again", level -> player().teleportTo(level, 0.5, GROUND + 11, -7.5, 0.0F, 38.0F));
        act("fly without a pointer", () -> DirectorProbe.key(GLFW.GLFW_KEY_F));
        pause(10);
        act("no menu", () -> result(MC.screen == null && DirectorProbe.state().active(), "He flies like a spectator"));
        photo("50_flying_names");
        act("back to the menu", () -> DirectorProbe.fly(false));
        step("the menu is back", 20, DirectorProbe::isOpen);

        act("the tool for placing", () -> DirectorProbe.key(GLFW.GLFW_KEY_2));
        int[] before = {0};
        act("place one more", () -> {
            before[0] = bodies().size();
            DirectorProbe.click(Vec3.atBottomCenterOf(spot(-7, -1)), 0);
        });
        step("one more is there", 20, () -> bodies().size() == before[0] + 1);
        pause(10);
        act("labels of the page for placing", PhotoClient::checkDirectorLabels);
        photo("51_director_place");
        act("the tool for treasures", () -> DirectorProbe.key(GLFW.GLFW_KEY_4));
        pause(5);
        act("labels of the page for treasures", PhotoClient::checkDirectorLabels);
        act("leave", () -> DirectorProbe.press("leave"));
        step("everything is as before", 20, () -> !DirectorProbe.state().active() && MC.screen == null && MC.player.isCreative());
        onServer("the end of the battle", PhotoClient::clear);
    }

    /** Looks at the scene from outside. Only the picture changes, the player stays where he is. */
    private static void spectator(Vec3 from, Vec3 to) {
        act("watch from outside", () -> spectate(from, to));
    }

    private static void spectate(Vec3 from, Vec3 to) {
        ArmorStand camera = new ArmorStand(MC.level, from.x, from.y - 1.7, from.z);
        Vec3 way = to.subtract(from);
        float yaw = (float) Math.toDegrees(Math.atan2(way.z, way.x)) - 90.0F;
        float pitch = (float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance()));
        camera.moveTo(from.x, from.y - 1.7, from.z, yaw, pitch);
        camera.setYHeadRot(yaw);
        camera.yHeadRotO = yaw;
        MC.setCameraEntity(camera);
    }

    private static void openEditor(String why) {
        act("right-click" + why, () -> {
            MC.player.getInventory().selected = 0;
            MC.gameMode.interact(MC.player, nemesisOnClient(), InteractionHand.MAIN_HAND);
        });
        step("editor opens" + why, 20, () -> MC.screen instanceof NemesisEditorScreen);
    }

    private static void challenge() {
        act("use the challenge", () -> {
            MC.setScreen(null);
            MC.player.getInventory().selected = 1;
            BlockPos ground = BlockPos.containing(0.5, GROUND - 1, 4.5);
            MC.gameMode.useItemOn(MC.player, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(ground).add(0.0, 0.5, 0.0), Direction.UP, ground, false));
        });
    }

    // ------------------------------------------------------------------ The player at the screen

    /** Fights like somebody who does not think much: runs at him, jumps now and then, hits when the weapon is ready. */
    private static void play() {
        AbstractClientPlayer nemesis = nemesisOnClient();
        if (MC.player == null || nemesis == null || MC.screen != null) {
            return;
        }
        if (fleeing) {
            // In a curve, so he can be seen behind
            MC.player.setYRot(MC.player.getYRot() + 1.6F);
            MC.player.setXRot(0.0F);
            MC.options.keyUp.setDown(true);
            MC.options.keySprint.setDown(true);
            MC.options.keyJump.setDown(true);
            return;
        }
        if (!playing) {
            return;
        }
        lookAt(nemesis.position().add(0.0, 1.2, 0.0));
        double distance = nemesis.distanceTo(MC.player);
        MC.options.keyUp.setDown(distance > 2.4);
        MC.options.keySprint.setDown(distance > 4.0);
        MC.options.keyJump.setDown(distance < 4.5 && MC.player.tickCount % 26 < 3);
        MC.options.keyLeft.setDown(MC.player.tickCount / 30 % 3 == 0);
        if (MC.hitResult instanceof EntityHitResult hit && hit.getEntity() == nemesis && MC.player.getAttackStrengthScale(0.5F) > 0.95F) {
            MC.gameMode.attack(MC.player, nemesis);
            MC.player.swing(InteractionHand.MAIN_HAND);
            hitsGiven++;
        }
    }

    private static void release() {
        MC.options.keyUp.setDown(false);
        MC.options.keySprint.setDown(false);
        MC.options.keyJump.setDown(false);
        MC.options.keyLeft.setDown(false);
    }

    /** Notes from where a hit came, on the screen of the one who was hit. */
    private static void measure() {
        AbstractClientPlayer nemesis = nemesisOnClient();
        if (!playing || nemesis == null || MC.player == null) {
            lastSeen = null;
            return;
        }
        Vec3 eye = nemesis.getEyePosition();
        GAPS[1] = GAPS[0];
        GAPS[0] = Math.sqrt(MC.player.getBoundingBox().distanceToSqr(eye));
        if (lastSeen != null) {
            fastestStep = Math.max(fastestStep, nemesis.position().subtract(lastSeen).horizontalDistance());
        }
        lastSeen = nemesis.position();
        int hurt = MC.player.hurtTime;
        if (hurt > lastHurt) {
            hitsTaken++;
            // The message about the hit may arrive just before or just after the movement of the same moment
            farthestHit = Math.max(farthestHit, Math.min(GAPS[0], GAPS[1]));
        }
        lastHurt = hurt;
    }

    private static void lookAt(Vec3 point) {
        Vec3 way = point.subtract(MC.player.getEyePosition());
        MC.player.setYRot((float) Math.toDegrees(Math.atan2(way.z, way.x)) - 90.0F);
        MC.player.setXRot((float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())));
    }

    // ------------------------------------------------------------------ Stage

    private static void createWorld() {
        GameRules rules = new GameRules();
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
        rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
        LevelSettings settings = new LevelSettings("Photo", GameType.CREATIVE, false, Difficulty.NORMAL, true, rules, WorldDataConfiguration.DEFAULT);
        MC.createWorldOpenFlows().createFreshLevel("photo", settings, new WorldOptions(1L, false, false),
                registries -> registries.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions());
    }

    /** He only stands there. */
    private static NemesisPlayer statue(ServerLevel level, double x, double z, Appearance appearance) {
        NemesisPlayer nemesis = Rivals.get(level.getServer()).summon(level, new Vec3(x, GROUND, z), null);
        nemesis.getInventory().clearContent();
        nemesis.rival().setGear(new net.minecraft.nbt.ListTag());
        dress(nemesis.rival(), appearance);
        nemesis.legs().face(180.0F, 0.0F);
        return nemesis;
    }

    private static void dress(Rival rival, Appearance appearance) {
        rival.setAppearance(appearance);
        ModNetwork.tellEveryone(server(), rival);
        NemesisPlayer body = Rivals.get(server()).body(rival);
        body.refreshDisplayName();
        body.refreshTabListName();
    }

    private static void wear(NemesisPlayer nemesis, ItemStack... gear) {
        nemesis.getInventory().clearContent();
        Arena.fill(nemesis, gear);
        nemesis.rival().setGear(StarterGear.capture(nemesis.getInventory()));
        nemesis.hands().backpack().forget();
        nemesis.hands().backpack().dress();
    }

    private static void clear(ServerLevel level) {
        Rivals rivals = Rivals.get(level.getServer());
        List.copyOf(rivals.all()).forEach(rivals::forget);
        List<Entity> old = new ArrayList<>();
        level.getAllEntities().forEach(entity -> {
            if (entity instanceof ItemEntity) {
                old.add(entity);
            }
        });
        old.forEach(Entity::discard);
    }

    private static void camera(double x, double z, float yaw, float pitch) {
        onServer("camera", level -> player().teleportTo(level, x, GROUND, z, yaw, pitch));
        pause(20);
    }

    private static void copySkin(String name) {
        ResourceLocation source = new ResourceLocation("textures/entity/player/" + name + ".png");
        String file = name.substring(name.indexOf('/') + 1) + ".png";
        try (InputStream in = MC.getResourceManager().open(source)) {
            Files.copy(in, SkinLoader.folder().resolve(file), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean ready(String skin) {
        SkinLoader.Skin loaded = SkinLoader.get(skin);
        if (loaded.state() == SkinLoader.State.FAILED) {
            // Somebody may have asked before the file was there
            SkinLoader.forget(skin);
        }
        return loaded.state() == SkinLoader.State.READY;
    }

    /** No label of the open screen may be wider than its button, in any language of the mod. */
    private static void checkLabels() {
        for (String language : new String[]{"en_us", "de_de"}) {
            JsonObject texts = texts(language);
            List<String> tooWide = new ArrayList<>();
            for (GuiEventListener child : MC.screen.children()) {
                if (child instanceof Button button && button.getMessage().getContents() instanceof TranslatableContents label && texts.has(label.getKey())) {
                    String text = texts.get(label.getKey()).getAsString();
                    if (MC.font.width(text) > button.getWidth() - 4) {
                        tooWide.add(text);
                    }
                }
            }
            result(tooWide.isEmpty(), "All button labels of " + MC.screen.getClass().getSimpleName() + " fit in " + language + (tooWide.isEmpty() ? "" : ", except " + tooWide));
        }
    }

    private static JsonObject texts(String language) {
        try (Reader reader = MC.getResourceManager().openAsReader(ProjectNemesis.id("lang/" + language + ".json"))) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ Access

    private static MinecraftServer server() {
        return MC.getSingleplayerServer();
    }

    private static ServerPlayer player() {
        return server().getPlayerList().getPlayers().stream().filter(player -> !(player instanceof NemesisPlayer)).findFirst().orElseThrow();
    }

    private static List<NemesisPlayer> bodies() {
        return Rivals.get(server()).bodies();
    }

    private static AbstractClientPlayer nemesisOnClient() {
        return MC.level == null ? null : MC.level.players().stream().filter(player -> player != MC.player && player.isAlive()).findFirst().orElse(null);
    }

    private static NemesisPlayer nemesisOnServer() {
        List<NemesisPlayer> bodies = bodies();
        return bodies.isEmpty() ? null : bodies.get(0);
    }

    private static Rival rival() {
        return Rivals.get(server()).all().get(0);
    }

    private static EditBox box(int index) {
        return MC.screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).skip(index).findFirst().orElseThrow();
    }

    private static void press(String key) {
        Component label = Component.translatable("gui.projectnemesis." + key);
        MC.screen.children().stream().filter(child -> child instanceof Button button && button.getMessage().equals(label))
                .map(Button.class::cast).findFirst().orElseThrow().onPress();
    }

    private static Button helpButton() {
        return MC.screen.children().stream().filter(child -> child instanceof Button button && button.getMessage().getString().equals("?"))
                .map(Button.class::cast).findFirst().orElseThrow();
    }

    /** The virtual screen has no real mouse, so the position is written directly. Works with the names of the test environment. */
    private static void moveMouse(int guiX, int guiY) {
        double scale = MC.getWindow().getGuiScale();
        try {
            for (String field : new String[]{"xpos", "ypos"}) {
                Field position = MouseHandler.class.getDeclaredField(field);
                position.setAccessible(true);
                position.setDouble(MC.mouseHandler, (field.equals("xpos") ? guiX : guiY) * scale);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void click(int slot, int button, ClickType type) {
        MC.gameMode.handleInventoryMouseClick(MC.player.containerMenu.containerId, slot, button, type, MC.player);
    }

    // ------------------------------------------------------------------ Steps

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (!ACTIVE) {
            return;
        }
        if (event.phase == TickEvent.Phase.START) {
            play();
            return;
        }
        measure();
        if (STEPS.isEmpty()) {
            script();
        }
        if (current >= STEPS.size()) {
            return;
        }
        Step step = STEPS.get(current);
        if (age++ == 0) {
            since = System.currentTimeMillis();
        }
        boolean done = false;
        try {
            done = step.done().getAsBoolean();
        } catch (RuntimeException e) {
            ProjectNemesis.LOGGER.error("[Photo] {}", step.name(), e);
            result(false, step.name() + ": " + e);
            done = true;
        }
        if (!done && System.currentTimeMillis() - since > step.seconds() * 1000L) {
            result(false, "Not finished after " + step.seconds() + " seconds: " + step.name());
            done = true;
        }
        if (done) {
            current++;
            age = 0;
            if (current == STEPS.size()) {
                finish();
            }
        }
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            frames++;
        }
    }

    private static void step(String name, int seconds, BooleanSupplier done) {
        STEPS.add(new Step(name, seconds, done));
    }

    private static void act(String name, Runnable action) {
        step(name, 60, () -> {
            action.run();
            return true;
        });
    }

    private static void pause(int ticks) {
        step("pause", 120, () -> age > ticks);
    }

    private static void onServer(String name, Consumer<ServerLevel> job) {
        step(name, 60, () -> {
            if (age == 1) {
                runningJobs++;
                server().execute(() -> {
                    try {
                        job.accept(server().overworld());
                    } catch (RuntimeException e) {
                        ProjectNemesis.LOGGER.error("[Photo] server job {}", name, e);
                        MC.execute(() -> result(false, "Server job " + name + ": " + e));
                    } finally {
                        runningJobs--;
                    }
                });
                return false;
            }
            return runningJobs == 0;
        });
        pause(12);
    }

    /** Waits for two finished frames, so the picture shows the current state. */
    private static void photo(String name) {
        long[] start = {0};
        step("photo " + name, 60, () -> {
            if (age == 1) {
                start[0] = frames;
                MC.options.hideGui = MC.screen == null && !name.contains("tool") && !name.contains("names") && !name.contains("duel");
                if (name.contains("help")) {
                    moveMouse(helpButton().getX() + 7, helpButton().getY() + 7);
                } else {
                    // In front of his face, where no button is
                    moveMouse(MC.getWindow().getGuiScaledWidth() / 2 + 107, MC.getWindow().getGuiScaledHeight() / 2 - 26);
                }
            }
            if (frames < start[0] + 3) {
                return false;
            }
            Screenshot.grab(MC.gameDirectory, name + ".png", MC.getMainRenderTarget(), message -> { });
            return true;
        });
    }

    private static void result(boolean ok, String text) {
        RESULTS.add((ok ? "OK      " : "FAILED  ") + text);
        ProjectNemesis.LOGGER.info("[Photo] {}", RESULTS.get(RESULTS.size() - 1));
    }

    private static void note(String text) {
        RESULTS.add("NOTE    " + text);
        ProjectNemesis.LOGGER.info("[Photo] {}", text);
    }

    private static void finish() {
        result(true, "All " + STEPS.size() + " steps were reached");
        try {
            Files.write(Path.of("result.txt"), RESULTS, StandardCharsets.UTF_8);
        } catch (IOException e) {
            ProjectNemesis.LOGGER.error("Could not write the results", e);
        }
        MC.stop();
    }
}
