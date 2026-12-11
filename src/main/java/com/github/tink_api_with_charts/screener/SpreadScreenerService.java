package com.github.tink_api_with_charts.screener;

import com.github.tink_api_with_charts.screener.component.DividendsComponent;
import com.github.tink_api_with_charts.screener.constant.DividendDto;
import com.github.tink_api_with_charts.utils.NumberUtils;
import jakarta.annotation.PostConstruct;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import ru.tinkoff.piapi.contract.v1.Future;
import ru.tinkoff.piapi.contract.v1.FuturesResponse;
import ru.tinkoff.piapi.contract.v1.GetOrderBookRequest;
import ru.tinkoff.piapi.contract.v1.GetOrderBookResponse;
import ru.tinkoff.piapi.contract.v1.InstrumentsRequest;
import ru.tinkoff.piapi.contract.v1.InstrumentsServiceGrpc;
import ru.tinkoff.piapi.contract.v1.MarketDataServiceGrpc;
import ru.tinkoff.piapi.contract.v1.Order;
import ru.tinkoff.piapi.contract.v1.SecurityTradingStatus;
import ru.tinkoff.piapi.contract.v1.Share;
import ru.tinkoff.piapi.contract.v1.SharesResponse;
import ru.ttech.piapi.core.connector.ConnectorConfiguration;
import ru.ttech.piapi.core.connector.ServiceStubFactory;
import ru.ttech.piapi.core.connector.resilience.ResilienceConfiguration;
import ru.ttech.piapi.core.connector.resilience.ResilienceSyncStubWrapper;
import ru.ttech.piapi.core.helpers.NumberMapper;
import ru.ttech.piapi.core.helpers.TimeMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Скринер арбитражных пар акция-фьючерс.
 * <p>
 * Логика расчёта повторяет {@code GetSharesWithFuturesTest}. Каждые 5 секунд для каждой
 * сопоставленной пары запрашивается стакан (sync API) и вычисляется спред/прибыль к экспирации.
 * Результат сохраняется в БД и выставляется для отображения в веб-интерфейсе.
 */
