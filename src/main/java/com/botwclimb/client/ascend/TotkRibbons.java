package com.botwclimb.client.ascend;

import com.botwclimb.BotwClimb;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * Draws the ribbons round riders going up after the clouds (AFTER_WEATHER), so they need no depth of their own: drawn with the
 * player model they either cut pieces out of each other and the clouds, or let the clouds paint over them.
 */
@EventBusSubscriber(modid = BotwClimb.MOD_ID, value = Dist.CLIENT)
public final class TotkRibbons {
    private TotkRibbons() {}

    //? if >=26.2 {
    /*@SubscribeEvent
    public static void onSubmit(net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent event) {
        event.getSubmitNodeCollector().submitCustomGeometry(event.getPoseStack(), TotkRide.bodyType(),
                (pose, vc) -> TotkRide.ribbons(com.botwclimb.client.ClientCompat.poseStackOf(pose), vc, true));
        event.getSubmitNodeCollector().submitCustomGeometry(event.getPoseStack(), TotkRide.glowType(),
                (pose, vc) -> TotkRide.ribbons(com.botwclimb.client.ClientCompat.poseStackOf(pose), vc, false));
    }
    *///?} else if >=1.21.8 {
    /*@SubscribeEvent
    public static void draw(RenderLevelStageEvent.AfterWeather event) {
        render(event);
    }
    *///?} else if <1.21.2 {
    /** The rider's own effects of this frame (see {@link #later}), by player. */
    private static final java.util.Map<Integer, Runnable> LATER = new java.util.HashMap<>();
    private static final com.mojang.blaze3d.vertex.ByteBufferBuilder BYTES = new com.mojang.blaze3d.vertex.ByteBufferBuilder(1 << 18);

    /**
     * After the whole level, straight to the screen and not through the game's buffers: Iris keeps those back and draws them in its own
     * order and light (the strands came out dark, over their cores), and a shader pack washed the light out to white.
     */
    @SubscribeEvent
    public static void draw(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        if (Minecraft.getInstance().level == null || RideClient.all().isEmpty()) {
            LATER.clear();
            return;
        }
        var view = com.mojang.blaze3d.systems.RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.set(event.getModelViewMatrix());
        com.mojang.blaze3d.systems.RenderSystem.applyModelViewMatrix();
        com.mojang.blaze3d.systems.RenderSystem.backupProjectionMatrix();
        com.mojang.blaze3d.systems.RenderSystem.setProjectionMatrix(event.getProjectionMatrix(), com.mojang.blaze3d.vertex.VertexSorting.DISTANCE_TO_ORIGIN);
        com.mojang.blaze3d.platform.Lighting.setupLevel();
        LATER.values().forEach(Runnable::run);
        LATER.clear();
        now(TotkRide.bodyType(), vc -> TotkRide.ribbons(new com.mojang.blaze3d.vertex.PoseStack(), vc, true)); // the coloured sheaths first, blended
        now(TotkRide.glowType(), vc -> TotkRide.ribbons(new com.mojang.blaze3d.vertex.PoseStack(), vc, false)); // then the light on top
        com.mojang.blaze3d.systems.RenderSystem.restoreProjectionMatrix();
        view.popMatrix();
        com.mojang.blaze3d.systems.RenderSystem.applyModelViewMatrix();
    }

    /** Draws this geometry at once. */
    static void now(net.minecraft.client.renderer.RenderType type, java.util.function.Consumer<com.mojang.blaze3d.vertex.VertexConsumer> write) {
        var builder = new com.mojang.blaze3d.vertex.BufferBuilder(BYTES, type.mode(), type.format());
        write.accept(builder);
        var mesh = builder.build();
        if (mesh == null) return;
        if (type.sortOnUpload()) try (var order = new com.mojang.blaze3d.vertex.ByteBufferBuilder(1 << 16)) {
            mesh.sortQuads(order, com.mojang.blaze3d.systems.RenderSystem.getVertexSorting());
            type.draw(mesh);
        } else type.draw(mesh);
    }

    /** Whether Iris is drawing with a shader pack now. */
    public static boolean shaders() {
        return Iris.on("isShaderPackInUse");
    }

    /** With a shader pack on, keeps a rider's effects for {@link #draw} and says so; without one they are drawn with the player as ever. */
    static boolean later(int player, Runnable effects) {
        if (!shaders()) return false;
        if (!Iris.on("isRenderingShadowPass")) LATER.put(player, effects); // light casts no shadow
        return true;
    }

    /** Iris's public API, if it is installed. */
    private static final class Iris {
        private static final Object API = api();

        private static Object api() {
            try {
                return Class.forName("net.irisshaders.iris.api.v0.IrisApi").getMethod("getInstance").invoke(null);
            } catch (ReflectiveOperationException | LinkageError e) {
                return null;
            }
        }

        static boolean on(String question) {
            if (API == null) return false;
            try {
                return (boolean) Class.forName("net.irisshaders.iris.api.v0.IrisApi").getMethod(question).invoke(API);
            } catch (ReflectiveOperationException e) {
                return false;
            }
        }
    }
    //?} else {
    /*@SubscribeEvent
    public static void draw(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_WEATHER) render(event);
    }
    *///?}

    // 26.2 has no immediate buffers (the geometry is submitted from onSubmit), and up to 1.21.1 it is drawn without them
    //? if >=1.21.2 && <26.2 {
    /*private static void render(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        com.botwclimb.client.Buffers buffers = com.botwclimb.client.ClientCompat.immediateBuffers(mc);
        var ps = com.botwclimb.client.ClientCompat.levelPose(event);
        TotkRide.ribbons(ps, buffers.getBuffer(TotkRide.bodyType()), true); // the coloured sheaths first, blended
        buffers.endBatch(TotkRide.bodyType());
        TotkRide.ribbons(ps, buffers.getBuffer(TotkRide.glowType()), false); // then the light on top
        buffers.endBatch(TotkRide.glowType());
    }
    *///?}
}
