package com.nikanenka.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SubscriptionRepository extends JpaRepository<Subscription, Long> {

    List<Subscription> findByChatIdOrderByIdAsc(Long chatId);

    List<Subscription> findByChatIdAndEnabledTrueOrderByIdAsc(Long chatId);

    List<Subscription> findByEnabledTrue();

    Optional<Subscription> findByIdAndChatId(Long id, Long chatId);

    long countByEnabledTrue();
}
