"""AI 파트 산출물 자체 검사. 실행: python ai/tests/reference/run_all.py (어느 폴더에서 실행해도 됨)

기대값 JSON을 다시 만들 때는 regenerate.py를 먼저 실행한다.

1. 골든 계산 (API 명세 01 비고)
2. 검증기 단위 테스트 (tests/validator.cases.json)
3. 해석 정답지·시험 질문의 change가 서버 적용 후 유효한 조건이 되는지
   (fromVersionNo가 baseVersionNo와 다르면, 기준 버전에 따라 새 조건이 실제로 달라지는지도)
3-1. 해석 정답지(interpret.examples.json)·시험 질문의 expected·alternatives가
     schema/ai-interpret.output.schema.json을 통과하는지
4. 예시 답변(sampleOutput)을 validate_answer.check로 다시 검사해서 통과하는지 (저장된 sampleCheck는 믿지 않음)
"""
import json
import re
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
sys.path.insert(0, HERE)
import simulate as S  # noqa: E402
import validate_answer as V  # noqa: E402


def load(rel):
    with open(os.path.join(ROOT, rel), encoding="utf-8") as f:
        return json.load(f)


fails = 0


def ok(cond, msg):
    global fails
    if not cond:
        fails += 1
        print("FAIL", msg)


# 1. 골든
for case in load("tests/golden.simulation.json")["cases"]:
    exp = case["expect"]
    if "solveMonthlySaving" in exp:
        ok(S.solve_monthly_saving(case["condition"]) == exp["solveMonthlySaving"], case["name"])
        continue
    r = S.simulate(case["condition"])
    s, g = r["summary"], r["summary"]["goal"] or {}
    for k, v in exp.items():
        top = {"series": r["series"], "finalAsset": s["finalAsset"], "negativeAsset": s["negativeAsset"],
               "after5Years": s["milestones"]["after5Years"], "warnings": r["warnings"]}
        got = top[k] if k in top else g.get(k)
        ok(got == v, f"golden {case['name']} {k}: {got} != {v}")

# 2. 검증기
for c in load("tests/validator.cases.json")["cases"]:
    r = V.check(c["answer"], c["kind"], c["allowed"])
    ok(r["pass"] == c["expectedPass"], f"validator #{c['id']} pass={r['pass']} {r['reasons']}")
    for p in c["expectedReasonPrefixes"]:
        ok(any(x.startswith(p) for x in r["reasons"]), f"validator #{c['id']} missing {p}: {r['reasons']}")

# 3-1. 해석 출력 스키마
try:
    import jsonschema  # type: ignore
except ImportError:  # 없으면 이 스키마가 쓰는 규칙만 표준 라이브러리로 검사
    jsonschema = None

_TYPES = {"object": dict, "array": list, "string": str, "null": type(None)}


def _is_type(x, t):
    if t == "integer":
        return isinstance(x, int) and not isinstance(x, bool)
    if t == "number":
        return isinstance(x, (int, float)) and not isinstance(x, bool)
    if t == "boolean":
        return isinstance(x, bool)
    return isinstance(x, _TYPES[t])


