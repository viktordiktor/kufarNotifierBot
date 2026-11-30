package com.nikanenka.service;

import com.nikanenka.domain.Subscription;
import com.nikanenka.kufar.FilterParams;
import com.nikanenka.kufar.KufarAd;
import com.nikanenka.kufar.KufarCatalog;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Клиентские фильтры поверх серверных.
 *
 * Зачем нужны оба уровня: kufar фильтрует по категории/цене/городу/размеру/коробке
 * на своей стороне (экономим трафик и не выглядим парсером), а то, чего он не умеет —
 * диапазон года, максимальный пробег, слова и исключения — доверяем сами.
 *
 * Принцип: если в объявлении параметра нет, мы не отбрасываем его (сервер уже отфильтровал),
 * иначе легко потерять валидные объявления из-за расхождений в разметке.
 */
@Component
public class AdMatcher {

    public boolean matches(Subscription subscription, KufarAd ad) {
        // Где искать слова: только в названии или ещё и в описании (настройка подписки).
        String text = subscription.isSearchInDescription() ? ad.searchableText() : ad.searchableTitle();

        List<String> include = tokenize(subscription.getIncludeWords());
        if (!include.isEmpty()) {
            if (subscription.isAllWordsMode()) {
                for (String token : include) {
                    if (!text.contains(token)) {
                        return false;
                    }
                }
            } else {
                boolean any = false;
                for (String token : include) {
                    if (text.contains(token)) {
                        any = true;
                        break;
                    }
                }
                if (!any) {
                    return false;
                }
            }
        }
        for (String token : tokenize(subscription.getExcludeWords())) {
            if (text.contains(token)) {
                return false;
            }
        }
        return priceOk(subscription, ad) && attributesOk(subscription, ad) && yearOk(subscription, ad);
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

    /** Размеры/состояние/коробка: страховка поверх серверного фильтра. */
    private boolean attributesOk(Subscription subscription, KufarAd ad) {
        Map<String, List<String>> filters = FilterParams.decode(subscription.getFilters());
        if (filters.isEmpty()) {
            return true;
        }
        for (Map.Entry<String, List<String>> entry : filters.entrySet()) {
            if (KufarCatalog.isServerOnly(entry.getKey())) {
                continue;
            }
            KufarCatalog.FilterSpec spec = KufarCatalog.specByCode(entry.getKey()).orElse(null);
            if (spec == null) {
                continue;
            }
            String actual = ad.attribute(spec.paramName());
            if (actual.isBlank()) {
                continue;
            }
            Set<String> actualValues = splitValues(actual);
            boolean matched = false;
            for (String id : entry.getValue()) {
                String expected = KufarCatalog.optionLabel(entry.getKey(), id);
                if (actualValues.contains(expected)) {
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                return false;
            }
        }
        return true;
    }

    /** Диапазон года и максимальный пробег — только у нас. */
    private boolean yearOk(Subscription subscription, KufarAd ad) {
        Integer yearFrom = subscription.getYearFrom();
        Integer yearTo = subscription.getYearTo();
        if (yearFrom != null || yearTo != null) {
            Integer year = ad.intAttribute("regdate");
            if (year != null) {
                if (yearFrom != null && year < yearFrom) {
                    return false;
                }
                if (yearTo != null && year > yearTo) {
                    return false;
                }
            }
        }
        Long mileageMax = subscription.getMileageMax();
        if (mileageMax != null && mileageMax > 0) {
            Long mileage = ad.longAttribute("mileage");
            if (mileage != null && mileage > mileageMax) {
                return false;
            }
        }
        return true;
    }

    private Set<String> splitValues(String raw) {
        Set<String> values = new LinkedHashSet<>();
        for (String part : raw.split(";")) {
            String value = part.trim();
            if (!value.isEmpty()) {
                values.add(value);
            }
        }
        return values;
    }

    /**
     * Что отправлять в полнотекстовый `query` kufar.
     *
     * Поиск kufar трактует несколько слов как «И»: `nike adidas` даёт 649 объявлений
     * вместо ~5 600 (сумма по отдельности), а `|` и `OR` он не понимает.
     * Поэтому в режиме «хотя бы одно слово» фразу из нескольких слов отправлять нельзя —
     * она отсечёт всё, где есть только часть списка. Одиночное слово безопасно в любом режиме.
     *
     * @return текст для query или null, если запрос должен идти без него
     */
    public static String queryFor(List<String> tokens, boolean allWords) {
        if (tokens == null || tokens.isEmpty()) {
            return null;
        }
        if (!allWords && tokens.size() > 1) {
            return null;
        }
        return String.join(" ", tokens);
    }

    /**
     * Разбивает строку ключевых слов на набор токенов в нижнем регистре.
     *
     * Разделитель — только запятая (или точка с запятой). Пробел внутри токена
     * значим: «new balance» — одна торговая марка, а не два слова, иначе режим
     * «любое слово» срабатывал бы на любое объявление со словом «new».
     */
    public static List<String> tokenize(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        Set<String> tokens = new LinkedHashSet<>();
        for (String part : raw.toLowerCase().split("[,;]")) {
            String token = part.trim().replaceAll("\\s+", " ");
            if (!token.isEmpty() && token.length() > 1) {
                tokens.add(token);
            }
        }
        return new ArrayList<>(tokens);
    }
}
