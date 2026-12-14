package dev.lqdfire.qqpotions.config;

import dev.lqdfire.qqpotions.potion.EffectEntry;
import dev.lqdfire.qqpotions.util.TimeUtil;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.inventory.ItemRarity;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Typed, reloadable view over config.yml. All getters are cheap; the object is
 * mutable so {@code /qqpotions reload} can repopulate it in place while managers
 * keep their reference.
 */
public final class QQConfig {

    public record Rarity(int tier, @NotNull String name, @NotNull String loreColor, @NotNull ItemRarity itemRarity) {
    }

    /** How the item tooltip lists potion effects. */
    public enum EffectList {
        /** Vanilla tooltip only; the plugin adds no effect lore. */
        VANILLA,
        /** Plugin lore only; the vanilla potion section is hidden. */
        CUSTOM,
        /** Both lists (legacy behaviour). */
        BOTH;

        public static EffectList parse(final @Nullable String value) {
            if (value == null || value.isBlank()) {
                return CUSTOM;
            }
            return switch (value.trim().toUpperCase(Locale.ROOT)) {
                case "VANILLA", "MINECRAFT", "NONE" -> VANILLA;
                case "BOTH", "ALL" -> BOTH;
                default -> CUSTOM;
            };
        }
    }

    private FileConfiguration raw;

    private boolean debug;
    private boolean anvilEnabled;
    private boolean cauldronEnabled;
    private boolean barrelEnabled;
    private boolean arrowCraftEnabled;
    private boolean extractEnabled;

    private int anvilMaxEffects;
    private String anvilUsePermission;
    private String anvilFreePermission;
    private String anvilStackPermissionPrefix;
    private boolean anvilUseRarityName;
    private boolean anvilAllowSameEffects;
    private int anvilCostBase;
    private int anvilCostPerEffect;
    private int anvilCostPerLevel;
    private int anvilCostPerRarity;
    private int anvilCostMax;
    private String anvilResultName;
    private String anvilTooManyMessage;
    private String anvilNotEnoughXpMessage;

    private String arrowCraftPermission;

    private int extractXpCost;
    private String extractPermission;
    private String extractFreePermission;

    private int cauldronMaxEffects;
    private int cauldronMaxIngredients;
    private int cauldronBrewSeconds;
    private String cauldronUsePermission;
    private Material splashIngredient;
    private Material lingeringIngredient;
    private boolean cauldronConsumeCreative;
    private boolean cauldronParticles;
    private boolean cauldronAddParticles;
    private boolean cauldronReturnBottle;
    private boolean cauldronRunEarly;
    private String barrelPermission;

    private boolean dangerEnabled;
    private String dangerSymbol;
    private String dangerSeparator;
    private final Set<String> dangerEffects = new HashSet<>();

    private EffectList effectList;
    private String loreHeader;
    private String effectLine;
    private String effectLineTimed;
    private boolean showDuration;
    private String durationLine;
    private final List<String> numerals = new ArrayList<>();
    private final Map<String, String> effectNames = new LinkedHashMap<>();
    private final Map<String, Integer> effectMaxLevels = new LinkedHashMap<>();
    private int defaultMaxLevel;
    private final Map<String, Integer> effectMaxDuration = new LinkedHashMap<>();
    private final Map<String, Integer> effectBarrelMax = new LinkedHashMap<>();
    private final Map<String, Integer> effectBarrelBonus = new LinkedHashMap<>();
    private final Set<String> effectBarrelDisabled = new HashSet<>();
    private final Map<Integer, Rarity> rarities = new TreeMap<>();

    private int barrelMaxLevel;
    private final Map<Integer, Integer> barrelSeconds = new TreeMap<>();
    private boolean barrelNotifyOwner;

    private String reloadMessage;
    private String noPermissionMessage;
    private String playerOnlyMessage;
    private String inventoryFullMessage;

    public QQConfig(@NotNull final FileConfiguration raw) {
        this.raw = raw;
        reload();
    }

    public void reload(@NotNull final FileConfiguration raw) {
        this.raw = raw;
        reload();
    }

