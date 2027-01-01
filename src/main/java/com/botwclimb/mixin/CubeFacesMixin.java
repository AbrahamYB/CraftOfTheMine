package com.botwclimb.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Makes a model box that is swollen and shows only some of its faces; the model builder offers one or the other. For the halves of {@link com.botwclimb.client.PlayerJoints}. */
@Mixin(net.minecraft.client.model.geom.builders.CubeDefinition.class)
public interface CubeFacesMixin {
    @Invoker("<init>")
    static net.minecraft.client.model.geom.builders.CubeDefinition botwclimb$make(String comment, float u, float v, float x, float y, float z, float w, float h, float d,
            net.minecraft.client.model.geom.builders.CubeDeformation deform, boolean mirror, float scaleU, float scaleV, java.util.Set<net.minecraft.core.Direction> faces) {
        throw new AssertionError();
    }
}
