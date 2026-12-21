"""Direction-based eye-gaze monitoring module using MediaPipe Face Landmarker iris landmarks.

Implements the same examination direction policy as head-pose monitoring:
  - ALLOWED:   Centre (screen reading), Down (rough work / calculations / keyboard)
  - MONITORED: Up, Left, Right, Top-Left, Top-Right

Uses 5-point full-display calibration (Centre, Top-Left, Top-Right, Bottom-Left,
Bottom-Right) with validated Ridge regression mapping both-eye normalized iris
coordinates and calibrated head-pose deviations to display coordinates (u, v):
  - u < u_min  -> Left  (left side of the laptop display)
  - u > u_max  -> Right (right side of the laptop display)
  - v < v_min  -> Up    (above the top of the laptop display)
  - v > v_max  -> Down  (below the bottom of the laptop display -> ALLOWED)
"""

from dataclasses import asdict, dataclass, field
import time
from typing import Callable, Dict, FrozenSet, List, Optional, Sequence, Tuple

import numpy as np


# (name, target_u, target_v) in normalized display coordinates [0, 1]^2
CALIBRATION_TARGETS: Tuple[Tuple[str, float, float], ...] = (
    ("Screen Centre", 0.50, 0.50),
    ("Top-Left", 0.05, 0.05),
    ("Top-Right", 0.95, 0.05),
    ("Bottom-Left", 0.05, 0.95),
    ("Bottom-Right", 0.95, 0.95),
)

ALLOWED_GAZE_DIRECTIONS: FrozenSet[str] = frozenset({"Centre", "Down"})


@dataclass(frozen=True)
class EyeGazeConfig:
    """Configurable parameters for screen-gaze calibration and direction monitoring."""

    # 5-point full-screen calibration (gaze-validated — NEVER advances on timer alone)
    frames_per_point: int = 20
    min_inliers_per_point: int = 12
    capture_ack_duration_sec: float = 0.7  # Brief "Target captured" display AFTER valid capture
    target_timeout_sec: float = 15.0       # Pause & offer retry (T) if target cannot be captured
    calibration_max_motion_delta: float = 0.08
    max_calib_head_angle_deg: float = 30.0  # Allow natural head movement; reject extreme turns
    max_centre_head_angle_deg: float = 18.0
    max_point_std_x: float = 0.06
    max_point_std_y: float = 0.14
    min_eye_width_px: float = 12.0
    valid_norm_x_min: float = 0.10
    valid_norm_x_max: float = 0.90
    valid_norm_y_min: float = -1.50
    valid_norm_y_max: float = 1.50
    max_inter_eye_diff_x: float = 0.25
    target_direction_min_h_score: float = 0.60
    target_direction_min_v_score: float = 0.45
    min_iris_span_x: float = 0.04
    min_iris_span_y: float = 0.06
    max_calibration_rmse_u: float = 0.22
    max_calibration_rmse_v: float = 0.25
    min_calibration_r2_u: float = 0.40
    min_calibration_r2_v: float = 0.30
    ridge_lambda: float = 0.25

    # Natural screen-reading margins around calibrated [0, 1]^2 display coordinates
    min_margin_u: float = 0.14
    min_margin_v: float = 0.16

    # Hysteresis margins when returning inside permitted range
    hysteresis_margin_u: float = 0.05
    hysteresis_margin_v: float = 0.07

    # Blink & tracking reliability thresholds
    blink_ear_threshold: float = 0.15
    max_blink_duration_sec: float = 0.45
    downward_head_pitch_deg: float = 12.0  # Head angled down for rough work -> ALWAYS ALLOWED
    max_reliable_roll_deg: float = 38.0
    max_reliable_gaze_yaw_deg: float = 38.0  # Beyond ~38 deg yaw, nose occludes far eye
    plausible_u_min: float = -1.2
    plausible_u_max: float = 2.2
    plausible_v_min: float = -1.5
    plausible_v_max: float = 2.5
    tracking_grace_sec: float = 0.35

    # EMA smoothing on predicted screen coordinates (u, v)
    ema_alpha: float = 0.35

    # Time-based persistence & anti-duplicate rearm window (seconds)
    gaze_hold_time_sec: float = 1.5
    rearm_allowed_sec: float = 0.45

    # Live debug overlay
    show_debug_overlay: bool = True


@dataclass(frozen=True)
class CalibrationQuality:
    """Quality metrics verifying that 5-point calibration represents the actual display."""

    valid: bool
    reason: str
    total_inliers: int
    total_collected: int
    residual_rmse_u: float
    residual_rmse_v: float
    r2_u: float
    r2_v: float
    iris_span_x: float
    iris_span_y: float
    head_yaw_span_deg: float
    head_pitch_span_deg: float


@dataclass(frozen=True)
class EyeGazeAnomalyEvent:
    """Structured anomaly event emitted when a monitored gaze direction persists."""

    event_type: str
    gaze_direction: str
    start_timestamp: float
    confirmation_timestamp: float
    confirmed_at_epoch: float
    duration_sec: float
    gaze_x_deviation: float
    gaze_y_deviation: float
    screen_u: float = 0.5
    screen_v: float = 0.5
    head_yaw_deviation: float = 0.0
    head_pitch_deviation: float = 0.0
    head_roll_deviation: float = 0.0
    supporting_evidence: Optional[Dict[str, object]] = None
    screenshot_path: Optional[str] = None

    def to_dict(self) -> Dict[str, object]:
        """Serialize event to a JSON-compatible dictionary."""
        return asdict(self)


@dataclass
class EyeGazeMeasurement:
    """Single-frame eye-gaze ratios (both eyes) and blink indicator."""

    left_norm_xy: Tuple[float, float]
    right_norm_xy: Tuple[float, float]
    gaze_x: float
    gaze_y: float
    ear: float
    is_blinking: bool
    left_iris_px: Tuple[int, int]
    right_iris_px: Tuple[int, int]


