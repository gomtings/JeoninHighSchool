"""발표용: 이전 앱 모델(YOLO26s-seg, DeepFashion2)과 직접 학습한 D-FINE-N v3의 비교 PPT를 만든다.
수치는 tools/train/README.md 의 "이전 앱 모델 vs v3" 절과 같다 (평가 세트 data_b, Open Images 테스트 분할 1,332장).
사용법: python make_comparison_pptx.py [출력.pptx]"""
import sys
from pathlib import Path

from pptx import Presentation
from pptx.chart.data import CategoryChartData
from pptx.dml.color import RGBColor
from pptx.enum.chart import XL_CHART_TYPE, XL_LABEL_POSITION, XL_LEGEND_POSITION
from pptx.enum.shapes import MSO_SHAPE
from pptx.enum.text import MSO_ANCHOR, PP_ALIGN
from pptx.oxml.ns import qn
from pptx.util import Inches, Pt

sys.stdout.reconfigure(encoding="utf-8")
TALK = "--talk" in sys.argv     # 4장짜리 발표본 (YOLO 비교 + LLM 비교 + 위치/속도/오프라인 + 선택 이유)
SHORT = "--short" in sys.argv or TALK   # 2장짜리 요약본 (왜 이 모델을 썼는지만)
RESULT = "--result" in sys.argv   # 2장짜리 결과 요약 (YOLO, v3 + CLIP, Gemma, Claude 비교 결과만)
_args = [a for a in sys.argv[1:] if a not in ("--short", "--talk", "--result")]
OUT = Path(_args[0]) if _args else Path(__file__).with_name("model_comparison_result.pptx" if RESULT else "model_comparison_talk.pptx" if TALK else ("model_comparison_short.pptx" if SHORT else "model_comparison.pptx"))

FONT = "맑은 고딕"
INK = RGBColor(0x0F, 0x17, 0x2A)       # 본문/제목
MUTED = RGBColor(0x4B, 0x55, 0x63)     # 보조 글자 (흰 배경에서 대비 7:1 이상)
GRAY = RGBColor(0x94, 0xA3, 0xB8)      # 기존 YOLO
TEAL = RGBColor(0x0F, 0x76, 0x6E)      # 직접 학습한 v3
SOFT = RGBColor(0xF1, 0xF5, 0xF9)      # 카드 배경
WARN = RGBColor(0xB4, 0x53, 0x09)      # 한계 표시
WHITE = RGBColor(0xFF, 0xFF, 0xFF)

prs = Presentation()
prs.slide_width, prs.slide_height = Inches(13.333), Inches(7.5)
BLANK = prs.slide_layouts[6]


def set_font(run, size, bold=False, color=INK):
    run.font.size = Pt(size)
    run.font.bold = bold
    run.font.color.rgb = color
    run.font.name = FONT
    rpr = run._r.get_or_add_rPr()
    for tag in ("a:ea", "a:cs"):
        el = rpr.find(qn(tag))
        if el is None:
            el = rpr.makeelement(qn(tag), {})
            rpr.append(el)
        el.set("typeface", FONT)


def text(slide, x, y, w, h, content, size=18, bold=False, color=INK, align=PP_ALIGN.LEFT, anchor=MSO_ANCHOR.TOP, line=1.15):
    """content: 문자열 또는 문단 리스트. 문단은 문자열 또는 (문자열, {size,bold,color}) 튜플."""
    box = slide.shapes.add_textbox(Inches(x), Inches(y), Inches(w), Inches(h))
    tf = box.text_frame
    tf.word_wrap = True
    tf.vertical_anchor = anchor
    tf.margin_left = tf.margin_right = Inches(0.05)
    tf.margin_top = tf.margin_bottom = Inches(0.03)
    paras = content if isinstance(content, list) else [content]
    for i, p in enumerate(paras):
        para = tf.paragraphs[0] if i == 0 else tf.add_paragraph()
        para.alignment = align
        para.line_spacing = line
        opts = {}
        if isinstance(p, tuple):
            p, opts = p
        r = para.add_run()
        r.text = p
        set_font(r, opts.get("size", size), opts.get("bold", bold), opts.get("color", color))
        if i:
            para.space_before = Pt(opts.get("space", 6))
    return box


def card(slide, x, y, w, h, fill=SOFT):
    shape = slide.shapes.add_shape(MSO_SHAPE.ROUNDED_RECTANGLE, Inches(x), Inches(y), Inches(w), Inches(h))
    shape.adjustments[0] = 0.04
    shape.fill.solid()
    shape.fill.fore_color.rgb = fill
    shape.line.fill.background()
    shape.shadow.inherit = False
    return shape


def header(slide, title, sub=None):
    bar = slide.shapes.add_shape(MSO_SHAPE.RECTANGLE, Inches(0.6), Inches(0.55), Inches(0.09), Inches(0.75))
    bar.fill.solid()
    bar.fill.fore_color.rgb = TEAL
    bar.line.fill.background()
    text(slide, 0.85, 0.45, 11.9, 0.95, title, size=30, bold=True, anchor=MSO_ANCHOR.MIDDLE)
    if sub:
        text(slide, 0.85, 1.4, 11.9, 0.5, sub, size=16, color=MUTED)


