package com.github.tink_api_with_charts.screener.controller;

import com.github.tink_api_with_charts.component.OrderBookMonitor;
import com.github.tink_api_with_charts.screener.SpreadInfo;
import com.github.tink_api_with_charts.screener.service.SseService;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Comparator;
import java.util.List;

@Controller
public class TableController {

    private final SseService sseService;
    private final OrderBookMonitor orderBookMonitor;

    public TableController(SseService sseService, OrderBookMonitor orderBookMonitor) {
        this.sseService = sseService;
        this.orderBookMonitor = orderBookMonitor;
    }

    @GetMapping("/")
    public String index(Model model) {
        List<SpreadInfo> values = orderBookMonitor.getPairSpreadInfo().values()
                .stream().sorted(Comparator.comparing(SpreadInfo::pair))
                .toList();
        model.addAttribute("rows", values);
        return "index";
    }

    @GetMapping(value = "/stream-rows", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamRows() {
        return sseService.subscribe();
    }
}
