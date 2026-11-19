package com.evcharging.billing.mapper;

import com.evcharging.billing.entity.OrderBillingDetail;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface OrderBillingDetailMapper {
    int insertBatch(@Param("items") List<OrderBillingDetail> items);

    List<OrderBillingDetail> selectPageByOrder(@Param("orderId") long orderId,
                                                @Param("offset") int offset,
                                                @Param("limit") int limit);

    long countByOrder(@Param("orderId") long orderId);

    List<OrderBillingDetail> selectAllByOrder(@Param("orderId") long orderId);

    int deleteByOrder(@Param("orderId") long orderId);
}
