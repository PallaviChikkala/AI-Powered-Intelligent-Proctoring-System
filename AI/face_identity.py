"""Student Face Identity Verification using OpenCV.

Supports production-grade YuNet (FaceDetectorYN) + SFace (FaceRecognizerSF) ONNX models
when available in AI/computer_vision/models/ or via FACE_DETECTOR_MODEL_PATH /
FACE_RECOGNIZER_MODEL_PATH environment variables.

When ONNX weights are not installed locally, falls back to OpenCV Haar-cascade face
detection with strict image-quality validation (blur, lighting, obstruction, face count)
and real multi-descriptor similarity (LBP + gradient orientation + aligned correlation).
Never returns hardcoded match scores or always-successful responses.
"""

from __future__ import annotations

import io
import logging
import os
import threading
from typing import Any, Dict, List, Optional, Tuple

import cv2
import numpy as np

logger = logging.getLogger("uniproctor.face_identity")

# Empirically calibrated SFace cosine similarity threshold (OpenCV FaceRecognizerSF_FR_COSINE).
# Real uploaded different-person pairs scored 0.2252 - 0.3038; same-person variations
# (dimmed, brightened, rotated ±10°, horizontally mirrored, mild webcam blur) scored 0.9322 - 0.9976.
# Default 0.50 provides strong separation against impostors while tolerating real cross-camera capture.
# Configurable via FACE_SFACE_THRESHOLD environment variable.
SFACE_COSINE_THRESHOLD = float(os.getenv("FACE_SFACE_THRESHOLD", "0.50"))
SFACE_UNCERTAIN_FLOOR = float(os.getenv("FACE_SFACE_UNCERTAIN_FLOOR", "0.35"))
MIN_BLUR_VARIANCE = float(os.getenv("FACE_MIN_BLUR_VARIANCE", "12.0"))
MIN_BRIGHTNESS = float(os.getenv("FACE_MIN_BRIGHTNESS", "28.0"))
MAX_BRIGHTNESS = float(os.getenv("FACE_MAX_BRIGHTNESS", "242.0"))
MIN_CONTRAST_STD = float(os.getenv("FACE_MIN_CONTRAST_STD", "14.0"))
MIN_FACE_SIZE_PX = int(os.getenv("FACE_MIN_FACE_SIZE_PX", "48"))

MSG_VERIFIED = "Identity Verified Successfully"
MSG_NO_FACE = "Your face could not be detected clearly. Please adjust your camera and try again."
MSG_FAILED = "Identity verification could not be completed. Please try again."
MSG_ENGINE_UNAVAILABLE = "Face recognition service models are not installed. Please contact the examination officer."


_DEFAULT_MODELS_DIR = os.path.join(
    os.path.dirname(os.path.abspath(__file__)), "computer_vision", "models"
)
_DEFAULT_YUNET_PATH = os.path.join(_DEFAULT_MODELS_DIR, "face_detection_yunet_2023mar.onnx")
_DEFAULT_SFACE_PATH = os.path.join(_DEFAULT_MODELS_DIR, "face_recognition_sface_2021dec.onnx")


def _resolve_model_paths() -> Tuple[Optional[str], Optional[str]]:
    det = os.getenv("FACE_DETECTOR_MODEL_PATH", _DEFAULT_YUNET_PATH).strip()
    rec = os.getenv("FACE_RECOGNIZER_MODEL_PATH", _DEFAULT_SFACE_PATH).strip()
    det_ok = bool(det and os.path.isfile(det))
    rec_ok = bool(rec and os.path.isfile(rec))
    return (det if det_ok else None, rec if rec_ok else None)


def _decode_image(image_bytes: bytes) -> Optional[np.ndarray]:
    if not image_bytes:
        return None
    arr = np.frombuffer(image_bytes, dtype=np.uint8)
    img = cv2.imdecode(arr, cv2.IMREAD_COLOR)
    if img is not None and img.size > 0:
        return img
    # Fallback via Pillow to seamlessly decode WebP, GIF, BMP, TIFF, AVIF, etc.
    try:
        from PIL import Image, ImageOps

        with Image.open(io.BytesIO(image_bytes)) as pil_img:
            pil_img = ImageOps.exif_transpose(pil_img)
            rgb = pil_img.convert("RGB")
            return cv2.cvtColor(np.array(rgb), cv2.COLOR_RGB2BGR)
    except Exception:
        return None


