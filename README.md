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
