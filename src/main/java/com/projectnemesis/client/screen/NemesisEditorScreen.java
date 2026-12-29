package com.projectnemesis.client.screen;

import com.projectnemesis.brain.plan.Personality;
import com.projectnemesis.client.SkinLoader;
import com.projectnemesis.customization.Appearance;
import com.projectnemesis.customization.SkinSource;
import com.projectnemesis.networking.EditorActionPacket;
import com.projectnemesis.networking.ModNetwork;
import com.projectnemesis.networking.OpenEditorPacket;
import com.projectnemesis.networking.SaveRivalPacket;
import com.projectnemesis.rival.Rival;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.entity.player.Player;

import java.util.Locale;
import java.util.UUID;

/** Changes name, skin and character of a Nemesis with a live preview, and leads to his gear and his brain. */
public class NemesisEditorScreen extends Screen {
    static final int WIDTH = 316;
    static final int HEIGHT = 230;
    private static final int FORM_WIDTH = 206;
    private static final int HALF = 101;
    private static final int BOX_HEIGHT = 16;
    private static final int BUTTON_HEIGHT = 20;

    static final int PANEL = 0xF0101018;
    static final int PANEL_BORDER = 0xFF5A5A70;
    static final int PREVIEW_BACKGROUND = 0x60000000;
    static final int LABEL = 0xA0A0A0;
    static final int TEXT = 0xE0E0E0;
    static final int GOOD = 0x55FF55;
    static final int WAITING = 0xFFFF55;
    static final int BAD = 0xFF5555;

    /** Wait until the player has stopped typing, otherwise every letter would start a download. */
    private static final int SKIN_PREVIEW_DELAY_TICKS = 12;
    static final int REMINDER_TICKS = 20;

    private final UUID id;
    private CompoundTag report;
    private boolean ownGear;

    private String name;
    private String color;
    private boolean nameVisible;
    private String skin;
    private Appearance.Arms arms;
    private Personality personality;

    private int left;
    private int top;
    private int age;
    private int skinPreviewDelay;
    private PreviewPlayer preview;
    private Button likeMe;

    public NemesisEditorScreen(OpenEditorPacket packet) {
        super(Component.translatable("gui.projectnemesis.editor"));
        this.id = packet.id();
        this.report = packet.report();
        this.ownGear = packet.ownGear();
        Appearance appearance = packet.appearance();
        this.name = appearance.name();
        this.color = appearance.color();
        this.nameVisible = appearance.nameVisible();
        this.skin = appearance.skin();
        this.arms = appearance.arms();
        this.personality = Personality.byName(packet.personality());
    }

