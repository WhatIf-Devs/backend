"""simulate.py로 계산한 값이 들어 있는 JSON을 다시 만든다.

실행: python ai/tests/reference/regenerate.py   (어느 폴더에서 실행해도 됨)

다시 만드는 것
  tests/golden.simulation.json        케이스 정의(아래 GOLDEN_CASES)로 기대값을 계산
  tests/condition.errors.json         코드표(simulate.CONDITION_CODES)와 케이스(아래 ERROR_CASES)
  schema/examples/explain.inputs.json  base·new·versions 결과 요약, diff, allowedNumbers, sampleCheck
  schema/examples/summary.inputs.json  summary, situation, topDriver, allowedNumbers, sampleCheck
  schema/examples/api-responses.json   02 change의 result·v1Result, 검증 에러 예시 문구
  fallback/templates.json              errors_api의 COMMON400_1·CONDITION400_1~12 문구
  schema/gemini/*.aistudio.json        *.response-schema.json에서 type을 소문자로, propertyOrdering을 뺀 AI Studio용

손으로 쓴 부분(질문, sampleOutput 문장, 이름, 설명)은 그대로 두고 계산 값만 바꾼다.
명세 골든 값(API 01 비고)이나 케이스에 적은 기대 코드와 계산이 다르면 파일을 쓰지 않고 멈춘다.
"""
from __future__ import annotations

import copy
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))  # ai/
sys.path.insert(0, HERE)
import simulate as S  # noqa: E402
import validate_answer as V  # noqa: E402


def path(rel):
    return os.path.join(ROOT, rel)


def load(rel):
    with open(path(rel), encoding="utf-8") as f:
        return json.load(f)


def dump(rel, data):
    with open(path(rel), "w", encoding="utf-8", newline="\n") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)
        f.write("\n")
    print("wrote", rel)


FIX = load("schema/fixtures/chat-requests.json")["fixtures"]
QUESTIONS = {q["id"]: q for q in load("tests/questions.json")["questions"]}


def version(fixture, no):
    return next(v for v in FIX[fixture]["versions"] if v["no"] == no)


def cond(fixture, no):
    return copy.deepcopy(version(fixture, no)["condition"])


def applied(qid):
    """시험 질문 qid의 기대 change를 서버처럼 적용한 새 조건."""
    q = QUESTIONS[qid]
    f = FIX[q["fixture"]]
    n = iter(range(100, 200))
    return S.apply_change(f["versions"], f["baseVersionNo"], q["expected"]["change"], lambda: f"ev-{next(n)}")


BASE = cond("goal_v1", 1)  # 명세 01 예시 조건


def with_(**kw):
    c = copy.deepcopy(BASE)
    c.update(copy.deepcopy(kw))
    return c


def ev(i, **kw):
    e = {"id": f"ev-{i}", "name": f"이벤트 {i}", "type": "expense", "amount": 10, "month": "2027-03", "repeat": "once"}
    e.update(kw)
    return e


def events_with(i, **kw):
    """BASE 이벤트 중 i번째(0부터)만 바꾼 목록."""
    es = copy.deepcopy(BASE["events"])
    es[i].update(kw)
    return es


