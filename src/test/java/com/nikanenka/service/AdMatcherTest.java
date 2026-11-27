package com.nikanenka.service;

import com.nikanenka.domain.Subscription;
import com.nikanenka.kufar.KufarAd;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AdMatcherTest {

    private final AdMatcher matcher = new AdMatcher();

    private KufarAd ad(String title, String description, Long priceByn) {
        return new KufarAd(1L, title, description, priceByn, null, "BYR", 17010, "Мобильные телефоны",
                "Минск", "Минск", Instant.now(), "https://www.kufar.by/item/1", List.of(), "Иван", false);
    }

    private Subscription subscription(String include, String exclude, Long min, Long max) {
        Subscription s = new Subscription();
        s.setIncludeWords(include);
        s.setExcludeWords(exclude);
        s.setPriceMin(min);
        s.setPriceMax(max);
        return s;
    }

    @Test
    void requiresAllIncludeWords() {
        Subscription s = subscription("iphone, 13", null, null, null);

        assertThat(matcher.matches(s, ad("iPhone 13 Pro", "Отличное состояние", 200000L))).isTrue();
        assertThat(matcher.matches(s, ad("iPhone 14 Pro", "Отличное состояние", 200000L))).isFalse();
    }

    @Test
    void rejectsExcludedWords() {
        Subscription s = subscription("iphone", "битый, ремонт", null, null);

        assertThat(matcher.matches(s, ad("iPhone 13", "Как новый", 200000L))).isTrue();
        assertThat(matcher.matches(s, ad("iPhone 13", "Битый экран", 200000L))).isFalse();
    }

    @Test
    void filtersByPriceRangeInRubles() {
        Subscription s = subscription(null, null, 300L, 1000L);

        assertThat(matcher.matches(s, ad("Телефон", "", 50000L))).isTrue();       // 500 BYN — в диапазоне
        assertThat(matcher.matches(s, ad("Телефон", "", 25000L))).isFalse();      // 250 BYN — дешевле
        assertThat(matcher.matches(s, ad("Телефон", "", 150000L))).isFalse();     // 1500 BYN — дороже
    }

    @Test
    void rejectsAdsWithoutPriceWhenRangeIsSet() {
        Subscription s = subscription(null, null, 100L, 200L);

        assertThat(matcher.matches(s, ad("Телефон", "", null))).isFalse();
    }

    @Test
    void passesEverythingWithoutFilters() {
        Subscription s = subscription(null, null, null, null);

        assertThat(matcher.matches(s, ad("Что угодно", "", 1L))).isTrue();
    }
}
