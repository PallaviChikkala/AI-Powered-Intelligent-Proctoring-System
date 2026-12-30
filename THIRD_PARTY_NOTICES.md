# Third-Party Notices & Model License Inventory

**Platform:** NEXA — Examination and AI Monitoring Platform (NIT Andhra Pradesh)
**Repository:** https://github.com/PallaviChikkala/AI-Powered-Intelligent-Proctoring-System
**Base Commit:** `749edbf885351f493b4c7eb70f47316591ffe3c5`

> Original NEXA application source code (where the repository author holds copyright) is licensed under the **GNU Affero General Public License v3.0 (AGPL-3.0)** — see [`LICENSE`](LICENSE). Third-party software, libraries, frameworks, datasets, and pre-trained AI model weights listed below remain the property of their respective copyright holders and are governed by their own upstream licenses. **Model weight licenses and runtime library licenses are distinct and are not interchangeable.**
>
> *This document provides technical attribution and license tracking, not formal legal advice. Organizations should consult qualified legal counsel for specific compliance questions.*

---

## 1. Bundled & Verified Pre-Trained AI Models (6 Models)

All six model files are verified by size and SHA-256 checksum in [`AI/models_manifest.json`](AI/models_manifest.json) and validated by [`scripts/setup_models.py`](scripts/setup_models.py).

