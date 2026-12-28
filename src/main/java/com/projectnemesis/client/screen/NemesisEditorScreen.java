package com.projectnemesis.client.screen;

import com.projectnemesis.client.NemesisRenderer;
import com.projectnemesis.client.SkinLoader;
import com.projectnemesis.customization.Appearance;
import com.projectnemesis.customization.SkinSource;
import com.projectnemesis.entity.NemesisEntity;
import com.projectnemesis.networking.EditorActionPacket;
import com.projectnemesis.networking.ModNetwork;
import com.projectnemesis.networking.SaveAppearancePacket;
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
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;

import java.util.Locale;

/** Changes name and skin of a Nemesis with a live preview, and leads to his gear. */
public class NemesisEditorScreen extends Screen {
    private static final int WIDTH = 316;
    private static final int HEIGHT = 208;
    private static final int FORM_WIDTH = 206;
    private static final int BOX_HEIGHT = 16;
    private static final int BUTTON_HEIGHT = 20;

    private static final int PANEL = 0xF0101018;
    private static final int PANEL_BORDER = 0xFF5A5A70;
    private static final int PREVIEW_BACKGROUND = 0x60000000;
    private static final int LABEL = 0xA0A0A0;
    private static final int TEXT = 0xE0E0E0;
    private static final int GOOD = 0x55FF55;
    private static final int WAITING = 0xFFFF55;
    private static final int BAD = 0xFF5555;

    /** Wait until the player has stopped typing, otherwise every letter would start a download. */
    private static final int SKIN_PREVIEW_DELAY_TICKS = 12;

    private final NemesisEntity nemesis;
    /** What the server knows. The preview falls back to it when the screen closes. */
    private Appearance savedAppearance;

    private String name;
    private String color;
    private boolean nameVisible;
    private String skin;
    private Appearance.Arms arms;

    private int left;
    private int top;
    private int skinPreviewDelay;

    public NemesisEditorScreen(NemesisEntity nemesis) {
        super(Component.translatable("gui.projectnemesis.editor"));
        this.nemesis = nemesis;
        this.savedAppearance = nemesis.getAppearance();
        this.name = this.savedAppearance.name();
        this.color = this.savedAppearance.color();
        this.nameVisible = this.savedAppearance.nameVisible();
        this.skin = this.savedAppearance.skin();
        this.arms = this.savedAppearance.arms();
    }