def footer(slide, note, n):
    text(slide, 0.6, 6.95, 11.4, 0.4, note, size=11, color=MUTED, anchor=MSO_ANCHOR.MIDDLE)
    text(slide, 12.1, 6.95, 0.7, 0.4, str(n), size=11, color=MUTED, align=PP_ALIGN.RIGHT, anchor=MSO_ANCHOR.MIDDLE)


def style_chart(chart, number_format, max_value, legend=True):
    chart.font.size = Pt(14)
    chart.font.name = FONT
    chart.font.color.rgb = INK
    chart.has_title = False
    chart.has_legend = legend
    if legend:
        chart.legend.position = XL_LEGEND_POSITION.TOP
        chart.legend.include_in_layout = False
        chart.legend.font.size = Pt(14)
    va = chart.value_axis
    va.maximum_scale = max_value
    va.minimum_scale = 0
    va.has_major_gridlines = True
    va.major_gridlines.format.line.color.rgb = RGBColor(0xE2, 0xE8, 0xF0)
    va.format.line.fill.background()
    va.tick_labels.font.size = Pt(12)
    va.tick_labels.font.color.rgb = MUTED
    va.tick_labels.number_format = number_format
    va.tick_labels.number_format_is_linked = False
    ca = chart.category_axis
    ca.tick_labels.font.size = Pt(14)
    ca.format.line.color.rgb = RGBColor(0xCB, 0xD5, 0xE1)
    plot = chart.plots[0]
    plot.gap_width = 70
    plot.overlap = -10
    plot.has_data_labels = True
    dl = plot.data_labels
    dl.number_format = number_format
    dl.number_format_is_linked = False
    dl.position = XL_LABEL_POSITION.OUTSIDE_END
    dl.font.size = Pt(13)
    dl.font.bold = True


def bar_chart(slide, x, y, w, h, categories, series, colors, number_format, max_value, legend=True):
    data = CategoryChartData()
    data.categories = categories
    for name, values in series:
        data.add_series(name, values)
    gf = slide.shapes.add_chart(XL_CHART_TYPE.COLUMN_CLUSTERED, Inches(x), Inches(y), Inches(w), Inches(h), data)
    chart = gf.chart
    style_chart(chart, number_format, max_value, legend)
    for s, c in zip(chart.plots[0].series, colors):
        s.format.fill.solid()
        s.format.fill.fore_color.rgb = c
    return chart


