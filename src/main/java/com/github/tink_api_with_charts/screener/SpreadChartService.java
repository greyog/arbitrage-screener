package com.github.tink_api_with_charts.screener;

import com.google.protobuf.Timestamp;
import org.springframework.stereotype.Service;
import ru.tinkoff.piapi.contract.v1.CandleInterval;
import ru.tinkoff.piapi.contract.v1.GetCandlesRequest;
import ru.tinkoff.piapi.contract.v1.GetCandlesResponse;
import ru.tinkoff.piapi.contract.v1.MarketDataServiceGrpc;
import ru.ttech.piapi.core.connector.ServiceStubFactory;
import ru.ttech.piapi.core.connector.resilience.ResilienceConfiguration;
import ru.ttech.piapi.core.connector.resilience.ResilienceSyncStubWrapper;
import ru.ttech.piapi.core.helpers.NumberMapper;
import ru.ttech.piapi.core.helpers.TimeMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Данные графика спреда пары акция-фьючерс на 1-минутном таймфрейме.
 * Берёт историю 1-минутных свечей по акции и фьючерсу из API и считает
 * спред как {@code цена фьючерса - цена акции × лот фьючерса}.
 * Возвращает данные для отрисовки Chart.js на клиенте.
 */
@Service
public class SpreadChartService {

    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(SpreadChartService.class);

    private static final int HISTORY_DAYS = 3;
    private static final CandleInterval INTERVAL = CandleInterval.CANDLE_INTERVAL_1_MIN;
    private static final int PAGE_HOURS = 6; // ограничение API на число свечей на запрос
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("dd.MM HH:mm").withZone(ZoneId.of("Europe/Moscow"));

    private final SpreadScreenerService screenerService;
    private final ResilienceSyncStubWrapper<MarketDataServiceGrpc.MarketDataServiceBlockingStub> marketDataService;

    public SpreadChartService(SpreadScreenerService screenerService,
                              ServiceStubFactory serviceStubFactory,
                              ResilienceConfiguration resilienceConfiguration) {
        this.screenerService = screenerService;
        this.marketDataService = serviceStubFactory.newResilienceSyncService(
                MarketDataServiceGrpc::newBlockingStub,
                resilienceConfiguration);
    }

    /**
     * Возвращает данные для графика спреда по тикеру акции.
     */
    public SpreadChartData getSpreadData(String shareTicker) {
        var pair = screenerService.getPairInfo(shareTicker).orElseThrow(
                () -> new IllegalArgumentException("Пара не найдена для тикера: " + shareTicker));

        LocalDateTime to = LocalDateTime.now(ZoneOffset.UTC);
        LocalDateTime from = to.minusDays(HISTORY_DAYS);

        Map<Instant, BigDecimal> shareCloses = fetchCloses(pair.shareUid(), from, to);
        Map<Instant, BigDecimal> futureCloses = fetchCloses(pair.futureUid(), from, to);

        List<String> labels = new ArrayList<>();
        List<Double> share = new ArrayList<>();
        List<Double> future = new ArrayList<>();
        List<Double> spread = new ArrayList<>();

        for (Map.Entry<Instant, BigDecimal> entry : futureCloses.entrySet()) {
            Instant instant = entry.getKey();
            BigDecimal shareClose = shareCloses.get(instant);
            if (shareClose == null) {
                continue;
            }
            BigDecimal futureClose = entry.getValue();
            BigDecimal spreadValue = futureClose.subtract(shareClose.multiply(pair.futureLot()))
                    .setScale(2, RoundingMode.HALF_UP);
            labels.add(TIME_FORMAT.format(instant));
            share.add(shareClose.doubleValue());
            future.add(futureClose.doubleValue());
            spread.add(spreadValue.doubleValue());
        }

        return new SpreadChartData(
                pair.shareTicker(), pair.futureTicker(), pair.shareLot(), pair.futureLot(),
                labels, share, future, spread);
    }

    private Map<Instant, BigDecimal> fetchCloses(String uid, LocalDateTime from, LocalDateTime to) {
        Map<Instant, BigDecimal> closes = new TreeMap<>();
        LocalDateTime cursor = from;
        while (cursor.isBefore(to)) {
            LocalDateTime end = cursor.plusHours(PAGE_HOURS);
            if (end.isAfter(to)) {
                end = to;
            }
            try {
                LocalDateTime reqFrom = cursor;
                LocalDateTime reqTo = end;
                GetCandlesResponse response = marketDataService.callSyncMethod(
                        MarketDataServiceGrpc.getGetCandlesMethod(),
                        stub -> stub.getCandles(GetCandlesRequest.newBuilder()
                                .setInstrumentId(uid)
                                .setFrom(toTimestamp(reqFrom))
                                .setTo(toTimestamp(reqTo))
                                .setInterval(INTERVAL)
                                .setCandleSourceType(GetCandlesRequest.CandleSource.CANDLE_SOURCE_INCLUDE_WEEKEND)
                                .build()));
                response.getCandlesList().forEach(candle ->
                        closes.put(TimeMapper.timestampToInstant(candle.getTime()),
                                NumberMapper.quotationToBigDecimal(candle.getClose())));
            } catch (Exception e) {
                log.error("Ошибка загрузки свечей для {} за {}..{}", uid, cursor, end, e);
            }
            cursor = end;
        }
        return closes;
    }

    private Timestamp toTimestamp(LocalDateTime dateTime) {
        Instant instant = dateTime.toInstant(ZoneOffset.UTC);
        return Timestamp.newBuilder()
                .setSeconds(instant.getEpochSecond())
                .setNanos(instant.getNano())
                .build();
    }
}