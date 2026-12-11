package com.github.tink_api_with_charts.component;

import org.junit.jupiter.api.Test;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

class GetSharesWithFuturesTest {

    private final Map<String, GetOrderBookResponse> shareOrderBook = new HashMap<>();
    private ResilienceSyncStubWrapper<MarketDataServiceGrpc.MarketDataServiceBlockingStub> marketDataService;
    private static final long SECONDS_IN_YEAR = 365 * 24 * 60 * 60;

    @Test
    void getSharesWithFutures() {
        ScheduledExecutorService scheduledExecutor = Executors.newSingleThreadScheduledExecutor();

        ConnectorConfiguration config = ConnectorConfiguration.loadPropertiesFromFile("config/application.yml");
        ServiceStubFactory serviceStubFactory = ServiceStubFactory.create(config);
        var instrumentsService = serviceStubFactory.newSyncService(InstrumentsServiceGrpc::newBlockingStub);
        marketDataService = serviceStubFactory.newResilienceSyncService(MarketDataServiceGrpc::newBlockingStub,
                ResilienceConfiguration.builder(scheduledExecutor, config).build()
        );

        SharesResponse shares = instrumentsService.getStub().shares(InstrumentsRequest.newBuilder().build());
//        List<Share> list = shares.getInstrumentsList().stream()
//                .filter(Share::getApiTradeAvailableFlag)
//                .filter(share -> SecurityTradingStatus.SECURITY_TRADING_STATUS_NORMAL_TRADING.equals(share.getTradingStatus()))
//                .sorted(Comparator.comparing(Share::getTicker))
//                .limit(1)
//                .peek(share -> System.out.println(share))
//                .toList();

        final BigDecimal[] totalSharesValue = {BigDecimal.ZERO};
        final BigDecimal[] totalFuturesMargin = {BigDecimal.ZERO};

        List<SpreadInfo> spreadInfoList = new ArrayList<>();

        FuturesResponse futures = instrumentsService.getStub().futures(InstrumentsRequest.newBuilder().build());
        List<Future> futureOfSharelist = futures.getInstrumentsList().stream()
//                .filter(future -> "4effa274-4e8f-422c-93ff-04aa34fe8e39".equals(future.getUid()))
                .filter(Future::getApiTradeAvailableFlag)
                .filter(future -> SecurityTradingStatus.SECURITY_TRADING_STATUS_NORMAL_TRADING.equals(future.getTradingStatus()))
                .filter(future -> "TYPE_SECURITY".equals(future.getAssetType()))
                .sorted(Comparator.comparing(Future::getTicker))
//                .limit(1)
//                .forEach(instrument -> System.out.println(
//                        instrument
//                ));
//                .forEach(instrument -> System.out.printf(
//                        "Basic Asset: %s,\t Ticker: %s,\t\t FIGI: %s,\t UID: %s,\t Basic asset size: %s %n",
//                        instrument.getBasicAsset(),
//                        instrument.getTicker(),
//                        instrument.getFigi(),
//                        instrument.getUid(),
//                        NumberMapper.quotationToBigDecimal(instrument.getBasicAssetSize())
//                ))
                .peek(future -> {
                            BigDecimal futureMargin = NumberMapper.moneyValueToBigDecimal(future.getInitialMarginOnSell())
                                    .setScale(2, RoundingMode.HALF_UP);
                            BigDecimal futureLot = NumberMapper.quotationToBigDecimal(future.getBasicAssetSize())
                                    .setScale(1, RoundingMode.HALF_UP);
                            var futureExpDate = TimeMapper.timestampToInstant(future.getExpirationDate());
                            long secondsToExpiration = futureExpDate.minusSeconds(Instant.now().getEpochSecond()).getEpochSecond();
                            long daysToExpiration = secondsToExpiration / 60 / 60 / 24;
                            var expMultiplier = BigDecimal.valueOf(SECONDS_IN_YEAR / (double) secondsToExpiration);
                            shares.getInstrumentsList().stream()
                                    .filter(share -> share.getTicker().equals(future.getBasicAsset()))
                                    .forEach(share -> {
                                        BigDecimal shareLot = BigDecimal.valueOf(share.getLot());
                                        BigDecimal shareLotPerFuture = futureLot.divide(shareLot, 1, RoundingMode.HALF_UP);

                                        var bestShareAsk = getBestShareAsk(share);
                                        var bestFutureBid = getBestFutureBid(future);

                                        if (bestShareAsk.isPresent() && bestFutureBid.isPresent()) {
                                            var shareValuePerFuture = bestShareAsk.get().multiply(shareLot)
                                                    .multiply(shareLotPerFuture)
                                                    .setScale(2, RoundingMode.HALF_UP);
                                            BigDecimal profitFactorToExpire = bestFutureBid.get().divide(shareValuePerFuture, 9, RoundingMode.HALF_UP)
                                                    .subtract(BigDecimal.ONE)
                                                    .multiply(expMultiplier)
                                                    .setScale( 4, RoundingMode.HALF_UP);

                                            if (daysToExpiration == 55) {
                                                totalSharesValue[0] = totalSharesValue[0].add(shareValuePerFuture);
                                                totalFuturesMargin[0] = totalFuturesMargin[0].add(futureMargin);
                                            }

                                            var spreadInfo = new SpreadInfo(
                                                    share.getTicker(), share.getLot(),
                                                    future.getTicker(),
                                                    futureLot,
                                                    shareLotPerFuture,
                                                    futureMargin,
                                                    bestShareAsk.get().setScale(2, RoundingMode.HALF_UP),
                                                    shareValuePerFuture,
                                                    bestFutureBid.get().setScale(2, RoundingMode.HALF_UP),
                                                    profitFactorToExpire,
                                                    daysToExpiration
                                            );
                                            spreadInfoList.add(spreadInfo);
//                                            System.out.println(("Share: %s,\t share lot: %s,\t Future: %s,\t Future lot: %s,\t " +
//                                                                "Share lots per future: %s,\t " +
//                                                                "Future margin: %s,\t " +
//                                                                "Share price: %s,\t " +
//                                                                "Share value per future: %s,\t " +
//                                                                "Future price: %s,\t " +
//                                                                "Profit to expire: %s,\t " +
//                                                                "Days to expire: %s,\t ")
//                                                    .formatted(
//                                                            share.getTicker(), share.getLot(),
//                                                            future.getTicker(),
//                                                            futureLot,
//                                                            shareLotPerFuture,
//                                                            futureMargin,
//                                                            bestShareAsk.get().setScale(2, RoundingMode.HALF_UP),
//                                                            shareValuePerFuture,
//                                                            bestFutureBid.get().setScale(2, RoundingMode.HALF_UP),
//                                                            marketProfitFactorToExpire,
//                                                            daysToExpiration
//                                                    ));
                                        }
                                    });
                            ;

                        }
                )
                .toList();
        ;

        System.out.println("total Shares Value = " + totalSharesValue[0]);
        System.out.println("totalFuturesMargin = " + totalFuturesMargin[0]);

        spreadInfoList.sort((o1, o2) ->
                o2.profitFactorToExpire.compareTo(o1.profitFactorToExpire));
        spreadInfoList.forEach(System.out::println);

    }

