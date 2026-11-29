package com.ourtoday.api.location;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 실시간 위치 공유 기능 스위치 (app.location.sharing-enabled, 기본 꺼짐).
 * 위치기반서비스사업 신고·스토어 심사 전에는 꺼 두고, 다른 기능부터 출시한다.
 * 꺼져 있으면 위치 API 는 전부 404. 저장된 데이터·커플 해제/탈퇴 정리·암호화 이전은 그대로 동작
 */
@Component
public class LocationFeature {

    private final boolean enabled;

    public LocationFeature(@Value("${app.location.sharing-enabled:false}") boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isEnabled() {
        return enabled;
    }
}