# ---------- 1. 골든 ----------
GOLDEN_CASES = [  # (이름, 조건, 기대값으로 적을 키)
    ("명세 예시", BASE,
     ["series", "finalAsset", "shortfall", "achievementRate", "extraSavingNeeded", "after5Years"]),
    ("월 저축 50", with_(monthlySaving=50),
     ["series", "finalAsset", "reachedMonth", "extraSavingNeeded"]),
    ("음수 경고", {"startMonth": "2026-11", "periodMonths": 12, "currentAsset": 0, "monthlySaving": 0,
               "events": [{"id": "ev-1", "name": "노트북 구입", "type": "expense", "amount": 150,
                           "month": "2027-05", "repeat": "once"}], "goal": None},
     ["negativeAsset"]),
    ("기간 밖 이벤트는 빼고 경고", with_(events=BASE["events"] + [
        {"id": "ev-3", "name": "이사", "type": "expense", "amount": 300, "month": "2028-03", "repeat": "once"},
        {"id": "ev-4", "name": "용돈", "type": "income", "amount": 20, "month": "2026-11", "repeat": "monthly"}]),
     ["finalAsset", "warnings"]),
]
SPEC_GOLDEN = {  # API 명세 01 비고 골든 테스트 + 5-2 (계산이 바뀌어도 이 값은 지켜야 함)
    ("명세 예시", "finalAsset"): 930, ("명세 예시", "shortfall"): 70, ("명세 예시", "achievementRate"): 93,
    ("명세 예시", "extraSavingNeeded"): 5.8, ("명세 예시", "after5Years"): 2850,
    ("월 저축 50", "finalAsset"): 1050, ("월 저축 50", "reachedMonth"): "2027-10",
    ("월 저축 50", "extraSavingNeeded"): 0,
    ("음수 경고", "negativeAsset"): {"month": "2027-05", "amount": -150},
    ("기간 밖 이벤트는 빼고 경고", "finalAsset"): 930,
    ("기간 밖 이벤트는 빼고 경고", "warnings"): [{"code": "EVENT_OUT_OF_RANGE", "eventId": "ev-3"},
                                       {"code": "EVENT_OUT_OF_RANGE", "eventId": "ev-4"}],
}


def golden_value(r, key):
    s = r["summary"]
    top = {"series": r["series"], "finalAsset": s["finalAsset"], "negativeAsset": s["negativeAsset"],
           "after5Years": s["milestones"]["after5Years"], "warnings": r["warnings"]}
    return top[key] if key in top else (s["goal"] or {})[key]


def build_golden():
    cases = []
    for name, c, keys in GOLDEN_CASES:
        r = S.simulate(c)
        exp = {k: golden_value(r, k) for k in keys}
        for k, v in exp.items():
            want = SPEC_GOLDEN.get((name, k), v)
            if v != want:
                sys.exit(f"STOP golden {name} {k}: 계산 {v} != 명세 {want}")
        cases.append({"name": name, "condition": c, "expect": exp})
    # 목표 역산 (Figma V3): 기한 2027-09 → 월 55
    c = with_(goal={"name": "유럽 여행", "amount": 1000, "deadline": "2027-09"})
    solved = S.solve_monthly_saving(c)
    if solved != 55:
        sys.exit(f"STOP 목표 역산 {solved} != 55")
    cases.append({"name": "목표 역산 (Figma V3)", "condition": c, "expect": {"solveMonthlySaving": solved}})
    return {"_note": "API 명세 01 비고의 골든 테스트 + AI 파트가 기대값으로 쓰는 계산. "
                     "tests/reference/regenerate.py가 simulate.py로 만들고, run_all.py가 확인한다.",
            "cases": cases}


# ---------- 2. 검증 에러 ----------
def many_events(n):
    return [ev(i, month=S.add_months("2026-12", i % 12)) for i in range(1, n + 1)]


