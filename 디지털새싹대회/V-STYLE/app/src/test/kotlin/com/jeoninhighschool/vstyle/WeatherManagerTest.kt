package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.OutfitPlanner
import com.jeoninhighschool.vstyle.community.roundWeatherCoord
import com.jeoninhighschool.vstyle.community.RemoteWeather
import com.jeoninhighschool.vstyle.weather.WeatherManager
import com.jeoninhighschool.vstyle.weather.WeatherResult
import org.junit.Assert.assertEquals
import org.junit.Test

class WeatherManagerTest {

    @Test
    fun feelingFollowsTheTemperature() {
        assertEquals("기온 -1°C, 매우 춥고 쌀쌀함 (눈 내림, 추움)", WeatherManager.describe(-1, "눈 내림, 추움"))
        assertEquals("기온 0°C, 쌀쌀함 (맑고 화창함)", WeatherManager.describe(0, "맑고 화창함"))
        assertEquals("기온 11°C, 선선함 (구름 조금 / 흐림)", WeatherManager.describe(11, "구름 조금 / 흐림"))
        assertEquals("기온 20°C, 포근함 (맑고 화창함)", WeatherManager.describe(20, "맑고 화창함"))
        assertEquals("기온 26°C, 무덥고 더움 (비 옴, 습함)", WeatherManager.describe(26, "비 옴, 습함"))
    }

    @Test
    fun serverConditionCodesBecomeTheSamePhrasesAsBefore() {
        assertEquals("맑고 화창함", WeatherManager.conditionPhrase("clear"))
        assertEquals("구름 조금 / 흐림", WeatherManager.conditionPhrase("cloudy"))
        assertEquals("비 옴, 습함", WeatherManager.conditionPhrase("rain"))
        assertEquals("눈 내림, 추움", WeatherManager.conditionPhrase("snow"))
        assertEquals("안개 낌", WeatherManager.conditionPhrase("fog"))
        assertEquals("소나기 / 뇌우", WeatherManager.conditionPhrase("thunder"))
        // 서버가 새 상태를 추가해도 앱이 깨지지 않는다
        assertEquals("구름 조금", WeatherManager.conditionPhrase("hail"))
    }

    @Test
    fun buildsTheSentenceFromAServerResponse() {
        val w = RemoteWeather(temp = 11, condition = "cloudy", source = "kma", ageSec = 412, stale = false, attribution = "출처: 기상청")
        assertEquals("기온 11°C, 선선함 (구름 조금 / 흐림)", WeatherManager.buildText(w))
    }

    @Test
    fun theSentenceKeepsWorkingForTheOutfitPlanner() {
        val text = WeatherManager.buildText(RemoteWeather(-3, "snow", "open_meteo", 0, false, ""))
        assertEquals(-3, OutfitPlanner.parseTemperature(text))
    }

    @Test
    fun noteShowsStalenessAndAttributionOnlyWhenThereIsSomethingToSay() {
        assertEquals("", WeatherResult("기온 11°C", attribution = "", staleMinutes = null).note)
        assertEquals("출처: 기상청", WeatherResult("기온 11°C", "출처: 기상청", null).note)
        assertEquals("45분 전 정보 · 출처: 기상청", WeatherResult("기온 11°C", "출처: 기상청", 45).note)
        assertEquals("2시간 전 정보", WeatherResult("기온 11°C", "", 130).note)
    }

    @Test
    fun coordinatesAreRoundedBeforeTheyLeaveTheDevice() {
        // 서버에는 정확한 위치 대신 0.05도(약 5km) 단위로 뭉친 값만 보낸다
        assertEquals("37.55", roundWeatherCoord(37.5665))
        assertEquals("127.00", roundWeatherCoord(126.978))
        assertEquals("-33.85", roundWeatherCoord(-33.8688))
        assertEquals("0.00", roundWeatherCoord(0.01))
    }
}
