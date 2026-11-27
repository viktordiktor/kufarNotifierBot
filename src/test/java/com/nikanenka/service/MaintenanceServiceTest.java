package com.nikanenka.service;

import com.nikanenka.domain.ChatState;
import com.nikanenka.domain.ChatStateRepository;
import com.nikanenka.domain.SeenAd;
import com.nikanenka.domain.SeenAdRepository;
import com.nikanenka.domain.Subscription;
import com.nikanenka.domain.SubscriptionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Проверяет, что уборка в БД удаляет только просроченное и не задевает нужное.
 * Заодно валидирует нативный SQL удаления осиротевших отметок.
 */
@SpringBootTest
class MaintenanceServiceTest {

    @Autowired
    private MaintenanceService maintenanceService;

    @Autowired
    private SubscriptionRepository subscriptionRepository;

    @Autowired
    private SeenAdRepository seenAdRepository;

    @Autowired
    private ChatStateRepository chatStateRepository;

    @Test
    void removesOnlyStaleData() {
        Subscription subscription = new Subscription();
        subscription.setChatId(555L);
        subscription.setName("тестовая подписка");
        subscription.setCategoryId(17010);
        subscription = subscriptionRepository.save(subscription);
        Long subscriptionId = subscription.getId();

        SeenAd stale = new SeenAd(subscriptionId, 1L);
        stale.setSeenAt(Instant.now().minus(40, ChronoUnit.DAYS));
        SeenAd fresh = new SeenAd(subscriptionId, 2L);
        SeenAd orphan = new SeenAd(999_999L, 3L); // подписки с таким id нет
        seenAdRepository.saveAll(List.of(stale, fresh, orphan));

        ChatState abandoned = new ChatState();
        abandoned.setChatId(777L);
        abandoned.setStep("PRICE");
        abandoned.setUpdatedAt(Instant.now().minus(10, ChronoUnit.DAYS));
        ChatState active = new ChatState();
        active.setChatId(778L);
        active.setStep("IDLE");
        chatStateRepository.saveAll(List.of(abandoned, active));

        maintenanceService.cleanup();

        assertThat(seenAdRepository.existsBySubscriptionIdAndAdId(subscriptionId, 1L))
                .as("старая отметка удалена").isFalse();
        assertThat(seenAdRepository.existsBySubscriptionIdAndAdId(subscriptionId, 2L))
                .as("свежая отметка осталась").isTrue();
        assertThat(seenAdRepository.existsBySubscriptionIdAndAdId(999_999L, 3L))
                .as("осиротевшая отметка удалена").isFalse();
        assertThat(chatStateRepository.existsById(777L)).as("брошенный черновик удалён").isFalse();
        assertThat(chatStateRepository.existsById(778L)).as("актуальный черновик остался").isTrue();
        assertThat(subscriptionRepository.existsById(subscriptionId))
                .as("подписка не тронута").isTrue();
    }
}
