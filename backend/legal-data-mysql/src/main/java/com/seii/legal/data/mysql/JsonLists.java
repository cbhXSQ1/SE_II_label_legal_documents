package com.seii.legal.data.mysql;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.springframework.dao.DataRetrievalFailureException;

final class JsonLists {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    static final TypeReference<List<String>> STRINGS = new TypeReference<>() {};

    private JsonLists() {}

    static String encode(List<?> values) {
        try {
            return values == null ? null : MAPPER.writeValueAsString(values);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("无法序列化列表", e);
        }
    }

    static <T> List<T> decode(String json, TypeReference<List<T>> type) {
        try {
            return json == null ? null : MAPPER.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new DataRetrievalFailureException("无法读取列表", e);
        }
    }
}
