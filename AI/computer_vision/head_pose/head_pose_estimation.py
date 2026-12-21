"""Head-pose estimation module for the AI-Powered Intelligent Proctoring System.

Uses MediaPipe Face Landmarker (Tasks API) + OpenCV solvePnP/RQDecomp3x3 for
pitch and yaw, and eye-line geometry for roll, with neutral-pose calibration,
outlier-resistant circular EMA smoothing, hysteresis, and time persistence.
"""

from dataclasses import dataclass, field
from pathlib import Path
import sys
import time
from typing import Callable, List, Optional, Sequence, Tuple

import cv2
import mediapipe as mp
import numpy as np

_PROJECT_ROOT = str(Path(__file__).resolve().parents[3])
if _PROJECT_ROOT not in sys.path:
    sys.path.insert(0, _PROJECT_ROOT)

from AI.anomaly_capture import AnomalyEvidenceCapture
from AI.computer_vision.eye_gaze.eye_gaze_monitoring import (
    CALIBRATION_TARGETS,
    EyeGazeConfig,
    EyeGazeMeasurement,
    EyeGazeMonitor,
)
from AI.computer_vision.object_detection.person_detection import SupportingEvidenceMonitor

try:
    from .direction_persistence import (
        DirectionPersistenceTracker,
        HeadAnomalyEvent,
        MultipleFacesEvent,
        MultipleFacesMonitor,
    )
except ImportError:
    from direction_persistence import (
        DirectionPersistenceTracker,
        HeadAnomalyEvent,
        MultipleFacesEvent,
        MultipleFacesMonitor,
    )


@dataclass(frozen=True)
class HeadPoseConfig:
    """Configurable parameters for head-pose estimation and classification."""

    # MediaPipe Face Landmarker settings
    model_asset_path: str = "AI/computer_vision/facial_landmarks/face_landmarker.task"
    num_faces: int = 5  # Support up to 5 faces for multi-face proctoring detection
    min_face_detection_confidence: float = 0.5
    min_face_presence_confidence: float = 0.5
    min_tracking_confidence: float = 0.5

    # Camera & evidence settings
    camera_index: int = 0
    window_name: str = "AI Proctoring - Attention Zone Monitoring"
    evidence_dir: str = "anomaly_evidence"
    object_model_path: str = "AI/computer_vision/models/efficientdet_lite0.tflite"
    object_detect_interval_frames: int = 5
    phone_score_threshold: float = 0.25
    phone_high_confidence_threshold: float = 0.45
    phone_confirm_window_sec: float = 1.5
    phone_confirm_required_updates: int = 2
    person_score_threshold: float = 0.50
    phone_multi_scale: bool = True
    phone_crops_per_cycle: int = 2
    phone_absence_reset_sec: float = 2.0
    phone_absence_reset_updates: int = 3
    save_annotated_phone_evidence: bool = False

    # Landmark quality & PnP validation
    min_inter_ocular_px: float = 30.0
    max_normalized_reproj_error: float = 0.25  # Fraction of inter-ocular distance
    max_valid_pitch_deg: float = 85.0
    max_valid_yaw_deg: float = 85.0

    # Calibration settings
    calibration_target_frames: int = 60
    calibration_max_motion_deg: float = 3.0
    calibration_max_initial_angle_deg: float = 20.0

    # Circular EMA smoothing & outlier gating
    ema_alpha: float = 0.35
    max_frame_jump_deg: float = 30.0
    outlier_reset_frames: int = 5
    tracking_loss_reset_sec: float = 0.5

    # Direction classification thresholds (degrees) with hysteresis
    yaw_enter_threshold: float = 20.0
    yaw_exit_threshold: float = 13.0
    pitch_enter_threshold: float = 15.0
    pitch_exit_threshold: float = 10.0
    roll_enter_threshold: float = 15.0
    roll_exit_threshold: float = 10.0

    # Time-based persistence (seconds)
    direction_hold_time_sec: float = 1.0

    # Debug logging
    verbose_logging: bool = False


# Generic 3D reference face model aligned with OpenCV camera coordinates:
# +X right (viewer's right), +Y down, +Z into the scene (away from camera).
MODEL_3D_POINTS = np.array(
    [
        (0.0, 0.0, 0.0),          # Nose tip (1)
        (0.0, 330.0, 65.0),       # Chin (152)
        (-225.0, -170.0, 135.0),  # Subject right eye outer corner, viewer's left (33)
        (225.0, -170.0, 135.0),   # Subject left eye outer corner, viewer's right (263)
        (-150.0, 150.0, 125.0),   # Subject right mouth corner, viewer's left (61)
        (150.0, 150.0, 125.0),    # Subject left mouth corner, viewer's right (291)
    ],
    dtype=np.float64,
)

# MediaPipe landmark indices matching MODEL_3D_POINTS order
LANDMARK_INDICES = (1, 152, 33, 263, 61, 291)


@dataclass
class PoseMeasurement:
    """Validated single-frame head-pose measurement."""

    pitch: float
    yaw: float
    roll: float
    rotation_vector: np.ndarray
    translation_vector: np.ndarray
    rotation_matrix: np.ndarray
    reproj_error_norm: float
    face_2d_points: np.ndarray


@dataclass
class HeadPoseState:
    """Mutable runtime state across frames."""

    calibrated: bool = False
    calibration_pitch: List[float] = field(default_factory=list)
    calibration_yaw: List[float] = field(default_factory=list)
    calibration_roll: List[float] = field(default_factory=list)
    last_calib_angles: Optional[Tuple[float, float, float]] = None

    neutral_pitch: float = 0.0
    neutral_yaw: float = 0.0
    neutral_roll: float = 0.0

    smoothed_pitch: Optional[float] = None
    smoothed_yaw: Optional[float] = None
    smoothed_roll: Optional[float] = None
    consecutive_outliers: int = 0

    prev_rvec: Optional[np.ndarray] = None
    prev_tvec: Optional[np.ndarray] = None
    last_valid_time: Optional[float] = None

    yaw_state: str = "Center"
    pitch_state: str = "Center"
    roll_state: str = "Center"

    status: str = "UNCERTAIN"  # NORMAL | PENDING | CONFIRMED | UNCERTAIN
    current_direction: str = "Centre"
    candidate_direction: str = "Centre"
    candidate_start_time: Optional[float] = None
    confirmed_direction: str = "Centre"
    transition_reason: str = "Awaiting calibration"
    persistence_tracker: Optional[DirectionPersistenceTracker] = None
    last_anomaly_event: Optional[HeadAnomalyEvent] = None
    multiple_faces_monitor: Optional[MultipleFacesMonitor] = None
    last_multiple_faces_event: Optional[MultipleFacesEvent] = None
    prev_nose_xy: Optional[Tuple[float, float]] = None


