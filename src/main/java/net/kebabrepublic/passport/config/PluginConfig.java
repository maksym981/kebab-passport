package net.kebabrepublic.passport.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Logger;

/** Typed, immutable view of config.yml. Rebuilt on reload. */
public final class PluginConfig {

    public enum BorderStyle { GLASS, PARTICLES, OFF }

    public record Gender(String id, String ru, String en) {
    }

    public record Territory(String id, boolean city, boolean capital, String nameRu, String nameEn,
                            String residentsOf, String luckPermsGroup, String mayorWebhook) {
        public String label() {
            return nameRu + " / " + nameEn;
        }
    }

    public final ZoneId zone;
    public final String republicRu;
    public final String republicEn;
    public final String numberPrefix;
    public final int numberDigits;
    public final int validityMonths;
    public final int remindDaysBefore;
    public final Map<String, Gender> genders;
    public final Map<String, Territory> territories;
    public final int viewTimeoutSeconds;
    public final int viewCooldownSeconds;
    public final double showDistance;
    public final double pushBackStrength;
    public final int exitMargin;
    public final int sweepIntervalTicks;
    public final int markExpiryCheckSeconds;
    public final int violationWindowSeconds;
    public final BorderStyle borderStyle;
    public final int borderDistance;
    public final int borderBelow;
    public final int borderAbove;
    public final int borderMaxBlocks;
    public final boolean packEnabled;
    public final String packUrl;
    public final String packSha1;
    public final boolean packRequired;
    public final String packPrompt;
    public final List<String> photoHosts;
    public final String photoCacheFolder;
    public final int photoCacheMaxAgeDays;
    public final String discordUsername;
    public final String discordAvatar;
    public final String discordHeadUrl;
    public final String webhookPublic;
    public final String webhookStaff;
    private final Map<String, Boolean> discordEvents;
    public final int logPageSize;

