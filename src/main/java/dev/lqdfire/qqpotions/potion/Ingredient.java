package dev.lqdfire.qqpotions.potion;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.potion.PotionEffectType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * One thing dropped into a cauldron: either a real potion (with expanded effects)
 * or a form selector such as gunpowder / dragon breath.
 */
public record Ingredient(@NotNull Material material, int color, @NotNull List<EffectEntry> effects) {

    public boolean isPotion() {
        return material == Material.POTION || material == Material.SPLASH_POTION || material == Material.LINGERING_POTION;
    }

    /** {@code MATERIAL~color~effect;effect}. Materials never contain '~' or ';'. */
    public String serialize() {
        final StringBuilder builder = new StringBuilder();
        builder.append(material.name()).append('~').append(color).append('~');
        for (int i = 0; i < effects.size(); i++) {
            if (i > 0) {
                builder.append(';');
            }
            builder.append(effects.get(i).serialize());
        }
        return builder.toString();
    }

    public static @Nullable Ingredient parse(final @Nullable String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        final String[] parts = value.split("~", -1);
        if (parts.length < 3) {
            return null;
        }
        final Material material = Material.matchMaterial(parts[0]);
        if (material == null) {
            return null;
        }
        final int color;
        try {
            color = Integer.parseInt(parts[1]);
        } catch (final NumberFormatException exception) {
            return null;
        }
        final List<EffectEntry> effects = new ArrayList<>();
        if (!parts[2].isBlank()) {
            for (final String encoded : parts[2].split(";")) {
                final EffectEntry entry = parseEffect(encoded);
                if (entry != null) {
                    effects.add(entry);
                }
            }
        }
        return new Ingredient(material, color, List.copyOf(effects));
    }

    private static @Nullable EffectEntry parseEffect(final String encoded) {
        final int last = encoded.lastIndexOf(':');
        if (last <= 0) {
            return null;
        }
        final int previous = encoded.lastIndexOf(':', last - 1);
        if (previous <= 0) {
            return null;
        }
        final String key = encoded.substring(0, previous);
        try {
            final int level = Integer.parseInt(encoded.substring(previous + 1, last));
            final int duration = Integer.parseInt(encoded.substring(last + 1));
            final NamespacedKey namespacedKey = NamespacedKey.fromString(key);
            if (namespacedKey == null) {
                return null;
            }
            final PotionEffectType type = Registry.EFFECT.get(namespacedKey);
            if (type == null) {
                return null;
            }
            return new EffectEntry(type, level, duration);
        } catch (final NumberFormatException exception) {
            return null;
        }
    }
}
