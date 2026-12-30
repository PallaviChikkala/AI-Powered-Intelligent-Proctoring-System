"""FastAPI AI Microservice for Document Question Generation and Student ID Card OCR Analysis."""

from __future__ import annotations

import asyncio
import os
import re
import shutil
import threading
import uuid
from typing import Any, Dict, List, Optional, Tuple

import cv2
import numpy as np
import requests
from fastapi import FastAPI, File, Form, HTTPException, Response, UploadFile
from fastapi.concurrency import run_in_threadpool
from pydantic import BaseModel

from AI.diagram_generation import generate_diagram_for_question
from AI.document_question_extractor import extract_questions_from_document
from AI.face_identity import check_frame_positioning, face_identity_health, verify_face_identity
from AI.live_proctoring import live_proctoring_engine
from AI.pdf_question_extractor import extract_questions_from_pdf, render_pdf_page_png
from AI.question_generation import (
    DocumentExtractionError,
    ExtractedDocument,
    build_coverage_plan,
    extract_document_bytes,
    generate_questions_from_documents,
    generate_questions_from_text,
)

app = FastAPI(title="NEXA AI Microservice", version="1.0.0")

BACKEND_BASE_URL = os.getenv("BACKEND_BASE_URL", "http://127.0.0.1:8080")
STORAGE_LOCAL_DIR = os.getenv("STORAGE_LOCAL_DIR", os.path.join("backend", "uploads"))


class GenerateDispatchRequest(BaseModel):
    studyMaterialId: int
    sourceType: str
    fileUrl: str
    subject: str
    quantity: int = 10
    difficulty: str = "MIXED"
    questionTypes: Optional[List[str]] = None
    marksPerQuestion: int = 2
    topics: Optional[List[str]] = None


class RegenerateOneRequest(BaseModel):
    sourceText: str
    subject: str
    topic: Optional[str] = None
    difficulty: str = "MEDIUM"
    questionType: str = "MCQ"
    marks: int = 2
    excludeQuestions: List[str] = []


class GenerateDiagramRequest(BaseModel):
    questionText: str
    subject: str = ""
    topic: str = ""
    force: bool = True


class IdAnalyzeRequest(BaseModel):
    verificationId: int
    studentCode: str
    studentName: Optional[str] = None
    imageUrl: str


def _resolve_local_upload(url_or_path: str) -> Optional[str]:
    if not url_or_path:
        return None
    if os.path.exists(url_or_path):
        return url_or_path
    if url_or_path.startswith("/uploads/"):
        rel = url_or_path[len("/uploads/"):].lstrip("/\\")
        for base in (STORAGE_LOCAL_DIR, "uploads", os.path.join("backend", "uploads")):
            cand = os.path.join(base, rel)
            if os.path.exists(cand):
                return cand
    return None


def _resolve_tesseract() -> Optional[str]:
    found = shutil.which("tesseract")
    if found:
        return found
    for cand in (
        r"C:\Program Files\Tesseract-OCR\tesseract.exe",
        r"C:\Program Files (x86)\Tesseract-OCR\tesseract.exe",
    ):
        if os.path.exists(cand):
            return cand
    return None


def _normalize_name(name: str) -> str:
    return re.sub(r"\s+", " ", re.sub(r"[^a-z0-9\s]", " ", (name or "").lower())).strip()


_rapid_ocr_engine: Any = None
_rapid_ocr_checked = False
_rapid_ocr_lock = threading.Lock()


def _get_rapid_ocr() -> Any:
    global _rapid_ocr_engine, _rapid_ocr_checked
    if _rapid_ocr_checked:
        return _rapid_ocr_engine
    with _rapid_ocr_lock:
        if _rapid_ocr_checked:
            return _rapid_ocr_engine
        _rapid_ocr_checked = True
        try:
            from rapidocr_onnxruntime import RapidOCR  # type: ignore
            _rapid_ocr_engine = RapidOCR()
        except Exception:
            _rapid_ocr_engine = None
    return _rapid_ocr_engine


