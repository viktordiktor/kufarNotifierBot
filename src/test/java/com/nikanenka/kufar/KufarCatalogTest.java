package com.nikanenka.kufar;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class KufarCatalogTest {

    @Test
    void catalogCoversMainCategories() {
        List<Integer> ids = KufarCatalog.groups().stream()
                .flatMap(g -> g.items().stream())
                .map(KufarCatalog.Category::id)
                .toList();

        assertThat(ids).contains(1010, 2010, 17010, 16040, 15010, 6010);
        assertThat(ids).doesNotHaveDuplicates();
    }

    @Test
    void resolvesCategoryNames() {
        assertThat(KufarCatalog.categoryName(17010)).isEqualTo("Мобильные телефоны");
        assertThat(KufarCatalog.categoryName(null)).isEqualTo("Любая категория");
        assertThat(KufarCatalog.categoryName(999999)).contains("999999");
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
