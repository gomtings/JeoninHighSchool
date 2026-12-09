package com.jeoninhighschool.vstyle.ai

/** 받아 둔 리소스 묶음의 상태. [label]은 앱 정보 화면과 화면 읽기에 쓴다. */
enum class ResourceStatus(val label: String) {
    UP_TO_DATE("최신 버전"),
    UPDATE_AVAILABLE("업데이트 있음"),
    NOT_INSTALLED("설치 안 됨"),
    UNVERIFIED("서버 확인 못함")
}
