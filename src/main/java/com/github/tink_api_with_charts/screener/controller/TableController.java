package com.github.tink_api_with_charts.screener.controller;

import com.github.tink_api_with_charts.component.OrderBookMonitor;
import com.github.tink_api_with_charts.screener.SpreadInfo;
import com.github.tink_api_with_charts.screener.service.SseService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Comparator;
import java.util.List;

@Slf4j
@Controller
public class TableController {

    private final SseService sseService;
    private final OrderBookMonitor orderBookMonitor;

    public record TradeActionRequest(String pair, String side) {}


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

    @PostMapping("/trade")
    @ResponseBody
    public ResponseEntity<Void> handleTrade(@RequestBody TradeActionRequest request) {
        log.info("Order triggered -> Symbol: {}, Side: {}", request.pair(), request.side());
        return ResponseEntity.ok().build();
    }

}
