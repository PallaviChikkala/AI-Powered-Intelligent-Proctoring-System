"""Time-based head-movement direction persistence and anomaly-event generation.

Implements the shared directional proctoring policy:
  - ALLOWED:   Centre (Center), Down (rough work / desk / keyboard)
  - MONITORED: Up, Left, Right, Top-Left, Top-Right

Logically separated from landmark detection and 3D pose estimation so it can
be tested independently or integrated into a backend proctoring microservice.
"""

from dataclasses import asdict, dataclass
import time
from typing import Callable, Dict, FrozenSet, List, Optional


ALLOWED_DIRECTIONS: FrozenSet[str] = frozenset({"Center", "Centre", "Down"})


@dataclass(frozen=True)
class HeadAnomalyEvent:
    """Structured anomaly event emitted when a monitored head direction persists."""

    event_type: str
    direction: str
    start_timestamp: float
    confirmation_timestamp: float
    confirmed_at_epoch: float
    duration_sec: float
    pitch_deviation: float
    yaw_deviation: float
    roll_deviation: float
    smoothed_pitch: float
    smoothed_yaw: float
    smoothed_roll: float
    eye_gaze_direction: Optional[str] = None
    eye_gaze_u: Optional[float] = None
    eye_gaze_v: Optional[float] = None
    screenshot_path: Optional[str] = None

    def to_dict(self) -> Dict[str, object]:
        """Serialize event to a JSON-compatible dictionary for backend/DB ingestion."""
        return asdict(self)


