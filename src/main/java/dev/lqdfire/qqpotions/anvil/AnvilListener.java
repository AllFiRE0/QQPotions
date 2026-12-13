package dev.lqdfire.qqpotions.anvil;

import dev.lqdfire.qqpotions.QQPotionsPlugin;
import dev.lqdfire.qqpotions.config.QQConfig;
import dev.lqdfire.qqpotions.potion.EffectEntry;
import dev.lqdfire.qqpotions.potion.PotionItemFactory;
import dev.lqdfire.qqpotions.util.Messages;
import dev.lqdfire.qqpotions.util.Text;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.List;

/**
 * Combines two potions in an anvil. The result is recomputed from the input slots
 * when the player takes it, so a modified client cannot inject an arbitrary item.
 */
public final class AnvilListener implements Listener {

    private final QQPotionsPlugin plugin;
    private final QQConfig config;
    private final PotionItemFactory factory;

    public AnvilListener(final QQPotionsPlugin plugin, final QQConfig config, final PotionItemFactory factory) {
        this.plugin = plugin;
        this.config = config;
        this.factory = factory;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPrepare(final PrepareAnvilEvent event) {
        if (!(event.getInventory() instanceof AnvilInventory inventory)) {
            return;
        }
        if (!(event.getView().getPlayer() instanceof Player player)) {
            return;
        }
        final ItemStack first = inventory.getItem(0);
        final ItemStack second = inventory.getItem(1);

        // Extraction is independent from anvil mixing and has its own switch.
        if (config.extractEnabled() && factory.isCustomEffectItem(first)
                && PotionItemFactory.isEmptyBottle(second)) {
            prepareExtract(event, inventory, player, first);
            return;
        }

        if (!config.anvilEnabled()) {
            return;
        }
        if (!PotionItemFactory.isPotion(first) || !PotionItemFactory.isPotion(second)) {
            return;
        }
        if (!player.hasPermission(config.anvilUsePermission())) {
            event.setResult(errorResult(config.noPermissionMessage()));
            inventory.setRepairCost(0);
            return;
        }

        if (!config.anvilAllowSameEffects() && factory.sharesEffect(first, second)) {
            // Same effect on both sides (any level / duration): no result at all, so
            // nobody pays for a merge that would silently destroy one of the potions.
            plugin.debug("anvil prepare: same effect on both potions, no result");
            event.setResult(null);
            inventory.setRepairCost(0);
            return;
        }

        final int maxEffects = maxEffectsFor(player);
        final PotionItemFactory.MergeResult merge = factory.mergeItems(List.of(first, second), maxEffects);
        plugin.debug("anvil prepare: player=" + player.getName() + " maxEffects=" + maxEffects
                + " effects=" + PotionItemFactory.describe(merge.effects())
                + " colour=#" + String.format("%06X", merge.color())
                + " overflow=" + merge.overflow());
        if (merge.effects().isEmpty()) {
            event.setResult(null);
            return;
        }
        if (merge.overflow()) {
            // Keep a clickable placeholder so the player can see why the merge failed.
            event.setResult(errorResult(config.anvilTooManyMessage()
                    .replace("{max}", Integer.toString(maxEffects))));
            inventory.setRepairCost(0);
            return;
        }

        final Material form = factory.formForAnvil(first, second);
        event.setResult(factory.buildAnvilResult(merge.effects(), merge.color(), form));
        // Show the computed level cost in the anvil UI; the actual charge is applied
        // in onTake. The maximum is raised past the vanilla 40 so very strong potions
        // can still display their real price.
        final int cost = config.anvilXpCost(merge.effects());
        inventory.setRepairCost(cost);
        inventory.setMaximumRepairCost(Math.max(40, cost));
    }

    private void prepareExtract(final PrepareAnvilEvent event, final AnvilInventory inventory,
                                final Player player, final ItemStack source) {
        final List<EffectEntry> effects = factory.readEffects(source);
        plugin.debug("anvil extract prepare: player=" + player.getName()
                + " effects=" + PotionItemFactory.describe(effects)
                + " form=" + source.getType()
                + " amount=" + source.getAmount());
        if (effects.isEmpty()) {
            event.setResult(null);
            inventory.setRepairCost(0);
            return;
        }
        if (!player.hasPermission(config.extractPermission())) {
            event.setResult(errorResult(config.noPermissionMessage()));
            inventory.setRepairCost(0);
            return;
        }
        if (!PotionItemFactory.isArrow(source) && source.getAmount() > 1) {
            event.setResult(errorResult(config.extractMessage("split-stack",
                    "&eРазделите стак: для снятия эффекта нужен один предмет.")));
            inventory.setRepairCost(0);
            return;
        }
        if (PotionItemFactory.arrowStackTooLarge(source)) {
            event.setResult(errorResult(config.extractMessage("arrow-stack-too-big",
                    "&eДля снятия эффекта со стрел используйте стак не больше 8 штук.")));
            inventory.setRepairCost(0);
            return;
        }
        final List<EffectEntry> candidates = factory.extractionCandidates(source);
        if (candidates.isEmpty()) {
            event.setResult(errorResult(config.extractMessage("instant-needs-full-stack",
                    "&eМгновенный эффект со стрелы снимается только из полного стака (8 стрел).")));
            inventory.setRepairCost(0);
            return;
        }
        final EffectEntry selected = candidates.get(0);
        event.setResult(factory.buildExtractedPotion(factory.extractionYield(source, selected)));
        final int cost = config.extractXpCost();
        inventory.setRepairCost(cost);
        inventory.setMaximumRepairCost(Math.max(40, cost));
    }

    private static ItemStack errorResult(final String message) {
        final ItemStack item = new ItemStack(Material.BARRIER);
        final ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Text.component(message));
            item.setItemMeta(meta);
        }
        return item;
    }

    /** Dragging over the result slot could otherwise bypass the manual take handling. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrag(final InventoryDragEvent event) {
        if (!(event.getInventory() instanceof AnvilInventory inventory)) {
            return;
        }
        if (!event.getRawSlots().contains(2)) {
            return;
        }
        final ItemStack result = inventory.getItem(2);
        if (result != null && !result.getType().isAir()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTake(final InventoryClickEvent event) {
        if (event.getRawSlot() != 2 || !(event.getInventory() instanceof AnvilInventory inventory)) {
            return;
        }
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        final ItemStack preview = inventory.getItem(2);
        if (preview == null || preview.getType().isAir()) {
            return;
        }
        final ItemStack first = inventory.getItem(0);
        final ItemStack second = inventory.getItem(1);

        if (config.extractEnabled() && factory.isCustomEffectItem(first)
                && PotionItemFactory.isEmptyBottle(second)) {
            handleExtract(event, inventory, player, first);
            return;
        }

        if (!PotionItemFactory.isPotion(first) || !PotionItemFactory.isPotion(second)) {
            return;
        }

        // Only handle plain take / shift-take; cancel everything else so no click mode
        // can bypass the level cost or extract the explanatory error placeholder.
        final ClickType click = event.getClick();
        if (click != ClickType.LEFT && click != ClickType.RIGHT
                && click != ClickType.SHIFT_LEFT && click != ClickType.SHIFT_RIGHT) {
            event.setCancelled(true);
            return;
        }

        event.setCancelled(true);

        if (!config.anvilEnabled() || !player.hasPermission(config.anvilUsePermission())) {
            Messages.send(player, config.noPermissionMessage());
            return;
        }

        if (!config.anvilAllowSameEffects() && factory.sharesEffect(first, second)) {
            return;
        }

        final int maxEffects = maxEffectsFor(player);
        final PotionItemFactory.MergeResult merge = factory.mergeItems(List.of(first, second), maxEffects);
        if (merge.effects().isEmpty()) {
            return;
        }
        if (merge.overflow()) {
            Messages.send(player, config.anvilTooManyMessage()
                    .replace("{max}", Integer.toString(maxEffects)));
            return;
        }

        final int cost = config.anvilXpCost(merge.effects());
        final boolean free = player.getGameMode() == GameMode.CREATIVE
                || player.hasPermission(config.anvilFreePermission());
        plugin.debug("anvil take: player=" + player.getName() + " cost=" + (free ? 0 : cost)
                + " effects=" + PotionItemFactory.describe(merge.effects()));
        if (cost > 0 && !free && player.getLevel() < cost) {
            Messages.send(player, config.anvilNotEnoughXpMessage()
                    .replace("{levels}", Integer.toString(cost)));
            return;
        }

        final ItemStack result = factory.buildAnvilResult(
                merge.effects(), merge.color(), factory.formForAnvil(first, second));
        if (!deliver(player, event, result, click)) {
            Messages.send(player, config.inventoryFullMessage());
            return;
        }

        consumeOne(inventory, 0);
        consumeOne(inventory, 1);
        inventory.setItem(2, null);

        if (cost > 0 && !free) {
            player.giveExpLevels(-cost);
        }
        player.playSound(player.getLocation(), Sound.BLOCK_ANVIL_USE, 1.0f, 1.2f);
        player.updateInventory();
    }

    /**
     * Moves exactly one effect from the source item into a potion bottle. The empty
     * bottle is consumed only after the extracted potion was delivered successfully,
     * so a full inventory cannot eat an effect or a bottle.
     */
    private void handleExtract(final InventoryClickEvent event, final AnvilInventory inventory,
                               final Player player, final ItemStack source) {
        final ClickType click = event.getClick();
        if (click != ClickType.LEFT && click != ClickType.RIGHT
                && click != ClickType.SHIFT_LEFT && click != ClickType.SHIFT_RIGHT) {
            event.setCancelled(true);
            return;
        }
        event.setCancelled(true);

        if (!config.extractEnabled() || !player.hasPermission(config.extractPermission())) {
            Messages.send(player, config.noPermissionMessage());
            return;
        }

        final List<EffectEntry> effects = factory.readEffects(source);
        if (effects.isEmpty()) {
            Messages.send(player, config.extractMessage("nothing-to-extract",
                    "&cУ предмета нет эффектов для снятия."));
            return;
        }
        if (!PotionItemFactory.isArrow(source) && source.getAmount() > 1) {
            Messages.send(player, config.extractMessage("split-stack",
                    "&eРазделите стак: для снятия эффекта нужен один предмет."));
            return;
        }
        if (PotionItemFactory.arrowStackTooLarge(source)) {
            Messages.send(player, config.extractMessage("arrow-stack-too-big",
                    "&eДля снятия эффекта со стрел используйте стак не больше 8 штук."));
            return;
        }
        final List<EffectEntry> candidates = factory.extractionCandidates(source);
        if (candidates.isEmpty()) {
            Messages.send(player, config.extractMessage("instant-needs-full-stack",
                    "&eМгновенный эффект со стрелы снимается только из полного стака (8 стрел)."));
            return;
        }
        final EffectEntry removed = candidates.get(0);
        final EffectEntry yielded = factory.extractionYield(source, removed);

        final int cost = config.extractXpCost();
        final boolean free = player.getGameMode() == GameMode.CREATIVE
                || player.hasPermission(config.extractFreePermission());
        if (cost > 0 && !free && player.getLevel() < cost) {
            Messages.send(player, config.anvilNotEnoughXpMessage()
                    .replace("{levels}", Integer.toString(cost)));
            return;
        }

        // The result slot must still show this exact effect. This rejects clicks on
        // an empty or stale preview and keeps the paid result in sync with the
        // source item that is modified below.
        final ItemStack preview = inventory.getItem(2);
        final List<EffectEntry> previewEffects = factory.readEffects(preview);
        if (preview == null || previewEffects.size() != 1
                || !previewEffects.get(0).key().equals(removed.key())
                || previewEffects.get(0).level() != removed.level()) {
            return;
        }

        final List<EffectEntry> remaining = effects.stream()
                .filter(entry -> !entry.key().equals(removed.key()))
                .toList();
        plugin.debug("anvil extract take: player=" + player.getName()
                + " removed=" + removed.key() + ":" + removed.level()
                + " yielded=" + yielded.key() + ":" + yielded.level()
                + "@" + yielded.durationTicks() + "t"
                + " remaining=" + PotionItemFactory.describe(remaining)
                + " free=" + free);

        final ItemStack extracted = factory.buildExtractedPotion(yielded);
        if (!deliver(player, event, extracted, click)) {
            Messages.send(player, config.inventoryFullMessage());
            return;
        }

        // One bottle per extracted effect. The source stack keeps its size: the
        // effect is removed from the whole stack, never split into a free item.
        consumeOne(inventory, 1);
        if (remaining.isEmpty()) {
            inventory.setItem(0, factory.asPlain(source));
        } else {
            final int color = factory.colorOfEffects(remaining);
            inventory.setItem(0, factory.withEffects(source, remaining, color));
        }
        inventory.setItem(2, null);

        if (cost > 0 && !free) {
            player.giveExpLevels(-cost);
        }
        player.playSound(player.getLocation(), Sound.BLOCK_BREWING_STAND_BREW, 1.0f, 1.2f);
        player.updateInventory();
    }

    /** Delivers a result to the cursor or inventory, returning false when it does not fit. */
    private static boolean deliver(final Player player, final InventoryClickEvent event,
                                   final ItemStack result, final ClickType click) {
        if (click == ClickType.SHIFT_LEFT || click == ClickType.SHIFT_RIGHT) {
            return player.getInventory().addItem(result).isEmpty();
        }
        final ItemStack cursor = event.getCursor();
        if (cursor == null || cursor.getType().isAir()) {
            player.setItemOnCursor(result);
            return true;
        }
        return player.getInventory().addItem(result).isEmpty();
    }

    private static void consumeOne(final AnvilInventory inventory, final int slot) {
        final ItemStack stack = inventory.getItem(slot);
        if (stack == null || stack.getType().isAir()) {
            return;
        }
        if (stack.getAmount() <= 1) {
            inventory.setItem(slot, null);
        } else {
            stack.setAmount(stack.getAmount() - 1);
            inventory.setItem(slot, stack);
        }
    }

    private int maxEffectsFor(final Player player) {
        int max = config.anvilMaxEffects();
        final String prefix = config.anvilStackPermissionPrefix();
        for (int candidate = 1; candidate <= 256; candidate++) {
            if (player.hasPermission(prefix + candidate)) {
                max = Math.max(max, candidate);
            }
        }
        return max;
    }
}
