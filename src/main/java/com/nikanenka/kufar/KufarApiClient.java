package com.nikanenka.kufar;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.nikanenka.antidetect.KufarHttpClient;
import okhttp3.HttpUrl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Клиент поискового JSON-API kufar.by.
 *
 * Используем именно API (api.kufar.by), а не HTML-страницы:
 *  - нет JS-челленджей и рендеринга;
 *  - ответ в 20 раз меньше;
 *  - фильтры (цена/город/категория/текст) применяются на стороне kufar.
 */
@Component
public class KufarApiClient {

    private static final Logger log = LoggerFactory.getLogger(KufarApiClient.class);

    private static final String SEARCH_URL = "https://api.kufar.by/search-api/v2/search/rendered-paginated";
    private static final String REFERER = "https://www.kufar.by/l";

    /** Верхняя граница диапазона цены в копейках (10 000 000 BYN) — «без ограничения сверху». */
    private static final long MAX_PRICE_MINOR = 1_000_000_000L;

    private final KufarHttpClient http;
    private final ObjectMapper mapper;

    public KufarApiClient(KufarHttpClient http, ObjectMapper mapper) {
        this.http = http;
        this.mapper = mapper;
    }

    /**
     * Ищет объявления, самые свежие сверху.
     *
     * @return список объявлений; пустой список означает «нет данных» (не путать с пустой выдачей)
     */
    public List<KufarAd> search(SearchCriteria criteria) {
        String url = buildUrl(criteria);
        Optional<String> body = http.getJson(url, REFERER);
        if (body.isEmpty()) {
            log.debug("Пустой ответ API для {}", url);
            return List.of();
        }
        try {
            return parse(mapper.readTree(body.get()));
        } catch (Exception e) {
            log.warn("Не удалось разобрать ответ API: {}", e.getMessage());
            return List.of();
        }
    }

    String buildUrl(SearchCriteria c) {
        HttpUrl.Builder builder = HttpUrl.get(SEARCH_URL).newBuilder();
        builder.addQueryParameter("lang", "ru");
        builder.addQueryParameter("size", String.valueOf(Math.max(1, c.size())));
        builder.addQueryParameter("sort", "lst.d");
        if (c.categoryId() != null) {
            builder.addQueryParameter("cat", String.valueOf(c.categoryId()));
        }
        if (c.query() != null && !c.query().isBlank()) {
            builder.addQueryParameter("query", c.query().trim());
        }
        if (c.priceMin() != null || c.priceMax() != null) {
            // Важно: kufar принимает цену в prc в КОПЕЙКАХ, и обе границы обязательны.
            // Отсутствующая граница заменяется на 0 / заведомо большой потолок.
            long min = c.priceMin() == null ? 0L : Math.max(0L, c.priceMin()) * 100L;
            long max = c.priceMax() == null ? MAX_PRICE_MINOR : Math.max(0L, c.priceMax()) * 100L;
            if (max < min) {
                long swap = min;
                min = max;
                max = swap;
            }
            builder.addQueryParameter("prc", "r:" + min + "," + max);
        }
        if (c.regionId() != null) {
            builder.addQueryParameter("rgn", String.valueOf(c.regionId()));
        }
        if (c.areaId() != null) {
            builder.addQueryParameter("ar", String.valueOf(c.areaId()));
        }
        return builder.build().toString();
    }

    List<KufarAd> parse(JsonNode root) {
        List<KufarAd> result = new ArrayList<>();
        JsonNode ads = root.path("ads");
        if (!ads.isArray()) {
            return result;
        }
        for (JsonNode ad : ads) {
            try {
                result.add(map(ad));
            } catch (RuntimeException e) {
                log.debug("Пропущено объявление: {}", e.getMessage());
            }
        }
        return result;
    }

    private KufarAd map(JsonNode ad) {
        long id = ad.path("ad_id").asLong();
        String title = text(ad, "subject");
        String description = text(ad, "body_short");
        if (description.isBlank()) {
            description = text(ad, "body");
        }
        Long priceByn = money(ad.get("price_byn"));
        Long priceUsd = money(ad.get("price_usd"));

        Integer categoryId = null;
        String categoryName = null;
        String city = null;
        String region = null;
        String seller = null;

        for (JsonNode p : ad.path("ad_parameters")) {
            String name = text(p, "p");
            switch (name) {
                case "category" -> {
                    categoryName = text(p, "vl");
                    Integer parsed = tryInt(text(ad, "category"));
                    categoryId = parsed;
                }
                case "area" -> city = text(p, "vl");
                case "region" -> region = text(p, "vl");
                default -> {
                }
            }
        }
        for (JsonNode p : ad.path("account_parameters")) {
            if ("name".equals(text(p, "p"))) {
                seller = text(p, "vl");
            }
        }
        if (categoryId == null) {
            categoryId = tryInt(text(ad, "category"));
        }

        List<String> images = new ArrayList<>();
        for (JsonNode img : ad.path("images")) {
            String path = text(img, "path");
            if (!path.isBlank()) {
                images.add(KufarAd.imageUrl(text(img, "media_storage"), path));
            }
        }

        return new KufarAd(
                id,
                title,
                description,
                priceByn,
                priceUsd,
                text(ad, "currency"),
                categoryId,
                categoryName,
                city,
                region,
                instant(text(ad, "list_time")),
                "https://www.kufar.by/item/" + id,
                images,
                seller,
                ad.path("company_ad").asBoolean(false)
        );
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return "";
        }
        return value.isValueNode() ? value.asText() : "";
    }

    private static Integer tryInt(String raw) {
        try {
            return raw == null || raw.isBlank() ? null : Integer.valueOf(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Long money(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isNumber()) {
            return node.asLong();
        }
        String raw = node.asText("").trim();
        if (raw.isEmpty()) {
            return null;
        }
        try {
            return Long.valueOf(raw);
        } catch (NumberFormatException e) {
            try {
                return Math.round(Double.parseDouble(raw));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
    }

    private static Instant instant(String raw) {
        if (raw == null || raw.isBlank()) {
            return Instant.now();
        }
        try {
            return Instant.parse(raw);
        } catch (RuntimeException e) {
            try {
                long epoch = Long.parseLong(raw);
                return epoch > 1_000_000_000_000L ? Instant.ofEpochMilli(epoch) : Instant.ofEpochSecond(epoch);
            } catch (NumberFormatException ignored) {
                return Instant.now();
            }
        }
    }
}
