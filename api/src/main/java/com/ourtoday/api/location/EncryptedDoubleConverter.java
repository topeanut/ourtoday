package com.ourtoday.api.location;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** 위경도를 암호문 문자열로 저장. Double.toString 은 정확히 왕복하므로 값 손실 없음 */
@Converter
public class EncryptedDoubleConverter implements AttributeConverter<Double, String> {

    private final LocationCrypto crypto;

    public EncryptedDoubleConverter(LocationCrypto crypto) {
        this.crypto = crypto;
    }

    @Override
    public String convertToDatabaseColumn(Double value) {
        return value == null ? null : crypto.encrypt(Double.toString(value));
    }

    @Override
    public Double convertToEntityAttribute(String stored) {
        return stored == null ? null : Double.valueOf(crypto.decrypt(stored));
    }
}
