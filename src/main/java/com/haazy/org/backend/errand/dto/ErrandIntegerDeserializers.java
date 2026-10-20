package com.haazy.org.backend.errand.dto;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/** 심부름 요청의 정수 필드에서 소수의 자동 절삭을 방지합니다. */
public final class ErrandIntegerDeserializers {
    private ErrandIntegerDeserializers() {
    }

    public static final class CategoryId extends ValueDeserializer<Long> {
        @Override
        public Long deserialize(JsonParser parser, DeserializationContext context) {
            if (parser.currentToken() != JsonToken.VALUE_NUMBER_INT) {
                return context.reportInputMismatch(Long.class, "카테고리 ID는 JSON 정수여야 합니다.");
            }
            return parser.getLongValue();
        }
    }

    public static final class Price extends ValueDeserializer<Integer> {
        @Override
        public Integer deserialize(JsonParser parser, DeserializationContext context) {
            if (parser.currentToken() != JsonToken.VALUE_NUMBER_INT) {
                return context.reportInputMismatch(Integer.class, "보상금은 JSON 정수여야 합니다.");
            }
            return parser.getIntValue();
        }
    }
}
