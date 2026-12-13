package dev.lqdfire.qqpotions.util;

import org.bukkit.World;
import org.bukkit.block.Block;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * A world-independent block coordinate. Used as a map key for cauldron brews and
 * registered aging barrels, and serialized as {@code world;x;y;z}.
 */
public record BlockKey(@NotNull String world, int x, int y, int z) {

    public static BlockKey of(@NotNull final Block block) {
        return new BlockKey(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
    }

    public static @Nullable BlockKey parse(final @Nullable String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        final String[] parts = value.split(";");
        if (parts.length != 4) {
            return null;
        }
        try {
            return new BlockKey(parts[0], Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3]));
        } catch (final NumberFormatException exception) {
            return null;
        }
    }

    public @NotNull String serialize() {
        return world + ";" + x + ";" + y + ";" + z;
    }

    public @Nullable Block block() {
        final World bukkitWorld = org.bukkit.Bukkit.getWorld(world);
        if (bukkitWorld == null) {
            return null;
        }
        return bukkitWorld.getBlockAt(x, y, z);
    }

    public boolean chunkLoaded() {
        final World bukkitWorld = org.bukkit.Bukkit.getWorld(world);
        return bukkitWorld != null && bukkitWorld.isChunkLoaded(x >> 4, z >> 4);
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof BlockKey that)) {
            return false;
        }
        return x == that.x && y == that.y && z == that.z && world.equals(that.world);
    }

    @Override
    public int hashCode() {
        return Objects.hash(world, x, y, z);
    }
}