| # | Model File | Format / Size | Upstream Author / Source | Verified Upstream Model License | SHA-256 Checksum |
|---|---|---|---|---|---|
| 1 | `AI/computer_vision/models/face_detection_yunet_2023mar.onnx` | ONNX (232,589 B) | Shiqi Yu / [opencv/opencv_zoo — `face_detection_yunet`](https://github.com/opencv/opencv_zoo/tree/main/models/face_detection_yunet) | **MIT License** ([upstream LICENSE](https://github.com/opencv/opencv_zoo/blob/main/models/face_detection_yunet/LICENSE)) | `8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4` |
| 2 | `AI/computer_vision/models/face_recognition_sface_2021dec.onnx` | ONNX (38,696,353 B) | OpenCV Zoo / [opencv/opencv_zoo — `face_recognition_sface`](https://github.com/opencv/opencv_zoo/tree/main/models/face_recognition_sface) | **Apache License 2.0** ([upstream LICENSE](https://github.com/opencv/opencv_zoo/blob/main/models/face_recognition_sface/LICENSE)) | `0ba9fbfa01b5270c96627c4ef784da859931e02f04419c829e83484087c34e79` |
| 3 | `AI/computer_vision/facial_landmarks/face_landmarker.task` | MediaPipe Task (3,758,596 B) | Google AI Edge / [MediaPipe Face Landmarker](https://ai.google.dev/edge/mediapipe/solutions/vision/face_landmarker) | **Apache License 2.0** ([MediaPipe LICENSE](https://github.com/google-ai-edge/mediapipe/blob/master/LICENSE)) | `64184e229b263107bc2b804c6625db1341ff2bb731874b0bcc2fe6544e0bc9ff` |
| 4 | `AI/computer_vision/models/efficientdet_lite2.tflite` | TFLite float32 (23,096,891 B) | Google Research / [MediaPipe Object Detector](https://ai.google.dev/edge/mediapipe/solutions/vision/object_detector) & [google/automl](https://github.com/google/automl/tree/master/efficientdet) | **Apache License 2.0** ([AutoML LICENSE](https://github.com/google/automl/blob/master/LICENSE)) | `ad2abbf2b4e10585e15176fd7b5ef03c28dda959ae26fc142549fdd1814db91d` |
| 5 | `AI/computer_vision/models/efficientdet_lite0.tflite` | TFLite int8 (4,602,795 B) | Google Research / [MediaPipe Object Detector](https://ai.google.dev/edge/mediapipe/solutions/vision/object_detector) & [google/automl](https://github.com/google/automl/tree/master/efficientdet) | **Apache License 2.0** ([AutoML LICENSE](https://github.com/google/automl/blob/master/LICENSE)) | `0720bf247bd76e6594ea28fa9c6f7c5242be774818997dbbeffc4da460c723bb` |
| 6 | `AI/computer_vision/models/yolov8n.onnx` | ONNX (12,834,838 B) | Ultralytics / [ultralytics/ultralytics](https://github.com/ultralytics/ultralytics) | **GNU AGPL-3.0** ([upstream LICENSE](https://github.com/ultralytics/ultralytics/blob/main/LICENSE)) — *dual-licensed commercially via [Ultralytics Enterprise](https://docs.ultralytics.com/license/)* | `65158dad735be799c2466fa15e260c09558080bd530b42a8d0c3d1b419afd8b5` |

---

## 2. Detailed Model Attribution & Licensing Notes

### 2.1 YuNet (`face_detection_yunet_2023mar.onnx`)
- **Copyright:** `Copyright (c) 2020 Shiqi Yu <shiqi.yu@gmail.com>`
- **License:** MIT License (`https://github.com/opencv/opencv_zoo/blob/main/models/face_detection_yunet/LICENSE`)
- **Note:** Confirmed directly from the model directory's `LICENSE` and `README.md` (`All files in this directory are licensed under MIT License`). Notice must be retained in copies or substantial portions.

### 2.2 SFace (`face_recognition_sface_2021dec.onnx`)
- **Origin:** OpenCV Zoo (`models/face_recognition_sface`)
- **License:** Apache License, Version 2.0 (`https://github.com/opencv/opencv_zoo/blob/main/models/face_recognition_sface/LICENSE`)
- **Note:** Confirmed directly from the model directory's `LICENSE` and `README.md` (`All files in this directory are licensed under Apache 2.0 License`). Retain Apache-2.0 copyright/license notices and document any modifications.

### 2.3 MediaPipe Face Landmarker (`face_landmarker.task`)
- **Origin:** Google AI Edge / MediaPipe Tasks Vision (`storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task`)
- **Bundle Contents (verified locally):** `face_detector.tflite`, `face_landmarks_detector.tflite`, `geometry_pipeline_metadata_landmarks.binarypb`, `face_blendshapes.tflite`.
- **License:** Apache License, Version 2.0 (`https://github.com/google-ai-edge/mediapipe/blob/master/LICENSE`).
- **Model Card Notice:** Upstream MediaPipe Face Landmarker model cards note that the task outputs geometric landmarks/blendshapes (it is not used for biometric identity recognition in NEXA; identity verification uses YuNet + SFace separately). Retain Apache-2.0 license and model card caveats when redistributing.

### 2.4 EfficientDet-Lite2 (`efficientdet_lite2.tflite`) & EfficientDet-Lite0 (`efficientdet_lite0.tflite`)
- **Origin:** Google Research (`google/automl` EfficientDet) / Google AI Edge MediaPipe Object Detector (`storage.googleapis.com/mediapipe-models/object_detector/...`).
- **Copyright:** `Copyright 2020 Google Research. All rights reserved.`
- **License:** Apache License, Version 2.0 (`https://github.com/google/automl/blob/master/LICENSE`).
- **Note:** These `.tflite` binaries do not embed a plaintext license string inside the FlatBuffer file itself; licensing is established by the upstream Google AutoML / TensorFlow Lite / MediaPipe model documentation.

### 2.5 YOLOv8n (`yolov8n.onnx`) — AGPL-3.0 Notice
- **Origin:** Exported ONNX weights derived from **Ultralytics YOLOv8** (`https://github.com/ultralytics/ultralytics`), trained on COCO classes (`person` = class `0`, `cell phone` = class `67`).
- **Copyright:** Ultralytics Inc. and contributors (`https://github.com/ultralytics/ultralytics/blob/main/LICENSE`).
- **License:** **GNU Affero General Public License v3.0 (AGPL-3.0)** — see [`LICENSE`](LICENSE).
- **Important — ONNX Export Caveat:** Per Ultralytics' official licensing documentation (`https://docs.ultralytics.com/license/`), **exporting or converting a YOLOv8 model to ONNX format does NOT automatically remove AGPL-3.0 licensing obligations.** Even when run solely through `onnxruntime` without importing the `ultralytics` Python package, Ultralytics considers exported weights to remain subject to AGPL-3.0 (or a separate commercial [Ultralytics Enterprise License](https://www.ultralytics.com/terms) for closed-source/proprietary use).
- **Repository Distribution Status:** `yolov8n.onnx` is preserved unmodified in this repository (`distribution: "repository_only"` in `AI/models_manifest.json`). NEXA is distributed under GNU AGPL-3.0 to align with this requirement. If you wish to use NEXA (or `yolov8n.onnx`) under proprietary or closed-source terms, you must either obtain an Ultralytics Enterprise License or remove/replace `yolov8n.onnx` with a permissively licensed detector (such as Apache-2.0 YOLOX or EfficientDet-Lite2) and verify detection quality independently.

---

## 3. License Compatibility Summary

| Third-Party License | Compatible with GNU AGPL-3.0? | Key Conditions on Redistribution |
|---|---|---|
| **MIT** (YuNet) | Yes (FSF-compatible with GPLv3 / AGPLv3) | Retain copyright notice and MIT permission notice. |
| **Apache-2.0** (SFace, Face Landmarker, EfficientDet-Lite2/0) | Yes (FSF-compatible with GPLv3 / AGPLv3) | Retain copyright/license notices, preserve any `NOTICE` files, and state changes made to modified files. |
| **GNU AGPL-3.0** (YOLOv8n) | Same license | Retain copyright/AGPL-3.0 notices; provide Corresponding Source to recipients and remote network users (Section 13); license combined works under AGPL-3.0. |

*Note on uploaded data / assets:* Any pre-existing study materials or question diagrams inside `uploads/` or `backend/uploads/` (if present in a repository snapshot) remain subject to the rights of their original authors/publishers and are **not** relicensed under AGPL-3.0 unless explicitly stated by their copyright holder. Verify distribution rights before redistributing third-party academic documents.

---

## 4. Major Runtime Dependencies (Separate From Model Licenses)

Libraries installed via `requirements.txt`, `frontend/package.json`, and `backend/build.gradle` carry their **own** upstream licenses (which are **not** interchangeable with model weight licenses):

- **Python (`requirements.txt`):** FastAPI (MIT), Uvicorn (BSD-3-Clause), Pydantic (MIT), OpenCV / `opencv-contrib-python` (Apache-2.0), MediaPipe (Apache-2.0), ONNX Runtime (MIT), NumPy (BSD-3-Clause), Pillow (MIT-CMU/HPND), PyMuPDF (**AGPL-3.0** / commercial dual-license — review separately if seeking commercial relicensing!), pypdf (BSD-3-Clause), python-docx (MIT), openpyxl (MIT), RapidOCR (Apache-2.0), pytest (MIT).
- **Java / Spring Boot (`backend/build.gradle`):** Spring Boot & Spring Framework (Apache-2.0), Hibernate ORM (LGPL-2.1), MySQL Connector/J (GPL-2.0 with Universal FOSS Exception), OpenPDF (LGPL-2.1 / MPL-2.0), Apache POI (Apache-2.0), Flyway (Apache-2.0), JJWT (Apache-2.0).
- **Frontend (`frontend/package.json`):** React, React DOM, React Router (MIT), Vite (MIT), Tailwind CSS (MIT), Axios (MIT), Lucide React (ISC), KaTeX (MIT), Recharts (MIT), `@stomp/stompjs` (Apache-2.0), `sockjs-client` (MIT).

> **Note:** Check exact transitive dependency licenses via Gradle/npm/pip license tools if conducting a formal institutional legal audit. In particular, **`pymupdf` (PyMuPDF/fitz)** is also AGPL-3.0 dual-licensed by Artifex Software, which aligns with distributing NEXA under AGPL-3.0.

---

## 5. How to Obtain Corresponding Source (AGPL-3.0 Section 13)

NEXA's complete corresponding source code (React frontend, Spring Boot backend, FastAPI AI service, database migrations, deployment scripts, model manifest, and verification scripts) is publicly hosted at:

- **Repository:** https://github.com/PallaviChikkala/AI-Powered-Intelligent-Proctoring-System
- **Current Base Commit:** `749edbf885351f493b4c7eb70f47316591ffe3c5`
- **Clone Command:**
  ```powershell
  git clone https://github.com/PallaviChikkala/AI-Powered-Intelligent-Proctoring-System.git
  ```

Anyone deploying a **modified** version of NEXA (including NIT Andhra Pradesh or third-party operators) must make the complete corresponding source of **that modified version** available at no charge to users interacting with it over a network, per GNU AGPL-3.0 Section 13 (configurable in the frontend UI via `VITE_SOURCE_CODE_URL` and `VITE_APP_VERSION`).
