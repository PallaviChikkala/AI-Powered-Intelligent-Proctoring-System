"""Optional person detection using MediaPipe Tasks ObjectDetector.

Designed as supporting evidence alongside MediaPipe Face Landmarker multiple-face
detection — never as sole proof of cheating. Gracefully disables itself if no
local EfficientDet .tflite model file is present.
"""

from dataclasses import asdict
from datetime import datetime
import time
from typing import Callable, Dict, List, Optional, Sequence

import numpy as np

from AI.computer_vision.object_detection.phone_detection import (
    DEFAULT_OBJECT_MODEL_PATH,
    DetectedObject,
    PhoneDetectedEvent,
    PhoneDetector,
    _SharedObjectDetector,
)


class PersonDetector:
    """Optional additional-person detector providing supporting evidence only."""

    PERSON_LABELS = frozenset({"person"})

    def __init__(
        self,
        model_path: str = DEFAULT_OBJECT_MODEL_PATH,
        score_threshold: float = 0.50,
        shared_detector: Optional[_SharedObjectDetector] = None,
    ) -> None:
        self.score_threshold = float(score_threshold)
        self._owns_detector = shared_detector is None
        self._shared = shared_detector or _SharedObjectDetector(
            model_path=model_path,
            score_threshold=self.score_threshold,
        )

    @property
    def available(self) -> bool:
        return self._shared.available

    @property
    def status_message(self) -> str:
        return self._shared.status_message

    def filter_persons(self, objects: Sequence[DetectedObject]) -> List[DetectedObject]:
        """Filter already-detected objects to person detections."""
        return [
            obj
            for obj in objects
            if obj.label in self.PERSON_LABELS and obj.score >= self.score_threshold
        ]

    def detect(self, rgb_frame: np.ndarray, timestamp_ms: Optional[int] = None) -> List[DetectedObject]:
        """Detect people in an RGB frame."""
        return self.filter_persons(self._shared.detect(rgb_frame, timestamp_ms=timestamp_ms))

    def close(self) -> None:
        if self._owns_detector:
            self._shared.close()


