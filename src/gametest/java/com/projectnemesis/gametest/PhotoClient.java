package com.projectnemesis.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.client.SkinLoader;
import com.projectnemesis.client.screen.GearScreen;
import com.projectnemesis.client.screen.NemesisEditorScreen;
import com.projectnemesis.customization.Appearance;
import com.projectnemesis.customization.GearMenu;
import com.projectnemesis.entity.NemesisEntity;
import com.projectnemesis.registry.ModEntities;
import com.projectnemesis.registry.ModItems;
import com.projectnemesis.registry.ModSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.RegistryObject;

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
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Plays through the visible parts in the real client and takes pictures: his look, his poses and the whole editor from
 * the right-click to the finished copy. Starts only with ./gradlew runPhotoClient.
 * Results: run-photo/result.txt and run-photo/screenshots.
 */
@Mod.EventBusSubscriber(modid = ProjectNemesis.MOD_ID, value = Dist.CLIENT)
public final class PhotoClient {
    private static final boolean ACTIVE = Boolean.getBoolean("projectnemesis.photo");
    private static final Minecraft MC = Minecraft.getInstance();
    private static final int GROUND = -60;
    private static final int NOON = 5000;
    private static final int MIDNIGHT = 18000;

    private record Step(String name, int seconds, BooleanSupplier done) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> RESULTS = new ArrayList<>();
    private static int current;
    private static int age;
    private static long since;
    private static long frames;
    private static volatile int runningJobs;

    private PhotoClient() {
    }

    // ------------------------------------------------------------------ The script

    private static void script() {
        step("title screen", 300, () -> MC.screen instanceof TitleScreen && MC.getOverlay() == null);
        act("sounds", PhotoClient::checkSounds);
        act("create world", PhotoClient::createWorld);
        step("enter world", 300, () -> MC.player != null && MC.level != null && MC.screen == null && server() != null
                && !server().getPlayerList().getPlayers().isEmpty());
        pause(60);

        look();
        editor();
        chase();
        pause(10);
    }

