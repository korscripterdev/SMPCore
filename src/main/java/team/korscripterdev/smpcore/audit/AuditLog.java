package team.korscripterdev.smpcore.audit;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * Append-only log files under {@code logs/<category>/<date>.log}, written on a background thread.
 */
public final class AuditLog implements AutoCloseable {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private final Path root;
    private final Logger logger;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "SMPCore-AuditLog");
        thread.setDaemon(true);
        return thread;
    });
    private volatile Set<LogCategory> enabled = EnumSet.allOf(LogCategory.class);
    private volatile ZoneId zone = ZoneId.systemDefault();

    public AuditLog(Path root, Logger logger) {
        this.root = root;
        this.logger = logger;
    }

    public void configure(Set<LogCategory> enabled, ZoneId zone) {
        this.enabled = enabled.isEmpty() ? EnumSet.noneOf(LogCategory.class) : EnumSet.copyOf(enabled);
        this.zone = zone;
    }

    public void log(LogCategory category, String actor, String action, String details) {
        if (!enabled.contains(category)) {
            return;
        }
        Instant now = Instant.now();
        String line = TIME.format(now.atZone(zone)) + " | " + sanitize(actor) + " | " + sanitize(action)
                + (details == null || details.isEmpty() ? "" : " | " + sanitize(details)) + System.lineSeparator();
        LocalDate day = LocalDate.ofInstant(now, zone);
        try {
            writer.execute(() -> append(category, day, line));
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            append(category, day, line);
        }
    }

    private void append(LogCategory category, LocalDate day, String line) {
        Path file = root.resolve(category.directory()).resolve(day + ".log");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            logger.log(Level.WARNING, "Could not write " + file, e);
        }
    }

    /** Deletes log files older than the retention period. */
    public int prune(Duration retention) {
        if (retention.isZero() || !Files.isDirectory(root)) {
            return 0;
        }
        Instant cutoff = Instant.now().minus(retention);
        int removed = 0;
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".log")).toList()) {
                if (Files.getLastModifiedTime(file).toInstant().isBefore(cutoff)) {
                    Files.deleteIfExists(file);
                    removed++;
                }
            }
        } catch (IOException | UncheckedIOException e) {
            logger.log(Level.WARNING, "Could not prune logs", e);
        }
        return removed;
    }

    private static String sanitize(String text) {
        return text == null ? "-" : text.replace('\n', ' ').replace('\r', ' ');
    }

    @Override
    public void close() {
        writer.shutdown();
        try {
            if (!writer.awaitTermination(10, TimeUnit.SECONDS)) {
                writer.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
