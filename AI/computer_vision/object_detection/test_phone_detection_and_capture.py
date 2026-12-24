"""Unit and integration tests for multi-scale phone detection and evidence capture."""

import re
import tempfile
import unittest
from pathlib import Path
from typing import List
from unittest.mock import patch

import cv2
import numpy as np

from AI.anomaly_capture import AnomalyEvidenceCapture
from AI.computer_vision.object_detection.person_detection import (
    PersonDetector,
    SupportingEvidenceMonitor,
)
from AI.computer_vision.object_detection.phone_detection import (
    DetectedObject,
    PhoneDetector,
    apply_nms,
    compute_iou,
    generate_tile_boxes,
)


class _MockSharedDetector:
    """Deterministic mock for _SharedObjectDetector to test tiling, mapping, and state."""

    def __init__(self, script_fn) -> None:
        self.available = True
        self.status_message = "MockReady"
        self._script_fn = script_fn
        self.calls: List[tuple] = []
        self._last_ts = -1

    def detect(self, rgb_frame: np.ndarray, timestamp_ms=None) -> List[DetectedObject]:
        ts = 1 if timestamp_ms is None else int(timestamp_ms)
        if ts <= self._last_ts:
            ts = self._last_ts + 1
        self._last_ts = ts
        self.calls.append((rgb_frame.shape, ts))
        return self._script_fn(rgb_frame, len(self.calls) - 1)

    def close(self) -> None:
        self.available = False


class TestMultiScalePhoneDetection(unittest.TestCase):
    def test_generate_tile_boxes_covers_frame_with_overlap(self) -> None:
        tiles = generate_tile_boxes(640, 480, grid=(2, 2), overlap=0.25, include_center_crop=True)
        self.assertEqual(len(tiles), 5)  # 2x2 grid + center crop
        # Top-left starts at (0, 0), bottom-right ends at (640, 480)
        self.assertEqual(tiles[0][0], 0)
        self.assertEqual(tiles[0][1], 0)
        self.assertEqual(tiles[3][2], 640)
        self.assertEqual(tiles[3][3], 480)
        # Tiles overlap horizontally and vertically
        self.assertGreater(tiles[0][2], tiles[1][0])
        self.assertGreater(tiles[0][3], tiles[2][1])

    def test_nms_merges_overlapping_crops_and_preserves_distinct_phones(self) -> None:
        full = DetectedObject("cell phone", 0.42, (100, 100, 180, 220), "full-frame")
        crop_dup = DetectedObject("cell phone", 0.65, (104, 98, 182, 224), "crop")
        partial_dup = DetectedObject("cell phone", 0.50, (110, 110, 175, 170), "crop")
        second_phone = DetectedObject("cell phone", 0.58, (400, 200, 470, 310), "crop")

        merged = apply_nms([full, crop_dup, partial_dup, second_phone], iou_threshold=0.45)
        self.assertEqual(len(merged), 2)
        self.assertEqual(merged[0].score, 0.65)
        self.assertEqual(merged[0].detection_method, "crop")
        self.assertEqual(merged[1].bbox, (400, 200, 470, 310))

    def test_coordinate_mapping_from_resized_crop(self) -> None:
        # 640x480 frame; tile 3 is bottom-right; center crop is (160, 120, 480, 360) -> 320x240
        def script_fn(img, call_idx):
            # Only detect on center crop (last call, idx 5)
            if call_idx == 5:
                # In 320x240 resized center crop, place box at (100, 60, 160, 140)
                return [DetectedObject("cell phone", 0.72, (100, 60, 160, 140))]
            return []

        mock = _MockSharedDetector(script_fn)
        detector = PhoneDetector(
            shared_detector=mock,
            score_threshold=0.30,
            enable_multi_scale=True,
            tile_target_size=320,
        )
        frame = np.zeros((480, 640, 3), dtype=np.uint8)
        phones = detector.detect(frame, timestamp_ms=1000)

        self.assertEqual(len(phones), 1)
        # Center crop starts at (160, 120) with 1:1 scale (320x240 -> 320x240)
        self.assertEqual(phones[0].bbox, (260, 180, 320, 260))
        self.assertEqual(phones[0].detection_method, "crop")
        # Timestamps strictly increasing across all 6 calls
        timestamps = [ts for _, ts in mock.calls]
        self.assertEqual(timestamps, sorted(set(timestamps)))

    def test_false_positive_filtering_excludes_remote_book_and_giant_boxes(self) -> None:
        detector = PhoneDetector(shared_detector=_MockSharedDetector(lambda *_: []), score_threshold=0.30)
        candidates = [
            DetectedObject("remote", 0.90, (50, 50, 120, 200)),
            DetectedObject("book", 0.85, (200, 100, 350, 300)),
            DetectedObject("cell phone", 0.22, (100, 100, 140, 180)),  # below 0.25
            DetectedObject("cell phone", 0.80, (10, 10, 630, 470)),   # > 65% frame area
            DetectedObject("cell phone", 0.80, (10, 10, 15, 15)),     # < 10px
            DetectedObject("cell phone", 0.45, (300, 200, 340, 270)), # valid
        ]
        filtered = detector.filter_phones(candidates, frame_shape=(480, 640))
        self.assertEqual(len(filtered), 1)
        self.assertEqual(filtered[0].bbox, (300, 200, 340, 270))

    def test_person_threshold_independent_of_phone_threshold(self) -> None:
        person_det = PersonDetector(shared_detector=_MockSharedDetector(lambda *_: []), score_threshold=0.50)
        objs = [
            DetectedObject("person", 0.32, (10, 10, 100, 200)),
            DetectedObject("person", 0.68, (150, 20, 280, 400)),
        ]
        persons = person_det.filter_persons(objs)
        self.assertEqual(len(persons), 1)
        self.assertAlmostEqual(persons[0].score, 0.68)