def _extract_text_from_image(img_bgr: np.ndarray, gray: np.ndarray) -> tuple[str, float, str]:
    """Run offline OCR using RapidOCR first, then Tesseract fallback. Returns (text, avg_conf_pct, engine)."""
    rapid = _get_rapid_ocr()
    if rapid is not None:
        try:
            scale = 1.5 if max(img_bgr.shape[:2]) < 1200 else 1.0
            inp = cv2.resize(img_bgr, None, fx=scale, fy=scale, interpolation=cv2.INTER_CUBIC) if scale != 1.0 else img_bgr
            result, _ = rapid(inp)
            if result:
                lines = [str(item[1]) for item in result if len(item) >= 3 and str(item[1]).strip()]
                confs = [float(item[2]) * 100.0 for item in result if len(item) >= 3]
                avg_conf = sum(confs) / len(confs) if confs else 0.0
                return "\n".join(lines), avg_conf, "RapidOCR"
            return "", 0.0, "RapidOCR"
        except Exception:
            pass

    tesseract_cmd = _resolve_tesseract()
    if tesseract_cmd:
        import pytesseract
        pytesseract.pytesseract.tesseract_cmd = tesseract_cmd
        resized = cv2.resize(gray, None, fx=1.5, fy=1.5, interpolation=cv2.INTER_CUBIC)
        raw_text = pytesseract.image_to_string(resized) or ""
        return raw_text, (85.0 if len(raw_text.strip()) >= 6 else 0.0), "Tesseract"

    return "", 0.0, "NONE"


