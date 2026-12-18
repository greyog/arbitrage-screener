package com.github.tink_api_with_charts.entity;

import lombok.Getter;
import ru.tinkoff.piapi.contract.v1.InstrumentType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Состояние одной пары инструментов
 */
public class PairState {

    // Цены и объёмы по акции
    @Getter
    private BigDecimal shareBid = BigDecimal.ZERO;
    @Getter
    private BigDecimal shareAsk = BigDecimal.ZERO;
    @Getter
    private final AtomicLong shareBidQty = new AtomicLong();
    @Getter
    private final AtomicLong shareAskQty = new AtomicLong();

    // Цены и объёмы по фьючерсу
    @Getter
    private BigDecimal futureBid = BigDecimal.ZERO;
    @Getter
    private BigDecimal futureAsk = BigDecimal.ZERO;
    @Getter
    private final AtomicLong futureBidQty = new AtomicLong();
    @Getter
    private final AtomicLong futureAskQty = new AtomicLong();

    // Флаги наличия данных
    private volatile boolean hasShareData = false;
    private volatile boolean hasFutureData = false;

    @Getter
    private final String pairName;
    @Getter
    private final String futureTicker;
    @Getter
    private final String futureUid;
    @Getter
    private final Instant futureExpirationTimestamp;
    @Getter
    private final BigDecimal futureLot;
    @Getter
    private final BigDecimal futureMargin;
    @Getter
    private final String shareTicker;
    @Getter
    private final String shareUid;
    @Getter
    private final BigDecimal shareLot;
    @Getter
    private final BigDecimal shareLotPerFuture;
    @Getter
    private final BigDecimal dividend;

    public PairState(String pairName, String futureTicker, String futureUid, Instant futureExpirationTimestamp, BigDecimal futureLot, BigDecimal futureMargin, String shareTicker, String shareUid, BigDecimal shareLot, BigDecimal dividend) {
        this.pairName = pairName;
        this.futureTicker = futureTicker;
        this.futureUid = futureUid;
        this.futureExpirationTimestamp = futureExpirationTimestamp;
        this.futureLot = futureLot;
        this.futureMargin = futureMargin;
        this.shareTicker = shareTicker;
        this.shareUid = shareUid;
        this.shareLot = shareLot;
        this.dividend = dividend;
        this.shareLotPerFuture = futureLot.divide(shareLot, 1, RoundingMode.HALF_UP);
    }

    /**
     * Обновление состояния по данным стакана
     *
     * @return
     */
    public synchronized boolean update(InstrumentType instrumentType, BigDecimal bidPrice, BigDecimal askPrice,
                                       long bidQty, long askQty) {
        boolean updated = false;
        if (instrumentType.equals(InstrumentType.INSTRUMENT_TYPE_FUTURES)) {
            if (futureBid.compareTo(bidPrice) != 0) {
                futureBid = bidPrice;
                updated = true;
            }
            if (futureAsk.compareTo(askPrice) != 0) {
                futureAsk = askPrice;
                updated = true;
            }
            futureBidQty.set(bidQty);
            futureAskQty.set(askQty);
            hasFutureData = true;
        } else {
            if (shareBid.compareTo(bidPrice) != 0) {
                shareBid = bidPrice;
                updated = true;
            }
            if (shareAsk.compareTo(askPrice) != 0) {
                shareAsk = askPrice;
                updated = true;
            }
            shareBidQty.set(bidQty);
            shareAskQty.set(askQty);
            hasShareData = true;
        }
        return updated;
    }

    /**
     * Проверка наличия данных по обоим инструментам
     */
    public boolean hasBothInstruments() {
        return hasShareData && hasFutureData;
    }

}