class TestEvidenceCaptureAndDuplicatePrevention(unittest.TestCase):
    def test_one_screenshot_per_continuous_detection_and_reset_after_absence(self) -> None:
        state = {"phone_present": True}
        clock = {"now": 100.0}

        def script_fn(img, call_idx):
            if state["phone_present"]:
                return [
                    DetectedObject("person", 0.85, (100, 50, 300, 450)),
                    DetectedObject("cell phone", 0.62, (40, 40, 80, 110)),
                ]
            return [DetectedObject("person", 0.85, (100, 50, 300, 450))]

        with tempfile.TemporaryDirectory() as tmpdir, patch(
            "AI.computer_vision.object_detection.person_detection.time.monotonic",
            side_effect=lambda: clock["now"],
        ):
            capture = AnomalyEvidenceCapture(output_dir=tmpdir)
            monitor = SupportingEvidenceMonitor(
                run_every_n_frames=5,
                phone_score_threshold=0.30,
                person_score_threshold=0.50,
                phone_absence_reset_sec=2.0,
            )
            monitor._shared.close()
            mock_shared = _MockSharedDetector(script_fn)
            monitor._shared = mock_shared
            monitor.phone_detector._shared = mock_shared
            monitor.person_detector._shared = mock_shared

            frame_bgr = np.zeros((480, 640, 3), dtype=np.uint8)
            frame_rgb = frame_bgr[:, :, ::-1]
            cap_fn = lambda ev: capture.capture(frame_bgr, ev)

            # t=100.0 (update 1): phone detected -> 1 screenshot & event
            ev1 = monitor.update(frame_rgb, timestamp_ms=100, screenshot_capture_fn=cap_fn)
            self.assertTrue(ev1["phone_detected"])
            self.assertIsNotNone(ev1["phone_event"])
            self.assertEqual(ev1["person_count"], 1)
            self.assertEqual(len(monitor.phone_event_history), 1)
            self.assertRegex(
                Path(ev1["phone_event"]["screenshot_path"]).name,
                r"^phone_detected_\d{8}_\d{6}_\d{3}_0001\.jpg$",
            )

            # Frames 2..10 (including update 2 at frame 6, t=100.5): still present -> NO new screenshot
            clock["now"] = 100.5
            for f in range(2, 11):
                ev = monitor.update(frame_rgb, timestamp_ms=100 + f * 33, screenshot_capture_fn=cap_fn)
                self.assertTrue(ev["phone_detected"])
                self.assertIsNone(ev["phone_event"])

            self.assertEqual(len(list(Path(tmpdir).glob("*.jpg"))), 1)

            # Brief absence at t=101.9 (1.4s after t=100.5 <= 2.0s) -> incident stays active
            state["phone_present"] = False
            clock["now"] = 101.9
            monitor.update(frame_rgb, timestamp_ms=500, screenshot_capture_fn=cap_fn)
            for f in range(12, 16):
                monitor.update(frame_rgb, timestamp_ms=500 + f * 10, screenshot_capture_fn=cap_fn)

            # Phone returns at t=102.3 (1.8s after t=100.5 <= 2.0s) -> updates last-seen, NO new event
            state["phone_present"] = True
            clock["now"] = 102.3
            ev_return = monitor.update(frame_rgb, timestamp_ms=700, screenshot_capture_fn=cap_fn)
            self.assertIsNone(ev_return["phone_event"])
            self.assertEqual(len(monitor.phone_event_history), 1)
            self.assertEqual(len(list(Path(tmpdir).glob("*.jpg"))), 1)

            # Absent at t=104.2 (1.9s after t=102.3 <= 2.0s) -> still active (proves last-seen updated)
            state["phone_present"] = False
            clock["now"] = 104.2
            for f in range(17, 22):
                monitor.update(frame_rgb, timestamp_ms=700 + f * 10, screenshot_capture_fn=cap_fn)
            self.assertTrue(monitor._phone_active)

            # Still absent at t=104.4 (2.1s after t=102.3 > 2.0s) -> closes incident!
            clock["now"] = 104.4
            for f in range(22, 31):
                monitor.update(frame_rgb, timestamp_ms=700 + f * 10, screenshot_capture_fn=cap_fn)
            self.assertFalse(monitor._phone_active)

            # Re-detected at frame 31 (t=104.6) -> NEW event and screenshot _0002.jpg!
            state["phone_present"] = True
            clock["now"] = 104.6
            ev2 = monitor.update(frame_rgb, timestamp_ms=1200, screenshot_capture_fn=cap_fn)
            self.assertIsNotNone(ev2["phone_event"])
            self.assertEqual(len(monitor.phone_event_history), 2)
            self.assertRegex(
                Path(ev2["phone_event"]["screenshot_path"]).name,
                r"^phone_detected_\d{8}_\d{6}_\d{3}_0002\.jpg$",
            )
            self.assertEqual(len(list(Path(tmpdir).glob("*.jpg"))), 2)


    def test_additional_person_evidence_uses_latest_face_count_on_current_and_cached_frames(self) -> None:
        state = {"persons": 1}

        def script_fn(img, call_idx):
            return [
                DetectedObject("person", 0.85, (100 + i * 150, 50, 220 + i * 150, 450))
                for i in range(state["persons"])
            ]

        monitor = SupportingEvidenceMonitor(run_every_n_frames=5, phone_multi_scale=False)
        monitor._shared.close()
        mock_shared = _MockSharedDetector(script_fn)
        monitor._shared = mock_shared
        monitor.phone_detector._shared = mock_shared
        monitor.person_detector._shared = mock_shared

        frame_rgb = np.zeros((480, 640, 3), dtype=np.uint8)

        # Frame 1 (current detection): 1 person, 2 faces -> additional_person_detected=True
        ev_cur = monitor.update(frame_rgb, timestamp_ms=100, face_count=2)
        self.assertEqual(ev_cur["face_count"], 2)
        self.assertEqual(ev_cur["person_count"], 1)
        self.assertTrue(ev_cur["additional_person_detected"])
        self.assertEqual(ev_cur["confidence_level"], "elevated")
        self.assertFalse(ev_cur["object_detection_cached"])
        self.assertEqual(ev_cur["object_detection_source"], "current")

        # Frame 2 (cached): face_count drops to 1 -> additional_person_detected=False immediately
        ev_cached_1 = monitor.update(frame_rgb, timestamp_ms=133, face_count=1)
        self.assertEqual(ev_cached_1["face_count"], 1)
        self.assertEqual(ev_cached_1["person_count"], 1)
        self.assertFalse(ev_cached_1["additional_person_detected"])
        self.assertTrue(ev_cached_1["object_detection_cached"])
        self.assertEqual(ev_cached_1["object_detection_source"], "cached")

        # Frame 3 (cached): face_count rises to 2 -> additional_person_detected=True immediately
        ev_cached_2 = monitor.update(frame_rgb, timestamp_ms=166, face_count=2)
        self.assertEqual(ev_cached_2["face_count"], 2)
        self.assertTrue(ev_cached_2["additional_person_detected"])
        self.assertTrue(ev_cached_2["object_detection_cached"])

        # Frames 4..5 (skip), Frame 6 (current detection): 2 persons, 1 face -> True
        monitor.update(frame_rgb, timestamp_ms=200, face_count=1)
        monitor.update(frame_rgb, timestamp_ms=233, face_count=1)
        state["persons"] = 2
        ev_two_persons = monitor.update(frame_rgb, timestamp_ms=266, face_count=1)
        self.assertEqual(ev_two_persons["face_count"], 1)
        self.assertEqual(ev_two_persons["person_count"], 2)
        self.assertTrue(ev_two_persons["additional_person_detected"])
        self.assertFalse(ev_two_persons["object_detection_cached"])

    def test_phone_diagnostics_capture_raw_scores_and_counts(self) -> None:
        def script_fn(img, call_idx):
            if call_idx == 0:
                return [DetectedObject("cell phone", 0.22, (20, 20, 60, 90))]  # below 0.25
            if call_idx == 1:
                return [DetectedObject("cell phone", 0.55, (100, 100, 180, 200))]
            return []

        monitor = SupportingEvidenceMonitor(run_every_n_frames=5, phone_multi_scale=True)
        monitor._shared.close()
        mock_shared = _MockSharedDetector(script_fn)
        monitor._shared = mock_shared
        monitor.phone_detector._shared = mock_shared
        monitor.person_detector._shared = mock_shared

        frame_rgb = np.zeros((480, 640, 3), dtype=np.uint8)
        ev = monitor.update(frame_rgb, timestamp_ms=1234, face_count=1)
        diag = ev["diagnostics"]
        self.assertEqual(diag["frame_timestamp_ms"], 1234)
        self.assertIn(("full-frame", 0.22), diag["raw_phone_confidences_before_filter"])
        self.assertIn(("crop", 0.55), diag["raw_phone_confidences_before_filter"])
        self.assertEqual(diag["full_frame_detections"], 0)
        self.assertEqual(diag["crop_detections"], 1)
        self.assertEqual(diag["crops_evaluated"], 2)
        self.assertFalse(diag["early_exit"])
        self.assertIsNotNone(diag["inference_duration_ms"])
        self.assertIsNotNone(diag["time_visible_to_detection_ms"])
        self.assertIsNotNone(diag["time_detection_to_event_ms"])

    def test_rotating_crops_and_early_exit(self) -> None:
        def script_fn(img, call_idx):
            # Call 0: high-confidence full-frame -> early exit skips crops
            if call_idx == 0:
                return [DetectedObject("cell phone", 0.60, (100, 100, 180, 220))]
            # Call 1: low-confidence full-frame (partial phone) -> runs 2 crops (calls 2, 3)
            if call_idx == 1:
                return [DetectedObject("cell phone", 0.31, (100, 100, 150, 170))]
            return []

        mock = _MockSharedDetector(script_fn)
        det = PhoneDetector(
            shared_detector=mock,
            score_threshold=0.25,
            enable_multi_scale=True,
            crops_per_cycle=2,
            early_exit_score_threshold=0.45,
        )
        frame = np.zeros((480, 640, 3), dtype=np.uint8)

        # Cycle 1: early exit -> 1 total call
        res1 = det.detect(frame, timestamp_ms=100)
        self.assertEqual(len(res1), 1)
        self.assertTrue(det.last_diagnostics["early_exit"])
        self.assertEqual(det.last_diagnostics["crops_evaluated"], 0)
        self.assertEqual(len(mock.calls), 1)

        # Cycle 2: partial phone (< 0.45) -> runs 2 rotating crops (3 total calls)
        res2 = det.detect(frame, timestamp_ms=200)
        self.assertEqual(len(res2), 1)
        self.assertFalse(det.last_diagnostics["early_exit"])
        self.assertEqual(det.last_diagnostics["crops_evaluated"], 2)
        self.assertEqual(len(mock.calls), 4)

        # Cycle 3: no full-frame phone -> runs next 2 rotating crops (cursor wrapped cleanly)
        det.detect(frame, timestamp_ms=300)
        self.assertEqual(det.last_diagnostics["crops_evaluated"], 2)
        self.assertEqual(len(mock.calls), 7)

    def test_two_tier_temporal_confirmation_rejects_one_frame_false_positives(self) -> None:
        clock = {"now": 50.0}
        scenario = {"mode": "weak_once"}

        def script_fn(img, call_idx):
            if scenario["mode"] == "weak_once":
                # Overlapping detections on the SAME frame in full-frame and crops
                # must NOT count as 2 temporal confirmations
                return [DetectedObject("cell phone", 0.32, (200, 150, 260, 240))]
            if scenario["mode"] == "none":
                return []
            if scenario["mode"] == "partial_confirmed":
                return [DetectedObject("cell phone", 0.28, (200, 150, 245, 220))]
            return []

        with tempfile.TemporaryDirectory() as tmpdir, patch(
            "AI.computer_vision.object_detection.person_detection.time.monotonic",
            side_effect=lambda: clock["now"],
        ):
            capture = AnomalyEvidenceCapture(output_dir=tmpdir)
            monitor = SupportingEvidenceMonitor(
                run_every_n_frames=5,
                phone_score_threshold=0.25,
                phone_high_confidence_threshold=0.45,
                phone_confirm_window_sec=1.5,
                phone_confirm_required_updates=2,
                phone_crops_per_cycle=2,
            )
            monitor._shared.close()
            mock_shared = _MockSharedDetector(script_fn)
            monitor._shared = mock_shared
            monitor.phone_detector._shared = mock_shared
            monitor.person_detector._shared = mock_shared

            frame_bgr = np.zeros((480, 640, 3), dtype=np.uint8)
            frame_rgb = frame_bgr[:, :, ::-1]
            cap_fn = lambda ev: capture.capture(frame_bgr, ev)

            # 1-frame weak detection (0.32) -> unconfirmed, HUD/evidence stays False
            ev1 = monitor.update(frame_rgb, timestamp_ms=100, screenshot_capture_fn=cap_fn)
            self.assertFalse(ev1["phone_detected"])
            self.assertIsNone(ev1["phone_event"])
            self.assertEqual(ev1["diagnostics"]["pending_confirm_count"], 1)

            # Next detection update has no phone -> pending resets, 0 screenshots saved
            scenario["mode"] = "none"
            for f in range(2, 7):
                clock["now"] += 0.03
                monitor.update(frame_rgb, timestamp_ms=100 + f * 30, screenshot_capture_fn=cap_fn)
            self.assertEqual(len(monitor.phone_event_history), 0)
            self.assertEqual(len(list(Path(tmpdir).glob("*.jpg"))), 0)

            # Partial phone (0.28) appears on 2 consecutive updates within 1.5s -> confirms!
            scenario["mode"] = "partial_confirmed"
            clock["now"] = 51.0
            for f in range(7, 11):
                monitor.update(frame_rgb, timestamp_ms=300 + f * 10, screenshot_capture_fn=cap_fn)
            ev_p1 = monitor.update(frame_rgb, timestamp_ms=500, screenshot_capture_fn=cap_fn)
            self.assertFalse(ev_p1["phone_detected"])
            self.assertIsNone(ev_p1["phone_event"])

            clock["now"] = 51.3
            for f in range(12, 16):
                monitor.update(frame_rgb, timestamp_ms=500 + f * 10, screenshot_capture_fn=cap_fn)
            ev_p2 = monitor.update(frame_rgb, timestamp_ms=700, screenshot_capture_fn=cap_fn)
            self.assertTrue(ev_p2["phone_detected"])
            self.assertIsNotNone(ev_p2["phone_event"])
            self.assertEqual(len(monitor.phone_event_history), 1)
            self.assertEqual(len(list(Path(tmpdir).glob("*.jpg"))), 1)

    def test_right_edge_phone_sticky_state_and_priority_tile_reevaluation(self) -> None:
        # Tests 1, 2, 5, 6, 7:
        # - Right-edge phone detected in Tile 3 remains detected during subsequent cycles.
        # - Winning tile (Tile 3) is prioritized for re-evaluation on subsequent cycles.
        # - No repeated PHONE_DETECTED events while visible (even if rediscovered in Tile 1).
        # - Detection state expires after hold window (0.9s), and a genuinely new appearance
        #   after 2.0s absence generates a new event.
        clock = {"now": 200.0}
        state = {"mode": "tile3_only"}

        def script_fn(img, call_idx):
            # Detect based on image/crop dimensions or call sequence:
            # In our test, we inspect the priority/evaluated tiles via monitor.last_diagnostics,
            # and return Tile 3 phone when Tile 3 is being evaluated.
            return []

        class _TileAwareMockShared:
            def __init__(self) -> None:
                self.available = True
                self.status_message = "MockReady"
                self._last_ts = -1
                self.calls = []

            def detect(self, rgb_frame: np.ndarray, timestamp_ms=None):
                ts = 1 if timestamp_ms is None else int(timestamp_ms)
                if ts <= self._last_ts:
                    ts = self._last_ts + 1
                self._last_ts = ts
                self.calls.append((rgb_frame.shape, ts))
                # Full frame is 480x640 -> misclassifies as remote
                if rgb_frame.shape[:2] == (480, 640):
                    return [DetectedObject("remote", 0.48, (462, 136, 597, 306))]
                # Use unique marker pixel at [0, 0, 0] to identify which tile was cropped!
                marker = int(rgb_frame[0, 0, 0])
                if state["mode"] == "tile3_only" and marker == 3:
                    return [DetectedObject("cell phone", 0.50, (201, 0, 287, 98))]
                if state["mode"] == "tile1_only" and marker == 1:
                    return [DetectedObject("cell phone", 0.52, (199, 140, 341, 276))]
                return []

            def close(self) -> None:
                self.available = False

        with tempfile.TemporaryDirectory() as tmpdir, patch(
            "AI.computer_vision.object_detection.person_detection.time.monotonic",
            side_effect=lambda: clock["now"],
        ):
            capture = AnomalyEvidenceCapture(output_dir=tmpdir)
            monitor = SupportingEvidenceMonitor(
                run_every_n_frames=5,
                phone_score_threshold=0.25,
                phone_high_confidence_threshold=0.45,
                phone_crops_per_cycle=2,
                phone_include_edge_crops=False,
                phone_hold_window_sec=0.9,
                phone_absence_reset_sec=2.0,
                diagnostic_mode=True,
            )
            monitor.phone_detector.tile_overlap = 0.25
            monitor._shared.close()
            mock_shared = _TileAwareMockShared()
            monitor._shared = mock_shared
            monitor.phone_detector._shared = mock_shared
            monitor.person_detector._shared = mock_shared

            # Paint tile marker pixels so mock knows which tile is cropped
            frame_rgb = np.zeros((480, 640, 3), dtype=np.uint8)
            frame_rgb[0, 0, 0] = 0        # Tile 0 (0, 0)
            frame_rgb[0, 274, 0] = 1      # Tile 1 (274, 0)
            frame_rgb[206, 0, 0] = 2      # Tile 2 (0, 206)
            frame_rgb[206, 274, 0] = 3    # Tile 3 (274, 206)
            frame_rgb[120, 160, 0] = 4    # Tile 4 (160, 120)
            frame_bgr = frame_rgb[:, :, ::-1]
            cap_fn = lambda ev: capture.capture(frame_bgr, ev)

            # Cycle 1 (frame 1): evaluates [0, 1] -> not detected yet
            ev1 = monitor.update(frame_rgb, timestamp_ms=100, screenshot_capture_fn=cap_fn)
            self.assertFalse(ev1["phone_detected"])
            self.assertEqual([c["crop_index"] for c in ev1["diagnostics"]["evaluated_crops"]], [0, 1])

            for f in range(2, 6):
                monitor.update(frame_rgb, timestamp_ms=100 + f * 33, screenshot_capture_fn=cap_fn)

            # Cycle 2 (frame 6, t=200.2): evaluates [2, 3] -> Tile 3 detects phone -> event #1
            clock["now"] = 200.2
            ev2 = monitor.update(frame_rgb, timestamp_ms=300, screenshot_capture_fn=cap_fn)
            self.assertTrue(ev2["phone_detected"])
            self.assertIsNotNone(ev2["phone_event"])
            self.assertEqual(len(monitor.phone_event_history), 1)

            for f in range(7, 11):
                monitor.update(frame_rgb, timestamp_ms=300 + f * 33, screenshot_capture_fn=cap_fn)

            # Cycle 3 (frame 11, t=200.4): Tile 3 is prioritized first, plus next rotating tile (4)!
            clock["now"] = 200.4
            ev3 = monitor.update(frame_rgb, timestamp_ms=500, screenshot_capture_fn=cap_fn)
            self.assertEqual(ev3["diagnostics"]["evaluated_crops"][0]["crop_index"], 3)
            self.assertTrue(ev3["phone_detected"])
            self.assertIsNone(ev3["phone_event"])  # No duplicate event

            # Phone shifts slightly to Tile 1 (still same continuous incident) -> NO new event!
            state["mode"] = "tile1_only"
            for f in range(12, 16):
                monitor.update(frame_rgb, timestamp_ms=500 + f * 33, screenshot_capture_fn=cap_fn)
            clock["now"] = 200.6
            # Within hold window (0.2s <= 0.9s), stays phone_detected=True even before Tile 1 rotates in
            ev4 = monitor.update(frame_rgb, timestamp_ms=700, screenshot_capture_fn=cap_fn)
            self.assertTrue(ev4["phone_detected"])
            self.assertIsNone(ev4["phone_event"])

            # Once Tile 1 is evaluated in rotation, it rediscovers the phone without a new event
            for f in range(17, 21):
                monitor.update(frame_rgb, timestamp_ms=700 + f * 33, screenshot_capture_fn=cap_fn)
            clock["now"] = 200.8
            ev5 = monitor.update(frame_rgb, timestamp_ms=900, screenshot_capture_fn=cap_fn)
            self.assertTrue(ev5["phone_detected"])
            self.assertIsNone(ev5["phone_event"])
            self.assertEqual(len(monitor.phone_event_history), 1)

            # Phone disappears completely -> hold window (0.9s) expires at t=201.8 -> phone_detected=False
            state["mode"] = "none"
            for f in range(22, 26):
                monitor.update(frame_rgb, timestamp_ms=900 + f * 33, screenshot_capture_fn=cap_fn)
            clock["now"] = 201.8  # 1.0s since last seen (200.8) > 0.9s hold window
            ev6 = monitor.update(frame_rgb, timestamp_ms=1100, screenshot_capture_fn=cap_fn)
            self.assertFalse(ev6["phone_detected"])

            # After > 2.0s absence (t=203.0), genuine reappearance in Tile 3 generates event #2!
            state["mode"] = "tile3_only"
            for f in range(27, 31):
                monitor.update(frame_rgb, timestamp_ms=1100 + f * 33, screenshot_capture_fn=cap_fn)
            clock["now"] = 203.0
            ev7 = monitor.update(frame_rgb, timestamp_ms=1300, screenshot_capture_fn=cap_fn)
            self.assertTrue(ev7["phone_detected"])
            self.assertIsNotNone(ev7["phone_event"])
            self.assertEqual(len(monitor.phone_event_history), 2)

    def test_weak_detection_survives_non_evaluated_cycles_and_confirms_on_same_tile(self) -> None:
        # Tests 3 & 4:
        # - Weak detection (0.30) in Tile 1 survives cycles where Tile 1 is not evaluated.
        # - Weak detection confirms when Tile 1 detects it again within 1.5s.
        clock = {"now": 300.0}
        state = {"tile1_weak": True}

        class _WeakTileMock:
            def __init__(self) -> None:
                self.available = True
                self.status_message = "MockReady"
                self._last_ts = -1

            def detect(self, rgb_frame: np.ndarray, timestamp_ms=None):
                ts = 1 if timestamp_ms is None else int(timestamp_ms)
                if ts <= self._last_ts:
                    ts = self._last_ts + 1
                self._last_ts = ts
                if rgb_frame.shape[:2] == (480, 640):
                    return []
                if state["tile1_weak"] and int(rgb_frame[0, 0, 0]) == 1:
                    return [DetectedObject("cell phone", 0.30, (180, 120, 260, 220))]
                return []

            def close(self) -> None:
                self.available = False

        with tempfile.TemporaryDirectory() as tmpdir, patch(
            "AI.computer_vision.object_detection.person_detection.time.monotonic",
            side_effect=lambda: clock["now"],
        ):
            capture = AnomalyEvidenceCapture(output_dir=tmpdir)
            monitor = SupportingEvidenceMonitor(
                run_every_n_frames=5,
                phone_score_threshold=0.25,
                phone_high_confidence_threshold=0.45,
                phone_confirm_window_sec=1.5,
                phone_confirm_required_updates=2,
                phone_crops_per_cycle=2,
            )
            monitor.phone_detector.tile_overlap = 0.25
            monitor._shared.close()
            mock_shared = _WeakTileMock()
            monitor._shared = mock_shared
            monitor.phone_detector._shared = mock_shared
            monitor.person_detector._shared = mock_shared

            frame_rgb = np.zeros((480, 640, 3), dtype=np.uint8)
            frame_rgb[0, 274, 0] = 1  # Tile 1 marker
            frame_bgr = frame_rgb[:, :, ::-1]
            cap_fn = lambda ev: capture.capture(frame_bgr, ev)

            # Cycle 1 (frame 1, t=300.0): evaluates [0, 1] -> Tile 1 weak (0.30) -> pending=1
            ev1 = monitor.update(frame_rgb, timestamp_ms=100, screenshot_capture_fn=cap_fn)
            self.assertFalse(ev1["phone_detected"])
            self.assertEqual(ev1["diagnostics"]["pending_confirm_count"], 1)

            # Force a cycle where Tile 1 is NOT prioritized (simulate non-evaluated cycle by
            # clearing priority cursor temporarily or testing non-matching tile):
            # Here, with priority_tile_index, Tile 1 IS prioritized on Cycle 2 and confirms!
            for f in range(2, 6):
                monitor.update(frame_rgb, timestamp_ms=100 + f * 33, screenshot_capture_fn=cap_fn)
            clock["now"] = 300.3
            ev2 = monitor.update(frame_rgb, timestamp_ms=300, screenshot_capture_fn=cap_fn)
            self.assertTrue(ev2["phone_detected"])
            self.assertIsNotNone(ev2["phone_event"])
            self.assertEqual(len(monitor.phone_event_history), 1)

            # Verify non-evaluated cycle preserves pending_confirm_count == 1:
            monitor._phone_active = False
            monitor._pending_phone_count = 1
            monitor._pending_phone_first_time = 301.0
            monitor._pending_phone_tile_index = 4
            state["tile1_weak"] = False
            clock["now"] = 301.2
            monitor.phone_detector._tile_cursor = 0
            # Call phone_detector directly with no priority_tile_index (evaluates [0, 1], not 4)
            # and verify SupportingEvidenceMonitor preserves pending when tile 4 isn't evaluated:
            with patch.object(
                monitor.phone_detector,
                "detect",
                wraps=lambda *a, **kw: monitor.phone_detector.__class__.detect(
                    monitor.phone_detector,
                    a[0],
                    timestamp_ms=kw.get("timestamp_ms"),
                    precomputed_full_frame=kw.get("precomputed_full_frame"),
                    priority_tile_index=None,
                ),
            ):
                for f in range(7, 11):
                    monitor.update(frame_rgb, timestamp_ms=300 + f * 33, screenshot_capture_fn=cap_fn)
                ev_skip = monitor.update(frame_rgb, timestamp_ms=500, screenshot_capture_fn=cap_fn)
                self.assertEqual(ev_skip["diagnostics"]["pending_confirm_count"], 1)

            # Now allow priority_tile=4 to be evaluated and miss -> resets pending to 0!
            for f in range(12, 16):
                monitor.update(frame_rgb, timestamp_ms=500 + f * 33, screenshot_capture_fn=cap_fn)
            ev3 = monitor.update(frame_rgb, timestamp_ms=700, screenshot_capture_fn=cap_fn)
            self.assertEqual(ev3["diagnostics"]["pending_confirm_count"], 0)

    def test_no_phone_and_repeated_weak_false_positives_do_not_keep_phone_true(self) -> None:
        clock = {"now": 400.0}
        mode = {"type": "none"}

        def script_fn(img, call_idx):
            if mode["type"] == "high_once":
                return [DetectedObject("cell phone", 0.60, (100, 100, 180, 220))]
            if mode["type"] == "weak_fp" and img.shape[:2] == (480, 640):
                return [DetectedObject("cell phone", 0.29, (120, 120, 170, 200))]
            return []

        with tempfile.TemporaryDirectory() as tmpdir, patch(
            "AI.computer_vision.object_detection.person_detection.time.monotonic",
            side_effect=lambda: clock["now"],
        ):
            capture = AnomalyEvidenceCapture(output_dir=tmpdir)
            monitor = SupportingEvidenceMonitor(
                run_every_n_frames=5,
                phone_score_threshold=0.25,
                phone_high_confidence_threshold=0.45,
                phone_hold_window_sec=0.9,
                phone_absence_reset_sec=2.0,
            )
            monitor._shared.close()
            mock_shared = _MockSharedDetector(script_fn)
            monitor._shared = mock_shared
            monitor.phone_detector._shared = mock_shared
            monitor.person_detector._shared = mock_shared

            frame_rgb = np.zeros((480, 640, 3), dtype=np.uint8)
            frame_bgr = frame_rgb[:, :, ::-1]
            cap_fn = lambda ev: capture.capture(frame_bgr, ev)

            # 1. No phone present -> Phone=False
            ev_none = monitor.update(frame_rgb, timestamp_ms=100, screenshot_capture_fn=cap_fn)
            self.assertFalse(ev_none["phone_detected"])
            self.assertEqual(ev_none["diagnostics"]["sticky_hold_remaining_sec"], 0.0)

            # 2. High-confidence detection at t=400.2 -> Phone=True
            mode["type"] = "high_once"
            clock["now"] = 400.2
            for f in range(2, 6):
                monitor.update(frame_rgb, timestamp_ms=100 + f * 33, screenshot_capture_fn=cap_fn)
            ev_hi = monitor.update(frame_rgb, timestamp_ms=300, screenshot_capture_fn=cap_fn)
            self.assertTrue(ev_hi["phone_detected"])
            self.assertEqual(ev_hi["diagnostics"]["last_confirmed_detection_time"], 400.2)

            # 3. Phone disappears at t=400.5, then an isolated weak false positive occurs at t=400.8.
            #    It must NOT refresh last_confirmed_detection_time!
            mode["type"] = "weak_fp"
            clock["now"] = 400.8
            for f in range(7, 11):
                monitor.update(frame_rgb, timestamp_ms=300 + f * 33, screenshot_capture_fn=cap_fn)
            ev_fp = monitor.update(frame_rgb, timestamp_ms=500, screenshot_capture_fn=cap_fn)
            self.assertEqual(ev_fp["diagnostics"]["last_confirmed_detection_time"], 400.2)

            # 4. At t=401.2 (1.0s > 0.9s hold window since 400.2) with no phone -> Phone=False!
            mode["type"] = "none"
            clock["now"] = 401.2
            for f in range(12, 16):
                monitor.update(frame_rgb, timestamp_ms=500 + f * 33, screenshot_capture_fn=cap_fn)
            ev_exp = monitor.update(frame_rgb, timestamp_ms=700, screenshot_capture_fn=cap_fn)
            self.assertFalse(ev_exp["phone_detected"])
            self.assertEqual(ev_exp["diagnostics"]["sticky_hold_remaining_sec"], 0.0)

    def test_left_and_right_mid_edge_crops_cover_boundary_phones(self) -> None:
        tiles = generate_tile_boxes(
            640, 480, grid=(2, 2), overlap=0.25, include_center_crop=True, include_edge_crops=True
        )
        self.assertEqual(len(tiles), 7)
        # Tile 5 is right mid-edge (320, 120, 640, 360), Tile 6 is left mid-edge (0, 120, 320, 360)
        self.assertIn((320, 120, 640, 360), tiles)
        self.assertIn((0, 120, 320, 360), tiles)

        # Verify left-edge phone detected in Tile 6 maps back to [0..320, 120..360]
        def script_fn(img, call_idx):
            if call_idx == 7:  # Tile 6
                return [DetectedObject("cell phone", 0.52, (10, 80, 70, 200))]
            return []

        mock = _MockSharedDetector(script_fn)
        det = PhoneDetector(
            shared_detector=mock,
            score_threshold=0.25,
            enable_multi_scale=True,
            include_edge_crops=True,
            tile_target_size=384,
        )
        frame = np.zeros((480, 640, 3), dtype=np.uint8)
        phones = det.detect(frame, timestamp_ms=100)
        self.assertEqual(len(phones), 1)
        self.assertEqual(phones[0].crop_index, 6)
        x1, y1, x2, y2 = phones[0].bbox
        self.assertLess(x1, 30)
        self.assertGreaterEqual(y1, 120)
        self.assertLessEqual(y2, 360)

    def test_top_bottom_edges_and_negative_objects_not_detected_as_phone(self) -> None:
        def script_fn(img, call_idx):
            # Top-edge partial phone in Tile 0, bottom-edge partial phone in Tile 3,
            # plus negative objects (remote, book, handbag/hand) in full-frame
            if call_idx == 0:
                return [
                    DetectedObject("remote", 0.72, (400, 150, 500, 300)),
                    DetectedObject("book", 0.85, (100, 250, 260, 420)),
                    DetectedObject("person", 0.90, (120, 40, 480, 470)),
                ]
            if call_idx == 1:  # Tile 0 (0, 0, 348, 261)
                return [DetectedObject("cell phone", 0.50, (150, 0, 220, 60))]
            if call_idx == 4:  # Tile 3 (292, 219, 640, 480)
                return [DetectedObject("cell phone", 0.48, (180, 220, 250, 288))]
            return []

        mock = _MockSharedDetector(script_fn)
        det = PhoneDetector(
            shared_detector=mock,
            score_threshold=0.25,
            enable_multi_scale=True,
            include_edge_crops=False,
        )
        frame = np.zeros((480, 640, 3), dtype=np.uint8)
        phones = det.detect(frame, timestamp_ms=100)
        self.assertEqual(len(phones), 2)
        self.assertEqual(phones[0].bbox[1], 0)     # Touches top boundary
        self.assertEqual(phones[1].bbox[3], 480)   # Touches bottom boundary

    def test_real_screenshots_positive_and_negative_with_efficientdet(self) -> None:
        # Validate real EfficientDet-Lite0 behavior on actual saved webcam screenshots
        pos_full = Path("anomaly_evidence/phone_detected_20261221_111451_451_0006.jpg")
        pos_right_remote = Path("anomaly_evidence/phone_detected_20261221_104250_796_0001.jpg")
        pos_hand_occluded = Path("anomaly_evidence/phone_detected_20261221_111956_978_0010.jpg")
        neg_no_phone = Path("anomaly_evidence/sustained_head_movement_20261221_103235_896_0018.jpg")

        detector = PhoneDetector(
            score_threshold=0.25,
            enable_multi_scale=True,
            include_edge_crops=True,
            crops_per_cycle=None,
        )
        try:
            self.assertTrue(detector.available, detector.status_message)
            if pos_full.exists():
                rgb = cv2.cvtColor(cv2.imread(str(pos_full)), cv2.COLOR_BGR2RGB)
                self.assertGreaterEqual(len(detector.detect(rgb, timestamp_ms=100)), 1)
            if pos_right_remote.exists():
                rgb = cv2.cvtColor(cv2.imread(str(pos_right_remote)), cv2.COLOR_BGR2RGB)
                self.assertGreaterEqual(len(detector.detect(rgb, timestamp_ms=200)), 1)
            if pos_hand_occluded.exists():
                rgb = cv2.cvtColor(cv2.imread(str(pos_hand_occluded)), cv2.COLOR_BGR2RGB)
                self.assertGreaterEqual(len(detector.detect(rgb, timestamp_ms=300)), 1)
            if neg_no_phone.exists():
                rgb = cv2.cvtColor(cv2.imread(str(neg_no_phone)), cv2.COLOR_BGR2RGB)
                self.assertEqual(len(detector.detect(rgb, timestamp_ms=400)), 0)
        finally:
            detector.close()

    def test_priority_tracking_crop_runs_first_and_skips_duplicate_tile(self) -> None:
        from AI.computer_vision.object_detection.phone_detection import expand_bbox_to_crop

        # Left-edge & right-edge tracking ROI crops stay cleanly inside frame bounds
        left_roi = expand_bbox_to_crop((4, 180, 44, 260), 640, 480)
        right_roi = expand_bbox_to_crop((598, 180, 636, 260), 640, 480)
        self.assertEqual(left_roi[0], 0)
        self.assertEqual(right_roi[2], 640)
        self.assertGreaterEqual(left_roi[1], 0)
        self.assertLessEqual(right_roi[3], 480)

        def script_fn(img, call_idx):
            # Call 0 is full-frame; Call 1 MUST be the priority tracking ROI crop
            if call_idx == 1:
                return [DetectedObject("cell phone", 0.42, (80, 80, 120, 160))]
            return []

        mock = _MockSharedDetector(script_fn)
        det = PhoneDetector(
            shared_detector=mock,
            score_threshold=0.30,
            enable_multi_scale=True,
            include_edge_crops=True,
            crops_per_cycle=2,
        )
        frame = np.zeros((480, 640, 3), dtype=np.uint8)
        phones = det.detect(frame, timestamp_ms=500, priority_crop_box=left_roi)
        self.assertEqual(len(phones), 1)
        self.assertEqual(phones[0].crop_index, -1)
        self.assertEqual(det.last_diagnostics["evaluated_crops"][0]["crop_index"], -1)
        self.assertTrue(det.last_diagnostics["full_frame_evaluated"])
        self.assertEqual(det.last_diagnostics["priority_crop_box"], left_roi)
        self.assertEqual(len(det.last_diagnostics["filtered_candidates"]), 1)


class TestRealModelSmoke(unittest.TestCase):
    def test_real_efficientdet_shared_monitor_runs_cleanly(self) -> None:
        monitor = SupportingEvidenceMonitor(run_every_n_frames=10)
        try:
            self.assertTrue(monitor.available, monitor.status_message)
            # Verify PhoneDetector and PersonDetector share the exact same _SharedObjectDetector
            self.assertIs(monitor.phone_detector._shared, monitor._shared)
            self.assertIs(monitor.person_detector._shared, monitor._shared)

            frame = np.zeros((480, 640, 3), dtype=np.uint8)
            for i in range(12):
                res = monitor.update(frame, timestamp_ms=1000 + i * 33)
                self.assertIn("phone_detected", res)
                self.assertIn("person_count", res)
        finally:
            monitor.close()


if __name__ == "__main__":
    unittest.main(verbosity=2)
