package dev.lqdfire.qqpotions.util;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sends config messages. A message that starts with {@code actionbar:N!} goes to the
 * action bar for N seconds instead of the chat, for example
 * {@code actionbar:3! &dЗелье варится ещё {time} сек.}
 * Colours (&amp; codes, &amp;#RRGGBB, MiniMessage) work as everywhere else.
 */
public final class Messages {

    private static final Pattern ACTIONBAR = Pattern.compile("^\\s*actionbar\\s*:\\s*(\\d{1,3})\\s*!\\s?(.*)$",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static final Map<UUID, BukkitTask> RUNNING = new ConcurrentHashMap<>();
    private static Plugin plugin;

    private Messages() {
    }

    public static void init(final @NotNull Plugin owner) {
        plugin = owner;
    }

    public static void shutdown() {
        for (final BukkitTask task : RUNNING.values()) {
            task.cancel();
        }
        RUNNING.clear();
    }

    public static void send(final @NotNull CommandSender target, final String raw) {
        final String text = raw == null ? "" : raw;
        final Matcher matcher = ACTIONBAR.matcher(text);
        if (!matcher.matches()) {
            if (!text.isBlank()) {
                target.sendMessage(Text.component(text));
            }
            return;
        }
        final String body = matcher.group(2);
        if (body.isBlank()) {
            return;
        }
        if (!(target instanceof Player player)) {
            target.sendMessage(Text.component(body));
            return;
        }
        actionBar(player, body, Math.max(1, Integer.parseInt(matcher.group(1))));
    }

    /** The action bar fades after about 2-3 s, so it is refreshed every second until time is up. */
    private static void actionBar(final Player player, final String body, final int seconds) {
        final BukkitTask previous = RUNNING.remove(player.getUniqueId());
        if (previous != null) {
            previous.cancel();
        }
        player.sendActionBar(Text.component(body));
        if (seconds <= 2 || plugin == null) {
            return;
        }
        final UUID id = player.getUniqueId();
        final int[] left = {seconds - 2};
        final BukkitTask[] self = new BukkitTask[1];
        self[0] = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            if (!player.isOnline() || left[0]-- <= 0) {
                self[0].cancel();
                RUNNING.remove(id, self[0]);
                return;
            }
            player.sendActionBar(Text.component(body));
        }, 20L, 20L);
        RUNNING.put(id, self[0]);
    }
}
