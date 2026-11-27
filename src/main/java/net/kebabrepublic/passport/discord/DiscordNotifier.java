package net.kebabrepublic.passport.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.kebabrepublic.passport.config.PluginConfig;
import net.kebabrepublic.passport.model.Mark;
import net.kebabrepublic.passport.model.MarkType;
import net.kebabrepublic.passport.model.Passport;
import net.kebabrepublic.passport.util.Dates;
import net.kebabrepublic.passport.util.PassportNumbers;

import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Builds Russian embeds for each event type and routes them to the configured channel.
 * Residency changes are deliberately never posted.
 */
public final class DiscordNotifier {

    private static final int GREEN = 0x2ECC71;
    private static final int RED = 0xE74C3C;
    private static final int ORANGE = 0xE67E22;
    private static final int BLUE = 0x3498DB;
    private static final int GREY = 0x95A5A6;

    private final WebhookSender sender;
    private final Supplier<PluginConfig> config;

    public DiscordNotifier(WebhookSender sender, Supplier<PluginConfig> config) {
        this.sender = sender;
        this.config = config;
    }

    // ------------------------------------------------------------------ public channel

    public void passportIssued(Passport p, String clerk) {
        PluginConfig c = config.get();
        if (!c.discordEvent("passport-issued")) {
            return;
        }
        JsonObject e = embed("Выдан паспорт", GREEN, p.owner(), p.ownerName());
        field(e, "Гражданин", p.ownerName(), true);
        field(e, "Номер", PassportNumbers.format(p.number()), true);
        field(e, "Выдал", clerk, true);
        field(e, "Действителен до", Dates.format(p.expiresAt()), true);
        post(c.webhookPublic, e);
    }

    public void passportRevoked(Passport p, String clerk, String reason) {
        PluginConfig c = config.get();
        if (!c.discordEvent("passport-revoked")) {
            return;
        }
        JsonObject e = embed("Паспорт аннулирован", RED, p.owner(), p.ownerName());
        field(e, "Гражданин", p.ownerName(), true);
        field(e, "Номер", PassportNumbers.format(p.number()), true);
        field(e, "Аннулировал", clerk, true);
        field(e, "Причина", reason, false);
        post(c.webhookPublic, e);
    }

    public void passportReissued(Passport oldP, Passport newP, String clerk) {
        PluginConfig c = config.get();
        if (!c.discordEvent("passport-reissued")) {
            return;
        }
        JsonObject e = embed("Паспорт переоформлен", BLUE, newP.owner(), newP.ownerName());
        field(e, "Гражданин", newP.ownerName(), true);
        field(e, "Старый номер", PassportNumbers.format(oldP.number()), true);
        field(e, "Новый номер", PassportNumbers.format(newP.number()), true);
        field(e, "Оформил", clerk, true);
        post(c.webhookPublic, e);
    }

    public void ban(Passport p, Mark m, String actor, boolean added, String reason) {
        PluginConfig c = config.get();
        if (!c.discordEvent(added ? "ban-added" : "ban-removed")) {
            return;
        }
        JsonObject e = embed(added ? "Запрет на въезд" : "Запрет на въезд снят", added ? RED : GREEN,
                p.owner(), p.ownerName());
        field(e, "Гражданин", p.ownerName(), true);
        field(e, "Территория", c.territoryRu(m.target()), true);
        field(e, added ? "Выдал" : "Снял", actor, true);
        if (added) {
            field(e, "Срок", m.expiresAt() == null ? "бессрочно" : "до " + Dates.formatTime(m.expiresAt()), true);
            if (m.text() != null && !m.text().isBlank()) {
                field(e, "Основание", m.text(), false);
            }
        } else if (reason != null && !reason.isBlank()) {
            field(e, "Причина", reason, false);
        }
        post(c.webhookPublic, e);
    }

    // ------------------------------------------------------------------ mayor channels