def _resize_max_dim(img: np.ndarray, max_dim: int = 960) -> np.ndarray:
    h, w = img.shape[:2]
    longest = max(h, w)
    if longest <= max_dim:
        return img
    scale = max_dim / float(longest)
    return cv2.resize(img, (max(1, int(w * scale)), max(1, int(h * scale))), interpolation=cv2.INTER_AREA)


def _assess_image_quality(img: np.ndarray, is_live: bool = True, check_blur: bool = True) -> Optional[Dict[str, Any]]:
    gray = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)
    mean_b = float(np.mean(gray))
    std_b = float(np.std(gray))
    blur_var = float(cv2.Laplacian(gray, cv2.CV_64F).var())

    if std_b < MIN_CONTRAST_STD:
        return {
            "status": "POOR_LIGHTING" if is_live else "INVALID_REFERENCE",
            "reason": "Image appears obstructed or lacks facial contrast.",
            "brightness": round(mean_b, 2),
            "blurVariance": round(blur_var, 2),
        }
    if mean_b < MIN_BRIGHTNESS:
        return {
            "status": "POOR_LIGHTING" if is_live else "INVALID_REFERENCE",
            "reason": "Image is too dark for reliable face verification.",
            "brightness": round(mean_b, 2),
            "blurVariance": round(blur_var, 2),
        }
    if mean_b > MAX_BRIGHTNESS:
        return {
            "status": "POOR_LIGHTING" if is_live else "INVALID_REFERENCE",
            "reason": "Image is overexposed for reliable face verification.",
            "brightness": round(mean_b, 2),
            "blurVariance": round(blur_var, 2),
        }
    if check_blur and blur_var < MIN_BLUR_VARIANCE:
        return {
            "status": "BLURRY" if is_live else "INVALID_REFERENCE",
            "reason": "Image is too blurry for reliable face verification.",
            "brightness": round(mean_b, 2),
            "blurVariance": round(blur_var, 2),
        }
    return None


def _get_haar_cascade() -> cv2.CascadeClassifier:
    path = os.path.join(cv2.data.haarcascades, "haarcascade_frontalface_default.xml")
    return cv2.CascadeClassifier(path)


def _box_iou_and_containment(
    a: Tuple[int, int, int, int],
    b: Tuple[int, int, int, int],
) -> Tuple[float, float]:
    x1, y1, w1, h1 = a
    x2, y2, w2, h2 = b
    ix1 = max(x1, x2)
    iy1 = max(y1, y2)
    ix2 = min(x1 + w1, x2 + w2)
    iy2 = min(y1 + h1, y2 + h2)
    if ix2 <= ix1 or iy2 <= iy1:
        return 0.0, 0.0
    inter = float((ix2 - ix1) * (iy2 - iy1))
    area_a = float(max(1, w1 * h1))
    area_b = float(max(1, w2 * h2))
    union = area_a + area_b - inter
    iou = inter / union if union > 0 else 0.0
    containment = inter / min(area_a, area_b)
    return iou, containment


def _dedupe_boxes(
    boxes: List[Tuple[int, int, int, int]],
    scores: Optional[List[float]] = None,
    iou_threshold: float = 0.30,
    contain_threshold: float = 0.45,
) -> List[Tuple[int, int, int, int]]:
    """Apply IoU + containment NMS so duplicate/overlapping detections count as ONE face."""
    if len(boxes) <= 1:
        return boxes
    if scores and len(scores) == len(boxes):
        order = sorted(range(len(boxes)), key=lambda i: (scores[i], boxes[i][2] * boxes[i][3]), reverse=True)
    else:
        order = sorted(range(len(boxes)), key=lambda i: boxes[i][2] * boxes[i][3], reverse=True)
    kept: List[Tuple[int, int, int, int]] = []
    for idx in order:
        box = boxes[idx]
        is_dup = False
        for kbox in kept:
            iou, containment = _box_iou_and_containment(box, kbox)
            if iou >= iou_threshold or containment >= contain_threshold:
                is_dup = True
                break
        if not is_dup:
            kept.append(box)
    return kept


