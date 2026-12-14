package dev.lqdfire.qqpotions.arrow;

import dev.lqdfire.qqpotions.QQPotionsPlugin;
import dev.lqdfire.qqpotions.config.QQConfig;
import dev.lqdfire.qqpotions.potion.EffectEntry;
import dev.lqdfire.qqpotions.potion.PotionItemFactory;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Uses the vanilla tipped arrow recipe: 8 arrows around one QQPotions LINGERING
 * potion give 8 custom tipped arrows (the result is swapped here). The output is rebuilt from the potion currently in the grid both on
 * preview and on take, so a stale or modified result cannot be used to duplicate
 * effects or bypass the permission.
 */
public final class ArrowCraftListener implements Listener {

    private static final int ARROW_COUNT = 8;

    private final QQPotionsPlugin plugin;
    private final QQConfig config;
    private final PotionItemFactory factory;
    private final NamespacedKey recipeKey;

    public ArrowCraftListener(final QQPotionsPlugin plugin, final QQConfig config,
                              final PotionItemFactory factory) {
        this.plugin = plugin;
        this.config = config;
        this.factory = factory;
        this.recipeKey = new NamespacedKey(plugin, "arrow_from_potion");
    }

    /**
     * No recipe of our own: the vanilla tipped arrow recipe (8 arrows around a
     * lingering potion) already accepts our lingering potions, and the recipe book
     * keeps showing its normal entry. We only swap the result. This also removes the
     * extra recipe that older versions registered.
     */
    public void syncRecipe() {
        Bukkit.removeRecipe(recipeKey);
        plugin.debug("arrow crafting uses the vanilla recipe (enabled=" + config.arrowCraftEnabled() + ")");
    }

    public void unregister() {
        Bukkit.removeRecipe(recipeKey);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepare(final PrepareItemCraftEvent event) {
        if (!config.arrowCraftEnabled() || event.isRepair()) {
            return;
        }
        if (config.debugEnabled() && event.getInventory() instanceof CraftingInventory dbg
                && dbg.getMatrix().length == 9 && dbg.getMatrix()[4] != null
                && PotionItemFactory.isPotion(dbg.getMatrix()[4])) {
            plugin.debug("arrow craft check: centre=" + dbg.getMatrix()[4].getType()
                    + " isQQ=" + factory.isQQPotion(dbg.getMatrix()[4])
                    + " layoutOk=" + (layout(dbg.getMatrix()) != null)
                    + " recipe=" + (event.getRecipe() instanceof org.bukkit.Keyed k ? k.getKey() : event.getRecipe())
                    + " effects=" + PotionItemFactory.describe(factory.readEffects(dbg.getMatrix()[4])));
        }
        if (!(event.getInventory() instanceof CraftingInventory inventory)) {
            return;
        }
        final Layout layout = layout(inventory.getMatrix());
        if (layout == null) {
            // Never let a QQPotions potion fall through to the vanilla recipe (for
            // example when the grid holds a malformed layout), and never let our
            // own shapeless template survive with the wrong contents.
            if (hasQQPotion(inventory.getMatrix())
                    || event.getRecipe() instanceof org.bukkit.Keyed keyed && recipeKey.equals(keyed.getKey())) {
                inventory.setResult(null);
            }
            return;
        }

        final Player player = event.getView().getPlayer() instanceof Player online ? online : null;
        if (!factory.isQQPotion(layout.potion())) {
            // Ordinary lingering potions keep the vanilla result untouched.
            return;
        }

        if (player == null || !player.hasPermission(config.arrowCraftPermission())) {
            inventory.setResult(null);
            return;
        }
        final List<EffectEntry> effects = factory.readEffects(layout.potion());
        if (effects.isEmpty()) {
            inventory.setResult(null);
            return;
        }
        inventory.setResult(factory.buildArrowResult(effects, factory.readColor(layout.potion()), ARROW_COUNT));
        plugin.debug("arrow craft prepare: player=" + player.getName()
                + " effects=" + PotionItemFactory.describe(effects));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCraft(final CraftItemEvent event) {
        if (!config.arrowCraftEnabled()) {
            return;
        }
        if (!(event.getInventory() instanceof CraftingInventory inventory)) {
            return;
        }
        final ItemStack result = event.getCurrentItem() != null
                ? event.getCurrentItem()
                : inventory.getResult();
        if (result == null || !factory.isQQArrow(result)) {
            return;
        }

        final Player player = event.getWhoClicked() instanceof Player online ? online : null;
        final Layout layout = layout(inventory.getMatrix());
        if (player == null || !player.hasPermission(config.arrowCraftPermission())
                || layout == null || !factory.isQQPotion(layout.potion())) {
            event.setCancelled(true);
            return;
        }

        final List<EffectEntry> effects = factory.readEffects(layout.potion());
        final String expected = factory.identity(effects);
        final String actual = factory.readIdentity(result);
        if (effects.isEmpty() || !expected.equals(actual) || result.getAmount() < ARROW_COUNT) {
            // The preview no longer matches the grid; refuse instead of handing out
            // an item that was not rebuilt from the current potion.
            event.setCancelled(true);
            plugin.debug("arrow craft rejected: expected=" + expected + " actual=" + actual);
            return;
        }
        plugin.debug("arrow craft take: player=" + player.getName() + " identity=" + actual);
    }

    /**
     * The vanilla tipped arrow layout: arrows in the eight outer slots of the 3x3
     * grid and a lingering potion in the centre, nothing else. Only lingering
     * potions count, exactly like in vanilla.
     */
    private static Layout layout(final ItemStack[] matrix) {
        if (matrix == null || matrix.length != 9) {
            return null;
        }
        for (int slot = 0; slot < 9; slot++) {
            final ItemStack item = matrix[slot];
            if (slot == 4) {
                if (item == null || item.getType() != Material.LINGERING_POTION || item.getAmount() < 1) {
                    return null;
                }
            } else if (item == null || item.getType() != Material.ARROW) {
                return null;
            }
        }
        return new Layout(matrix[4]);
    }

    private boolean hasQQPotion(final ItemStack[] matrix) {
        for (final ItemStack item : matrix) {
            if (item != null && factory.isQQPotion(item)) {
                return true;
            }
        }
        return false;
    }

    private record Layout(ItemStack potion) {
    }
}
