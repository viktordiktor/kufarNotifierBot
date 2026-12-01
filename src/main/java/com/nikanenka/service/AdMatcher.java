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
        return explain(subscription, ad).isEmpty();
    }

    /**
     * Возвращает список причин, по которым объявление НЕ подходит.
     * Пустой список — подходит. Нужен для команды /why: «почему это не пришло».
     */
    public List<String> explain(Subscription subscription, KufarAd ad) {
        List<String> reasons = new ArrayList<>();

        // Где искать слова: только в названии или ещё и в описании (настройка подписки).
        // Склейка «название + описание» означает «слово найдено в любом из них».
        String text = subscription.isSearchInDescription() ? ad.searchableText() : ad.searchableTitle();

        List<String> include = tokenize(subscription.getIncludeWords());
        if (!include.isEmpty()) {
            if (subscription.isAllWordsMode()) {
                List<String> missing = new ArrayList<>();
                for (String token : include) {
                    if (!text.contains(token)) {
                        missing.add(token);
                    }
                }
                if (!missing.isEmpty()) {
                    reasons.add("нет слов: " + String.join(", ", missing));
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
                    reasons.add("нет ни одного из слов: " + String.join(", ", include));
                }
            }
        }

        for (String token : tokenize(subscription.getExcludeWords())) {
            if (text.contains(token)) {
                reasons.add("есть исключённое слово: " + token);
            }
        }

        priceReason(subscription, ad).ifPresent(reasons::add);
        reasons.addAll(attributeReasons(subscription, ad));
        rangeReasons(subscription, ad).ifPresent(reasons::add);
        return reasons;
    }

    private java.util.Optional<String> priceReason(Subscription subscription, KufarAd ad) {
        Long min = subscription.getPriceMin();
        Long max = subscription.getPriceMax();
        if (min == null && max == null) {
            return java.util.Optional.empty();
        }
        // Нет цены в BYN — не наше дело: kufar уже применил свой фильтр по цене.
        if (ad.priceByn() == null || ad.priceByn() <= 0) {
            return java.util.Optional.empty();
        }
        long rubles = ad.priceByn() / 100;
        boolean tooLow = min != null && rubles < min;
        boolean tooHigh = max != null && rubles > max;
        if (tooLow || tooHigh) {
            return java.util.Optional.of("цена " + rubles + " BYN вне диапазона "
                    + (min == null ? "…" : min) + "–" + (max == null ? "…" : max));
        }
        return java.util.Optional.empty();
    }

    /** Размеры/состояние/коробка: страховка поверх серверного фильтра. */
    private List<String> attributeReasons(Subscription subscription, KufarAd ad) {
        List<String> reasons = new ArrayList<>();
        Map<String, List<String>> filters = FilterParams.decode(subscription.getFilters());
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
            List<String> expectedLabels = new ArrayList<>();
            for (String id : entry.getValue()) {
                String expected = KufarCatalog.optionLabel(entry.getKey(), id);
                expectedLabels.add(expected);
                if (actualValues.contains(expected)) {
                    matched = true;
                }
            }
            if (!matched) {
                reasons.add(spec.title() + " «" + actual + "» не из выбранных ("
                        + String.join(", ", expectedLabels) + ")");
            }
        }
        return reasons;
    }

    /** Диапазон года и максимальный пробег — только у нас. */
    private java.util.Optional<String> rangeReasons(Subscription subscription, KufarAd ad) {
        List<String> reasons = new ArrayList<>();
        Integer yearFrom = subscription.getYearFrom();
        Integer yearTo = subscription.getYearTo();
        if (yearFrom != null || yearTo != null) {
            Integer year = ad.intAttribute("regdate");
            if (year != null) {
                if (yearFrom != null && year < yearFrom) {
                    reasons.add("год " + year + " раньше " + yearFrom);
                }
                if (yearTo != null && year > yearTo) {
                    reasons.add("год " + year + " позже " + yearTo);
                }
            }
        }
        Long mileageMax = subscription.getMileageMax();
        if (mileageMax != null && mileageMax > 0) {
            Long mileage = ad.longAttribute("mileage");
            if (mileage != null && mileage > mileageMax) {
                reasons.add("пробег " + mileage + " км больше " + mileageMax);
            }
        }
        return reasons.isEmpty() ? java.util.Optional.empty() : java.util.Optional.of(String.join("; ", reasons));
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
}
