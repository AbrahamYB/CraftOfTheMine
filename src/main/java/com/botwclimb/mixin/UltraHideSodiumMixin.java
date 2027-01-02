package com.botwclimb.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** {@link UltraHideMixin} for Sodium, which builds the world its own way. Nothing happens without it. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.world.LevelSlice", remap = false)
public abstract class UltraHideSodiumMixin {
    //? if <1.21.2 {
    @org.spongepowered.asm.mixin.injection.Inject(method = "getBlockState(III)Lnet/minecraft/world/level/block/state/BlockState;", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true, remap = false, require = 0)
    private void botwclimb$leaveOut(int x, int y, int z, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.world.level.block.state.BlockState> cir) {
        if (com.botwclimb.ultrahand.client.UltraChosen.hides(x, y, z)) cir.setReturnValue(net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
    }
    //?}
}