if RESULT:
    # ---------------------------------------------------------------- 결과 1. 위치까지 맞힌 비율 (쉬운 말)
    s = prs.slides.add_slide(BLANK)
    header(s, "위치까지 보면 우리 모델은 이전 방식보다 크게 높다", "물건에 표시한 네모가 정답과 절반 이상 겹쳐야 맞은 것으로 센 결과")
    BLUE = RGBColor(0x2B, 0x6C, 0xB0)
    text(s, 0.6, 1.95, 6.0, 0.4, "큰 시험 (사진 1,232장, 옷과 소품 합침)", size=16, bold=True)
    ch = bar_chart(
        s, 0.6, 2.35, 6.0, 3.15, ["이전 방식", "우리 모델"],
        [("옷과 소품을 합친 비율", (22.8, 76.6))],
        [GRAY], '0"%"', 105, legend=False,
    )
    for i, c in enumerate([GRAY, TEAL]):
        f = ch.plots[0].series[0].points[i].format.fill
        f.solid()
        f.fore_color.rgb = c
    text(s, 0.65, 5.52, 5.9, 0.35, "옷/소품(%): 이전 59/못 찾음 · 우리 74/78", size=11, color=MUTED, align=PP_ALIGN.CENTER)
    text(s, 6.95, 1.95, 5.8, 0.4, "작은 시험 (사진 120장, AI 포함, 옷과 소품 합침)", size=16, bold=True)
    ch = bar_chart(
        s, 6.95, 2.35, 5.8, 3.15, ["이전 방식", "우리 모델", "Gemma", "Claude"],
        [("옷과 소품을 합친 비율", (27.5, 65.7, 67.6, 83.3))],
        [GRAY], '0"%"', 105, legend=False,
    )
    for i, c in enumerate([GRAY, TEAL, BLUE, RGBColor(0xC2, 0x6A, 0x3E)]):
        f = ch.plots[0].series[0].points[i].format.fill
        f.solid()
        f.fore_color.rgb = c
    text(s, 7.0, 5.52, 5.7, 0.35, "옷/소품(%): 이전 52/못 찾음 · 우리 61/71 · Gemma 70/65 · Claude 78/90", size=11, color=MUTED, align=PP_ALIGN.CENTER)
    card(s, 0.6, 5.95, 5.0, 0.85)
    text(s, 0.8, 5.98, 4.7, 0.8, [("물건이 없는 사진 100장에서 잘못 찾은 수", {"size": 12, "color": MUTED, "bold": True}), ("이전 방식 16장 → 우리 모델 2장", {"size": 17, "bold": True, "color": TEAL})], size=15, line=1.0, anchor=MSO_ANCHOR.MIDDLE)
    card(s, 5.8, 5.95, 6.95, 0.85)
    text(s, 6.0, 5.98, 6.6, 0.8, "두 시험 모두 옷과 소품을 합친 결과다. 작은 시험에서는 Claude가 가장 높고 우리 모델과 Gemma는 비슷하며, 표본이 작아 차이는 우연일 수 있다. 이전 방식은 소품을 못 찾아 소품은 모두 틀린 것으로 셌다.", size=12, color=INK, anchor=MSO_ANCHOR.MIDDLE)
    footer(s, "소품 = 신발, 가방, 모자 등. 우리 모델 = 위치를 찾는 AI(v3) + 다시 확인하는 AI(CLIP), 옷과 함께 소품 최대 3개를 내는 개선된 앱 흐름 기준.", 1)

    # ---------------------------------------------------------------- 결과 2. 속도·기능·비용
    s = prs.slides.add_slide(BLANK)
    header(s, "빠르고 위치까지 알려 주는 우리 모델을 선택했다", "속도는 컴퓨터(PC)에서 잰 값이고, 휴대폰에서는 아직 재지 못했다")
    rows = [
        ("", "이전 방식(YOLO)", "우리 모델", "Gemma(앱 내장 AI)", "Claude(대형 AI)"),
        ("사진 한 장 처리 시간", "0.02초 (옷만)", "약 0.5초", "11초", "측정하지 못함"),
        ("물건 위치를 알려 주나", "위치를 표시", "위치와 색을 알려 줌", "위치를 말하지만 소품은 덜 정확", "위치를 말할 수 있음"),
        ("신발·가방 같은 소품", "못 찾음", "9종류 찾음", "찾을 수 있음", "찾을 수 있음"),
        ("인터넷 없이 쓰나", "가능", "가능", "가능", "불가능"),
        ("내 사진이 밖으로 나가나", "나가지 않음", "나가지 않음", "나가지 않음", "서버로 보냄"),
        ("모델 용량", "11 MB", "15 MB + 72 MB", "2,600 MB", "해당 없음"),
        ("사용 조건·비용", "소스 공개 의무가 있는 조건(AGPL)", "상업 이용 가능한 자료로 직접 학습", "자유로운 조건(Apache)", "사용할 때마다 요금"),
    ]
    col_w = [2.5, 2.2, 2.5, 2.5, 2.4]
    shape = s.shapes.add_table(len(rows), 5, Inches(0.6), Inches(1.95), Inches(sum(col_w)), Inches(0.58 * len(rows)))
    tbl = shape.table
    shape._element.graphic.graphicData.tbl.tblPr.set("bandRow", "0")
    shape._element.graphic.graphicData.tbl.tblPr.set("firstRow", "0")
    for j, w in enumerate(col_w):
        tbl.columns[j].width = Inches(w)
    for i, row in enumerate(rows):
        tbl.rows[i].height = Inches(0.58)
        for j, val in enumerate(row):
            cell = tbl.cell(i, j)
            cell.fill.solid()
            cell.fill.fore_color.rgb = INK if i == 0 else (RGBColor(0xE6, 0xF4, 0xF2) if j == 2 else (SOFT if i % 2 else WHITE))
            cell.vertical_anchor = MSO_ANCHOR.MIDDLE
            cell.margin_left = cell.margin_right = Inches(0.1)
            tf = cell.text_frame
            tf.word_wrap = True
            run = tf.paragraphs[0].add_run()
            run.text = val
            set_font(run, 13, True if (i == 0 or j == 0 or (j == 2 and i > 0)) else False, WHITE if i == 0 else (TEAL if j == 2 else INK))
    footer(s, "이전 방식의 시간은 옷을 찾는 데만 걸리는 시간이고, 우리 모델의 시간은 맞는지 다시 확인하는 시간까지 포함한다.", 2)
    prs.save(OUT)
    print("저장:", OUT)
    sys.exit(0)

