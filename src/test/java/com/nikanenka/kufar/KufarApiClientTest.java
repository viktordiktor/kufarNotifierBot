package com.nikanenka.kufar;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class KufarApiClientTest {

    private static final tools.jackson.databind.json.JsonMapper MAPPER = tools.jackson.databind.json.JsonMapper.builder().build();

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
                  "images": [{"path": "adim1/abc.jpg"}, {"path": "adim1/def.jpg"}],
                  "ad_parameters": [
                    {"p": "category", "vl": "Квартиры"},
                    {"p": "region", "vl": "Брестская область"},
                    {"p": "area", "vl": "Брест"}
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
    void parsesAdsFromApiResponse() throws Exception {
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
        assertThat(first.images()).hasSize(2);
        assertThat(first.mainImage()).isEqualTo("https://rms.kufar.by/v1/gallery/adim1/abc.jpg");
        assertThat(first.seller()).isEqualTo("Сергей");
        assertThat(first.priceLabel()).isNotBlank();

        KufarAd second = ads.get(1);
        assertThat(second.priceByn()).isNull();
        assertThat(second.priceLabel()).isEqualTo("Договорная");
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
    void omitsOptionalParameters() {
        String url = client.buildUrl(new SearchCriteria(null, null, null, null, null, null, 30));

        assertThat(url).doesNotContain("cat=");
        assertThat(url).doesNotContain("prc=");
        assertThat(url).doesNotContain("rgn=");
        assertThat(url).contains("lang=ru");
    }
}
