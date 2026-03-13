package com.example.weapontweaks;

import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.ItemAttributeModifierEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collection;
import java.util.UUID;

@Mod(WeaponTweaksMod.MODID)
public class WeaponTweaksMod {
    public static final String MODID = "weapon_tweaks";

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final UUID BASE_ATTACK_DAMAGE_UUID = UUID.fromString("CB3F55D3-645C-4F38-A497-9C13A33DB5CF");
    private static final UUID BASE_ATTACK_SPEED_UUID = UUID.fromString("FA233E1C-4180-4865-B01B-BCCE9785ACA3");

    public WeaponTweaksMod() {
        WeaponTweaksItemConfig.loadExistingOverrides();
        WeaponTweaksNetwork.init();
        MinecraftForge.EVENT_BUS.register(this);
        LOGGER.info("Weapon Tweaks loaded");
    }

    @SubscribeEvent
    public void onItemAttributeModifier(ItemAttributeModifierEvent event) {
        if (event.getSlotType() != EquipmentSlot.MAINHAND) {
            return;
        }

        if (WeaponTweaksItemConfig.isScanning()) {
            return;
        }

        ResourceLocation itemId = ForgeRegistries.ITEMS.getKey(event.getItemStack().getItem());
        if (itemId == null) {
            return;
        }

        WeaponTweaksItemConfig.WeaponOverride override = WeaponTweaksItemConfig.getOverride(itemId);
        if (override == null) {
            return;
        }

        if (override.attackDamage() != null) {
            overrideAttackDamage(event, override.attackDamage());
        }
        if (override.attackSpeed() != null) {
            overrideAttackSpeed(event, override.attackSpeed());
        }
    }

    @SubscribeEvent
    public void onServerAboutToStart(ServerAboutToStartEvent event) {
        WeaponTweaksItemConfig.refreshFromRegistry();
    }

    @SubscribeEvent
    public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            WeaponTweaksNetwork.syncToPlayer(serverPlayer);
        }
    }

    private static void overrideAttackDamage(ItemAttributeModifierEvent event, double displayedDamage) {
        replaceModifier(event, Attributes.ATTACK_DAMAGE, BASE_ATTACK_DAMAGE_UUID, displayedDamage - 1.0D);
    }

    private static void overrideAttackSpeed(ItemAttributeModifierEvent event, double attackSpeed) {
        replaceModifier(event, Attributes.ATTACK_SPEED, BASE_ATTACK_SPEED_UUID, attackSpeed - 4.0D);
    }

    private static void replaceModifier(ItemAttributeModifierEvent event, Attribute attribute, UUID uuid, double amount) {
        Collection<AttributeModifier> modifiers = event.getModifiers().get(attribute);
        UUID modifierUuid = modifiers.stream()
                .findFirst()
                .map(AttributeModifier::getId)
                .orElse(uuid);

        if (!modifiers.isEmpty()) {
            new ArrayList<>(modifiers).forEach(modifier -> event.removeModifier(attribute, modifier));
        }

        event.addModifier(attribute, new AttributeModifier(modifierUuid, "Weapon modifier", amount, AttributeModifier.Operation.ADDITION));
    }
}