@dataclass
class ScreenGazeModel:
    """Calibrated Ridge regression mapping [1, gaze_x, gaze_y, yaw_dev, pitch_dev] -> (u, v)."""

    feature_mean: np.ndarray
    feature_std: np.ndarray
    weights_u: np.ndarray
    weights_v: np.ndarray
    u_min: float
    u_max: float
    v_min: float
    v_max: float
    quality: CalibrationQuality


@dataclass
class EyeGazeState:
    """Single authoritative eye-gaze state shared by HUD, debug overlay, and events."""

    calibrated: bool = False
    calib_point_idx: int = 0
    calib_target_start_time: Optional[float] = None
    calib_ack_until: Optional[float] = None
    calib_timed_out: bool = False
    calib_centre_ref: Optional[Tuple[float, float, float, float]] = None  # (gx, gy, yaw, pitch)
    calib_feedback: str = "Keep looking at the dot"
    calib_point_features: List[Tuple[float, float, float, float]] = field(default_factory=list)
    calib_all_features: List[Tuple[float, float, float, float]] = field(default_factory=list)
    calib_all_targets: List[Tuple[float, float]] = field(default_factory=list)
    calib_ear_samples: List[float] = field(default_factory=list)
    calib_total_collected: int = 0
    last_calib_xy: Optional[Tuple[float, float]] = None
    last_calib_warning: Optional[str] = None

    neutral_aspect_ratio: float = 0.28
    screen_model: Optional[ScreenGazeModel] = None

    smoothed_u: Optional[float] = None
    smoothed_v: Optional[float] = None
    blink_start_time: Optional[float] = None

    horiz_state: str = "Centre"
    vert_state: str = "Centre"

    # Authoritative classification state
    status: str = "UNCERTAIN"  # NORMAL | PENDING | CONFIRMED | UNCERTAIN
    direction: str = "Uncertain"  # Centre | Down | Up | Left | Right | Top-Left | Top-Right | Uncertain
    transition_reason: str = "Awaiting head-pose calibration"

    candidate_start_time: Optional[float] = None
    active_event_emitted: bool = False
    _last_confirmed_direction: Optional[str] = None
    _allowed_since_time: Optional[float] = None
    _tracking_lost_since: Optional[float] = None
    last_event: Optional[EyeGazeAnomalyEvent] = None
    event_history: List[EyeGazeAnomalyEvent] = field(default_factory=list)


# MediaPipe 478-landmark indices
# Subject's right eye (viewer's left in unflipped webcam frame)
RIGHT_EYE_OUTER = 33
RIGHT_EYE_INNER = 133
RIGHT_EYE_TOP = 159
RIGHT_EYE_BOTTOM = 145
RIGHT_IRIS_CENTER = 468

# Subject's left eye (viewer's right in unflipped webcam frame)
LEFT_EYE_INNER = 362
LEFT_EYE_OUTER = 263
LEFT_EYE_TOP = 386
LEFT_EYE_BOTTOM = 374
LEFT_IRIS_CENTER = 473


def _compute_eye_normalized_iris(
    left_corner: np.ndarray,
    right_corner: np.ndarray,
    top_lid: np.ndarray,
    bottom_lid: np.ndarray,
    iris_center: np.ndarray,
    ref_aspect_ratio: float,
) -> Optional[Tuple[float, float, float]]:
    """Project iris center onto roll-invariant eye-corner basis (u, v)."""
    eye_vec = right_corner - left_corner
    eye_width = float(np.linalg.norm(eye_vec))
    if eye_width < 1e-4:
        return None

    u = eye_vec / eye_width
    v = np.array([-u[1], u[0]], dtype=np.float64)

    eye_center = 0.5 * (left_corner + right_corner)
    ear = float(np.linalg.norm(bottom_lid - top_lid) / eye_width)
    ref_height = max(ref_aspect_ratio * eye_width, 1e-4)

    norm_x = float(np.dot(iris_center - left_corner, u) / eye_width)
    norm_y = float(np.dot(iris_center - eye_center, v) / ref_height)

    if not (np.isfinite(norm_x) and np.isfinite(norm_y) and np.isfinite(ear)):
        return None
    return norm_x, norm_y, ear


