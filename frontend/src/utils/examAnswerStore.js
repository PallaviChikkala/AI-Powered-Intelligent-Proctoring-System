/**
 * Persistent browser-side examination answer & active session store.
 * Uses IndexedDB as primary storage with transparent localStorage fallback.
 *
 * Guarantees:
 * - Immediate local write before any backend HTTP request.
 * - Strictly monotonic clientUpdatedAtMs + revision per (attemptId, questionId).
 * - Race-safe acknowledgement: completing an older PUT never clears a newer edit.
 * - Newer server answers are never overwritten by older local records.
 * - Stores all supported question types (MCQ, CHECKBOXES, TRUE_FALSE, SHORT_ANSWER, PARAGRAPH, markedForReview).
 */

const DB_NAME = 'uniproctor_exam_store_v1';
const DB_VERSION = 1;
const ANSWERS_STORE = 'answers';
const SESSIONS_STORE = 'sessions';

const LS_ANSWERS_PREFIX = 'uniproctor_idb_fallback_answers_';
const LS_SESSION_PREFIX = 'uniproctor_idb_fallback_session_';
const LEGACY_QUEUE_PREFIX = 'uniproctor_pending_answers_';

let dbPromise = null;
let lastMonotonicTs = 0;

export function nextMonotonicTimestamp(prevTs = 0) {
  const candidate = Math.max(Date.now(), lastMonotonicTs + 1, (Number(prevTs) || 0) + 1);
  lastMonotonicTs = candidate;
  return candidate;
}

function hasIndexedDb() {
  return typeof indexedDB !== 'undefined' && indexedDB !== null;
}

function openDb() {
  if (!hasIndexedDb()) return Promise.reject(new Error('IndexedDB unavailable'));
  if (dbPromise) return dbPromise;
  dbPromise = new Promise((resolve, reject) => {
    try {
      const req = indexedDB.open(DB_NAME, DB_VERSION);
      req.onupgradeneeded = (event) => {
        const db = event.target.result;
        if (!db.objectStoreNames.contains(ANSWERS_STORE)) {
          const store = db.createObjectStore(ANSWERS_STORE, { keyPath: ['attemptId', 'questionId'] });
          store.createIndex('byAttempt', 'attemptId', { unique: false });
        }
        if (!db.objectStoreNames.contains(SESSIONS_STORE)) {
          db.createObjectStore(SESSIONS_STORE, { keyPath: 'attemptId' });
        }
      };
      req.onsuccess = () => resolve(req.result);
      req.onerror = () => {
        dbPromise = null;
        reject(req.error || new Error('Failed to open IndexedDB'));
      };
      req.onblocked = () => {
        dbPromise = null;
        reject(new Error('IndexedDB upgrade blocked'));
      };
    } catch (err) {
      dbPromise = null;
      reject(err);
    }
  });
  return dbPromise;
}

function readLsMap(key) {
  try {
    const raw = localStorage.getItem(key);
    const parsed = raw ? JSON.parse(raw) : {};
    return parsed && typeof parsed === 'object' ? parsed : {};
  } catch {
    return {};
  }
}

function writeLsMap(key, mapObj) {
  try {
    if (!mapObj || Object.keys(mapObj).length === 0) {
      localStorage.removeItem(key);
    } else {
      localStorage.setItem(key, JSON.stringify(mapObj));
    }
  } catch {
    // Ignore storage quota errors
  }
}

function normalizeAnswerRecord(attemptId, raw) {
  const qId = String(raw.questionId);
  const selectedIds = Array.isArray(raw.selectedOptionIds)
    ? raw.selectedOptionIds.filter((v) => v !== null && v !== undefined)
    : [];
  return {
    attemptId: String(attemptId),
    questionId: qId,
    questionIdNum: Number(raw.questionId),
    selectedOptionId: raw.selectedOptionId ?? null,
    selectedOptionIds: selectedIds,
    submittedTextAnswer: raw.submittedTextAnswer ?? null,
    submittedBooleanAnswer:
      typeof raw.submittedBooleanAnswer === 'boolean' ? raw.submittedBooleanAnswer : null,
    markedForReview: Boolean(raw.markedForReview),
    clientUpdatedAtMs: Number(raw.clientUpdatedAtMs) || nextMonotonicTimestamp(0),
    revision: Number(raw.revision) || 1,
    pendingSync: Boolean(raw.pendingSync),
    lastSyncedRevision: Number(raw.lastSyncedRevision) || 0,
    updatedAtIso: new Date().toISOString()
  };
}

