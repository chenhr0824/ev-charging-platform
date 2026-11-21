package com.evcharging.membership.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface OnboardingMapper {
    Long ownerRole();
    void insertAccount(@Param("row") Map<String, Object> row);
    void insertMember(@Param("row") Map<String, Object> row);
    void insertWallet(@Param("userId") Long userId);
    void insertRole(@Param("accountId") Long accountId, @Param("roleId") Long roleId);
    void insertOnboarding(@Param("userId") Long userId);
    Member lockMember(@Param("userId") Long userId);
    void insertVerification(@Param("row") Map<String, Object> row);
    Verification verification(@Param("id") Long id, @Param("lock") boolean lock);
    List<Verification> pending(@Param("offset") long offset, @Param("limit") int limit);
    long pendingCount();
    int setMemberRealNameStatus(@Param("userId") Long userId, @Param("status") String status);
    int review(@Param("id") Long id, @Param("status") String status, @Param("actor") Long actor,
               @Param("note") String note, @Param("at") LocalDateTime at);
    Long onboardingIssue(@Param("userId") Long userId);
    int onboardingExists(@Param("userId") Long userId);
    Long welcomeActivity(@Param("lock") boolean lock);
    int setWelcomeActivity(@Param("activityId") Long activityId);
    int recordWelcomeIssue(@Param("userId") Long userId, @Param("issueId") Long issueId);

    record Member(Long id, Long accountId, String status, String realNameStatus) { }
    record Verification(Long id, Long userId, String nameMask, String documentMask, String status,
                        LocalDateTime submittedAt, LocalDateTime reviewedAt, Long reviewedBy, String reviewNote) { }
}
