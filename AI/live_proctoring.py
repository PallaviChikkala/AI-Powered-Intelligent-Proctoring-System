"""Live exam-frame AI proctoring analyzer integrated with FastAPI.

Reuses the existing MediaPipe Face Landmarker model and SupportingEvidenceMonitor
(shared EfficientDet-Lite0 PhoneDetector + PersonDetector) so that actual student
webcam frames are analyzed accurately during active examinations.
"""

from __future__ import annotations

import base64
from dataclasses import dataclass, field
from datetime import datetime
import math
import os
from pathlib import Path
import threading
import time
from typing import Any, Dict, List, Optional, Set, Tuple

import cv2
import mediapipe as mp
import numpy as np

from AI.computer_vision.object_detection.phone_detection import (
    compute_iou,
    expand_bbox_to_crop,
    is_spatially_associated,
)
from AI.computer_vision.object_detection.person_detection import SupportingEvidenceMonitor

_REPO_ROOT = Path(__file__).resolve().parent.parent
FACE_MODEL_PATH = str(_REPO_ROOT / "AI/computer_vision/facial_landmarks/face_landmarker.task")
OBJECT_MODEL_PATH = str(_REPO_ROOT / "AI/computer_vision/models/efficientdet_lite0.tflite")
EVIDENCE_DIR = _REPO_ROOT / "uploads/evidence"

# Canonical 3D face model points (in mm, camera-facing coordinates) matching
# MediaPipe FaceLandmarker indices: 1, 152, 33, 263, 61, 291.
_MODEL_POINTS_3D = np.array(
    [
        (0.0, 0.0, 0.0),          # Nose tip (1)
        (0.0, -330.0, -65.0),     # Chin (152)
        (-225.0, 170.0, -135.0),  # Left eye outer corner in raw image (33)
        (225.0, 170.0, -135.0),   # Right eye outer corner in raw image (263)
        (-150.0, -150.0, -125.0), # Left mouth corner (61)
        (150.0, -150.0, -125.0),  # Right mouth corner (291)
    ],
    dtype=np.float64,
)

# Valid mobile-phone labels emitted by COCO / EfficientDet-Lite0
_VALID_PHONE_LABELS = frozenset({"cell phone", "mobile phone", "phone"})


@dataclass
class _SessionState:
    attempt_id: str
    last_timestamp_ms: int = 0
    face_missing_since: Optional[float] = None
    gaze_away_since: Optional[float] = None
    movement_since: Dict[str, float] = field(default_factory=dict)
    last_event_at: Dict[str, float] = field(default_factory=dict)
    smoothed_yaw: Optional[float] = None
    smoothed_pitch: Optional[float] = None
    smoothed_roll: Optional[float] = None
    phone_confirm_count: int = 0
    phone_last_bbox: Optional[Tuple[int, int, int, int]] = None
    phone_last_seen_at: Optional[float] = None
    phone_last_tile_index: Optional[int] = None
    phone_last_confirmed: bool = False
    frame_index: int = 0