def wrap_angle_deg(angle: float) -> float:
    """Wrap an angle in degrees into [-180, 180)."""
    return float((angle + 180.0) % 360.0 - 180.0)


def circular_diff_deg(angle: float, reference: float) -> float:
    """Compute signed shortest angular difference (angle - reference) in [-180, 180)."""
    return float((angle - reference + 180.0) % 360.0 - 180.0)


def circular_mean_deg(angles: Sequence[float]) -> float:
    """Compute the circular mean of angles in degrees."""
    radians = np.radians(angles)
    return float(np.degrees(np.arctan2(np.mean(np.sin(radians)), np.mean(np.cos(radians)))))


def robust_circular_mean_deg(angles: Sequence[float]) -> float:
    """Compute circular mean after rejecting MAD-based angular outliers."""
    if len(angles) <= 3:
        return circular_mean_deg(angles)

    initial_mean = circular_mean_deg(angles)
    abs_devs = np.array([abs(circular_diff_deg(a, initial_mean)) for a in angles])
    mad = float(np.median(abs_devs))
    cutoff = max(3.0 * 1.4826 * mad, 5.0)
    inliers = [a for a, d in zip(angles, abs_devs) if d <= cutoff]
    if not inliers:
        return initial_mean
    return circular_mean_deg(inliers)


def circular_ema_deg(raw_angle: float, prev_smoothed: Optional[float], alpha: float) -> float:
    """Apply Exponential Moving Average respecting 360-degree wraparound."""
    if prev_smoothed is None:
        return wrap_angle_deg(raw_angle)
    delta = circular_diff_deg(raw_angle, prev_smoothed)
    return wrap_angle_deg(prev_smoothed + alpha * delta)


def build_camera_matrix(width: int, height: int) -> np.ndarray:
    """Construct approximate pinhole camera intrinsic matrix from frame dimensions."""
    focal_length = float(width)
    center_x = width / 2.0
    center_y = height / 2.0
    return np.array(
        [
            [focal_length, 0.0, center_x],
            [0.0, focal_length, center_y],
            [0.0, 0.0, 1.0],
        ],
        dtype=np.float64,
    )


def validate_and_extract_2d_points(
    face_landmarks: Sequence,
    width: int,
    height: int,
    min_inter_ocular_px: float,
) -> Tuple[bool, Optional[np.ndarray], Optional[str]]:
    """Extract 2D image coordinates for required landmarks and verify visibility/scale."""
    points = []
    for idx in LANDMARK_INDICES:
        lm = face_landmarks[idx]
        if not (np.isfinite(lm.x) and np.isfinite(lm.y)):
            return False, None, "Invalid landmark coordinates"
        if not (-0.05 <= lm.x <= 1.05 and -0.05 <= lm.y <= 1.05):
            return False, None, "Face partially out of frame"
        points.append((lm.x * width, lm.y * height))

    pts_arr = np.array(points, dtype=np.float64)
    # Indices 2 and 3 correspond to landmarks 33 and 263 (outer eye corners)
    inter_ocular_px = float(np.linalg.norm(pts_arr[3] - pts_arr[2]))
    if inter_ocular_px < min_inter_ocular_px:
        return False, None, "Face too small or landmarks collapsed"

    return True, pts_arr, None


def compute_normalized_reprojection_error(
    image_points: np.ndarray,
    rvec: np.ndarray,
    tvec: np.ndarray,
    camera_matrix: np.ndarray,
    dist_coeffs: np.ndarray,
) -> float:
    """Compute RMSE reprojection error normalized by inter-ocular pixel distance."""
    projected, _ = cv2.projectPoints(MODEL_3D_POINTS, rvec, tvec, camera_matrix, dist_coeffs)
    projected = projected.reshape(-1, 2)
    rmse_px = float(np.sqrt(np.mean(np.sum((projected - image_points) ** 2, axis=1))))
    inter_ocular_px = float(np.linalg.norm(image_points[3] - image_points[2]))
    return rmse_px / max(inter_ocular_px, 1.0)


def is_valid_rotation_matrix(rot_mat: np.ndarray) -> bool:
    """Verify rotation matrix finiteness, determinant == +1, and orthogonality."""
    if not np.all(np.isfinite(rot_mat)):
        return False
    det = float(np.linalg.det(rot_mat))
    ortho_err = float(np.linalg.norm(rot_mat.T @ rot_mat - np.eye(3)))
    return abs(det - 1.0) < 1e-3 and ortho_err < 1e-3


