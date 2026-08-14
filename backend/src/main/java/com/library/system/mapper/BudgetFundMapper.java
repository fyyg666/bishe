package com.library.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.library.system.entity.BudgetFund;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;

@Mapper
public interface BudgetFundMapper extends BaseMapper<BudgetFund> {

    /**
     * 原子化分配预算资金：仅在 used_amount + amount <= total_amount 时累加。
     * <p>
     * FIXED: 用单条带条件的 UPDATE 消除 read-check-write 造成的丢失更新/超额分配（双花）。
     * 返回受影响行数：1=成功，0=余额不足或并发冲突。
     * </p>
     *
     * @param fundId 预算资金ID
     * @param amount 本次分配金额（必须为正）
     * @return 受影响行数
     */
    @Update("UPDATE budget_fund SET used_amount = used_amount + #{amount} " +
            "WHERE id = #{fundId} AND deleted = 0 " +
            "AND used_amount + #{amount} <= total_amount")
    int allocateAmount(@Param("fundId") Long fundId, @Param("amount") BigDecimal amount);
}