class SupportingEvidenceMonitor:
    """Combines optional phone & person detections into supporting evidence metadata.

    Runs the shared ObjectDetector at most once every `run_every_n_frames` frames
    to preserve real-time FPS and avoid duplicate model instances.
    """

    def __init__(
        self,
        model_path: str = DEFAULT_OBJECT_MODEL_PATH,
        run_every_n_frames: int = 5,
        score_threshold: float = 0.25,
        phone_score_threshold: float = 0.25,
        phone_high_confidence_threshold: float = 0.45,
        phone_confirm_window_sec: float = 1.5,
        phone_confirm_required_updates: int = 2,
        person_score_threshold: float = 0.50,
        phone_multi_scale: bool = True,
        phone_crops_per_cycle: int = 2,
        phone_include_edge_crops: bool = True,
        phone_hold_window_sec: float = 0.9,
        phone_absence_reset_sec: float = 2.0,
        phone_absence_reset_updates: Optional[int] = None,
        verbose_logging: bool = False,
        diagnostic_mode: bool = False,
    ) -> None:
        self.run_every_n_frames = max(1, int(run_every_n_frames))
        self.phone_score_threshold = float(phone_score_threshold)
        self.phone_high_confidence_threshold = max(
            self.phone_score_threshold, float(phone_high_confidence_threshold)
        )
        self.phone_confirm_window_sec = max(0.1, float(phone_confirm_window_sec))
        self.phone_confirm_required_updates = max(1, int(phone_confirm_required_updates))
        self.phone_hold_window_sec = max(0.0, float(phone_hold_window_sec))
        self.phone_absence_reset_sec = max(0.0, float(phone_absence_reset_sec))
        self.verbose_logging = bool(verbose_logging)
        self.diagnostic_mode = bool(diagnostic_mode)

        detector_prefilter = min(
            float(score_threshold),
            float(phone_score_threshold),
            float(person_score_threshold),
        )
        self._shared = _SharedObjectDetector(
            model_path=model_path,
            score_threshold=detector_prefilter,
        )
        self.phone_detector = PhoneDetector(
            shared_detector=self._shared,
            score_threshold=phone_score_threshold,
            enable_multi_scale=phone_multi_scale,
            include_edge_crops=phone_include_edge_crops,
            crops_per_cycle=phone_crops_per_cycle,
            early_exit_score_threshold=self.phone_high_confidence_threshold,
        )
        self.person_detector = PersonDetector(
            shared_detector=self._shared,
            score_threshold=person_score_threshold,
        )
        self._frame_counter: int = 0
        self.last_phones: List[DetectedObject] = []
        self.last_persons: List[DetectedObject] = []

        # Duplicate screenshot prevention & two-tier temporal confirmation for PHONE_DETECTED
        self._phone_active: bool = False
        self._last_phone_seen_time: Optional[float] = None
        self._active_phone_tile_index: Optional[int] = None
        self._pending_phone_count: int = 0
        self._pending_phone_first_time: Optional[float] = None
        self._pending_phone_tile_index: Optional[int] = None
        self._first_raw_phone_time: Optional[float] = None
        self.last_diagnostics: Dict[str, object] = {}
        self.phone_event_history: List[PhoneDetectedEvent] = []

    @property
    def available(self) -> bool:
        return self._shared.available

    @property
    def status_message(self) -> str:
        return self._shared.status_message

    def update(
        self,
        rgb_frame: np.ndarray,
        timestamp_ms: Optional[int] = None,
        face_count: int = 1,
        screenshot_capture_fn: Optional[Callable[[str], Optional[str]]] = None,
        annotated_capture_fn: Optional[Callable[[Sequence[DetectedObject]], Optional[str]]] = None,
        priority_tile_index: Optional[int] = None,
        priority_crop_box: Optional[tuple] = None,
    ) -> Dict[str, object]:
        """Return supporting evidence dict; never flags cheating on its own."""
        face_count = max(0, int(face_count))
        frame_capture_monotonic = time.monotonic()
        phone_event: Optional[PhoneDetectedEvent] = None
        ran_detection = False

        if self._shared.available:
            self._frame_counter += 1
            if (self._frame_counter - 1) % self.run_every_n_frames == 0:
                ran_detection = True
                t_inf_start = time.perf_counter()
                full_objects = self._shared.detect(rgb_frame, timestamp_ms=timestamp_ms)
                if self.verbose_logging:
                    print(
                        "[RAW OBJECTS]",
                        [(obj.label, round(obj.score, 3)) for obj in full_objects],
                    )

                self.last_persons = self.person_detector.filter_persons(full_objects)
                internal_priority_tile = (
                    self._active_phone_tile_index
                    if self._phone_active
                    else self._pending_phone_tile_index
                )
                effective_priority_tile = (
                    priority_tile_index
                    if priority_tile_index is not None
                    else internal_priority_tile
                )
                candidate_phones = self.phone_detector.detect(
                    rgb_frame,
                    timestamp_ms=timestamp_ms,
                    precomputed_full_frame=full_objects,
                    priority_tile_index=effective_priority_tile,
                    priority_crop_box=priority_crop_box,
                )
                inference_duration_ms = round((time.perf_counter() - t_inf_start) * 1000.0, 2)

                now = time.monotonic()
                phone_diag = dict(self.phone_detector.last_diagnostics)
                raw_scores = phone_diag.get("raw_phone_confidences_before_filter", [])
                evaluated_tile_indices = {
                    c["crop_index"]
                    for c in phone_diag.get("evaluated_crops", [])
                    if c.get("crop_index") is not None
                }
                if raw_scores and self._first_raw_phone_time is None:
                    self._first_raw_phone_time = frame_capture_monotonic
                elif not raw_scores and not self._phone_active:
                    self._first_raw_phone_time = None

                if (
                    self._phone_active
                    and self._last_phone_seen_time is not None
                    and (now - self._last_phone_seen_time) > self.phone_absence_reset_sec
                ):
                    self._phone_active = False
                    self._last_phone_seen_time = None
                    self._active_phone_tile_index = None
                    self.last_phones = []

                time_to_detect_ms: Optional[float] = None
                time_to_event_ms: Optional[float] = None
                confirmed_phones: List[DetectedObject] = []
                fresh_confirmed_detection = False

                if candidate_phones:
                    best_phone = max(candidate_phones, key=lambda p: p.score)
                    if best_phone.score >= self.phone_high_confidence_threshold:
                        confirmed_phones = candidate_phones
                        fresh_confirmed_detection = True
                        self._active_phone_tile_index = best_phone.crop_index
                        self._pending_phone_count = 0
                        self._pending_phone_first_time = None
                        self._pending_phone_tile_index = None
                    else:
                        within_window = (
                            self._pending_phone_first_time is not None
                            and (now - self._pending_phone_first_time) <= self.phone_confirm_window_sec
                        )
                        if within_window:
                            self._pending_phone_count += 1
                            self._pending_phone_tile_index = best_phone.crop_index
                        else:
                            self._pending_phone_first_time = now
                            self._pending_phone_count = 1
                            self._pending_phone_tile_index = best_phone.crop_index

                        if self._pending_phone_count >= self.phone_confirm_required_updates:
                            confirmed_phones = candidate_phones
                            fresh_confirmed_detection = True
                            self._active_phone_tile_index = best_phone.crop_index
                            self._pending_phone_count = 0
                            self._pending_phone_first_time = None
                            self._pending_phone_tile_index = None
                else:
                    if self._pending_phone_count > 0:
                        window_expired = (
                            self._pending_phone_first_time is None
                            or (now - self._pending_phone_first_time) > self.phone_confirm_window_sec
                        )
                        pending_tile_missed = (
                            self._pending_phone_tile_index is None
                            or self._pending_phone_tile_index in evaluated_tile_indices
                        )
                        if window_expired or pending_tile_missed:
                            self._pending_phone_count = 0
                            self._pending_phone_first_time = None
                            self._pending_phone_tile_index = None

                # Preserve confirmed state across rotating crop cycles within hold window
                # without refreshing _last_phone_seen_time on empty or unconfirmed frames.
                if (
                    not fresh_confirmed_detection
                    and self._phone_active
                    and self.last_phones
                    and self._last_phone_seen_time is not None
                ):
                    within_hold = (now - self._last_phone_seen_time) <= self.phone_hold_window_sec
                    if within_hold:
                        confirmed_phones = list(self.last_phones)
                    else:
                        self._active_phone_tile_index = None

                self.last_phones = confirmed_phones

                if fresh_confirmed_detection:
                    detect_done_monotonic = time.monotonic()
                    if self._first_raw_phone_time is not None:
                        time_to_detect_ms = round(
                            (detect_done_monotonic - self._first_raw_phone_time) * 1000.0, 2
                        )
                    self._last_phone_seen_time = now
                    if not self._phone_active:
                        self._phone_active = True
                        best_phone = max(self.last_phones, key=lambda p: p.score)
                        screenshot_path = (
                            screenshot_capture_fn("PHONE_DETECTED")
                            if screenshot_capture_fn is not None
                            else None
                        )
                        annotated_path = (
                            annotated_capture_fn(self.last_phones)
                            if annotated_capture_fn is not None
                            else None
                        )
                        phone_event = PhoneDetectedEvent(
                            event_type="PHONE_DETECTED",
                            timestamp=datetime.now().isoformat(timespec="milliseconds"),
                            detected_at_epoch=time.time(),
                            confidence=best_phone.score,
                            bbox=best_phone.bbox,
                            screenshot_path=screenshot_path,
                            detection_method=best_phone.detection_method,
                            annotated_screenshot_path=annotated_path,
                        )
                        self.phone_event_history.append(phone_event)
                        time_to_event_ms = round(
                            (time.monotonic() - detect_done_monotonic) * 1000.0, 2
                        )

                sticky_hold_remaining_sec = 0.0
                if (
                    self._phone_active
                    and self.last_phones
                    and self._last_phone_seen_time is not None
                ):
                    sticky_hold_remaining_sec = round(
                        max(0.0, self.phone_hold_window_sec - (now - self._last_phone_seen_time)),
                        3,
                    )

                self.last_diagnostics = {
                    "frame_number": self._frame_counter,
                    "frame_timestamp_ms": timestamp_ms,
                    "frame_capture_monotonic": round(frame_capture_monotonic, 6),
                    "inference_duration_ms": inference_duration_ms,
                    "raw_objects": [
                        (obj.label, round(float(obj.score), 4)) for obj in full_objects
                    ],
                    "raw_phone_confidences_before_filter": raw_scores,
                    "full_frame_evaluated": phone_diag.get("full_frame_evaluated", True),
                    "full_frame_source": phone_diag.get("full_frame_source", "precomputed"),
                    "full_frame_detections": phone_diag.get("full_frame_detections", 0),
                    "crop_detections": phone_diag.get("crop_detections", 0),
                    "crops_evaluated": phone_diag.get("crops_evaluated", 0),
                    "evaluated_crops": phone_diag.get("evaluated_crops", []),
                    "rejected_candidates": phone_diag.get("rejected_candidates", []),
                    "filtered_candidates": phone_diag.get("filtered_candidates", []),
                    "priority_tile_index": phone_diag.get("priority_tile_index"),
                    "priority_crop_box": phone_diag.get("priority_crop_box"),
                    "detection_methods": phone_diag.get("detection_methods", []),
                    "early_exit": phone_diag.get("early_exit", False),
                    "pending_confirm_count": self._pending_phone_count,
                    "pending_confirm_tile_index": self._pending_phone_tile_index,
                    "last_confirmed_detection_time": (
                        round(self._last_phone_seen_time, 6)
                        if self._last_phone_seen_time is not None
                        else None
                    ),
                    "sticky_hold_remaining_sec": sticky_hold_remaining_sec,
                    "phone_detected": len(self.last_phones) > 0,
                    "time_visible_to_detection_ms": time_to_detect_ms,
                    "time_detection_to_event_ms": time_to_event_ms,
                }

                if self.diagnostic_mode:
                    print(
                        f"[PHONE DIAG] frame={self._frame_counter}, "
                        f"crops={phone_diag.get('evaluated_crops', [])}, "
                        f"raw_conf={raw_scores}, "
                        f"methods={phone_diag.get('detection_methods', [])}, "
                        f"confirm_count={self._pending_phone_count}, "
                        f"phone_detected={len(self.last_phones) > 0}"
                    )

                if self.verbose_logging:
                    print(
                        f"[PHONE EVIDENCE] detected={len(self.last_phones) > 0}, "
                        f"count={len(self.last_phones)} | diag={self.last_diagnostics}"
                    )

        phone_detected = len(self.last_phones) > 0
        person_count = len(self.last_persons)
        additional_person_detected = person_count > 1 or face_count > 1
        elevated = phone_detected or additional_person_detected
        object_detection_cached = self._shared.available and not ran_detection
        object_detection_source = (
            "current" if ran_detection else ("cached" if self._shared.available else "unavailable")
        )

        if self.verbose_logging or (ran_detection and additional_person_detected):
            print(
                f"[PERSON EVIDENCE] face_count={face_count}, "
                f"person_count={person_count}, "
                f"additional_person_detected={additional_person_detected}, "
                f"object_detection={object_detection_source}"
            )

        return {
            "object_detector_available": self._shared.available,
            "object_detection_cached": object_detection_cached,
            "object_detection_source": object_detection_source,
            "phone_detected": phone_detected,
            "phone_count": len(self.last_phones),
            "phone_detections": [asdict(p) for p in self.last_phones],
            "phone_event": phone_event.to_dict() if phone_event is not None else None,
            "face_count": face_count,
            "person_count": person_count,
            "additional_person_detected": additional_person_detected,
            "confidence_level": "elevated" if elevated else "standard",
            "diagnostics": dict(self.last_diagnostics),
        }

    def close(self) -> None:
        self._shared.close()
