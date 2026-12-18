package com.botwclimb.network;

import com.botwclimb.BotwClimb;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server to client: a player's Ascend or Descend changed phase (0 = ended). {@code startY} is the ground the ribbons stand on; {@code kind} is 0 for an Ascend (up), 1 for a Descend (down through the ground), 2 for an Ascend short enough to have no void. */
public record AscendRidePayload(int entityId, int phase, float startY, int kind) implements CustomPacketPayload {
    public static final Type<AscendRidePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "ascend_ride"));
    public static final StreamCodec<FriendlyByteBuf, AscendRidePayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.entityId);
                buf.writeByte(p.phase);
                buf.writeFloat(p.startY);
                buf.writeByte(p.kind);
            },
            buf -> new AscendRidePayload(buf.readVarInt(), buf.readByte(), buf.readFloat(), buf.readByte()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
