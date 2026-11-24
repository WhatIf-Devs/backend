"""What If? 계산 엔진 참조 구현 (API 01 POST /api/v1/simulations 재현용).

BE 구현을 대신하는 코드가 아니라, AI 파트가 테스트 기대값과 AI 입력 예시를
만들 때 쓰는 기준 구현이다. 계산식은 정책표 3장과 API 명세 01 비고를 따른다.

  A(0) = 현재 자산
  A(m) = A(m-1) + 월 저축 + 그달 이벤트 합계   (저축은 1개월차부터, 이자·세금 미반영)

검증 에러 코드·문구와 결과 형식은 API 공통 규칙 3장·5장(PR #3 docs/api-spec.md)을 따른다.
명세에 정의가 없어 추정한 부분만 ASSUMPTION 주석으로 표시했다. BE와 맞춰 확인할 것.
"""
from __future__ import annotations

import copy
import math
import re

RANGES = {
    "periodMonths": (6, 120),
    "currentAsset": (0, 100000),
    "monthlySaving": (0, 1000),
    "eventAmount": (1, 100000),
    "goalAmount": (1, 1000000),
}


# ---------- 월 계산 ----------
def ym_to_index(ym: str) -> int:
    y, m = ym.split("-")
    return int(y) * 12 + int(m) - 1


def index_to_ym(i: int) -> str:
    return f"{i // 12:04d}-{i % 12 + 1:02d}"


def add_months(ym: str, n: int) -> str:
    return index_to_ym(ym_to_index(ym) + n)


def offset(start: str, ym: str) -> int:
    """start 기준 몇 개월차인지 (start 자체는 0)."""
    return ym_to_index(ym) - ym_to_index(start)


# ---------- 조건 검증 (API 공통 규칙 3장 "계산 조건 검증 에러", 5-1 Condition) ----------
# - 검증 순서는 표 순서(시작 월 → 기간 → 현재 자산 → 월 저축 → 이벤트 → 목표).
# - 이벤트는 배열 순서대로 검사하고, 한 이벤트 안에서는 표 순서(이름 6 → 금액 7 → 시점 8 → id 9).
# - 여러 개가 틀려도 API는 첫 번째 하나만 돌려준다.
# - 기간 밖 이벤트는 에러가 아니라 warnings (5-2, API 01 비고).
# - 필드별 코드가 없는 형식 오류(타입 불일치, 필수값 누락, enum 값 오류: 이벤트 type·repeat)는 COMMON400_1.
#   JSON을 객체로 바꾸는 단계에서 걸리므로 CONDITION 검사보다 먼저 나온다.
CONDITION_CODES = [  # (코드, 필드, 화면 문구) — 공통 규칙 3장 표 그대로
    ("CONDITION400_1", "startMonth", "계산 시작 월이 올바르지 않아요."),
    ("CONDITION400_2", "periodMonths", "계산 기간은 6~120개월로 입력해 주세요."),
    ("CONDITION400_3", "currentAsset", "현재 자산은 0~100,000만원으로 입력해 주세요."),
    ("CONDITION400_4", "monthlySaving", "월 저축액은 0~1,000만원으로 입력해 주세요."),
    ("CONDITION400_5", "events", "이벤트는 50개까지 넣을 수 있어요."),
    ("CONDITION400_6", "events[].name", "이벤트 이름을 1~20자로 입력해 주세요."),
    ("CONDITION400_7", "events[].amount", "이벤트 금액은 1~100,000만원으로 입력해 주세요."),
    ("CONDITION400_8", "events[].month", "이벤트 시점이 올바르지 않아요."),
    ("CONDITION400_9", "events[].id", "이벤트 정보가 올바르지 않아요."),
    ("CONDITION400_10", "goal.name", "목표 이름은 20자까지 입력할 수 있어요."),
    ("CONDITION400_11", "goal.amount", "목표 금액은 1~1,000,000만원으로 입력해 주세요."),
    ("CONDITION400_12", "goal.deadline", "목표 기한이 계산 기간을 벗어나요."),
]
FORMAT_ERROR = ("COMMON400_1", "잘못된 요청이에요.")
_MSG_OF = {code: msg for code, _, msg in CONDITION_CODES}
_MSG_OF[FORMAT_ERROR[0]] = FORMAT_ERROR[1]

