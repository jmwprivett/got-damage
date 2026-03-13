package com.example.weapontweaks;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import com.electronwill.nightconfig.core.io.WritingMode;
import com.google.common.collect.Multimap;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class WeaponTweaksItemConfig {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Path CONFIG_PATH = FMLPaths.CONFIGDIR.get().resolve("weapon_tweaks_items.toml");
    private static final int FORMAT_VERSION = 1;
    private static final double BASE_ATTACK_DAMAGE = 1.0D;
    private static final double BASE_ATTACK_SPEED = 4.0D;

    private static volatile Map<ResourceLocation, WeaponOverride> localOverrides = Collections.emptyMap();
    private static volatile Map<ResourceLocation, WeaponOverride> syncedOverrides;
    private static volatile boolean scanning;

    private WeaponTweaksItemConfig() {
    }

    public static void loadExistingOverrides() {
        if (!Files.exists(CONFIG_PATH)) {
            localOverrides = Collections.emptyMap();
            return;
        }

        localOverrides = readEnabledOverrides();
    }

    public static void refreshFromRegistry() {
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            Map<ResourceLocation, DetectedWeaponStats> detectedStats = scanWeaponStats();
            mergeAndSaveConfig(detectedStats);
            localOverrides = readEnabledOverrides();
            LOGGER.info("Loaded {} weapon tweak overrides from {}", localOverrides.size(), CONFIG_PATH.getFileName());
        } catch (Exception exception) {
            LOGGER.error("Failed to refresh weapon tweak item config at {}", CONFIG_PATH, exception);
        }
    }

    public static WeaponOverride getOverride(ResourceLocation itemId) {
        Map<ResourceLocation, WeaponOverride> activeOverrides = syncedOverrides != null ? syncedOverrides : localOverrides;
        return activeOverrides.get(itemId);
    }

    public static boolean isScanning() {
        return scanning;
    }

    public static Map<ResourceLocation, WeaponOverride> getLocalOverridesSnapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(localOverrides));
    }

    public static void applySyncedOverrides(Map<ResourceLocation, WeaponOverride> overrides) {
        syncedOverrides = Collections.unmodifiableMap(new LinkedHashMap<>(overrides));
        LOGGER.info("Applied {} synced weapon tweak overrides from server", syncedOverrides.size());
    }

    public static void clearSyncedOverrides() {
        syncedOverrides = null;
    }

    private static Map<ResourceLocation, DetectedWeaponStats> scanWeaponStats() {
        Map<ResourceLocation, DetectedWeaponStats> detectedStats = new LinkedHashMap<>();
        scanning = true;
        try {
            ForgeRegistries.ITEMS.getValues().stream()
                    .sorted(Comparator.comparing(item -> {
                        ResourceLocation itemId = ForgeRegistries.ITEMS.getKey(item);
                        return itemId == null ? "" : itemId.toString();
                    }))
                    .forEach(item -> detectItemStats(item, detectedStats));
        } finally {
            scanning = false;
        }

        return detectedStats;
    }

    private static void detectItemStats(Item item, Map<ResourceLocation, DetectedWeaponStats> detectedStats) {
        ResourceLocation itemId = ForgeRegistries.ITEMS.getKey(item);
        if (itemId == null) {
            return;
        }

        ItemStack stack = item.getDefaultInstance();
        if (stack.isEmpty()) {
            return;
        }

        Multimap<net.minecraft.world.entity.ai.attributes.Attribute, AttributeModifier> modifiers = stack.getAttributeModifiers(EquipmentSlot.MAINHAND);
        Collection<AttributeModifier> damageModifiers = modifiers.get(Attributes.ATTACK_DAMAGE);
        Collection<AttributeModifier> speedModifiers = modifiers.get(Attributes.ATTACK_SPEED);
        if (damageModifiers.isEmpty() && speedModifiers.isEmpty()) {
            return;
        }

        Double attackDamage = damageModifiers.isEmpty() ? null : computeAttributeValue(damageModifiers, BASE_ATTACK_DAMAGE);
        Double attackSpeed = speedModifiers.isEmpty() ? null : computeAttributeValue(speedModifiers, BASE_ATTACK_SPEED);
        detectedStats.put(itemId, new DetectedWeaponStats(stack.getHoverName().getString(), attackDamage, attackSpeed));
    }

    private static double computeAttributeValue(Collection<AttributeModifier> modifiers, double baseValue) {
        double valueAfterAdditions = baseValue;
        for (AttributeModifier modifier : modifiers) {
            if (modifier.getOperation() == AttributeModifier.Operation.ADDITION) {
                valueAfterAdditions += modifier.getAmount();
            }
        }

        double valueAfterBaseMultipliers = valueAfterAdditions;
        for (AttributeModifier modifier : modifiers) {
            if (modifier.getOperation() == AttributeModifier.Operation.MULTIPLY_BASE) {
                valueAfterBaseMultipliers += valueAfterAdditions * modifier.getAmount();
            }
        }

        double finalValue = valueAfterBaseMultipliers;
        for (AttributeModifier modifier : modifiers) {
            if (modifier.getOperation() == AttributeModifier.Operation.MULTIPLY_TOTAL) {
                finalValue *= 1.0D + modifier.getAmount();
            }
        }

        return round(finalValue);
    }

    private static void mergeAndSaveConfig(Map<ResourceLocation, DetectedWeaponStats> detectedStats) throws IOException {
        try (CommentedFileConfig config = openConfig()) {
            if (Files.exists(CONFIG_PATH)) {
                config.load();
            }

            config.set(List.of("meta", "format_version"), FORMAT_VERSION);
            config.set(List.of("meta", "generated_file"), CONFIG_PATH.getFileName().toString());
            config.setComment(List.of("items"), "Each section is keyed by item id. Set enabled=true to apply attack_damage and/or attack_speed.");

            for (Map.Entry<ResourceLocation, DetectedWeaponStats> entry : detectedStats.entrySet()) {
                ResourceLocation itemId = entry.getKey();
                DetectedWeaponStats detected = entry.getValue();
                SeedOverride seed = getSeedOverride(itemId);

                setIfMissing(config, itemPath(itemId, "enabled"), seed.enabled());
                setIfMissing(config, itemPath(itemId, "attack_damage"), seed.attackDamage() != null ? seed.attackDamage() : detected.attackDamage());
                setIfMissing(config, itemPath(itemId, "attack_speed"), seed.attackSpeed() != null ? seed.attackSpeed() : detected.attackSpeed());

                config.set(itemPath(itemId, "display_name"), detected.displayName());
                writeDetectedValue(config, itemId, "detected_attack_damage", detected.attackDamage());
                writeDetectedValue(config, itemId, "detected_attack_speed", detected.attackSpeed());
            }

            config.save();
        }
    }

    private static void writeDetectedValue(CommentedFileConfig config, ResourceLocation itemId, String key, Double value) {
        List<String> path = itemPath(itemId, key);
        if (value == null) {
            if (config.contains(path)) {
                config.remove(path);
            }
            return;
        }

        config.set(path, value);
    }

    private static void setIfMissing(CommentedFileConfig config, List<String> path, Object value) {
        if (value == null || config.contains(path)) {
            return;
        }

        config.set(path, value);
    }

    private static Map<ResourceLocation, WeaponOverride> readEnabledOverrides() {
        if (!Files.exists(CONFIG_PATH)) {
            return Collections.emptyMap();
        }

        Map<ResourceLocation, WeaponOverride> loadedOverrides = new HashMap<>();
        try (CommentedFileConfig config = openConfig()) {
            config.load();
            Object itemsObject = config.get("items");
            if (!(itemsObject instanceof UnmodifiableConfig itemsConfig)) {
                return Collections.emptyMap();
            }

            for (UnmodifiableConfig.Entry entry : itemsConfig.entrySet()) {
                ResourceLocation itemId = ResourceLocation.tryParse(entry.getKey());
                if (itemId == null || !(entry.getRawValue() instanceof UnmodifiableConfig itemConfig)) {
                    continue;
                }

                boolean enabled = itemConfig.getOrElse("enabled", false);
                if (!enabled) {
                    continue;
                }

                Double attackDamage = toDouble(itemConfig.getRaw("attack_damage"));
                Double attackSpeed = toDouble(itemConfig.getRaw("attack_speed"));
                if (attackDamage == null && attackSpeed == null) {
                    continue;
                }

                loadedOverrides.put(itemId, new WeaponOverride(attackDamage, attackSpeed));
            }
        } catch (Exception exception) {
            LOGGER.error("Failed to read weapon tweak overrides from {}", CONFIG_PATH, exception);
            return Collections.emptyMap();
        }

        return Collections.unmodifiableMap(loadedOverrides);
    }

    private static CommentedFileConfig openConfig() {
        return CommentedFileConfig.builder(CONFIG_PATH)
                .sync()
                .preserveInsertionOrder()
                .writingMode(WritingMode.REPLACE)
                .build();
    }

    private static List<String> itemPath(ResourceLocation itemId, String key) {
        return List.of("items", itemId.toString(), key);
    }

    private static Double toDouble(Object value) {
        if (value instanceof Number number) {
            return round(number.doubleValue());
        }
        return null;
    }

    private static double round(double value) {
        return Math.round(value * 100.0D) / 100.0D;
    }

    private static SeedOverride getSeedOverride(ResourceLocation itemId) {
        if (itemId.equals(ResourceLocation.fromNamespaceAndPath("aether", "valkyrie_axe"))) {
            return new SeedOverride(true, null, 1.2D);
        }

        if (itemId.equals(ResourceLocation.fromNamespaceAndPath("born_in_chaos_v1", "darkwarblade"))) {
            return new SeedOverride(true, 16.0D, 1.0D);
        }

        if ("iceandfire".equals(itemId.getNamespace()) && itemId.getPath().startsWith("dragonsteel_")) {
            if (itemId.getPath().endsWith("_sword")) {
                return new SeedOverride(true, 17.0D, null);
            }
            if (itemId.getPath().endsWith("_axe")) {
                return new SeedOverride(true, 22.0D, null);
            }
            if (itemId.getPath().endsWith("_pickaxe")) {
                return new SeedOverride(true, 18.0D, null);
            }
            if (itemId.getPath().endsWith("_shovel")) {
                return new SeedOverride(true, 18.5D, null);
            }
            if (itemId.getPath().endsWith("_hoe")) {
                return new SeedOverride(true, 2.0D, null);
            }
        }

        return new SeedOverride(false, null, null);
    }

    public record WeaponOverride(Double attackDamage, Double attackSpeed) {
    }

    private record DetectedWeaponStats(String displayName, Double attackDamage, Double attackSpeed) {
    }

    private record SeedOverride(boolean enabled, Double attackDamage, Double attackSpeed) {
    }
}