ERROR_CASES = [  # (이름, 조건, 기대 코드 또는 None)
    ("정상", BASE, None),
    ("시작 월 형식 오류", with_(startMonth="2026-13"), "CONDITION400_1"),
    ("기간 5개월", with_(periodMonths=5), "CONDITION400_2"),
    ("기간 121개월", with_(periodMonths=121), "CONDITION400_2"),
    ("현재 자산 음수", with_(currentAsset=-1), "CONDITION400_3"),
    ("현재 자산 초과", with_(currentAsset=100001), "CONDITION400_3"),
    ("월 저축 초과", with_(monthlySaving=1001), "CONDITION400_4"),
    ("이벤트 50개는 통과", with_(events=many_events(50), goal=None), None),
    ("이벤트 51개", with_(events=many_events(51), goal=None), "CONDITION400_5"),
    ("이벤트 51개 + 이름 빈 칸 → 개수(5)가 먼저",
     with_(events=[ev(1, name="")] + many_events(51)[1:], goal=None), "CONDITION400_5"),
    ("이벤트 이름 빈 문자열", with_(events=events_with(0, name="")), "CONDITION400_6"),
    ("이벤트 이름 공백만", with_(events=events_with(0, name="   ")), "CONDITION400_6"),
    ("이벤트 이름 21자", with_(events=events_with(0, name="가" * 21)), "CONDITION400_6"),
    ("이벤트 이름 앞뒤 공백 제거 후 20자는 통과", with_(events=events_with(0, name=" " + "가" * 20 + " ")), None),
    ("이벤트 금액 0", with_(events=events_with(0, amount=0)), "CONDITION400_7"),
    ("이벤트 금액 초과", with_(events=events_with(0, amount=100001)), "CONDITION400_7"),
    ("이벤트 시점 형식 오류", with_(events=events_with(0, month="2027-2")), "CONDITION400_8"),
    ("이벤트 시점이 기간 밖이면 에러 아님(경고)", with_(events=events_with(0, month="2028-05")), None),
    ("이벤트 id 빈 문자열", with_(events=events_with(0, id="")), "CONDITION400_9"),
    ("이벤트 id 65자", with_(events=events_with(0, id="e" * 65)), "CONDITION400_9"),
    ("이벤트 id 64자는 통과", with_(events=events_with(0, id="e" * 64)), None),
    ("이벤트 id 중복", with_(events=events_with(1, id="ev-1")), "CONDITION400_9"),
    ("이벤트는 배열 순서대로: 1번 금액(7)이 2번 이름(6)보다 먼저",
     with_(events=[dict(BASE["events"][0], amount=0), dict(BASE["events"][1], name="")]), "CONDITION400_7"),
    ("목표 이름 21자", with_(goal={"name": "가" * 21, "amount": 1000, "deadline": "2027-11"}), "CONDITION400_10"),
    ("목표 이름 빈 문자열은 통과(내 목표)", with_(goal={"name": "", "amount": 1000, "deadline": "2027-11"}), None),
    ("목표 이름 없음은 통과(내 목표)", with_(goal={"amount": 1000, "deadline": "2027-11"}), None),
    ("목표 금액 0", with_(goal={"name": "유럽 여행", "amount": 0, "deadline": "2027-11"}), "CONDITION400_11"),
    ("목표 기한이 기간 밖", with_(goal={"name": "유럽 여행", "amount": 1000, "deadline": "2028-05"}), "CONDITION400_12"),
    ("목표 기한이 시작 월", with_(goal={"name": "유럽 여행", "amount": 1000, "deadline": "2026-11"}), "CONDITION400_12"),
    ("둘 다 틀림 → 첫 번째(현재 자산)만",
     with_(currentAsset=-1, goal={"name": "유럽 여행", "amount": 1000, "deadline": "2028-05"}), "CONDITION400_3"),
    ("월 저축과 이벤트 둘 다 틀림 → 월 저축(4)만", with_(monthlySaving=1001, events=events_with(0, amount=0)),
     "CONDITION400_4"),
    ("이벤트 type 값 오류는 형식 오류", with_(events=events_with(0, type="transfer")), "COMMON400_1"),
    ("이벤트 repeat 값 오류는 형식 오류", with_(events=events_with(1, repeat="yearly")), "COMMON400_1"),
    ("type 오류 + 현재 자산 오류 → 형식 오류가 먼저",
     with_(currentAsset=-1, events=events_with(0, type="transfer")), "COMMON400_1"),
]


