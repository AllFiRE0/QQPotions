package dev.lqdfire.qqpotions.cauldron;

import dev.lqdfire.qqpotions.QQPotionsPlugin;
import dev.lqdfire.qqpotions.config.QQConfig;
import dev.lqdfire.qqpotions.potion.EffectEntry;
import dev.lqdfire.qqpotions.potion.Ingredient;
import dev.lqdfire.qqpotions.potion.PotionItemFactory;
import dev.lqdfire.qqpotions.util.Messages;
import dev.lqdfire.qqpotions.util.Text;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Adds potion ingredients to water cauldrons and collects the finished brew. */
public final class CauldronListener implements Listener {

    /**
     * When the client right-clicks a block with a drinkable item and the block does
     * not consume the click, it sends a second "use item" packet right away. That
     * second packet is a separate RIGHT_CLICK_AIR event, which would start drinking
     * the potion even though we cancelled the block click. Anything that arrives in
     * this window after a handled cauldron click is therefore denied.
     */
    private static final long FOLLOW_UP_WINDOW_MS = 400L;

    private final QQPotionsPlugin plugin;
    private final QQConfig config;
    private final PotionItemFactory factory;
    private final CauldronManager manager;
    private final Map<UUID, Long> handledClicks = new ConcurrentHashMap<>();

    public CauldronListener(final QQPotionsPlugin plugin, final QQConfig config,
                            final PotionItemFactory factory, final CauldronManager manager) {
        this.plugin = plugin;
        this.config = config;
        this.factory = factory;
        this.manager = manager;
    }

