package com.botwclimb.client.ascend;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.util.Mth;

/** Draws the glow and the ground marker of any player in an Ascend or Descend, so everyone nearby sees it. */
//? if >=1.21.9 {
/*public final class RideLayer extends RenderLayer<net.minecraft.client.renderer.entity.state.PlayerRenderState, PlayerModel> {
    public RideLayer(RenderLayerParent<net.minecraft.client.renderer.entity.state.PlayerRenderState, PlayerModel> parent) {
        super(parent);
    }

    @Override
    public void submit(PoseStack ps, net.minecraft.client.renderer.SubmitNodeCollector collector, int light,
                       net.minecraft.client.renderer.entity.state.PlayerRenderState state, float yRot, float xRot) {
        AbstractClientPlayer p = com.botwclimb.client.RenderData.player(state);
        if (p != null) draw(ps, (type, write) -> collector.submitCustomGeometry(ps, type, write::accept), light, p, Mth.clamp(state.ageInTicks - p.tickCount, 0f, 1f), com.botwclimb.client.RenderData.hud(state));
    }
*///?} else if >=1.21.2 {
/*public final class RideLayer extends RenderLayer<net.minecraft.client.renderer.entity.state.PlayerRenderState, PlayerModel> {
    public RideLayer(RenderLayerParent<net.minecraft.client.renderer.entity.state.PlayerRenderState, PlayerModel> parent) {
        super(parent);
    }

    @Override
    public void render(PoseStack ps, MultiBufferSource buffer, int light, net.minecraft.client.renderer.entity.state.PlayerRenderState state, float yRot, float xRot) {
        AbstractClientPlayer p = com.botwclimb.client.RenderData.player(state);
        if (p != null) draw(ps, (type, write) -> write.accept(ps.last(), buffer.getBuffer(type)), light, p, Mth.clamp(state.ageInTicks - p.tickCount, 0f, 1f), com.botwclimb.client.RenderData.hud(state));
    }
*///?} else {
public final class RideLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    public RideLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
        super(parent);
    }

    @Override
    public void render(PoseStack ps, MultiBufferSource buffer, int light, AbstractClientPlayer p, float limbSwing,
                       float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
        boolean hud = com.botwclimb.client.ascend.TotkRide.drawingHud();
        PoseStack at = com.botwclimb.client.ClientCompat.poseStackOf(ps.last());
        if (!hud && RideClient.get(p.getId()) != null && TotkRibbons.later(p.getId(), () -> draw(at, (type, write) -> TotkRibbons.now(type, vc -> write.accept(at.last(), vc)), light, p, partialTick, false))) return;
        draw(ps, (type, write) -> write.accept(ps.last(), buffer.getBuffer(type)), light, p, partialTick, hud);
    }
//?}

    /** Where the geometry goes: a write call for the buffer of a render type, however the version hands that out (at once, or later). */
    private interface Out {
        void geom(RenderType type, java.util.function.BiConsumer<PoseStack.Pose, com.mojang.blaze3d.vertex.VertexConsumer> write);
    }

    private static void draw(PoseStack ps, Out out, int light, AbstractClientPlayer p, float partialTick, boolean hud) {
        RideClient.State s = RideClient.get(p.getId());
        if (s == null) return;
        out.geom(com.botwclimb.client.ascend.TotkRide.glowType(), (last, vc) ->
                com.botwclimb.client.ascend.TotkRide.layer(com.botwclimb.client.ClientCompat.poseStackOf(last), type -> vc, light, p, s, partialTick, hud));
        // the Descend's marker, and the ripple a rider who came up crouches in
        if ((s.kind() == 1 && s.phase() <= 2 || s.kind() == 0 && s.phase() >= 4) && !hud) out.geom(com.botwclimb.client.ascend.TotkRide.markerType(), (last, vc) ->
                com.botwclimb.client.ascend.TotkRide.marker(com.botwclimb.client.ClientCompat.poseStackOf(last), vc, p, s, partialTick));
    }
}
