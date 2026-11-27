package com.nikanenka.kufar;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class KufarCatalogTest {

    @Test
    void catalogCoversMainCategories() {
        List<Integer> ids = KufarCatalog.groups().stream()
                .flatMap(g -> g.items().stream())
                .map(KufarCatalog.Category::id)
                .toList();

        assertThat(ids).contains(1010, 2010, 17010, 16040, 15010, 6010);
        assertThat(ids).contains(8080, 8100, 19010, 19020);
        assertThat(ids).doesNotHaveDuplicates();
    }

    @Test
    void resolvesCategoryNames() {
        assertThat(KufarCatalog.categoryName(17010)).isEqualTo("Мобильные телефоны");
        assertThat(KufarCatalog.categoryName(null)).isEqualTo("Любая категория");
        assertThat(KufarCatalog.categoryName(999999)).contains("999999");
    }

    @Test
    void offersSizeFiltersForClothingAndShoes() {
        assertThat(KufarCatalog.filtersFor(8080))
                .extracting(KufarCatalog.FilterSpec::code)
                .contains("wcs", "cnd");
        assertThat(KufarCatalog.filtersFor(8100))
                .extracting(KufarCatalog.FilterSpec::code)
                .contains("wss");
        assertThat(KufarCatalog.filtersFor(19010))
                .extracting(KufarCatalog.FilterSpec::code)
                .contains("mcs");
        assertThat(KufarCatalog.filtersFor(19020))
                .extracting(KufarCatalog.FilterSpec::code)
                .contains("mss");
        // размеры — мультивыбор, иначе выбрать два размера нельзя
        assertThat(KufarCatalog.filtersFor(8080).get(0).multi()).isTrue();
    }

    @Test
    void offersCarFilters() {
        assertThat(KufarCatalog.filtersFor(2010))
                .extracting(KufarCatalog.FilterSpec::code)
                .contains("crg", "cre", "crt", "crd", "cnd");
    }

    @Test
    void offersUniversalFiltersForAnyCategory() {
        // продавец и состояние доступны везде — даже там, где нет специфичных фильтров
        assertThat(KufarCatalog.filtersFor(17010))
                .extracting(KufarCatalog.FilterSpec::code)
                .containsExactly("cmp", "cnd");
        assertThat(KufarCatalog.filtersFor(null))
                .extracting(KufarCatalog.FilterSpec::code)
                .containsExactly("cmp", "cnd");
        // у одежды сначала размеры, универсальные — в конце
        assertThat(KufarCatalog.filtersFor(8080))
                .extracting(KufarCatalog.FilterSpec::code)
                .containsExactly("wcs", "wct", "cmp", "cnd");
    }

    @Test
    void sendsMultiSelectOnlyWhenSingleValue() {
        Map<String, List<String>> filters = new LinkedHashMap<>();
        filters.put("mss", List.of("21", "6")); // два размера
        filters.put("cnd", List.of("2"));

        Map<String, List<String>> server = KufarCatalog.serverParams(filters);

        // повторяющиеся параметры kufar склеивает через «И», поэтому мультивыбор не отправляем
        assertThat(server).doesNotContainKey("mss");
        assertThat(server).containsKey("cnd");

        Map<String, List<String>> single = new LinkedHashMap<>();
        single.put("mss", List.of("6"));
        assertThat(KufarCatalog.serverParams(single)).containsKey("mss");
    }

    @Test
    void marksConditionAndSellerAsServerOnly() {
        assertThat(KufarCatalog.isServerOnly("cnd")).isTrue();
        assertThat(KufarCatalog.isServerOnly("cmp")).isTrue();
        assertThat(KufarCatalog.isServerOnly("wcs")).isFalse();
        assertThat(KufarCatalog.isServerOnly(null)).isFalse();
    }

    @Test
    void resolvesOptionLabels() {
        assertThat(KufarCatalog.optionLabel("wss", "6")).isEqualTo("38");
        assertThat(KufarCatalog.optionLabel("crg", "1")).isEqualTo("Автоматическая");
        assertThat(KufarCatalog.optionLabel("wss", "нет-такого")).isEqualTo("нет-такого");
    }

    @Test
    void describesSelectedFilters() {
        Map<String, List<String>> filters = new LinkedHashMap<>();
        filters.put("wcs", List.of("3", "4"));
        filters.put("cnd", List.of("2"));

        assertThat(KufarCatalog.describeFilters(filters)).isEqualTo("Размер: 44 (S), 46 (M); Состояние: Новое");
        assertThat(KufarCatalog.describeFilters(Map.of())).isEmpty();
    }

    @Test
    void resolvesCitiesByAreaAndName() {
        assertThat(KufarCatalog.cityByArea(1)).isPresent()
                .get().extracting(KufarCatalog.City::name).isEqualTo("Брест");
        assertThat(KufarCatalog.cityByArea(7)).isPresent()
                .get().extracting(KufarCatalog.City::name).isEqualTo("Мозырь");
        assertThat(KufarCatalog.cityByName("могилев")).isPresent();
        assertThat(KufarCatalog.cityByName("Атлантида")).isEmpty();
    }

    @Test
    void minskIsRegionWithoutArea() {
        KufarCatalog.City minsk = KufarCatalog.popularCities().stream()
                .filter(c -> c.name().equals("Минск"))
                .findFirst()
                .orElseThrow();

        assertThat(minsk.areaId()).isNull();
        assertThat(minsk.regionId()).isEqualTo(7);
    }
}
