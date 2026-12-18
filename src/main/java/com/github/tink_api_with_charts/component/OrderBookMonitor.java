package com.github.tink_api_with_charts.component;

import com.github.tink_api_with_charts.cinfiguration.TradingProperties;
import com.github.tink_api_with_charts.component.instrument.InstrumentsInfo;
import com.github.tink_api_with_charts.entity.PairState;
import com.github.tink_api_with_charts.screener.SpreadInfo;
import com.github.tink_api_with_charts.screener.service.SseService;
import com.github.tink_api_with_charts.service.SpreadHistoryService;
import jakarta.annotation.PostConstruct;
import lombok.Getter;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;
import ru.tinkoff.piapi.contract.v1.Future;
import ru.tinkoff.piapi.contract.v1.InstrumentType;
import ru.tinkoff.piapi.contract.v1.Order;
import ru.tinkoff.piapi.contract.v1.OrderBook;
import ru.tinkoff.piapi.contract.v1.OrderBookType;
import ru.tinkoff.piapi.contract.v1.Share;
import ru.ttech.piapi.core.helpers.NumberMapper;
import ru.ttech.piapi.core.helpers.TimeMapper;
import ru.ttech.piapi.core.impl.marketdata.MarketDataStreamManager;
import ru.ttech.piapi.core.impl.marketdata.subscription.Instrument;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class OrderBookMonitor {

    public static final BigDecimal THRESHOLD_PROFIT = BigDecimal.valueOf(0.22);
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(OrderBookMonitor.class);

    private static final long SECONDS_IN_YEAR = 365 * 24 * 60 * 60;
    public static final ZoneId ZONE_ID = ZoneId.of("Europe/Moscow");
    public static final LocalTime SESSION_1_START = LocalTime.of(7, 0, 0);
    public static final LocalTime SESSION_1_END = LocalTime.of(18, 53, 0);
    public static final LocalTime SESSION_2_START = LocalTime.of(19, 0, 1);
    public static final LocalTime SESSION_2_END = LocalTime.of(23, 49, 59);

    private final MarketDataStreamManager marketDataStreamManager;
    private final SpreadHistoryService spreadHistoryService;
    private final TradingProperties properties;
    private final InstrumentsInfo instrumentsInfo;
    private final SseService sseService;

    private static final BigDecimal FUTURE_FEE_FRAC = BigDecimal.valueOf(0.00025);
    private static final BigDecimal SHARE_FEE_FRAC = BigDecimal.valueOf(0.0004);

    /**
     * Состояние по каждой паре инструментов
     * Ключ: имя пары (например, "SBER-SBERF")
     */
    private final Map<String, PairState> pairStates = new ConcurrentHashMap<>();
    @Getter
    private final Map<String, SpreadInfo> pairSpreadInfo = new ConcurrentHashMap<>();

    /**
     * Маппинг UID инструмента на имя пары
     * Ключ: UID инструмента (акции или фьючерса)
     * Значение: имя пары
     */
    private final Map<String, List<String>> uidToPairNames = new ConcurrentHashMap<>(); // todo
    private final Set<String> futureUids = new HashSet<>();
    private final Set<String> shareUids = new HashSet<>();

    public OrderBookMonitor(MarketDataStreamManager marketDataStreamManager,
                            SpreadHistoryService spreadHistoryService,
                            TradingProperties properties,
                            InstrumentsInfo instrumentsInfo,
                            SseService sseService
    ) {
        this.marketDataStreamManager = marketDataStreamManager;
        this.spreadHistoryService = spreadHistoryService;
        this.properties = properties;
        this.instrumentsInfo = instrumentsInfo;
        this.sseService = sseService;
    }

    @PostConstruct
    public void startMonitoring() {
        log.info("properties {}", properties);

        // Инициализируем пары из конфига
        Set<Instrument> instruments = new HashSet<>();

        for (String pair : properties.getPairs()) {
            String[] splittedPair = pair.split("-");
            String shareTicker = splittedPair[0];
            String futureTicker = splittedPair[1];
            Share share = instrumentsInfo.findShare(shareTicker);
            Future future = instrumentsInfo.findFuture(futureTicker);
            log.info("Добавление пары: {} , акция: {} (uid: {}), фьючерс: {} (uid: {})", pair,
                    shareTicker, share.getUid(),
                    futureTicker, future.getUid());

            BigDecimal futureLot = NumberMapper.quotationToBigDecimal(future.getBasicAssetSize())
                    .setScale(1, RoundingMode.HALF_UP);
            BigDecimal futureMargin = NumberMapper.moneyValueToBigDecimal(future.getInitialMarginOnSell())
                    .max(NumberMapper.moneyValueToBigDecimal(future.getInitialMarginOnBuy()))
                    .setScale(2, RoundingMode.HALF_UP);
            Instant futureExpirationInstant = TimeMapper.timestampToInstant(future.getExpirationDate());
            LocalDate futureExpirationDate = LocalDate.ofInstant(futureExpirationInstant, ZONE_ID);
            BigDecimal dividendWithinFutureLife = properties.getTickerParams().stream()
                    .filter(tickerParam -> tickerParam.getTicker().equals(shareTicker))
                    .filter(tickerParam -> !tickerParam.getDividendDate().isAfter(futureExpirationDate))
                    .map(TradingProperties.TickerParam::getDividend)
                    .findFirst()
                    .orElse(BigDecimal.ZERO)
                    .setScale(2, RoundingMode.HALF_UP);

            // Создаём состояние для пары
            PairState state = new PairState(pair,
                    future.getTicker(),
                    future.getUid(),
                    futureExpirationInstant,
                    futureLot,
                    futureMargin,
                    share.getTicker(),
                    share.getUid(),
                    BigDecimal.valueOf(share.getLot()),
                    dividendWithinFutureLife);
            pairStates.put(pair, state);

//            pairLots.put(pair, pair.getFutureLot());
            futureUids.add(future.getUid());
            shareUids.add(share.getUid());

            // Маппим UID на имя пары
            List<String> pairsWithShare = uidToPairNames.getOrDefault(share.getUid(), new ArrayList<>());
            pairsWithShare.add(pair);
            uidToPairNames.put(share.getUid(), pairsWithShare);
            List<String> pairsWithFuture = uidToPairNames.getOrDefault(future.getUid(), new ArrayList<>());
            pairsWithFuture.add(pair);
            uidToPairNames.put(future.getUid(), pairsWithFuture);

            // Добавляем инструменты в подписку
            instruments.add(new Instrument(share.getUid(), 10, OrderBookType.ORDERBOOK_TYPE_ALL));
            instruments.add(new Instrument(future.getUid(), 10, OrderBookType.ORDERBOOK_TYPE_ALL));
        }
        log.info("Всего добавлено {} пар инструментов", properties.getPairs().size());
        // Подписываемся на стаканы
        marketDataStreamManager.subscribeOrderBooks(instruments, orderBookWrapper ->
                updateOrderBook(orderBookWrapper.getOriginal())
        );
        log.info("Запуск мониторинга стакана для инструментов");
        marketDataStreamManager.start();
        log.info("Мониторинг стакана запущен для {} инструментов", instruments.size());

    }

    private void updateOrderBook(OrderBook orderBook) {
        if (orderBook.getBidsCount() == 0 || orderBook.getAsksCount() == 0) {
            log.warn("Стакан для {} пуст", orderBook.getInstrumentUid());
            return;
        }

        Order bestBid = orderBook.getBids(0);
        Order bestAsk = orderBook.getAsks(0);

        BigDecimal bestBidPrice = NumberMapper.quotationToBigDecimal(bestBid.getPrice()).stripTrailingZeros();
        BigDecimal bestAskPrice = NumberMapper.quotationToBigDecimal(bestAsk.getPrice()).stripTrailingZeros();
        long bestBidVolume = bestBid.getQuantity();
        long bestAskVolume = bestAsk.getQuantity();

        String instrumentUid = orderBook.getInstrumentUid();
        List<String> pairNames = uidToPairNames.get(instrumentUid);

        pairNames.forEach(pairName -> {
            if (pairName == null) {
                log.warn("Получен стакан для неизвестного инструмента: {}", instrumentUid);
                return;
            }

            PairState state = pairStates.get(pairName);
            if (state == null) {
                log.warn("Не найдено состояние для пары: {}", pairName);
                return;
            }

            boolean updated = false;
            if (futureUids.contains(instrumentUid)) {
                updated = state.update(InstrumentType.INSTRUMENT_TYPE_FUTURES, bestBidPrice, bestAskPrice, bestBidVolume, bestAskVolume);
            } else {
                updated = state.update(InstrumentType.INSTRUMENT_TYPE_SHARE, bestBidPrice, bestAskPrice, bestBidVolume, bestAskVolume);
            }

            // Проверяем, есть ли данные по обоим инструментам пары
            if (updated && state.hasBothInstruments()) {
                // Сохраняем спред в БД
//            spreadHistoryService.saveSpreadData(
//                    pairName,
//                    state.getShareBid(),
//                    state.getShareAsk(),
//                    state.getFutureBid(),
//                    state.getFutureAsk(),
//                    futureLot
//            );

                // Логируем спред
                SpreadInfo spreadInfo = computeSpread(state);
                sseService.broadcastRowUpdate(spreadInfo);
                pairSpreadInfo.put(pairName, spreadInfo);
                if (spreadInfo != null && spreadInfo.marketProfitFactorToExpire() != null
                    && spreadInfo.marketProfitFactorToExpire().compareTo(THRESHOLD_PROFIT) > 0) {
//                log.info("{}", spreadInfo);
                }
            }
        });

    }

    private SpreadInfo computeSpread(PairState pairState) {
        long secondsToExpiration = pairState.getFutureExpirationTimestamp()
                .minusSeconds(Instant.now().getEpochSecond())
                .getEpochSecond();
        if (secondsToExpiration <= 0) {
            return null;
        }
        long daysToExpiration = secondsToExpiration / 60 / 60 / 24;
        BigDecimal expMultiplier = BigDecimal.valueOf(SECONDS_IN_YEAR / (double) secondsToExpiration);
        BigDecimal dividendAfterNdfl = pairState.getDividend().multiply(BigDecimal.valueOf(0.87));
        BigDecimal shareValuePerFutureWithDividend = pairState.getShareAsk()
                .subtract(dividendAfterNdfl)
                .multiply(pairState.getShareLot())
                .multiply(pairState.getShareLotPerFuture())
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal shareValuePerFuture = pairState.getShareAsk()
                .multiply(pairState.getShareLot())
                .multiply(pairState.getShareLotPerFuture())
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal marketProfitFactorToExpire = pairState.getFutureBid()
                .divide(shareValuePerFuture, 9, RoundingMode.HALF_UP)
                .subtract(BigDecimal.ONE)
                .multiply(expMultiplier)
                .setScale(4, RoundingMode.HALF_UP);
        BigDecimal marketProfitFactorToExpireWithDividend = pairState.getFutureBid()
                .divide(shareValuePerFutureWithDividend, 9, RoundingMode.HALF_UP)
                .subtract(BigDecimal.ONE)
                .multiply(expMultiplier)
                .setScale(4, RoundingMode.HALF_UP);
        BigDecimal limitProfitFactorToExpire = pairState.getFutureAsk()
                .divide(shareValuePerFuture, 9, RoundingMode.HALF_UP)
                .subtract(BigDecimal.ONE)
                .multiply(expMultiplier)
                .setScale(4, RoundingMode.HALF_UP);
        BigDecimal limitProfitFactorToExpireWithDividend = pairState.getFutureAsk()
                .divide(shareValuePerFutureWithDividend, 9, RoundingMode.HALF_UP)
                .subtract(BigDecimal.ONE)
                .multiply(expMultiplier)
                .setScale(4, RoundingMode.HALF_UP);

        BigDecimal enterShareFee = pairState.getShareTicker().equals("T") ? BigDecimal.ZERO
                : shareValuePerFuture.multiply(SHARE_FEE_FRAC);
        BigDecimal enterFutureFee = pairState.getFutureAsk().multiply(FUTURE_FEE_FRAC);
        BigDecimal enterFee = enterShareFee.add(enterFutureFee);
        BigDecimal marketProfitValueToExpire = pairState.getFutureBid()
//                .subtract(shareValuePerFuture);
                .subtract(shareValuePerFutureWithDividend);
        BigDecimal marketProfitValueToExpireWithFee = pairState.getFutureBid()
//                .subtract(shareValuePerFuture)
                .subtract(shareValuePerFutureWithDividend)
                .subtract(enterFee)
                .subtract(enterShareFee); // на экспирацию фьюч сгорает, сделка (и комиссия) происходит с акцией
        BigDecimal limitProfitValueToExpireWithFee = pairState.getFutureAsk()
//                .subtract(shareValuePerFuture)
                .subtract(shareValuePerFutureWithDividend)
                .subtract(enterFee)
                .subtract(enterShareFee); // на экспирацию фьюч сгорает, сделка (и комиссия) происходит с акцией
        BigDecimal marketAprToExpireWithFee = pairState.getFutureBid()
//                .subtract(shareValuePerFuture)
                .subtract(shareValuePerFutureWithDividend)
                .subtract(enterFee)
                .subtract(enterShareFee) // на экспирацию фьюч сгорает, сделка (и комиссия) происходит с акцией
//                .divide(shareValuePerFuture, 9, RoundingMode.HALF_UP)
                .divide(shareValuePerFutureWithDividend, 9, RoundingMode.HALF_UP)
                .multiply(expMultiplier)
                .setScale(4, RoundingMode.HALF_UP);
        BigDecimal limitAprToExpireWithFee = pairState.getFutureAsk()
//                .subtract(shareValuePerFuture)
                .subtract(shareValuePerFutureWithDividend)
                .subtract(enterFee)
                .subtract(enterShareFee) // на экспирацию фьюч сгорает, сделка (и комиссия) происходит с акцией
//                .divide(shareValuePerFuture, 9, RoundingMode.HALF_UP)
                .divide(shareValuePerFutureWithDividend, 9, RoundingMode.HALF_UP)
                .multiply(expMultiplier)
                .setScale(4, RoundingMode.HALF_UP);


        SpreadInfo spread = new SpreadInfo(
                pairState.getPairName(),
                pairState.getShareTicker(),
                pairState.getShareLot().intValue(),
                pairState.getFutureTicker(),
                pairState.getFutureLot().intValue(),
                pairState.getShareLotPerFuture(),
                pairState.getFutureMargin(),
                pairState.getShareAsk(),
                shareValuePerFuture,
                pairState.getFutureBid(),
                marketProfitFactorToExpire,
                daysToExpiration,
                pairState.getDividend(), null, null,
                marketProfitFactorToExpireWithDividend,
                pairState.getFutureAsk(),
                limitProfitFactorToExpire,
                limitProfitFactorToExpireWithDividend,
                marketProfitValueToExpire,
                enterFee,
                marketProfitValueToExpireWithFee,
                limitProfitValueToExpireWithFee,
                marketAprToExpireWithFee,
                limitAprToExpireWithFee
        );

//        BigDecimal calcGross = calculatedGrossDividends.get(share.getTicker());
//        if (calcGross != null) {
//            BigDecimal calcNet = calcGross.multiply(NDFL_FACTOR).setScale(2, RoundingMode.HALF_UP);
//            spread.setDividendCalcGross(calcGross);
//            spread.setDividendCalcNet(calcNet);
//            // Прибыль к экспирации с учётом дивиденда (net, уже после НДФЛ)
//            BigDecimal netPerFuture = calcNet.multiply(futureLot);
//            spread.setProfitFactorWithDividend(
//                    bestFutureBid.get().add(netPerFuture)
//                            .divide(shareValuePerFuture, 9, RoundingMode.HALF_UP)
//                            .subtract(BigDecimal.ONE)
//                            .multiply(expMultiplier)
//                            .setScale(4, RoundingMode.HALF_UP));
//        }
        return spread;
    }

    private @NotNull BigDecimal calcFutureFee(BigDecimal price, int lot) {
        return price
                .multiply(BigDecimal.valueOf(lot))
                .multiply(FUTURE_FEE_FRAC);
    }

    private @NotNull BigDecimal calcShareFee(BigDecimal price, int lot) {
        return price
                .multiply(BigDecimal.valueOf(lot))
                .multiply(SHARE_FEE_FRAC);
    }

    private boolean checkTradingTime() {
        // Получаем текущее время в московском часовом поясе
        LocalTime currentTime = LocalTime.now(ZONE_ID);
        // Проверяем торговые сессии
        boolean tradingSession1 = !currentTime.isBefore(SESSION_1_START) &&
                                  !currentTime.isAfter(SESSION_1_END);
        boolean tradingSession2 = !currentTime.isBefore(SESSION_2_START) &&
                                  !currentTime.isAfter(SESSION_2_END);

        return tradingSession1 || tradingSession2;
    }

}