def estimate_head_pose_angles(
    landmarks: Any,
    frame_width: int = 640,
    frame_height: int = 480,
) -> Dict[str, Any]:
    """Compute yaw, pitch, and roll (in degrees) from MediaPipe FaceLandmarker points.

    Sign conventions (non-mirrored webcam image, subject facing camera):
      - yaw > 0: head turned toward subject's LEFT (nose shifted toward +x in image)
      - yaw < 0: head turned toward subject's RIGHT (nose shifted toward -x in image)
      - pitch > 0: looking DOWN (nose shifted downward toward +y)
      - pitch < 0: looking UP (nose shifted upward toward -y)
      - roll > 0: head tilted toward subject's LEFT (image +x eye corner lower in y)
      - roll < 0: head tilted toward subject's RIGHT (image -x eye corner lower in y)
    """
    try:
        nose = landmarks[1]
        chin = landmarks[152]
        eye_a = landmarks[33]   # Usually smaller x (left side of raw image)
        eye_b = landmarks[263]  # Usually larger x (right side of raw image)
        mouth_a = landmarks[61]
        mouth_b = landmarks[291]

        # Ensure left/right image points are ordered consistently by x for roll/yaw
        eye_min_x, eye_max_x = (eye_a, eye_b) if eye_a.x <= eye_b.x else (eye_b, eye_a)
        dx = (eye_max_x.x - eye_min_x.x) * frame_width
        dy = (eye_max_x.y - eye_min_x.y) * frame_height
        geo_roll = float(math.degrees(math.atan2(dy, max(1e-4, abs(dx)))))

        eye_mid_x = (eye_min_x.x + eye_max_x.x) * 0.5
        eye_width = max(1e-4, abs(eye_max_x.x - eye_min_x.x))
        geo_yaw = float(max(-75.0, min(75.0, ((nose.x - eye_mid_x) / eye_width) * 90.0)))

        forehead = landmarks[10]
        face_mid_y = (forehead.y + chin.y) * 0.5
        face_height = max(1e-4, abs(chin.y - forehead.y))
        # Neutral nose tip sits slightly below midpoint (~ +0.06..0.10 of face height)
        geo_pitch = float(max(-60.0, min(60.0, (((nose.y - face_mid_y) / face_height) - 0.08) * 120.0)))

        # Attempt 3D solvePnP for higher accuracy when camera geometry is well-conditioned
        image_points = np.array(
            [
                (nose.x * frame_width, nose.y * frame_height),
                (chin.x * frame_width, chin.y * frame_height),
                (eye_min_x.x * frame_width, eye_min_x.y * frame_height),
                (eye_max_x.x * frame_width, eye_max_x.y * frame_height),
                (mouth_a.x * frame_width, mouth_a.y * frame_height),
                (mouth_b.x * frame_width, mouth_b.y * frame_height),
            ],
            dtype=np.float64,
        )

        focal_length = float(max(frame_width, frame_height))
        camera_matrix = np.array(
            [
                [focal_length, 0.0, frame_width * 0.5],
                [0.0, focal_length, frame_height * 0.5],
                [0.0, 0.0, 1.0],
            ],
            dtype=np.float64,
        )
        dist_coeffs = np.zeros((4, 1), dtype=np.float64)

        success, rvec, _ = cv2.solvePnP(
            _MODEL_POINTS_3D,
            image_points,
            camera_matrix,
            dist_coeffs,
            flags=cv2.SOLVEPNP_ITERATIVE,
        )
        if success:
            rmat, _ = cv2.Rodrigues(rvec)
            angles, _, _, _, _, _ = cv2.RQDecomp3x3(rmat)
            # Blend PnP only when finite and reasonable; otherwise keep geometric estimate
            pnp_yaw = float(angles[1])
            pnp_pitch = float(angles[0])
            pnp_roll = float(angles[2])
            if (
                math.isfinite(pnp_yaw)
                and math.isfinite(pnp_pitch)
                and math.isfinite(pnp_roll)
                and abs(pnp_yaw) <= 85.0
                and abs(pnp_pitch) <= 85.0
            ):
                # Keep sign anchored to geometric roll/yaw so front/back flips never invert left/right
                yaw = geo_yaw if (abs(geo_yaw) > 8.0 and (geo_yaw * pnp_yaw) < 0) else (0.55 * geo_yaw + 0.45 * pnp_yaw)
                pitch = geo_pitch if (abs(geo_pitch) > 10.0 and (geo_pitch * pnp_pitch) < 0) else (0.65 * geo_pitch + 0.35 * pnp_pitch)
                roll = geo_roll
            else:
                yaw, pitch, roll = geo_yaw, geo_pitch, geo_roll
        else:
            yaw, pitch, roll = geo_yaw, geo_pitch, geo_roll

        return {
            "ok": True,
            "yaw": round(float(yaw), 2),
            "pitch": round(float(pitch), 2),
            "roll": round(float(roll), 2),
        }
    except Exception:
        return {"ok": False, "yaw": 0.0, "pitch": 0.0, "roll": 0.0}


def classify_head_pose(
    yaw: float,
    pitch: float,
    roll: float,
    yaw_threshold: float = 18.0,
    pitch_up_threshold: float = -15.0,
    pitch_down_threshold: float = 18.0,
    roll_threshold: float = 15.0,
) -> Dict[str, Any]:
    """Classify smoothed yaw/pitch/roll angles into explicit movement booleans."""
    turn_left = yaw >= yaw_threshold
    turn_right = yaw <= -yaw_threshold
    looking_up = pitch <= pitch_up_threshold
    looking_down = pitch >= pitch_down_threshold
    tilt_left = roll >= roll_threshold
    tilt_right = roll <= -roll_threshold

    if turn_left:
        direction = "LEFT"
    elif turn_right:
        direction = "RIGHT"
    elif looking_up:
        direction = "UP"
    elif looking_down:
        direction = "DOWN"
    elif tilt_left:
        direction = "TILT_LEFT"
    elif tilt_right:
        direction = "TILT_RIGHT"
    else:
        direction = "CENTER"

    return {
        "yaw": round(float(yaw), 2),
        "pitch": round(float(pitch), 2),
        "roll": round(float(roll), 2),
        "headTurnLeft": bool(turn_left),
        "headTurnRight": bool(turn_right),
        "headTiltLeft": bool(tilt_left),
        "headTiltRight": bool(tilt_right),
        "lookingUp": bool(looking_up),
        "lookingDown": bool(looking_down),
        "direction": direction,
        "detectionStatus": "DETECTED",
    }


