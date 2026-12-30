package com.botwclimb.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** While Ultrahand is out the camera looks over the player's shoulder, so what they aim at is not behind their head. Only before 1.21.2. */
@Mixin(net.minecraft.client.Camera.class)
public abstract class UltraCameraMixin {
    //? if <1.21.2 {
    @org.spongepowered.asm.mixin.Shadow
    protected abstract void move(float zoom, float dy, float dx);

    @org.spongepowered.asm.mixin.Shadow
    private net.minecraft.world.level.BlockGetter level;

    @org.spongepowered.asm.mixin.injection.Inject(method = "setup", at = @org.spongepowered.asm.mixin.injection.At("TAIL"))
    private void botwclimb$shoulder(net.minecraft.world.level.BlockGetter in, net.minecraft.world.entity.Entity entity, boolean detached, boolean reverse, float partial,
                                    org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        float[] by = com.botwclimb.ultrahand.client.UltraClient.cameraShift(partial);
        if (!detached || reverse || by[1] < 0.001f) return;
        var camera = (net.minecraft.client.Camera) (Object) this;
        var from = camera.getPosition();
        move(0f, by[1], by[0]);
        var to = camera.getPosition();
        var hit = level.clip(new net.minecraft.world.level.ClipContext(from, to.add(to.subtract(from).normalize().scale(0.2)), net.minecraft.world.level.ClipContext.Block.VISUAL,
                net.minecraft.world.level.ClipContext.Fluid.NONE, entity));
        if (hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS) return;
        float k = (float) Math.max(0, (hit.getLocation().distanceTo(from) - 0.2) / to.distanceTo(from)) - 1f; // a wall or ceiling in the way: only as far as there is room
        move(0f, by[1] * k, by[0] * k);
    }
    //?}
}
