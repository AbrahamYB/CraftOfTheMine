package com.botwclimb.network;

import com.botwclimb.BotwClimb;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server to its own player: whether they have learned Ascend (what the altar's Ascend page shows; the server checks for itself). */
public record AscendLearnedPayload(boolean learned) implements CustomPacketPayload {
    public static final Type<AscendLearnedPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "ascend_learned"));
    public static final StreamCodec<FriendlyByteBuf, AscendLearnedPayload> CODEC = StreamCodec.of(
            (buf, p) -> buf.writeBoolean(p.learned), buf -> new AscendLearnedPayload(buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
