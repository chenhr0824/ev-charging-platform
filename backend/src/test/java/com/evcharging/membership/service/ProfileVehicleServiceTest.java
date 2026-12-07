package com.evcharging.membership.service;

import com.evcharging.common.BusinessException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ProfileVehicleServiceTest {
    @Test
    void rejectsPlaceholderPhoneNumbers() {
        assertThrows(BusinessException.class, () -> ProfileVehicleService.normalizePhone("0000000"));
        assertThrows(BusinessException.class, () -> ProfileVehicleService.normalizePhone(" +0000000 "));
        assertThrows(BusinessException.class, () -> ProfileVehicleService.normalizePhone("10000000000"));
    }

    @Test
    void normalizesMainlandPhoneAndKeepsInternationalPhone() {
        assertEquals("13800000000", ProfileVehicleService.normalizePhone("+8613800000000"));
        assertEquals("+442071838750", ProfileVehicleService.normalizePhone("+442071838750"));
    }
}
