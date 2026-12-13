package dev.lqdfire.qqpotions.command;

import dev.lqdfire.qqpotions.QQPotionsPlugin;
import dev.lqdfire.qqpotions.util.Messages;
import dev.lqdfire.qqpotions.util.Text;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/** {@code /qqpotions reload}. */
public final class QQPotionsCommand implements CommandExecutor, TabCompleter {

    private final QQPotionsPlugin plugin;

    public QQPotionsCommand(final QQPotionsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(final @NotNull CommandSender sender, final @NotNull Command command,
                             final @NotNull String label, final @NotNull String[] args) {
        if (!sender.hasPermission("qqpotions.admin")) {
            Messages.send(sender, plugin.config().noPermissionMessage());
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            plugin.reloadPlugin();
            Messages.send(sender, plugin.config().reloadMessage());
            return true;
        }
        Messages.send(sender, "&eUsage: /" + label + " reload");
        return true;
    }

    @Override
    public @Nullable List<String> onTabComplete(final @NotNull CommandSender sender, final @NotNull Command command,
                                                final @NotNull String alias, final @NotNull String[] args) {
        if (!sender.hasPermission("qqpotions.admin")) {
            return List.of();
        }
        if (args.length == 1) {
            final String prefix = args[0].toLowerCase(Locale.ROOT);
            if ("reload".startsWith(prefix)) {
                return List.of("reload");
            }
        }
        return List.of();
    }
}
