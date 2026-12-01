package com.nikanenka.service;

import com.nikanenka.domain.Subscription;
import com.nikanenka.kufar.FilterParams;
import com.nikanenka.kufar.KufarAd;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AdMatcherTest {

    private final AdMatcher matcher = new AdMatcher();

    private KufarAd ad(String title, String description, Long priceByn, Map<String, String> attributes) {
        return new KufarAd(1L, title, description, priceByn, null, "BYR", 17010, "Мобильные телефоны",
                "Минск", "Минск", Instant.now(), "https://www.kufar.by/item/1", List.of(), "Иван",
                false, attributes);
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
    void keepsMultiWordKeywordsTogether() {
        // запятая — разделитель, пробел внутри фразы значим
        assertThat(AdMatcher.tokenize("adidas, puma, new balance, nike"))
                .containsExactly("adidas", "puma", "new balance", "nike");
        // без этого «любое слово» срабатывало бы на любое объявление со словом "new"
        assertThat(AdMatcher.tokenize("new balance")).containsExactly("new balance");
    }

    @Test
    void phraseMatchesOnlyAsContiguousText() {
        Subscription s = subscription("new balance", null, null, null);

        assertThat(matcher.matches(s, ad("Кроссовки New Balance 574", "", 100L, Map.of()))).isTrue();
        // лишние пробелы не должны ломать совпадение
        assertThat(matcher.matches(s, ad("Кроссовки New  Balance 574", "", 100L, Map.of()))).isTrue();
        assertThat(matcher.matches(s, ad("Кроссовки Puma new", "", 100L, Map.of()))).isFalse();
    }

    @Test
    void respectsSearchScope() {
        Subscription titleOnly = subscription("nike", null, null, null);
        titleOnly.setSearchInDescription(false);

        assertThat(matcher.matches(titleOnly, ad("Кроссовки", "оригинал nike", 100L, Map.of()))).isFalse();
        assertThat(matcher.matches(titleOnly, ad("Кроссовки Nike", "", 100L, Map.of()))).isTrue();

        // по умолчанию и для старых подписок (поле null) ищем и в описании
        Subscription both = subscription("nike", null, null, null);
        assertThat(matcher.matches(both, ad("Кроссовки", "оригинал nike", 100L, Map.of()))).isTrue();
    }

    @Test
    void anyWordModeMatchesIfAtLeastOneWordPresent() {
        // по умолчанию достаточно любого слова
        Subscription s = subscription("nike, adidas", null, null, null);

        assertThat(matcher.matches(s, ad("Куртка Nike", "", 10000L, Map.of()))).isTrue();
        assertThat(matcher.matches(s, ad("Костюм Adidas", "", 10000L, Map.of()))).isTrue();
        assertThat(matcher.matches(s, ad("Куртка Puma", "", 10000L, Map.of()))).isFalse();
    }

    @Test
    void sendsQueryOnlyWhenItCannotBreakOrSemantics() {
        // «хотя бы одно слово»: фразу из нескольких слов в query не шлём — kufar ищет по AND
        assertThat(AdMatcher.queryFor(List.of("nike", "adidas"), false)).isNull();
        // одно слово безопасно в любом режиме
        assertThat(AdMatcher.queryFor(List.of("nike"), false)).isEqualTo("nike");
        // «все слова»: query помогает сузить выборку
        assertThat(AdMatcher.queryFor(List.of("nike", "adidas"), true)).isEqualTo("nike adidas");
        assertThat(AdMatcher.queryFor(List.of(), true)).isNull();
    }

    @Test
    void allWordsModeRequiresEveryWord() {
        Subscription s = subscription("nike, adidas", null, null, null);
        s.setMatchMode("ALL");

        assertThat(matcher.matches(s, ad("Костюм Adidas Nike", "", 10000L, Map.of()))).isTrue();
        assertThat(matcher.matches(s, ad("Куртка Nike", "", 10000L, Map.of()))).isFalse();
    }

    @Test
    void rejectsExcludedWords() {
        Subscription s = subscription("iphone", "битый, ремонт", null, null);

        assertThat(matcher.matches(s, ad("iPhone 13", "Как новый", 200000L, Map.of()))).isTrue();
        assertThat(matcher.matches(s, ad("iPhone 13", "Битый экран", 200000L, Map.of()))).isFalse();
    }

    @Test
    void filtersByPriceRangeInRubles() {
        Subscription s = subscription(null, null, 300L, 1000L);

        assertThat(matcher.matches(s, ad("Телефон", "", 50000L, Map.of()))).isTrue();   // 500 BYN
        assertThat(matcher.matches(s, ad("Телефон", "", 25000L, Map.of()))).isFalse();  // 250 BYN
        assertThat(matcher.matches(s, ad("Телефон", "", 150000L, Map.of()))).isFalse(); // 1500 BYN
    }

    @Test
    void doesNotRejectAdsWithoutBynPriceLocally() {
        Subscription s = subscription(null, null, 100L, 200L);

        // Цену фильтрует kufar своим prc. Если в объявлении нет цены в BYN
        // (например, указана только в USD), локально мы его не отбрасываем —
        // иначе терялись бы валидные объявления.
        assertThat(matcher.matches(s, ad("Телефон", "", null, Map.of()))).isTrue();
    }

    @Test
    void passesEverythingWithoutFilters() {
        Subscription s = subscription(null, null, null, null);

        assertThat(matcher.matches(s, ad("Что угодно", "", 1L, Map.of()))).isTrue();
    }

    @Test
    void matchesAnySelectedSize() {
        Subscription s = subscription(null, null, null, null);
        Map<String, List<String>> filters = new LinkedHashMap<>();
        filters.put("wss", List.of("6", "7")); // 38 и 39
        s.setFilters(FilterParams.encode(filters));

        assertThat(matcher.matches(s, ad("Кроссовки", "", 10000L,
                Map.of("women_shoes_size", "38; 38,5")))).isTrue();
        assertThat(matcher.matches(s, ad("Кроссовки", "", 10000L,
                Map.of("women_shoes_size", "41")))).isFalse();
        // параметра нет в объявлении — не отбрасываем, сервер уже отфильтровал
        assertThat(matcher.matches(s, ad("Кроссовки", "", 10000L, Map.of()))).isTrue();
    }

    @Test
    void matchesHalfSizesWithCommaInside() {
        // "41,5" содержит запятую — список размеров не должен из-за этого разваливаться
        Subscription s = subscription(null, null, null, null);
        Map<String, List<String>> filters = new LinkedHashMap<>();
        filters.put("mss", List.of("21", "22")); // 41,5 и 42,5
        s.setFilters(FilterParams.encode(filters));

        assertThat(matcher.matches(s, ad("Кроссовки", "", 10000L,
                Map.of("men_shoes_size", "41,5; 42,5")))).isTrue();
        assertThat(matcher.matches(s, ad("Кроссовки", "", 10000L,
                Map.of("men_shoes_size", "42,5; 43")))).isTrue();
        assertThat(matcher.matches(s, ad("Кроссовки", "", 10000L,
                Map.of("men_shoes_size", "41; 42")))).isFalse();
    }

    @Test
    void explainsWhySizeDoesNotFit() {
        // реальный случай: adidas 43/43,5 при выбранных 41,5 / 42 / 42,5
        Subscription s = subscription("adidas", null, null, 250L);
        Map<String, List<String>> filters = new LinkedHashMap<>();
        filters.put("mss", List.of("21", "6", "22"));
        s.setFilters(FilterParams.encode(filters));

        KufarAd ad = ad("Кроссовки Adidas XLG Metawave", "", 14000L,
                Map.of("men_shoes_size", "43; 43,5"));

        assertThat(matcher.matches(s, ad)).isFalse();
        assertThat(matcher.explain(s, ad))
                .hasSize(1)
                .first().asString()
                .contains("43")
                .contains("не из выбранных")
                .contains("41,5");
    }

    @Test
    void explainsNothingForMatchingAd() {
        Subscription s = subscription("adidas", null, null, 250L);
        Map<String, List<String>> filters = new LinkedHashMap<>();
        filters.put("mss", List.of("21", "6", "22"));
        s.setFilters(FilterParams.encode(filters));

        KufarAd ad = ad("Кроссовки Adidas XLG", "", 14000L, Map.of("men_shoes_size", "42; 42,5"));

        assertThat(matcher.explain(s, ad)).isEmpty();
    }

    @Test
    void doesNotRejectConditionOrSellerLocally() {
        Subscription s = subscription(null, null, null, null);
        Map<String, List<String>> filters = new LinkedHashMap<>();
        filters.put("cnd", List.of("2")); // Новое
        filters.put("cmp", List.of("0")); // Частные
        s.setFilters(FilterParams.encode(filters));

        // У авто подпись "Новый", у одежды "Новое" — локальная сверка по подписи
        // ложно отсекла бы валидное объявление, поэтому эти коды проверяет только kufar.
        assertThat(matcher.matches(s, ad("Авто", "", 100000L, Map.of("condition", "Новый")))).isTrue();
        assertThat(matcher.matches(s, ad("Телефон", "", 100000L, Map.of("condition", "Б/у")))).isTrue();
    }

    @Test
    void filtersByYearRange() {
        Subscription s = subscription(null, null, null, null);
        s.setYearFrom(2015);
        s.setYearTo(2020);

        assertThat(matcher.matches(s, ad("Авто", "", 100000L, Map.of("regdate", "2017")))).isTrue();
        assertThat(matcher.matches(s, ad("Авто", "", 100000L, Map.of("regdate", "2010")))).isFalse();
        assertThat(matcher.matches(s, ad("Авто", "", 100000L, Map.of("regdate", "2022")))).isFalse();
    }

    @Test
    void filtersByMaxMileage() {
        Subscription s = subscription(null, null, null, null);
        s.setMileageMax(150_000L);

        assertThat(matcher.matches(s, ad("Авто", "", 100000L, Map.of("mileage", "120000")))).isTrue();
        assertThat(matcher.matches(s, ad("Авто", "", 100000L, Map.of("mileage", "200000")))).isFalse();
    }
}
