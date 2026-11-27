package net.kebabrepublic.passport.photo;

import com.destroystokyo.paper.profile.PlayerProfile;
import net.kebabrepublic.passport.config.PluginConfig;
import net.kebabrepublic.passport.service.Sync;
import net.kebabrepublic.passport.storage.Database;
import net.kebabrepublic.passport.storage.Store;
import org.bukkit.entity.Player;
import org.bukkit.profile.PlayerTextures;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * Keeps every player's passport photo in sync with their current skin. On join the texture hash
 * from the profile is compared with the stored one; when it differs the texture is downloaded
 * (asynchronously, cached on disk by hash), rendered to a bust and saved.
 */
public final class SkinService {

    private static final int MAX_BYTES = 256 * 1024;

    private final Database db;
    private final Sync sync;
    private final Supplier<PluginConfig> config;
    private final Path dataFolder;
    private final Logger log;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private final ExecutorService io = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "KebabPassport-Skins");
        t.setDaemon(true);
        return t;
    });
    /** Rendered photos of players we have seen this session. */
    private final Map<UUID, int[][]> photos = new ConcurrentHashMap<>();
    private final Map<UUID, CompletableFuture<int[][]>> inFlight = new ConcurrentHashMap<>();

    public SkinService(Database db, Sync sync, Supplier<PluginConfig> config, Path dataFolder, Logger log) {
        this.db = db;
        this.sync = sync;
        this.config = config;
        this.dataFolder = dataFolder;
        this.log = log;
    }

    private Path cacheDir() {
        return dataFolder.resolve(config.get().photoCacheFolder);
    }

    /** Texture hash = last path segment of the textures.minecraft.net URL. */
    static String hashOf(URL url) {
        String path = url.getPath();
        String h = path.substring(path.lastIndexOf('/') + 1);
        return h.matches("[0-9a-fA-F]{16,128}") ? h.toLowerCase() : null;
    }

    /** Refreshes the player's photo if their skin changed. Safe to call from the server thread. */
    public void refresh(Player player) {
        UUID id = player.getUniqueId();
        PlayerProfile profile = player.getPlayerProfile();
        PlayerTextures textures = profile.getTextures();
        URL skin = textures.getSkin();
        boolean slimHint = textures.getSkinModel() == PlayerTextures.SkinModel.SLIM;
        if (skin == null) {
            photos.put(id, BustRenderer.placeholder());
            return;
        }
        String hash = hashOf(skin);
        if (hash == null || !allowedHost(skin)) {
            log.fine("Ignoring skin URL from unexpected host for " + player.getName());
            photos.put(id, BustRenderer.placeholder());
            return;
        }
        CompletableFuture<int[][]> f = db.submit(c -> Store.skin(c, id)).thenComposeAsync(row -> {
            if (row.isPresent() && row.get().textureHash().equals(hash)) {
                return CompletableFuture.completedFuture(row.get().pixels());
            }
            return render(skin, hash, slimHint).thenCompose(px -> db.submit(c -> {
                Store.saveSkin(c, id, new Store.SkinRow(hash, slimHint, px), Instant.now());
                return px;
            }));
        }, io);
        inFlight.put(id, f);
        f.whenComplete((px, err) -> {
            inFlight.remove(id, f);
            if (err != null) {
                log.log(Level.FINE, "Skin refresh failed for " + id, err);
                // Keep a stored older photo if there is one, otherwise the placeholder.
                db.submit(c -> Store.skin(c, id)).thenAccept(row ->
                        photos.put(id, row.map(Store.SkinRow::pixels).orElseGet(BustRenderer::placeholder)));
            } else {
                photos.put(id, px);
            }
        });
    }

    private boolean allowedHost(URL url) {
        String host = url.getHost();
        return host != null && config.get().photoHosts.stream().anyMatch(h -> h.equalsIgnoreCase(host));
    }

    private CompletableFuture<int[][]> render(URL skinUrl, String hash, boolean slimHint) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                BufferedImage img = load(skinUrl, hash);
                // The profile states the arm model; legacy 64x32 skins are always classic.
                return BustRenderer.render(img, slimHint && img.getHeight() == img.getWidth());
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }, io);
    }

    private BufferedImage load(URL skinUrl, String hash) throws IOException {
        Path dir = cacheDir();
        Files.createDirectories(dir);
        Path file = dir.resolve(hash + ".png");
        byte[] data;
        if (Files.isRegularFile(file)) {
            data = Files.readAllBytes(file);
            Files.setLastModifiedTime(file, FileTime.from(Instant.now()));
        } else {
            data = download(skinUrl);
            Path tmp = dir.resolve(hash + ".tmp");
            Files.write(tmp, data);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        }
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(data));
        if (img == null) {
            throw new IOException("Not a PNG");
        }
        return img;
    }

    private byte[] download(URL skinUrl) throws IOException {
        // Mojang profile URLs are often http://; the texture host serves the same file over https.
        URI uri = URI.create("https://" + skinUrl.getHost() + skinUrl.getPath());
        HttpRequest req = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(15))
                .header("User-Agent", "KebabPassport (Minecraft plugin)").GET().build();
        try {
            HttpResponse<byte[]> res = http.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (res.statusCode() != 200) {
                throw new IOException("HTTP " + res.statusCode());
            }
            if (res.body().length > MAX_BYTES) {
                throw new IOException("Skin too large");
            }
            return res.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted", e);
        }
    }

    /** The photo to draw: in memory, else from the database, else the placeholder. */
    public CompletableFuture<int[][]> photo(UUID player) {
        CompletableFuture<int[][]> pending = inFlight.get(player);
        if (pending != null) {
            return pending.exceptionally(t -> BustRenderer.placeholder());
        }
        int[][] px = photos.get(player);
        if (px != null) {
            return CompletableFuture.completedFuture(px);
        }
        return db.submit(c -> Store.skin(c, player))
                .thenApply(row -> row.map(Store.SkinRow::pixels).orElseGet(BustRenderer::placeholder))
                .exceptionally(t -> BustRenderer.placeholder());
    }

    public void forget(UUID player) {
        photos.remove(player);
    }

    /** Deletes cached textures older than the configured age (runs on the I/O pool). */
    public void pruneCache() {
        int days = config.get().photoCacheMaxAgeDays;
        if (days <= 0) {
            return;
        }
        io.execute(() -> {
            Path dir = cacheDir();
            if (!Files.isDirectory(dir)) {
                return;
            }
            Instant cutoff = Instant.now().minus(Duration.ofDays(days));
            try (Stream<Path> files = Files.list(dir)) {
                files.filter(p -> p.getFileName().toString().endsWith(".png")).forEach(p -> {
                    try {
                        if (Files.getLastModifiedTime(p).toInstant().isBefore(cutoff)) {
                            Files.deleteIfExists(p);
                        }
                    } catch (IOException ignored) {
                        // best effort
                    }
                });
            } catch (IOException e) {
                log.log(Level.FINE, "Skin cache prune failed", e);
            }
        });
    }

    public void close() {
        io.shutdownNow();
    }

    Optional<int[][]> cachedPhoto(UUID id) {
        return Optional.ofNullable(photos.get(id));
    }
}
