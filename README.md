# AI-Powered Intelligent Proctoring System for Placement Assessments

Official university-grade online examination and placement assessment portal built with **React.js + Tailwind CSS (PWA)**, **Java Spring Boot**, and **MySQL**, architected with dedicated REST & WebSocket integration points for an external Deep Learning / AI proctoring and question-generation engine.

---

## Architecture Overview

```text
AI-powered Intelligent proctoring System/
├── frontend/          # React 18 + Vite + Tailwind CSS + PWA + WebRTC/MediaDevices + STOMP WebSocket
├── backend/           # Java Spring Boot 3 (Controller -> Service -> Repository -> Entity/DTO + Integration)
├── database/          # MySQL 8+ relational DDL schema & realistic university placement seed data
└── docs/              # External AI/DL Module Integration API Contract & Architecture Specification
```

### Three-Layer Separation
1. **Presentation Layer (`frontend/`)**: Responsive university examination & administration web app + installable PWA with WebRTC camera/microphone verification, Screen Capture API monitoring, distraction-free exam runner, real-time monitoring dashboard, CSV/PDF reporting, and dynamic Light/Dark + 6-palette Theme Customization.
2. **Application & API Layer (`backend/`)**: Modular Spring Boot REST API (`/api/...`), STOMP/SockJS WebSocket broker (`/ws-proctoring`), server-side exam timer validation, secure file upload & storage abstraction (local / AWS S3 / Cloudinary), CSV & OpenPDF reporting, and an isolated `integration` package for the external AI/DL service.
3. **Persistence Layer (`database/`)**: Normalized MySQL 8 relational schema with foreign keys, indexes, unique constraints, and transactional integrity managed via Spring Data JPA / Hibernate.

---

## Quick Start

### 1. MySQL Database Setup
Configure environment variables (never hardcode database credentials):

```powershell
$env:DB_HOST="localhost"
$env:DB_PORT="3306"
$env:DB_NAME="university_proctoring"
$env:DB_USERNAME="root"
$env:DB_PASSWORD="your_mysql_password"
```

Create the database and load schema/seed (or let Spring Boot JPA + `spring.sql.init` initialize it):
```sql
CREATE DATABASE IF NOT EXISTS university_proctoring CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```
See [`database/schema.sql`](database/schema.sql) and [`database/seed.sql`](database/seed.sql).

### 2. Backend (Spring Boot)
Requires **Java 17+** (Java 21 LTS recommended; Android Studio JBR 21 or Eclipse Temurin 21 works out of the box) and Gradle 9.x / Maven.
```powershell
cd backend
# Set JAVA_HOME if your default PATH points to Java 8
$env:JAVA_HOME="C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat bootRun
```
Backend runs on `http://localhost:8080`.
- Swagger / OpenAPI UI (Springdoc): `http://localhost:8080/swagger-ui.html`
- Health check: `http://localhost:8080/api/health`

### 3. Frontend (React + Tailwind + PWA)
```powershell
cd frontend
npm install
npm run dev
```
Frontend runs on `http://localhost:5173` and proxies `/api` and `/ws-proctoring` to `http://localhost:8080`.

---

## Browser & Device Compatibility Note
- Camera and microphone access use `navigator.mediaDevices.getUserMedia`.
- Screen sharing uses `navigator.mediaDevices.getDisplayMedia`.
- Desktop browsers (Chrome, Edge, Firefox) support full camera, microphone, and entire-screen capture. Mobile browsers (Android Chrome / iOS Safari) generally support camera and microphone permissions, while OS-level screen sharing (`getDisplayMedia`) and multi-window detection vary by mobile OS and browser version. The readiness verification flow communicates these browser-specific capabilities transparently.

---

## External AI / Deep Learning Module Integration
See [`docs/AI_INTEGRATION_CONTRACT.md`](docs/AI_INTEGRATION_CONTRACT.md) for full request/response contracts covering:
- `POST /api/integration/ai/id-verification` — OCR & face-match verification callbacks
- `POST /api/integration/ai/monitoring-event` — Real-time frame analysis alerts (multiple faces, head movement, mobile phone detection, suspicious activity, evidence screenshot URL)
- `POST /api/integration/ai/question-generation/callback` — AI-generated MCQ drafts & difficulty classification from PDF/DOCX/Google Drive sources
- Outbound webhook / client adapter in `com.university.proctoring.integration.AiEngineClient`

