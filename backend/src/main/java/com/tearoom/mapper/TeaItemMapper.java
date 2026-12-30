package com.tearoom.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tearoom.entity.TeaItem;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;

public interface TeaItemMapper extends BaseMapper<TeaItem> {
    /** 原子扣减库存：库存不足时不更新，返回 0，用于防止并发超卖 */
    @Update("UPDATE t_tea_item SET stock_grams = stock_grams - #{grams}, updated_at = NOW() WHERE id = #{id} AND stock_grams >= #{grams}")
    int deductStock(@Param("id") Long id, @Param("grams") BigDecimal grams);

    /** 原子增加库存（取消订单退回等） */
    @Update("UPDATE t_tea_item SET stock_grams = stock_grams + #{grams}, updated_at = NOW() WHERE id = #{id}")
    int addStock(@Param("id") Long id, @Param("grams") BigDecimal grams);
}
