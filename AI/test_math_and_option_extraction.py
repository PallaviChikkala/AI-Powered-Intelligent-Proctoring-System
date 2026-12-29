"""Regression tests for corrupted PDF math font detection, nested fraction clamping,
and automatic 240 DPI original PDF option-crop fallback.
"""

from __future__ import annotations

import base64
import io
import os
import sys

import pymupdf as fitz
from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
if ROOT not in sys.path:
    sys.path.insert(0, ROOT)

from AI.math_reconstructor import has_corrupted_math_text, has_nested_fraction
from AI.pdf_question_extractor import extract_questions_from_pdf


def _dummy_ocr(_img):
    return [], False


def test_corrupted_glyph_and_nested_fraction_detectors():
    # Transformer screenshot style PUA / tofu glyphs
    corrupt_opt = "y_{t} \ufffd I_{P} \ue012 0.866 \uf02b j0.5"
    is_bad, reason = has_corrupted_math_text(corrupt_opt)
    assert is_bad is True
    assert reason

    # Repeated garbled y_{t} font mapping
    repeated_bad, _ = has_corrupted_math_text("y_{t} y_{t} I_{P} V_{P}")
    assert repeated_bad is True

    # Unbalanced braces
    unbal, _ = has_corrupted_math_text(r"$G(s) = \frac{1 + s}{\omega_0$")
    assert unbal is True

    # Clean LaTeX expression
    clean_bad, _ = has_corrupted_math_text(r"$G(s) = \frac{1 + \frac{s}{\omega_0}}{\frac{s}{\omega_0}}$")
    assert clean_bad is False

    # Nested fraction detection
    assert has_nested_fraction(r"$G(s) = \frac{1 + \frac{s}{\omega_0}}{\frac{s}{\omega_0}}$") is True
    assert has_nested_fraction(r"$G(s) = \frac{s}{\omega_0}$") is False
    assert has_nested_fraction(r"$G(s) = 1 + \frac{s}{\omega_0}$") is False


