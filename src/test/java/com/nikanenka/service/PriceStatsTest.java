package com.nikanenka.service;

import com.nikanenka.domain.Subscription;
import com.nikanenka.kufar.KufarAd;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PriceStatsTest {

    private KufarAd ad(long id, Long priceByn) {
        return new KufarAd(id, "Объявление " + id, "", priceByn, null, "BYR", 17010, "Телефоны",
                "Минск", "Минск", Instant.now(), "https://www.kufar.by/item/" + id,
                List.of(), "Иван", false, Map.of());
    }

    @Test
    void computesMedianForOddSample() {
        List<KufarAd> ads = List.of(ad(1, 10000L), ad(2, 30000L), ad(3, 20000L));

        assertThat(PriceStats.medianByn(ads, 3)).isEqualTo(20000L);
    }

    @Test
    void computesMedianForEvenSample() {
        List<KufarAd> ads = List.of(ad(1, 10000L), ad(2, 20000L), ad(3, 30000L), ad(4, 40000L));

        assertThat(PriceStats.medianByn(ads, 4)).isEqualTo(25000L);
    }

    @Test
    void ignoresAdsWithoutPriceAndSmallSamples() {
        List<KufarAd> ads = List.of(ad(1, null), ad(2, 0L), ad(3, 50000L), ad(4, 60000L));

        // 2 валидные цены меньше порога 20 — статистики не хватает
        assertThat(PriceStats.medianByn(ads, 20)).isNull();
        assertThat(PriceStats.medianByn(List.of(), 3)).isNull();
    }

    @Test
    void computesDiscountPercent() {
        assertThat(PriceStats.discountPercent(80000L, 100000L)).isEqualTo(20);
        assertThat(PriceStats.discountPercent(100000L, 100000L)).isZero();
        assertThat(PriceStats.discountPercent(120000L, 100000L)).isEqualTo(-20);
        assertThat(PriceStats.discountPercent(0L, 100000L)).isZero();
    }

    @Test
    void formatterMarksDealsBelowComparableMarket() {
        AdFormatter formatter = new AdFormatter();
        Subscription subscription = new Subscription();
        subscription.setName("тест");
        ComparablePriceService.ComparablePrice comparable =
                new ComparablePriceService.ComparablePrice(100000L, 12, "nike air force");

        String cheap = formatter.caption(ad(1, 80000L), subscription, comparable);
        assertThat(cheap).contains("ниже рынка").contains("20%").contains("по 12 похожим");

        String regular = formatter.caption(ad(2, 98000L), subscription, comparable);
        assertThat(regular).doesNotContain("ниже рынка");

        String unknown = formatter.caption(ad(3, 80000L), subscription, (ComparablePriceService.ComparablePrice) null);
        assertThat(unknown).doesNotContain("ниже рынка");
    }
}
