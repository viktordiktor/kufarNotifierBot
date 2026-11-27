package com.nikanenka.kufar;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FilterParamsTest {

    @Test
    void encodesAndDecodesFilters() {
        Map<String, List<String>> filters = new LinkedHashMap<>();
        filters.put("wcs", List.of("3", "4"));
        filters.put("cnd", List.of("2"));

        String encoded = FilterParams.encode(filters);

        assertThat(encoded).isEqualTo("wcs=3,4;cnd=2");
        assertThat(FilterParams.decode(encoded)).isEqualTo(filters);
    }

    @Test
    void handlesEmptyAndBrokenInput() {
        assertThat(FilterParams.decode(null)).isEmpty();
        assertThat(FilterParams.decode("")).isEmpty();
        assertThat(FilterParams.decode(";;;")).isEmpty();
        assertThat(FilterParams.decode("мусор")).isEmpty();
        assertThat(FilterParams.encode(null)).isEmpty();
        assertThat(FilterParams.encode(Map.of())).isEmpty();
    }

    @Test
    void skipsEmptyValues() {
        Map<String, List<String>> filters = new LinkedHashMap<>();
        filters.put("wss", List.of());
        filters.put("cnd", List.of(" "));

        assertThat(FilterParams.encode(filters)).isEmpty();
    }
}