@Service
public class SpreadScreenerService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(SpreadScreenerService.class);
    private static final long SECONDS_IN_YEAR = 365 * 24 * 60 * 60;
    private static final BigDecimal NDFL_FACTOR = BigDecimal.valueOf(0.87);

    private final ServiceStubFactory serviceStubFactory;
    private final ScreenerPersistenceService persistenceService;
    private final DividendsComponent dividendsComponent;
    private final ResilienceSyncStubWrapper<MarketDataServiceGrpc.MarketDataServiceBlockingStub> marketDataService;

    private List<Future> futures = List.of();
    private Map<String, Share> shareByTicker = Map.of();
    private Set<Share> shareWithFuture = new HashSet<>();
    private List<MatchedPair> pairs = List.of();
    private Map<String, BigDecimal> dividends = new HashMap<>();
    // Расчётные дивиденды (gross, dividendNet) по акциям, выплачиваемые до экспирации фьючерса
    private volatile Map<String, BigDecimal> calculatedGrossDividends = Map.of();

    // Последний рассчитанный спред по каждому тикеру акции + кэш отсортированного списка
    private final Map<String, SpreadInfo> latestByTicker = new ConcurrentHashMap<>();
    private volatile List<SpreadInfo> latest = List.of();
    private volatile Instant lastUpdated = Instant.EPOCH;

    public SpreadScreenerService(ServiceStubFactory serviceStubFactory,
                                 ScreenerPersistenceService persistenceService,
                                 DividendsComponent dividendsComponent,
                                 ConnectorConfiguration config,
                                 ResilienceConfiguration resilienceConfiguration) {
        this.serviceStubFactory = serviceStubFactory;
        this.persistenceService = persistenceService;
        this.dividendsComponent = dividendsComponent;
        this.marketDataService = serviceStubFactory.newResilienceSyncService(
                MarketDataServiceGrpc::newBlockingStub,
                resilienceConfiguration);
    }

    @PostConstruct
    public void init() {
        dividends = persistenceService.loadDividends();
        loadInstruments();
        loadDividends();
    }

    private void loadInstruments() {
        try {
            var instrumentsService = serviceStubFactory.newSyncService(InstrumentsServiceGrpc::newBlockingStub);
            SharesResponse sharesResponse = instrumentsService.getStub().shares(InstrumentsRequest.newBuilder().build());
            FuturesResponse futuresResponse = instrumentsService.getStub().futures(InstrumentsRequest.newBuilder().build());

            shareByTicker = sharesResponse.getInstrumentsList().stream()
                    .collect(Collectors.toMap(Share::getTicker, s -> s, (a, b) -> a));

            futures = futuresResponse.getInstrumentsList().stream()
                    .filter(Future::getApiTradeAvailableFlag)
                    .filter(f -> SecurityTradingStatus.SECURITY_TRADING_STATUS_NORMAL_TRADING.equals(f.getTradingStatus()))
                    .filter(f -> "TYPE_SECURITY".equals(f.getAssetType()))
                    .collect(Collectors.toList());

            pairs = futures.stream()
                    .filter(f -> shareByTicker.containsKey(f.getBasicAsset()))
                    .map(f -> {
                        Share share = shareByTicker.get(f.getBasicAsset());
                        shareWithFuture.add(share);
                        return new MatchedPair(f, share);
                    })
                    .collect(Collectors.toList());

            log.info("Скринер: акций={}, фьючерсов={}, пар={}",
                    shareByTicker.size(), futures.size(), pairs.size());
        } catch (Exception e) {
            log.error("Ошибка при загрузке инструментов скринера", e);
        }
    }

    /**
     * Загрузка/обновление расчётных дивидендов, исходя из метки времени в БД:
     * если данные свежие (обновлялись менее часа назад) — берём из БД,
     * иначе перечитываем из API и сохраняем с новой меткой времени.
     * Запускается при первом старте (init) и далее раз в час.
     */
    @Scheduled(fixedRate = 3_600_000, initialDelay = 3_600_000)
    public void loadDividends() {
        try {
            Optional<LocalDateTime> lastUpdated = persistenceService.getDividendsLastUpdated();
            boolean stale = lastUpdated.isEmpty()
                    || lastUpdated.get().isBefore(LocalDateTime.now().minusHours(1));

            Map<String, BigDecimal> dividends;
            if (stale) {
                List<DividendDto> fetched = fetchDividendsFromApi();
                persistenceService.saveCalculatedDividends(fetched);
                dividends = fetched.stream().collect(Collectors.toMap(
                        DividendDto::share_ticker, DividendDto::dividend, (a, b) -> a));
                log.info("Скринер: расчётные дивиденды обновлены из API ({} акций)", fetched.size());
            } else {
                dividends = persistenceService.loadCalculatedDividendsMap();
                log.info("Скринер: расчётные дивиденды загружены из БД ({} акций)", dividends.size());
            }
            calculatedGrossDividends = dividends;
        } catch (Exception e) {
            log.error("Ошибка при обновлении расчётных дивидендов", e);
        }
    }

    /**
     * Запрашивает у API дивиденды акций с датой отсечки между сегодня и экспирацией фьючерса
     * и суммирует их по каждой акции (dividendNet).
     */
    private List<DividendDto> fetchDividendsFromApi() {
        List<DividendDto> result = new ArrayList<>();
        LocalDate today = LocalDate.now();
        // Для каждой акции — дата экспирации её собственного фьючерса (самая ранняя при нескольких):
        // дивиденд из API учитывается только если дата последней покупки раньше этой экспирации
        Map<String, LocalDate> expirationByTicker = new HashMap<>();
        for (MatchedPair p : pairs) {
            Future future = p.future;
            if (!future.getFuturesType().equals("DELIVERY_TYPE_PHYSICAL_DELIVERY")) {
                continue;
            }
            LocalDate exp = NumberUtils.toLocalDate(future.getExpirationDate());
            expirationByTicker.merge(p.share.getTicker(), exp,
                    (a, b) -> a.isBefore(b) ? a : b);
        }
        for (Share share : shareWithFuture) {
            LocalDate shareExpiry = expirationByTicker.get(share.getTicker());
            if (shareExpiry == null) {
                continue;
            }
            Map<LocalDate, BigDecimal> byDate = dividendsComponent.getDateToDividendsMap(
                    share.getUid(), today, shareExpiry);
            byDate.forEach((key, value) -> {
                if (key.isBefore(shareExpiry)) {
                    DividendDto dto = new DividendDto(share.getTicker(), value, key, LocalDateTime.now());
                    result.add(dto);
                }
            });
        }
        return result;
    }

