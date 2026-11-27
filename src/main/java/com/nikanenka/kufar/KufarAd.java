package com.nikanenka.kufar;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Нормализованное объявление kufar. Цены хранятся в копейках/центах (как отдаёт API).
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
        boolean companyAd
) {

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

    private String format(long minorUnits) {
        BigDecimal value = BigDecimal.valueOf(minorUnits).movePointLeft(2);
        BigDecimal stripped = value.stripTrailingZeros();
        if (stripped.scale() < 0) {
            stripped = stripped.setScale(0);
        }
        String plain = stripped.toPlainString();
        int dot = plain.indexOf('.');
        String integerPart = dot >= 0 ? plain.substring(0, dot) : plain;
        String fraction = dot >= 0 ? plain.substring(dot) : "";
        StringBuilder grouped = new StringBuilder();
        int count = 0;
        for (int i = integerPart.length() - 1; i >= 0; i--) {
            grouped.append(integerPart.charAt(i));
            if (++count % 3 == 0 && i > 0) {
                grouped.append(' ');
            }
        }
        return grouped.reverse() + fraction;
    }

    public String mainImage() {
        return images == null || images.isEmpty() ? null : images.get(0);
    }

    /** Текст для клиентских фильтров: заголовок + описание. */
    public String searchableText() {
        String desc = description == null ? "" : description;
        return (title + " " + desc).toLowerCase();
    }
}
