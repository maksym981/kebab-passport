package net.kebabrepublic.passport.listener;

import net.kebabrepublic.passport.KebabPassport;
import net.kebabrepublic.passport.model.PassportRecord;
import net.kebabrepublic.passport.util.Dates;
import net.kebabrepublic.passport.util.Expiry;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;

import java.time.Instant;
import java.util.logging.Level;

/** Join/quit bookkeeping and territory checks on movement, teleport, vehicles and respawn. */
public final class PlayerListener implements Listener {

    private final KebabPassport plugin;

    public PlayerListener(KebabPassport plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLogin(AsyncPlayerPreLoginEvent e) {
        if (e.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        try {
            // This event runs off the server thread, so waiting for the database is fine here.
            plugin.passports().loadBlocking(e.getUniqueId());
        } catch (Exception ex) {
            plugin.getLogger().log(Level.WARNING, "Could not preload passport of " + e.getName(), ex);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (!plugin.passports().isCached(p.getUniqueId())) {
            plugin.passports().refresh(p.getUniqueId());
        }
        plugin.packs().send(p);
        plugin.skins().refresh(p);
        plugin.passports().cached(p.getUniqueId()).ifPresent(rec -> {
            if (!rec.passport().ownerName().equals(p.getName())) {
                plugin.passports().updateName(p.getUniqueId(), p.getName());
            }
        });
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) {
                return;
            }
            plugin.territories().enforce(p);
            remind(p);
        }, 40L);
    }

    private void remind(Player p) {
        PassportRecord rec = plugin.passports().cached(p.getUniqueId()).orElse(null);
        if (rec == null || rec.passport().revoked()) {
            return;
        }
        Instant now = Instant.now();
        Instant exp = rec.passport().expiresAt();
        if (!Expiry.shouldRemind(exp, now, plugin.cfg().remindDaysBefore)) {
            return;
        }
        if (Expiry.isExpired(exp, now)) {
            plugin.msg().send(p, "expiry.expired", "date", Dates.format(exp));
        } else {
            plugin.msg().send(p, "expiry.soon", "days", Expiry.daysLeft(exp, now), "date", Dates.format(exp));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        plugin.passports().evict(p.getUniqueId());
        plugin.views().forget(p.getUniqueId());
        plugin.border().forget(p.getUniqueId());
        plugin.territories().forget(p.getUniqueId());
        plugin.skins().forget(p.getUniqueId());
    }

    private static boolean sameBlock(Location a, Location b) {
        return a.getBlockX() == b.getBlockX() && a.getBlockY() == b.getBlockY() && a.getBlockZ() == b.getBlockZ()
                && a.getWorld() == b.getWorld();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location to = e.getTo();
        if (sameBlock(e.getFrom(), to)) {
            return;
        }
        Player p = e.getPlayer();
        plugin.border().markDirty(p);
        Location alt = plugin.territories().onMove(p, e.getFrom(), to);
        if (alt != null) {
            e.setTo(alt);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        Player p = e.getPlayer();
        plugin.border().markDirty(p);
        Bukkit.getScheduler().runTask(plugin, () -> plugin.territories().enforce(p));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVehicleMove(VehicleMoveEvent e) {
        if (sameBlock(e.getFrom(), e.getTo())) {
            return;
        }
        for (Entity passenger : e.getVehicle().getPassengers()) {
            if (passenger instanceof Player p) {
                plugin.border().markDirty(p);
                if (plugin.territories().verdict(p, e.getTo()).kind() != net.kebabrepublic.passport.territory.TerritoryService.Kind.ALLOW) {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        e.getVehicle().removePassenger(p);
                        plugin.territories().enforce(p);
                    });
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.territories().enforce(p), 2L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent e) {
        Player p = e.getPlayer();
        plugin.border().forget(p.getUniqueId());
        Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.territories().enforce(p), 2L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPackStatus(PlayerResourcePackStatusEvent e) {
        if (!e.getID().equals(ResourcePacks.packId(plugin.cfg().packUrl))) {
            return;
        }
        switch (e.getStatus()) {
            case FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD, DISCARDED ->
                    plugin.msg().send(e.getPlayer(), "pack.failed");
            default -> {
            }
        }
    }
}
