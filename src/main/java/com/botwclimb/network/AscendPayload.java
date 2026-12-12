package com.botwclimb.network;

import com.botwclimb.BotwClimb;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: the Ascend key was pressed. The server decides between Ascend and Descend and finds the way itself. */
public record AscendPayload() implements CustomPacketPayload {
    public static final Type<AscendPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "ascend"));
    public static final StreamCodec<FriendlyByteBuf, AscendPayload> CODEC = StreamCodec.unit(new AscendPayload());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
