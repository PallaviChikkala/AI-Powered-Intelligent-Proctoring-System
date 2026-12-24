"""Optional phone detection using MediaPipe Tasks ObjectDetector.

Designed as supporting evidence for attention-zone monitoring — never as sole
proof of cheating. Gracefully disables itself if no local EfficientDet .tflite
model file is present, introducing zero extra dependencies or downloads.
"""

import math
from dataclasses import asdict, dataclass
from pathlib import Path
import time
from typing import Dict, List, Optional, Sequence, Tuple

import cv2
import mediapipe as mp
import numpy as np


DEFAULT_OBJECT_MODEL_PATH = "AI/computer_vision/models/efficientdet_lite0.tflite"


@dataclass(frozen=True)
class DetectedObject:
    """Single detected object bounding box and score."""

    label: str
    score: float
    bbox: Tuple[int, int, int, int]  # (x1, y1, x2, y2)
    detection_method: str = "full-frame"
    crop_index: Optional[int] = None


@dataclass(frozen=True)
class PhoneDetectedEvent:
    """Structured supporting-evidence event emitted when a phone is first detected."""

    event_type: str
    timestamp: str
    detected_at_epoch: float
    confidence: float
    bbox: Tuple[int, int, int, int]
    screenshot_path: Optional[str] = None
    detection_method: str = "full-frame"
    annotated_screenshot_path: Optional[str] = None

    def to_dict(self) -> Dict[str, object]:
        """Serialize event to a JSON-compatible dictionary."""
        return asdict(self)


def compute_iou(box_a: Tuple[int, int, int, int], box_b: Tuple[int, int, int, int]) -> float:
    """Compute Intersection over Union (IoU) between two (x1, y1, x2, y2) boxes."""
    ax1, ay1, ax2, ay2 = box_a
    bx1, by1, bx2, by2 = box_b
    ix1 = max(ax1, bx1)
    iy1 = max(ay1, by1)
    ix2 = min(ax2, bx2)
    iy2 = min(ay2, by2)

    iw = max(0, ix2 - ix1)
    ih = max(0, iy2 - iy1)
    inter = iw * ih
    if inter <= 0:
        return 0.0

    area_a = max(0, ax2 - ax1) * max(0, ay2 - ay1)
    area_b = max(0, bx2 - bx1) * max(0, by2 - by1)
    union = area_a + area_b - inter
    if union <= 0:
        return 0.0
    return inter / float(union)


def compute_containment(box_a: Tuple[int, int, int, int], box_b: Tuple[int, int, int, int]) -> float:
    """Compute intersection over the smaller box's area to catch partial crop duplicates."""
    ax1, ay1, ax2, ay2 = box_a
    bx1, by1, bx2, by2 = box_b
    ix1 = max(ax1, bx1)
    iy1 = max(ay1, by1)
    ix2 = min(ax2, bx2)
    iy2 = min(ay2, by2)

    iw = max(0, ix2 - ix1)
    ih = max(0, iy2 - iy1)
    inter = iw * ih
    if inter <= 0:
        return 0.0

    area_a = max(0, ax2 - ax1) * max(0, ay2 - ay1)
    area_b = max(0, bx2 - bx1) * max(0, by2 - by1)
    min_area = min(area_a, area_b)
    if min_area <= 0:
        return 0.0
    return inter / float(min_area)