def schema_errors(x, sch, at="$"):
    """type, enum, const, required, properties, additionalProperties, items, minimum, maximum,
    minLength, maxLength, minItems, maxItems, pattern, oneOf, allOf, if/then/else만 지원."""
    errs = []
    if "type" in sch:
        ts = sch["type"] if isinstance(sch["type"], list) else [sch["type"]]
        if not any(_is_type(x, t) for t in ts):
            return [f"{at}: type {ts}"]
    if "enum" in sch and x not in sch["enum"]:
        errs.append(f"{at}: enum {sch['enum']}")
    if "const" in sch and x != sch["const"]:
        errs.append(f"{at}: const {sch['const']}")
    if isinstance(x, dict):
        for k in sch.get("required", []):
            if k not in x:
                errs.append(f"{at}: required {k}")
        props = sch.get("properties", {})
        for k, v in x.items():
            if k in props:
                errs += schema_errors(v, props[k], f"{at}.{k}")
            elif sch.get("additionalProperties") is False:
                errs.append(f"{at}: additional {k}")
    if isinstance(x, list):
        if "items" in sch:
            for i, v in enumerate(x):
                errs += schema_errors(v, sch["items"], f"{at}[{i}]")
        if len(x) < sch.get("minItems", 0) or len(x) > sch.get("maxItems", len(x)):
            errs.append(f"{at}: items count")
    if isinstance(x, str):
        if len(x) < sch.get("minLength", 0) or len(x) > sch.get("maxLength", len(x)):
            errs.append(f"{at}: length")
        if "pattern" in sch and not re.search(sch["pattern"], x):
            errs.append(f"{at}: pattern")
    if _is_type(x, "number"):
        if x < sch.get("minimum", x) or x > sch.get("maximum", x):
            errs.append(f"{at}: range")
    if "oneOf" in sch and sum(not schema_errors(x, s, at) for s in sch["oneOf"]) != 1:
        errs.append(f"{at}: oneOf")
    for s in sch.get("allOf", []):
        errs += schema_errors(x, s, at)
    if "if" in sch:
        branch = sch.get("then") if not schema_errors(x, sch["if"], at) else sch.get("else")
        if branch is not None:
            errs += schema_errors(x, branch, at)
    return errs


INTERPRET_SCHEMA = load("schema/ai-interpret.output.schema.json")


def interpret_errors(x):
    if jsonschema is not None:
        return [e.message for e in jsonschema.Draft202012Validator(INTERPRET_SCHEMA).iter_errors(x)]
    return schema_errors(x, INTERPRET_SCHEMA)


# 검사기가 너무 느슨하지 않은지: 스키마가 막아야 하는 출력은 실제로 막히는지
_good = load("schema/examples/interpret.examples.json")["examples"][0]["expected"]
ok(not interpret_errors(_good), f"schema self-check good: {interpret_errors(_good)}")
ok(interpret_errors(dict(_good, explain={"kind": "term", "versionNos": [], "term": "복리"})),
   "schema self-check: type이 change인데 explain이 null이 아니면 실패해야 함")
_bad_add = json.loads(json.dumps(_good))
_bad_add["change"]["events"] = [{"op": "add", "eventId": None, "name": "이사"}]
ok(interpret_errors(_bad_add), "schema self-check: add에 type·amount·month·repeat가 없으면 실패해야 함")

for e in load("schema/examples/interpret.examples.json")["examples"]:
    errs = interpret_errors(e["expected"])
    ok(not errs, f"interpret.examples #{e['id']} schema: {errs}")
for q in load("tests/questions.json")["questions"]:
    for i, e in enumerate(([q["expected"]] if q["expected"] else []) + q.get("alternatives", [])):
        errs = interpret_errors(e)
        ok(not errs, f"questions #{q['id']} 후보{i} schema: {errs}")

# 3. change 적용
fx = load("schema/fixtures/chat-requests.json")["fixtures"]
qs = load("tests/questions.json")["questions"]
for q in qs:
    cands = ([q["expected"]] if q["expected"] else []) + q.get("alternatives", [])
    for e in cands:
        ok(e["type"] == q["expectedType"], f"q{q['id']} type")
        for t in ("change", "explain", "clarify", "finance", "refuse"):
            ok((e[t] is not None) == (t == e["type"]), f"q{q['id']} only {e['type']} object")
        if e["type"] != "change":
            continue
        f = fx[q["fixture"]]
        n = iter(range(100, 200))
        new = S.apply_change(f["versions"], f["baseVersionNo"], e["change"], lambda: f"ev-{next(n)}")
        errs = S.validate_condition(new)
        fv = e["change"]["fromVersionNo"]
        if fv is not None and fv != f["baseVersionNo"]:  # 기준 버전을 잘못 잡으면 결과로 드러나야 함
            n = iter(range(100, 200))
            on_base = S.apply_change(f["versions"], f["baseVersionNo"], dict(e["change"], fromVersionNo=None),
                                     lambda: f"ev-{next(n)}")
            ok(new != on_base, f"q{q['id']} V{fv} 기준과 V{f['baseVersionNo']} 기준의 새 조건이 같아서 구별이 안 됨")
        ok(not errs,f"q{q['id']} {q['question']} → {errs}")
        if q["id"] == 1:
            ok(S.simulate(new)["summary"]["finalAsset"] == 1050, "q1 1050")
        if q["id"] == 4:
            ok(new["monthlySaving"] == 55, "q4 solve 55")

