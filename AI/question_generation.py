"""Mode B: Study-material analysis and original placement question generation.

Strictly separated from Mode A (exact question-paper extraction).
Uploaded documents are treated solely as INTERNAL reference material and are
never quoted or referenced inside generated examination questions.
"""

from __future__ import annotations

import hashlib
import io
import json
import logging
import os
import re
import shutil
import threading
import xml.etree.ElementTree as ET
import zipfile
from collections import Counter, OrderedDict

logger = logging.getLogger("uniproctor.question_generation")
from dataclasses import dataclass
from typing import Any, Dict, List, Optional, Tuple

import docx
import requests
from pypdf import PdfReader

from AI.diagram_generation import generate_diagram_for_question
from AI.placement_synthesizer import synthesize_placement_questions
from AI.question_quality import JUNK_OPTION_WORDS, validate_generated_question


STOPWORDS = JUNK_OPTION_WORDS | {
    "great", "important", "include", "including", "instead", "large", "later",
    "least", "small", "state", "study", "system", "systems", "thing", "value",
    "values", "allows", "based", "common", "defined",
}


class DocumentExtractionError(ValueError):
    """Raised when uploaded study material cannot be extracted or lacks readable content."""


@dataclass
class ExtractedDocument:
    filename: str
    source_type: str
    pages: int
    raw_char_count: int
    ocr_used: bool
    cleaned_text: str
    topics: List[str]
    doc_id: str = ""


def _resolve_tesseract_cmd() -> Optional[str]:
    found = shutil.which("tesseract")
    if found:
        return found
    for candidate in (
        r"C:\Program Files\Tesseract-OCR\tesseract.exe",
        r"C:\Program Files (x86)\Tesseract-OCR\tesseract.exe",
    ):
        if os.path.exists(candidate):
            return candidate
    return None


def _normalize_ligatures(text: str) -> str:
    return (
        text.replace("\ufb00", "ff")
        .replace("\ufb01", "fi")
        .replace("\ufb02", "fl")
        .replace("\ufb03", "ffi")
        .replace("\ufb04", "ffl")
        .replace("\u2013", "-")
        .replace("\u2014", "-")
        .replace("\u2019", "'")
        .replace("\u2018", "'")
        .replace("\u201c", '"')
        .replace("\u201d", '"')
    )


def _clean_text(raw: str) -> str:
    text = _normalize_ligatures(raw.replace("\r\n", "\n").replace("\r", "\n"))
    lines = []
    for line in text.split("\n"):
        stripped = re.sub(r"\s+", " ", line).strip()
        if not stripped:
            continue
        if re.fullmatch(r"(page\s*)?\d+(\s*/\s*\d+)?", stripped, flags=re.IGNORECASE):
            continue
        lines.append(stripped)
    return "\n".join(lines)


def _extract_pdf_bytes(data: bytes, filename: str) -> Tuple[str, int, bool]:
    # Prefer PyMuPDF for robust parsing of PPTX-exported PDFs & malformed floats
    page_texts: List[str] = []
    page_count = 0
    try:
        import pymupdf as fitz

        doc = fitz.open(stream=data, filetype="pdf")
        page_count = len(doc)
        for page in doc:
            txt = page.get_text("text") or ""
            if txt.strip():
                page_texts.append(txt)
        doc.close()
    except Exception:
        page_texts = []

    if not page_texts:
        try:
            reader = PdfReader(io.BytesIO(data))
            page_count = len(reader.pages)
            for page in reader.pages:
                try:
                    txt = page.extract_text() or ""
                except Exception:
                    txt = ""
                if txt.strip():
                    page_texts.append(txt)
        except Exception as exc:
            raise DocumentExtractionError(f"Unable to parse PDF '{filename}': {exc}") from exc

    combined = "\n".join(page_texts).strip()
    ocr_used = False
    if len(combined) >= 80:
        return combined, max(1, page_count), False

    tesseract_cmd = _resolve_tesseract_cmd()
    if tesseract_cmd:
        try:
            import pytesseract
            from PIL import Image

            pytesseract.pytesseract.tesseract_cmd = tesseract_cmd
            reader = PdfReader(io.BytesIO(data))
            ocr_chunks: List[str] = []
            for page in reader.pages:
                for image_file in getattr(page, "images", []):
                    img = Image.open(io.BytesIO(image_file.data))
                    ocr_txt = pytesseract.image_to_string(img)
                    if ocr_txt and ocr_txt.strip():
                        ocr_chunks.append(ocr_txt)
            if ocr_chunks:
                ocr_used = True
                combined = "\n".join(ocr_chunks).strip()
        except Exception:
            pass

    if len(combined.split()) < 15:
        raise DocumentExtractionError(
            f"PDF '{filename}' appears empty or scanned without selectable text"
            + ("" if tesseract_cmd else " (OCR engine Tesseract is not installed on host)")
            + "."
        )
    return combined, max(1, page_count), ocr_used


