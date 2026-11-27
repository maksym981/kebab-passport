package net.kebabrepublic.passport.lp;

import net.kebabrepublic.passport.config.PluginConfig;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.node.NodeType;
import net.luckperms.api.node.types.InheritanceNode;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Keeps each resident in exactly one LuckPerms city group. DiscordSRV's group-to-role sync then
 * mirrors that group as a Discord role. LuckPerms does its storage I/O asynchronously.
 */
public final class ResidencyGroups {

    private final Supplier<PluginConfig> config;
    private final Logger log;
    private final LuckPerms lp;

    public ResidencyGroups(Supplier<PluginConfig> config, Logger log) {
        this.config = config;
        this.log = log;
        this.lp = LuckPermsProvider.get();
    }

    /** Creates missing city groups so the first resident does not fail. */
    public void ensureGroups() {
        for (String g : config.get().cityGroups()) {
            String name = g.toLowerCase(Locale.ROOT);
            if (lp.getGroupManager().getGroup(name) == null) {
                lp.getGroupManager().createAndLoadGroup(name).exceptionally(t -> {
                    log.log(Level.WARNING, "Could not create LuckPerms group " + name, t);
                    return null;
                });
            }
        }
    }

    /**
     * Puts the player in the group of {@code cityId} and removes all other city groups.
     * Pass null to remove residency groups entirely (passport revoked).
     */
    public CompletableFuture<Void> apply(UUID player, String cityId) {
        PluginConfig c = config.get();
        Set<String> cityGroups = new HashSet<>();
        for (String g : c.cityGroups()) {
            cityGroups.add(g.toLowerCase(Locale.ROOT));
        }
        String target = cityId == null ? null
                : c.city(cityId).map(PluginConfig.Territory::luckPermsGroup)
                .filter(s -> s != null && !s.isBlank()).map(s -> s.toLowerCase(Locale.ROOT)).orElse(null);
        return lp.getUserManager().modifyUser(player, user -> {
            user.data().clear(NodeType.INHERITANCE.predicate(n -> cityGroups.contains(n.getGroupName())
                    && !n.getGroupName().equals(target)));
            if (target != null) {
                user.data().add(InheritanceNode.builder(target).build());
            }
        }).exceptionally(t -> {
            log.log(Level.WARNING, "Could not update LuckPerms city group for " + player, t);
            return null;
        });
    }

    public List<String> groups() {
        return config.get().cityGroups();
    }
}
