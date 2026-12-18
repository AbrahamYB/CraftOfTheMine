package com.botwclimb.network;

import com.botwclimb.BotwClimb;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: the Ascend key was pressed with Shift held: down into the nearest space below, never up. The server finds it itself. */
public record AscendDownPayload() implements CustomPacketPayload {
    public static final Type<AscendDownPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "ascend_down"));
    public static final StreamCodec<FriendlyByteBuf, AscendDownPayload> CODEC = StreamCodec.unit(new AscendDownPayload());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