    /** Called when the server allows editing. */
    public static void open(int entityId) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null && minecraft.level.getEntity(entityId) instanceof NemesisEntity nemesis) {
            minecraft.setScreen(new NemesisEditorScreen(nemesis));
        }
    }

    // ------------------------------------------------------------------ Widgets

    @Override
    protected void init() {
        this.left = (this.width - WIDTH) / 2;
        this.top = (this.height - HEIGHT) / 2;
        int x = this.left + 10;

        EditBox nameBox = this.addBox(x, 32, 140, "name", Appearance.MAX_NAME_LENGTH, this.name);
        nameBox.setHint(this.nemesis.getType().getDescription().copy().withStyle(ChatFormatting.DARK_GRAY));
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
                .create(x, this.top + 52, FORM_WIDTH, BUTTON_HEIGHT, text("name_visible"), (button, value) -> {
                    this.nameVisible = value;
                    this.showPreview();
                }));

        EditBox skinBox = this.addBox(x, 90, FORM_WIDTH, "skin", SkinSource.MAX_LENGTH, this.skin);
        skinBox.setHint(text("skin.hint").withStyle(ChatFormatting.DARK_GRAY));
        skinBox.setResponder(value -> {
            this.skin = value;
            this.skinPreviewDelay = SKIN_PREVIEW_DELAY_TICKS;
        });

        this.addRenderableWidget(CycleButton.<Appearance.Arms>builder(value -> text("arms." + value.name().toLowerCase(Locale.ROOT)))
                .withValues(Appearance.Arms.values())
                .withInitialValue(this.arms)
                .create(x, this.top + 132, FORM_WIDTH, BUTTON_HEIGHT, text("arms"), (button, value) -> {
                    this.arms = value;
                    this.showPreview();
                }));
        // The examples have a place of their own. On the text field they would cover the preview while typing.
        this.addRenderableWidget(Button.builder(text("help"), button -> { })
                .bounds(x + FORM_WIDTH - 14, this.top + 5, 14, 14).tooltip(tooltip("help")).build());

        this.addButton("reload", x, 156, 101, () -> {
            SkinLoader.forget(this.nemesis.getSkin());
            this.showPreview();
        });
        this.addButton("folder", x + 105, 156, 101, () -> Util.getPlatform().openFile(SkinLoader.folder().toFile()));

        int bottom = HEIGHT - 26;
        this.addButton("save", x, bottom, 62, () -> {
            this.save();
            this.onClose();
        });
        this.addButton("cancel", x + 66, bottom, 62, this::onClose);
        this.addButton("gear", x + 132, bottom, 74, () -> {
            this.save();
            this.send(EditorActionPacket.Action.OPEN_GEAR);
        });
        this.addButton("use_for_new_ones", x + 210, bottom, 86, () -> {
            this.save();
            this.send(EditorActionPacket.Action.USE_FOR_NEW_ONES);
        });
    }

    private EditBox addBox(int x, int y, int width, String key, int maxLength, String value) {
        EditBox box = new EditBox(this.font, x, this.top + y, width, BOX_HEIGHT, text(key));
        box.setMaxLength(maxLength);
        box.setValue(value);
        box.moveCursorToStart();
        return this.addRenderableWidget(box);
    }

    private void addButton(String key, int x, int y, int width, Runnable action) {
        this.addRenderableWidget(Button.builder(text(key), button -> action.run())
                .bounds(x, this.top + y, width, BUTTON_HEIGHT).tooltip(tooltip(key)).build());
    }

    private static MutableComponent text(String key) {
        return Component.translatable("gui.projectnemesis." + key);
    }

    private static Tooltip tooltip(String key) {
        return Tooltip.create(text(key + ".tooltip"));
    }

    // ------------------------------------------------------------------ Editing

    private Appearance current() {
        return new Appearance(this.name, this.color, this.nameVisible, this.skin, this.arms);
    }

    /** Changes only the copy on this client. The server learns about it when the player saves. */
    private void showPreview() {
        this.nemesis.setAppearance(this.current());
    }

    private void save() {
        this.savedAppearance = this.current();
        ModNetwork.sendToServer(new SaveAppearancePacket(this.nemesis.getId(), this.savedAppearance));
    }

    private void send(EditorActionPacket.Action action) {
        ModNetwork.sendToServer(new EditorActionPacket(this.nemesis.getId(), action));
    }

    @Override
    public void tick() {
        this.children().forEach(child -> {
            if (child instanceof EditBox box) {
                box.tick();
            }
        });
        if (!this.nemesis.isAlive()) {
            this.onClose();
        } else if (this.skinPreviewDelay > 0 && --this.skinPreviewDelay == 0) {
            this.showPreview();
        }
    }

    @Override
    public void removed() {
        this.nemesis.setAppearance(this.savedAppearance);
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
        graphics.drawString(this.font, text("skin"), x, this.top + 80, LABEL);
        this.drawSkinStatus(graphics, x, this.top + 110);

        int previewLeft = this.left + WIDTH - 92;
        int previewBottom = this.top + 176;
        graphics.fill(previewLeft, this.top + 22, previewLeft + 82, previewBottom, PREVIEW_BACKGROUND);
        Component shownName = this.nemesis.getName();
        TextColor nameColor = shownName.getStyle().getColor();
        graphics.drawCenteredString(this.font, this.font.plainSubstrByWidth(shownName.getString(), 78), previewLeft + 41, this.top + 26,
                nameColor == null ? 0xFFFFFF : nameColor.getValue());
        NemesisRenderer.drawPreview(() -> InventoryScreen.renderEntityInInventoryFollowsMouse(graphics, previewLeft + 41, previewBottom - 8, 55,
                previewLeft + 41 - mouseX, previewBottom - 108 - mouseY, this.nemesis));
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
