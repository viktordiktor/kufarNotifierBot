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
            String query = criteria.query();
            if (query == null || query.isBlank()) {
                return response;
            }
            // как kufar: все слова запроса должны присутствовать
            String[] words = query.toLowerCase().split(" ");
            return response.stream().filter(ad -> {
                String title = ad.title().toLowerCase();
                for (String word : words) {
                    if (!title.contains(word)) {
                        return false;
                    }
                }
                return true;
            }).toList();
        }
    }

    /** Телефон с теми же id и кодами параметров, что отдаёт kufar. */
    private KufarAd phoneAd(long id, String title, Long priceByn, String model, String memory,
                            String modelId, String memoryId) {
        return new KufarAd(id, title, "", priceByn, null, "BYR", 17010, "Мобильные телефоны",
                "Минск", "Минск", Instant.now(), "https://www.kufar.by/item/" + id,
                List.of(), "Иван", false,
                Map.of("phones_model", model, "phablet_phones_memory", memory, "phones_brand", "Apple"),
                Map.of("phones_model", modelId, "phablet_phones_memory", memoryId, "phones_brand", "12"),
                Map.of("phones_model", "phm", "phablet_phones_memory", "ppm", "phones_brand", "pb"));
    }

    private KufarAd adWithYear(long id, String title, Long priceByn, String year) {
        return new KufarAd(id, title, "", priceByn, null, "BYR", 2010, "Легковые авто",
                "Минск", "Минск", Instant.now(), "https://www.kufar.by/item/" + id,
                List.of(), "Иван", false, Map.of("regdate", year));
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
    void comparesPhonesByModelAndMemory() {
        // та же ситуация, что в баге: iPhone 12 Pro Max 256 не должен сравниваться
        // ни с 128 ГБ, ни с обычным 12 Pro, ни с другими моделями
        FakeApi api = new FakeApi(List.of(
                phoneAd(1, "iPhone 12 Pro Max 256", 250000L, "iPhone 12 Pro Max", "256 ГБ", "3750", "25"),
                phoneAd(2, "Айфон 12 про макс 256 гб", 240000L, "iPhone 12 Pro Max", "256 ГБ", "3750", "25"),
                phoneAd(3, "iPhone 12 Pro Max 256GB", 260000L, "iPhone 12 Pro Max", "256 ГБ", "3750", "25"),
                phoneAd(4, "iPhone 12 Pro Max 128", 200000L, "iPhone 12 Pro Max", "128 ГБ", "3750", "24"),
                phoneAd(5, "iPhone 12 Pro 256", 150000L, "iPhone 12 Pro", "256 ГБ", "3740", "25")));

        Optional<ComparablePriceService.ComparablePrice> price = service(api, 3).estimate(
                phoneAd(99, "Iphone 12 Pro Max 256", 230000L, "iPhone 12 Pro Max", "256 ГБ", "3750", "25"),
                17010, null);

        assertThat(price).isPresent();
        assertThat(price.get().medianByn()).isEqualTo(250000L);
        // 128 ГБ и обычный 12 Pro отсеяны, кириллический заголовок — учтён
        assertThat(price.get().sampleSize()).isEqualTo(3);
    }

    @Test
    void comparesCarsOnlyWithinSameEra() {
        // Passat B4 (1995) и B8 (2019) — разные рынки, год должен их разделить
        FakeApi api = new FakeApi(List.of(
                adWithYear(1, "Volkswagen Passat B4", 700000L, "1995"),
                adWithYear(2, "Volkswagen Passat B4", 750000L, "1996"),
                adWithYear(3, "Volkswagen Passat B4", 800000L, "1997"),
                adWithYear(4, "Volkswagen Passat B8", 2000000L, "2019")));

        Optional<ComparablePriceService.ComparablePrice> price = service(api, 3)
                .estimate(adWithYear(99, "Volkswagen Passat B4", 600000L, "1995"), 2010, null);

        assertThat(price).isPresent();
        assertThat(price.get().medianByn()).as("медиана только по своей эпохе").isEqualTo(750000L);
        assertThat(price.get().sampleSize()).isEqualTo(3);
    }

    @Test
    void ignoresItemsSoldForParts() {
        FakeApi api = new FakeApi(List.of(
                ad(1, "Морозильник Bosch", 40000L),
                ad(2, "Морозильник Bosch", 42000L),
                ad(3, "Морозильник Bosch", 44000L)));

        // «на запчасти» — это не товар, сравнение дало бы ложную выгоду
        assertThat(service(api, 3).estimate(
                ad(99, "Морозильник Bosch б/у на запчасти", 5000L), 15020, null)).isEmpty();
    }

    @Test
    void requiresAtLeastTwoMeaningfulTokens() {
        FakeApi api = new FakeApi(List.of(
                ad(1, "Стиральная машина Bosch", 40000L),
                ad(2, "Стиральная машина Bosch", 42000L),
                ad(3, "Стиральная машина Bosch", 44000L)));

        // в названии только бренд — сравнение слишком грубое, метку не ставим
        assertThat(service(api, 3).estimate(ad(99, "Bosch", 5000L), 15040, null)).isEmpty();
    }

    @Test
    void doesNotFallBackToBrandOnly() {
        FakeApi api = new FakeApi(List.of(
                ad(1, "Balenciaga Runner", 25000L),
                ad(2, "Balenciaga Runner", 26000L),
                ad(3, "Balenciaga Runner", 24000L)));

        // «Ranner» — опечатка, по двум словам ничего не найдётся;
        // откатываться на один бренд нельзя, иначе сравниваем с чужими моделями
        assertThat(service(api, 3).estimate(ad(99, "Balenciaga Ranner", 17000L), 19020, null))
                .isEmpty();
    }

    @Test
    void extractsModelTokensFromTitle() {
        // «1» остаётся частью модели Air Force 1, а «42» (размер) в модель не попадает
        assertThat(ComparablePriceService.modelTokens(
                "Кроссовки Nike Air Force 1 размер 42 оригинал"))
                .containsExactly("nike", "air", "force", "1");
        assertThat(ComparablePriceService.modelTokens("Кроссовки новые"))
                .isEmpty();
        assertThat(ComparablePriceService.modelTokens("Toyota Corolla 2026"))
                .containsExactly("toyota", "corolla");
    }

    @Test
    void keepsGenerationButDropsStorage() {
        // «Iphone 12 256gb»: 12 — это модель, 256gb — объём. Раньше запрос был
        // «iphone 256gb», и медиана считалась по всем айфонам на 256 ГБ (2350 BYN).
        assertThat(ComparablePriceService.modelTokens(
                "Iphone 12 256gb", "Мобильные телефоны"))
                .containsExactly("iphone", "12");

        assertThat(ComparablePriceService.modelTokens(
                "iPhone 13 Pro Max 256 ГБ", "Мобильные телефоны"))
                .containsExactly("iphone", "13", "pro", "max");

        assertThat(ComparablePriceService.modelTokens(
                "Xiaomi Redmi Note 12 8/256", "Мобильные телефоны"))
                .containsExactly("xiaomi", "redmi", "note", "12");

        assertThat(ComparablePriceService.stripQuantities("Стиральная машина на 4,5 кг"))
                .doesNotContain("4,5");
    }

    @Test
    void handlesNotOnlyShoes() {
        // стиралка: тип и состояние вычищены, остаётся бренд
        assertThat(ComparablePriceService.modelTokens(
                "Стиральная машина BOSCH рабочая вертик. на 4,5 кг",
                "Техника для стирки и ухода за одеждой"))
                .containsExactly("bosch");

        // наушники с артикулом: T13 и ANC остаются значимыми
        assertThat(ComparablePriceService.modelTokens(
                "Наушники QCY T13 ANC НОВЫЕ ЗАПЕЧАТАНЫ ДОСТАВКА", "Наушники"))
                .containsExactly("qcy", "t13", "anc");

        // холодильник: дефис в артикуле превращается в пробел, код сохраняется
        assertThat(ComparablePriceService.modelTokens(
                "Холодильник DAEWOO FN-15B2B", "Крупная техника для кухни"))
                .containsExactly("daewoo", "15b2b");

        // авто: год, объём и коробка не мешают
        assertThat(ComparablePriceService.modelTokens(
                "Toyota Corolla 2026 1.6 автомат", "Легковые авто"))
                .containsExactly("toyota", "corolla");
    }

    @Test
    void stripsCategoryNameWords() {
        // «Мужская обувь» не должна попадать в поисковый запрос
        assertThat(ComparablePriceService.modelTokens(
                "Мужская обувь Nike Air Force", "Мужская обувь"))
                .containsExactly("nike", "air", "force");
    }

    @Test
    void matchesTokensCaseAndPunctuationInsensitive() {
        assertThat(ComparablePriceService.hasAllTokens(
                "КРОССОВКИ NIKE, AIR-FORCE!", List.of("nike", "air", "force"))).isTrue();
        assertThat(ComparablePriceService.hasAllTokens(
                "Кроссовки Nike Air Max", List.of("nike", "air", "force"))).isFalse();
    }
}
