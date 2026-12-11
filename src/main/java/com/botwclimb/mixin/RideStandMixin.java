package com.botwclimb.mixin;

import com.botwclimb.client.shrine.MudHandClient;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A ride home sinks through the ground. Passing a gap too low to stand in, the game made the player crouch for a tick (its own flag,
 * apart from the pose), and the rider drawn in the void dropped for that moment. A rider never crouches.
 */
@Mixin(LocalPlayer.class)
public abstract class RideStandMixin {
    @Inject(method = "isCrouching", at = @At("HEAD"), cancellable = true)
    private void botwclimb$standWhileRiding(CallbackInfoReturnable<Boolean> cir) {
        if (MudHandClient.get(((LocalPlayer) (Object) this).getId()) != null) cir.setReturnValue(false);
    }
}
