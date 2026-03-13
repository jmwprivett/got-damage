package com.example.weapontweaks;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = WeaponTweaksMod.MODID, value = Dist.CLIENT)
public final class WeaponTweaksClientEvents {
    private WeaponTweaksClientEvents() {
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        WeaponTweaksItemConfig.clearSyncedOverrides();
        WeaponTweaksItemConfig.loadExistingOverrides();
    }
}
