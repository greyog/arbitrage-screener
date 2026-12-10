package com.github.tink_api_with_charts.screener;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Веб-интерфейс скринера: страница с таблицей спредов, JSON для обновления
 * каждые 5 секунд, сохранение вручную заполненного дивиденда и страница
 * графика спреда на 1-минутном таймфрейме.
 */
@Controller
public class SpreadController {

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.of("Europe/Moscow"));

    private final SpreadScreenerService screenerService;
    private final SpreadChartService chartService;

    public SpreadController(SpreadScreenerService screenerService, SpreadChartService chartService) {
        this.screenerService = screenerService;
        this.chartService = chartService;
    }

    @GetMapping("/spreads")
    public String spreads(Model model) {
        model.addAttribute("spreads", screenerService.getLatestSpreads());
        model.addAttribute("lastUpdatedStr", TIME_FORMAT.format(screenerService.getLastUpdated()));
        return "spreads";
    }

    @GetMapping("/api/spreads")
    @ResponseBody
    public List<SpreadInfo> apiSpreads() {
        return screenerService.getLatestSpreads();
    }

    @GetMapping("/spread/{ticker}")
    public String spread(@PathVariable String ticker, Model model) {
        var pair = screenerService.getPairInfo(ticker);
        if (pair.isEmpty()) {
            return "redirect:/spreads";
        }
        model.addAttribute("pair", pair.get());
        return "spread";
    }

    @GetMapping(value = "/spread/{ticker}/data")
    @ResponseBody
    public SpreadChartData spreadData(@PathVariable String ticker) {
        return chartService.getSpreadData(ticker);
    }

    @PostMapping("/api/spreads/dividend")
    @ResponseBody
    public Map<String, Object> updateDividend(@RequestParam String shareTicker,
                                              @RequestParam(required = false) BigDecimal dividend) {
        screenerService.setDividend(shareTicker, dividend);
        Map<String, Object> result = new HashMap<>();
        result.put("shareTicker", shareTicker);
        result.put("dividend", dividend);
        result.put("saved", true);
        return result;
    }
}