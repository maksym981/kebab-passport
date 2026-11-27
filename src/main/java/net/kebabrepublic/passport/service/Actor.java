package net.kebabrepublic.passport.service;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.UUID;

/** Who performed an action. {@code uuid} is null for the console and for automatic actions. */
public record Actor(UUID uuid, String name) {

    public static final Actor CONSOLE = new Actor(null, "CONSOLE");
    public static final Actor SYSTEM = new Actor(null, "SYSTEM");

    public static Actor of(CommandSender sender) {
        if (sender instanceof Player p) {
            return new Actor(p.getUniqueId(), p.getName());
        }
        return CONSOLE;
    }

    public String id() {
        return uuid == null ? name : uuid.toString();
    }
}
