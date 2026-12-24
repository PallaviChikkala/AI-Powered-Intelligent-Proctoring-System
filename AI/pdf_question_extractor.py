"""Exact PDF Question & Embedded/Vector Diagram Extractor.

Primary purpose: Mode A (Extract Existing Questions from PDF).
STRICT RULES:
- Never rewrite, paraphrase, invent, or generate substitute questions.
- Never generate AI diagrams or placeholder images.
- Extract real embedded images or exact PDF vector/figure region crops only.
- Flag low-confidence extractions or ambiguous image associations for officer review.
- Support both text-based PDFs (PyMuPDF dict + drawings) and scanned PDFs (RapidOCR).
"""

from __future__ import annotations

import base64
import io
import math
import re
from dataclasses import dataclass, field
from typing import Any, Callable, Dict, List, Optional, Sequence, Tuple

import cv2
import pymupdf as fitz  # PyMuPDF
import numpy as np
from PIL import Image


# Matches numbered question starts like:
# "1.", "1)", "(1)", "Q1.", "Q.1", "Q 1:", "Question 1.", "Question 1:"
_Q_START_RE = re.compile(
    r"^\s*(?:(?:Q(?:uestion)?\.?\s*)?(\d{1,3})\s*[\.\)\:]|\(\s*(\d{1,3})\s*\)|(?:Q(?:uestion)?\.?\s*)(\d{1,3})\s+)(.*)$",
    re.IGNORECASE,
)
# Matches explicit answer option starts like: "A.", "A)", "(A)", "(a)", "a."
_OPT_START_RE = re.compile(r"^\s*(?:\(([A-Ea-e])\)|([A-Ea-e])[\.\)])\s+(.*)$")
# Matches multiple options laid out on a single horizontal line: "A. foo   B. bar   C. baz   D. qux"
_INLINE_OPT_SPLIT_RE = re.compile(r"(?:(?<=^)|(?<=\s{2})|(?<=\t))(?:\(([A-Ea-e])\)|([A-Ea-e])[\.\)])\s+")
# Matches explicit answer key markers like "Answer: B", "Ans: (c)", "Correct Answer: A, C"
_ANSWER_KEY_RE = re.compile(
    r"^\s*(?:correct\s+)?ans(?:wer)?\s*[:\-]\s*(.+?)\s*$",
    re.IGNORECASE,
)
# Matches explicit marks hints in source question, e.g. "(2 marks)", "[5 Marks]", "[2M]"
_MARKS_HINT_RE = re.compile(r"[\(\[]\s*(\d{1,3})\s*(?:marks?|pts?|points?|m)\s*[\)\]]", re.IGNORECASE)
# Page header/footer noise patterns
_PAGE_NOISE_RE = re.compile(
    r"^\s*(?:page\s+\d+(?:\s+of\s+\d+)?|\d+\s*/\s*\d+|-\s*\d+\s*-)\s*$",
    re.IGNORECASE,
)
# Roman/decimal sub-question prefix like "1.1", "1.2.3", "2026." (avoid misclassifying as new top-level question)
_SUBSECTION_RE = re.compile(r"^\s*\d+\.\d+")
# Looks like a figure/diagram reference inside question text
_FIGURE_REF_RE = re.compile(
    r"\b(?:fig(?:ure)?\.?\s*\d*|diagram|circuit|graph|shown\s+(?:below|above|in\s+the)|following\s+(?:figure|diagram|circuit|graph|table|image|plot)|sketch|schematic|free[- ]body|flowchart|waveform)\b",
    re.IGNORECASE,
)
# Section headers to skip when detecting questions
_SECTION_HEADER_RE = re.compile(
    r"^\s*(?:section|part|unit|instructions?|general\s+instructions?|answer\s+key|marking\s+scheme|time\s*[:\-]|max(?:imum)?\s*marks?\s*[:\-])\b",
    re.IGNORECASE,
)
# Standalone answer-key table line like "1. B", "2) C", "10 - A,D"
_KEY_TABLE_LINE_RE = re.compile(r"^\s*(?:Q\.?\s*)?(\d{1,3})\s*[\.\)\:\-]\s*([A-E](?:\s*,\s*[A-E])*|True|False)\s*$", re.IGNORECASE)

RENDER_DPI = 200


@dataclass
class PageLine:
    page_num: int  # 1-based
    text: str
    bbox: Tuple[float, float, float, float]  # PDF points (x0, y0, x1, y1)
    ocr: bool = False
    ocr_conf: float = 1.0


@dataclass
class VisualRegion:
    page_num: int
    bbox: Tuple[float, float, float, float]  # PDF points
    source_kind: str  # "EMBEDDED_IMAGE" | "VECTOR_REGION" | "SCANNED_REGION"
    xref: Optional[int] = None


