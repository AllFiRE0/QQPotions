package dev.lqdfire.qqpotions.barrel;

import dev.lqdfire.qqpotions.QQPotionsPlugin;
import dev.lqdfire.qqpotions.config.QQConfig;
import org.bukkit.Bukkit;
import org.bukkit.block.Barrel;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.entity.HumanEntity;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.Inventory;

/** Registers barrels that contain QQPotions items so they can be aged. */
public final class BarrelListener implements Listener {

    private final QQPotionsPlugin plugin;
    private final QQConfig config;
    private final BarrelManager manager;

    public BarrelListener(final QQPotionsPlugin plugin, final QQConfig config, final BarrelManager manager) {
        this.plugin = plugin;
        this.config = config;
        this.manager = manager;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(final InventoryOpenEvent event) {
        if (!config.barrelEnabled() || !allowed(event.getPlayer())) {
            return;
        }
        final Inventory inventory = event.getInventory();
        if (inventory.getHolder() instanceof Barrel barrel) {
            manager.scan(inventory, barrel.getBlock());
        }
    }

    /** Only players with the barrel permission can start aging in a barrel. */
    private boolean allowed(final HumanEntity player) {
        return player.hasPermission(config.barrelPermission());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClick(final InventoryClickEvent event) {
        if (!config.barrelEnabled() || !allowed(event.getWhoClicked())) {
            return;
        }
        final Inventory inventory = event.getInventory();
        if (!(inventory.getHolder() instanceof Barrel barrel)) {
            return;
        }
        final var block = barrel.getBlock();
        Bukkit.getScheduler().runTask(plugin, () -> manager.scan(inventory, block));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(final InventoryCloseEvent event) {
        if (!config.barrelEnabled() || !allowed(event.getPlayer())) {
            return;
        }
        final Inventory inventory = event.getInventory();
        if (inventory.getHolder() instanceof Barrel barrel) {
            manager.scan(inventory, barrel.getBlock());
        }
    }
}
