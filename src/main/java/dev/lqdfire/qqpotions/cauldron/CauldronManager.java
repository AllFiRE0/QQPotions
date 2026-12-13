package dev.lqdfire.qqpotions.cauldron;

import dev.lqdfire.qqpotions.QQPotionsPlugin;
import dev.lqdfire.qqpotions.config.QQConfig;
import dev.lqdfire.qqpotions.potion.Ingredient;
import dev.lqdfire.qqpotions.util.BlockKey;
import dev.lqdfire.qqpotions.util.Messages;
import dev.lqdfire.qqpotions.util.Text;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Owns cauldron brew state and persistence ({@code brews.yml}). */
public final class CauldronManager {

    private final QQPotionsPlugin plugin;
    private final QQConfig config;
    private final File file;
    private final FileConfiguration storage;
    private final Map<BlockKey, CauldronBrew> brews = new ConcurrentHashMap<>();
    private final Set<BlockKey> announcedReady = new HashSet<>();

    public CauldronManager(final QQPotionsPlugin plugin, final QQConfig config) {
        this.plugin = plugin;
        this.config = config;
        this.file = new File(plugin.getDataFolder(), "brews.yml");
        this.storage = YamlConfiguration.loadConfiguration(file);
        load();
    }

    /* ---------------- Persistence ---------------- */

    private void load() {
        brews.clear();
        final long now = System.currentTimeMillis();
        for (final Map<?, ?> entry : storage.getMapList("brews")) {
            final Object rawKey = entry.get("key");
            final BlockKey key = rawKey instanceof String string ? BlockKey.parse(string) : null;
            if (key == null || key.world().isBlank()) {
                continue;
            }
            final CauldronBrew brew = new CauldronBrew(
                    asLong(entry.get("started-at"), now),
                    asLong(entry.get("ready-at"), now)
            );
            final Object rawIngredients = entry.get("ingredients");
            if (rawIngredients instanceof List<?> encodedIngredients) {
                for (final Object encoded : encodedIngredients) {
                    if (encoded instanceof String string) {
                        final Ingredient ingredient = Ingredient.parse(string);
                        if (ingredient != null) {
                            brew.add(ingredient);
                        }
                    }
                }
            }
            if (!brew.ingredients().isEmpty()) {
                brews.put(key, brew);
            }
        }
    }

    private static long asLong(final @Nullable Object value, final long fallback) {
        return value instanceof Number number ? number.longValue() : fallback;
    }

    public void save() {
        final List<Map<String, Object>> entries = new ArrayList<>(brews.size());
        for (final Map.Entry<BlockKey, CauldronBrew> entry : brews.entrySet()) {
            final Map<String, Object> map = new LinkedHashMap<>();
            map.put("key", entry.getKey().serialize());
            map.put("started-at", entry.getValue().startedAt());
            map.put("ready-at", entry.getValue().readyAt());
            final List<String> encoded = new ArrayList<>();
            for (final Ingredient ingredient : entry.getValue().ingredients()) {
                encoded.add(ingredient.serialize());
            }
            map.put("ingredients", encoded);
            entries.add(map);
        }
        storage.set("brews", entries);
        try {
            storage.save(file);
        } catch (final IOException exception) {
            plugin.getLogger().warning("Could not save brews.yml: " + exception.getMessage());
        }
    }

    /* ---------------- Queries ---------------- */

    public @Nullable CauldronBrew get(final @NotNull Block block) {
        return brews.get(BlockKey.of(block));
    }

    public boolean isReady(final @NotNull CauldronBrew brew) {
        return brew.isReady(System.currentTimeMillis());
    }

    /* ---------------- Mutation ---------------- */

    public boolean addIngredient(final @NotNull Block block, final @NotNull Ingredient ingredient) {
        final BlockKey key = BlockKey.of(block);
        final CauldronBrew existing = brews.get(key);
        if (existing != null && ingredient.isPotion()
                && existing.potionCount() >= config.cauldronMaxIngredients()) {
            return false;
        }
        if (existing != null && !ingredient.isPotion() && existing.hasMaterial(ingredient.material())) {
            return false;
        }

        // The brew timer restarts with every added ingredient so the finished potion
        // always sits for the full configured time after the last addition.
        final long now = System.currentTimeMillis();
        final CauldronBrew brew = new CauldronBrew(now, now + config.cauldronBrewSeconds() * 1000L);
        if (existing != null) {
            for (final Ingredient previous : existing.ingredients()) {
                brew.add(previous);
            }
        }
        brew.add(ingredient);
        brews.put(key, brew);
        announcedReady.remove(key);
        save();
        plugin.debug("cauldron state: block=" + key.serialize() + " count=" + brew.size()
                + " readyIn=" + config.cauldronBrewSeconds() + "s");
        return true;
    }

    public @Nullable CauldronBrew remove(final @NotNull Block block) {
        final CauldronBrew removed = brews.remove(BlockKey.of(block));
        announcedReady.remove(BlockKey.of(block));
        if (removed != null) {
            save();
        }
        return removed;
    }

    public @Nullable List<Ingredient> finish(final @NotNull Block block) {
        final CauldronBrew removed = remove(block);
        return removed == null ? null : List.copyOf(removed.ingredients());
    }

    /* ---------------- Ticking ---------------- */

    public void tick() {
        if (brews.isEmpty()) {
            return;
        }
        final long now = System.currentTimeMillis();
        boolean changed = false;
        final Iterator<Map.Entry<BlockKey, CauldronBrew>> iterator = brews.entrySet().iterator();
        while (iterator.hasNext()) {
            final Map.Entry<BlockKey, CauldronBrew> entry = iterator.next();
            final BlockKey key = entry.getKey();
            if (!key.chunkLoaded()) {
                continue;
            }
            final Block block = key.block();
            if (block == null || block.getType() != Material.WATER_CAULDRON) {
                iterator.remove();
                announcedReady.remove(key);
                changed = true;
                plugin.debug("cauldron dropped: block=" + key.serialize()
                        + " type=" + (block == null ? "null" : block.getType()));
                continue;
            }

            final World world = block.getWorld();
            final Location center = block.getLocation().add(0.5, 0.9, 0.5);
            if (entry.getValue().isReady(now)) {
                if (config.cauldronParticles()) {
                    world.spawnParticle(Particle.HAPPY_VILLAGER, center, 3, 0.25, 0.15, 0.25, 0.0);
                }
                if (announcedReady.add(key)) {
                    plugin.debug("cauldron ready: block=" + key.serialize()
                            + " ingredients=" + entry.getValue().size());
                    world.playSound(center, Sound.BLOCK_BREWING_STAND_BREW, 0.7f, 1.3f);
                    for (final Player player : world.getNearbyPlayers(center, 6.0)) {
                        Messages.send(player, config.cauldronMessage("ready",
                                "&aЗелье готово! Возьмите его пустой бутылочкой."));
                    }
                }
            } else if (config.cauldronParticles()) {
                world.spawnParticle(Particle.WITCH, center, 2, 0.2, 0.1, 0.2, 0.0);
            }
        }
        if (changed) {
            save();
        }
    }
}
