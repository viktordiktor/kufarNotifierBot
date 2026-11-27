package com.nikanenka.service;

import com.nikanenka.antidetect.KufarBlockedEvent;
import com.nikanenka.telegram.TelegramClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

/**
 * Сообщает владельцу, что kufar начал притормаживать запросы.
 */
@Service
public class AlertService {

    private static final Logger log = LoggerFactory.getLogger(AlertService.class);

    private final TelegramClient telegram;

    public AlertService(TelegramClient telegram) {
        this.telegram = telegram;
    }

    @EventListener
    public void onBlocked(KufarBlockedEvent event) {
        log.warn("Алерт о блокировке: {} ({})", event.reason(), event.statusCode());
        telegram.sendToAdmin("⚠️ <b>kufar притормозил запросы</b>\n"
                + "Причина: " + AdFormatter.escape(event.reason()) + "\n"
                + "Страйк: " + event.strikes() + "\n"
                + "Пауза: " + (event.cooldownSeconds() / 60) + " мин\n"
                + "<i>Бот не будет долбить сайт и вернётся к работе сам.</i>");
    }
}
