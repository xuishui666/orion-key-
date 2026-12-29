package com.orionkey.service;

import com.orionkey.repository.OrderRepository;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import static org.mockito.Mockito.*;

class DeliveryWorkerTest {
    @Test
    void isolatedFailureRetriesWithoutFloodingTelegram() {
        var orders = mock(OrderRepository.class);
        var delivery = mock(DeliverService.class);
        var telegram = mock(SupportTelegramService.class);
        var worker = new DeliveryWorker(orders, delivery, telegram);
        UUID failed = UUID.randomUUID(), healthy = UUID.randomUUID();
        when(orders.pendingDeliveryIds(any())).thenReturn(List.of(failed, healthy))
                .thenReturn(List.of(failed));
        when(telegram.notifyDeliveryFailure(anyString())).thenReturn(true);
        Map<String, Object> request = Map.of("order_ids", List.of(failed.toString()));
        when(delivery.deliverOrders(request)).thenThrow(new IllegalStateException("out of stock"));
        worker.runBatch();
        worker.runBatch();
        verify(delivery, times(2)).deliverOrders(request);
        verify(delivery).deliverOrders(Map.of("order_ids", List.of(healthy.toString())));
        verify(telegram).notifyDeliveryFailure(contains(failed.toString()));
    }
}