    public void reload() {
        // Lowercase is the documented key; "Debug" is accepted as an alias.
        debug = raw.getBoolean("debug", raw.getBoolean("Debug", false));
        // Every mechanic has its own "enabled" switch. "Enabled" is accepted as an
        // alias and the old features.* keys still work for existing configs.
        anvilEnabled = enabled("anvil", "features.anvil", true);
        cauldronEnabled = enabled("cauldron", "features.cauldron", true);
        barrelEnabled = enabled("barrel-aging", null, false)
                || (raw.isSet("barrel-aging.enable") && raw.getBoolean("barrel-aging.enable"));
        barrelPermission = raw.getString("barrel-aging.permission", "qqpotions.barrel.use");
        arrowCraftEnabled = enabled("arrow-crafting", null, true);
        arrowCraftPermission = raw.getString("arrow-crafting.permission", "qqpotions.craft.arrow");
        extractEnabled = enabled("extract", null, true);
        extractPermission = raw.getString("extract.permission", "qqpotions.extract");
        extractFreePermission = raw.getString("extract.free-permission", "qqpotions.extract.free");
        extractXpCost = Math.max(0, raw.getInt("extract.xp-cost-levels", 0));

        anvilMaxEffects = Math.max(1, raw.getInt("anvil.max-effects", 4));
        anvilUsePermission = raw.getString("anvil.use-permission", "qqpotions.anvil.use");
        anvilFreePermission = raw.getString("anvil.free-permission", "qqpotions.anvil.free");
        anvilStackPermissionPrefix = raw.getString("anvil.stack-permission-prefix", "qqpotions.mixstack.");
        anvilUseRarityName = raw.getBoolean("anvil.use-rarity-name", true);
        anvilAllowSameEffects = raw.getBoolean("anvil.allow-same-effects", false);
        final ConfigurationSection anvilCost = raw.getConfigurationSection("anvil.xp-cost");
        if (anvilCost != null) {
            anvilCostBase = Math.max(0, anvilCost.getInt("base", 1));
            anvilCostPerEffect = Math.max(0, anvilCost.getInt("per-effect", 1));
            anvilCostPerLevel = Math.max(0, anvilCost.getInt("per-level", 0));
            anvilCostPerRarity = Math.max(0, anvilCost.getInt("per-rarity", 1));
            anvilCostMax = Math.max(0, anvilCost.getInt("max", 0));
        } else {
            // Legacy flat cost kept working for old configs.
            anvilCostBase = Math.max(0, raw.getInt("anvil.xp-cost-levels", 1));
            anvilCostPerEffect = 0;
            anvilCostPerLevel = 0;
            anvilCostPerRarity = 0;
            anvilCostMax = 0;
        }
        anvilResultName = raw.getString("anvil.result-name", "&dОбъединённое зелье");
        anvilTooManyMessage = raw.getString("anvil.too-many-effects-message", "&cСлишком много эффектов! Максимум: &e{max}");
        anvilNotEnoughXpMessage = raw.getString("anvil.not-enough-xp-message", "&cНужно &e{levels}&c уровней опыта.");

        cauldronMaxEffects = Math.max(1, raw.getInt("cauldron.max-effects", 4));
        cauldronMaxIngredients = Math.max(1, raw.getInt("cauldron.max-ingredients", 5));
        cauldronBrewSeconds = Math.max(0, raw.getInt("cauldron.brew-time-seconds", 60));
        cauldronUsePermission = raw.getString("cauldron.use-permission", "qqpotions.cauldron.use");
        cauldronConsumeCreative = raw.getBoolean("cauldron.consume-in-creative", true);
        cauldronParticles = raw.getBoolean("cauldron.particles", true);
        cauldronAddParticles = raw.getBoolean("cauldron.add-particles", true);
        cauldronReturnBottle = raw.getBoolean("cauldron.return-empty-bottle", true);
        cauldronRunEarly = raw.getBoolean("cauldron.run-before-other-plugins", true);
        splashIngredient = material(raw.getString("cauldron.form.splash-ingredient", "GUNPOWDER"), Material.GUNPOWDER);
        lingeringIngredient = material(raw.getString("cauldron.form.lingering-ingredient", "DRAGON_BREATH"), Material.DRAGON_BREATH);

        effectList = EffectList.parse(raw.getString("display.effect-list", "CUSTOM"));
        loreHeader = raw.getString("display.lore-header", "&7Эффекты:");
        effectLine = raw.getString("display.effect-line", "{color}{effect} {numeral}");
        effectLineTimed = raw.getString("display.effect-line-timed", "{color}{effect} {numeral} &8({duration})");
        showDuration = raw.getBoolean("display.show-duration", false);
        durationLine = raw.getString("display.duration-line", "&8  {duration}");

        dangerEnabled = raw.getBoolean("display.danger.enabled", true);
        dangerSymbol = raw.getString("display.danger.symbol", "&c☠");
        dangerSeparator = raw.getString("display.danger.separator", " ");
        dangerEffects.clear();
        final List<String> configuredDanger = raw.isSet("display.danger.effects")
                ? raw.getStringList("display.danger.effects")
                : DEFAULT_DANGEROUS_EFFECTS;
        for (final String key : configuredDanger) {
            dangerEffects.add(normalizeKey(key));
        }

        numerals.clear();
        numerals.addAll(raw.getStringList("display.level-numerals"));
        if (numerals.isEmpty()) {
            numerals.addAll(List.of("I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"));
        }

        effectNames.clear();
        final ConfigurationSection names = raw.getConfigurationSection("display.effect-names");
        if (names != null) {
            for (final String key : names.getKeys(false)) {
                final String value = names.getString(key);
                if (value != null) {
                    effectNames.put(key.toLowerCase(Locale.ROOT), value);
                }
            }
        }

        effectMaxLevels.clear();
        effectMaxDuration.clear();
        effectBarrelMax.clear();
        effectBarrelBonus.clear();
        effectBarrelDisabled.clear();
        defaultMaxLevel = Math.max(1, raw.getInt("effect-max-levels.default-max-level", 5));
        // Legacy per-effect limits written in the player's own file.
        final ConfigurationSection legacy = raw.getConfigurationSection("effect-max-levels");
        final Set<String> legacyKeys = new HashSet<>();
        if (legacy != null) {
            for (final String key : legacy.getKeys(false)) {
                if (!"default-max-level".equalsIgnoreCase(key) && raw.isSet("effect-max-levels." + key)) {
                    legacyKeys.add(key.toLowerCase(Locale.ROOT));
                }
            }
        }
        final ConfigurationSection effectsSection = raw.getConfigurationSection("effects");
        final Set<String> allKeys = new HashSet<>(legacyKeys);
        if (effectsSection != null) {
            for (final String key : effectsSection.getKeys(false)) {
                allKeys.add(key.toLowerCase(Locale.ROOT));
            }
        }
        for (final String key : allKeys) {
            final String base = "effects." + key + ".";
            int max;
            if (raw.isSet(base + "max-level")) {
                max = raw.getInt(base + "max-level", defaultMaxLevel);
            } else if (legacyKeys.contains(key)) {
                max = raw.getInt("effect-max-levels." + key, defaultMaxLevel);
            } else {
                max = raw.getInt(base + "max-level", defaultMaxLevel);
            }
            max = Math.max(1, max);
            effectMaxLevels.put(key, max);
            final int duration = raw.getInt(base + "max-duration", 0);
            if (duration > 0) {
                effectMaxDuration.put(key, duration);
            }
            effectBarrelMax.put(key, Math.max(1, Math.min(max, raw.getInt(base + "barrel-max-level", max))));
            final int bonus = raw.getInt(base + "barrel-duration-bonus", 0);
            if (bonus > 0) {
                effectBarrelBonus.put(key, bonus);
            }
            if (!raw.getBoolean(base + "barrel", true)) {
                effectBarrelDisabled.add(key);
            }
        }

        rarities.clear();
        final ConfigurationSection raritySection = raw.getConfigurationSection("display.rarity");
        if (raritySection != null) {
            for (final String key : raritySection.getKeys(false)) {
                try {
                    final int tier = Integer.parseInt(key);
                    final ConfigurationSection entry = raritySection.getConfigurationSection(key);
                    if (entry == null) {
                        continue;
                    }
                    rarities.put(tier, new Rarity(
                            tier,
                            entry.getString("name", "&fСвареное зелье"),
                            entry.getString("lore-color", "&f"),
                            itemRarity(entry.getString("rarity", "COMMON"))
                    ));
                } catch (final NumberFormatException ignored) {
                    // Ignore malformed tier keys instead of disabling the plugin.
                }
            }
        }
        if (rarities.isEmpty()) {
            rarities.put(1, new Rarity(1, "&fСвареное зелье", "&f", ItemRarity.COMMON));
        }

        // "max-level" is an optional extra cap. When it is omitted or <= 0 the
        // highest configured effect limit is used, so aging cannot push a vanilla
        // level-3 effect to 4 or 5 just because the barrel limit was 5.
        final Object configuredBarrelMax = raw.get("barrel-aging.max-level");
        if (configuredBarrelMax instanceof Number number && number.intValue() > 0) {
            barrelMaxLevel = number.intValue();
        } else {
            barrelMaxLevel = maxEffectLevel();
        }
        barrelNotifyOwner = raw.getBoolean("barrel-aging.notify-owner", true);
        barrelSeconds.clear();
        final ConfigurationSection seconds = raw.getConfigurationSection("barrel-aging.seconds-per-level");
        if (seconds != null) {
            for (final String key : seconds.getKeys(false)) {
                try {
                    barrelSeconds.put(Integer.parseInt(key), Math.max(1, seconds.getInt(key)));
                } catch (final NumberFormatException ignored) {
                    // Ignore malformed keys.
                }
            }
        }

        reloadMessage = raw.getString("messages.reloaded", "&aQQPotions перезагружен.");
        noPermissionMessage = raw.getString("messages.no-permission", "&cНедостаточно прав.");
        playerOnlyMessage = raw.getString("messages.player-only", "&cКоманда доступна только игрокам.");
        inventoryFullMessage = raw.getString("messages.inventory-full", "&cВ инвентаре нет места.");
    }

