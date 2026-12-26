"""Unified exact question & embedded-image extractor for PDF, Word (.docx/.doc), and Excel (.xlsx/.xls).

Strict rules:
- Never rewrite, paraphrase, invent, or generate substitute questions.
- Never generate AI diagrams or placeholder images.
- Extract ONLY real embedded images (or cropped PDF diagram regions).
- Apply question range / individual number filters SERVER-SIDE so only requested questions are returned.
"""

from __future__ import annotations

import base64
import io
import os
import re
import shutil
import subprocess
import tempfile
from typing import Any, Callable, Dict, List, Optional, Set, Tuple

import docx
from docx.document import Document as _DocxDocument
from docx.oxml.ns import qn
from docx.table import Table
from docx.text.paragraph import Paragraph
import numpy as np
import openpyxl
from PIL import Image
import xlrd

from AI.pdf_question_extractor import (
    PageLine,
    RawQuestion,
    _finalize_question,
    _is_question_start,
    _parse_answer_key_section,
    extract_questions_from_pdf,
)
from AI.math_reconstructor import (
    extract_docx_paragraph_with_math,
    normalize_plain_or_excel_math,
)


def _mime_and_ext_from_bytes(img_bytes: bytes, fallback_ext: str = "png") -> Tuple[str, str]:
    if img_bytes.startswith(b"\x89PNG\r\n\x1a\n"):
        return "image/png", "png"
    if img_bytes.startswith(b"\xff\xd8\xff"):
        return "image/jpeg", "jpg"
    if img_bytes[:4] == b"RIFF" and img_bytes[8:12] == b"WEBP":
        return "image/webp", "webp"
    # Convert non-web-safe formats (EMF/WMF/BMP/TIFF/GIF) to PNG via Pillow when possible
    try:
        im = Image.open(io.BytesIO(img_bytes))
        buf = io.BytesIO()
        im.convert("RGBA" if im.mode in ("RGBA", "LA", "P") else "RGB").save(buf, format="PNG")
        return "image/png", "png"
    except Exception:
        return f"image/{fallback_ext}", fallback_ext


def _encode_real_image(img_bytes: bytes, filename_hint: str, page_or_row: int, source_kind: str) -> Optional[Dict[str, Any]]:
    if not img_bytes or len(img_bytes) < 64:
        return None
    try:
        im = Image.open(io.BytesIO(img_bytes))
        im.load()
        w, h = im.size
        if w < 24 or h < 24:
            return None
        has_alpha = im.mode in ("RGBA", "LA", "PA") or (im.mode == "P" and "transparency" in im.info)
        if has_alpha:
            rgba = im.convert("RGBA")
            white_bg = Image.new("RGBA", rgba.size, (255, 255, 255, 255))
            rgb = Image.alpha_composite(white_bg, rgba).convert("RGB")
        elif im.mode != "RGB":
            rgb = im.convert("RGB")
        else:
            rgb = im
        arr = np.asarray(rgb)
        mean_val = float(arr.mean())
        std_val = float(arr.std())
        if std_val < 2.5 or (mean_val < 14.0 and std_val < 12.0):
            return None
        buf = io.BytesIO()
        rgb.save(buf, format="PNG", optimize=False)
        img_bytes = buf.getvalue()
        mime, ext = "image/png", "png"
    except Exception:
        return None
    safe_base = re.sub(r"[^a-zA-Z0-9._-]", "_", os.path.splitext(filename_hint)[0])[:40] or "doc_img"
    return {
        "base64": base64.b64encode(img_bytes).decode("ascii"),
        "mimeType": mime,
        "filename": f"{safe_base}.{ext}",
        "pageNumber": page_or_row,
        "width": w,
        "height": h,
        "sourceKind": source_kind,
    }


