package dev.lqdfire.qqpotions.cauldron;

import dev.lqdfire.qqpotions.potion.Ingredient;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/** In-memory state of one brewing cauldron. */
public final class CauldronBrew {

    private final List<Ingredient> ingredients = new ArrayList<>();
    private final long startedAt;
    private final long readyAt;

    public CauldronBrew(final long startedAt, final long readyAt) {
        this.startedAt = startedAt;
        this.readyAt = readyAt;
    }

    public @NotNull List<Ingredient> ingredients() {
        return ingredients;
    }

    public long startedAt() {
        return startedAt;
    }

    public long readyAt() {
        return readyAt;
    }

    public void add(final @NotNull Ingredient ingredient) {
        ingredients.add(ingredient);
    }

    /** Real potions only; gunpowder / dragon breath form selectors do not count. */
    public int potionCount() {
        int count = 0;
        for (final Ingredient ingredient : ingredients) {
            if (ingredient.isPotion()) {
                count++;
            }
        }
        return count;
    }

    public boolean hasMaterial(final @NotNull org.bukkit.Material material) {
        for (final Ingredient ingredient : ingredients) {
            if (ingredient.material() == material) {
                return true;
            }
        }
        return false;
    }

    public int size() {
        return ingredients.size();
    }

    public boolean isReady(final long now) {
        return now >= readyAt;
    }

    public long remainingSeconds(final long now) {
        final long remainingMillis = readyAt - now;
        if (remainingMillis <= 0) {
            return 0;
        }
        return (remainingMillis + 999L) / 1000L;
    }
}