@dataclass
class RawQuestion:
    source_number: str
    source_num_int: int
    pages: List[int] = field(default_factory=list)
    lines: List[PageLine] = field(default_factory=list)
    images: List[Dict[str, Any]] = field(default_factory=list)
    needs_image_review: bool = False
    notes: List[str] = field(default_factory=list)
    ocr_used: bool = False
    ocr_confs: List[float] = field(default_factory=list)


def _normalize_bbox(b: Sequence[float]) -> Tuple[float, float, float, float]:
    return (float(b[0]), float(b[1]), float(b[2]), float(b[3]))


def _rect_area(r: Tuple[float, float, float, float]) -> float:
    return max(0.0, r[2] - r[0]) * max(0.0, r[3] - r[1])


def _rects_overlap(
    a: Tuple[float, float, float, float],
    b: Tuple[float, float, float, float],
    pad: float = 0.0,
) -> bool:
    return not (
        a[2] + pad < b[0]
        or a[0] - pad > b[2]
        or a[3] + pad < b[1]
        or a[1] - pad > b[3]
    )


def _union_rect(a: Tuple[float, float, float, float], b: Tuple[float, float, float, float]) -> Tuple[float, float, float, float]:
    return (min(a[0], b[0]), min(a[1], b[1]), max(a[2], b[2]), max(a[3], b[3]))


def _extract_text_lines_from_page(page: fitz.Page, page_num: int) -> List[PageLine]:
    data = page.get_text("dict", sort=True)
    lines: List[PageLine] = []
    for block in data.get("blocks", []):
        if block.get("type") != 0:
            continue
        for ln in block.get("lines", []):
            spans = ln.get("spans", [])
            if not spans:
                continue
            txt = "".join(s.get("text", "") for s in spans).replace("\xa0", " ").strip()
            if not txt:
                continue
            if _PAGE_NOISE_RE.match(txt):
                continue
            bbox = _normalize_bbox(ln.get("bbox", block.get("bbox", (0, 0, 0, 0))))
            lines.append(PageLine(page_num=page_num, text=txt, bbox=bbox, ocr=False, ocr_conf=1.0))
    # Sort top-to-bottom, left-to-right (rounded Y to keep inline spans grouped cleanly)
    lines.sort(key=lambda l: (round(l.bbox[1] / 3.0), l.bbox[0]))
    # Merge lines sitting on nearly identical Y baseline if separated clearly
    merged: List[PageLine] = []
    for ln in lines:
        if (
            merged
            and abs(ln.bbox[1] - merged[-1].bbox[1]) <= 3.5
            and ln.bbox[0] > merged[-1].bbox[2] - 2.0
        ):
            gap = ln.bbox[0] - merged[-1].bbox[2]
            sep = "   " if gap >= 18 else " "
            prev = merged[-1]
            merged[-1] = PageLine(
                page_num=page_num,
                text=(prev.text + sep + ln.text).strip(),
                bbox=_union_rect(prev.bbox, ln.bbox),
                ocr=False,
                ocr_conf=1.0,
            )
        else:
            merged.append(ln)
    return merged


def _ocr_scanned_page(
    page: fitz.Page,
    page_num: int,
    ocr_fn: Callable[[np.ndarray], Tuple[List[Tuple[List[List[float]], str, float]], bool]],
) -> Tuple[List[PageLine], List[Tuple[float, float, float, float]], np.ndarray]:
    scale = RENDER_DPI / 72.0
    pix = page.get_pixmap(dpi=RENDER_DPI, alpha=False)
    img_np = np.frombuffer(pix.samples, dtype=np.uint8).reshape(pix.height, pix.width, pix.n)
    if pix.n == 3:
        img_bgr = cv2.cvtColor(img_np, cv2.COLOR_RGB2BGR)
    else:
        img_bgr = img_np.copy()

    raw_items, _ok = ocr_fn(img_bgr)
    lines: List[PageLine] = []
    text_boxes_pdf: List[Tuple[float, float, float, float]] = []
    for pts, txt, conf in raw_items:
        clean = (txt or "").strip()
        if not clean or _PAGE_NOISE_RE.match(clean):
            continue
        xs = [float(p[0]) / scale for p in pts]
        ys = [float(p[1]) / scale for p in pts]
        bbox = (min(xs), min(ys), max(xs), max(ys))
        lines.append(PageLine(page_num=page_num, text=clean, bbox=bbox, ocr=True, ocr_conf=float(conf)))
        text_boxes_pdf.append(bbox)

    lines.sort(key=lambda l: (round(l.bbox[1] / 5.0), l.bbox[0]))
    # Merge OCR segments on the same baseline
    merged: List[PageLine] = []
    for ln in lines:
        if merged and abs(ln.bbox[1] - merged[-1].bbox[1]) <= 6.0 and ln.bbox[0] > merged[-1].bbox[2] - 4.0:
            prev = merged[-1]
            merged[-1] = PageLine(
                page_num=page_num,
                text=(prev.text + " " + ln.text).strip(),
                bbox=_union_rect(prev.bbox, ln.bbox),
                ocr=True,
                ocr_conf=min(prev.ocr_conf, ln.ocr_conf),
            )
        else:
            merged.append(ln)
    return merged, text_boxes_pdf, img_bgr


