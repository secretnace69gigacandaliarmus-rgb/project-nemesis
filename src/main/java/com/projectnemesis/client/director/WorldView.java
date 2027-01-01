package com.projectnemesis.client.director;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import com.mojang.math.Axis;

import javax.annotation.Nullable;

/**
 * Connects the flat screen with the world behind it: where on the screen a place is, and what lies below the mouse pointer.
 * With this, lines and signs can simply be drawn on the screen, where no wall hides them.
 */
public final class WorldView {
    /** Places closer to the eye than this, or behind it, have no place on the screen. */
    private static final float NEAR = 0.06F;

    /** A place on the screen. {@code depth} is the distance in the direction of view, in blocks. */
    public record Spot(float x, float y, float depth) {
    }

    private final Matrix4f forward = new Matrix4f();
    private final Matrix4f backward = new Matrix4f();
    private Vec3 eye = Vec3.ZERO;
    private boolean known;

    /** Remembers how the world was drawn in this frame. */
    void remember(RenderLevelStageEvent event) {
        Camera camera = event.getCamera();
        this.eye = camera.getPosition();
        this.forward.set(event.getProjectionMatrix()).mul(event.getPoseStack().last().pose());
        this.backward.set(this.forward).invert();
        this.known = true;
    }

    public Vec3 eye() {
        return this.eye;
    }

    private Vector4f clip(Vec3 place) {
        return new Vector4f((float) (place.x - this.eye.x), (float) (place.y - this.eye.y), (float) (place.z - this.eye.z), 1.0F).mul(this.forward);
    }

    private static Spot spot(Vector4f clip) {
        var window = Minecraft.getInstance().getWindow();
        return new Spot((clip.x / clip.w + 1.0F) * 0.5F * window.getGuiScaledWidth(), (1.0F - clip.y / clip.w) * 0.5F * window.getGuiScaledHeight(), clip.w);
    }

    /** Where a place is on the screen, null if it is behind the camera. */
    @Nullable
    public Spot project(Vec3 place) {
        if (!this.known) {
            return null;
        }
        Vector4f clip = this.clip(place);
        return clip.w < NEAR ? null : spot(clip);
    }

    /** The two ends of a line on the screen, cut off where it goes behind the camera. Null if nothing of it can be seen. */
    @Nullable
    public Spot[] project(Vec3 from, Vec3 to) {
        if (!this.known) {
            return null;
        }
        Vector4f a = this.clip(from);
        Vector4f b = this.clip(to);
        if (a.w < NEAR && b.w < NEAR) {
            return null;
        }
        if (a.w < NEAR || b.w < NEAR) {
            Vector4f behind = a.w < NEAR ? a : b;
            Vector4f ahead = a.w < NEAR ? b : a;
            float share = (NEAR - behind.w) / (ahead.w - behind.w);
            behind.lerp(ahead, share);
            behind.w = Math.max(behind.w, NEAR);
        }
        return new Spot[]{spot(a), spot(b)};
    }

    /** The direction in which something lies that is drawn at this place of the screen. */
    public Vec3 direction(double x, double y) {
        if (!this.known) {
            return new Vec3(0.0, -1.0, 0.0);
        }
        var window = Minecraft.getInstance().getWindow();
        float nx = (float) (x / window.getGuiScaledWidth() * 2.0 - 1.0);
        float ny = (float) (1.0 - y / window.getGuiScaledHeight() * 2.0);
        Vector4f near = new Vector4f(nx, ny, -1.0F, 1.0F).mul(this.backward);
        Vector4f far = new Vector4f(nx, ny, 1.0F, 1.0F).mul(this.backward);
        Vec3 way = new Vec3(far.x / far.w - near.x / near.w, far.y / far.w - near.y / near.w, far.z / far.w - near.z / near.w);
        return way.normalize();
    }

    // ------------------------------------------------------------------ Drawing

    /** A line between two places of the world. */
    public void line(GuiGraphics graphics, Vec3 from, Vec3 to, int color, float width) {
        Spot[] ends = this.project(from, to);
        if (ends != null) {
            line(graphics, ends[0].x, ends[0].y, ends[1].x, ends[1].y, color, width);
        }
    }

    /** A line on the screen. What lies outside is cut off first, otherwise it could be millions of points long. */
    static void line(GuiGraphics graphics, float x1, float y1, float x2, float y2, int color, float width) {
        float[] cut = cut(x1, y1, x2, y2, graphics.guiWidth() + 20.0F, graphics.guiHeight() + 20.0F);
        if (cut == null) {
            return;
        }
        float dx = cut[2] - cut[0];
        float dy = cut[3] - cut[1];
        float length = (float) Math.sqrt(dx * dx + dy * dy);
        if (length < 0.3F) {
            return;
        }
        graphics.pose().pushPose();
        graphics.pose().translate(cut[0], cut[1], 0.0F);
        graphics.pose().mulPose(Axis.ZP.rotation((float) Math.atan2(dy, dx)));
        // The unit is a hundredth here, because rectangles only have whole numbers
        graphics.pose().scale(0.01F, 0.01F, 1.0F);
        int half = Math.round(width * 50.0F);
        graphics.fill(0, -half, Math.round(length * 100.0F), half, color);
        graphics.pose().popPose();
    }

    @Nullable
    private static float[] cut(float x1, float y1, float x2, float y2, float width, float height) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float from = 0.0F;
        float to = 1.0F;
        float[] steps = {-dx, dx, -dy, dy};
        float[] room = {x1 + 20.0F, width - x1, y1 + 20.0F, height - y1};
        for (int i = 0; i < 4; i++) {
            if (Math.abs(steps[i]) < 1.0E-6F) {
                if (room[i] < 0.0F) {
                    return null;
                }
            } else {
                float at = room[i] / steps[i];
                if (steps[i] < 0.0F) {
                    from = Math.max(from, at);
                } else {
                    to = Math.min(to, at);
                }
            }
        }
        return from > to ? null : new float[]{x1 + dx * from, y1 + dy * from, x1 + dx * to, y1 + dy * to};
    }

    /** The edges of a box in the world. */
    public void box(GuiGraphics graphics, AABB box, int color, float width) {
        Vec3[] corners = new Vec3[8];
        for (int i = 0; i < 8; i++) {
            corners[i] = new Vec3((i & 1) == 0 ? box.minX : box.maxX, (i & 2) == 0 ? box.minY : box.maxY, (i & 4) == 0 ? box.minZ : box.maxZ);
        }
        for (int i = 0; i < 8; i++) {
            for (int bit = 1; bit <= 4; bit <<= 1) {
                if ((i & bit) == 0) {
                    this.line(graphics, corners[i], corners[i | bit], color, width);
                }
            }
        }
    }

    /** How far a point of the screen is away from a line between two places of the world. */
    public double distance(double x, double y, Vec3 from, Vec3 to) {
        Spot[] ends = this.project(from, to);
        if (ends == null) {
            return Double.MAX_VALUE;
        }
        double dx = ends[1].x - ends[0].x;
        double dy = ends[1].y - ends[0].y;
        double length = dx * dx + dy * dy;
        double share = length < 1.0E-6 ? 0.0 : Math.max(0.0, Math.min(1.0, ((x - ends[0].x) * dx + (y - ends[0].y) * dy) / length));
        return Math.hypot(x - ends[0].x - dx * share, y - ends[0].y - dy * share);
    }
}