if SHORT:
    # ------------------------------------------------------------ 요약 1. 정확도
    s = prs.slides.add_slide(BLANK)
    header(s, "직접 학습한 모델이 더 정확하고, 소품까지 인식한다", "기존 YOLO(DeepFashion2)와 같은 사진 1,332장으로 비교 (학습에 쓰지 않은 Open Images 사진)")
    bar_chart(
        s, 0.6, 1.95, 7.6, 4.35, ["상의", "아우터", "하의", "원피스"],
        [("기존 YOLO", (0.331, 0.037, 0.417, 0.256)), ("직접 학습 v3", (0.726, 0.663, 0.696, 0.565))],
        [GRAY, TEAL], "0.00", 0.9,
    )
    text(s, 0.75, 6.4, 7.3, 0.4, "옷 종류별 AP50 (높을수록 좋음)", size=13, color=MUTED, align=PP_ALIGN.CENTER)
    facts = [
        ("0.04 → 0.66", "아우터 정확도", "재킷·코트를 상의로 착각해 거의 못 찾았다."),
        ("54% → 78%", "위치와 종류를 모두 맞힌 비율", "옷 정답 박스 676개 기준."),
        ("0종 → 9종", "인식하는 소품", "신발·가방·모자·안경 등. 기존에는 없다."),
    ]
    for i, (big, label, desc) in enumerate(facts):
        y = 2.0 + i * 1.62
        card(s, 8.6, y, 4.15, 1.45)
        text(s, 8.8, y + 0.08, 3.8, 0.6, big, size=26, bold=True, color=TEAL)
        text(s, 8.8, y + 0.68, 3.8, 0.35, label, size=14, bold=True)
        text(s, 8.8, y + 1.0, 3.8, 0.4, desc, size=12, color=MUTED)
    footer(s, "Open Images는 라벨이 일부만 달려 있어 절대 정확도가 아니라 모델끼리의 상대 비교로 읽어야 한다.", 1)

    if TALK:
        LIGHT = RGBColor(0x5E, 0xB5, 0xAD)   # v3 단독 (앱에 CLIP이 붙기 전)

        def color_points(chart, colors):
            for pt, c in zip(range(len(colors)), colors):
                f = chart.plots[0].series[0].points[pt].format.fill
                f.solid()
                f.fore_color.rgb = c

        # -------------------------------------------------------- 발표 2. LLM과 비교: 정확도는 LLM이 앞서지만 서로 보완한다
        s = prs.slides.add_slide(BLANK)
        header(s, "LLM이 더 정확하지만, v3 + CLIP만 찾는 것도 있다", "앱 내장 LLM(Gemma 4 E2B)과 같은 사진 120장으로 비교 (v3 + CLIP은 등록 방식 변경 전 흐름)")
        BLUE = RGBColor(0x2B, 0x6C, 0xB0)
        ch = bar_chart(s, 0.6, 2.0, 6.3, 3.75, ["Gemma 4 E2B", "v3 + CLIP (앱)", "둘을 합치면"], [("재현율", (85.4, 68.0, 91.3))], [GRAY], '0.0"%"', 100, legend=False)
        color_points(ch, [GRAY, TEAL, BLUE])
        text(s, 0.75, 5.75, 6.0, 0.4, "정답 항목을 맞힌 비율 (재현율)", size=13, color=MUTED, align=PP_ALIGN.CENTER)
        ch = bar_chart(s, 7.3, 2.0, 5.45, 3.75, ["둘 다 맞힘", "Gemma만", "v3 + CLIP만", "둘 다 놓침"], [("쌍", (64, 24, 6, 9))], [GRAY], "0", 75, legend=False)
        color_points(ch, [LIGHT, GRAY, TEAL, RGBColor(0xCB, 0xD5, 0xE1)])
        text(s, 7.4, 5.75, 5.3, 0.4, "정답 103쌍을 누가 맞혔나", size=13, color=MUTED, align=PP_ALIGN.CENTER)
        card(s, 0.6, 6.12, 12.15, 0.72)
        text(s, 0.8, 6.15, 11.8, 0.66, "정확도만 보고 v3 + CLIP을 고른 것은 아니다. 속도·위치·오프라인이 필요해서 쓰고, 정확도는 LLM과 서로 보완한다. v3 + CLIP만 찾은 6쌍은 모두 옷(하의 3, 원피스 2, 아우터 1)이다.", size=13, color=INK, anchor=MSO_ANCHOR.MIDDLE)
        footer(s, "합친 값은 두 결과의 합집합(빈 사진 오탐 1/30, 합친 쪽이 높은 것은 p=0.03). 앱이 이 방식 그대로 동작하는 것은 아니다. Claude도 86.4%로 Gemma와 비슷했다.", 2)

        # -------------------------------------------------------- 발표 3. 위치·속도·오프라인, CLIP의 효과
        s = prs.slides.add_slide(BLANK)
        header(s, "그리고 앱에는 위치, 속도, 오프라인 동작이 필요하다", "같은 PC의 CPU에서 잰 값. 폰에서의 측정은 아직 하지 못했다")
        rows = [
            ("", "Claude", "Gemma 4 E2B", "v3 + CLIP (앱)"),
            ("박스 위치·색", "항목 이름만 평가", "항목 이름만 평가", "박스 좌표와 색까지"),
            ("사진 한 장 시간", "측정하지 못함", "8.1초", "0.4초"),
            ("오프라인 동작", "불가 (온라인 서비스)", "가능 (앱에 내장)", "가능 (앱에 내장)"),
            ("사진이 밖으로 나가나", "서버로 전송", "나가지 않음", "나가지 않음"),
            ("옷이 없는 사진 오탐", "0 / 30장", "1 / 30장", "1 / 30장"),
        ]
        col_w = [2.3, 1.95, 1.95, 1.95]
        shape = s.shapes.add_table(len(rows), 4, Inches(0.6), Inches(2.1), Inches(sum(col_w)), Inches(0.72 * len(rows)))
        tbl = shape.table
        shape._element.graphic.graphicData.tbl.tblPr.set("bandRow", "0")
        shape._element.graphic.graphicData.tbl.tblPr.set("firstRow", "0")
        for j, w in enumerate(col_w):
            tbl.columns[j].width = Inches(w)
        for i, row in enumerate(rows):
            tbl.rows[i].height = Inches(0.72)
            for j, val in enumerate(row):
                cell = tbl.cell(i, j)
                cell.fill.solid()
                cell.fill.fore_color.rgb = INK if i == 0 else (SOFT if i % 2 else WHITE)
                cell.vertical_anchor = MSO_ANCHOR.MIDDLE
                cell.margin_left = cell.margin_right = Inches(0.1)
                tf = cell.text_frame
                tf.word_wrap = True
                run = tf.paragraphs[0].add_run()
                run.text = val
                set_font(run, 13, True if (i == 0 or j == 0) else False, WHITE if i == 0 else (TEAL if (j == 3 and i > 0) else INK))
        card(s, 9.1, 2.1, 3.65, 4.3)
        text(s, 9.3, 2.25, 3.3, 0.5, "CLIP을 붙이는 이유", size=18, bold=True, color=MUTED)
        text(s, 9.3, 2.8, 3.3, 0.9, "오탐 18% → 1%", size=28, bold=True, color=TEAL)
        text(s, 9.3, 3.75, 3.3, 2.5, [
            "소품이 없는 장면에서 v3가 헛것을 찾는 비율을 CLIP이 거른다.",
            "대신 소품 재현율은 87.9% → 87.1%로 거의 그대로다.",
            ("큰 평가 세트(소품 827쌍)에서 잰 값", {"size": 12, "color": MUTED}),
        ], size=15)
        footer(s, "Claude의 시간은 API로 한 장씩 부른 값을 재지 못해 비워 두었다. 오프라인·전송 여부는 서비스 구조에 따른 설명이다.", 3)

    if TALK:
        # -------------------------------------------------------- 발표 4. CLIP을 붙이면 재현율이 떨어진 원인과 되돌린 결과
        s = prs.slides.add_slide(BLANK)
        header(s, "CLIP을 붙이면 재현율이 떨어진 원인을 찾아 되돌렸다", "v3 단독에서 v3 + CLIP(앱)으로 갈 때 무엇이 얼마나 깎았는지 단계별로 측정 (별도 검증 표본 370장)")
        steps = ["v3 단독", "앱 흐름(수정 전)", "프레임 판정 끔", "옷이 보여도\n소품 하나", "소품 박스\n전부 확인"]
        ch = bar_chart(s, 0.6, 2.0, 7.4, 3.75, steps, [("재현율", (86.9, 72.6, 73.2, 81.3, 84.6))], [GRAY], '0.0"%"', 100, legend=False)
        color_points(ch, [LIGHT, GRAY, TEAL, TEAL, TEAL])
        ch.category_axis.tick_labels.font.size = Pt(12)
        text(s, 0.75, 5.75, 7.1, 0.4, "정답 항목을 맞힌 비율 (재현율)", size=13, color=MUTED, align=PP_ALIGN.CENTER)
        ch = bar_chart(s, 8.3, 2.0, 4.45, 3.75, ["v3 단독", "수정 전", "프레임\n끔", "소품\n하나", "소품\n전부"], [("오탐", (11, 1, 1, 1, 1))], [GRAY], "0", 12, legend=False)
        color_points(ch, [LIGHT, GRAY, TEAL, TEAL, TEAL])
        ch.category_axis.tick_labels.font.size = Pt(12)
        text(s, 8.4, 5.75, 4.3, 0.4, "항목이 없는 사진 70장 중 오탐 사진 수", size=13, color=MUTED, align=PP_ALIGN.CENTER)
        card(s, 0.6, 6.12, 12.15, 0.72)
        text(s, 0.8, 6.15, 11.8, 0.66, "가장 큰 원인은 CLIP이 아니라 앱 설계였다: 옷이 보이면 소품을 내지 않는 규칙이 -7.8%p. CLIP의 \"배경 거르기\" 자체는 -2.3%p이고, 그 대가로 오탐이 11장에서 1장으로 줄었다.", size=13, color=INK, anchor=MSO_ANCHOR.MIDDLE)
        footer(s, "원인을 찾은 120장 표본에서도 같은 순서(68.0 → 74.8 → 76.7%). 이 재현율 복구가 앱에 그대로 반영된 것은 아니고, 다음 장의 등록 방식으로 정리했다.", 4)

        # -------------------------------------------------------- 발표 5. 등록 정확도
        s = prs.slides.add_slide(BLANK)
        header(s, "등록할 항목을 하나만 고르게 바꿔 등록 정확도를 올렸다", "옷과 소품이 함께 보일 때 화면 중앙에 가깝고 점수가 높은 것 하나만 등록 (사진 1,232장)")
        ch = bar_chart(
            s, 0.6, 1.95, 7.6, 4.35, ["전체 사진 1,232장", "후보가 둘 이상인 290장"],
            [("수정 전 (옷이 보이면 옷 전부)", (76.2, 54.9)), ("수정 후 (하나만 등록)", (82.1, 69.0))],
            [GRAY, TEAL], '0.0"%"', 100,
        )
        text(s, 0.75, 6.35, 7.3, 0.4, "등록된 항목이 정답 라벨의 실제 항목인 비율", size=13, color=MUTED, align=PP_ALIGN.CENTER)
        facts = [
            ("76.2% → 82.1%", "전체 등록 정확도", "후보가 둘 이상일 때는 54.9% → 69.0%."),
            ("0.25 → 0.17", "사진당 잘못 등록되는 수", "후보가 둘 이상일 때는 0.65 → 0.31 (약 절반)."),
            ("-29개 / -98개", "맞게 등록된 수 / 잘못 등록된 수", "맞는 항목이 둘이어도 하나만 저장되는 대가."),
        ]
        for i, (big, label, desc) in enumerate(facts):
            y = 2.0 + i * 1.62
            card(s, 8.6, y, 4.15, 1.45)
            text(s, 8.8, y + 0.08, 3.8, 0.6, big, size=26, bold=True, color=TEAL)
            text(s, 8.8, y + 0.68, 3.8, 0.35, label, size=14, bold=True)
            text(s, 8.8, y + 1.0, 3.8, 0.4, desc, size=12, color=MUTED)
        footer(s, "정답 라벨은 일부만 달려 있어 상대 비교로 읽어야 한다. 중앙 가중의 효과는 이 데이터로 확인할 수 없어 폰에서 확인한다(점수만 쓴 경우 82.4%).", 5)

    # ------------------------------------------------------------ 요약 2. 이유와 대가
    s = prs.slides.add_slide(BLANK)
    header(s, "라이선스와 앱 환경에도 맞아서 선택했다", "정확도 외의 이유, 그리고 아직 남은 과제")
    cols = [
        ("라이선스가 깨끗하다", TEAL, [
            "상업 이용이 가능한 공개 데이터(CC BY 등)로 직접 학습했다.",
            "기존 YOLO는 Ultralytics 계열로 모델 파일에 AGPL-3.0이 명시되어 있다.",
        ]),
        ("폰 안에서 돌릴 수 있다", TEAL, [
            "파일 15MB의 작은 모델이라 서버 없이 폰에서 바로 인식한다.",
            "사진이 밖으로 나가지 않고, 오프라인에서도 동작한다.",
            "소품은 CLIP이 한 번 더 확인해 오인식을 줄인다.",
        ]),
        ("대신 남은 과제", WARN, [
            ("검출은 YOLO보다 느리다(PC에서 22ms → 약 50ms). CLIP 확인까지 약 0.4초. 폰은 아직 못 쟀다." if TALK else "처리가 기존보다 느리다. PC에서 22ms → 49ms이고 폰에서는 아직 재지 못했다."),
            "장갑·신발은 아직 약하다.",
            "누끼(옷만 오려 내기)는 MobileSAM이 따로 맡는다.",
        ] + (["등록 방식의 중앙 가중 효과는 폰에서 확인한다."] if TALK else [])),
    ]
    for i, (t, color, lines) in enumerate(cols):
        x = 0.6 + i * 4.1
        card(s, x, 2.05, 3.85, 4.6 if TALK else 4.0)
        text(s, x + 0.25, 2.25, 3.4, 0.6, t, size=22, bold=True, color=color)
        text(s, x + 0.25, 3.05, 3.45, 3.5 if TALK else 2.9, lines, size=16 if TALK else 17, color=INK)
    footer(s, "속도는 PC CPU(4스레드, 입력 416px)에서 잰 값이다. 폰 측정은 앞으로 할 일이다.", 6 if TALK else 2)
    prs.save(OUT)
    print("저장:", OUT)
    sys.exit(0)