    @Test
    void getSharesWithFuturesToYml() {
        ScheduledExecutorService scheduledExecutor = Executors.newSingleThreadScheduledExecutor();

        ConnectorConfiguration config = ConnectorConfiguration.loadPropertiesFromFile("config/application.yml");
        ServiceStubFactory serviceStubFactory = ServiceStubFactory.create(config);
        var instrumentsService = serviceStubFactory.newSyncService(InstrumentsServiceGrpc::newBlockingStub);
        marketDataService = serviceStubFactory.newResilienceSyncService(MarketDataServiceGrpc::newBlockingStub,
                ResilienceConfiguration.builder(scheduledExecutor, config).build()
        );

        SharesResponse shares = instrumentsService.getStub().shares(InstrumentsRequest.newBuilder().build());
//        List<Share> list = shares.getInstrumentsList().stream()
//                .filter(Share::getApiTradeAvailableFlag)
//                .filter(share -> SecurityTradingStatus.SECURITY_TRADING_STATUS_NORMAL_TRADING.equals(share.getTradingStatus()))
//                .sorted(Comparator.comparing(Share::getTicker))
//                .limit(1)
//                .peek(share -> System.out.println(share))
//                .toList();

        final BigDecimal[] totalSharesValue = {BigDecimal.ZERO};
        final BigDecimal[] totalFuturesMargin = {BigDecimal.ZERO};

        List<SpreadInfo> spreadInfoList = new ArrayList<>();

        FuturesResponse futures = instrumentsService.getStub().futures(InstrumentsRequest.newBuilder().build());
        List<Future> futureOfSharelist = futures.getInstrumentsList().stream()
//                .filter(future -> "4effa274-4e8f-422c-93ff-04aa34fe8e39".equals(future.getUid()))
                .filter(Future::getApiTradeAvailableFlag)
                .filter(future -> SecurityTradingStatus.SECURITY_TRADING_STATUS_NORMAL_TRADING.equals(future.getTradingStatus()))
                .filter(future -> "TYPE_SECURITY".equals(future.getAssetType()))
                .sorted(Comparator.comparing(Future::getTicker))
                .peek(future -> {
                            shares.getInstrumentsList().stream()
                                    .filter(share -> share.getTicker().equals(future.getBasicAsset()))
                                    .forEach(share -> {
                                        System.out.println(" - %s-%s".formatted(share.getTicker(), future.getTicker()));
                                    });
                            ;

                        }
                )
                .toList();
        ;

    }

    private record SpreadInfo(String shareTicker,
                              int shareLot,
                              String futureTicker,
                              BigDecimal futureLot,
                              BigDecimal shareLotPerFuture,
                              BigDecimal futureMargin,
                              BigDecimal shareAsk,
                              BigDecimal shareValuePerFuture,
                              BigDecimal futureBid,
                              BigDecimal profitFactorToExpire,
                              long daysToExpiration
    ) {}

    private Optional<BigDecimal> getBestShareAsk(Share share) {
        var shareOrderBook = getOrderBook(share.getUid());
        Optional<BigDecimal> min = shareOrderBook.getAsksList().stream()
                .map(Order::getPrice)
                .map(NumberMapper::quotationToBigDecimal)
                .min(BigDecimal::compareTo);
        return min;
    }

    private Optional<BigDecimal> getBestFutureBid(Future future) {
        var futureOrderBook = getOrderBook(future.getUid());
        Optional<BigDecimal> max = futureOrderBook.getBidsList().stream()
                .map(Order::getPrice)
                .map(NumberMapper::quotationToBigDecimal)
                .max(BigDecimal::compareTo);
        return max;
    }

    private GetOrderBookResponse getOrderBook(String instrumentId) {
//        return shareOrderBook.computeIfAbsent(instrumentId, s ->
        return marketDataService.callSyncMethod(MarketDataServiceGrpc.getGetOrderBookMethod(),
                stub -> stub.getOrderBook(GetOrderBookRequest.newBuilder()
                        .setInstrumentId(instrumentId)
                        .setDepth(50)
                        .build())

        );
    }

}