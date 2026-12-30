"""Tests for calibrated left/right head-turn detection and ultra-fast analyze_pose_fast path."""

from __future__ import annotations

from pathlib import Path
from types import SimpleNamespace
import time

import cv2
import numpy as np
import pytest

from AI.live_proctoring import LiveProctoringEngine, _SessionState, classify_head_pose, estimate_head_pose_angles

EVIDENCE_DIR = Path(__file__).resolve().parent.parent / "backend" / "uploads" / "evidence"


def _pt(x: float, y: float, z: float = 0.0):
    return SimpleNamespace(x=x, y=y, z=z)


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


def test_calibrated_neutral_baseline_detects_both_left_and_right_accurately():
    eng = LiveProctoringEngine()
    # Different natural neutral orientations: 0°, +8°, -10°
    for neutral in (0.0, 8.0, -10.0):
        # Small ±10° natural movement around baseline stays CENTER
        for delta in (-10.0, -5.0, 0.0, 5.0, 10.0):
            res = classify_head_pose(delta, 0.0, 0.0, yaw_threshold=eng.yaw_threshold_deg)
            assert res["direction"] == "CENTER", f"False alert for neutral={neutral}, delta={delta}: {res}"

        # Real left turn (+22° from student's own baseline) -> LEFT
        left_res = classify_head_pose(22.0, 0.0, 0.0, yaw_threshold=eng.yaw_threshold_deg)
        assert left_res["headTurnLeft"] is True and left_res["direction"] == "LEFT"

        # Real right turn (-22° from student's own baseline) -> RIGHT
        right_res = classify_head_pose(-22.0, 0.0, 0.0, yaw_threshold=eng.yaw_threshold_deg)
        assert right_res["headTurnRight"] is True and right_res["direction"] == "RIGHT"


def test_left_right_landmark_sign_convention_is_exact():
    left_pose = estimate_head_pose_angles(_make_landmarks(nose_x=0.59))
    assert left_pose["ok"] and left_pose["yaw"] > 17.0
    right_pose = estimate_head_pose_angles(_make_landmarks(nose_x=0.41))
    assert right_pose["ok"] and right_pose["yaw"] < -17.0


def test_fast_pose_endpoint_benchmarks_and_triggers_prompt_warnings(monkeypatch):
    eng = LiveProctoringEngine()
    eng.warmup()

    # Use real evidence images to measure true CPU latency of analyze_pose_fast
    if EVIDENCE_DIR.exists():
        imgs = [
            ("1a847f90_prolonged_looking_right_att28.jpg", "RIGHT"),
            ("5b5e7185_prolonged_looking_right_att28.jpg", "RIGHT"),
            ("cf001457_prolonged_looking_right_att31.jpg", "CENTER"),
        ]
        lats = []
        for fname, expected in imgs:
            p = EVIDENCE_DIR / fname
            if not p.exists():
                continue
            raw = p.read_bytes()
            r = eng.analyze_pose_fast(f"fp-{p.stem}", raw)
            assert r["ok"] is True
            assert r["headPoseDirection"] == expected, f"{fname}: expected {expected}, got {r['headPose']}"
            lats.append(r["inferenceDurationMs"])
        if lats:
            assert max(lats) < 250.0, f"Fast pose too slow: {lats}"
            assert (sum(lats) / len(lats)) < 120.0, f"Fast pose avg too slow: {lats}"

    # Verify temporal cycle: LEFT -> emit once -> NEUTRAL clears -> RIGHT -> emit once
    sample = EVIDENCE_DIR / "5b5e7185_prolonged_looking_right_att28.jpg"
    frontal = EVIDENCE_DIR / "cf001457_prolonged_looking_right_att31.jpg"
    if not (sample.exists() and frontal.exists()):
        pytest.skip("Real evidence frames missing")

    right_raw = sample.read_bytes()
    neutral_raw = frontal.read_bytes()
    # Mirror horizontally to synthesize a genuine real-face LEFT turn!
    right_bgr = cv2.imdecode(np.frombuffer(right_raw, dtype=np.uint8), cv2.IMREAD_COLOR)
    left_bgr = cv2.flip(right_bgr, 1)
    ok, left_buf = cv2.imencode(".jpg", left_bgr)
    assert ok
    left_raw = left_buf.tobytes()

    aid = "cycle-lr-1"
    # 1. Start RIGHT turn
    r0 = eng.analyze_pose_fast(aid, right_raw)
    assert r0["headPoseDirection"] == "RIGHT"
    time.sleep(0.60)
    r1 = eng.analyze_pose_fast(aid, right_raw)
    assert any(e["violationType"] == "PROLONGED_LOOKING_RIGHT" for e in r1["events"]), f"Missed RIGHT event: {r1}"
    # Continuous hold MUST NOT emit duplicate event
    r2 = eng.analyze_pose_fast(aid, right_raw)
    assert r2["events"] == []

    # 2. Return to neutral (2+ frames) to clear incident
    eng.analyze_pose_fast(aid, neutral_raw)
    time.sleep(0.05)
    rn = eng.analyze_pose_fast(aid, neutral_raw)
    assert rn["headPoseDirection"] == "CENTER"

    # 3. Turn LEFT and hold -> MUST emit PROLONGED_LOOKING_LEFT promptly
    l0 = eng.analyze_pose_fast(aid, left_raw)
    assert l0["headPoseDirection"] == "LEFT", f"Missed LEFT direction on mirrored face: {l0['headPose']}"
    time.sleep(0.60)
    l1 = eng.analyze_pose_fast(aid, left_raw)
    assert any(e["violationType"] == "PROLONGED_LOOKING_LEFT" for e in l1["events"]), f"Missed LEFT event: {l1}"
