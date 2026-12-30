"""End-to-end latency, fault-isolation, deduplication, and calibration tests for AI proctoring."""

from __future__ import annotations

from pathlib import Path
from types import SimpleNamespace
import time

import cv2
import numpy as np
import pytest

from AI.live_proctoring import (
    LiveProctoringEngine,
    _SessionState,
    _deduplicate_distinct_faces,
    classify_head_pose,
    estimate_head_pose_angles,
)

EVIDENCE_DIR = Path(__file__).resolve().parent.parent / "backend" / "uploads" / "evidence"


@pytest.fixture(scope="module")
def shared_engine():
    eng = LiveProctoringEngine()
    eng.warmup()
    return eng


def _pt(x: float, y: float, z: float = 0.0):
    return SimpleNamespace(x=x, y=y, z=z)


def _make_face_box(x1: float, y1: float, x2: float, y2: float):
    """Build minimal 478-point landmark list spanning the given normalized rectangle."""
    pts = [_pt((x1 + x2) / 2.0, (y1 + y2) / 2.0) for _ in range(478)]
    pts[0] = _pt(x1, y1)
    pts[1] = _pt(x2, y2)
    return pts


def _make_landmarks(nose_x=0.5, nose_y=0.54, eye_l_y=0.40, eye_r_y=0.40):
    pts = [_pt(0.5, 0.5) for _ in range(478)]
    pts[1] = _pt(nose_x, nose_y)
    pts[10] = _pt(0.5, 0.25)
    pts[152] = _pt(0.5, 0.78)
    pts[33] = _pt(0.36, eye_l_y)
    pts[263] = _pt(0.64, eye_r_y)
    pts[61] = _pt(0.42, 0.66)
    pts[291] = _pt(0.58, 0.66)
    return pts


def test_deduplicate_distinct_faces_collapses_same_face_and_keeps_two_people():
    primary = _make_face_box(0.25, 0.20, 0.55, 0.65)
    duplicate_jitter = _make_face_box(0.27, 0.22, 0.56, 0.66)
    tiny_noise = _make_face_box(0.80, 0.80, 0.84, 0.85)
    second_person = _make_face_box(0.60, 0.22, 0.88, 0.64)

    kept_single = _deduplicate_distinct_faces([primary, duplicate_jitter, tiny_noise], 640, 480)
    assert len(kept_single) == 1, f"Duplicate/noise boxes must collapse to 1 face, got {len(kept_single)}"

    kept_two = _deduplicate_distinct_faces([primary, duplicate_jitter, second_person], 640, 480)
    assert len(kept_two) == 2, f"Two distinct people must stay 2 faces, got {len(kept_two)}"


def test_small_head_movements_stay_centered_while_turns_trigger_once_per_incident():
    eng = LiveProctoringEngine(head_pose_threshold_sec=1.5, incident_reset_sec=1.5)
    # Small natural head adjustments (±10 deg) MUST remain CENTER
    for yaw in (-10.0, -5.0, 0.0, 5.0, 10.0):
        res = classify_head_pose(yaw, 0.0, 0.0, yaw_threshold=eng.yaw_threshold_deg)
        assert res["direction"] == "CENTER"
        assert not res["headTurnLeft"] and not res["headTurnRight"]

    # Sustained left/right turn emits exactly ONE event id per continuous incident
    state = _SessionState(attempt_id="inc-test")
    eid1 = eng._claim_incident_event_id(state, "TURN_LEFT", now=1.0)
    eid2 = eng._claim_incident_event_id(state, "TURN_LEFT", now=2.0)
    assert eid1 is not None and eid2 is None
    # Single brief clear (< incident_reset_sec) must NOT re-arm the same incident
    eng._mark_incident_clear(state, "TURN_LEFT", now=2.5)
    assert eng._claim_incident_event_id(state, "TURN_LEFT", now=3.0) is None
    # Clearing for >= incident_reset_sec DOES re-arm cleanly
    eng._mark_incident_clear(state, "TURN_LEFT", now=4.0)
    eng._mark_incident_clear(state, "TURN_LEFT", now=5.6)
    assert eng._claim_incident_event_id(state, "TURN_LEFT", now=6.0) is not None


