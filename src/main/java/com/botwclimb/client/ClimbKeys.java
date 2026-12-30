package com.botwclimb.client;

import com.botwclimb.BotwClimb;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;

/** The rebindable climb and Ascend keys (Options > Controls > Craft of the Mine). Climb is Shift + Space by default. Combos with Shift/Ctrl/Alt can be set in the Controls menu. */
//? if >=1.21.8 {
/*@EventBusSubscriber(modid = BotwClimb.MOD_ID, value = Dist.CLIENT)
*///?} else {
@EventBusSubscriber(modid = BotwClimb.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
//?}
public final class ClimbKeys {
    //? if >=1.21.9 {
    /*public static final KeyMapping.Category CATEGORY = new KeyMapping.Category(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(BotwClimb.MOD_ID, "main"));
    *///?} else {
    public static final String CATEGORY = "key.categories.botwclimb";
    //?}

    public static final KeyMapping CLIMB = new KeyMapping("key.botwclimb.climb", KeyConflictContext.IN_GAME,
            KeyModifier.SHIFT, com.botwclimb.client.ClientCompat.KEY_TYPE, com.botwclimb.client.ClientCompat.KEY_SPACE, CATEGORY);
    /** Ascend: rise up through the ceiling overhead; near where the last Ascend came up, Descend back down (see common/ascend/Ascend). Default Z. */
    public static final KeyMapping ASCEND = new KeyMapping("key.botwclimb.ascend", KeyConflictContext.IN_GAME,
            KeyModifier.NONE, com.botwclimb.client.ClientCompat.KEY_TYPE, com.botwclimb.client.ClientCompat.KEY_Z, CATEGORY);

    private ClimbKeys() {}

    @SubscribeEvent
    public static void register(RegisterKeyMappingsEvent event) {
        //? if >=1.21.9
        /*event.registerCategory(CATEGORY);*/
        event.register(CLIMB);
        //? if >=1.21.2
        /*event.register(ASCEND);*/ // before that it is one of the abilities the one key opens
    }

    /** The key that leads to an Ascend. */
    public static net.minecraft.network.chat.Component ascendKey() {
        //? if <1.21.2 {
        return com.botwclimb.ultrahand.client.UltraClient.KEY.getTranslatedKeyMessage();
        //?} else {
        /*return ASCEND.getTranslatedKeyMessage();
        *///?}
    }

    /** How to use Ascend, in words. */
    public static net.minecraft.network.chat.Component ascendUse() {
        //? if <1.21.2 {
        return net.minecraft.network.chat.Component.translatable("gui.botwclimb.altar.ascend.use_hold", ascendKey());
        //?} else {
        /*return net.minecraft.network.chat.Component.translatable("gui.botwclimb.altar.ascend.use", ascendKey());
        *///?}
    }
}
