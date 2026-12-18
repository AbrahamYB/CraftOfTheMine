package com.botwclimb.client.ascend;

import com.botwclimb.BotwClimb;
import com.botwclimb.common.ascend.AscendRide;
import com.botwclimb.network.AscendRidePayload;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;

import java.util.HashMap;
import java.util.Map;

/**
 * What the client knows about Ascends and Descends: who is riding, in which phase, and since when. Also locks the rider's own
 * controls (ClimbCamera keeps them in third person).
 */
@EventBusSubscriber(modid = BotwClimb.MOD_ID, value = Dist.CLIENT)
public final class RideClient {
    /** since: game tick the ride began; phaseSince: game tick of the latest phase change; kind: 0 up (Ascend), 1 down (Descend); brief: an Ascend with no void. */
    public record State(int phase, long since, long phaseSince, float startY, int kind, boolean brief) {
        /** True while the rider is being carried up up (as against sinking through the ground, or coming down). */
        public boolean rising() {
            return phase == 2 && kind == 0;
        }

        public boolean sinking() {
            return phase == 2 && kind == 1;
        }
    }

    private static final Map<Integer, State> RIDES = new HashMap<>();
    private static final long MAX_RIDE_TICKS = 600;
    private static boolean riding;

    private RideClient() {}

    public static java.util.Map<Integer, State> all() {
        return java.util.Collections.unmodifiableMap(RIDES);
    }

    public static State get(int entityId) {
        return RIDES.get(entityId);
    }

    public static void onState(AscendRidePayload p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        if (mc.player != null && p.entityId() == mc.player.getId()) riding = p.phase() != 0; // the view itself is eased by ClimbCamera
        if (p.phase() == 0) {
            if (mc.player != null && p.entityId() == mc.player.getId()) mc.player.resetFallDistance(); // the ride's drop is no fall: no thud when it lets go
            RIDES.remove(p.entityId());
            return;
        }
        if (p.kind() == 2 && p.phase() == 5 && mc.player != null && p.entityId() == mc.player.getId()) // no void to hide the move: the camera, lowered under the ceiling, is on the rider at once
            ((RideCamera) mc.gameRenderer.getMainCamera()).botwclimb$onEyes();
        long now = mc.level.getGameTime();
        State old = RIDES.get(p.entityId());
        RIDES.put(p.entityId(), new State(p.phase(), old == null ? now : old.since(), now, p.startY(), p.kind() == 1 ? 1 : 0, p.kind() == 2));
    }

    /**
     * A Descend sinks through the ground. The server trusts where the player says they are, so the player's own client moves
     * them: straight down, past anything in the way, a little faster each tick. (Rising is done by the server's velocity.)
     */
    @SubscribeEvent
    public static void sink(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!event.getEntity().level().isClientSide() || event.getEntity() != mc.player || mc.level == null) return;
        State s = RIDES.get(mc.player.getId());
        if (s != null) mc.player.setPose(net.minecraft.world.entity.Pose.STANDING); // inside the ground the game picks a crouch or crawl each tick, which made the void's rider jump for a frame
        // the Descend's pull to the waist is only drawn (TotkRide.sunk): moving the player's own position fought the server's hold and rubber-banded
        if (s == null || !s.sinking()) return;
        double t = mc.level.getGameTime() - s.phaseSince() - AscendRide.SINK_DELAY;
        if (t < 0) return; // the ground is still unravelling
        double v = Math.min(AscendRide.MAX_SPEED, AscendRide.START_SPEED + AscendRide.ACCEL * t);
        mc.player.setPos(mc.player.getX(), mc.player.getY() - v, mc.player.getZ());
        mc.player.setDeltaMovement(0, 0, 0);
    }

    @SubscribeEvent
    public static void lock(MovementInputUpdateEvent event) {
        if (!RIDES.containsKey(event.getEntity().getId())) return;
        var in = event.getInput();
        com.botwclimb.client.ClientCompat.clearDirections(in);
        com.botwclimb.client.ClientCompat.jumping(in, false);
        com.botwclimb.client.ClientCompat.shift(in, false);
        com.botwclimb.client.ClientCompat.stopMoving(in);
    }

    @SubscribeEvent
    public static void keepThirdPerson(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) { // a ride the server never closed must not hold the player forever
            long now = mc.level.getGameTime();
            RIDES.values().removeIf(r -> now < r.since() || now - r.since() > MAX_RIDE_TICKS);
        }
        if (riding && (mc.player == null || !mc.player.isAlive() || !RIDES.containsKey(mc.player.getId()))) { // died or left the world mid-ride
            riding = false;
            RIDES.clear();
        }
    }
}