# ---------------------------------------------------------------- 1. 표지
s = prs.slides.add_slide(BLANK)
bg = s.shapes.add_shape(MSO_SHAPE.RECTANGLE, 0, 0, prs.slide_width, prs.slide_height)
bg.fill.solid()
bg.fill.fore_color.rgb = INK
bg.line.fill.background()
accent = s.shapes.add_shape(MSO_SHAPE.RECTANGLE, Inches(0.9), Inches(2.35), Inches(0.12), Inches(1.9))
accent.fill.solid()
accent.fill.fore_color.rgb = RGBColor(0x2D, 0xD4, 0xBF)
accent.line.fill.background()
text(s, 1.25, 2.2, 11, 1.2, "옷 인식 모델을 직접 학습한 이유", size=44, bold=True, color=WHITE)
text(s, 1.25, 3.4, 11, 0.9, "기존 YOLO(DeepFashion2) 모델과 직접 학습한 D-FINE-N 모델 비교", size=24, color=RGBColor(0xCB, 0xD5, 0xE1))
text(s, 1.25, 5.9, 11, 0.5, "V-STYLE  ·  같은 사진 1,332장으로 두 모델을 비교한 결과", size=16, color=RGBColor(0x94, 0xA3, 0xB8))

# ---------------------------------------------------------------- 2. 비교 방법
s = prs.slides.add_slide(BLANK)
header(s, "같은 사진, 같은 기준으로 두 모델을 비교했다", "누가 더 정확한지 공정하게 보려고 학습에 쓰지 않은 사진만 사용")
items = [
    ("1,332장", "평가 사진", "Open Images 테스트 분할.\n두 모델 모두 학습에 쓰지 않았다."),
    ("676개", "옷 정답 박스", "상의·아우터·하의·원피스 위치를\n사람이 표시한 정답."),
    ("100장", "옷이 없는 사진", "아무것도 없는데 옷이라고 하는\n오탐을 센다."),
]
for i, (big, label, desc) in enumerate(items):
    x = 0.6 + i * 4.1
    card(s, x, 2.25, 3.85, 3.0)
    text(s, x + 0.25, 2.45, 3.4, 0.9, big, size=44, bold=True, color=TEAL)
    text(s, x + 0.25, 3.4, 3.4, 0.5, label, size=20, bold=True)
    text(s, x + 0.25, 3.95, 3.4, 1.2, desc, size=15, color=MUTED)