    /** Vanilla effects of the HARMFUL category (the red ones in the vanilla tooltip). */
    public static final List<String> DEFAULT_DANGEROUS_EFFECTS = List.of(
            "slowness", "mining_fatigue", "instant_damage", "nausea", "blindness", "hunger",
            "weakness", "poison", "wither", "levitation", "unluck", "darkness",
            "wind_charged", "weaving", "oozing", "infested");

    private static String normalizeKey(final String key) {
        String value = key == null ? "" : key.trim().toLowerCase(Locale.ROOT);
        if (value.startsWith("minecraft:")) {
            value = value.substring("minecraft:".length());
        }
        return value;
    }

    /** {@code <section>.enabled} (or {@code Enabled}), then the legacy key, then the default. */
    private boolean enabled(final String section, final @Nullable String legacy, final boolean fallback) {
        if (raw.isSet(section + ".enabled")) {
            return raw.getBoolean(section + ".enabled");
        }
        if (raw.isSet(section + ".Enabled")) {
            return raw.getBoolean(section + ".Enabled");
        }
        if (legacy != null && raw.isSet(legacy)) {
            return raw.getBoolean(legacy);
        }
        return fallback;
    }

    private static Material material(final @Nullable String value, final Material fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        final Material material = Material.matchMaterial(value);
        return material == null ? fallback : material;
    }

