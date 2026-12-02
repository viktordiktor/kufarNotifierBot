package com.nikanenka.kufar;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Нормализованное объявление kufar. Цены хранятся в копейках/центах (как отдаёт API).
 *
 * @param attributes все параметры объявления: имя параметра → подпись
 *                   (например "regdate" → "2017", "women_shoes_size" → "38, 38,5",
 *                   "cars_gearbox" → "Механика"). Нужны для проверки фильтров на нашей стороне.
 */
public record KufarAd(
        long id,
        String title,
        String description,
        Long priceByn,
        Long priceUsd,
        String currency,
        Integer categoryId,
        String categoryName,
        String city,
        String region,
        Instant publishedAt,
        String url,
        List<String> images,
        String seller,
        boolean companyAd,
        Map<String, String> attributes,
        Map<String, String> attributeIds,
        Map<String, String> attributeCodes
) {

    /** Удобный конструктор без id/кодов параметров (для тестов и простых случаев). */
    public KufarAd(long id, String title, String description, Long priceByn, Long priceUsd,
                   String currency, Integer categoryId, String categoryName, String city,
                   String region, Instant publishedAt, String url, List<String> images,
                   String seller, boolean companyAd, Map<String, String> attributes) {
        this(id, title, description, priceByn, priceUsd, currency, categoryId, categoryName,
                city, region, publishedAt, url, images, seller, companyAd, attributes,
                Map.of(), Map.of());
    }

    /**
     * Картинки kufar отдаёт с поддомена, указанного в поле media_storage
     * (на практике — rms.kufar.by). Формат: https://<storage>.kufar.by/v1/gallery/<path>
     */
    public static String imageUrl(String mediaStorage, String path) {
        String storage = mediaStorage == null || mediaStorage.isBlank() ? "rms" : mediaStorage.trim();
        return "https://" + storage + ".kufar.by/v1/gallery/" + path;
    }

    /** Человекочитаемая цена: «1 999 BYN», «$500» или «Договорная». */
    public String priceLabel() {
        if (priceByn != null && priceByn > 0) {
            return format(priceByn) + " BYN";
        }
        if (priceUsd != null && priceUsd > 0) {
            return "$" + format(priceUsd);
        }
        return "Договорная";
    }

    /** Копейки → "66 134,20" (для переиспользования вне объявления). */
    public static String formatByn(long minorUnits) {
        return formatStatic(minorUnits);
    }

    /** Копейки → "66 134,20" (разделитель разрядов — пробел, дробная часть — запятая). */
    private String format(long minorUnits) {
        return formatStatic(minorUnits);
    }

    private static String formatStatic(long minorUnits) {
        long absolute = Math.abs(minorUnits);
        long whole = absolute / 100;
        long cents = absolute % 100;
        StringBuilder grouped = new StringBuilder();
        String digits = String.valueOf(whole);
        int count = 0;
        for (int i = digits.length() - 1; i >= 0; i--) {
            grouped.append(digits.charAt(i));
            if (++count % 3 == 0 && i > 0) {
                grouped.append(' ');
            }
        }
        String result = grouped.reverse().toString();
        if (cents == 0) {
            return result;
        }
        return result + "," + (cents < 10 ? "0" + cents : String.valueOf(cents));
    }

    public String mainImage() {
        return images == null || images.isEmpty() ? null : images.get(0);
    }

    /** Только название — для подписок, которые не хотят искать в описании. */
    public String searchableTitle() {
        return normalize(title);
    }

    /** Текст для клиентских фильтров: заголовок + описание. */
    public String searchableText() {
        String desc = description == null ? "" : description;
        return normalize(title + " " + desc);
    }

    /** Схлопываем пробелы: "New  Balance" и "New Balance" должны совпадать. */
    private static String normalize(String raw) {
        return raw == null ? "" : raw.toLowerCase().replaceAll("\\s+", " ").trim();
    }

    public String attribute(String paramName) {
        if (attributes == null || paramName == null) {
            return "";
        }
        String value = attributes.get(paramName);
        return value == null ? "" : value;
    }

    /** id значения параметра (для фильтров API), например модель телефона "3750". */
    public String attributeId(String paramName) {
        if (attributeIds == null || paramName == null) {
            return "";
        }
        String value = attributeIds.get(paramName);
        return value == null ? "" : value;
    }

    /** Код параметра в API (pu): "phones_model" → "phm". */
    public String attributeCode(String paramName) {
        if (attributeCodes == null || paramName == null) {
            return "";
        }
        String value = attributeCodes.get(paramName);
        return value == null ? "" : value;
    }

    /** Первое целое из атрибута (год выпуска), иначе null. */
    public Integer intAttribute(String paramName) {
        String raw = attribute(paramName).replaceAll("[^0-9].*$", "").trim();
        if (raw.isEmpty()) {
            return null;
        }
        try {
            return Integer.valueOf(raw);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Первое целое из атрибута (пробег), иначе null. */
    public Long longAttribute(String paramName) {
        String raw = attribute(paramName).replaceAll("[^0-9].*$", "").trim();
        if (raw.isEmpty()) {
            return null;
        }
        try {
            return Long.valueOf(raw);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