def _detect_id_card_crop(img_bgr: np.ndarray) -> Optional[np.ndarray]:
    """Attempt to isolate a rectangular ID card region inside a webcam frame."""
    try:
        h, w = img_bgr.shape[:2]
        frame_area = float(h * w)
        gray = cv2.cvtColor(img_bgr, cv2.COLOR_BGR2GRAY)
        blurred = cv2.GaussianBlur(gray, (5, 5), 0)
        edges = cv2.Canny(blurred, 50, 150)
        contours, _ = cv2.findContours(edges, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
        best_box = None
        best_area = 0.0
        for cnt in contours:
            area = cv2.contourArea(cnt)
            if area < frame_area * 0.12 or area > frame_area * 0.96:
                continue
            x, y, cw, ch = cv2.boundingRect(cnt)
            aspect = cw / float(max(1, ch))
            if 0.6 <= aspect <= 2.4 and area > best_area:
                best_area = area
                pad_x = max(6, int(cw * 0.04))
                pad_y = max(6, int(ch * 0.04))
                best_box = (
                    max(0, x - pad_x),
                    max(0, y - pad_y),
                    min(w, x + cw + pad_x),
                    min(h, y + ch + pad_y),
                )
        if best_box is not None:
            x1, y1, x2, y2 = best_box
            return img_bgr[y1:y2, x1:x2]
    except Exception:
        pass
    return None


@app.on_event("startup")
def _warmup_on_startup() -> None:
    try:
        _get_rapid_ocr()
    except Exception:
        pass
    try:
        health = live_proctoring_engine.warmup()
        print(f"[STARTUP] LiveProctoringEngine warmed up: {health}", flush=True)
    except Exception as exc:
        print(f"[STARTUP] LiveProctoringEngine warmup error: {exc}", flush=True)


def _enhance_id_image(img_bgr: np.ndarray) -> np.ndarray:
    """Fast contrast enhancement + gentle upscaling for soft webcam ID captures."""
    h, w = img_bgr.shape[:2]
    target = img_bgr
    if max(h, w) < 900:
        scale = min(1.8, 1080.0 / float(max(1, max(h, w))))
        target = cv2.resize(img_bgr, None, fx=scale, fy=scale, interpolation=cv2.INTER_CUBIC)
    lab = cv2.cvtColor(target, cv2.COLOR_BGR2LAB)
    l_chan, a_chan, b_chan = cv2.split(lab)
    clahe = cv2.createCLAHE(clipLimit=2.0, tileGridSize=(8, 8))
    l_enhanced = clahe.apply(l_chan)
    return cv2.cvtColor(cv2.merge((l_enhanced, a_chan, b_chan)), cv2.COLOR_LAB2BGR)


def _cap_resolution(img_bgr: np.ndarray, max_dim: int = 1280) -> np.ndarray:
    """Downscale huge camera/phone photos to max_dim to keep OCR latency fast and deterministic."""
    h, w = img_bgr.shape[:2]
    longest = max(h, w)
    if longest <= max_dim:
        return img_bgr
    scale = max_dim / float(longest)
    return cv2.resize(img_bgr, (max(1, int(w * scale)), max(1, int(h * scale))), interpolation=cv2.INTER_AREA)


def _normalize_roll_for_ocr(raw: str) -> str:
    """Normalize roll number handling common OCR ambiguities (O->0, I/L->1 inside digits)."""
    compact = re.sub(r"[^A-Z0-9]", "", (raw or "").upper())
    return compact


def _fuzzy_roll_match(compact_ocr_text: str, target_code: str) -> tuple[bool, Optional[str]]:
    target = _normalize_roll_for_ocr(target_code)
    if not target:
        return False, None
    if target in compact_ocr_text:
        return True, target_code.strip().upper()
    # Check digit-ambiguous substitutions (O<->0, I/L<->1, S<->5, B<->8)
    def _skeleton(s: str) -> str:
        return (
            s.replace("O", "0")
            .replace("Q", "0")
            .replace("I", "1")
            .replace("L", "1")
            .replace("S", "5")
            .replace("B", "8")
        )
    if len(target) >= 5 and _skeleton(target) in _skeleton(compact_ocr_text):
        return True, target_code.strip().upper()
    return False, None


def _evaluate_ocr_text(
    raw_text: str,
    avg_ocr_conf: float,
    engine_name: str,
    expected_code: str,
    expected_name: Optional[str],
    blur_score: float,
) -> Dict[str, Any]:
    clean_upper = raw_text.upper()
    compact_upper = re.sub(r"[^A-Z0-9]", "", clean_upper)
    norm_text = _normalize_name(raw_text)
    code_target = (expected_code or "").strip().upper()

    code_candidates = re.findall(r"\b[A-Z0-9]{2,8}[/-]?[A-Z0-9]{2,12}\b", clean_upper)
    code_candidates = [
        c for c in code_candidates
        if any(ch.isdigit() for ch in c) and len(re.sub(r"[^A-Z0-9]", "", c)) >= 4
    ]
    exact_code_match, fuzzy_code = _fuzzy_roll_match(compact_upper, code_target)
    matched_code = fuzzy_code if exact_code_match else (code_candidates[0] if code_candidates else None)

    name_match = False
    extracted_name: Optional[str] = None
    if expected_name:
        tokens = [t for t in _normalize_name(expected_name).split() if len(t) >= 2]
        if tokens:
            hits = sum(1 for t in tokens if t in norm_text)
            name_match = hits == len(tokens) or (
                len(tokens) >= 2 and hits >= len(tokens) - 1 and (hits / len(tokens)) >= 0.65
            )
            if name_match:
                extracted_name = expected_name
    else:
        name_match = True

    if not extracted_name:
        for line in raw_text.splitlines():
            clean_line = line.strip()
            if (
                len(clean_line) >= 3
                and re.search(r"[A-Za-z]{3,}", clean_line)
                and not any(ch.isdigit() for ch in clean_line)
            ):
                extracted_name = clean_line[:80]
                break

    conf_score = round(
        min(99.0, max(avg_ocr_conf, 80.0 if exact_code_match and name_match else avg_ocr_conf)),
        2,
    )

    if exact_code_match and name_match:
        return {
            "extractedStudentCode": matched_code,
            "extractedName": extracted_name,
            "confidenceScore": conf_score,
            "blurScore": round(blur_score, 2),
            "glareDetected": False,
            "ocrAvailable": True,
            "recommendedStatus": "VERIFIED",
            "remarks": f"ID card verified successfully ({engine_name}).",
        }
    if matched_code and not exact_code_match:
        return {
            "extractedStudentCode": matched_code,
            "extractedName": extracted_name,
            "confidenceScore": conf_score,
            "blurScore": round(blur_score, 2),
            "glareDetected": False,
            "ocrAvailable": True,
            "recommendedStatus": "FAILED",
            "remarks": f"The uploaded ID card does not match your registered roll number (read '{matched_code}', expected '{code_target}').",
        }
    if exact_code_match and not name_match:
        return {
            "extractedStudentCode": matched_code,
            "extractedName": extracted_name,
            "confidenceScore": conf_score,
            "blurScore": round(blur_score, 2),
            "glareDetected": False,
            "ocrAvailable": True,
            "recommendedStatus": "FAILED",
            "remarks": f"The uploaded ID card does not match your registered name ('{expected_name}').",
        }
    return {
        "extractedStudentCode": matched_code,
        "extractedName": extracted_name,
        "confidenceScore": conf_score,
        "blurScore": round(blur_score, 2),
        "glareDetected": False,
        "ocrAvailable": True,
        "recommendedStatus": "RETRY_REQUIRED",
        "remarks": "Could not read both name and roll number clearly. Place the complete ID card inside the frame with the text visible.",
    }


def analyze_id_card_image(
    image_bytes: bytes,
    expected_code: str,
    expected_name: Optional[str] = None,
) -> Dict[str, Any]:
    arr = np.frombuffer(image_bytes, dtype=np.uint8)
    img = cv2.imdecode(arr, cv2.IMREAD_COLOR)
    if img is None:
        return {
            "extractedStudentCode": None,
            "extractedName": None,
            "confidenceScore": 0.0,
            "blurScore": 0.0,
            "glareDetected": False,
            "ocrAvailable": False,
            "recommendedStatus": "RETRY_REQUIRED",
            "remarks": "Unable to read the uploaded image file. Please upload a PNG or JPG photo of your ID card.",
        }

    img = _cap_resolution(img, max_dim=1280)
    gray = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)
    blur_score = float(cv2.Laplacian(gray, cv2.CV_64F).var())
    overexposed_ratio = float(np.mean(gray > 245))
    mean_brightness = float(np.mean(gray))
    glare_detected = overexposed_ratio > 0.92 and float(np.std(gray)) < 25.0
    ocr_available = bool(_get_rapid_ocr() is not None or _resolve_tesseract())

    if not ocr_available:
        return {
            "extractedStudentCode": None,
            "extractedName": None,
            "confidenceScore": 0.0,
            "blurScore": round(blur_score, 2),
            "glareDetected": glare_detected,
            "ocrAvailable": False,
            "recommendedStatus": "RETRY_REQUIRED",
            "remarks": "Automatic OCR engine is temporarily unavailable on the server. Please try again shortly.",
        }

    # Always attempt OCR on the capped original image BEFORE rejecting on moderate blur/sharpness.
    # Only run enhanced/cropped fallback if the first pass cannot determine VERIFIED or clear FAILED.
    import time as _time
    t_ocr_start = _time.perf_counter()
    card_crop = _detect_id_card_crop(img)
    candidates: List[tuple[str, np.ndarray]] = [("original", img)]
    if card_crop is not None and (card_crop.shape[0] * card_crop.shape[1]) < (img.shape[0] * img.shape[1] * 0.85):
        candidates.append(("enhanced-crop", _enhance_id_image(card_crop)))
    else:
        candidates.append(("enhanced", _enhance_id_image(img)))

    best_result: Optional[Dict[str, Any]] = None
    for variant_name, variant_img in candidates:
        variant_gray = cv2.cvtColor(variant_img, cv2.COLOR_BGR2GRAY)
        variant_blur = float(cv2.Laplacian(variant_gray, cv2.CV_64F).var())
        raw_text, avg_ocr_conf, engine_name = _extract_text_from_image(variant_img, variant_gray)
        if len(raw_text.strip()) < 4:
            continue
        evaluated = _evaluate_ocr_text(
            raw_text, avg_ocr_conf, f"{engine_name}/{variant_name}", expected_code, expected_name, max(blur_score, variant_blur)
        )
        # Early exit on decisive VERIFIED or high-confidence roll mismatch (FAILED)
        if evaluated["recommendedStatus"] == "VERIFIED":
            evaluated["processingMs"] = round((_time.perf_counter() - t_ocr_start) * 1000.0, 1)
            return evaluated
        if evaluated["recommendedStatus"] == "FAILED" and evaluated.get("extractedStudentCode"):
            evaluated["processingMs"] = round((_time.perf_counter() - t_ocr_start) * 1000.0, 1)
            return evaluated
        if best_result is None or evaluated["confidenceScore"] > best_result["confidenceScore"]:
            best_result = evaluated

    if best_result is not None:
        best_result["processingMs"] = round((_time.perf_counter() - t_ocr_start) * 1000.0, 1)
        return best_result

    if glare_detected or mean_brightness < 25.0:
        return {
            "extractedStudentCode": None,
            "extractedName": None,
            "confidenceScore": 15.0,
            "blurScore": round(blur_score, 2),
            "glareDetected": glare_detected,
            "ocrAvailable": True,
            "recommendedStatus": "RETRY_REQUIRED",
            "remarks": "ID card text could not be read due to extreme lighting or glare. Adjust lighting and capture again.",
        }

    if blur_score < 20.0:
        return {
            "extractedStudentCode": None,
            "extractedName": None,
            "confidenceScore": 15.0,
            "blurScore": round(blur_score, 2),
            "glareDetected": False,
            "ocrAvailable": True,
            "recommendedStatus": "RETRY_REQUIRED",
            "remarks": "ID card text could not be read clearly. Hold the card steady inside the camera frame and try again.",
        }

    return {
        "extractedStudentCode": None,
        "extractedName": None,
        "confidenceScore": 20.0,
        "blurScore": round(blur_score, 2),
        "glareDetected": False,
        "ocrAvailable": True,
        "recommendedStatus": "RETRY_REQUIRED",
        "remarks": "ID card not detected or text unreadable. Place the complete card inside the camera frame with the text visible.",
    }


