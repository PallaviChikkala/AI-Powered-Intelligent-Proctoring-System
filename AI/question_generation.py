"""Mode B: Study-material analysis and original placement question generation.

Strictly separated from Mode A (exact question-paper extraction).
Uploaded documents are treated solely as INTERNAL reference material and are
never quoted or referenced inside generated examination questions.
"""

from __future__ import annotations

import io
import json
import os
import re
import shutil
from collections import Counter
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


def extract_document_bytes(filename: str, data: bytes) -> ExtractedDocument:
    if not data:
        raise DocumentExtractionError(f"Uploaded file '{filename}' is empty.")
    ext = os.path.splitext(filename.lower())[1]
    ocr_used = False
    if ext == ".pdf":
        raw_text, pages, ocr_used = _extract_pdf_bytes(data, filename)
        source_type = "PDF"
    elif ext in (".docx", ".doc"):
        if ext == ".doc":
            raise DocumentExtractionError("Legacy binary .doc format is not supported; please upload .docx, .pdf, or .txt.")
        raw_text, pages = _extract_docx_bytes(data, filename)
        source_type = "DOCX"
    elif ext == ".txt":
        raw_text, pages = _extract_txt_bytes(data, filename)
        source_type = "TXT"
    else:
        raise DocumentExtractionError(f"Unsupported document extension '{ext}'. Supported: PDF, DOCX, TXT.")

    cleaned = _clean_text(raw_text)
    if len(cleaned.split()) < 15:
        raise DocumentExtractionError(f"Document '{filename}' failed minimum readability validation.")

    topics = extract_topics(cleaned)
    return ExtractedDocument(
        filename=filename,
        source_type=source_type,
        pages=pages,
        raw_char_count=len(raw_text),
        ocr_used=ocr_used,
        cleaned_text=cleaned,
        topics=topics,
    )


def extract_topics(text: str, limit: int = 8) -> List[str]:
    headings: List[str] = []
    for line in text.split("\n"):
        clean_h = re.sub(r"^[•✔\d.#\s-]+", "", line).strip()
        if (
            4 <= len(clean_h) <= 44
            and len(clean_h.split()) <= 5
            and not clean_h.endswith((".", ",", ";"))
            and "(" not in clean_h
            and re.match(r"^[A-Z]", clean_h)
            and not clean_h.lower().startswith(("a ", "an ", "the ", "in ", "note "))
        ):
            headings.append(clean_h)

    words = re.findall(r"\b[A-Za-z][A-Za-z0-9_-]{3,}\b", text)
    freq = Counter(w.lower() for w in words if w.lower() not in STOPWORDS)
    ranked_words = [w.capitalize() for w, _ in freq.most_common(limit * 2)]

    seen = set()
    result: List[str] = []
    for cand in headings + ranked_words:
        key = cand.lower()
        if key not in seen:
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
