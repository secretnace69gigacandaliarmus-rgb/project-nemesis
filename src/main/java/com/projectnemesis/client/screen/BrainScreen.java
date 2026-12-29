package com.projectnemesis.client.screen;

import com.projectnemesis.brain.BrainReport;
import com.projectnemesis.networking.EditorActionPacket;
import com.projectnemesis.networking.ModNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Shows what is going on in his head: what he is doing, what he has learned about whom, and how his chances change. */
public class BrainScreen extends Screen {
    private static final int LINE = 10;
    private static final int LIST_TOP = 62;
    private static final int LIST_BOTTOM = NemesisEditorScreen.HEIGHT - 32;
    private static final int LIST_WIDTH = NemesisEditorScreen.WIDTH - 26;
    private static final int REFRESH_TICKS = 20;
    /** Before that many imagined fights a chance to win would only be a guess. */
    private static final int ENOUGH_FIGHTS = 60;
    private static final int TITLE_COLOR = 0xFFD070;
    private static final int BAR_BACK = 0xFF30303C;
    private static final int BAR_FIRST = 0xFF7A4A4A;
    private static final int BAR_NOW = 0xFF4FA85A;

    /** One line of the list. {@code bar} below zero means that it has none. */
    private record Line(FormattedCharSequence text, int color, int indent, float first, float now) {
    }

    private final Screen back;
    private final UUID id;
    private final String name;
    private CompoundTag report;
    private final List<Line> lines = new ArrayList<>();
    private int left;
    private int top;
    private double scroll;
    private int age;

    BrainScreen(Screen back, UUID id, String name, CompoundTag report) {
        super(Component.translatable("gui.projectnemesis.brain.title", name));
        this.back = back;
        this.id = id;
        this.name = name;
        this.report = report;
    }

    boolean isAbout(UUID other) {
        return this.id.equals(other);
    }

    void update(CompoundTag report) {
        this.report = report;
        if (this.back instanceof NemesisEditorScreen editor) {
            editor.setReport(report);
        }
        this.fill();
    }

    @Override
    protected void init() {
        this.left = (this.width - NemesisEditorScreen.WIDTH) / 2;
        this.top = (this.height - NemesisEditorScreen.HEIGHT) / 2;
        int y = this.top + NemesisEditorScreen.HEIGHT - 25;
        this.addRenderableWidget(Button.builder(NemesisEditorScreen.text("back"), button -> this.onClose()).bounds(this.left + 10, y, 92, 20).build());
        this.addRenderableWidget(Button.builder(NemesisEditorScreen.text("send_away"), button -> this.ask("send_away", EditorActionPacket.Action.SEND_AWAY))
                .bounds(this.left + 112, y, 92, 20).tooltip(NemesisEditorScreen.tooltip("send_away")).build());
        this.addRenderableWidget(Button.builder(NemesisEditorScreen.text("forget"), button -> this.ask("forget", EditorActionPacket.Action.FORGET))
                .bounds(this.left + 214, y, 92, 20).tooltip(NemesisEditorScreen.tooltip("forget")).build());
        this.fill();
    }

    private void ask(String key, EditorActionPacket.Action action) {
        Minecraft.getInstance().setScreen(new ConfirmScreen(yes -> {
            if (yes) {
                ModNetwork.sendToServer(new EditorActionPacket(this.id, action));
                Minecraft.getInstance().setScreen(null);
            } else {
                Minecraft.getInstance().setScreen(this);
            }
        }, NemesisEditorScreen.text(key), Component.translatable("gui.projectnemesis." + key + ".question", this.name)));
    }

    // ------------------------------------------------------------------ Content

    private static MutableComponent text(String key, Object... args) {
        return Component.translatable("gui.projectnemesis.brain." + key, args);
    }

    private static int percent(float share) {
        return Math.round(share * 100.0F);
    }

    private void add(Component text, int color, int indent) {
        this.add(text, color, indent, -1.0F, -1.0F);
    }

    private void add(Component text, int color, int indent, float first, float now) {
        boolean start = true;
        for (FormattedCharSequence part : this.font.split(text, LIST_WIDTH - indent - 8)) {
            this.lines.add(new Line(part, color, start ? indent : indent + 6, -1.0F, -1.0F));
            start = false;
        }
        if (now >= 0.0F) {
            this.lines.add(new Line(FormattedCharSequence.EMPTY, 0, indent, first, now));
        }
    }

