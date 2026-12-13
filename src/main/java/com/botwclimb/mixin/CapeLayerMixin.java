package com.botwclimb.mixin;

import org.spongepowered.asm.mixin.Mixin;

/**
 * A rider's cape is cloth (see TotkCloth): where vanilla draws its stiff cape, the cloth is drawn in its place, with the texture and kind of
 * buffer already chosen (so a cape from another mod is still that cape). Everyone who is not riding keeps the vanilla cape. Only before 1.21.2.
 */
@Mixin(net.minecraft.client.renderer.entity.layers.CapeLayer.class)
public abstract class CapeLayerMixin {
    //? if <1.21.2 {
    private static final String BOTWCLIMB$RENDER = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/player/AbstractClientPlayer;FFFFFF)V";
    private final org.joml.Matrix4f botwclimb$body = new org.joml.Matrix4f();
    private final org.joml.Matrix3f botwclimb$normal = new org.joml.Matrix3f();
    private net.minecraft.client.player.AbstractClientPlayer botwclimb$player;
    private float botwclimb$partial;

    @org.spongepowered.asm.mixin.injection.Inject(method = BOTWCLIMB$RENDER, at = @org.spongepowered.asm.mixin.injection.At("HEAD"))
    private void botwclimb$begin(com.mojang.blaze3d.vertex.PoseStack ps, net.minecraft.client.renderer.MultiBufferSource buffers, int light, net.minecraft.client.player.AbstractClientPlayer p,
                                 float swing, float swingAmount, float partial, float age, float yaw, float pitch, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        botwclimb$body.set(ps.last().pose());
        botwclimb$normal.set(ps.last().normal());
        botwclimb$player = p;
        botwclimb$partial = partial;
    }

    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = BOTWCLIMB$RENDER, require = 0, at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
            target = "Lnet/minecraft/client/model/PlayerModel;renderCloak(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;II)V"))
    private void botwclimb$cloth(net.minecraft.client.model.PlayerModel<?> m, com.mojang.blaze3d.vertex.PoseStack ps, com.mojang.blaze3d.vertex.VertexConsumer vc, int light, int overlay,
                                 com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> vanilla) {
        if (!com.botwclimb.client.shrine.totk.TotkCloth.draw(m, botwclimb$player, botwclimb$partial, botwclimb$body, botwclimb$normal, ps.last().pose(), vc, light, overlay))
            vanilla.call(m, ps, vc, light, overlay);
    }
    //?}
}
