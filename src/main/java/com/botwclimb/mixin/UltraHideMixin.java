package com.botwclimb.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** The block Ultrahand is aimed at is drawn by the mod, round: the world's own drawing of it leaves it out meanwhile. The world itself keeps it. Only before 1.21.2. */
//? if <1.21.2 {
@Mixin(net.minecraft.client.renderer.chunk.RenderChunkRegion.class)
//?} else {
/*@Mixin(net.minecraft.client.Camera.class) // nothing is mixed in
*///?}
public abstract class UltraHideMixin {
    //? if <1.21.2 {
    @org.spongepowered.asm.mixin.injection.Inject(method = "getBlockState", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true)
    private void botwclimb$leaveOut(net.minecraft.core.BlockPos pos, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.world.level.block.state.BlockState> cir) {
        if (com.botwclimb.ultrahand.client.UltraChosen.hides(pos.getX(), pos.getY(), pos.getZ())) cir.setReturnValue(net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
    }
    //?}
}
