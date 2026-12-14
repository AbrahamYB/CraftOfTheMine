package com.botwclimb.client.ascend;

import com.botwclimb.BotwClimb;
//? if <1.21.9
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.resources.PlayerSkin;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Adds the ride's render layer to both player skin types. */
//? if >=1.21.8 {
/*@EventBusSubscriber(modid = BotwClimb.MOD_ID, value = Dist.CLIENT)
*///?} else {
@EventBusSubscriber(modid = BotwClimb.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
//?}
public final class RideSetup {
    private RideSetup() {}

    @SubscribeEvent
    public static void addLayers(EntityRenderersEvent.AddLayers event) {
        //? if >=1.21.9 {
        /*for (net.minecraft.world.entity.player.PlayerModelType skin : event.getSkins()) {
            var r = event.getPlayerRenderer(skin);
            r.addLayer(new RideLayer(r));
        }
        *///?} else {
        for (PlayerSkin.Model skin : event.getSkins()) {
            if (event.getSkin(skin) instanceof PlayerRenderer r) {
                r.addLayer(new RideLayer(r));
            }
        }
        //?}
    }
}
