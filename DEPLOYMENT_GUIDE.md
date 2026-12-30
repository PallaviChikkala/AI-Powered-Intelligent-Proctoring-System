# NEXA — Placement Officer Deployment Guide (Windows 10/11)

**Platform:** NEXA — Examination and AI Monitoring Platform
**Institution:** NIT Andhra Pradesh

This guide enables a Placement Officer to install and run NEXA independently on a clean Windows 10/11 computer using only this GitHub repository, without needing any developer machine, database dump, or private files.

---

## 1. Prerequisites

Install once on the officer's Windows 10/11 PC:

| Prerequisite | Required Version | Notes |
|---|---|---|
| **Java JDK** | JDK 21 LTS (Eclipse Temurin 21 or Oracle JDK 21) | Set `JAVA_HOME` (or install in `C:\Program Files\Java\`) |
| **Python** | Python 3.11 (64-bit) | Check **"Add python.exe to PATH"** during install |
| **Node.js** | Node.js 20 LTS (or 18+) | Includes `npm` |
| **MySQL Server** | MySQL 8.0+ | Running locally (or reachable over network) |
| **Git** | Latest Git for Windows | Git LFS is **not** required (this repository uses no LFS objects) |
| **Browser** | Google Chrome or Microsoft Edge | Required for camera, microphone, screen share & fullscreen lock |

> **GPU Not Required:** All AI proctoring and face-verification models run on **CPU-only** Windows computers using ONNXRuntime CPU, OpenCV, and MediaPipe.

---

## 2. First-Time Installation

1. **Clone the repository** into any folder (spaces in folder names are supported):
   ```powershell
   git clone https://github.com/PallaviChikkala/AI-Powered-Intelligent-Proctoring-System.git
   cd AI-Powered-Intelligent-Proctoring-System
   ```
2. **Run one-click setup:**
   Double-click **`SETUP_NEXA.bat`** (or run `.\SETUP_NEXA.bat` in PowerShell). This automatically:
   - Verifies Java 21+, Python, and Node.js/npm.
   - Creates local upload and `logs\` directories.
   - Creates `.env` from `.env.example` (if `.env` does not already exist).
   - Creates `.venv` and installs CPU-only Python dependencies from `requirements.txt`.
   - Verifies (and downloads if missing) all 6 required AI models via `scripts\setup_models.py` with SHA-256 verification and runtime load tests.
   - Runs `npm ci` and `npm run build` in `frontend\`.
   - Builds `backend\build\libs\proctoring-system-1.0.0.jar` via Gradle wrapper.

3. **Configure `.env`:**
   Open `.env` and fill in your own values (never commit `.env`!):
   - `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD`
   - `APP_SEED_ENABLED=false` (prevents any sample students or fake exams from being created)
   - `APP_BOOTSTRAP_OFFICER_EMAIL`, `APP_BOOTSTRAP_OFFICER_PASSWORD`, `APP_BOOTSTRAP_OFFICER_NAME` (creates your initial Placement Officer account on first startup when the database is empty)
   - `JWT_SECRET` (unique random Base64 string, at least 32 bytes)
   - **`SMTP_USERNAME` (REQUIRED at startup):** Full email address used to authenticate against your SMTP server (for example, `placement.noreply@nitandhra.ac.in` or a dedicated Gmail account).
   - **`SMTP_PASSWORD` (REQUIRED at startup):** SMTP password or App Password. **For Gmail**, enable 2-Step Verification and generate a 16-character **App Password** under *Google Account → Security → App passwords* (normal Gmail account passwords are rejected by SMTP).
   - **`SMTP_FROM_EMAIL` (REQUIRED at startup):** Sender email address shown on OTP verification, password-reset, and official result-release emails (typically identical to `SMTP_USERNAME`).

   > **Fail-Fast Validation:** Both `START_NEXA.bat` and Spring Boot's `RequiredConfigurationValidator` refuse to start if `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_FROM_EMAIL`, `DB_PASSWORD`, or `JWT_SECRET` are missing or left as template placeholders. Never commit `.env` or real credentials to GitHub.

4. **Fresh MySQL Database:**
   - Ensure MySQL Server is running. Spring Boot creates the database (`createDatabaseIfNotExist=true`) and all tables, columns, and indexes automatically (`ddl-auto: update`).
   - Ordered SQL reference migrations are also included in `database/schema.sql` and `database/migrations/V2` through `V14` (all `V10–V14` are idempotent).

---

## 3. Starting & Stopping NEXA

- **Start:** Double-click **`START_NEXA.bat`**
  - Starts **FastAPI AI** (`http://127.0.0.1:8000`) → waits for `/health`
  - Starts **Spring Boot Backend** (`http://127.0.0.1:8080`) → waits for `/api/health`
  - Starts **React/Vite Frontend** (`http://localhost:5173`) → waits for HTTP `200`
  - Opens the browser automatically only after all 3 services are healthy.
  - Logs are written to `logs\` (`launcher.log`, `fastapi*.log`, `backend*.log`, `frontend*.log`).
  - Reuses existing healthy NEXA processes and never kills unrelated applications.
- **Stop:** Double-click **`STOP_NEXA.bat`**
  - Stops only processes started and managed by `START_NEXA.bat`.
  - Preserves MySQL, logs, database records, and uploaded files.

---

## 4. Required AI Models Inventory & Licensing

All models are registered with SHA-256 checksums in [`AI/models_manifest.json`](AI/models_manifest.json), verified by [`scripts/setup_models.py`](scripts/setup_models.py), and attributed in [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md):

| Model File | Size | Purpose | Upstream License | Distribution |
|---|---:|---|---|---|
| `face_detection_yunet_2023mar.onnx` | 0.22 MB | Face detection for identity verification | MIT (`Shiqi Yu` / OpenCV Zoo) | Repo + Verified Auto-Download |
| `face_recognition_sface_2021dec.onnx` | 36.90 MB | SFace face recognition embeddings | Apache-2.0 (OpenCV Zoo) | Repo + Verified Auto-Download |
| `face_landmarker.task` | 3.58 MB | Head pose, gaze & multi-face landmarks | Apache-2.0 (Google MediaPipe) | Repo + Verified Auto-Download |
| `efficientdet_lite2.tflite` | 22.03 MB | Primary mobile phone / person detector | Apache-2.0 (Google Research / MediaPipe) | Repo + Verified Auto-Download |
| `efficientdet_lite0.tflite` | 4.39 MB | Fallback mobile phone / person detector | Apache-2.0 (Google Research / MediaPipe) | Repo + Verified Auto-Download |
| `yolov8n.onnx` | 12.24 MB | Fast CPU ONNX phone / person detector | **GNU AGPL-3.0 (Ultralytics)** | Included in Repo (no standalone `.onnx` URL) |

> **YOLOv8n Licensing Notice:** `yolov8n.onnx` is preserved unmodified and derived from Ultralytics YOLOv8 (**GNU AGPL-3.0**; commercial dual-license available at https://docs.ultralytics.com/license/). Exporting to ONNX does **not** automatically remove AGPL-3.0 obligations, even when executed solely through `onnxruntime`. Model weight licenses and runtime library licenses are distinct.

### Project License & AGPL-3.0 Section 13 (Network Deployment)

- **Project License:** Original NEXA code (where the repository author holds copyright) is licensed under **GNU AGPL-3.0** — see [`LICENSE`](LICENSE). Third-party models and libraries retain their respective upstream licenses in [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).
- **Source-Code Availability Notice:** Because NEXA serves proctoring and examination features over HTTP/WebSockets (React → Spring Boot → FastAPI), the UI footer (`frontend/src/components/SourceLicenseNotice.jsx`) prominently links users to the GNU AGPL-3.0 text and the Corresponding Source URL (`https://github.com/PallaviChikkala/AI-Powered-Intelligent-Proctoring-System/tree/749edbf885351f493b4c7eb70f47316591ffe3c5`).
- **If Deploying a Modified Version:** Per **AGPL-3.0 Section 13**, if NIT Andhra Pradesh or another operator modifies NEXA and makes it accessible over a network, they **must** offer the complete Corresponding Source of that **modified** version to remote users at no charge. Set these build-time variables before running `npm run build` in `frontend\`:
  ```powershell
  $env:VITE_SOURCE_CODE_URL="https://github.com/<your-org>/<your-nexa-fork>/tree/<release-tag-or-commit>"
  $env:VITE_APP_VERSION="<release-tag-or-commit>"
  ```
- **Redistribution:** Retain `LICENSE`, `THIRD_PARTY_NOTICES.md`, upstream copyright notices, and state significant modifications. For closed-source or proprietary use without AGPL-3.0 obligations, obtain an Ultralytics Enterprise License (and review `pymupdf` licensing separately) or replace AGPL-3.0 components after independent validation.

---

## 5. Officer Onboarding After First Launch

1. Open `http://localhost:5173/officer/login` and sign in with the `APP_BOOTSTRAP_OFFICER_EMAIL` / `APP_BOOTSTRAP_OFFICER_PASSWORD` you configured in `.env`.
2. Go to **Master Sheet** and upload your Excel workbook containing at least **Full Name**, **Roll Number**, and **College Email** (if **Personal Email** is included, it is stored for reference only — students can **only** log in, reset passwords, receive OTPs, and receive result notifications via **College Email**).
3. Upload student reference photos under **Master Sheet → Student Photo Management** (filenames = Roll Number, e.g., `240004.jpg`).
4. Create examinations, upload study materials / generate questions, publish examinations, monitor live proctoring, and review results & Performance Analytics.

---

## 6. Files Never Committed to GitHub

- `.env` (database, JWT, SMTP, OAuth credentials)
- `backend/uploads/` and `uploads/` (student photos, ID cards, study materials, question images, violation evidence)
- `anomaly_evidence/`, `logs/`, `.nexa-pids.json`
- `.venv/`, `node_modules/`, `backend/build/`, `backend/build_old/`, `frontend/dist/`
- Database dumps (`*_backup_*.sql`) and Master Sheet `.xlsx` files containing student personal data
