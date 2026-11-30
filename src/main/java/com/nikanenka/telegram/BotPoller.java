package com.nikanenka.telegram;

import tools.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Long polling Telegram: отдельный поток, чтобы приём обновлений не блокировал
 * планировщик опроса kufar.
 */
@Component
public class BotPoller {

    private static final Logger log = LoggerFactory.getLogger(BotPoller.class);

    private final TelegramClient telegram;
    private final BotHandler handler;
    private volatile boolean running = true;

    public BotPoller(TelegramClient telegram, BotHandler handler) {
        this.telegram = telegram;
        this.handler = handler;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!telegram.isConfigured()) {
            log.warn("TELEGRAM_BOT_TOKEN не задан — бот не запущен. Остальное приложение работает.");
            return;
        }
        telegram.setMyCommands();
        Thread thread = new Thread(this::loop, "telegram-poller");
        thread.setDaemon(true);
        thread.start();
        log.info("Telegram long polling запущен");
    }

    private void loop() {
        long nextOffset = 0;
        while (running) {
            try {
                List<JsonNode> updates = telegram.getUpdates(nextOffset, 50);
                for (JsonNode update : updates) {
                    long updateId = update.path("update_id").asLong();
                    nextOffset = Math.max(nextOffset, updateId + 1);
                    try {
                        handler.handle(update);
                    } catch (Exception e) {
                        log.warn("Ошибка обработки update {}: {}", updateId, e.getMessage());
                    }
                }
            } catch (Exception e) {
                log.warn("Сбой опроса Telegram: {}", e.getMessage());
                try {
                    TimeUnit.SECONDS.sleep(5);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }
}
