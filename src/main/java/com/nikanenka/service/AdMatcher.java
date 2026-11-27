package com.nikanenka.service;

import com.nikanenka.domain.Subscription;
import com.nikanenka.kufar.KufarAd;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Клиентские фильтры поверх серверных.
 *
 * Зачем нужны оба уровня: kufar фильтрует по категории/цене/городу на своей стороне
 * (экономим трафик и не выглядим парсером), а слова проверяем сами — серверный
 * полнотекст может находить слова в неожиданных местах, а исключения он не умеет вовсе.
 */
@Component
public class AdMatcher {

    public boolean matches(Subscription subscription, KufarAd ad) {
        String text = ad.searchableText();

        List<String> include = tokenize(subscription.getIncludeWords());
        for (String token : include) {
            if (!text.contains(token)) {
                return false;
            }
        }
        for (String token : tokenize(subscription.getExcludeWords())) {
            if (text.contains(token)) {
                return false;
            }
        }
        return priceOk(subscription, ad);
    }

    private boolean priceOk(Subscription subscription, KufarAd ad) {
        Long min = subscription.getPriceMin();
        Long max = subscription.getPriceMax();
        if (min == null && max == null) {
            return true;
        }
        if (ad.priceByn() == null || ad.priceByn() <= 0) {
            return false;
        }
        long rubles = ad.priceByn() / 100;
        if (min != null && rubles < min) {
            return false;
        }
        return max == null || rubles <= max;
    }

    /** Разбивает строку слов в набор уникальных токенов в нижнем регистре. */
    public static List<String> tokenize(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        Set<String> tokens = new LinkedHashSet<>();
        for (String part : raw.toLowerCase().split("[,\\s]+")) {
            String token = part.trim();
            if (!token.isEmpty() && token.length() > 1) {
                tokens.add(token);
            }
        }
        return new ArrayList<>(tokens);
    }
}
