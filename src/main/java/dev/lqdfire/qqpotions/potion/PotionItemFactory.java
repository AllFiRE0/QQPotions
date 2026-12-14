package dev.lqdfire.qqpotions.potion;

import dev.lqdfire.qqpotions.config.QQConfig;
import dev.lqdfire.qqpotions.util.Text;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Creates, reads and upgrades QQPotions items. All identity information is stored
 * in the item's persistent data container so it survives serialization, shops and
 * server restarts without relying on lore parsing.
 */
public final class PotionItemFactory {

    public static final int DEFAULT_COLOR = 0x385DC6;
    /** Vanilla tipped arrows apply one eighth of the potion duration. */
    public static final int ARROW_DURATION_DIVISOR = 8;
    private static final int DATA_VERSION = 1;

    public record PotionSample(@NotNull List<EffectEntry> effects, int color) {
    }

    public record MergeResult(@NotNull List<EffectEntry> effects, int color, boolean overflow) {
    }

    private final QQConfig config;

    private final NamespacedKey keyBrewed;
    private final NamespacedKey keyVersion;
    private final NamespacedKey keyIdentity;
    private final NamespacedKey keyTier;
    private final NamespacedKey keyOrigin;
    /** Legacy per-item random id (v1.0). No longer written; stripped from old items so they can stack. */
    private final NamespacedKey keyLegacyUid;
    private final NamespacedKey keyOwner;
    private final NamespacedKey keyNextAge;

    public PotionItemFactory(@NotNull final Plugin plugin, @NotNull final QQConfig config) {
        this.config = config;
        this.keyBrewed = new NamespacedKey(plugin, "brewed");
        this.keyVersion = new NamespacedKey(plugin, "version");
        this.keyIdentity = new NamespacedKey(plugin, "identity");
        this.keyTier = new NamespacedKey(plugin, "tier");
        this.keyOrigin = new NamespacedKey(plugin, "origin");
        this.keyLegacyUid = new NamespacedKey(plugin, "uid");
        this.keyOwner = new NamespacedKey(plugin, "owner");
        this.keyNextAge = new NamespacedKey(plugin, "next_age_at");
    }

    /* ---------------- Type checks ---------------- */

    public static boolean isPotion(final @Nullable ItemStack stack) {
        return stack != null && (stack.getType() == Material.POTION
                || stack.getType() == Material.SPLASH_POTION
                || stack.getType() == Material.LINGERING_POTION);
    }

    public boolean isQQPotion(final @Nullable ItemStack stack) {
        if (stack == null || !isPotion(stack)) {
            return false;
        }
        return isBrewed(stack);
    }

    public static boolean isArrow(final @Nullable ItemStack stack) {
        return stack != null && stack.getType() == Material.TIPPED_ARROW;
    }

    public boolean isQQArrow(final @Nullable ItemStack stack) {
        return isArrow(stack) && isBrewed(stack);
    }

    /** A QQPotions potion or arrow, i.e. an item with the brewed marker. */
    public boolean isCustomEffectItem(final @Nullable ItemStack stack) {
        return (isPotion(stack) || isArrow(stack)) && isBrewed(stack);
    }

    public static boolean isEmptyBottle(final @Nullable ItemStack stack) {
        return stack != null && stack.getType() == Material.GLASS_BOTTLE;
    }

    private boolean isBrewed(final @NotNull ItemStack stack) {
        final ItemMeta meta = stack.getItemMeta();
        return meta != null && meta.getPersistentDataContainer().has(keyBrewed, PersistentDataType.BYTE);
    }

    /* ---------------- Reading ---------------- */

    public @NotNull List<EffectEntry> readEffects(final @Nullable ItemStack stack) {
        if (stack == null || !(stack.getItemMeta() instanceof PotionMeta meta)) {
            return List.of();
        }
        final Map<String, EffectEntry> merged = new LinkedHashMap<>();
        for (final PotionEffect effect : meta.getCustomEffects()) {
            mergeEffect(merged, effect);
        }
        final PotionType base = meta.getBasePotionType();
        if (base != null && base != PotionType.WATER && base != PotionType.AWKWARD
                && base != PotionType.MUNDANE && base != PotionType.THICK) {
            for (final PotionEffect effect : base.getPotionEffects()) {
                mergeEffect(merged, effect);
            }
        }
        return new ArrayList<>(merged.values());
    }