text(s, 0.6, 5.55, 12.1, 1.2, [
    ("비교한 모델", {"size": 16, "bold": True}),
    ("기존: YOLO26s-seg (DeepFashion2 학습, 앱이 이전에 사용)    →    현재: D-FINE-N v3 (직접 학습, 앱이 현재 사용)", {"size": 16, "color": MUTED}),
], size=16)
footer(s, "Open Images는 라벨이 일부만 달려 있어 절대 정확도가 아니라 모델끼리의 상대 비교로 읽어야 한다.", 2)

# ---------------------------------------------------------------- 3. 옷 4종 정확도
s = prs.slides.add_slide(BLANK)
header(s, "옷 4종 모두 정확도가 크게 올랐고, 특히 아우터가 달라졌다", "클래스별 평균 정밀도 AP50 (높을수록 좋음)")
bar_chart(
    s, 0.6, 1.95, 8.2, 4.8, ["상의", "아우터", "하의", "원피스"],
    [("기존 YOLO", (0.331, 0.037, 0.417, 0.256)), ("직접 학습 v3", (0.726, 0.663, 0.696, 0.565))],
    [GRAY, TEAL], "0.00", 0.9,
)
card(s, 9.1, 2.2, 3.65, 4.2)
text(s, 9.3, 2.35, 3.3, 0.5, "아우터", size=18, bold=True, color=MUTED)
text(s, 9.3, 2.85, 3.3, 1.0, "0.04 → 0.66", size=34, bold=True, color=TEAL)
text(s, 9.3, 3.95, 3.3, 2.3, [
    "재킷·코트를 상의로 착각해 거의 찾지 못했다. (재현율 17%)",
    ("v3는 86%를 찾는다.", {"bold": True}),
], size=16, color=INK)
footer(s, "AP50: 정답 박스와 절반 이상 겹치게 찾은 정도를 점수로 모은 값. 같은 평가 세트(data_b) 기준.", 3)

