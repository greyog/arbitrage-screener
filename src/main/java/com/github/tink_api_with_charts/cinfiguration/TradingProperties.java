package com.github.tink_api_with_charts.cinfiguration;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "trading.screener")
@Data
public class TradingProperties {
  /**
  * Баланс счёта песочницы
   */
  private long sandboxInitialBalance;

  private List<String> pairs = List.of();

}