def estimate_gaze_from_landmarks(
    face_landmarks: Sequence,
    width: int,
    height: int,
    config: EyeGazeConfig,
    ref_aspect_ratio: float = 0.28,
) -> Tuple[Optional[EyeGazeMeasurement], Optional[str]]:
    """Compute normalized iris coordinates for both eyes and EAR from landmarks."""
    if len(face_landmarks) <= LEFT_IRIS_CENTER:
        return None, "Face/eyes not detected"

    needed = (
        RIGHT_EYE_OUTER,
        RIGHT_EYE_INNER,
        RIGHT_EYE_TOP,
        RIGHT_EYE_BOTTOM,
        RIGHT_IRIS_CENTER,
        LEFT_EYE_INNER,
        LEFT_EYE_OUTER,
        LEFT_EYE_TOP,
        LEFT_EYE_BOTTOM,
        LEFT_IRIS_CENTER,
    )
    for idx in needed:
        lm = face_landmarks[idx]
        if not (np.isfinite(lm.x) and np.isfinite(lm.y)):
            return None, "Face/eyes not detected"
        if not (0.0 <= lm.x <= 1.0 and 0.0 <= lm.y <= 1.0):
            return None, "Face/eyes not detected"

    def pt(idx: int) -> np.ndarray:
        lm = face_landmarks[idx]
        return np.array([lm.x * width, lm.y * height], dtype=np.float64)

    r_outer, r_inner = pt(RIGHT_EYE_OUTER), pt(RIGHT_EYE_INNER)
    l_inner, l_outer = pt(LEFT_EYE_INNER), pt(LEFT_EYE_OUTER)
    if (
        float(np.linalg.norm(r_inner - r_outer)) < config.min_eye_width_px
        or float(np.linalg.norm(l_outer - l_inner)) < config.min_eye_width_px
    ):
        return None, "Face/eyes not detected"

    r_res = _compute_eye_normalized_iris(
        r_outer,
        r_inner,
        pt(RIGHT_EYE_TOP),
        pt(RIGHT_EYE_BOTTOM),
        pt(RIGHT_IRIS_CENTER),
        ref_aspect_ratio,
    )
    l_res = _compute_eye_normalized_iris(
        l_inner,
        l_outer,
        pt(LEFT_EYE_TOP),
        pt(LEFT_EYE_BOTTOM),
        pt(LEFT_IRIS_CENTER),
        ref_aspect_ratio,
    )

    if r_res is None or l_res is None:
        return None, "Face/eyes not detected"

    rx, ry, r_ear = r_res
    lx, ly, l_ear = l_res

    # Validate normalized iris coordinates are finite and anatomically plausible
    if not (
        config.valid_norm_x_min <= rx <= config.valid_norm_x_max
        and config.valid_norm_x_min <= lx <= config.valid_norm_x_max
        and config.valid_norm_y_min <= ry <= config.valid_norm_y_max
        and config.valid_norm_y_min <= ly <= config.valid_norm_y_max
    ):
        return None, "Invalid iris measurement"

    gaze_x = 0.5 * (rx + lx)
    gaze_y = 0.5 * (ry + ly)
    ear = 0.5 * (r_ear + l_ear)
    is_blinking = ear < config.blink_ear_threshold

    right_iris_px = (
        int(face_landmarks[RIGHT_IRIS_CENTER].x * width),
        int(face_landmarks[RIGHT_IRIS_CENTER].y * height),
    )
    left_iris_px = (
        int(face_landmarks[LEFT_IRIS_CENTER].x * width),
        int(face_landmarks[LEFT_IRIS_CENTER].y * height),
    )

    return (
        EyeGazeMeasurement(
            left_norm_xy=(lx, ly),
            right_norm_xy=(rx, ry),
            gaze_x=float(gaze_x),
            gaze_y=float(gaze_y),
            ear=float(ear),
            is_blinking=is_blinking,
            left_iris_px=left_iris_px,
            right_iris_px=right_iris_px,
        ),
        None,
    )


def _reject_point_outliers(
    samples: Sequence[Tuple[float, float, float, float]],
) -> List[Tuple[float, float, float, float]]:
    """Reject MAD-based iris outliers from one calibration target's samples."""
    if len(samples) <= 4:
        return list(samples)
    arr = np.array(samples, dtype=np.float64)
    inliers = np.ones(len(samples), dtype=bool)
    for col, min_cutoff in ((0, 0.05), (1, 0.08)):
        med = float(np.median(arr[:, col]))
        devs = np.abs(arr[:, col] - med)
        mad = float(np.median(devs))
        cutoff = max(3.0 * 1.4826 * mad, min_cutoff)
        inliers &= devs <= cutoff
    return [s for s, keep in zip(samples, inliers) if keep]


def _compute_r2(y_true: np.ndarray, y_pred: np.ndarray) -> float:
    ss_res = float(np.sum((y_true - y_pred) ** 2))
    ss_tot = float(np.sum((y_true - np.mean(y_true)) ** 2))
    if ss_tot < 1e-9:
        return 0.0
    return 1.0 - ss_res / ss_tot


def _fit_screen_gaze_model(
    features: Sequence[Tuple[float, float, float, float]],
    targets: Sequence[Tuple[float, float]],
    total_collected: int,
    config: EyeGazeConfig,
    scale_y: float,
) -> ScreenGazeModel:
    """Fit Ridge regression mapping [1, gaze_x, gaze_y, yaw_dev, pitch_dev] -> (u, v)
    and compute calibration quality metrics.
    """
    X_raw = np.array(features, dtype=np.float64)
    X_raw[:, 1] *= scale_y
    Y = np.array(targets, dtype=np.float64)

    feat_mean = np.mean(X_raw, axis=0)
    feat_std = np.std(X_raw, axis=0)
    min_scales = np.array([0.025, 0.04, 10.0, 10.0], dtype=np.float64)
    feat_std = np.maximum(feat_std, min_scales)

    X_norm = (X_raw - feat_mean) / feat_std
    X_design = np.hstack([np.ones((X_norm.shape[0], 1), dtype=np.float64), X_norm])

    reg = np.eye(X_design.shape[1], dtype=np.float64) * config.ridge_lambda
    reg[0, 0] = 0.0

    pinv = np.linalg.solve(X_design.T @ X_design + reg, X_design.T)
    w_u = pinv @ Y[:, 0]
    w_v = pinv @ Y[:, 1]

    pred_u = X_design @ w_u
    pred_v = X_design @ w_v
    rmse_u = float(np.sqrt(np.mean((pred_u - Y[:, 0]) ** 2)))
    rmse_v = float(np.sqrt(np.mean((pred_v - Y[:, 1]) ** 2)))
    r2_u = _compute_r2(Y[:, 0], pred_u)
    r2_v = _compute_r2(Y[:, 1], pred_v)

    iris_span_x = float(np.ptp(X_raw[:, 0]))
    iris_span_y = float(np.ptp(X_raw[:, 1]))
    head_yaw_span = float(np.ptp(X_raw[:, 2]))
    head_pitch_span = float(np.ptp(X_raw[:, 3]))

    # Validate directional ordering: mean predicted u(left) < u(right), v(top) < v(bottom)
    left_mask = Y[:, 0] < 0.25
    right_mask = Y[:, 0] > 0.75
    top_mask = Y[:, 1] < 0.25
    bottom_mask = Y[:, 1] > 0.75
    horiz_ordered = (
        np.any(left_mask)
        and np.any(right_mask)
        and float(np.mean(pred_u[left_mask])) < float(np.mean(pred_u[right_mask])) - 0.35
    )
    vert_ordered = (
        np.any(top_mask)
        and np.any(bottom_mask)
        and float(np.mean(pred_v[top_mask])) < float(np.mean(pred_v[bottom_mask])) - 0.35
    )

    reasons: List[str] = []
    if iris_span_x < config.min_iris_span_x:
        reasons.append(f"low horizontal iris span ({iris_span_x:.3f}<{config.min_iris_span_x:.3f})")
    if iris_span_y < config.min_iris_span_y:
        reasons.append(f"low vertical iris span ({iris_span_y:.3f}<{config.min_iris_span_y:.3f})")
    if rmse_u > config.max_calibration_rmse_u:
        reasons.append(f"high horizontal RMSE ({rmse_u:.3f}>{config.max_calibration_rmse_u:.3f})")
    if rmse_v > config.max_calibration_rmse_v:
        reasons.append(f"high vertical RMSE ({rmse_v:.3f}>{config.max_calibration_rmse_v:.3f})")
    if r2_u < config.min_calibration_r2_u:
        reasons.append(f"low horizontal R2 ({r2_u:.2f}<{config.min_calibration_r2_u:.2f})")
    if r2_v < config.min_calibration_r2_v:
        reasons.append(f"low vertical R2 ({r2_v:.2f}<{config.min_calibration_r2_v:.2f})")
    if not horiz_ordered:
        reasons.append("left/right targets not separated")
    if not vert_ordered:
        reasons.append("top/bottom targets not separated")

    quality = CalibrationQuality(
        valid=len(reasons) == 0,
        reason="OK" if not reasons else "; ".join(reasons),
        total_inliers=len(features),
        total_collected=total_collected,
        residual_rmse_u=rmse_u,
        residual_rmse_v=rmse_v,
        r2_u=r2_u,
        r2_v=r2_v,
        iris_span_x=iris_span_x,
        iris_span_y=iris_span_y,
        head_yaw_span_deg=head_yaw_span,
        head_pitch_span_deg=head_pitch_span,
    )

    margin_u = max(config.min_margin_u, 2.0 * rmse_u)
    margin_v = max(config.min_margin_v, 2.0 * rmse_v)

    return ScreenGazeModel(
        feature_mean=feat_mean,
        feature_std=feat_std,
        weights_u=w_u,
        weights_v=w_v,
        u_min=0.0 - margin_u,
        u_max=1.0 + margin_u,
        v_min=0.0 - margin_v,
        v_max=1.0 + margin_v,
        quality=quality,
    )


