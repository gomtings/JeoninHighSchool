package com.jeoninhighschool.vstyle.speech

/**
 * 앱 음성 안내를 실제로 켤지. 토크백 같은 화면 읽기 프로그램이 켜져 있으면 앱은 자체 음성으로 말하지 않는다.
 * 두 목소리가 동시에 읽으면 어느 쪽도 알아듣기 어렵고, 읽는 속도와 목소리는 사용자가 토크백에서 정해 둔 것이 우선이기 때문이다.
 * [userSetting]은 사용자가 설정에서 고른 값이고 그대로 보존된다(토크백을 끄면 그 값으로 돌아간다).
 */
fun effectiveVoiceGuide(userSetting: Boolean, screenReaderOn: Boolean): Boolean = userSetting && !screenReaderOn
