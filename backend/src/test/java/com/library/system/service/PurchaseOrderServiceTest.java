package com.library.system.service;

import com.library.system.base.BaseTest;
import com.library.system.dto.PurchaseOrderResponse;
import com.library.system.entity.PurchaseOrder;
import com.library.system.entity.PurchaseOrderItem;
import com.library.system.enums.ErrorCode;
import com.library.system.exception.BusinessException;
import com.library.system.exception.ResourceNotFoundException;
import com.library.system.mapper.PurchaseOrderItemMapper;
import com.library.system.mapper.PurchaseOrderMapper;
import com.library.system.service.impl.PurchaseOrderServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("PurchaseOrderService 单元测试")
class PurchaseOrderServiceTest extends BaseTest {

    @Mock
    private PurchaseOrderMapper purchaseOrderMapper;

    @Mock
    private PurchaseOrderItemMapper purchaseOrderItemMapper;

    @InjectMocks
    private PurchaseOrderServiceImpl purchaseOrderService;

    private PurchaseOrder buildOrder(Long id, String status) {
        PurchaseOrder order = new PurchaseOrder();
        order.setId(id);
        order.setOrderNo("PO20260101000001");
        order.setVendorId(1L);
        order.setStatus(status);
        order.setTotalAmount(new BigDecimal("100.00"));
        order.setDeleted(0);
        return order;
    }

    private PurchaseOrderItem buildItem(Long id, Long orderId, int quantity, int received) {
        PurchaseOrderItem item = new PurchaseOrderItem();
        item.setId(id);
        item.setOrderId(orderId);
        item.setBookTitle("测试图书");
        item.setQuantity(quantity);
        item.setReceivedQuantity(received);
        item.setUnitPrice(new BigDecimal("10.00"));
        item.setDeleted(0);
        return item;
    }

    @Nested
    @DisplayName("收货（receiveItems）用例")
    class ReceiveItemsTests {

        @Test
        @DisplayName("receiveItems - 乐观锁冲突(updateById返回0)应抛出并发异常，不静默丢失")
        void receiveItems_whenOptimisticLockFails_shouldThrow() {
            // FIXED: 明细带 @Version 乐观锁，并发收货时版本号不匹配 updateById 返回0。
            //   旧代码忽略返回值，已收数量被静默丢失，订单永远停留在部分收货状态。
            PurchaseOrder order = buildOrder(1L, "APPROVED");
            PurchaseOrderItem item = buildItem(10L, 1L, 5, 0);
            when(purchaseOrderMapper.selectById(1L)).thenReturn(order);
            when(purchaseOrderItemMapper.selectById(10L)).thenReturn(item);
            // 模拟乐观锁冲突：版本号不匹配，更新0行
            when(purchaseOrderItemMapper.updateById(any(PurchaseOrderItem.class))).thenReturn(0);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> purchaseOrderService.receiveItems(1L, 10L, 3));
            assertEquals(ErrorCode.CONCURRENT_OPERATION, ex.getErrorCode());
            // 订单状态不应被更新（收货明细未持久化）
            verify(purchaseOrderMapper, never()).updateById(any());
        }

        @Test
        @DisplayName("receiveItems - 全部收齐时订单状态应变为COMPLETED")
        void receiveItems_whenAllReceived_shouldCompleteOrder() {
            PurchaseOrder order = buildOrder(1L, "APPROVED");
            PurchaseOrderItem item = buildItem(10L, 1L, 5, 0);
            // 收货后 received=5，全部收齐
            when(purchaseOrderMapper.selectById(1L)).thenReturn(order);
            when(purchaseOrderItemMapper.selectById(10L)).thenReturn(item);
            when(purchaseOrderItemMapper.updateById(any(PurchaseOrderItem.class))).thenReturn(1);
            // receiveItems 内的 selectList（检查全部收齐）+ convertToResponse 内的 selectList
            when(purchaseOrderItemMapper.selectList(any())).thenReturn(List.of(item));

            PurchaseOrderResponse result = purchaseOrderService.receiveItems(1L, 10L, 5);

            assertNotNull(result);
            assertEquals("COMPLETED", result.getStatus());
            verify(purchaseOrderMapper).updateById(any());
        }