def estimate_head_pose(
    face_landmarks: Sequence,
    width: int,
    height: int,
    camera_matrix: np.ndarray,
    dist_coeffs: np.ndarray,
    config: HeadPoseConfig,
    prev_rvec: Optional[np.ndarray] = None,
    prev_tvec: Optional[np.ndarray] = None,
) -> Tuple[Optional[PoseMeasurement], Optional[str]]:
    """Estimate and validate 3D head pose from MediaPipe landmarks."""
    ok, pts_2d, warn = validate_and_extract_2d_points(
        face_landmarks, width, height, config.min_inter_ocular_px
    )
    if not ok or pts_2d is None:
        return None, warn

    # Try iterative PnP with temporal continuity first to avoid planar flip ambiguity
    candidates = []
    if prev_rvec is not None and prev_tvec is not None:
        ok_guess, rvec_g, tvec_g = cv2.solvePnP(
            MODEL_3D_POINTS,
            pts_2d,
            camera_matrix,
            dist_coeffs,
            rvec=prev_rvec.copy(),
            tvec=prev_tvec.copy(),
            useExtrinsicGuess=True,
            flags=cv2.SOLVEPNP_ITERATIVE,
        )
        if ok_guess:
            candidates.append((rvec_g, tvec_g))

    # Fallback: fresh iterative solvePnP (or if no prior pose exists)
    if not candidates:
        ok_fresh, rvec_f, tvec_f = cv2.solvePnP(
            MODEL_3D_POINTS,
            pts_2d,
            camera_matrix,
            dist_coeffs,
            flags=cv2.SOLVEPNP_ITERATIVE,
        )
        if ok_fresh:
            candidates.append((rvec_f, tvec_f))

    best_measurement: Optional[PoseMeasurement] = None
    for idx, (rvec, tvec) in enumerate(candidates):
        if not (np.all(np.isfinite(rvec)) and np.all(np.isfinite(tvec))):
            continue
        if float(tvec[2, 0]) <= 0.0:
            continue

        rot_mat, _ = cv2.Rodrigues(rvec)
        if not is_valid_rotation_matrix(rot_mat):
            continue

        reproj_norm = compute_normalized_reprojection_error(
            pts_2d, rvec, tvec, camera_matrix, dist_coeffs
        )
        if reproj_norm > config.max_normalized_reproj_error:
            # If extrinsic guess drifted, try fresh solvePnP once before rejecting
            if idx == 0 and prev_rvec is not None:
                ok_fresh, rvec_f, tvec_f = cv2.solvePnP(
                    MODEL_3D_POINTS,
                    pts_2d,
                    camera_matrix,
                    dist_coeffs,
                    flags=cv2.SOLVEPNP_ITERATIVE,
                )
                if ok_fresh:
                    candidates.append((rvec_f, tvec_f))
            continue

        angles = cv2.RQDecomp3x3(rot_mat)[0]
        pitch = wrap_angle_deg(float(angles[0]))
        yaw = wrap_angle_deg(float(angles[1]))

        if not (np.isfinite(pitch) and np.isfinite(yaw)):
            continue
        if abs(pitch) > config.max_valid_pitch_deg or abs(yaw) > config.max_valid_yaw_deg:
            continue

        # Eye-line roll: landmark 33 (viewer's left) -> landmark 263 (viewer's right)
        dx = float(pts_2d[3][0] - pts_2d[2][0])
        dy = float(pts_2d[3][1] - pts_2d[2][1])
        roll = wrap_angle_deg(float(np.degrees(np.arctan2(dy, dx))))
        if not np.isfinite(roll):
            continue

        best_measurement = PoseMeasurement(
            pitch=pitch,
            yaw=yaw,
            roll=roll,
            rotation_vector=rvec,
            translation_vector=tvec,
            rotation_matrix=rot_mat,
            reproj_error_norm=reproj_norm,
            face_2d_points=pts_2d,
        )
        break

    if best_measurement is None:
        return None, "Unstable PnP solution rejected"

    return best_measurement, None


def apply_axis_hysteresis(
    deviation: float,
    current_state: str,
    neg_label: str,
    pos_label: str,
    enter_threshold: float,
    exit_threshold: float,
) -> str:
    """Apply hysteresis to prevent rapid label toggling near a threshold."""
    if current_state == pos_label:
        return pos_label if deviation >= exit_threshold else "Center"
    if current_state == neg_label:
        return neg_label if deviation <= -exit_threshold else "Center"

    if deviation > enter_threshold:
        return pos_label
    if deviation < -enter_threshold:
        return neg_label
    return "Center"


def format_head_direction(yaw_dir: str, pitch_dir: str, roll_dir: str = "Center") -> str:
    """Map yaw/pitch onto the shared direction taxonomy.

    ALLOWED:   Centre, Down (rough work)
    MONITORED: Up, Left, Right, Top-Left, Top-Right
    Roll is still tracked, smoothed, displayed, and stored in event metadata.
    """
    _ = roll_dir
    if pitch_dir == "Down":
        return "Down"
    if pitch_dir == "Up":
        if yaw_dir == "Left":
            return "Top-Left"
        if yaw_dir == "Right":
            return "Top-Right"
        return "Up"
    if yaw_dir in ("Left", "Right"):
        return yaw_dir
    return "Centre"


def reset_tracking_state(state: HeadPoseState) -> None:
    """Reset smoothing, PnP guess, and pending direction state on tracking loss."""
    state.smoothed_pitch = None
    state.smoothed_yaw = None
    state.smoothed_roll = None
    state.consecutive_outliers = 0
    state.prev_rvec = None
    state.prev_tvec = None
    state.prev_nose_xy = None
    state.yaw_state = "Center"
    state.pitch_state = "Center"
    state.roll_state = "Center"
    state.status = "UNCERTAIN"
    state.current_direction = "Centre"
    state.candidate_direction = "Centre"
    state.candidate_start_time = None
    state.confirmed_direction = "Centre"
    state.transition_reason = "Tracking unavailable"
    if state.persistence_tracker is not None:
        state.persistence_tracker.reset(
            status="UNCERTAIN", direction="Centre", reason="Tracking unavailable"
        )


def process_calibration_frame(
    state: HeadPoseState,
    measurement: PoseMeasurement,
    config: HeadPoseConfig,
) -> Optional[str]:
    """Accumulate stable neutral frames and finalize calibration when ready."""
    if (
        abs(measurement.pitch) > config.calibration_max_initial_angle_deg
        or abs(measurement.yaw) > config.calibration_max_initial_angle_deg
        or abs(measurement.roll) > config.calibration_max_initial_angle_deg
    ):
        state.last_calib_angles = None
        return "Look comfortably at screen centre to calibrate"

    current_angles = (measurement.pitch, measurement.yaw, measurement.roll)
    if state.last_calib_angles is not None:
        max_delta = max(
            abs(circular_diff_deg(current_angles[0], state.last_calib_angles[0])),
            abs(circular_diff_deg(current_angles[1], state.last_calib_angles[1])),
            abs(circular_diff_deg(current_angles[2], state.last_calib_angles[2])),
        )
        if max_delta > config.calibration_max_motion_deg:
            state.last_calib_angles = current_angles
            return "Hold head still during calibration"

    state.last_calib_angles = current_angles
    state.calibration_pitch.append(measurement.pitch)
    state.calibration_yaw.append(measurement.yaw)
    state.calibration_roll.append(measurement.roll)

    if len(state.calibration_pitch) >= config.calibration_target_frames:
        state.neutral_pitch = robust_circular_mean_deg(state.calibration_pitch)
        state.neutral_yaw = robust_circular_mean_deg(state.calibration_yaw)
        state.neutral_roll = robust_circular_mean_deg(state.calibration_roll)
        state.calibrated = True

        # Initialize smoothing directly at calibrated neutral pose
        state.smoothed_pitch = state.neutral_pitch
        state.smoothed_yaw = state.neutral_yaw
        state.smoothed_roll = state.neutral_roll

        print("Calibration completed!")
        print(
            f"Neutral Pitch: {state.neutral_pitch:.2f} | "
            f"Neutral Yaw: {state.neutral_yaw:.2f} | "
            f"Neutral Roll: {state.neutral_roll:.2f}"
        )

    return None


