package com.nikanenka.kufar;

import java.util.List;
import java.util.Map;

/**
 * Параметры поиска, которые уходят прямо в API kufar (фильтрация на их стороне).
 *
 * @param categoryId  id категории (cat), null — любая
 * @param query       полнотекстовый запрос (query)
 * @param priceMin    нижняя граница цены в BYN, null — без ограничения
 * @param priceMax    верхняя граница цены в BYN, null — без ограничения
 * @param regionId    id региона (rgn), null — вся Беларусь
 * @param areaId      id города/района (ar), null — весь регион
 * @param size        сколько объявлений забирать за раз
 * @param extraParams дополнительные фильтры: код параметра → список значений.
 *                    Мультивыбор передаётся повторяющимся параметром (wss=3&amp;wss=4).
 */
public record SearchCriteria(
        Integer categoryId,
        String query,
        Long priceMin,
        Long priceMax,
        Integer regionId,
        Integer areaId,
        int size,
        Map<String, List<String>> extraParams
) {

    public SearchCriteria {
        extraParams = extraParams == null ? Map.of() : Map.copyOf(extraParams);
    }

    public SearchCriteria(Integer categoryId, String query, Long priceMin, Long priceMax,
                          Integer regionId, Integer areaId, int size) {
        this(categoryId, query, priceMin, priceMax, regionId, areaId, size, Map.of());
    }
}
