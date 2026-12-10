package com.github.tink_api_with_charts.screener.constant;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public record DividendDto(
        String share_ticker,
        BigDecimal dividend,
        LocalDate lastBuyDate,
        LocalDateTime updated_at
) {
}
