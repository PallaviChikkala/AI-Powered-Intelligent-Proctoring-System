"""Tests for live identity capture positioning/quality guidance (no unlimited-retakes logic)."""

from __future__ import annotations

import cv2
import numpy as np

from AI.face_identity import check_frame_positioning


def test_frame_positioning_rejects_dark_and_bright_frames():
    dark = np.full((360, 480, 3), 10, dtype=np.uint8)
    ok, buf = cv2.imencode(".jpg", dark)
    assert ok
    res_dark = check_frame_positioning(buf.tobytes())
    assert res_dark["ready"] is False
    assert res_dark["status"] == "TOO_DARK"

    bright = np.full((360, 480, 3), 252, dtype=np.uint8)
    ok, buf = cv2.imencode(".jpg", bright)
    assert ok
    res_bright = check_frame_positioning(buf.tobytes())
    assert res_bright["ready"] is False
    assert res_bright["status"] == "TOO_BRIGHT"


def test_frame_positioning_rejects_empty_scene_without_face():
    # Mid-gray textured image (passes brightness/blur, contains zero faces)
    rng = np.random.default_rng(123)
    scene = np.clip(128 + rng.normal(0, 28, (360, 480, 3)), 0, 255).astype(np.uint8)
    ok, buf = cv2.imencode(".jpg", scene)
    assert ok
    res = check_frame_positioning(buf.tobytes())
    assert res["ready"] is False
    assert res["status"] == "NO_FACE"


def test_frame_positioning_rejects_unreadable_bytes():
    res = check_frame_positioning(b"not-an-image")
    assert res["ready"] is False
    assert res["status"] == "UNREADABLE"