    private static ItemRarity itemRarity(final @Nullable String value) {
        if (value == null || value.isBlank()) {
            return ItemRarity.COMMON;
        }
        try {
            return ItemRarity.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (final IllegalArgumentException ignored) {
            return ItemRarity.COMMON;
        }
    }

    /* ---------------- Feature switches ---------------- */

    public boolean debugEnabled() {
        return debug;
    }

    public boolean anvilEnabled() {
        return anvilEnabled;
    }

    public boolean cauldronEnabled() {
        return cauldronEnabled;
    }

    public boolean barrelEnabled() {
        return barrelEnabled;
    }

    public String barrelPermission() {
        return barrelPermission;
    }

    public boolean anvilAllowSameEffects() {
        return anvilAllowSameEffects;
    }

    public boolean cauldronAddParticles() {
        return cauldronAddParticles;
    }

    public boolean cauldronRunEarly() {
        return cauldronRunEarly;
    }

    public boolean cauldronReturnBottle() {
        return cauldronReturnBottle;
    }

    public boolean isDangerous(final @NotNull EffectEntry entry) {
        return dangerEnabled && dangerEffects.contains(normalizeKey(entry.key()));
    }

    public boolean arrowCraftEnabled() {
        return arrowCraftEnabled;
    }

    public String arrowCraftPermission() {
        return arrowCraftPermission;
    }

    public boolean extractEnabled() {
        return extractEnabled;
    }

    public String extractPermission() {
        return extractPermission;
    }

    public String extractFreePermission() {
        return extractFreePermission;
    }

    public int extractXpCost() {
        return extractXpCost;
    }

    /* ---------------- Anvil ---------------- */

    public int anvilMaxEffects() {
        return anvilMaxEffects;
    }

    public String anvilUsePermission() {
        return anvilUsePermission;
    }

    public String anvilFreePermission() {
        return anvilFreePermission;
    }

    public String anvilStackPermissionPrefix() {
        return anvilStackPermissionPrefix;
    }

    public boolean anvilUseRarityName() {
        return anvilUseRarityName;
    }

    /**
     * Experience levels charged for a combined potion.
     * <p>
     * The cost is the sum of a flat base, a component per effect, a component per
     * total effect level and a component per rarity tier. {@code anvil.xp-cost.max}
     * can cap it; {@code 0} means no cap, so the result is not limited by the
     * vanilla anvil's 40-level display limit.
     */
    public int anvilXpCost(final @NotNull List<EffectEntry> effects) {
        int tier = 1;
        int totalLevels = 0;
        for (final EffectEntry effect : effects) {
            tier = Math.max(tier, effect.level());
            totalLevels += effect.level();
        }
        long cost = (long) anvilCostBase
                + (long) anvilCostPerEffect * effects.size()
                + (long) anvilCostPerLevel * totalLevels
                + (long) anvilCostPerRarity * tier;
        if (anvilCostMax > 0) {
            cost = Math.min(cost, anvilCostMax);
        }
        return (int) Math.max(0L, Math.min(Integer.MAX_VALUE, cost));
    }

    public String anvilResultName() {
        return anvilResultName;
    }

    public String anvilTooManyMessage() {
        return anvilTooManyMessage;
    }

    public String anvilNotEnoughXpMessage() {
        return anvilNotEnoughXpMessage;
    }

    /* ---------------- Cauldron ---------------- */

    public int cauldronMaxEffects() {
        return cauldronMaxEffects;
    }

    public int cauldronMaxIngredients() {
        return cauldronMaxIngredients;
    }

    public int cauldronBrewSeconds() {
        return cauldronBrewSeconds;
    }

    public String cauldronUsePermission() {
        return cauldronUsePermission;
    }

    public boolean cauldronConsumeCreative() {
        return cauldronConsumeCreative;
    }

    public boolean cauldronParticles() {
        return cauldronParticles;
    }

    public Material splashIngredient() {
        return splashIngredient;
    }

    public Material lingeringIngredient() {
        return lingeringIngredient;
    }

    public boolean isFormSelector(final @Nullable Material material) {
        return material != null && (material == splashIngredient || material == lingeringIngredient);
    }

    public String cauldronMessage(final String key, final String fallback) {
        return raw.getString("messages.cauldron." + key, fallback);
    }

    public String extractMessage(final String key, final String fallback) {
        return raw.getString("messages.extract." + key, fallback);
    }

    public String arrowMessage(final String key, final String fallback) {
        return raw.getString("messages.arrow." + key, fallback);
    }

    /* ---------------- Display ---------------- */

    public @NotNull EffectList effectList() {
        return effectList;
    }

    public String loreHeader() {
        return loreHeader;
    }

    public boolean showDuration() {
        return showDuration;
    }

    public String durationLine() {
        return durationLine;
    }

    /** Duration limit in ticks for an effect, or {@code Integer.MAX_VALUE} when unlimited. */
    public int maxDurationTicks(final String effectKey) {
        final Integer seconds = effectMaxDuration.get(effectKey.toLowerCase(Locale.ROOT));
        return seconds == null ? Integer.MAX_VALUE : seconds * 20;
    }

    public boolean barrelAllows(final String effectKey) {
        return !effectBarrelDisabled.contains(effectKey.toLowerCase(Locale.ROOT));
    }

    public int barrelMaxLevelFor(final String effectKey) {
        return effectBarrelMax.getOrDefault(effectKey.toLowerCase(Locale.ROOT), maxLevel(effectKey));
    }

    public int barrelDurationBonusTicks(final String effectKey) {
        return effectBarrelBonus.getOrDefault(effectKey.toLowerCase(Locale.ROOT), 0) * 20;
    }

    public int maxLevel(final String effectKey) {
        return effectMaxLevels.getOrDefault(effectKey.toLowerCase(Locale.ROOT), defaultMaxLevel);
    }

    /** Highest level any effect is allowed to reach under {@code effect-max-levels}. */
    public int maxEffectLevel() {
        int max = Math.max(1, defaultMaxLevel);
        for (final int value : effectMaxLevels.values()) {
            max = Math.max(max, value);
        }
        return max;
    }

    public String effectName(final String effectKey) {
        final String configured = effectNames.get(effectKey.toLowerCase(Locale.ROOT));
        if (configured != null) {
            return configured;
        }
        final String[] words = effectKey.toLowerCase(Locale.ROOT).replace('_', ' ').split(" ");
        final StringBuilder builder = new StringBuilder(effectKey.length());
        for (final String word : words) {
            if (word.isEmpty()) {
                continue;
            }
            if (!builder.isEmpty()) {
                builder.append(' ');
            }
            builder.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return builder.toString();
    }

    public String numeral(final int level) {
        if (level >= 1 && level <= numerals.size()) {
            return numerals.get(level - 1);
        }
        return Integer.toString(level);
    }

    public @NotNull Rarity rarity(final int tier) {
        final Rarity exact = rarities.get(tier);
        if (exact != null) {
            return exact;
        }
        // For levels above the configured table, use the highest defined tier so
        // custom effect limits keep producing a sensible name and colour.
        Rarity best = null;
        for (final Map.Entry<Integer, Rarity> entry : rarities.entrySet()) {
            if (entry.getKey() <= tier && (best == null || entry.getKey() > best.tier())) {
                best = entry.getValue();
            }
        }
        if (best != null) {
            return best;
        }
        final Rarity fallback = rarities.get(1);
        return fallback == null ? new Rarity(1, "&fСвареное зелье", "&f", ItemRarity.COMMON) : fallback;
    }

    public @NotNull String formatEffectLine(final @NotNull EffectEntry entry) {
        final Rarity rarity = rarity(entry.level());
        // Instant effects have no meaningful duration, so they use the short line.
        // Timed effects use the timed line and show level + duration together,
        // matching vanilla instead of duplicating the vanilla tooltip.
        final boolean timed = !showDuration && !entry.type().isInstant();
        final String template = timed ? effectLineTimed : effectLine;
        // A skull marks harmful effects without touching the level or the time.
        // Templates from older configs have no {danger}, so it is appended there.
        final String danger = isDangerous(entry) ? dangerSeparator + dangerSymbol : "";
        final String body = template.contains("{danger}")
                ? template.replace("{danger}", danger)
                : template + danger;
        return body
                .replace("{color}", rarity.loreColor())
                .replace("{effect}", effectName(entry.key()))
                .replace("{level}", Integer.toString(entry.level()))
                .replace("{numeral}", numeral(entry.level()))
                .replace("{duration}", TimeUtil.formatDuration(entry.durationTicks()));
    }

    public @NotNull String formatDurationLine(final @NotNull EffectEntry entry) {
        return durationLine.replace("{duration}", TimeUtil.formatDuration(entry.durationTicks()));
    }

    /* ---------------- Barrel ---------------- */

    public int barrelMaxLevel() {
        return barrelMaxLevel;
    }

    public int barrelSecondsFor(final int tier) {
        return barrelSeconds.getOrDefault(tier, -1);
    }

    public boolean barrelNotifyOwner() {
        return barrelNotifyOwner;
    }

    public String barrelMessage(final String key, final String fallback) {
        return raw.getString("barrel-aging.messages." + key, fallback);
    }

    /* ---------------- Messages ---------------- */

    public String reloadMessage() {
        return reloadMessage;
    }

    public String noPermissionMessage() {
        return noPermissionMessage;
    }

    public String playerOnlyMessage() {
        return playerOnlyMessage;
    }

    public String inventoryFullMessage() {
        return inventoryFullMessage;
    }
}