        @Test
        @DisplayName("receiveItems - 部分收货时订单状态应变为PARTIAL_RECEIVED")
        void receiveItems_whenPartialReceived_shouldSetPartialStatus() {
            PurchaseOrder order = buildOrder(1L, "APPROVED");
            PurchaseOrderItem item = buildItem(10L, 1L, 5, 0);
            when(purchaseOrderMapper.selectById(1L)).thenReturn(order);
            when(purchaseOrderItemMapper.selectById(10L)).thenReturn(item);
            when(purchaseOrderItemMapper.updateById(any(PurchaseOrderItem.class))).thenReturn(1);
            // received=2 < quantity=5，部分收货
            PurchaseOrderItem partialItem = buildItem(10L, 1L, 5, 2);
            when(purchaseOrderItemMapper.selectList(any())).thenReturn(List.of(partialItem));

            PurchaseOrderResponse result = purchaseOrderService.receiveItems(1L, 10L, 2);

            assertNotNull(result);
            assertEquals("PARTIAL_RECEIVED", result.getStatus());
        }

        @Test
        @DisplayName("receiveItems - 订单非APPROVED/PARTIAL_RECEIVED状态应拒绝收货")
        void receiveItems_whenOrderStatusInvalid_shouldThrow() {
            PurchaseOrder order = buildOrder(1L, "DRAFT");
            when(purchaseOrderMapper.selectById(1L)).thenReturn(order);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> purchaseOrderService.receiveItems(1L, 10L, 3));
            assertEquals(ErrorCode.PURCHASE_ORDER_STATUS_ERROR, ex.getErrorCode());
            verify(purchaseOrderItemMapper, never()).updateById(any());
        }

        @Test
        @DisplayName("receiveItems - 订单不存在应抛出ResourceNotFound")
        void receiveItems_whenOrderNotFound_shouldThrow() {
            when(purchaseOrderMapper.selectById(1L)).thenReturn(null);

            assertThrows(ResourceNotFoundException.class,
                    () -> purchaseOrderService.receiveItems(1L, 10L, 3));
            verify(purchaseOrderItemMapper, never()).updateById(any());
        }

        @Test
        @DisplayName("receiveItems - 明细不存在应抛出ResourceNotFound")
        void receiveItems_whenItemNotFound_shouldThrow() {
            PurchaseOrder order = buildOrder(1L, "APPROVED");
            when(purchaseOrderMapper.selectById(1L)).thenReturn(order);
            when(purchaseOrderItemMapper.selectById(10L)).thenReturn(null);

            assertThrows(ResourceNotFoundException.class,
                    () -> purchaseOrderService.receiveItems(1L, 10L, 3));
            verify(purchaseOrderItemMapper, never()).updateById(any());
        }

        @Test
        @DisplayName("receiveItems - 明细不属于该订单应抛出ResourceNotFound")
        void receiveItems_whenItemBelongsToDifferentOrder_shouldThrow() {
            PurchaseOrder order = buildOrder(1L, "APPROVED");
            // 明细属于订单2，不属于订单1
            PurchaseOrderItem item = buildItem(10L, 2L, 5, 0);
            when(purchaseOrderMapper.selectById(1L)).thenReturn(order);
            when(purchaseOrderItemMapper.selectById(10L)).thenReturn(item);

            assertThrows(ResourceNotFoundException.class,
                    () -> purchaseOrderService.receiveItems(1L, 10L, 3));
            verify(purchaseOrderItemMapper, never()).updateById(any());
        }

        @Test
        @DisplayName("receiveItems - PARTIAL_RECEIVED状态订单可继续收货")
        void receiveItems_whenPartialReceivedStatus_shouldAllowReceiving() {
            PurchaseOrder order = buildOrder(1L, "PARTIAL_RECEIVED");
            PurchaseOrderItem item = buildItem(10L, 1L, 5, 2);
            when(purchaseOrderMapper.selectById(1L)).thenReturn(order);
            when(purchaseOrderItemMapper.selectById(10L)).thenReturn(item);
            when(purchaseOrderItemMapper.updateById(any(PurchaseOrderItem.class))).thenReturn(1);
            PurchaseOrderItem completedItem = buildItem(10L, 1L, 5, 5);
            when(purchaseOrderItemMapper.selectList(any())).thenReturn(List.of(completedItem));

            PurchaseOrderResponse result = purchaseOrderService.receiveItems(1L, 10L, 3);

            assertEquals("COMPLETED", result.getStatus());
        }
    }
}
