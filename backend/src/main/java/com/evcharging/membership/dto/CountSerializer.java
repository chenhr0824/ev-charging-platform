package com.evcharging.membership.dto;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import java.io.IOException;

public final class CountSerializer extends JsonSerializer<Long> {
    @Override public void serialize(Long value, JsonGenerator output, SerializerProvider provider) throws IOException {
        output.writeNumber(value);
    }
}
