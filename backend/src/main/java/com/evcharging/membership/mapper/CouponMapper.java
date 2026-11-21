package com.evcharging.membership.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface CouponMapper {
    long countCoupons(@Param("userId") Long userId, @Param("status") String status);

    List<IssueRow> pageCoupons(@Param("userId") Long userId, @Param("status") String status,
                               @Param("offset") long offset, @Param("pageSize") int pageSize);

    String memberLevel(@Param("userId") Long userId);

    long countActivities(@Param("status") String status);

    List<ActivityRow> pageActivities(@Param("status") String status,
                                     @Param("offset") long offset, @Param("pageSize") int pageSize);

    ActivityRow activity(@Param("activityId") Long activityId, @Param("lock") boolean lock);

    List<ActivityStats> activityStats(@Param("ids") List<Long> ids);

    long targetCount(@Param("activity") ActivityRow activity, @Param("keyword") String keyword);
    List<TargetRow> targets(@Param("activity") ActivityRow activity, @Param("keyword") String keyword,
                            @Param("offset") long offset, @Param("pageSize") int pageSize);

    MemberRow lockMember(@Param("userId") Long userId);

    OrderRow order(@Param("orderId") Long orderId);

    IssueRow lockIssue(@Param("issueId") Long issueId);

    Long redemptionForOrder(@Param("orderId") Long orderId);

    int stationExists(@Param("id") Long id);

    int fleetExists(@Param("id") Long id);

    int memberExists(@Param("id") Long id);

    void insertActivity(@Param("row") Map<String, Object> row);

    int updateActivityStatus(@Param("activityId") Long activityId, @Param("status") String status,
                             @Param("at") LocalDateTime at);

    void insertIssue(@Param("row") Map<String, Object> row);

    int incrementIssuedCount(@Param("activityId") Long activityId, @Param("amount") int amount,
                             @Param("at") LocalDateTime at);

    void insertRedemption(@Param("row") Map<String, Object> row);

    int markIssueUsed(@Param("issueId") Long issueId);

    record ActivityRow(Long id, String activityName, BigDecimal faceValue, BigDecimal thresholdAmount,
                       Long applicableStationId, String targetMemberLevel, Long targetFleetId,
                       Long targetUserId, String targetRule, LocalDateTime validFrom, LocalDateTime validTo,
                       int totalQuota, int issuedCount, String redeemRule, String status, Long createdBy,
                       LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    record ActivityStats(Long activityId, long actualIssuedCount, long redeemedCount, BigDecimal redemptionRatePct) {
    }

    record TargetRow(Long userId, String phoneMask, String memberLevel, Long fleetId) {
    }

    record IssueRow(Long id, Long activityId, Long userId, String couponCode, BigDecimal faceValueSnapshot,
                    BigDecimal thresholdSnapshot, LocalDateTime validFrom, LocalDateTime validTo,
                    Long applicableStationIdSnapshot, String targetMemberLevelSnapshot, String status,
                    LocalDateTime issuedAt) {
    }

    record MemberRow(Long id, String status, String memberLevel, Long fleetId) {
    }

    record OrderRow(Long id, Long userId, Long stationId, Long operatorId, String memberLevel) {
    }
}
