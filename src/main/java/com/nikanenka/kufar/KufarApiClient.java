package com.nikanenka.kufar;

import com.nikanenka.antidetect.KufarHttpClient;
import okhttp3.HttpUrl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Клиент поискового JSON-API kufar.by.
 *
 * Используем именно API (api.kufar.by), а не HTML-страницы:
 *  - нет JS-челленджей и рендеринга;
 *  - ответ в 20 раз меньше;
 *  - фильтры (цена/город/категория/размер/коробка передач) применяются на стороне kufar.
 *
 * Важно: атрибутные фильтры API принимает только короткими кодами из поля "pu"
 * (wcs, wss, crg...), любые другие имена → 422. Мультивыбор — повторяющийся параметр.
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
        // Атрибутные фильтры: мультивыбор передаётся повтором параметра (wss=3&wss=4).
        if (c.extraParams() != null) {
            c.extraParams().forEach((code, values) -> {
                if (values == null) {
                    return;
                }
                for (String value : values) {
                    if (value != null && !value.isBlank()) {
                        builder.addQueryParameter(code, value);
                    }
                }
            });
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
                result.add(toAd(ad));
            } catch (RuntimeException e) {
                log.debug("Пропущено объявление: {}", e.getMessage());
            }
        }
        return result;
    }

    /** Публичный маппинг: нужен диагностике по ссылке на объявление. */
    public KufarAd toAd(JsonNode ad) {
        long id = ad.path("ad_id").asLong();
        String title = text(ad, "subject");
        // Ищем слова и в коротком, и в полном описании: в поиске kufar часто приходит
        // только body_short, а на странице объявления — полный body.
        String description = (text(ad, "body_short") + " " + text(ad, "body")).trim();
        Long priceByn = money(ad.get("price_byn"));
        Long priceUsd = money(ad.get("price_usd"));

        Integer categoryId = null;
        String categoryName = null;
        String city = null;
        String region = null;
        String seller = null;
        Map<String, String> attributes = new LinkedHashMap<>();
        Map<String, String> attributeIds = new LinkedHashMap<>();
        Map<String, String> attributeCodes = new LinkedHashMap<>();

        for (JsonNode p : ad.path("ad_parameters")) {
            String name = text(p, "p");
            if (name.isBlank()) {
                continue;
            }
            attributes.put(name, paramText(p));
            attributeIds.put(name, joinValues(p.get("v")));
            String code = text(p, "pu");
            if (!code.isBlank()) {
                attributeCodes.put(name, code);
            }
            switch (name) {
                case "category" -> {
                    categoryName = paramText(p);
                    categoryId = tryInt(text(ad, "category"));
                }
                case "area" -> city = paramText(p);
                case "region" -> region = paramText(p);
                default -> {
                }
            }
        }
        for (JsonNode p : ad.path("account_parameters")) {
            if ("name".equals(text(p, "p"))) {
                seller = paramText(p);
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
                ad.path("company_ad").asBoolean(false),
                attributes,
                attributeIds,
                attributeCodes
        );
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return "";
        }
        return value.isValueNode() ? value.asText() : "";
    }

    /**
     * Подпись параметра объявления. Для массивов (размеры, цвета) склеиваем через запятую;
     * если подписи нет — отдаём сырое значение (например, пробег).
     */
    private static String paramText(JsonNode parameter) {
        String label = joinValues(parameter.get("vl"));
        if (!label.isBlank()) {
            return label;
        }
        return joinValues(parameter.get("v"));
    }

    private static String joinValues(JsonNode node) {
        if (node == null || node.isNull()) {
            return "";
        }
        if (node.isArray()) {
            List<String> parts = new ArrayList<>();
            for (JsonNode item : node) {
                String value = item.asText("").trim();
                if (!value.isEmpty()) {
                    parts.add(value);
                }
            }
            // Разделитель — ";", а не ",": размеры вроде "41,5" сами содержат запятую,
            // и при склейке через запятую список размеров разваливался на части.
            return String.join("; ", parts);
        }
        return node.asText("").trim();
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
