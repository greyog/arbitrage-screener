package com.github.tink_api_with_charts.screener;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.math.BigDecimal;

/**
 * Результат скрининга арбитражной пары акция-фьючерс.
 * Поля соответствуют расчётам из GetSharesWithFuturesTest.SpreadInfo,
 * дополнительно добавлено поле {@code dividend} для ручного заполнения.
 */
@Data
@AllArgsConstructor
public class SpreadInfo {

    private String pair;
    private String shareTicker;
    private int shareLot;
    private String futureTicker;
    private int futureLot;
    private BigDecimal shareLotPerFuture;
    private BigDecimal futureMargin;
    private BigDecimal shareAsk;
    private BigDecimal shareValuePerFuture;
    private BigDecimal futureBid;
    private BigDecimal profitFactorToExpire;
    private long daysToExpiration;
    private BigDecimal dividend;
    private BigDecimal dividendCalcGross;
    private BigDecimal dividendCalcNet;
    private BigDecimal profitFactorWithDividend;
    private BigDecimal futureAsk;

}