# ---------------------------------------------------------------- 4. 위치 + 오탐
s = prs.slides.add_slide(BLANK)
header(s, "옷을 더 많이 찾고, 없는 옷을 있다고 하는 실수는 줄었다", "정답 박스 676개 기준, 점수 0.5 이상으로 찾은 비율")
bar_chart(
    s, 0.6, 1.95, 6.2, 4.7, ["위치만 맞게 찾음", "위치와 종류 모두 맞음"],
    [("기존 YOLO", (68, 54)), ("직접 학습 v3", (85, 78))],
    [GRAY, TEAL], '0"%"', 100,
)
text(s, 7.2, 1.95, 5.6, 0.5, "옷이 없는 사진 100장에서 잘못 찾은 사진 수", size=16, bold=True)
bar_chart(
    s, 7.2, 2.45, 5.6, 4.2, ["상의", "아우터", "하의", "원피스"],
    [("기존 YOLO", (3, 1, 11, 1)), ("직접 학습 v3", (0, 0, 2, 0))],
    [GRAY, TEAL], "0", 13, legend=False,
)
footer(s, "위치만 맞게: 종류를 따지지 않고 정답 박스와 절반 이상 겹침. 오탐: 옷이 없는 사진에서 점수 0.5 이상 검출이 있는 사진 수.", 4)