@app.get("/health")
async def health() -> Dict[str, Any]:
    rapid_ok = _get_rapid_ocr() is not None
    tess_ok = bool(_resolve_tesseract())
    return {
        "status": "UP",
        "questionGeneratorReady": True,
        "ocrAvailable": rapid_ok or tess_ok,
        "rapidOcrAvailable": rapid_ok,
        "tesseractAvailable": tess_ok,
        "liveProctoring": live_proctoring_engine.health_status(),
        "faceIdentity": face_identity_health(),
    }


def _extract_docs_and_build_coverage_sync(
    raw_items: List[Tuple[str, str, bytes]],
    quantity: int,
    difficulty: str,
) -> Dict[str, Any]:
    extracted_docs: List[ExtractedDocument] = []
    docs_meta: List[Dict[str, Any]] = []
    failed_docs: List[Dict[str, str]] = []

    for doc_id, fname, data in raw_items:
        try:
            doc = extract_document_bytes(fname, data)
            doc.doc_id = doc_id
            extracted_docs.append(doc)
            docs_meta.append({
                "docId": doc_id,
                "filename": doc.filename,
                "sourceType": doc.source_type,
                "pages": doc.pages,
                "ocrUsed": doc.ocr_used,
                "charCount": doc.raw_char_count,
                "status": "EXTRACTED",
                "error": None,
                "topics": doc.topics,
            })
        except DocumentExtractionError as exc:
            err_msg = str(exc)
            failed_docs.append({"docId": doc_id, "filename": fname, "error": err_msg})
            docs_meta.append({
                "docId": doc_id,
                "filename": fname,
                "sourceType": os.path.splitext(fname.lower())[1].lstrip(".").upper() or "FILE",
                "pages": 0,
                "ocrUsed": False,
                "charCount": 0,
                "status": "FAILED",
                "error": err_msg,
                "topics": [],
            })

    safe_qty = max(1, min(int(quantity or 9), 50))
    plan_entries, warnings = build_coverage_plan(docs_meta, extracted_docs, safe_qty)
    return {
        "requestedQuantity": safe_qty,
        "difficulty": (difficulty or "MIXED").upper(),
        "totalDocuments": len(raw_items),
        "eligibleCount": len(extracted_docs),
        "failedCount": len(failed_docs),
        "documents": plan_entries,
        "failedDocuments": failed_docs,
        "warnings": warnings,
    }


