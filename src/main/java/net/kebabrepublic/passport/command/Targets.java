package net.kebabrepublic.passport.command;

import net.kebabrepublic.passport.service.PassportService;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Resolves a player name typed in a command to a UUID, whether online or not. */
public final class Targets {

    public record Target(UUID uuid, String name, Player online) {
    }

    private Targets() {
    }

    public static CompletableFuture<Optional<Target>> resolve(PassportService passports, String name) {
        Player p = Bukkit.getPlayerExact(name);
        if (p != null) {
            return CompletableFuture.completedFuture(Optional.of(new Target(p.getUniqueId(), p.getName(), p)));
        }
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
        if (cached != null && cached.getName() != null) {
            return CompletableFuture.completedFuture(Optional.of(new Target(cached.getUniqueId(), cached.getName(), null)));
        }
        return passports.ownerByName(name).thenApply(o -> o.map(id -> new Target(id, name, Bukkit.getPlayer(id))));
    }
}
