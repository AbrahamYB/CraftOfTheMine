package com.botwclimb.client;

import com.botwclimb.BotwClimb;
import com.botwclimb.network.AscendPayload;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Ascend, client side: the key (near where the last Ascend came up: Descend), and with Shift held only ever down. The server does the rest (see common/ascend/Ascend). */
@EventBusSubscriber(modid = BotwClimb.MOD_ID, value = Dist.CLIENT)
public final class AscendClient {
    private AscendClient() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        while (ClimbKeys.ASCEND.consumeClick()) use();
    }

    /** Asks for an Ascend (or a Descend), as the key does. */
    public static void use() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.screen == null && com.botwclimb.client.ascend.RideClient.get(mc.player.getId()) == null)
            ClientCompat.sendToServer(ClientCompat.shiftDown() ? new com.botwclimb.network.AscendDownPayload() : new AscendPayload());
    }
}
