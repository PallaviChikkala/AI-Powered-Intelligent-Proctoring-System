"""Live exam-frame AI proctoring analyzer integrated with FastAPI.

Reuses the existing MediaPipe Face Landmarker model, existing roll-invariant
both-eye normalized iris helper (`estimate_gaze_from_landmarks`), head-pose
angle estimation (solvePnP + geometric anchoring with hysteresis), and
SupportingEvidenceMonitor (shared EfficientDet-Lite0 PhoneDetector + PersonDetector).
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
import uuid

import cv2
import mediapipe as mp
import numpy as np

from AI.computer_vision.eye_gaze.eye_gaze_monitoring import (
    EyeGazeConfig,
    estimate_gaze_from_landmarks,
)
from AI.computer_vision.object_detection.phone_detection import (
    compute_containment,
    compute_iou,
    expand_bbox_to_crop,
    is_spatially_associated,
)
from AI.computer_vision.object_detection.person_detection import SupportingEvidenceMonitor
from AI.computer_vision.object_detection.yolo_onnx_detector import (
    DEFAULT_YOLO_ONNX_PATH,
    YoloOnnxDetector,
)

_REPO_ROOT = Path(__file__).resolve().parent.parent
FACE_MODEL_PATH = str(_REPO_ROOT / "AI/computer_vision/facial_landmarks/face_landmarker.task")
_LITE2_PATH = _REPO_ROOT / "AI/computer_vision/models/efficientdet_lite2.tflite"
_LITE0_PATH = _REPO_ROOT / "AI/computer_vision/models/efficientdet_lite0.tflite"
OBJECT_MODEL_PATH = str(_LITE2_PATH if _LITE2_PATH.exists() else _LITE0_PATH)
YOLO_ONNX_PATH = str(_REPO_ROOT / DEFAULT_YOLO_ONNX_PATH)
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

# Student-facing alert copy (never exposes yaw/pitch/roll/degrees/confidence/counts/raw codes)
_ALERT_META: Dict[str, Tuple[str, str, int]] = {
    "PHONE_DETECTED": (
        "Mobile Phone Detected",
        "Mobile phone detected. Please remove it from your surroundings.",
        100,
    ),
    "POSSIBLE_PHONE_DETECTED": (
        "Check Your Surroundings",
        "Please ensure no mobile phone is near your examination area.",
        60,
    ),
    "MULTIPLE_FACES_DETECTED": (
        "Another Person Detected",
        "Another person has been detected. Please ensure you are alone.",
        95,
    ),
    "ADDITIONAL_PERSON_DETECTED": (
        "Another Person Detected",
        "Another person has been detected. Please ensure you are alone.",
        90,
    ),
    "FACE_NOT_DETECTED": (
        "Face Not Visible",
        "Please keep your face clearly visible on the camera.",
        85,
    ),
    "HEAD_POSE": (
        "Look at Your Screen",
        "Please look at your screen.",
        75,
    ),
    "HEAD_TILT": (
        "Look at Your Screen",
        "Please look at your screen.",
        72,
    ),
    "EYE_GAZE": (
        "Stay Focused on Screen",
        "Please focus on your examination screen.",
        70,
    ),
}


@dataclass
class _SessionState:
    attempt_id: str
    last_timestamp_ms: int = 0
    face_missing_since: Optional[float] = None
    gaze_away_since: Optional[float] = None
    gaze_direction_active: str = "CENTER"
    movement_since: Dict[str, float] = field(default_factory=dict)
    active_movement_keys: Set[str] = field(default_factory=set)
    last_event_at: Dict[str, float] = field(default_factory=dict)
    active_incident_emitted: Set[str] = field(default_factory=set)
    incident_clear_since: Dict[str, float] = field(default_factory=dict)
    smoothed_yaw: Optional[float] = None
    smoothed_pitch: Optional[float] = None
    smoothed_roll: Optional[float] = None
    last_adj_yaw: float = 0.0
    last_turn_dir: Optional[str] = None
    last_turn_seen_at: Optional[float] = None
    center_clear_frames: int = 0
    # Per-session personalized neutral calibration (gaze + head pose baseline)
    gaze_calib_x_samples: List[float] = field(default_factory=list)
    gaze_calib_y_samples: List[float] = field(default_factory=list)
    pose_calib_yaw_samples: List[float] = field(default_factory=list)
    pose_calib_pitch_samples: List[float] = field(default_factory=list)
    pose_calib_roll_samples: List[float] = field(default_factory=list)
    gaze_neutral_x: Optional[float] = None
    gaze_neutral_y: Optional[float] = None
    pose_neutral_yaw: float = 0.0
    pose_neutral_pitch: float = 0.0
    pose_neutral_roll: float = 0.0
    pose_calibrated: bool = False
    smoothed_gaze_x: Optional[float] = None
    smoothed_gaze_y: Optional[float] = None
    gaze_blink_since: Optional[float] = None
    phone_confirm_count: int = 0
    phone_last_bbox: Optional[Tuple[int, int, int, int]] = None
    phone_last_seen_at: Optional[float] = None
    phone_last_confirmed_at: Optional[float] = None
    phone_last_confirmed_score: Optional[float] = None
    phone_last_tile_index: Optional[int] = None
    phone_last_confirmed: bool = False
    multi_face_confirm_count: int = 0
    additional_person_confirm_count: int = 0
    frame_index: int = 0


def _face_landmarks_bbox(landmarks: Any, frame_w: int, frame_h: int) -> Tuple[int, int, int, int]:
    xs = [float(l.x) * frame_w for l in landmarks]
    ys = [float(l.y) * frame_h for l in landmarks]
    return (int(round(min(xs))), int(round(min(ys))), int(round(max(xs))), int(round(max(ys))))


def _deduplicate_distinct_faces(
    faces: Sequence[Any],
    frame_w: int,
    frame_h: int,
    iou_threshold: float = 0.35,
    containment_threshold: float = 0.55,
    center_dist_ratio: float = 0.50,
    min_side_px: int = 42,
    min_area_ratio: float = 0.012,
) -> List[Any]:
    """Filter out duplicate/overlapping MediaPipe face detections of the same person and tiny noise boxes."""
    if not faces:
        return []
    frame_area = float(max(1, frame_w * frame_h))
    scored: List[Tuple[float, Tuple[int, int, int, int], Any]] = []
    for f in faces:
        bbox = _face_landmarks_bbox(f, frame_w, frame_h)
        bw = max(0, bbox[2] - bbox[0])
        bh = max(0, bbox[3] - bbox[1])
        area = float(bw * bh)
        scored.append((area, bbox, f))
    # Sort largest (primary candidate) first so duplicate overlapping boxes collapse onto it
    scored.sort(key=lambda item: item[0], reverse=True)

    kept: List[Tuple[float, Tuple[int, int, int, int], Any]] = []
    for area, bbox, f in scored:
        bw = max(1, bbox[2] - bbox[0])
        bh = max(1, bbox[3] - bbox[1])
        # Always keep the primary face; reject implausibly tiny secondary noise boxes
        if kept and (min(bw, bh) < min_side_px or (area / frame_area) < min_area_ratio):
            continue
        is_duplicate = False
        for _, k_bbox, _ in kept:
            if compute_iou(bbox, k_bbox) >= iou_threshold:
                is_duplicate = True
                break
            if compute_containment(bbox, k_bbox) >= containment_threshold:
                is_duplicate = True
                break
            cx1, cy1 = (bbox[0] + bbox[2]) * 0.5, (bbox[1] + bbox[3]) * 0.5
            cx2, cy2 = (k_bbox[0] + k_bbox[2]) * 0.5, (k_bbox[1] + k_bbox[3]) * 0.5
            dist = math.hypot(cx1 - cx2, cy1 - cy2)
            k_size = max(1.0, ((k_bbox[2] - k_bbox[0]) + (k_bbox[3] - k_bbox[1])) * 0.5)
            b_size = max(1.0, (bw + bh) * 0.5)
            if dist < center_dist_ratio * max(k_size, b_size):
                is_duplicate = True
                break
        if not is_duplicate:
            kept.append((area, bbox, f))
    return [item[2] for item in kept]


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
        eye_a = landmarks[33]
        eye_b = landmarks[263]
        mouth_a = landmarks[61]
        mouth_b = landmarks[291]

        eye_min_x, eye_max_x = (eye_a, eye_b) if eye_a.x <= eye_b.x else (eye_b, eye_a)
        dx = (eye_max_x.x - eye_min_x.x) * frame_width
        dy = (eye_max_x.y - eye_min_x.y) * frame_height
        geo_roll = float(math.degrees(math.atan2(dy, max(1e-4, abs(dx)))))

        # Roll-invariant eye-corner basis (u along eye axis, v perpendicular down-face axis)
        # prevents head tilt (roll) from injecting fake horizontal yaw or shrinking pitch height.
        eye_min_px = np.array([eye_min_x.x * frame_width, eye_min_x.y * frame_height], dtype=np.float64)
        eye_max_px = np.array([eye_max_x.x * frame_width, eye_max_x.y * frame_height], dtype=np.float64)
        eye_vec = eye_max_px - eye_min_px
        eye_width_px = max(1e-4, float(np.linalg.norm(eye_vec)))
        u_axis = eye_vec / eye_width_px
        v_axis = np.array([-u_axis[1], u_axis[0]], dtype=np.float64)
        if v_axis[1] < 0:
            v_axis = -v_axis
        eye_mid_px = 0.5 * (eye_min_px + eye_max_px)
        nose_px = np.array([nose.x * frame_width, nose.y * frame_height], dtype=np.float64)
        geo_yaw = float(max(-75.0, min(75.0, (float(np.dot(nose_px - eye_mid_px, u_axis)) / eye_width_px) * 90.0)))

        forehead = landmarks[10]
        forehead_px = np.array([forehead.x * frame_width, forehead.y * frame_height], dtype=np.float64)
        chin_px = np.array([chin.x * frame_width, chin.y * frame_height], dtype=np.float64)
        face_mid_px = 0.5 * (forehead_px + chin_px)
        face_height_px = max(1e-4, float(np.linalg.norm(chin_px - forehead_px)))
        nose_v = float(np.dot(nose_px - face_mid_px, v_axis))
        geo_pitch = float(max(-60.0, min(60.0, ((nose_v / face_height_px) - 0.08) * 120.0)))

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
    pitch_up_threshold: float = -14.0,
    pitch_down_threshold: float = 16.0,
    roll_threshold: float = 15.0,
    active_keys: Optional[Set[str]] = None,
    hysteresis_deg: float = 4.0,
) -> Dict[str, Any]:
    """Classify smoothed yaw/pitch/roll angles with boundary hysteresis to stop jitter resets."""
    active = active_keys or set()

    def _hit(val: float, enter: float, key: str, high: bool) -> bool:
        if high:
            return val >= (enter - hysteresis_deg if key in active else enter)
        return val <= (enter + hysteresis_deg if key in active else enter)

    turn_left = _hit(yaw, yaw_threshold, "TURN_LEFT", True)
    turn_right = _hit(yaw, -yaw_threshold, "TURN_RIGHT", False)
    looking_up = _hit(pitch, pitch_up_threshold, "LOOK_UP", False)
    looking_down = _hit(pitch, pitch_down_threshold, "LOOK_DOWN", True)
    tilt_left = _hit(roll, roll_threshold, "TILT_LEFT", True)
    tilt_right = _hit(roll, -roll_threshold, "TILT_RIGHT", False)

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
    """Backward-compatible wrapper (used by legacy tests); checks both eyes horizontally."""
    try:
        if len(landmarks) < 474:
            return "CENTER"
        l_outer = landmarks[33]
        l_inner = landmarks[133]
        l_iris = landmarks[468]
        span_l = l_inner.x - l_outer.x
        if abs(span_l) < 1e-4:
            return "CENTER"
        ratio_l = (l_iris.x - l_outer.x) / span_l

        r_inner = landmarks[362]
        r_outer = landmarks[263]
        r_iris = landmarks[473]
        span_r = r_outer.x - r_inner.x
        ratio = 0.5 * (ratio_l + (r_iris.x - r_inner.x) / span_r) if abs(span_r) >= 1e-4 else ratio_l

        if ratio < 0.39:
            return "RIGHT"
        if ratio > 0.61:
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
    """Thread-safe singleton reusing MediaPipe FaceLandmarker + gaze helper + EfficientDet-Lite0."""

    def __init__(
        self,
        face_missing_threshold_sec: float = 3.5,
        gaze_away_threshold_sec: float = 2.0,
        head_pose_threshold_sec: float = 0.40,
        event_cooldown_sec: float = 18.0,
        incident_reset_sec: float = 0.6,
        phone_min_confidence: float = 0.44,
        phone_high_confidence: float = 0.62,
        phone_cross_model_primary_min: float = 0.35,
        phone_cross_model_secondary_min: float = 0.20,
        phone_confirm_frames: int = 2,
        multi_face_confirm_frames: int = 2,
        additional_person_confirm_frames: int = 3,
        face_detection_confidence: float = 0.50,
        phone_tracking_window_sec: float = 3.5,
        phone_hold_grace_sec: float = 0.0,
        phone_min_box_side_px: int = 24,
        phone_min_box_long_side_px: int = 52,
        phone_min_box_area_px: int = 1200,
        phone_min_area_ratio: float = 0.0085,
        phone_crops_per_cycle: int = 2,
        phone_diagnostics: Optional[bool] = None,
        yaw_threshold_deg: float = 15.0,
        pitch_up_threshold_deg: float = -25.0,
        pitch_down_threshold_deg: float = 36.0,
        roll_threshold_deg: float = 50.0,
        allow_downward_rough_work: bool = True,
        pose_ema_alpha: float = 0.70,
        gaze_horiz_threshold: float = 0.095,
        gaze_up_threshold: float = -0.24,
        gaze_down_threshold: float = 0.26,
        gaze_ema_alpha: float = 0.40,
        gaze_calib_required_frames: int = 5,
    ) -> None:
        self.face_missing_threshold_sec = float(face_missing_threshold_sec)
        self.gaze_away_threshold_sec = float(gaze_away_threshold_sec)
        self.head_pose_threshold_sec = float(head_pose_threshold_sec)
        self.event_cooldown_sec = float(event_cooldown_sec)
        self.incident_reset_sec = float(incident_reset_sec)
        self.phone_min_confidence = float(phone_min_confidence)
        self.phone_high_confidence = float(phone_high_confidence)
        self.phone_cross_model_primary_min = float(phone_cross_model_primary_min)
        self.phone_cross_model_secondary_min = float(phone_cross_model_secondary_min)
        self.phone_confirm_frames = max(1, int(phone_confirm_frames))
        self.multi_face_confirm_frames = max(1, int(multi_face_confirm_frames))
        self.additional_person_confirm_frames = max(1, int(additional_person_confirm_frames))
        self.face_detection_confidence = float(face_detection_confidence)
        self.phone_tracking_window_sec = float(phone_tracking_window_sec)
        self.phone_hold_grace_sec = max(0.0, float(phone_hold_grace_sec))
        self.phone_min_box_side_px = max(1, int(phone_min_box_side_px))
        self.phone_min_box_long_side_px = max(1, int(phone_min_box_long_side_px))
        self.phone_min_box_area_px = max(1, int(phone_min_box_area_px))
        self.phone_min_area_ratio = max(0.0, float(phone_min_area_ratio))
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
        self.allow_downward_rough_work = bool(allow_downward_rough_work)
        self.pose_ema_alpha = float(pose_ema_alpha)
        self.gaze_horiz_threshold = float(gaze_horiz_threshold)
        self.gaze_up_threshold = float(gaze_up_threshold)
        self.gaze_down_threshold = float(gaze_down_threshold)
        self.gaze_ema_alpha = float(gaze_ema_alpha)
        self.gaze_calib_required_frames = max(3, int(gaze_calib_required_frames))
        self._gaze_config = EyeGazeConfig(min_eye_width_px=8.0, blink_ear_threshold=0.15)

        self._lock = threading.Lock()
        self._pose_lock = threading.Lock()
        self._sessions: Dict[str, _SessionState] = {}
        self._closed_attempts: Set[str] = set()
        self._face_landmarker: Optional[Any] = None
        self._supporting_monitor: Optional[SupportingEvidenceMonitor] = None
        self._yolo_detector: Optional[YoloOnnxDetector] = None
        self._using_lite2: bool = False
        self._init_error: Optional[str] = None
        self._initialized = False
        self._initializing = False
        self._detector_errors: Dict[str, str] = {}
        self._init_timings_ms: Dict[str, float] = {}
        self._diagnostics_enabled = os.getenv("PROCTORING_DIAGNOSTICS", "").strip().lower() in ("1", "true", "yes", "on")

    def warmup(self) -> Dict[str, Any]:
        """Preload all live proctoring detectors once at service startup."""
        with self._lock:
            self._ensure_models()
            return self.health_status()

    def _ensure_models(self) -> None:
        if self._initialized:
            return
        self._initializing = True
        t_all = time.perf_counter()
        self._detector_errors.clear()
        EVIDENCE_DIR.mkdir(parents=True, exist_ok=True)
        try:
            t0 = time.perf_counter()
            if Path(FACE_MODEL_PATH).exists():
                BaseOptions = mp.tasks.BaseOptions
                FaceLandmarker = mp.tasks.vision.FaceLandmarker
                FaceLandmarkerOptions = mp.tasks.vision.FaceLandmarkerOptions
                VisionRunningMode = mp.tasks.vision.RunningMode
                options = FaceLandmarkerOptions(
                    base_options=BaseOptions(model_asset_path=FACE_MODEL_PATH),
                    running_mode=VisionRunningMode.IMAGE,
                    num_faces=5,
                    min_face_detection_confidence=self.face_detection_confidence,
                    min_face_presence_confidence=0.35,
                    min_tracking_confidence=0.35,
                )
                self._face_landmarker = FaceLandmarker.create_from_options(options)
                self._init_timings_ms["faceLandmarkerMs"] = round((time.perf_counter() - t0) * 1000.0, 1)
            else:
                msg = f"FaceLandmarker model missing at {FACE_MODEL_PATH}"
                self._detector_errors["faceDetection"] = msg
                self._init_error = msg
        except Exception as exc:
            msg = f"FaceLandmarker init failed: {exc}"
            self._detector_errors["faceDetection"] = msg
            self._init_error = msg

        try:
            t0 = time.perf_counter()
            # Prefer EfficientDet-Lite2 (448x448, catches angled ear-side phones in 1 full pass ~185ms)
            # Fall back to tiled Lite0 only if Lite2 is missing.
            self._using_lite2 = Path(OBJECT_MODEL_PATH).name == "efficientdet_lite2.tflite"
            self._supporting_monitor = SupportingEvidenceMonitor(
                model_path=OBJECT_MODEL_PATH,
                run_every_n_frames=1,
                score_threshold=self.phone_cross_model_secondary_min,
                phone_score_threshold=self.phone_cross_model_secondary_min,
                phone_high_confidence_threshold=self.phone_high_confidence,
                phone_confirm_required_updates=1,
                phone_hold_window_sec=0.0,
                person_score_threshold=0.50,
                phone_multi_scale=not self._using_lite2,
                phone_crops_per_cycle=self.phone_crops_per_cycle,
                phone_include_edge_crops=not self._using_lite2,
                diagnostic_mode=self.phone_diagnostics,
            )
            self._init_timings_ms["efficientDetMs"] = round((time.perf_counter() - t0) * 1000.0, 1)
            if not self._supporting_monitor.available:
                self._detector_errors["efficientDet"] = self._supporting_monitor.status_message
        except Exception as exc:
            self._supporting_monitor = None
            msg = f"SupportingEvidenceMonitor init failed: {exc}"
            self._detector_errors["efficientDet"] = msg
            self._init_error = f"{self._init_error}; {msg}" if self._init_error else msg

        try:
            t0 = time.perf_counter()
            self._yolo_detector = YoloOnnxDetector(
                model_path=YOLO_ONNX_PATH,
                phone_score_threshold=self.phone_cross_model_secondary_min,
                person_score_threshold=0.50,
            )
            self._init_timings_ms["yoloOnnxMs"] = round((time.perf_counter() - t0) * 1000.0, 1)
            if not self._yolo_detector.available:
                self._detector_errors["yoloOnnx"] = self._yolo_detector.status_message
                self._yolo_detector = None
        except Exception as exc:
            self._yolo_detector = None
            msg = f"YoloOnnxDetector init failed: {exc}"
            self._detector_errors["yoloOnnx"] = msg
            self._init_error = f"{self._init_error}; {msg}" if self._init_error else msg

        self._init_timings_ms["totalInitMs"] = round((time.perf_counter() - t_all) * 1000.0, 1)
        self._initializing = False
        self._initialized = True

    def _should_emit(self, state: _SessionState, event_type: str, now: float) -> bool:
        last = state.last_event_at.get(event_type, 0.0)
        if now - last < self.event_cooldown_sec:
            return False
        state.last_event_at[event_type] = now
        return True

    def _claim_incident_event_id(self, state: _SessionState, incident_key: str, now: float) -> Optional[str]:
        """Return a unique eventId once per continuous incident; None while the incident stays active."""
        state.incident_clear_since.pop(incident_key, None)
        if incident_key in state.active_incident_emitted:
            return None
        state.active_incident_emitted.add(incident_key)
        state.last_event_at[incident_key] = now
        safe_key = incident_key.replace(":", "-")
        return f"{state.attempt_id}:{safe_key}:{uuid.uuid4().hex[:12]}"

    def _mark_incident_clear(self, state: _SessionState, incident_key: str, now: float) -> None:
        """Re-arm an incident key only after it stays clear for incident_reset_sec."""
        if incident_key not in state.active_incident_emitted:
            state.incident_clear_since.pop(incident_key, None)
            return
        since = state.incident_clear_since.setdefault(incident_key, now)
        if (now - since) >= self.incident_reset_sec:
            state.active_incident_emitted.discard(incident_key)
            state.incident_clear_since.pop(incident_key, None)

    def _save_evidence(self, bgr_frame: np.ndarray, attempt_id: str, event_type: str) -> Tuple[Optional[str], Optional[str]]:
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
        backends: List[str] = []
        if self._supporting_monitor is not None and self._supporting_monitor.available:
            backends.append("efficientdet_lite2" if self._using_lite2 else "efficientdet_lite0")
        if self._yolo_detector is not None and self._yolo_detector.available:
            backends.append("yolov8n_onnx")
        face_ok = self._face_landmarker is not None
        obj_ok = bool(backends)
        if not self._initialized:
            phase = "INITIALIZING"
            face_state = "INITIALIZING"
            obj_state = "INITIALIZING"
            pose_state = "INITIALIZING"
            gaze_state = "INITIALIZING"
        else:
            face_state = "READY" if face_ok else ("ERROR" if "faceDetection" in self._detector_errors else "UNAVAILABLE")
            obj_state = "READY" if obj_ok else ("ERROR" if ("efficientDet" in self._detector_errors or "yoloOnnx" in self._detector_errors) else "UNAVAILABLE")
            pose_state = face_state
            gaze_state = face_state
            phase = "READY" if (face_ok and obj_ok) else ("ERROR" if self._init_error else "UNAVAILABLE")
        return {
            "status": phase,
            "initialized": self._initialized,
            "initializing": self._initializing,
            "faceModelExists": Path(FACE_MODEL_PATH).exists(),
            "objectModelExists": Path(OBJECT_MODEL_PATH).exists(),
            "yoloModelExists": Path(YOLO_ONNX_PATH).exists(),
            "faceLandmarkerReady": face_ok,
            "objectDetectorReady": obj_ok,
            "objectDetectorBackends": backends,
            "moduleReadiness": {
                "faceDetection": face_state,
                "objectDetection": obj_state,
                "headPose": pose_state,
                "eyeGaze": gaze_state,
            },
            "initTimingsMs": dict(self._init_timings_ms),
            "detectorErrors": dict(self._detector_errors),
            "evidenceDir": str(EVIDENCE_DIR),
            "lastError": self._init_error,
        }

    def _evaluate_eye_gaze(
        self,
        state: _SessionState,
        landmarks: Any,
        frame_w: int,
        frame_h: int,
        head_pose_info: Dict[str, Any],
        now: float,
    ) -> Tuple[str, Dict[str, Any]]:
        """Dual-eye roll-invariant iris gaze with personalized screen baseline, head-pose compensation, & blink filtering."""
        meas, err = estimate_gaze_from_landmarks(
            landmarks, frame_w, frame_h, self._gaze_config, ref_aspect_ratio=0.28
        )
        if meas is None:
            return "UNKNOWN", {
                "status": "UNAVAILABLE",
                "calibrated": state.gaze_neutral_x is not None,
                "reason": err or "Iris landmarks unavailable",
            }

        # Ignore blinks (<0.50s) so natural blinking never generates alerts
        if meas.is_blinking:
            if state.gaze_blink_since is None:
                state.gaze_blink_since = now
            if (now - state.gaze_blink_since) <= 0.50:
                return "CENTER", {
                    "status": "BLINK",
                    "calibrated": state.gaze_neutral_x is not None,
                    "ear": round(meas.ear, 3),
                }
        else:
            state.gaze_blink_since = None

        yaw_now = float(head_pose_info.get("yaw", 0.0)) if head_pose_info.get("detectionStatus") == "DETECTED" else 0.0
        pitch_now = float(head_pose_info.get("pitch", 0.0)) if head_pose_info.get("detectionStatus") == "DETECTED" else 0.0
        roll_now = float(head_pose_info.get("roll", 0.0)) if head_pose_info.get("detectionStatus") == "DETECTED" else 0.0

        # When head is strongly turned/tilted, nose occlusion degrades iris accuracy -> do not emit false gaze alerts
        if abs(yaw_now) > 34.0 or abs(roll_now) > 38.0:
            return "UNAVAILABLE", {
                "status": "UNRELIABLE_ANGLE",
                "calibrated": state.gaze_neutral_x is not None,
                "reason": "Head angle too steep for reliable iris tracking",
            }

        a = self.gaze_ema_alpha
        state.smoothed_gaze_x = meas.gaze_x if state.smoothed_gaze_x is None else (a * meas.gaze_x + (1.0 - a) * state.smoothed_gaze_x)
        state.smoothed_gaze_y = meas.gaze_y if state.smoothed_gaze_y is None else (a * meas.gaze_y + (1.0 - a) * state.smoothed_gaze_y)
        gx = state.smoothed_gaze_x
        gy = state.smoothed_gaze_y

        # Personalized neutral baseline learned from student's forward-facing frames (NEVER accuse during calibration!)
        head_calm = (
            head_pose_info.get("detectionStatus") == "DETECTED"
            and abs(yaw_now - state.pose_neutral_yaw) <= 16.0
            and abs(pitch_now - state.pose_neutral_pitch) <= 18.0
            and abs(roll_now - state.pose_neutral_roll) <= 16.0
        )
        if state.gaze_neutral_x is None:
            if head_calm and 0.30 <= meas.gaze_x <= 0.70 and -1.0 <= meas.gaze_y <= 1.0:
                state.gaze_calib_x_samples.append(meas.gaze_x)
                state.gaze_calib_y_samples.append(meas.gaze_y)
                if len(state.gaze_calib_x_samples) >= self.gaze_calib_required_frames:
                    state.gaze_neutral_x = float(np.median(state.gaze_calib_x_samples))
                    state.gaze_neutral_y = float(np.median(state.gaze_calib_y_samples))
            if state.gaze_neutral_x is None:
                # While calibrating, report CALIBRATING/CENTER — NEVER falsely report LOOKING AWAY
                return "CENTER", {
                    "status": "CALIBRATING",
                    "calibrated": False,
                    "progress": f"{len(state.gaze_calib_x_samples)}/{self.gaze_calib_required_frames}",
                    "gazeX": round(gx, 3),
                    "gazeY": round(gy, 3),
                    "ear": round(meas.ear, 3),
                }

        nx = state.gaze_neutral_x
        ny = state.gaze_neutral_y if state.gaze_neutral_y is not None else 0.0

        # Head-pose compensation accounts for natural iris counter-rotation when head moves slightly while staying focused
        yaw_comp = round(0.0022 * yaw_now, 4)
        dx = (gx + yaw_comp) - nx
        dy = gy - ny

        hx_enter = self.gaze_horiz_threshold
        hx_exit = hx_enter * 0.65
        up_enter = self.gaze_up_threshold
        up_exit = up_enter * 0.65
        dn_enter = self.gaze_down_threshold
        dn_exit = dn_enter * 0.65

        prev = state.gaze_direction_active
        is_right = dx <= (-hx_exit if prev == "RIGHT" else -hx_enter)
        is_left = dx >= (hx_exit if prev == "LEFT" else hx_enter)
        is_up = dy <= (up_exit if prev == "UP" else up_enter)
        is_down = dy >= (dn_exit if prev == "DOWN" else dn_enter)

        if is_down:
            direction = "DOWN"  # Allowed for rough work / keyboard / reading bottom of screen
        elif is_right:
            direction = "RIGHT"
        elif is_left:
            direction = "LEFT"
        elif is_up:
            direction = "UP"
        else:
            direction = "CENTER"

        state.gaze_direction_active = direction

        # Never absorb off-screen deviations into the baseline; only gentle drift when strictly centered & calm
        if direction == "CENTER" and head_calm and abs(dx) < 0.03 and abs(dy) < 0.04:
            state.gaze_neutral_x = 0.996 * state.gaze_neutral_x + 0.004 * meas.gaze_x
            state.gaze_neutral_y = 0.996 * state.gaze_neutral_y + 0.004 * meas.gaze_y

        return direction, {
            "status": "DETECTED",
            "calibrated": True,
            "leftEyeOk": True,
            "rightEyeOk": True,
            "leftIrisPx": list(meas.left_iris_px),
            "rightIrisPx": list(meas.right_iris_px),
            "leftNormXY": [round(meas.left_norm_xy[0], 3), round(meas.left_norm_xy[1], 3)],
            "rightNormXY": [round(meas.right_norm_xy[0], 3), round(meas.right_norm_xy[1], 3)],
            "dx": round(dx, 3),
            "dy": round(dy, 3),
            "yawCompensation": yaw_comp,
            "gazeX": round(gx, 3),
            "gazeY": round(gy, 3),
            "neutralX": round(nx, 3),
            "neutralY": round(ny, 3),
            "thresholds": {"horiz": hx_enter, "up": up_enter, "down": dn_enter},
            "ear": round(meas.ear, 3),
            "allowedRoughWork": direction == "DOWN" and self.allow_downward_rough_work,
        }

    def _extract_valid_phones(
        self,
        raw_phones: List[Any],
        frame_shape: Tuple[int, int],
        min_score: float,
        source_tag: str,
        rejected: List[Dict[str, Any]],
    ) -> List[Tuple[float, Tuple[int, int, int, int], str, str, Optional[int], str]]:
        frame_h, frame_w = frame_shape
        frame_area = max(1, frame_h * frame_w)
        out: List[Tuple[float, Tuple[int, int, int, int], str, str, Optional[int], str]] = []
        for obj in raw_phones:
            if isinstance(obj, dict):
                label_raw = obj.get("label")
                raw_score = obj.get("score")
                bbox = obj.get("bbox")
                method = str(obj.get("detection_method") or source_tag)
                crop_index = obj.get("crop_index")
            else:
                label_raw = getattr(obj, "label", "")
                raw_score = getattr(obj, "score", None)
                bbox = getattr(obj, "bbox", None)
                method = str(getattr(obj, "detection_method", source_tag) or source_tag)
                crop_index = getattr(obj, "crop_index", None)
            label = str(label_raw or "").strip().lower()
            if label not in _VALID_PHONE_LABELS:
                rejected.append({"source": source_tag, "label": label, "score": raw_score, "reason": "wrong_label"})
                continue
            if raw_score is None:
                continue
            try:
                score = float(raw_score)
            except (TypeError, ValueError):
                continue
            if not math.isfinite(score) or score < min_score:
                rejected.append({"source": source_tag, "label": label, "score": round(score, 4) if math.isfinite(score) else None, "reason": "below_threshold"})
                continue
            if not bbox or len(bbox) != 4:
                rejected.append({"source": source_tag, "label": label, "score": round(score, 4), "reason": "missing_bbox"})
                continue
            x1, y1, x2, y2 = (int(bbox[0]), int(bbox[1]), int(bbox[2]), int(bbox[3]))
            w = max(0, x2 - x1)
            h = max(0, y2 - y1)
            area = w * h
            area_ratio = area / float(frame_area)
            long_side = max(w, h)
            aspect = (w / float(max(1, h)))
            if (
                w < self.phone_min_box_side_px
                or h < self.phone_min_box_side_px
                or long_side < self.phone_min_box_long_side_px
                or area < self.phone_min_box_area_px
                or area_ratio < self.phone_min_area_ratio
            ):
                rejected.append({
                    "source": source_tag,
                    "label": label,
                    "score": round(score, 4),
                    "bbox": [x1, y1, x2, y2],
                    "areaPct": round(area_ratio * 100.0, 2),
                    "passed": False,
                    "reason": f"box_too_small({w}x{h},{area_ratio*100:.2f}%)",
                })
                continue
            if aspect < 0.22 or aspect > 4.5:
                rejected.append({
                    "source": source_tag,
                    "label": label,
                    "score": round(score, 4),
                    "bbox": [x1, y1, x2, y2],
                    "passed": False,
                    "reason": f"invalid_aspect_ratio({aspect:.2f})",
                })
                continue
            if area_ratio > 0.72:
                rejected.append({
                    "source": source_tag,
                    "label": label,
                    "score": round(score, 4),
                    "bbox": [x1, y1, x2, y2],
                    "areaPct": round(area_ratio * 100.0, 2),
                    "passed": False,
                    "reason": "box_area_too_large",
                })
                continue
            out.append((score, (x1, y1, x2, y2), label, method, crop_index, source_tag))
        return out

    def _update_phone_state(
        self,
        state: _SessionState,
        raw_phones: List[Any],
        now: float,
        frame_shape: Tuple[int, int],
        detector_diagnostics: Optional[Dict[str, Any]] = None,
        secondary_phones: Optional[List[Any]] = None,
    ) -> Dict[str, Any]:
        rejected: List[Dict[str, Any]] = []
        primary_all = self._extract_valid_phones(
            raw_phones, frame_shape, self.phone_cross_model_secondary_min, "efficientdet", rejected
        )
        secondary_all = self._extract_valid_phones(
            list(secondary_phones or []), frame_shape, self.phone_cross_model_secondary_min, "yolov8n", rejected
        )

        # Cross-model agreement: two independent detectors seeing the same phone bbox -> confirm immediately!
        cross_match: Optional[Tuple[float, Tuple[int, int, int, int], str, str, Optional[int], str]] = None
        for p in primary_all:
            for s in secondary_all:
                same_obj, _ = is_spatially_associated(p[1], s[1], iou_threshold=0.20, containment_threshold=0.55)
                if same_obj and max(p[0], s[0]) >= self.phone_cross_model_primary_min:
                    best_pair = p if p[0] >= s[0] else s
                    fused_score = max(p[0], s[0])
                    cand = (fused_score, best_pair[1], best_pair[2], f"{p[3]}+{s[3]}", best_pair[4], "dual-model")
                    if cross_match is None or cand[0] > cross_match[0]:
                        cross_match = cand

        # Strong single-model candidates (>= phone_min_confidence)
        strong_candidates = [c for c in (primary_all + secondary_all) if c[0] >= self.phone_min_confidence]
        if cross_match is not None:
            strong_candidates.append(cross_match)

        if not strong_candidates:
            # Strict current-frame truth: never reuse stale confirmed detections when current frame is clear.
            expired = (
                state.phone_last_seen_at is None
                or (now - state.phone_last_seen_at) > self.phone_tracking_window_sec
            )
            if self.phone_hold_grace_sec <= 0.0 or expired:
                state.phone_last_confirmed = False
                state.phone_last_confirmed_at = None
                state.phone_last_confirmed_score = None
                if expired:
                    state.phone_confirm_count = 0
                    state.phone_last_bbox = None
                    state.phone_last_seen_at = None
                    state.phone_last_tile_index = None
            elif (
                state.phone_last_confirmed
                and state.phone_last_confirmed_at is not None
                and (now - state.phone_last_confirmed_at) <= self.phone_hold_grace_sec
            ):
                return {
                    "phoneDetected": True,
                    "phoneConfidence": state.phone_last_confirmed_score,
                    "phoneBoundingBox": _bbox_to_dict(state.phone_last_bbox),
                    "detectionStatus": "CONFIRMED",
                    "reason": "Mobile phone detected (tracking held across brief motion blur).",
                    "phoneDiagnostics": {
                        "predictedClass": None,
                        "rawConfidence": state.phone_last_confirmed_score,
                        "passedFilter": True,
                        "rejected": rejected,
                    },
                }
            return {
                "phoneDetected": False,
                "phoneConfidence": None,
                "phoneBoundingBox": None,
                "detectionStatus": "NO_PHONE",
                "reason": "No valid mobile phone detected in current frame.",
                "phoneDiagnostics": {
                    "predictedClass": None,
                    "rawConfidence": None,
                    "passedFilter": False,
                    "rejected": rejected,
                },
            }

        best_score, best_bbox, best_label, best_method, best_crop_index, best_source = max(
            strong_candidates, key=lambda c: c[0]
        )
        conf_pct = round(best_score * 100.0, 2)

        elapsed_sec = (now - state.phone_last_seen_at) if state.phone_last_seen_at is not None else None
        is_recent = elapsed_sec is not None and elapsed_sec <= self.phone_tracking_window_sec
        spatially_consistent = False
        assoc_reason = "no_prior_bbox"
        if state.phone_last_bbox is not None and is_recent:
            spatially_consistent, assoc_reason = is_spatially_associated(state.phone_last_bbox, best_bbox)
        elif state.phone_last_bbox is not None:
            assoc_reason = f"tracking_window_expired({elapsed_sec:.2f}s>{self.phone_tracking_window_sec:.2f}s)"

        dual_confirmed = best_source == "dual-model"
        if dual_confirmed:
            state.phone_confirm_count = max(state.phone_confirm_count + 1, self.phone_confirm_frames)
            assoc_reason = "cross_model_agreement"
        elif is_recent and spatially_consistent:
            state.phone_confirm_count += 1
        elif best_score >= self.phone_high_confidence:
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
        elif best_method in ("full-frame", "yolo-full"):
            state.phone_last_tile_index = None

        if (
            dual_confirmed
            or best_score >= self.phone_high_confidence
            or state.phone_confirm_count >= self.phone_confirm_frames
        ):
            state.phone_last_confirmed = True
            state.phone_last_confirmed_at = now
            state.phone_last_confirmed_score = conf_pct
            result = {
                "phoneDetected": True,
                "phoneConfidence": conf_pct,
                "phoneBoundingBox": _bbox_to_dict(best_bbox),
                "detectionStatus": "CONFIRMED",
                "detectionMethod": best_method,
                "reason": f"Confirmed {best_label} detection (confidence {conf_pct:.1f}%, method={best_method}).",
                "phoneDiagnostics": {
                    "predictedClass": best_label,
                    "rawConfidence": conf_pct,
                    "bbox": list(best_bbox),
                    "source": best_source,
                    "passedFilter": True,
                    "rejected": rejected,
                },
            }
        else:
            state.phone_last_confirmed = False
            result = {
                "phoneDetected": False,
                "phoneConfidence": conf_pct,
                "phoneBoundingBox": _bbox_to_dict(best_bbox),
                "detectionStatus": "SUSPECTED",
                "detectionMethod": best_method,
                "reason": f"Suspected {best_label} ({conf_pct:.1f}%, confirming {state.phone_confirm_count}/{self.phone_confirm_frames}).",
                "phoneDiagnostics": {
                    "predictedClass": best_label,
                    "rawConfidence": conf_pct,
                    "bbox": list(best_bbox),
                    "source": best_source,
                    "passedFilter": True,
                    "rejected": rejected,
                },
            }

        if self.phone_diagnostics:
            elapsed_label = f"{elapsed_sec:.2f}s" if elapsed_sec is not None else "None"
            print(
                f"[PHONE STATE] attempt={state.attempt_id} frame={state.frame_index} "
                f"status={result['detectionStatus']} score={conf_pct:.2f}% bbox={best_bbox} "
                f"method={best_method} src={best_source} elapsed={elapsed_label} "
                f"assoc={assoc_reason} confirm={state.phone_confirm_count}/{self.phone_confirm_frames} "
                f"rejected={rejected} det={detector_diagnostics}"
            )
        return result

    @staticmethod
    def _build_alert(alert_key: str, detail: Optional[str] = None, confidence: Optional[float] = None) -> Dict[str, Any]:
        title, message, priority = _ALERT_META.get(
            alert_key, ("PROCTORING WARNING", "Please keep focus on the examination screen.", 50)
        )
        return {
            "code": alert_key,
            "title": title,
            "message": message,
            "detail": detail or message,
            "severity": "CRITICAL" if priority >= 90 else "HIGH" if priority >= 75 else "MEDIUM",
            "priority": priority,
            "confidence": confidence,
        }

    def analyze_frame(
        self,
        attempt_id: str,
        image_bytes: bytes,
    ) -> Dict[str, Any]:
        t_start = time.perf_counter()
        aid = str(attempt_id)
        with self._lock:
            if aid in self._closed_attempts:
                return {
                    "ok": False,
                    "monitoringStopped": True,
                    "attemptId": aid,
                    "events": [],
                    "immediateAlerts": [],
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
                    "moduleStatuses": {
                        "faceDetection": "STOPPED",
                        "phoneDetection": "STOPPED",
                        "eyeGaze": "STOPPED",
                        "headPose": "STOPPED",
                    },
                    "headPose": {
                        "yaw": 0.0, "pitch": 0.0, "roll": 0.0,
                        "headTurnLeft": False, "headTurnRight": False,
                        "headTiltLeft": False, "headTiltRight": False,
                        "lookingUp": False, "lookingDown": False,
                        "detectionStatus": "STOPPED",
                    },
                }

        t_decode = time.perf_counter()
        arr = np.frombuffer(image_bytes, dtype=np.uint8)
        bgr = cv2.imdecode(arr, cv2.IMREAD_COLOR)
        if bgr is None:
            return {
                "ok": False,
                "error": "Unable to decode webcam frame",
                "events": [],
                "immediateAlerts": [],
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
                "moduleStatuses": {
                    "faceDetection": "UNAVAILABLE",
                    "phoneDetection": "UNAVAILABLE",
                    "eyeGaze": "UNAVAILABLE",
                    "headPose": "UNAVAILABLE",
                },
                "headPose": {
                    "yaw": 0.0, "pitch": 0.0, "roll": 0.0,
                    "headTurnLeft": False, "headTurnRight": False,
                    "headTiltLeft": False, "headTiltRight": False,
                    "lookingUp": False, "lookingDown": False,
                    "detectionStatus": "UNAVAILABLE",
                },
            }

        frame_h, frame_w = bgr.shape[:2]
        rgb = cv2.cvtColor(bgr, cv2.COLOR_BGR2RGB)
        decode_ms = round((time.perf_counter() - t_decode) * 1000.0, 1)
        now = time.monotonic()

        pending_evidence_events: List[Tuple[Dict[str, Any], str]] = []
        face_ms = 0.0
        yolo_ms = 0.0
        ed_ms = 0.0
        head_pose_reason: Optional[str] = None

        with self._lock:
            if aid in self._closed_attempts:
                return {"ok": False, "monitoringStopped": True, "attemptId": aid, "events": [], "immediateAlerts": []}

            self._ensure_models()
            state = self._sessions.setdefault(aid, _SessionState(attempt_id=aid))
            state.frame_index += 1
            ts_ms = max(state.last_timestamp_ms + 33, int(now * 1000))
            state.last_timestamp_ms = ts_ms

            face_count = 0
            gaze_dir = "UNKNOWN"
            gaze_info: Dict[str, Any] = {"status": "UNAVAILABLE" if self._face_landmarker is None else "NO_FACE", "calibrated": False}
            head_pose_info: Dict[str, Any] = {
                "yaw": 0.0, "pitch": 0.0, "roll": 0.0,
                "headTurnLeft": False, "headTurnRight": False,
                "headTiltLeft": False, "headTiltRight": False,
                "lookingUp": False, "lookingDown": False,
                "direction": "UNKNOWN",
                "detectionStatus": "UNAVAILABLE" if self._face_landmarker is None else "NO_FACE",
            }
            if self._face_landmarker is None:
                head_pose_reason = "FaceLandmarker model is unavailable"
            events: List[Dict[str, Any]] = []
            immediate_alerts: List[Dict[str, Any]] = []

            raw_pose_capture: Dict[str, Any] = {"ok": False, "yaw": 0.0, "pitch": 0.0, "roll": 0.0}
            if self._face_landmarker is not None:
                t_face = time.perf_counter()
                try:
                    mp_img = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb)
                    res = self._face_landmarker.detect(mp_img)
                    raw_faces = res.face_landmarks if res and res.face_landmarks else []
                    faces = _deduplicate_distinct_faces(raw_faces, frame_w, frame_h)
                    face_count = len(faces)
                    if face_count == 0:
                        head_pose_reason = "No face landmarks detected in webcam frame"
                    elif face_count >= 1:
                        raw_pose = estimate_head_pose_angles(faces[0], frame_w, frame_h)
                        raw_pose_capture = raw_pose
                        if not raw_pose["ok"]:
                            head_pose_reason = "Head pose estimation failed on detected landmarks"
                        if raw_pose["ok"]:
                            raw_adj_yaw = raw_pose["yaw"] - state.pose_neutral_yaw
                            # When candidate snaps back to center, do not let decayed EMA lag keep a stale turn alive
                            alpha = 0.85 if abs(raw_adj_yaw) < 12.0 else self.pose_ema_alpha
                            state.smoothed_yaw = raw_pose["yaw"] if state.smoothed_yaw is None else (
                                alpha * raw_pose["yaw"] + (1.0 - alpha) * state.smoothed_yaw
                            )
                            state.smoothed_pitch = raw_pose["pitch"] if state.smoothed_pitch is None else (
                                alpha * raw_pose["pitch"] + (1.0 - alpha) * state.smoothed_pitch
                            )
                            state.smoothed_roll = raw_pose["roll"] if state.smoothed_roll is None else (
                                alpha * raw_pose["roll"] + (1.0 - alpha) * state.smoothed_roll
                            )
                            # Auto-learn personalized neutral head pose from calm initial frames (clamped so an off-center glance never biases the whole exam)
                            if (
                                not state.pose_calibrated
                                and abs(state.smoothed_yaw) <= 12.0
                                and -12.0 <= state.smoothed_pitch <= 18.0
                                and abs(state.smoothed_roll) <= 14.0
                            ):
                                state.pose_calib_yaw_samples.append(state.smoothed_yaw)
                                state.pose_calib_pitch_samples.append(state.smoothed_pitch)
                                state.pose_calib_roll_samples.append(state.smoothed_roll)
                                if len(state.pose_calib_yaw_samples) >= self.gaze_calib_required_frames:
                                    state.pose_neutral_yaw = float(max(-14.0, min(14.0, np.median(state.pose_calib_yaw_samples))))
                                    state.pose_neutral_pitch = float(max(-12.0, min(16.0, np.median(state.pose_calib_pitch_samples))))
                                    state.pose_neutral_roll = float(max(-10.0, min(10.0, np.median(state.pose_calib_roll_samples))))
                                    state.pose_calibrated = True

                            adj_yaw = state.smoothed_yaw - state.pose_neutral_yaw
                            adj_pitch = state.smoothed_pitch - state.pose_neutral_pitch
                            adj_roll = state.smoothed_roll - state.pose_neutral_roll
                            state.last_adj_yaw = adj_yaw
                            if abs(raw_adj_yaw) < 12.0:
                                # Require 2 consecutive centered frames before resetting a sustained turn timer
                                # so a single noisy landmark frame never drops a genuine head turn, while real
                                # returns to center still release promptly.
                                state.center_clear_frames += 1
                                if state.center_clear_frames >= 2:
                                    state.movement_since.pop("TURN_LEFT", None)
                                    state.movement_since.pop("TURN_RIGHT", None)
                                    state.active_movement_keys.discard("TURN_LEFT")
                                    state.active_movement_keys.discard("TURN_RIGHT")
                                    state.last_turn_dir = None
                                    state.last_turn_seen_at = None
                            else:
                                state.center_clear_frames = 0
                            # Relax yaw only slightly while genuinely leaning downward for rough work
                            effective_yaw_threshold = (
                                self.yaw_threshold_deg + 2.0
                                if (self.allow_downward_rough_work and adj_pitch >= 12.0)
                                else self.yaw_threshold_deg
                            )
                            head_pose_info = classify_head_pose(
                                adj_yaw,
                                adj_pitch,
                                adj_roll,
                                yaw_threshold=effective_yaw_threshold,
                                pitch_up_threshold=self.pitch_up_threshold_deg,
                                pitch_down_threshold=self.pitch_down_threshold_deg,
                                roll_threshold=self.roll_threshold_deg,
                                active_keys=state.active_movement_keys,
                                hysteresis_deg=5.0,
                            )
                            if head_pose_info["headTurnLeft"]:
                                state.last_turn_dir = "LEFT"
                                state.last_turn_seen_at = now
                            elif head_pose_info["headTurnRight"]:
                                state.last_turn_dir = "RIGHT"
                                state.last_turn_seen_at = now
                            elif abs(raw_adj_yaw) < 14.0:
                                state.last_turn_dir = None
                                state.last_turn_seen_at = None
                        try:
                            gaze_dir, gaze_info = self._evaluate_eye_gaze(
                                state, faces[0], frame_w, frame_h, head_pose_info, now
                            )
                        except Exception as gaze_exc:
                            gaze_dir = "UNKNOWN"
                            gaze_info = {"status": "UNAVAILABLE", "calibrated": False, "reason": str(gaze_exc)}
                except Exception as exc:
                    self._init_error = f"Face detection error: {exc}"
                    head_pose_reason = f"Face detection inference error: {exc}"
                    head_pose_info["detectionStatus"] = "UNAVAILABLE"
                    gaze_info = {"status": "UNAVAILABLE", "calibrated": False, "reason": str(exc)}
                finally:
                    face_ms = round((time.perf_counter() - t_face) * 1000.0, 1)

            # Face status & immediate alerts (run person/phone detection first if face_count==0 so extreme 90° profile turns keep HEAD_POSE instead of dropping to NO_FACE)
            # Fast dual-model phone & person detection (YOLOv8n full-frame first with early exit, EfficientDet-Lite2 corroboration/fallback, rotating edge scan)
            person_count = face_count
            additional_person_detected = face_count > 1
            phone_result: Dict[str, Any] = {
                "phoneDetected": False,
                "phoneConfidence": None,
                "phoneBoundingBox": None,
                "detectionStatus": "UNAVAILABLE",
                "reason": "Object detector is unavailable.",
            }
            has_ed = self._supporting_monitor is not None and self._supporting_monitor.available
            has_yolo = self._yolo_detector is not None and self._yolo_detector.available

            if has_ed or has_yolo:
                raw_phones: List[Any] = []
                yolo_phones: List[Any] = []
                det_diag: Optional[Dict[str, Any]] = None
                ed_persons = face_count
                yolo_persons = 0
                yolo_failed = False
                ed_failed = False
                detector_err_msgs: List[str] = []
                tracking_recent = (
                    state.phone_last_seen_at is not None
                    and (now - state.phone_last_seen_at) <= self.phone_tracking_window_sec
                )

                # 1. Run fast YOLOv8n full-frame independently (failure NEVER disables EfficientDet or FaceLandmarker)
                yolo_strong_hit = False
                if has_yolo:
                    t_yolo = time.perf_counter()
                    try:
                        y_phones, y_persons = self._yolo_detector.detect_region(
                            rgb, crop_box=None, method="yolo-full"
                        )
                        yolo_phones = list(y_phones)
                        yolo_persons = len(y_persons)
                        yolo_strong_hit = any(
                            p.score >= self.phone_high_confidence for p in yolo_phones
                        )
                    except Exception as y_exc:
                        yolo_failed = True
                        detector_err_msgs.append(f"YOLOv8n error: {y_exc}")
                    finally:
                        yolo_ms = round((time.perf_counter() - t_yolo) * 1000.0, 1)

                # 2. Run EfficientDet-Lite2 independently when YOLO didn't already confirm high-confidence
                need_ed = has_ed and (
                    not yolo_strong_hit
                    and (
                        not has_yolo
                        or yolo_failed
                        or bool(yolo_phones)
                        or tracking_recent
                        or face_count == 0
                        or (state.frame_index % 2) == 1
                    )
                )
                if need_ed:
                    t_ed = time.perf_counter()
                    try:
                        if self._using_lite2:
                            ed_objs = self._supporting_monitor._shared.detect(rgb, timestamp_ms=ts_ms)
                            ed_persons = len(self._supporting_monitor.person_detector.filter_persons(ed_objs))
                            raw_phones = [
                                {
                                    "label": o.label,
                                    "score": o.score,
                                    "bbox": o.bbox,
                                    "detection_method": "full-frame",
                                    "crop_index": None,
                                }
                                for o in ed_objs
                                if o.label in _VALID_PHONE_LABELS and o.score >= self.phone_cross_model_secondary_min
                            ]
                        else:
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
                            ed_persons = int(ev.get("person_count", face_count))
                            raw_phones = list(ev.get("phone_detections") or ev.get("phones") or [])
                            det_diag = ev.get("diagnostics") if self.phone_diagnostics else None
                    except Exception as e_exc:
                        ed_failed = True
                        detector_err_msgs.append(f"EfficientDet error: {e_exc}")
                    finally:
                        ed_ms = round((time.perf_counter() - t_ed) * 1000.0, 1)

                # 3. Only run one rotating edge crop if YOLO is healthy, no candidate seen, and every 3rd clear frame
                if has_yolo and not yolo_failed and not yolo_phones and not raw_phones and (state.frame_index % 3) == 0:
                    h_f, w_f = rgb.shape[:2]
                    if w_f >= 240 and h_f >= 200:
                        t_edge = time.perf_counter()
                        try:
                            crop_w = int(round(w_f * 0.58))
                            edge_boxes = [
                                (0, 0, crop_w, h_f),
                                (w_f - crop_w, 0, w_f, h_f),
                                (int(w_f * 0.21), int(h_f * 0.18), int(w_f * 0.79), h_f),
                            ]
                            eidx = self._yolo_detector._edge_cursor % len(edge_boxes)
                            self._yolo_detector._edge_cursor = (self._yolo_detector._edge_cursor + 1) % len(edge_boxes)
                            edge_phones, _ = self._yolo_detector.detect_region(
                                rgb, crop_box=edge_boxes[eidx], method="yolo-edge", crop_index=eidx
                            )
                            yolo_phones.extend(edge_phones)
                        except Exception as edge_exc:
                            detector_err_msgs.append(f"YOLOv8n edge error: {edge_exc}")
                        finally:
                            yolo_ms = round(yolo_ms + (time.perf_counter() - t_edge) * 1000.0, 1)

                all_obj_failed = ((not has_yolo or yolo_failed) and (not has_ed or ed_failed))
                if all_obj_failed:
                    err_summary = "; ".join(detector_err_msgs) or "All object detectors failed."
                    phone_result = {
                        "phoneDetected": False,
                        "phoneConfidence": None,
                        "phoneBoundingBox": None,
                        "detectionStatus": "UNAVAILABLE",
                        "reason": err_summary,
                    }
                else:
                    person_count = max(face_count, ed_persons, yolo_persons)
                    additional_person_detected = person_count > 1 or face_count > 1
                    try:
                        phone_result = self._update_phone_state(
                            state,
                            raw_phones,
                            now,
                            (frame_h, frame_w),
                            detector_diagnostics=det_diag,
                            secondary_phones=yolo_phones,
                        )
                    except Exception as state_exc:
                        phone_result = {
                            "phoneDetected": False,
                            "phoneConfidence": None,
                            "phoneBoundingBox": None,
                            "detectionStatus": "UNAVAILABLE",
                            "reason": f"Phone state update error: {state_exc}",
                        }

            # Detect extreme 90° profile head turn when FaceLandmarker loses frontal landmarks while person is still seated
            profile_turn_inferred = False
            if (
                face_count == 0
                and person_count >= 1
                and state.last_turn_dir in ("LEFT", "RIGHT")
                and state.last_turn_seen_at is not None
                and (now - state.last_turn_seen_at) <= 6.0
            ):
                profile_turn_inferred = True
                turn_dir = state.last_turn_dir
                est_yaw = round(state.last_adj_yaw if abs(state.last_adj_yaw) >= 22.0 else (65.0 if turn_dir == "LEFT" else -65.0), 2)
                head_pose_info = {
                    "yaw": est_yaw,
                    "pitch": round(state.smoothed_pitch or 0.0, 2),
                    "roll": round(state.smoothed_roll or 0.0, 2),
                    "headTurnLeft": turn_dir == "LEFT",
                    "headTurnRight": turn_dir == "RIGHT",
                    "headTiltLeft": False,
                    "headTiltRight": False,
                    "lookingUp": False,
                    "lookingDown": False,
                    "direction": turn_dir,
                    "detectionStatus": "DETECTED",
                    "profileFallback": True,
                }

            if face_count == 0 and not profile_turn_inferred:
                face_status = "NO_FACE"
                state.multi_face_confirm_count = 0
                state.movement_since.clear()
                state.active_movement_keys.clear()
                state.gaze_away_since = None
                state.gaze_direction_active = "CENTER"
                for k in ("TURN_LEFT", "TURN_RIGHT", "LOOK_UP", "TILT_LEFT", "TILT_RIGHT", "EYE_GAZE"):
                    self._mark_incident_clear(state, k, now)
                self._mark_incident_clear(state, "MULTIPLE_FACES_DETECTED", now)
                if state.face_missing_since is None:
                    state.face_missing_since = now
                missing_sec = now - state.face_missing_since
                if missing_sec >= self.face_missing_threshold_sec:
                    immediate_alerts.append(
                        self._build_alert("FACE_NOT_DETECTED", "")
                    )
                    eid = self._claim_incident_event_id(state, "FACE_NOT_DETECTED", now)
                    if eid:
                        ev_obj = {
                            "eventId": eid,
                            "violationType": "FACE_NOT_DETECTED",
                            "severity": "MEDIUM",
                            "confidenceScore": 90.0,
                            "description": f"Candidate face not visible for {int(missing_sec)}s.",
                            "screenshotUrl": None,
                            "evidenceBase64": None,
                        }
                        events.append(ev_obj)
                        pending_evidence_events.append((ev_obj, "FACE_NOT_DETECTED"))
            elif face_count == 0 and profile_turn_inferred:
                face_status = "SINGLE_FACE"
                state.multi_face_confirm_count = 0
                state.face_missing_since = None
                state.gaze_away_since = None
                self._mark_incident_clear(state, "FACE_NOT_DETECTED", now)
                self._mark_incident_clear(state, "MULTIPLE_FACES_DETECTED", now)
            elif face_count == 1:
                face_status = "SINGLE_FACE"
                state.multi_face_confirm_count = 0
                state.face_missing_since = None
                self._mark_incident_clear(state, "FACE_NOT_DETECTED", now)
                self._mark_incident_clear(state, "MULTIPLE_FACES_DETECTED", now)
            else:
                state.face_missing_since = None
                state.multi_face_confirm_count += 1
                self._mark_incident_clear(state, "FACE_NOT_DETECTED", now)
                if state.multi_face_confirm_count >= self.multi_face_confirm_frames:
                    face_status = "MULTIPLE_FACES"
                    state.movement_since.clear()
                    state.active_movement_keys.clear()
                    state.gaze_away_since = None
                    immediate_alerts.append(
                        self._build_alert("MULTIPLE_FACES_DETECTED", "", 95.0)
                    )
                    eid = self._claim_incident_event_id(state, "MULTIPLE_FACES_DETECTED", now)
                    if eid:
                        ev_obj = {
                            "eventId": eid,
                            "violationType": "MULTIPLE_FACES_DETECTED",
                            "severity": "CRITICAL",
                            "confidenceScore": 95.0,
                            "description": f"Multiple faces ({face_count}) detected in webcam frame.",
                            "screenshotUrl": None,
                            "evidenceBase64": None,
                        }
                        events.append(ev_obj)
                        pending_evidence_events.append((ev_obj, "MULTIPLE_FACES_DETECTED"))
                else:
                    # Wait for consecutive-frame confirmation before reporting MULTIPLE_FACES
                    face_status = "SINGLE_FACE"

            # Head-pose anomaly detection (sustained significant turn/up/tilt; downward rough work ALLOWED)
            head_pose_alert_active = False
            rough_work_allowed = False
            if (face_count == 1 or profile_turn_inferred) and head_pose_info["detectionStatus"] == "DETECTED":
                active_movements: List[Tuple[str, str, str, str]] = []
                if head_pose_info["headTurnLeft"]:
                    active_movements.append(("TURN_LEFT", "PROLONGED_LOOKING_LEFT", "HEAD_POSE", f"Head turned LEFT (yaw={head_pose_info['yaw']}°)"))
                elif head_pose_info["headTurnRight"]:
                    active_movements.append(("TURN_RIGHT", "PROLONGED_LOOKING_RIGHT", "HEAD_POSE", f"Head turned RIGHT (yaw={head_pose_info['yaw']}°)"))
                if head_pose_info["lookingUp"]:
                    active_movements.append(("LOOK_UP", "PROLONGED_LOOKING_UP", "HEAD_POSE", f"Looking UP (pitch={head_pose_info['pitch']}°)"))
                # Downward head movement for rough work/calculations is ALLOWED by examination policy
                if head_pose_info["lookingDown"]:
                    if self.allow_downward_rough_work:
                        rough_work_allowed = True
                    else:
                        active_movements.append(("LOOK_DOWN", "PROLONGED_LOOKING_DOWN", "HEAD_POSE", f"Looking DOWN (pitch={head_pose_info['pitch']}°)"))
                if head_pose_info["headTiltLeft"]:
                    active_movements.append(("TILT_LEFT", "ABNORMAL_HEAD_POSE", "HEAD_TILT", f"Head tilted LEFT (roll={head_pose_info['roll']}°)"))
                elif head_pose_info["headTiltRight"]:
                    active_movements.append(("TILT_RIGHT", "ABNORMAL_HEAD_POSE", "HEAD_TILT", f"Head tilted RIGHT (roll={head_pose_info['roll']}°)"))

                active_keys = {k for k, _, _, _ in active_movements}
                state.active_movement_keys = active_keys
                for old_key in list(state.movement_since.keys()):
                    if old_key not in active_keys:
                        state.movement_since.pop(old_key, None)
                for mkey in ("TURN_LEFT", "TURN_RIGHT", "LOOK_UP", "LOOK_DOWN", "TILT_LEFT", "TILT_RIGHT"):
                    if mkey not in active_keys:
                        self._mark_incident_clear(state, mkey, now)

                for key, vtype, alert_key, angle_desc in active_movements:
                    since = state.movement_since.setdefault(key, now)
                    held_sec = now - since
                    if held_sec >= self.head_pose_threshold_sec:
                        head_pose_alert_active = True
                        immediate_alerts.append(
                            self._build_alert(alert_key, "", 85.0)
                        )
                        eid = self._claim_incident_event_id(state, key, now)
                        if eid:
                            ev_obj = {
                                "eventId": eid,
                                "violationType": vtype,
                                "severity": "MEDIUM",
                                "confidenceScore": 85.0,
                                "description": f"Sustained head movement: {angle_desc} for {held_sec:.1f}s.",
                                "screenshotUrl": None,
                                "evidenceBase64": None,
                            }
                            events.append(ev_obj)
                            pending_evidence_events.append((ev_obj, vtype))

            # Context-aware Eye-Gaze detection:
            # - NEVER alerts while CALIBRATING or on blinks/unreliable steep angles
            # - ALLOWS downward gaze for rough work/writing/calculations
            # - Avoids piling a duplicate EYE_GAZE alert on top of an active HEAD_POSE turn alert
            gaze_alert_active = False
            gaze_status_raw = gaze_info.get("status")
            gaze_is_allowed_down = gaze_dir == "DOWN" and self.allow_downward_rough_work
            if gaze_is_allowed_down:
                rough_work_allowed = True

            if (
                face_count == 1
                and gaze_status_raw == "DETECTED"
                and gaze_info.get("calibrated") is True
                and gaze_dir not in ("CENTER", "UNKNOWN", "UNAVAILABLE")
                and not gaze_is_allowed_down
                and not head_pose_alert_active
            ):
                if state.gaze_away_since is None:
                    state.gaze_away_since = now
                gaze_held = now - state.gaze_away_since
                if gaze_held >= self.gaze_away_threshold_sec:
                    gaze_alert_active = True
                    immediate_alerts.append(
                        self._build_alert("EYE_GAZE", "", 78.0)
                    )
                    ev_type = "PROLONGED_LOOKING_AWAY" if gaze_held >= 4.0 else "SUSPICIOUS_EYE_GAZE"
                    eid = self._claim_incident_event_id(state, "EYE_GAZE", now)
                    if eid:
                        ev_obj = {
                            "eventId": eid,
                            "violationType": ev_type,
                            "severity": "MEDIUM" if gaze_held >= 4.0 else "LOW",
                            "confidenceScore": 78.0,
                            "description": f"Sustained eye gaze {gaze_dir} away from calibrated screen area for {gaze_held:.1f}s.",
                            "screenshotUrl": None,
                            "evidenceBase64": None,
                        }
                        events.append(ev_obj)
                        pending_evidence_events.append((ev_obj, ev_type))
            else:
                state.gaze_away_since = None
                self._mark_incident_clear(state, "EYE_GAZE", now)

            if (
                phone_result["detectionStatus"] == "CONFIRMED"
                and phone_result["phoneDetected"] is True
                and phone_result["phoneConfidence"] is not None
                and phone_result["phoneConfidence"] > 0.0
            ):
                immediate_alerts.append(
                    self._build_alert(
                        "PHONE_DETECTED",
                        "",
                        phone_result["phoneConfidence"],
                    )
                )
                eid = self._claim_incident_event_id(state, "PHONE_DETECTED", now)
                if eid:
                    ev_obj = {
                        "eventId": eid,
                        "violationType": "PHONE_DETECTED",
                        "severity": "HIGH",
                        "confidenceScore": phone_result["phoneConfidence"],
                        "description": (
                            f"Mobile phone detected (confidence {phone_result['phoneConfidence']:.1f}%). "
                            "Please remove the phone from your surroundings."
                        ),
                        "screenshotUrl": None,
                        "evidenceBase64": None,
                    }
                    events.append(ev_obj)
                    pending_evidence_events.append((ev_obj, "PHONE_DETECTED"))
            elif phone_result["detectionStatus"] == "SUSPECTED":
                # Uncertain detection: emit soft caution alert ONLY (never increment violation count yet)
                immediate_alerts.append(
                    self._build_alert(
                        "POSSIBLE_PHONE_DETECTED",
                        "",
                        phone_result.get("phoneConfidence"),
                    )
                )
            else:
                self._mark_incident_clear(state, "PHONE_DETECTED", now)

            if additional_person_detected and face_count <= 1:
                state.additional_person_confirm_count += 1
                if state.additional_person_confirm_count >= self.additional_person_confirm_frames:
                    immediate_alerts.append(
                        self._build_alert("ADDITIONAL_PERSON_DETECTED", "", 85.0)
                    )
                    eid = self._claim_incident_event_id(state, "ADDITIONAL_PERSON_DETECTED", now)
                    if eid:
                        ev_obj = {
                            "eventId": eid,
                            "violationType": "ADDITIONAL_PERSON_DETECTED",
                            "severity": "HIGH",
                            "confidenceScore": 85.0,
                            "description": f"Additional person detected in frame (persons={person_count}, faces={face_count}).",
                            "screenshotUrl": None,
                            "evidenceBase64": None,
                        }
                        events.append(ev_obj)
                        pending_evidence_events.append((ev_obj, "ADDITIONAL_PERSON_DETECTED"))
                else:
                    additional_person_detected = False
            else:
                state.additional_person_confirm_count = 0
                self._mark_incident_clear(state, "ADDITIONAL_PERSON_DETECTED", now)

            # Highest priority alerts first so UI displays the most critical warning prominently
            immediate_alerts.sort(key=lambda item: item.get("priority", 0), reverse=True)

            # Honest per-module statuses (never fake ACTIVE if model unavailable)
            module_statuses = {
                "faceDetection": (
                    "UNAVAILABLE" if self._face_landmarker is None
                    else "ALERT" if face_status in ("MULTIPLE_FACES", "NO_FACE")
                    else "ACTIVE"
                ),
                "phoneDetection": (
                    "UNAVAILABLE" if phone_result["detectionStatus"] == "UNAVAILABLE"
                    else "ALERT" if phone_result["detectionStatus"] == "CONFIRMED"
                    else "SUSPECTED" if phone_result["detectionStatus"] == "SUSPECTED"
                    else "ACTIVE"
                ),
                "eyeGaze": (
                    "UNAVAILABLE" if self._face_landmarker is None
                    else "ALERT" if gaze_alert_active
                    else "NO_FACE" if face_count == 0
                    else "CALIBRATING" if gaze_status_raw == "CALIBRATING"
                    else "ACTIVE" if gaze_status_raw in ("DETECTED", "BLINK")
                    else "UNAVAILABLE"
                ),
                "headPose": (
                    "UNAVAILABLE" if self._face_landmarker is None
                    else "ALERT" if head_pose_alert_active
                    else "NO_FACE" if face_count == 0
                    else "ACTIVE" if head_pose_info.get("detectionStatus") == "DETECTED"
                    else "UNAVAILABLE"
                ),
            }

            inference_ms = round((time.perf_counter() - t_start) * 1000.0, 2)
            hp_dir_raw = head_pose_info.get("direction", "UNKNOWN")
            hp_held_sec = round(max([now - s for s in state.movement_since.values()], default=0.0), 2)
            gaze_held_sec = round(now - state.gaze_away_since, 2) if state.gaze_away_since is not None else 0.0
            hp_event_generated = any(e["violationType"].startswith(("PROLONGED_LOOKING_", "ABNORMAL_HEAD_POSE")) for e in events)
            gaze_event_generated = any(e["violationType"] in ("SUSPICIOUS_EYE_GAZE", "PROLONGED_LOOKING_AWAY") for e in events)
            head_pose_diag = {
                "timestampMs": int(time.time() * 1000),
                "faceLandmarkOk": face_count >= 1,
                "rawYaw": raw_pose_capture.get("yaw", 0.0),
                "calibratedYaw": head_pose_info.get("yaw", 0.0),
                "smoothedYaw": round(state.smoothed_yaw, 2) if state.smoothed_yaw is not None else 0.0,
                "rawPitch": raw_pose_capture.get("pitch", 0.0),
                "calibratedPitch": head_pose_info.get("pitch", 0.0),
                "neutral": {
                    "yaw": round(state.pose_neutral_yaw, 2),
                    "pitch": round(state.pose_neutral_pitch, 2),
                    "roll": round(state.pose_neutral_roll, 2),
                    "calibrated": state.pose_calibrated,
                },
                "thresholds": {"leftYaw": self.yaw_threshold_deg, "rightYaw": -self.yaw_threshold_deg},
                "classification": (
                    "FACE_NOT_DETECTED" if face_count == 0 and not profile_turn_inferred
                    else "CENTERED" if hp_dir_raw == "CENTER"
                    else f"LOOKING_{hp_dir_raw}" if hp_dir_raw in ("LEFT", "RIGHT", "DOWN", "UP")
                    else hp_dir_raw
                ),
                "persistenceSec": hp_held_sec,
                "eventGenerated": hp_event_generated,
                "profileFallback": bool(head_pose_info.get("profileFallback")),
                "reason": head_pose_reason,
            }
            eye_gaze_diag = {
                "timestampMs": int(time.time() * 1000),
                "status": gaze_status_raw,
                "classification": (
                    "FOCUSED" if gaze_dir == "CENTER" and gaze_status_raw == "DETECTED"
                    else "CALIBRATING" if gaze_status_raw == "CALIBRATING"
                    else "UNAVAILABLE" if gaze_dir in ("UNKNOWN", "UNAVAILABLE")
                    else f"LOOKING_{gaze_dir}"
                ),
                "sustainedAwaySec": gaze_held_sec,
                "eventGenerated": gaze_event_generated,
                "info": gaze_info,
            }
            if self._diagnostics_enabled:
                print(
                    f"[PROCTOR DIAG] att={aid} f={state.frame_index} "
                    f"hp={head_pose_diag['classification']} rawY={head_pose_diag['rawYaw']} calY={head_pose_diag['calibratedYaw']} "
                    f"smY={head_pose_diag['smoothedYaw']} held={hp_held_sec}s ev={hp_event_generated} | "
                    f"gz={eye_gaze_diag['classification']} held={gaze_held_sec}s ev={gaze_event_generated} | "
                    f"ph={phone_result['detectionStatus']}",
                    flush=True,
                )
            response_payload = {
                "ok": True,
                "monitoringStopped": False,
                "attemptId": aid,
                "frameIndex": state.frame_index,
                "aiProcessedAtMs": int(time.time() * 1000),
                "inferenceDurationMs": inference_ms,
                "faceCount": face_count,
                "personCount": person_count,
                "faceStatus": face_status,
                "phoneDetected": phone_result["phoneDetected"],
                "phoneConfidence": phone_result["phoneConfidence"],
                "phoneBoundingBox": phone_result["phoneBoundingBox"],
                "detectionStatus": phone_result["detectionStatus"],
                "phoneDiagnostics": phone_result.get("phoneDiagnostics"),
                "reason": phone_result["reason"],
                "additionalPersonDetected": additional_person_detected,
                "gazeDirection": gaze_dir,
                "gazeInfo": gaze_info,
                "eyeGazeDiag": eye_gaze_diag,
                "headPoseDirection": head_pose_info.get("direction", "UNKNOWN"),
                "headPose": head_pose_info,
                "headPoseDiag": head_pose_diag,
                "stageTimingsMs": {
                    "decodeMs": decode_ms,
                    "faceMs": face_ms,
                    "yoloMs": yolo_ms,
                    "efficientDetMs": ed_ms,
                    "totalMs": inference_ms,
                },
                "roughWorkAllowed": bool(rough_work_allowed),
                "moduleStatuses": module_statuses,
                "immediateAlerts": immediate_alerts,
                "aiError": self._init_error,
                "events": events,
            }
            response_payload_ready = True
        if response_payload_ready and pending_evidence_events:
            # Encode & persist evidence frames OUTSIDE self._lock so model inference is never blocked by disk I/O
            for ev_obj, ev_type in pending_evidence_events:
                ev_url, ev_b64 = self._save_evidence(bgr, aid, ev_type)
                ev_obj["screenshotUrl"] = ev_url
                ev_obj["evidenceBase64"] = ev_b64
        return response_payload

    def analyze_pose_fast(
        self,
        attempt_id: str,
        image_bytes: bytes,
    ) -> Dict[str, Any]:
        """Ultra-fast head-pose + multi-face detector (~15-25 ms CPU).

        Uses a dedicated `_pose_lock` so left/right head-turn and multi-face warnings
        NEVER block behind slower YOLOv8n / EfficientDet-Lite2 object inference.
        """
        t_start = time.perf_counter()
        aid = str(attempt_id)
        if aid in self._closed_attempts:
            return {"ok": False, "monitoringStopped": True, "attemptId": aid, "events": [], "immediateAlerts": []}

        arr = np.frombuffer(image_bytes, dtype=np.uint8)
        bgr = cv2.imdecode(arr, cv2.IMREAD_COLOR)
        if bgr is None:
            return {"ok": False, "error": "Unable to decode frame", "events": [], "immediateAlerts": []}

        frame_h, frame_w = bgr.shape[:2]
        rgb = cv2.cvtColor(bgr, cv2.COLOR_BGR2RGB)
        now = time.monotonic()
        events: List[Dict[str, Any]] = []
        immediate_alerts: List[Dict[str, Any]] = []
        pending_evidence: List[Tuple[Dict[str, Any], str]] = []

        with self._pose_lock:
            if not self._initialized:
                with self._lock:
                    self._ensure_models()
            if self._face_landmarker is None:
                return {
                    "ok": False,
                    "attemptId": aid,
                    "headPoseDirection": "UNKNOWN",
                    "faceCount": 0,
                    "events": [],
                    "immediateAlerts": [],
                    "error": "FaceLandmarker unavailable",
                }
            state = self._sessions.setdefault(aid, _SessionState(attempt_id=aid))
            try:
                mp_img = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb)
                res = self._face_landmarker.detect(mp_img)
                raw_faces = res.face_landmarks if res and res.face_landmarks else []
                faces = _deduplicate_distinct_faces(raw_faces, frame_w, frame_h)
            except Exception as exc:
                return {
                    "ok": False,
                    "attemptId": aid,
                    "headPoseDirection": "UNKNOWN",
                    "faceCount": 0,
                    "events": [],
                    "immediateAlerts": [],
                    "error": str(exc),
                }

            face_count = len(faces)
            face_status = "NO_FACE" if face_count == 0 else ("MULTIPLE_FACES" if face_count > 1 else "SINGLE_FACE")
            head_pose_info: Dict[str, Any] = {
                "yaw": 0.0, "pitch": 0.0, "roll": 0.0,
                "headTurnLeft": False, "headTurnRight": False,
                "headTiltLeft": False, "headTiltRight": False,
                "lookingUp": False, "lookingDown": False,
                "direction": "UNKNOWN",
                "detectionStatus": "NO_FACE" if face_count == 0 else "DETECTED",
            }
            head_pose_alert_active = False

            if face_count >= 1:
                raw_pose = estimate_head_pose_angles(faces[0], frame_w, frame_h)
                if raw_pose["ok"]:
                    raw_adj_yaw = raw_pose["yaw"] - state.pose_neutral_yaw
                    alpha = 0.90 if abs(raw_adj_yaw) < 10.0 else max(0.78, self.pose_ema_alpha)
                    state.smoothed_yaw = raw_pose["yaw"] if state.smoothed_yaw is None else (
                        alpha * raw_pose["yaw"] + (1.0 - alpha) * state.smoothed_yaw
                    )
                    state.smoothed_pitch = raw_pose["pitch"] if state.smoothed_pitch is None else (
                        alpha * raw_pose["pitch"] + (1.0 - alpha) * state.smoothed_pitch
                    )
                    state.smoothed_roll = raw_pose["roll"] if state.smoothed_roll is None else (
                        alpha * raw_pose["roll"] + (1.0 - alpha) * state.smoothed_roll
                    )
                    if (
                        not state.pose_calibrated
                        and abs(state.smoothed_yaw) <= 14.0
                        and -12.0 <= state.smoothed_pitch <= 18.0
                        and abs(state.smoothed_roll) <= 14.0
                    ):
                        state.pose_calib_yaw_samples.append(state.smoothed_yaw)
                        state.pose_calib_pitch_samples.append(state.smoothed_pitch)
                        state.pose_calib_roll_samples.append(state.smoothed_roll)
                        if len(state.pose_calib_yaw_samples) >= self.gaze_calib_required_frames:
                            state.pose_neutral_yaw = float(max(-14.0, min(14.0, np.median(state.pose_calib_yaw_samples))))
                            state.pose_neutral_pitch = float(max(-12.0, min(16.0, np.median(state.pose_calib_pitch_samples))))
                            state.pose_neutral_roll = float(max(-10.0, min(10.0, np.median(state.pose_calib_roll_samples))))
                            state.pose_calibrated = True

                    adj_yaw = state.smoothed_yaw - state.pose_neutral_yaw
                    adj_pitch = state.smoothed_pitch - state.pose_neutral_pitch
                    adj_roll = state.smoothed_roll - state.pose_neutral_roll
                    state.last_adj_yaw = adj_yaw
                    if abs(raw_adj_yaw) < 10.0:
                        state.center_clear_frames += 1
                        if state.center_clear_frames >= 2:
                            state.movement_since.pop("TURN_LEFT", None)
                            state.movement_since.pop("TURN_RIGHT", None)
                            state.active_movement_keys.discard("TURN_LEFT")
                            state.active_movement_keys.discard("TURN_RIGHT")
                            state.last_turn_dir = None
                            state.last_turn_seen_at = None
                    else:
                        state.center_clear_frames = 0

                    eff_yaw_thr = self.yaw_threshold_deg + 2.0 if (self.allow_downward_rough_work and adj_pitch >= 12.0) else self.yaw_threshold_deg
                    head_pose_info = classify_head_pose(
                        adj_yaw,
                        adj_pitch,
                        adj_roll,
                        yaw_threshold=eff_yaw_thr,
                        pitch_up_threshold=self.pitch_up_threshold_deg,
                        pitch_down_threshold=self.pitch_down_threshold_deg,
                        roll_threshold=self.roll_threshold_deg,
                        active_keys=state.active_movement_keys,
                        hysteresis_deg=4.0,
                    )
                    if head_pose_info["headTurnLeft"]:
                        state.last_turn_dir = "LEFT"
                        state.last_turn_seen_at = now
                    elif head_pose_info["headTurnRight"]:
                        state.last_turn_dir = "RIGHT"
                        state.last_turn_seen_at = now

                    if face_count == 1:
                        active_m: List[Tuple[str, str, str, str]] = []
                        if head_pose_info["headTurnLeft"]:
                            active_m.append(("TURN_LEFT", "PROLONGED_LOOKING_LEFT", "HEAD_POSE", f"Head turned LEFT (yaw={head_pose_info['yaw']}°)"))
                        elif head_pose_info["headTurnRight"]:
                            active_m.append(("TURN_RIGHT", "PROLONGED_LOOKING_RIGHT", "HEAD_POSE", f"Head turned RIGHT (yaw={head_pose_info['yaw']}°)"))
                        active_keys = {k for k, _, _, _ in active_m}
                        for mk in ("TURN_LEFT", "TURN_RIGHT"):
                            if mk not in active_keys:
                                if mk not in state.active_movement_keys:
                                    state.movement_since.pop(mk, None)
                                self._mark_incident_clear(state, mk, now)
                        state.active_movement_keys.update(active_keys)
                        for key, vtype, alert_key, desc in active_m:
                            since = state.movement_since.setdefault(key, now)
                            held_sec = now - since
                            if held_sec >= self.head_pose_threshold_sec:
                                head_pose_alert_active = True
                                immediate_alerts.append(self._build_alert(alert_key, "", 85.0))
                                eid = self._claim_incident_event_id(state, key, now)
                                if eid:
                                    ev_obj = {
                                        "eventId": eid,
                                        "violationType": vtype,
                                        "severity": "MEDIUM",
                                        "confidenceScore": 85.0,
                                        "description": f"Sustained head movement: {desc} for {held_sec:.1f}s.",
                                        "screenshotUrl": None,
                                        "evidenceBase64": None,
                                    }
                                    events.append(ev_obj)
                                    pending_evidence.append((ev_obj, vtype))

            if face_count > 1:
                state.multi_face_confirm_count += 1
                if state.multi_face_confirm_count >= self.multi_face_confirm_frames:
                    immediate_alerts.append(self._build_alert("MULTIPLE_FACES_DETECTED", "", 95.0))
                    eid = self._claim_incident_event_id(state, "MULTIPLE_FACES_DETECTED", now)
                    if eid:
                        ev_obj = {
                            "eventId": eid,
                            "violationType": "MULTIPLE_FACES_DETECTED",
                            "severity": "CRITICAL",
                            "confidenceScore": 95.0,
                            "description": f"Multiple faces ({face_count}) detected in webcam frame.",
                            "screenshotUrl": None,
                            "evidenceBase64": None,
                        }
                        events.append(ev_obj)
                        pending_evidence.append((ev_obj, "MULTIPLE_FACES_DETECTED"))
            else:
                state.multi_face_confirm_count = 0
                self._mark_incident_clear(state, "MULTIPLE_FACES_DETECTED", now)

        for ev_obj, ev_type in pending_evidence:
            ev_url, ev_b64 = self._save_evidence(bgr, aid, ev_type)
            ev_obj["screenshotUrl"] = ev_url
            ev_obj["evidenceBase64"] = ev_b64

        return {
            "ok": True,
            "monitoringStopped": False,
            "attemptId": aid,
            "aiProcessedAtMs": int(time.time() * 1000),
            "inferenceDurationMs": round((time.perf_counter() - t_start) * 1000.0, 2),
            "faceCount": face_count,
            "faceStatus": face_status,
            "headPoseDirection": head_pose_info.get("direction", "UNKNOWN"),
            "headPose": head_pose_info,
            "headPoseAlertActive": head_pose_alert_active,
            "neutralBaseline": {
                "yaw": round(state.pose_neutral_yaw, 2),
                "calibrated": state.pose_calibrated,
            },
            "immediateAlerts": immediate_alerts,
            "events": events,
        }

    def close_session(self, attempt_id: str) -> None:
        aid = str(attempt_id)
        with self._lock:
            self._sessions.pop(aid, None)
            self._closed_attempts.add(aid)

    def shutdown(self) -> None:
        """Explicitly close MediaPipe C++ task handles before interpreter teardown."""
        with self._lock:
            fl = self._face_landmarker
            self._face_landmarker = None
            sm = self._supporting_monitor
            self._supporting_monitor = None
        if fl is not None:
            try:
                fl.close()
            except Exception:
                pass
        if sm is not None:
            try:
                closer = getattr(sm, "close", None)
                if callable(closer):
                    closer()
            except Exception:
                pass


live_proctoring_engine = LiveProctoringEngine()
import atexit as _atexit
_atexit.register(live_proctoring_engine.shutdown)