//    @Scheduled(fixedRate = 5000, initialDelay = 2000)
//    public void updateSpreads() {
//        try {
//            List<SpreadInfo> computed = new ArrayList<>(pairs.size());
//            for (MatchedPair p : pairs) {
//                SpreadInfo spread = computeSpread(p);
//                if (spread != null) {
//                    spread.setDividend(dividends.get(p.share().getTicker()));
//                    computed.add(spread);
//                }
//            }
////            computed.sort(Comparator.comparing(
////                    SpreadInfo::getProfitFactorToExpire,
////                    Comparator.nullsLast(Comparator.reverseOrder())));
//
//            latest = computed;
//            latestByTicker.clear();
//            for (SpreadInfo s : computed) {
//                latestByTicker.put(s.getShareTicker(), s);
//            }
//            lastUpdated = Instant.now();
//
//            persistenceService.saveSnapshot(computed);
//        } catch (Exception e) {
//            log.error("Ошибка при обновлении спредов", e);
//        }
//    }

    private SpreadInfo computeSpread(MatchedPair p) {
        Share share = p.share();
        Future future = p.future();

        BigDecimal futureLot = NumberMapper.quotationToBigDecimal(future.getBasicAssetSize())
                .setScale(1, RoundingMode.HALF_UP);
        BigDecimal shareLot = BigDecimal.valueOf(share.getLot());
        BigDecimal shareLotPerFuture = futureLot.divide(shareLot, 1, RoundingMode.HALF_UP);

        Optional<BigDecimal> bestShareAsk = getBestShareAsk(share);
        Optional<BigDecimal> bestFutureBid = getBestFutureBid(future);
        Optional<BigDecimal> bestFutureAsk = getBestFutureAsk(future);
        if (bestShareAsk.isEmpty() || bestFutureBid.isEmpty() || bestFutureAsk.isEmpty()) {
            return null;
        }

        BigDecimal futureMargin = NumberMapper.moneyValueToBigDecimal(future.getInitialMarginOnSell())
                .setScale(2, RoundingMode.HALF_UP);
        long secondsToExpiration = TimeMapper.timestampToInstant(future.getExpirationDate())
                .minusSeconds(Instant.now().getEpochSecond())
                .getEpochSecond();
        if (secondsToExpiration <= 0) {
            return null;
        }
        long daysToExpiration = secondsToExpiration / 60 / 60 / 24;
        BigDecimal expMultiplier = BigDecimal.valueOf(SECONDS_IN_YEAR / (double) secondsToExpiration);

        BigDecimal shareValuePerFuture = bestShareAsk.get().multiply(shareLot)
                .multiply(shareLotPerFuture)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal profitFactorToExpire = bestFutureBid.get().divide(shareValuePerFuture, 9, RoundingMode.HALF_UP)
                .subtract(BigDecimal.ONE)
                .multiply(expMultiplier)
                .setScale(4, RoundingMode.HALF_UP);

        SpreadInfo spread = null;
//                new SpreadInfo(
//                share.getTicker() + "-" + future.getTicker(),
//                share.getTicker(),
//                share.getLot(),
//                future.getTicker(),
//                futureLot.intValue(),
//                shareLotPerFuture,
//                futureMargin,
//                bestShareAsk.get().setScale(2, RoundingMode.HALF_UP),
//                shareValuePerFuture,
//                bestFutureBid.get().setScale(2, RoundingMode.HALF_UP),
//                marketProfitFactorToExpire,
//                daysToExpiration,
//                null, null, null, null,
//                bestFutureAsk.get().setScale(2, RoundingMode.HALF_UP),
//                null);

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

    private Optional<BigDecimal> getBestShareAsk(Share share) {
        var orderBook = getOrderBook(share.getUid());
        return orderBook.getAsksList().stream()
                .map(Order::getPrice)
                .map(NumberMapper::quotationToBigDecimal)
                .min(BigDecimal::compareTo);
    }

    private Optional<BigDecimal> getBestFutureBid(Future future) {
        var orderBook = getOrderBook(future.getUid());
        return orderBook.getBidsList().stream()
                .map(Order::getPrice)
                .map(NumberMapper::quotationToBigDecimal)
                .max(BigDecimal::compareTo);
    }

    private Optional<BigDecimal> getBestFutureAsk(Future future) {
        var orderBook = getOrderBook(future.getUid());
        return orderBook.getAsksList().stream()
                .map(Order::getPrice)
                .map(NumberMapper::quotationToBigDecimal)
                .min(BigDecimal::compareTo);
    }

    private GetOrderBookResponse getOrderBook(String instrumentId) {
        return marketDataService.callSyncMethod(MarketDataServiceGrpc.getGetOrderBookMethod(),
                stub -> stub.getOrderBook(GetOrderBookRequest.newBuilder()
                        .setInstrumentId(instrumentId)
                        .setDepth(50)
                        .build()));
    }

    public List<SpreadInfo> getLatestSpreads() {
        return latest;
    }

    public Instant getLastUpdated() {
        return lastUpdated;
    }

    /**
     * Сохраняет вручную заполненный дивиденд по акции.
     */
    public void setDividend(String shareTicker, BigDecimal dividend) {
        dividends.put(shareTicker, dividend);
        persistenceService.saveDividend(shareTicker, dividend);
        SpreadInfo spread = latestByTicker.get(shareTicker);
//        if (spread != null) {
//            spread.setDividend(dividend);
//        }
    }

    /**
     * Возвращает информацию о паре (акция + фьючерс) для построения графика спреда.
     */
    public Optional<PairInfo> getPairInfo(String shareTicker) {
        return pairs.stream()
                .filter(p -> p.share.getTicker().equals(shareTicker))
                .findFirst()
                .map(p -> new PairInfo(
                        p.share.getTicker(), p.share.getUid(), p.share.getLot(),
                        p.future.getTicker(), p.future.getUid(),
                        NumberMapper.quotationToBigDecimal(p.future.getBasicAssetSize())
                                .setScale(1, RoundingMode.HALF_UP)));
    }

    private record MatchedPair(Future future, Share share) {
    }

    /**
     * Публичная информация о паре акция-фьючерс для отображения/графиков.
     */
    public record PairInfo(String shareTicker, String shareUid, int shareLot,
                           String futureTicker, String futureUid, BigDecimal futureLot) {
    }
}