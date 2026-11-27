package com.nikanenka.service;

import com.nikanenka.config.AppProperties;
import com.nikanenka.domain.ChatStateRepository;
import com.nikanenka.domain.SeenAdRepository;
import com.nikanenka.domain.SubscriptionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Гигиена БД. Бот пишет данные постоянно, поэтому чистим то, что уже не нужно:
 *
 *  - отметки «уже видел» старше N дней (нужны только чтобы не спамить свежими объявлениями);
 *  - осиротевшие отметки от удалённых подписок (страховка от рассинхрона);
 *  - брошенные черновики мастеров подписки.
 *
 * Подписки не трогаем: это данные пользователя, они удаляются только по его команде.
 */
@Service
public class MaintenanceService {

    private static final Logger log = LoggerFactory.getLogger(MaintenanceService.class);

    private final SeenAdRepository seenRepository;
    private final ChatStateRepository chatStateRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final AppProperties properties;

    public MaintenanceService(SeenAdRepository seenRepository,
                              ChatStateRepository chatStateRepository,
                              SubscriptionRepository subscriptionRepository,
                              AppProperties properties) {
        this.seenRepository = seenRepository;
        this.chatStateRepository = chatStateRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.properties = properties;
    }

    /** Раз в сутки ночью. */
    @Scheduled(cron = "0 40 4 * * *")
    @Transactional
    public void cleanup() {
        Instant now = Instant.now();
        int seenDays = Math.max(1, properties.getStorage().getSeenRetentionDays());
        int chatDays = Math.max(1, properties.getStorage().getChatStateRetentionDays());

        int expiredSeen = seenRepository.deleteOlderThan(now.minus(seenDays, ChronoUnit.DAYS));
        int orphanSeen = seenRepository.deleteOrphans();
        int staleChats = chatStateRepository.deleteByUpdatedAtBefore(now.minus(chatDays, ChronoUnit.DAYS));

        long subscriptions = subscriptionRepository.count();
        if (expiredSeen + orphanSeen + staleChats > 0) {
            log.info("Очистка БД: просмотренные старше {} дн — {}, осиротевших — {}, черновиков — {}. Подписок: {}",
                    seenDays, expiredSeen, orphanSeen, staleChats, subscriptions);
        } else {
            log.debug("Очистка БД: нечего удалять (подписок {})", subscriptions);
        }
    }
}
