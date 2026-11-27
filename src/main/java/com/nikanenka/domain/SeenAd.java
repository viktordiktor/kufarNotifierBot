package com.nikanenka.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;

/**
 * Уже виденное объявление в рамках подписки — защита от повторных уведомлений.
 */
@Entity
@Table(name = "seen_ads",
        uniqueConstraints = @UniqueConstraint(name = "uk_seen_sub_ad", columnNames = {"subscription_id", "ad_id"}),
        indexes = @Index(name = "idx_seen_time", columnList = "seenAt"))
public class SeenAd {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "subscription_id", nullable = false)
    private Long subscriptionId;

    @Column(name = "ad_id", nullable = false)
    private long adId;

    @Column(nullable = false)
    private Instant seenAt = Instant.now();

    public SeenAd() {
    }

    public SeenAd(Long subscriptionId, long adId) {
        this.subscriptionId = subscriptionId;
        this.adId = adId;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getSubscriptionId() {
        return subscriptionId;
    }

    public void setSubscriptionId(Long subscriptionId) {
        this.subscriptionId = subscriptionId;
    }

    public long getAdId() {
        return adId;
    }

    public void setAdId(long adId) {
        this.adId = adId;
    }

    public Instant getSeenAt() {
        return seenAt;
    }

    public void setSeenAt(Instant seenAt) {
        this.seenAt = seenAt;
    }
}
