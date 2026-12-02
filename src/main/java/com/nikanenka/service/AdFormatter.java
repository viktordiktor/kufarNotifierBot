package com.nikanenka.service;

import com.nikanenka.domain.Subscription;
import com.nikanenka.kufar.KufarAd;
import com.nikanenka.kufar.KufarCatalog;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.StringJoiner;

/**
 * Приводит объявление к виду, удобному для чтения в Telegram.
 */
@Component
public class AdFormatter {

    private static final int MAX_DESCRIPTION = 320;

    public String caption(KufarAd ad, Subscription subscription) {
        return caption(ad, subscription, null);
    }

    /**
     * @param comparable медиана по ТАКИМ ЖЕ объявлениям (та же модель), а не по всей выдаче
     */
    public String caption(KufarAd ad, Subscription subscription,
                          ComparablePriceService.ComparablePrice comparable) {
        StringBuilder sb = new StringBuilder();
        sb.append("🆕 <b>").append(escape(ad.title())).append("</b>\n\n");
        sb.append("💰 ").append(escape(ad.priceLabel()));
        if (comparable != null && ad.priceByn() != null && ad.priceByn() > 0) {
            int discount = PriceStats.discountPercent(ad.priceByn(), comparable.medianByn());
            if (discount >= 15) {
                sb.append("  🔥 <b>на ").append(discount).append("% ниже рынка</b>")
                        .append(" (медиана ").append(KufarAd.formatByn(comparable.medianByn()))
                        .append(" BYN по ").append(comparable.sampleSize())
                        .append(" похожим: ").append(escape(comparable.query())).append(')');
            }
        }
        sb.append('\n');

        String location = location(ad);
        if (!location.isBlank()) {
            sb.append("📍 ").append(escape(location)).append('\n');
        }
        String category = ad.categoryName() != null && !ad.categoryName().isBlank()
                ? ad.categoryName()
                : KufarCatalog.categoryName(ad.categoryId());
        sb.append("🗂 ").append(escape(category)).append('\n');
        sb.append("🕓 ").append(ago(ad.publishedAt())).append('\n');

        String description = ad.description();
        if (description != null && !description.isBlank()) {
            String trimmed = description.length() > MAX_DESCRIPTION
                    ? description.substring(0, MAX_DESCRIPTION) + "…"
                    : description;
            sb.append('\n').append(escape(trimmed)).append('\n');
        }
        if (subscription != null && subscription.getName() != null && !subscription.getName().isBlank()) {
            sb.append("\n🔔 <i>").append(escape(subscription.getName())).append("</i>\n");
        }
        sb.append("\n<a href=\"").append(escape(ad.url())).append("\">Открыть на Kufar</a>");
        return sb.toString();
    }

    public String shortLine(KufarAd ad) {
        return "• <a href=\"" + escape(ad.url()) + "\">" + escape(truncate(ad.title(), 70)) + "</a> — "
                + escape(ad.priceLabel())
                + (ad.city() == null || ad.city().isBlank() ? "" : ", " + escape(ad.city()));
    }

    private String location(KufarAd ad) {
        StringJoiner joiner = new StringJoiner(", ");
        if (ad.city() != null && !ad.city().isBlank()) {
            joiner.add(ad.city());
        }
        if (ad.region() != null && !ad.region().isBlank() && !ad.region().equalsIgnoreCase(ad.city())) {
            joiner.add(ad.region());
        }
        return joiner.toString();
    }

    public static String ago(Instant instant) {
        if (instant == null) {
            return "недавно";
        }
        Duration duration = Duration.between(instant, Instant.now());
        long minutes = duration.toMinutes();
        if (minutes < 1) {
            return "только что";
        }
        if (minutes < 60) {
            return minutes + " " + plural(minutes, "минуту", "минуты", "минут") + " назад";
        }
        long hours = duration.toHours();
        if (hours < 24) {
            return hours + " " + plural(hours, "час", "часа", "часов") + " назад";
        }
        long days = duration.toDays();
        return days + " " + plural(days, "день", "дня", "дней") + " назад";
    }

    private static String plural(long value, String one, String few, String many) {
        long mod100 = value % 100;
        long mod10 = value % 10;
        if (mod100 >= 11 && mod100 <= 14) {
            return many;
        }
        if (mod10 == 1) {
            return one;
        }
        if (mod10 >= 2 && mod10 <= 4) {
            return few;
        }
        return many;
    }

    public static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }
}
