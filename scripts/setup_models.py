"""Automated AI model verification & installation tool for NEXA.

Usage:
  python scripts/setup_models.py            # Verify all models; download missing ones from authorized URLs
  python scripts/setup_models.py --verify   # Verify only (no downloads)
  python scripts/setup_models.py --load-test # Also verify runtime loading of every model

Never substitutes different models, never ignores checksum failures, and fails non-zero
whenever a required model is missing, corrupted, or fails to load.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import sys
import tempfile
import urllib.request

REPO_ROOT = Path(__file__).resolve().parent.parent
MANIFEST_PATH = REPO_ROOT / "AI" / "models_manifest.json"


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest().lower()


def verify_model(entry: dict) -> tuple[bool, str]:
    target = REPO_ROOT / entry["path"]
    if not target.exists():
        return False, "MISSING"
    size = target.stat().st_size
    if size != entry["sizeBytes"]:
        return False, f"SIZE_MISMATCH (actual={size}, expected={entry['sizeBytes']})"
    digest = sha256_file(target)
    if digest != entry["sha256"].lower():
        return False, f"SHA256_MISMATCH (actual={digest}, expected={entry['sha256']})"
    return True, "OK"


def download_model(entry: dict) -> tuple[bool, str]:
    url = entry.get("downloadUrl")
    if not url:
        return False, (
            "No authorized direct download URL configured for this exported model. "
            "Ensure the file is present from the NEXA repository."
        )
    target = REPO_ROOT / entry["path"]
    target.parent.mkdir(parents=True, exist_ok=True)
    print(f"  Downloading {entry['id']} from {url} ...")
    tmp_path = None
    try:
        req = urllib.request.Request(url, headers={"User-Agent": "NEXA-Model-Setup/1.0"})
        with urllib.request.urlopen(req, timeout=120) as resp:
            fd, tmp_name = tempfile.mkstemp(prefix=".nexa_dl_", dir=str(target.parent))
            tmp_path = Path(tmp_name)
            with os.fdopen(fd, "wb") as out:
                while True:
                    chunk = resp.read(1024 * 1024)
                    if not chunk:
                        break
                    out.write(chunk)
        size = tmp_path.stat().st_size
        digest = sha256_file(tmp_path)
        if size != entry["sizeBytes"]:
            return False, f"Downloaded size mismatch (actual={size}, expected={entry['sizeBytes']})"
        if digest != entry["sha256"].lower():
            return False, f"Downloaded SHA-256 mismatch (actual={digest}, expected={entry['sha256']})"
        tmp_path.replace(target)
        tmp_path = None
        return True, "DOWNLOADED_AND_VERIFIED"
    except Exception as exc:
        return False, f"Download failed: {exc}"
    finally:
        if tmp_path is not None and tmp_path.exists():
            try:
                tmp_path.unlink()
            except OSError:
                pass


def run_load_tests() -> list[tuple[str, bool, str]]:
    results: list[tuple[str, bool, str]] = []
    sys.path.insert(0, str(REPO_ROOT))
    # Avoid permission errors on restricted Windows profiles when MediaPipe/Keras initializes
    os.environ.setdefault("KERAS_HOME", str(Path(tempfile.gettempdir()) / "keras_home"))

    # 1. YuNet + SFace (OpenCV)
    try:
        import cv2
        yunet = str(REPO_ROOT / "AI/computer_vision/models/face_detection_yunet_2023mar.onnx")
        sface = str(REPO_ROOT / "AI/computer_vision/models/face_recognition_sface_2021dec.onnx")
        det = cv2.FaceDetectorYN.create(yunet, "", (320, 320), 0.78, 0.30, 5000)
        rec = cv2.FaceRecognizerSF.create(sface, "")
        ok = det is not None and rec is not None
        results.append(("YuNet + SFace (OpenCV)", ok, "Loaded OK" if ok else "Create returned None"))
    except Exception as exc:
        results.append(("YuNet + SFace (OpenCV)", False, str(exc)))

    # 2. YOLOv8n ONNX (ONNXRuntime CPU)
    try:
        import onnxruntime as ort
        yolo = str(REPO_ROOT / "AI/computer_vision/models/yolov8n.onnx")
        sess = ort.InferenceSession(yolo, providers=["CPUExecutionProvider"])
        results.append(("YOLOv8n ONNX (ONNXRuntime CPU)", True, f"Inputs: {[i.name for i in sess.get_inputs()]}"))
    except Exception as exc:
        results.append(("YOLOv8n ONNX (ONNXRuntime CPU)", False, str(exc)))

    # 3. MediaPipe FaceLandmarker + EfficientDet-Lite2 + EfficientDet-Lite0
    try:
        import mediapipe as mp
        from mediapipe.tasks import python as mp_python
        from mediapipe.tasks.python import vision

        face_task = str(REPO_ROOT / "AI/computer_vision/facial_landmarks/face_landmarker.task")
        fl_opts = vision.FaceLandmarkerOptions(
            base_options=mp_python.BaseOptions(model_asset_path=face_task),
            num_faces=2,
        )
        fl = vision.FaceLandmarker.create_from_options(fl_opts)
        fl.close()
        results.append(("FaceLandmarker (MediaPipe)", True, "Loaded OK"))

        for label, rel in [
            ("EfficientDet-Lite2 (MediaPipe)", "AI/computer_vision/models/efficientdet_lite2.tflite"),
            ("EfficientDet-Lite0 (MediaPipe)", "AI/computer_vision/models/efficientdet_lite0.tflite"),
        ]:
            obj_opts = vision.ObjectDetectorOptions(
                base_options=mp_python.BaseOptions(model_asset_path=str(REPO_ROOT / rel)),
                score_threshold=0.5,
            )
            od = vision.ObjectDetector.create_from_options(obj_opts)
            od.close()
            results.append((label, True, "Loaded OK"))
    except Exception as exc:
        results.append(("MediaPipe Tasks", False, str(exc)))

    return results


def main() -> int:
    parser = argparse.ArgumentParser(description="Verify and install NEXA AI models.")
    parser.add_argument("--verify", action="store_true", help="Verify only; do not download missing models.")
    parser.add_argument("--load-test", action="store_true", help="Attempt to load each model using runtime libraries.")
    parser.add_argument("--manifest", type=Path, default=MANIFEST_PATH)
    args = parser.parse_args()

    if not args.manifest.exists():
        print(f"[ERROR] Model manifest not found: {args.manifest}", file=sys.stderr)
        return 1

    manifest = json.loads(args.manifest.read_text(encoding="utf-8"))
    models = manifest.get("models", [])
    print(f"NEXA AI Model Verification ({len(models)} models) — root: {REPO_ROOT}")

    failures = 0
    for entry in models:
        ok, status = verify_model(entry)
        if not ok and not args.verify and entry.get("downloadUrl"):
            print(f"[FETCH] {entry['id']} ({status})")
            ok, status = download_model(entry)
        tag = "[OK]" if ok else "[FAIL]"
        req_tag = "required" if entry.get("required", True) else "optional"
        print(f"{tag} {entry['id']:28s} ({req_tag}) -> {entry['path']} :: {status}")
        if not ok and entry.get("required", True):
            failures += 1

    if args.load_test and failures == 0:
        print("\nRunning runtime model load checks...")
        for label, ok, detail in run_load_tests():
            tag = "[OK]" if ok else "[FAIL]"
            print(f"{tag} {label}: {detail}")
            if not ok:
                failures += 1

    if failures > 0:
        print(f"\n[ERROR] {failures} required model check(s) failed.", file=sys.stderr)
        return 1
    print("\nAll required NEXA AI models are present and verified.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