    /** Runs before other plugins (TheBrewingProject etc.) when run-before-other-plugins is true. */
    @EventHandler(priority = EventPriority.LOW)
    public void onInteractEarly(final PlayerInteractEvent event) {
        if (config.cauldronRunEarly()) {
            onInteract(event);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteractLate(final PlayerInteractEvent event) {
        if (!config.cauldronRunEarly()) {
            onInteract(event);
        }
    }

    private void onInteract(final PlayerInteractEvent event) {
        final Action action = event.getAction();
        if (action == Action.RIGHT_CLICK_AIR) {
            denyFollowUp(event);
            return;
        }
        if (action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        final EquipmentSlot slot = event.getHand();
        if (slot == null) {
            return;
        }
        final Player player = event.getPlayer();
        // The off hand only counts when the main hand is empty, otherwise one click
        // could load two items.
        if (slot == EquipmentSlot.OFF_HAND && !player.getInventory().getItemInMainHand().getType().isAir()) {
            return;
        }
        // Another plugin (for example a protection plugin) already handled this click.
        final Block block = event.getClickedBlock();
        if (block == null) {
            return;
        }
        final Material blockType = block.getType();
        if (blockType != Material.WATER_CAULDRON && blockType != Material.CAULDRON) {
            return;
        }
        if (event.useInteractedBlock() == Event.Result.DENY || event.useItemInHand() == Event.Result.DENY) {
            plugin.debug("cauldron click ignored: already cancelled by another plugin (player="
                    + player.getName() + "). Set cauldron.run-before-other-plugins: true");
            return;
        }
        final ItemStack hand = event.getItem();
        if (hand == null || hand.getType().isAir()) {
            return;
        }

        if (hand.getType() == Material.GLASS_BOTTLE) {
            collect(event, block, player, slot);
            return;
        }

        final Ingredient ingredient;
        if (PotionItemFactory.isPotion(hand)) {
            final List<EffectEntry> effects = factory.readEffects(hand);
            if (effects.isEmpty()) {
                // Water / awkward / mundane bottles keep their vanilla cauldron behaviour.
                return;
            }
            ingredient = new Ingredient(hand.getType(), factory.readColor(hand), effects);
        } else if (config.isFormSelector(hand.getType())) {
            ingredient = new Ingredient(hand.getType(), 0, List.of());
        } else {
            return;
        }

        if (!config.cauldronEnabled()) {
            plugin.debug("cauldron click ignored: cauldron.enabled=false");
            return;
        }
        event.setCancelled(true);
        markHandled(player);
        plugin.debug("cauldron click: player=" + player.getName() + " item=" + hand.getType()
                + " block=" + blockType + " slot=" + slot);

        if (!player.hasPermission(config.cauldronUsePermission())) {
            Messages.send(player, config.noPermissionMessage());
            return;
        }
        if (blockType != Material.WATER_CAULDRON) {
            Messages.send(player, config.cauldronMessage("need-water", "&cКотёл должен быть наполнен водой."));
            return;
        }

        final CauldronBrew existing = manager.get(block);
        // Only real potions use the ingredient slots; gunpowder / dragon breath are free.
        if (ingredient.isPotion() && existing != null
                && existing.potionCount() >= config.cauldronMaxIngredients()) {
            Messages.send(player, config.cauldronMessage("full", "&cВ котле уже максимум ингредиентов!"));
            return;
        }
        if (!ingredient.isPotion() && existing != null && existing.hasMaterial(ingredient.material())) {
            Messages.send(player, config.cauldronMessage("form-present", "&eЭтот компонент уже добавлен."));
            return;
        }
        if (ingredient.isPotion()) {
            // Refuse a potion that would push the brew over the effect limit, instead of
            // silently dropping effects when the brew is collected.
            final List<Ingredient> all = new ArrayList<>();
            if (existing != null) {
                all.addAll(existing.ingredients());
            }
            all.add(ingredient);
            if (factory.mergeIngredients(all, config.cauldronMaxEffects()).overflow()) {
                Messages.send(player, config.cauldronMessage("too-many-effects",
                        "&cСлишком много разных эффектов! Максимум в котле: &e{max}")
                        .replace("{max}", Integer.toString(config.cauldronMaxEffects())));
                return;
            }
        }

        if (!manager.addIngredient(block, ingredient)) {
            Messages.send(player, config.cauldronMessage("full", "&cВ котле уже максимум ингредиентов!"));
            return;
        }

        // The ingredient is in the cauldron now; take it from the hand exactly once.
        consumeOne(player, slot, ingredient.isPotion() && config.cauldronReturnBottle());
        playAddAnimation(block, ingredient);

        final int count = manager.get(block) == null ? 1 : manager.get(block).potionCount();
        plugin.debug("cauldron add: player=" + player.getName() + " block=" + block.getWorld().getName()
                + "@" + block.getX() + "," + block.getY() + "," + block.getZ()
                + " ingredient=" + ingredient.material()
                + " effects=" + PotionItemFactory.describe(ingredient.effects())
                + " count=" + count + "/" + config.cauldronMaxIngredients()
                + " brewSeconds=" + config.cauldronBrewSeconds()
                + " returnBottle=" + config.cauldronReturnBottle());
        Messages.send(player, config.cauldronMessage("ingredient-added",
                        "&aИнгредиент добавлен. Ингредиентов: &e{count}&a/&e{max}")
                .replace("{count}", Integer.toString(count))
                .replace("{max}", Integer.toString(config.cauldronMaxIngredients())));

        if (existing == null || manager.isReady(existing)) {
            Messages.send(player, config.cauldronMessage("started",
                            "&aЗелье варится... Подождите &e{time}&a секунд.")
                    .replace("{time}", Integer.toString(config.cauldronBrewSeconds())));
            block.getWorld().playSound(block.getLocation(), Sound.BLOCK_BREWING_STAND_BREW, 0.7f, 1.0f);
        }
    }

    private void collect(final PlayerInteractEvent event, final Block block, final Player player,
                         final EquipmentSlot slot) {
        final CauldronBrew brew = manager.get(block);
        if (brew == null) {
            return;
        }
        if (!config.cauldronEnabled()) {
            return;
        }
        event.setCancelled(true);
        markHandled(player);

        if (!player.hasPermission(config.cauldronUsePermission())) {
            Messages.send(player, config.noPermissionMessage());
            return;
        }
        if (block.getType() != Material.WATER_CAULDRON) {
            Messages.send(player, config.cauldronMessage("need-water", "&cКотёл должен быть наполнен водой."));
            return;
        }
        if (!manager.isReady(brew)) {
            Messages.send(player, config.cauldronMessage("not-ready",
                            "&eЗелье ещё варится: осталось &e{time}&e сек.")
                    .replace("{time}", Long.toString(brew.remainingSeconds(System.currentTimeMillis()))));
            return;
        }

        final PotionItemFactory.MergeResult merge = factory.mergeIngredients(brew.ingredients(), config.cauldronMaxEffects());
        if (merge.effects().isEmpty()) {
            Messages.send(player, config.cauldronMessage("no-effects", "&cВ котле нет зелий с эффектами."));
            return;
        }

        // GUNPOWDER (configurable) => SPLASH_POTION, DRAGON_BREATH (configurable) =>
        // LINGERING_POTION, otherwise a normal POTION. Dragon breath wins over gunpowder.
        final Material form = factory.formForIngredients(brew.ingredients());
        final ItemStack result = factory.buildCauldronResult(merge.effects(), merge.color(), form, player.getUniqueId());
        plugin.debug("cauldron collect: player=" + player.getName() + " form=" + form
                + " resultType=" + result.getType()
                + " effects=" + PotionItemFactory.describe(merge.effects())
                + " colour=#" + String.format("%06X", merge.color())
                + " ingredients=" + brew.ingredients().size());

        manager.finish(block);
        consumeOne(player, slot, false);

        final Map<Integer, ItemStack> leftover = player.getInventory().addItem(result);
        final Location dropLocation = block.getLocation().add(0.5, 1.0, 0.5);
        if (!leftover.isEmpty()) {
            for (final ItemStack overflow : leftover.values()) {
                block.getWorld().dropItemNaturally(dropLocation, overflow);
            }
            Messages.send(player, config.cauldronMessage("inventory-full",
                    "&eИнвентарь полон, зелье выпало рядом."));
        }

        block.setType(Material.CAULDRON, false);
        block.getWorld().playSound(block.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.2f);
        Messages.send(player, config.cauldronMessage("collected", "&aВы забрали сваренное зелье!"));
        player.updateInventory();
    }

    /* ---------------- Drinking guard ---------------- */

    private void markHandled(final Player player) {
        handledClicks.put(player.getUniqueId(), System.currentTimeMillis());
    }

    /** Stops the client's follow-up "use item" packet from starting to drink the potion. */
    private void denyFollowUp(final PlayerInteractEvent event) {
        final Long at = handledClicks.get(event.getPlayer().getUniqueId());
        if (at == null) {
            return;
        }
        if (System.currentTimeMillis() - at > FOLLOW_UP_WINDOW_MS) {
            handledClicks.remove(event.getPlayer().getUniqueId());
            return;
        }
        event.setUseItemInHand(Event.Result.DENY);
    }

    @EventHandler
    public void onQuit(final PlayerQuitEvent event) {
        handledClicks.remove(event.getPlayer().getUniqueId());
    }

    /* ---------------- Animation ---------------- */

    private void playAddAnimation(final Block block, final Ingredient ingredient) {
        final World world = block.getWorld();
        final Location center = block.getLocation().add(0.5, 0.9, 0.5);
        world.playSound(center, ingredient.isPotion() ? Sound.ITEM_BOTTLE_EMPTY : Sound.BLOCK_BREWING_STAND_BREW,
                0.9f, ingredient.isPotion() ? 1.0f : 0.6f);
        if (!config.cauldronAddParticles()) {
            return;
        }

        final Color color;
        if (ingredient.isPotion()) {
            color = Color.fromRGB(ingredient.color() & 0xFFFFFF);
        } else if (ingredient.material() == config.lingeringIngredient()) {
            color = Color.fromRGB(0x9B30FF);
        } else {
            color = Color.fromRGB(0x8C8C8C);
        }

        world.spawnParticle(Particle.SPLASH, center, 18, 0.28, 0.05, 0.28, 0.0);
        if (!ingredient.isPotion()) {
            world.spawnParticle(Particle.SMOKE, center, 8, 0.2, 0.1, 0.2, 0.01);
        }

        // A short rising spiral in the colour of what was poured in.
        new BukkitRunnable() {
            private int step;

            @Override
            public void run() {
                if (step >= 14 || block.getType() != Material.WATER_CAULDRON) {
                    cancel();
                    return;
                }
                for (int arm = 0; arm < 2; arm++) {
                    final double angle = step * 0.8 + arm * Math.PI;
                    final Location at = center.clone().add(Math.cos(angle) * 0.3, step * 0.05, Math.sin(angle) * 0.3);
                    spawnColored(world, at, color);
                }
                step++;
            }
        }.runTaskTimer(plugin, 0L, 1L);
        world.spawnParticle(Particle.HAPPY_VILLAGER, center, 4, 0.25, 0.2, 0.25, 0.0);
    }

    private static void spawnColored(final World world, final Location at, final Color color) {
        try {
            world.spawnParticle(Particle.ENTITY_EFFECT, at, 1, 0.0, 0.0, 0.0, 1.0, color);
        } catch (final IllegalArgumentException exception) {
            world.spawnParticle(Particle.WITCH, at, 1, 0.0, 0.0, 0.0, 0.0);
        }
    }

    /* ---------------- Misc ---------------- */

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(final BlockBreakEvent event) {
        final Material type = event.getBlock().getType();
        if (type == Material.WATER_CAULDRON || type == Material.CAULDRON) {
            manager.remove(event.getBlock());
        }
    }

    /**
     * Takes one item from the hand that was used. For a potion ingredient the empty
     * bottle can be handed back (config {@code cauldron.return-empty-bottle}).
     */
    private void consumeOne(final Player player, final EquipmentSlot slot, final boolean returnBottle) {
        if (player.getGameMode() == GameMode.CREATIVE && !config.cauldronConsumeCreative()) {
            return;
        }
        final PlayerInventory inventory = player.getInventory();
        final boolean off = slot == EquipmentSlot.OFF_HAND;
        final ItemStack held = off ? inventory.getItemInOffHand() : inventory.getItemInMainHand();
        if (held.getType().isAir()) {
            return;
        }

        ItemStack bottle = returnBottle ? new ItemStack(Material.GLASS_BOTTLE) : null;
        if (held.getAmount() <= 1) {
            // Put the bottle straight into the emptied hand slot.
            final ItemStack replacement = bottle != null ? bottle : new ItemStack(Material.AIR);
            if (off) {
                inventory.setItemInOffHand(replacement);
            } else {
                inventory.setItemInMainHand(replacement);
            }
            bottle = null;
        } else {
            held.setAmount(held.getAmount() - 1);
            if (off) {
                inventory.setItemInOffHand(held);
            } else {
                inventory.setItemInMainHand(held);
            }
        }

        if (bottle != null) {
            final Map<Integer, ItemStack> leftover = inventory.addItem(bottle);
            for (final ItemStack overflow : leftover.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), overflow);
            }
        }
    }
}
