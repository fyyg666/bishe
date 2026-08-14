package com.library.system.service;

import com.library.system.base.BaseTest;
import com.library.system.dto.BudgetFundResponse;
import com.library.system.entity.BudgetFund;
import com.library.system.enums.ErrorCode;
import com.library.system.exception.BusinessException;
import com.library.system.exception.ResourceNotFoundException;
import com.library.system.mapper.BudgetFundMapper;
import com.library.system.service.impl.BudgetFundServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("BudgetFundService 单元测试")
class BudgetFundServiceTest extends BaseTest {

    @Mock
    private BudgetFundMapper budgetFundMapper;

    @InjectMocks
    private BudgetFundServiceImpl budgetFundService;

    private BudgetFund buildFund(Long id, BigDecimal total, BigDecimal used) {
        BudgetFund fund = new BudgetFund();
        fund.setId(id);
        fund.setName("采购预算2026");
        fund.setTotalAmount(total);
        fund.setUsedAmount(used);
        fund.setFiscalYear(2026);
        fund.setDeleted(0);
        return fund;
    }

    @Nested
    @DisplayName("预算分配（allocateToOrder）用例")
    class AllocateToOrderTests {

        @Test
        @DisplayName("allocateToOrder - 余额充足时应通过原子UPDATE成功分配")
        void allocateToOrder_withSufficientBalance_shouldSucceed() {
            // FIXED: 验证使用原子条件 UPDATE（allocateAmount）而非旧的 read-check-write
            BudgetFund fund = buildFund(1L, new BigDecimal("1000"), new BigDecimal("300"));
            when(budgetFundMapper.selectById(1L)).thenReturn(fund);
            when(budgetFundMapper.allocateAmount(eq(1L), eq(new BigDecimal("500")))).thenReturn(1);
            BudgetFund reloaded = buildFund(1L, new BigDecimal("1000"), new BigDecimal("800"));
            when(budgetFundMapper.selectById(1L)).thenReturn(fund, reloaded);

            BudgetFundResponse result = budgetFundService.allocateToOrder(1L, 100L, new BigDecimal("500"));

            assertNotNull(result);
            assertEquals(new BigDecimal("800"), result.getUsedAmount());
            assertEquals(new BigDecimal("200"), result.getRemaining());
            verify(budgetFundMapper).allocateAmount(1L, new BigDecimal("500"));
        }

        @Test
        @DisplayName("allocateToOrder - 原子UPDATE返回0（余额不足）应抛出业务异常，不静默成功")
        void allocateToOrder_whenAtomicUpdateReturnsZero_shouldThrow() {
            // FIXED: 旧 read-check-write 在并发下两个请求都通过余额检查后各自写入，导致超额分配（双花）。
            //   原子 UPDATE 在并发下仅一个成功，另一个返回0，必须抛异常而非继续。
            BudgetFund fund = buildFund(1L, new BigDecimal("1000"), new BigDecimal("800"));
            when(budgetFundMapper.selectById(1L)).thenReturn(fund);
            when(budgetFundMapper.allocateAmount(eq(1L), eq(new BigDecimal("500")))).thenReturn(0);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> budgetFundService.allocateToOrder(1L, 100L, new BigDecimal("500")));
            assertEquals(ErrorCode.BUDGET_INSUFFICIENT_BALANCE, ex.getErrorCode());
            verify(budgetFundMapper, never()).updateById(any());
        }

        @Test
        @DisplayName("allocateToOrder - 应调用allocateAmount原子方法，而非read-check-write")
        void allocateToOrder_shouldCallAtomicAllocateMethod() {
            BudgetFund fund = buildFund(1L, new BigDecimal("1000"), new BigDecimal("0"));
            when(budgetFundMapper.selectById(1L)).thenReturn(fund);
            when(budgetFundMapper.allocateAmount(anyLong(), any(BigDecimal.class))).thenReturn(1);

            budgetFundService.allocateToOrder(1L, 100L, new BigDecimal("100"));

            // 关键：必须调用原子 allocateAmount，且不应调用 updateById（旧的 read-check-write 路径）
            verify(budgetFundMapper).allocateAmount(1L, new BigDecimal("100"));
            verify(budgetFundMapper, never()).updateById(any());
        }

