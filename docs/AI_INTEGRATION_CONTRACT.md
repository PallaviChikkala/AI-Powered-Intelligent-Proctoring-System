# External Deep Learning & AI Module Integration Contract

This document defines the REST and WebSocket integration boundaries between the **University Placement Proctoring Platform (Spring Boot)** and the independently developed **Deep Learning / AI Module**.

> **Architectural Boundary:** Examination orchestration, timer enforcement, persistence, and UI workflows reside exclusively in Spring Boot and React. The external AI engine operates as a decoupled microservice communicating over documented JSON APIs. All AI-generated proctoring incidents are stored as **reviewable alerts** (`PENDING_REVIEW`) and are never treated as automatic proof of misconduct.

---

## 1. Student ID Card Verification (OCR + Face Match)

- **Endpoint (AI -> Spring Boot Callback):** `POST /api/integration/ai/id-verification`
- **Purpose:** Receive automated OCR extraction and photo-match confidence for a submitted student ID verification request.

### Request Payload
```json
{
  "verificationId": 1,
  "studentCode": "UNI2026CS001",
  "extractedStudentCode": "UNI2026CS001",
  "confidenceScore": 94.50,
  "recommendedStatus": "VERIFIED",
  "remarks": "University seal and registration code matched student record."
}
```

### Response (`200 OK`)
Returns the updated `IdVerificationResponse` inside the standard `ApiResponse<T>` envelope.

---

## 2. Real-Time Proctoring & Violation Detection Ingestion

- **Endpoint (AI -> Spring Boot):** `POST /api/integration/ai/monitoring-event`
- **Purpose:** Ingest computer-vision / audio anomaly detections from the external AI worker during an active exam attempt. Automatically creates a `PENDING_REVIEW` violation, recalculates the attempt's risk level (`LOW`, `MEDIUM`, `HIGH`), pushes a real-time WebSocket alert to `/topic/monitoring` and `/topic/violations`, and sends an admin notification.

### Request Payload
```json
{
  "attemptId": 12,
  "studentId": 1,
  "examinationId": 1,
  "violationType": "MULTIPLE_FACES_DETECTED",
  "severity": "HIGH",
  "description": "Two distinct faces detected in primary webcam frame for 4.2s.",
  "screenshotUrl": "https://res.cloudinary.com/university/image/upload/v1/evidence/att12_frame402.jpg",
  "confidenceScore": 91.80,
  "occurredAt": "2026-12-18T10:15:30"
}
```

### Supported `violationType` Enum Values
- `MULTIPLE_FACES_DETECTED`
- `SUSPICIOUS_HEAD_MOVEMENT`
- `MOBILE_PHONE_DETECTED`
- `CAMERA_DISCONNECTED`
- `MICROPHONE_DISCONNECTED`
- `SCREEN_SHARING_STOPPED`
- `TAB_SWITCHING`
- `FULL_SCREEN_EXIT`
- `OTHER_AI_ALERT`

---

## 3. AI Question Generation Callback

- **Outbound Trigger (Spring Boot -> AI Engine):** Configured via `app.ai.base-url` (environment variable `AI_ENGINE_BASE_URL`). When an admin submits a PDF, DOCX, or Google Drive link via `POST /api/study-materials/generate`, Spring Boot stores the source record and dispatches a generation request (or enters `AWAITING_REVIEW` integration staging when the external AI engine is offline).
- **Callback Endpoint (AI -> Spring Boot):** `POST /api/integration/ai/question-generation/callback`
- **Purpose:** Push AI-generated draft MCQs and difficulty classifications into the staging queue (`approval_status = DRAFT`) for placement officer review, editing, and approval before entering the active Question Bank.

### Request Payload
```json
{
  "studyMaterialId": 1,
  "externalJobReference": "AI-QGEN-2026-0091",
  "questions": [
    {
      "subject": "Data Structures",
      "topic": "Graph Algorithms",
      "difficulty": "MEDIUM",
      "questionText": "Which algorithm finds shortest paths from a single source in a graph with non-negative edge weights in O((V + E) log V) time using a binary heap?",
      "explanation": "Dijkstra's algorithm with a binary min-heap runs in O((V + E) log V).",
      "marks": 2,
      "options": [
        { "optionLabel": "A", "optionText": "Dijkstra's Algorithm", "isCorrect": true },
        { "optionLabel": "B", "optionText": "Bellman-Ford Algorithm", "isCorrect": false },
        { "optionLabel": "C", "optionText": "Floyd-Warshall Algorithm", "isCorrect": false },
        { "optionLabel": "D", "optionText": "Kruskal's Algorithm", "isCorrect": false }
      ]
    }
  ]
}
```

---

## 4. WebSocket Topics (STOMP over `/ws-proctoring`)

- `/topic/monitoring` — Live telemetry updates for active examination attempts (camera/mic/screen status, incident counts, risk level).
- `/topic/violations` — Real-time violation alert broadcasts as they arrive from browsers or the AI module.
- `/topic/notifications` — Institutional alerts for students and placement officers.