    private static void look() {
        onServer("line-up", level -> {
            float[] angles = {0.0F, 40.0F, 130.0F, 180.0F};
            for (int i = 0; i < angles.length; i++) {
                statue(level, i * 2.2 - 3.3, 6.0, angles[i]);
            }
        });
        camera(0.0, 0.0, 0.0F, 4.0F);
        photo("01_look_by_day");
        time(MIDNIGHT);
        photo("02_look_by_night");
        time(NOON);

        onServer("fighting pose", level -> {
            clear(level);
            float[] angles = {20.0F, -35.0F, 90.0F, 200.0F};
            for (int i = 0; i < angles.length; i++) {
                NemesisEntity nemesis = statue(level, i * 2.2 - 3.3, 6.0, angles[i]);
                nemesis.setAggressive(true);
                if (i > 0) {
                    nemesis.setGear(EquipmentSlot.MAINHAND, new ItemStack(i == 1 ? Items.IRON_SWORD : Items.DIAMOND_AXE));
                }
            }
        });
        photo("03_fighting_pose_by_day");
        time(MIDNIGHT);
        photo("04_fighting_pose_by_night");
        time(NOON);

        onServer("armor and skins", level -> {
            clear(level);
            NemesisEntity armored = statue(level, -3.3, 6.0, 25.0F);
            dress(armored);
            NemesisEntity armoredBack = statue(level, -1.1, 6.0, 200.0F);
            dress(armoredBack);
            NemesisEntity wide = statue(level, 1.1, 6.0, 0.0F);
            wide.setAppearance(new Appearance("Steve", "gold", true, "file:steve.png", Appearance.Arms.AUTO));
            NemesisEntity slim = statue(level, 3.3, 6.0, -25.0F);
            slim.setAppearance(new Appearance("Alex", "#FF5555", true, "file:alex.png", Appearance.Arms.AUTO));
            slim.setAggressive(true);
            slim.setGear(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        });
        act("skin files", () -> {
            copySkin("wide/steve");
            copySkin("slim/alex");
        });
        step("skins loaded", 20, () -> ready("file:steve.png") && ready("file:alex.png"));
        act("arms are recognized", () -> {
            result(!SkinLoader.get("file:steve.png").isSlim(Appearance.Arms.AUTO), "Steve has wide arms");
            result(SkinLoader.get("file:alex.png").isSlim(Appearance.Arms.AUTO), "Alex has slim arms");
        });
        photo("05_armor_and_skins_with_names");
    }

    /** No statue this time: he sees the player, comes running and hits him. */
    private static void chase() {
        boolean[] alerted = {false};
        act("listen", () -> MC.getSoundManager().addListener((sound, events) ->
                alerted[0] |= sound.getLocation().equals(ModSounds.NEMESIS_ALERT.getId())));
        onServer("he comes", level -> {
            clear(level);
            player().getInventory().clearContent();
            player().setGameMode(GameType.SURVIVAL);
            NemesisEntity nemesis = statue(level, 0.0, 14.0, 0.0F);
            nemesis.setNoAi(false);
            nemesis.setGear(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        });
        step("he is close", 30, () -> nemesisOnClient() != null && nemesisOnClient().distanceTo(MC.player) < 7.0F);
        photo("15_chase");
        step("he hits", 30, () -> MC.player.getHealth() < MC.player.getMaxHealth());
        photo("16_first_hit");
        act("alert sound", () -> result(alerted[0], "The player hears that he was found"));
        onServer("stop the fight", level -> {
            clear(level);
            player().setGameMode(GameType.CREATIVE);
        });
    }

    /** The way a player goes: tool in hand, right-click, type, save, gear, use for new ones, spawn a new one. */
    private static void editor() {
        onServer("one Nemesis and a tool", level -> {
            clear(level);
            statue(level, 0.0, 3.0, 0.0F);
            ServerPlayer player = player();
            player.getInventory().clearContent();
            player.getInventory().setItem(0, new ItemStack(ModItems.NEMESIS_TOOL.get()));
            player.getInventory().setItem(1, new ItemStack(ModItems.NEMESIS_SPAWN_EGG.get()));
            player.getInventory().setItem(9, new ItemStack(Items.DIAMOND_CHESTPLATE));
            player.getInventory().setItem(10, new ItemStack(Items.IRON_HELMET));
            player.getInventory().setItem(11, new ItemStack(Items.GOLDEN_APPLE, 8));
            player.getInventory().setItem(12, new ItemStack(Items.NETHERITE_SWORD));
        });
        step("client sees him", 20, () -> nemesisOnClient() != null && MC.player.getMainHandItem().is(ModItems.NEMESIS_TOOL.get()));
        photo("06_tool_in_hand");
        act("right-click", () -> MC.gameMode.interact(MC.player, nemesisOnClient(), InteractionHand.MAIN_HAND));
        step("editor opens", 20, () -> MC.screen instanceof NemesisEditorScreen);
        act("labels fit", PhotoClient::checkLabels);
        photo("07_editor_own_look");

        act("type", () -> {
            box(0).setValue("Varok");
            box(1).setValue("#FF5555");
            box(2).setValue("<img src=\"file:steve.png\">");
        });
        step("preview shows the skin", 20, () -> nemesisOnClient().getSkin().equals("file:steve.png"));
        photo("08_editor_with_skin");
        photo("08_editor_with_help");
        act("server does not know yet", () -> result(nemesisOnServer().getSkin().isEmpty(), "The preview stays on the client until it is saved"));
        act("save", () -> press("save"));
        step("server has it", 20, () -> nemesisOnServer().getSkin().equals("file:steve.png")
                && "Varok".equals(nemesisOnServer().getName().getString()) && MC.screen == null);

        act("open again", () -> MC.gameMode.interact(MC.player, nemesisOnClient(), InteractionHand.MAIN_HAND));
        step("editor opens again", 20, () -> MC.screen instanceof NemesisEditorScreen);
        act("fields are filled in", () -> result(box(0).getValue().equals("Varok") && box(1).getValue().equals("#FF5555")
                && box(2).getValue().equals("file:steve.png"), "The editor shows the saved values"));
        act("bad input", () -> {
            box(1).setValue("no color");
            box(2).setValue("this is nothing");
        });
        photo("09_editor_bad_input");
        act("cancel", () -> press("cancel"));
        step("preview is undone", 20, () -> MC.screen == null && nemesisOnClient().getSkin().equals("file:steve.png"));

        act("open for gear", () -> MC.gameMode.interact(MC.player, nemesisOnClient(), InteractionHand.MAIN_HAND));
        step("editor opens for gear", 20, () -> MC.screen instanceof NemesisEditorScreen);
        act("press gear", () -> press("gear"));
        step("gear opens", 20, () -> MC.screen instanceof GearScreen);
        photo("10_gear_empty");
        act("shift-click everything", () -> {
            int firstPlayerSlot = GearMenu.GEAR_SLOTS.size() + NemesisEntity.BAG_SIZE;
            for (int i = 0; i < 3; i++) {
                click(firstPlayerSlot + i, ClickType.QUICK_MOVE);
            }
            click(firstPlayerSlot + 3, ClickType.PICKUP);
            click(GearMenu.GEAR_SLOTS.indexOf(EquipmentSlot.MAINHAND), ClickType.PICKUP);
        });
        step("server has the gear", 20, () -> nemesisOnServer().getMainHandItem().is(Items.NETHERITE_SWORD)
                && nemesisOnServer().getItemBySlot(EquipmentSlot.CHEST).is(Items.DIAMOND_CHESTPLATE)
                && nemesisOnServer().getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET)
                && nemesisOnServer().getBag().countItem(Items.GOLDEN_APPLE) == 8);
        photo("11_gear_filled");
        act("close", () -> MC.screen.onClose());

        act("open for template", () -> MC.gameMode.interact(MC.player, nemesisOnClient(), InteractionHand.MAIN_HAND));
        step("editor opens for template", 20, () -> MC.screen instanceof NemesisEditorScreen);
        act("press use for new ones", () -> press("use_for_new_ones"));
        pause(20);
        photo("12_editor_with_gear");
        act("close editor", () -> press("cancel"));

        onServer("remove him", PhotoClient::clear);
        step("he is gone", 20, () -> nemesisOnClient() == null);
        act("use the egg", () -> {
            MC.player.getInventory().selected = 1;
            BlockPos ground = BlockPos.containing(0.0, GROUND - 1, 4.0);
            MC.gameMode.useItemOn(MC.player, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(ground).add(0.0, 0.5, 0.0), Direction.UP, ground, false));
        });
        step("a new one appears", 20, () -> nemesisOnClient() != null && nemesisOnServer() != null);
        act("he starts like the template", () -> {
            NemesisEntity fresh = nemesisOnServer();
            result(fresh.getAppearance().equals(new Appearance("Varok", "#FF5555", false, "file:steve.png", Appearance.Arms.AUTO)),
                    "A new one has the same name and skin: " + fresh.getAppearance());
            result(fresh.getMainHandItem().is(Items.NETHERITE_SWORD) && fresh.getBag().countItem(Items.GOLDEN_APPLE) == 8, "A new one has the same gear");
        });
        photo("13_new_one_from_egg");

        // Needs the internet, so a failure is only noted.
        act("skin of a real player", () -> SkinLoader.get("Notch"));
        step("answer for the player skin", 40, () -> SkinLoader.get("Notch").state() != SkinLoader.State.LOADING);
        act("note the answer", () -> note("Skin of Notch: " + SkinLoader.get("Notch").state() + ", " + SkinLoader.get("Notch").message().getString()));
        act("wear it", () -> onServerNow(level -> nemesisOnServer().setAppearance(
                new Appearance("Notch", "aqua", true, "Notch", Appearance.Arms.AUTO))));
        pause(20);
        photo("14_player_skin");
        act("private addresses", () -> SkinLoader.get("http://127.0.0.1/skin.png"));
        step("private address is refused", 20, () -> SkinLoader.get("http://127.0.0.1/skin.png").state() == SkinLoader.State.FAILED);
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

    /** Stands still at x, z in front of the camera. At angle 0 he looks at the camera. */
    private static NemesisEntity statue(ServerLevel level, double x, double z, float angle) {
        NemesisEntity nemesis = ModEntities.NEMESIS.get().create(level);
        float yaw = 180.0F + angle;
        nemesis.moveTo(x, GROUND, z, yaw, 0.0F);
        nemesis.setYHeadRot(yaw);
        nemesis.setYBodyRot(yaw);
        nemesis.setNoAi(true);
        level.addFreshEntity(nemesis);
        return nemesis;
    }

    private static void dress(NemesisEntity nemesis) {
        nemesis.setGear(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        nemesis.setGear(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
        nemesis.setGear(EquipmentSlot.LEGS, new ItemStack(Items.IRON_LEGGINGS));
        nemesis.setGear(EquipmentSlot.FEET, new ItemStack(Items.GOLDEN_BOOTS));
        nemesis.setGear(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_SWORD));
    }

    private static void clear(ServerLevel level) {
        List<Entity> old = new ArrayList<>();
        level.getAllEntities().forEach(entity -> {
            if (entity instanceof NemesisEntity) {
                old.add(entity);
            }
        });
        old.forEach(Entity::discard);
    }

    private static void camera(double x, double z, float yaw, float pitch) {
        onServer("camera", level -> player().teleportTo(level, x, GROUND, z, yaw, pitch));
        pause(20);
    }

    private static void time(int ticks) {
        onServer("time of day", level -> level.setDayTime(ticks));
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
            // The renderer may have asked before the file was there.
            SkinLoader.forget(skin);
        }
        return loaded.state() == SkinLoader.State.READY;
    }

    /** No label of the editor may be wider than its button, in any language of the mod. */
    private static void checkLabels() {
        for (String language : new String[]{"en_us", "de_de"}) {
            JsonObject texts;
            try (Reader reader = MC.getResourceManager().openAsReader(ProjectNemesis.id("lang/" + language + ".json"))) {
                texts = JsonParser.parseReader(reader).getAsJsonObject();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            List<String> tooWide = new ArrayList<>();
            for (GuiEventListener child : MC.screen.children()) {
                if (child instanceof Button button && button.getMessage().getContents() instanceof TranslatableContents label) {
                    String text = texts.get(label.getKey()).getAsString();
                    if (MC.font.width(text) > button.getWidth() - 4) {
                        tooWide.add(text);
                    }
                }
            }
            result(tooWide.isEmpty(), "All button labels fit in " + language + (tooWide.isEmpty() ? "" : ", except " + tooWide));
        }
    }

    private static void checkSounds() {
        for (RegistryObject<SoundEvent> sound : List.of(ModSounds.NEMESIS_AMBIENT, ModSounds.NEMESIS_ALERT, ModSounds.NEMESIS_HURT, ModSounds.NEMESIS_DEATH)) {
            WeighedSoundEvents events = MC.getSoundManager().getSoundEvent(sound.getId());
            Sound file = events == null ? SoundManager.EMPTY_SOUND : events.getSound(RandomSource.create());
            result(file != SoundManager.EMPTY_SOUND && events.getSubtitle() != null, "Sound " + sound.getId() + " plays " + file.getLocation());
        }
    }

    // ------------------------------------------------------------------ Access

    private static MinecraftServer server() {
        return MC.getSingleplayerServer();
    }

    private static ServerPlayer player() {
        return server().getPlayerList().getPlayers().get(0);
    }

    private static NemesisEntity nemesisOnClient() {
        return MC.level == null ? null : first(MC.level.entitiesForRendering());
    }

    private static NemesisEntity nemesisOnServer() {
        return first(server().overworld().getAllEntities());
    }

    private static NemesisEntity first(Iterable<Entity> entities) {
        for (Entity entity : entities) {
            if (entity instanceof NemesisEntity nemesis && nemesis.isAlive()) {
                return nemesis;
            }
        }
        return null;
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

    private static void click(int slot, ClickType type) {
        MC.gameMode.handleInventoryMouseClick(MC.player.containerMenu.containerId, slot, 0, type, MC.player);
    }

    // ------------------------------------------------------------------ Steps

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (!ACTIVE || event.phase != TickEvent.Phase.END) {
            return;
        }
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
                onServerNow(job);
                return false;
            }
            return runningJobs == 0;
        });
        pause(20);
    }

    private static void onServerNow(Consumer<ServerLevel> job) {
        runningJobs++;
        server().execute(() -> {
            try {
                job.accept(server().overworld());
            } catch (RuntimeException e) {
                ProjectNemesis.LOGGER.error("[Photo] server job", e);
                MC.execute(() -> result(false, "Server job: " + e));
            } finally {
                runningJobs--;
            }
        });
    }

    /** Waits for two finished frames, so the picture shows the current state. */
    private static void photo(String name) {
        long[] start = {0};
        step("photo " + name, 60, () -> {
            if (age == 1) {
                start[0] = frames;
                MC.options.hideGui = MC.screen == null && !name.contains("tool") && !name.contains("names");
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
