package com.nikanenka.kufar;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class KufarApiClientTest {

    private static final tools.jackson.databind.json.JsonMapper MAPPER =
            tools.jackson.databind.json.JsonMapper.builder().build();

    private final KufarApiClient client = new KufarApiClient(null, MAPPER);

    private static final String SAMPLE = """
            {
              "total": 27678,
              "page_type": "search",
              "ads": [
                {
                  "ad_id": 1072380413,
                  "ad_link": "https://re.kufar.by/vi/1072380413",
                  "subject": "Аренда новой квартиры",
                  "body_short": "Новая квартира с ремонтом",
                  "price_byn": "199900",
                  "price_usd": "66498",
                  "currency": "BYR",
                  "category": "1010",
                  "list_time": "2026-11-27T08:14:48Z",
                  "company_ad": false,
                  "images": [{"path": "adim1/abc.jpg", "media_storage": "rms"}],
                  "ad_parameters": [
                    {"p": "category", "pu": "cat", "vl": "Квартиры"},
                    {"p": "region", "pu": "rgn", "vl": "Брестская область"},
                    {"p": "area", "pu": "ar", "vl": "Брест"},
                    {"p": "regdate", "pu": "rgd", "v": "2017", "vl": "2017"},
                    {"p": "mileage", "pu": "mlg", "v": 121500, "vl": ""},
                    {"p": "women_shoes_size", "pu": "wss", "v": [6, 7], "vl": ["38", "39"]}
                  ],
                  "account_parameters": [{"p": "name", "vl": "Сергей"}]
                },
                {
                  "ad_id": 1072380414,
                  "subject": "Без цены",
                  "price_byn": null,
                  "list_time": "2026-11-26T10:00:00Z",
                  "ad_parameters": []
                }
              ]
            }
            """;

    @Test
    void parsesAdsFromApiResponse() {
        List<KufarAd> ads = client.parse(MAPPER.readTree(SAMPLE));

        assertThat(ads).hasSize(2);
        KufarAd first = ads.get(0);
        assertThat(first.id()).isEqualTo(1072380413L);
        assertThat(first.title()).isEqualTo("Аренда новой квартиры");
        assertThat(first.priceByn()).isEqualTo(199900L);
        assertThat(first.priceLabel()).isEqualTo("1 999 BYN");
        assertThat(first.city()).isEqualTo("Брест");
        assertThat(first.region()).isEqualTo("Брестская область");
        assertThat(first.categoryId()).isEqualTo(1010);
        assertThat(first.categoryName()).isEqualTo("Квартиры");
        assertThat(first.publishedAt()).isEqualTo(Instant.parse("2026-11-27T08:14:48Z"));
        assertThat(first.url()).isEqualTo("https://www.kufar.by/item/1072380413");
        assertThat(first.mainImage()).isEqualTo("https://rms.kufar.by/v1/gallery/adim1/abc.jpg");
        assertThat(first.seller()).isEqualTo("Сергей");

        KufarAd second = ads.get(1);
        assertThat(second.priceByn()).isNull();
        assertThat(second.priceLabel()).isEqualTo("Договорная");
    }

    @Test
    void collectsAttributesForClientSideChecks() {
        KufarAd first = client.parse(MAPPER.readTree(SAMPLE)).get(0);

        assertThat(first.attribute("regdate")).isEqualTo("2017");
        assertThat(first.intAttribute("regdate")).isEqualTo(2017);
        // у пробега нет подписи — берём сырое значение
        assertThat(first.longAttribute("mileage")).isEqualTo(121500L);
        // массив подписей склеивается
        // разделитель — ";", иначе полуразмеры вроде "41,5" ломают разбор списка
        assertThat(first.attribute("women_shoes_size")).isEqualTo("38; 39");
        assertThat(first.attribute("нет_такого")).isEmpty();
    }

    @Test
    void buildsUrlWithServerSideFilters() {
        String url = client.buildUrl(new SearchCriteria(17010, "iphone 13", 300L, 1000L, 7, null, 50));

        assertThat(url).contains("cat=17010");
        assertThat(url).contains("query=iphone");
        assertThat(url).contains("prc=r%3A30000%2C100000");
        assertThat(url).contains("rgn=7");
        assertThat(url).contains("sort=lst.d");
        assertThat(url).contains("size=50");
    }

    @Test
    void appendsAttributeFiltersAsRepeatedParameters() {
        Map<String, List<String>> extra = new LinkedHashMap<>();
        extra.put("wss", List.of("3", "4"));

        String url = client.buildUrl(new SearchCriteria(8100, null, null, null, null, null, 50, extra));

        // мультивыбор — повторяющийся параметр, а не строка с запятой
        assertThat(url).contains("wss=3");
        assertThat(url).contains("wss=4");
    }

    @Test
    void omitsOptionalParameters() {
        String url = client.buildUrl(new SearchCriteria(null, null, null, null, null, null, 30));

        assertThat(url).doesNotContain("cat=");
        assertThat(url).doesNotContain("prc=");
        assertThat(url).doesNotContain("rgn=");
        assertThat(url).contains("lang=ru");
    }
}
