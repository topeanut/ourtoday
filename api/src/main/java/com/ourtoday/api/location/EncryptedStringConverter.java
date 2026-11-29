package com.ourtoday.api.location;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** 경로(polyline) 등 위치 문자열을 암호문으로 저장. 이전 평문 행은 읽을 때 그대로 통과 */
@Converter
public class EncryptedStringConverter implements AttributeConverter<String, String> {

    private final LocationCrypto crypto;

    public EncryptedStringConverter(LocationCrypto crypto) {
        this.crypto = crypto;
    }

    @Override
    public String convertToDatabaseColumn(String value) {
        return value == null ? null : crypto.encrypt(value);
    }

    @Override
    public String convertToEntityAttribute(String stored) {
        return stored == null ? null : crypto.decrypt(stored);
    }
}
