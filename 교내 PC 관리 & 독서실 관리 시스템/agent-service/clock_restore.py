"""윈도우 시계 복구: 조작이 감지되면 시스템 시계를 신뢰 시각으로 되돌린다.

SetLocalTime 은 관리자 권한과 SeSystemtimePrivilege 가 필요하다 (관리자 토큰에서도 기본은 꺼져 있어서 직접 켠다).

주의: 신뢰 시각은 단조 시계 기준이다. 절전/최대 절전 중 단조 시계가 멈추는 환경이면, 절전에서 깨어난 직후를
'조작'으로 오판해 시계를 **과거로** 돌릴 수 있다. 학생 노트북에 켜기 전에 절전 테스트를 반드시 할 것.
"""
import ctypes
import sys
from ctypes import wintypes


class SYSTEMTIME(ctypes.Structure):
    _fields_ = [(n, wintypes.WORD) for n in
                ("wYear", "wMonth", "wDayOfWeek", "wDay", "wHour", "wMinute", "wSecond", "wMilliseconds")]


def to_systemtime(dt):
    """datetime(로컬 시간) -> SYSTEMTIME. wDayOfWeek 는 SetLocalTime 이 무시하므로 0."""
    return SYSTEMTIME(dt.year, dt.month, 0, dt.day, dt.hour, dt.minute, dt.second, dt.microsecond // 1000)


class _LUID(ctypes.Structure):
    _fields_ = [("LowPart", wintypes.DWORD), ("HighPart", wintypes.LONG)]


class _TOKEN_PRIVILEGES(ctypes.Structure):
    _fields_ = [("PrivilegeCount", wintypes.DWORD), ("Luid", _LUID), ("Attributes", wintypes.DWORD)]


def _enable_privilege(name="SeSystemtimePrivilege"):
    adv, k32 = ctypes.WinDLL("advapi32", use_last_error=True), ctypes.WinDLL("kernel32", use_last_error=True)
    k32.GetCurrentProcess.restype = wintypes.HANDLE
    token = wintypes.HANDLE()
    if not adv.OpenProcessToken(k32.GetCurrentProcess(), 0x20 | 0x8, ctypes.byref(token)):  # ADJUST_PRIVILEGES|QUERY
        return False
    try:
        luid = _LUID()
        if not adv.LookupPrivilegeValueW(None, name, ctypes.byref(luid)):
            return False
        tp = _TOKEN_PRIVILEGES(1, luid, 0x2)  # SE_PRIVILEGE_ENABLED
        adv.AdjustTokenPrivileges(token, False, ctypes.byref(tp), 0, None, None)
        return ctypes.get_last_error() == 0     # 권한이 없으면 ERROR_NOT_ALL_ASSIGNED(1300)
    finally:
        k32.CloseHandle(token)


def set_local_time(dt):
    """시스템 시계를 dt(로컬 시간)로 설정한다. 성공하면 True, 권한이 없거나 윈도우가 아니면 False."""
    if sys.platform != "win32":
        return False
    if not _enable_privilege():
        return False
    k32 = ctypes.WinDLL("kernel32", use_last_error=True)
    return bool(k32.SetLocalTime(ctypes.byref(to_systemtime(dt))))


def restore_clock(clock, setter=set_local_time):
    """조작이 감지된 ClockGuard 의 신뢰 시각으로 시스템 시계를 되돌린다. 성공 여부를 돌려준다."""
    return bool(setter(clock.trusted_now()))