    private static void mergeEffect(final Map<String, EffectEntry> merged, final PotionEffect effect) {
        if (effect.getType() == null) {
            return;
        }
        final String key = effect.getType().getKey().toString();
        final EffectEntry candidate = new EffectEntry(effect.getType(), effect.getAmplifier() + 1, effect.getDuration());
        merged.merge(key, candidate, PotionItemFactory::stronger);
    }

    /**
     * Keeps a real level/duration pair instead of mixing the strongest level with
     * the longest duration. This is what makes merged potions stay vanilla-like:
     * speed I (3:00) + speed II (1:30) gives speed II (1:30), not speed II (3:00).
     */
    private static EffectEntry stronger(final EffectEntry current, final EffectEntry candidate) {
        if (candidate.level() > current.level()) {
            return candidate;
        }
        if (candidate.level() < current.level()) {
            return current;
        }
        return candidate.durationTicks() > current.durationTicks() ? candidate : current;
    }

    public int readColor(final @Nullable ItemStack stack) {
        if (stack == null || !(stack.getItemMeta() instanceof PotionMeta meta)) {
            return DEFAULT_COLOR;
        }
        final Color color = meta.getColor();
        if (color != null) {
            return color.asRGB();
        }
        return averageEffectColor(readEffects(stack));
    }

    /** Blended colour of the given effects, used when a source item is stripped. */
    public int colorOfEffects(final @NotNull List<EffectEntry> effects) {
        return averageEffectColor(effects);
    }

    private static int averageEffectColor(final List<EffectEntry> effects) {
        long red = 0;
        long green = 0;
        long blue = 0;
        int count = 0;
        for (final EffectEntry entry : effects) {
            final Color color = entry.type().getColor();
            if (color == null) {
                continue;
            }
            red += color.getRed();
            green += color.getGreen();
            blue += color.getBlue();
            count++;
        }
        if (count == 0) {
            return DEFAULT_COLOR;
        }
        return (int) ((red / count) << 16 | (green / count) << 8 | (blue / count));
    }

    public static int blendColors(final Collection<Integer> colors) {
        if (colors.isEmpty()) {
            return DEFAULT_COLOR;
        }
        long red = 0;
        long green = 0;
        long blue = 0;
        for (final int color : colors) {
            red += (color >> 16) & 0xFF;
            green += (color >> 8) & 0xFF;
            blue += color & 0xFF;
        }
        final int count = colors.size();
        return (int) ((red / count) << 16 | (green / count) << 8 | (blue / count));
    }

    public @NotNull PotionSample sample(final @NotNull ItemStack stack) {
        return new PotionSample(readEffects(stack), readColor(stack));
    }

    /* ---------------- Merging ---------------- */

    public @NotNull MergeResult mergeSamples(final @NotNull Collection<PotionSample> samples, final int maxEffects) {
        final Map<String, EffectEntry> merged = new LinkedHashMap<>();
        final List<Integer> colors = new ArrayList<>(samples.size());

        for (final PotionSample sample : samples) {
            colors.add(sample.color());
            for (final EffectEntry raw : sample.effects()) {
                final int level = Math.min(raw.level(), config.maxLevel(raw.key()));
                final int duration = raw.type().isInstant()
                        ? raw.durationTicks()
                        : Math.min(raw.durationTicks(), config.maxDurationTicks(raw.key()));
                final EffectEntry capped = new EffectEntry(raw.type(), level, duration);
                merged.merge(capped.key(), capped, PotionItemFactory::stronger);
            }
        }

        final boolean overflow = merged.size() > maxEffects;
        final List<EffectEntry> sorted = new ArrayList<>(merged.values());
        sorted.sort(Comparator
                .comparingInt(EffectEntry::level).reversed()
                .thenComparing(Comparator.comparingInt(EffectEntry::durationTicks).reversed())
                .thenComparing(EffectEntry::key));
        final List<EffectEntry> finalEffects = overflow
                ? List.copyOf(sorted.subList(0, Math.max(0, maxEffects)))
                : List.copyOf(sorted);

        return new MergeResult(finalEffects, blendColors(colors), overflow);
    }

