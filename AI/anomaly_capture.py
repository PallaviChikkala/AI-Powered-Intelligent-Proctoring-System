"""Modular screenshot and evidence capture for AI proctoring anomalies."""

from datetime import datetime
from pathlib import Path
from typing import Dict, List, Optional, Sequence, Tuple

import cv2
import numpy as np


class AnomalyEvidenceCapture:
    """Captures and stores one screenshot per confirmed continuous anomaly."""

    def __init__(self, output_dir: str = "anomaly_evidence") -> None:
        self.output_dir = Path(output_dir)
        self.output_dir.mkdir(parents=True, exist_ok=True)
        self._sequence = 0
        self.metadata_history: List[Dict[str, object]] = []

    def capture(self, frame: Optional[np.ndarray], event_type: str) -> Optional[str]:
        """Save a single webcam frame with a unique filename and return its path."""
        if frame is None or frame.size == 0:
            return None

        self.output_dir.mkdir(parents=True, exist_ok=True)
        self._sequence += 1
        timestamp_str = datetime.now().strftime("%Y%m%d_%H%M%S_%f")[:-3]
        safe_type = "".join(ch if ch.isalnum() or ch == "_" else "_" for ch in event_type.lower())
        filename = f"{safe_type}_{timestamp_str}_{self._sequence:04d}.jpg"
        filepath = self.output_dir / filename

        success = cv2.imwrite(str(filepath), frame)
        if not success:
            return None

        return str(filepath.as_posix())

    def record_metadata(self, metadata: Dict[str, object]) -> None:
        """Record structured evidence metadata for an anomaly event."""
        self.metadata_history.append(dict(metadata))

    def capture_annotated(
        self,
        frame: Optional[np.ndarray],
        detections: Sequence[Tuple[Tuple[int, int, int, int], str, float]],
        event_type: str = "PHONE_DETECTED",
        subdir: str = "annotated",
    ) -> Optional[str]:
        """Optionally save a separate annotated copy with bounding boxes for visualization."""
        if frame is None or frame.size == 0:
            return None

        annotated = frame.copy()
        for bbox, label, score in detections:
            x1, y1, x2, y2 = bbox
            cv2.rectangle(annotated, (x1, y1), (x2, y2), (0, 0, 255), 2)
            text = f"{label}: {score:.2f}"
            cv2.putText(
                annotated,
                text,
                (x1, max(18, y1 - 8)),
                cv2.FONT_HERSHEY_SIMPLEX,
                0.55,
                (0, 0, 255),
                2,
            )

        target_dir = self.output_dir / subdir if subdir else self.output_dir
        target_dir.mkdir(parents=True, exist_ok=True)
        timestamp_str = datetime.now().strftime("%Y%m%d_%H%M%S_%f")[:-3]
        safe_type = "".join(ch if ch.isalnum() or ch == "_" else "_" for ch in event_type.lower())
        filename = f"{safe_type}_{timestamp_str}_{self._sequence:04d}_annotated.jpg"
        filepath = target_dir / filename
        if not cv2.imwrite(str(filepath), annotated):
            return None
        return str(filepath.as_posix())
