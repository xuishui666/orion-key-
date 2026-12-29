package com.orionkey.controller;

import com.orionkey.constant.OrderStatus;
import com.orionkey.entity.Order;
import com.orionkey.entity.UnmatchedTransaction;
import com.orionkey.exception.BusinessException;
import com.orionkey.repository.OrderRepository;
import com.orionkey.repository.UnmatchedTransactionRepository;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminTxidReviewControllerTest {
    private final OrderRepository orders = mock(OrderRepository.class);
    private final UnmatchedTransactionRepository reviews = mock(UnmatchedTransactionRepository.class);
    private final AdminTxidReviewController controller = new AdminTxidReviewController(reviews, orders);
    private final UUID id = UUID.randomUUID();
    private final UnmatchedTransaction review = new UnmatchedTransaction();

    AdminTxidReviewControllerTest() {
        review.setTxid("transaction");
        when(reviews.findByIdForUpdate(id)).thenReturn(Optional.of(review));
    }

    private Order link(OrderStatus status) {
        Order order = new Order();
        order.setId(UUID.randomUUID());
        order.setStatus(status);
        review.setOrderId(order.getId());
        when(orders.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));
        return order;
    }

    @Test
    void cannotApproveDetachedRecord() {
        assertThrows(BusinessException.class, () -> controller.approveTxidReview(id));
        verifyNoInteractions(orders);
        verify(reviews, never()).save(review);
    }

    @Test
    void cannotOverwritePaidOrder() {
        Order order = link(OrderStatus.PAID);
        assertThrows(BusinessException.class, () -> controller.approveTxidReview(id));
        verify(orders, never()).save(order);
        assertEquals("PENDING_REVIEW", review.getStatus());
    }

    @Test
    void approvalPaysOrderAndBlocksSecondDecision() {
        Order order = link(OrderStatus.PENDING);
        controller.approveTxidReview(id);
        assertEquals(OrderStatus.PAID, order.getStatus());
        assertEquals(review.getTxid(), order.getUsdtTxId());
        assertThrows(BusinessException.class, () -> controller.rejectTxidReview(id, Map.of()));
        assertEquals("APPROVED", review.getStatus());
        verify(reviews).save(review);
        verify(orders).save(order);
    }
}