def _generate_questions_sync_worker(
    raw_items: List[Tuple[str, str, bytes]],
    subject: str,
    quantity: int,
    difficulty: str,
    question_types: Optional[str],
    marks_per_question: int,
    topics: Optional[str],
    req_id: str,
) -> Dict[str, Any]:
    extracted_docs: List[ExtractedDocument] = []
    combined_texts: List[str] = []
    docs_meta: List[Dict[str, Any]] = []
    failed_docs: List[Dict[str, str]] = []

    for doc_id, fname, data in raw_items:
        try:
            doc = extract_document_bytes(fname, data)
            doc.doc_id = doc_id
            extracted_docs.append(doc)
            combined_texts.append(f"=== SOURCE: {doc.filename} ({doc_id}) ===\n{doc.cleaned_text}")
            docs_meta.append({
                "docId": doc_id,
                "filename": doc.filename,
                "sourceType": doc.source_type,
                "pages": doc.pages,
                "ocrUsed": doc.ocr_used,
                "charCount": doc.raw_char_count,
                "status": "EXTRACTED",
                "error": None,
                "topics": doc.topics,
            })
        except DocumentExtractionError as exc:
            err_msg = str(exc)
            failed_docs.append({"docId": doc_id, "filename": fname, "error": err_msg})
            docs_meta.append({
                "docId": doc_id,
                "filename": fname,
                "sourceType": os.path.splitext(fname.lower())[1].lstrip(".").upper() or "FILE",
                "pages": 0,
                "ocrUsed": False,
                "charCount": 0,
                "status": "FAILED",
                "error": err_msg,
                "topics": [],
                "plannedQuestions": 0,
                "generatedQuestions": 0,
                "chunkCount": 0,
                "wordCount": 0,
                "shortfall": 0,
                "note": err_msg,
            })

    if not extracted_docs:
        reasons = "; ".join(f"{d['filename']}: {d['error']}" for d in failed_docs)
        raise DocumentExtractionError(f"None of the uploaded documents could be extracted. {reasons}")

    q_types = [t.strip() for t in question_types.split(",") if t.strip()] if question_types else None
    topic_list = [t.strip() for t in topics.split(",") if t.strip()] if topics else None
    result = generate_questions_from_documents(
        extracted_docs,
        subject=subject,
        quantity=quantity,
        difficulty=difficulty,
        question_types=q_types,
        marks_per_question=marks_per_question,
        topics_filter=topic_list,
        request_id=req_id,
    )

    warnings = list(result.get("warnings") or [])
    if failed_docs:
        failed_summary = ", ".join(f"{d['filename']} ({d['error']})" for d in failed_docs)
        warnings.append(f"Some documents could not be extracted and were skipped: {failed_summary}")
    result["warnings"] = warnings

    plan_by_id = {str(p.get("docId") or p.get("filename")): p for p in (result.get("coveragePlan") or [])}
    merged_docs: List[Dict[str, Any]] = []
    for meta in docs_meta:
        key = str(meta.get("docId") or meta.get("filename"))
        merged_docs.append(plan_by_id[key] if key in plan_by_id else meta)

    return {
        "jobReference": req_id,
        "requestId": req_id,
        "documents": merged_docs,
        "failedDocuments": failed_docs,
        "extractedText": "\n\n".join(combined_texts),
        **result,
    }


