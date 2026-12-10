package com.github.tink_api_with_charts.screener.component;

import com.github.tink_api_with_charts.utils.NumberUtils;
import lombok.SneakyThrows;
import org.springframework.stereotype.Component;
import ru.tinkoff.piapi.contract.v1.GetDividendsRequest;
import ru.tinkoff.piapi.contract.v1.GetDividendsResponse;
import ru.tinkoff.piapi.contract.v1.InstrumentsServiceGrpc;
import ru.ttech.piapi.core.connector.ConnectorConfiguration;
import ru.ttech.piapi.core.connector.ServiceStubFactory;
import ru.ttech.piapi.core.connector.resilience.ResilienceConfiguration;
import ru.ttech.piapi.core.connector.resilience.ResilienceSyncStubWrapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

@Component
public class DividendsComponent {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(DividendsComponent.class);

    private final ResilienceSyncStubWrapper<InstrumentsServiceGrpc.InstrumentsServiceBlockingStub> instrumentsService;

    public DividendsComponent(
            ServiceStubFactory serviceStubFactory,
            ResilienceConfiguration resilienceConfiguration
    ) {
        this.instrumentsService = serviceStubFactory.newResilienceSyncService(InstrumentsServiceGrpc::newBlockingStub,
                resilienceConfiguration);
    }

    public static DividendsComponent getInstance(ConnectorConfiguration config) {
        ServiceStubFactory serviceStubFactory = ServiceStubFactory.create(config);
        ScheduledExecutorService scheduledExecutor = Executors.newSingleThreadScheduledExecutor();
        ResilienceConfiguration resilienceConfiguration = ResilienceConfiguration.builder(scheduledExecutor, config).build();
        return new DividendsComponent(serviceStubFactory, resilienceConfiguration);
    }

    public GetDividendsResponse getDividends(String instrumentUid, LocalDate from, LocalDate to) {
        GetDividendsResponse dividends = instrumentsService.callSyncMethod(
                InstrumentsServiceGrpc.getGetDividendsMethod(),
                stub ->
                        stub.getDividends(
                                GetDividendsRequest.newBuilder()
                                .setInstrumentId(instrumentUid)
                                .setFrom(NumberUtils.toTimestamp(from))
                                .setTo(NumberUtils.toTimestamp(to))
                                .build()
                        )
        );
        return dividends;
    }

    @SneakyThrows
    public Map<LocalDate, BigDecimal> getDateToDividendsMap(String instrumentUid, LocalDate from, LocalDate to) {
        GetDividendsResponse dividends = getDividends(instrumentUid, from, to);
        Map<LocalDate, BigDecimal> dateToDividend = new HashMap<>();
        dividends.getDividendsList().forEach(dividend -> {
            BigDecimal net = NumberUtils.moneyValueBigDecimal(dividend.getDividendNet());
            LocalDate lastBuyDate = NumberUtils.toLocalDate(dividend.getLastBuyDate());
            dateToDividend.put(lastBuyDate, net);
        });
        return dateToDividend;
    }

}
