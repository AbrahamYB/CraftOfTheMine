package com.botwclimb.ultrahand;

import com.botwclimb.BotwClimb;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.joml.Quaternionf;

/** What Ultrahand's client and server tell each other. */
@EventBusSubscriber(modid = BotwClimb.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class UltraNet {
    private UltraNet() {}

    /** Client to server: what the player asks for. The server checks all of it again. */
    public static final int START = 0, STOP = 1, GRAB = 2, STEER = 3, ATTACH = 4, CATCH = 5;

    /** {@code pos}: the block to grab. {@code entity}: the animal (or boat, or whatever it is) to catch. {@code dist}: how far out to hold it. {@code turn}, {@code tip}: quarter-of-a-half turns (45 degrees) round the upright and the sideways axis. */
    public record Ask(int what, BlockPos pos, int entity, float dist, int turn, int tip) implements CustomPacketPayload {
        public static final Type<Ask> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "ultra_ask"));
        public static final StreamCodec<FriendlyByteBuf, Ask> CODEC = StreamCodec.of((b, p) -> {
            b.writeByte(p.what);
            b.writeBlockPos(p.pos);
            b.writeVarInt(p.entity);
            b.writeFloat(p.dist);
            b.writeByte(p.turn);
            b.writeByte(p.tip);
        }, b -> new Ask(b.readByte(), b.readBlockPos(), b.readVarInt(), b.readFloat(), b.readByte(), b.readByte()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Server to client: a player's Ultrahand went into another phase (see {@link Ultrahand}). {@code entity}: what is in the air; with {@code state} 0 it is not a block. {@code pos}, {@code side}: where it is glued, and which way it lies from what it is glued to. */
    public record Phase(int player, int phase, int entity, int state, BlockPos pos, Direction side) implements CustomPacketPayload {
        public static final Type<Phase> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "ultra_phase"));
        public static final StreamCodec<FriendlyByteBuf, Phase> CODEC = StreamCodec.of((b, p) -> {
            b.writeVarInt(p.player);
            b.writeByte(p.phase);
            b.writeVarInt(p.entity);
            b.writeVarInt(p.state);
            b.writeBlockPos(p.pos);
            b.writeEnum(p.side);
        }, b -> new Phase(b.readVarInt(), b.readByte(), b.readVarInt(), b.readVarInt(), b.readBlockPos(), b.readEnum(Direction.class)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Server to client, every tick: where the held block is (its middle), how it is turned, and the glue between it and the block it would stick to ({@code side} null: none in reach). */
    public record Held(int player, Vec3 at, Quaternionf turn, BlockPos glue, Direction side) implements CustomPacketPayload {
        public static final Type<Held> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "ultra_held"));
        public static final StreamCodec<FriendlyByteBuf, Held> CODEC = StreamCodec.of((b, p) -> {
            b.writeVarInt(p.player);
            b.writeVec3(p.at);
            b.writeQuaternion(p.turn);
            b.writeBoolean(p.side != null);
            if (p.side != null) {
                b.writeBlockPos(p.glue);
                b.writeEnum(p.side);
            }
        }, b -> {
            int player = b.readVarInt();
            Vec3 at = b.readVec3();
            Quaternionf turn = b.readQuaternion();
            return b.readBoolean() ? new Held(player, at, turn, b.readBlockPos(), b.readEnum(Direction.class)) : new Held(player, at, turn, BlockPos.ZERO, null);
        });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var r = event.registrar("1").optional();
        r.playToServer(Ask.TYPE, Ask.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) Ultrahand.ask(sp, p);
        }));
        r.playToClient(Phase.TYPE, Phase.CODEC, (p, ctx) -> ctx.enqueueWork(() -> com.botwclimb.ultrahand.client.UltraClient.onPhase(p)));
        r.playToClient(Held.TYPE, Held.CODEC, (p, ctx) -> ctx.enqueueWork(() -> com.botwclimb.ultrahand.client.UltraClient.onHeld(p)));
    }
}