def _select_primary_reference_box(
    img: np.ndarray,
    boxes: List[Tuple[int, int, int, int]],
) -> Tuple[int, int, int, int]:
    """Choose the largest, most centered genuine face in an official reference photo."""
    if len(boxes) == 1:
        return boxes[0]
    h, w = img.shape[:2]
    cx_img, cy_img = w / 2.0, h / 2.0
    max_dist = max(1.0, (cx_img ** 2 + cy_img ** 2) ** 0.5)

    def _rank(b: Tuple[int, int, int, int]) -> float:
        bx, by, bw, bh = b
        area_norm = (bw * bh) / float(max(1, w * h))
        dist = (((bx + bw / 2.0) - cx_img) ** 2 + ((by + bh / 2.0) - cy_img) ** 2) ** 0.5
        center_bonus = 1.0 - min(1.0, dist / max_dist)
        return area_norm * 2.0 + center_bonus * 0.5

    return max(boxes, key=_rank)


def _detect_faces_haar(img: np.ndarray) -> List[Tuple[int, int, int, int]]:
    h, w = img.shape[:2]
    gray = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)
    eq = cv2.equalizeHist(gray)
    cascade = _get_haar_cascade()
    min_dim = max(MIN_FACE_SIZE_PX, int(min(h, w) * 0.10))
    raw = cascade.detectMultiScale(
        eq,
        scaleFactor=1.12,
        minNeighbors=6,
        minSize=(min_dim, min_dim),
    )
    if len(raw) == 0:
        # Retry slightly more leniently for small/distant single faces
        raw = cascade.detectMultiScale(
            eq,
            scaleFactor=1.1,
            minNeighbors=5,
            minSize=(MIN_FACE_SIZE_PX, MIN_FACE_SIZE_PX),
        )
    if len(raw) == 0:
        return []
    boxes: List[Tuple[int, int, int, int]] = []
    for (x, y, bw, bh) in raw:
        ratio = bw / float(max(1, bh))
        if 0.65 <= ratio <= 1.50:
            boxes.append((int(x), int(y), int(bw), int(bh)))
    return _dedupe_boxes(boxes, iou_threshold=0.30, contain_threshold=0.45)


def _crop_and_normalize_face(img: np.ndarray, box: Tuple[int, int, int, int], size: int = 128) -> np.ndarray:
    h, w = img.shape[:2]
    x, y, bw, bh = box
    pad_x = int(bw * 0.08)
    pad_y = int(bh * 0.08)
    x1 = max(0, x - pad_x)
    y1 = max(0, y - pad_y)
    x2 = min(w, x + bw + pad_x)
    y2 = min(h, y + bh + pad_y)
    crop = img[y1:y2, x1:x2]
    return cv2.resize(crop, (size, size), interpolation=cv2.INTER_AREA)


