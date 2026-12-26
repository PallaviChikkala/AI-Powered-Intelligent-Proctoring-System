"""Lightweight COCO ONNX object detector (YOLOv8n) using onnxruntime.

Zero extra dependencies beyond onnxruntime + numpy + opencv (already installed).
Provides fast full-frame and edge-crop detection of `cell phone` (COCO class 67)
and `person` (COCO class 0) alongside MediaPipe EfficientDet-Lite2.
"""

from __future__ import annotations

from pathlib import Path
from typing import List, Optional, Tuple

import cv2
import numpy as np

from AI.computer_vision.object_detection.phone_detection import DetectedObject

DEFAULT_YOLO_ONNX_PATH = "AI/computer_vision/models/yolov8n.onnx"

COCO_PERSON_CLASS_ID = 0
COCO_CELL_PHONE_CLASS_ID = 67


def _letterbox(
    rgb_image: np.ndarray,
    target_size: int = 640,
) -> Tuple[np.ndarray, float, float, float]:
    """Resize with aspect-ratio-preserving padding to (target_size, target_size)."""
    h, w = rgb_image.shape[:2]
    scale = min(target_size / float(max(1, w)), target_size / float(max(1, h)))
    new_w = max(1, int(round(w * scale)))
    new_h = max(1, int(round(h * scale)))
    dw = (target_size - new_w) * 0.5
    dh = (target_size - new_h) * 0.5

    interp = cv2.INTER_AREA if scale < 1.0 else cv2.INTER_LINEAR
    resized = cv2.resize(rgb_image, (new_w, new_h), interpolation=interp)

    top = int(round(dh - 0.1))
    bottom = int(round(dh + 0.1))
    left = int(round(dw - 0.1))
    right = int(round(dw + 0.1))
    padded = cv2.copyMakeBorder(
        resized,
        top,
        bottom,
        left,
        right,
        cv2.BORDER_CONSTANT,
        value=(114, 114, 114),
    )
    if padded.shape[0] != target_size or padded.shape[1] != target_size:
        padded = cv2.resize(padded, (target_size, target_size), interpolation=cv2.INTER_LINEAR)
    return padded, scale, float(left), float(top)


def _nms_xywh(
    boxes_xywh: np.ndarray,
    scores: np.ndarray,
    iou_threshold: float = 0.45,
) -> List[int]:
    """Pure-NumPy Non-Maximum Suppression (compatible with OpenCV 5.x without cv2.NMSBoxes)."""
    if boxes_xywh.shape[0] == 0:
        return []
    order = np.argsort(-scores)
    keep: List[int] = []
    x1 = boxes_xywh[:, 0]
    y1 = boxes_xywh[:, 1]
    x2 = x1 + boxes_xywh[:, 2]
    y2 = y1 + boxes_xywh[:, 3]
    areas = np.maximum(0.0, boxes_xywh[:, 2]) * np.maximum(0.0, boxes_xywh[:, 3])

    while order.size > 0:
        i = int(order[0])
        keep.append(i)
        if order.size == 1:
            break
        rest = order[1:]
        ix1 = np.maximum(x1[i], x1[rest])
        iy1 = np.maximum(y1[i], y1[rest])
        ix2 = np.minimum(x2[i], x2[rest])
        iy2 = np.minimum(y2[i], y2[rest])
        iw = np.maximum(0.0, ix2 - ix1)
        ih = np.maximum(0.0, iy2 - iy1)
        inter = iw * ih
        union = areas[i] + areas[rest] - inter
        iou = inter / np.maximum(1e-6, union)
        order = rest[iou <= iou_threshold]
    return keep


