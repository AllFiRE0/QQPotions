package dev.lqdfire.qqpotions.potion;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;

/**
 * One-way migration for items created before the per-item {@code uid} was removed.
 * Old arrows and potions carry a random id that stops them from stacking and from
 * merging with new items; it is stripped lazily whenever such an item is seen in a
 * player inventory, an opened container (including shop chests) or is picked up.
 */
public final class LegacyUidListener implements Listener {

    private final PotionItemFactory factory;

    public LegacyUidListener(final PotionItemFactory factory) {
        this.factory = factory;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onJoin(final PlayerJoinEvent event) {
        factory.stripLegacyUid(event.getPlayer().getInventory());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(final InventoryOpenEvent event) {
        factory.stripLegacyUid(event.getInventory());
        factory.stripLegacyUid(event.getPlayer().getInventory());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPickup(final EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        final ItemStack stack = event.getItem().getItemStack();
        if (factory.stripLegacyUid(stack)) {
            event.getItem().setItemStack(stack);
        }
    }
}