    public @NotNull MergeResult mergeItems(final @NotNull Collection<ItemStack> items, final int maxEffects) {
        final List<PotionSample> samples = new ArrayList<>(items.size());
        for (final ItemStack item : items) {
            if (isPotion(item)) {
                samples.add(sample(item));
            }
        }
        return mergeSamples(samples, maxEffects);
    }

    public @NotNull MergeResult mergeIngredients(final @NotNull Collection<Ingredient> ingredients, final int maxEffects) {
        final List<PotionSample> samples = new ArrayList<>(ingredients.size());
        for (final Ingredient ingredient : ingredients) {
            if (ingredient.isPotion()) {
                samples.add(new PotionSample(ingredient.effects(), ingredient.color()));
            }
        }
        return mergeSamples(samples, maxEffects);
    }

    /**
     * True when both items carry at least one effect of the same type, regardless
     * of level or duration. Such potions must not be combined: the weaker copy
     * would simply be lost.
     */
    public boolean sharesEffect(final @Nullable ItemStack first, final @Nullable ItemStack second) {
        final List<EffectEntry> a = readEffects(first);
        if (a.isEmpty()) {
            return false;
        }
        for (final EffectEntry other : readEffects(second)) {
            for (final EffectEntry entry : a) {
                if (entry.key().equals(other.key())) {
                    return true;
                }
            }
        }
        return false;
    }

    /* ---------------- Tier / identity ---------------- */

    public int tier(final @NotNull List<EffectEntry> effects) {
        int tier = 1;
        for (final EffectEntry effect : effects) {
            tier = Math.max(tier, effect.level());
        }
        return tier;
    }

    /** Compact debug representation, e.g. {@code speed:2@1800t}. */
    public static @NotNull String describe(final @NotNull List<EffectEntry> effects) {
        final StringBuilder builder = new StringBuilder();
        for (final EffectEntry effect : effects) {
            if (!builder.isEmpty()) {
                builder.append(',');
            }
            builder.append(effect.key()).append(':').append(effect.level())
                    .append('@').append(effect.durationTicks()).append('t');
        }
        return builder.toString();
    }

    public @NotNull String identity(final @NotNull List<EffectEntry> effects) {
        final List<EffectEntry> sorted = new ArrayList<>(effects);
        sorted.sort(Comparator.comparing(EffectEntry::key));
        final StringBuilder builder = new StringBuilder();
        for (final EffectEntry effect : sorted) {
            if (!builder.isEmpty()) {
                builder.append('|');
            }
            builder.append(effect.key()).append(':').append(effect.level());
        }
        return builder.toString();
    }

    public @Nullable String readIdentity(final @NotNull ItemStack stack) {
        final ItemMeta meta = stack.getItemMeta();
        return meta == null ? null
                : meta.getPersistentDataContainer().get(keyIdentity, PersistentDataType.STRING);
    }