    private void fill() {
        this.lines.clear();
        ListTag players = this.report.getList("Players", Tag.TAG_COMPOUND);
        ListTag mobs = this.report.getList("Mobs", Tag.TAG_COMPOUND);
        if (players.isEmpty() && mobs.isEmpty()) {
            this.add(text("nothing"), NemesisEditorScreen.TEXT, 0);
        }
        for (Tag entry : players) {
            this.addPlayer((CompoundTag) entry);
        }
        if (!mobs.isEmpty()) {
            this.add(text("mobs"), TITLE_COLOR, 0);
            for (Tag entry : mobs) {
                this.addMob((CompoundTag) entry);
            }
        }
        ListTag diary = this.report.getList("Diary", Tag.TAG_COMPOUND);
        if (!diary.isEmpty()) {
            this.add(text("diary"), TITLE_COLOR, 0);
            for (Tag entry : diary) {
                this.add(BrainReport.diaryLine((CompoundTag) entry), NemesisEditorScreen.LABEL, 4);
            }
        }
        this.scroll = Mth.clamp(this.scroll, 0.0, this.maxScroll());
    }

    private void addPlayer(CompoundTag p) {
        this.add(text("player", p.getString("Name")), TITLE_COLOR, 0);
        this.add(text("fights", p.getInt("Fights"), p.getInt("Wins"), p.getInt("Losses")), NemesisEditorScreen.TEXT, 4);
        this.addChance(p);
        List<CompoundTag> habits = new ArrayList<>();
        for (Tag entry : p.getList("Habits", Tag.TAG_COMPOUND)) {
            CompoundTag habit = (CompoundTag) entry;
            if (!habit.getString("Sure").equals("UNKNOWN") && habit.getFloat("Rate") >= 0.02F) {
                habits.add(habit);
            }
        }
        // What is unusual about this player comes first
        habits.sort(Comparator.comparingDouble(h -> -Math.abs(h.getFloat("Rate") - h.getFloat("Usual"))));
        if (!habits.isEmpty()) {
            this.add(text("distance", String.format(Locale.ROOT, "%.1f", p.getFloat("HitDistance"))), NemesisEditorScreen.TEXT, 4);
        }
        for (CompoundTag habit : habits) {
            boolean sure = habit.getString("Sure").equals("CONFIRMED") || habit.getString("Sure").equals("LIKELY");
            this.add(BrainReport.habitLine(habit), sure ? NemesisEditorScreen.TEXT : NemesisEditorScreen.LABEL, 4);
        }
    }

    private void addChance(CompoundTag p) {
        if (p.getInt("Dreams") > 0) {
            this.add(text("dreams", p.getInt("Dreams")), NemesisEditorScreen.TEXT, 4);
            this.add(text("chance", percent(p.getFloat("ChanceAtFirst")), percent(p.getFloat("Chance"))), NemesisEditorScreen.TEXT, 4,
                    p.getFloat("ChanceAtFirst"), p.getFloat("Chance"));
        }
    }

    private void addMob(CompoundTag m) {
        this.add(Component.empty().append(BrainReport.opponentName(m.getString("Key"))).append(m.getBoolean("Boss") ? text("boss") : Component.empty())
                .append(": ").append(text("fights", m.getInt("Fights"), m.getInt("Wins"), m.getInt("Losses"))), NemesisEditorScreen.TEXT, 4);
        MutableComponent facts = Component.empty();
        if (m.getFloat("Damage") > 0.0F) {
            facts.append(text("mob.damage", number(m.getFloat("Damage")))).append("  ");
        }
        if (m.getFloat("Shot") != 0.0F) {
            facts.append(m.getFloat("Shot") < 0.0F ? text("mob.shoots") : text("mob.shot", number(m.getFloat("Shot")))).append("  ");
        }
        if (m.getFloat("Area") > 0.0F) {
            facts.append(text("mob.area", number(m.getFloat("Area")))).append("  ");
        }
        facts.append(text("mob.speed", number(m.getFloat("Speed"))));
        this.add(facts, NemesisEditorScreen.LABEL, 10);
        this.addChance(m);
    }

    private static String number(float value) {
        return String.format(Locale.ROOT, value >= 10.0F ? "%.0f" : "%.1f", value);
    }

    // ------------------------------------------------------------------ Screen

