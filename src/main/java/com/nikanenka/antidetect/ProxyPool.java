package com.nikanenka.antidetect;

import com.nikanenka.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Пул прокси с карантином «проштрафившихся».
 *
 * Бесплатные прокси живут недолго, поэтому:
 *  - любой прокси, отдавший ошибку/403, уходит в карантин;
 *  - при пустом пуле можно падать обратно на прямое соединение;
 *  - список задаётся конфигом, его легко обновлять без пересборки.
 *
 * Форматы записи в kufar.antidetect.proxy.list:
 *   http://host:port
 *   http://user:pass@host:port
 *   socks5://host:port
 *   host:port:user:pass
 */
@Component
public class ProxyPool {

    private static final Logger log = LoggerFactory.getLogger(ProxyPool.class);

    public record Entry(String label, java.net.Proxy proxy, String username, String password) {
    }

    private final List<Entry> entries = new ArrayList<>();
    private final Map<String, Long> quarantinedUntil = new ConcurrentHashMap<>();
    private final boolean enabled;
    private final boolean allowDirect;

    public ProxyPool(AppProperties properties) {
        AppProperties.Proxy cfg = properties.getAntidetect().getProxy();
        this.enabled = cfg.isEnabled();
        this.allowDirect = cfg.isAllowDirect();
        if (enabled) {
            for (String raw : cfg.getList()) {
                parse(raw).ifPresent(entries::add);
            }
            log.info("Пул прокси: {} записей", entries.size());
        }
    }

    private Optional<Entry> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String value = raw.trim();
        try {
            if (value.contains("://")) {
                URI uri = URI.create(value);
                String scheme = uri.getScheme().toLowerCase();
                int port = uri.getPort() > 0 ? uri.getPort() : 8080;
                String host = uri.getHost();
                if (host == null) {
                    return Optional.empty();
                }
                java.net.Proxy.Type type = scheme.startsWith("socks")
                        ? java.net.Proxy.Type.SOCKS
                        : java.net.Proxy.Type.HTTP;
                String userInfo = uri.getUserInfo();
                String user = null;
                String pass = null;
                if (userInfo != null && userInfo.contains(":")) {
                    String[] parts = userInfo.split(":", 2);
                    user = parts[0];
                    pass = parts[1];
                }
                java.net.Proxy proxy = new java.net.Proxy(type, new InetSocketAddress(host, port));
                return Optional.of(new Entry(scheme + "://" + host + ":" + port, proxy, user, pass));
            }
            String[] parts = value.split(":");
            if (parts.length >= 2) {
                int port = Integer.parseInt(parts[1].trim());
                String user = parts.length >= 4 ? parts[2].trim() : null;
                String pass = parts.length >= 4 ? parts[3].trim() : null;
                java.net.Proxy proxy = new java.net.Proxy(
                        java.net.Proxy.Type.HTTP,
                        new InetSocketAddress(parts[0].trim(), port));
                return Optional.of(new Entry(parts[0].trim() + ":" + port, proxy, user, pass));
            }
        } catch (RuntimeException e) {
            log.warn("Не удалось разобрать прокси '{}': {}", raw, e.getMessage());
        }
        return Optional.empty();
    }

    /** Живой прокси или пусто (тогда — прямое соединение, если разрешено). */
    public Optional<Entry> pick() {
        if (!enabled || entries.isEmpty()) {
            return Optional.empty();
        }
        long now = System.currentTimeMillis();
        List<Entry> alive = entries.stream()
                .filter(e -> quarantinedUntil.getOrDefault(e.label(), 0L) <= now)
                .toList();
        if (alive.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(alive.get(ThreadLocalRandom.current().nextInt(alive.size())));
    }

    public void penalize(Entry entry, Duration duration) {
        if (entry == null) {
            return;
        }
        quarantinedUntil.put(entry.label(), System.currentTimeMillis() + duration.toMillis());
        log.warn("Прокси {} в карантине на {} мин", entry.label(), duration.toMinutes());
    }

    /** Прямое соединение разрешено, если прокси выключены или пул пуст и это разрешено конфигом. */
    public boolean directAllowed() {
        return !enabled || entries.isEmpty() || allowDirect;
    }

    public int size() {
        return entries.size();
    }

    public int aliveCount() {
        long now = System.currentTimeMillis();
        return (int) entries.stream().filter(e -> quarantinedUntil.getOrDefault(e.label(), 0L) <= now).count();
    }
}
