package com.nikanenka.antidetect;

import com.nikanenka.config.AppProperties;
import okhttp3.Credentials;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Единая точка выхода в kufar.
 *
 * Анти-детект здесь — это не «одна хакерская кнопка», а набор согласованных мер,
 * которые в сумме делают трафик похожим на обычного пользователя из браузера:
 *
 *  1. JSON-API вместо HTML-страниц — там нет JS-челленджей и рендеринга.
 *  2. TLS/HTTP-2 через BoringSSL (OkHttp) — отпечаток TLS/ALPN ближе к Chrome,
 *     чем у стандартного JDK-клиента.
 *  3. Полный и внутренне согласованный набор заголовков (UA + Client Hints + язык).
 *  4. Постоянная сессия: cookie переживают рестарт, профиль липкий на N запросов.
 *  5. Человеческий темп: пауза + джиттер, экспоненциальный откат при 403/429.
 *  6. Ротация прокси с карантином проблемных.
 *
 * Ключевой момент: при блокировке клиент НЕ долбит дальше, а замолкает.
 * Именно агрессивные повторы и приводят к бану подсети.
 */
@Component
public class KufarHttpClient {

    private static final Logger log = LoggerFactory.getLogger(KufarHttpClient.class);

    private final AppProperties properties;
    private final ProfileRotator rotator;
    private final CookieJarStore cookieJar;
    private final ProxyPool proxyPool;
    private final AdaptiveRateLimiter rateLimiter;
    private final ApplicationEventPublisher events;

    private final OkHttpClient baseClient;
    private final Map<String, OkHttpClient> proxyClients = new ConcurrentHashMap<>();

    private final AtomicLong requestCount = new AtomicLong();
    private final AtomicLong blockCount = new AtomicLong();
    private final AtomicLong failureCount = new AtomicLong();
    private volatile String lastError = "";

    public KufarHttpClient(AppProperties properties,
                           ProfileRotator rotator,
                           CookieJarStore cookieJar,
                           ProxyPool proxyPool,
                           AdaptiveRateLimiter rateLimiter,
                           ApplicationEventPublisher events) {
        this.properties = properties;
        this.rotator = rotator;
        this.cookieJar = cookieJar;
        this.proxyPool = proxyPool;
        this.rateLimiter = rateLimiter;
        this.events = events;

        OkHttpClient.Builder builder = new OkHttpClient.Builder()
                .connectTimeout(Duration.ofSeconds(10))
                .readTimeout(Duration.ofSeconds(20))
                .writeTimeout(Duration.ofSeconds(20))
                .callTimeout(Duration.ofSeconds(35))
                .cookieJar(cookieJar)
                .followRedirects(true)
                .followSslRedirects(true)
                .retryOnConnectionFailure(true);

        builder.protocols(properties.getAntidetect().isHttp2()
                ? List.of(Protocol.HTTP_2, Protocol.HTTP_1_1)
                : List.of(Protocol.HTTP_1_1));

        this.baseClient = builder.build();
    }

    /**
     * GET произвольной страницы (нужно только для диагностики по ссылке на объявление).
     * Идёт тем же анти-детект-путём, что и API, но с заголовками документа.
     */
    public Optional<String> getHtml(String url, String referer) {
        return execute(url, referer, false);
    }

    /**
     * GET-запрос с ожиданием JSON. Возвращает тело или empty, если kufar так и не отдал данные.
     */
    public Optional<String> getJson(String url, String referer) {
        return execute(url, referer, true);
    }

    private Optional<String> execute(String url, String referer, boolean expectJson) {
        if (rateLimiter.coolingDown()) {
            log.debug("Кулдаун активен, запрос пропущен");
            return Optional.empty();
        }
        int maxAttempts = Math.max(1, properties.getAntidetect().getMaxRetries()) + 1;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                rateLimiter.acquire();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return Optional.empty();
            }

            ProxyPool.Entry proxy = proxyPool.pick().orElse(null);
            if (proxy == null && proxyPool.size() > 0 && !proxyPool.directAllowed()) {
                lastError = "нет живых прокси";
                log.warn("Все прокси в карантине, прямой выход запрещён конфигом");
                return Optional.empty();
            }

            OkHttpClient client = clientFor(proxy);
            BrowserProfile profile = rotator.current();
            Request.Builder requestBuilder = new Request.Builder().url(url).get();
            if (properties.getAntidetect().isEnabled()) {
                HeaderFactory.forApi(profile, referer).forEach(requestBuilder::header);
            } else {
                // Режим отладки: минимальные заголовки, чтобы видеть «голый» ответ kufar.
                requestBuilder.header("accept", "application/json");
                requestBuilder.header("user-agent", profile.userAgent());
            }