def _detect_scanned_visual_regions(
    img_bgr: np.ndarray,
    text_boxes_pdf: List[Tuple[float, float, float, float]],
    page_rect: fitz.Rect,
    page_num: int,
) -> List[VisualRegion]:
    """Detect real diagrams/figures on a scanned page by masking OCR text lines and finding dense graphic blobs."""
    scale = RENDER_DPI / 72.0
    h, w = img_bgr.shape[:2]
    gray = cv2.cvtColor(img_bgr, cv2.COLOR_BGR2GRAY)
    # Adaptive threshold captures ink/diagrams cleanly even on uneven scans
    binary = cv2.adaptiveThreshold(
        gray, 255, cv2.ADAPTIVE_THRESH_GAUSSIAN_C, cv2.THRESH_BINARY_INV, 25, 12
    )
    # Mask out OCR text boxes
    for b in text_boxes_pdf:
        x0 = max(0, int(b[0] * scale) - 4)
        y0 = max(0, int(b[1] * scale) - 3)
        x1 = min(w, int(b[2] * scale) + 4)
        y1 = min(h, int(b[3] * scale) + 3)
        cv2.rectangle(binary, (x0, y0), (x1, y1), 0, thickness=-1)

    kernel = cv2.getStructuringElement(cv2.MORPH_RECT, (17, 17))
    dilated = cv2.dilate(binary, kernel, iterations=2)
    contours, _ = cv2.findContours(dilated, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    regions: List[VisualRegion] = []
    page_area = float(page_rect.width * page_rect.height)
    for cnt in contours:
        x, y, cw, ch = cv2.boundingRect(cnt)
        pdf_box = (x / scale, y / scale, (x + cw) / scale, (y + ch) / scale)
        area = _rect_area(pdf_box)
        pw = pdf_box[2] - pdf_box[0]
        ph = pdf_box[3] - pdf_box[1]
        if pw < 42 or ph < 32:
            continue
        if area > page_area * 0.65:
            continue
        # Ensure region has meaningful ink density (ignore scan edge shadows)
        roi = binary[y : y + ch, x : x + cw]
        ink_ratio = float(np.mean(roi > 0)) if roi.size else 0.0
        if ink_ratio < 0.015 or ink_ratio > 0.85:
            continue
        regions.append(VisualRegion(page_num=page_num, bbox=pdf_box, source_kind="SCANNED_REGION"))
    return regions


def _detect_native_visual_regions(
    page: fitz.Page,
    page_num: int,
    text_lines: List[PageLine],
) -> List[VisualRegion]:
    """Detect real embedded raster images AND clustered vector drawings (circuits, graphs, figures)."""
    page_rect = page.rect
    page_area = float(page_rect.width * page_rect.height)
    candidates: List[VisualRegion] = []

    # 1. Embedded raster images
    seen_rects: List[Tuple[float, float, float, float]] = []
    for img_info in page.get_images(full=True):
        xref = img_info[0]
        try:
            rects = page.get_image_rects(xref)
        except Exception:
            rects = []
        for r in rects:
            bbox = (float(r.x0), float(r.y0), float(r.x1), float(r.y1))
            rw = bbox[2] - bbox[0]
            rh = bbox[3] - bbox[1]
            # Skip tiny bullets/icons and full-page scanned background images
            if rw < 32 or rh < 24:
                continue
            if _rect_area(bbox) > page_area * 0.82:
                continue
            if any(_rects_overlap(bbox, sr, pad=-2.0) and abs(_rect_area(bbox) - _rect_area(sr)) < 50 for sr in seen_rects):
                continue
            seen_rects.append(bbox)
            candidates.append(VisualRegion(page_num=page_num, bbox=bbox, source_kind="EMBEDDED_IMAGE", xref=xref))

    # 2. Vector drawings (circuits, graphs, plots, geometry diagrams, flowcharts)
    drawings = page.get_drawings() or []
    draw_boxes: List[Tuple[float, float, float, float]] = []
    for d in drawings:
        r = d.get("rect")
        if r is None:
            continue
        bbox = (float(r.x0), float(r.y0), float(r.x1), float(r.y1))
        dw = bbox[2] - bbox[0]
        dh = bbox[3] - bbox[1]
        # Skip full-page decorative borders and tiny dots
        if dw > page_rect.width * 0.90 and dh > page_rect.height * 0.85:
            continue
        if dw < 2.0 and dh < 2.0:
            continue
        # Skip pure horizontal page separator rules that span almost the whole width with negligible height
        if dw > page_rect.width * 0.72 and dh <= 2.5:
            continue
        # Skip thin full-width header/footer background bars that contain no height
        if dw > page_rect.width * 0.85 and dh < 12.0:
            continue
        # Skip light-filled text-box background rectangles (single filled box covering wide text)
        if d.get("fill") is not None and d.get("color") is None and dw > 180 and dh < 60:
            continue
        draw_boxes.append(bbox)

    # Cluster nearby vector primitives into cohesive diagram regions
    clusters: List[Tuple[float, float, float, float]] = []
    cluster_counts: List[int] = []
    for db in draw_boxes:
        merged_idx: Optional[int] = None
        for idx, cl in enumerate(clusters):
            if _rects_overlap(cl, db, pad=18.0):
                if merged_idx is None:
                    clusters[idx] = _union_rect(cl, db)
                    cluster_counts[idx] += 1
                    merged_idx = idx
                else:
                    clusters[merged_idx] = _union_rect(clusters[merged_idx], clusters[idx])
                    cluster_counts[merged_idx] += cluster_counts[idx]
                    clusters[idx] = (0, 0, -1, -1)
                    cluster_counts[idx] = 0
        if merged_idx is None:
            clusters.append(db)
            cluster_counts.append(1)

    # Second pass: merge any clusters that now overlap after growth
    active = [(c, cnt) for c, cnt in zip(clusters, cluster_counts) if c[2] > c[0] and c[3] > c[1]]
    changed = True
    while changed:
        changed = False
        next_active: List[Tuple[Tuple[float, float, float, float], int]] = []
        for cl, cnt in active:
            hit = False
            for i, (ncl, ncnt) in enumerate(next_active):
                if _rects_overlap(cl, ncl, pad=14.0):
                    next_active[i] = (_union_rect(cl, ncl), cnt + ncnt)
                    hit = True
                    changed = True
                    break
            if not hit:
                next_active.append((cl, cnt))
        active = next_active

    for bbox, prim_count in active:
        rw = bbox[2] - bbox[0]
        rh = bbox[3] - bbox[1]
        if rw < 38 or rh < 28:
            continue
        # Require at least 3 vector primitives (or a substantial single graphic path) to ignore simple underlines/boxes
        if prim_count < 3 and not (rw >= 80 and rh >= 55):
            continue
        if _rect_area(bbox) > page_area * 0.72:
            continue
        # Skip plain rectangular border around a single question text block with very few strokes
        if prim_count <= 2 and any(_rects_overlap(bbox, tl.bbox, pad=-1.0) for tl in text_lines):
            continue
        # Don't duplicate an already-detected embedded raster image at the exact same location
        if any(_rects_overlap(bbox, vr.bbox, pad=-4.0) for vr in candidates):
            continue
        candidates.append(VisualRegion(page_num=page_num, bbox=bbox, source_kind="VECTOR_REGION"))

    candidates.sort(key=lambda v: (v.bbox[1], v.bbox[0]))
    return candidates


def _crop_region_to_png(page: fitz.Page, bbox: Tuple[float, float, float, float], pad: float = 8.0) -> Optional[Tuple[bytes, int, int]]:
    pr = page.rect
    clip = fitz.Rect(
        max(pr.x0, bbox[0] - pad),
        max(pr.y0, bbox[1] - pad),
        min(pr.x1, bbox[2] + pad),
        min(pr.y1, bbox[3] + pad),
    )
    if clip.width < 16 or clip.height < 16:
        return None
    pix = page.get_pixmap(dpi=RENDER_DPI, clip=clip, alpha=False)
    png_bytes = pix.tobytes("png")
    # Sanity check: ignore completely blank/white crops
    im = Image.open(io.BytesIO(png_bytes)).convert("L")
    arr = np.asarray(im)
    if arr.size == 0 or float(np.std(arr)) < 3.0:
        return None
    return png_bytes, int(pix.width), int(pix.height)


def _extract_embedded_or_crop(page: fitz.Page, vr: VisualRegion, doc: fitz.Document) -> Optional[Dict[str, Any]]:
    # For vector or scanned regions, always crop the exact PDF page region to preserve all labels/arrows/axes
    if vr.source_kind in ("VECTOR_REGION", "SCANNED_REGION"):
        cropped = _crop_region_to_png(page, vr.bbox, pad=10.0)
        if not cropped:
            return None
        png_bytes, w, h = cropped
        return {
            "base64": base64.b64encode(png_bytes).decode("ascii"),
            "mimeType": "image/png",
            "filename": f"pdf_p{vr.page_num}_{vr.source_kind.lower()}.png",
            "pageNumber": vr.page_num,
            "width": w,
            "height": h,
            "bbox": [round(x, 1) for x in vr.bbox],
            "sourceKind": vr.source_kind,
        }

    # For embedded images: prefer high-res region crop if vector annotations/labels sit nearby,
    # otherwise extract the raw embedded image bytes natively to preserve full original quality.
    cropped = _crop_region_to_png(page, vr.bbox, pad=10.0)
    if vr.xref:
        try:
            raw = doc.extract_image(vr.xref)
            if raw and raw.get("image"):
                ext = (raw.get("ext") or "png").lower()
                mime = "image/jpeg" if ext in ("jpg", "jpeg") else f"image/{ext}"
                img_bytes = raw["image"]
                w = int(raw.get("width") or 0)
                h = int(raw.get("height") or 0)
                # Keep native bytes only when they are valid web-safe formats and adequate resolution
                if ext in ("png", "jpg", "jpeg", "webp") and w >= 40 and h >= 30:
                    return {
                        "base64": base64.b64encode(img_bytes).decode("ascii"),
                        "mimeType": mime,
                        "filename": f"pdf_p{vr.page_num}_img{vr.xref}.{'jpg' if ext == 'jpeg' else ext}",
                        "pageNumber": vr.page_num,
                        "width": w,
                        "height": h,
                        "bbox": [round(x, 1) for x in vr.bbox],
                        "sourceKind": "EMBEDDED_IMAGE",
                    }
        except Exception:
            pass

    if cropped:
        png_bytes, w, h = cropped
        return {
            "base64": base64.b64encode(png_bytes).decode("ascii"),
            "mimeType": "image/png",
            "filename": f"pdf_p{vr.page_num}_img.png",
            "pageNumber": vr.page_num,
            "width": w,
            "height": h,
            "bbox": [round(x, 1) for x in vr.bbox],
            "sourceKind": "EMBEDDED_IMAGE",
        }
    return None


def _is_question_start(line_text: str, last_num: Optional[int]) -> Optional[Tuple[str, int, str]]:
    """Return (label, num_int, remainder) if line starts a top-level numbered question."""
    stripped = line_text.strip()
    if not stripped or len(stripped) < 3:
        return None
    if _SECTION_HEADER_RE.match(stripped):
        return None
    if _SUBSECTION_RE.match(stripped):
        return None
    if _KEY_TABLE_LINE_RE.match(stripped):
        return None

    m = _Q_START_RE.match(stripped)
    if not m:
        return None
    raw_num = m.group(1) or m.group(2) or m.group(3)
    rest = (m.group(4) or "").strip()
    if not raw_num:
        return None
    num = int(raw_num)
    if num <= 0 or num > 300:
        return None
    # Explicit Q/Question prefix is almost always a question start
    has_q_prefix = bool(re.match(r"^\s*Q(?:uestion)?\.?\s*\d", stripped, re.IGNORECASE))
    if not has_q_prefix:
        # Reject lines that look like plain numbers/years/measurements/short fragments
        if not rest or len(rest) < 4:
            return None
        if re.match(r"^(?:V|A|Ω|ohm|W|Hz|m|cm|mm|kg|s|ms|kV|mA|uF|µF|nF|mH|%|\$)\b", rest):
            return None
        # Keep numbering monotonic (allow small jumps or reset at 1 for a new section only if text looks like a question)
        if last_num is not None:
            if num <= last_num and not (num == 1 and "?" in rest):
                return None
            if num > last_num + 5 and not ("?" in rest or re.search(r"\b(?:what|which|find|calculate|determine|explain|state|derive|define|select|evaluate|solve)\b", rest, re.IGNORECASE)):
                return None
    return raw_num, num, rest


def _parse_answer_key_section(all_lines: List[PageLine]) -> Tuple[List[PageLine], Dict[str, str]]:
    """Detect and peel off a trailing Answer Key page/section if present."""
    key_start_idx: Optional[int] = None
    for i, ln in enumerate(all_lines):
        if re.match(r"^\s*(?:answer\s+key|answers?|solution\s+key)\s*[:\-]?\s*$", ln.text, re.IGNORECASE):
            # Only treat as trailing answer key if in the last 35% of document lines
            if i >= int(len(all_lines) * 0.6):
                key_start_idx = i
                break
    if key_start_idx is None:
        return all_lines, {}

    answer_map: Dict[str, str] = {}
    for ln in all_lines[key_start_idx + 1 :]:
        m = _KEY_TABLE_LINE_RE.match(ln.text)
        if m:
            answer_map[m.group(1)] = m.group(2).strip().upper()
    if answer_map:
        return all_lines[:key_start_idx], answer_map
    return all_lines, {}


def _split_inline_options(text: str) -> List[Tuple[str, str]]:
    """Split 'A. one   B. two   C. three   D. four' into [('A','one'), ...]."""
    matches = list(_INLINE_OPT_SPLIT_RE.finditer(text))
    if len(matches) < 2:
        return []
    out: List[Tuple[str, str]] = []
    for i, m in enumerate(matches):
        label = (m.group(1) or m.group(2)).upper()
        start = m.end()
        end = matches[i + 1].start() if i + 1 < len(matches) else len(text)
        val = text[start:end].strip()
        if val:
            out.append((label, val))
    return out


def _finalize_question(rq: RawQuestion, answer_map: Dict[str, str]) -> Dict[str, Any]:
    """Convert raw grouped lines into a structured verbatim question record without rewriting."""
    body_lines: List[str] = []
    options: List[Dict[str, Any]] = []
    current_opt: Optional[Dict[str, Any]] = None
    explicit_answer: Optional[str] = answer_map.get(rq.source_number)
    marks = 1
    marks_found = False

    for ln in rq.lines:
        txt = ln.text.strip()
        if not txt:
            continue

        # Check explicit inline answer marker
        ans_m = _ANSWER_KEY_RE.match(txt)
        if ans_m:
            explicit_answer = ans_m.group(1).strip()
            continue

        # Check inline multiple options on a single line
        inline_opts = _split_inline_options(txt)
        if inline_opts:
            first_match = _INLINE_OPT_SPLIT_RE.search(txt)
            if first_match and first_match.start() > 0:
                prefix = txt[: first_match.start()].strip()
                if prefix and current_opt is None:
                    body_lines.append(prefix)
            for lbl, val in inline_opts:
                options.append({"optionLabel": lbl, "optionText": val, "isCorrect": False, "sortOrder": len(options)})
            current_opt = options[-1] if options else None
            continue

        # Check single option line
        opt_m = _OPT_START_RE.match(txt)
        if opt_m:
            lbl = (opt_m.group(1) or opt_m.group(2)).upper()
            val = opt_m.group(3).strip()
            # Avoid treating "(a)" as option before question stem if no body text yet
            if body_lines or len(options) > 0:
                opt_item = {"optionLabel": lbl, "optionText": val, "isCorrect": False, "sortOrder": len(options)}
                options.append(opt_item)
                current_opt = opt_item
                continue

        if current_opt is not None:
            current_opt["optionText"] = (current_opt["optionText"] + " " + txt).strip()
        else:
            body_lines.append(txt)

    question_text = "\n".join(body_lines).strip()

    # Extract explicit marks hint if present (without erasing original wording)
    mm = _MARKS_HINT_RE.search(question_text)
    if mm:
        try:
            parsed = int(mm.group(1))
            if 1 <= parsed <= 100:
                marks = parsed
                marks_found = True
        except ValueError:
            pass

    # Determine question type strictly from extracted structure
    detected_type = "SHORT_ANSWER"
    correct_bool: Optional[bool] = None
    expected_answer: Optional[str] = None

    if len(options) >= 2:
        opt_texts_lower = {o["optionText"].strip().lower() for o in options}
        if len(options) == 2 and opt_texts_lower == {"true", "false"}:
            detected_type = "TRUE_FALSE"
        elif re.search(r"\b(?:select\s+all|choose\s+all|more\s+than\s+one|all\s+that\s+apply|multiple\s+correct)\b", question_text, re.IGNORECASE):
            detected_type = "CHECKBOXES"
        else:
            detected_type = "MCQ"
    elif re.search(r"\btrue\s*(?:/|or)\s*false\b|\bstate\s+whether\s+.*true\b", question_text, re.IGNORECASE):
        detected_type = "TRUE_FALSE"
    elif re.search(r"\b(?:explain|derive|prove|discuss|describe|compare|justify|write\s+a\s+(?:short|detailed)\s+note|essay)\b", question_text, re.IGNORECASE) or len(question_text) > 260:
        detected_type = "PARAGRAPH"
    elif re.search(r"\b(?:calculate|compute|find\s+the\s+value|determine\s+the|evaluate|solve)\b", question_text, re.IGNORECASE):
        detected_type = "NUMERICAL"

    # Map explicit answer key only when actually present in the PDF
    if explicit_answer:
        norm_ans = re.sub(r"[\(\)\[\]\.]", "", explicit_answer).strip().upper()
        if detected_type == "TRUE_FALSE":
            if norm_ans in ("TRUE", "T"):
                correct_bool = True
            elif norm_ans in ("FALSE", "F"):
                correct_bool = False
        elif detected_type in ("MCQ", "CHECKBOXES"):
            ans_labels = [tok.strip() for tok in re.split(r"[,/&]|\band\b", norm_ans) if tok.strip()]
            matched = False
            for o in options:
                if o["optionLabel"].upper() in ans_labels:
                    o["isCorrect"] = True
                    matched = True
            if matched and sum(1 for o in options if o["isCorrect"]) > 1:
                detected_type = "CHECKBOXES"
        else:
            expected_answer = explicit_answer

    # Backend questionType enum mapping
    question_type = "SHORT_ANSWER" if detected_type == "NUMERICAL" else detected_type

    # Confidence & review status (honest — never silently hide issues)
    conf = 0.94
    notes = list(rq.notes)
    if rq.ocr_used:
        avg_ocr = sum(rq.ocr_confs) / len(rq.ocr_confs) if rq.ocr_confs else 0.70
        conf = min(conf, max(0.35, min(0.86, avg_ocr)))
        notes.append(f"Extracted via OCR (avg confidence {round(avg_ocr * 100)}%). Verify wording and symbols.")
    if len(question_text) < 12:
        conf = min(conf, 0.50)
        notes.append("Very short extracted question text — verify boundaries against source PDF.")
    if rq.needs_image_review:
        conf = min(conf, 0.65)
    if _FIGURE_REF_RE.search(question_text) and not rq.images:
        conf = min(conf, 0.62)
        notes.append("Question references a figure/diagram/circuit/graph, but no visual was extracted automatically. Verify source PDF page and attach manually if needed.")
    if question_type in ("MCQ", "CHECKBOXES"):
        if len(options) < 2:
            conf = min(conf, 0.55)
            notes.append("Fewer than 2 options detected — verify options in source PDF.")
        if not any(o["isCorrect"] for o in options):
            notes.append("No answer key found in PDF — please mark the correct answer(s) before approving.")
    elif question_type == "TRUE_FALSE" and correct_bool is None:
        notes.append("No answer key found in PDF — please mark True or False before approving.")

    status = "LOW_CONFIDENCE" if conf < 0.72 or rq.needs_image_review else ("NEEDS_REVIEW" if notes and any("verify" in n.lower() for n in notes) else "EXTRACTED")
    # Also ensure option labels are sorted cleanly
    sorted_pages = sorted(set(rq.pages))

    return {
        "sourceQuestionNumber": rq.source_number,
        "sourcePageNumbers": sorted_pages,
        "questionText": question_text,
        "detectedType": detected_type,
        "questionType": question_type,
        "marks": marks,
        "marksDetected": marks_found,
        "options": options,
        "correctBooleanAnswer": correct_bool,
        "expectedAnswer": expected_answer,
        "extractedImages": rq.images,
        "extractionConfidence": round(conf, 2),
        "extractionStatus": status,
        "extractionNotes": " | ".join(dict.fromkeys(notes)) if notes else None,
        "ocrUsed": rq.ocr_used,
    }


def extract_questions_from_pdf(
    filename: str,
    pdf_bytes: bytes,
    ocr_fn: Callable[[np.ndarray], Tuple[List[Tuple[List[List[float]], str, float]], bool]],
) -> Dict[str, Any]:
    if not pdf_bytes:
        raise ValueError(f"Uploaded PDF '{filename}' is empty.")

    try:
        doc = fitz.open(stream=pdf_bytes, filetype="pdf")
    except Exception as exc:
        raise ValueError(f"Unable to open PDF '{filename}': {exc}") from exc

    page_count = len(doc)
    if page_count == 0:
        raise ValueError(f"PDF '{filename}' contains no pages.")

    all_lines: List[PageLine] = []
    visuals_by_page: Dict[int, List[VisualRegion]] = {}
    any_ocr_used = False
    warnings: List[str] = []

    for idx in range(page_count):
        page_num = idx + 1
        page = doc[idx]
        text_lines = _extract_text_lines_from_page(page, page_num)
        plain_chars = sum(len(l.text) for l in text_lines)
        if plain_chars >= 25:
            all_lines.extend(text_lines)
            visuals_by_page[page_num] = _detect_native_visual_regions(page, page_num, text_lines)
        else:
            # Scanned / image-based page -> run OCR
            ocr_lines, text_boxes_pdf, img_bgr = _ocr_scanned_page(page, page_num, ocr_fn)
            if ocr_lines:
                any_ocr_used = True
                all_lines.extend(ocr_lines)
                visuals_by_page[page_num] = _detect_scanned_visual_regions(
                    img_bgr, text_boxes_pdf, page.rect, page_num
                )
            else:
                warnings.append(f"Page {page_num}: No selectable or OCR-readable text detected.")
                visuals_by_page[page_num] = []

    if not all_lines:
        doc.close()
        raise ValueError(f"PDF '{filename}' contains no readable questions or text.")

    # Peel off trailing Answer Key section if present
    content_lines, answer_map = _parse_answer_key_section(all_lines)

    # Group lines into numbered questions (preserving cross-page boundaries)
    raw_questions: List[RawQuestion] = []
    current_q: Optional[RawQuestion] = None
    last_num: Optional[int] = None

    for ln in content_lines:
        q_hit = _is_question_start(ln.text, last_num)
        if q_hit is not None:
            q_label, q_num, rest = q_hit
            current_q = RawQuestion(
                source_number=q_label,
                source_num_int=q_num,
                pages=[ln.page_num],
                ocr_used=ln.ocr,
                ocr_confs=[ln.ocr_conf] if ln.ocr else [],
            )
            if rest:
                current_q.lines.append(
                    PageLine(page_num=ln.page_num, text=rest, bbox=ln.bbox, ocr=ln.ocr, ocr_conf=ln.ocr_conf)
                )
            raw_questions.append(current_q)
            last_num = q_num
        elif current_q is not None:
            current_q.lines.append(ln)
            if ln.page_num not in current_q.pages:
                current_q.pages.append(ln.page_num)
            if ln.ocr:
                current_q.ocr_used = True
                current_q.ocr_confs.append(ln.ocr_conf)

    if not raw_questions:
        doc.close()
        raise ValueError(
            "No numbered questions could be detected in this PDF. Ensure questions are numbered (e.g., 1., Q1., Question 1)."
        )

    # Build per-page question vertical bands so every visual maps strictly to its owning question
    unassigned_images: List[Dict[str, Any]] = []
    for page_num in range(1, page_count + 1):
        vrs = visuals_by_page.get(page_num, [])
        if not vrs:
            continue
        page = doc[page_num - 1]
        page_q_starts: List[Tuple[float, RawQuestion]] = []
        for rq in raw_questions:
            pg_lines = [l for l in rq.lines if l.page_num == page_num]
            if pg_lines:
                page_q_starts.append((pg_lines[0].bbox[1], rq))
        page_q_starts.sort(key=lambda item: item[0])

        for vr in vrs:
            extracted_img = _extract_embedded_or_crop(page, vr, doc)
            if extracted_img is None:
                continue
            v_cy = (vr.bbox[1] + vr.bbox[3]) / 2.0
            v_top = vr.bbox[1]
            owner: Optional[RawQuestion] = None
            ambiguous = False

            if page_q_starts:
                # Find the question whose band on this page contains the visual
                for i, (q_y, rq) in enumerate(page_q_starts):
                    next_y = page_q_starts[i + 1][0] if i + 1 < len(page_q_starts) else math.inf
                    if q_y - 18.0 <= v_cy < next_y - 4.0:
                        owner = rq
                        break
                    # Visual positioned immediately above the very first question on a continuation page
                    if i == 0 and v_top < q_y - 18.0:
                        # Check if a question continued from the previous page
                        prev_page_qs = [q for q in raw_questions if (page_num - 1) in q.pages and q.source_num_int < rq.source_num_int]
                        if prev_page_qs:
                            owner = prev_page_qs[-1]
                        else:
                            owner = rq
                            ambiguous = True
                        break
                if owner is None:
                    # Fallback: nearest preceding question on this page, flagged for manual review
                    preceding = [item for item in page_q_starts if item[0] <= v_cy]
                    owner = preceding[-1][1] if preceding else page_q_starts[0][1]
                    ambiguous = True

            if owner is not None and not ambiguous:
                owner.images.append(extracted_img)
                if page_num not in owner.pages:
                    owner.pages.append(page_num)
            elif owner is not None and ambiguous:
                owner.images.append(extracted_img)
                owner.needs_image_review = True
                owner.notes.append(
                    f"Visual on page {page_num} was placed near question boundaries — confirm it belongs to Q#{owner.source_number}."
                )
            else:
                unassigned_images.append(extracted_img)

    doc.close()

    structured_questions = [_finalize_question(rq, answer_map) for rq in raw_questions]
    return {
        "filename": filename,
        "pageCount": page_count,
        "ocrUsed": any_ocr_used,
        "totalDetected": len(structured_questions),
        "answerKeyDetected": bool(answer_map),
        "questions": structured_questions,
        "unassignedImages": unassigned_images,
        "warnings": warnings,
    }


def render_pdf_page_png(pdf_bytes: bytes, page_number: int, dpi: int = 150) -> Tuple[bytes, int]:
    """Render a specific 1-based page of the source PDF to PNG bytes for officer verification."""
    doc = fitz.open(stream=pdf_bytes, filetype="pdf")
    try:
        total = len(doc)
        if page_number < 1 or page_number > total:
            raise ValueError(f"Requested page {page_number} is out of range (1..{total}).")
        page = doc[page_number - 1]
        pix = page.get_pixmap(dpi=min(220, max(96, dpi)), alpha=False)
        return pix.tobytes("png"), total
    finally:
        doc.close()