class DirectionPersistenceTracker:
    """Tracks monitored head directions over time and emits single anomaly events.

    Authoritative states:
      - NORMAL:    Centre or Down (allowed — never starts/continues anomaly timer)
      - PENDING:   Monitored direction active, elapsed < hold_duration_sec
      - CONFIRMED: Monitored direction sustained >= hold_duration_sec (1 event)
      - UNCERTAIN: Set externally when face tracking is unavailable
    """

    def __init__(
        self,
        hold_duration_sec: float = 1.0,
        event_type: str = "SUSTAINED_HEAD_MOVEMENT",
        allowed_directions: FrozenSet[str] = ALLOWED_DIRECTIONS,
        rearm_allowed_sec: float = 0.45,
        on_event: Optional[Callable[[HeadAnomalyEvent], None]] = None,
    ) -> None:
        if hold_duration_sec <= 0.0:
            raise ValueError("hold_duration_sec must be positive.")

        self.hold_duration_sec = float(hold_duration_sec)
        self.event_type = event_type
        self.allowed_directions = frozenset(allowed_directions)
        self.rearm_allowed_sec = max(0.0, float(rearm_allowed_sec))
        self.on_event = on_event

        self.status: str = "NORMAL"  # NORMAL | PENDING | CONFIRMED | UNCERTAIN
        self.current_direction: str = "Centre"
        self.candidate_direction: str = "Centre"
        self.candidate_start_time: Optional[float] = None
        self.confirmed_direction: str = "Centre"
        self.transition_reason: str = "Initialized"
        self._active_event_emitted: bool = False
        self._last_confirmed_direction: Optional[str] = None
        self._allowed_since_time: Optional[float] = None
        self._tracking_lost_since: Optional[float] = None
        self.event_history: List[HeadAnomalyEvent] = []

    def reset(
        self,
        status: str = "NORMAL",
        direction: str = "Centre",
        reason: str = "Reset",
        clear_rearm: bool = True,
    ) -> None:
        """Reset active persistence state while preserving event_history."""
        if self.candidate_start_time is not None and clear_rearm and self.status != "UNCERTAIN":
            print(f"[HEAD TIMER RESET] {reason}")
        self.status = status
        self.current_direction = direction
        self.candidate_direction = direction
        self.candidate_start_time = None
        self.confirmed_direction = direction if status == "NORMAL" else "Centre"
        self.transition_reason = reason
        self._active_event_emitted = False
        if clear_rearm:
            self._last_confirmed_direction = None
            self._allowed_since_time = None

    def handle_tracking_loss(
        self,
        now_monotonic: Optional[float] = None,
        grace_sec: float = 0.35,
        reason: str = "Tracking unavailable",
    ) -> bool:
        """Tolerate brief landmark dropouts without advancing timers; reset after grace_sec.

        Returns True once grace_sec has elapsed and state has transitioned to UNCERTAIN.
        """
        now = time.monotonic() if now_monotonic is None else float(now_monotonic)
        if self._tracking_lost_since is None:
            self._tracking_lost_since = now

        if (now - self._tracking_lost_since) < grace_sec:
            # Pause timer by shifting start forward when tracking resumes; do not advance.
            if self.candidate_start_time is not None:
                self.transition_reason = f"Tracking paused ({reason})"
            return False

        if self.status != "UNCERTAIN":
            self.reset(status="UNCERTAIN", direction="Centre", reason=reason, clear_rearm=True)
        return True

    def update(
        self,
        direction: str,
        now_monotonic: Optional[float] = None,
        pitch_deviation: float = 0.0,
        yaw_deviation: float = 0.0,
        roll_deviation: float = 0.0,
        smoothed_pitch: float = 0.0,
        smoothed_yaw: float = 0.0,
        smoothed_roll: float = 0.0,
        eye_gaze_direction: Optional[str] = None,
        eye_gaze_u: Optional[float] = None,
        eye_gaze_v: Optional[float] = None,
        screenshot_capture_fn: Optional[Callable[[str], Optional[str]]] = None,
    ) -> Optional[HeadAnomalyEvent]:
        """Update persistence state with the latest classified head direction.

        Returns a HeadAnomalyEvent on the frame where a monitored direction
        first satisfies hold_duration_sec; returns None otherwise.
        """
        now = time.monotonic() if now_monotonic is None else float(now_monotonic)
        # If recovering from a short tracking dropout, shift timer forward so lost
        # frames never count toward persistence duration.
        if self._tracking_lost_since is not None:
            lost_dur = max(0.0, now - self._tracking_lost_since)
            if self.candidate_start_time is not None:
                self.candidate_start_time += lost_dur
            self._tracking_lost_since = None
        self.current_direction = direction

        # ALLOWED directions (Centre / Center / Down) never start or continue a timer.
        # HUD immediately clears to NORMAL, while requiring `rearm_allowed_sec` of allowed
        # posture before the exact same monitored direction can emit a new event.
        if direction in self.allowed_directions:
            if self._allowed_since_time is None:
                self._allowed_since_time = now
            allowed_elapsed = now - self._allowed_since_time
            if self.candidate_start_time is not None:
                reason = f"Returned to allowed direction ({direction})"
                print(f"[HEAD TIMER RESET] {reason}")
            else:
                reason = f"Allowed direction ({direction})"

            clear_rearm = allowed_elapsed >= self.rearm_allowed_sec
            self.reset(
                status="NORMAL",
                direction=direction,
                reason=reason,
                clear_rearm=clear_rearm,
            )
            return None

        # A monitored direction is active: clear the allowed-duration tracker.
        prev_allowed_since = self._allowed_since_time
        self._allowed_since_time = None

        # Determine if this continues the same direction family (e.g., Left <-> Top-Left).
        prev_tokens = _direction_tokens(self.candidate_direction) - self.allowed_directions
        new_tokens = _direction_tokens(direction) - self.allowed_directions
        last_conf_tokens = (
            _direction_tokens(self._last_confirmed_direction) - self.allowed_directions
            if self._last_confirmed_direction
            else frozenset()
        )

        # Suppress duplicate event if a brief (< rearm_allowed_sec) flicker interrupted
        # an already-confirmed occurrence of the same direction family.
        brief_flicker_resume = (
            self._last_confirmed_direction is not None
            and prev_allowed_since is not None
            and (now - prev_allowed_since) < self.rearm_allowed_sec
            and bool(last_conf_tokens & new_tokens)
        )

        if brief_flicker_resume:
            self.candidate_direction = direction
            self.candidate_start_time = now - self.hold_duration_sec
            self.confirmed_direction = direction
            self._active_event_emitted = True
            self.status = "CONFIRMED"
            self.transition_reason = f"Continuing confirmed {direction} (duplicate suppressed)"
            return None

        if not (prev_tokens & new_tokens):
            if self.candidate_start_time is not None:
                print(
                    f"[HEAD TIMER RESET] Direction changed ({self.candidate_direction} -> {direction})"
                )
            self.candidate_start_time = now
            self.confirmed_direction = "Centre"
            self._active_event_emitted = False
            self._last_confirmed_direction = None
        elif self.candidate_start_time is None:
            self.candidate_start_time = now

        self.candidate_direction = direction
        elapsed = now - self.candidate_start_time

        if elapsed < self.hold_duration_sec:
            self.status = "PENDING"
            self.transition_reason = (
                f"Monitored {direction} ({elapsed:.2f}s / {self.hold_duration_sec:.2f}s)"
            )
            return None

        # Defensive invariant: never emit an anomaly for an allowed direction.
        if direction in self.allowed_directions:
            self.reset(status="NORMAL", direction=direction, reason=f"Allowed ({direction})")
            return None

        self.status = "CONFIRMED"
        self.confirmed_direction = self.candidate_direction
        self._last_confirmed_direction = self.confirmed_direction
        self.transition_reason = f"Confirmed {self.confirmed_direction} ({elapsed:.2f}s)"
        if self._active_event_emitted:
            return None

        screenshot_path = (
            screenshot_capture_fn(self.event_type)
            if screenshot_capture_fn is not None
            else None
        )
        event = HeadAnomalyEvent(
            event_type=self.event_type,
            direction=self.confirmed_direction,
            start_timestamp=self.candidate_start_time,
            confirmation_timestamp=now,
            confirmed_at_epoch=time.time(),
            duration_sec=round(elapsed, 3),
            pitch_deviation=round(float(pitch_deviation), 2),
            yaw_deviation=round(float(yaw_deviation), 2),
            roll_deviation=round(float(roll_deviation), 2),
            smoothed_pitch=round(float(smoothed_pitch), 2),
            smoothed_yaw=round(float(smoothed_yaw), 2),
            smoothed_roll=round(float(smoothed_roll), 2),
            eye_gaze_direction=eye_gaze_direction,
            eye_gaze_u=None if eye_gaze_u is None else round(float(eye_gaze_u), 4),
            eye_gaze_v=None if eye_gaze_v is None else round(float(eye_gaze_v), 4),
            screenshot_path=screenshot_path,
        )
        self._active_event_emitted = True
        self.event_history.append(event)

        if self.on_event is not None:
            self.on_event(event)

        return event