def parse_filter_numbers(
    start_question: Optional[int],
    end_question: Optional[int],
    individual_numbers: Optional[str],
) -> Tuple[Optional[List[int]], str]:
    """Build a deduplicated ordered list of target question numbers, or None if no filter was specified."""
    has_range = start_question is not None or end_question is not None
    has_indiv = bool(individual_numbers and individual_numbers.strip())
    if not has_range and not has_indiv:
        return None, "ALL"

    selected: List[int] = []
    seen: Set[int] = set()
    labels: List[str] = []

    if has_range:
        if start_question is None or end_question is None:
            raise ValueError("Both Starting Question Number and Ending Question Number are required for a range filter.")
        if start_question <= 0 or end_question <= 0:
            raise ValueError("Question range numbers must be positive integers.")
        if start_question > end_question:
            raise ValueError(f"Starting question ({start_question}) cannot exceed ending question ({end_question}).")
        for n in range(start_question, end_question + 1):
            if n not in seen:
                seen.add(n)
                selected.append(n)
        labels.append(f"{start_question}-{end_question}")

    if has_indiv:
        tokens = [t.strip() for t in re.split(r"[,;\s]+", individual_numbers or "") if t.strip()]
        invalid = [t for t in tokens if not re.fullmatch(r"\d+", t) or int(t) <= 0]
        if invalid:
            raise ValueError(f"Invalid individual question number(s): {', '.join(invalid)}.")
        indiv_list = []
        for t in tokens:
            n = int(t)
            if n not in seen:
                seen.add(n)
                selected.append(n)
            indiv_list.append(str(n))
        if indiv_list:
            labels.append(",".join(dict.fromkeys(indiv_list)))

    # Keep numeric ascending order when combining range + individual numbers (no duplicates)
    selected.sort()
    return selected, " + ".join(labels) if labels else "CUSTOM"


def apply_question_filter(
    questions: List[Dict[str, Any]],
    start_question: Optional[int],
    end_question: Optional[int],
    individual_numbers: Optional[str],
) -> Tuple[List[Dict[str, Any]], str, List[int]]:
    available_nums: List[int] = []
    by_num: Dict[int, Dict[str, Any]] = {}
    for q in questions:
        m = re.search(r"\d+", str(q.get("sourceQuestionNumber") or ""))
        if m:
            n = int(m.group(0))
            if n not in by_num:
                by_num[n] = q
                available_nums.append(n)

    target_nums, filter_label = parse_filter_numbers(start_question, end_question, individual_numbers)
    if target_nums is None:
        return questions, "ALL", sorted(available_nums)

    missing = [n for n in target_nums if n not in by_num]
    if missing:
        avail_desc = (
            f"{min(available_nums)}-{max(available_nums)} ({len(available_nums)} detected)"
            if available_nums
            else "none"
        )
        raise ValueError(
            f"Requested question number(s) not found in document: {', '.join(str(x) for x in missing)}. "
            f"Available question numbers: {avail_desc}."
        )

    filtered = [by_num[n] for n in target_nums]
    return filtered, filter_label, sorted(available_nums)


def _iter_docx_block_items(parent: _DocxDocument):
    """Yield paragraphs and tables in exact document order."""
    body = parent.element.body
    for child in body.iterchildren():
        if child.tag == qn("w:p"):
            yield Paragraph(child, parent)
        elif child.tag == qn("w:tbl"):
            yield Table(child, parent)


def _extract_images_from_xml_element(element, rels: Dict[str, Any], img_counter: List[int]) -> List[Dict[str, Any]]:
    images: List[Dict[str, Any]] = []
    r_ids: List[str] = []
    ns_blip = "{http://schemas.openxmlformats.org/drawingml/2006/main}blip"
    ns_r_embed = "{http://schemas.openxmlformats.org/officeDocument/2006/relationships}embed"
    ns_r_link = "{http://schemas.openxmlformats.org/officeDocument/2006/relationships}link"
    ns_r_id = "{http://schemas.openxmlformats.org/officeDocument/2006/relationships}id"
    ns_v_imagedata = "{urn:schemas-microsoft-com:vml}imagedata"

    for blip in element.iter(ns_blip):
        rid = blip.get(ns_r_embed) or blip.get(ns_r_link)
        if rid:
            r_ids.append(rid)
    for imdata in element.iter(ns_v_imagedata):
        rid = imdata.get(ns_r_id)
        if rid:
            r_ids.append(rid)
    for rid in dict.fromkeys(r_ids):
        rel = rels.get(rid)
        if rel is None or getattr(rel, "is_external", False):
            continue
        part = getattr(rel, "target_part", rel)
        blob = getattr(part, "blob", None)
        if not blob:
            continue
        img_counter[0] += 1
        enc = _encode_real_image(blob, f"word_img_{img_counter[0]}", 1, "DOCX_EMBEDDED_IMAGE")
        if enc:
            images.append(enc)
    return images


