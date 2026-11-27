package com.nikanenka.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface SeenAdRepository extends JpaRepository<SeenAd, Long> {

    boolean existsBySubscriptionIdAndAdId(Long subscriptionId, long adId);

    @Query("select s.adId from SeenAd s where s.subscriptionId = :subscriptionId and s.adId in :adIds")
    List<Long> findSeenAdIds(@Param("subscriptionId") Long subscriptionId,
                             @Param("adIds") Collection<Long> adIds);

    @Modifying
    @Transactional
    @Query("delete from SeenAd s where s.seenAt < :cutoff")
    int deleteOlderThan(@Param("cutoff") Instant cutoff);

    @Modifying
    @Transactional
    @Query("delete from SeenAd s where s.subscriptionId = :subscriptionId")
    int deleteBySubscription(@Param("subscriptionId") Long subscriptionId);

    /** Отметки, оставшиеся от уже удалённых подписок. */
    @Modifying
    @Transactional
    @Query(value = "delete from seen_ads where subscription_id not in (select id from subscriptions)",
            nativeQuery = true)
    int deleteOrphans();

    long countBySubscriptionId(Long subscriptionId);
}