    public int readTier(final @NotNull ItemStack stack) {
        final ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            final Integer stored = meta.getPersistentDataContainer().get(keyTier, PersistentDataType.INTEGER);
            if (stored != null) {
                return stored;
            }
        }
        return tier(readEffects(stack));
    }

    public @NotNull Optional<UUID> readOwner(final @NotNull ItemStack stack) {
        final ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return Optional.empty();
        }
        final String raw = meta.getPersistentDataContainer().get(keyOwner, PersistentDataType.STRING);
        if (raw == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(raw));
        } catch (final IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    public long readNextAge(final @NotNull ItemStack stack) {
        final ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return 0L;
        }
        final Long value = meta.getPersistentDataContainer().get(keyNextAge, PersistentDataType.LONG);
        return value == null ? 0L : value;
    }

    public @NotNull String readOrigin(final @NotNull ItemStack stack) {
        final ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return "unknown";
        }
        final String origin = meta.getPersistentDataContainer().get(keyOrigin, PersistentDataType.STRING);
        return origin == null ? "unknown" : origin;
    }

    /* ---------------- Extraction ---------------- */

    /**
     * Effects that can be pulled out of the source item, strongest first.
     * <p>
     * Tipped arrows apply one eighth of their stored duration, and instant
     * effects are not scaled by Minecraft. To keep extraction from becoming an
     * effect duplicator, a single arrow only exposes timed effects (the potion
     * bottle receives the effective 1/8 duration). Instant effects need a full
     * stack of {@value #ARROW_DURATION_DIVISOR} arrows, which represents exactly
     * one potion use.
     */
    public @NotNull List<EffectEntry> extractionCandidates(final @NotNull ItemStack source) {
        final List<EffectEntry> candidates = new ArrayList<>(readEffects(source));
        candidates.sort(Comparator
                .comparingInt(EffectEntry::level).reversed()
                .thenComparing(Comparator.comparingInt(EffectEntry::durationTicks).reversed())
                .thenComparing(EffectEntry::key));
        if (isArrow(source) && source.getAmount() < ARROW_DURATION_DIVISOR) {
            candidates.removeIf(entry -> entry.type().isInstant());
        }
        return List.copyOf(candidates);
    }

    /**
     * The effect that actually goes into the bottle. Timed arrow effects are
     * scaled by {@code stackAmount / 8}, because a tipped arrow only applies one
     * eighth of the potion duration. A full stack of eight arrows therefore
     * yields the original duration, while one arrow yields 1/8.
     */
    public @NotNull EffectEntry extractionYield(final @NotNull ItemStack source, final @NotNull EffectEntry effect) {
        if (!isArrow(source) || effect.type().isInstant() || effect.durationTicks() <= 0) {
            return effect;
        }
        final int amount = Math.max(1, Math.min(source.getAmount(), ARROW_DURATION_DIVISOR));
        final long scaled = Math.max(1L, (long) effect.durationTicks() * amount / ARROW_DURATION_DIVISOR);
        return new EffectEntry(effect.type(), effect.level(),
                (int) Math.min(effect.durationTicks(), scaled));
    }

    /** A stack above the arrow batch size would lose value when its effect is removed. */
    public static boolean arrowStackTooLarge(final @NotNull ItemStack source) {
        return isArrow(source) && source.getAmount() > ARROW_DURATION_DIVISOR;
    }

    /**
     * Removes the legacy random {@code uid} from an item in place. Items created by
     * older versions carry it, which makes otherwise identical arrows and potions
     * refuse to stack. Returns true if the item was changed.
     */
    public boolean stripLegacyUid(final @Nullable ItemStack stack) {
        if (stack == null || !isCustomEffectItem(stack)) {
            return false;
        }
        boolean changed = false;
        final ItemMeta meta = stack.getItemMeta();
        if (meta != null && meta.getPersistentDataContainer().has(keyLegacyUid, PersistentDataType.STRING)) {
            meta.getPersistentDataContainer().remove(keyLegacyUid);
            stack.setItemMeta(meta);
            changed = true;
        }
        return migrateName(stack) || changed;
    }

    /**
     * Older items carried the generated name as custom_name, which the vanilla recipe
     * book skips. Moves it to item_name, but only when it is exactly a name this
     * plugin generates, so a name given by a player is never touched.
     */
    private boolean migrateName(final @NotNull ItemStack stack) {
        final Component custom = stack.getData(DataComponentTypes.CUSTOM_NAME);
        if (custom == null) {
            return false;
        }
        boolean generated = custom.equals(Text.component(config.anvilResultName()));
        for (int tier = 1; tier <= 10 && !generated; tier++) {
            generated = custom.equals(Text.component(config.rarity(tier).name()));
        }
        if (!generated) {
            return false;
        }
        stack.setData(DataComponentTypes.ITEM_NAME, custom);
        stack.unsetData(DataComponentTypes.CUSTOM_NAME);
        return true;
    }

    /** Strips the legacy uid from every item of an inventory; returns how many stacks changed. */
    public int stripLegacyUid(final @Nullable org.bukkit.inventory.Inventory inventory) {
        if (inventory == null) {
            return 0;
        }
        int changed = 0;
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            final ItemStack item = inventory.getItem(slot);
            if (item != null && stripLegacyUid(item)) {
                inventory.setItem(slot, item);
                changed++;
            }
        }
        return changed;
    }

    /* ---------------- Building ---------------- */

    public @NotNull ItemStack buildAnvilResult(final @NotNull List<EffectEntry> effects, final int color, final @NotNull Material form) {
        // Like cauldron and barrel results, the anvil result takes the colour of its
        // rarity tier so stronger merges are recognisable at a glance.
        final String name = config.anvilUseRarityName()
                ? config.rarity(tier(effects)).name()
                : config.anvilResultName();
        return build(effects, color, form, name, "anvil", null, null);
    }

    public @NotNull ItemStack buildCauldronResult(final @NotNull List<EffectEntry> effects, final int color,
                                                  final @NotNull Material form, final @Nullable UUID owner) {
        final int tier = tier(effects);
        return build(effects, color, form, config.rarity(tier).name(), "cauldron",
                owner == null ? null : owner.toString(), null);
    }

    /** Custom tipped arrow carrying the same effects and lore as a potion. */
    public @NotNull ItemStack buildArrowResult(final @NotNull List<EffectEntry> effects, final int color,
                                               final int amount) {
        final ItemStack arrow = build(effects, color, Material.TIPPED_ARROW, config.rarity(tier(effects)).name(),
                "arrow", null, null, arrowLoreEffects(effects));
        arrow.setAmount(Math.max(1, amount));
        return arrow;
    }

    /**
     * Tipped arrows apply 1/8 of the stored potion duration, so their tooltip
     * shows the real arrow duration while the item keeps the full duration for
     * vanilla to scale at impact.
     */
    private static @NotNull List<EffectEntry> arrowLoreEffects(final @NotNull List<EffectEntry> effects) {
        final List<EffectEntry> shown = new ArrayList<>(effects.size());
        for (final EffectEntry effect : effects) {
            if (effect.type().isInstant() || effect.durationTicks() <= 0) {
                shown.add(effect);
            } else {
                shown.add(new EffectEntry(effect.type(), effect.level(),
                        Math.max(1, effect.durationTicks() / ARROW_DURATION_DIVISOR)));
            }
        }
        return shown;
    }

    /** A single-effect potion filled from an empty bottle during extraction. */
    public @NotNull ItemStack buildExtractedPotion(final @NotNull EffectEntry effect) {
        final Color effectColor = effect.type().getColor();
        final int color = effectColor == null ? DEFAULT_COLOR : effectColor.asRGB();
        return build(List.of(effect), color, Material.POTION, config.rarity(effect.level()).name(),
                "extract", null, null);
    }

    /**
     * Rebuilds a source item with a smaller effect list while keeping its form,
     * owner, origin and aging timestamp. The stack size is preserved.
     */
    public @NotNull ItemStack withEffects(final @NotNull ItemStack source, final @NotNull List<EffectEntry> effects,
                                          final int color) {
        final String origin = readOrigin(source);
        final UUID owner = readOwner(source).orElse(null);
        final long nextAge = readNextAge(source);
        final List<EffectEntry> loreEffects = source.getType() == Material.TIPPED_ARROW
                ? arrowLoreEffects(effects) : null;
        final ItemStack rebuilt = build(effects, color, source.getType(),
                config.rarity(tier(effects)).name(), origin, owner == null ? null : owner.toString(),
                nextAge <= 0L ? null : nextAge, loreEffects);
        rebuilt.setAmount(Math.max(1, source.getAmount()));
        return rebuilt;
    }

    /** A fully stripped item becomes a plain vanilla item of the same base form. */
    public @NotNull ItemStack asPlain(final @NotNull ItemStack source) {
        final Material plain = source.getType() == Material.TIPPED_ARROW ? Material.ARROW : Material.POTION;
        return new ItemStack(plain, Math.max(1, source.getAmount()));
    }

    public @NotNull ItemStack upgradeForBarrel(final @NotNull ItemStack original, final @NotNull List<EffectEntry> effects,
                                               final long nextAgeAt) {
        final int tier = tier(effects);
        final UUID owner = readOwner(original).orElse(null);
        return build(effects, readColor(original), original.getType(), config.rarity(tier).name(),
                readOrigin(original), owner == null ? null : owner.toString(), nextAgeAt);
    }

    private @NotNull ItemStack build(final @NotNull List<EffectEntry> effects, final int color, final @NotNull Material form,
                                     final @NotNull String displayName, final @NotNull String origin,
                                     final @Nullable String owner, final @Nullable Long nextAgeAt) {
        return build(effects, color, form, displayName, origin, owner, nextAgeAt, null);
    }

    private @NotNull ItemStack build(final @NotNull List<EffectEntry> effects, final int color, final @NotNull Material form,
                                     final @NotNull String displayName, final @NotNull String origin,
                                     final @Nullable String owner, final @Nullable Long nextAgeAt,
                                     final @Nullable List<EffectEntry> loreEffects) {
        final ItemStack item = new ItemStack(form);
        final ItemMeta rawMeta = item.getItemMeta();
        if (!(rawMeta instanceof PotionMeta meta)) {
            throw new IllegalStateException("Result material is not a potion: " + form);
        }

        meta.setBasePotionType(PotionType.WATER);
        for (final EffectEntry effect : effects) {
            meta.addCustomEffect(effect.toPotionEffect(), true);
        }
        meta.setColor(Color.fromRGB(color));
        final List<Component> lore = lore(loreEffects == null ? effects : loreEffects);
        meta.lore(lore);

        final int tier = tier(effects);
        meta.setRarity(config.rarity(tier).itemRarity());

        final PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(keyBrewed, PersistentDataType.BYTE, (byte) 1);
        pdc.set(keyVersion, PersistentDataType.INTEGER, DATA_VERSION);
        pdc.set(keyIdentity, PersistentDataType.STRING, identity(effects));
        pdc.set(keyTier, PersistentDataType.INTEGER, tier);
        pdc.set(keyOrigin, PersistentDataType.STRING, origin);
        // Deliberately no per-item unique id: identical items must be byte-for-byte
        // identical so they stack in inventories and chests and match in shops.
        if (owner != null) {
            pdc.set(keyOwner, PersistentDataType.STRING, owner);
        }
        if (nextAgeAt != null) {
            pdc.set(keyNextAge, PersistentDataType.LONG, nextAgeAt);
        }

        item.setItemMeta(meta);

        // item_name, not custom_name: the vanilla recipe book refuses to move items
        // with a custom name out of the inventory, so renamed potions could never be
        // auto-filled into the crafting grid.
        item.setData(DataComponentTypes.ITEM_NAME, Text.component(displayName));

        // The vanilla potion section would repeat every effect that the custom lore
        // already lists (and in a different format). In CUSTOM mode hide just that
        // tooltip component; the potion data itself is untouched, so drinking and
        // throwing keep working exactly like vanilla.
        if (config.effectList() == QQConfig.EffectList.CUSTOM) {
            item.setData(DataComponentTypes.TOOLTIP_DISPLAY,
                    TooltipDisplay.tooltipDisplay().addHiddenComponents(DataComponentTypes.POTION_CONTENTS));
        }
        return item;
    }

    public @NotNull ItemStack initializeAging(final @NotNull ItemStack original, final long nextAgeAt) {
        return upgradeForBarrel(original, readEffects(original), nextAgeAt);
    }

    private @NotNull List<Component> lore(final @NotNull List<EffectEntry> effects) {
        final List<Component> lines = new ArrayList<>();
        if (config.effectList() == QQConfig.EffectList.VANILLA) {
            // The vanilla tooltip already lists effects; adding a second list would
            // duplicate them.
            return lines;
        }
        if (!config.loreHeader().isBlank()) {
            lines.add(Text.component(config.loreHeader()));
        }
        for (final EffectEntry effect : effects) {
            lines.add(Text.component(config.formatEffectLine(effect)));
            if (config.showDuration()) {
                lines.add(Text.component(config.formatDurationLine(effect)));
            }
        }
        return lines;
    }

    /* ---------------- Form selection ---------------- */

    public @NotNull Material formForAnvil(final @NotNull ItemStack first, final @NotNull ItemStack second) {
        if (isPotion(first)) {
            return first.getType();
        }
        return isPotion(second) ? second.getType() : Material.POTION;
    }

    public @NotNull Material formForIngredients(final @NotNull Collection<Ingredient> ingredients) {
        boolean splash = false;
        boolean lingering = false;
        for (final Ingredient ingredient : ingredients) {
            if (ingredient.material() == config.splashIngredient()) {
                splash = true;
            }
            if (ingredient.material() == config.lingeringIngredient()) {
                lingering = true;
            }
        }
        if (lingering) {
            return Material.LINGERING_POTION;
        }
        if (splash) {
            return Material.SPLASH_POTION;
        }
        return Material.POTION;
    }

    /** Used by the QuickShop matcher contract: stable identity plus the item form. */
    public @NotNull String shopSignature(final @NotNull ItemStack stack) {
        final ItemMeta meta = stack.getItemMeta();
        final String identity = meta == null ? "" : meta.getPersistentDataContainer().get(keyIdentity, PersistentDataType.STRING);
        return stack.getType().name() + "|" + (identity == null ? "" : identity);
    }
}
