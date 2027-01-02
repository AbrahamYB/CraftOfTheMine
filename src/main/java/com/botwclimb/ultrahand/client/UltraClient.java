package com.botwclimb.ultrahand.client;

import com.botwclimb.BotwClimb;
import com.botwclimb.client.ClientCompat;
import com.botwclimb.client.ClimbCamera;
import com.botwclimb.client.ClimbKeys;
import com.botwclimb.ultrahand.UltraNet;
import com.botwclimb.ultrahand.Ultrahand;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.CalculateDetachedCameraDistanceEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import org.joml.Quaternionf;

import java.util.HashMap;
import java.util.Map;

/** Ultrahand, client side: who is using it and since when, the player's own controls, what they aim at, and the view over the shoulder. */
@EventBusSubscriber(modid = BotwClimb.MOD_ID, value = Dist.CLIENT)
public final class UltraClient {
    private UltraClient() {}

    public static final KeyMapping KEY = new KeyMapping("key.botwclimb.ultrahand", KeyConflictContext.IN_GAME, ClientCompat.KEY_TYPE, org.lwjgl.glfw.GLFW.GLFW_KEY_X, ClimbKeys.CATEGORY),
            TURN = new KeyMapping("key.botwclimb.ultrahand_turn", KeyConflictContext.IN_GAME, ClientCompat.KEY_TYPE, org.lwjgl.glfw.GLFW.GLFW_KEY_R, ClimbKeys.CATEGORY);

    /** One player's Ultrahand, as this client sees it. Times are in ticks of {@link #clock}. */
    static final class Act {
        int phase, entity;
        float since, started;
        BlockState block;
        Vec3 at, atO, mid, midO;
        Quaternionf turn = new Quaternionf(), turnO = new Quaternionf();
        /** Where the server last said it is. It is drawn on its way there, a step a tick of ours: packets do not come evenly. */
        Vec3 goal;
        Quaternionf goalTurn = new Quaternionf();
        BlockPos glue = BlockPos.ZERO, target;
        /** Something alive (or a boat, a cart, an item): aimed at, or held. */
        net.minecraft.world.entity.Entity prey;
        Direction side;
        float glueSince;

        float age() {
            return now() - since;
        }

        Vec3 at(float pt) {
            return atO.lerp(at, pt);
        }

        void step() {
            if (at == null) return;
            boolean pull = phase == Ultrahand.PULL;
            atO = at;
            at = at.lerp(goal, pull ? 1 : 0.6);
            turnO = turn;
            turn = new Quaternionf(turn).slerp(goalTurn, pull ? 1f : 0.45f);
            midO = mid;
            mid = mid.lerp(at, 0.45);
            if (block == null) return;
            var e = Minecraft.getInstance().level.getEntity(entity); // not drawn, but it falls from where it is
            if (e == null) return;
            e.setPos(at.x, at.y - 0.49, at.z);
            e.setOldPosAndRot();
            e.setDeltaMovement(Vec3.ZERO);
        }

        Quaternionf turn(float pt) {
            return new Quaternionf(turnO).slerp(turn, pt);
        }
    }

    /** A block that has just been glued on: its burst and the bright seam. */
    record Stuck(BlockPos pos, Direction side, BlockState state, float since) {}

    static final Map<Integer, Act> ACTS = new HashMap<>();
    static final java.util.List<Stuck> STUCK = new java.util.ArrayList<>();
    /** Lifted blocks that have been let go: drawn by us until they are blocks again. */
    static final Map<Integer, BlockState> LOOSE = new HashMap<>();
    /** Where each of them was last seen: there it lands. */
    private static final Map<Integer, Vec3> FALLING = new HashMap<>();
    /** And the highest it has been: how far it fell. */
    private static final Map<Integer, Double> TOP = new HashMap<>();
    private static int clock;
    private static float dist;
    private static int turn, tip;

    static float now() {
        return clock + ClientCompat.partialTick(false);
    }

    static Act mine() {
        var p = Minecraft.getInstance().player;
        return p == null ? null : ACTS.get(p.getId());
    }

    /** Whether we draw this entity ourselves (see FallingBlockRendererMixin). */
    public static boolean ours(int entity) {
        if (LOOSE.containsKey(entity)) return true;
        for (Act a : ACTS.values()) if (a.phase >= Ultrahand.HOLD && a.entity == entity) return true;
        return false;
    }

