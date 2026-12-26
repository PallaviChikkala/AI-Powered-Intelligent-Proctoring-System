"""Unit tests for LiveProctoringEngine phone/head-pose logic and soft-blur OCR verification."""

from types import SimpleNamespace
import unittest

import cv2
import numpy as np

from AI.api import analyze_id_card_image
from AI.live_proctoring import (
    LiveProctoringEngine,
    _SessionState,
    classify_head_pose,
    estimate_head_pose_angles,
)


def _pt(x: float, y: float, z: float = 0.0):
    return SimpleNamespace(x=x, y=y, z=z)


def _make_landmarks(nose_x=0.5, nose_y=0.54, eye_l_y=0.40, eye_r_y=0.40):
    pts = [_pt(0.5, 0.5) for _ in range(478)]
    pts[1] = _pt(nose_x, nose_y)        # nose tip
    pts[10] = _pt(0.5, 0.25)            # forehead
    pts[152] = _pt(0.5, 0.78)           # chin
    pts[33] = _pt(0.36, eye_l_y)        # image-left eye outer
    pts[263] = _pt(0.64, eye_r_y)       # image-right eye outer
    pts[61] = _pt(0.42, 0.66)           # mouth left
    pts[291] = _pt(0.58, 0.66)          # mouth right
    return pts