    /** Called when the server allows editing, and again with fresh numbers while one of his screens is open. */
    public static void open(OpenEditorPacket packet) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        if (minecraft.screen instanceof BrainScreen brain && brain.isAbout(packet.id())) {
            brain.update(packet.report());
        } else if (minecraft.screen instanceof NemesisEditorScreen editor && editor.id.equals(packet.id())) {
            editor.report = packet.report();
            editor.ownGear = packet.ownGear();
            editor.updateButtons();
        } else {
            minecraft.setScreen(new NemesisEditorScreen(packet));
        }
    }

    CompoundTag report() {
        return this.report;
    }

    void setReport(CompoundTag report) {
        this.report = report;
    }

    // ------------------------------------------------------------------ Widgets

    @Override
    protected void init() {
        this.left = (this.width - WIDTH) / 2;
        this.top = (this.height - HEIGHT) / 2;
        int x = this.left + 10;
        if (this.preview == null && this.minecraft != null && this.minecraft.level != null) {
            this.preview = new PreviewPlayer(this.minecraft.level, this.current());
        }

        EditBox nameBox = this.addBox(x, 32, 140, "name", Appearance.MAX_NAME_LENGTH, this.name);
        nameBox.setHint(Component.literal(Rival.DEFAULT_NAME).withStyle(ChatFormatting.DARK_GRAY));
        nameBox.setResponder(value -> {
            this.name = value;
            this.showPreview();
        });

        EditBox colorBox = this.addBox(x + 148, 32, 58, "color", 16, this.color);
        colorBox.setResponder(value -> {
            this.color = value;
            colorBox.setTextColor(Appearance.parseColor(value) == null ? BAD : TEXT);
            this.showPreview();
        });

        this.addRenderableWidget(CycleButton.onOffBuilder(this.nameVisible)
                .withTooltip(value -> tooltip("name_visible"))
                .create(x, this.top + 52, FORM_WIDTH, BUTTON_HEIGHT, text("name_visible"), (button, value) -> this.nameVisible = value));

        EditBox skinBox = this.addBox(x, 90, FORM_WIDTH - 44, "skin", SkinSource.MAX_LENGTH, this.skin);
        skinBox.setHint(text("skin.hint").withStyle(ChatFormatting.DARK_GRAY));
        skinBox.setResponder(value -> {
            this.skin = value;
            this.skinPreviewDelay = SKIN_PREVIEW_DELAY_TICKS;
        });
        this.addRenderableWidget(Button.builder(text("my_skin"), button -> skinBox.setValue(Minecraft.getInstance().getUser().getName()))
                .bounds(x + FORM_WIDTH - 40, this.top + 88, 40, BUTTON_HEIGHT).tooltip(tooltip("my_skin")).build());

        this.addRenderableWidget(CycleButton.<Appearance.Arms>builder(value -> text("arms." + value.name().toLowerCase(Locale.ROOT)))
                .withValues(Appearance.Arms.values())
                .withInitialValue(this.arms)
                .create(x, this.top + 132, HALF, BUTTON_HEIGHT, text("arms"), (button, value) -> {
                    this.arms = value;
                    this.showPreview();
                }));
        this.addRenderableWidget(CycleButton.<Personality>builder(value -> Component.translatable(personalityKey(value)))
                .withValues(Personality.values())
                .withInitialValue(this.personality)
                .displayOnlyValue()
                .withTooltip(value -> Tooltip.create(Component.translatable(personalityKey(value) + ".tooltip")))
                .create(x + HALF + 4, this.top + 132, HALF, BUTTON_HEIGHT, text("personality"), (button, value) -> this.personality = value));
        // The examples have a place of their own. On the text field they would cover the preview while typing.
        this.addRenderableWidget(Button.builder(text("help"), button -> { })
                .bounds(x + FORM_WIDTH - 14, this.top + 5, 14, 14).tooltip(tooltip("help")).build());

        this.addButton("reload", x, 156, HALF, () -> {
            SkinLoader.forget(this.current().skin());
            this.showPreview();
        });
        this.addButton("folder", x + HALF + 4, 156, HALF, () -> Util.getPlatform().openFile(SkinLoader.folder().toFile()));
        this.addButton("gear", x, 180, HALF, () -> {
            this.save();
            this.send(EditorActionPacket.Action.OPEN_GEAR);
        });
        this.likeMe = this.addButton("gear_like_prey", x + HALF + 4, 180, HALF, () -> {
            this.send(EditorActionPacket.Action.GEAR_LIKE_PREY);
            this.send(EditorActionPacket.Action.REFRESH);
        });

        int bottom = HEIGHT - 25;
        this.addButton("save", x, bottom, 60, () -> {
            this.save();
            this.onClose();
        });
        this.addButton("cancel", x + 64, bottom, 62, this::onClose);
        this.addButton("brain", x + 130, bottom, 66, () -> {
            this.save();
            Minecraft.getInstance().setScreen(new BrainScreen(this, this.id, this.name.isEmpty() ? Rival.DEFAULT_NAME : this.name, this.report));
        });
        this.addButton("use_for_new_ones", x + 200, bottom, 96, () -> {
            this.save();
            this.send(EditorActionPacket.Action.USE_FOR_NEW_ONES);
        });
        this.updateButtons();
    }

    private void updateButtons() {
        if (this.likeMe != null) {
            this.likeMe.active = this.ownGear;
        }
    }

    private static String personalityKey(Personality personality) {
        return "personality.projectnemesis." + personality.name().toLowerCase(Locale.ROOT);
    }

    private EditBox addBox(int x, int y, int width, String key, int maxLength, String value) {
        EditBox box = new EditBox(this.font, x, this.top + y, width, BOX_HEIGHT, text(key));
        box.setMaxLength(maxLength);
        box.setValue(value);
        box.moveCursorToStart();
        return this.addRenderableWidget(box);
    }

    private Button addButton(String key, int x, int y, int width, Runnable action) {
        return this.addRenderableWidget(Button.builder(text(key), button -> action.run())
                .bounds(x, this.top + y, width, BUTTON_HEIGHT).tooltip(tooltip(key)).build());
    }

    static MutableComponent text(String key) {
        return Component.translatable("gui.projectnemesis." + key);
    }

    static Tooltip tooltip(String key) {
        return Tooltip.create(text(key + ".tooltip"));
    }

    // ------------------------------------------------------------------ Editing

    private Appearance current() {
        return new Appearance(this.name, this.color, this.nameVisible, this.skin, this.arms);
    }

    /** Changes only the picture on the right. The server learns about it when the player saves. */
    private void showPreview() {
        if (this.preview != null) {
            this.preview.show(this.current());
        }
    }

    private void save() {
        ModNetwork.sendToServer(new SaveRivalPacket(this.id, this.current(), this.personality.name()));
    }

    private void send(EditorActionPacket.Action action) {
        ModNetwork.sendToServer(new EditorActionPacket(this.id, action));
    }

    @Override
    public void tick() {
        this.children().forEach(child -> {
            if (child instanceof EditBox box) {
                box.tick();
            }
        });
        if (this.age++ % REMINDER_TICKS == 0) {
            this.send(EditorActionPacket.Action.STAND_STILL);
            if (this.preview != null && this.minecraft != null && this.minecraft.level != null) {
                Player real = this.minecraft.level.getPlayerByUUID(this.id);
                this.preview.dressLike(real);
            }
        }
        if (this.skinPreviewDelay > 0 && --this.skinPreviewDelay == 0) {
            this.showPreview();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------ Drawing

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        int x = this.left + 10;
        graphics.fill(this.left, this.top, this.left + WIDTH, this.top + HEIGHT, PANEL);
        graphics.renderOutline(this.left, this.top, WIDTH, HEIGHT, PANEL_BORDER);
        graphics.drawString(this.font, this.title, x, this.top + 8, 0xFFFFFF);
        graphics.drawString(this.font, text("name"), x, this.top + 22, LABEL);
        graphics.drawString(this.font, text("color"), x + 148, this.top + 22, LABEL);
        graphics.drawString(this.font, text("skin"), x, this.top + 78, LABEL);
        this.drawSkinStatus(graphics, x, this.top + 111);

        int previewLeft = this.left + WIDTH - 92;
        int previewBottom = this.top + 200;
        graphics.fill(previewLeft, this.top + 22, previewLeft + 82, previewBottom, PREVIEW_BACKGROUND);
        Component shownName = this.current().styledName();
        TextColor nameColor = shownName == null ? null : shownName.getStyle().getColor();
        String plain = shownName == null ? Rival.DEFAULT_NAME : shownName.getString();
        graphics.drawCenteredString(this.font, this.font.plainSubstrByWidth(plain, 78), previewLeft + 41, this.top + 26,
                nameColor == null ? 0xFFFFFF : nameColor.getValue());
        graphics.drawCenteredString(this.font, text("level").append(" " + this.report.getInt("Level")), previewLeft + 41, this.top + 37, LABEL);
        if (this.preview != null) {
            InventoryScreen.renderEntityInInventoryFollowsMouse(graphics, previewLeft + 41, previewBottom - 12, 66,
                    previewLeft + 41 - mouseX, previewBottom - 122 - mouseY, this.preview);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void drawSkinStatus(GuiGraphics graphics, int x, int y) {
        SkinSource source = SkinSource.parse(this.skin);
        Component status;
        int statusColor;
        if (source.kind() == SkinSource.Kind.NONE) {
            status = text("skin.own");
            statusColor = LABEL;
        } else if (source.kind() == SkinSource.Kind.INVALID) {
            status = Component.translatable("skin.projectnemesis.error." + source.value());
            statusColor = BAD;
        } else {
            SkinLoader.Skin loading = this.skinPreviewDelay > 0 ? null : SkinLoader.get(source.text());
            status = loading == null ? Component.translatable("skin.projectnemesis.loading") : loading.message();
            statusColor = loading == null || loading.state() == SkinLoader.State.LOADING ? WAITING
                    : loading.state() == SkinLoader.State.READY ? GOOD : BAD;
        }
        graphics.drawWordWrap(this.font, status, x, y, FORM_WIDTH, statusColor);
    }
}
