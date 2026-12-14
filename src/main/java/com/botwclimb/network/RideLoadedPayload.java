package com.botwclimb.network;

import com.botwclimb.BotwClimb;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: a Descend's rider has been moved and their game shows the spot, so the drop may start. */
public record RideLoadedPayload() implements CustomPacketPayload {
    public static final Type<RideLoadedPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "ride_loaded"));
    public static final StreamCodec<FriendlyByteBuf, RideLoadedPayload> CODEC = StreamCodec.unit(new RideLoadedPayload());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
