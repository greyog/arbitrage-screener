package com.github.tink_api_with_charts.screener;

import java.math.BigDecimal;

public record SpreadInfo (

        String pair,
        String shareTicker,
        int shareLot,
        String futureTicker,
        int futureLot,
        BigDecimal shareLotPerFuture,
        BigDecimal futureMargin,
        BigDecimal shareAsk,
        BigDecimal shareValuePerFuture,
        BigDecimal futureBid,
        BigDecimal marketProfitFactorToExpire,
        long daysToExpiration,
        BigDecimal dividend,
        BigDecimal dividendCalcGross,
        BigDecimal dividendCalcNet,
        BigDecimal marketProfitFactorWithDividend,
        BigDecimal futureAsk,
        BigDecimal limitProfitFactorToExpire,
        BigDecimal limitProfitFactorToExpireWithDividend,
        BigDecimal marketProfitValueToExpire,
        BigDecimal enterFee,
        BigDecimal marketProfitValueToExpireWithFee,
        BigDecimal limitProfitValueToExpireWithFee,

        BigDecimal marketAprToExpireWithFee,
        BigDecimal limitAprToExpireWithFee) {
}