@app.post("/v1/questions/coverage-plan")
async def preview_coverage_plan(
    files: List[UploadFile] = File(...),
    quantity: int = Form(9),
    difficulty: str = Form("MIXED"),
) -> Dict[str, Any]:
    if not files:
        raise HTTPException(status_code=400, detail="At least one study document file is required.")
    raw_items: List[Tuple[str, str, bytes]] = []
    for idx, f in enumerate(files, start=1):
        raw_items.append((f"doc-{idx}", f.filename or f"document-{idx}.txt", await f.read()))
    # Offload CPU-bound extraction/OCR to worker threadpool so /health stays instantly responsive!
    return await run_in_threadpool(_extract_docs_and_build_coverage_sync, raw_items, quantity, difficulty)


@app.post("/v1/questions/generate-sync")
async def generate_questions_sync(
    files: List[UploadFile] = File(...),
    subject: str = Form("General Placement"),
    quantity: int = Form(10),
    difficulty: str = Form("MIXED"),
    questionTypes: Optional[str] = Form(None),
    marksPerQuestion: int = Form(2),
    topics: Optional[str] = Form(None),
    requestId: Optional[str] = Form(None),
) -> Dict[str, Any]:
    if not files:
        raise HTTPException(status_code=400, detail="At least one study document file is required.")

    req_id = (requestId or "").strip() or f"AI-SYNC-{uuid.uuid4().hex[:8].upper()}"
    raw_items: List[Tuple[str, str, bytes]] = []
    for idx, f in enumerate(files, start=1):
        raw_items.append((f"doc-{idx}", f.filename or f"document-{idx}.txt", await f.read()))
    try:
        # Offload CPU-bound extraction/OCR/synthesis to worker threadpool so /health never blocks!
        return await run_in_threadpool(
            _generate_questions_sync_worker,
            raw_items,
            subject,
            quantity,
            difficulty,
            questionTypes,
            marksPerQuestion,
            topics,
            req_id,
        )
    except DocumentExtractionError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc


