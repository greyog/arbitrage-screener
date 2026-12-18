package com.github.tink_api_with_charts.cinfiguration;

import lombok.AllArgsConstructor;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@ConfigurationProperties(prefix = "trading.screener")
@Data
public class TradingProperties {
    /**
     * Баланс счёта песочницы
     */
    private long sandboxInitialBalance;

    private List<String> pairs = List.of();

    private List<TickerParam> tickerParams = List.of();

    @Data
    @AllArgsConstructor
    public static final class TickerParam {
        private final String ticker;
        private final BigDecimal dividend;
        private final LocalDate dividendDate;
    }
}