    public static void onPhase(UltraNet.Phase p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Act a = ACTS.get(p.player());
        if (p.phase() == Ultrahand.OFF || p.phase() == Ultrahand.STUCK) {
            ACTS.remove(p.player());
            if (p.phase() == Ultrahand.STUCK) {
                if (mc.player != null && p.player() == mc.player.getId()) stuck = clock;
                STUCK.add(new Stuck(p.pos(), p.side(), Block.stateById(p.state()), clock));
                UltraSounds.stuck(p.pos());
            } else if (a != null && a.phase >= Ultrahand.HOLD && p.entity() != 0) LOOSE.put(p.entity(), Block.stateById(p.state()));
            if (a != null) UltraPose.leave(p.player(), a);
            return;
        }
        if (a == null) {
            ACTS.put(p.player(), a = new Act());
            a.started = clock;
        }
        a.phase = p.phase();
        a.since = clock;
        a.entity = p.entity();
        if (p.phase() == Ultrahand.HOLD) {
            a.block = p.state() == 0 ? null : Block.stateById(p.state());
            a.prey = a.block == null ? mc.level.getEntity(p.entity()) : null;
            a.goal = a.at = a.atO = a.mid = a.midO = a.prey == null ? Vec3.atCenterOf(p.pos()) : a.prey.position().add(0, a.prey.getBbHeight() / 2, 0);
            a.turn = new Quaternionf();
            a.turnO = new Quaternionf();
            a.goalTurn = new Quaternionf();
            a.side = null;
            if (mc.player != null && p.player() == mc.player.getId()) {
                dist = Mth.clamp((float) a.at.distanceTo(mc.player.getEyePosition()), Ultrahand.NEAR, Ultrahand.FAR);
                turn = tip = 0;
            }
        }
        UltraSounds.phase(mc.level.getEntity(p.player()), a);
    }

    public static void onHeld(UltraNet.Held p) {
        Act a = ACTS.get(p.player());
        if (a == null || a.at == null) return;
        a.goal = p.at();
        a.goalTurn = p.turn();
        if (a.phase != Ultrahand.HOLD) return;
        if (p.side() != null && (a.side == null || !a.glue.equals(p.glue()) || a.side != p.side())) {
            if (a.side == null) a.glueSince = clock;
            if (a.side == null && clock - blip > 8 && a.age() > 10) { // not at every block it passes, nor for what it lay against when it was grabbed
                UltraSounds.glue(a.at);
                blip = clock;
            }
        }
        a.glue = p.glue();
        a.side = p.side();
    }

    // ------------------------------------------------------------------------------------------------ the player's own controls

    private static void ask(int what, BlockPos pos) {
        ClientCompat.sendToServer(new UltraNet.Ask(what, pos, 0, dist, turn, tip));
    }

    /** Takes the hand out, or puts it away. */
    public static void toggle() {
        ask(mine() == null ? UltraNet.START : UltraNet.STOP, BlockPos.ZERO);
    }

    /** The right mouse button: grab what is aimed at; glue what is held. */
    public static void press() {
        Act a = mine();
        if (a == null) return;
        if (a.phase == Ultrahand.AIM && a.prey != null) {
            UltraHud.pressed("grab");
            ClientCompat.sendToServer(new UltraNet.Ask(UltraNet.CATCH, BlockPos.ZERO, a.prey.getId(), dist, turn, tip));
        } else if (a.phase == Ultrahand.AIM && a.target != null) {
            UltraHud.pressed("grab");
            ask(UltraNet.GRAB, a.target);
        } else if (a.phase == Ultrahand.HOLD && a.block == null) {
            ask(UltraNet.STOP, BlockPos.ZERO); // an animal is not glued to anything
        } else if (a.phase == Ultrahand.HOLD && a.side != null) {
            UltraHud.pressed("attach");
            ask(UltraNet.ATTACH, BlockPos.ZERO);
        }
    }

    /** The wheel: nearer and farther, or with the turn key held a turn (with Shift a tip) of a quarter. */
    public static void wheel(int by, boolean turning, boolean tipping) {
        if (!turning) dist = Mth.clamp(dist + 0.6f * by, Ultrahand.NEAR, Ultrahand.FAR);
        else if (tipping) tip = tip + by & 3;
        else turn = turn + by & 3;
        ask(UltraNet.STEER, BlockPos.ZERO);
    }