def expand_bbox_to_crop(
    bbox: Optional[Tuple[int, int, int, int]],
    frame_width: int,
    frame_height: int,
    pad_scale: float = 2.6,
    min_crop_size: int = 200,
) -> Optional[Tuple[int, int, int, int]]:
    """Build a bounded tracking ROI crop centered on a suspected/confirmed phone box."""
    if bbox is None or len(bbox) != 4 or frame_width <= 0 or frame_height <= 0:
        return None
    x1, y1, x2, y2 = (int(bbox[0]), int(bbox[1]), int(bbox[2]), int(bbox[3]))
    bw = max(1, x2 - x1)
    bh = max(1, y2 - y1)
    cx = (x1 + x2) * 0.5
    cy = (y1 + y2) * 0.5

    target_w = min(frame_width, max(int(round(bw * pad_scale)), min_crop_size))
    target_h = min(frame_height, max(int(round(bh * pad_scale)), min_crop_size))
    # Keep crop roughly balanced so slim vertical/tilted phones get surrounding hand context
    side = min(max(frame_width, frame_height), max(target_w, target_h))
    crop_w = min(frame_width, side)
    crop_h = min(frame_height, side)

    rx1 = int(round(cx - crop_w * 0.5))
    ry1 = int(round(cy - crop_h * 0.5))
    rx1 = max(0, min(frame_width - crop_w, rx1))
    ry1 = max(0, min(frame_height - crop_h, ry1))
    return (rx1, ry1, rx1 + crop_w, ry1 + crop_h)


def is_spatially_associated(
    box_a: Tuple[int, int, int, int],
    box_b: Tuple[int, int, int, int],
    iou_threshold: float = 0.12,
    containment_threshold: float = 0.50,
    max_center_dist_ratio: float = 0.75,
) -> Tuple[bool, str]:
    """Check whether two phone detections likely refer to the same physical phone."""
    iou = compute_iou(box_a, box_b)
    if iou >= iou_threshold:
        return True, f"iou={iou:.3f}"

    containment = compute_containment(box_a, box_b)
    if containment >= containment_threshold:
        return True, f"containment={containment:.3f}"

    ax1, ay1, ax2, ay2 = box_a
    bx1, by1, bx2, by2 = box_b
    aw, ah = max(1, ax2 - ax1), max(1, ay2 - ay1)
    bw, bh = max(1, bx2 - bx1), max(1, by2 - by1)
    area_a, area_b = aw * ah, bw * bh
    area_ratio = max(area_a, area_b) / float(max(1, min(area_a, area_b)))
    if area_ratio <= 5.0:
        acx, acy = (ax1 + ax2) * 0.5, (ay1 + ay2) * 0.5
        bcx, bcy = (bx1 + bx2) * 0.5, (by1 + by2) * 0.5
        dist = math.hypot(acx - bcx, acy - bcy)
        ref_diag = max(math.hypot(aw, ah), math.hypot(bw, bh))
        ratio = dist / float(max(1.0, ref_diag))
        if ratio <= max_center_dist_ratio:
            return True, f"center_dist_ratio={ratio:.3f}"

    return False, f"iou={iou:.3f},containment={containment:.3f}"


def apply_nms(
    detections: Sequence[DetectedObject],
    iou_threshold: float = 0.45,
    containment_threshold: float = 0.80,
) -> List[DetectedObject]:
    """Merge duplicate detections across full-frame and overlapping crops via NMS."""
    if not detections:
        return []

    ordered = sorted(detections, key=lambda d: d.score, reverse=True)
    kept: List[DetectedObject] = []

    for candidate in ordered:
        duplicate = False
        for existing in kept:
            if (
                compute_iou(existing.bbox, candidate.bbox) >= iou_threshold
                or compute_containment(existing.bbox, candidate.bbox) >= containment_threshold
            ):
                duplicate = True
                break
        if not duplicate:
            kept.append(candidate)

    return kept