class TestLiveProctoringAndOcr(unittest.TestCase):
    def setUp(self) -> None:
        self.engine = LiveProctoringEngine(
            phone_min_confidence=0.30,
            phone_high_confidence=0.65,
            phone_confirm_frames=2,
            phone_tracking_window_sec=7.0,
            phone_min_box_side_px=12,
            phone_min_box_long_side_px=24,
            phone_min_box_area_px=250,
            phone_min_area_ratio=0.0,
        )

    def test_phone_rejects_zero_null_nan_and_wrong_labels(self):
        state = _SessionState(attempt_id="t1")
        bad_detections = [
            SimpleNamespace(label="cell phone", score=0.0, bbox=(100, 100, 200, 240)),
            SimpleNamespace(label="cell phone", score=None, bbox=(100, 100, 200, 240)),
            SimpleNamespace(label="cell phone", score=float("nan"), bbox=(100, 100, 200, 240)),
            SimpleNamespace(label="book", score=0.95, bbox=(100, 100, 200, 240)),
            SimpleNamespace(label="remote", score=0.95, bbox=(100, 100, 200, 240)),
            SimpleNamespace(label="laptop", score=0.95, bbox=(100, 100, 200, 240)),
        ]
        res = self.engine._update_phone_state(state, bad_detections, now=10.0, frame_shape=(480, 640))
        self.assertFalse(res["phoneDetected"])
        self.assertEqual(res["detectionStatus"], "NO_PHONE")
        self.assertIsNone(res["phoneConfidence"])

    def test_phone_accepts_dict_detections_from_supporting_monitor(self):
        state = _SessionState(attempt_id="t-dict")
        dict_dets = [
            {"label": "cell phone", "score": 0.34, "bbox": (120, 120, 220, 300), "detection_method": "crop"}
        ]
        r1 = self.engine._update_phone_state(state, dict_dets, now=10.0, frame_shape=(480, 640))
        self.assertEqual(r1["detectionStatus"], "SUSPECTED")
        self.assertFalse(r1["phoneDetected"])
        self.assertAlmostEqual(r1["phoneConfidence"], 34.0, places=1)
        r2 = self.engine._update_phone_state(state, dict_dets, now=12.0, frame_shape=(480, 640))
        self.assertEqual(r2["detectionStatus"], "CONFIRMED")
        self.assertTrue(r2["phoneDetected"])
        self.assertAlmostEqual(r2["phoneConfidence"], 34.0, places=1)

    def test_phone_requires_temporal_confirmation_and_resets_after_absence(self):
        state = _SessionState(attempt_id="t2")
        weak_phone = [SimpleNamespace(label="cell phone", score=0.45, bbox=(100, 100, 200, 240))]
        r1 = self.engine._update_phone_state(state, weak_phone, now=10.0, frame_shape=(480, 640))
        self.assertFalse(r1["phoneDetected"])
        self.assertEqual(r1["detectionStatus"], "SUSPECTED")
        self.assertAlmostEqual(r1["phoneConfidence"], 45.0, places=1)

        r2 = self.engine._update_phone_state(state, weak_phone, now=12.0, frame_shape=(480, 640))
        self.assertTrue(r2["phoneDetected"])
        self.assertEqual(r2["detectionStatus"], "CONFIRMED")
        self.assertAlmostEqual(r2["phoneConfidence"], 45.0, places=1)

        # After window expires without phone, state resets cleanly
        r3 = self.engine._update_phone_state(state, [], now=25.0, frame_shape=(480, 640))
        self.assertFalse(r3["phoneDetected"])
        self.assertEqual(r3["detectionStatus"], "NO_PHONE")
        self.assertEqual(state.phone_confirm_count, 0)

    def test_high_confidence_phone_confirms_immediately(self):
        state = _SessionState(attempt_id="t3")
        strong = [SimpleNamespace(label="cell phone", score=0.82, bbox=(80, 90, 170, 260))]
        res = self.engine._update_phone_state(state, strong, now=10.0, frame_shape=(480, 640))
        self.assertTrue(res["phoneDetected"])
        self.assertEqual(res["detectionStatus"], "CONFIRMED")
        self.assertAlmostEqual(res["phoneConfidence"], 82.0, places=1)
        self.assertEqual(res["phoneBoundingBox"], {"x1": 80, "y1": 90, "x2": 170, "y2": 260})

    def test_head_pose_distinguishes_yaw_pitch_and_roll(self):
        left_turn = estimate_head_pose_angles(_make_landmarks(nose_x=0.60))
        self.assertTrue(left_turn["ok"])
        c_left = classify_head_pose(left_turn["yaw"], left_turn["pitch"], left_turn["roll"])
        self.assertTrue(c_left["headTurnLeft"])
        self.assertFalse(c_left["headTurnRight"])

        right_turn = estimate_head_pose_angles(_make_landmarks(nose_x=0.40))
        c_right = classify_head_pose(right_turn["yaw"], right_turn["pitch"], right_turn["roll"])
        self.assertTrue(c_right["headTurnRight"])
        self.assertFalse(c_right["headTurnLeft"])

        tilt_left = estimate_head_pose_angles(_make_landmarks(eye_l_y=0.35, eye_r_y=0.47))
        c_tl = classify_head_pose(tilt_left["yaw"], tilt_left["pitch"], tilt_left["roll"])
        self.assertTrue(c_tl["headTiltLeft"])
        self.assertFalse(c_tl["headTiltRight"])

        tilt_right = estimate_head_pose_angles(_make_landmarks(eye_l_y=0.47, eye_r_y=0.35))
        c_tr = classify_head_pose(tilt_right["yaw"], tilt_right["pitch"], tilt_right["roll"])
        self.assertTrue(c_tr["headTiltRight"])
        self.assertFalse(c_tr["headTiltLeft"])

        look_up = estimate_head_pose_angles(_make_landmarks(nose_y=0.44))
        c_up = classify_head_pose(look_up["yaw"], look_up["pitch"], look_up["roll"])
        self.assertTrue(c_up["lookingUp"])

        look_down = estimate_head_pose_angles(_make_landmarks(nose_y=0.68))
        c_down = classify_head_pose(look_down["yaw"], look_down["pitch"], look_down["roll"])
        self.assertTrue(c_down["lookingDown"])

    def test_closed_session_rejects_late_frames(self):
        self.engine.close_session("closed-attempt-1")
        ok, buf = cv2.imencode(".jpg", np.zeros((240, 320, 3), dtype=np.uint8))
        self.assertTrue(ok)
        res = self.engine.analyze_frame("closed-attempt-1", buf.tobytes())
        self.assertFalse(res["ok"])
        self.assertTrue(res["monitoringStopped"])
        self.assertEqual(res["events"], [])

    def test_soft_blurred_id_card_still_attempts_ocr_and_verifies(self):
        img = np.full((320, 640, 3), 255, dtype=np.uint8)
        cv2.putText(img, "UNIVERSITY ID CARD", (30, 65), cv2.FONT_HERSHEY_SIMPLEX, 0.9, (0, 0, 0), 2)
        cv2.putText(img, "Name: Aarav Sharma", (30, 145), cv2.FONT_HERSHEY_SIMPLEX, 0.9, (0, 0, 0), 2)
        cv2.putText(img, "Roll No: UNI2026CS001", (30, 225), cv2.FONT_HERSHEY_SIMPLEX, 0.9, (0, 0, 0), 2)
        # Apply gentle Gaussian blur so sharpness drops to realistic webcam softness
        soft = cv2.GaussianBlur(img, (5, 5), 1.4)
        ok, buf = cv2.imencode(".png", soft)
        self.assertTrue(ok)

        res = analyze_id_card_image(buf.tobytes(), "UNI2026CS001", "Aarav Sharma")
        self.assertEqual(res["recommendedStatus"], "VERIFIED", msg=str(res))

        wrong_roll = analyze_id_card_image(buf.tobytes(), "UNI2026CS999", "Aarav Sharma")
        self.assertEqual(wrong_roll["recommendedStatus"], "FAILED", msg=str(wrong_roll))

    def test_slim_distant_phone_accepted_while_tiny_noise_rejected(self):
        state = _SessionState(attempt_id="t-slim")
        slim_phone = [{"label": "cell phone", "score": 0.406, "bbox": (262, 198, 276, 230), "detection_method": "crop", "crop_index": 4}]
        r1 = self.engine._update_phone_state(state, slim_phone, now=10.0, frame_shape=(360, 480))
        self.assertEqual(r1["detectionStatus"], "SUSPECTED")
        self.assertEqual(state.phone_last_tile_index, 4)

        r2 = self.engine._update_phone_state(state, slim_phone, now=11.0, frame_shape=(360, 480))
        self.assertEqual(r2["detectionStatus"], "CONFIRMED")
        self.assertTrue(r2["phoneDetected"])

        # Tiny noise boxes must still be rejected
        noise_state = _SessionState(attempt_id="t-noise")
        noise = [
            {"label": "cell phone", "score": 0.70, "bbox": (10, 10, 18, 18)},  # 8x8
            {"label": "cell phone", "score": 0.70, "bbox": (20, 20, 32, 32)},  # 12x12 = 144px2 < 250
        ]
        rn = self.engine._update_phone_state(noise_state, noise, now=10.0, frame_shape=(360, 480))
        self.assertEqual(rn["detectionStatus"], "NO_PHONE")
        self.assertFalse(rn["phoneDetected"])

    def test_spatial_association_handles_crop_shift_and_rejects_opposite_side(self):
        state = _SessionState(attempt_id="t-assoc")
        # Frame 1: tilted/partial detection at center
        f1 = [{"label": "cell phone", "score": 0.3867, "bbox": (200, 180, 250, 260), "detection_method": "crop", "crop_index": 4}]
        r1 = self.engine._update_phone_state(state, f1, now=10.0, frame_shape=(480, 640))
        self.assertEqual(r1["detectionStatus"], "SUSPECTED")

        # Frame 2: empty/missed frame inside tracking window retains pending state
        r_miss = self.engine._update_phone_state(state, [], now=11.0, frame_shape=(480, 640))
        self.assertEqual(r_miss["detectionStatus"], "NO_PHONE")
        self.assertEqual(state.phone_confirm_count, 1)
        self.assertIsNotNone(state.phone_last_bbox)
        self.assertEqual(state.phone_last_tile_index, 4)

        # Frame 3: slightly moved / expanded box (high containment / bounded shift) -> CONFIRMED
        f3 = [{"label": "cell phone", "score": 0.41, "bbox": (210, 175, 290, 300), "detection_method": "full-frame"}]
        r3 = self.engine._update_phone_state(state, f3, now=12.0, frame_shape=(480, 640))
        self.assertEqual(r3["detectionStatus"], "CONFIRMED")
        self.assertTrue(r3["phoneDetected"])

        # Completely separate weak detection on opposite side must NOT confirm a fresh pending state
        sep_state = _SessionState(attempt_id="t-sep")
        left_weak = [{"label": "cell phone", "score": 0.35, "bbox": (10, 180, 50, 260), "detection_method": "crop"}]
        right_weak = [{"label": "cell phone", "score": 0.35, "bbox": (570, 180, 620, 260), "detection_method": "crop"}]
        self.engine._update_phone_state(sep_state, left_weak, now=10.0, frame_shape=(480, 640))
        r_sep = self.engine._update_phone_state(sep_state, right_weak, now=11.0, frame_shape=(480, 640))
        self.assertEqual(r_sep["detectionStatus"], "SUSPECTED")
        self.assertEqual(sep_state.phone_confirm_count, 1)

    def test_real_evidence_frames_through_live_engine(self):
        from pathlib import Path
        # Visually verified ground-truth REAL phone frames (front, ear-side, angled sideways)
        pos_files = [
            Path("uploads/evidence/phone_detected_att3_20261222_091957_725.jpg"),
            Path("uploads/evidence/phone_detected_att7_20261224_070752_851.jpg"),
            Path("uploads/evidence/phone_detected_att7_20261224_070813_020.jpg"),
            Path("uploads/evidence/phone_detected_att7_20261224_070824_688.jpg"),
            Path("uploads/evidence/phone_detected_att10_20261226_060048_602.jpg"),
            Path("uploads/evidence/phone_detected_att10_20261226_060113_137.jpg"),
        ]
        # Visually verified NO-PHONE frames (glasses reflection, white earbud, hand on chin, tilt, looking down)
        neg_files = [
            Path("uploads/evidence/phone_detected_att12_20261226_065428_988.jpg"),
            Path("uploads/evidence/phone_detected_att12_20261226_065504_406.jpg"),
            Path("uploads/evidence/phone_detected_att3_20261222_091940_036.jpg"),
            Path("uploads/evidence/phone_detected_att3_20261222_092052_669.jpg"),
            Path("uploads/evidence/additional_person_detected_att3_20261222_103127_959.jpg"),
            Path("uploads/evidence/multiple_faces_detected_attTEST-AI-001_20261223_100507_098.jpg"),
            Path("uploads/evidence/prolonged_looking_away_attTEST-AI-001_20261223_100052_021.jpg"),
            Path("uploads/evidence/prolonged_looking_down_att10_20261226_060037_410.jpg"),
            Path("uploads/evidence/abnormal_head_pose_att11_20261226_062128_691.jpg"),
            Path("uploads/evidence/prolonged_looking_right_att12_20261226_065450_842.jpg"),
            Path("uploads/evidence/prolonged_looking_left_att12_20261226_065504_904.jpg"),
        ]
        engine = LiveProctoringEngine()
        engine._save_evidence = lambda *a, **k: (None, None)
        for idx, pf in enumerate(pos_files):
            if not pf.exists():
                continue
            data = pf.read_bytes()
            aid = f"real-pos-{idx}"
            r1 = engine.analyze_frame(aid, data)
            r2 = engine.analyze_frame(aid, data)
            self.assertIn(r1["detectionStatus"], ("SUSPECTED", "CONFIRMED"), msg=f"{pf.name} frame1={r1}")
            self.assertEqual(r2["detectionStatus"], "CONFIRMED", msg=f"{pf.name} frame2={r2}")
            self.assertTrue(r2["phoneDetected"], msg=f"{pf.name} frame2={r2}")
            # Cooldown prevents duplicate PHONE_DETECTED events on consecutive frames
            r3 = engine.analyze_frame(aid, data)
            phone_evs = [e for e in r3["events"] if e["violationType"] == "PHONE_DETECTED"]
            self.assertEqual(len(phone_evs), 0, msg=f"Unexpected duplicate PHONE_DETECTED on {pf.name}")

        for idx, nf in enumerate(neg_files):
            if not nf.exists():
                continue
            data = nf.read_bytes()
            aid = f"real-neg-{idx}"
            r1 = engine.analyze_frame(aid, data)
            r2 = engine.analyze_frame(aid, data)
            self.assertFalse(r1["phoneDetected"], msg=f"FP on {nf.name}: {r1}")
            self.assertFalse(r2["phoneDetected"], msg=f"FP on {nf.name}: {r2}")
            self.assertEqual(r2["detectionStatus"], "NO_PHONE", msg=f"FP on {nf.name}: {r2}")

    def test_two_identical_detections_same_attempt_confirm_and_respect_window(self):
        import io
        from contextlib import redirect_stdout

        det = [{"label": "cell phone", "score": 0.3203, "bbox": (251, 173, 289, 246), "detection_method": "full-frame"}]
        diag_engine = LiveProctoringEngine(
            phone_min_confidence=0.30,
            phone_high_confidence=0.65,
            phone_confirm_frames=2,
            phone_tracking_window_sec=7.0,
            phone_diagnostics=True,
        )

        # Within tracking window: 1st = SUSPECTED (1/2), 2nd = CONFIRMED (2/2)
        state = _SessionState(attempt_id="phone-debug-3")
        state.frame_index = 1
        r1 = diag_engine._update_phone_state(state, det, now=100.0, frame_shape=(360, 480))
        self.assertEqual(r1["detectionStatus"], "SUSPECTED")
        self.assertFalse(r1["phoneDetected"])
        self.assertEqual(state.phone_confirm_count, 1)

        state.frame_index = 2
        buf_ok = io.StringIO()
        with redirect_stdout(buf_ok):
            r2 = diag_engine._update_phone_state(state, det, now=101.0, frame_shape=(360, 480))
        self.assertEqual(r2["detectionStatus"], "CONFIRMED")
        self.assertTrue(r2["phoneDetected"])
        self.assertEqual(state.phone_confirm_count, 2)
        self.assertIn("assoc=iou=1.000", buf_ok.getvalue())
        self.assertIn("elapsed=1.00s", buf_ok.getvalue())

        # Beyond 7.0s tracking window: stale bbox must NOT confirm and must report expiry explicitly
        expired_state = _SessionState(attempt_id="phone-debug-3-expired")
        expired_state.frame_index = 1
        diag_engine._update_phone_state(expired_state, det, now=100.0, frame_shape=(360, 480))
        expired_state.frame_index = 2
        buf_exp = io.StringIO()
        with redirect_stdout(buf_exp):
            r_exp = diag_engine._update_phone_state(expired_state, det, now=108.5, frame_shape=(360, 480))
        self.assertEqual(r_exp["detectionStatus"], "SUSPECTED")
        self.assertFalse(r_exp["phoneDetected"])
        self.assertEqual(expired_state.phone_confirm_count, 1)
        self.assertIn("assoc=tracking_window_expired(8.50s>7.00s)", buf_exp.getvalue())
        self.assertNotIn("assoc=iou=1.000", buf_exp.getvalue())


if __name__ == "__main__":
    unittest.main()