MAX_EVENTS = 50          # 제안 (공통 규칙 9장, PM 확인 중)
EVENT_NAME_LEN = (1, 20)  # 앞뒤 공백 제거 후
EVENT_ID_LEN = (1, 64)
GOAL_NAME_MAX = 20
DEFAULT_GOAL_NAME = "내 목표"


def _is_ym(v) -> bool:
    return isinstance(v, str) and re.fullmatch(r"\d{4}-(0[1-9]|1[0-2])", v) is not None


def _is_int(v) -> bool:
    return isinstance(v, int) and not isinstance(v, bool)


def _format_ok(c) -> bool:
    """타입·필수값·enum만 본다 (값 범위는 보지 않음). 틀리면 COMMON400_1."""
    if not isinstance(c, dict):
        return False
    if not all(isinstance(c.get(k), str) for k in ("startMonth",)):
        return False
    if not all(_is_int(c.get(k)) for k in ("periodMonths", "currentAsset", "monthlySaving")):
        return False
    if not isinstance(c.get("events"), list):
        return False
    for e in c["events"]:
        if not isinstance(e, dict):
            return False
        if not all(isinstance(e.get(k), str) for k in ("id", "name", "month")) or not _is_int(e.get("amount")):
            return False
        if e.get("type") not in ("income", "expense") or e.get("repeat") not in ("once", "monthly"):
            return False
    g = c.get("goal")
    if g is not None:
        if not isinstance(g, dict) or not _is_int(g.get("amount")) or not isinstance(g.get("deadline"), str):
            return False
        if g.get("name") is not None and not isinstance(g["name"], str):
            return False
    return True


def validate_condition(c: dict) -> list[str]:
    """틀린 곳의 에러 코드를 검사 순서대로 모두 돌려준다 (내부 점검용, API는 첫 번째 하나만).

    형식 오류면 ["COMMON400_1"] 하나만 돌려준다.
    """
    if not _format_ok(c):
        return [FORMAT_ERROR[0]]
    errs = []
    if not _is_ym(c["startMonth"]):
        errs.append("CONDITION400_1")
    lo, hi = RANGES["periodMonths"]
    if not lo <= c["periodMonths"] <= hi:
        errs.append("CONDITION400_2")
    lo, hi = RANGES["currentAsset"]
    if not lo <= c["currentAsset"] <= hi:
        errs.append("CONDITION400_3")
    lo, hi = RANGES["monthlySaving"]
    if not lo <= c["monthlySaving"] <= hi:
        errs.append("CONDITION400_4")

    events = c["events"]
    if len(events) > MAX_EVENTS:
        errs.append("CONDITION400_5")
    seen_ids = set()
    for e in events:  # 배열 순서대로
        # ASSUMPTION: 글자 수는 코드 포인트 기준 (Java는 String.length() 대신 codePointCount)
        if not EVENT_NAME_LEN[0] <= len(e["name"].strip()) <= EVENT_NAME_LEN[1]:
            errs.append("CONDITION400_6")
        lo, hi = RANGES["eventAmount"]
        if not lo <= e["amount"] <= hi:
            errs.append("CONDITION400_7")
        if not _is_ym(e["month"]):
            errs.append("CONDITION400_8")
        if not EVENT_ID_LEN[0] <= len(e["id"]) <= EVENT_ID_LEN[1] or e["id"] in seen_ids:
            errs.append("CONDITION400_9")
        seen_ids.add(e["id"])

    g = c.get("goal")
    if g is not None:
        if g.get("name") is not None and len(g["name"]) > GOAL_NAME_MAX:
            errs.append("CONDITION400_10")
        lo, hi = RANGES["goalAmount"]
        if not lo <= g["amount"] <= hi:
            errs.append("CONDITION400_11")
        # ASSUMPTION: 기한이 YYYY-MM 형식이 아니어도 CONDITION400_12 (명세 표에 형식 오류 코드가 따로 없음)
        if not (_is_ym(c["startMonth"]) and _is_ym(g["deadline"])
                and 1 <= offset(c["startMonth"], g["deadline"]) <= c["periodMonths"]):
            errs.append("CONDITION400_12")
    return errs