def test_pdf_nested_fraction_and_corrupted_transformer_options():
    doc = fitz.open()
    page = doc.new_page(width=595, height=842)

    # Question 29: Bode plot style nested fraction options
    page.insert_text((50, 70), "Q.29 Which one of the following options best represents the transfer function?", fontsize=11)
    # Option (A) with a nested fraction layout: G(s) = (1 + s/w0) / (s/w0)
    page.insert_text((50, 120), "(A)", fontsize=11)
    page.insert_text((90, 120), "G(s) =", fontsize=11)
    # Numerator: 1 + s / w0
    page.insert_text((135, 102), "1 +", fontsize=10)
    page.insert_text((158, 95), "s", fontsize=9)
    page.draw_line((154, 100), (174, 100), color=(0, 0, 0), width=0.8)
    page.insert_text((155, 111), "w0", fontsize=8)
    # Outer fraction bar
    page.draw_line((133, 118), (180, 118), color=(0, 0, 0), width=1.0)
    # Denominator: s / w0
    page.insert_text((153, 129), "s", fontsize=9)
    page.draw_line((148, 133), (168, 133), color=(0, 0, 0), width=0.8)
    page.insert_text((149, 144), "w0", fontsize=8)

    # Option (B): simple fraction G(s) = s / (1 + s)
    page.insert_text((50, 185), "(B)", fontsize=11)
    page.insert_text((90, 185), "G(s) =", fontsize=11)
    page.insert_text((148, 175), "s", fontsize=9)
    page.draw_line((133, 181), (175, 181), color=(0, 0, 0), width=1.0)
    page.insert_text((140, 193), "1 + s", fontsize=9)

    # Question 41: Transformer question with corrupted math glyphs (U+FFFD / PUA)
    page.insert_text((50, 260), "Q.41 A three-phase two-winding transformer has ratio V_P = 0.866 + j0.5.", fontsize=11)
    page.insert_text((50, 290), "(A) \ufffd y_{t} I_{P} \ue012 0.866\ufffdj0.5 V_{P}", fontsize=11)
    page.insert_text((50, 320), "(B) \ufffd I_{S} \ue012 y_{t} V_{S}", fontsize=11)
    page.insert_text((50, 350), "(C) y_{t} y_{t} \ufffd 0.866\ufffdj0.5", fontsize=11)
    page.insert_text((50, 380), "(D) Clean fallback option", fontsize=11)

    pdf_bytes = doc.tobytes()
    doc.close()

    res = extract_questions_from_pdf("regression_math.pdf", pdf_bytes, _dummy_ocr)
    assert res["totalDetected"] == 2

    q29 = res["questions"][0]
    assert q29["sourceQuestionNumber"] == "29"
    opt_a_29 = q29["options"][0]
    assert opt_a_29["optionLabel"] == "A"
    # Nested fraction MUST be promoted directly to crisp original PDF crop (no duplicate/corrupted text)
    assert opt_a_29["replaceWithCrop"] is True, f"Expected replaceWithCrop=True for nested fraction {opt_a_29}"
    assert opt_a_29["optionText"] == "", f"Expected empty optionText when promoted to PDF crop, got {opt_a_29['optionText']!r}"
    assert opt_a_29["needsReview"] is False
    assert opt_a_29["sourceCropImage"] is not None
    crop_bytes = base64.b64decode(opt_a_29["sourceCropImage"]["base64"])
    im = Image.open(io.BytesIO(crop_bytes))
    assert im.width > 10 and im.height > 10

    # Also verify Transformer Q.41 scenario with genuine embedded-font U+FFFD / PUA glyphs:
    # (PDF base-14 Helvetica strips U+FFFD/PUA on insert_text, so simulate decoded font output via RawQuestion.)
    from AI.pdf_question_extractor import _finalize_question, RawQuestion, PageLine

    t_doc = fitz.open()
    tp = t_doc.new_page(width=595, height=842)
    tp.insert_text((50, 70), "Q.41 A three-phase two-winding transformer has ratio VP = 0.866 + j0.5.", fontsize=11)
    tp.insert_text((50, 105), "(A) [Transformer matrix A]", fontsize=11)
    tp.insert_text((50, 135), "(B) [Transformer matrix B]", fontsize=11)
    tp.insert_text((50, 165), "(C) [Transformer matrix C]", fontsize=11)
    tp.insert_text((50, 195), "(D) Clean fallback option", fontsize=11)

    rq41 = RawQuestion(
        source_number="41",
        source_num_int=41,
        pages=[1],
        lines=[
            PageLine(1, "A three-phase two-winding transformer has ratio V_{P}\ufffd0.866\ue012j0.5.", (50, 58, 420, 74)),
            PageLine(1, "(A) \ufffd y_{t} I_{P} \ue012 0.866\ufffdj0.5 V_{P}", (50, 93, 300, 109)),
            PageLine(1, "(B) \ufffd I_{S} \ue012 y_{t} V_{S}", (50, 123, 280, 139)),
            PageLine(1, "(C) y_{t} y_{t} \ufffd 0.866\ufffdj0.5", (50, 153, 280, 169)),
            PageLine(1, "(D) Clean fallback option", (50, 183, 240, 199)),
        ],
    )
    q41 = _finalize_question(rq41, {}, None, doc=t_doc)
    t_doc.close()

    assert q41["sourceQuestionNumber"] == "41"
    assert q41["extractionStatus"] == "LOW_CONFIDENCE"
    assert q41["extractionConfidence"] <= 0.45

    for idx in (0, 1, 2):
        opt = q41["options"][idx]
        assert opt["needsReview"] is False, f"Option {opt['optionLabel']} promoted cleanly to PDF crop"
        assert opt["replaceWithCrop"] is True, f"Corrupted option {opt['optionLabel']} must default to original PDF crop"
        assert opt["optionText"] == "", f"Corrupted glyphs must NOT leak into optionText for {opt['optionLabel']}"
        assert opt["sourceCropImage"] is not None
        crop_bytes = base64.b64decode(opt["sourceCropImage"]["base64"])
        im = Image.open(io.BytesIO(crop_bytes))
        assert im.width > 10 and im.height > 10

    assert q41["options"][3]["needsReview"] is False
    assert q41["options"][3]["optionText"] == "Clean fallback option"


if __name__ == "__main__":
    test_corrupted_glyph_and_nested_fraction_detectors()
    test_pdf_nested_fraction_and_corrupted_transformer_options()
    print("ALL PDF MATH & OPTION EXTRACTION REGRESSION TESTS PASSED")