def update_pose_and_direction(
    state: HeadPoseState,
    measurement: PoseMeasurement,
    current_time: float,
    config: HeadPoseConfig,
    eye_gaze_direction: Optional[str] = None,
    eye_gaze_u: Optional[float] = None,
    eye_gaze_v: Optional[float] = None,
    screenshot_capture_fn: Optional[Callable[[str], Optional[str]]] = None,
) -> Tuple[float, float, float, Optional[str]]:
    """Update outlier-gated circular EMA, deviations, and time-persisted direction."""
    warning: Optional[str] = None

    if state.smoothed_pitch is not None and state.smoothed_yaw is not None and state.smoothed_roll is not None:
        max_jump = max(
            abs(circular_diff_deg(measurement.pitch, state.smoothed_pitch)),
            abs(circular_diff_deg(measurement.yaw, state.smoothed_yaw)),
            abs(circular_diff_deg(measurement.roll, state.smoothed_roll)),
        )
        if max_jump > config.max_frame_jump_deg:
            state.consecutive_outliers += 1
            if state.consecutive_outliers < config.outlier_reset_frames:
                warning = "Sudden angle jump ignored"
                pitch_dev = circular_diff_deg(state.smoothed_pitch, state.neutral_pitch)
                yaw_dev = circular_diff_deg(state.smoothed_yaw, state.neutral_yaw)
                roll_dev = circular_diff_deg(state.smoothed_roll, state.neutral_roll)
                if state.persistence_tracker is not None:
                    state.persistence_tracker.handle_tracking_loss(
                        current_time,
                        grace_sec=config.tracking_loss_reset_sec,
                        reason="Sudden pose jump",
                    )
                    state.status = state.persistence_tracker.status
                    state.transition_reason = state.persistence_tracker.transition_reason
                return pitch_dev, yaw_dev, roll_dev, warning
            # Sustained fast movement: re-anchor smoothing cleanly
            state.smoothed_pitch = measurement.pitch
            state.smoothed_yaw = measurement.yaw
            state.smoothed_roll = measurement.roll
            state.consecutive_outliers = 0
        else:
            state.consecutive_outliers = 0

    state.smoothed_pitch = circular_ema_deg(measurement.pitch, state.smoothed_pitch, config.ema_alpha)
    state.smoothed_yaw = circular_ema_deg(measurement.yaw, state.smoothed_yaw, config.ema_alpha)
    state.smoothed_roll = circular_ema_deg(measurement.roll, state.smoothed_roll, config.ema_alpha)

    pitch_dev = circular_diff_deg(state.smoothed_pitch, state.neutral_pitch)
    yaw_dev = circular_diff_deg(state.smoothed_yaw, state.neutral_yaw)
    roll_dev = circular_diff_deg(state.smoothed_roll, state.neutral_roll)

    state.yaw_state = apply_axis_hysteresis(
        yaw_dev, state.yaw_state, "Left", "Right",
        config.yaw_enter_threshold, config.yaw_exit_threshold,
    )
    state.pitch_state = apply_axis_hysteresis(
        pitch_dev, state.pitch_state, "Up", "Down",
        config.pitch_enter_threshold, config.pitch_exit_threshold,
    )
    state.roll_state = apply_axis_hysteresis(
        roll_dev, state.roll_state, "Tilt Right", "Tilt Left",
        config.roll_enter_threshold, config.roll_exit_threshold,
    )

    head_direction = format_head_direction(state.yaw_state, state.pitch_state, state.roll_state)
    state.current_direction = head_direction

    if state.persistence_tracker is None:
        state.persistence_tracker = DirectionPersistenceTracker(
            hold_duration_sec=config.direction_hold_time_sec
        )

    event = state.persistence_tracker.update(
        direction=head_direction,
        now_monotonic=current_time,
        pitch_deviation=pitch_dev,
        yaw_deviation=yaw_dev,
        roll_deviation=roll_dev,
        smoothed_pitch=state.smoothed_pitch,
        smoothed_yaw=state.smoothed_yaw,
        smoothed_roll=state.smoothed_roll,
        eye_gaze_direction=eye_gaze_direction,
        eye_gaze_u=eye_gaze_u,
        eye_gaze_v=eye_gaze_v,
        screenshot_capture_fn=screenshot_capture_fn,
    )
    state.status = state.persistence_tracker.status
    state.current_direction = state.persistence_tracker.current_direction
    state.candidate_direction = state.persistence_tracker.candidate_direction
    state.candidate_start_time = state.persistence_tracker.candidate_start_time
    state.confirmed_direction = state.persistence_tracker.confirmed_direction
    state.transition_reason = state.persistence_tracker.transition_reason

    if event is not None:
        state.last_anomaly_event = event
        print(f"[ANOMALY EVENT] {event.to_dict()}")

    return pitch_dev, yaw_dev, roll_dev, warning


FACE_BOX_COLORS = (
    (0, 255, 0),
    (0, 165, 255),
    (0, 0, 255),
    (255, 0, 255),
    (255, 255, 0),
)


def format_face_count_status(face_count: int) -> str:
    """Return proctoring face-count status message."""
    if face_count <= 0:
        return "No face detected"
    if face_count == 1:
        return "Face detected: 1"
    return f"MULTIPLE FACES DETECTED: {face_count}"


def compute_face_bbox(
    face_landmarks: Sequence,
    width: int,
    height: int,
) -> Tuple[int, int, int, int]:
    """Compute clamped (x_min, y_min, x_max, y_max) bounding box for one face."""
    xs = [lm.x * width for lm in face_landmarks if np.isfinite(lm.x)]
    ys = [lm.y * height for lm in face_landmarks if np.isfinite(lm.y)]
    if not xs or not ys:
        return (0, 0, 0, 0)
    x_min = max(0, min(width - 1, int(min(xs))))
    y_min = max(0, min(height - 1, int(min(ys))))
    x_max = max(0, min(width - 1, int(max(xs))))
    y_max = max(0, min(height - 1, int(max(ys))))
    return (x_min, y_min, x_max, y_max)


