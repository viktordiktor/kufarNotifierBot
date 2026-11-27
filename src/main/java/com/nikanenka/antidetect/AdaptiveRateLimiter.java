package com.nikanenka.antidetect;

import com.nikanenka.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * Адаптивный ограничитель частоты.
 *
 * Смысл: бот никогда не «строчит» запросами. Между запросами — пауза + случайный
 * джиттер (ровные интервалы сами по себе являются признаком автоматизации).
 * При 403/429 включается общий кулдаун с экспоненциальным ростом: лучше
 * помолчать 10-40 минут, чем получить бан подсети на сутки.
 */
@Component
public class AdaptiveRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(AdaptiveRateLimiter.class);

    private final long minIntervalMs;
    private final long jitterMs;
    private final long baseCooldownSeconds;

    private long nextAllowedAt;
    private long cooldownUntil;
    private int strikes;

    public AdaptiveRateLimiter(AppProperties properties) {
        AppProperties.Antidetect cfg = properties.getAntidetect();
        this.minIntervalMs = Math.max(0, cfg.getMinRequestIntervalMs());
        this.jitterMs = Math.max(0, cfg.getJitterMs());
        this.baseCooldownSeconds = Math.max(1, cfg.getBaseCooldownSeconds());
    }

    /** Подождать, если нужно, и зарезервировать слот под следующий запрос. */
    public void acquire() throws InterruptedException {
        long wait;
        synchronized (this) {
            long now = System.currentTimeMillis();
            long effective = Math.max(nextAllowedAt, cooldownUntil);
            long jitter = jitterMs > 0 ? ThreadLocalRandom.current().nextLong(jitterMs + 1) : 0;
            nextAllowedAt = Math.max(now, effective) + minIntervalMs + jitter;
            wait = Math.max(0, effective - now);
        }
        if (wait > 0) {
            TimeUnit.MILLISECONDS.sleep(wait);
        }
    }

    /** Отметить блокировку: включаем кулдаун и увеличиваем «страйки». */
    public synchronized long penalize() {
        strikes = Math.min(strikes + 1, 6);
        long cooldown = baseCooldownSeconds * (1L << (strikes - 1));
        cooldownUntil = System.currentTimeMillis() + cooldown * 1000L;
        log.warn("Блокировка (страйк {}), пауза {} с", strikes, cooldown);
        return cooldown;
    }

    /** Успешный ответ снижает уровень тревоги. */
    public synchronized void reward() {
        if (strikes > 0) {
            strikes--;
        }
    }

    public synchronized boolean coolingDown() {
        return System.currentTimeMillis() < cooldownUntil;
    }

    public synchronized long cooldownRemainingSeconds() {
        return Math.max(0, (cooldownUntil - System.currentTimeMillis()) / 1000);
    }

    public synchronized int strikes() {
        return strikes;
    }
}
