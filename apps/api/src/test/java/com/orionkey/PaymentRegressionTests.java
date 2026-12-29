package com.orionkey;

import com.orionkey.constant.CardKeyStatus;
import com.orionkey.constant.ErrorCode;
import com.orionkey.constant.OrderStatus;
import com.orionkey.entity.*;
import com.orionkey.exception.BusinessException;
import com.orionkey.repository.*;
import com.orionkey.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest
class PaymentRegressionTests {
    @Autowired OrderService orders;
    @Autowired DeliverService delivery;
    @Autowired OrderRepository orderRepository;
    @Autowired OrderItemRepository items;
    @Autowired ProductRepository products;
    @Autowired CardKeyRepository keys;
    @Autowired PaymentChannelRepository channels;
    @Autowired AdminOrderService adminOrders;
    @Autowired AdminCardKeyService adminKeys;
    @MockitoBean com.orionkey.service.impl.PaymentServiceImpl payments;

    @Test
    void duplicateLinesAndRepeatImportsCreateIndependentStockWithoutChangingSoldCards() {
        Product product = new Product();
        product.setTitle("Reusable card");
        product.setCategoryId(UUID.randomUUID());
        product.setBasePrice(BigDecimal.TEN);
        products.saveAndFlush(product);
        UUID productId = product.getId(), orderId = UUID.randomUUID(), admin = UUID.randomUUID();
        CardKey sold = new CardKey();
        sold.setProductId(productId);
        sold.setContent("shared-code");
        sold.setStatus(CardKeyStatus.SOLD);
        sold.setOrderId(orderId);
        keys.saveAndFlush(sold);

        var batch = adminKeys.importCardKeys(Map.of("product_id", productId.toString(),
                "content", "shared-code\r\n  \n shared-code "), admin);
        assertEquals(2, batch.get("success_count"));
        assertEquals(0, batch.get("fail_count"));
        assertNull(batch.get("fail_detail"));
        adminKeys.importCardKeys(Map.of("product_id", productId.toString(), "content", "shared-code"), admin);
        assertEquals(3, keys.countByProductIdAndStatus(productId, CardKeyStatus.AVAILABLE));
        var original = keys.findByOrderId(orderId);
        assertEquals(1, original.size());
        assertEquals(sold.getId(), original.getFirst().getId());
        assertEquals(CardKeyStatus.SOLD, original.getFirst().getStatus());
        assertEquals("shared-code", original.getFirst().getContent());
    }

    @Test
    void gatewayFailureKeepsCommittedOrderAndItems() {
        String channelCode = "test_" + UUID.randomUUID();
        PaymentChannel channel = new PaymentChannel();
        channel.setChannelCode(channelCode);
        channel.setChannelName("Test");
        channels.save(channel);
        Product product = new Product();
        product.setTitle("Transaction test");
        product.setCategoryId(UUID.randomUUID());
        product.setBasePrice(new BigDecimal("10.00"));
        products.save(product);
        CardKey key = new CardKey();
        key.setProductId(product.getId());
        key.setContent(UUID.randomUUID().toString());
        keys.save(key);
        when(payments.createPayment(any(), anyString(), any(), any())).thenAnswer(call -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            UUID id = call.getArgument(0);
            assertTrue(orderRepository.existsById(id));
            assertEquals(1, items.findByOrderId(id).size());
            throw new BusinessException(ErrorCode.CHANNEL_UNAVAILABLE, "Gateway unavailable");
        });
        Map<String, Object> result = orders.createDirectOrder(Map.of(
                "product_id", product.getId().toString(), "quantity", 1,
                "email", UUID.randomUUID() + "@example.com", "payment_method", channelCode,
                "access_token", "a".repeat(64), "lookup_password", "test-password-123"),
                null, null, UUID.randomUUID().toString());
        Map<?, ?> payment = (Map<?, ?>) result.get("payment");
        Order saved = orderRepository.findById((UUID) payment.get("order_id")).orElseThrow();
        assertEquals(OrderStatus.PENDING, saved.getStatus());
        assertEquals("Gateway unavailable", payment.get("error"));
        saved.setUsdtWalletAddress("wallet");
        saved.setUsdtCryptoAmount("1.234");
        saved.setUsdtChain("usdt_trc20");
        saved = orderRepository.save(saved);
        assertEquals("1.234", orders.getOrderStatus(saved.getId()).get("crypto_amount"));
        assertEquals(channelCode, orders.getOrderStatus(saved.getId()).get("payment_method"));
        saved.setStatus(OrderStatus.PAID);
        saved.setPaidAt(java.time.LocalDateTime.of(2098, 1, 1, 12, 0));
        saved = orderRepository.save(saved);
        assertEquals(1, keys.countByProductIdAndStatus(product.getId(), com.orionkey.constant.CardKeyStatus.AVAILABLE));
        UUID paidId = saved.getId();
        assertThrows(BusinessException.class, () -> adminOrders.deleteOrder(paidId));
        assertEquals(0, adminOrders.batchDeleteOrders(java.util.List.of(paidId)));
        delivery.deliverOrders(Map.of("order_ids", java.util.List.of(paidId.toString())));
        adminOrders.deleteOrder(paidId);
        assertEquals(OrderStatus.DELIVERED, orderRepository.findById(paidId).orElseThrow().getStatus());
        Map<?, ?> revenue = (Map<?, ?>) adminOrders.getRevenueStats("2098-01-01", "2098-01-01");
        assertEquals(1L, ((Number) revenue.get("order_count")).longValue());
        assertEquals(0, new BigDecimal(revenue.get("total_amount").toString()).compareTo(new BigDecimal("10.00")));
        assertNotNull(adminOrders.getRevenueStats(null, null));
        assertNotNull(adminOrders.getRevenueStats("2098-01-01", null));
        assertNotNull(adminOrders.getRevenueStats(null, "2098-01-01"));
        // PostgreSQL cannot infer timestamp types for standalone nullable parameters.
        for (var method : OrderRepository.class.getMethods()) {
            if (method.getName().startsWith("summarizeRevenue")) {
                String query = method.getAnnotation(org.springframework.data.jpa.repository.Query.class).value();
                assertFalse(query.contains(":start IS NULL"));
                assertFalse(query.contains(":end IS NULL"));
            }
        }
        assertThrows(BusinessException.class, () -> adminKeys.deleteCardKey(key.getId()));
        CardKey spare = new CardKey();
        spare.setProductId(product.getId());
        spare.setContent(UUID.randomUUID().toString());
        keys.save(spare);
        adminKeys.deleteCardKey(spare.getId());
        assertEquals(0, keys.countByProductIdAndStatus(product.getId(), com.orionkey.constant.CardKeyStatus.AVAILABLE));
    }

    @Test
    void revenueQueryHandlesEmptyRangeAndRejectsReversedDates() {
        Map<?, ?> result = (Map<?, ?>) adminOrders.getRevenueStats("2099-01-01", "2099-01-02");
        assertEquals(0L, ((Number) result.get("order_count")).longValue());
        assertThrows(BusinessException.class, () -> adminOrders.getRevenueStats("2026-02-01", "2026-01-01"));
    }
}
