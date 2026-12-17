package dev.kamionki.phonon.spatial;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.kamionki.phonon.PhononClient;
import dev.kamionki.phonon.config.PhononConfig;
import dev.kamionki.phonon.config.ProfileData;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.phys.Vec3;

/**
 * Renders an optional client-side 3D wireframe boundary for Coordinate Anchors
 * that have previewWireframe enabled, allowing players to visually verify base radius coverage.
 */
public final class AnchorPreviewRenderer {
    private static final int CIRCLE_SEGMENTS = 48;
    private static final float LINE_WIDTH = 2.0f;

    private AnchorPreviewRenderer() {
    }

    public static void register() {
        WorldRenderEvents.END_MAIN.register(AnchorPreviewRenderer::onRenderWorld);
    }

    private static void onRenderWorld(WorldRenderContext context) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || client.player == null) {
            return;
        }
        String serverKey = PhononClient.activeServerKey();
        if (serverKey == null) {
            return;
        }
        PhononConfig cfg = PhononClient.config();
        ProfileData profile = cfg.servers.get(PhononConfig.normalizeServerKey(serverKey));
        if (profile == null || profile.anchors.isEmpty()) {
            return;
        }

        PoseStack matrices = context.matrices();
        MultiBufferSource consumers = context.consumers();
        if (matrices == null || consumers == null) {
            return;
        }

        String currentDim = client.level.dimension().identifier().toString();
        Camera camera = client.gameRenderer.getMainCamera();
        Vec3 camPos = camera.position();

        boolean anyRendered = false;
        for (CoordinateAnchor anchor : profile.anchors) {
            if (anchor == null || !anchor.previewWireframe) {
                continue;
            }
            if (!CoordinateAnchor.normalizeDimension(anchor.dimension).equals(CoordinateAnchor.normalizeDimension(currentDim))) {
                continue;
            }

            if (!anyRendered) {
                anyRendered = true;
            }
            renderAnchorWireframe(matrices, consumers.getBuffer(RenderTypes.LINES), anchor, camPos, client.player.getY());
        }
    }

    private static void renderAnchorWireframe(
            PoseStack matrices,
            VertexConsumer consumer,
            CoordinateAnchor anchor,
            Vec3 camPos,
            double playerY
    ) {
        double cx = (anchor.x + 0.5) - camPos.x;
        double cy = (anchor.y + 0.5) - camPos.y;
        double cz = (anchor.z + 0.5) - camPos.z;
        double r = anchor.radius;

        int color = anchor.enabled ? 0xCC3DDC97 : 0xAA94A3B8;

        matrices.pushPose();
        PoseStack.Pose pose = matrices.last();

        if (anchor.fullVerticalColumn) {
            double relPlayerY = playerY - camPos.y;
            drawHorizontalRing(consumer, pose, cx, cy, cz, r, color);
            drawHorizontalRing(consumer, pose, cx, relPlayerY + 0.1, cz, r, color);
            drawHorizontalRing(consumer, pose, cx, relPlayerY + 2.5, cz, r, 0x884DA3FF);

            double minY = Math.min(cy - 16.0, relPlayerY - 12.0);
            double maxY = Math.max(cy + 16.0, relPlayerY + 16.0);
            for (int i = 0; i < 8; i++) {
                double angle = (Math.PI * 2.0 * i) / 8.0;
                double px = cx + Math.cos(angle) * r;
                double pz = cz + Math.sin(angle) * r;
                drawLine(consumer, pose, px, minY, pz, px, maxY, pz, 0x883DDC97);
            }
        } else {
            // 3D Sphere: equatorial horizontal ring + 2 orthogonal vertical meridian rings
            drawHorizontalRing(consumer, pose, cx, cy, cz, r, color);
            drawVerticalRingXY(consumer, pose, cx, cy, cz, r, 0x994DA3FF);
            drawVerticalRingZY(consumer, pose, cx, cy, cz, r, 0x994DA3FF);
        }

        // Small center cross marker
        drawLine(consumer, pose, cx - 0.6, cy, cz, cx + 0.6, cy, cz, 0xFFFF9F43);
        drawLine(consumer, pose, cx, cy - 0.6, cz, cx, cy + 0.6, cz, 0xFFFF9F43);
        drawLine(consumer, pose, cx, cy, cz - 0.6, cx, cy, cz + 0.6, 0xFFFF9F43);

        matrices.popPose();
    }

    private static void drawHorizontalRing(
            VertexConsumer consumer, PoseStack.Pose pose,
            double cx, double cy, double cz, double r, int argb
    ) {
        for (int i = 0; i < CIRCLE_SEGMENTS; i++) {
            double a1 = (Math.PI * 2.0 * i) / CIRCLE_SEGMENTS;
            double a2 = (Math.PI * 2.0 * (i + 1)) / CIRCLE_SEGMENTS;
            drawLine(consumer, pose,
                    cx + Math.cos(a1) * r, cy, cz + Math.sin(a1) * r,
                    cx + Math.cos(a2) * r, cy, cz + Math.sin(a2) * r,
                    argb);
        }
    }

    private static void drawVerticalRingXY(
            VertexConsumer consumer, PoseStack.Pose pose,
            double cx, double cy, double cz, double r, int argb
    ) {
        for (int i = 0; i < CIRCLE_SEGMENTS; i++) {
            double a1 = (Math.PI * 2.0 * i) / CIRCLE_SEGMENTS;
            double a2 = (Math.PI * 2.0 * (i + 1)) / CIRCLE_SEGMENTS;
            drawLine(consumer, pose,
                    cx + Math.cos(a1) * r, cy + Math.sin(a1) * r, cz,
                    cx + Math.cos(a2) * r, cy + Math.sin(a2) * r, cz,
                    argb);
        }
    }

    private static void drawVerticalRingZY(
            VertexConsumer consumer, PoseStack.Pose pose,
            double cx, double cy, double cz, double r, int argb
    ) {
        for (int i = 0; i < CIRCLE_SEGMENTS; i++) {
            double a1 = (Math.PI * 2.0 * i) / CIRCLE_SEGMENTS;
            double a2 = (Math.PI * 2.0 * (i + 1)) / CIRCLE_SEGMENTS;
            drawLine(consumer, pose,
                    cx, cy + Math.sin(a1) * r, cz + Math.cos(a1) * r,
                    cx, cy + Math.sin(a2) * r, cz + Math.cos(a2) * r,
                    argb);
        }
    }

    private static void drawLine(
            VertexConsumer consumer, PoseStack.Pose pose,
            double x1, double y1, double z1,
            double x2, double y2, double z2,
            int argb
    ) {
        float dx = (float) (x2 - x1);
        float dy = (float) (y2 - y1);
        float dz = (float) (z2 - z1);
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-5f) {
            return;
        }
        float nx = dx / len;
        float ny = dy / len;
        float nz = dz / len;

        consumer.addVertex(pose, (float) x1, (float) y1, (float) z1)
                .setColor(argb)
                .setNormal(pose, nx, ny, nz)
                .setLineWidth(LINE_WIDTH);
        consumer.addVertex(pose, (float) x2, (float) y2, (float) z2)
                .setColor(argb)
                .setNormal(pose, nx, ny, nz)
                .setLineWidth(LINE_WIDTH);
    }
}