def select_primary_face_index(
    face_landmarks_list: Sequence[Sequence],
    width: int,
    height: int,
    prev_nose_xy: Optional[Tuple[float, float]] = None,
) -> int:
    """Select a consistent primary face for head-pose estimation.

    Uses nearest nose position to the previously tracked face when available
    (preventing ID swaps if MediaPipe reorders faces), falling back to the
    largest bounding-box area.
    """
    if len(face_landmarks_list) <= 1:
        return 0

    if prev_nose_xy is not None:
        best_idx = 0
        best_dist = float("inf")
        for idx, lms in enumerate(face_landmarks_list):
            nose = lms[LANDMARK_INDICES[0]]
            nx, ny = nose.x * width, nose.y * height
            dist = float(np.hypot(nx - prev_nose_xy[0], ny - prev_nose_xy[1]))
            if dist < best_dist:
                best_dist = dist
                best_idx = idx
        if best_dist < 0.25 * max(width, height):
            return best_idx

    best_idx = 0
    best_area = -1
    for idx, lms in enumerate(face_landmarks_list):
        x1, y1, x2, y2 = compute_face_bbox(lms, width, height)
        area = max(0, x2 - x1) * max(0, y2 - y1)
        if area > best_area:
            best_area = area
            best_idx = idx
    return best_idx


def draw_face_boxes(
    frame: np.ndarray,
    face_landmarks_list: Sequence[Sequence],
    width: int,
    height: int,
) -> None:
    """Draw labeled bounding boxes around every detected face."""
    font = cv2.FONT_HERSHEY_SIMPLEX
    for idx, lms in enumerate(face_landmarks_list):
        x1, y1, x2, y2 = compute_face_bbox(lms, width, height)
        color = FACE_BOX_COLORS[idx % len(FACE_BOX_COLORS)]
        cv2.rectangle(frame, (x1, y1), (x2, y2), color, 2)
        label = f"Face {idx + 1}"
        label_y = max(20, y1 - 8)
        cv2.putText(frame, label, (x1, label_y), font, 0.55, color, 2)