# ---------------------------------------------------------------- 5. 소품
s = prs.slides.add_slide(BLANK)
header(s, "신발·가방·모자 같은 소품 9종은 기존 모델이 아예 못 하던 일", "직접 학습한 v3의 소품별 AP50 (기존 YOLO에는 이 클래스가 없다)")
bar_chart(
    s, 0.6, 1.95, 8.6, 4.8, ["가방", "목걸이", "스카프", "시계", "안경", "장갑", "모자", "신발", "벨트"],
    [("직접 학습 v3", (0.868, 0.801, 0.732, 0.714, 0.634, 0.631, 0.612, 0.558, 0.520))],
    [TEAL], "0.00", 1.0, legend=False,
)
card(s, 9.5, 2.2, 3.25, 3.6)
text(s, 9.7, 2.35, 2.9, 0.5, "아직 약한 부분", size=18, bold=True, color=WARN)
text(s, 9.7, 2.95, 2.9, 3.4, [
    "장갑: 작은 물체라 놓치기 쉽고, 학습 데이터가 적다.",
    "신발: 한 짝/한 켤레를 표시하는 기준이 데이터마다 다르다.",
    "벨트: 평가 사진이 13장뿐이라 수치를 단정하기 어렵다.",
], size=15, color=INK)
footer(s, "그래서 앱에서는 CLIP(이미지-문장 모델)이 오려 낸 소품이 무엇인지 한 번 더 확인한다.", 5)

# ---------------------------------------------------------------- 6. 솔직한 한계
s = prs.slides.add_slide(BLANK)
header(s, "대신 치른 대가: 더 느리고 조금 더 크다", "같은 PC에서 잰 값 (입력 416px, CPU 4스레드)")
rows = [
    ("", "기존 YOLO", "직접 학습 v3"),
    ("한 장 처리 시간", "22 ms", "49 ms"),
    ("모델 파일 크기", "11.0 MB", "15.3 MB"),
    ("옷 누끼(마스크)", "모델이 함께 출력", "박스만 출력, 누끼는 MobileSAM이 따로 처리"),
    ("검출하는 종류", "옷 13종(앱에서 4종으로 묶음)", "옷 4종 + 소품 9종"),
]
col_w = [3.0, 4.0, 5.1]
tbl_shape = s.shapes.add_table(len(rows), 3, Inches(0.6), Inches(2.1), Inches(sum(col_w)), Inches(0.75 * len(rows)))
tbl = tbl_shape.table
tbl_shape._element.graphic.graphicData.tbl.tblPr.set("bandRow", "0")
tbl_shape._element.graphic.graphicData.tbl.tblPr.set("firstRow", "0")
for j, w in enumerate(col_w):
    tbl.columns[j].width = Inches(w)
for i, row in enumerate(rows):
    tbl.rows[i].height = Inches(0.75)
    for j, val in enumerate(row):
        cell = tbl.cell(i, j)
        cell.fill.solid()
        cell.fill.fore_color.rgb = INK if i == 0 else (SOFT if i % 2 else WHITE)
        cell.vertical_anchor = MSO_ANCHOR.MIDDLE
        cell.margin_left = Inches(0.15)
        tf = cell.text_frame
        tf.word_wrap = True
        run = tf.paragraphs[0].add_run()
        run.text = val
        if i == 0:
            set_font(run, 16, True, WHITE)
        else:
            set_font(run, 16, j == 0, INK)
text(s, 0.6, 6.05, 12.1, 0.8, [
    ("폰에서의 속도는 아직 재지 못했다. PC와 폰의 비율이 같을 것이라고 장담할 수 없어서, 앱 안에서 직접 측정할 계획이다.", {"size": 15, "color": WARN, "bold": True}),
], size=15)
footer(s, "속도는 무작위 입력으로 20회 평균. 실제 폰 카메라 환경과 다를 수 있다.", 6)

# ---------------------------------------------------------------- 7. 결론
s = prs.slides.add_slide(BLANK)
header(s, "직접 학습해서 정확도와 라이선스, 두 가지를 얻었다")
cols = [
    ("더 정확하다", "옷 4종 AP50이 모두 1.7~18배.\n옷 정답 박스를 찾는 비율 68% → 85%.\n소품 9종도 새로 인식한다."),
    ("라이선스가 깨끗하다", "상업 이용이 가능한 공개 데이터(CC BY 등)로 학습했다.\n기존 모델은 Ultralytics YOLO 계열로, 모델 파일에 AGPL-3.0이 명시되어 있다."),
    ("앞으로 할 일", "폰에서 속도 측정.\n장갑·신발 약점 보강.\n원피스/아우터 구분은 CLIP 재확인으로 개선 중."),
]
for i, (t, d) in enumerate(cols):
    x = 0.6 + i * 4.1
    card(s, x, 2.0, 3.85, 3.7)
    text(s, x + 0.25, 2.1, 3.4, 0.6, t, size=22, bold=True, color=TEAL if i < 2 else WARN)
    text(s, x + 0.25, 2.9, 3.4, 2.7, d.split("\n"), size=17, color=INK)
footer(s, "출처: 평가 세트 data_b(Open Images 테스트 분할 1,332장), 기존 모델 = 앱의 이전 deepfashion2.onnx.", 7)

prs.save(OUT)
print("저장:", OUT)
