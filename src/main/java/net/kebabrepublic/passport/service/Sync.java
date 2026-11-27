package net.kebabrepublic.passport.service;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.util.concurrent.Executor;

/** Executor that hops back onto the server thread; drops work once the plugin is disabled. */
public final class Sync implements Executor {

    private final Plugin plugin;

    public Sync(Plugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void execute(Runnable command) {
        if (!plugin.isEnabled()) {
            return;
        }
        if (Bukkit.isPrimaryThread()) {
            command.run();
        } else {
            Bukkit.getScheduler().runTask(plugin, command);
        }
    }
}
