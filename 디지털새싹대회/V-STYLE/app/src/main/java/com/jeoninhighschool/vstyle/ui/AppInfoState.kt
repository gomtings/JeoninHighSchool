package com.jeoninhighschool.vstyle.ui

import com.jeoninhighschool.vstyle.ai.ResourceStatus

/** 앱 정보 화면의 리소스 한 줄. 설치된 버전이 없으면 [installedVersion]이 null이라 화면에 "없음"으로 보인다. */
data class ResourceInfoRow(
    val title: String,
    val role: String,
    val status: ResourceStatus,
    val installedVersion: String?,
    val latestVersion: String?,
    val sizeText: String?,
    val note: String? = null
)

/** 앱 정보 화면의 상태. [serverMessage]는 서버 목록을 확인한 결과(실패하면 이유)다. */
data class AppInfoState(
    val loading: Boolean = true,
    val serverMessage: String? = null,
    val rows: List<ResourceInfoRow> = emptyList(),
    val nanoAvailable: Boolean? = null
)