def _convert_doc_to_docx_bytes(doc_bytes: bytes, filename: str) -> bytes:
    soffice = shutil.which("soffice") or shutil.which("libreoffice")
    if not soffice:
        raise ValueError(
            f"Legacy binary .doc file '{filename}' requires LibreOffice for conversion on this server. "
            "Please save/export the file as .docx or .pdf and upload again."
        )
    with tempfile.TemporaryDirectory() as tmpdir:
        in_path = os.path.join(tmpdir, "input.doc")
        with open(in_path, "wb") as fh:
            fh.write(doc_bytes)
        subprocess.run(
            [soffice, "--headless", "--convert-to", "docx", "--outdir", tmpdir, in_path],
            check=True,
            timeout=45,
        )
        out_path = os.path.join(tmpdir, "input.docx")
        if not os.path.exists(out_path):
            raise ValueError(f"Failed to convert legacy .doc file '{filename}' to .docx.")
        with open(out_path, "rb") as fh:
            return fh.read()


def extract_questions_from_docx(filename: str, data: bytes) -> Dict[str, Any]:
    if not data:
        raise ValueError(f"Uploaded Word file '{filename}' is empty.")
    if filename.lower().endswith(".doc") and not filename.lower().endswith(".docx"):
        data = _convert_doc_to_docx_bytes(data, filename)

    try:
        document = docx.Document(io.BytesIO(data))
    except Exception as exc:
        raise ValueError(f"Unable to parse Word document '{filename}': {exc}") from exc

    rels = document.part.rels
    img_counter = [0]

    entries: List[Tuple[str, List[Dict[str, Any]]]] = []
    for item in _iter_docx_block_items(document):
        if isinstance(item, Paragraph):
            txt = extract_docx_paragraph_with_math(item._p)
            imgs = _extract_images_from_xml_element(item._p, rels, img_counter)
            if txt or imgs:
                entries.append((txt, imgs))
        elif isinstance(item, Table):
            for row in item.rows:
                cell_texts = []
                row_imgs: List[Dict[str, Any]] = []
                for cell in row.cells:
                    ct_parts = [extract_docx_paragraph_with_math(p._p) for p in cell.paragraphs]
                    ct = " ".join(s for s in ct_parts if s).strip()
                    if ct and (not cell_texts or cell_texts[-1] != ct):
                        cell_texts.append(ct)
                    row_imgs.extend(_extract_images_from_xml_element(cell._tc, rels, img_counter))
                line = " | ".join(cell_texts).strip()
                if line or row_imgs:
                    entries.append((line, row_imgs))

    if not entries:
        raise ValueError(f"Word document '{filename}' contains no readable text or questions.")

    # Peel trailing Answer Key section cleanly using PageLine representation
    all_lines: List[PageLine] = []
    images_by_line_idx: Dict[int, List[Dict[str, Any]]] = {}
    for idx, (txt, imgs) in enumerate(entries):
        all_lines.append(PageLine(page_num=1, text=txt, bbox=(0, float(idx * 14), 500, float(idx * 14 + 12))))
        if imgs:
            images_by_line_idx[idx] = imgs

    content_lines, answer_map = _parse_answer_key_section(all_lines)

    raw_questions: List[RawQuestion] = []
    current_q: Optional[RawQuestion] = None
    last_num: Optional[int] = None

    for idx, ln in enumerate(content_lines):
        txt = ln.text.strip()
        imgs = images_by_line_idx.get(idx, [])
        q_hit = _is_question_start(txt, last_num) if txt else None
        if q_hit is not None:
            q_label, q_num, rest = q_hit
            current_q = RawQuestion(source_number=q_label, source_num_int=q_num, pages=[1])
            if rest:
                current_q.lines.append(PageLine(page_num=1, text=rest, bbox=ln.bbox))
            if imgs:
                current_q.images.extend(imgs)
            raw_questions.append(current_q)
            last_num = q_num
        elif current_q is not None:
            if txt:
                current_q.lines.append(ln)
            if imgs:
                current_q.images.extend(imgs)

    if not raw_questions:
        raise ValueError(
            "No numbered questions could be detected in this Word document. Ensure questions are numbered (e.g., 1., Q.1, Question 1)."
        )

    structured = [_finalize_question(rq, answer_map) for rq in raw_questions]
    return {
        "filename": filename,
        "pageCount": max(1, len(document.paragraphs) // 25 + 1),
        "ocrUsed": False,
        "totalDetected": len(structured),
        "answerKeyDetected": bool(answer_map),
        "questions": structured,
        "unassignedImages": [],
        "warnings": [],
    }


def _match_excel_col(headers: List[str], patterns: Tuple[str, ...]) -> Optional[int]:
    for idx, h in enumerate(headers):
        norm = re.sub(r"[^a-z0-9]+", " ", h.lower()).strip()
        for pat in patterns:
            if norm == pat or re.fullmatch(pat, norm):
                return idx
    for idx, h in enumerate(headers):
        norm = re.sub(r"[^a-z0-9]+", " ", h.lower()).strip()
        for pat in patterns:
            if pat in norm and len(pat) >= 4:
                return idx
    return None


def _parse_excel_rows_to_questions(
    rows: List[List[Any]],
    images_by_row: Dict[int, List[Dict[str, Any]]],
    filename: str,
) -> Dict[str, Any]:
    if not rows:
        raise ValueError(f"Excel file '{filename}' is empty.")

    # Locate the header row within the first 10 non-empty rows
    header_idx: Optional[int] = None
    headers: List[str] = []
    for r_idx, row in enumerate(rows[:10]):
        vals = [str(c).strip() if c is not None else "" for c in row]
        joined = " ".join(vals).lower()
        if any(k in joined for k in ("question", "prompt", "q.no", "q no", "qno")):
            header_idx = r_idx
            headers = vals
            break

    col_qno = None
    col_qtext = None
    col_opts: List[Tuple[str, int]] = []
    col_ans = None
    col_marks = None
    col_type = None
    start_row = 0

    if header_idx is not None:
        start_row = header_idx + 1
        col_qno = _match_excel_col(headers, (r"q\s*no", "qno", "question number", "question no", "s no", "sno", "sr no", "no", "number", "id"))
        col_qtext = _match_excel_col(headers, ("question text", "question", "prompt", "problem", "stem", "statement"))
        for lbl, pats in [
            ("A", ("option a", "choice a", "opt a", "a")),
            ("B", ("option b", "choice b", "opt b", "b")),
            ("C", ("option c", "choice c", "opt c", "c")),
            ("D", ("option d", "choice d", "opt d", "d")),
            ("E", ("option e", "choice e", "opt e", "e")),
        ]:
            ci = _match_excel_col(headers, pats)
            if ci is not None and ci != col_ans:
                col_opts.append((lbl, ci))
        col_ans = _match_excel_col(headers, ("correct answer", "correct option", "correct", "answer key", "answer", "ans", "key"))
        col_marks = _match_excel_col(headers, ("marks", "mark", "points", "score"))
        col_type = _match_excel_col(headers, ("question type", "q type", "type"))
        if col_qtext is None:
            # Fallback to widest text column
            col_qtext = 1 if len(headers) > 1 else 0
    else:
        # No header detected: assume [Q.No, Question, OptA, OptB, OptC, OptD, Answer, Marks]
        start_row = 0
        col_qno = 0
        col_qtext = 1 if len(rows[0]) > 1 else 0
        if len(rows[0]) >= 6:
            col_opts = [("A", 2), ("B", 3), ("C", 4), ("D", 5)]
        if len(rows[0]) >= 7:
            col_ans = 6
        if len(rows[0]) >= 8:
            col_marks = 7

    structured: List[Dict[str, Any]] = []
    answer_key_seen = False

    for r_idx in range(start_row, len(rows)):
        row = rows[r_idx]
        if not row or all(c is None or str(c).strip() == "" for c in row):
            continue

        def _cell(ci: Optional[int]) -> str:
            if ci is None or ci >= len(row) or row[ci] is None:
                return ""
            val = row[ci]
            if isinstance(val, float) and val.is_integer():
                return str(int(val))
            return str(val).strip()

        q_text = normalize_plain_or_excel_math(_cell(col_qtext))
        if not q_text:
            continue

        raw_qno = _cell(col_qno)
        qno_m = re.search(r"\d+", raw_qno)
        q_num_str = qno_m.group(0) if qno_m else str(len(structured) + 1)

        options: List[Dict[str, Any]] = []
        for lbl, ci in col_opts:
            opt_val = normalize_plain_or_excel_math(_cell(ci))
            if opt_val:
                options.append({"optionLabel": lbl, "optionText": opt_val, "isCorrect": False, "sortOrder": len(options)})

        ans_raw = _cell(col_ans)
        raw_type = _cell(col_type).upper()
        marks_raw = _cell(col_marks)
        marks = 1
        if marks_raw:
            mm = re.search(r"\d+", marks_raw)
            if mm:
                marks = max(1, min(100, int(mm.group(0))))

        correct_bool: Optional[bool] = None
        expected_answer: Optional[str] = None
        if raw_type in ("MCQ", "MULTIPLE_CHOICE"):
            q_type = "MCQ"
        elif raw_type in ("CHECKBOXES", "MULTIPLE_SELECT", "MSQ"):
            q_type = "CHECKBOXES"
        elif raw_type in ("TRUE_FALSE", "TRUE/FALSE", "TF"):
            q_type = "TRUE_FALSE"
        elif raw_type in ("PARAGRAPH", "LONG_ANSWER", "DESCRIPTIVE", "THEORY"):
            q_type = "PARAGRAPH"
        elif options:
            opt_low = {o["optionText"].lower() for o in options}
            q_type = "TRUE_FALSE" if (len(options) == 2 and opt_low == {"true", "false"}) else "MCQ"
        else:
            q_type = "SHORT_ANSWER"

        notes: List[str] = []
        if ans_raw:
            answer_key_seen = True
            norm_ans = re.sub(r"[\(\)\[\]\.]", "", ans_raw).strip().upper()
            if q_type == "TRUE_FALSE":
                if norm_ans in ("TRUE", "T"):
                    correct_bool = True
                elif norm_ans in ("FALSE", "F"):
                    correct_bool = False
            elif q_type in ("MCQ", "CHECKBOXES"):
                ans_labels = [tok.strip() for tok in re.split(r"[,/&]|\band\b", norm_ans) if tok.strip()]
                matched = False
                for o in options:
                    if o["optionLabel"].upper() in ans_labels or o["optionText"].strip().upper() == ans_raw.strip().upper():
                        o["isCorrect"] = True
                        matched = True
                if matched and sum(1 for o in options if o["isCorrect"]) > 1:
                    q_type = "CHECKBOXES"
                if not matched:
                    notes.append(f"Answer '{ans_raw}' could not be matched to an option — verify before approval.")
            else:
                expected_answer = ans_raw
        elif q_type in ("MCQ", "CHECKBOXES", "TRUE_FALSE"):
            notes.append("No answer key column value provided — mark correct answer(s) before approving.")

        row_imgs = images_by_row.get(r_idx, [])
        status = "NEEDS_REVIEW" if notes else "EXTRACTED"
        structured.append({
            "sourceQuestionNumber": q_num_str,
            "sourcePageNumbers": [r_idx + 1],
            "questionText": q_text,
            "detectedType": q_type,
            "questionType": q_type,
            "marks": marks,
            "marksDetected": bool(marks_raw),
            "options": options,
            "correctBooleanAnswer": correct_bool,
            "expectedAnswer": expected_answer,
            "extractedImages": row_imgs,
            "extractionConfidence": 0.96 if not notes else 0.85,
            "extractionStatus": status,
            "extractionNotes": " | ".join(notes) if notes else None,
            "ocrUsed": False,
        })

    if not structured:
        raise ValueError(f"No valid question rows found in Excel file '{filename}'.")

    return {
        "filename": filename,
        "pageCount": 1,
        "ocrUsed": False,
        "totalDetected": len(structured),
        "answerKeyDetected": answer_key_seen,
        "questions": structured,
        "unassignedImages": [],
        "warnings": [],
    }


def extract_questions_from_excel(filename: str, data: bytes) -> Dict[str, Any]:
    if not data:
        raise ValueError(f"Uploaded Excel file '{filename}' is empty.")
    lower = filename.lower()

    if lower.endswith(".xls") and not lower.endswith(".xlsx"):
        try:
            wb = xlrd.open_workbook(file_contents=data)
            sheet = wb.sheet_by_index(0)
            rows = [[sheet.cell_value(r, c) for c in range(sheet.ncols)] for r in range(sheet.nrows)]
            return _parse_excel_rows_to_questions(rows, {}, filename)
        except Exception as exc:
            raise ValueError(f"Unable to parse .xls file '{filename}': {exc}") from exc

    try:
        wb = openpyxl.load_workbook(io.BytesIO(data), data_only=True)
    except Exception as exc:
        raise ValueError(f"Unable to parse .xlsx file '{filename}': {exc}") from exc

    ws = wb.active
    rows = [list(r) for r in ws.iter_rows(values_only=True)]

    # Map embedded Excel images to their anchored 0-based row index
    images_by_row: Dict[int, List[Dict[str, Any]]] = {}
    for idx, img in enumerate(getattr(ws, "_images", []) or [], start=1):
        try:
            anchor = getattr(img, "anchor", None)
            row_0 = None
            if hasattr(anchor, "_from") and hasattr(anchor._from, "row"):
                row_0 = int(anchor._from.row)
            if row_0 is None:
                continue
            blob = img._data()
            enc = _encode_real_image(blob, f"xlsx_row{row_0 + 1}_img{idx}", row_0 + 1, "XLSX_EMBEDDED_IMAGE")
            if enc:
                images_by_row.setdefault(row_0, []).append(enc)
        except Exception:
            continue

    return _parse_excel_rows_to_questions(rows, images_by_row, filename)


def extract_questions_from_document(
    filename: str,
    data: bytes,
    ocr_fn: Callable[[np.ndarray], Tuple[List[Tuple[List[List[float]], str, float]], bool]],
    start_question: Optional[int] = None,
    end_question: Optional[int] = None,
    individual_numbers: Optional[str] = None,
) -> Dict[str, Any]:
    lower = (filename or "").lower()
    if lower.endswith(".pdf"):
        raw = extract_questions_from_pdf(filename, data, ocr_fn)
    elif lower.endswith(".docx") or lower.endswith(".doc"):
        raw = extract_questions_from_docx(filename, data)
    elif lower.endswith(".xlsx") or lower.endswith(".xls"):
        raw = extract_questions_from_excel(filename, data)
    else:
        raise ValueError(f"Unsupported file format for '{filename}'. Allowed formats: PDF (.pdf), Word (.docx, .doc), Excel (.xlsx, .xls).")

    all_questions = raw.get("questions", [])
    filtered, applied_filter, available_nums = apply_question_filter(
        all_questions, start_question, end_question, individual_numbers
    )
    return {
        **raw,
        "totalDetectedInSource": len(all_questions),
        "availableNumbers": available_nums,
        "appliedFilter": applied_filter,
        "totalDetected": len(filtered),
        "questions": filtered,
    }
