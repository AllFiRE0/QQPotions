package dev.lqdfire.qqpotions;

import dev.lqdfire.qqpotions.anvil.AnvilListener;
import dev.lqdfire.qqpotions.arrow.ArrowCraftListener;
import dev.lqdfire.qqpotions.barrel.BarrelListener;
import dev.lqdfire.qqpotions.barrel.BarrelManager;
import dev.lqdfire.qqpotions.cauldron.CauldronListener;
import dev.lqdfire.qqpotions.cauldron.CauldronManager;
import dev.lqdfire.qqpotions.command.QQPotionsCommand;
import dev.lqdfire.qqpotions.config.QQConfig;
import dev.lqdfire.qqpotions.potion.PotionItemFactory;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;

/**
 * QQPotions entry point. The plugin is intentionally self-contained: it only needs
 * Bukkit/Paper, so it works with or without TheBrewingProject installed.
 */
public final class QQPotionsPlugin extends JavaPlugin {

    private QQConfig config;
    private PotionItemFactory factory;
    private CauldronManager cauldronManager;
    private BarrelManager barrelManager;
    private ArrowCraftListener arrowCraftListener;

    private BukkitTask cauldronTask;
    private BukkitTask barrelTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        dev.lqdfire.qqpotions.util.Messages.init(this);

        config = new QQConfig(getConfig());
        factory = new PotionItemFactory(this, config);
        cauldronManager = new CauldronManager(this, config);
        barrelManager = new BarrelManager(this, config, factory);
        arrowCraftListener = new ArrowCraftListener(this, config, factory);

        getServer().getPluginManager().registerEvents(new AnvilListener(this, config, factory), this);
        getServer().getPluginManager().registerEvents(new CauldronListener(this, config, factory, cauldronManager), this);
        getServer().getPluginManager().registerEvents(new BarrelListener(this, config, barrelManager), this);
        getServer().getPluginManager().registerEvents(arrowCraftListener, this);
        getServer().getPluginManager().registerEvents(new dev.lqdfire.qqpotions.potion.LegacyUidListener(factory), this);
        arrowCraftListener.syncRecipe();

        final PluginCommand command = getCommand("qqpotions");
        if (command != null) {
            final QQPotionsCommand executor = new QQPotionsCommand(this);
            command.setExecutor(executor);
            command.setTabCompleter(executor);
        }

        startTasks();
        getLogger().info("QQPotions enabled (anvil=" + config.anvilEnabled()
                + ", cauldron=" + config.cauldronEnabled()
                + ", arrow-crafting=" + config.arrowCraftEnabled()
                + ", extract=" + config.extractEnabled()
                + ", barrel-aging=" + config.barrelEnabled() + ").");
        debug("barrel max-level=" + config.barrelMaxLevel()
                + ", highest effect-max-levels=" + config.maxEffectLevel()
                + ", anvil max-effects=" + config.anvilMaxEffects()
                + ", cauldron max-effects=" + config.cauldronMaxEffects());
    }

    /** Verbose diagnostics, enabled only by {@code debug: true} in config.yml. */
    public void debug(final @NotNull String message) {
        if (config != null && config.debugEnabled()) {
            getLogger().info("[debug] " + message);
        }
    }

    @Override
    public void onDisable() {
        dev.lqdfire.qqpotions.util.Messages.shutdown();
        stopTasks();
        if (cauldronManager != null) {
            cauldronManager.save();
        }
        if (barrelManager != null) {
            barrelManager.save();
        }
        if (arrowCraftListener != null) {
            arrowCraftListener.unregister();
        }
    }

    public void reloadPlugin() {
        stopTasks();
        reloadConfig();
        config.reload(getConfig());
        if (arrowCraftListener != null) {
            arrowCraftListener.syncRecipe();
        }
        startTasks();
        getLogger().info("Configuration reloaded.");
        debug("debug=" + config.debugEnabled()
                + ", barrel max-level=" + config.barrelMaxLevel()
                + ", highest effect-max-levels=" + config.maxEffectLevel());
    }

    private void startTasks() {
        cauldronTask = getServer().getScheduler().runTaskTimer(this, cauldronManager::tick, 20L, 20L);
        barrelTask = getServer().getScheduler().runTaskTimer(this, barrelManager::tick, 20L, 20L);
    }

    private void stopTasks() {
        if (cauldronTask != null) {
            cauldronTask.cancel();
            cauldronTask = null;
        }
        if (barrelTask != null) {
            barrelTask.cancel();
            barrelTask = null;
        }
    }

    public @NotNull QQConfig config() {
        return config;
    }

    public @NotNull PotionItemFactory factory() {
        return factory;
    }
}
