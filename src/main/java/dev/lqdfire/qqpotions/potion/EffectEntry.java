package dev.lqdfire.qqpotions.potion;

import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * A single potion effect with a 1-based level. Minecraft amplifiers are 0-based,
 * so level 1 == amplifier 0.
 */
public record EffectEntry(PotionEffectType type, int level, int durationTicks) {

    public EffectEntry {
        if (type == null) {
            throw new IllegalArgumentException("type");
        }
        level = Math.max(1, level);
        durationTicks = Math.max(1, durationTicks);
    }

    public String key() {
        return type.getKey().getKey();
    }

    public String fullKey() {
        return type.getKey().toString();
    }

    public PotionEffect toPotionEffect() {
        return new PotionEffect(type, durationTicks, level - 1, false, true, true);
    }

    public EffectEntry withLevel(final int newLevel) {
        return new EffectEntry(type, newLevel, durationTicks);
    }

    public EffectEntry withDuration(final int newDuration) {
        return new EffectEntry(type, level, newDuration);
    }

    /** Serialized as {@code namespace:key:level:duration}. */
    public String serialize() {
        return fullKey() + ":" + level + ":" + durationTicks;
    }
}