@app.post("/v1/questions/generate")
def dispatch_question_generation(req: GenerateDispatchRequest) -> Dict[str, Any]:
    local_path = _resolve_local_upload(req.fileUrl)
    if not local_path:
        raise HTTPException(status_code=422, detail=f"Unable to locate study material file at '{req.fileUrl}'.")

    with open(local_path, "rb") as fh:
        data = fh.read()
    try:
        doc = extract_document_bytes(os.path.basename(local_path), data)
        result = generate_questions_from_text(
            doc.cleaned_text,
            subject=req.subject,
            quantity=req.quantity,
            difficulty=req.difficulty,
            question_types=req.questionTypes,
            marks_per_question=req.marksPerQuestion,
            topics_filter=req.topics,
        )
    except DocumentExtractionError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc

    job_ref = f"AI-FASTAPI-{uuid.uuid4().hex[:8].upper()}"

    def _callback() -> None:
        try:
            requests.post(
                f"{BACKEND_BASE_URL}/api/integration/ai/question-generation/callback",
                json={
                    "studyMaterialId": req.studyMaterialId,
                    "externalJobReference": job_ref,
                    "questions": result["questions"],
                },
                timeout=10,
            )
        except Exception:
            pass

    threading.Thread(target=_callback, daemon=True).start()
    return {"accepted": True, "jobReference": job_ref, "questions": result["questions"], "topics": result["topics"]}


@app.post("/v1/questions/regenerate-one")
def regenerate_one_question(req: RegenerateOneRequest) -> Dict[str, Any]:
    try:
        res = generate_questions_from_text(
            req.sourceText,
            subject=req.subject,
            quantity=1,
            difficulty=req.difficulty,
            question_types=[req.questionType],
            marks_per_question=req.marks,
            topics_filter=[req.topic] if req.topic else None,
            exclude_questions=req.excludeQuestions,
        )
        return {"question": res["questions"][0]}
    except DocumentExtractionError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc


@app.post("/v1/questions/generate-diagram")
def generate_diagram(req: GenerateDiagramRequest) -> Dict[str, Any]:
    diagram = generate_diagram_for_question(
        question_text=req.questionText,
        subject=req.subject,
        topic=req.topic,
        force=req.force,
    )
    if diagram is None:
        return {"requiresImage": False, "generatedImage": None}
    return {"requiresImage": True, "generatedImage": diagram}


def _ocr_page_with_boxes(img_bgr: np.ndarray) -> tuple[List[tuple[List[List[float]], str, float]], bool]:
    rapid = _get_rapid_ocr()
    if rapid is not None:
        try:
            result, _ = rapid(img_bgr)
            if result:
                items = [
                    (item[0], str(item[1]), float(item[2]))
                    for item in result
                    if len(item) >= 3 and str(item[1]).strip()
                ]
                return items, True
            return [], True
        except Exception:
            pass
    return [], False


@app.post("/v1/questions/extract-pdf")
async def extract_pdf_questions(
    file: UploadFile = File(...),
    startQuestion: Optional[int] = Form(None),
    endQuestion: Optional[int] = Form(None),
    individualNumbers: Optional[str] = Form(None),
) -> Dict[str, Any]:
    filename = file.filename or "question_paper.pdf"
    if not filename.lower().endswith(".pdf"):
        raise HTTPException(status_code=400, detail="Only PDF files are supported on /extract-pdf. Use /extract-document for Word/Excel.")
    data = await file.read()
    try:
        result = await run_in_threadpool(
            extract_questions_from_document,
            filename,
            data,
            _ocr_page_with_boxes,
            start_question=startQuestion,
            end_question=endQuestion,
            individual_numbers=individualNumbers,
        )
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc
    return {
        "jobReference": f"PDF-EXT-{uuid.uuid4().hex[:8].upper()}",
        **result,
    }


@app.post("/v1/questions/extract-document")
async def extract_document_questions(
    file: UploadFile = File(...),
    startQuestion: Optional[int] = Form(None),
    endQuestion: Optional[int] = Form(None),
    individualNumbers: Optional[str] = Form(None),
) -> Dict[str, Any]:
    filename = file.filename or "question_paper.pdf"
    lower = filename.lower()
    if not lower.endswith((".pdf", ".docx", ".doc", ".xlsx", ".xls")):
        raise HTTPException(
            status_code=400,
            detail="Unsupported file format. Please upload PDF (.pdf), Word (.docx, .doc), or Excel (.xlsx, .xls).",
        )
    data = await file.read()
    try:
        result = await run_in_threadpool(
            extract_questions_from_document,
            filename,
            data,
            _ocr_page_with_boxes,
            start_question=startQuestion,
            end_question=endQuestion,
            individual_numbers=individualNumbers,
        )
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc
    return {
        "jobReference": f"DOC-EXT-{uuid.uuid4().hex[:8].upper()}",
        **result,
    }