# 4. 예시 답변: 저장된 sampleCheck 대신 sampleOutput을 지금 검증기로 다시 검사
def recheck(rel, name, text, kind, allowed):
    r = V.check(text, kind, allowed)
    ok(r["pass"], f"{rel} {name} {kind}: {r['reasons']}")


def scenario_allowed(inp):
    """API 04는 질문 문장의 숫자도 허용한다 (예: '10만원 더', '2개월 앞당기기')."""
    a = V.allowed_from_input(inp["condition"])
    keys = {"money": "amountsMan", "ym": "months", "periodMonths": "periods", "periodYears": "periods",
            "percent": "percents"}
    for q in inp["questions"]:
        for k, v, _ in V.extract(q):
            if k in keys:
                a[keys[k]] = sorted(set(a[keys[k]]) | {v})
    return a


rel = "schema/examples/explain.inputs.json"
for e in load(rel)["examples"]:
    inp, out, name = e["input"], e["sampleOutput"], e["name"]
    allowed = V.allowed_from_input(inp)
    if inp["mode"] == "change":
        recheck(rel, name, out["answerText"], "change.answerText", allowed)
        recheck(rel, name, out["summaryText"], "change.summaryText", allowed)
    else:
        recheck(rel, name, out["answerText"], inp["mode"], allowed)
        hm = out["highlightMonths"]
        if inp["mode"] == "explainTerm":
            ok(hm == [], f"{rel} {name} highlightMonths must be []")
        else:
            ok(set(hm) <= set(allowed["months"]), f"{rel} {name} highlightMonths {hm} not in input")
rel = "schema/examples/summary.inputs.json"
for e in load(rel)["examples"]:
    recheck(rel, e["name"], e["sampleOutput"]["text"], "summary", V.allowed_from_input(e["input"]))
rel = "schema/examples/scenario-name.inputs.json"
for i, e in enumerate(load(rel)["examples"]):
    recheck(rel, f"#{i}", e["sampleOutput"]["suggestedName"], "scenarioName", scenario_allowed(e["input"]))

# 5. 공통 응답 형태 (API 공통 규칙)
for e in load("schema/examples/api-responses.json")["examples"]:
    r, n = e["response"], e["name"]
    ok(set(r) == {"isSuccess", "code", "message", "result"}, f"{n} envelope keys")
    ok(isinstance(r["message"], str) and r["message"], f"{n} message")
    if r["isSuccess"]:
        ok(re.fullmatch(r"[A-Z]+2\d\d_\d+", r["code"]) is not None, f"{n} success code {r['code']}")
    else:
        ok(re.fullmatch(r"[A-Z]+[45]\d\d_\d+", r["code"]) is not None, f"{n} error code {r['code']}")
        ok(r["result"] is None, f"{n} error result must be null")
    res = r["result"] or {}
    if res.get("type") == "change":
        ok(not S.validate_condition(res["newCondition"]), f"{n} newCondition valid")
        if res["answerText"]:
            ok(V.check(res["answerText"].replace(" 이자·세금은 반영하지 않았어요.", ""), "change.answerText",
                       V.allowed_from_input(load("schema/examples/explain.inputs.json")["examples"][0]["input"]))["pass"], f"{n} answerText")

# 6. 검증 에러: 필드별 코드, 첫 번째 하나만
for c in load("tests/condition.errors.json")["cases"]:
    got = S.first_condition_error(c["condition"])
    ok((got["code"] if got else None) == c["expect"], f"condition error {c['name']}: {got}")
    ok((got["message"] if got else None) == c.get("expectMessage"), f"condition error message {c['name']}: {got}")

print("ALL PASS" if not fails else f"{fails} FAIL")
sys.exit(1 if fails else 0)
