package com.orionkey.service;

import com.orionkey.entity.Order;
import com.orionkey.entity.OrderItem;
import com.orionkey.constant.OrderType;
import com.orionkey.repository.*;
import com.orionkey.service.impl.AdminOrderServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminOrderBatchTest {
    @Test
    void fetchesOneBatchAndKeepsRowsSeparate() {
        var orders = mock(OrderRepository.class);
        var items = mock(OrderItemRepository.class);
        var users = mock(UserRepository.class);
        var service = new AdminOrderServiceImpl(orders, items, users);
        Order guest = new Order(), member = new Order();
        for (Order order : List.of(guest, member)) {
            order.setId(UUID.randomUUID());
            order.setOrderType(OrderType.DIRECT);
        }
        member.setUserId(UUID.randomUUID());
        var name = mock(UserRepository.Username.class);
        when(name.getId()).thenReturn(member.getUserId());
        when(name.getUsername()).thenReturn("Alice");
        var item = new OrderItem();
        item.setOrderId(member.getId());
        item.setProductTitle("Sample");
        when(orders.findAdminOrders(any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(guest, member)));
        when(items.findByOrderIdIn(any())).thenReturn(List.of(item));
        when(users.findByIdIn(any())).thenReturn(List.of(name));
        var rows = service.listOrders(null, null, null, null, null, 1, 20).getList();
        var first = (Map<?, ?>) rows.getFirst();
        var second = (Map<?, ?>) rows.getLast();
        assertEquals(List.of(), first.get("items"));
        assertFalse(first.containsKey("username"));
        assertEquals("Alice", second.get("username"));
        assertEquals("Sample", ((Map<?, ?>) ((List<?>) second.get("items")).getFirst()).get("product_title"));
        verify(items).findByOrderIdIn(List.of(guest.getId(), member.getId()));
        verify(users).findByIdIn(List.of(member.getUserId()));
        verifyNoMoreInteractions(items, users);
    }
}
