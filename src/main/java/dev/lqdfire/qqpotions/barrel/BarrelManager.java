package dev.lqdfire.qqpotions.barrel;

import dev.lqdfire.qqpotions.QQPotionsPlugin;
import dev.lqdfire.qqpotions.config.QQConfig;
import dev.lqdfire.qqpotions.potion.EffectEntry;
import dev.lqdfire.qqpotions.potion.PotionItemFactory;
import dev.lqdfire.qqpotions.util.BlockKey;
import dev.lqdfire.qqpotions.util.Messages;
import dev.lqdfire.qqpotions.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Barrel;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Optional barrel aging. A QQPotions item stored in a vanilla barrel slowly gains
 * effect levels. The timer is stored on the item itself, so it keeps progressing
 * across restarts once the barrel has been registered.
 */
public final class BarrelManager {

    private final QQPotionsPlugin plugin;
    private final QQConfig config;
    private final PotionItemFactory factory;
    private final File file;
    private final FileConfiguration storage;
    private final Set<BlockKey> barrels = ConcurrentHashMap.newKeySet();

    public BarrelManager(final QQPotionsPlugin plugin, final QQConfig config, final PotionItemFactory factory) {
        this.plugin = plugin;
        this.config = config;
        this.factory = factory;
        this.file = new File(plugin.getDataFolder(), "barrels.yml");
        this.storage = YamlConfiguration.loadConfiguration(file);
        load();
    }

    private void load() {
        barrels.clear();
        for (final String raw : storage.getStringList("barrels")) {
            final BlockKey key = BlockKey.parse(raw);
            if (key != null) {
                barrels.add(key);
            }
        }
    }

    public void save() {
        final List<String> encoded = new ArrayList<>(barrels.size());
        for (final BlockKey key : barrels) {
            encoded.add(key.serialize());
        }
        storage.set("barrels", encoded);
        try {
            storage.save(file);
        } catch (final IOException exception) {
            plugin.getLogger().warning("Could not save barrels.yml: " + exception.getMessage());
        }
    }

    public void register(final @NotNull Block block) {
        if (!config.barrelEnabled()) {
            return;
        }
        final BlockKey key = BlockKey.of(block);
        if (barrels.add(key)) {
            plugin.debug("barrel registered: " + key.serialize());
            save();
        }
    }

    /** Registers a barrel if it currently holds at least one QQPotions item. */
    public void scan(final @NotNull Inventory inventory, final @NotNull Block block) {
        if (!config.barrelEnabled()) {
            return;
        }
        for (final ItemStack item : inventory.getContents()) {
            if (item != null && factory.isQQPotion(item)) {
                register(block);
                return;
            }
        }
        unregister(block);
    }

    public void unregister(final @NotNull Block block) {
        final BlockKey key = BlockKey.of(block);
        if (barrels.remove(key)) {
            plugin.debug("barrel unregistered: " + key.serialize());
            save();
        }
    }

    public void tick() {
        if (!config.barrelEnabled() || barrels.isEmpty()) {
            return;
        }
        final long now = System.currentTimeMillis();
        boolean changed = false;

        for (final BlockKey key : List.copyOf(barrels)) {
            if (!key.chunkLoaded()) {
                continue;
            }
            final Block block = key.block();
            if (block == null) {
                continue;
            }
            if (block.getType() != Material.BARREL) {
                if (barrels.remove(key)) {
                    changed = true;
                }
                continue;
            }
            final BlockState state = block.getState();
            if (!(state instanceof Barrel barrel)) {
                continue;
            }
            // getInventory() on a block snapshot is the live inventory; direct writes
            // are not committed. Modify the snapshot and call update() to persist.
            final Inventory inventory = barrel.getSnapshotInventory();
            boolean updated = false;
            boolean foundAny = false;
            for (int slot = 0; slot < inventory.getSize(); slot++) {
                final ItemStack item = inventory.getItem(slot);
                if (item == null || !factory.isQQPotion(item)) {
                    continue;
                }
                foundAny = true;
                final ItemStack aged = age(item, now);
                if (aged != null) {
                    inventory.setItem(slot, aged);
                    updated = true;
                }
            }
            if (updated) {
                barrel.update(true, false);
            }
            if (!foundAny && barrels.remove(key)) {
                changed = true;
            }
        }

        if (changed) {
            save();
        }
    }

    private @Nullable ItemStack age(final @NotNull ItemStack item, final long now) {
        final List<EffectEntry> effects = factory.readEffects(item);
        if (effects.isEmpty()) {
            return null;
        }

        final long next = factory.readNextAge(item);
        if (next == 0L) {
            final int tier = factory.tier(effects);
            final int seconds = config.barrelSecondsFor(tier);
            if (seconds <= 0) {
                return null;
            }
            plugin.debug("barrel aging initialized: tier=" + tier + " nextIn=" + seconds + "s"
                    + " effects=" + PotionItemFactory.describe(effects));
            return factory.initializeAging(item, now + seconds * 1000L);
        }
        if (now < next) {
            return null;
        }

        final List<EffectEntry> upgraded = new ArrayList<>(effects.size());
        boolean anyUpgraded = false;
        for (final EffectEntry effect : effects) {
            final int max = Math.min(Math.min(config.barrelMaxLevel(), config.maxLevel(effect.key())),
                    config.barrelMaxLevelFor(effect.key()));
            final int level = config.barrelAllows(effect.key())
                    ? Math.min(max, effect.level() + 1) : effect.level();
            if (level > effect.level()) {
                anyUpgraded = true;
                final int bonus = config.barrelDurationBonusTicks(effect.key());
                final int duration = effect.type().isInstant() || bonus <= 0 ? effect.durationTicks()
                        : (int) Math.min((long) effect.durationTicks() + bonus,
                        Math.min(config.maxDurationTicks(effect.key()), Integer.MAX_VALUE - 1));
                upgraded.add(new EffectEntry(effect.type(), level, Math.max(effect.durationTicks(), duration)));
            } else {
                upgraded.add(effect);
            }
        }

        if (!anyUpgraded) {
            // Everything is capped: stop the timer.
            plugin.debug("barrel aging capped: barrelMax=" + config.barrelMaxLevel()
                    + " effects=" + PotionItemFactory.describe(effects));
            return factory.initializeAging(item, Long.MAX_VALUE);
        }

        final int newTier = factory.tier(upgraded);
        final int seconds = config.barrelSecondsFor(newTier);
        final long nextAgeAt = seconds > 0 ? now + seconds * 1000L : Long.MAX_VALUE;
        final ItemStack result = factory.upgradeForBarrel(item, upgraded, nextAgeAt);
        plugin.debug("barrel aged: tier=" + newTier
                + " effects=" + PotionItemFactory.describe(upgraded)
                + " nextIn=" + (seconds > 0 ? seconds + "s" : "capped"));

        if (config.barrelNotifyOwner()) {
            final UUID owner = factory.readOwner(item).orElse(null);
            if (owner != null) {
                final Player player = Bukkit.getPlayer(owner);
                if (player != null && player.isOnline()) {
                    Messages.send(player, config.barrelMessage("aged", "&aЗелье настоялось и стало крепче!"));
                }
            }
        }
        return result;
    }
}
