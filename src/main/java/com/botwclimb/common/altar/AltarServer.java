package com.botwclimb.common.altar;

import com.botwclimb.BotwClimb;
import com.botwclimb.common.climb.ClimbConstants;
import com.botwclimb.network.AltarOfferPayload;
import com.botwclimb.network.AltarResultPayload;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The server's side of the stamina altar: it believes nothing the client says about values, prices or what is in the inventory. */
public final class AltarServer {
    private static final double REACH_SQ = 8.0 * 8.0;

    private AltarServer() {}

    public static void handle(ServerPlayer p, AltarOfferPayload offer) {
        if (!atAltar(p, offer.pos())) return;
        int upgrades = Mth.clamp(p.getData(BotwClimb.STAMINA_UPGRADES), 0, ClimbConstants.STAMINA_MAX_UPGRADES);
        float credit = p.getData(BotwClimb.ALTAR_CREDIT);
        if (!(credit >= 0f) || !Float.isFinite(credit)) credit = 0f; // NaN from a damaged save would be a free upgrade
        if (offer.isRefund()) {
            refund(p, upgrades, credit, offer);
            return;
        }
        Inventory inv = p.getInventory();
        List<AltarRules.Offered> offered = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (AltarOfferPayload.Entry e : offer.entries()) {
            if (e.slot() < 0 || e.slot() >= com.botwclimb.common.Compat.items(inv).size() || !seen.add(e.slot())) {
                reply(p, false, "invalid");
                return;
            }
            ItemStack stack = com.botwclimb.common.Compat.items(inv).get(e.slot());
            float unit = AltarValues.unitValue(stack);
            if (stack.isEmpty() || unit <= 0f || e.count() < 1 || e.count() > stack.getCount()) {
                reply(p, false, "invalid");
                return;
            }
            offered.add(new AltarRules.Offered(e.slot(), e.count(), unit));
        }
        AltarRules.Result r = AltarRules.evaluate(upgrades, credit, offered);
        if (!r.ok()) {
            reply(p, false, r.reason());
            return;
        }
        for (AltarRules.Take t : r.take()) com.botwclimb.common.Compat.items(inv).get(t.slot()).shrink(t.count());
        p.setData(BotwClimb.STAMINA_UPGRADES, r.upgradesAfter());
        p.setData(BotwClimb.ALTAR_CREDIT, r.creditAfter());
        inv.setChanged();
        p.containerMenu.broadcastChanges();
        reply(p, true, "");
    }

    private static boolean atAltar(ServerPlayer p, net.minecraft.core.BlockPos pos) {
        return p.isAlive() && p.distanceToSqr(Vec3.atCenterOf(pos)) <= REACH_SQ && p.level().getBlockState(pos).getBlock() instanceof StaminaAltarBlock;
    }

    /** What the altar takes to teach Ascend: one of these. */
    public static final Item ASCEND_OFFERING = net.minecraft.world.item.Items.ECHO_SHARD;

    /** The altar's Ascend page: one Echo Shard from the inventory, and the player knows Ascend for good. */
    public static void learn(ServerPlayer p, net.minecraft.core.BlockPos pos) {
        if (!atAltar(p, pos) || p.getData(BotwClimb.ASCEND_LEARNED)) return;
        if (teach(p)) reply(p, true, "ascend");
        else reply(p, false, "no_shard");
    }

    /** Takes the shard and teaches; false (and nothing changed) without one. */
    public static boolean teach(ServerPlayer p) {
        for (ItemStack s : com.botwclimb.common.Compat.items(p.getInventory())) {
            if (!s.is(ASCEND_OFFERING)) continue;
            s.shrink(1);
            p.setData(BotwClimb.ASCEND_LEARNED, true);
            p.getInventory().setChanged();
            p.containerMenu.broadcastChanges();
            return true;
        }
        return false;
    }

    /** At the last upgrade, what credit is left is paid back as an item of the player's choosing from the valuables list. */
    private static void refund(ServerPlayer p, int upgrades, float credit, AltarOfferPayload offer) {
        if (upgrades < ClimbConstants.STAMINA_MAX_UPGRADES) {
            reply(p, false, "not_maxed");
            return;
        }
        Item item = BuiltInRegistries.ITEM.getOptional(offer.refund()).orElse(null);
        ItemStack sample = item == null ? ItemStack.EMPTY : new ItemStack(item);
        float unit = sample.isEmpty() || AltarValues.isGear(sample) ? 0f : AltarValues.looseValue(item);
        int count = AltarRules.refundCount(credit, unit);
        if (count < 1) {
            reply(p, false, "too_little");
            return;
        }
        p.setData(BotwClimb.ALTAR_CREDIT, 0f);
        int left = count;
        while (left > 0) {
            int n = Math.min(left, item.getDefaultMaxStackSize());
            p.getInventory().placeItemBackInInventory(new ItemStack(item, n));
            left -= n;
        }
        p.containerMenu.broadcastChanges();
        reply(p, true, "refund");
    }

    private static void reply(ServerPlayer p, boolean ok, String reason) {
        com.botwclimb.common.Net.toPlayer(p, new AltarResultPayload(ok, reason));
    }
}
