package com.jeoninhighschool.vstyle.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeoninhighschool.vstyle.ui.theme.Accent
import com.jeoninhighschool.vstyle.ui.theme.LocalPalette

/**
 * 오픈소스 라이브러리 및 모델 정보
 */
data class OpenSourceItem(
    val name: String,
    val author: String,
    val license: String,
    val role: String,
    val licenseText: String
)

private const val APACHE_2_SUMMARY = """Copyright (c) The Authors / Contributors.

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License."""

private const val MIT_SUMMARY = """Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE."""

private const val APPLE_SAMPLE_SUMMARY = """Copyright (C) Apple Inc. All Rights Reserved.

Your use of this Apple software is governed by the Apple Sample Code License.
Please see the license terms provided with the Apple developer materials.
Redistribution and use in source and binary forms, with or without modification,
are permitted provided that the copyright notice and this warranty disclaimer appear."""

private const val CC_BY_4_SUMMARY = """Creative Commons Attribution 4.0 International (CC BY 4.0)

Copyright (c) Google LLC and Open Images contributors.

You are free to:
- Share: copy and redistribute the material in any medium or format
- Adapt: remix, transform, and build upon the material for any purpose, even commercially.

Under the following terms:
- Attribution: You must give appropriate credit, provide a link to the license, and indicate if changes were made.
- Detailed attribution: See attribution_dfine_n_fashion_v3.csv in tools/train."""

private val OPEN_SOURCE_LIST = listOf(
    OpenSourceItem(
        name = "AndroidX & Jetpack Compose",
        author = "The Android Open Source Project (Google LLC)",
        license = "Apache License 2.0",
        role = "모던 선언형 UI 프레임워크, 수명 주기 관리 및 앱 기초 구성요소",
        licenseText = APACHE_2_SUMMARY
    ),
    OpenSourceItem(
        name = "Kotlin & KotlinX (Coroutines, Serialization)",
        author = "JetBrains s.r.o. & Kotlin Authors",
        license = "Apache License 2.0",
        role = "비동기 코루틴 처리, 스케줄링 및 JSON 데이터 직렬화",
        licenseText = APACHE_2_SUMMARY
    ),
    OpenSourceItem(
        name = "ONNX Runtime (Android)",
        author = "Microsoft Corporation",
        license = "MIT License",
        role = "온디바이스 딥러닝 추론 엔진 (음성 호출어 감지 및 비전 모델 실행)",
        licenseText = MIT_SUMMARY
    ),
    OpenSourceItem(
        name = "LiteRT & LiteRT-LM",
        author = "Google LLC",
        license = "Apache License 2.0",
        role = "온디바이스 초경량 AI(Gemma Vision 등) 런타임 추론 환경",
        licenseText = APACHE_2_SUMMARY
    ),
    OpenSourceItem(
        name = "CameraX",
        author = "The Android Open Source Project (Google LLC)",
        license = "Apache License 2.0",
        role = "카메라 프리뷰, 실시간 옷 촬영 및 이미지 캡처 파이프라인",
        licenseText = APACHE_2_SUMMARY
    ),
    OpenSourceItem(
        name = "Google ML Kit",
        author = "Google LLC",
        license = "Apache License 2.0",
        role = "온디바이스 한글/영문 텍스트(OCR) 인식 및 GenAI 프롬프트 인터페이스",
        licenseText = APACHE_2_SUMMARY
    ),
    OpenSourceItem(
        name = "Room Database & SQLite",
        author = "The Android Open Source Project (Google LLC)",
        license = "Apache License 2.0",
        role = "등록된 옷과 코디 데이터를 관리하는 온디바이스 로컬 데이터베이스",
        licenseText = APACHE_2_SUMMARY
    ),
    OpenSourceItem(
        name = "Accompanist Permissions",
        author = "Google LLC",
        license = "Apache License 2.0",
        role = "카메라 및 마이크 권한 요청 인터페이스",
        licenseText = APACHE_2_SUMMARY
    ),
    OpenSourceItem(
        name = "openWakeWord",
        author = "David Scripka",
        license = "Apache License 2.0",
        role = "온디바이스 음성 호출어(\"헤이 스타일\") 감지 및 Mel-Spectrogram 음향 처리",
        licenseText = APACHE_2_SUMMARY
    ),
    OpenSourceItem(
        name = "Supertonic-3",
        author = "Supertone Inc.",
        license = "MIT (Code) / OpenRAIL-M (Model Weights)",
        role = "온디바이스 자연어 한국어 음성 합성(44.1kHz 신경망 TTS)",
        licenseText = "$MIT_SUMMARY\n\n---\nModel weights are distributed under OpenRAIL-M (Responsible AI License): use must comply with the license's use restrictions and attribution terms."
    ),
    OpenSourceItem(
        name = "sherpa-onnx",
        author = "k2-fsa / Next-gen Kaldi",
        license = "Apache License 2.0",
        role = "온디바이스 Silero VAD 음성 구간 분할 및 SenseVoice STT 추론 프레임워크",
        licenseText = APACHE_2_SUMMARY
    ),
    OpenSourceItem(
        name = "Silero VAD",
        author = "Silero Team",
        license = "MIT License",
        role = "온디바이스 실시간 음성 구간 감지(VAD) 및 긴 문장 무음 종료 판정",
        licenseText = MIT_SUMMARY
    ),
    OpenSourceItem(
        name = "SenseVoice (sherpa-onnx ONNX export)",
        author = "Alibaba FunAudioLLM / k2-fsa",
        license = "SenseVoice Model License / Apache License 2.0",
        role = "온디바이스 다국어·한국어 음성인식(CTC 기반 ASR)",
        licenseText = APACHE_2_SUMMARY
    ),
    OpenSourceItem(
        name = "KcELECTRA (Toxic Classifier)",
        author = "Junbum Lee (Beomi)",
        license = "Apache License 2.0",
        role = "한국어 댓글 유해성 및 악성 표현 감지 온디바이스 언어 모델",
        licenseText = APACHE_2_SUMMARY
    ),
    OpenSourceItem(
        name = "MobileCLIP",
        author = "Apple Inc.",
        license = "Apple Sample Code / MIT",
        role = "옷 사진의 색상·무늬 및 아이템 특성 벡터 임베딩 분석 모델",
        licenseText = APPLE_SAMPLE_SUMMARY
    ),
    OpenSourceItem(
        name = "D-FINE (Fashion Detector)",
        author = "Yian Zhao, Wenyu Liu, et al.",
        license = "Apache License 2.0",
        role = "옷 및 패션 아이템 13개 클래스(상의, 하의, 아우터 등) 온디바이스 실시간 바운딩 박스 검출 모델",
        licenseText = APACHE_2_SUMMARY
    ),
    OpenSourceItem(
        name = "Open Images Dataset V7",
        author = "Google LLC & Contributors",
        license = "CC BY 4.0",
        role = "의류 및 패션 아이템 검출 모델 학습용 데이터셋 및 어노테이션",
        licenseText = CC_BY_4_SUMMARY
    ),
    OpenSourceItem(
        name = "Google Play Services Blockstore",
        author = "Google LLC",
        license = "Android SDK License",
        role = "앱 재설치 시 비식별 무작위 식별자 안전 보존",
        licenseText = APACHE_2_SUMMARY
    )
)