def _direction_tokens(direction: str) -> FrozenSet[str]:
    """Expand composite direction names (Top-Left, Top-Right) into base axis tokens."""
    if direction == "Top-Left":
        return frozenset({"Up", "Left"})
    if direction == "Top-Right":
        return frozenset({"Up", "Right"})
    return frozenset(t.strip() for t in direction.split("|") if t.strip())


@dataclass(frozen=True)
class MultipleFacesEvent:
    """Structured anomaly event emitted when more than one face is detected."""

    event_type: str
    face_count: int
    timestamp: float
    screenshot_path: Optional[str] = None

    def to_dict(self) -> Dict[str, object]:
        """Serialize event to a JSON-compatible dictionary for backend/DB ingestion."""
        return asdict(self)


class MultipleFacesMonitor:
    """Tracks continuous multiple-face occurrences and prevents duplicate events."""

    def __init__(
        self,
        event_type: str = "MULTIPLE_FACES_DETECTED",
        on_event: Optional[Callable[[MultipleFacesEvent], None]] = None,
    ) -> None:
        self.event_type = event_type
        self.on_event = on_event
        self.active: bool = False
        self.event_history: List[MultipleFacesEvent] = []

    def reset(self) -> None:
        """Reset multiple-face active state."""
        self.active = False

    def update(
        self,
        face_count: int,
        timestamp: Optional[float] = None,
        screenshot_capture_fn: Optional[Callable[[str], Optional[str]]] = None,
    ) -> Optional[MultipleFacesEvent]:
        """Emit one MultipleFacesEvent when face_count transitions from <=1 to >1."""
        if face_count <= 1:
            self.active = False
            return None

        if self.active:
            return None

        ts = time.time() if timestamp is None else float(timestamp)
        screenshot_path = (
            screenshot_capture_fn(self.event_type)
            if screenshot_capture_fn is not None
            else None
        )
        event = MultipleFacesEvent(
            event_type=self.event_type,
            face_count=int(face_count),
            timestamp=ts,
            screenshot_path=screenshot_path,
        )
        self.active = True
        self.event_history.append(event)

        if self.on_event is not None:
            self.on_event(event)

        return event