def _predict_screen_uv(
    model: ScreenGazeModel,
    gaze_x: float,
    gaze_y: float,
    head_yaw: float,
    head_pitch: float,
) -> Tuple[float, float]:
    feat = np.array([gaze_x, gaze_y, head_yaw, head_pitch], dtype=np.float64)
    feat_norm = (feat - model.feature_mean) / model.feature_std
    x_design = np.concatenate(([1.0], feat_norm))
    return float(x_design @ model.weights_u), float(x_design @ model.weights_v)


def _classify_axis(
    val: float,
    min_bound: float,
    max_bound: float,
    current_state: str,
    neg_label: str,
    pos_label: str,
    hysteresis_margin: float,
) -> str:
    """Classify one display axis against [min_bound, max_bound] with hysteresis."""
    if current_state == pos_label:
        return pos_label if val > (max_bound - hysteresis_margin) else "Centre"
    if current_state == neg_label:
        return neg_label if val < (min_bound + hysteresis_margin) else "Centre"
    if val > max_bound:
        return pos_label
    if val < min_bound:
        return neg_label
    return "Centre"


def combine_gaze_direction(horiz: str, vert: str) -> str:
    """Map horizontal and vertical states onto the shared direction taxonomy.

    ALLOWED:   Centre, Down
    MONITORED: Up, Left, Right, Top-Left, Top-Right
    """
    if vert == "Down":
        return "Down"
    if vert == "Up":
        if horiz == "Left":
            return "Top-Left"
        if horiz == "Right":
            return "Top-Right"
        return "Up"
    if horiz in ("Left", "Right"):
        return horiz
    return "Centre"


def _direction_tokens(direction: str) -> FrozenSet[str]:
    if direction == "Top-Left":
        return frozenset({"Up", "Left"})
    if direction == "Top-Right":
        return frozenset({"Up", "Right"})
    return frozenset({direction})