---

## Independent Officer Deployment (Windows 10/11)

For one-click setup (`SETUP_NEXA.bat`), startup (`START_NEXA.bat`), shutdown (`STOP_NEXA.bat`), required `.env` settings, SMTP setup, and AI model checksum verification, see [`DEPLOYMENT_GUIDE.md`](DEPLOYMENT_GUIDE.md).

---

## License & Open-Source Distribution

### Project License — GNU AGPL-3.0
Original **NEXA** source code (where the repository author holds copyright) is licensed under the **GNU Affero General Public License v3.0 (AGPL-3.0)** — see [`LICENSE`](LICENSE). Third-party libraries, frameworks, datasets, and pre-trained AI models remain owned by their respective copyright holders under their own upstream licenses.

### Third-Party AI Models & Attribution
All six AI models are tracked with SHA-256 checksums in [`AI/models_manifest.json`](AI/models_manifest.json), verified by [`scripts/setup_models.py`](scripts/setup_models.py), and documented with full copyright and attribution notices in [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md):

| Model | Purpose | Upstream Source | Verified License |
|---|---|---|---|
| `face_detection_yunet_2023mar.onnx` (YuNet) | Face detection & alignment | OpenCV Zoo (`Shiqi Yu`) | MIT |
| `face_recognition_sface_2021dec.onnx` (SFace) | Face recognition embeddings | OpenCV Zoo | Apache-2.0 |
| `face_landmarker.task` | Head pose, gaze & multi-face landmarks | Google MediaPipe | Apache-2.0 |
| `efficientdet_lite2.tflite` | Primary phone / person detector | Google Research / MediaPipe | Apache-2.0 |
| `efficientdet_lite0.tflite` | Fallback phone / person detector | Google Research / MediaPipe | Apache-2.0 |
| `yolov8n.onnx` | Fast CPU ONNX phone / person detector | Ultralytics YOLOv8 | **GNU AGPL-3.0** |

*Model weight licenses and runtime library licenses are distinct and are not interchangeable. See [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) for runtime dependency notes (including PyMuPDF's dual AGPL-3.0/commercial license).*

### YOLOv8n (`yolov8n.onnx`) Licensing Requirements
`AI/computer_vision/models/yolov8n.onnx` is preserved unmodified and derived from **Ultralytics YOLOv8** (`https://github.com/ultralytics/ultralytics`), which is licensed under **GNU AGPL-3.0** (with a commercial dual-license available from [Ultralytics](https://docs.ultralytics.com/license/)). **Exporting or converting YOLOv8 to ONNX does NOT automatically remove AGPL-3.0 licensing obligations**, even when executed solely through `onnxruntime` without importing the `ultralytics` Python package.

### Redistribution & Source-Code Availability (AGPL-3.0 Section 13)
If you redistribute NEXA or operate it (including modified versions) as a network-accessible service (React frontend, Spring Boot backend, and FastAPI AI microservice):
1. Retain [`LICENSE`](LICENSE), [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md), and all upstream copyright, MIT, Apache-2.0, and AGPL-3.0 notices.
2. State significant changes made to modified files.
3. License combined/modified works under **GNU AGPL-3.0**.
4. **Prominently offer remote network users the complete Corresponding Source** of the exact running version at no charge (AGPL-3.0 Section 13).

- **Corresponding Source:** https://github.com/PallaviChikkala/AI-Powered-Intelligent-Proctoring-System
- **Base Commit:** `749edbf885351f493b4c7eb70f47316591ffe3c5`
- **Clone:** `git clone https://github.com/PallaviChikkala/AI-Powered-Intelligent-Proctoring-System.git`
- Modified deployments must set `VITE_SOURCE_CODE_URL` and `VITE_APP_VERSION` before building the frontend so the built-in footer notice points to that deployment's modified source.

> *Disclaimer: Licensing summaries in this repository are provided for transparency and attribution, not formal legal advice.*
