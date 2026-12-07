package com.evcharging.membership.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface ProfileVehicleMapper {
    MemberRow lockMember(@Param("userId") Long userId);

    ProfileRow findProfile(@Param("userId") Long userId, @Param("accountId") Long accountId);

    boolean phoneInUse(@Param("hash") String hash, @Param("accountId") Long accountId);

    int updatePhone(@Param("accountId") Long accountId, @Param("cipher") byte[] cipher,
                    @Param("mask") String mask, @Param("hash") String hash);

    long countVehicles(@Param("userId") Long userId, @Param("accountId") Long accountId);

    List<BoundVehicleRow> findVehicles(@Param("userId") Long userId, @Param("accountId") Long accountId,
                                       @Param("limit") int limit, @Param("offset") long offset);

    VehicleRow lockVehicleByHash(@Param("hash") String hash);

    VehicleRow lockVehicle(@Param("vehicleId") Long vehicleId);

    BindingRow activeBinding(@Param("vehicleId") Long vehicleId);

    BindingRow ownedBinding(@Param("userId") Long userId, @Param("bindingId") Long bindingId,
                            @Param("lock") boolean lock);

    boolean hasActiveOrder(@Param("vehicleId") Long vehicleId);

    LocalDateTime lastUnboundAt(@Param("vehicleId") Long vehicleId);

    int insertVehicle(NewVehicle vehicle);

    int insertBinding(NewBinding binding);

    int endBinding(@Param("bindingId") Long bindingId, @Param("userId") Long userId,
                   @Param("unboundAt") LocalDateTime unboundAt);

    record MemberRow(Long id, Long accountId, String status) {
    }

    record ProfileRow(Long id, Long accountId, String phoneMask, String realNameStatus,
                      String memberLevel, String registerChannel, LocalDateTime registeredAt,
                      Long fleetId, BigDecimal memberMonthlyLimit, String status) {
    }

    record BoundVehicleRow(Long id, Long bindingId, String plateMask, String model,
                           BigDecimal batteryCapacityKwh, BigDecimal maxChargePowerKw,
                           boolean fastChargeSupported, String status, LocalDateTime boundAt) {
    }

    record VehicleRow(Long id, String plateMask, String model, BigDecimal batteryCapacityKwh,
                      BigDecimal maxChargePowerKw, boolean fastChargeSupported, String status) {
    }

    record BindingRow(Long id, Long vehicleId, Long userId, String status, LocalDateTime boundAt) {
    }

    final class NewVehicle {
        private Long id;
        private final String hash;
        private final byte[] cipher;
        private final String mask;
        private final String model;
        private final BigDecimal batteryCapacityKwh;
        private final BigDecimal maxChargePowerKw;
        private final boolean fastChargeSupported;

        public NewVehicle(String hash, byte[] cipher, String mask, String model,
                          BigDecimal batteryCapacityKwh, BigDecimal maxChargePowerKw,
                          boolean fastChargeSupported) {
            this.hash = hash;
            this.cipher = cipher;
            this.mask = mask;
            this.model = model;
            this.batteryCapacityKwh = batteryCapacityKwh;
            this.maxChargePowerKw = maxChargePowerKw;
            this.fastChargeSupported = fastChargeSupported;
        }

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getHash() { return hash; }
        public byte[] getCipher() { return cipher; }
        public String getMask() { return mask; }
        public String getModel() { return model; }
        public BigDecimal getBatteryCapacityKwh() { return batteryCapacityKwh; }
        public BigDecimal getMaxChargePowerKw() { return maxChargePowerKw; }
        public boolean isFastChargeSupported() { return fastChargeSupported; }
    }

    final class NewBinding {
        private Long id;
        private final Long vehicleId;
        private final Long userId;
        private final LocalDateTime boundAt;

        public NewBinding(Long vehicleId, Long userId, LocalDateTime boundAt) {
            this.vehicleId = vehicleId;
            this.userId = userId;
            this.boundAt = boundAt;
        }

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getVehicleId() { return vehicleId; }
        public Long getUserId() { return userId; }
        public LocalDateTime getBoundAt() { return boundAt; }
    }
}
