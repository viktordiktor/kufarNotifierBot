package com.nikanenka.service;

import com.nikanenka.config.AppProperties;
import com.nikanenka.kufar.KufarAd;
import com.nikanenka.kufar.KufarApiClient;
import com.nikanenka.kufar.SearchCriteria;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class ComparablePriceServiceTest {

    /** Подменяет сеть: всегда отдаёт заранее заданную выдачу. */
    private static class FakeApi extends KufarApiClient {
        private final List<KufarAd> response;
        int calls;

        FakeApi(List<KufarAd> response) {
            super(null, null);
            this.response = response;
        }

        @Override
        public List<KufarAd> search(SearchCriteria criteria) {
            calls++;
            return response;
        }
    }

    private KufarAd ad(long id, String title, Long priceByn) {
        return new KufarAd(id, title, "", priceByn, null, "BYR", 19020, "Мужская обувь",
                "Минск", "Минск", Instant.now(), "https://www.kufar.by/item/" + id,
                List.of(), "Иван", false, Map.of());
    }

    private ComparablePriceService service(FakeApi api, int minSamples) {
        AppProperties properties = new AppProperties();
        properties.getAnalysis().setComparableMinSamples(minSamples);
        return new ComparablePriceService(api, properties);
    }

    @Test
    void computesMedianOnlyOverSameModel() {
        // «такие же» — Nike Air Force по 190/200/210; Puma RS-X в расчёт не попадает
        FakeApi api = new FakeApi(List.of(
                ad(1, "Кроссовки Nike Air Force 1 Low", 19000L),
                ad(2, "Nike Air Force 1 белые", 20000L),
                ad(3, "Кроссовки Nike Air Force 1 42", 21000L),
                ad(4, "Кроссовки Puma RS-X", 6000L),
                ad(5, "Puma RS-X чёрные", 7000L)));

        Optional<ComparablePriceService.ComparablePrice> price =
                service(api, 3).estimate(ad(99, "Кроссовки Nike Air Force 1", 15000L), 19020, null);

        assertThat(price).isPresent();
        // медиана 200 BYN, а не «средняя температура по больнице» (было бы ~140)
        assertThat(price.get().medianByn()).isEqualTo(20000L);
        assertThat(price.get().sampleSize()).isEqualTo(3);
        assertThat(price.get().query()).isEqualTo("nike air force");
    }

    @Test
    void ignoresTooSmallSamples() {
        FakeApi api = new FakeApi(List.of(
                ad(1, "Кроссовки Nike Air Force 1", 19000L),
                ad(2, "Nike Air Force 1", 20000L)));

        assertThat(service(api, 5).estimate(ad(99, "Nike Air Force", 15000L), 19020, null)).isEmpty();
    }

    @Test
    void cachesResultPerModel() {
        FakeApi api = new FakeApi(List.of(
                ad(1, "Nike Air Force 1", 19000L),
                ad(2, "Nike Air Force 1 Low", 20000L),
                ad(3, "Nike Air Force 1 High", 21000L)));
        ComparablePriceService service = service(api, 3);

        service.estimate(ad(10, "Nike Air Force 1", 15000L), 19020, null);
        int afterFirst = api.calls;
        service.estimate(ad(11, "Nike Air Force 1", 16000L), 19020, null);

        assertThat(api.calls).as("второй раз берём из кэша").isEqualTo(afterFirst);
    }

    @Test
    void extractsModelTokensFromTitle() {
        assertThat(ComparablePriceService.modelTokens(
                "Кроссовки Nike Air Force 1 размер 42 оригинал"))
                .containsExactly("nike", "air", "force");
        assertThat(ComparablePriceService.modelTokens("Кроссовки новые"))
                .isEmpty();
        assertThat(ComparablePriceService.modelTokens("Toyota Corolla 2026"))
                .containsExactly("toyota", "corolla");
    }

    @Test
    void matchesTokensCaseAndPunctuationInsensitive() {
        assertThat(ComparablePriceService.hasAllTokens(
                "КРОССОВКИ NIKE, AIR-FORCE!", List.of("nike", "air", "force"))).isTrue();
        assertThat(ComparablePriceService.hasAllTokens(
                "Кроссовки Nike Air Max", List.of("nike", "air", "force"))).isFalse();
    }
}