def build_errors():
    cases = []
    for name, c, want in ERROR_CASES:
        got = S.first_condition_error(c)
        code = got["code"] if got else None
        if code != want:
            sys.exit(f"STOP condition error {name}: 계산 {code} != 기대 {want}")
        cases.append({"name": name, "condition": c, "expect": code,
                      "expectMessage": got["message"] if got else None})
    codes = [{"code": code, "field": field, "message": msg} for code, field, msg in S.CONDITION_CODES]
    codes.append({"code": S.FORMAT_ERROR[0], "field": "이벤트 type·repeat 값 오류, 타입 불일치, 필수값 누락",
                  "message": S.FORMAT_ERROR[1]})
    return {"_note": "API 공통 규칙 3장(CONDITION400_1~12)과 5-1. 검사 순서는 시작 월 → 기간 → 현재 자산 → 월 저축 → "
                     "이벤트(개수, 그다음 배열 순서대로 이름·금액·시점·id) → 목표. 여러 개가 틀려도 첫 번째 하나만. "
                     "이벤트 type·repeat 값 오류는 COMMON400_1이고 CONDITION 검사보다 먼저. "
                     "tests/reference/regenerate.py가 simulate.py로 만든다.",
            "codes": codes, "cases": cases}


# ---------- 3. 2단계·03 입력 예시 ----------
def goal_brief(r):
    g = r["summary"]["goal"]
    if g is None:
        return None
    return {"shortfall": g["shortfall"], "achievementRate": g["achievementRate"],
            "reachedMonth": g["reachedMonth"], "extraSavingNeeded": g["extraSavingNeeded"]}


def update(d, **kw):
    """키 순서를 지키며 값만 바꾼다."""
    for k, v in kw.items():
        if k not in d:
            sys.exit(f"STOP 예상한 키 없음: {k}")
        d[k] = v


def patch_result_brief(d, c):
    r = S.simulate(c)
    update(d, finalAsset=r["summary"]["finalAsset"], increase=r["summary"]["increase"],
           goal=goal_brief(r), negativeAsset=r["summary"]["negativeAsset"])
    return r


def patch_change_input(inp, base_c, new_c, v1_c):
    rb = patch_result_brief(inp["base"], base_c)
    rn = patch_result_brief(inp["new"], new_c)
    rv1 = S.simulate(v1_c)
    update(inp, goal=new_c["goal"],
           diff={"vsBase": rn["summary"]["finalAsset"] - rb["summary"]["finalAsset"],
                 "vsV1": rn["summary"]["finalAsset"] - rv1["summary"]["finalAsset"]})
    if inp["solved"] is not None:
        update(inp, solved={"monthlySaving": new_c["monthlySaving"]})


def patch_explain_version(v, c):
    r = patch_result_brief(v, c)
    update(v, periodMonths=c["periodMonths"], monthlySaving=c["monthlySaving"],
           events=[{k: e[k] for k in ("name", "type", "amount", "month", "repeat")} for e in c["events"]],
           declines=S.declines(c, r))


def check_sample(ex, kinds):
    allowed = V.allowed_from_input(ex["input"])
    ex["allowedNumbers"] = allowed
    for field, kind in kinds.items():
        ex["sampleCheck"][field] = V.check(ex["sampleOutput"][field], kind, allowed)


def build_explain():
    data = load("schema/examples/explain.inputs.json")
    by = {e["name"]: e for e in data["examples"]}
    v1 = cond("goal_v1", 1)

    e = by["change 기본"]
    patch_change_input(e["input"], v1, applied(1), v1)
    check_sample(e, {"answerText": "change.answerText", "summaryText": "change.summaryText"})

    e = by["change 목표 역산"]
    patch_change_input(e["input"], v1, applied(4), v1)
    check_sample(e, {"answerText": "change.answerText", "summaryText": "change.summaryText"})

    e = by["explainResult 한 버전"]
    patch_explain_version(e["input"]["versions"][0], v1)
    check_sample(e, {"answerText": "explainResult"})

    e = by["explainResult 버전 비교"]
    for v in e["input"]["versions"]:
        patch_explain_version(v, cond("three_versions", v["versionNo"]))
    for d in e["input"]["diffs"]:
        d["finalAsset"] = (S.simulate(cond("three_versions", d["to"]))["summary"]["finalAsset"]
                           - S.simulate(cond("three_versions", d["from"]))["summary"]["finalAsset"])
    check_sample(e, {"answerText": "explainResult"})

    e = by["explainTerm"]
    check_sample(e, {"answerText": "explainTerm"})

    if len(by) != 5:
        sys.exit(f"STOP explain 예시 개수 {len(by)} != 5 (새 예시는 이 스크립트에 계산 방법을 추가할 것)")
    return data


