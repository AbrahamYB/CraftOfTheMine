package com.botwclimb.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** While Ultrahand is out the camera looks over the player's shoulder, so what they aim at is not behind their head. Only before 1.21.2. */
@Mixin(net.minecraft.client.Camera.class)
public abstract class UltraCameraMixin {
    //? if <1.21.2 {
    @org.spongepowered.asm.mixin.Shadow
    protected abstract void setPosition(net.minecraft.world.phys.Vec3 at);

    @org.spongepowered.asm.mixin.Shadow
    private net.minecraft.world.level.BlockGetter level;

    @org.spongepowered.asm.mixin.injection.Inject(method = "setup", at = @org.spongepowered.asm.mixin.injection.At("TAIL"))
    private void botwclimb$shoulder(net.minecraft.world.level.BlockGetter in, net.minecraft.world.entity.Entity entity, boolean detached, boolean reverse, float partial,
                                    org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (!detached || reverse) return;
        var camera = (net.minecraft.client.Camera) (Object) this;
        var eye = entity.getEyePosition(partial);
        var to = com.botwclimb.ultrahand.client.UltraClient.cameraPlace(eye, camera.getXRot(), camera.getYRot(), partial);
        if (to == null) return;
        var way = to.subtract(eye);
        double room = way.length();
        for (int i = 0; i < 8; i++) { // as vanilla does it: from round the eyes, so no wall or ceiling comes into the picture
            var off = new net.minecraft.world.phys.Vec3((i & 1) * 0.2 - 0.1, (i >> 1 & 1) * 0.2 - 0.1, (i >> 2 & 1) * 0.2 - 0.1);
            var hit = level.clip(new net.minecraft.world.level.ClipContext(eye.add(off), to.add(off), net.minecraft.world.level.ClipContext.Block.VISUAL,
                    net.minecraft.world.level.ClipContext.Fluid.NONE, entity));
            if (hit.getType() != net.minecraft.world.phys.HitResult.Type.MISS) room = Math.min(room, hit.getLocation().distanceTo(eye));
        }
        setPosition(eye.add(way.normalize().scale(room)));
    }
    //?}
}
