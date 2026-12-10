package com.github.tink_api_with_charts.component.instrument;

import org.springframework.stereotype.Component;
import ru.tinkoff.piapi.contract.v1.Future;
import ru.tinkoff.piapi.contract.v1.InstrumentsRequest;
import ru.tinkoff.piapi.contract.v1.InstrumentsServiceGrpc;
import ru.tinkoff.piapi.contract.v1.Share;
import ru.tinkoff.piapi.contract.v1.SharesResponse;
import ru.ttech.piapi.core.connector.ServiceStubFactory;
import ru.ttech.piapi.core.connector.SyncStubWrapper;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class InstrumentsInfo {

    private final SyncStubWrapper<InstrumentsServiceGrpc.InstrumentsServiceBlockingStub> instrumentsService;
    private final Map<String, Share> uidToShare = new HashMap<>();
    private final Map<String, Future> uidToFuture = new HashMap<>();
    private List<Share> shareList;
    private List<Future> futureList;

    public InstrumentsInfo(
            ServiceStubFactory serviceStubFactory
    ) {
        this.instrumentsService = serviceStubFactory.newSyncService(InstrumentsServiceGrpc::newBlockingStub);
    }

    public List<Future> getAllFutures() {
        if (futureList == null) {
            futureList = instrumentsService.getStub().futures(InstrumentsRequest.newBuilder().build()).getInstrumentsList();
        }
        return futureList;
    }

    public List<Share> getAllShares() {
        if (shareList == null) {
            SharesResponse sharesResponse = instrumentsService.getStub().shares(InstrumentsRequest.newBuilder().build());
            shareList = sharesResponse.getInstrumentsList();
        }
        return shareList;
    }

    public Share findShare(String ticker) {
        return getAllShares().stream()
                .filter(share -> share.getTicker().equals(ticker))
                .findFirst()
                .map(share -> {
                    uidToShare.put(share.getUid(), share);
                    return share;
                })
                .orElseThrow(() -> new IllegalArgumentException("Share ticker %s not found".formatted(ticker)));
    }

    public Future findFuture(String ticker) {
        return getAllFutures().stream()
                .filter(future -> future.getTicker().equals(ticker))
                .findFirst()
                .map(future -> {
                    uidToFuture.put(future.getUid(), future);
                    return future;
                })
                .orElseThrow(() -> new IllegalArgumentException("Future ticker %s not found".formatted(ticker)));
    }

    public Share getKnownShare(String uid) {
        return uidToShare.get(uid);
    }

    public Future getKnownFuture(String uid) {
        return uidToFuture.get(uid);
    }
}