def build_summary():
    data = load("schema/examples/summary.inputs.json")
    src = {"목표 부족": cond("goal_v1", 1), "목표 초과": cond("three_versions", 2), "목표 없음": cond("nogoal_v1", 1)}
    if {e["name"] for e in data["examples"]} != set(src):
        sys.exit("STOP summary 예시 이름이 바뀜 (이 스크립트의 src를 맞출 것)")
    for e in data["examples"]:
        c = src[e["name"]]
        r = S.simulate(c)
        update(e["input"], situation=S.situation(c, r), periodMonths=c["periodMonths"],
               currentAsset=c["currentAsset"], monthlySaving=c["monthlySaving"], goal=c["goal"],
               summary=r["summary"], topDriver=S.top_driver(c, r))
        allowed = V.allowed_from_input(e["input"])
        e["allowedNumbers"] = allowed
        e["sampleCheck"] = V.check(e["sampleOutput"]["text"], "summary", allowed)
    return data


def build_api_responses():
    data = load("schema/examples/api-responses.json")
    v1 = S.simulate(cond("goal_v1", 1))["summary"]
    for e in data["examples"]:
        res = e["response"]
        r = res["result"] or {}
        if r.get("type") == "change":
            update(r, result=S.simulate(r["newCondition"]),
                   v1Result={"finalAsset": v1["finalAsset"], "goalShortfall": v1["goal"]["shortfall"]})
        if res["code"] in S._MSG_OF:
            res["message"] = S._MSG_OF[res["code"]]
    return data


def build_templates():
    data = load("fallback/templates.json")
    old = data["errors_api"]
    new = {}
    for k, v in old.items():  # 기존 순서 유지, COMMON400_1 뒤에 CONDITION 코드를 명세 순서로
        if k.startswith("CONDITION400_"):
            continue
        new[k] = S._MSG_OF.get(k, v)
        if k == S.FORMAT_ERROR[0]:
            for code, _, msg in S.CONDITION_CODES:
                new[code] = msg
    data["errors_api"] = new
    return data


# ---------- 4. Gemini AI Studio용 스키마 ----------
GEMINI_DIR = "schema/gemini"


def to_aistudio(node):
    """type 값을 소문자로 바꾸고 propertyOrdering을 뺀다. properties 아래의 키(필드 이름)는 건드리지 않는다."""
    if isinstance(node, list):
        return [to_aistudio(x) for x in node]
    if not isinstance(node, dict):
        return node
    out = {}
    for k, v in node.items():
        if k == "propertyOrdering":
            continue
        if k == "properties" and isinstance(v, dict):
            out[k] = {name: to_aistudio(sub) for name, sub in v.items()}
        elif k == "type" and isinstance(v, str):
            out[k] = v.lower()
        else:
            out[k] = to_aistudio(v)
    return out


def build_aistudio():
    out = {}
    for fn in sorted(os.listdir(path(GEMINI_DIR))):
        if fn.endswith(".response-schema.json"):
            src = f"{GEMINI_DIR}/{fn}"
            out[src.replace(".response-schema.json", ".aistudio.json")] = to_aistudio(load(src))
    if len(out) != 5:
        sys.exit(f"STOP Gemini 스키마 개수 {len(out)} != 5")
    return out


if __name__ == "__main__":
    out = {
        "tests/golden.simulation.json": build_golden(),
        "tests/condition.errors.json": build_errors(),
        "schema/examples/explain.inputs.json": build_explain(),
        "schema/examples/summary.inputs.json": build_summary(),
        "schema/examples/api-responses.json": build_api_responses(),
        "fallback/templates.json": build_templates(),
        **build_aistudio(),
    }
    for rel, data in out.items():  # 모두 계산이 끝난 뒤에만 쓴다
        dump(rel, data)
