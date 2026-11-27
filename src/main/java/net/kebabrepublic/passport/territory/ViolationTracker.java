package net.kebabrepublic.passport.territory;

import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntSupplier;

/**
 * Groups repeated border and ban violations: one record per player, territory and type per
 * time window, carrying the number of attempts.
 */
public final class ViolationTracker {

    public enum Type { BORDER, BAN }

    /** A closed window ready to be logged and announced. */
    public record Group(UUID player, String playerName, String territoryId, Type type, int count,
                        long firstAt, long lastAt) {
    }

    private static final class Window {
        final UUID player;
        final String name;
        final String territory;
        final Type type;
        final long start;
        long last;
        int count;

        Window(UUID player, String name, String territory, Type type, long start) {
            this.player = player;
            this.name = name;
            this.territory = territory;
            this.type = type;
            this.start = start;
            this.last = start;
        }
    }

    private final Map<String, Window> open = new ConcurrentHashMap<>();
    private final IntSupplier windowSeconds;

    public ViolationTracker(IntSupplier windowSeconds) {
        this.windowSeconds = windowSeconds;
    }

    public void record(Player player, String territoryId, Type type) {
        long now = System.currentTimeMillis();
        String key = player.getUniqueId() + "|" + territoryId + "|" + type;
        Window w = open.computeIfAbsent(key, k -> new Window(player.getUniqueId(), player.getName(), territoryId, type, now));
        w.count++;
        w.last = now;
    }

    /** Removes and returns windows that are over (or all of them when {@code all}). */
    public List<Group> drain(boolean all) {
        long now = System.currentTimeMillis();
        long len = windowSeconds.getAsInt() * 1000L;
        List<Group> out = new ArrayList<>();
        Iterator<Map.Entry<String, Window>> it = open.entrySet().iterator();
        while (it.hasNext()) {
            Window w = it.next().getValue();
            if (all || now - w.start >= len) {
                it.remove();
                out.add(new Group(w.player, w.name, w.territory, w.type, w.count, w.start, w.last));
            }
        }
        return out;
    }
}