def render_calibration_screen(
    frame: np.ndarray,
    state: HeadPoseState,
    config: HeadPoseConfig,
    gaze_monitor: EyeGazeMonitor,
    warning: Optional[str],
    canvas_size: Tuple[int, int] = (1280, 720),
) -> np.ndarray:
    """Render a clean fullscreen calibration canvas matching physical display coordinates."""
    cw, ch = canvas_size
    canvas = np.full((ch, cw, 3), (24, 24, 28), dtype=np.uint8)
    font = cv2.FONT_HERSHEY_SIMPLEX

    # Small webcam PiP thumbnail centered safely so corner dots remain unobstructed
    pip_w, pip_h = 240, 180
    pip = cv2.resize(frame, (pip_w, pip_h))
    px = (cw - pip_w) // 2
    py = int(ch * 0.20)
    canvas[py : py + pip_h, px : px + pip_w] = pip
    cv2.rectangle(canvas, (px, py), (px + pip_w, py + pip_h), (110, 110, 120), 2)

    if not state.calibrated:
        prog = len(state.calibration_pitch)
        tgt = config.calibration_target_frames
        title = "STEP 1 OF 2: NEUTRAL SCREEN POSTURE"
        subtitle = f"Look comfortably at the screen centre dot ({prog}/{tgt})"
        tx, ty = cw // 2, ch // 2
        dot_color = (0, 255, 255)
        fraction = prog / max(tgt, 1)
    else:
        target_name, target_u, target_v = gaze_monitor.current_calibration_target()
        prog = len(gaze_monitor.state.calib_point_features)
        tgt = gaze_monitor.config.frames_per_point
        idx = gaze_monitor.state.calib_point_idx + 1
        total_pts = len(CALIBRATION_TARGETS)
        feedback = gaze_monitor.state.calib_feedback
        if feedback == "Target captured":
            title = f"STEP 2 OF 2: TARGET CAPTURED ({gaze_monitor.state.calib_point_idx}/{total_pts})"
            subtitle = "Target captured - moving to next dot..."
            dot_color = (0, 255, 0)
            fraction = 1.0
        elif feedback == "Face/eyes not detected":
            title = f"STEP 2 OF 2: SCREEN GAZE ({idx}/{total_pts}) - {target_name}"
            subtitle = "Face/eyes not detected - sample collection paused"
            dot_color = (150, 150, 160)
            fraction = prog / max(tgt, 1)
        elif feedback == "Hold your gaze steady":
            title = f"STEP 2 OF 2: SCREEN GAZE ({idx}/{total_pts}) - {target_name}"
            subtitle = "Hold your gaze steady on the dot (natural head movement OK)"
            dot_color = (0, 255, 0)
            fraction = prog / max(tgt, 1)
        else:
            title = f"STEP 2 OF 2: SCREEN GAZE ({idx}/{total_pts}) - {target_name}"
            subtitle = "Keep looking at the dot (natural head movement OK)"
            dot_color = (0, 215, 255)
            fraction = prog / max(tgt, 1)
        pad = 48
        tx = int(pad + target_u * (cw - 2 * pad))
        ty = int(pad + target_v * (ch - 2 * pad))

    # Target dot
    cv2.circle(canvas, (tx, ty), 22, dot_color, 2)
    cv2.circle(canvas, (tx, ty), 12, dot_color, -1)
    cv2.circle(canvas, (tx, ty), 4, (255, 255, 255), -1)

    # Centered instructions (kept below PiP, above bottom targets)
    text_y = py + pip_h + 45
    t_size = cv2.getTextSize(title, font, 0.75, 2)[0]
    cv2.putText(canvas, title, ((cw - t_size[0]) // 2, text_y), font, 0.75, (255, 255, 255), 2)
    s_size = cv2.getTextSize(subtitle, font, 0.58, 1)[0]
    cv2.putText(canvas, subtitle, ((cw - s_size[0]) // 2, text_y + 32), font, 0.58, (200, 200, 210), 1)

    reason_text = (
        warning
        if (state.calibrated and warning)
        else (gaze_monitor.state.transition_reason if state.calibrated else (warning or "Hold still"))
    )
    r_size = cv2.getTextSize(reason_text, font, 0.52, 1)[0]
    cv2.putText(canvas, reason_text, ((cw - r_size[0]) // 2, text_y + 62), font, 0.52, (0, 220, 255), 1)

    # Progress bar
    bar_w, bar_h = 360, 14
    bx = (cw - bar_w) // 2
    by = text_y + 82
    cv2.rectangle(canvas, (bx, by), (bx + bar_w, by + bar_h), (70, 70, 80), -1)
    cv2.rectangle(canvas, (bx, by), (bx + int(bar_w * min(1.0, fraction)), by + bar_h), dot_color, -1)

    hint = "Press T to retry target | R to restart calibration | Q to quit"
    h_size = cv2.getTextSize(hint, font, 0.48, 1)[0]
    cv2.putText(canvas, hint, ((cw - h_size[0]) // 2, by + 38), font, 0.48, (140, 140, 150), 1)
    return canvas


def draw_overlay(
    frame: np.ndarray,
    state: HeadPoseState,
    config: HeadPoseConfig,
    face_count: int,
    tracking_status: str,
    warning: Optional[str],
    measurement: Optional[PoseMeasurement],
    deviations: Optional[Tuple[float, float, float]],
    gaze_monitor: EyeGazeMonitor,
    gaze_measurement: Optional[EyeGazeMeasurement],
    supporting_evidence: Optional[dict],
    camera_matrix: np.ndarray,
    dist_coeffs: np.ndarray,
) -> None:
    """Render nose ray, iris markers, and authoritative attention-zone HUD."""
    if measurement is not None:
        # -Z points out of the face toward the camera in the aligned 3D model
        nose_3d = np.array([(0.0, 0.0, -1000.0)], dtype=np.float64)
        nose_2d, _ = cv2.projectPoints(
            nose_3d,
            measurement.rotation_vector,
            measurement.translation_vector,
            camera_matrix,
            dist_coeffs,
        )
        nose_point = tuple(nose_2d[0].ravel().astype(int))
        nose_origin = (int(measurement.face_2d_points[0][0]), int(measurement.face_2d_points[0][1]))
        cv2.line(frame, nose_origin, nose_point, (255, 0, 0), 3)

    if gaze_measurement is not None:
        cv2.circle(frame, gaze_measurement.right_iris_px, 3, (255, 255, 0), -1)
        cv2.circle(frame, gaze_measurement.left_iris_px, 3, (255, 255, 0), -1)

    font = cv2.FONT_HERSHEY_SIMPLEX
    face_status = format_face_count_status(face_count)
    if face_count == 1:
        face_color = (0, 255, 0)
    elif face_count > 1:
        face_color = (0, 0, 255)
    else:
        face_color = (0, 140, 255)
    cv2.putText(frame, face_status, (20, 28), font, 0.62, face_color, 2)

    status_color = (0, 255, 0) if tracking_status == "Tracking OK" else (0, 0, 255)
    cv2.putText(frame, f"Pose: {tracking_status}", (20, 56), font, 0.52, status_color, 2)

    # Authoritative Eye Gaze status
    gs = gaze_monitor.state
    if face_count != 1 or gs.status == "UNCERTAIN":
        gaze_text = "Eye Gaze: Tracking Unavailable"
        gaze_color = (160, 160, 160)
    elif gs.status == "NORMAL" and gs.direction == "Down":
        gaze_text = "Eye Gaze: Looking Down (Rough Work)"
        gaze_color = (0, 255, 0)
    elif gs.status == "NORMAL":
        gaze_text = "Eye Gaze: Looking at Screen"
        gaze_color = (0, 255, 0)
    elif gs.status == "PENDING":
        gaze_text = f"Eye Gaze: Looking {gs.direction} (Pending)"
        gaze_color = (0, 255, 255)
    elif gs.status == "CONFIRMED":
        gaze_text = f"Eye Gaze: Looking {gs.direction} (Confirmed)"
        gaze_color = (0, 0, 255)
    else:
        gaze_text = "Eye Gaze: Tracking Unavailable"
        gaze_color = (160, 160, 160)
    cv2.putText(frame, gaze_text, (20, 86), font, 0.58, gaze_color, 2)

    # Authoritative Head Pose status
    if face_count != 1 or measurement is None or not state.calibrated or state.status == "UNCERTAIN":
        head_text = "Head Pose: Tracking Unavailable"
        head_color = (160, 160, 160)
    elif state.status == "NORMAL" and state.current_direction == "Down":
        head_text = "Head Pose: Down (Rough Work)"
        head_color = (0, 255, 0)
    elif state.status == "NORMAL":
        head_text = "Head Pose: Centre"
        head_color = (0, 255, 0)
    elif state.status == "PENDING":
        head_text = f"Head Pose: {state.current_direction} (Pending)"
        head_color = (0, 255, 255)
    elif state.status == "CONFIRMED":
        head_text = f"Head Pose: {state.confirmed_direction} (Confirmed)"
        head_color = (0, 0, 255)
    else:
        head_text = "Head Pose: Tracking Unavailable"
        head_color = (160, 160, 160)
    cv2.putText(frame, head_text, (20, 114), font, 0.58, head_color, 2)

    if state.calibrated and deviations is not None:
        p_dev, y_dev, r_dev = deviations
        cv2.putText(
            frame,
            f"Head Dev P/Y/R: {p_dev:+.1f} / {y_dev:+.1f} / {r_dev:+.1f}",
            (20, 142),
            font,
            0.52,
            (255, 255, 0),
            2,
        )

    if warning:
        cv2.putText(frame, f"Warning: {warning}", (20, 170), font, 0.52, (0, 140, 255), 2)

    if gaze_monitor.config.show_debug_overlay and face_count == 1:
        sm = gs.screen_model
        if gaze_measurement is not None:
            lx, ly = gaze_measurement.left_norm_xy
            rx, ry = gaze_measurement.right_norm_xy
            iris_str = f"L({lx:.2f},{ly:+.2f}) R({rx:.2f},{ry:+.2f}) EAR={gaze_measurement.ear:.2f}"
        else:
            iris_str = "Unavailable"
        uv_str = (
            f"({gs.smoothed_u:.2f}, {gs.smoothed_v:.2f})"
            if gs.smoothed_u is not None and gs.smoothed_v is not None
            else "N/A"
        )
        hp_str = (
            f"P={deviations[0]:+.1f} Y={deviations[1]:+.1f} R={deviations[2]:+.1f}"
            if deviations is not None
            else "N/A"
        )
        s_bounds = (
            f"u[{sm.u_min:.2f}..{sm.u_max:.2f}] v[{sm.v_min:.2f}..{sm.v_max:.2f}] "
            f"R2({sm.quality.r2_u:.2f},{sm.quality.r2_v:.2f})"
            if sm is not None
            else "Uncalibrated"
        )
        g_dur = (time.monotonic() - gs.candidate_start_time) if gs.candidate_start_time is not None else 0.0
        g_hold = gaze_monitor.config.gaze_hold_time_sec
        h_dur = (time.monotonic() - state.candidate_start_time) if state.candidate_start_time is not None else 0.0
        h_hold = config.direction_hold_time_sec
        g_ev = len(gs.event_history)
        h_ev = len(state.persistence_tracker.event_history) if state.persistence_tracker else 0
        sup_str = ""
        if supporting_evidence is not None:
            faces_ev = supporting_evidence.get("face_count", face_count)
            add_person = supporting_evidence.get("additional_person_detected", face_count > 1)
            if supporting_evidence.get("object_detector_available"):
                sup_str = (
                    f" | Phone={supporting_evidence['phone_detected']} "
                    f"Persons={supporting_evidence['person_count']} "
                    f"Faces={faces_ev} AddPerson={add_person}"
                )
            else:
                sup_str = f" | ObjDet=off Faces={faces_ev} AddPerson={add_person}"

        y_base = max(220, frame.shape[0] - 150)
        cv2.rectangle(frame, (8, y_base - 18), (frame.shape[1] - 8, frame.shape[0] - 6), (0, 0, 0), -1)
        lines = [
            f"Iris: {iris_str} | Bounds: {s_bounds}",
            f"Gaze UV: {uv_str} | Dir: {gs.direction} | State: {gs.status} | Timer: {g_dur:.2f}/{g_hold:.2f}s",
            f"Gaze Reason: {gs.transition_reason}",
            f"Head: {hp_str} | Dir: {state.current_direction} | State: {state.status} | Timer: {h_dur:.2f}/{h_hold:.2f}s",
            f"Head Reason: {state.transition_reason}",
            f"Events -> Gaze: {g_ev} | Head: {h_ev}{sup_str}",
        ]
        for idx, line in enumerate(lines):
            cv2.putText(frame, line, (16, y_base + idx * 21), font, 0.43, (235, 235, 235), 1)


def main(config: Optional[HeadPoseConfig] = None) -> None:
    """Run real-time webcam head-pose estimation loop."""
    if config is None:
        config = HeadPoseConfig()

    base_options = mp.tasks.BaseOptions
    face_landmarker = mp.tasks.vision.FaceLandmarker
    face_landmarker_options = mp.tasks.vision.FaceLandmarkerOptions
    vision_running_mode = mp.tasks.vision.RunningMode

    options = face_landmarker_options(
        base_options=base_options(model_asset_path=config.model_asset_path),
        running_mode=vision_running_mode.VIDEO,
        num_faces=config.num_faces,
        min_face_detection_confidence=config.min_face_detection_confidence,
        min_face_presence_confidence=config.min_face_presence_confidence,
        min_tracking_confidence=config.min_tracking_confidence,
    )

    detector = None
    camera = None
    supporting_monitor = None

    try:
        detector = face_landmarker.create_from_options(options)
        supporting_monitor = SupportingEvidenceMonitor(
            model_path=config.object_model_path,
            run_every_n_frames=config.object_detect_interval_frames,
            phone_score_threshold=config.phone_score_threshold,
            phone_high_confidence_threshold=config.phone_high_confidence_threshold,
            phone_confirm_window_sec=config.phone_confirm_window_sec,
            phone_confirm_required_updates=config.phone_confirm_required_updates,
            person_score_threshold=config.person_score_threshold,
            phone_multi_scale=config.phone_multi_scale,
            phone_crops_per_cycle=config.phone_crops_per_cycle,
            phone_absence_reset_sec=config.phone_absence_reset_sec,
            verbose_logging=config.verbose_logging,
        )
        print(f"Optional object detector: {supporting_monitor.status_message}")

        camera = cv2.VideoCapture(config.camera_index)
        if not camera.isOpened():
            raise RuntimeError("Could not access webcam.")

        state = HeadPoseState()
        gaze_monitor = EyeGazeMonitor(EyeGazeConfig())
        evidence_capture = AnomalyEvidenceCapture(output_dir=config.evidence_dir)
        dist_coeffs = np.zeros((4, 1), dtype=np.float64)
        last_timestamp_ms = -1

        cv2.namedWindow(config.window_name, cv2.WINDOW_NORMAL)
        cv2.setWindowProperty(config.window_name, cv2.WND_PROP_FULLSCREEN, cv2.WINDOW_FULLSCREEN)
        fullscreen_active = True

        while True:
            ret, frame = camera.read()
            if not ret or frame is None:
                print("Could not read webcam frame.")
                break

            height, width = frame.shape[:2]
            camera_matrix = build_camera_matrix(width, height)

            rgb_frame = cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)
            mp_image = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb_frame)

            timestamp_ms = time.monotonic_ns() // 1_000_000
            if timestamp_ms <= last_timestamp_ms:
                timestamp_ms = last_timestamp_ms + 1
            last_timestamp_ms = timestamp_ms

            result = detector.detect_for_video(mp_image, timestamp_ms)
            now = time.monotonic()

            if state.multiple_faces_monitor is None:
                state.multiple_faces_monitor = MultipleFacesMonitor()

            tracking_status = "No Face Detected"
            warning: Optional[str] = None
            measurement: Optional[PoseMeasurement] = None
            deviations: Optional[Tuple[float, float, float]] = None
            gaze_measurement: Optional[EyeGazeMeasurement] = None

            faces = result.face_landmarks if result.face_landmarks else []
            num_detected = len(faces)
            capture_fn = lambda ev_type: evidence_capture.capture(frame, ev_type)
            annotated_phone_fn = (
                (
                    lambda phones: evidence_capture.capture_annotated(
                        frame,
                        [(p.bbox, p.label, p.score) for p in phones],
                        event_type="PHONE_DETECTED",
                    )
                )
                if config.save_annotated_phone_evidence
                else None
            )
            supporting_evidence = supporting_monitor.update(
                rgb_frame,
                timestamp_ms=timestamp_ms,
                face_count=num_detected,
                screenshot_capture_fn=capture_fn,
                annotated_capture_fn=annotated_phone_fn,
            )
            if supporting_evidence.get("phone_event") is not None:
                phone_ev = supporting_evidence["phone_event"]
                evidence_capture.record_metadata(phone_ev)
                print(f"[ANOMALY EVENT] {phone_ev}")

            if num_detected == 0:
                state.multiple_faces_monitor.update(0)
                gaze_monitor.handle_tracking_interruption(now, "No face detected")
                if state.persistence_tracker is not None:
                    state.persistence_tracker.handle_tracking_loss(
                        now, grace_sec=config.tracking_loss_reset_sec, reason="No face detected"
                    )
                    state.status = state.persistence_tracker.status
                    state.transition_reason = state.persistence_tracker.transition_reason
                tracking_status = "Suspended (No Face)"
                warning = "Face not visible"
            elif num_detected > 1:
                # Suspend head-pose & eye-gaze monitoring; prioritize multiple-face anomaly
                draw_face_boxes(frame, faces, width, height)
                if state.status != "UNCERTAIN":
                    reset_tracking_state(state)
                gaze_monitor.reset_pending(reason=f"Multiple faces detected ({num_detected})")

                mf_event = state.multiple_faces_monitor.update(
                    num_detected, screenshot_capture_fn=capture_fn
                )
                if mf_event is not None:
                    state.last_multiple_faces_event = mf_event
                    print(f"[ANOMALY EVENT] {mf_event.to_dict()}")

                tracking_status = "Suspended (Multiple Faces)"
                warning = f"MULTIPLE FACES DETECTED: {num_detected}"
            else:
                state.multiple_faces_monitor.update(1)
                draw_face_boxes(frame, faces, width, height)

                # Feature 1: Head-Pose Estimation (Active)
                measurement, pnp_warning = estimate_head_pose(
                    faces[0],
                    width,
                    height,
                    camera_matrix,
                    dist_coeffs,
                    config,
                    prev_rvec=state.prev_rvec,
                    prev_tvec=state.prev_tvec,
                )
                tracking_reliable = measurement is not None
                if measurement is None:
                    tracking_status = "Invalid Pose"
                    warning = pnp_warning
                    if state.persistence_tracker is not None:
                        state.persistence_tracker.handle_tracking_loss(
                            now, grace_sec=config.tracking_loss_reset_sec, reason=pnp_warning or "Invalid pose"
                        )
                        state.status = state.persistence_tracker.status
                        state.transition_reason = state.persistence_tracker.transition_reason
                else:
                    tracking_status = "Tracking OK"
                    state.prev_rvec = measurement.rotation_vector
                    state.prev_tvec = measurement.translation_vector
                    state.prev_nose_xy = (
                        float(measurement.face_2d_points[0][0]),
                        float(measurement.face_2d_points[0][1]),
                    )
                    state.last_valid_time = now

                    if not state.calibrated:
                        warning = process_calibration_frame(state, measurement, config)
                    elif not gaze_monitor.state.calibrated:
                        # Compute live smoothed head deviations for 5-point screen calibration,
                        # without emitting anomaly events during calibration.
                        state.smoothed_pitch = circular_ema_deg(
                            measurement.pitch, state.smoothed_pitch, config.ema_alpha
                        )
                        state.smoothed_yaw = circular_ema_deg(
                            measurement.yaw, state.smoothed_yaw, config.ema_alpha
                        )
                        state.smoothed_roll = circular_ema_deg(
                            measurement.roll, state.smoothed_roll, config.ema_alpha
                        )
                        deviations = (
                            circular_diff_deg(state.smoothed_pitch, state.neutral_pitch),
                            circular_diff_deg(state.smoothed_yaw, state.neutral_yaw),
                            circular_diff_deg(state.smoothed_roll, state.neutral_roll),
                        )
                    else:
                        # Feature 1: Independent Head-Pose Monitoring
                        # (Centre & Down allowed; Up, Left, Right, Top-Left, Top-Right monitored)
                        p_dev, y_dev, r_dev, ema_warn = update_pose_and_direction(
                            state,
                            measurement,
                            now,
                            config,
                            eye_gaze_direction=gaze_monitor.state.direction,
                            eye_gaze_u=gaze_monitor.state.smoothed_u,
                            eye_gaze_v=gaze_monitor.state.smoothed_v,
                            screenshot_capture_fn=capture_fn,
                        )
                        deviations = (p_dev, y_dev, r_dev)
                        if ema_warn:
                            warning = ema_warn

                # Feature 3: Independent Eye-Gaze Monitoring
                # (Centre & Down allowed; Up, Left, Right, Top-Left, Top-Right monitored)
                h_pitch_dev = deviations[0] if deviations is not None else 0.0
                h_yaw_dev = deviations[1] if deviations is not None else 0.0
                h_roll_dev = deviations[2] if deviations is not None else 0.0
                gaze_measurement, gaze_event, gaze_warn = gaze_monitor.update(
                    faces[0],
                    width,
                    height,
                    now_monotonic=now,
                    head_pose_calibrated=state.calibrated,
                    head_yaw_dev=h_yaw_dev,
                    head_pitch_dev=h_pitch_dev,
                    head_roll_dev=h_roll_dev,
                    tracking_reliable=tracking_reliable,
                    supporting_evidence=supporting_evidence,
                    screenshot_capture_fn=capture_fn,
                )
                if gaze_event is not None:
                    print(f"[ANOMALY EVENT] {gaze_event.to_dict()}")
                if gaze_warn and warning is None:
                    warning = gaze_warn

            if num_detected == 0 and state.last_valid_time is not None:
                if now - state.last_valid_time >= config.tracking_loss_reset_sec:
                    reset_tracking_state(state)

            if not (state.calibrated and gaze_monitor.state.calibrated):
                display_frame = render_calibration_screen(
                    frame, state, config, gaze_monitor, warning
                )
            else:
                draw_overlay(
                    frame,
                    state,
                    config,
                    num_detected,
                    tracking_status,
                    warning,
                    measurement,
                    deviations,
                    gaze_monitor,
                    gaze_measurement,
                    supporting_evidence,
                    camera_matrix,
                    dist_coeffs,
                )
                if fullscreen_active:
                    cv2.setWindowProperty(config.window_name, cv2.WND_PROP_FULLSCREEN, cv2.WINDOW_NORMAL)
                    fullscreen_active = False
                display_frame = frame

            cv2.imshow(config.window_name, display_frame)
            key = cv2.waitKey(10) & 0xFF
            if key in (ord("q"), ord("Q")):
                print("Exiting...")
                break
            if key in (ord("t"), ord("T")) and state.calibrated and not gaze_monitor.state.calibrated:
                print(f"Retrying calibration target: {gaze_monitor.current_calibration_target()[0]}")
                gaze_monitor.retry_current_target()
            if key in (ord("r"), ord("R")):
                print("Restarting calibration...")
                state = HeadPoseState()
                gaze_monitor.restart_calibration()
                cv2.setWindowProperty(config.window_name, cv2.WND_PROP_FULLSCREEN, cv2.WINDOW_FULLSCREEN)
                fullscreen_active = True

    finally:
        if camera is not None:
            camera.release()
        cv2.destroyAllWindows()
        if supporting_monitor is not None:
            supporting_monitor.close()
        if detector is not None:
            detector.close()


if __name__ == "__main__":
    main()
