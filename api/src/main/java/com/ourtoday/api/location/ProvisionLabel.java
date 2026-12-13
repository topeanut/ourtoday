package com.ourtoday.api.location;

/** 통보 문구에 쓰는 제공 종류 표현 (AccessKind 와 별개 — 대략 위치/이동 경로는 둘 다 COARSE 로 기록됨) */
enum ProvisionLabel {
    APPROX("대략 위치"),
    TRACK("이동 경로"),
    PRECISE("정확한 위치");

    final String text;

    ProvisionLabel(String text) {
        this.text = text;
    }
}
