package com.botwclimb.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** A block held by Ultrahand is a falling block entity, but it is drawn turned and glowing (see UltraWorld), not by this renderer. Only before 1.21.2. */
@Mixin(net.minecraft.client.renderer.entity.FallingBlockRenderer.class)
public abstract class FallingBlockRendererMixin {
    //? if <1.21.2 {
    @org.spongepowered.asm.mixin.injection.Inject(method = "render(Lnet/minecraft/world/entity/item/FallingBlockEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true)
    private void botwclimb$held(net.minecraft.world.entity.item.FallingBlockEntity e, float yaw, float partial, com.mojang.blaze3d.vertex.PoseStack ps, net.minecraft.client.renderer.MultiBufferSource buffer, int light,
                                org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (com.botwclimb.ultrahand.client.UltraClient.ours(e.getId())) ci.cancel();
    }
    //?}
}
