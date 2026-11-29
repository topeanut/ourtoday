package com.ourtoday.api.location;

import com.ourtoday.api.auth.JwtProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 위치 좌표·경로의 저장 암호화 (AES-256-GCM).
 * <p>
 * 키: {@code LOCATION_ENCRYPTION_KEY}(base64 32바이트)가 있으면 그 키(k1)로 잠그고,
 * 없으면 서버에 이미 있는 JWT 비밀값에서 위치 전용 키(j1)를 파생해 쓴다 (새 환경변수 없이 배포 가능).
 * 암호문에 키 표시를 남겨 두 키로 잠근 데이터를 모두 풀 수 있다.
 * <b>주의</b>: 전용 키 없이 JWT 비밀값을 바꾸면 j1 데이터를 풀 수 없다 — 바꾸기 전에 전용 키를 먼저 넣고 재암호화할 것.
 * <p>
 * 형식: {@code enc:<kid>:<base64(iv 12바이트 || 암호문+태그)>}. 접두사가 없으면 이전 평문으로 보고 그대로 돌려준다.
 */
@Component
public class LocationCrypto {

    static final String PREFIX = "enc:";
    private static final String DEDICATED_KID = "k1";
    private static final String DERIVED_KID = "j1";
    private static final byte[] DERIVE_INFO = "ourtoday-location-encryption-v1".getBytes(StandardCharsets.UTF_8);
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecureRandom random = new SecureRandom();
    private final Map<String, SecretKey> keys = new LinkedHashMap<>();
    private final String primaryKid;

    public LocationCrypto(@Value("${app.location.encryption-key:}") String dedicatedKey, JwtProperties jwt) {
        keys.put(DERIVED_KID, derive(jwt.secret()));
        if (dedicatedKey != null && !dedicatedKey.isBlank()) {
            byte[] raw = Base64.getDecoder().decode(dedicatedKey.trim());
            if (raw.length != 32) {
                throw new IllegalStateException("LOCATION_ENCRYPTION_KEY 는 base64 로 인코딩한 32바이트여야 합니다");
            }
            keys.put(DEDICATED_KID, new SecretKeySpec(raw, "AES"));
            primaryKid = DEDICATED_KID;
        } else {
            primaryKid = DERIVED_KID;
        }
    }

    public String encrypt(String plain) {
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, keys.get(primaryKid), new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(primaryKid.getBytes(StandardCharsets.UTF_8));
            byte[] ct = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = ByteBuffer.allocate(iv.length + ct.length).put(iv).put(ct).array();
            return PREFIX + primaryKid + ":" + Base64.getEncoder().encodeToString(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("위치 데이터 암호화 실패", e);
        }
    }

    /** 접두사 없는 값은 이전 평문 → 그대로. 키를 모르거나 변조되면 예외 */
    public String decrypt(String stored) {
        if (!isEncrypted(stored)) {
            return stored;
        }
        int sep = stored.indexOf(':', PREFIX.length());
        if (sep < 0) {
            throw new IllegalStateException("위치 데이터 형식 오류");
        }
        String kid = stored.substring(PREFIX.length(), sep);
        SecretKey key = keys.get(kid);
        if (key == null) {
            throw new IllegalStateException("위치 데이터 복호화 키 없음: " + kid);
        }
        try {
            byte[] in = Base64.getDecoder().decode(stored.substring(sep + 1));
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, in, 0, IV_BYTES));
            cipher.updateAAD(kid.getBytes(StandardCharsets.UTF_8));
            byte[] plain = cipher.doFinal(in, IV_BYTES, in.length - IV_BYTES);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("위치 데이터 복호화 실패", e);
        }
    }

    public boolean isEncrypted(String stored) {
        return stored != null && stored.startsWith(PREFIX);
    }

    private static SecretKey derive(String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return new SecretKeySpec(mac.doFinal(DERIVE_INFO), "AES");
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("위치 암호화 키 파생 실패", e);
        }
    }
}
