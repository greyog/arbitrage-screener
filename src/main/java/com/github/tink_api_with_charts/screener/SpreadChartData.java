package com.github.tink_api_with_charts.screener;

import java.math.BigDecimal;
import java.util.List;

/**
 * Данные графика спреда пары акция-фьючерс для отрисовки на клиенте (Chart.js).
 * Коллекции {@code labels}, {@code share}, {@code future}, {@code spread}
 * выровнены по индексам: i-й элемент каждой серии соответствует i-й метке времени.
 */
public record SpreadChartData(
        String shareTicker,
        String futureTicker,
        int shareLot,
        BigDecimal futureLot,
        List<String> labels,
        List<Double> share,
        List<Double> future,
        List<Double> spread
) {
}