    public PluginConfig(FileConfiguration c, Logger log) {
        ZoneId z;
        try {
            z = ZoneId.of(c.getString("timezone", "Europe/Moscow"));
        } catch (Exception e) {
            log.warning("Invalid timezone in config.yml, using Europe/Moscow");
            z = ZoneId.of("Europe/Moscow");
        }
        zone = z;
        republicRu = c.getString("republic.name-ru", "Кебабская Республика");
        republicEn = c.getString("republic.name-en", "Kebab Republic");
        numberPrefix = c.getString("passport.number-prefix", "ПС-");
        numberDigits = clamp(c.getInt("passport.number-digits", 6), 1, 12);
        validityMonths = clamp(c.getInt("passport.validity-months", 3), 1, 1200);
        remindDaysBefore = clamp(c.getInt("passport.remind-days-before", 14), 0, 365);

        Map<String, Gender> g = new LinkedHashMap<>();
        ConfigurationSection gs = c.getConfigurationSection("genders");
        if (gs != null) {
            for (String key : gs.getKeys(false)) {
                String id = key.toLowerCase(Locale.ROOT);
                g.put(id, new Gender(id, gs.getString(key + ".ru", key), gs.getString(key + ".en", key)));
            }
        }
        if (g.isEmpty()) {
            g.put("other", new Gender("other", "Иной", "Other"));
        }
        genders = java.util.Collections.unmodifiableMap(g);

        Map<String, Territory> t = new LinkedHashMap<>();
        ConfigurationSection ts = c.getConfigurationSection("territories");
        if (ts != null) {
            for (String key : ts.getKeys(false)) {
                String id = key.toLowerCase(Locale.ROOT);
                if (!id.matches("[a-z0-9_-]{1,32}")) {
                    log.warning("Skipping territory '" + key + "': ids may only use a-z, 0-9, _ and -");
                    continue;
                }
                ConfigurationSection s = ts.getConfigurationSection(key);
                if (s == null) {
                    continue;
                }
                boolean city = "city".equalsIgnoreCase(s.getString("type", "territory"));
                String residents = s.getString("residents-of", city ? id : "");
                t.put(id, new Territory(id, city, s.getBoolean("capital", false),
                        s.getString("name-ru", key), s.getString("name-en", key),
                        residents == null || residents.isBlank() ? null : residents.toLowerCase(Locale.ROOT),
                        s.getString("luckperms-group", ""), s.getString("mayor-webhook", "")));
            }
        }
        territories = java.util.Collections.unmodifiableMap(t);
        if (cities().isEmpty()) {
            log.warning("No cities configured. Nobody will be able to apply for a passport.");
        }

        viewTimeoutSeconds = clamp(c.getInt("viewing.request-timeout-seconds", 60), 5, 3600);
        viewCooldownSeconds = clamp(c.getInt("viewing.request-cooldown-seconds", 15), 0, 3600);
        showDistance = Math.max(1, c.getDouble("viewing.show-distance", 6));

        pushBackStrength = Math.max(0.1, c.getDouble("territory.push-back-strength", 0.8));
        exitMargin = clamp(c.getInt("territory.exit-margin", 2), 0, 16);
        sweepIntervalTicks = clamp(c.getInt("territory.sweep-interval-ticks", 40), 5, 1200);
        markExpiryCheckSeconds = clamp(c.getInt("territory.mark-expiry-check-seconds", 60), 5, 3600);
        violationWindowSeconds = clamp(c.getInt("territory.violation-window-seconds", 300), 10, 86400);
        BorderStyle style;
        try {
            style = BorderStyle.valueOf(c.getString("territory.border.style", "glass").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            log.warning("Unknown territory.border.style, using glass");
            style = BorderStyle.GLASS;
        }
        borderStyle = style;
        borderDistance = clamp(c.getInt("territory.border.distance", 10), 2, 32);
        borderBelow = clamp(c.getInt("territory.border.height-below", 2), 0, 16);
        borderAbove = clamp(c.getInt("territory.border.height-above", 4), 1, 16);
        borderMaxBlocks = clamp(c.getInt("territory.border.max-blocks", 400), 16, 4000);

        packEnabled = c.getBoolean("resource-pack.enabled", true);
        packUrl = c.getString("resource-pack.url", "").trim();
        packSha1 = c.getString("resource-pack.sha1", "").trim().toLowerCase(Locale.ROOT);
        packRequired = c.getBoolean("resource-pack.required", true);
        packPrompt = c.getString("resource-pack.prompt", "");

        List<String> hosts = new ArrayList<>(c.getStringList("photo.allowed-hosts"));
        if (hosts.isEmpty()) {
            hosts.add("textures.minecraft.net");
        }
        photoHosts = List.copyOf(hosts);
        photoCacheFolder = c.getString("photo.cache-folder", "skins");
        photoCacheMaxAgeDays = Math.max(0, c.getInt("photo.cache-max-age-days", 30));

        discordUsername = c.getString("discord.username", "Паспортный стол");
        discordAvatar = c.getString("discord.avatar-url", "");
        discordHeadUrl = c.getString("discord.head-url", "https://mc-heads.net/avatar/{uuid}/64");
        webhookPublic = c.getString("discord.webhooks.public", "").trim();
        webhookStaff = c.getString("discord.webhooks.staff", "").trim();
        Map<String, Boolean> ev = new LinkedHashMap<>();
        ConfigurationSection es = c.getConfigurationSection("discord.events");
        if (es != null) {
            for (String key : es.getKeys(false)) {
                ev.put(key, es.getBoolean(key, true));
            }
        }
        discordEvents = Map.copyOf(ev);
        logPageSize = clamp(c.getInt("log.page-size", 8), 3, 30);
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    public boolean discordEvent(String key) {
        return discordEvents.getOrDefault(key, true);
    }

    public Optional<Territory> territory(String id) {
        return id == null ? Optional.empty() : Optional.ofNullable(territories.get(id.toLowerCase(Locale.ROOT)));
    }

    public Optional<Territory> city(String id) {
        return territory(id).filter(Territory::city);
    }

    public List<Territory> cities() {
        return territories.values().stream().filter(Territory::city).toList();
    }

    public Collection<String> territoryIds() {
        return territories.keySet();
    }

    public Optional<Gender> gender(String id) {
        return id == null ? Optional.empty() : Optional.ofNullable(genders.get(id.toLowerCase(Locale.ROOT)));
    }

    public String genderLabel(String id) {
        return gender(id).map(x -> x.ru() + " / " + x.en()).orElse(id);
    }

    public String territoryLabel(String id) {
        return territory(id).map(Territory::label).orElse(id);
    }

    public String territoryRu(String id) {
        return territory(id).map(Territory::nameRu).orElse(id);
    }

    /** All LuckPerms groups used for city residency. */
    public List<String> cityGroups() {
        return cities().stream().map(Territory::luckPermsGroup).filter(s -> s != null && !s.isBlank()).toList();
    }
}