    /** Holds it this far out (the test client's scene). */
    static void hold(float far) {
        dist = Mth.clamp(far, Ultrahand.NEAR, Ultrahand.FAR);
        ask(UltraNet.STEER, BlockPos.ZERO);
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            ACTS.clear();
            LOOSE.clear();
            FALLING.clear();
            TOP.clear();
            STUCK.clear();
            ClimbCamera.shoulder = false;
            UltraChosen.tick(mc, null);
            return;
        }
        if (mc.isPaused()) return;
        clock++;
        for (Act each : ACTS.values()) each.step();
        for (int id : LOOSE.keySet()) if (mc.level.getEntity(id) != null) {
            FALLING.put(id, mc.level.getEntity(id).position());
            TOP.merge(id, mc.level.getEntity(id).getY(), Math::max);
        }
        LOOSE.entrySet().removeIf(e -> {
            int id = e.getKey();
            if (mc.level.getEntity(id) != null) return false;
            Double top = TOP.remove(id);
            Vec3 at = FALLING.remove(id);
            if (at != null) UltraSounds.landed(e.getValue(), at, top == null ? 0f : (float) (top - at.y));
            return true;
        });
        ACTS.keySet().removeIf(id -> mc.level.getEntity(id) == null);
        STUCK.removeIf(s -> clock - s.since > 70);
        AbilityWheel.tick(mc);
        Act a = mine();
        ClimbCamera.shoulder = a != null || clock - stuck < LINGER; // the view stays a moment to see it stick
        turning(mc, a);
        if (a == null) {
            UltraChosen.tick(mc, null);
            return;
        }
        for (KeyMapping slot : mc.options.keyHotbarSlots) while (slot.consumeClick()) { /* the hands are busy, and the turn key may be one of these */ }
        while (mc.options.keyAttack.consumeClick()) if (mc.screen == null) ask(UltraNet.STOP, BlockPos.ZERO);
        while (mc.options.keyUse.consumeClick()) if (mc.screen == null) press();
        aim(mc, a);
        aimed(a);
        UltraChosen.tick(mc, a.target);
        UltraWorld.scan(mc, clock);
    }

    /** Finds what is under the crosshair, if it is in reach: a block, or something alive in front of it. */
    private static void aim(Minecraft mc, Act a) {
        a.target = null;
        if (a.phase != Ultrahand.AIM) return;
        Vec3 cam = ClientCompat.cameraPos(), look = mc.player.getLookAngle(), eye = mc.player.getEyePosition();
        Vec3 from = cam.add(look.scale(Math.max(0, eye.subtract(cam).dot(look) + 0.3))), to = from.add(look.scale(Ultrahand.REACH)); // from beside the head on, not from behind it
        var hit = mc.level.clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() != HitResult.Type.MISS) to = hit.getLocation();
        var alive = net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(mc.player, from, to, new net.minecraft.world.phys.AABB(from, to).inflate(1), Ultrahand::movable, from.distanceToSqr(to));
        a.prey = alive == null ? null : alive.getEntity();
        if (a.prey != null || hit.getType() == HitResult.Type.MISS || Vec3.atCenterOf(hit.getBlockPos()).distanceTo(eye) > Ultrahand.REACH) return;
        if (Ultrahand.movable(mc.level.getBlockState(hit.getBlockPos()), mc.level, hit.getBlockPos())) a.target = hit.getBlockPos();
    }

    /** What the last {@link UltraSounds} "target" was for, and when. */
    private static Object heard;
    private static int heardAt = -100;

    /** Each new thing the crosshair comes to is heard, once; swept over many, not every one of them, but always the one it stops at. */
    private static void aimed(Act a) {
        Object to = a.phase != Ultrahand.AIM ? null : a.prey; // only what is alive: blocks lie side by side, it would never stop
        if (to == null) heard = null;
        else if (!to.equals(heard) && clock - heardAt >= 3) {
            heard = to;
            heardAt = clock;
            UltraSounds.ui("target", 0.3f);
        }
    }

    @SubscribeEvent
    public static void onClick(InputEvent.InteractionKeyMappingTriggered event) {
        if (mine() == null) return;
        event.setSwingHand(false);
        event.setCanceled(true);
    }

    /** No vanilla outline on what the hand is about to take. */
    @SubscribeEvent
    public static void onOutline(net.neoforged.neoforge.client.event.RenderHighlightEvent.Block event) {
        if (mine() != null) event.setCanceled(true);
    }

    /** Before other mods that use the wheel. Fine wheels and touchpads send parts of a notch: they are added up. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onWheel(InputEvent.MouseScrollingEvent event) {
        Act a = mine();
        if (a == null || a.phase != Ultrahand.HOLD || event.getScrollDeltaY() == 0) return;
        event.setCanceled(true);
        double by = event.getScrollDeltaY();
        notches = notches * by < 0 ? by : notches + by;
        int whole = (int) notches;
        if (whole == 0) return;
        notches -= whole;
        used = true;
        wheel(Mth.clamp(whole, -1, 1), held(TURN), ClientCompat.shiftDown());
    }

    // ---- turning with the key: a tap is a quarter turn; held, the mouse turns it (left and right) and tips it (up and down), and the view stands still

    /** How far the mouse goes for a quarter turn, in pixels of the screen. */
    private static final double DRAG = 90;
    private static double notches, dragX, dragY, lastX, lastY;
    private static boolean turns, used;

    /** Whether a key is down, asked of the keyboard itself: another binding on the same key, or on it with Shift, takes it away from the mapping. */
    private static boolean held(KeyMapping key) {
        if (key.isDown()) return true;
        var k = key.getKey();
        return Minecraft.getInstance().screen == null && k.getType() == com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM && k.getValue() >= 0
                && com.mojang.blaze3d.platform.InputConstants.isKeyDown(Minecraft.getInstance().getWindow().getWindow(), k.getValue());
    }

    private static void turning(Minecraft mc, Act a) {
        boolean on = a != null && a.phase == Ultrahand.HOLD && mc.screen == null && held(TURN);
        if (on && !turns) {
            dragX = dragY = 0;
            lastX = mc.mouseHandler.xpos();
            lastY = mc.mouseHandler.ypos();
            used = false;
        }
        if (!on && turns && !used && a != null && a.phase == Ultrahand.HOLD && mc.screen == null) wheel(1, true, false); // only tapped
        turns = on;
        if (on) drag(mc.mouseHandler.xpos(), mc.mouseHandler.ypos());
    }

    /** The mouse is now here, with the turn key held. */
    static void drag(double x, double y) {
        dragX += x - lastX;
        dragY += y - lastY;
        lastX = x;
        lastY = y;
        boolean across = Math.abs(dragX) >= Math.abs(dragY);
        double by = across ? dragX : dragY;
        if (Math.abs(by) < DRAG) return;
        used = true;
        wheel(by > 0 == across ? 1 : -1, true, !across); // to the right: its near side goes right; up: it tips away
        dragX = dragY = 0;
    }

    @SubscribeEvent
    public static void onLook(net.neoforged.neoforge.client.event.CalculatePlayerTurnEvent event) {
        if (turns) event.setMouseSensitivity(-1 / 3.0); // which vanilla makes 0
    }

    // ------------------------------------------------------------------------------------------------ the view over the shoulder

    /** After it has stuck, how long the view stays, in ticks. */
    private static final int LINGER = 7;
    private static int stuck = -100, blip = -100;

    private static float far = 4f;

    /**
     * Where the camera is, the same whether something is held or not: behind the player, a little up and to the right of where it usually orbits. Looking up
     * it does not swing down behind their heels and into the grass: it stays at their back, and only looks up. Null: it is where it always is.
     */
    public static Vec3 cameraPlace(Vec3 eye, float pitch, float yaw, float pt) {
        float s = ClimbCamera.overShoulder(pt);
        if (s < 0.001f) return null;
        Vec3 ahead = Vec3.directionFromRotation(0, yaw), right = new Vec3(-ahead.z, 0, ahead.x), at = eye.subtract(Vec3.directionFromRotation(pitch, yaw).scale(far)).add(right.scale(0.3 * s));
        double drop = Math.max(0, far * Math.sin(-pitch * Mth.DEG_TO_RAD)), back = far * Math.cos(pitch * Mth.DEG_TO_RAD);
        double up = drop - 0.8 * (1 - Math.exp(-drop / 0.8)), away = drop > 0 ? Math.max(0, 1.5 - back) : 0; // eased: it comes to rest there, it does not stop dead
        return at.add(0, (0.95 + up) * s, 0).subtract(ahead.scale(away * s));
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onDistance(CalculateDetachedCameraDistanceEvent event) {
        float s = ClimbCamera.overShoulder(ClientCompat.partialTick());
        if (s > 0f) event.setDistance(event.getDistance() * Mth.lerp(s, 1f, 0.62f));
        far = event.getDistance() * (event.getCamera().getEntity() instanceof net.minecraft.world.entity.LivingEntity e ? e.getScale() : 1f);
    }

    /** Whoever is at it faces where they look; {@code off}: degrees still to go. Only before a player is drawn: later the drawing is half in the old direction. */
    static void face(AbstractClientPlayer p, float off) {
        p.yBodyRot = p.yHeadRot + off;
        p.yBodyRotO = p.yHeadRotO + off;
    }

    @EventBusSubscriber(modid = BotwClimb.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    static final class Setup {
        @SubscribeEvent
        static void keys(RegisterKeyMappingsEvent event) {
            event.register(KEY);
            event.register(TURN);
        }

        @SubscribeEvent
        static void layers(net.neoforged.neoforge.client.event.EntityRenderersEvent.AddLayers event) {
            for (var skin : event.getSkins())
                if (event.getSkin(skin) instanceof net.minecraft.client.renderer.entity.player.PlayerRenderer r) r.addLayer(new UltraPose.Catch(r));
        }
    }
}