def first_condition_error(c: dict):
    """API가 내려 줄 검증 에러 하나 (없으면 None). 공통 응답 형태로 반환."""
    errs = validate_condition(c)
    if not errs:
        return None
    return {"isSuccess": False, "code": errs[0], "message": _MSG_OF[errs[0]], "result": None}


def goal_name(g: dict) -> str:
    """목표 이름이 비어 있으면 "내 목표" (공통 규칙 5-1)."""
    return (g.get("name") or "").strip() or DEFAULT_GOAL_NAME


# ---------- 계산 ----------
def _event_amount_at(events, start, m):
    total = 0
    for e in events:
        k = offset(start, e["month"])
        sign = 1 if e["type"] == "income" else -1
        if e["repeat"] == "once" and k == m:
            total += sign * e["amount"]
        elif e["repeat"] == "monthly" and k <= m:
            total += sign * e["amount"]
    return total


def _series(c, events, horizon):
    s = [c["currentAsset"]]
    for m in range(1, horizon + 1):
        s.append(s[-1] + c["monthlySaving"] + _event_amount_at(events, c["startMonth"], m))
    return s


def simulate(c: dict) -> dict:
    errs = validate_condition(c)
    if errs:
        raise ValueError(errs)
    start, P = c["startMonth"], c["periodMonths"]
    inside, warnings = [], []
    for e in c.get("events") or []:
        k = offset(start, e["month"])
        if 1 <= k <= P:
            inside.append(e)
        else:
            warnings.append({"code": "EVENT_OUT_OF_RANGE", "eventId": e["id"]})

    series = _series(c, inside, P)
    event_total = sum(series[i] - series[i - 1] - c["monthlySaving"] for i in range(1, P + 1))

    goal_out = None
    g = c.get("goal")
    if g:
        d = offset(start, g["deadline"])
        at = series[d]
        shortfall = g["amount"] - at
        already = c["currentAsset"] >= g["amount"]
        reached = None
        if not already:
            for m in range(1, d + 1):
                if series[m] >= g["amount"]:
                    reached = add_months(start, m)
                    break
        extra = 0  # 부족하지 않으면 0 (5-2)
        if shortfall > 0:
            # 정책표 3장: 부족액 ÷ 기한까지 남은 저축 횟수, 천원(0.1만원) 단위 반올림
            extra = math.floor(shortfall / d * 10 + 0.5) / 10
        goal_out = {
            "assetAtDeadline": at,
            "shortfall": shortfall,
            "achievementRate": math.floor(at / g["amount"] * 100 + 0.5),
            "extraSavingNeeded": extra,
            "reachedMonth": reached,             # 기한 안에 못 닿으면 null. ASSUMPTION: 이미 달성이어도 null
            "alreadyAchieved": already,
        }

    negative = None
    for m, a in enumerate(series):
        if a < 0:
            negative = {"month": add_months(start, m), "amount": a}
            break

    # milestones: 기간보다 길면 지금 조건이 이어진다고 보고 12·60개월까지 연장 계산 (5-2)
    # (명세 예시: 기간 12개월인데 after5Years 2850 = 500 + 40×60 + 100 − 150)
    # ASSUMPTION: 기간 끝 뒤에 있는 이벤트(warnings로 뺀 것)도 연장 구간에는 넣는다
    long_events = [e for e in (c.get("events") or []) if offset(start, e["month"]) >= 1]
    ext = _series(c, long_events, max(P, 60))
    return {
        "series": series,
        "summary": {
            "finalAsset": series[P],
            "increase": series[P] - c["currentAsset"],
            "totalSaving": c["monthlySaving"] * P,
            "eventTotal": event_total,
            "goal": goal_out,
            "negativeAsset": negative,
            "milestones": {"after1Year": ext[12], "after5Years": ext[60]},
        },
        "warnings": warnings,
    }


def situation(c: dict, r: dict) -> str:
    g = r["summary"]["goal"]
    if not g:
        return "no_goal"
    if g["alreadyAchieved"]:
        return "goal_already"
    if g["shortfall"] > 0:
        return "goal_short"
    if g["shortfall"] < 0:
        return "goal_excess"
    return "goal_exact"


