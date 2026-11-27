package net.kebabrepublic.passport.config;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Player-facing texts from messages.yml in MiniMessage format. Keys missing from the server's
 * copy fall back to the defaults bundled in the jar, so upgrades never show blank messages.
 *
 * <p>Placeholders are passed as name/value pairs. Values are inserted as plain text (never parsed),
 * so player input cannot inject formatting; pass a {@link Component} to insert rich text.
 */
public final class Messages {

    private final MiniMessage mm = MiniMessage.miniMessage();
    private YamlConfiguration current;
    private YamlConfiguration defaults;
    private Component prefix = Component.empty();

    public void load(JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) {
            plugin.saveResource("messages.yml", false);
        }
        current = YamlConfiguration.loadConfiguration(file);
        try (InputStream in = plugin.getResource("messages.yml")) {
            defaults = in == null ? new YamlConfiguration()
                    : YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (Exception e) {
            defaults = new YamlConfiguration();
        }
        prefix = mm.deserialize(raw("prefix"));
    }

    public String raw(String key) {
        String v = current == null ? null : current.getString(key);
        if (v == null && defaults != null) {
            v = defaults.getString(key);
        }
        return v == null ? "<red>[missing message: " + key + "]" : v;
    }

    public List<String> rawList(String key) {
        List<String> v = current == null ? List.of() : current.getStringList(key);
        if (v.isEmpty() && defaults != null) {
            v = defaults.getStringList(key);
        }
        return v;
    }

    public Component get(String key, Object... placeholders) {
        return mm.deserialize(raw(key), resolver(placeholders));
    }

    public Component parse(String miniMessage, Object... placeholders) {
        return mm.deserialize(miniMessage, resolver(placeholders));
    }

    public void send(Audience to, String key, Object... placeholders) {
        to.sendMessage(get(key, placeholders));
    }

    private TagResolver resolver(Object... placeholders) {
        List<TagResolver> list = new ArrayList<>();
        list.add(Placeholder.component("prefix", prefix));
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            String name = String.valueOf(placeholders[i]);
            Object value = placeholders[i + 1];
            if (value instanceof Component c) {
                list.add(Placeholder.component(name, c));
            } else {
                list.add(Placeholder.unparsed(name, value == null ? "—" : value.toString()));
            }
        }
        return TagResolver.resolver(list);
    }
}
