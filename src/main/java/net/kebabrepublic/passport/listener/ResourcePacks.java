package net.kebabrepublic.passport.listener;

import net.kebabrepublic.passport.config.Messages;
import net.kebabrepublic.passport.config.PluginConfig;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import org.bukkit.entity.Player;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * Sends the passport resource pack using the multi-pack API, so it is added next to any other
 * server pack instead of replacing it.
 */
public final class ResourcePacks {

    private final Supplier<PluginConfig> config;
    private final Messages messages;
    private final Logger log;
    private boolean warned;

    public ResourcePacks(Supplier<PluginConfig> config, Messages messages, Logger log) {
        this.config = config;
        this.messages = messages;
        this.log = log;
    }

    /** Stable pack id derived from the URL, so re-sending the same pack is a no-op for the client. */
    public static UUID packId(String url) {
        return UUID.nameUUIDFromBytes(("kebabpassport:" + url).getBytes(StandardCharsets.UTF_8));
    }

    public boolean configured() {
        PluginConfig c = config.get();
        return c.packEnabled && !c.packUrl.isBlank() && c.packSha1.matches("[0-9a-f]{40}");
    }

    public void send(Player player) {
        PluginConfig c = config.get();
        if (!c.packEnabled) {
            return;
        }
        if (!configured()) {
            if (!warned) {
                warned = true;
                log.warning("resource-pack.url or resource-pack.sha1 is missing or invalid; passports will show "
                        + "placeholder squares instead of the photo, coat of arms and stamp");
            }
            return;
        }
        ResourcePackInfo info;
        try {
            info = ResourcePackInfo.resourcePackInfo(packId(c.packUrl), URI.create(c.packUrl), c.packSha1);
        } catch (IllegalArgumentException e) {
            log.warning("Invalid resource-pack.url: " + e.getMessage());
            return;
        }
        ResourcePackRequest request = ResourcePackRequest.resourcePackRequest()
                .packs(info)
                .replace(false)
                .required(c.packRequired)
                .prompt(messages.parse(c.packPrompt))
                .build();
        player.sendResourcePacks(request);
    }

    public void resetWarning() {
        warned = false;
    }
}
