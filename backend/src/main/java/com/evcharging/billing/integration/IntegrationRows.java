package com.evcharging.billing.integration;

import java.math.BigDecimal;

public class IntegrationRows {

    public static class GunRow {
        public Long gunId;
        public Long pileId;
        public Long stationId;
        public Long stationOperatorId;
        public Long operatorId;
        public BigDecimal maxPowerKw;
        public Integer gunEnabled;
        public String gunStatus;
        public Boolean gunRetired;
        public Integer pileEnabled;
        public String pileStatus;
        public Boolean pileRetired;
        public String stationStatus;
        public Integer operatorEnabled;
    }

    public static class MemberRow {
        public Long userId;
        public Long accountId;
        public Long fleetId;
        public String memberStatus;
        public BigDecimal memberMonthlyLimit;
        public String accountStatus;
    }

    public static class VehicleBindingRow {
        public Long vehicleId;
        public Long userId;
        public String vehicleStatus;
        public String bindingStatus;
    }

    public static class FleetRow {
        public Long id;
        public String status;
        public BigDecimal creditLimit;
    }

    public static class CouponRow {
        public Long issueId;
        public Long userId;
        public String status;
        public BigDecimal faceValue;
        public BigDecimal thresholdAmount;
        public java.time.LocalDateTime validFrom;
        public java.time.LocalDateTime validTo;
        public Long applicableStationId;
        public String targetMemberLevel;
        public BigDecimal redeemedAmount;
    }
}