export async function getAttemptAnswers(attemptId) {
  const aid = String(attemptId);
  try {
    const db = await openDb();
    return await new Promise((resolve, reject) => {
      const tx = db.transaction(ANSWERS_STORE, 'readonly');
      const idx = tx.objectStore(ANSWERS_STORE).index('byAttempt');
      const req = idx.getAll(IDBKeyRange.only(aid));
      req.onsuccess = () => resolve(Array.isArray(req.result) ? req.result : []);
      req.onerror = () => reject(req.error);
    });
  } catch {
    const map = readLsMap(`${LS_ANSWERS_PREFIX}${aid}`);
    return Object.values(map);
  }
}

export async function getPendingAnswers(attemptId) {
  const all = await getAttemptAnswers(attemptId);
  return all
    .filter((r) => r && r.pendingSync)
    .sort((a, b) => (a.clientUpdatedAtMs || 0) - (b.clientUpdatedAtMs || 0));
}

export async function getAnswerRecord(attemptId, questionId) {
  const aid = String(attemptId);
  const qid = String(questionId);
  try {
    const db = await openDb();
    return await new Promise((resolve, reject) => {
      const tx = db.transaction(ANSWERS_STORE, 'readonly');
      const req = tx.objectStore(ANSWERS_STORE).get([aid, qid]);
      req.onsuccess = () => resolve(req.result || null);
      req.onerror = () => reject(req.error);
    });
  } catch {
    const map = readLsMap(`${LS_ANSWERS_PREFIX}${aid}`);
    return map[qid] || null;
  }
}

async function putAnswerRecordRaw(record) {
  try {
    const db = await openDb();
    await new Promise((resolve, reject) => {
      const tx = db.transaction(ANSWERS_STORE, 'readwrite');
      const req = tx.objectStore(ANSWERS_STORE).put(record);
      req.onsuccess = () => resolve();
      req.onerror = () => reject(req.error);
    });
  } catch {
    const key = `${LS_ANSWERS_PREFIX}${record.attemptId}`;
    const map = readLsMap(key);
    map[record.questionId] = record;
    writeLsMap(key, map);
  }
  return record;
}

/**
 * Save a student's latest answer locally BEFORE attempting network sync.
 * Always increments revision & monotonic timestamp so newer edits never lose to older in-flight PUTs.
 */
export async function saveLocalAnswer(attemptId, payload, { pendingSync = true } = {}) {
  const existing = await getAnswerRecord(attemptId, payload.questionId);
  const nextRevision = (existing?.revision || 0) + 1;
  const nextTs = nextMonotonicTimestamp(
    Math.max(existing?.clientUpdatedAtMs || 0, payload.clientUpdatedAtMs || 0)
  );
  const record = normalizeAnswerRecord(attemptId, {
    ...payload,
    revision: nextRevision,
    clientUpdatedAtMs: nextTs,
    pendingSync,
    lastSyncedRevision: pendingSync ? (existing?.lastSyncedRevision || 0) : nextRevision
  });
  return putAnswerRecordRaw(record);
}

/**
 * Seed a server-authoritative answer into local backup ONLY when local does not hold a newer pending edit.
 */