def declines(c: dict, r: dict) -> list[dict]:
    """자산이 전달보다 줄어든 달 (explainResult 입력용)."""
    s = r["series"]
    return [{"month": add_months(c["startMonth"], m), "delta": s[m] - s[m - 1]}
            for m in range(1, len(s)) if s[m] < s[m - 1]]


def top_driver(c: dict, r: dict) -> dict:
    """한줄요약의 '가장 큰 원인' (제안: 서버가 고르고 AI는 문장만 쓴다).

    - 목표 부족이거나 자산이 음수가 되면: 영향(impact)이 가장 큰 지출 이벤트, 없으면 월 저축
    - 그 외: 월 저축 누적과 수입 이벤트 중 영향이 가장 큰 것
    """
    start, P = c["startMonth"], c["periodMonths"]
    items = []
    for e in c.get("events") or []:
        k = offset(start, e["month"])
        if not 1 <= k <= P:
            continue
        times = 1 if e["repeat"] == "once" else P - k + 1
        sign = 1 if e["type"] == "income" else -1
        items.append({"kind": "event", "name": e["name"], "month": e["month"], "amount": sign * e["amount"],
                      "repeat": e["repeat"], "impact": sign * e["amount"] * times})
    saving = {"kind": "saving", "name": "월 저축", "month": None, "amount": c["monthlySaving"],
              "repeat": "monthly", "impact": r["summary"]["totalSaving"]}
    sit = situation(c, r)
    if sit == "goal_short" or r["summary"]["negativeAsset"]:
        neg = [i for i in items if i["impact"] < 0]
        if neg:
            return min(neg, key=lambda i: (i["impact"], i["month"]))
        return saving
    pos = [i for i in items if i["impact"] > 0] + [saving]
    return max(pos, key=lambda i: i["impact"])


# ---------- 서버가 AI 해석 결과를 조건에 적용 (참조) ----------
def apply_change(versions: list[dict], base_no: int, change: dict, new_event_id) -> dict:
    src_no = change.get("fromVersionNo") or base_no
    base = next(v for v in versions if v["no"] == src_no)["condition"]
    c = copy.deepcopy(base)
    ms = change.get("monthlySaving")
    if ms:
        c["monthlySaving"] = c["monthlySaving"] + ms["value"] if ms["mode"] == "delta" else ms["value"]
    for op in change.get("events") or []:
        if op["op"] == "add":
            c["events"].append({"id": new_event_id(), "name": op["name"], "type": op["type"],
                                "amount": op["amount"], "month": op["month"], "repeat": op["repeat"]})
        else:
            idx = next(i for i, e in enumerate(c["events"]) if e["id"] == op["eventId"])
            if op["op"] == "delete":
                c["events"].pop(idx)
            else:
                for k in ("name", "type", "amount", "month", "repeat"):
                    if op.get(k) is not None:
                        c["events"][idx][k] = op[k]
    g = change.get("goal")
    if g:
        if g["op"] == "remove":
            c["goal"] = None
        elif g["op"] == "set":
            c["goal"] = {"name": goal_name(g), "amount": g["amount"], "deadline": g["deadline"]}
        else:
            c["goal"] = dict(c["goal"])
            for k in ("name", "amount", "deadline"):
                if g.get(k) is not None:
                    c["goal"][k] = g[k]
    if change.get("periodMonths") is not None:
        c["periodMonths"] = change["periodMonths"]
    if change.get("solveFor") == "monthlySaving":
        c["monthlySaving"] = solve_monthly_saving(c)
    return c


def solve_monthly_saving(c: dict) -> int:
    """목표 기한에 목표 금액이 되는 최소 월 저축 (ASSUMPTION: 만원 정수 올림. PM 확인 중)."""
    g = c["goal"]
    d = offset(c["startMonth"], g["deadline"])
    zero = dict(c, monthlySaving=0)
    inside = [e for e in c["events"] if 1 <= offset(c["startMonth"], e["month"]) <= c["periodMonths"]]
    base_at = _series(zero, inside, d)[d]
    need = g["amount"] - base_at
    return max(0, math.ceil(need / d))
