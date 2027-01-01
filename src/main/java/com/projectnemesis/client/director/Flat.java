package com.projectnemesis.client.director;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import javax.annotation.Nullable;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;

/** Small, flat buttons and sliders, so that as much as possible of the world stays visible. */
abstract class Flat extends AbstractWidget {
    static final int BACKGROUND = 0xB0181820;
    private static final int USUAL = 0xC02A2A38;
    private static final int HOVERED = 0xD0454560;
    private static final int ON = 0xE04A62C8;
    private static final int TEXT = 0xE8E8E8;
    private static final int DISABLED = 0x707078;

    private Flat(int x, int y, int width, int height, Component label) {
        super(x, y, width, height, label);
    }

    static String cut(Font font, String text, int width) {
        return font.width(text) <= width ? text : font.plainSubstrByWidth(text, width - font.width("..")) + "..";
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        this.defaultButtonNarrationText(output);
    }

    static final class Press extends Flat {
        private final Runnable action;
        private final BooleanSupplier on;

        /** @param on drawn in another color while this is true */
        Press(int x, int y, int width, int height, Component label, @Nullable Component tip, BooleanSupplier on, Runnable action) {
            super(x, y, width, height, label);
            this.action = action;
            this.on = on;
            if (tip != null) {
                this.setTooltip(Tooltip.create(tip));
            }
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            Font font = Minecraft.getInstance().font;
            int x = this.getX();
            int y = this.getY();
            boolean over = this.active && this.isHovered();
            graphics.fill(x, y, x + this.width, y + this.height, this.on.getAsBoolean() ? ON : over ? HOVERED : USUAL);
            String label = cut(font, this.getMessage().getString(), this.width - 4);
            graphics.drawString(font, label, x + (this.width - font.width(label)) / 2, y + (this.height - 8) / 2, this.active ? TEXT : DISABLED, false);
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            this.action.run();
        }
    }

    /** From 0 to 1 inside, whatever the value means outside. */
    static final class Slide extends Flat {
        private final DoubleFunction<Component> text;
        private final DoubleConsumer changed;
        private double value;
        private boolean held;

        Slide(int x, int y, int width, int height, Component label, @Nullable Component tip, double value, DoubleFunction<Component> text, DoubleConsumer changed) {
            super(x, y, width, height, label);
            this.value = Mth.clamp(value, 0.0, 1.0);
            this.text = text;
            this.changed = changed;
            if (tip != null) {
                this.setTooltip(Tooltip.create(tip));
            }
        }

        /** News from the server, unless somebody is moving it right now. */
        void show(double value) {
            if (!this.held) {
                this.value = Mth.clamp(value, 0.0, 1.0);
            }
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            Font font = Minecraft.getInstance().font;
            int x = this.getX();
            int y = this.getY();
            int knob = x + (int) Math.round((this.width - 5) * this.value);
            graphics.fill(x, y, x + this.width, y + this.height, this.isHovered() || this.held ? HOVERED : USUAL);
            graphics.fill(x, y + this.height - 3, x + this.width, y + this.height, 0xA0000000);
            graphics.fill(x, y + this.height - 3, knob + 2, y + this.height, ON);
            graphics.fill(knob, y + this.height - 5, knob + 5, y + this.height, 0xFFE0E0F0);
            String now = this.text.apply(this.value).getString();
            graphics.drawString(font, cut(font, this.getMessage().getString(), this.width - 8 - font.width(now)), x + 3, y + 2, TEXT, false);
            graphics.drawString(font, now, x + this.width - 3 - font.width(now), y + 2, 0xFFFFFF, false);
        }

        private void move(double mouseX) {
            this.value = Mth.clamp((mouseX - this.getX() - 2.5) / (this.width - 5), 0.0, 1.0);
            this.changed.accept(this.value);
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            this.held = true;
            this.move(mouseX);
        }

        @Override
        protected void onDrag(double mouseX, double mouseY, double dragX, double dragY) {
            this.move(mouseX);
        }

        @Override
        public void onRelease(double mouseX, double mouseY) {
            this.held = false;
        }
    }
}
