package com.sixbean.testpike.core.session.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Jackson-backed writer for the captured-entry rows (single implementation of
 * {@link RowJsonWriter}; the composer owns the refusal wording, so this class
 * only hands Jackson failures upward).
 */
@Component
public class JacksonRowJsonWriter implements RowJsonWriter {

    private final ObjectMapper objectMapper;

    public JacksonRowJsonWriter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public String write(List<Map<String, Object>> rows) throws IOException {
        return objectMapper.writeValueAsString(rows);
    }
}