class YoloOnnxDetector:
    """Thread-safe ONNX Runtime wrapper for YOLOv8n COCO detection."""

    def __init__(
        self,
        model_path: str = DEFAULT_YOLO_ONNX_PATH,
        phone_score_threshold: float = 0.16,
        person_score_threshold: float = 0.45,
        nms_iou_threshold: float = 0.45,
    ) -> None:
        self.model_path = Path(model_path)
        self.phone_score_threshold = float(phone_score_threshold)
        self.person_score_threshold = float(person_score_threshold)
        self.nms_iou_threshold = float(nms_iou_threshold)
        self.available: bool = False
        self.status_message: str = "Not initialized"
        self._session = None
        self._input_name: str = "images"
        self._input_size: int = 640
        self._edge_cursor: int = 0

        if not self.model_path.exists():
            self.status_message = f"Model not found ({self.model_path.as_posix()})"
            return

        try:
            import onnxruntime as ort

            sess_opts = ort.SessionOptions()
            sess_opts.intra_op_num_threads = 2
            sess_opts.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
            self._session = ort.InferenceSession(
                str(self.model_path),
                sess_options=sess_opts,
                providers=["CPUExecutionProvider"],
            )
            inp = self._session.get_inputs()[0]
            self._input_name = inp.name
            if len(inp.shape) >= 4 and isinstance(inp.shape[2], int):
                self._input_size = int(inp.shape[2])
            # Warm up once to eliminate first-frame JIT overhead
            dummy = np.zeros((1, 3, self._input_size, self._input_size), dtype=np.float32)
            self._session.run(None, {self._input_name: dummy})
            self.available = True
            self.status_message = "Ready"
        except Exception as exc:
            self._session = None
            self.available = False
            self.status_message = f"Failed to load YOLOv8 ONNX: {exc}"

    def _run_class(
        self,
        preds: np.ndarray,
        class_id: int,
        label: str,
        score_threshold: float,
        scale: float,
        pad_x: float,
        pad_y: float,
        frame_w: int,
        frame_h: int,
        offset_x: int = 0,
        offset_y: int = 0,
        method: str = "yolo-full",
        crop_index: Optional[int] = None,
    ) -> List[DetectedObject]:
        scores = preds[:, 4 + class_id]
        idxs = np.where(scores >= score_threshold)[0]
        if idxs.size == 0:
            return []
        sel_boxes = preds[idxs, :4]
        sel_scores = scores[idxs].astype(np.float32)
        xywh = np.stack(
            [
                sel_boxes[:, 0] - sel_boxes[:, 2] * 0.5,
                sel_boxes[:, 1] - sel_boxes[:, 3] * 0.5,
                sel_boxes[:, 2],
                sel_boxes[:, 3],
            ],
            axis=1,
        ).astype(np.float32)
        keep = _nms_xywh(xywh, sel_scores, iou_threshold=self.nms_iou_threshold)

        results: List[DetectedObject] = []
        for k in keep:
            bx, by, bw, bh = xywh[k]
            x1 = max(0, min(frame_w, offset_x + int(round((bx - pad_x) / scale))))
            y1 = max(0, min(frame_h, offset_y + int(round((by - pad_y) / scale))))
            x2 = max(0, min(frame_w, offset_x + int(round((bx + bw - pad_x) / scale))))
            y2 = max(0, min(frame_h, offset_y + int(round((by + bh - pad_y) / scale))))
            if x2 <= x1 or y2 <= y1:
                continue
            results.append(
                DetectedObject(
                    label=label,
                    score=float(sel_scores[k]),
                    bbox=(x1, y1, x2, y2),
                    detection_method=method,
                    crop_index=crop_index,
                )
            )
        return results

    def detect_region(
        self,
        rgb_frame: np.ndarray,
        crop_box: Optional[Tuple[int, int, int, int]] = None,
        method: str = "yolo-full",
        crop_index: Optional[int] = None,
    ) -> Tuple[List[DetectedObject], List[DetectedObject]]:
        """Run YOLOv8n on full frame or crop box; returns (phones, persons)."""
        if not self.available or self._session is None or rgb_frame is None or rgb_frame.size == 0:
            return [], []

        frame_h, frame_w = rgb_frame.shape[:2]
        if crop_box is not None:
            cx1, cy1, cx2, cy2 = (
                max(0, min(frame_w, int(crop_box[0]))),
                max(0, min(frame_h, int(crop_box[1]))),
                max(0, min(frame_w, int(crop_box[2]))),
                max(0, min(frame_h, int(crop_box[3]))),
            )
            if cx2 <= cx1 or cy2 <= cy1:
                return [], []
            region = rgb_frame[cy1:cy2, cx1:cx2]
            ox, oy = cx1, cy1
        else:
            region = rgb_frame
            ox, oy = 0, 0

        padded, scale, pad_x, pad_y = _letterbox(region, self._input_size)
        tensor = (padded.astype(np.float32) * (1.0 / 255.0)).transpose(2, 0, 1)[None, ...]
        raw = self._session.run(None, {self._input_name: tensor})[0]
        preds = raw[0]
        if preds.ndim == 2 and preds.shape[0] < preds.shape[1]:
            preds = preds.T

        phones = self._run_class(
            preds,
            COCO_CELL_PHONE_CLASS_ID,
            "cell phone",
            self.phone_score_threshold,
            scale,
            pad_x,
            pad_y,
            frame_w,
            frame_h,
            offset_x=ox,
            offset_y=oy,
            method=method,
            crop_index=crop_index,
        )
        persons = self._run_class(
            preds,
            COCO_PERSON_CLASS_ID,
            "person",
            self.person_score_threshold,
            scale,
            pad_x,
            pad_y,
            frame_w,
            frame_h,
            offset_x=ox,
            offset_y=oy,
            method=method,
            crop_index=crop_index,
        )
        return phones, persons

    def detect_with_edge_scan(
        self,
        rgb_frame: np.ndarray,
        early_exit_score: float = 0.50,
    ) -> Tuple[List[DetectedObject], List[DetectedObject]]:
        """Run full-frame YOLOv8n plus one rotating edge/side crop if no strong phone is found."""
        phones, persons = self.detect_region(rgb_frame, crop_box=None, method="yolo-full")
        if any(p.score >= early_exit_score for p in phones):
            return phones, persons

        h, w = rgb_frame.shape[:2]
        if w >= 240 and h >= 200:
            crop_w = int(round(w * 0.58))
            edge_boxes = [
                (0, 0, crop_w, h),                 # left edge + side of face
                (w - crop_w, 0, w, h),             # right edge + side of face
                (int(w * 0.21), int(h * 0.18), int(w * 0.79), h),  # lower-center/hands
            ]
            idx = self._edge_cursor % len(edge_boxes)
            self._edge_cursor = (self._edge_cursor + 1) % len(edge_boxes)
            crop_phones, _ = self.detect_region(
                rgb_frame, crop_box=edge_boxes[idx], method="yolo-edge", crop_index=idx
            )
            phones = phones + crop_phones
        return phones, persons