        @Test
        @DisplayName("allocateToOrder - amount为null应抛出参数异常")
        void allocateToOrder_withNullAmount_shouldThrow() {
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> budgetFundService.allocateToOrder(1L, 100L, null));
            assertEquals(ErrorCode.PARAMETER_ERROR, ex.getErrorCode());
            verify(budgetFundMapper, never()).allocateAmount(anyLong(), any());
        }

        @Test
        @DisplayName("allocateToOrder - amount为0或负数应抛出参数异常")
        void allocateToOrder_withNonPositiveAmount_shouldThrow() {
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> budgetFundService.allocateToOrder(1L, 100L, BigDecimal.ZERO));
            assertEquals(ErrorCode.PARAMETER_ERROR, ex.getErrorCode());
            verify(budgetFundMapper, never()).allocateAmount(anyLong(), any());
        }

        @Test
        @DisplayName("allocateToOrder - 预算资金不存在应抛出ResourceNotFound")
        void allocateToOrder_whenFundNotFound_shouldThrow() {
            when(budgetFundMapper.selectById(1L)).thenReturn(null);

            assertThrows(ResourceNotFoundException.class,
                    () -> budgetFundService.allocateToOrder(1L, 100L, new BigDecimal("100")));
            verify(budgetFundMapper, never()).allocateAmount(anyLong(), any());
        }

        @Test
        @DisplayName("allocateToOrder - 已删除的预算资金应抛出ResourceNotFound")
        void allocateToOrder_whenFundDeleted_shouldThrow() {
            BudgetFund fund = buildFund(1L, new BigDecimal("1000"), BigDecimal.ZERO);
            fund.setDeleted(1);
            when(budgetFundMapper.selectById(1L)).thenReturn(fund);

            assertThrows(ResourceNotFoundException.class,
                    () -> budgetFundService.allocateToOrder(1L, 100L, new BigDecimal("100")));
            verify(budgetFundMapper, never()).allocateAmount(anyLong(), any());
        }

        @Test
        @DisplayName("allocateToOrder - 余额不足异常消息应包含剩余金额")
        void allocateToOrder_insufficientBalance_messageShouldContainRemaining() {
            BudgetFund fund = buildFund(1L, new BigDecimal("1000"), new BigDecimal("800"));
            when(budgetFundMapper.selectById(1L)).thenReturn(fund);
            when(budgetFundMapper.allocateAmount(anyLong(), any(BigDecimal.class))).thenReturn(0);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> budgetFundService.allocateToOrder(1L, 100L, new BigDecimal("500")));

            // 剩余 = total - used = 1000 - 800 = 200
            assertTrue(ex.getMessage().contains("200"),
                    "异常消息应包含剩余金额200，实际: " + ex.getMessage());
        }

        @Test
        @DisplayName("allocateToOrder - usedAmount为null时计算剩余应按0处理")
        void allocateToOrder_whenUsedAmountNull_shouldTreatAsZero() {
            BudgetFund fund = buildFund(1L, new BigDecimal("1000"), null);
            when(budgetFundMapper.selectById(1L)).thenReturn(fund);
            when(budgetFundMapper.allocateAmount(anyLong(), any(BigDecimal.class))).thenReturn(0);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> budgetFundService.allocateToOrder(1L, 100L, new BigDecimal("500")));

            // 剩余 = total - 0 = 1000
            assertTrue(ex.getMessage().contains("1000"),
                    "usedAmount为null时应按0计算剩余=1000，实际: " + ex.getMessage());
        }
    }
}