    public void permit(UUID owner, String ownerName, Mark m, String actor, String what, String reason) {
        PluginConfig c = config.get();
        String key = switch (what) {
            case "granted" -> "permit-granted";
            case "revoked" -> "permit-revoked";
            default -> "permit-expired";
        };
        if (!c.discordEvent(key)) {
            return;
        }
        String title = switch (what) {
            case "granted" -> "Выдан пропуск";
            case "revoked" -> "Пропуск отозван";
            default -> "Срок пропуска истёк";
        };
        int color = "granted".equals(what) ? GREEN : "revoked".equals(what) ? RED : GREY;
        JsonObject e = embed(title, color, owner, ownerName);
        field(e, "Гражданин", ownerName, true);
        field(e, "Территория", c.territoryRu(m.target()), true);
        if (actor != null) {
            field(e, "granted".equals(what) ? "Выдал" : "Отозвал", actor, true);
        }
        if ("granted".equals(what)) {
            field(e, "Срок", m.expiresAt() == null ? "бессрочно" : "до " + Dates.formatTime(m.expiresAt()), true);
        }
        if (reason != null && !reason.isBlank()) {
            field(e, "Причина", reason, false);
        }
        post(mayorWebhook(c, m.target()), e);
    }

    public void violation(UUID player, String playerName, String territoryId, boolean ban, int count,
                          long firstAt, long lastAt) {
        PluginConfig c = config.get();
        if (!c.discordEvent("violations")) {
            return;
        }
        JsonObject e = embed(ban ? "Нарушение запрета на въезд" : "Попытка проникновения", ORANGE, player, playerName);
        field(e, "Игрок", playerName, true);
        field(e, "Территория", c.territoryRu(territoryId), true);
        field(e, "Попыток", Integer.toString(count), true);
        field(e, "Период", Dates.formatTime(Instant.ofEpochMilli(firstAt)) + " — "
                + Dates.formatTime(Instant.ofEpochMilli(lastAt)), false);
        post(mayorWebhook(c, territoryId), e);
    }

    // ------------------------------------------------------------------ staff channel

    public void inspection(UUID owner, String ownerName, long number, String inspector) {
        PluginConfig c = config.get();
        if (!c.discordEvent("inspection")) {
            return;
        }
        JsonObject e = embed("Принудительная проверка паспорта", ORANGE, owner, ownerName);
        field(e, "Владелец", ownerName, true);
        field(e, "Номер", number > 0 ? PassportNumbers.format(number) : "—", true);
        field(e, "Проверил", inspector, true);
        post(c.webhookStaff, e);
    }

    // ------------------------------------------------------------------ helpers

    public static boolean isPublicMark(MarkType t) {
        return t == MarkType.BAN;
    }

    private static String mayorWebhook(PluginConfig c, String territoryId) {
        return c.territory(territoryId).map(PluginConfig.Territory::mayorWebhook).orElse("");
    }

    private JsonObject embed(String title, int color, UUID player, String name) {
        PluginConfig c = config.get();
        JsonObject e = new JsonObject();
        e.addProperty("title", title);
        e.addProperty("color", color);
        e.addProperty("timestamp", Instant.now().toString());
        if (player != null && c.discordHeadUrl != null && !c.discordHeadUrl.isBlank()) {
            JsonObject thumb = new JsonObject();
            thumb.addProperty("url", c.discordHeadUrl.replace("{uuid}", player.toString().replace("-", ""))
                    .replace("{name}", name == null ? "" : name));
            e.add("thumbnail", thumb);
        }
        JsonObject footer = new JsonObject();
        footer.addProperty("text", c.republicRu);
        e.add("footer", footer);
        e.add("fields", new JsonArray());
        return e;
    }

    private static void field(JsonObject embed, String name, String value, boolean inline) {
        JsonObject f = new JsonObject();
        f.addProperty("name", name);
        String v = value == null || value.isBlank() ? "—" : value;
        f.addProperty("value", v.length() > 1000 ? v.substring(0, 1000) + "…" : v);
        f.addProperty("inline", inline);
        embed.getAsJsonArray("fields").add(f);
    }

    private void post(String url, JsonObject embed) {
        if (url == null || url.isBlank()) {
            return;
        }
        PluginConfig c = config.get();
        JsonObject payload = new JsonObject();
        payload.addProperty("username", c.discordUsername);
        if (c.discordAvatar != null && !c.discordAvatar.isBlank()) {
            payload.addProperty("avatar_url", c.discordAvatar);
        }
        JsonArray embeds = new JsonArray();
        embeds.add(embed);
        payload.add("embeds", embeds);
        JsonObject mentions = new JsonObject();
        mentions.add("parse", new JsonArray());
        payload.add("allowed_mentions", mentions);
        sender.send(url, payload.toString());
    }
}