class EyeGazeMonitor:
    """Direction-based eye-gaze monitor with validated 5-point calibration and persistence."""

    def __init__(
        self,
        config: Optional[EyeGazeConfig] = None,
        on_event: Optional[Callable[[EyeGazeAnomalyEvent], None]] = None,
    ) -> None:
        self.config = config or EyeGazeConfig()
        self.on_event = on_event
        self.state = EyeGazeState()

    def current_calibration_target(self) -> Tuple[str, float, float]:
        """Return (name, target_u, target_v) for the active calibration target."""
        idx = min(self.state.calib_point_idx, len(CALIBRATION_TARGETS) - 1)
        return CALIBRATION_TARGETS[idx]

    def restart_calibration(self, warning: Optional[str] = None) -> None:
        """Reset calibration so the student can recalibrate cleanly."""
        self.state = EyeGazeState(
            last_calib_warning=warning,
            calib_feedback=warning or "Keep looking at the dot",
        )

    def retry_current_target(self) -> None:
        """Retry only the active calibration target after a timeout or poor capture."""
        self.state.calib_point_features.clear()
        self.state.last_calib_xy = None
        self.state.calib_target_start_time = None
        self.state.calib_ack_until = None
        self.state.calib_timed_out = False
        self.state.last_calib_warning = None
        self.state.calib_feedback = "Keep looking at the dot"
        self.state.transition_reason = f"Retrying {self.current_calibration_target()[0]}"

    def reset_pending(self, reason: str = "Face/eyes not detected") -> None:
        """Clear smoothing and active warning state when tracking is unavailable."""
        if self.state.candidate_start_time is not None and self.state.status != "UNCERTAIN":
            print(f"[GAZE TIMER RESET] {reason}")
        self.state.smoothed_u = None
        self.state.smoothed_v = None
        self.state.blink_start_time = None
        self.state.horiz_state = "Centre"
        self.state.vert_state = "Centre"
        self.state.status = "UNCERTAIN"
        self.state.direction = "Uncertain"
        self.state.candidate_start_time = None
        self.state.active_event_emitted = False
        self.state._last_confirmed_direction = None
        self.state._allowed_since_time = None
        self.state.transition_reason = reason
        if not self.state.calibrated:
            # Pause sample collection without silently accepting or advancing the target
            self.state.last_calib_xy = None
            self.state.calib_feedback = "Face/eyes not detected"

    def handle_tracking_interruption(self, now: Optional[float] = None, reason: str = "Face/eyes not detected") -> None:
        """Tolerate brief tracking dropouts without advancing timers; reset after grace."""
        ts = time.monotonic() if now is None else float(now)
        if not self.state.calibrated:
            self.reset_pending(reason=reason)
            return

        if self.state._tracking_lost_since is None:
            self.state._tracking_lost_since = ts

        if (ts - self.state._tracking_lost_since) < self.config.tracking_grace_sec:
            if self.state.candidate_start_time is not None:
                self.state.transition_reason = f"Tracking paused ({reason})"
            return

        if self.state.status != "UNCERTAIN":
            self.reset_pending(reason=reason)

    def _set_allowed(self, direction: str, reason: str, now: float) -> None:
        """Immediately transition HUD to NORMAL while guarding against flicker duplicates."""
        if self.state._allowed_since_time is None:
            self.state._allowed_since_time = now
        if self.state.candidate_start_time is not None:
            print(f"[GAZE TIMER RESET] Returned to allowed direction ({direction})")

        self.state.status = "NORMAL"
        self.state.direction = direction
        self.state.candidate_start_time = None
        self.state.active_event_emitted = False
        self.state._tracking_lost_since = None
        self.state.transition_reason = reason

        if (now - self.state._allowed_since_time) >= self.config.rearm_allowed_sec:
            self.state._last_confirmed_direction = None

    def _is_gaze_toward_target(
        self,
        measurement: EyeGazeMeasurement,
        head_yaw_dev: float,
        head_pitch_dev: float,
        target_u: float,
        target_v: float,
    ) -> bool:
        """Verify the student is genuinely looking toward the active calibration target.

        Allows eyes-only movement, head-only movement, or combined natural movement
        relative to the captured Screen Centre anchor (unflipped webcam signs).
        """
        if self.state.calib_point_idx == 0 or self.state.calib_centre_ref is None:
            return (
                abs(head_yaw_dev) <= self.config.max_centre_head_angle_deg
                and abs(head_pitch_dev) <= self.config.max_centre_head_angle_deg
            )

        c_gx, c_gy, c_yaw, c_pitch = self.state.calib_centre_ref
        delta_gx = measurement.gaze_x - c_gx
        delta_gy = measurement.gaze_y - c_gy
        delta_yaw = head_yaw_dev - c_yaw
        delta_pitch = head_pitch_dev - c_pitch

        # Unflipped webcam physics:
        #   - Target LEFT  (target_u < 0.5): gaze_x increases (+) and/or yaw decreases (-)
        #   - Target RIGHT (target_u > 0.5): gaze_x decreases (-) and/or yaw increases (+)
        #   - Target UP    (target_v < 0.5): gaze_y decreases (-) and/or pitch decreases (-)
        #   - Target DOWN  (target_v > 0.5): gaze_y increases (+) and/or pitch increases (+)
        gx_ref, yaw_ref = 0.03, 4.0
        gy_ref, pitch_ref = 0.05, 4.0

        h_ok = True
        if target_u < 0.4:
            h_score = (delta_gx / gx_ref) + (-delta_yaw / yaw_ref)
            h_ok = h_score >= self.config.target_direction_min_h_score
        elif target_u > 0.6:
            h_score = (-delta_gx / gx_ref) + (delta_yaw / yaw_ref)
            h_ok = h_score >= self.config.target_direction_min_h_score

        v_ok = True
        if target_v < 0.4:
            v_score = (-delta_gy / gy_ref) + (-delta_pitch / pitch_ref)
            v_ok = v_score >= self.config.target_direction_min_v_score
        elif target_v > 0.6:
            v_score = (delta_gy / gy_ref) + (delta_pitch / pitch_ref)
            v_ok = v_score >= self.config.target_direction_min_v_score

        return h_ok and v_ok

    def _process_calibration(
        self,
        measurement: EyeGazeMeasurement,
        head_yaw_dev: float,
        head_pitch_dev: float,
        now: float,
    ) -> Optional[str]:
        self.state.status = "UNCERTAIN"
        self.state.direction = "Uncertain"

        # Brief visual acknowledgement AFTER a target has genuinely been captured
        if self.state.calib_ack_until is not None:
            if now < self.state.calib_ack_until:
                self.state.calib_feedback = "Target captured"
                self.state.transition_reason = "Target captured"
                return None
            self.state.calib_ack_until = None
            self.state.calib_target_start_time = now
            self.state.calib_feedback = "Keep looking at the dot"

        target_name, target_u, target_v = self.current_calibration_target()

        if self.state.calib_timed_out:
            msg = f"{target_name} timed out - press T to retry target or R to restart"
            self.state.calib_feedback = "Keep looking at the dot"
            self.state.transition_reason = msg
            return msg

        if self.state.calib_target_start_time is None:
            self.state.calib_target_start_time = now

        # Per-target timeout: NEVER auto-advance; pause and let user retry
        if (now - self.state.calib_target_start_time) >= self.config.target_timeout_sec:
            self.state.calib_timed_out = True
            self.state.last_calib_xy = None
            msg = f"{target_name} timed out - press T to retry target or R to restart"
            print(f"[CALIBRATION TIMEOUT] {msg}")
            self.state.calib_feedback = "Keep looking at the dot"
            self.state.transition_reason = msg
            return msg

        # Reject blinking / closed eyes — pause collection without advancing
        if measurement.is_blinking:
            self.state.last_calib_xy = None
            self.state.calib_feedback = "Face/eyes not detected"
            self.state.transition_reason = f"{target_name}: blink paused"
            return None

        # Reject wildly disagreeing left/right iris coordinates
        inter_eye_dx = abs(measurement.left_norm_xy[0] - measurement.right_norm_xy[0])
        if inter_eye_dx > self.config.max_inter_eye_diff_x:
            self.state.last_calib_xy = None
            self.state.calib_feedback = "Face/eyes not detected"
            self.state.transition_reason = f"{target_name}: eyes inconsistent"
            return None

        # Allow natural head movement; reject only extreme turns (> 30 deg)
        if (
            abs(head_yaw_dev) > self.config.max_calib_head_angle_deg
            or abs(head_pitch_dev) > self.config.max_calib_head_angle_deg
        ):
            self.state.last_calib_xy = None
            self.state.calib_feedback = "Keep looking at the dot"
            self.state.transition_reason = (
                f"{target_name}: turn back toward screen (Y={head_yaw_dev:+.0f}, P={head_pitch_dev:+.0f})"
            )
            return "Keep looking at the dot"

        # Gaze-direction check: do NOT collect samples if user is looking away from target dot
        if not self._is_gaze_toward_target(
            measurement, head_yaw_dev, head_pitch_dev, target_u, target_v
        ):
            self.state.last_calib_xy = None
            self.state.calib_feedback = "Keep looking at the dot"
            self.state.transition_reason = (
                f"{target_name}: paused ({len(self.state.calib_point_features)}/{self.config.frames_per_point})"
            )
            return "Keep looking at the dot"

        # Stability check: pause sample collection while eyes are still moving
        xy = (measurement.gaze_x, measurement.gaze_y)
        if self.state.last_calib_xy is not None:
            delta = max(
                abs(xy[0] - self.state.last_calib_xy[0]),
                abs(xy[1] - self.state.last_calib_xy[1]),
            )
            if delta > self.config.calibration_max_motion_delta:
                self.state.last_calib_xy = xy
                self.state.calib_feedback = "Hold your gaze steady"
                self.state.transition_reason = (
                    f"{target_name}: waiting for steady gaze "
                    f"({len(self.state.calib_point_features)}/{self.config.frames_per_point})"
                )
                return "Hold your gaze steady"

        self.state.last_calib_xy = xy
        self.state.calib_point_features.append(
            (measurement.gaze_x, measurement.gaze_y, float(head_yaw_dev), float(head_pitch_dev))
        )
        self.state.calib_ear_samples.append(measurement.ear)
        self.state.calib_total_collected += 1

        n = len(self.state.calib_point_features)
        self.state.calib_feedback = "Hold your gaze steady"
        self.state.transition_reason = (
            f"Capturing {target_name} ({n}/{self.config.frames_per_point})"
        )

        if n >= self.config.frames_per_point:
            inliers = _reject_point_outliers(self.state.calib_point_features)
            inlier_arr = np.array(inliers, dtype=np.float64) if inliers else np.empty((0, 4))
            std_x = float(np.std(inlier_arr[:, 0])) if len(inliers) > 0 else 999.0
            std_y = float(np.std(inlier_arr[:, 1])) if len(inliers) > 0 else 999.0

            if (
                len(inliers) < self.config.min_inliers_per_point
                or std_x > self.config.max_point_std_x
                or std_y > self.config.max_point_std_y
            ):
                msg = (
                    f"Retrying {target_name}: unstable samples "
                    f"(inliers={len(inliers)}, std=({std_x:.3f},{std_y:.3f}))"
                )
                print(f"[CALIBRATION RETRY] {msg}")
                self.state.calib_point_features.clear()
                self.state.last_calib_xy = None
                self.state.calib_target_start_time = now
                self.state.last_calib_warning = msg
                self.state.calib_feedback = "Hold your gaze steady"
                self.state.transition_reason = msg
                return msg

            # Store Screen Centre anchor once genuinely captured
            if self.state.calib_point_idx == 0:
                self.state.calib_centre_ref = (
                    float(np.median(inlier_arr[:, 0])),
                    float(np.median(inlier_arr[:, 1])),
                    float(np.median(inlier_arr[:, 2])),
                    float(np.median(inlier_arr[:, 3])),
                )

            self.state.last_calib_warning = None
            for feat in inliers:
                self.state.calib_all_features.append(feat)
                self.state.calib_all_targets.append((target_u, target_v))
            self.state.calib_point_features.clear()
            self.state.last_calib_xy = None
            self.state.calib_point_idx += 1
            self.state.calib_target_start_time = now
            self.state.calib_ack_until = now + self.config.capture_ack_duration_sec
            self.state.calib_feedback = "Target captured"
            self.state.transition_reason = "Target captured"
            print(f"[CALIBRATION] Target captured: {target_name} ({len(inliers)} valid samples)")

            if self.state.calib_point_idx >= len(CALIBRATION_TARGETS):
                ear_median = max(float(np.median(self.state.calib_ear_samples)), 0.15)
                scale_y = 0.28 / ear_median
                model = _fit_screen_gaze_model(
                    self.state.calib_all_features,
                    self.state.calib_all_targets,
                    self.state.calib_total_collected,
                    self.config,
                    scale_y,
                )
                q = model.quality
                print(
                    "Gaze calibration quality: "
                    f"valid={q.valid} | inliers={q.total_inliers}/{q.total_collected} | "
                    f"RMSE=({q.residual_rmse_u:.3f}, {q.residual_rmse_v:.3f}) | "
                    f"R2=({q.r2_u:.2f}, {q.r2_v:.2f}) | "
                    f"iris_span=({q.iris_span_x:.3f}, {q.iris_span_y:.3f}) | "
                    f"head_span=({q.head_yaw_span_deg:.1f}°, {q.head_pitch_span_deg:.1f}°) | "
                    f"bounds u=[{model.u_min:.2f}, {model.u_max:.2f}], v=[{model.v_min:.2f}, {model.v_max:.2f}]"
                )
                if not q.valid:
                    msg = f"Calibration rejected ({q.reason}). Retrying screen points."
                    print(f"[CALIBRATION REJECTED] {msg}")
                    self.restart_calibration(warning=msg)
                    self.state.transition_reason = msg
                    return msg

                self.state.neutral_aspect_ratio = ear_median
                self.state.screen_model = model
                self.state.smoothed_u = 0.5
                self.state.smoothed_v = 0.5
                self.state.calibrated = True
                self.state.calib_ack_until = None
                self.state.status = "NORMAL"
                self.state.direction = "Centre"
                self.state.transition_reason = "Screen calibration complete"

        return None

    def update(
        self,
        face_landmarks: Sequence,
        width: int,
        height: int,
        now_monotonic: Optional[float] = None,
        head_pose_calibrated: bool = True,
        head_yaw_dev: float = 0.0,
        head_pitch_dev: float = 0.0,
        head_roll_dev: float = 0.0,
        tracking_reliable: bool = True,
        supporting_evidence: Optional[Dict[str, object]] = None,
        screenshot_capture_fn: Optional[Callable[[str], Optional[str]]] = None,
    ) -> Tuple[Optional[EyeGazeMeasurement], Optional[EyeGazeAnomalyEvent], Optional[str]]:
        """Process one frame for direction-based eye-gaze monitoring."""
        now = time.monotonic() if now_monotonic is None else float(now_monotonic)

        if not tracking_reliable or not np.isfinite(head_yaw_dev) or not np.isfinite(head_pitch_dev):
            self.handle_tracking_interruption(now, "Head pose unreliable")
            return None, None, "Head pose unreliable"

        if abs(head_roll_dev) > self.config.max_reliable_roll_deg:
            self.handle_tracking_interruption(now, f"Extreme head tilt ({head_roll_dev:+.1f} deg)")
            return None, None, "Extreme head tilt - gaze uncertain"

        if self.state.calibrated and abs(head_yaw_dev) > self.config.max_reliable_gaze_yaw_deg:
            self.handle_tracking_interruption(now, f"Far eye occluded (yaw={head_yaw_dev:+.1f} deg)")
            return None, None, "Large head turn - gaze uncertain"

        ref_ar = self.state.neutral_aspect_ratio if self.state.calibrated else 0.28
        measurement, err = estimate_gaze_from_landmarks(
            face_landmarks, width, height, self.config, ref_aspect_ratio=ref_ar
        )
        if measurement is None:
            self.handle_tracking_interruption(now, err or "Invalid eye landmarks")
            return None, None, err

        if not head_pose_calibrated:
            self.state.status = "UNCERTAIN"
            self.state.direction = "Uncertain"
            self.state.transition_reason = "Waiting for head-pose calibration first"
            return measurement, None, None

        if not self.state.calibrated or self.state.screen_model is None:
            warn = self._process_calibration(measurement, head_yaw_dev, head_pitch_dev, now)
            return measurement, None, warn

        # HARD POLICY GUARD: Downward head pitch (rough work / paper / keyboard) is
        # ALWAYS ALLOWED and must never be extrapolated by Ridge into Up/Left/Right.
        if head_pitch_dev >= self.config.downward_head_pitch_deg:
            self.state.horiz_state = "Centre"
            self.state.vert_state = "Down"
            self._set_allowed("Down", f"Rough work (head pitch={head_pitch_dev:+.1f}°)", now)
            return measurement, None, None

        # Blink handling while upright:
        # - Brief blink (< max_blink_duration_sec): ignore without starting/resetting anomaly.
        # - Extended closure while upright: UNCERTAIN (never fake cheating).
        if measurement.is_blinking:
            if self.state.blink_start_time is None:
                self.state.blink_start_time = now
            blink_dur = now - self.state.blink_start_time
            if blink_dur < self.config.max_blink_duration_sec:
                self.state.transition_reason = (
                    f"Blink ignored (EAR={measurement.ear:.2f}, {blink_dur:.2f}s)"
                )
                return measurement, None, None
            self.reset_pending(reason=f"Eyes closed / occluded (EAR={measurement.ear:.2f})")
            return measurement, None, None
        else:
            self.state.blink_start_time = None

        # Runtime inter-eye consistency check: reject partial occlusion / asymmetric mistracking
        inter_eye_dx = abs(measurement.left_norm_xy[0] - measurement.right_norm_xy[0])
        if inter_eye_dx > self.config.max_inter_eye_diff_x:
            self.handle_tracking_interruption(now, f"Asymmetric eye tracking (dx={inter_eye_dx:.2f})")
            return measurement, None, "Eye tracking uncertain"

        raw_u, raw_v = _predict_screen_uv(
            self.state.screen_model,
            measurement.gaze_x,
            measurement.gaze_y,
            float(head_yaw_dev),
            float(head_pitch_dev),
        )

        # Reject implausible / extreme Ridge extrapolations as UNCERTAIN (never clamp)
        if not (
            np.isfinite(raw_u)
            and np.isfinite(raw_v)
            and self.config.plausible_u_min <= raw_u <= self.config.plausible_u_max
            and self.config.plausible_v_min <= raw_v <= self.config.plausible_v_max
        ):
            self.handle_tracking_interruption(
                now, f"Implausible gaze projection (u={raw_u:.2f}, v={raw_v:.2f})"
            )
            return measurement, None, "Gaze estimate uncertain"

        # All tracking & plausibility checks passed: recover from brief dropout without advancing timer
        if self.state._tracking_lost_since is not None:
            lost_dur = max(0.0, now - self.state._tracking_lost_since)
            if self.state.candidate_start_time is not None:
                self.state.candidate_start_time += lost_dur
            self.state._tracking_lost_since = None

        if self.state.smoothed_u is None or self.state.smoothed_v is None:
            self.state.smoothed_u = raw_u
            self.state.smoothed_v = raw_v
        else:
            a = self.config.ema_alpha
            self.state.smoothed_u = a * raw_u + (1.0 - a) * self.state.smoothed_u
            self.state.smoothed_v = a * raw_v + (1.0 - a) * self.state.smoothed_v

        su = self.state.smoothed_u
        sv = self.state.smoothed_v
        model = self.state.screen_model

        # Display-aligned coordinates (u, v):
        #   u < u_min -> Left  (off left edge of laptop display)
        #   u > u_max -> Right (off right edge of laptop display)
        #   v < v_min -> Up    (above top edge of laptop display)
        #   v > v_max -> Down  (below bottom edge of laptop display -> ALLOWED)
        self.state.horiz_state = _classify_axis(
            su,
            model.u_min,
            model.u_max,
            self.state.horiz_state,
            "Left",
            "Right",
            self.config.hysteresis_margin_u,
        )
        self.state.vert_state = _classify_axis(
            sv,
            model.v_min,
            model.v_max,
            self.state.vert_state,
            "Up",
            "Down",
            self.config.hysteresis_margin_v,
        )

        gaze_dir = combine_gaze_direction(self.state.horiz_state, self.state.vert_state)

        # ALLOWED directions: Centre (screen) and Down (rough work)
        if gaze_dir in ALLOWED_GAZE_DIRECTIONS or sv > model.v_max:
            allowed_dir = "Down" if (gaze_dir == "Down" or sv > model.v_max) else "Centre"
            reason = f"Allowed {allowed_dir} (u={su:.2f}, v={sv:.2f})"
            self._set_allowed(allowed_dir, reason, now)
            return measurement, None, None

        prev_allowed_since = self.state._allowed_since_time
        self.state._allowed_since_time = None

        prev_tokens = _direction_tokens(self.state.direction) - ALLOWED_GAZE_DIRECTIONS - {"Uncertain"}
        new_tokens = _direction_tokens(gaze_dir) - ALLOWED_GAZE_DIRECTIONS
        last_conf_tokens = (
            _direction_tokens(self.state._last_confirmed_direction) - ALLOWED_GAZE_DIRECTIONS
            if self.state._last_confirmed_direction
            else frozenset()
        )

        # Suppress duplicate event if a brief (< rearm_allowed_sec) flicker interrupted
        # an already-confirmed occurrence of the same direction family.
        if (
            self.state._last_confirmed_direction is not None
            and prev_allowed_since is not None
            and (now - prev_allowed_since) < self.config.rearm_allowed_sec
            and bool(last_conf_tokens & new_tokens)
        ):
            self.state.direction = gaze_dir
            self.state.candidate_start_time = now - self.config.gaze_hold_time_sec
            self.state.active_event_emitted = True
            self.state.status = "CONFIRMED"
            self.state.transition_reason = f"Continuing confirmed {gaze_dir} (duplicate suppressed)"
            return measurement, None, None

        if prev_tokens and not (prev_tokens & new_tokens):
            if self.state.candidate_start_time is not None:
                print(f"[GAZE TIMER RESET] Direction changed ({self.state.direction} -> {gaze_dir})")
            self.state.candidate_start_time = now
            self.state.active_event_emitted = False
            self.state._last_confirmed_direction = None
        elif self.state.candidate_start_time is None:
            self.state.candidate_start_time = now

        self.state.direction = gaze_dir
        elapsed = now - self.state.candidate_start_time

        if elapsed < self.config.gaze_hold_time_sec:
            self.state.status = "PENDING"
            self.state.transition_reason = (
                f"Monitored {gaze_dir} ({elapsed:.2f}s / {self.config.gaze_hold_time_sec:.2f}s)"
            )
            return measurement, None, None

        # Defensive invariant: never emit EYES_LOOKING_AWAY for an allowed direction.
        if gaze_dir in ALLOWED_GAZE_DIRECTIONS:
            self._set_allowed(gaze_dir, f"Allowed {gaze_dir}", now)
            return measurement, None, None

        self.state.status = "CONFIRMED"
        self.state._last_confirmed_direction = gaze_dir
        ev_note = ""
        if supporting_evidence and supporting_evidence.get("confidence_level") == "elevated":
            ev_note = " [elevated evidence]"
        self.state.transition_reason = f"Confirmed {gaze_dir} ({elapsed:.2f}s){ev_note}"
        if self.state.active_event_emitted:
            return measurement, None, None

        screenshot_path = (
            screenshot_capture_fn("EYES_LOOKING_AWAY")
            if screenshot_capture_fn is not None
            else None
        )
        event = EyeGazeAnomalyEvent(
            event_type="EYES_LOOKING_AWAY",
            gaze_direction=gaze_dir,
            start_timestamp=self.state.candidate_start_time,
            confirmation_timestamp=now,
            confirmed_at_epoch=time.time(),
            duration_sec=round(elapsed, 3),
            gaze_x_deviation=round(float(su - 0.5), 4),
            gaze_y_deviation=round(float(sv - 0.5), 4),
            screen_u=round(float(su), 4),
            screen_v=round(float(sv), 4),
            head_yaw_deviation=round(float(head_yaw_dev), 2),
            head_pitch_deviation=round(float(head_pitch_dev), 2),
            head_roll_deviation=round(float(head_roll_dev), 2),
            supporting_evidence=dict(supporting_evidence) if supporting_evidence else None,
            screenshot_path=screenshot_path,
        )
        self.state.active_event_emitted = True
        self.state.last_event = event
        self.state.event_history.append(event)

        if self.on_event is not None:
            self.on_event(event)

        return measurement, event, None