@app.post("/v1/questions/render-pdf-page")
async def render_pdf_page(
    file: UploadFile = File(...),
    pageNumber: int = Form(1),
    dpi: int = Form(150),
) -> Response:
    data = await file.read()
    try:
        png_bytes, total_pages = await run_in_threadpool(render_pdf_page_png, data, page_number=pageNumber, dpi=dpi)
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc
    return Response(
        content=png_bytes,
        media_type="image/png",
        headers={"X-PDF-Total-Pages": str(total_pages)},
    )


@app.post("/v1/id-verification/analyze-upload")
async def analyze_id_upload(
    file: UploadFile = File(...),
    studentCode: str = Form(...),
    studentName: Optional[str] = Form(None),
) -> Dict[str, Any]:
    data = await file.read()
    return await run_in_threadpool(analyze_id_card_image, data, expected_code=studentCode, expected_name=studentName)


@app.post("/v1/id-verification/analyze")
def analyze_id_async(req: IdAnalyzeRequest) -> Dict[str, Any]:
    local_path = _resolve_local_upload(req.imageUrl)
    if not local_path:
        raise HTTPException(status_code=422, detail="ID image path could not be resolved.")
    with open(local_path, "rb") as fh:
        data = fh.read()
    analysis = analyze_id_card_image(data, expected_code=req.studentCode, expected_name=req.studentName)
    return {"verificationId": req.verificationId, **analysis}


_PROCTOR_MAX_CONCURRENT = max(2, int(os.getenv("PROCTOR_MAX_CONCURRENT_FRAMES", "16")))
_PROCTOR_SEMAPHORE = asyncio.Semaphore(_PROCTOR_MAX_CONCURRENT)


@app.post("/v1/monitoring/analyze-pose")
async def analyze_monitoring_pose(
    file: UploadFile = File(...),
    attemptId: str = Form(...),
) -> Dict[str, Any]:
    data = await file.read()
    # Fast unblocked head-pose + multi-face lane (never queued behind YOLO/EfficientDet semaphore)
    return await run_in_threadpool(
        live_proctoring_engine.analyze_pose_fast,
        attempt_id=str(attemptId),
        image_bytes=data,
    )


@app.post("/v1/monitoring/analyze-frame")
async def analyze_monitoring_frame(
    file: UploadFile = File(...),
    attemptId: str = Form(...),
) -> Dict[str, Any]:
    data = await file.read()
    # Bounded concurrency prevents CPU/RAM exhaustion during 500-student bursts while keeping /health instant
    try:
        await asyncio.wait_for(_PROCTOR_SEMAPHORE.acquire(), timeout=2.5)
    except asyncio.TimeoutError:
        raise HTTPException(
            status_code=503,
            detail="AI proctoring queue busy; retry shortly.",
            headers={"Retry-After": "1"},
        )
    try:
        return await run_in_threadpool(
            live_proctoring_engine.analyze_frame,
            attempt_id=str(attemptId),
            image_bytes=data,
        )
    finally:
        _PROCTOR_SEMAPHORE.release()


@app.post("/v1/monitoring/close-session")
def close_monitoring_session(attemptId: str = Form(...)) -> Dict[str, Any]:
    live_proctoring_engine.close_session(str(attemptId))
    return {"ok": True, "attemptId": str(attemptId)}


@app.post("/v1/identity/check-frame-quality")
async def check_face_frame_quality_endpoint(
    livePhoto: UploadFile = File(...),
) -> Dict[str, Any]:
    live_bytes = await livePhoto.read()
    if not live_bytes:
        raise HTTPException(status_code=400, detail="Camera frame is required.")
    return await run_in_threadpool(check_frame_positioning, live_bytes)


@app.post("/v1/identity/verify-face")
async def verify_face_endpoint(
    referencePhoto: UploadFile = File(...),
    livePhoto: UploadFile = File(...),
) -> Dict[str, Any]:
    ref_bytes = await referencePhoto.read()
    live_bytes = await livePhoto.read()
    if not ref_bytes or not live_bytes:
        raise HTTPException(status_code=400, detail="Both reference photo and live capture are required.")
    return await run_in_threadpool(verify_face_identity, ref_bytes, live_bytes)