    @Override
    public void tick() {
        if (this.age++ % REFRESH_TICKS == 0) {
            ModNetwork.sendToServer(new EditorActionPacket(this.id, EditorActionPacket.Action.STAND_STILL));
            ModNetwork.sendToServer(new EditorActionPacket(this.id, EditorActionPacket.Action.REFRESH));
        }
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(this.back);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private double maxScroll() {
        return Math.max(0, this.lines.size() * LINE - (LIST_BOTTOM - LIST_TOP - 6));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        this.scroll = Mth.clamp(this.scroll - amount * LINE * 2, 0.0, this.maxScroll());
        return true;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        int x = this.left + 10;
        graphics.fill(this.left, this.top, this.left + NemesisEditorScreen.WIDTH, this.top + NemesisEditorScreen.HEIGHT, NemesisEditorScreen.PANEL);
        graphics.renderOutline(this.left, this.top, NemesisEditorScreen.WIDTH, NemesisEditorScreen.HEIGHT, NemesisEditorScreen.PANEL_BORDER);
        graphics.drawString(this.font, this.title, x, this.top + 8, 0xFFFFFF);
        Component level = text("level", this.report.getInt("Level"), this.report.getInt("Reaction"));
        graphics.drawString(this.font, level, this.left + NemesisEditorScreen.WIDTH - 10 - this.font.width(level), this.top + 8, NemesisEditorScreen.LABEL);
        this.drawFitting(graphics, text("size", String.format(Locale.ROOT, "%,d", this.report.getInt("Instinct") + this.report.getInt("Learned")),
                this.report.getLong("Dreams")), this.top + 21, NemesisEditorScreen.TEXT);
        this.drawFitting(graphics, this.now(), this.top + 33, NemesisEditorScreen.TEXT);
        this.drawFitting(graphics, this.dream(), this.top + 45, this.report.contains("Dream") ? NemesisEditorScreen.WAITING : NemesisEditorScreen.LABEL);

        int listTop = this.top + LIST_TOP;
        int listBottom = this.top + LIST_BOTTOM;
        graphics.fill(x, listTop - 3, x + LIST_WIDTH + 6, listBottom, NemesisEditorScreen.PREVIEW_BACKGROUND);
        graphics.enableScissor(x, listTop - 1, x + LIST_WIDTH + 6, listBottom - 1);
        int y = listTop - (int) this.scroll;
        for (Line line : this.lines) {
            if (y > listTop - LINE && y < listBottom) {
                if (line.now >= 0.0F) {
                    this.drawBar(graphics, x + 4 + line.indent, y + 1, line.first, line.now);
                } else {
                    graphics.drawString(this.font, line.text, x + 4 + line.indent, y, line.color);
                }
            }
            y += LINE;
        }
        graphics.disableScissor();
        double max = this.maxScroll();
        if (max > 0.0) {
            int height = listBottom - listTop;
            int thumb = Math.max(12, height * height / (this.lines.size() * LINE));
            int at = listTop + (int) ((height - thumb) * this.scroll / max);
            graphics.fill(x + LIST_WIDTH + 3, at, x + LIST_WIDTH + 5, at + thumb, 0xFF8080A0);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    /** One line at the top. Long names make it narrower instead of running out of the window. */
    private void drawFitting(GuiGraphics graphics, Component line, int y, int color) {
        float room = NemesisEditorScreen.WIDTH - 20;
        float scale = Math.min(1.0F, room / Math.max(1, this.font.width(line)));
        graphics.pose().pushPose();
        graphics.pose().translate(this.left + 10, y + (1.0F - scale) * 4.0F, 0.0F);
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(this.font, line, 0, 0, color);
        graphics.pose().popPose();
    }

    /** The chance at the first meeting and the chance now, one above the other. */
    private void drawBar(GuiGraphics graphics, int x, int y, float first, float now) {
        int width = 200;
        graphics.fill(x, y, x + width, y + 7, BAR_BACK);
        graphics.fill(x, y, x + Math.round(width * Mth.clamp(now, 0.0F, 1.0F)), y + 7, BAR_NOW);
        graphics.fill(x, y + 5, x + Math.round(width * Mth.clamp(first, 0.0F, 1.0F)), y + 7, BAR_FIRST);
    }

    private Component now() {
        Component activity = Component.translatable("activity.projectnemesis." + this.report.getString("Activity").toLowerCase(Locale.ROOT));
        if (!this.report.contains("Prey")) {
            return text("now", activity);
        }
        int distance = this.report.getInt("PreyDistance");
        return distance < 0 ? text("now.elsewhere", activity, this.report.getString("Prey"))
                : text("now.prey", activity, this.report.getString("Prey"), distance);
    }

    private Component dream() {
        if (!this.report.contains("Dream")) {
            return text("awake");
        }
        CompoundTag dream = this.report.getCompound("Dream");
        if (dream.getInt("Fights") < ENOUGH_FIGHTS || dream.getFloat("Before") < 0.0F) {
            return text("dreaming.begin", BrainReport.opponentName(dream.getString("About")), dream.getInt("Fights"));
        }
        return text("dreaming", BrainReport.opponentName(dream.getString("About")), dream.getInt("Fights"), percent(dream.getFloat("Before")),
                percent(dream.getFloat("Now")));
    }
}
