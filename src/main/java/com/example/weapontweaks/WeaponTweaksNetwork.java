package com.example.weapontweaks;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

public final class WeaponTweaksNetwork {
    private static final String PROTOCOL_VERSION = "1";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(WeaponTweaksMod.MODID, "main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals
    );

    private static int nextMessageId;

    static {
        CHANNEL.messageBuilder(SyncOverridesPacket.class, nextMessageId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SyncOverridesPacket::encode)
                .decoder(SyncOverridesPacket::decode)
                .consumerMainThread(SyncOverridesPacket::handle)
                .add();
    }

    private WeaponTweaksNetwork() {
    }

    public static void init() {
    }

    public static void syncToPlayer(ServerPlayer player) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new SyncOverridesPacket(WeaponTweaksItemConfig.getLocalOverridesSnapshot()));
    }

    public record SyncOverridesPacket(Map<ResourceLocation, WeaponTweaksItemConfig.WeaponOverride> overrides) {
        private static void encode(SyncOverridesPacket packet, FriendlyByteBuf buffer) {
            buffer.writeVarInt(packet.overrides.size());
            for (Map.Entry<ResourceLocation, WeaponTweaksItemConfig.WeaponOverride> entry : packet.overrides.entrySet()) {
                buffer.writeResourceLocation(entry.getKey());
                WeaponTweaksItemConfig.WeaponOverride override = entry.getValue();
                buffer.writeBoolean(override.attackDamage() != null);
                if (override.attackDamage() != null) {
                    buffer.writeDouble(override.attackDamage());
                }
                buffer.writeBoolean(override.attackSpeed() != null);
                if (override.attackSpeed() != null) {
                    buffer.writeDouble(override.attackSpeed());
                }
            }
        }

        private static SyncOverridesPacket decode(FriendlyByteBuf buffer) {
            int size = buffer.readVarInt();
            Map<ResourceLocation, WeaponTweaksItemConfig.WeaponOverride> overrides = new LinkedHashMap<>(size);
            for (int i = 0; i < size; i++) {
                ResourceLocation itemId = buffer.readResourceLocation();
                Double attackDamage = buffer.readBoolean() ? buffer.readDouble() : null;
                Double attackSpeed = buffer.readBoolean() ? buffer.readDouble() : null;
                overrides.put(itemId, new WeaponTweaksItemConfig.WeaponOverride(attackDamage, attackSpeed));
            }

            return new SyncOverridesPacket(overrides);
        }

        private static void handle(SyncOverridesPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
            WeaponTweaksItemConfig.applySyncedOverrides(packet.overrides);
            contextSupplier.get().setPacketHandled(true);
        }
    }
}
