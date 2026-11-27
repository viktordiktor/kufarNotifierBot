package com.nikanenka.kufar;

/**
 * Параметры поиска, которые уходят прямо в API kufar (фильтрация на их стороне).
 *
 * @param categoryId id категории (cat), null — любая
 * @param query      полнотекстовый запрос (query)
 * @param priceMin   нижняя граница цены в BYN, null — без ограничения
 * @param priceMax   верхняя граница цены в BYN, null — без ограничения
 * @param regionId   id региона (rgn), null — вся Беларусь
 * @param areaId     id города/района (ar), null — весь регион
 * @param size       сколько объявлений забирать за раз
 */
public record SearchCriteria(
        Integer categoryId,
        String query,
        Long priceMin,
        Long priceMax,
        Integer regionId,
        Integer areaId,
        int size
) {
}
