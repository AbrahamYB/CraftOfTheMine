package com.botwclimb.mixin;

import com.botwclimb.client.ascend.RideClient;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * An Ascend ends its float with the head against the ceiling, and a Descend comes out of the void right under one. The camera orbits the eyes, so there it had no room behind the player: it was
 * pushed into their back, and the jolt of the hit (a swing of that orbit) was lost. So the camera
 * follows them up but eases to a stop a little under the eyes: only as far as it needs, more when the view looks down (it hangs higher then).
 */
@Mixin(Camera.class)
public abstract class RideCameraMixin implements com.botwclimb.client.ascend.RideCamera {
    /** How far under the eyes (blocks) it stops: for a level view, and at most. */
    private static final double CLEAR = 0.5, CLEAR_MAX = 1.1;

    @Shadow private Entity entity;
    @Shadow private float eyeHeight;
    @Shadow private float eyeHeightOld;

    @Override
    public void botwclimb$onEyes() {
        if (entity != null) eyeHeight = eyeHeightOld = entity.getEyeHeight();
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void botwclimb$clearOfCeiling(CallbackInfo ci) {
        if (entity == null) return;
        RideClient.State s = RideClient.get(entity.getId());
        if (s == null || !(s.rising() || s.kind() == 1 && s.phase() == 4)) return; // afterwards vanilla eases the height back by itself
        float pitch = Minecraft.getInstance().options.getCameraType().isMirrored() ? -entity.getXRot() : entity.getXRot();
        double clear = Mth.clamp(4 * Math.sin(Math.toRadians(pitch + 2)) + 0.1, CLEAR, CLEAR_MAX); // 4 blocks behind, and the jolt swings it 2 degrees further up
        double left = 2 * clear - com.botwclimb.common.ascend.Ascend.headroom(entity, 2 * clear);
        eyeHeight = entity.getEyeHeight() - (float) (left * left / (4 * clear)); // 0 at twice the clearance, all of it at the ceiling, the camera slowing to rest in between
        if (s.phase() == 4 && entity.level().getGameTime() - s.phaseSince() < 1) eyeHeightOld = eyeHeight; // just moved there, unseen: nothing to ease from
    }
}
