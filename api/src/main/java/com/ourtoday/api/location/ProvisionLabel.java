package com.ourtoday.api.location;

/** 통보 문구에 쓰는 제공 종류 표현. 대략 위치와 이동 경로는 같은 COARSE 종류·같은 10분 묶음이라 문구도 하나로 합친다 */
enum ProvisionLabel {
    COARSE("대략 위치·이동 경로"),
    PRECISE("정확한 위치");

    final String text;

    ProvisionLabel(String text) {
        this.text = text;
    }
}