export async function cacheServerAnswer(attemptId, serverQuestion) {
  if (!serverQuestion || serverQuestion.questionId == null) return null;
  const hasAnswer =
    serverQuestion.selectedOptionId != null ||
    (Array.isArray(serverQuestion.selectedOptionIds) && serverQuestion.selectedOptionIds.length > 0) ||
    typeof serverQuestion.submittedBooleanAnswer === 'boolean' ||
    (typeof serverQuestion.submittedTextAnswer === 'string' && serverQuestion.submittedTextAnswer.trim().length > 0) ||
    Boolean(serverQuestion.markedForReview);
  if (!hasAnswer) return null;

  const existing = await getAnswerRecord(attemptId, serverQuestion.questionId);
  const serverTs = Number(serverQuestion.clientUpdatedAtMs) || 0;
  if (existing && existing.pendingSync && (existing.clientUpdatedAtMs || 0) >= serverTs) {
    return existing;
  }
  const record = normalizeAnswerRecord(attemptId, {
    questionId: serverQuestion.questionId,
    selectedOptionId: serverQuestion.selectedOptionId ?? null,
    selectedOptionIds: serverQuestion.selectedOptionIds ?? [],
    submittedTextAnswer: serverQuestion.submittedTextAnswer ?? null,
    submittedBooleanAnswer: serverQuestion.submittedBooleanAnswer ?? null,
    markedForReview: Boolean(serverQuestion.markedForReview),
    clientUpdatedAtMs: serverTs || Date.now(),
    revision: existing ? Math.max(existing.revision, 1) : 1,
    pendingSync: false,
    lastSyncedRevision: existing ? Math.max(existing.revision, 1) : 1
  });
  return putAnswerRecordRaw(record);
}

/**
 * Race-safe acknowledgement: ONLY marks pendingSync = false if no newer local revision was saved
 * while the HTTP PUT request was in flight.
 */
export async function markAnswerSynced(attemptId, questionId, syncedRevision, serverAckTs = null) {
  const current = await getAnswerRecord(attemptId, questionId);
  if (!current) return { cleared: true, hasNewerPending: false };
  if (current.revision > syncedRevision) {
    return { cleared: false, hasNewerPending: true };
  }
  const updated = {
    ...current,
    pendingSync: false,
    lastSyncedRevision: syncedRevision,
    clientUpdatedAtMs: Math.max(Number(current.clientUpdatedAtMs) || 0, Number(serverAckTs) || 0),
    updatedAtIso: new Date().toISOString()
  };
  await putAnswerRecordRaw(updated);
  return { cleared: true, hasNewerPending: false };
}

/**
 * One-time migration from legacy localStorage pending queue into IndexedDB.
 */
export async function migrateLegacyLocalStorageQueue(attemptId) {
  const legacyKey = `${LEGACY_QUEUE_PREFIX}${attemptId}`;
  const legacy = readLsMap(legacyKey);
  const entries = Object.entries(legacy);
  if (entries.length === 0) return 0;
  let migrated = 0;
  for (const [, payload] of entries) {
    if (payload && payload.questionId != null) {
      await saveLocalAnswer(attemptId, payload, { pendingSync: true });
      migrated += 1;
    }
  }
  try {
    localStorage.removeItem(legacyKey);
  } catch {
    // Ignore
  }
  return migrated;
}

/**
 * Merge authoritative server questions with local IndexedDB records.
 * Pure helper (unit-testable): NEVER overwrites a newer server answer with an older local record.
 */
export function mergeServerAndLocalAnswers(serverQuestions, localRecords) {
  const localByQid = new Map();
  for (const rec of localRecords || []) {
    if (rec && rec.questionId != null) {
      localByQid.set(String(rec.questionId), rec);
    }
  }
  const mergedPending = [];
  const questions = (serverQuestions || []).map((q) => {
    const local = localByQid.get(String(q.questionId));
    if (!local || !local.pendingSync) return q;
    const serverTs = Number(q.clientUpdatedAtMs) || 0;
    const localTs = Number(local.clientUpdatedAtMs) || 0;
    // Never overwrite a strictly newer server answer with an older queued offline record
    if (serverTs > 0 && localTs < serverTs) {
      return q;
    }
    mergedPending.push(local);
    return {
      ...q,
      selectedOptionId: local.selectedOptionId ?? null,
      selectedOptionIds: Array.isArray(local.selectedOptionIds) ? local.selectedOptionIds : [],
      submittedTextAnswer: local.submittedTextAnswer ?? null,
      submittedBooleanAnswer:
        typeof local.submittedBooleanAnswer === 'boolean' ? local.submittedBooleanAnswer : null,
      markedForReview: Boolean(local.markedForReview),
      clientUpdatedAtMs: localTs
    };
  });
  return { questions, mergedPending };
}