def _estimate_gaze_direction(landmarks: Any) -> str:
    """Estimate coarse iris gaze direction relative to left/right eye corners."""
    try:
        if len(landmarks) < 474:
            return "CENTER"
        l_outer = landmarks[33]
        l_inner = landmarks[133]
        l_iris = landmarks[468]
        span = l_inner.x - l_outer.x
        if abs(span) < 1e-4:
            return "CENTER"
        ratio = (l_iris.x - l_outer.x) / span
        if ratio < 0.30:
            return "RIGHT"
        if ratio > 0.70:
            return "LEFT"
        return "CENTER"
    except Exception:
        return "CENTER"


def _bbox_to_dict(bbox: Optional[Tuple[int, int, int, int]]) -> Optional[Dict[str, int]]:
    if bbox is None or len(bbox) != 4:
        return None
    x1, y1, x2, y2 = bbox
    return {"x1": int(x1), "y1": int(y1), "x2": int(x2), "y2": int(y2)}


class LiveProctoringEngine:
    """Thread-safe singleton wrapper reusing existing MediaPipe + EfficientDet-Lite0 monitors."""

    def __init__(
        self,
        face_missing_threshold_sec: float = 3.0,
        gaze_away_threshold_sec: float = 3.0,
        head_pose_threshold_sec: float = 2.0,
        event_cooldown_sec: float = 8.0,
        phone_min_confidence: float = 0.30,
        phone_high_confidence: float = 0.65,
        phone_confirm_frames: int = 2,
        phone_tracking_window_sec: float = 7.0,
        phone_min_box_side_px: int = 10,
        phone_min_box_area_px: int = 200,
        phone_crops_per_cycle: int = 3,
        phone_diagnostics: Optional[bool] = None,
        yaw_threshold_deg: float = 18.0,
        pitch_up_threshold_deg: float = -15.0,
        pitch_down_threshold_deg: float = 18.0,
        roll_threshold_deg: float = 15.0,
        pose_ema_alpha: float = 0.65,
    ) -> None:
        self.face_missing_threshold_sec = float(face_missing_threshold_sec)
        self.gaze_away_threshold_sec = float(gaze_away_threshold_sec)
        self.head_pose_threshold_sec = float(head_pose_threshold_sec)
        self.event_cooldown_sec = float(event_cooldown_sec)
        self.phone_min_confidence = float(phone_min_confidence)
        self.phone_high_confidence = float(phone_high_confidence)
        self.phone_confirm_frames = max(1, int(phone_confirm_frames))
        self.phone_tracking_window_sec = float(phone_tracking_window_sec)
        self.phone_min_box_side_px = max(1, int(phone_min_box_side_px))
        self.phone_min_box_area_px = max(1, int(phone_min_box_area_px))
        self.phone_crops_per_cycle = max(1, int(phone_crops_per_cycle))
        if phone_diagnostics is None:
            env_flag = os.getenv("PHONE_DETECTION_DIAGNOSTICS", "").strip().lower()
            self.phone_diagnostics = env_flag in ("1", "true", "yes", "on")
        else:
            self.phone_diagnostics = bool(phone_diagnostics)
        self.yaw_threshold_deg = float(yaw_threshold_deg)
        self.pitch_up_threshold_deg = float(pitch_up_threshold_deg)
        self.pitch_down_threshold_deg = float(pitch_down_threshold_deg)
        self.roll_threshold_deg = float(roll_threshold_deg)
        self.pose_ema_alpha = float(pose_ema_alpha)

        self._lock = threading.Lock()
        self._sessions: Dict[str, _SessionState] = {}
        self._closed_attempts: Set[str] = set()
        self._face_landmarker: Optional[Any] = None
        self._supporting_monitor: Optional[SupportingEvidenceMonitor] = None
        self._init_error: Optional[str] = None
        self._initialized = False

    def _ensure_models(self) -> None:
        if self._initialized:
            return
        self._initialized = True
        EVIDENCE_DIR.mkdir(parents=True, exist_ok=True)
        try:
            if Path(FACE_MODEL_PATH).exists():
                BaseOptions = mp.tasks.BaseOptions
                FaceLandmarker = mp.tasks.vision.FaceLandmarker
                FaceLandmarkerOptions = mp.tasks.vision.FaceLandmarkerOptions
                VisionRunningMode = mp.tasks.vision.RunningMode
                options = FaceLandmarkerOptions(
                    base_options=BaseOptions(model_asset_path=FACE_MODEL_PATH),
                    running_mode=VisionRunningMode.IMAGE,
                    num_faces=5,
                    min_face_detection_confidence=0.5,
                    min_face_presence_confidence=0.5,
                    min_tracking_confidence=0.5,
                )
                self._face_landmarker = FaceLandmarker.create_from_options(options)
            else:
                self._init_error = f"FaceLandmarker model missing at {FACE_MODEL_PATH}"
        except Exception as exc:
            self._init_error = f"FaceLandmarker init failed: {exc}"

        try:
            # Disable internal sticky hold here; LiveProctoringEngine runs explicit
            # multi-frame confirmation + IoU tracking so stale predictions never fire alerts.
            self._supporting_monitor = SupportingEvidenceMonitor(
                model_path=OBJECT_MODEL_PATH,
                run_every_n_frames=1,
                phone_score_threshold=self.phone_min_confidence,
                phone_high_confidence_threshold=self.phone_high_confidence,
                phone_confirm_required_updates=1,
                phone_hold_window_sec=0.0,
                person_score_threshold=0.50,
                phone_multi_scale=True,
                phone_crops_per_cycle=self.phone_crops_per_cycle,
                diagnostic_mode=self.phone_diagnostics,
            )
        except Exception as exc:
            self._supporting_monitor = None
            msg = f"SupportingEvidenceMonitor init failed: {exc}"
            self._init_error = f"{self._init_error}; {msg}" if self._init_error else msg

    def _should_emit(self, state: _SessionState, event_type: str, now: float) -> bool:
        last = state.last_event_at.get(event_type, 0.0)
        if now - last < self.event_cooldown_sec:
            return False
        state.last_event_at[event_type] = now
        return True

    def _save_evidence(self, bgr_frame: np.ndarray, attempt_id: str, event_type: str) -> Tuple[Optional[str], Optional[str]]:
        """Persist evidence JPEG to absolute uploads/evidence dir and return (url, base64)."""
        try:
            EVIDENCE_DIR.mkdir(parents=True, exist_ok=True)
            ts = datetime.utcnow().strftime("%Y%m%d_%H%M%S_%f")[:-3]
            safe_type = event_type.lower()
            filename = f"{safe_type}_att{attempt_id}_{ts}.jpg"
            out_path = EVIDENCE_DIR / filename
            ok_encode, buf = cv2.imencode(".jpg", bgr_frame, [int(cv2.IMWRITE_JPEG_QUALITY), 85])
            if not ok_encode:
                return None, None
            raw_bytes = buf.tobytes()
            out_path.write_bytes(raw_bytes)
            b64 = base64.b64encode(raw_bytes).decode("ascii")
            return f"/uploads/evidence/{filename}", b64
        except Exception:
            return None, None

    def health_status(self) -> Dict[str, Any]:
        return {
            "initialized": self._initialized,
            "faceModelExists": Path(FACE_MODEL_PATH).exists(),
            "objectModelExists": Path(OBJECT_MODEL_PATH).exists(),
            "faceLandmarkerReady": self._face_landmarker is not None,
            "objectDetectorReady": self._supporting_monitor is not None and self._supporting_monitor.available,
            "evidenceDir": str(EVIDENCE_DIR),
            "lastError": self._init_error,
        }

    def _update_phone_state(
        self,
        state: _SessionState,
        raw_phones: List[Any],
        now: float,
        frame_shape: Tuple[int, int],
        detector_diagnostics: Optional[Dict[str, Any]] = None,
    ) -> Dict[str, Any]:
        """Validate raw phone detections, apply temporal + spatial confirmation."""
        frame_h, frame_w = frame_shape
        frame_area = max(1, frame_h * frame_w)
        valid_candidates: List[Tuple[float, Tuple[int, int, int, int], str, str, Optional[int]]] = []
        rejected: List[Dict[str, Any]] = []

        for obj in raw_phones:
            if isinstance(obj, dict):
                label_raw = obj.get("label")
                raw_score = obj.get("score")
                bbox = obj.get("bbox")
                method = str(obj.get("detection_method") or "full-frame")
                crop_index = obj.get("crop_index")
            else:
                label_raw = getattr(obj, "label", "")
                raw_score = getattr(obj, "score", None)
                bbox = getattr(obj, "bbox", None)
                method = str(getattr(obj, "detection_method", "full-frame") or "full-frame")
                crop_index = getattr(obj, "crop_index", None)
            label = str(label_raw or "").strip().lower()
            if label not in _VALID_PHONE_LABELS:
                rejected.append({"label": label, "score": raw_score, "method": method, "reason": "wrong_label"})
                continue
            if raw_score is None:
                rejected.append({"label": label, "score": None, "method": method, "reason": "missing_score"})
                continue
            try:
                score = float(raw_score)
            except (TypeError, ValueError):
                rejected.append({"label": label, "score": str(raw_score), "method": method, "reason": "invalid_score"})
                continue
            if not math.isfinite(score) or score <= 0.0:
                rejected.append({"label": label, "score": None, "method": method, "reason": "non_finite_or_zero_score"})
                continue
            if score < self.phone_min_confidence:
                rejected.append({
                    "label": label,
                    "score": round(score, 4),
                    "method": method,
                    "reason": f"below_min_confidence({score:.4f}<{self.phone_min_confidence:.4f})",
                })
                continue
            if not bbox or len(bbox) != 4:
                rejected.append({"label": label, "score": round(score, 4), "method": method, "reason": "invalid_bbox"})
                continue
            x1, y1, x2, y2 = (int(bbox[0]), int(bbox[1]), int(bbox[2]), int(bbox[3]))
            w = max(0, x2 - x1)
            h = max(0, y2 - y1)
            area = w * h
            if w < self.phone_min_box_side_px or h < self.phone_min_box_side_px or area < self.phone_min_box_area_px:
                rejected.append({
                    "label": label,
                    "score": round(score, 4),
                    "bbox": (x1, y1, x2, y2),
                    "method": method,
                    "reason": f"box_too_small({w}x{h}={area}px2)",
                })
                continue
            if area / float(frame_area) > 0.65:
                rejected.append({
                    "label": label,
                    "score": round(score, 4),
                    "bbox": (x1, y1, x2, y2),
                    "method": method,
                    "reason": f"box_area_too_large({area / float(frame_area):.2f}>0.65)",
                })
                continue
            valid_candidates.append((score, (x1, y1, x2, y2), label, method, crop_index))

        if not valid_candidates:
            had_state = state.phone_confirm_count > 0 or state.phone_last_bbox is not None
            expired = (
                state.phone_last_seen_at is None
                or (now - state.phone_last_seen_at) > self.phone_tracking_window_sec
            )
            if expired:
                state.phone_confirm_count = 0
                state.phone_last_bbox = None
                state.phone_last_seen_at = None
                state.phone_last_tile_index = None
                state.phone_last_confirmed = False
                state_action = "RESET_TRACKING_WINDOW_EXPIRED" if had_state else "NONE"
            else:
                state_action = (
                    "RETAINED_CONFIRMED" if state.phone_last_confirmed else "RETAINED_PENDING"
                )
            result = {
                "phoneDetected": False,
                "phoneConfidence": None,
                "phoneBoundingBox": None,
                "detectionStatus": "NO_PHONE",
                "reason": (
                    f"No valid mobile phone detection above threshold (tracking state: {state_action.lower()})."
                    if had_state and not expired
                    else "No valid mobile phone detection above threshold."
                ),
            }
            if self.phone_diagnostics:
                print(
                    f"[PHONE STATE] attempt={state.attempt_id} frame={state.frame_index} "
                    f"status=NO_PHONE action={state_action} confirm={state.phone_confirm_count}/{self.phone_confirm_frames} "
                    f"rejected={rejected} det={detector_diagnostics}"
                )
            return result

        best_score, best_bbox, best_label, best_method, best_crop_index = max(valid_candidates, key=lambda c: c[0])
        conf_pct = round(best_score * 100.0, 2)

        # Check temporal & spatial consistency (IoU OR containment OR bounded-motion center shift)
        elapsed_sec = (
            (now - state.phone_last_seen_at)
            if state.phone_last_seen_at is not None
            else None
        )
        is_recent = (
            elapsed_sec is not None
            and elapsed_sec <= self.phone_tracking_window_sec
        )
        spatially_consistent = False
        assoc_reason = "no_prior_bbox"
        if state.phone_last_bbox is not None:
            if is_recent:
                spatially_consistent, assoc_reason = is_spatially_associated(state.phone_last_bbox, best_bbox)
            else:
                assoc_reason = (
                    f"tracking_window_expired({elapsed_sec:.2f}s>{self.phone_tracking_window_sec:.2f}s)"
                )

        if is_recent and spatially_consistent:
            state.phone_confirm_count += 1
        elif is_recent and best_score >= self.phone_high_confidence:
            state.phone_confirm_count = max(state.phone_confirm_count + 1, self.phone_confirm_frames)
            assoc_reason = "high_confidence_override"
        else:
            state.phone_confirm_count = 1
            state.phone_last_tile_index = None
            state.phone_last_confirmed = False

        state.phone_last_bbox = best_bbox
        state.phone_last_seen_at = now
        if isinstance(best_crop_index, int) and best_crop_index >= 0:
            state.phone_last_tile_index = best_crop_index
        elif best_method == "full-frame":
            state.phone_last_tile_index = None

        if best_score >= self.phone_high_confidence or state.phone_confirm_count >= self.phone_confirm_frames:
            state.phone_last_confirmed = True
            result = {
                "phoneDetected": True,
                "phoneConfidence": conf_pct,
                "phoneBoundingBox": _bbox_to_dict(best_bbox),
                "detectionStatus": "CONFIRMED",
                "reason": (
                    f"Confirmed {best_label} detection (confidence {conf_pct:.1f}%, "
                    f"frames={state.phone_confirm_count}, method={best_method})."
                ),
            }
        else:
            state.phone_last_confirmed = False
            result = {
                "phoneDetected": False,
                "phoneConfidence": conf_pct,
                "phoneBoundingBox": _bbox_to_dict(best_bbox),
                "detectionStatus": "SUSPECTED",
                "reason": (
                    f"Suspected {best_label} (confidence {conf_pct:.1f}%, awaiting confirmation "
                    f"{state.phone_confirm_count}/{self.phone_confirm_frames}, method={best_method})."
                ),
            }

        if self.phone_diagnostics:
            elapsed_label = f"{elapsed_sec:.2f}s" if elapsed_sec is not None else "None"
            print(
                f"[PHONE STATE] attempt={state.attempt_id} frame={state.frame_index} "
                f"status={result['detectionStatus']} score={conf_pct:.2f}% bbox={best_bbox} "
                f"method={best_method} crop={best_crop_index} elapsed={elapsed_label} "
                f"assoc={assoc_reason} confirm={state.phone_confirm_count}/{self.phone_confirm_frames} "
                f"rejected={rejected} det={detector_diagnostics}"
            )
        return result

    def analyze_frame(
        self,
        attempt_id: str,
        image_bytes: bytes,
    ) -> Dict[str, Any]:
        aid = str(attempt_id)
        with self._lock:
            if aid in self._closed_attempts:
                return {
                    "ok": False,
                    "monitoringStopped": True,
                    "attemptId": aid,
                    "events": [],
                    "faceCount": 0,
                    "faceStatus": "STOPPED",
                    "phoneDetected": False,
                    "phoneConfidence": None,
                    "phoneBoundingBox": None,
                    "detectionStatus": "STOPPED",
                    "reason": "Monitoring session is closed for this submitted attempt.",
                    "additionalPersonDetected": False,
                    "gazeDirection": "UNKNOWN",
                    "headPoseDirection": "UNKNOWN",
                    "headPose": {
                        "yaw": 0.0,
                        "pitch": 0.0,
                        "roll": 0.0,
                        "headTurnLeft": False,
                        "headTurnRight": False,
                        "headTiltLeft": False,
                        "headTiltRight": False,
                        "lookingUp": False,
                        "lookingDown": False,
                        "detectionStatus": "STOPPED",
                    },
                }

        arr = np.frombuffer(image_bytes, dtype=np.uint8)
        bgr = cv2.imdecode(arr, cv2.IMREAD_COLOR)
        if bgr is None:
            return {
                "ok": False,
                "error": "Unable to decode webcam frame",
                "events": [],
                "faceCount": 0,
                "faceStatus": "ERROR",
                "phoneDetected": False,
                "phoneConfidence": None,
                "phoneBoundingBox": None,
                "detectionStatus": "UNAVAILABLE",
                "reason": "Unable to decode webcam frame.",
                "additionalPersonDetected": False,
                "gazeDirection": "UNKNOWN",
                "headPoseDirection": "UNKNOWN",
                "headPose": {
                    "yaw": 0.0,
                    "pitch": 0.0,
                    "roll": 0.0,
                    "headTurnLeft": False,
                    "headTurnRight": False,
                    "headTiltLeft": False,
                    "headTiltRight": False,
                    "lookingUp": False,
                    "lookingDown": False,
                    "detectionStatus": "UNAVAILABLE",
                },
            }

        frame_h, frame_w = bgr.shape[:2]
        rgb = cv2.cvtColor(bgr, cv2.COLOR_BGR2RGB)
        now = time.monotonic()

        with self._lock:
            if aid in self._closed_attempts:
                return {"ok": False, "monitoringStopped": True, "attemptId": aid, "events": []}

            self._ensure_models()
            state = self._sessions.setdefault(aid, _SessionState(attempt_id=aid))
            state.frame_index += 1
            ts_ms = max(state.last_timestamp_ms + 33, int(now * 1000))
            state.last_timestamp_ms = ts_ms

            face_count = 0
            gaze_dir = "UNKNOWN"
            head_pose_info: Dict[str, Any] = {
                "yaw": 0.0,
                "pitch": 0.0,
                "roll": 0.0,
                "headTurnLeft": False,
                "headTurnRight": False,
                "headTiltLeft": False,
                "headTiltRight": False,
                "lookingUp": False,
                "lookingDown": False,
                "direction": "UNKNOWN",
                "detectionStatus": "UNAVAILABLE" if self._face_landmarker is None else "NO_FACE",
            }
            events: List[Dict[str, Any]] = []

            if self._face_landmarker is not None:
                try:
                    mp_img = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb)
                    res = self._face_landmarker.detect(mp_img)
                    faces = res.face_landmarks if res and res.face_landmarks else []
                    face_count = len(faces)
                    if face_count >= 1:
                        raw_pose = estimate_head_pose_angles(faces[0], frame_w, frame_h)
                        if raw_pose["ok"]:
                            alpha = self.pose_ema_alpha
                            state.smoothed_yaw = raw_pose["yaw"] if state.smoothed_yaw is None else (
                                alpha * raw_pose["yaw"] + (1.0 - alpha) * state.smoothed_yaw
                            )
                            state.smoothed_pitch = raw_pose["pitch"] if state.smoothed_pitch is None else (
                                alpha * raw_pose["pitch"] + (1.0 - alpha) * state.smoothed_pitch
                            )
                            state.smoothed_roll = raw_pose["roll"] if state.smoothed_roll is None else (
                                alpha * raw_pose["roll"] + (1.0 - alpha) * state.smoothed_roll
                            )
                            head_pose_info = classify_head_pose(
                                state.smoothed_yaw,
                                state.smoothed_pitch,
                                state.smoothed_roll,
                                yaw_threshold=self.yaw_threshold_deg,
                                pitch_up_threshold=self.pitch_up_threshold_deg,
                                pitch_down_threshold=self.pitch_down_threshold_deg,
                                roll_threshold=self.roll_threshold_deg,
                            )
                        gaze_dir = _estimate_gaze_direction(faces[0])
                except Exception as exc:
                    self._init_error = f"Face detection error: {exc}"
                    head_pose_info["detectionStatus"] = "UNAVAILABLE"

            if face_count == 0:
                face_status = "NO_FACE"
                state.movement_since.clear()
                state.gaze_away_since = None
                if state.face_missing_since is None:
                    state.face_missing_since = now
                elif now - state.face_missing_since >= self.face_missing_threshold_sec:
                    if self._should_emit(state, "FACE_NOT_DETECTED", now):
                        ev_url, ev_b64 = self._save_evidence(bgr, aid, "FACE_NOT_DETECTED")
                        events.append({
                            "violationType": "FACE_NOT_DETECTED",
                            "severity": "MEDIUM",
                            "confidenceScore": 90.0,
                            "description": f"Candidate face not visible for {int(now - state.face_missing_since)}s.",
                            "screenshotUrl": ev_url,
                            "evidenceBase64": ev_b64,
                        })
            elif face_count == 1:
                face_status = "SINGLE_FACE"
                state.face_missing_since = None
            else:
                face_status = "MULTIPLE_FACES"
                state.face_missing_since = None
                state.movement_since.clear()
                state.gaze_away_since = None
                if self._should_emit(state, "MULTIPLE_FACES_DETECTED", now):
                    ev_url, ev_b64 = self._save_evidence(bgr, aid, "MULTIPLE_FACES_DETECTED")
                    events.append({
                        "violationType": "MULTIPLE_FACES_DETECTED",
                        "severity": "CRITICAL",
                        "confidenceScore": 95.0,
                        "description": f"Multiple faces ({face_count}) detected in webcam frame.",
                        "screenshotUrl": ev_url,
                        "evidenceBase64": ev_b64,
                    })

            # Sustained head-pose movement evaluation (yaw turn, pitch up/down, roll tilt kept distinct)
            if face_count == 1 and head_pose_info["detectionStatus"] == "DETECTED":
                active_movements: List[Tuple[str, str, str]] = []
                if head_pose_info["headTurnLeft"]:
                    active_movements.append(("TURN_LEFT", "PROLONGED_LOOKING_LEFT", f"yaw={head_pose_info['yaw']}°"))
                elif head_pose_info["headTurnRight"]:
                    active_movements.append(("TURN_RIGHT", "PROLONGED_LOOKING_RIGHT", f"yaw={head_pose_info['yaw']}°"))
                if head_pose_info["lookingUp"]:
                    active_movements.append(("LOOK_UP", "PROLONGED_LOOKING_UP", f"pitch={head_pose_info['pitch']}°"))
                elif head_pose_info["lookingDown"]:
                    active_movements.append(("LOOK_DOWN", "PROLONGED_LOOKING_DOWN", f"pitch={head_pose_info['pitch']}°"))
                if head_pose_info["headTiltLeft"]:
                    active_movements.append(("TILT_LEFT", "ABNORMAL_HEAD_POSE", f"roll={head_pose_info['roll']}° (tilt left)"))
                elif head_pose_info["headTiltRight"]:
                    active_movements.append(("TILT_RIGHT", "ABNORMAL_HEAD_POSE", f"roll={head_pose_info['roll']}° (tilt right)"))

                active_keys = {k for k, _, _ in active_movements}
                for old_key in list(state.movement_since.keys()):
                    if old_key not in active_keys:
                        state.movement_since.pop(old_key, None)

                for key, vtype, angle_desc in active_movements:
                    since = state.movement_since.setdefault(key, now)
                    held_sec = now - since
                    if held_sec >= self.head_pose_threshold_sec and self._should_emit(state, f"{vtype}:{key}", now):
                        ev_url, ev_b64 = self._save_evidence(bgr, aid, vtype)
                        events.append({
                            "violationType": vtype,
                            "severity": "MEDIUM",
                            "confidenceScore": 85.0,
                            "description": f"Sustained head movement {key.replace('_', ' ')} ({angle_desc}) for {held_sec:.1f}s.",
                            "screenshotUrl": ev_url,
                            "evidenceBase64": ev_b64,
                        })

            if face_count == 1 and gaze_dir not in ("CENTER", "UNKNOWN"):
                if state.gaze_away_since is None:
                    state.gaze_away_since = now
                elif now - state.gaze_away_since >= self.gaze_away_threshold_sec:
                    ev_type = "PROLONGED_LOOKING_AWAY" if (now - state.gaze_away_since) >= 5.0 else "SUSPICIOUS_EYE_GAZE"
                    if self._should_emit(state, ev_type, now):
                        ev_url, ev_b64 = self._save_evidence(bgr, aid, ev_type)
                        events.append({
                            "violationType": ev_type,
                            "severity": "LOW",
                            "confidenceScore": 75.0,
                            "description": f"Sustained eye gaze {gaze_dir} for {int(now - state.gaze_away_since)}s.",
                            "screenshotUrl": ev_url,
                            "evidenceBase64": ev_b64,
                        })
            else:
                state.gaze_away_since = None

            # Phone & additional-person detection (never emit PHONE_DETECTED without real >0 confidence)
            person_count = face_count
            additional_person_detected = face_count > 1
            phone_result: Dict[str, Any] = {
                "phoneDetected": False,
                "phoneConfidence": None,
                "phoneBoundingBox": None,
                "detectionStatus": "UNAVAILABLE",
                "reason": "Object detector is unavailable.",
            }

            if self._supporting_monitor is not None and self._supporting_monitor.available:
                try:
                    tracking_recent = (
                        state.phone_last_seen_at is not None
                        and (now - state.phone_last_seen_at) <= self.phone_tracking_window_sec
                    )
                    priority_tile = state.phone_last_tile_index if tracking_recent else None
                    priority_crop_box = (
                        expand_bbox_to_crop(state.phone_last_bbox, frame_w, frame_h)
                        if tracking_recent and state.phone_last_bbox is not None
                        else None
                    )
                    ev = self._supporting_monitor.update(
                        rgb,
                        timestamp_ms=ts_ms,
                        face_count=face_count,
                        priority_tile_index=priority_tile,
                        priority_crop_box=priority_crop_box,
                    )
                    person_count = int(ev.get("person_count", face_count))
                    additional_person_detected = bool(ev.get("additional_person_detected")) or face_count > 1
                    raw_phones = list(ev.get("phone_detections") or ev.get("phones") or [])
                    phone_result = self._update_phone_state(
                        state,
                        raw_phones,
                        now,
                        (frame_h, frame_w),
                        detector_diagnostics=ev.get("diagnostics") if self.phone_diagnostics else None,
                    )
                except Exception as exc:
                    self._init_error = f"Object detector error: {exc}"
                    phone_result = {
                        "phoneDetected": False,
                        "phoneConfidence": None,
                        "phoneBoundingBox": None,
                        "detectionStatus": "UNAVAILABLE",
                        "reason": f"Object detector inference error: {exc}",
                    }

            if (
                phone_result["detectionStatus"] == "CONFIRMED"
                and phone_result["phoneDetected"] is True
                and phone_result["phoneConfidence"] is not None
                and phone_result["phoneConfidence"] > 0.0
                and self._should_emit(state, "PHONE_DETECTED", now)
            ):
                ev_url, ev_b64 = self._save_evidence(bgr, aid, "PHONE_DETECTED")
                events.append({
                    "violationType": "PHONE_DETECTED",
                    "severity": "HIGH",
                    "confidenceScore": phone_result["phoneConfidence"],
                    "description": (
                        f"Confirmed mobile phone detected in webcam feed "
                        f"(confidence {phone_result['phoneConfidence']:.1f}%)."
                    ),
                    "screenshotUrl": ev_url,
                    "evidenceBase64": ev_b64,
                })

            if (
                additional_person_detected
                and face_count <= 1
                and self._should_emit(state, "ADDITIONAL_PERSON_DETECTED", now)
            ):
                ev_url, ev_b64 = self._save_evidence(bgr, aid, "ADDITIONAL_PERSON_DETECTED")
                events.append({
                    "violationType": "ADDITIONAL_PERSON_DETECTED",
                    "severity": "HIGH",
                    "confidenceScore": 85.0,
                    "description": f"Additional person detected in frame (persons={person_count}, faces={face_count}).",
                    "screenshotUrl": ev_url,
                    "evidenceBase64": ev_b64,
                })

            return {
                "ok": True,
                "monitoringStopped": False,
                "attemptId": aid,
                "frameIndex": state.frame_index,
                "faceCount": face_count,
                "personCount": person_count,
                "faceStatus": face_status,
                "phoneDetected": phone_result["phoneDetected"],
                "phoneConfidence": phone_result["phoneConfidence"],
                "phoneBoundingBox": phone_result["phoneBoundingBox"],
                "detectionStatus": phone_result["detectionStatus"],
                "reason": phone_result["reason"],
                "additionalPersonDetected": additional_person_detected,
                "gazeDirection": gaze_dir,
                "headPoseDirection": head_pose_info.get("direction", "UNKNOWN"),
                "headPose": head_pose_info,
                "aiError": self._init_error,
                "events": events,
            }

    def close_session(self, attempt_id: str) -> None:
        aid = str(attempt_id)
        with self._lock:
            self._sessions.pop(aid, None)
            self._closed_attempts.add(aid)


live_proctoring_engine = LiveProctoringEngine()
