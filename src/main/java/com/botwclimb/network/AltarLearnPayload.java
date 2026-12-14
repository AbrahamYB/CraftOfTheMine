package com.botwclimb.network;

import com.botwclimb.BotwClimb;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: give this altar an Echo Shard to learn Ascend. The server finds the shard itself. */
public record AltarLearnPayload(BlockPos pos) implements CustomPacketPayload {
    public static final Type<AltarLearnPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "altar_learn"));
    public static final StreamCodec<FriendlyByteBuf, AltarLearnPayload> CODEC = StreamCodec.of(
            (buf, p) -> buf.writeBlockPos(p.pos), buf -> new AltarLearnPayload(buf.readBlockPos()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
