package com.evcharging.billing.service;

import com.evcharging.common.TimeSupport;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Component;

@Component
public class BusinessNumberGenerator {
    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");
    private static final char[] ALPHABET = "0123456789ABCDEFGHJKLMNPQRSTUVWXYZ".toCharArray();
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public BusinessNumberGenerator(Clock clock) {
        this.clock = clock;
    }

    public String orderNo() {
        return "ORD" + stamp() + suffix(4);
    }

    public String refundNo() {
        return "REF" + stamp() + suffix(4);
    }

    private String stamp() {
        return java.time.LocalDateTime.ofInstant(clock.instant(), TimeSupport.SHANGHAI).format(FORMAT);
    }

    private String suffix(int length) {
        StringBuilder builder = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            builder.append(ALPHABET[random.nextInt(ALPHABET.length)]);
        }
        return builder.toString();
    }
}