def generate_tile_boxes(
    frame_width: int,
    frame_height: int,
    grid: Tuple[int, int] = (2, 2),
    overlap: float = 0.25,
    include_center_crop: bool = True,
    include_edge_crops: bool = False,
) -> List[Tuple[int, int, int, int]]:
    """Generate overlapping (x1, y1, x2, y2) crop regions for multi-scale detection."""
    if frame_width <= 0 or frame_height <= 0:
        return []

    cols, rows = max(1, int(grid[0])), max(1, int(grid[1]))
    ov = max(0.0, min(0.6, float(overlap)))

    def _axis_slices(length: int, count: int) -> List[Tuple[int, int]]:
        if count == 1:
            return [(0, length)]
        tile_len = max(1, int(round(length / (count - (count - 1) * ov))))
        tile_len = min(length, tile_len)
        step = (length - tile_len) / float(count - 1) if count > 1 else 0.0
        slices: List[Tuple[int, int]] = []
        for idx in range(count):
            start = int(round(idx * step))
            end = start + tile_len
            if idx == count - 1:
                end = length
                start = max(0, length - tile_len)
            slices.append((start, min(length, end)))
        return slices

    x_slices = _axis_slices(frame_width, cols)
    y_slices = _axis_slices(frame_height, rows)

    tiles: List[Tuple[int, int, int, int]] = []
    if cols > 1 or rows > 1:
        for y1, y2 in y_slices:
            for x1, x2 in x_slices:
                if x2 > x1 and y2 > y1:
                    tiles.append((x1, y1, x2, y2))

    if include_center_crop and frame_width >= 160 and frame_height >= 160:
        cw = max(1, frame_width // 2)
        ch = max(1, frame_height // 2)
        cx1 = (frame_width - cw) // 2
        cy1 = (frame_height - ch) // 2
        center_box = (cx1, cy1, cx1 + cw, cy1 + ch)
        if center_box not in tiles:
            tiles.append(center_box)

    if include_edge_crops and frame_width >= 160 and frame_height >= 160:
        ew = max(1, frame_width // 2)
        eh = max(1, frame_height // 2)
        ey1 = (frame_height - eh) // 2
        left_mid = (0, ey1, ew, ey1 + eh)
        right_mid = (frame_width - ew, ey1, frame_width, ey1 + eh)
        for edge_box in (right_mid, left_mid):
            if edge_box not in tiles:
                tiles.append(edge_box)

    return tiles


class _SharedObjectDetector:
    """Lazy wrapper around MediaPipe ObjectDetector shared by phone & person modules."""

    def __init__(
        self,
        model_path: str = DEFAULT_OBJECT_MODEL_PATH,
        score_threshold: float = 0.45,
        max_results: int = 10,
    ) -> None:
        self.model_path = Path(model_path)
        self.score_threshold = float(score_threshold)
        self.max_results = int(max_results)
        self._detector = None
        self.available: bool = False
        self.status_message: str = "Not initialized"
        self._last_timestamp_ms: int = -1

        if not self.model_path.exists():
            self.status_message = f"Model not found ({self.model_path.as_posix()}); optional detector disabled"
            return

        if not hasattr(mp.tasks.vision, "ObjectDetector"):
            self.status_message = "MediaPipe ObjectDetector unavailable in installed version"
            return

        try:
            options = mp.tasks.vision.ObjectDetectorOptions(
                base_options=mp.tasks.BaseOptions(model_asset_path=str(self.model_path)),
                running_mode=mp.tasks.vision.RunningMode.VIDEO,
                score_threshold=self.score_threshold,
                max_results=self.max_results,
            )
            self._detector = mp.tasks.vision.ObjectDetector.create_from_options(options)
            self.available = True
            self.status_message = "Ready"
        except Exception as exc:  # pragma: no cover - environment-dependent model load
            self.status_message = f"Failed to load ObjectDetector: {exc}"
            self._detector = None
            self.available = False

    def detect(self, rgb_frame: np.ndarray, timestamp_ms: Optional[int] = None) -> List[DetectedObject]:
        """Run object detection on an RGB frame; returns empty list if unavailable."""
        if not self.available or self._detector is None or rgb_frame is None:
            return []

        ts = (time.monotonic_ns() // 1_000_000) if timestamp_ms is None else int(timestamp_ms)
        if ts <= self._last_timestamp_ms:
            ts = self._last_timestamp_ms + 1
        self._last_timestamp_ms = ts

        mp_image = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb_frame)
        result = self._detector.detect_for_video(mp_image, ts)

        detected: List[DetectedObject] = []
        if not result.detections:
            return detected

        for det in result.detections:
            if not det.categories:
                continue
            top_cat = det.categories[0]
            label = (top_cat.category_name or "").strip().lower()
            score = float(top_cat.score)
            box = det.bounding_box
            x1 = int(box.origin_x)
            y1 = int(box.origin_y)
            x2 = int(box.origin_x + box.width)
            y2 = int(box.origin_y + box.height)
            detected.append(DetectedObject(label=label, score=score, bbox=(x1, y1, x2, y2)))
        return detected

    def close(self) -> None:
        """Release underlying MediaPipe resources."""
        if self._detector is not None:
            self._detector.close()
            self._detector = None
            self.available = False


class PhoneDetector:
    """Optional cell-phone detector providing supporting evidence only.

    Uses full-frame inference combined with overlapping multi-scale tiled crops
    and NMS duplicate removal to reliably detect small, angled, edge-positioned,
    or partially occluded mobile phones without duplicating the ObjectDetector.
    """

    PHONE_LABELS = frozenset({"cell phone", "mobile phone", "phone"})

    def __init__(
        self,
        model_path: str = DEFAULT_OBJECT_MODEL_PATH,
        score_threshold: float = 0.25,
        shared_detector: Optional[_SharedObjectDetector] = None,
        enable_multi_scale: bool = True,
        tile_grid: Tuple[int, int] = (2, 2),
        tile_overlap: float = 0.30,
        include_center_crop: bool = True,
        include_edge_crops: bool = False,
        tile_target_size: int = 384,
        crops_per_cycle: Optional[int] = None,
        early_exit_score_threshold: float = 0.45,
        nms_iou_threshold: float = 0.45,
        containment_threshold: float = 0.80,
        min_box_size_px: int = 10,
        max_area_ratio: float = 0.65,
    ) -> None:
        self.score_threshold = float(score_threshold)
        self.enable_multi_scale = bool(enable_multi_scale)
        self.tile_grid = tile_grid
        self.tile_overlap = float(tile_overlap)
        self.include_center_crop = bool(include_center_crop)
        self.include_edge_crops = bool(include_edge_crops)
        self.tile_target_size = max(64, int(tile_target_size))
        self.crops_per_cycle = max(1, int(crops_per_cycle)) if crops_per_cycle is not None else None
        self.early_exit_score_threshold = float(early_exit_score_threshold)
        self.nms_iou_threshold = float(nms_iou_threshold)
        self.containment_threshold = float(containment_threshold)
        self.min_box_size_px = max(1, int(min_box_size_px))
        self.max_area_ratio = float(max_area_ratio)
        self._tile_cursor: int = 0

        self._owns_detector = shared_detector is None
        self._shared = shared_detector or _SharedObjectDetector(
            model_path=model_path,
            score_threshold=self.score_threshold,
        )
        self.last_diagnostics: Dict[str, object] = {}

    @property
    def available(self) -> bool:
        return self._shared.available

    @property
    def status_message(self) -> str:
        return self._shared.status_message

    def _box_rejection_reason(
        self,
        bbox: Tuple[int, int, int, int],
        frame_shape: Optional[Tuple[int, int]] = None,
    ) -> Optional[str]:
        x1, y1, x2, y2 = bbox
        w = x2 - x1
        h = y2 - y1
        if w <= 0 or h <= 0:
            return "invalid_bounds"
        if w < self.min_box_size_px or h < self.min_box_size_px:
            return f"box_too_small({w}x{h}<{self.min_box_size_px}px)"
        if frame_shape is not None:
            frame_h, frame_w = frame_shape
            frame_area = frame_h * frame_w
            if frame_area > 0 and ((w * h) / float(frame_area)) > self.max_area_ratio:
                return f"box_area_too_large({(w * h) / float(frame_area):.2f}>{self.max_area_ratio:.2f})"
        return None

    def _is_valid_phone_box(
        self,
        bbox: Tuple[int, int, int, int],
        frame_shape: Optional[Tuple[int, int]] = None,
    ) -> bool:
        return self._box_rejection_reason(bbox, frame_shape=frame_shape) is None

    def filter_phones(
        self,
        objects: Sequence[DetectedObject],
        frame_shape: Optional[Tuple[int, int]] = None,
    ) -> List[DetectedObject]:
        """Filter already-detected objects to valid phone detections."""
        return [
            obj
            for obj in objects
            if obj.label in self.PHONE_LABELS
            and obj.score >= self.score_threshold
            and self._is_valid_phone_box(obj.bbox, frame_shape=frame_shape)
        ]

    def _detect_on_crop(
        self,
        rgb_frame: np.ndarray,
        crop_box: Tuple[int, int, int, int],
        timestamp_ms: Optional[int] = None,
        raw_scores_out: Optional[List[Tuple[str, float]]] = None,
        crop_index: Optional[int] = None,
        crop_diag_out: Optional[List[Dict[str, object]]] = None,
        rejected_out: Optional[List[Dict[str, object]]] = None,
        detection_method: str = "crop",
    ) -> List[DetectedObject]:
        """Run shared detector on a resized crop and map boxes back to original frame."""
        frame_h, frame_w = rgb_frame.shape[:2]
        cx1, cy1, cx2, cy2 = crop_box
        crop = rgb_frame[cy1:cy2, cx1:cx2]
        crop_h, crop_w = crop.shape[:2]
        if crop_h <= 0 or crop_w <= 0:
            return []

        scale = self.tile_target_size / float(max(crop_w, crop_h))
        resized_w = max(1, int(round(crop_w * scale)))
        resized_h = max(1, int(round(crop_h * scale)))
        interp = cv2.INTER_CUBIC if scale > 1.0 else cv2.INTER_AREA
        resized_crop = cv2.resize(crop, (resized_w, resized_h), interpolation=interp)
        resized_crop = np.ascontiguousarray(resized_crop, dtype=np.uint8)

        raw_objects = self._shared.detect(resized_crop, timestamp_ms=timestamp_ms)
        scale_x = crop_w / float(resized_w)
        scale_y = crop_h / float(resized_h)

        crop_raw_scores: List[float] = []
        mapped: List[DetectedObject] = []
        for obj in raw_objects:
            if obj.label not in self.PHONE_LABELS:
                continue
            score_val = round(float(obj.score), 4)
            crop_raw_scores.append(score_val)
            if raw_scores_out is not None:
                raw_scores_out.append((detection_method, score_val))
            bx1, by1, bx2, by2 = obj.bbox
            ox1 = max(0, min(frame_w, cx1 + int(round(bx1 * scale_x))))
            oy1 = max(0, min(frame_h, cy1 + int(round(by1 * scale_y))))
            ox2 = max(0, min(frame_w, cx1 + int(round(bx2 * scale_x))))
            oy2 = max(0, min(frame_h, cy1 + int(round(by2 * scale_y))))
            mapped_box = (ox1, oy1, ox2, oy2)
            if obj.score < self.score_threshold:
                if rejected_out is not None:
                    rejected_out.append({
                        "source": detection_method,
                        "crop_index": crop_index,
                        "score": score_val,
                        "bbox": mapped_box,
                        "reason": f"below_score_threshold({score_val:.4f}<{self.score_threshold:.4f})",
                    })
                continue
            if ox2 <= ox1 or oy2 <= oy1:
                if rejected_out is not None:
                    rejected_out.append({
                        "source": detection_method,
                        "crop_index": crop_index,
                        "score": score_val,
                        "bbox": mapped_box,
                        "reason": "invalid_bounds",
                    })
                continue
            reject_reason = self._box_rejection_reason(mapped_box, frame_shape=(frame_h, frame_w))
            if reject_reason is not None:
                if rejected_out is not None:
                    rejected_out.append({
                        "source": detection_method,
                        "crop_index": crop_index,
                        "score": score_val,
                        "bbox": mapped_box,
                        "reason": reject_reason,
                    })
                continue
            mapped.append(
                DetectedObject(
                    label=obj.label,
                    score=obj.score,
                    bbox=mapped_box,
                    detection_method=detection_method,
                    crop_index=crop_index,
                )
            )
        if crop_diag_out is not None:
            crop_diag_out.append(
                {
                    "crop_index": crop_index,
                    "method": detection_method,
                    "crop_box": crop_box,
                    "raw_phone_scores": crop_raw_scores,
                    "mapped_count": len(mapped),
                }
            )
        return mapped

    def detect(
        self,
        rgb_frame: np.ndarray,
        timestamp_ms: Optional[int] = None,
        precomputed_full_frame: Optional[Sequence[DetectedObject]] = None,
        priority_tile_index: Optional[int] = None,
        priority_crop_box: Optional[Tuple[int, int, int, int]] = None,
    ) -> List[DetectedObject]:
        """Detect cell phones in an RGB frame using full-frame + multi-scale/tracking crops."""
        if not self._shared.available or rgb_frame is None or rgb_frame.size == 0:
            self.last_diagnostics = {}
            return []

        t0 = time.perf_counter()
        frame_h, frame_w = rgb_frame.shape[:2]
        full_frame_source = "precomputed" if precomputed_full_frame is not None else "computed"
        full_objects = (
            list(precomputed_full_frame)
            if precomputed_full_frame is not None
            else self._shared.detect(rgb_frame, timestamp_ms=timestamp_ms)
        )
        raw_phone_scores: List[Tuple[str, float]] = []
        rejected_candidates: List[Dict[str, object]] = []
        full_candidates: List[DetectedObject] = []

        for obj in full_objects:
            if obj.label not in self.PHONE_LABELS:
                continue
            score_val = round(float(obj.score), 4)
            raw_phone_scores.append(("full-frame", score_val))
            if obj.score < self.score_threshold:
                rejected_candidates.append({
                    "source": "full-frame",
                    "crop_index": None,
                    "score": score_val,
                    "bbox": obj.bbox,
                    "reason": f"below_score_threshold({score_val:.4f}<{self.score_threshold:.4f})",
                })
                continue
            reject_reason = self._box_rejection_reason(obj.bbox, frame_shape=(frame_h, frame_w))
            if reject_reason is not None:
                rejected_candidates.append({
                    "source": "full-frame",
                    "crop_index": None,
                    "score": score_val,
                    "bbox": obj.bbox,
                    "reason": reject_reason,
                })
                continue
            full_candidates.append(
                DetectedObject(
                    label=obj.label,
                    score=obj.score,
                    bbox=obj.bbox,
                    detection_method=obj.detection_method or "full-frame",
                )
            )

        crop_candidates: List[DetectedObject] = []
        evaluated_crops_diag: List[Dict[str, object]] = []
        early_exit = any(
            obj.score >= self.early_exit_score_threshold for obj in full_candidates
        )
        crops_evaluated = 0
        if self.enable_multi_scale and not early_exit:
            tiles = generate_tile_boxes(
                frame_w,
                frame_h,
                grid=self.tile_grid,
                overlap=self.tile_overlap,
                include_center_crop=self.include_center_crop,
                include_edge_crops=self.include_edge_crops,
            )

            # Optional tracking ROI crop centered on previously suspected/confirmed bbox
            valid_tracking_box: Optional[Tuple[int, int, int, int]] = None
            if priority_crop_box is not None and len(priority_crop_box) == 4:
                tx1 = max(0, min(frame_w, int(priority_crop_box[0])))
                ty1 = max(0, min(frame_h, int(priority_crop_box[1])))
                tx2 = max(0, min(frame_w, int(priority_crop_box[2])))
                ty2 = max(0, min(frame_h, int(priority_crop_box[3])))
                if tx2 > tx1 and ty2 > ty1:
                    valid_tracking_box = (tx1, ty1, tx2, ty2)

            if valid_tracking_box is not None:
                crop_candidates.extend(
                    self._detect_on_crop(
                        rgb_frame,
                        valid_tracking_box,
                        timestamp_ms=timestamp_ms,
                        raw_scores_out=raw_phone_scores,
                        crop_index=-1,
                        crop_diag_out=evaluated_crops_diag,
                        rejected_out=rejected_candidates,
                        detection_method="crop",
                    )
                )
                crops_evaluated += 1

            if tiles:
                if self.crops_per_cycle is not None and self.crops_per_cycle < len(tiles):
                    selected: List[Tuple[int, Tuple[int, int, int, int]]] = []
                    used_indices = set()
                    if (
                        priority_tile_index is not None
                        and 0 <= priority_tile_index < len(tiles)
                    ):
                        p_box = tiles[priority_tile_index]
                        if valid_tracking_box is None or compute_iou(valid_tracking_box, p_box) < 0.85:
                            selected.append((priority_tile_index, p_box))
                            used_indices.add(priority_tile_index)

                    steps = 0
                    while len(selected) < self.crops_per_cycle and steps < len(tiles):
                        idx = self._tile_cursor % len(tiles)
                        self._tile_cursor = (self._tile_cursor + 1) % len(tiles)
                        steps += 1
                        if idx not in used_indices:
                            t_box = tiles[idx]
                            if valid_tracking_box is not None and compute_iou(valid_tracking_box, t_box) >= 0.85:
                                continue
                            selected.append((idx, t_box))
                            used_indices.add(idx)
                else:
                    selected = [
                        (idx, t_box)
                        for idx, t_box in enumerate(tiles)
                        if valid_tracking_box is None or compute_iou(valid_tracking_box, t_box) < 0.85
                    ]
                crops_evaluated += len(selected)
                for tile_idx, tile_box in selected:
                    crop_candidates.extend(
                        self._detect_on_crop(
                            rgb_frame,
                            tile_box,
                            timestamp_ms=timestamp_ms,
                            raw_scores_out=raw_phone_scores,
                            crop_index=tile_idx,
                            crop_diag_out=evaluated_crops_diag,
                            rejected_out=rejected_candidates,
                            detection_method="crop",
                        )
                    )

        merged = apply_nms(
            full_candidates + crop_candidates,
            iou_threshold=self.nms_iou_threshold,
            containment_threshold=self.containment_threshold,
        )
        self.last_diagnostics = {
            "full_frame_evaluated": True,
            "full_frame_source": full_frame_source,
            "raw_phone_confidences_before_filter": raw_phone_scores,
            "rejected_candidates": rejected_candidates,
            "filtered_candidates": [
                {
                    "score": round(float(obj.score), 4),
                    "bbox": obj.bbox,
                    "method": obj.detection_method,
                    "crop_index": obj.crop_index,
                }
                for obj in merged
            ],
            "full_frame_detections": len(full_candidates),
            "crop_detections": len(crop_candidates),
            "crops_evaluated": crops_evaluated,
            "evaluated_crops": evaluated_crops_diag,
            "priority_tile_index": priority_tile_index,
            "priority_crop_box": priority_crop_box,
            "early_exit": early_exit,
            "merged_detections": len(merged),
            "detection_methods": sorted({obj.detection_method for obj in merged}),
            "phone_detect_duration_ms": round((time.perf_counter() - t0) * 1000.0, 2),
        }
        return merged

    def close(self) -> None:
        if self._owns_detector:
            self._shared.close()