def test_single_detector_failure_does_not_disable_other_detectors(shared_engine):
    eng = shared_engine

    blank = np.full((480, 640, 3), 180, dtype=np.uint8)
    ok, buf = cv2.imencode(".jpg", blank, [int(cv2.IMWRITE_JPEG_QUALITY), 80])
    assert ok
    raw = buf.tobytes()

    # Simulate YOLOv8n crashing while EfficientDet & FaceLandmarker stay healthy
    orig_yolo = eng._yolo_detector

    class _BrokenYolo:
        available = True
        _edge_cursor = 0

        def detect_region(self, *args, **kwargs):
            raise RuntimeError("Simulated YOLO failure")

    try:
        eng._yolo_detector = _BrokenYolo()
        res = eng.analyze_frame("iso-yolo-fail", raw)
        assert res["ok"] is True
        assert res["detectionStatus"] != "UNAVAILABLE", "EfficientDet fallback must keep phoneDetection alive"
        assert res["moduleStatuses"]["phoneDetection"] == "ACTIVE"
        assert res["moduleStatuses"]["faceDetection"] in ("ACTIVE", "ALERT")
    finally:
        eng._yolo_detector = orig_yolo

    # Simulate FaceLandmarker crashing while object detectors stay healthy
    orig_face = eng._face_landmarker

    class _BrokenFace:
        def detect(self, *args, **kwargs):
            raise RuntimeError("Simulated FaceLandmarker failure")

    try:
        eng._face_landmarker = _BrokenFace()
        res = eng.analyze_frame("iso-face-fail", raw)
        assert res["ok"] is True
        assert res["moduleStatuses"]["phoneDetection"] == "ACTIVE"
    finally:
        eng._face_landmarker = orig_face


def test_real_evidence_images_detect_phone_head_turns_and_multiple_faces(shared_engine):
    if not EVIDENCE_DIR.exists():
        pytest.skip("No real evidence directory present")
    eng = shared_engine
    t_warm = time.perf_counter()
    h = eng.health_status()
    warmup_ms = round((time.perf_counter() - t_warm) * 1000.0, 1)
    assert h["status"] == "READY"

    phone_imgs = sorted(EVIDENCE_DIR.glob("*phone_detected*.jpg"))
    right_imgs = sorted(EVIDENCE_DIR.glob("*prolonged_looking_right*.jpg"))
    multi_imgs = sorted(EVIDENCE_DIR.glob("*multiple_faces*.jpg"))

    latencies = []
    for p in phone_imgs:
        raw = p.read_bytes()
        r1 = eng.analyze_frame(f"ev-ph-{p.stem}", raw)
        r2 = eng.analyze_frame(f"ev-ph-{p.stem}", raw)
        latencies.append(r1["inferenceDurationMs"])
        assert r2["detectionStatus"] == "CONFIRMED", f"Missed real phone in {p.name}: {r2}"
        assert r2["phoneDetected"] is True

    for p in right_imgs:
        raw = p.read_bytes()
        r = eng.analyze_frame(f"ev-rt-{p.stem}", raw)
        latencies.append(r["inferenceDurationMs"])
        if p.name == "cf001457_prolonged_looking_right_att31.jpg":
            # Visually verified frontal face (yaw=-8.6°): MUST remain CENTER (no false positive!)
            assert r["headPoseDirection"] == "CENTER", f"False right-turn on frontal frame {p.name}: {r['headPose']}"
        else:
            assert r["headPoseDirection"] == "RIGHT", f"Missed right turn in {p.name}: {r['headPose']}"

    for p in multi_imgs:
        raw = p.read_bytes()
        r1 = eng.analyze_frame(f"ev-mf-{p.stem}", raw)
        r2 = eng.analyze_frame(f"ev-mf-{p.stem}", raw)
        latencies.append(r1["inferenceDurationMs"])
        assert r2["faceCount"] >= 2, f"Missed multiple faces in {p.name}: faceCount={r2['faceCount']}"
        assert r2["faceStatus"] == "MULTIPLE_FACES"

    avg_ms = sum(latencies) / max(1, len(latencies))
    assert avg_ms < 600.0, f"Average frame latency too high: {avg_ms:.1f}ms (warmup={warmup_ms}ms)"


def test_lighting_changes_do_not_trigger_false_phone_or_multi_face(shared_engine):
    if not EVIDENCE_DIR.exists():
        pytest.skip("No real evidence directory present")
    sample = EVIDENCE_DIR / "5b5e7185_prolonged_looking_right_att28.jpg"
    if not sample.exists():
        pytest.skip("Sample single-person no-phone image not found")

    eng = shared_engine
    bgr = cv2.imread(str(sample))
    variants = [
        ("dark", np.clip(bgr.astype(np.float32) * 0.65, 0, 255).astype(np.uint8)),
        ("bright", np.clip(bgr.astype(np.float32) * 1.25 + 15, 0, 255).astype(np.uint8)),
        ("noisy", np.clip(bgr.astype(np.float32) + np.random.default_rng(7).normal(0, 8, bgr.shape), 0, 255).astype(np.uint8)),
    ]
    for name, img in variants:
        ok, buf = cv2.imencode(".jpg", img, [int(cv2.IMWRITE_JPEG_QUALITY), 80])
        assert ok
        raw = buf.tobytes()
        r1 = eng.analyze_frame(f"light-{name}", raw)
        r2 = eng.analyze_frame(f"light-{name}", raw)
        assert r2["detectionStatus"] == "NO_PHONE", f"False phone on {name}: {r2}"
        assert r2["faceStatus"] != "MULTIPLE_FACES", f"False multi-face on {name}: {r2}"