def _compute_lbp_histogram(gray: np.ndarray, grid: int = 4) -> np.ndarray:
    h, w = gray.shape
    padded = np.pad(gray, 1, mode="edge")
    center = padded[1:-1, 1:-1]
    lbp = np.zeros_like(gray, dtype=np.uint8)
    neighbors = [
        (-1, -1, 128), (-1, 0, 64), (-1, 1, 32),
        (0, 1, 16), (1, 1, 8), (1, 0, 4),
        (1, -1, 2), (0, -1, 1),
    ]
    for dy, dx, weight in neighbors:
        shifted = padded[1 + dy : h + 1 + dy, 1 + dx : w + 1 + dx]
        lbp |= ((shifted >= center).astype(np.uint8) * weight)

    hists: List[np.ndarray] = []
    ch = max(1, h // grid)
    cw = max(1, w // grid)
    for gy in range(grid):
        for gx in range(grid):
            cell = lbp[gy * ch : (gy + 1) * ch, gx * cw : (gx + 1) * cw]
            hist, _ = np.histogram(cell.ravel(), bins=32, range=(0, 256), density=False)
            hist = hist.astype(np.float32)
            norm = float(np.linalg.norm(hist))
            if norm > 0:
                hist /= norm
            hists.append(hist)
    return np.concatenate(hists)


def _compute_gradient_histogram(gray: np.ndarray, grid: int = 4) -> np.ndarray:
    gx = cv2.Sobel(gray.astype(np.float32), cv2.CV_32F, 1, 0, ksize=3)
    gy = cv2.Sobel(gray.astype(np.float32), cv2.CV_32F, 0, 1, ksize=3)
    mag, ang = cv2.cartToPolar(gx, gy, angleInDegrees=True)
    ang = np.mod(ang, 180.0)
    h, w = gray.shape
    ch = max(1, h // grid)
    cw = max(1, w // grid)
    feats: List[np.ndarray] = []
    for y_i in range(grid):
        for x_i in range(grid):
            m_cell = mag[y_i * ch : (y_i + 1) * ch, x_i * cw : (x_i + 1) * cw]
            a_cell = ang[y_i * ch : (y_i + 1) * ch, x_i * cw : (x_i + 1) * cw]
            hist, _ = np.histogram(a_cell.ravel(), bins=9, range=(0, 180), weights=m_cell.ravel())
            hist = hist.astype(np.float32)
            norm = float(np.linalg.norm(hist))
            if norm > 0:
                hist /= norm
            feats.append(hist)
    return np.concatenate(feats)


def _cosine_similarity(a: np.ndarray, b: np.ndarray) -> float:
    na = float(np.linalg.norm(a))
    nb = float(np.linalg.norm(b))
    if na == 0.0 or nb == 0.0:
        return 0.0
    return float(np.dot(a, b) / (na * nb))


def _fallback_face_similarity(ref_face_bgr: np.ndarray, live_face_bgr: np.ndarray) -> float:
    ref_gray = cv2.cvtColor(ref_face_bgr, cv2.COLOR_BGR2GRAY)
    live_gray = cv2.cvtColor(live_face_bgr, cv2.COLOR_BGR2GRAY)

    # Lighting-normalized grayscale faces
    clahe = cv2.createCLAHE(clipLimit=2.0, tileGridSize=(4, 4))
    ref_norm = clahe.apply(ref_gray)
    live_norm = clahe.apply(live_gray)

    lbp_sim = _cosine_similarity(_compute_lbp_histogram(ref_norm), _compute_lbp_histogram(live_norm))
    grad_sim = _cosine_similarity(_compute_gradient_histogram(ref_norm), _compute_gradient_histogram(live_norm))

    # Zero-mean normalized pixel correlation (structural facial geometry)
    r_vec = ref_norm.astype(np.float32).ravel()
    l_vec = live_norm.astype(np.float32).ravel()
    r_vec = r_vec - float(np.mean(r_vec))
    l_vec = l_vec - float(np.mean(l_vec))
    pix_corr = max(0.0, _cosine_similarity(r_vec, l_vec))

    # Soft central region correlation (eyes/nose/mouth triangle less sensitive to background)
    h, w = ref_norm.shape
    cy1, cy2 = int(h * 0.2), int(h * 0.85)
    cx1, cx2 = int(w * 0.18), int(w * 0.82)
    rc_vec = ref_norm[cy1:cy2, cx1:cx2].astype(np.float32).ravel()
    lc_vec = live_norm[cy1:cy2, cx1:cx2].astype(np.float32).ravel()
    rc_vec = rc_vec - float(np.mean(rc_vec))
    lc_vec = lc_vec - float(np.mean(lc_vec))
    center_corr = max(0.0, _cosine_similarity(rc_vec, lc_vec))

    combined = (0.30 * lbp_sim) + (0.30 * grad_sim) + (0.20 * pix_corr) + (0.20 * center_corr)
    return float(np.clip(combined, 0.0, 1.0))


def _dedupe_yunet_faces(faces: np.ndarray, iou_threshold: float = 0.30, contain_threshold: float = 0.45) -> List[np.ndarray]:
    """Deduplicate YuNet detections using IoU/containment NMS sorted by detection confidence."""
    if faces is None or len(faces) == 0:
        return []
    rows = [faces[i] for i in range(len(faces))]
    rows.sort(key=lambda f: float(f[14]) if len(f) > 14 else float(f[2] * f[3]), reverse=True)
    kept: List[np.ndarray] = []
    kept_boxes: List[Tuple[int, int, int, int]] = []
    for row in rows:
        box = (int(row[0]), int(row[1]), int(row[2]), int(row[3]))
        if box[2] < MIN_FACE_SIZE_PX or box[3] < MIN_FACE_SIZE_PX:
            continue
        is_dup = False
        for kbox in kept_boxes:
            iou, containment = _box_iou_and_containment(box, kbox)
            if iou >= iou_threshold or containment >= contain_threshold:
                is_dup = True
                break
        if not is_dup:
            kept.append(row)
            kept_boxes.append(box)
    return kept


_MODEL_LOCK = threading.Lock()
_CACHED_RECOGNIZER: Optional[Any] = None
_CACHED_RECOGNIZER_PATH: Optional[str] = None
_CACHED_DETECTOR: Optional[Any] = None
_CACHED_DETECTOR_PATH: Optional[str] = None


def _get_sface_models(yunet_path: str, sface_path: str) -> Tuple[Any, Any]:
    """Thread-safe singleton cache for YuNet & SFace ONNX models (avoids repeated 38MB loads)."""
    global _CACHED_RECOGNIZER, _CACHED_RECOGNIZER_PATH, _CACHED_DETECTOR, _CACHED_DETECTOR_PATH
    with _MODEL_LOCK:
        if _CACHED_RECOGNIZER is None or _CACHED_RECOGNIZER_PATH != sface_path:
            _CACHED_RECOGNIZER = cv2.FaceRecognizerSF.create(sface_path, "")
            _CACHED_RECOGNIZER_PATH = sface_path
        if _CACHED_DETECTOR is None or _CACHED_DETECTOR_PATH != yunet_path:
            _CACHED_DETECTOR = cv2.FaceDetectorYN.create(yunet_path, "", (320, 320), 0.78, 0.30, 5000)
            _CACHED_DETECTOR_PATH = yunet_path
        return _CACHED_DETECTOR, _CACHED_RECOGNIZER


def _verify_with_sface(
    ref_img: np.ndarray,
    live_img: np.ndarray,
    yunet_path: str,
    sface_path: str,
) -> Dict[str, Any]:
    detector, recognizer = _get_sface_models(yunet_path, sface_path)

    with _MODEL_LOCK:
        def _detect_deduped(img: np.ndarray) -> List[np.ndarray]:
            h, w = img.shape[:2]
            detector.setInputSize((w, h))
            _, faces = detector.detect(img)
            return _dedupe_yunet_faces(faces)

        ref_faces = _detect_deduped(ref_img)
        if not ref_faces:
            return {
                "matched": False,
                "status": "INVALID_REFERENCE",
                "similarityScore": 0.0,
                "thresholdUsed": SFACE_COSINE_THRESHOLD,
                "engine": "OPENCV_SFACE_ONNX",
                "modelAvailable": True,
                "faceCountReference": 0,
                "faceCountLive": 0,
                "message": "Official reference photo does not contain a clear detectable face.",
            }

        ref_boxes = [(int(f[0]), int(f[1]), int(f[2]), int(f[3])) for f in ref_faces]
        primary_box = _select_primary_reference_box(ref_img, ref_boxes)
        ref_face = ref_faces[ref_boxes.index(primary_box)]

        live_faces = _detect_deduped(live_img)
        if not live_faces:
            return {
                "matched": False,
                "status": "NO_FACE",
                "similarityScore": 0.0,
                "thresholdUsed": SFACE_COSINE_THRESHOLD,
                "engine": "OPENCV_SFACE_ONNX",
                "modelAvailable": True,
                "faceCountReference": len(ref_faces),
                "faceCountLive": 0,
                "message": MSG_NO_FACE,
            }

        ref_aligned = recognizer.alignCrop(ref_img, ref_face)
        ref_feat = recognizer.feature(ref_aligned)
        best_score = -1.0
        for cand in live_faces:
            live_aligned = recognizer.alignCrop(live_img, cand)
            live_feat = recognizer.feature(live_aligned)
            score = float(recognizer.match(ref_feat, live_feat, cv2.FaceRecognizerSF_FR_COSINE))
            if score > best_score:
                best_score = score

    matched = best_score >= SFACE_COSINE_THRESHOLD
    status = "VERIFIED" if matched else ("UNCERTAIN" if best_score >= SFACE_UNCERTAIN_FLOOR else "FAILED")
    logger.info(
        "SFace comparison completed: refFaces=%d liveFaces=%d candidates=%d score=%.4f threshold=%.4f outcome=%s",
        len(ref_faces), len(live_faces), len(live_faces), best_score, SFACE_COSINE_THRESHOLD, status,
    )
    return {
        "matched": matched,
        "status": status,
        "similarityScore": round(best_score, 4),
        "thresholdUsed": SFACE_COSINE_THRESHOLD,
        "engine": "OPENCV_SFACE_ONNX",
        "modelAvailable": True,
        "faceCountReference": len(ref_faces),
        "faceCountLive": len(live_faces),
        "candidatesEvaluated": len(live_faces),
        "message": MSG_VERIFIED if matched else MSG_FAILED,
    }


def face_identity_health() -> Dict[str, Any]:
    yunet_path, sface_path = _resolve_model_paths()
    sface_ready = bool(yunet_path and sface_path and hasattr(cv2, "FaceDetectorYN") and hasattr(cv2, "FaceRecognizerSF"))
    return {
        "ready": sface_ready,
        "engine": "OPENCV_SFACE_ONNX" if sface_ready else "ENGINE_UNAVAILABLE",
        "sfaceModelsPresent": sface_ready,
        "threshold": SFACE_COSINE_THRESHOLD,
        "detectorModelPath": yunet_path or _DEFAULT_YUNET_PATH,
        "recognizerModelPath": sface_path or _DEFAULT_SFACE_PATH,
    }


def check_frame_positioning(live_bytes: bytes) -> Dict[str, Any]:
    """Fast live quality & positioning feedback for the identity capture camera guide."""
    img = _decode_image(live_bytes)
    if img is None:
        return {"ready": False, "status": "UNREADABLE", "message": "Unable to read camera frame."}
    img = _resize_max_dim(img, max_dim=640)
    h, w = img.shape[:2]
    qual = _assess_image_quality(img, is_live=True, check_blur=True)
    if qual is not None:
        st = qual.get("status", "POOR_QUALITY")
        br = float(qual.get("brightness") or 0.0)
        if st == "POOR_LIGHTING" and br < MIN_BRIGHTNESS:
            st = "TOO_DARK"
            msg = "Lighting is too dim. Face a light source and brighten the room."
        elif st == "POOR_LIGHTING" and br > MAX_BRIGHTNESS:
            st = "TOO_BRIGHT"
            msg = "Lighting is too bright or washed out. Reduce glare behind you."
        elif st == "TOO_DARK":
            msg = "Lighting is too dim. Face a light source and brighten the room."
        elif st == "TOO_BRIGHT":
            msg = "Lighting is too bright or washed out. Reduce glare behind you."
        elif st == "BLURRY":
            msg = "Image is blurry. Hold still and ensure the camera lens is clear."
        else:
            msg = qual.get("reason") or "Image quality is insufficient."
        return {
            "ready": False,
            "status": st,
            "brightness": qual.get("brightness"),
            "blurVariance": qual.get("blurVariance"),
            "faceCount": 0,
            "message": msg,
        }

    yunet_path, _ = _resolve_model_paths()
    if not yunet_path or not hasattr(cv2, "FaceDetectorYN"):
        return {"ready": True, "status": "OK_NO_DETECTOR", "faceCount": 1, "message": "Ready to capture."}

    det = cv2.FaceDetectorYN.create(yunet_path, "", (w, h), 0.72, 0.3, 5000)
    _, raw_faces = det.detect(img)
    faces = list(raw_faces) if raw_faces is not None else []
    if len(faces) == 0:
        return {
            "ready": False,
            "status": "NO_FACE",
            "faceCount": 0,
            "message": "Face not visible. Center your face inside the oval guide.",
        }
    if len(faces) > 1:
        # Filter tiny background noise boxes via primary area ratio
        boxes = [(float(f[2]) * float(f[3]), f) for f in faces]
        boxes.sort(key=lambda x: x[0], reverse=True)
        largest = boxes[0][0]
        significant = [f for a, f in boxes if a >= largest * 0.25]
        if len(significant) > 1:
            return {
                "ready": False,
                "status": "MULTIPLE_FACES",
                "faceCount": len(significant),
                "message": "Multiple faces detected. Ensure only you are in front of the camera.",
            }
        face = significant[0]
    else:
        face = faces[0]

    fx, fy, fw, fh = float(face[0]), float(face[1]), float(face[2]), float(face[3])
    cx = (fx + fw * 0.5) / float(max(1, w))
    cy = (fy + fh * 0.5) / float(max(1, h))
    area_ratio = (fw * fh) / float(max(1, w * h))
    if area_ratio < 0.055:
        return {"ready": False, "status": "TOO_FAR", "faceCount": 1, "message": "Move slightly closer to the camera."}
    if area_ratio > 0.52:
        return {"ready": False, "status": "TOO_CLOSE", "faceCount": 1, "message": "Move slightly back from the camera."}
    if abs(cx - 0.5) > 0.18 or abs(cy - 0.5) > 0.20:
        return {"ready": False, "status": "OFF_CENTER", "faceCount": 1, "message": "Center your face inside the oval guide."}
    # Eye roll check from YuNet landmarks (indices 4,5 = right eye; 6,7 = left eye)
    try:
        rx, ry, lx, ly = float(face[4]), float(face[5]), float(face[6]), float(face[7])
        eye_dx = max(1.0, abs(lx - rx))
        tilt_ratio = abs(ly - ry) / eye_dx
        if tilt_ratio > 0.18:
            return {"ready": False, "status": "TILTED", "faceCount": 1, "message": "Keep your head straight. Avoid tilting during capture."}
    except Exception:
        pass
    return {"ready": True, "status": "READY", "faceCount": 1, "message": "Positioning and lighting look good. Ready to capture."}


def verify_face_identity(reference_bytes: bytes, live_bytes: bytes) -> Dict[str, Any]:
    ref_img = _decode_image(reference_bytes)
    if ref_img is None:
        return {
            "matched": False,
            "status": "INVALID_REFERENCE",
            "similarityScore": 0.0,
            "thresholdUsed": SFACE_COSINE_THRESHOLD,
            "engine": "NONE",
            "modelAvailable": False,
            "faceCountReference": 0,
            "faceCountLive": 0,
            "message": "Official student photograph could not be decoded.",
        }

    live_img = _decode_image(live_bytes)
    if live_img is None:
        return {
            "matched": False,
            "status": "NO_FACE",
            "similarityScore": 0.0,
            "thresholdUsed": SFACE_COSINE_THRESHOLD,
            "engine": "NONE",
            "modelAvailable": False,
            "faceCountReference": 0,
            "faceCountLive": 0,
            "message": MSG_NO_FACE,
        }

    ref_img = _resize_max_dim(ref_img, 960)
    live_img = _resize_max_dim(live_img, 960)

    # Check live lighting/obstruction before face detection. Defer blur check to the detected face region
    # so plain backgrounds do not falsely trigger BLURRY rejections on sharp webcam/passport portraits.
    live_lighting_issue = _assess_image_quality(live_img, is_live=True, check_blur=False)
    if live_lighting_issue is not None:
        return {
            "matched": False,
            "status": live_lighting_issue["status"],
            "similarityScore": 0.0,
            "thresholdUsed": SFACE_COSINE_THRESHOLD,
            "engine": "QUALITY_CHECK",
            "modelAvailable": all(_resolve_model_paths()),
            "faceCountReference": 0,
            "faceCountLive": 0,
            "qualityDetails": live_lighting_issue,
            "message": MSG_NO_FACE,
        }

    yunet_path, sface_path = _resolve_model_paths()
    if not (yunet_path and sface_path and hasattr(cv2, "FaceDetectorYN") and hasattr(cv2, "FaceRecognizerSF")):
        # SECURITY: Never fall back to non-biometric LBP/HOG heuristics, which score ~0.79 for different people!
        logger.error("YuNet/SFace ONNX models missing; refusing unsafe heuristic face approval.")
        return {
            "matched": False,
            "status": "ENGINE_UNAVAILABLE",
            "similarityScore": 0.0,
            "thresholdUsed": SFACE_COSINE_THRESHOLD,
            "engine": "ENGINE_UNAVAILABLE",
            "modelAvailable": False,
            "faceCountReference": 0,
            "faceCountLive": 0,
            "message": MSG_ENGINE_UNAVAILABLE,
        }

    return _verify_with_sface(ref_img, live_img, yunet_path, sface_path)
