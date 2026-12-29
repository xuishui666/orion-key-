package com.orionkey.service;

import com.orionkey.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "delivery.worker.enabled", matchIfMissing = true)
public class DeliveryWorker {
    private static final int BATCH = 25;
    private final OrderRepository orders;
    private final DeliverService delivery;
    private final SupportTelegramService telegram;
    private int page;
    private Instant nextAlert = Instant.EPOCH;

    // PAID is the durable queue. Each call uses its own transaction and the same
    // order lock as customer-initiated delivery. Rotate past persistent failures.
    @Scheduled(initialDelay = 15000, fixedDelay = 10000)
    public void runBatch() {
        List<UUID> ids = orders.pendingDeliveryIds(PageRequest.of(page, BATCH));
        List<String> failed = new ArrayList<>();
        for (UUID id : ids) {
            try {
                delivery.deliverOrders(Map.of("order_ids", List.of(id.toString())));
            } catch (RuntimeException ex) {
                failed.add(id.toString());
                log.debug("Delivery deferred for {} ({})", id, ex.getClass().getSimpleName());
            }
        }
        page = failed.size() == BATCH ? page + 1 : 0;
        if (!failed.isEmpty() && Instant.now().isAfter(nextAlert)) {
            log.warn("Delivery failed for {} orders in this batch: {}", failed.size(), failed);
            boolean sent = telegram.notifyDeliveryFailure("本批次有 " + failed.size()
                    + " 笔已付款订单发货异常，将自动重试。请核对库存和订单状态。\n"
                    + String.join("\n", failed));
            nextAlert = Instant.now().plusSeconds(sent ? 900 : 60);
        }
    }
}