            try (Response response = client.newCall(requestBuilder.build()).execute()) {
                requestCount.incrementAndGet();
                int code = response.code();
                String body = response.body() != null ? response.body().string() : "";

                if (code == 200) {
                    if (!expectJson || looksLikeJson(body)) {
                        rateLimiter.reward();
                        return Optional.of(body);
                    }
                    handleBlocked("HTML-заглушка вместо JSON", 200, proxy);
                    continue;
                }
                if (code == 403 || code == 401 || code == 429 || code == 503) {
                    handleBlocked("HTTP " + code, code, proxy);
                    continue;
                }
                if (code >= 500) {
                    lastError = "HTTP " + code;
                    sleepBackoff(attempt);
                    continue;
                }
                if (code == 404) {
                    lastError = "HTTP 404";
                    return Optional.empty();
                }
                lastError = "HTTP " + code;
                sleepBackoff(attempt);
            } catch (IOException e) {
                failureCount.incrementAndGet();
                lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
                log.warn("Сетевая ошибка (попытка {}/{}): {}", attempt, maxAttempts, lastError);
                if (proxy != null) {
                    proxyPool.penalize(proxy, Duration.ofMinutes(10));
                }
                rotator.forceRotate();
                sleepBackoff(attempt);
            }
        }
        return Optional.empty();
    }

    private void handleBlocked(String reason, int code, ProxyPool.Entry proxy) {
        blockCount.incrementAndGet();
        long cooldown = rateLimiter.penalize();
        rotator.forceRotate();
        if (proxy != null) {
            proxyPool.penalize(proxy, Duration.ofMinutes(30));
        }
        lastError = reason;
        int strikes = rateLimiter.strikes();
        log.warn("Похоже на анти-бот: {} (страйк {}), пауза {} с", reason, strikes, cooldown);
        // Не спамим владельца: сообщаем о первом страйке и далее каждый третий.
        if (strikes == 1 || strikes % 3 == 0) {
            events.publishEvent(new KufarBlockedEvent(reason, code, strikes, cooldown));
        }
    }

    private boolean looksLikeJson(String body) {
        if (body == null || body.isBlank()) {
            return false;
        }
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (Character.isWhitespace(c)) {
                continue;
            }
            return c == '{' || c == '[';
        }
        return false;
    }

    private void sleepBackoff(int attempt) {
        long base = Math.min(30_000L, 1_000L * (1L << Math.min(attempt, 5)));
        long sleep = base + ThreadLocalRandom.current().nextLong(750);
        try {
            TimeUnit.MILLISECONDS.sleep(sleep);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private OkHttpClient clientFor(ProxyPool.Entry entry) {
        if (entry == null) {
            return baseClient;
        }
        return proxyClients.computeIfAbsent(entry.label(), label -> {
            OkHttpClient.Builder builder = baseClient.newBuilder().proxy(entry.proxy());
            if (entry.username() != null && !entry.username().isBlank()) {
                builder.proxyAuthenticator((route, response) -> {
                    String credential = Credentials.basic(entry.username(),
                            entry.password() == null ? "" : entry.password());
                    return response.request().newBuilder()
                            .header("Proxy-Authorization", credential)
                            .build();
                });
            }
            return builder.build();
        });
    }

    /**
     * Прогрев сессии: обычный заход на сайт, как это делает человек перед поиском.
     * Ошибки игнорируются — прогрев не должен ломать основной сценарий.
     */
    public void warmup() {
        if (!properties.getAntidetect().isWarmupEnabled()) {
            return;
        }
        try {
            rateLimiter.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        BrowserProfile profile = rotator.current();
        Request.Builder requestBuilder = new Request.Builder().url(HeaderFactory.KUFAR_ORIGIN + "/").get();
        HeaderFactory.forDocument(profile).forEach(requestBuilder::header);
        try (Response response = baseClient.newCall(requestBuilder.build()).execute()) {
            log.info("Прогрев сессии: HTTP {}, cookies={}", response.code(), cookieJar.size());
        } catch (IOException e) {
            log.info("Прогрев не удался (не критично): {}", e.getMessage());
        }
    }

    /** Один прогрев на старте приложения (если включён в конфиге). */
    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        warmup();
    }

    public long requestCount() {
        return requestCount.get();
    }

    public long blockCount() {
        return blockCount.get();
    }

    public long failureCount() {
        return failureCount.get();
    }

    public String lastError() {
        return lastError;
    }

    public boolean coolingDown() {
        return rateLimiter.coolingDown();
    }

    public long cooldownRemainingSeconds() {
        return rateLimiter.cooldownRemainingSeconds();
    }
}
