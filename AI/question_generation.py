"""Document extraction, readability validation, and grounded question synthesis."""

from __future__ import annotations

import io
import os
import re
import shutil
from collections import Counter
from dataclasses import dataclass
from typing import Any, Dict, List, Optional, Sequence, Tuple

import docx
from pypdf import PdfReader

from AI.diagram_generation import generate_diagram_for_question


STOPWORDS = {
    "about", "above", "after", "again", "against", "among", "another", "because",
    "before", "being", "below", "between", "could", "during", "every", "first",
    "found", "further", "great", "however", "important", "include", "including",
    "instead", "large", "later", "least", "never", "other", "should", "since",
    "small", "some", "state", "still", "study", "system", "systems", "their",
    "there", "these", "thing", "those", "three", "through", "under", "until",
    "using", "value", "values", "where", "which", "while", "within", "without",
    "would", "allows", "based", "called", "common", "defined", "example", "used",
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


def _clean_text(raw: str) -> str:
    text = raw.replace("\r\n", "\n").replace("\r", "\n")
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
    try:
        reader = PdfReader(io.BytesIO(data))
    except Exception as exc:
        raise DocumentExtractionError(f"Unable to parse PDF '{filename}': {exc}") from exc

    page_texts: List[str] = []
    ocr_used = False
    for page in reader.pages:
        try:
            txt = page.extract_text() or ""
        except Exception:
            txt = ""
        if txt.strip():
            page_texts.append(txt)

    combined = "\n".join(page_texts).strip()
    if len(combined) >= 80:
        return combined, len(reader.pages), False

    # OCR fallback for scanned PDF images embedded in pages
    tesseract_cmd = _resolve_tesseract_cmd()
    if tesseract_cmd:
        try:
            import pytesseract
            from PIL import Image

            pytesseract.pytesseract.tesseract_cmd = tesseract_cmd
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
    return combined, len(reader.pages), ocr_used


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
                parts.append(" — ".join(dict.fromkeys(row_vals)))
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
        if 4 <= len(line) <= 72 and not line.endswith(".") and re.match(r"^[A-Z0-9#].*", line):
            clean_h = re.sub(r"^[\d.#\s-]+", "", line).strip()
            if len(clean_h.split()) >= 1 and len(clean_h) >= 3:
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


def _split_sentences(text: str) -> List[str]:
    raw_sentences = re.split(r"(?<=[.!?])\s+|\n+", text)
    sentences: List[str] = []
    seen = set()
    for s in raw_sentences:
        s_clean = re.sub(r"\s+", " ", s).strip()
        words = s_clean.split()
        if len(words) < 6 or len(words) > 65:
            continue
        key = re.sub(r"[^a-z0-9]", "", s_clean.lower())
        if key not in seen:
            seen.add(key)
            sentences.append(s_clean)
    return sentences


def _pick_key_terms(sentence: str, corpus_terms: List[str]) -> List[str]:
    tokens = re.findall(r"\b[A-Za-z][A-Za-z0-9_-]{3,}\b", sentence)
    candidates = [t for t in tokens if t.lower() not in STOPWORDS]
    # Prefer terms that are capitalized or appear repeatedly in corpus
    scored = sorted(
        dict.fromkeys(candidates),
        key=lambda t: (1 if t[0].isupper() else 0, corpus_terms.count(t.lower()), len(t)),
        reverse=True,
    )
    return scored


def _pick_distractors(correct: str, pool: Sequence[str], count: int = 3) -> List[str]:
    distractors: List[str] = []
    seen = {correct.lower()}
    for item in pool:
        clean = item.strip(" .,:;")
        if len(clean) < 3 or clean.lower() in seen:
            continue
        seen.add(clean.lower())
        distractors.append(clean)
        if len(distractors) >= count:
            break
    fallback = [
        "Linear Sequential Scan",
        "Static Unindexed Cache",
        "Unbounded Recursive Polling",
        "Synchronous Blocking Lock",
    ]
    for fb in fallback:
        if len(distractors) >= count:
            break
        if fb.lower() not in seen:
            seen.add(fb.lower())
            distractors.append(fb)
    return distractors[:count]


def _difficulty_for_index(requested: str, idx: int) -> str:
    req = (requested or "MIXED").upper()
    if req in ("EASY", "MEDIUM", "HARD"):
        return req
    cycle = ("EASY", "MEDIUM", "HARD")
    return cycle[idx % len(cycle)]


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
    sentences = _split_sentences(cleaned)
    if len(sentences) < 2:
        raise DocumentExtractionError(
            "Source material does not have enough well-formed sentences to generate meaningful questions."
        )

    extracted_topics = extract_topics(cleaned)
    if topics_filter:
        active_topics = [t.strip() for t in topics_filter if t and t.strip()] or extracted_topics
        filtered_sentences = [
            s for s in sentences if any(t.lower() in s.lower() for t in active_topics)
        ]
        if len(filtered_sentences) >= 2:
            sentences = filtered_sentences
    else:
        active_topics = extracted_topics

    allowed_types = [
        t.upper()
        for t in (question_types or ["MCQ", "CHECKBOXES", "TRUE_FALSE", "SHORT_ANSWER", "PARAGRAPH"])
    ]
    normalized_types: List[str] = []
    for t in allowed_types:
        if t in ("MCQ", "MULTIPLE_CHOICE"):
            normalized_types.append("MCQ")
        elif t in ("CHECKBOXES", "MULTIPLE_SELECT"):
            normalized_types.append("CHECKBOXES")
        elif t in ("TRUE_FALSE",):
            normalized_types.append("TRUE_FALSE")
        elif t in ("SHORT_ANSWER",):
            normalized_types.append("SHORT_ANSWER")
        elif t in ("PARAGRAPH", "LONG_ANSWER", "THEORY"):
            normalized_types.append("PARAGRAPH")
    if not normalized_types:
        normalized_types = ["MCQ"]

    corpus_terms = [
        w.lower() for w in re.findall(r"\b[A-Za-z][A-Za-z0-9_-]{3,}\b", cleaned) if w.lower() not in STOPWORDS
    ]
    term_pool = [w.capitalize() for w, _ in Counter(corpus_terms).most_common(40)]

    excluded_stems = {re.sub(r"[^a-z0-9]", "", q.lower()) for q in (exclude_questions or [])}
    generated: List[Dict[str, Any]] = []
    qty = max(1, min(int(quantity or 5), 50))

    attempt = 0
    max_attempts = qty * 6
    while len(generated) < qty and attempt < max_attempts:
        sent = sentences[attempt % len(sentences)]
        q_type = normalized_types[len(generated) % len(normalized_types)]
        q_diff = _difficulty_for_index(difficulty, len(generated))
        topic = active_topics[attempt % len(active_topics)] if active_topics else subject
        terms = _pick_key_terms(sent, corpus_terms)
        anchor = terms[0] if terms else topic
        attempt += 1

        q_obj: Optional[Dict[str, Any]] = None

        if q_type == "MCQ":
            if not terms:
                continue
            masked = re.sub(rf"\b{re.escape(anchor)}\b", "______", sent, count=1)
            q_text = (
                f"According to the provided material on {topic}, which concept best completes the statement: "
                f"\"{masked}\""
            )
            distractors = _pick_distractors(anchor, term_pool, 3)
            raw_opts = [anchor] + distractors
            rotate = attempt % len(raw_opts)
            ordered = raw_opts[rotate:] + raw_opts[:rotate]
            labels = ["A", "B", "C", "D"]
            q_obj = {
                "subject": subject,
                "topic": topic,
                "difficulty": q_diff,
                "questionType": "MCQ",
                "questionText": q_text,
                "explanation": f"Derived from source statement: \"{sent}\"",
                "marks": marks_per_question,
                "options": [
                    {
                        "optionLabel": labels[i],
                        "optionText": ordered[i],
                        "isCorrect": ordered[i].lower() == anchor.lower(),
                        "sortOrder": i,
                    }
                    for i in range(4)
                ],
            }

        elif q_type == "CHECKBOXES":
            correct_terms = list(dict.fromkeys(terms[:2]))
            if len(correct_terms) < 2:
                correct_terms = _pick_distractors("", term_pool, 2)
            distractors = _pick_distractors(
                correct_terms[0],
                [t for t in term_pool if t.lower() not in {c.lower() for c in correct_terms}],
                2,
            )
            ordered = [correct_terms[0], distractors[0], correct_terms[1], distractors[1]]
            labels = ["A", "B", "C", "D"]
            q_obj = {
                "subject": subject,
                "topic": topic,
                "difficulty": q_diff,
                "questionType": "CHECKBOXES",
                "questionText": f"Select ALL key concepts directly referenced in the following {topic} excerpt: \"{sent}\"",
                "explanation": f"Both '{correct_terms[0]}' and '{correct_terms[1]}' appear directly in the extracted source sentence.",
                "marks": marks_per_question,
                "options": [
                    {
                        "optionLabel": labels[i],
                        "optionText": ordered[i],
                        "isCorrect": ordered[i].lower() in {c.lower() for c in correct_terms},
                        "sortOrder": i,
                    }
                    for i in range(4)
                ],
            }

        elif q_type == "TRUE_FALSE":
            make_true = (attempt % 2 == 1)
            statement = sent
            if not make_true and terms:
                replacement = _pick_distractors(anchor, term_pool, 1)[0]
                statement = re.sub(rf"\b{re.escape(anchor)}\b", replacement, sent, count=1)
                if statement == sent:
                    make_true = True
            q_obj = {
                "subject": subject,
                "topic": topic,
                "difficulty": q_diff,
                "questionType": "TRUE_FALSE",
                "questionText": f"True or False ({topic}): {statement}",
                "explanation": f"Source reference states: \"{sent}\"",
                "marks": marks_per_question,
                "correctBooleanAnswer": make_true,
                "options": [
                    {"optionLabel": "True", "optionText": "True", "isCorrect": make_true, "sortOrder": 0},
                    {"optionLabel": "False", "optionText": "False", "isCorrect": not make_true, "sortOrder": 1},
                ],
            }

        elif q_type == "SHORT_ANSWER":
            expected = sent if len(sent) <= 220 else (sent[:217] + "...")
            kw = ", ".join(terms[:4]) if terms else topic
            q_obj = {
                "subject": subject,
                "topic": topic,
                "difficulty": q_diff,
                "questionType": "SHORT_ANSWER",
                "questionText": f"Briefly explain the role or definition of {anchor} in the context of {topic}.",
                "explanation": f"Expected answer should mention: {kw}.",
                "marks": marks_per_question,
                "expectedAnswer": expected,
                "markingRubric": f"Award full marks for accurately stating the concept around {anchor} ({kw}).",
                "keywords": kw,
                "options": [],
            }

        elif q_type == "PARAGRAPH":
            idx_in_list = sentences.index(sent)
            context_slice = sentences[idx_in_list : min(len(sentences), idx_in_list + 2)]
            expected = " ".join(context_slice)
            kw = ", ".join(terms[:5]) if terms else topic
            q_obj = {
                "subject": subject,
                "topic": topic,
                "difficulty": q_diff,
                "questionType": "PARAGRAPH",
                "questionText": f"Provide a detailed explanation discussing {topic} and specifically addressing {anchor} based on the uploaded material.",
                "explanation": f"Key grading concepts: {kw}.",
                "marks": max(marks_per_question, 4),
                "expectedAnswer": expected,
                "markingRubric": f"Evaluate depth, accuracy, and coverage of keywords: {kw}.",
                "keywords": kw,
                "options": [],
            }

        if not q_obj:
            continue

        stem_key = re.sub(r"[^a-z0-9]", "", q_obj["questionText"].lower())
        if stem_key in excluded_stems:
            continue
        excluded_stems.add(stem_key)
        diagram = generate_diagram_for_question(q_obj["questionText"], subject=subject, topic=topic, force=False)
        q_obj["requiresImage"] = diagram is not None
        if diagram is not None:
            q_obj["generatedImage"] = diagram
        generated.append(q_obj)

    if not generated:
        raise DocumentExtractionError("Unable to synthesize distinct questions from the provided document content.")

    return {
        "topics": active_topics,
        "sentenceCount": len(sentences),
        "questions": generated,
    }