def _extract_docx_bytes(data: bytes, filename: str) -> Tuple[str, int]:
    try:
        doc = docx.Document(io.BytesIO(data))
    except Exception as exc:
        raise DocumentExtractionError(f"Unable to parse DOCX '{filename}': {exc}") from exc

    parts: List[str] = []
    for p in doc.paragraphs:
        if p.text and p.text.strip():
            parts.append(p.text.strip())
    for table in doc.tables:
        for row in table.rows:
            row_vals = [cell.text.strip() for cell in row.cells if cell.text and cell.text.strip()]
            if row_vals:
                parts.append(" - ".join(dict.fromkeys(row_vals)))
    combined = "\n".join(parts).strip()
    if len(combined.split()) < 15:
        raise DocumentExtractionError(f"DOCX '{filename}' contains insufficient readable text.")
    return combined, max(1, len(doc.paragraphs) // 25 + 1)


def _extract_txt_bytes(data: bytes, filename: str) -> Tuple[str, int]:
    text = ""
    for enc in ("utf-8", "utf-16", "latin-1"):
        try:
            text = data.decode(enc)
            break
        except UnicodeDecodeError:
            continue
    text = text.strip()
    if len(text.split()) < 15:
        raise DocumentExtractionError(f"Text file '{filename}' contains insufficient readable text.")
    return text, 1


def _extract_excel_bytes(data: bytes, filename: str) -> Tuple[str, int]:
    try:
        import openpyxl

        wb = openpyxl.load_workbook(io.BytesIO(data), data_only=True, read_only=True)
        parts: List[str] = []
        sheet_count = 0
        for sheet_name in wb.sheetnames:
            ws = wb[sheet_name]
            sheet_count += 1
            for row in ws.iter_rows(values_only=True):
                vals = [str(v).strip() for v in row if v is not None and str(v).strip()]
                if vals:
                    parts.append(" | ".join(vals))
        wb.close()
        combined = "\n".join(parts).strip()
        if len(combined.split()) < 10:
            raise DocumentExtractionError(f"Excel file '{filename}' contains insufficient readable text.")
        return combined, max(1, sheet_count)
    except DocumentExtractionError:
        raise
    except Exception as exc:
        raise DocumentExtractionError(f"Unable to parse Excel file '{filename}': {exc}") from exc


_PPTX_RAPID_OCR = None
_PPTX_OCR_LOCK = threading.Lock()
_EXTRACT_CACHE: "OrderedDict[Tuple[str, str], ExtractedDocument]" = OrderedDict()
_EXTRACT_CACHE_LOCK = threading.Lock()
_EXTRACT_CACHE_MAX = 24


def _get_pptx_rapid_ocr():
    global _PPTX_RAPID_OCR
    if _PPTX_RAPID_OCR is None:
        with _PPTX_OCR_LOCK:
            if _PPTX_RAPID_OCR is None:
                try:
                    from rapidocr_onnxruntime import RapidOCR
                    _PPTX_RAPID_OCR = RapidOCR()
                except Exception:
                    _PPTX_RAPID_OCR = False
    return _PPTX_RAPID_OCR if _PPTX_RAPID_OCR is not False else None


def _extract_pptx_media_ocr(zf: zipfile.ZipFile, filename: str) -> List[str]:
    """Run RapidOCR (preferred, installed in venv) or Tesseract on embedded raster slide images."""
    media_files = sorted(
        n for n in zf.namelist()
        if n.startswith("ppt/media/") and os.path.splitext(n.lower())[1] in (".png", ".jpg", ".jpeg", ".bmp", ".webp", ".tif", ".tiff")
    )
    if not media_files:
        return []
    ocr_lines: List[str] = []
    rapid = _get_pptx_rapid_ocr()
    if rapid is not None:
        try:
            import cv2
            import numpy as np
            for mf in media_files[:20]:
                try:
                    raw_img = zf.read(mf)
                    if not raw_img or len(raw_img) < 500:
                        continue
                    arr = np.frombuffer(raw_img, dtype=np.uint8)
                    img = cv2.imdecode(arr, cv2.IMREAD_COLOR)
                    if img is None:
                        continue
                    res, _ = rapid(img)
                    txts = [str(item[1]).strip() for item in (res or []) if len(item) >= 3 and str(item[1]).strip()]
                    if txts:
                        ocr_lines.append(f"--- EMBEDDED IMAGE {os.path.basename(mf)} ---")
                        ocr_lines.append(" | ".join(txts))
                except Exception:
                    continue
            return ocr_lines
        except Exception as exc:
            logger.warning("RapidOCR PPTX media warning in %s: %s", filename, exc)
    tesseract_cmd = _resolve_tesseract_cmd()
    if tesseract_cmd:
        try:
            import pytesseract
            from PIL import Image
            pytesseract.pytesseract.tesseract_cmd = tesseract_cmd
            for mf in media_files[:20]:
                try:
                    raw_img = zf.read(mf)
                    if not raw_img or len(raw_img) < 500:
                        continue
                    txt = pytesseract.image_to_string(Image.open(io.BytesIO(raw_img)))
                    if txt and txt.strip():
                        ocr_lines.append(f"--- EMBEDDED IMAGE {os.path.basename(mf)} ---")
                        ocr_lines.append(txt.strip())
                except Exception:
                    continue
        except Exception:
            pass
    return ocr_lines


def _extract_pptx_bytes(data: bytes, filename: str) -> Tuple[str, int, bool]:
    """Extract text from .pptx slides (in numeric slide order), tables, speaker notes,
    and optional OCR fallback on embedded slide images when text is sparse."""
    try:
        zf = zipfile.ZipFile(io.BytesIO(data))
    except Exception as exc:
        raise DocumentExtractionError(f"Unable to parse PPTX '{filename}': {exc}") from exc

    def _slide_num(name: str) -> int:
        m = re.search(r"(\d+)\.xml$", name)
        return int(m.group(1)) if m else 0

    def _xml_paragraphs(xml_bytes: bytes) -> List[str]:
        lines: List[str] = []
        root = ET.fromstring(xml_bytes)
        for elem in root.iter():
            tag = elem.tag.split("}")[-1] if "}" in elem.tag else elem.tag
            if tag == "p":
                texts = [
                    (t.text or "").strip()
                    for t in elem.iter()
                    if (t.tag.split("}")[-1] if "}" in t.tag else t.tag) == "t" and t.text and t.text.strip()
                ]
                if texts:
                    lines.append(" ".join(texts))
        return lines

    parts: List[str] = []
    ocr_used = False
    _filler_slide_line_re = re.compile(r"^(?:questions\??|thank\s+you\.{0,4}|thanks!?|any\s+questions\??|end\s+of\s+presentation\.?)$", re.IGNORECASE)
    with zf:
        slide_files = sorted(
            [n for n in zf.namelist() if re.fullmatch(r"ppt/slides/slide\d+\.xml", n)],
            key=_slide_num,
        )
        note_files = sorted(
            [n for n in zf.namelist() if re.fullmatch(r"ppt/notesSlides/notesSlide\d+\.xml", n)],
            key=_slide_num,
        )
        per_slide_lines: List[Tuple[int, List[str]]] = []
        for sf in slide_files:
            s_num = _slide_num(sf)
            try:
                raw_lines = [ln.strip() for ln in _xml_paragraphs(zf.read(sf)) if ln and ln.strip()]
                if raw_lines:
                    per_slide_lines.append((s_num, raw_lines))
            except Exception as exc:
                logger.warning("PPTX slide parse warning in %s (%s): %s", filename, sf, exc)

        # Auto-detect and strip repeated slide chrome (course footers/headers appearing on >=35% of slides, min 3)
        line_slide_freq: Counter = Counter()
        for _, s_lines in per_slide_lines:
            for unique_ln in {re.sub(r"\s+", " ", ln.lower()).strip() for ln in s_lines}:
                if len(unique_ln) <= 80:
                    line_slide_freq[unique_ln] += 1
        repeat_threshold = max(3, int(len(slide_files) * 0.35)) if len(slide_files) >= 4 else 9999
        repeated_chrome = {ln for ln, cnt in line_slide_freq.items() if cnt >= repeat_threshold}
        if repeated_chrome:
            logger.info("PPTX stripped repeated slide header/footer in %s: %s", filename, sorted(repeated_chrome))

        prev_title_key: Optional[str] = None
        for s_num, s_lines in per_slide_lines:
            cleaned_slide: List[str] = []
            for ln in s_lines:
                norm_ln = re.sub(r"\s+", " ", ln.lower()).strip()
                if norm_ln in repeated_chrome:
                    continue
                if _filler_slide_line_re.match(ln.strip()):
                    continue
                cleaned_slide.append(ln.strip())
            if not cleaned_slide:
                continue
            # Skip duplicate consecutive title-only slides (e.g. Slide 16 & 17 identical title)
            if len(cleaned_slide) == 1:
                tkey = re.sub(r"[^a-z0-9]", "", cleaned_slide[0].lower())
                if tkey and tkey == prev_title_key:
                    continue
                prev_title_key = tkey
            else:
                prev_title_key = None
            parts.append(f"--- SLIDE {s_num} ---")
            parts.extend(cleaned_slide)

        for nf in note_files:
            n_num = _slide_num(nf)
            try:
                note_lines = [ln.strip() for ln in _xml_paragraphs(zf.read(nf)) if ln and ln.strip() and not _filler_slide_line_re.match(ln.strip())]
                if note_lines:
                    parts.append(f"--- SLIDE {n_num} NOTES ---")
                    parts.extend(note_lines)
            except Exception:
                pass

        combined = "\n".join(parts).strip()
        slide_count = max(1, len(slide_files))

        # For diagram/table-heavy PPTX decks (sparse selectable XML text per slide), also OCR embedded raster images!
        selectable_words = len([w for w in combined.split() if w not in ("---", "SLIDE", "NOTES")])
        avg_words_per_slide = selectable_words / float(slide_count)
        if selectable_words < 15 or avg_words_per_slide < 25.0:
            ocr_chunks = _extract_pptx_media_ocr(zf, filename)
            if ocr_chunks:
                ocr_used = True
                combined = (combined + "\n" + "\n".join(ocr_chunks)).strip()

    if len(combined.split()) < 15:
        raise DocumentExtractionError(
            f"PPTX '{filename}' contains insufficient readable text"
            + ("." if ocr_used else " (no selectable slide text or OCR engine unavailable).")
        )
    return combined, slide_count, ocr_used


def extract_document_bytes(filename: str, data: bytes) -> ExtractedDocument:
    if not data:
        raise DocumentExtractionError(f"Uploaded file '{filename}' is empty.")
    cache_key = (filename, hashlib.sha256(data).hexdigest())
    with _EXTRACT_CACHE_LOCK:
        cached = _EXTRACT_CACHE.get(cache_key)
        if cached is not None:
            _EXTRACT_CACHE.move_to_end(cache_key)
            return ExtractedDocument(
                filename=cached.filename,
                source_type=cached.source_type,
                pages=cached.pages,
                raw_char_count=cached.raw_char_count,
                ocr_used=cached.ocr_used,
                cleaned_text=cached.cleaned_text,
                topics=list(cached.topics),
                doc_id="",
            )
    ext = os.path.splitext(filename.lower())[1]
    ocr_used = False
    if ext == ".pdf":
        raw_text, pages, ocr_used = _extract_pdf_bytes(data, filename)
        source_type = "PDF"
    elif ext in (".pptx", ".ppt"):
        if ext == ".ppt":
            raise DocumentExtractionError("Legacy binary .ppt format is not supported; please upload .pptx, .pdf, .docx, .txt, or .xlsx.")
        raw_text, pages, ocr_used = _extract_pptx_bytes(data, filename)
        source_type = "PPTX"
    elif ext in (".docx", ".doc"):
        if ext == ".doc":
            raise DocumentExtractionError("Legacy binary .doc format is not supported; please upload .docx, .pptx, .pdf, .txt, or .xlsx.")
        raw_text, pages = _extract_docx_bytes(data, filename)
        source_type = "DOCX"
    elif ext == ".txt":
        raw_text, pages = _extract_txt_bytes(data, filename)
        source_type = "TXT"
    elif ext in (".xlsx", ".xls"):
        if ext == ".xls":
            raise DocumentExtractionError("Legacy binary .xls format is not supported; please upload .xlsx, .pptx, .pdf, .docx, or .txt.")
        raw_text, pages = _extract_excel_bytes(data, filename)
        source_type = "XLSX"
    else:
        raise DocumentExtractionError(f"Unsupported document extension '{ext}'. Supported: PDF, PPTX, DOCX, TXT, XLSX.")

    cleaned = _clean_text(raw_text)
    if len(cleaned.split()) < 15:
        raise DocumentExtractionError(f"Document '{filename}' failed minimum readability validation.")

    topics = extract_topics(cleaned)
    doc = ExtractedDocument(
        filename=filename,
        source_type=source_type,
        pages=pages,
        raw_char_count=len(raw_text),
        ocr_used=ocr_used,
        cleaned_text=cleaned,
        topics=topics,
    )
    with _EXTRACT_CACHE_LOCK:
        _EXTRACT_CACHE[cache_key] = doc
        _EXTRACT_CACHE.move_to_end(cache_key)
        while len(_EXTRACT_CACHE) > _EXTRACT_CACHE_MAX:
            _EXTRACT_CACHE.popitem(last=False)
    return ExtractedDocument(
        filename=doc.filename,
        source_type=doc.source_type,
        pages=doc.pages,
        raw_char_count=doc.raw_char_count,
        ocr_used=doc.ocr_used,
        cleaned_text=doc.cleaned_text,
        topics=list(doc.topics),
        doc_id="",
    )


_COURSE_CODE_RE = re.compile(r"^[A-Z]{2,6}\s*\d{2,5}[A-Z0-9]*(?:[\.\-:\s]|$)")
_SLIDE_BOUNDARY_RE = re.compile(r"^-{2,}\s*SLIDE\s+\d+(?:\s+NOTES)?\s*-{2,}$", re.IGNORECASE)
_AUTHOR_OR_PATH_RE = re.compile(
    r"(?:\b(?:dr|prof|mr|mrs|ms)\.\s*|\b(?:department|university|institute|school|college|soc|sastra)\b|/[A-Za-z])",
    re.IGNORECASE,
)
_DATE_OR_COUNTER_RE = re.compile(r"^(?:\d{1,2}[/\-]\d{1,2}[/\-]\d{2,4}|\d+\s+of\s+\d+|page\s+\d+)$", re.IGNORECASE)
_CODE_ACTION_START_RE = re.compile(
    r"^(?:algo(?:rithm)?\b|allocate\b|return\b|delete\b|set\b|if\b|else\b|loop\b|end\s+if\b|move\b|found\b|temp\b)",
    re.IGNORECASE,
)
_TEXTBOOK_CITATION_RE = re.compile(
    r"(?:pseudocode\s+approach|edition\b|mcgraw|pearson|wiley|forouzan|gilberg|springer|copyright|all\s+rights\s+reserved)",
    re.IGNORECASE,
)


def _is_noise_topic_line(text: str) -> bool:
    s = (text or "").strip()
    if not s:
        return True
    if _SLIDE_BOUNDARY_RE.match(s):
        return True
    if _COURSE_CODE_RE.match(s):
        return True
    if _AUTHOR_OR_PATH_RE.search(s):
        return True
    if _DATE_OR_COUNTER_RE.match(s):
        return True
    if _CODE_ACTION_START_RE.match(s):
        return True
    if _TEXTBOOK_CITATION_RE.search(s):
        return True
    if "&" in s and re.search(r"[A-Z][a-z]+\s+[A-Z]\.\s*[A-Z][a-z]+", s):
        return True
    # Reject ALL-CAPS multi-word banners like "LABORATORY ELECTRONICS I"
    words = s.split()
    alpha_words = [w for w in words if re.search(r"[A-Za-z]", w)]
    if len(alpha_words) >= 2 and all(w.isupper() for w in alpha_words):
        return True
    # Reject bare variable/symbol labels like "V1", "R2", "Isc", "Req"
    if len(words) == 1 and re.fullmatch(r"[A-Za-z]{1,3}\d*", words[0]):
        return True
    return False


def extract_topics(text: str, limit: int = 8) -> List[str]:
    headings: List[str] = []
    for line in text.split("\n"):
        if _SLIDE_BOUNDARY_RE.match((line or "").strip()):
            continue
        clean_h = re.sub(r"^[•✔\d.#\s-]+", "", line).strip()
        if (
            4 <= len(clean_h) <= 48
            and len(clean_h.split()) <= 6
            and not clean_h.endswith((".", ",", ";", ":"))
            and "(" not in clean_h
            and "=" not in clean_h
            and "->" not in clean_h
            and re.match(r"^[A-Z]", clean_h)
            and not clean_h.lower().startswith(("a ", "an ", "the ", "in ", "note ", "for example"))
            and not _is_noise_topic_line(clean_h)
        ):
            headings.append(clean_h)

    words = re.findall(r"\b[A-Za-z][A-Za-z0-9_-]{3,}\b", text)
    noise_words = STOPWORDS | {
        "algo", "algorithm", "return", "true", "false", "null", "temp", "newnode",
        "allocate", "delete", "loop", "else", "data", "list", "ploc", "ppre",
        "slist", "slink", "plink", "fore", "back", "laboratory", "electronics",
        "pseudocode", "approach", "page", "slide", "figure", "table", "example",
        "consider", "given", "find", "using", "general", "same", "each", "both",
    }
    freq = Counter(w.lower() for w in words if w.lower() not in noise_words and not _COURSE_CODE_RE.match(w))
    ranked_words = [w.capitalize() for w, _ in freq.most_common(limit * 2)]

    seen = set()
    result: List[str] = []
    for cand in headings + ranked_words:
        key = cand.lower()
        if key not in seen and not _is_noise_topic_line(cand):
            seen.add(key)
            result.append(cand)
        if len(result) >= limit:
            break
    return result or ["Core Concepts"]


def _split_source_lines(text: str) -> List[str]:
    lines = []
    for raw in re.split(r"(?<=[.!?])\s+|\n+", text):
        s = re.sub(r"\s+", " ", raw).strip()
        if len(s.split()) >= 5:
            lines.append(s)
    return lines


def _normalize_types(question_types: Optional[List[str]]) -> List[str]:
    allowed = [
        t.upper()
        for t in (question_types or ["MCQ", "CHECKBOXES", "TRUE_FALSE", "SHORT_ANSWER", "PARAGRAPH"])
    ]
    out: List[str] = []
    for t in allowed:
        if t in ("MCQ", "MULTIPLE_CHOICE"):
            out.append("MCQ")
        elif t in ("CHECKBOXES", "MULTIPLE_SELECT"):
            out.append("CHECKBOXES")
        elif t == "TRUE_FALSE":
            out.append("TRUE_FALSE")
        elif t == "SHORT_ANSWER":
            out.append("SHORT_ANSWER")
        elif t in ("PARAGRAPH", "LONG_ANSWER", "THEORY"):
            out.append("PARAGRAPH")
    return list(dict.fromkeys(out)) or ["MCQ"]


def _try_llm_generation(
    cleaned_text: str,
    *,
    subject: str,
    quantity: int,
    difficulty: str,
    question_types: List[str],
    marks_per_question: int,
    active_topics: List[str],
    exclude_questions: Optional[List[str]] = None,
) -> Optional[List[Dict[str, Any]]]:
    """Optional LLM generation when an API key / Ollama URL is configured via env vars."""
    openai_key = os.getenv("OPENAI_API_KEY", "").strip()
    gemini_key = os.getenv("GEMINI_API_KEY", "").strip()
    if not openai_key and not gemini_key:
        return None

    system_prompt = (
        "You are a university placement examination author. "
        "Treat the reference document strictly as INTERNAL knowledge. "
        "Generate original, self-contained examination questions. "
        "NEVER write 'According to the provided material', 'Based on the excerpt', "
        "'uploaded document', 'PPT', 'notes', or fill-in-the-blank slide sentences. "
        "Return ONLY valid JSON: {\"questions\": [...]}."
    )
    diff_guide = {
        "EASY": "Foundational conceptual understanding, definitions, and fundamental properties.",
        "MEDIUM": "Placement-level application, calculations, comparisons, tracing, and reasoning.",
        "HARD": "Multi-step reasoning, structural proofs/justifications, edge cases, and combined concepts.",
        "MIXED": "Balanced distribution across EASY, MEDIUM, and HARD.",
    }.get(difficulty.upper(), "Balanced distribution across EASY, MEDIUM, and HARD.")

    user_prompt = json.dumps({
        "subject": subject,
        "topics": active_topics,
        "quantity": quantity,
        "difficulty": difficulty.upper(),
        "difficultyGuidance": diff_guide,
        "questionTypes": question_types,
        "marksPerQuestion": marks_per_question,
        "excludeQuestions": list(exclude_questions or [])[:20],
        "internalReferenceMaterial": cleaned_text[:14000],
    })

    try:
        raw_content = ""
        if openai_key:
            model = os.getenv("OPENAI_MODEL", "gpt-4o-mini")
            resp = requests.post(
                "https://api.openai.com/v1/chat/completions",
                headers={"Authorization": f"Bearer {openai_key}", "Content-Type": "application/json"},
                json={
                    "model": model,
                    "temperature": 0.4,
                    "response_format": {"type": "json_object"},
                    "messages": [
                        {"role": "system", "content": system_prompt},
                        {"role": "user", "content": user_prompt},
                    ],
                },
                timeout=45,
            )
            resp.raise_for_status()
            raw_content = resp.json()["choices"][0]["message"]["content"]
        elif gemini_key:
            model = os.getenv("GEMINI_MODEL", "gemini-2.0-flash")
            url = f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent?key={gemini_key}"
            resp = requests.post(
                url,
                json={
                    "systemInstruction": {"parts": [{"text": system_prompt}]},
                    "contents": [{"role": "user", "parts": [{"text": user_prompt}]}],
                    "generationConfig": {"responseMimeType": "application/json", "temperature": 0.4},
                },
                timeout=45,
            )
            resp.raise_for_status()
            raw_content = resp.json()["candidates"][0]["content"]["parts"][0]["text"]

        parsed = json.loads(raw_content)
        qs = parsed.get("questions") if isinstance(parsed, dict) else None
        return qs if isinstance(qs, list) and qs else None
    except Exception:
        return None


def _token_set(text: str) -> set[str]:
    return {w for w in re.findall(r"[a-z0-9]{3,}", (text or "").lower()) if w not in STOPWORDS}


def _dedupe_near_duplicate_questions(questions: List[Dict[str, Any]], threshold: float = 0.72) -> List[Dict[str, Any]]:
    kept: List[Dict[str, Any]] = []
    kept_tokens: List[set[str]] = []
    for q in questions:
        toks = _token_set(q.get("questionText", ""))
        if not toks:
            continue
        is_dup = False
        for prev in kept_tokens:
            union = len(toks | prev)
            if union > 0 and (len(toks & prev) / float(union)) >= threshold:
                is_dup = True
                break
        if not is_dup:
            kept.append(q)
            kept_tokens.append(toks)
    return kept


def chunk_document(doc: ExtractedDocument, max_chunk_chars: int = 3500) -> List[Dict[str, Any]]:
    """Split a single document independently into retrievable, labeled chunks."""
    text = (doc.cleaned_text or "").strip()
    if not text:
        return []
    lines = [ln for ln in text.split("\n") if ln.strip()]
    chunks: List[Dict[str, Any]] = []
    buf: List[str] = []
    buf_len = 0
    idx = 1
    for ln in lines:
        add_len = len(ln) + 1
        if buf and buf_len + add_len > max_chunk_chars:
            chunk_text = "\n".join(buf).strip()
            chunks.append({
                "chunkRef": f"chunk-{idx}",
                "text": chunk_text,
                "topics": extract_topics(chunk_text, limit=4),
                "wordCount": len(chunk_text.split()),
            })
            idx += 1
            buf = [ln]
            buf_len = add_len
        else:
            buf.append(ln)
            buf_len += add_len
    if buf:
        chunk_text = "\n".join(buf).strip()
        chunks.append({
            "chunkRef": f"chunk-{idx}",
            "text": chunk_text,
            "topics": extract_topics(chunk_text, limit=4),
            "wordCount": len(chunk_text.split()),
        })
    return chunks


def _sample_single_document(doc: ExtractedDocument, max_chars: int = 18000) -> str:
    """Sample beginning, middle, and end of ONE document so large files stay within context limits."""
    text = (doc.cleaned_text or "").strip()
    if len(text) <= max_chars:
        return text
    third = max_chars // 3
    mid_start = max(0, (len(text) - third) // 2)
    return "\n".join([
        text[:third],
        text[mid_start : mid_start + third],
        text[-third:],
    ])


def _find_best_chunk_ref(question: Dict[str, Any], chunks: List[Dict[str, Any]]) -> Optional[str]:
    """Identify which chunk inside the AUTHORITATIVE source document best supports a generated question."""
    if not chunks:
        return None
    if len(chunks) == 1:
        return chunks[0]["chunkRef"]
    q_tokens = _token_set(" ".join([
        str(question.get("questionText") or ""),
        str(question.get("explanation") or ""),
        str(question.get("expectedAnswer") or ""),
    ]))
    if not q_tokens:
        return chunks[0]["chunkRef"]
    best_ref = chunks[0]["chunkRef"]
    best_score = -1
    for ch in chunks:
        c_tokens = _token_set(ch["text"])
        score = len(q_tokens & c_tokens)
        if score > best_score:
            best_score = score
            best_ref = ch["chunkRef"]
    return best_ref


def compute_question_allocation(docs: List[ExtractedDocument], total_quantity: int) -> List[int]:
    """Balanced distribution across eligible documents (e.g. 9 across 3 -> [3, 3, 3]).

    When one document has drastically less readable content than others (below 20% of the
    average and under 60 words), shift excess slots proportionally while still keeping at
    least 1 slot per eligible document whenever total_quantity >= len(docs).
    """
    n = len(docs)
    qty = max(1, min(int(total_quantity or 5), 50))
    if n == 0:
        return []
    if n == 1:
        return [qty]

    word_counts = [max(1, len((d.cleaned_text or "").split())) for d in docs]
    avg_words = sum(word_counts) / float(n)
    highly_skewed = any(wc < 60 and wc < avg_words * 0.2 for wc in word_counts)

    if not highly_skewed:
        base = qty // n
        rem = qty % n
        return [base + (1 if i < rem else 0) for i in range(n)]

    # Proportional allocation with floor of 1 per eligible doc (when qty >= n)
    allocs = [1 if qty >= n else 0 for _ in range(n)]
    remaining = qty - sum(allocs)
    total_w = float(sum(word_counts))
    if remaining > 0 and total_w > 0:
        raw_shares = [(wc / total_w) * remaining for wc in word_counts]
        floors = [int(s) for s in raw_shares]
        allocs = [allocs[i] + floors[i] for i in range(n)]
        leftover = remaining - sum(floors)
        order = sorted(range(n), key=lambda i: (raw_shares[i] - floors[i], word_counts[i]), reverse=True)
        for k in range(leftover):
            allocs[order[k % n]] += 1
    return allocs


def build_coverage_plan(
    all_docs_meta: List[Dict[str, Any]],
    eligible_docs: List[ExtractedDocument],
    total_quantity: int,
) -> Tuple[List[Dict[str, Any]], List[str]]:
    """Build a unified per-document coverage plan shared by preview and generation endpoints."""
    allocations = compute_question_allocation(eligible_docs, total_quantity)
    alloc_by_key: Dict[str, Dict[str, Any]] = {}
    for doc, planned in zip(eligible_docs, allocations):
        chunks = chunk_document(doc)
        key = doc.doc_id or doc.filename
        alloc_by_key[key] = {
            "plannedQuestions": planned,
            "chunkCount": len(chunks),
            "wordCount": len((doc.cleaned_text or "").split()),
            "topics": doc.topics,
        }

    plan_entries: List[Dict[str, Any]] = []
    warnings: List[str] = []
    for meta in all_docs_meta:
        entry = dict(meta)
        key = entry.get("docId") or entry.get("filename")
        status = str(entry.get("status") or "EXTRACTED").upper()
        if status == "FAILED":
            entry["plannedQuestions"] = 0
            entry["generatedQuestions"] = 0
            entry["chunkCount"] = 0
            entry["wordCount"] = 0
            entry["shortfall"] = 0
            entry["note"] = entry.get("error") or "No readable content could be extracted."
            warnings.append(f"'{entry.get('filename')}' could not be extracted: {entry['note']}")
        else:
            info = alloc_by_key.get(key, {})
            entry["plannedQuestions"] = info.get("plannedQuestions", 0)
            entry["generatedQuestions"] = 0
            entry["chunkCount"] = info.get("chunkCount", 1)
            entry["wordCount"] = info.get("wordCount", 0)
            entry["topics"] = info.get("topics", entry.get("topics") or [])
            entry["shortfall"] = 0
            entry["note"] = None
        plan_entries.append(entry)
    return plan_entries, warnings


def _question_norm_key(text: str) -> str:
    return re.sub(r"[^a-z0-9]", "", (text or "").lower())


def _is_near_duplicate(q_text: str, existing_token_sets: List[set[str]], threshold: float = 0.72) -> bool:
    toks = _token_set(q_text)
    if not toks:
        return True
    for prev in existing_token_sets:
        union = len(toks | prev)
        if union > 0 and (len(toks & prev) / float(union)) >= threshold:
            return True
    return False


def _interleave_by_document(per_doc_lists: List[List[Dict[str, Any]]]) -> List[Dict[str, Any]]:
    """Round-robin questions across documents so the review list reflects multi-document balance."""
    out: List[Dict[str, Any]] = []
    max_len = max((len(lst) for lst in per_doc_lists), default=0)
    for idx in range(max_len):
        for lst in per_doc_lists:
            if idx < len(lst):
                out.append(lst[idx])
    return out


def _pick_doc_noun_subject(doc: ExtractedDocument, fallback: str) -> str:
    """Choose a clean document-level noun subject (never an action heading like 'Insert at Beginning')."""
    action_re = re.compile(r"^(?:insert|delete|remove|add|update|search|find|compute|calculate)\b", re.IGNORECASE)
    for t in (doc.topics or []):
        clean = (t or "").strip()
        if clean and not action_re.match(clean):
            return clean[:100]
    # Fallback to cleaned filename stem without numeric prefix/extensions
    stem = re.sub(r"\.(?:pptx?|pdf|docx?|txt|xlsx?)+$", "", doc.filename or "", flags=re.IGNORECASE)
    stem = re.sub(r"^\d+[\.\-_\s]*", "", stem).replace("_", " ").strip()
    return (stem or fallback or "General Assessment")[:100]


def _resolve_doc_subject(doc: ExtractedDocument, global_subject: str, is_multi_doc: bool) -> str:
    """Prevent an unrelated sibling subject (e.g. 'Data Structures') from leaking onto another document's questions."""
    base_subj = (global_subject or "").strip()
    if not is_multi_doc:
        return base_subj or _pick_doc_noun_subject(doc, "General Assessment")
    generic_subjects = {"multi-document assessment", "general placement", "general assessment", "assessment", "engineering"}
    if not base_subj or base_subj.lower() in generic_subjects:
        return _pick_doc_noun_subject(doc, base_subj or "General Assessment")
    subj_tokens = _token_set(base_subj)
    doc_hay_tokens = _token_set(f"{doc.filename} {' '.join(doc.topics or [])} {(doc.cleaned_text or '')[:1200]}")
    if subj_tokens and not (subj_tokens & doc_hay_tokens):
        return _pick_doc_noun_subject(doc, base_subj)
    return base_subj[:100]


def generate_questions_from_documents(
    docs: List[ExtractedDocument],
    subject: str,
    quantity: int = 5,
    difficulty: str = "MIXED",
    question_types: Optional[List[str]] = None,
    marks_per_question: int = 2,
    topics_filter: Optional[List[str]] = None,
    exclude_questions: Optional[List[str]] = None,
    request_id: Optional[str] = None,
) -> Dict[str, Any]:
    """Process EVERY uploaded document independently with balanced quotas and exact source attribution.

    Never concatenates all documents into a single pool where one document can monopolize retrieval,
    and never guesses source filenames post-hoc via token overlap.
    """
    if not docs:
        raise DocumentExtractionError("No readable study documents were provided.")

    req_tag = request_id or "local"
    is_multi_doc = len(docs) > 1

    # Ensure every document has a stable doc_id
    for idx, doc in enumerate(docs, start=1):
        if not doc.doc_id:
            doc.doc_id = f"doc-{idx}"

    qty = max(1, min(int(quantity or 5), 50))
    allocations = compute_question_allocation(docs, qty)
    doc_chunks_map: Dict[str, List[Dict[str, Any]]] = {d.doc_id: chunk_document(d) for d in docs}

    global_exclude: List[str] = list(exclude_questions or [])
    seen_norm_keys: set[str] = {_question_norm_key(q) for q in global_exclude if q}
    seen_token_sets: List[set[str]] = [_token_set(q) for q in global_exclude if _token_set(q)]

    per_doc_questions: Dict[str, List[Dict[str, Any]]] = {d.doc_id: [] for d in docs}
    doc_errors: Dict[str, str] = {}
    doc_notes: Dict[str, str] = {}
    combined_warnings: List[str] = []
    combined_topics: List[str] = []
    seen_topics: set[str] = set()
    total_rejected = 0
    total_sentences = 0
    engines_used: List[str] = []

    def _run_doc_generation(doc: ExtractedDocument, target_count: int) -> int:
        nonlocal total_rejected, total_sentences
        if target_count <= 0:
            return 0
        sampled = _sample_single_document(doc)
        doc_subject = _resolve_doc_subject(doc, subject, is_multi_doc)
        logger.info(
            "multi_doc_gen start [reqId=%s]: docId=%s filename=%r docSubject=%r chars=%d words=%d topics=%s planned=%d difficulty=%s types=%s",
            req_tag,
            doc.doc_id,
            doc.filename,
            doc_subject,
            doc.raw_char_count,
            len((doc.cleaned_text or "").split()),
            doc.topics[:5],
            target_count,
            difficulty,
            question_types,
        )
        try:
            # Generate STRICTLY from this single document's text — never mixed with sibling documents!
            # Only apply topics_filter if the officer explicitly supplied one.
            res = generate_questions_from_text(
                sampled,
                subject=doc_subject,
                quantity=target_count,
                difficulty=difficulty,
                question_types=question_types,
                marks_per_question=marks_per_question,
                topics_filter=topics_filter,
                exclude_questions=global_exclude,
            )
        except DocumentExtractionError as exc:
            doc_errors.setdefault(doc.doc_id, str(exc))
            logger.warning(
                "multi_doc_gen error [reqId=%s]: docId=%s filename=%r planned=%d error=%s",
                req_tag,
                doc.doc_id,
                doc.filename,
                target_count,
                exc,
            )
            return 0

        total_sentences += int(res.get("sentenceCount") or 0)
        q_report = res.get("qualityReport") or {}
        doc_rejected = int(q_report.get("rejectedByQualityGate") or 0)
        total_rejected += doc_rejected
        if q_report.get("engine"):
            engines_used.append(str(q_report["engine"]))

        for t in (doc.topics or []) + (res.get("topics") or []):
            tk = str(t).strip().lower()
            if tk and tk not in seen_topics:
                seen_topics.add(tk)
                combined_topics.append(str(t).strip())

        added = 0
        dedup_skipped = 0
        returned_list = list(res.get("questions") or [])
        chunks = doc_chunks_map.get(doc.doc_id) or []
        for q_obj in returned_list:
            q_text = str(q_obj.get("questionText") or "").strip()
            nk = _question_norm_key(q_text)
            if not nk or nk in seen_norm_keys or _is_near_duplicate(q_text, seen_token_sets):
                dedup_skipped += 1
                continue
            seen_norm_keys.add(nk)
            seen_token_sets.append(_token_set(q_text))
            global_exclude.append(q_text)

            # Authoritative source attribution stamped at generation time (never inferred or defaulted!)
            q_stamped = dict(q_obj)
            q_stamped["sourceDocumentId"] = doc.doc_id
            q_stamped["sourceDocument"] = doc.filename
            q_stamped["sourceTopic"] = str(q_stamped.get("topic") or (doc.topics[0] if doc.topics else subject))[:160]
            q_stamped["sourceChunkRef"] = _find_best_chunk_ref(q_stamped, chunks)
            per_doc_questions[doc.doc_id].append(q_stamped)
            added += 1
            if added >= target_count:
                break
        logger.info(
            "multi_doc_gen done [reqId=%s]: docId=%s filename=%r planned=%d returned=%d accepted=%d dedupSkipped=%d qualityRejected=%d",
            req_tag,
            doc.doc_id,
            doc.filename,
            target_count,
            len(returned_list),
            added,
            dedup_skipped,
            doc_rejected,
        )
        return added

    # Pass 1: Honor each document's allocated quota independently
    for doc, planned in zip(docs, allocations):
        if planned <= 0:
            continue
        got = _run_doc_generation(doc, planned)
        if got < planned:
            short = planned - got
            reason = doc_errors.get(doc.doc_id) or "limited grounded concepts for the requested difficulty/type"
            doc_notes[doc.doc_id] = f"Generated {got} of {planned} planned ({reason})."
            combined_warnings.append(
                f"Document '{doc.filename}' produced {got} of {planned} planned question(s) ({reason})."
            )

    # Pass 2: Controlled ROUND-ROBIN redistribution so shortfall spreads evenly across eligible sibling docs (e.g. 0/2/2/2)
    total_generated = sum(len(v) for v in per_doc_questions.values())
    deficit = qty - total_generated
    if deficit > 0:
        eligible_for_extra = [
            doc for idx, doc in enumerate(docs)
            if doc.doc_id not in doc_errors and len(per_doc_questions[doc.doc_id]) >= allocations[idx]
        ]
        extras_by_doc: Dict[str, int] = {}
        stall_rounds = 0
        while deficit > 0 and eligible_for_extra and stall_rounds < len(eligible_for_extra):
            progressed = False
            for doc in eligible_for_extra:
                if deficit <= 0:
                    break
                got_extra = _run_doc_generation(doc, 1)
                if got_extra > 0:
                    deficit -= got_extra
                    extras_by_doc[doc.doc_id] = extras_by_doc.get(doc.doc_id, 0) + got_extra
                    progressed = True
            if not progressed:
                break
            stall_rounds = 0
        for doc in docs:
            extra = extras_by_doc.get(doc.doc_id, 0)
            if extra > 0:
                prev_note = doc_notes.get(doc.doc_id, "")
                redist_note = f"Included +{extra} redistributed question(s) to cover shortfall from other document(s)."
                doc_notes[doc.doc_id] = f"{prev_note} {redist_note}".strip()
                combined_warnings.append(
                    f"Redistributed {extra} question(s) to '{doc.filename}' because another document could not fulfill its full quota."
                )

    ordered_lists = [per_doc_questions[d.doc_id] for d in docs]
    selected = _interleave_by_document(ordered_lists)

    if not selected:
        detail = "; ".join(f"{d.filename}: {doc_errors.get(d.doc_id, 'no valid questions')}" for d in docs)
        raise DocumentExtractionError(
            "None of the uploaded documents contained enough grounded concepts to generate valid "
            f"{(difficulty or 'MIXED').upper()} questions ({detail})."
        )

    if len(selected) < qty:
        combined_warnings.append(
            f"Generated {len(selected)} of {qty} requested question(s) strictly from the uploaded documents. "
            "No unsupported or duplicate questions were fabricated."
        )

    coverage_plan: List[Dict[str, Any]] = []
    dist_by_doc: Dict[str, int] = {}
    for doc, planned in zip(docs, allocations):
        gen_count = len(per_doc_questions[doc.doc_id])
        dist_by_doc[doc.filename] = gen_count
        coverage_plan.append({
            "docId": doc.doc_id,
            "filename": doc.filename,
            "sourceType": doc.source_type,
            "pages": doc.pages,
            "ocrUsed": doc.ocr_used,
            "charCount": doc.raw_char_count,
            "wordCount": len((doc.cleaned_text or "").split()),
            "chunkCount": len(doc_chunks_map.get(doc.doc_id) or []),
            "topics": doc.topics,
            "status": "EXTRACTED",
            "error": doc_errors.get(doc.doc_id),
            "plannedQuestions": planned,
            "generatedQuestions": gen_count,
            "shortfall": max(0, planned - gen_count),
            "note": doc_notes.get(doc.doc_id),
        })

    diff_dist = dict(Counter(q.get("difficulty", "MEDIUM") for q in selected))
    unique_engines = list(dict.fromkeys(engines_used))
    engine_label = unique_engines[0] if len(unique_engines) == 1 else "HYBRID_VALIDATED"

    return {
        "topics": combined_topics[:16] or ["Core Concepts"],
        "sentenceCount": total_sentences,
        "difficultyDistribution": diff_dist,
        "warnings": list(dict.fromkeys(combined_warnings)),
        "qualityReport": {
            "engine": engine_label,
            "requestedQuantity": qty,
            "returnedQuantity": len(selected),
            "requestedDifficulty": (difficulty or "MIXED").upper(),
            "difficultyDistribution": diff_dist,
            "rejectedByQualityGate": total_rejected,
            "allPassedValidation": True,
            "documentsProcessed": len(docs),
            "documentsContributing": sum(1 for v in per_doc_questions.values() if v),
        },
        "coveragePlan": coverage_plan,
        "distributionSummary": dist_by_doc,
        "sourceDocumentsUsed": [d.filename for d in docs if per_doc_questions[d.doc_id]],
        "questions": selected,
    }


def generate_questions_from_text(
    text: str,
    subject: str,
    quantity: int = 5,
    difficulty: str = "MIXED",
    question_types: Optional[List[str]] = None,
    marks_per_question: int = 2,
    topics_filter: Optional[List[str]] = None,
    exclude_questions: Optional[List[str]] = None,
) -> Dict[str, Any]:
    cleaned = _clean_text(text)
    source_lines = _split_source_lines(cleaned)
    if len(source_lines) < 2:
        raise DocumentExtractionError(
            "Source material does not contain enough readable content to generate meaningful questions."
        )

    extracted_topics = extract_topics(cleaned)
    if topics_filter:
        active_topics = [t.strip() for t in topics_filter if t and t.strip()] or extracted_topics
    else:
        active_topics = extracted_topics

    norm_types = _normalize_types(question_types)
    qty = max(1, min(int(quantity or 5), 50))
    req_diff = (difficulty or "MIXED").upper()
    if req_diff not in ("EASY", "MEDIUM", "HARD", "MIXED"):
        req_diff = "MIXED"

    # 1. Try optional configured LLM first; validate every question through the quality gate
    validated_llm: List[Dict[str, Any]] = []
    llm_rejected = 0
    llm_candidates = _try_llm_generation(
        cleaned,
        subject=subject,
        quantity=qty,
        difficulty=req_diff,
        question_types=norm_types,
        marks_per_question=marks_per_question,
        active_topics=active_topics,
        exclude_questions=exclude_questions,
    )
    if llm_candidates:
        seen_stems = {re.sub(r"[^a-z0-9]", "", q.lower()) for q in (exclude_questions or [])}
        for q_cand in llm_candidates:
            if not isinstance(q_cand, dict):
                continue
            ok, _reasons = validate_generated_question(
                q_cand,
                source_lines=source_lines,
                requested_difficulty=req_diff,
                allowed_topics=topics_filter or (),
            )
            if not ok:
                llm_rejected += 1
                continue
            stem_key = re.sub(r"[^a-z0-9]", "", (q_cand.get("questionText") or "").lower())
            if not stem_key or stem_key in seen_stems:
                continue
            seen_stems.add(stem_key)
            validated_llm.append(q_cand)
            if len(validated_llm) >= qty:
                break

    warnings: List[str] = []
    rejected_total = llm_rejected

    if len(validated_llm) >= qty:
        selected = validated_llm[:qty]
        dist = dict(Counter(q.get("difficulty", "MEDIUM") for q in selected))
        generator_engine = "LLM_VALIDATED"
    else:
        # 2. Fill remaining (or all when no LLM key configured) via offline concept-grounded placement synthesizer
        needed = qty - len(validated_llm)
        combined_exclude = list(exclude_questions or []) + [q.get("questionText", "") for q in validated_llm]
        synth = synthesize_placement_questions(
            cleaned,
            subject=subject,
            quantity=needed,
            difficulty=req_diff,
            question_types=norm_types,
            marks_per_question=marks_per_question,
            active_topics=active_topics,
            source_lines=source_lines,
            exclude_questions=combined_exclude,
        )
        selected = validated_llm + synth["questions"]
        warnings.extend(synth["warnings"])
        rejected_total += synth["rejectedByQualityGate"]
        dist = dict(Counter(q.get("difficulty", "MEDIUM") for q in selected))
        generator_engine = "CONCEPT_SYNTHESIZER" if not validated_llm else "HYBRID_VALIDATED"

    if not selected:
        raise DocumentExtractionError(
            "Source material did not contain enough grounded concepts to generate valid "
            f"{req_diff} questions without copying slides verbatim."
        )

    # Attach technical diagrams where genuinely relevant (never breaks text/options)
    for q_obj in selected:
        diagram = generate_diagram_for_question(
            q_obj["questionText"],
            subject=subject,
            topic=q_obj.get("topic") or subject,
            force=False,
        )
        q_obj["requiresImage"] = diagram is not None
        if diagram is not None:
            q_obj["generatedImage"] = diagram

    return {
        "topics": active_topics,
        "sentenceCount": len(source_lines),
        "difficultyDistribution": dist,
        "warnings": warnings,
        "qualityReport": {
            "engine": generator_engine,
            "requestedQuantity": qty,
            "returnedQuantity": len(selected),
            "requestedDifficulty": req_diff,
            "difficultyDistribution": dist,
            "rejectedByQualityGate": rejected_total,
            "allPassedValidation": True,
        },
        "questions": selected,
    }
