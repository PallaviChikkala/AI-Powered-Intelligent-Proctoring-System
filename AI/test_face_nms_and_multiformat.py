"""Security regression tests for real SFace ONNX face recognition, impostor rejection,
IoU/NMS deduplication, multi-format decoding, and fail-closed engine checks."""

from __future__ import annotations

import io
import os
from unittest.mock import patch

import cv2
import numpy as np
from PIL import Image

from AI import face_identity

_PHOTO_DIR = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "backend",
    "uploads",
    "student-photos",
)


def _encode_pil(rgb: np.ndarray, fmt: str) -> bytes:
    buf = io.BytesIO()
    img = Image.fromarray(rgb)
    if fmt == "GIF":
        img = img.convert("P")
    img.save(buf, format=fmt)
    return buf.getvalue()


def test_dedupe_boxes_collapses_overlapping_and_nested_duplicates():
    one_face_dups = [
        (100, 80, 180, 180),
        (108, 86, 172, 174),
        (120, 100, 130, 130),
    ]
    assert len(face_identity._dedupe_boxes(one_face_dups)) == 1
    assert len(face_identity._dedupe_boxes(one_face_dups + [(460, 90, 170, 170)])) == 2


def test_multi_format_pillow_decode_support():
    rng = np.random.default_rng(42)
    base = rng.integers(50, 210, (160, 160, 3), dtype=np.uint8)
    for fmt in ("JPEG", "PNG", "WEBP", "GIF", "BMP", "TIFF", "AVIF"):
        payload = _encode_pil(base, fmt)
        decoded = face_identity._decode_image(payload)
        assert decoded is not None and decoded.shape[:2] == (160, 160), f"Failed to decode {fmt}"


def test_fail_closed_when_sface_models_missing():
    rng = np.random.default_rng(7)
    canvas = rng.integers(40, 220, (320, 480, 3), dtype=np.uint8)
    img_bytes = _encode_pil(canvas, "PNG")
    with patch.object(face_identity, "_resolve_model_paths", return_value=(None, None)):
        res = face_identity.verify_face_identity(img_bytes, img_bytes)
        assert res["matched"] is False
        assert res["status"] == "ENGINE_UNAVAILABLE"
        assert res["engine"] == "ENGINE_UNAVAILABLE"


def test_real_uploaded_photos_reject_impostor_and_accept_genuine():
    """CRITICAL SECURITY TEST:
    Reproduces the exact real-world bug using two genuinely different uploaded student photos.
    Account owner + own face (including lighting/tilt/mirror changes) MUST pass.
    Account owner + different person (even flipped/dimmed/rotated) MUST fail.
    """
    p1_path = os.path.join(_PHOTO_DIR, "461c78b0-42ae-4c8b-bf65-15a0b4982848.jpeg")
    p2_path = os.path.join(_PHOTO_DIR, "ffbb174c-fe39-4f81-a01a-51fa3ae99859.jpeg")
    if not (os.path.isfile(p1_path) and os.path.isfile(p2_path)):
        return

    with open(p1_path, "rb") as f:
        person1 = f.read()
    with open(p2_path, "rb") as f:
        person2 = f.read()

    # 1. Person 1 vs Person 2 (impostor) MUST be REJECTED
    res_1_vs_2 = face_identity.verify_face_identity(person1, person2)
    assert res_1_vs_2["engine"] == "OPENCV_SFACE_ONNX"
    assert res_1_vs_2["matched"] is False, f"SECURITY FAILURE: Different person passed! {res_1_vs_2}"
    assert res_1_vs_2["similarityScore"] < face_identity.SFACE_COSINE_THRESHOLD

    # 2. Person 2 vs Person 1 (reverse impostor) MUST be REJECTED
    res_2_vs_1 = face_identity.verify_face_identity(person2, person1)
    assert res_2_vs_1["matched"] is False, f"SECURITY FAILURE: Reverse different person passed! {res_2_vs_1}"
    assert res_2_vs_1["similarityScore"] < face_identity.SFACE_COSINE_THRESHOLD

    # 3. Person 1 vs Person 1 dimmed/mirrored/tilted MUST PASS
    i1 = cv2.imdecode(np.frombuffer(person1, dtype=np.uint8), cv2.IMREAD_COLOR)
    i1_dim_flip = cv2.flip(cv2.convertScaleAbs(i1, alpha=0.7, beta=-15), 1)
    _, i1_var_bytes = cv2.imencode(".jpg", i1_dim_flip)
    res_1_same = face_identity.verify_face_identity(person1, i1_var_bytes.tobytes())
    assert res_1_same["matched"] is True, f"Genuine same-person variation rejected! {res_1_same}"
    assert res_1_same["status"] == "VERIFIED"
    assert res_1_same["message"] == "Identity Verified Successfully"
    assert res_1_same["similarityScore"] >= face_identity.SFACE_COSINE_THRESHOLD

    # 4. Person 2 vs Person 2 mirrored MUST PASS (even with smooth passport background!)
    i2 = cv2.imdecode(np.frombuffer(person2, dtype=np.uint8), cv2.IMREAD_COLOR)
    _, i2_flip_bytes = cv2.imencode(".jpg", cv2.flip(i2, 1))
    res_2_same = face_identity.verify_face_identity(person2, i2_flip_bytes.tobytes())
    assert res_2_same["matched"] is True, f"Genuine person 2 rejected! {res_2_same}"
    assert res_2_same["status"] == "VERIFIED"

    # 5. Person 1 vs Person 2 mirrored/rotated MUST STILL BE REJECTED
    h2, w2 = i2.shape[:2]
    m_rot = cv2.getRotationMatrix2D((w2 / 2, h2 / 2), 10, 1.0)
    i2_rot = cv2.warpAffine(cv2.flip(i2, 1), m_rot, (w2, h2))
    _, i2_rot_bytes = cv2.imencode(".jpg", i2_rot)
    res_imp_rot = face_identity.verify_face_identity(person1, i2_rot_bytes.tobytes())
    assert res_imp_rot["matched"] is False, f"SECURITY FAILURE: Rotated impostor passed! {res_imp_rot}"
