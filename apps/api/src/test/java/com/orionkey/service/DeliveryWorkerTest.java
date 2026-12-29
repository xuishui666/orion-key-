package com.orionkey.service;

import com.orionkey.repository.OrderRepository;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import static org.mockito.Mockito.*;

class DeliveryWorkerTest {
    @Test
    void bindsExclusionsFromConfigurationAndDefaultsToEmpty() {
        var context = new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                .withBean(OrderRepository.class, () -> mock(OrderRepository.class))
                .withBean(DeliverService.class, () -> mock(DeliverService.class))
                .withBean(SupportTelegramService.class, () -> mock(SupportTelegramService.class))
                .withUserConfiguration(DeliveryWorker.class);
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        context.run(ctx -> org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(),
                org.springframework.test.util.ReflectionTestUtils.getField(ctx.getBean(DeliveryWorker.class), "excludedIds")));
        context.withPropertyValues("delivery.worker.exclusions=" + a + "," + b)
                .run(ctx -> org.junit.jupiter.api.Assertions.assertEquals(java.util.Set.of(a, b),
                        org.springframework.test.util.ReflectionTestUtils.getField(ctx.getBean(DeliveryWorker.class), "excludedIds")));
    }

    @Test
    void excludedHistoryDoesNotBlockNewPayments() {
        var orders = mock(OrderRepository.class);
        var delivery = mock(DeliverService.class);
        var telegram = mock(SupportTelegramService.class);
        var worker = new DeliveryWorker(orders, delivery, telegram);
        var history = java.util.stream.Stream.generate(UUID::randomUUID).limit(25).toList();
        UUID fresh = UUID.randomUUID();
        worker.configureExclusions(history.stream().map(UUID::toString).collect(java.util.stream.Collectors.joining(",")));
        when(orders.pendingDeliveryIds(org.springframework.data.domain.PageRequest.of(0, 25))).thenReturn(history);
        when(orders.pendingDeliveryIds(org.springframework.data.domain.PageRequest.of(1, 25))).thenReturn(List.of(fresh));
        worker.runBatch();
        worker.runBatch();
        verify(delivery).deliverOrders(Map.of("order_ids", List.of(fresh.toString())));
        verifyNoMoreInteractions(delivery);
        verifyNoInteractions(telegram);
    }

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
