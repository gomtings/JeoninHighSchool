# Windows 내장 한국어 음성(SAPI)으로 문장을 합성해 16kHz 16bit mono wav로 저장한다.
# make_ko_clips.py가 작업 목록(JSON)을 만들어 이 스크립트를 한 번 호출한다.
#
# 사용: powershell -NoProfile -ExecutionPolicy Bypass -File synthesize_sapi.ps1 -JobsFile jobs.json
# jobs.json: [{"out": "경로.wav", "voice": "Microsoft Heami", "rate": 0, "text": "헤이 스타일"}, ...]
param(
    [Parameter(Mandatory = $true)][string]$JobsFile,
    [switch]$ListVoices
)

[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
Add-Type -AssemblyName System.Speech
$synth = New-Object System.Speech.Synthesis.SpeechSynthesizer

if ($ListVoices) {
    $synth.GetInstalledVoices() | Where-Object { $_.VoiceInfo.Culture.Name -eq 'ko-KR' } | ForEach-Object { $_.VoiceInfo.Name }
    exit 0
}

$format = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(
    16000,
    [System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen,
    [System.Speech.AudioFormat.AudioChannel]::Mono)

$jobs = Get-Content -Raw -Encoding UTF8 $JobsFile | ConvertFrom-Json
$currentVoice = $null
$done = 0
foreach ($job in $jobs) {
    if ($job.voice -ne $currentVoice) {
        $synth.SelectVoice($job.voice)
        $currentVoice = $job.voice
    }
    $synth.Rate = [int]$job.rate
    $synth.SetOutputToWaveFile($job.out, $format)
    $synth.Speak($job.text)
    $synth.SetOutputToNull()
    $done++
    if ($done % 100 -eq 0) { Write-Host "  합성 $done / $($jobs.Count)" }
}
$synth.Dispose()
Write-Host "합성 완료: $done 개"
