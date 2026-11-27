package com.nikanenka.antidetect;

import com.nikanenka.config.AppProperties;
import okhttp3.Cookie;
import okhttp3.CookieJar;
import okhttp3.HttpUrl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Постоянный cookie-jar: сессия kufar переживает рестарт приложения.
 * Живая сессия повышает «человечность» — бот возвращается с теми же куками,
 * а не как новый клиент с чистого листа.
 */
@Component
public class CookieJarStore implements CookieJar {

    private static final Logger log = LoggerFactory.getLogger(CookieJarStore.class);

    /** host, name, value, domain, path, expiresAt, secure, hostOnly, httpOnly */
    private static final String HEADER = "# host\tname\tvalue\tdomain\tpath\texpiresAt\tsecure\thostOnly\thttpOnly";

    private final Map<String, Map<String, Cookie>> byHost = new ConcurrentHashMap<>();
    private final Path file;

    public CookieJarStore(AppProperties properties) {
        this.file = Path.of(properties.getStorage().getDataDir(), "cookies.tsv");
        load();
    }

    @Override
    public void saveFromResponse(HttpUrl url, List<Cookie> cookies) {
        Map<String, Cookie> store = byHost.computeIfAbsent(url.host(), h -> new ConcurrentHashMap<>());
        for (Cookie cookie : cookies) {
            if (cookie.expiresAt() < System.currentTimeMillis()) {
                store.remove(key(cookie));
            } else {
                store.put(key(cookie), cookie);
            }
        }
    }

    @Override
    public List<Cookie> loadForRequest(HttpUrl url) {
        Map<String, Cookie> store = byHost.get(url.host());
        if (store == null || store.isEmpty()) {
            return List.of();
        }
        List<Cookie> alive = new ArrayList<>();
        for (Cookie cookie : store.values()) {
            if (cookie.expiresAt() >= System.currentTimeMillis() && cookie.matches(url)) {
                alive.add(cookie);
            }
        }
        return alive;
    }

    public int size() {
        return byHost.values().stream().mapToInt(Map::size).sum();
    }

    private String key(Cookie cookie) {
        return cookie.name() + "|" + cookie.path();
    }

    private void load() {
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] p = line.split("\t", -1);
                if (p.length < 9) {
                    continue;
                }
                try {
                    Cookie.Builder builder = new Cookie.Builder()
                            .name(p[1])
                            .value(p[2])
                            .path(p[4]);
                    if ("1".equals(p[7])) {
                        builder.hostOnlyDomain(p[3]);
                    } else {
                        builder.domain(p[3]);
                    }
                    long expires = Long.parseLong(p[5]);
                    if (expires != Long.MAX_VALUE) {
                        builder.expiresAt(expires);
                    }
                    if ("1".equals(p[6])) {
                        builder.secure();
                    }
                    if ("1".equals(p[8])) {
                        builder.httpOnly();
                    }
                    Cookie cookie = builder.build();
                    byHost.computeIfAbsent(p[0], h -> new ConcurrentHashMap<>()).put(key(cookie), cookie);
                } catch (IllegalArgumentException ignored) {
                    // битая строка — просто пропускаем
                }
            }
            log.info("Cookie-jar загружен: {} cookies", size());
        } catch (IOException e) {
            log.warn("Не удалось прочитать cookie-jar: {}", e.getMessage());
        }
    }

    /** Периодически сбрасываем куки на диск. */
    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 600_000, initialDelay = 120_000)
    public void scheduledPersist() {
        if (size() > 0) {
            persist();
        }
    }

    /** Сохранить куки на диск (вызывается по таймеру и при остановке). */
    public synchronized void persist() {
        List<String> lines = new ArrayList<>();
        lines.add(HEADER);
        byHost.forEach((host, cookies) -> cookies.values().forEach(c -> lines.add(String.join("\t",
                host,
                c.name(),
                c.value(),
                c.domain(),
                c.path(),
                String.valueOf(c.expiresAt()),
                c.secure() ? "1" : "0",
                c.hostOnly() ? "1" : "0",
                c.httpOnly() ? "1" : "0"))));
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("Не удалось сохранить cookie-jar: {}", e.getMessage());
        }
    }

    @PreDestroy
    public void shutdown() {
        persist();
    }
}