export async function cacheActiveSession(sessionObj) {
  if (!sessionObj || sessionObj.attemptId == null || sessionObj.status !== 'IN_PROGRESS') return;
  const record = {
    attemptId: String(sessionObj.attemptId),
    cachedAtMs: Date.now(),
    session: {
      attemptId: sessionObj.attemptId,
      examinationId: sessionObj.examinationId,
      examCode: sessionObj.examCode,
      examTitle: sessionObj.examTitle,
      instructions: sessionObj.instructions,
      studentId: sessionObj.studentId,
      studentCode: sessionObj.studentCode,
      studentName: sessionObj.studentName,
      status: sessionObj.status,
      durationMinutes: sessionObj.durationMinutes,
      totalMarks: sessionObj.totalMarks,
      startedAt: sessionObj.startedAt,
      expiresAt: sessionObj.expiresAt,
      remainingSeconds: sessionObj.remainingSeconds,
      tabSwitchCount: sessionObj.tabSwitchCount,
      violationCount: sessionObj.violationCount,
      maxWarnings: sessionObj.maxWarnings,
      requireScreenShare: sessionObj.requireScreenShare,
      questions: sessionObj.questions || []
    }
  };
  try {
    const db = await openDb();
    await new Promise((resolve, reject) => {
      const tx = db.transaction(SESSIONS_STORE, 'readwrite');
      const req = tx.objectStore(SESSIONS_STORE).put(record);
      req.onsuccess = () => resolve();
      req.onerror = () => reject(req.error);
    });
  } catch {
    try {
      localStorage.setItem(`${LS_SESSION_PREFIX}${record.attemptId}`, JSON.stringify(record));
    } catch {
      // Ignore storage quota errors
    }
  }
}

export async function getCachedSession(attemptId) {
  const aid = String(attemptId);
  try {
    const db = await openDb();
    return await new Promise((resolve, reject) => {
      const tx = db.transaction(SESSIONS_STORE, 'readonly');
      const req = tx.objectStore(SESSIONS_STORE).get(aid);
      req.onsuccess = () => resolve(req.result || null);
      req.onerror = () => reject(req.error);
    });
  } catch {
    try {
      const raw = localStorage.getItem(`${LS_SESSION_PREFIX}${aid}`);
      return raw ? JSON.parse(raw) : null;
    } catch {
      return null;
    }
  }
}

/**
 * Clear local offline data ONLY after backend confirms finalization (SUBMITTED / AUTO_SUBMITTED / TERMINATED).
 */
export async function clearAttemptLocalData(attemptId) {
  const aid = String(attemptId);
  try {
    const db = await openDb();
    await new Promise((resolve, reject) => {
      const tx = db.transaction([ANSWERS_STORE, SESSIONS_STORE], 'readwrite');
      const idx = tx.objectStore(ANSWERS_STORE).index('byAttempt');
      const req = idx.openKeyCursor(IDBKeyRange.only(aid));
      req.onsuccess = () => {
        const cursor = req.result;
        if (cursor) {
          tx.objectStore(ANSWERS_STORE).delete(cursor.primaryKey);
          cursor.continue();
        }
      };
      tx.objectStore(SESSIONS_STORE).delete(aid);
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error);
    });
  } catch {
    // Ignore IDB errors and still clear fallback keys
  }
  try {
    localStorage.removeItem(`${LS_ANSWERS_PREFIX}${aid}`);
    localStorage.removeItem(`${LS_SESSION_PREFIX}${aid}`);
    localStorage.removeItem(`${LEGACY_QUEUE_PREFIX}${aid}`);
  } catch {
    // Ignore
  }
}

export function buildAnswerRequestPayload(record) {
  return {
    questionId: Number(record.questionId),
    selectedOptionId: record.selectedOptionId ?? null,
    selectedOptionIds: Array.isArray(record.selectedOptionIds) ? record.selectedOptionIds : [],
    submittedTextAnswer: record.submittedTextAnswer ?? null,
    submittedBooleanAnswer:
      typeof record.submittedBooleanAnswer === 'boolean' ? record.submittedBooleanAnswer : null,
    markedForReview: Boolean(record.markedForReview),
    clientUpdatedAtMs: Number(record.clientUpdatedAtMs) || Date.now()
  };
}
