package net.kebabrepublic.passport.discord;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Posts webhook payloads in order on a background thread, retrying transient failures and
 * honouring Discord rate limits (HTTP 429 with retry_after). Nothing here touches the server
 * thread. On shutdown the queue is flushed with a time limit.
 */
public final class WebhookSender {

    private static final int MAX_ATTEMPTS = 6;
    private static final int MAX_QUEUE = 500;

    private record Job(String url, String json, int attempt) {
    }

    private final Logger log;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private final ScheduledThreadPoolExecutor worker = new ScheduledThreadPoolExecutor(1, r -> {
        Thread t = new Thread(r, "KebabPassport-Discord");
        t.setDaemon(true);
        return t;
    });
    private final Deque<Job> queue = new ArrayDeque<>();
    private boolean running;
    private volatile long pausedUntil;
    private volatile boolean closed;

    public WebhookSender(Logger log) {
        this.log = log;
        worker.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
    }

    public static boolean isWebhookUrl(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        try {
            URI u = URI.create(url.trim());
            String host = u.getHost();
            return "https".equals(u.getScheme()) && host != null
                    && (host.equals("discord.com") || host.equals("discordapp.com")
                    || host.endsWith(".discord.com") || host.equals("canary.discord.com") || host.equals("ptb.discord.com"))
                    && u.getPath().startsWith("/api/webhooks/");
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public void send(String url, String json) {
        if (closed || !isWebhookUrl(url)) {
            return;
        }
        synchronized (queue) {
            if (queue.size() >= MAX_QUEUE) {
                log.warning("Discord queue full; dropping a notification");
                return;
            }
            queue.addLast(new Job(url.trim(), json, 1));
            if (!running) {
                running = true;
                worker.execute(this::drain);
            }
        }
    }

    private void drain() {
        while (true) {
            Job job;
            synchronized (queue) {
                job = queue.pollFirst();
                if (job == null) {
                    running = false;
                    return;
                }
            }
            long wait = pausedUntil - System.currentTimeMillis();
            if (wait > 0) {
                synchronized (queue) {
                    queue.addFirst(job);
                }
                worker.schedule(this::drain, wait, TimeUnit.MILLISECONDS);
                return;
            }
            long retryIn = post(job);
            if (retryIn >= 0) {
                if (job.attempt() >= MAX_ATTEMPTS) {
                    log.warning("Giving up on a Discord notification after " + job.attempt() + " attempts");
                    continue;
                }
                synchronized (queue) {
                    queue.addFirst(new Job(job.url(), job.json(), job.attempt() + 1));
                }
                pausedUntil = System.currentTimeMillis() + retryIn;
                worker.schedule(this::drain, retryIn, TimeUnit.MILLISECONDS);
                return;
            }
        }
    }

    /** @return -1 when done (sent or permanently failed), otherwise milliseconds until a retry */
    private long post(Job job) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(job.url() + (job.url().contains("?") ? "&" : "?") + "wait=true"))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json")
                    .header("User-Agent", "KebabPassport (Minecraft plugin)")
                    .POST(HttpRequest.BodyPublishers.ofString(job.json(), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            int code = res.statusCode();
            if (code >= 200 && code < 300) {
                String remaining = res.headers().firstValue("X-RateLimit-Remaining").orElse(null);
                String reset = res.headers().firstValue("X-RateLimit-Reset-After").orElse(null);
                if ("0".equals(remaining) && reset != null) {
                    pausedUntil = System.currentTimeMillis() + (long) (Double.parseDouble(reset) * 1000) + 50;
                }
                return -1;
            }
            if (code == 429) {
                return retryAfterMillis(res) + 100;
            }
            if (code >= 500) {
                return backoff(job.attempt());
            }
            log.warning("Discord webhook rejected a message (HTTP " + code + "): " + truncate(res.body()));
            return -1;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return -1;
        } catch (Exception e) {
            log.log(Level.FINE, "Discord webhook request failed", e);
            return backoff(job.attempt());
        }
    }

    private static long retryAfterMillis(HttpResponse<String> res) {
        try {
            JsonObject o = JsonParser.parseString(res.body()).getAsJsonObject();
            if (o.has("retry_after")) {
                return (long) (o.get("retry_after").getAsDouble() * 1000);
            }
        } catch (Exception ignored) {
            // fall through to the header
        }
        return res.headers().firstValue("Retry-After")
                .map(v -> (long) (Double.parseDouble(v) * 1000)).orElse(2000L);
    }

    private static long backoff(int attempt) {
        return Math.min(60_000L, 1000L * (1L << Math.min(attempt, 6)));
    }

    private static String truncate(String s) {
        return s == null ? "" : s.length() > 200 ? s.substring(0, 200) + "…" : s;
    }

    /** Sends whatever is queued (single attempt each, ignoring backoff), then stops. */
    public void close(long timeoutMillis) {
        closed = true;
        long deadline = System.currentTimeMillis() + timeoutMillis;
        // Let an in-flight request finish; delayed retries are cancelled and handled below.
        worker.shutdown();
        try {
            worker.awaitTermination(Math.min(timeoutMillis, 3000), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        worker.shutdownNow();
        while (System.currentTimeMillis() < deadline) {
            Job job;
            synchronized (queue) {
                job = queue.pollFirst();
            }
            if (job == null) {
                break;
            }
            long wait = pausedUntil - System.currentTimeMillis();
            if (wait > 0 && System.currentTimeMillis() + wait < deadline) {
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            long retry = post(job);
            if (retry >= 0 && System.currentTimeMillis() + retry < deadline && job.attempt() < 3) {
                try {
                    Thread.sleep(retry);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
                synchronized (queue) {
                    queue.addFirst(new Job(job.url(), job.json(), job.attempt() + 1));
                }
            }
        }
        int left;
        synchronized (queue) {
            left = queue.size();
            queue.clear();
        }
        if (left > 0) {
            log.warning(left + " Discord notification(s) could not be sent before shutdown");
        }
    }
}