/**
 * 설정 서브 페이지: 오픈소스 라이선스 목록 화면
 */
@Composable
fun OpenSourceLicensesScreen(
    backLabel: String = "앱 정보",
    speak: (String) -> Unit = {},
    onBack: () -> Unit
) {
    val p = LocalPalette.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ScreenHeader(title = "오픈소스 라이선스", backLabel = backLabel, onBack = onBack)

        // 상단 안내 배너
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = p.primary.copy(alpha = 0.08f),
            border = BorderStroke(1.5.dp, p.primary.copy(alpha = 0.25f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("📜", fontSize = 18.sp)
                    Text("오픈소스 소프트웨어 고지", fontSize = 15.sp, fontWeight = FontWeight.Black, color = p.textMain)
                }
                Text(
                    "V-STYLE은 열린 개발 생태계와 학술 연구진의 기여를 존중합니다. 본 앱에 적용된 주요 오픈소스 라이브러리와 사전학습 모델의 라이선스는 아래와 같으며, 카드를 누르면 상세 전문을 확인하실 수 있습니다.",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 18.sp,
                    color = p.textSub
                )
            }
        }

        // 라이선스 항목 목록
        OPEN_SOURCE_LIST.forEach { item ->
            OpenSourceLicenseCard(item = item, speak = speak)
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun OpenSourceLicenseCard(
    item: OpenSourceItem,
    speak: (String) -> Unit
) {
    val p = LocalPalette.current
    var expanded by remember { mutableStateOf(false) }

    StyleCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = {
            expanded = !expanded
            if (expanded) {
                speak("${item.name}, 라이선스 ${item.license} 상세를 열었습니다.")
            }
        }
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = item.name,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Black,
                        color = p.textMain
                    )
                    Text(
                        text = item.author,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = p.textSub
                    )
                }

                // 라이선스 뱃지
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (item.license.contains("MIT")) Accent.Blue.copy(alpha = 0.15f)
                    else if (item.license.contains("Apache")) Accent.EmeraldBg
                    else if (item.license.contains("CC BY")) Accent.AmberBg
                    else p.border.copy(alpha = 0.4f),
                    border = BorderStroke(
                        1.dp,
                        if (item.license.contains("MIT")) Accent.Blue.copy(alpha = 0.4f)
                        else if (item.license.contains("Apache")) Accent.EmeraldDark.copy(alpha = 0.3f)
                        else if (item.license.contains("CC BY")) Accent.AmberDark.copy(alpha = 0.3f)
                        else p.border
                    )
                ) {
                    Text(
                        text = item.license,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (item.license.contains("MIT")) Accent.Blue
                        else if (item.license.contains("Apache")) Accent.EmeraldDark
                        else if (item.license.contains("CC BY")) Accent.AmberDark
                        else p.textMain,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            // 역할 설명
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = p.bg.copy(alpha = 0.6f)
            ) {
                Text(
                    text = item.role,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Normal,
                    lineHeight = 17.sp,
                    color = p.textSub,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }

            // 전문 펼치기/접기 버튼
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (expanded) "▲ 라이선스 전문 닫기" else "▼ 라이선스 전문 보기",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.primary
                )
            }

            // 펼쳐지는 라이선스 전문 영역
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = p.border.copy(alpha = 0.25f),
                    border = BorderStroke(1.dp, p.border.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = item.licenseText,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 16.sp,
                        color = p.textSub,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
    }
}

