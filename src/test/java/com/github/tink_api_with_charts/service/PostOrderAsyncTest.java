package com.github.tink_api_with_charts.service;

import org.junit.jupiter.api.Test;
import ru.tinkoff.piapi.contract.v1.CancelOrderRequest;
import ru.tinkoff.piapi.contract.v1.CancelOrderResponse;
import ru.tinkoff.piapi.contract.v1.GetLastPricesRequest;
import ru.tinkoff.piapi.contract.v1.GetOrderStateRequest;
import ru.tinkoff.piapi.contract.v1.GetOrdersRequest;
import ru.tinkoff.piapi.contract.v1.MarketDataServiceGrpc;
import ru.tinkoff.piapi.contract.v1.OrderDirection;
import ru.tinkoff.piapi.contract.v1.OrderIdType;
import ru.tinkoff.piapi.contract.v1.OrderType;
import ru.tinkoff.piapi.contract.v1.OrdersServiceGrpc;
import ru.tinkoff.piapi.contract.v1.PostOrderAsyncRequest;
import ru.tinkoff.piapi.contract.v1.SandboxPayInRequest;
import ru.tinkoff.piapi.contract.v1.SandboxPayInResponse;
import ru.tinkoff.piapi.contract.v1.SandboxServiceGrpc;
import ru.ttech.piapi.core.connector.ConnectorConfiguration;
import ru.ttech.piapi.core.connector.ServiceStubFactory;
import ru.ttech.piapi.core.connector.SyncStubWrapper;
import ru.ttech.piapi.core.helpers.NumberMapper;

import java.math.BigDecimal;
import java.util.UUID;

public class PostOrderAsyncTest {

    public static final String tradingAccountId = "2092276286";
    public static final String instrumentId = "87db07bc-0e02-4e29-90bb-05e8ef791d7b";
    public static ConnectorConfiguration config = ConnectorConfiguration.loadPropertiesFromFile("config/application.yml");
    public static ServiceStubFactory serviceStubFactory = ServiceStubFactory.create(config);
    public static SyncStubWrapper<OrdersServiceGrpc.OrdersServiceBlockingStub> ordersService = serviceStubFactory.newSyncService(OrdersServiceGrpc::newBlockingStub);
    public static SyncStubWrapper<SandboxServiceGrpc.SandboxServiceBlockingStub> sandboxService = serviceStubFactory.newSyncService(SandboxServiceGrpc::newBlockingStub);
    public static SyncStubWrapper<MarketDataServiceGrpc.MarketDataServiceBlockingStub> marketDataService = serviceStubFactory.newSyncService(MarketDataServiceGrpc::newBlockingStub);

    @Test
    public void postOrder() {
        var postOrderRequest = PostOrderAsyncRequest.newBuilder()
                .setOrderId(UUID.randomUUID().toString())
                .setAccountId(tradingAccountId)
                .setInstrumentId(instrumentId)
                .setDirection(OrderDirection.ORDER_DIRECTION_SELL)
                .setQuantity(1)
                .setPrice(NumberMapper.bigDecimalToQuotation(BigDecimal.valueOf(281)))
                .setOrderType(OrderType.ORDER_TYPE_LIMIT)
                .build();
        System.out.println("postOrderRequest = " + postOrderRequest);
        var order = ordersService.callSyncMethod(stub -> stub.postOrderAsync(postOrderRequest));
        System.out.println("postOrderResponse = " + order);
//        getOrders();
    }

    @Test
    public void cancelOpenedOrdersForInstrument() {
        ConnectorConfiguration config = ConnectorConfiguration.loadPropertiesFromFile("config/application.yml");
        ServiceStubFactory serviceStubFactory = ServiceStubFactory.create(config);
        var ordersService = serviceStubFactory.newSyncService(OrdersServiceGrpc::newBlockingStub);

        var ordersRequest = GetOrdersRequest.newBuilder()
                .setAccountId(tradingAccountId)
                .build();
        var ordersResponse = ordersService.callSyncMethod(stub -> stub.getOrders(ordersRequest));
        System.out.println("ordersResponse = " + ordersResponse);

        var cancelOrderRequestBuilder = CancelOrderRequest.newBuilder()
                .setAccountId(tradingAccountId)
                .setOrderIdType(OrderIdType.ORDER_ID_TYPE_EXCHANGE);
        ordersResponse.getOrdersList().stream()
                .filter(orderState -> orderState.getInstrumentUid().equals(instrumentId))
                .forEach(order -> ordersService.callSyncMethod(stub ->
                        {
                            CancelOrderResponse cancelOrderResponse = stub.cancelOrder(cancelOrderRequestBuilder.setOrderId(order.getOrderId()).build());
                            System.out.println("cancelOrderResponse = " + cancelOrderResponse);
                            return cancelOrderResponse;
                        }
                ));
    }

    @Test
    public void getOrders() {
        var ordersRequest = GetOrdersRequest.newBuilder()
                .setAccountId(tradingAccountId)
                .build();

        var ordersResponse = ordersService.callSyncMethod(stub -> stub.getOrders(ordersRequest));
        System.out.println("ordersResponse = " + ordersResponse);
    }

//  order_request_id: "4b78ff76-abdb-4916-9996-48f46c56b0df"
//  trade_order_id: "01a024f6-19a3-75c9-a888-e9a88a57ca54"

    @Test
    public void getOrderState() {
        var request = GetOrderStateRequest.newBuilder()
                .setAccountId(tradingAccountId)
                .setOrderId( "01a024f6-19a3-75c9-a888-e9a88a57ca54" )
                .build();

        var orderStateResponse = ordersService.callSyncMethod(stub -> stub.getOrderState(request));
        System.out.println("orderStateResponse = " + orderStateResponse);
    }

    @Test
    public void paySandbox() {
        var amount = BigDecimal.TEN;
        var payInRequest = SandboxPayInRequest.newBuilder()
                .setAccountId(tradingAccountId)
                .setAmount(NumberMapper.bigDecimalToMoneyValue(amount, "rub"))
                .build();
        SandboxPayInResponse sandboxPayInResponse = sandboxService.callSyncMethod(stub -> stub.sandboxPayIn(payInRequest));
        System.out.println("sandboxPayInResponse = " + sandboxPayInResponse);
    }
    @Test
    public void getLastPrice() {
        String cashEtfUid = "498ec3ff-ef27-4729-9703-a5aac48d5789";
        var request = GetLastPricesRequest.newBuilder()
                .addInstrumentId(cashEtfUid)
                .build();
        var response = marketDataService.callSyncMethod(stub -> stub.getLastPrices(request));
        System.out.println("response = " + response);
    }
}
