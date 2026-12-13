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
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionType;

import java.util.List;

/**
 * Crafting-table recipe: 8 arrows + one QQPotions potion gives 8 custom tipped
 * arrows. The output is rebuilt from the potion currently in the grid both on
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

    /** Registers or removes the recipe when the feature is toggled by a reload. */
    public void syncRecipe() {
        Bukkit.removeRecipe(recipeKey);
        if (!config.arrowCraftEnabled()) {
            plugin.debug("arrow crafting disabled; recipe removed");
            return;
        }
        final ShapelessRecipe recipe = new ShapelessRecipe(recipeKey,
                new ItemStack(Material.TIPPED_ARROW, ARROW_COUNT));
        for (int i = 0; i < ARROW_COUNT; i++) {
            recipe.addIngredient(new RecipeChoice.MaterialChoice(Material.ARROW));
        }
        recipe.addIngredient(new RecipeChoice.MaterialChoice(
                Material.POTION, Material.SPLASH_POTION, Material.LINGERING_POTION));
        try {
            Bukkit.addRecipe(recipe);
            plugin.debug("arrow crafting recipe registered");
        } catch (final IllegalStateException exception) {
            plugin.getLogger().warning("Could not register the arrow crafting recipe: " + exception.getMessage());
        }
    }

    public void unregister() {
        Bukkit.removeRecipe(recipeKey);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepare(final PrepareItemCraftEvent event) {
        if (!config.arrowCraftEnabled() || event.isRepair()) {
            return;
        }
        if (!(event.getInventory() instanceof CraftingInventory inventory)) {
            return;
        }
        final Layout layout = layout(inventory.getMatrix());
        if (layout == null) {
            // Never let a QQPotions potion fall through to the vanilla recipe (for
            // example when the grid holds a malformed layout), and never let our
            // own shapeless template survive with the wrong contents.
            if (hasPotion(inventory.getMatrix())
                    || event.getRecipe() instanceof org.bukkit.Keyed keyed && recipeKey.equals(keyed.getKey())) {
                inventory.setResult(null);
            }
            return;
        }

        final Player player = event.getView().getPlayer() instanceof Player online ? online : null;
        if (!factory.isQQPotion(layout.potion())) {
            // Our recipe overlaps the vanilla tipped-arrow layout. Keep vanilla
            // behaviour for ordinary lingering potions and produce nothing for
            // ordinary drinkable/splash potions, exactly as before.
            inventory.setResult(layout.potion().getType() == Material.LINGERING_POTION
                    ? vanillaTippedArrow(layout.potion())
                    : null);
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
     * Exactly eight arrows (one stack or spread over slots) and one potion, with
     * no other items in the grid. Minecraft's own tipped-arrow recipe accepts a
     * stacked arrow slot, so requiring eight separate slots would block a valid
     * and expected layout.
     */
    private static Layout layout(final ItemStack[] matrix) {
        ItemStack potion = null;
        int arrows = 0;
        for (final ItemStack item : matrix) {
            if (item == null || item.getType().isAir()) {
                continue;
            }
            if (item.getType() == Material.ARROW) {
                arrows += item.getAmount();
                if (arrows > ARROW_COUNT) {
                    return null;
                }
                continue;
            }
            if (PotionItemFactory.isPotion(item)) {
                if (potion != null) {
                    return null;
                }
                potion = item;
                continue;
            }
            return null;
        }
        return potion != null && arrows == ARROW_COUNT ? new Layout(potion) : null;
    }

    private static boolean hasPotion(final ItemStack[] matrix) {
        for (final ItemStack item : matrix) {
            if (item != null && PotionItemFactory.isPotion(item)) {
                return true;
            }
        }
        return false;
    }

    /** Vanilla-equivalent tipped arrow for a plain lingering potion. */
    private static ItemStack vanillaTippedArrow(final ItemStack lingering) {
        final ItemStack result = new ItemStack(Material.TIPPED_ARROW, ARROW_COUNT);
        final ItemMeta raw = result.getItemMeta();
        if (!(raw instanceof PotionMeta out) || !(lingering.getItemMeta() instanceof PotionMeta source)) {
            return result;
        }
        final PotionType base = source.getBasePotionType();
        if (base != null) {
            out.setBasePotionType(base);
        }
        if (source.getColor() != null) {
            out.setColor(source.getColor());
        }
        for (final PotionEffect effect : source.getCustomEffects()) {
            out.addCustomEffect(effect, true);
        }
        result.setItemMeta(out);
        return result;
    }

    private record Layout(ItemStack potion) {
    }
}
