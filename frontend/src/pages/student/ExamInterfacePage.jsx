import React, { useEffect, useRef, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import {
  AlertTriangle,
  Battery,
  BatteryCharging,
  BatteryLow,
  BatteryWarning,
  Bookmark,
  Camera,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  Clock,
  Info,
  Maximize2,
  Mic,
  Monitor,
  RefreshCw,
  Send,
  ShieldAlert,
  ShieldCheck,
  Wifi,
  WifiOff
} from 'lucide-react';
import { api } from '../../api/client';
import { createProctoringSocket } from '../../api/websocket';
import { useProctoringStreams } from '../../context/ProctoringStreamContext';
import { useBatteryStatus } from '../../hooks/useBatteryStatus';
import { useNetworkMonitor } from '../../hooks/useNetworkMonitor';
import { startAudioLevelMonitor } from '../../utils/audioMonitor';
import { getStudentAlertContent } from '../../utils/studentAlerts';
import {
  buildAnswerRequestPayload,
  cacheActiveSession,
  cacheServerAnswer,
  clearAttemptLocalData,
  getAttemptAnswers,
  getCachedSession,
  getPendingAnswers,
  markAnswerSynced,
  mergeServerAndLocalAnswers,
  migrateLegacyLocalStorageQueue,
  saveLocalAnswer
} from '../../utils/examAnswerStore';
import StatusBadge from '../../components/StatusBadge';
import SubmissionSummaryCard, { formatAlertTimestamp } from '../../components/SubmissionSummaryCard';
import MathText from '../../components/MathText';
import OptionContent from '../../components/OptionContent';
import QuestionImage from '../../components/QuestionImage';
import {
  acquireExamLockdown,
  getLockdownCapabilities,
  isEditableElement,
  isFullscreenActive,
  lockEscapeKey,
  releaseExamLockdown
} from '../../utils/fullscreenLock';

function formatSeconds(sec) {
  const s = Math.max(0, Math.floor(sec));
  const hrs = Math.floor(s / 3600);
  const mins = Math.floor((s % 3600) / 60);
  const rem = s % 60;
  return [hrs, mins, rem].map((v) => String(v).padStart(2, '0')).join(':');
}

export function isQuestionAnswered(q) {
  if (!q) return false;
  if (q.selectedOptionId != null) return true;
  if (Array.isArray(q.selectedOptionIds) && q.selectedOptionIds.length > 0) return true;
  if (q.submittedBooleanAnswer === true || q.submittedBooleanAnswer === false) return true;
  if (typeof q.submittedTextAnswer === 'string' && q.submittedTextAnswer.trim().length > 0) return true;
  return false;
}

export default function ExamInterfacePage() {
  const { attemptId } = useParams();
  const navigate = useNavigate();
  const {
    cameraStreamRef,
    micStreamRef,
    screenStreamRef,
    micNoiseBaselineRef,
    cameraActive,
    micActive,
    screenActive,
    screenShareSessionToken,
    screenShareStatus,
    updateScreenShareSession,
    setCameraActive,
    setMicActive,
    setScreenActive,
    setScreenStream,
    stopAllStreams
  } = useProctoringStreams();

  const [session, setSession] = useState(null);
  const [questions, setQuestions] = useState([]);
  const [currentIdx, setCurrentIdx] = useState(0);
  const [remainingSeconds, setRemainingSeconds] = useState(0);
  const [saveState, setSaveState] = useState('Saved'); // Saving | Saved | Save failed | Retrying
  const [showInstructions, setShowInstructions] = useState(false);
  const [showConfirmSubmit, setShowConfirmSubmit] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [alertBanner, setAlertBanner] = useState('');
  const [infoBanner, setInfoBanner] = useState('');
  const infoBannerTimerRef = useRef(null);
  const [activeRedAlert, setActiveRedAlert] = useState(null); // { code, group, title, message, severity, extraCount, occurredAt, updatedAt, items }
  const alertHoldTimerRef = useRef(null);
  const autoSubmitFetchRef = useRef(false);
  const maxWarnings = session?.maxWarnings || 5;
  const [tabSwitchCount, setTabSwitchCount] = useState(0);
  const [warningCount, setWarningCount] = useState(0);
  const [fullscreenLost, setFullscreenLost] = useState(false);
  const [isFullscreen, setIsFullscreen] = useState(() => isFullscreenActive());
  const [keyboardLocked, setKeyboardLocked] = useState(false);
  const keyboardLockedRef = useRef(false);
  const [lockdownCapabilities] = useState(() => getLockdownCapabilities());
  const wasFullscreenRef = useRef(isFullscreenActive());
  keyboardLockedRef.current = keyboardLocked;
  const [duplicateSessionDetected, setDuplicateSessionDetected] = useState(false);
  const [recoveryNotice, setRecoveryNotice] = useState('');
  const [pendingSyncCount, setPendingSyncCount] = useState(0);
  const MAX_WARNINGS = maxWarnings;
  const [resumingShare, setResumingShare] = useState(false);
  const [error, setError] = useState('');
  const [audioEnvStatus, setAudioEnvStatus] = useState('MICROPHONE INACTIVE'); // QUIET | DISTURBANCE DETECTED | MICROPHONE INACTIVE
  const micMonitorStopRef = useRef(null);
  const [aiTelemetry, setAiTelemetry] = useState({
    aiServiceStatus: 'INITIALIZING',
    faceCount: null,
    faceStatus: 'PENDING',
    phoneDetected: false,
    phoneConfidence: null,
    phoneDetectionStatus: 'NO_PHONE',
    additionalPersonDetected: false,
    gazeDirection: 'UNKNOWN',
    gazeInfo: null,
    headPoseDirection: 'UNKNOWN',
    headPose: null,
    moduleStatuses: {
      faceDetection: 'INITIALIZING',
      phoneDetection: 'INITIALIZING',
      eyeGaze: 'INITIALIZING',
      headPose: 'INITIALIZING'
    },
    lastLatencyMs: null,
    inferenceDurationMs: null
  });
  const [isFinalizing, setIsFinalizing] = useState(false);

  const previewVideoRef = useRef(null);
  const autoSubmittedRef = useRef(false);
  const hiddenSinceRef = useRef(null);
  const pendingSaveSeqRef = useRef(0);
  const textDebounceRef = useRef(null);
  const syncInFlightRef = useRef(false);
  const syncQueuedAgainRef = useRef(false);
  const loadedOfflineRef = useRef(false);
  const latestSessionRef = useRef(null);
  const inNetworkOutageRef = useRef(false);
  const networkRecoveryUntilRef = useRef(0);
  const hiddenDuringOutageRef = useRef(false);
  const fsExitReportedRef = useRef(false);
  const poseInFlightRef = useRef(false);
  const isNetworkRecoveryExempt = () =>
    Boolean(
      inNetworkOutageRef.current ||
      hiddenDuringOutageRef.current ||
      Date.now() < networkRecoveryUntilRef.current ||
      networkRef.current?.status === 'DISCONNECTED' ||
      (typeof navigator !== 'undefined' && !navigator.onLine)
    );
  const aiInFlightRef = useRef(false);
  const aiFailuresRef = useRef(0);
  const lastAiSuccessAtRef = useRef(null);
  const monitoringStartedAtRef = useRef(null);
  const monitoringActiveRef = useRef(true);
  const aiIntervalRef = useRef(null);
  const heartbeatIntervalRef = useRef(null);
  const lastRestrictionViolationRef = useRef({});
  const seenEventIdsRef = useRef(new Set());
  const applyAuthoritativeWarningCount = (serverCount, eventId = null) => {
    if (eventId && seenEventIdsRef.current.has(eventId)) return;
    if (eventId) seenEventIdsRef.current.add(eventId);
    if (typeof serverCount === 'number' && Number.isFinite(serverCount)) {
      setWarningCount((prev) => Math.max(prev, serverCount));
    }
  };
  const batteryRef = useRef(null);
  const networkRef = useRef(null);
  const tabIdRef = useRef(`${Date.now()}-${Math.random().toString(36).slice(2, 8)}`);

  const refreshPendingCount = async () => {
    try {
      const pending = await getPendingAnswers(attemptId);
      setPendingSyncCount(pending.length);
      return pending;
    } catch {
      return [];
    }
  };

  const reportViolationRateLimited = (type, severity, description, cooldownMs = 6000) => {
    if (!session || session.status !== 'IN_PROGRESS') return;
    const now = Date.now();
    const last = lastRestrictionViolationRef.current[type] || 0;
    if (now - last < cooldownMs) return;
    lastRestrictionViolationRef.current[type] = now;
    const eventId = `ui:${session.attemptId}:${type}:${now}:${Math.random().toString(36).slice(2, 8)}`;
    api
      .post('/violations', {
        attemptId: session.attemptId,
        studentId: session.studentId,
        examinationId: session.examinationId,
        violationType: type,
        severity,
        source: 'BROWSER_TELEMETRY',
        description,
        eventId
      })
      .then((res) => {
        const d = res.data?.data;
        if (d && typeof d.totalWarningCount === 'number' && !d.duplicate) {
          applyAuthoritativeWarningCount(d.totalWarningCount, d.eventId || eventId);
        }
      })
      .catch(() => {});
  };

  const battery = useBatteryStatus();
  batteryRef.current = battery;

  const syncPendingAnswers = async ({ silent = false } = {}) => {
    if (syncInFlightRef.current) {
      syncQueuedAgainRef.current = true;
      return { synced: 0, remaining: pendingSyncCount };
    }
    syncInFlightRef.current = true;
    let synced = 0;
    let remainingCount = 0;
    try {
      do {
        syncQueuedAgainRef.current = false;
        const pending = await getPendingAnswers(attemptId);
        if (pending.length === 0) {
          setPendingSyncCount(0);
          setSaveState('Saved');
          remainingCount = 0;
          break;
        }
        setPendingSyncCount(pending.length);
        setSaveState(`Syncing (${pending.length})`);
        let networkError = false;
        for (const rec of pending) {
          const payload = buildAnswerRequestPayload(rec);
          try {
            const res = await api.put(`/exam-attempts/${attemptId}/answer`, payload, { timeout: 10000 });
            const respData = res.data?.data || {};
            const ack = await markAnswerSynced(
              attemptId,
              rec.questionId,
              rec.revision,
              respData.clientUpdatedAtMs ?? rec.clientUpdatedAtMs
            );
            if (ack.cleared) synced += 1;
            if (ack.hasNewerPending) syncQueuedAgainRef.current = true;
            if (typeof respData.remainingSeconds === 'number') {
              setRemainingSeconds(respData.remainingSeconds);
            }
          } catch (err) {
            const httpStatus = err?.response?.status;
            const msg = String(err?.message || '').toLowerCase();
            if (httpStatus === 409 || msg.includes('already closed')) {
              applyFinalizedSession({ status: 'SUBMITTED' });
              return { synced, remaining: 0 };
            }
            if (httpStatus === 400 && msg.includes('deadline')) {
              setSaveState('Save failed');
              setError(err.message);
              return { synced, remaining: pending.length };
            }
            networkError = true;
            break;
          }
        }
        const stillPending = await getPendingAnswers(attemptId);
        remainingCount = stillPending.length;
        setPendingSyncCount(remainingCount);
        if (remainingCount === 0) {
          setSaveState('Saved');
        } else if (networkError) {
          setSaveState('Saved locally (Offline)');
          break;
        } else {
          setSaveState('Retrying');
        }
      } while (syncQueuedAgainRef.current);

      if (synced > 0 && remainingCount === 0 && !silent) {
        setRecoveryNotice(`Connection restored — ${synced} answer(s) synced safely.`);
      }
      return { synced, remaining: remainingCount };
    } finally {
      syncInFlightRef.current = false;
    }
  };

  const reconcileSessionAfterReconnect = async () => {
    try {
      const res = await api.get(`/exam-attempts/${attemptId}`, { timeout: 8000 });
      const s = res.data?.data;
      if (!s) return;
      if (s.status !== 'IN_PROGRESS') {
        await clearAttemptLocalData(attemptId);
        applyFinalizedSession(s);
        return;
      }
      loadedOfflineRef.current = false;
      setSession(s);
      latestSessionRef.current = s;
      setRemainingSeconds(s.remainingSeconds ?? 0);
      setWarningCount(s.violationCount ?? 0);
      await cacheActiveSession(s);
      const localRecs = await getAttemptAnswers(attemptId);
      const { questions: mergedQs } = mergeServerAndLocalAnswers(s.questions || [], localRecs);
      setQuestions(mergedQs);
      await syncPendingAnswers();
    } catch {
      // Server still unreachable; keep working locally without interrupting the exam
    }
  };

  const sendTelemetrySnapshot = (extra = {}) => {
    if (!session || session.status !== 'IN_PROGRESS' || !monitoringActiveRef.current) return;
    const liveTrack = screenStreamRef.current?.getVideoTracks?.()?.[0];
    const trackAlive = Boolean(liveTrack && liveTrack.readyState === 'live');
    const b = batteryRef.current;
    const n = networkRef.current;
    api
      .patch(`/exam-attempts/${session.attemptId}/telemetry`, {
        cameraActive,
        microphoneActive: micActive,
        screenShareActive: trackAlive,
        batteryPercent: b?.supported ? b.level : null,
        batteryCharging: b?.supported ? b.charging : null,
        batteryApiAvailable: Boolean(b?.supported),
        latencyMs: n?.latencyMs ?? null,
        connectionType: n?.effectiveType || n?.connectionType || null,
        ...extra
      })
      .catch(() => {});
  };

  const network = useNetworkMonitor({
    active: Boolean(session && session.status === 'IN_PROGRESS'),
    pingIntervalMs: 15000,
    onStateTransition: ({ prev, next, at, latencyMs, effectiveType, connectionType }) => {
      if (next === 'DISCONNECTED') {
        // Verified Wi-Fi/internet loss: exempt ONLY fullscreen-exit & tab-switch recovery events
        // while keeping phone, face, head-pose, multi-person, and mic detectors running.
        inNetworkOutageRef.current = true;
        refreshPendingCount().then((pending) => {
          setSaveState(pending.length > 0 ? 'Saved locally (Offline)' : 'Offline · Ready to save');
        });
        setAlertBanner('');
      } else if (next === 'CONNECTED' && prev === 'DISCONNECTED') {
        inNetworkOutageRef.current = false;
        // Allow 20s to close Wi-Fi settings, return to the tab, and re-enter fullscreen without violation
        networkRecoveryUntilRef.current = Date.now() + 20000;
        sendTelemetrySnapshot({
          networkEvent: 'RECONNECTED',
          eventTimestamp: at,
          latencyMs,
          connectionType: effectiveType || connectionType || null
        });
        if (loadedOfflineRef.current) {
          reconcileSessionAfterReconnect();
        } else {
          syncPendingAnswers();
        }
        setAlertBanner('');
      } else if (next === 'UNSTABLE') {
        // Distinguish temporary latency from disconnect — do not interrupt or penalize the student
        sendTelemetrySnapshot({
          networkEvent: 'HIGH_LATENCY',
          eventTimestamp: at,
          latencyMs,
          connectionType: effectiveType || connectionType || null
        });
      }
    }
  });
  networkRef.current = network;

  // Periodic background sync retry when pending answers exist and connection appears available
  useEffect(() => {
    if (!session || session.status !== 'IN_PROGRESS' || pendingSyncCount === 0) return undefined;
    if (network.status === 'DISCONNECTED') return undefined;
    const retry = setInterval(() => {
      if (!syncInFlightRef.current) {
        if (loadedOfflineRef.current) {
          reconcileSessionAfterReconnect();
        } else {
          syncPendingAnswers({ silent: true });
        }
      }
    }, 10000);
    return () => clearInterval(retry);
  }, [session?.attemptId, session?.status, pendingSyncCount, network.status]);

  useEffect(() => {
    if (!session || session.status !== 'IN_PROGRESS' || !battery.supported) return;
    sendTelemetrySnapshot();
  }, [battery.charging, battery.severity, session?.attemptId]);

  // Duplicate session tab detection via BroadcastChannel + localStorage heartbeat
  useEffect(() => {
    if (!session || session.status !== 'IN_PROGRESS') return;
    const channelName = `uniproctor_exam_session_${attemptId}`;
    const lockKey = `uniproctor_exam_lock_${attemptId}`;
    let bc = null;

    const claimLock = () => {
      try {
        localStorage.setItem(lockKey, JSON.stringify({ tabId: tabIdRef.current, at: Date.now() }));
      } catch {
        // ignore
      }
    };

    try {
      const existingRaw = localStorage.getItem(lockKey);
      if (existingRaw) {
        const parsed = JSON.parse(existingRaw);
        if (parsed.tabId !== tabIdRef.current && Date.now() - Number(parsed.at || 0) < 12000) {
          setDuplicateSessionDetected(true);
          setAlertBanner('Duplicate examination session detected in another browser tab!');
          reportViolationRateLimited(
            'DUPLICATE_SESSION_ATTEMPT',
            'HIGH',
            'Student opened the active examination in more than one browser tab.',
            15000
          );
        }
      }
    } catch {
      // ignore
    }
    claimLock();
    const lockTimer = setInterval(claimLock, 4000);

    if (typeof BroadcastChannel !== 'undefined') {
      bc = new BroadcastChannel(channelName);
      bc.postMessage({ type: 'PING_SESSION', tabId: tabIdRef.current });
      bc.onmessage = (ev) => {
        if (ev?.data?.tabId && ev.data.tabId !== tabIdRef.current) {
          setDuplicateSessionDetected(true);
          setAlertBanner('Duplicate examination session detected! Close the extra tab immediately.');
          reportViolationRateLimited(
            'DUPLICATE_SESSION_ATTEMPT',
            'HIGH',
            'BroadcastChannel detected concurrent open tab for the same attempt.',
            15000
          );
          if (ev.data.type === 'PING_SESSION') {
            bc.postMessage({ type: 'SESSION_EXISTS', tabId: tabIdRef.current });
          }
        }
      };
    }

    return () => {
      clearInterval(lockTimer);
      bc?.close();
      try {
        const cur = JSON.parse(localStorage.getItem(lockKey) || '{}');
        if (cur.tabId === tabIdRef.current) localStorage.removeItem(lockKey);
      } catch {
        // ignore
      }
    };
  }, [session?.attemptId, session?.status, attemptId]);

  const showInfoBanner = (message, durationMs = 4500) => {
    if (infoBannerTimerRef.current) {
      clearTimeout(infoBannerTimerRef.current);
      infoBannerTimerRef.current = null;
    }
    setInfoBanner(message);
    infoBannerTimerRef.current = setTimeout(() => {
      infoBannerTimerRef.current = null;
      setInfoBanner('');
    }, durationMs);
  };

  // Browser navigation, right-click, copy/paste/cut, external links, and back-button restrictions
  useEffect(() => {
    if (!session || session.status !== 'IN_PROGRESS') return;

    const CLIPBOARD_MSG = 'Copying and pasting are disabled during this examination.';

    const onContextMenu = (e) => {
      e.preventDefault();
      // Informational restriction only — NEVER creates a violation or increments warnings
      showInfoBanner(CLIPBOARD_MSG);
    };

    const onClipboard = (e) => {
      e.preventDefault();
      // Informational restriction only — NEVER creates a violation or increments warnings
      showInfoBanner(CLIPBOARD_MSG);
    };

    const onKeyDown = (e) => {
      const ctrl = e.ctrlKey || e.metaKey;
      const alt = e.altKey;
      const shift = e.shiftKey;
      const key = String(e.key || '').toLowerCase();
      const code = String(e.code || '');
      const editable = isEditableElement(e.target);

      // Capture Escape when Keyboard Lock holds it so single taps stay in fullscreen without false violation spam
      if (key === 'escape' || code === 'Escape') {
        e.preventDefault();
        e.stopPropagation();
        showInfoBanner(
          keyboardLockedRef.current
            ? 'Escape key is locked during the examination.'
            : 'Please remain in fullscreen mode during the examination.'
        );
        return;
      }

      if (ctrl && ['c', 'v', 'x'].includes(key) && !editable) {
        e.preventDefault();
        // Informational restriction only — NEVER creates a violation or increments warnings
        showInfoBanner(CLIPBOARD_MSG);
        return;
      }
      if (ctrl && shift && ['i', 'j', 'c'].includes(key)) {
        e.preventDefault();
        showInfoBanner('Developer shortcuts are disabled during this examination.');
        return;
      }
      if (ctrl && ['r', 'l', 't', 'n', 'w', 'p', 's', 'u'].includes(key)) {
        e.preventDefault();
        showInfoBanner('Browser navigation shortcuts are disabled during this examination.');
        return;
      }
      if (alt && (key === 'arrowleft' || key === 'arrowright')) {
        e.preventDefault();
        showInfoBanner('Browser history navigation is disabled during this examination.');
        return;
      }
      if (e.key === 'F5' || e.key === 'F11' || e.key === 'F12') {
        e.preventDefault();
        showInfoBanner('Reload, fullscreen toggle, and developer shortcuts are disabled during this examination.');
      }
    };

    const onLinkClick = (e) => {
      const anchor = e.target?.closest?.('a[href]');
      if (!anchor) return;
      const href = anchor.getAttribute('href') || '';
      if (href.startsWith('http://') || href.startsWith('https://') || anchor.getAttribute('target') === '_blank') {
        e.preventDefault();
        showInfoBanner('Opening external links is disabled during this examination.');
      }
    };

    window.history.pushState({ examLock: true }, '', window.location.href);
    const onPopState = () => {
      if (monitoringActiveRef.current && session.status === 'IN_PROGRESS') {
        window.history.pushState({ examLock: true }, '', window.location.href);
        showInfoBanner('Please remain on the examination page until you submit.');
      }
    };

    const onBeforeUnloadWarn = (e) => {
      if (monitoringActiveRef.current && session.status === 'IN_PROGRESS' && !autoSubmittedRef.current) {
        e.preventDefault();
        e.returnValue = 'Your examination is still in progress.';
        return e.returnValue;
      }
      return undefined;
    };

    document.addEventListener('contextmenu', onContextMenu);
    document.addEventListener('copy', onClipboard, true);
    document.addEventListener('cut', onClipboard, true);
    document.addEventListener('paste', onClipboard, true);
    document.addEventListener('keydown', onKeyDown, true);
    document.addEventListener('click', onLinkClick, true);
    window.addEventListener('popstate', onPopState);
    window.addEventListener('beforeunload', onBeforeUnloadWarn);

    return () => {
      document.removeEventListener('contextmenu', onContextMenu);
      document.removeEventListener('copy', onClipboard, true);
      document.removeEventListener('cut', onClipboard, true);
      document.removeEventListener('paste', onClipboard, true);
      document.removeEventListener('keydown', onKeyDown, true);
      document.removeEventListener('click', onLinkClick, true);
      window.removeEventListener('popstate', onPopState);
      window.removeEventListener('beforeunload', onBeforeUnloadWarn);
      if (infoBannerTimerRef.current) {
        clearTimeout(infoBannerTimerRef.current);
        infoBannerTimerRef.current = null;
      }
    };
  }, [session?.attemptId, session?.status]);

  const shutdownProctoring = () => {
    monitoringActiveRef.current = false;
    if (aiIntervalRef.current) {
      clearInterval(aiIntervalRef.current);
      aiIntervalRef.current = null;
    }
    if (heartbeatIntervalRef.current) {
      clearInterval(heartbeatIntervalRef.current);
      heartbeatIntervalRef.current = null;
    }
    if (textDebounceRef.current) {
      clearTimeout(textDebounceRef.current);
      textDebounceRef.current = null;
    }
    if (micMonitorStopRef.current) {
      micMonitorStopRef.current();
      micMonitorStopRef.current = null;
    }
    if (previewVideoRef.current) {
      previewVideoRef.current.srcObject = null;
    }
    stopAllStreams();
    setKeyboardLocked(false);
    releaseExamLockdown({ exitFs: true });
  };

  useEffect(() => {
    let active = true;
    const loadSession = async () => {
      try {
        await migrateLegacyLocalStorageQueue(attemptId);
        const res = await api.get(`/exam-attempts/${attemptId}`, { timeout: 10000 });
        if (!active) return;
        const s = res.data?.data;
        loadedOfflineRef.current = false;
        setSession(s);
        latestSessionRef.current = s;
        setRemainingSeconds(s.remainingSeconds ?? 0);
        setTabSwitchCount(s.tabSwitchCount ?? 0);
        setWarningCount(s.violationCount ?? 0);
        if (s.screenShareSessionToken && !screenShareSessionToken) {
          updateScreenShareSession(s.screenShareSessionToken, s.screenShareStatus || 'NOT_STARTED');
        }
        if (s.status !== 'IN_PROGRESS') {
          setQuestions([]);
          await clearAttemptLocalData(attemptId);
          shutdownProctoring();
          return;
        }
        await cacheActiveSession(s);
        for (const sq of s.questions || []) {
          await cacheServerAnswer(attemptId, sq);
        }
        const localRecs = await getAttemptAnswers(attemptId);
        const { questions: mergedQs, mergedPending } = mergeServerAndLocalAnswers(s.questions || [], localRecs);
        setQuestions(mergedQs);
        setPendingSyncCount(mergedPending.length);
        if (mergedPending.length > 0) {
          setSaveState(`Syncing (${mergedPending.length})`);
          setTimeout(() => syncPendingAnswers(), 400);
        } else {
          setSaveState('Saved');
        }
        monitoringActiveRef.current = true;
        if (isFullscreenActive()) {
          wasFullscreenRef.current = true;
          setIsFullscreen(true);
          setFullscreenLost(false);
          lockEscapeKey().then((kb) => setKeyboardLocked(Boolean(kb.locked)));
        } else {
          wasFullscreenRef.current = false;
          setIsFullscreen(false);
          setKeyboardLocked(false);
          acquireExamLockdown({ requireFullscreen: false }).then((lockRes) => {
            if (!active) return;
            setIsFullscreen(lockRes.fullscreenActive);
            setKeyboardLocked(lockRes.keyboardLocked);
            wasFullscreenRef.current = lockRes.fullscreenActive;
            setFullscreenLost(!lockRes.fullscreenActive);
          });
        }
      } catch (err) {
        if (!active) return;
        const httpStatus = err?.response?.status;
        if (httpStatus && httpStatus >= 400 && httpStatus < 500) {
          setError(err.message || 'Unable to access examination session.');
          return;
        }
        const cached = await getCachedSession(attemptId);
        if (cached?.session && cached.session.status === 'IN_PROGRESS') {
          const s = cached.session;
          loadedOfflineRef.current = true;
          const localRecs = await getAttemptAnswers(attemptId);
          const { questions: mergedQs, mergedPending } = mergeServerAndLocalAnswers(s.questions || [], localRecs);
          const localByQid = new Map(localRecs.map((r) => [String(r.questionId), r]));
          const recoveredQs = mergedQs.map((q) => {
            const loc = localByQid.get(String(q.questionId));
            if (!loc) return q;
            const sTs = Number(q.clientUpdatedAtMs) || 0;
            const lTs = Number(loc.clientUpdatedAtMs) || 0;
            if (sTs > 0 && lTs < sTs) return q;
            return {
              ...q,
              selectedOptionId: loc.selectedOptionId ?? null,
              selectedOptionIds: Array.isArray(loc.selectedOptionIds) ? loc.selectedOptionIds : [],
              submittedTextAnswer: loc.submittedTextAnswer ?? null,
              submittedBooleanAnswer:
                typeof loc.submittedBooleanAnswer === 'boolean' ? loc.submittedBooleanAnswer : null,
              markedForReview: Boolean(loc.markedForReview),
              clientUpdatedAtMs: lTs
            };
          });
          setSession(s);
          latestSessionRef.current = s;
          setQuestions(recoveredQs);
          const estRemaining = s.expiresAt
            ? Math.max(0, Math.round((new Date(s.expiresAt).getTime() - Date.now()) / 1000))
            : s.remainingSeconds ?? 0;
          setRemainingSeconds(estRemaining);
          setTabSwitchCount(s.tabSwitchCount ?? 0);
          setWarningCount(s.violationCount ?? 0);
          setPendingSyncCount(mergedPending.length);
          setSaveState(mergedPending.length > 0 ? 'Saved locally (Offline)' : 'Offline · Ready to save');
          monitoringActiveRef.current = true;
        } else {
          setError(err.message || 'Unable to load examination session while offline.');
        }
      }
    };
    loadSession();
    return () => { active = false; };
  }, [attemptId]);

  const showRedAlertNow = (primary, extraCount = 0, items = null, options = {}) => {
    if (alertHoldTimerRef.current) {
      clearTimeout(alertHoldTimerRef.current);
      alertHoldTimerRef.current = null;
    }
    const nowMs = Date.now();
    const mapped = getStudentAlertContent(primary.code || primary.violationType);
    const isConfirmedViolation =
      Boolean(options.confirmed) || mapped.code !== 'POSSIBLE_PHONE_DETECTED';
    const holdUntilMs = isConfirmedViolation ? nowMs + (options.holdMs || 6000) : 0;
    const ts = primary.occurredAt || primary.timestamp || new Date().toISOString();

    setActiveRedAlert((prev) => {
      const preservedHold = Math.max(holdUntilMs, prev?.confirmedHoldUntilMs || 0);
      const rawItems = Array.isArray(items) && items.length > 0
        ? items.map((it) => {
            const c = getStudentAlertContent(it.code || it.violationType);
            return {
              code: c.code,
              group: c.group,
              title: c.title,
              message: c.message,
              occurredAt: it.occurredAt || ts,
              _atMs: it._atMs || nowMs
            };
          })
        : [
            {
              code: mapped.code,
              group: mapped.group,
              title: mapped.title,
              message: mapped.message,
              occurredAt: ts,
              _atMs: nowMs
            },
            ...((prev?.items || []).filter(
              (it) => it.group !== mapped.group && nowMs - (it._atMs || 0) < 6000
            ))
          ];

      // Deduplicate by logical group so multiple technical codes for the same issue never repeat
      const seenGroups = new Set();
      const dedupedItems = [];
      for (const it of rawItems) {
        if (seenGroups.has(it.group)) continue;
        seenGroups.add(it.group);
        dedupedItems.push(it);
        if (dedupedItems.length >= 4) break;
      }

      return {
        code: mapped.code,
        group: mapped.group,
        title: mapped.title,
        message: mapped.message,
        severity: primary.severity || 'HIGH',
        occurredAt: ts,
        extraCount: Math.max(0, dedupedItems.length - 1),
        items: dedupedItems,
        confirmedHoldUntilMs: preservedHold,
        updatedAt: nowMs
      };
    });
  };

  const applyFinalizedSession = (payload) => {
    autoSubmittedRef.current = true;
    shutdownProctoring();
    setSession((prev) => {
      if (!prev) return prev;
      const nextStatus = payload?.status || payload?.attemptStatus || 'AUTO_SUBMITTED';
      return {
        ...prev,
        status: nextStatus,
        submissionReason: payload?.submissionReason || prev.submissionReason,
        submissionSummaryMessage: payload?.submissionSummaryMessage ?? prev.submissionSummaryMessage,
        submittedAt: payload?.submittedAt || prev.submittedAt || new Date().toISOString(),
        violationCount: typeof payload?.violationCount === 'number'
          ? payload.violationCount
          : typeof payload?.totalWarningCount === 'number'
          ? payload.totalWarningCount
          : prev.violationCount,
        maxWarnings: payload?.maxWarnings || prev.maxWarnings || 5,
        violationBreakdown: Array.isArray(payload?.violationBreakdown)
          ? payload.violationBreakdown
          : prev.violationBreakdown,
        violationTimeline: Array.isArray(payload?.violationTimeline)
          ? payload.violationTimeline
          : prev.violationTimeline
      };
    });
    if (!autoSubmitFetchRef.current && (!payload?.violationBreakdown || payload.violationBreakdown.length === 0)) {
      autoSubmitFetchRef.current = true;
      api.get(`/exam-attempts/${attemptId}`).then((res) => {
        const s = res.data?.data;
        if (s && s.status !== 'IN_PROGRESS') {
          setSession(s);
          setWarningCount(s.violationCount ?? 0);
        }
      }).catch(() => {});
    }
  };

  // Real-time WebSocket/STOMP push subscription for instant per-attempt violation alerts & auto-submission
  useEffect(() => {
    if (!session?.attemptId || session.status !== 'IN_PROGRESS') return;
    const disconnect = createProctoringSocket({
      attemptId: session.attemptId,
      onAttemptAlert: (msg) => {
        if (!msg || !monitoringActiveRef.current) return;
        if (msg.type === 'DEADLINE_UPDATED') {
          if (typeof msg.remainingSeconds === 'number' && Number.isFinite(msg.remainingSeconds)) {
            setRemainingSeconds(Math.max(0, Math.floor(msg.remainingSeconds)));
          }
          if (msg.expiresAt) {
            setSession((prev) => (prev ? { ...prev, expiresAt: msg.expiresAt } : prev));
          }
          setInfoBanner('The examination deadline has been updated by Placement Administration.');
          return;
        }
        if (msg.type === 'AUTO_SUBMITTED' || msg.type === 'SUBMITTED') {
          if (typeof msg.totalWarningCount === 'number') {
            applyAuthoritativeWarningCount(msg.totalWarningCount);
          }
          applyFinalizedSession(msg);
          return;
        }
        const evId = msg.eventId || (msg.violationId ? `vid:${msg.violationId}` : null);
        if (typeof msg.totalWarningCount === 'number') {
          applyAuthoritativeWarningCount(msg.totalWarningCount, evId);
        }
        const friendly = getStudentAlertContent(msg.violationType || msg.code);
        showRedAlertNow(
          {
            code: friendly.code,
            severity: msg.severity || 'HIGH',
            occurredAt: msg.occurredAt || new Date().toISOString()
          },
          0,
          null,
          { confirmed: true, holdMs: 6500 }
        );
        if (msg.autoSubmitted) {
          applyFinalizedSession(msg);
        }
      }
    });
    return () => disconnect();
  }, [session?.attemptId, session?.status, attemptId]);

  useEffect(() => {
    const video = previewVideoRef.current;
    if (video && cameraStreamRef.current) {
      if (video.srcObject !== cameraStreamRef.current) {
        video.srcObject = cameraStreamRef.current;
      }
      video.play?.().catch(() => {});
    }
  }, [session?.attemptId, session?.status, cameraActive]);

  // Real-time microphone ambient noise monitoring during active exam (no raw audio recorded or stored)
  useEffect(() => {
    if (!session || session.status !== 'IN_PROGRESS' || !monitoringActiveRef.current) return;
    const stream = micStreamRef?.current;
    if (!stream || !stream.getAudioTracks().some((t) => t.readyState === 'live')) {
      setAudioEnvStatus('MICROPHONE INACTIVE');
      return;
    }

    setAudioEnvStatus('QUIET');
    const stopMonitor = startAudioLevelMonitor({
      stream,
      baselineRms: micNoiseBaselineRef?.current || 0,
      onSample: (sample) => {
        if (!monitoringActiveRef.current) return;
        setAudioEnvStatus(sample.sustainedLoud || sample.noiseLevel === 'LOUD' ? 'DISTURBANCE DETECTED' : 'QUIET');
      },
      onSustainedLoud: ({ rms, thresholdRms, heldMs, occurredAt }) => {
        if (!monitoringActiveRef.current || autoSubmittedRef.current) return;
        setAudioEnvStatus('DISTURBANCE DETECTED');
        // Technical details are persisted ONLY to backend/officer reports; student sees plain message
        const techDesc = `Sustained excessive background noise detected for ${(heldMs / 1000).toFixed(1)}s (relative RMS ${rms.toFixed(3)}, threshold ${thresholdRms.toFixed(3)}).`;
        showRedAlertNow(
          {
            code: 'EXCESSIVE_NOISE_DETECTED',
            severity: 'MEDIUM',
            occurredAt
          },
          0,
          null,
          { confirmed: true, holdMs: 6500 }
        );
        const eventId = `audio:${session.attemptId}:EXCESSIVE_NOISE:${Date.now()}:${Math.random().toString(36).slice(2, 8)}`;
        api.post('/violations', {
          attemptId: session.attemptId,
          studentId: session.studentId,
          examinationId: session.examinationId,
          violationType: 'EXCESSIVE_NOISE_DETECTED',
          severity: 'MEDIUM',
          source: 'BROWSER_TELEMETRY',
          description: techDesc,
          eventId
        }).then((res) => {
          const d = res.data?.data;
          if (d && typeof d.totalWarningCount === 'number' && !d.duplicate) {
            applyAuthoritativeWarningCount(d.totalWarningCount, d.eventId || eventId);
          }
        }).catch(() => {});
      },
      onNoiseCleared: () => {
        setAudioEnvStatus('QUIET');
        setActiveRedAlert((prev) =>
          prev && prev.code === 'EXCESSIVE_NOISE_DETECTED' ? null : prev
        );
      },
      onTrackEnded: () => {
        setMicActive(false);
        setAudioEnvStatus('MICROPHONE INACTIVE');
        showRedAlertNow(
          {
            code: 'MICROPHONE_DISCONNECTED',
            severity: 'HIGH',
            occurredAt: new Date().toISOString()
          },
          0,
          null,
          { confirmed: true, holdMs: 6500 }
        );
        reportViolationRateLimited(
          'MICROPHONE_DISCONNECTED',
          'HIGH',
          'Microphone stream disconnected during examination.',
          8000
        );
      }
    });
    micMonitorStopRef.current = stopMonitor;

    return () => {
      stopMonitor();
      if (micMonitorStopRef.current === stopMonitor) {
        micMonitorStopRef.current = null;
      }
    };
  }, [session?.attemptId, session?.status, micActive]);

  // Continuous real-time non-overlapping AI proctoring loop (never queues stale frames)
  useEffect(() => {
    if (!session || session.status !== 'IN_PROGRESS' || !cameraActive || !monitoringActiveRef.current) return;

    let cancelled = false;
    let nextTimer = null;
    let stalenessTimer = null;
    const captureCanvas = document.createElement('canvas');
    monitoringStartedAtRef.current = Date.now();

    const markMonitoringUnavailable = (reason) => {
      if (cancelled || !monitoringActiveRef.current) return;
      if (reason) {
        console.warn('[NEXA AI Monitoring] Unavailable:', reason);
      }
      setAiTelemetry((prev) => ({
        ...prev,
        aiServiceStatus: 'UNAVAILABLE',
        faceStatus: 'UNAVAILABLE',
        phoneDetectionStatus: 'UNAVAILABLE',
        moduleStatuses: {
          faceDetection: 'UNAVAILABLE',
          phoneDetection: 'UNAVAILABLE',
          eyeGaze: 'UNAVAILABLE',
          headPose: 'UNAVAILABLE'
        }
      }));
    };

    // Tolerate brief CPU/network delays before showing UNAVAILABLE; keep automatic recovery running
    stalenessTimer = setInterval(() => {
      if (cancelled || !monitoringActiveRef.current) return;
      const lastOk = lastAiSuccessAtRef.current;
      const referenceMs = lastOk || monitoringStartedAtRef.current || Date.now();
      const staleMs = Date.now() - referenceMs;
      if (staleMs > 45000) {
        markMonitoringUnavailable(`No fresh AI response for ${Math.round(staleMs / 1000)}s`);
      } else if (staleMs > 20000 && lastOk) {
        setAiTelemetry((prev) => (prev.aiServiceStatus === 'UNAVAILABLE' ? prev : { ...prev, aiServiceStatus: 'RECONNECTING' }));
      }
    }, 5000);

    const scheduleNext = (delayMs = 300) => {
      if (cancelled || !monitoringActiveRef.current) return;
      nextTimer = setTimeout(captureAndAnalyze, delayMs);
    };

    const showRedAlert = (primary, extraCount = 0, items = null, options = {}) => {
      showRedAlertNow(primary, extraCount, items, options);
    };

    const clearRedAlertAfterHold = () => {
      if (alertHoldTimerRef.current) return;
      alertHoldTimerRef.current = setTimeout(() => {
        alertHoldTimerRef.current = null;
        setActiveRedAlert((prev) => {
          if (!prev) return null;
          // Never erase a confirmed violation warning before its minimum readable hold period finishes
          if (prev.confirmedHoldUntilMs && Date.now() < prev.confirmedHoldUntilMs) {
            return prev;
          }
          return null;
        });
      }, 4500);
    };

    const captureAndAnalyze = async () => {
      if (cancelled || !monitoringActiveRef.current) return;
      if (aiInFlightRef.current) {
        scheduleNext(150);
        return;
      }
      const video = previewVideoRef.current;
      if (!video || video.readyState < 2 || !video.videoWidth || !video.videoHeight) {
        scheduleNext(300);
        return;
      }

      aiInFlightRef.current = true;
      const tCaptured = performance.now();
      try {
        // 640px wide / 0.80 JPEG preserves phone edges, hands, and iris clarity for EfficientDet-Lite0 + FaceLandmarker
        const targetW = Math.min(640, video.videoWidth);
        const targetH = Math.round((targetW / video.videoWidth) * video.videoHeight);
        if (captureCanvas.width !== targetW || captureCanvas.height !== targetH) {
          captureCanvas.width = targetW;
          captureCanvas.height = targetH;
        }
        captureCanvas.getContext('2d').drawImage(video, 0, 0, targetW, targetH);

        const blob = await new Promise((resolve) => captureCanvas.toBlob(resolve, 'image/jpeg', 0.80));
        if (!blob || cancelled || !monitoringActiveRef.current) {
          scheduleNext(350);
          return;
        }

        const formData = new FormData();
        formData.append('attemptId', String(session.attemptId));
        formData.append('file', blob, `frame-${Date.now()}.jpg`);

        const res = await api.post('/proctoring/ai/analyze-frame', formData, { timeout: 16000 });
        const data = res.data?.data;
        const roundTripMs = Math.round(performance.now() - tCaptured);
        if (!data || cancelled || !monitoringActiveRef.current) return;

        if (data.monitoringStopped || (data.attemptStatus && data.attemptStatus !== 'IN_PROGRESS')) {
          applyFinalizedSession(data);
          return;
        }

        if (data.aiServiceStatus === 'UNAVAILABLE' || data.ok === false) {
          aiFailuresRef.current += 1;
          console.warn(
            `[NEXA AI Monitoring] Transient unavailable response (${aiFailuresRef.current}/3):`,
            data.error || data.aiServiceStatus || 'ok=false'
          );
          if (aiFailuresRef.current >= 3) {
            setAiTelemetry((prev) => ({
              ...prev,
              aiServiceStatus: 'UNAVAILABLE',
              faceStatus: 'UNAVAILABLE',
              phoneDetectionStatus: 'UNAVAILABLE',
              moduleStatuses: {
                faceDetection: 'UNAVAILABLE',
                phoneDetection: 'UNAVAILABLE',
                eyeGaze: 'UNAVAILABLE',
                headPose: 'UNAVAILABLE'
              },
              lastLatencyMs: roundTripMs
            }));
          } else {
            setAiTelemetry((prev) => ({
              ...prev,
              aiServiceStatus: 'RECONNECTING',
              lastLatencyMs: roundTripMs
            }));
          }
          return;
        }

        aiFailuresRef.current = 0;
        lastAiSuccessAtRef.current = Date.now();

        const detStatus = data.detectionStatus || 'NO_PHONE';
        const phoneConf = typeof data.phoneConfidence === 'number' && data.phoneConfidence > 0 ? data.phoneConfidence : null;
        const moduleStatuses = data.moduleStatuses || {
          faceDetection: data.faceStatus === 'MULTIPLE_FACES' || data.faceStatus === 'NO_FACE' ? 'ALERT' : 'ACTIVE',
          phoneDetection: detStatus === 'UNAVAILABLE' ? 'UNAVAILABLE' : detStatus === 'CONFIRMED' ? 'ALERT' : detStatus === 'SUSPECTED' ? 'SUSPECTED' : 'ACTIVE',
          eyeGaze: data.gazeDirection && data.gazeDirection !== 'UNKNOWN' ? 'ACTIVE' : 'UNAVAILABLE',
          headPose: data.headPose?.detectionStatus === 'DETECTED' ? 'ACTIVE' : 'UNAVAILABLE'
        };

        setAiTelemetry({
          aiServiceStatus: data.aiServiceStatus || 'ACTIVE',
          faceCount: typeof data.faceCount === 'number' ? data.faceCount : null,
          faceStatus: data.faceStatus || 'UNKNOWN',
          phoneDetected: detStatus === 'CONFIRMED' && Boolean(data.phoneDetected) && phoneConf !== null,
          phoneConfidence: phoneConf,
          phoneDetectionStatus: detStatus,
          additionalPersonDetected: Boolean(data.additionalPersonDetected),
          gazeDirection: data.gazeDirection || 'UNKNOWN',
          gazeInfo: data.gazeInfo || null,
          headPoseDirection: data.headPoseDirection || 'UNKNOWN',
          headPose: data.headPose || null,
          roughWorkAllowed: Boolean(data.roughWorkAllowed),
          moduleStatuses,
          lastLatencyMs: roundTripMs,
          inferenceDurationMs: typeof data.inferenceDurationMs === 'number' ? Math.round(data.inferenceDurationMs) : null
        });

        // Display prominent RED ALERT IMMEDIATELY using student-friendly copy only (zero technical metrics)
        const frameAlertTs = data.aiProcessedAtMs ? new Date(data.aiProcessedAtMs).toISOString() : new Date().toISOString();
        const immediate = Array.isArray(data.immediateAlerts) ? data.immediateAlerts : [];
        const hasPersisted = Array.isArray(data.persistedEvents) && data.persistedEvents.length > 0;
        if (hasPersisted) {
          const mappedItems = data.persistedEvents.map((ev) => ({
            code: ev.violationType,
            occurredAt: ev.occurredAt || frameAlertTs,
            _atMs: Date.now()
          }));
          const ev = data.persistedEvents[0];
          showRedAlert(
            {
              code: ev.violationType,
              severity: ev.severity || 'HIGH',
              occurredAt: ev.occurredAt || frameAlertTs
            },
            Math.max(0, data.persistedEvents.length - 1),
            mappedItems,
            { confirmed: true, holdMs: 6500 }
          );
        } else if (immediate.length > 0) {
          const mappedItems = immediate.map((a) => ({
            code: a.code,
            occurredAt: a.occurredAt || frameAlertTs,
            _atMs: Date.now()
          }));
          const primaryCode = immediate[0].code;
          const isCaution = primaryCode === 'POSSIBLE_PHONE_DETECTED';
          showRedAlert(
            {
              code: primaryCode,
              occurredAt: immediate[0].occurredAt || frameAlertTs
            },
            Math.max(0, immediate.length - 1),
            mappedItems,
            { confirmed: !isCaution, holdMs: isCaution ? 4500 : 6500 }
          );
        } else {
          // Only clear UNCERTAIN amber caution immediately on NO_PHONE;
          // NEVER wipe a confirmed PHONE_DETECTED violation banner before its readable hold expires!
          if (data.detectionStatus === 'NO_PHONE') {
            setActiveRedAlert((prev) => {
              if (!prev) return null;
              if (prev.code === 'POSSIBLE_PHONE_DETECTED') return null;
              if (
                prev.code === 'PHONE_DETECTED' &&
                (!prev.confirmedHoldUntilMs || Date.now() >= prev.confirmedHoldUntilMs)
              ) {
                return null;
              }
              return prev;
            });
          }
          clearRedAlertAfterHold();
        }

        if (typeof data.warningCount === 'number') {
          applyAuthoritativeWarningCount(data.warningCount);
          if (data.warningCount >= MAX_WARNINGS && !autoSubmittedRef.current) {
            applyFinalizedSession({
              ...data,
              status: 'AUTO_SUBMITTED',
              submissionReason: data.submissionReason || 'MAXIMUM_WARNINGS_REACHED'
            });
            return;
          }
        }
      } catch (err) {
        aiFailuresRef.current += 1;
        console.warn(`[NEXA AI Monitoring] Frame request failed (${aiFailuresRef.current}/3):`, err?.message || err);
        if (!cancelled && monitoringActiveRef.current) {
          if (aiFailuresRef.current >= 3) {
            setAiTelemetry((prev) => ({
              ...prev,
              aiServiceStatus: 'UNAVAILABLE',
              faceStatus: 'UNAVAILABLE',
              phoneDetectionStatus: 'UNAVAILABLE',
              moduleStatuses: {
                faceDetection: 'UNAVAILABLE',
                phoneDetection: 'UNAVAILABLE',
                eyeGaze: 'UNAVAILABLE',
                headPose: 'UNAVAILABLE'
              }
            }));
          } else {
            setAiTelemetry((prev) => ({
              ...prev,
              aiServiceStatus: 'RECONNECTING'
            }));
          }
        }
      } finally {
        aiInFlightRef.current = false;
        // Fast responsive cadence when healthy (~3-4.5 fps), smooth backoff on transient failures
        const elapsed = performance.now() - tCaptured;
        const wait = aiFailuresRef.current > 0
          ? Math.min(4000, 600 * Math.pow(2, Math.min(3, aiFailuresRef.current - 1)))
          : Math.max(40, 180 - elapsed);
        scheduleNext(wait);
      }
    };

    nextTimer = setTimeout(captureAndAnalyze, 120);

    // Parallel FAST head-pose + multi-face loop (~220 ms cadence, ~20 ms inference on CPU).
    // Completely decoupled from YOLO/EfficientDet so left/right head turns warn IMMEDIATELY!
    const poseCanvas = document.createElement('canvas');
    const captureAndAnalyzePose = async () => {
      if (cancelled || !monitoringActiveRef.current || poseInFlightRef.current) return;
      const video = previewVideoRef.current;
      if (!video || video.readyState < 2 || !video.videoWidth || !video.videoHeight) return;
      poseInFlightRef.current = true;
      try {
        const w = Math.min(480, video.videoWidth);
        const h = Math.round((w / video.videoWidth) * video.videoHeight);
        if (poseCanvas.width !== w || poseCanvas.height !== h) {
          poseCanvas.width = w;
          poseCanvas.height = h;
        }
        poseCanvas.getContext('2d').drawImage(video, 0, 0, w, h);
        const blob = await new Promise((resolve) => poseCanvas.toBlob(resolve, 'image/jpeg', 0.72));
        if (!blob || cancelled || !monitoringActiveRef.current) return;
        const fd = new FormData();
        fd.append('attemptId', String(session.attemptId));
        fd.append('file', blob, `pose-${Date.now()}.jpg`);
        const res = await api.post('/proctoring/ai/analyze-pose', fd, { timeout: 6000 });
        const d = res.data?.data;
        if (!d || cancelled || !monitoringActiveRef.current) return;
        if (d.monitoringStopped || (d.attemptStatus && d.attemptStatus !== 'IN_PROGRESS')) {
          applyFinalizedSession(d);
          return;
        }
        if (d.ok) {
          const ts = d.aiProcessedAtMs ? new Date(d.aiProcessedAtMs).toISOString() : new Date().toISOString();
          setAiTelemetry((prev) => ({
            ...prev,
            faceCount: typeof d.faceCount === 'number' ? d.faceCount : prev.faceCount,
            faceStatus: d.faceStatus || prev.faceStatus,
            headPoseDirection: d.headPoseDirection || prev.headPoseDirection,
            headPose: d.headPose || prev.headPose
          }));
          if (Array.isArray(d.persistedEvents) && d.persistedEvents.length > 0) {
            const ev = d.persistedEvents[0];
            showRedAlert(
              { code: ev.violationType, severity: ev.severity || 'MEDIUM', occurredAt: ev.occurredAt || ts },
              Math.max(0, d.persistedEvents.length - 1),
              d.persistedEvents.map((e) => ({ code: e.violationType, occurredAt: e.occurredAt || ts, _atMs: Date.now() })),
              { confirmed: true, holdMs: 5000 }
            );
          } else if (Array.isArray(d.immediateAlerts) && d.immediateAlerts.length > 0) {
            const a = d.immediateAlerts[0];
            showRedAlert(
              { code: a.code, occurredAt: a.occurredAt || ts },
              Math.max(0, d.immediateAlerts.length - 1),
              d.immediateAlerts.map((item) => ({ code: item.code, occurredAt: item.occurredAt || ts, _atMs: Date.now() })),
              { confirmed: true, holdMs: 4500 }
            );
          }
          if (typeof d.warningCount === 'number') {
            applyAuthoritativeWarningCount(d.warningCount);
          }
        }
      } catch {
        // Keep main AI loop unaffected if fast pose call drops
      } finally {
        poseInFlightRef.current = false;
      }
    };
    const poseTimer = setInterval(captureAndAnalyzePose, 120);

    return () => {
      cancelled = true;
      if (nextTimer) clearTimeout(nextTimer);
      clearInterval(poseTimer);
      if (stalenessTimer) clearInterval(stalenessTimer);
      if (alertHoldTimerRef.current) {
        clearTimeout(alertHoldTimerRef.current);
        alertHoldTimerRef.current = null;
      }
    };
  }, [session?.attemptId, session?.status, cameraActive]);

  // Countdown synced against backend deadline
  useEffect(() => {
    if (!session || session.status !== 'IN_PROGRESS') return;
    const timer = setInterval(() => {
      setRemainingSeconds((prev) => {
        if (prev <= 1) {
          clearInterval(timer);
          if (!autoSubmittedRef.current) {
            autoSubmittedRef.current = true;
            handleFinalSubmit(true);
          }
          return 0;
        }
        return prev - 1;
      });
    }, 1000);
    return () => clearInterval(timer);
  }, [session]);

  // Tab switching (visibilitychange primary, blur/focus secondary) & Screen-sharing track/heartbeat monitor
  useEffect(() => {
    if (!session || session.status !== 'IN_PROGRESS') return;

    const sendTabSwitchIncident = async (durationSeconds, eventSource, incompleteClose = false) => {
      try {
        const res = await api.post('/proctoring/tab-switches', {
          attemptId: session.attemptId,
          examinationId: session.examinationId,
          durationSeconds,
          eventSource,
          incompleteClose
        });
        const data = res.data?.data;
        if (data?.totalTabSwitches != null) {
          setTabSwitchCount(data.totalTabSwitches);
        } else {
          setTabSwitchCount((c) => c + 1);
        }
        const countNow = data?.totalTabSwitches ?? tabSwitchCount + 1;
        setAlertBanner(`Tab switch warning (${Math.min(countNow, 3)}/3). Leaving the examination tab 3 times automatically submits your exam.`);
        showRedAlertNow(
          {
            code: 'TAB_SWITCH_DETECTED',
            severity: countNow >= 3 ? 'HIGH' : 'MEDIUM',
            occurredAt: new Date().toISOString()
          },
          0,
          null,
          { confirmed: true, holdMs: 6000 }
        );
        if (data?.autoSubmitted && !autoSubmittedRef.current) {
          applyFinalizedSession({
            status: 'AUTO_SUBMITTED',
            submissionReason: 'TAB_SWITCH_LIMIT_EXCEEDED',
            submissionSummaryMessage: 'Your examination was automatically submitted because you switched tabs 3 times.'
          });
        }
      } catch {
        // Ignore if session already closed
      }
    };

    const onVisibilityChange = () => {
      if (document.hidden) {
        if (hiddenSinceRef.current === null) {
          hiddenSinceRef.current = Date.now();
          if (isNetworkRecoveryExempt()) {
            hiddenDuringOutageRef.current = true;
          } else {
            hiddenDuringOutageRef.current = false;
            setAlertBanner('Please remain on the examination tab.');
          }
        }
      } else if (hiddenSinceRef.current !== null) {
        const durationSeconds = Math.max(1, Math.round((Date.now() - hiddenSinceRef.current) / 1000));
        hiddenSinceRef.current = null;
        if (isNetworkRecoveryExempt()) {
          // Exempt tab switch performed strictly to reconnect Wi-Fi / internet settings
          hiddenDuringOutageRef.current = false;
          return;
        }
        hiddenDuringOutageRef.current = false;
        sendTabSwitchIncident(durationSeconds, 'PAGE_VISIBILITY', false);
      }
    };

    const onWindowBlur = () => {
      // Do not count ordinary window.blur alone as a confirmed tab switch; notify softly unless document becomes hidden
      if (!document.hidden && hiddenSinceRef.current === null) {
        setAlertBanner('Please remain on the examination tab.');
      }
    };

    const onWindowFocus = () => {
      if (!document.hidden && hiddenSinceRef.current !== null) {
        const durationSeconds = Math.max(1, Math.round((Date.now() - hiddenSinceRef.current) / 1000));
        hiddenSinceRef.current = null;
        if (!isNetworkRecoveryExempt()) {
          sendTabSwitchIncident(durationSeconds, 'WINDOW_FOCUS_RETURN', false);
        }
        hiddenDuringOutageRef.current = false;
      }
      // Re-assert Escape Keyboard Lock on focus return while fullscreen stays active
      if (monitoringActiveRef.current && session.status === 'IN_PROGRESS' && isFullscreenActive()) {
        lockEscapeKey().then((kb) => setKeyboardLocked(Boolean(kb.locked)));
      }
    };

    const onBeforeUnload = () => {
      if (hiddenSinceRef.current !== null && navigator.sendBeacon) {
        const durationSeconds = Math.max(1, Math.round((Date.now() - hiddenSinceRef.current) / 1000));
        const blob = new Blob(
          [
            JSON.stringify({
              attemptId: session.attemptId,
              examinationId: session.examinationId,
              durationSeconds,
              eventSource: 'PAGE_UNLOAD_WHILE_HIDDEN',
              incompleteClose: true
            })
          ],
          { type: 'application/json' }
        );
        navigator.sendBeacon('/api/proctoring/tab-switches', blob);
      }
    };

    const onFullscreenChange = () => {
      const active = isFullscreenActive();
      const wasActive = wasFullscreenRef.current;
      wasFullscreenRef.current = active;
      setIsFullscreen(active);
      if (!active) {
        setKeyboardLocked(false);
        if (isNetworkRecoveryExempt()) {
          // Allow exiting fullscreen freely to access Wi-Fi/network settings without penalty
          setFullscreenLost(true);
          setAlertBanner('');
          return;
        }
        setFullscreenLost(true);
        setAlertBanner('Fullscreen exited! You must restore fullscreen mode to continue the examination.');
        // Record FULL_SCREEN_EXIT ONCE per continuous exit incident (prevents duplicate violations if Esc is held/repeated)
        if (wasActive && !fsExitReportedRef.current && monitoringActiveRef.current && session.status === 'IN_PROGRESS') {
          fsExitReportedRef.current = true;
          showRedAlertNow(
            { code: 'FULL_SCREEN_EXIT', severity: 'MEDIUM', occurredAt: new Date().toISOString() },
            0,
            null,
            { confirmed: true, holdMs: 6000 }
          );
          reportViolationRateLimited(
            'FULL_SCREEN_EXIT',
            'MEDIUM',
            'Candidate exited full-screen examination mode (including Escape key or browser control).',
            2000
          );
        }
      } else {
        fsExitReportedRef.current = false;
        setFullscreenLost(false);
        // Recovery completed cleanly once back in fullscreen after reconnection
        if (!inNetworkOutageRef.current) {
          networkRecoveryUntilRef.current = 0;
        }
        // Re-acquire Escape Keyboard Lock immediately upon entering/re-entering fullscreen
        lockEscapeKey().then((kb) => setKeyboardLocked(Boolean(kb.locked)));
      }
    };

    const activeToken = screenShareSessionToken || session.screenShareSessionToken;
    const notifyScreenInterrupted = (reason, eventSource) => {
      setScreenActive(false);
      updateScreenShareSession(activeToken, 'INTERRUPTED');
      setRecoveryNotice('');
      setAlertBanner('Screen sharing has stopped. Please enable it again.');
      showRedAlertNow(
        { code: 'SCREEN_SHARE_INTERRUPTED', severity: 'HIGH', occurredAt: new Date().toISOString() },
        0,
        null,
        { confirmed: true, holdMs: 6500 }
      );
      if (activeToken) {
        api.post(`/proctoring/screen-share/${activeToken}/interrupt`, { reason, eventSource }).catch(() => {});
      }
    };

    const screenStream = screenStreamRef.current;
    const screenTrack = screenStream?.getVideoTracks?.()[0];
    if (screenTrack) {
      screenTrack.onended = () => {
        notifyScreenInterrupted('Screen sharing stopped by user or browser.', 'MEDIA_TRACK_ENDED');
      };
    }
    if (screenStream) {
      screenStream.oninactive = () => {
        notifyScreenInterrupted('Screen sharing stream became inactive.', 'MEDIA_STREAM_INACTIVE');
      };
    }

    const camTrack = cameraStreamRef.current?.getVideoTracks?.()[0];
    if (camTrack) {
      camTrack.onended = () => {
        setCameraActive(false);
        showRedAlertNow(
          { code: 'CAMERA_DISCONNECTED', severity: 'HIGH', occurredAt: new Date().toISOString() },
          0,
          null,
          { confirmed: true, holdMs: 6500 }
        );
        reportViolationRateLimited(
          'CAMERA_DISCONNECTED',
          'HIGH',
          'Camera stream disconnected during examination.',
          8000
        );
      };
    }

    document.addEventListener('visibilitychange', onVisibilityChange);
    window.addEventListener('blur', onWindowBlur);
    window.addEventListener('focus', onWindowFocus);
    window.addEventListener('beforeunload', onBeforeUnload);
    document.addEventListener('fullscreenchange', onFullscreenChange);
    document.addEventListener('webkitfullscreenchange', onFullscreenChange);
    document.addEventListener('mozfullscreenchange', onFullscreenChange);
    document.addEventListener('MSFullscreenChange', onFullscreenChange);

    const sendScreenHeartbeatNow = () => {
      const liveTrack = screenStreamRef.current?.getVideoTracks?.()?.[0];
      const trackAlive = Boolean(liveTrack && liveTrack.readyState === 'live');
      if (activeToken && trackAlive) {
        api.post(`/proctoring/screen-share/${activeToken}/heartbeat`, { trackAlive: true })
          .then((r) => {
            if (r.data?.data?.status) {
              updateScreenShareSession(activeToken, r.data.data.status);
            }
          })
          .catch(() => {});
      }
    };
    sendScreenHeartbeatNow();
    heartbeatIntervalRef.current = setInterval(async () => {
      if (!monitoringActiveRef.current) return;
      const liveTrack = screenStreamRef.current?.getVideoTracks?.()?.[0];
      const trackAlive = Boolean(liveTrack && liveTrack.readyState === 'live');
      if (!trackAlive && session.requireScreenShare && screenShareStatus === 'ACTIVE') {
        notifyScreenInterrupted('Screen sharing video track is no longer live.', 'HEARTBEAT_TRACK_CHECK');
      }
      sendTelemetrySnapshot({
        cameraActive,
        microphoneActive: micActive,
        screenShareActive: trackAlive
      });
      sendScreenHeartbeatNow();
    }, 10000);

    return () => {
      document.removeEventListener('visibilitychange', onVisibilityChange);
      window.removeEventListener('blur', onWindowBlur);
      window.removeEventListener('focus', onWindowFocus);
      window.removeEventListener('beforeunload', onBeforeUnload);
      document.removeEventListener('fullscreenchange', onFullscreenChange);
      document.removeEventListener('webkitfullscreenchange', onFullscreenChange);
      document.removeEventListener('mozfullscreenchange', onFullscreenChange);
      document.removeEventListener('MSFullscreenChange', onFullscreenChange);
      if (heartbeatIntervalRef.current) {
        clearInterval(heartbeatIntervalRef.current);
        heartbeatIntervalRef.current = null;
      }
    };
  }, [session, cameraActive, micActive, screenActive, screenShareSessionToken, screenShareStatus]);

  const handleResumeScreenShare = async () => {
    setResumingShare(true);
    setError('');
    try {
      if (!navigator.mediaDevices?.getDisplayMedia) {
        throw new Error('Browser does not support Screen Capture API (getDisplayMedia).');
      }
      const stream = await navigator.mediaDevices.getDisplayMedia({
        video: { displaySurface: 'monitor' },
        audio: false
      });
      const track = stream.getVideoTracks()[0];
      const surface = track?.getSettings?.()?.displaySurface || 'monitor';
      let token = screenShareSessionToken || session?.screenShareSessionToken;
      if (token) {
        await api.post(`/proctoring/screen-share/${token}/recover`);
      } else {
        const res = await api.post('/proctoring/screen-share/start', {
          examinationId: session.examinationId,
          attemptId: session.attemptId,
          displaySurface: surface
        });
        token = res.data?.data?.sessionToken;
      }
      setScreenStream(stream);
      updateScreenShareSession(token, 'ACTIVE');
      setRecoveryNotice('Screen sharing restored and verified active.');
      setAlertBanner('');
    } catch (err) {
      setError(err.message || 'Could not restore screen sharing.');
    } finally {
      setResumingShare(false);
    }
  };

  const persistAnswerRecordToServer = async (localRecord, retryCount = 0) => {
    const seq = ++pendingSaveSeqRef.current;
    if (networkRef.current?.status === 'DISCONNECTED' || (typeof navigator !== 'undefined' && !navigator.onLine)) {
      await refreshPendingCount();
      setSaveState('Saved locally (Offline)');
      return;
    }
    setSaveState(retryCount > 0 ? 'Retrying' : 'Saving');
    try {
      const payload = buildAnswerRequestPayload(localRecord);
      const res = await api.put(`/exam-attempts/${attemptId}/answer`, payload, { timeout: 10000 });
      const respData = res.data?.data || {};
      const ack = await markAnswerSynced(
        attemptId,
        localRecord.questionId,
        localRecord.revision,
        respData.clientUpdatedAtMs ?? localRecord.clientUpdatedAtMs
      );
      const remaining = await refreshPendingCount();
      if (seq === pendingSaveSeqRef.current) {
        setSaveState(remaining.length === 0 ? 'Saved' : 'Syncing');
      }
      if (ack.hasNewerPending) {
        syncPendingAnswers({ silent: true });
      }
      if (typeof respData.remainingSeconds === 'number') {
        setRemainingSeconds(respData.remainingSeconds);
      }
    } catch (err) {
      const httpStatus = err?.response?.status;
      if (httpStatus === 409 || (err.message && err.message.toLowerCase().includes('already closed'))) {
        applyFinalizedSession({ status: 'SUBMITTED' });
        return;
      }
      if (err.message && err.message.toLowerCase().includes('expired')) {
        setSaveState('Save failed');
        setError(err.message);
        return;
      }
      if (retryCount < 1 && networkRef.current?.status !== 'DISCONNECTED') {
        setSaveState('Retrying');
        setTimeout(() => persistAnswerRecordToServer(localRecord, retryCount + 1), 1500);
      } else {
        await refreshPendingCount();
        setSaveState('Saved locally (Offline)');
      }
    }
  };

  const patchQuestionLocal = (questionId, patch) => {
    setQuestions((prev) =>
      prev.map((q) => (q.questionId === questionId ? { ...q, ...patch } : q))
    );
  };

  const saveQuestionAnswer = (q, patch, debounce = false) => {
    if (!session || session.status !== 'IN_PROGRESS' || isFinalizing) return;
    const updated = { ...q, ...patch };
    patchQuestionLocal(q.questionId, patch);
    const basePayload = {
      questionId: q.questionId,
      selectedOptionId: updated.selectedOptionId ?? null,
      selectedOptionIds: updated.selectedOptionIds ?? [],
      submittedTextAnswer: updated.submittedTextAnswer ?? null,
      submittedBooleanAnswer: updated.submittedBooleanAnswer ?? null,
      markedForReview: Boolean(updated.markedForReview)
    };
    const localWritePromise = saveLocalAnswer(attemptId, basePayload, { pendingSync: true }).then((rec) => {
      refreshPendingCount();
      return rec;
    });
    if (debounce) {
      if (textDebounceRef.current) clearTimeout(textDebounceRef.current);
      setSaveState(networkRef.current?.status === 'DISCONNECTED' ? 'Saved locally (Offline)' : 'Saving');
      textDebounceRef.current = setTimeout(async () => {
        const rec = await localWritePromise;
        persistAnswerRecordToServer(rec, 0);
      }, 450);
    } else {
      localWritePromise.then((rec) => persistAnswerRecordToServer(rec, 0));
    }
  };

  const toggleCheckboxOption = (q, optionId) => {
    const existing = Array.isArray(q.selectedOptionIds) ? q.selectedOptionIds : [];
    const next = existing.includes(optionId)
      ? existing.filter((id) => id !== optionId)
      : [...existing, optionId];
    saveQuestionAnswer(q, { selectedOptionIds: next, selectedOptionId: next[0] ?? null });
  };

  const handleFinalSubmit = async (autoSubmit = false) => {
    setSubmitting(true);
    setIsFinalizing(true);
    try {
      const token = screenShareSessionToken || session?.screenShareSessionToken;
      if (textDebounceRef.current) {
        clearTimeout(textDebounceRef.current);
        textDebounceRef.current = null;
      }
      await syncPendingAnswers({ silent: true });
      sendTelemetrySnapshot();
      const submitRes = await api.post(`/exam-attempts/${attemptId}/submit?autoSubmit=${autoSubmit}`);
      await clearAttemptLocalData(attemptId);
      setPendingSyncCount(0);
      if (token) {
        await api.post(`/proctoring/screen-share/${token}/stop?examEnded=true`).catch(() => {});
      }
      shutdownProctoring();
      const submitData = submitRes.data?.data || {};
      const submittedAt = submitData.submittedAt || new Date().toISOString();
      applyFinalizedSession({
        status: submitData.attemptStatus || (autoSubmit ? 'AUTO_SUBMITTED' : 'SUBMITTED'),
        submittedAt,
        submissionReason: submitData.submissionReason || (autoSubmit ? 'TIME_EXPIRED' : 'MANUAL_SUBMIT'),
        submissionSummaryMessage: submitData.submissionSummaryMessage || null,
        violationCount: submitData.violationCount,
        maxWarnings: submitData.maxWarnings,
        violationBreakdown: submitData.violationBreakdown || [],
        violationTimeline: submitData.violationTimeline || []
      });
      setShowConfirmSubmit(false);
    } catch (err) {
      setError(err.message);
      setIsFinalizing(false);
      setSubmitting(false);
    }
  };

  const requestFullScreen = async () => {
    const lockRes = await acquireExamLockdown({ requireFullscreen: false });
    wasFullscreenRef.current = lockRes.fullscreenActive;
    setIsFullscreen(lockRes.fullscreenActive);
    setKeyboardLocked(lockRes.keyboardLocked);
    if (lockRes.fullscreenActive) {
      setFullscreenLost(false);
    } else if (lockRes.error) {
      showInfoBanner(`Unable to enter fullscreen: ${lockRes.error}`);
    }
  };

  if (error && !session) {
    return (
      <div className="min-h-screen bg-canvas flex items-center justify-center p-6">
        <div className="enterprise-card p-6 max-w-md w-full space-y-4">
          <h2 className="text-base font-semibold text-danger">Examination Session Notice</h2>
          <p className="text-sm text-ink-muted">{error}</p>
          <button type="button" onClick={() => navigate('/student/exams')} className="btn-primary w-full">
            Return to Examinations
          </button>
        </div>
      </div>
    );
  }

  if (!session) {
    return <div className="min-h-screen bg-canvas p-8 text-sm text-ink-muted">Loading examination interface...</div>;
  }

  if (session.status !== 'IN_PROGRESS') {
    const isAuto = session.status === 'AUTO_SUBMITTED';
    const isTerminated = session.status === 'TERMINATED';
    const isWarningAuto =
      isAuto &&
      (String(session.submissionReason || '').toUpperCase() === 'MAXIMUM_WARNINGS_REACHED' ||
        String(session.submissionReason || '').toUpperCase() === 'TAB_SWITCH_LIMIT_EXCEEDED');
    return (
      <div className="min-h-screen bg-canvas flex items-center justify-center p-6">
        <div className="enterprise-card p-6 max-w-lg w-full space-y-4">
          <div className="text-center space-y-1.5">
            {isWarningAuto || isTerminated ? (
              <AlertTriangle className="w-10 h-10 text-red-600 mx-auto" />
            ) : (
              <CheckCircle2 className="w-10 h-10 text-success mx-auto" />
            )}
            <h2 className="text-lg font-bold text-ink">
              {isTerminated
                ? 'Examination Terminated'
                : isAuto
                ? 'Examination Automatically Submitted'
                : 'Exam Submitted Successfully'}
            </h2>
            <p className="text-xs text-ink-muted">
              {session.examCode} — {session.examTitle}
            </p>
          </div>

          <SubmissionSummaryCard
            status={session.status}
            submissionReason={session.submissionReason}
            submissionSummaryMessage={session.submissionSummaryMessage}
            violationCount={session.violationCount ?? warningCount}
            maxWarnings={session.maxWarnings || MAX_WARNINGS}
            submittedAt={session.submittedAt}
            violationBreakdown={session.violationBreakdown}
            violationTimeline={session.violationTimeline}
            showIcon={false}
            hideTechnicalDetails={true}
          />

          <p className="text-[11px] text-ink-muted text-center">
            All webcam, microphone, screen sharing, and AI proctoring monitoring have completely stopped.
          </p>

          <div className="flex flex-col gap-2">
            <button type="button" onClick={() => navigate('/student/results')} className="btn-primary w-full">
              Go to Results
            </button>
            <button type="button" onClick={() => navigate('/student/history')} className="btn-secondary w-full">
              View Examination History
            </button>
            <button type="button" onClick={() => navigate('/student/exams')} className="btn-secondary w-full">
              Back to Examinations
            </button>
          </div>
        </div>
      </div>
    );
  }

  const currentQ = questions[currentIdx];
  const answeredCount = questions.filter(isQuestionAnswered).length;
  const reviewCount = questions.filter((q) => q.markedForReview).length;
  const mustBlockForScreenShare =
    Boolean(session.requireScreenShare) &&
    Boolean(session.blockOnScreenShareStop) &&
    !screenActive;

  return (
    <div className="min-h-screen bg-canvas text-ink flex flex-col">
      <header className="sticky top-0 z-30 bg-navbar text-navbar-ink border-b border-navbar-border px-3 sm:px-6 py-2 shadow-md">
        <div className="max-w-7xl mx-auto flex flex-wrap items-center justify-between gap-2.5">
          <div className="flex flex-wrap items-center gap-2 min-w-0">
            <span className="inline-flex items-center gap-1.5 px-2 py-0.5 rounded bg-emerald-600/90 text-white text-[10px] font-bold uppercase tracking-wider shrink-0">
              <span className="w-1.5 h-1.5 rounded-full bg-white animate-pulse" />
              Exam In Progress
            </span>
            <div className="min-w-0">
              <h1 className="text-xs sm:text-sm font-semibold truncate max-w-[260px]">{session.examTitle}</h1>
              <p className="text-[10px] opacity-75 truncate">{session.examCode} &bull; {session.studentCode}</p>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-1.5 sm:gap-2">
            {/* Live Laptop Battery Indicator */}
            <div
              className={`px-2 py-1 rounded border text-[11px] font-semibold flex items-center gap-1 tabular-nums ${
                battery.severity === 'CRITICAL'
                  ? 'bg-red-600/85 border-red-200 text-white animate-pulse'
                  : battery.severity === 'LOW'
                  ? 'bg-amber-500/80 border-amber-200 text-white'
                  : 'bg-black/15 border-navbar-border'
              }`}
              title={
                !battery.supported
                  ? 'Battery Status API not exposed by this browser'
                  : `Laptop battery: ${battery.level}% (${battery.charging ? 'Charging' : 'On battery'})`
              }
            >
              {!battery.supported ? (
                <>
                  <BatteryWarning className="w-3.5 h-3.5 opacity-80" />
                  <span>Battery N/A</span>
                </>
              ) : battery.charging ? (
                <>
                  <BatteryCharging className="w-3.5 h-3.5 text-emerald-300" />
                  <span>{battery.level}% Charging</span>
                </>
              ) : battery.severity === 'CRITICAL' || battery.severity === 'LOW' ? (
                <>
                  <BatteryLow className="w-3.5 h-3.5" />
                  <span>{battery.level}% {battery.severity === 'CRITICAL' ? 'Critical' : 'Low'}</span>
                </>
              ) : (
                <>
                  <Battery className="w-3.5 h-3.5" />
                  <span>{battery.level}%</span>
                </>
              )}
            </div>

            {/* Live Wi-Fi / Examination Server Connectivity Indicator */}
            <div
              className={`px-2 py-1 rounded border text-[11px] font-semibold flex items-center gap-1 tabular-nums ${
                network.status === 'DISCONNECTED'
                  ? 'bg-red-600/90 border-red-200 text-white'
                  : network.status === 'UNSTABLE' || network.status === 'RECONNECTING'
                  ? 'bg-amber-500/85 border-amber-200 text-white'
                  : 'bg-emerald-600/35 border-emerald-300/60 text-emerald-100'
              }`}
              title={
                network.status === 'CONNECTED'
                  ? 'Connected to examination server'
                  : network.status === 'DISCONNECTED'
                  ? 'Cannot reach examination server; answers preserved locally'
                  : 'Connection unstable or reconnecting'
              }
            >
              {network.status === 'DISCONNECTED' ? (
                <>
                  <WifiOff className="w-3.5 h-3.5" />
                  <span>Connection Lost</span>
                </>
              ) : network.status === 'RECONNECTING' ? (
                <>
                  <RefreshCw className="w-3 h-3 animate-spin" />
                  <span>Reconnecting</span>
                </>
              ) : network.status === 'UNSTABLE' ? (
                <>
                  <Wifi className="w-3.5 h-3.5" />
                  <span>Unstable</span>
                </>
              ) : (
                <>
                  <Wifi className="w-3.5 h-3.5" />
                  <span>Connected</span>
                </>
              )}
            </div>

            <div className="px-2 py-1 rounded bg-black/15 border border-navbar-border text-[11px] font-medium flex items-center gap-1">
              <Monitor className="w-3.5 h-3.5" />
              <span className="hidden xl:inline">Screen:</span> {screenActive ? 'ON' : 'OFF'}
            </div>
            <div className={`px-2 py-1 rounded border text-[11px] font-semibold ${
              tabSwitchCount >= 2
                ? 'bg-red-600/80 border-red-300 text-white'
                : 'bg-black/15 border-navbar-border'
            }`}>
              Tabs: <strong className="tabular-nums">{Math.min(tabSwitchCount, session?.maxTabSwitches || 3)}/{session?.maxTabSwitches || 3}</strong>
            </div>
            <div className={`px-2 py-1 rounded border text-[11px] font-semibold ${
              warningCount >= MAX_WARNINGS - 1
                ? 'bg-red-600/80 border-red-300 text-white'
                : 'bg-black/15 border-navbar-border'
            }`}>
              Warnings: <strong className="tabular-nums">{Math.min(warningCount, MAX_WARNINGS)}/{MAX_WARNINGS}</strong>
            </div>
            <div className="px-2.5 py-1 rounded bg-black/20 dark:bg-white/15 border border-navbar-border flex items-center gap-1.5 font-mono text-xs sm:text-sm font-semibold tabular-nums">
              <Clock className="w-3.5 h-3.5 text-amber-300" />
              <span>{formatSeconds(remainingSeconds)}</span>
            </div>
            <button
              type="button"
              onClick={() => setShowInstructions((v) => !v)}
              className="px-2 py-1 rounded bg-black/10 dark:bg-white/10 hover:bg-black/20 text-[11px] font-medium flex items-center gap-1"
            >
              <Info className="w-3.5 h-3.5" /> <span className="hidden sm:inline">Info</span>
            </button>
            {isFullscreen && (
              <span
                title={
                  keyboardLocked
                    ? 'Fullscreen active with W3C Escape-key lock (holding Esc ~2s still exits per browser policy).'
                    : 'Fullscreen active (Escape-key lock unsupported or unavailable in this browser).'
                }
                className={`hidden sm:inline-flex items-center gap-1 px-2 py-1 rounded border text-[10px] font-semibold ${
                  keyboardLocked
                    ? 'bg-emerald-600/25 border-emerald-400/50 text-emerald-100'
                    : 'bg-amber-600/25 border-amber-400/50 text-amber-100'
                }`}
              >
                <ShieldCheck className="w-3 h-3" />
                {keyboardLocked ? 'Esc Locked' : 'Fullscreen'}
              </span>
            )}
            {!isFullscreen && (
              <button
                type="button"
                onClick={requestFullScreen}
                className="inline-flex px-2 py-1 rounded bg-black/15 dark:bg-white/15 hover:bg-black/25 text-[11px] font-medium items-center gap-1 border border-navbar-border"
              >
                <Maximize2 className="w-3.5 h-3.5" /> Full Screen
              </button>
            )}
            <button
              type="button"
              onClick={() => setShowConfirmSubmit(true)}
              className="btn-primary text-xs py-1 px-2.5 min-h-[30px]"
            >
              <Send className="w-3.5 h-3.5" /> Submit
            </button>
          </div>
        </div>
      </header>

      {duplicateSessionDetected && (
        <div className="bg-red-600 text-white px-4 py-2 text-xs font-semibold flex items-center justify-between gap-3">
          <span className="flex items-center gap-2">
            <ShieldAlert className="w-4 h-4 shrink-0" />
            Duplicate examination session detected in another tab! Close extra tabs immediately to avoid disqualification.
          </span>
          <button type="button" onClick={() => setDuplicateSessionDetected(false)} className="underline text-[11px]">Dismiss</button>
        </div>
      )}

      {network.status === 'DISCONNECTED' && (
        <div className="bg-amber-50 dark:bg-amber-950/60 border-b border-amber-300 px-4 py-2 text-xs text-amber-900 dark:text-amber-200 flex items-center justify-between gap-3">
          <span className="flex items-center gap-2 font-medium">
            <WifiOff className="w-4 h-4 shrink-0" />
            Internet connection lost. Your answers are saved on this device. Please reconnect to continue synchronizing your examination.{pendingSyncCount > 0 ? ` (${pendingSyncCount} pending)` : ''}
          </span>
        </div>
      )}

      {battery.severity === 'CRITICAL' && (
        <div className="bg-red-50 dark:bg-red-950/70 border-b border-red-300 px-4 py-1.5 text-xs text-red-900 dark:text-red-200 font-semibold flex items-center gap-2">
          <BatteryLow className="w-4 h-4 shrink-0" />
          Critical battery warning ({battery.level}%)! Connect your laptop charger immediately to prevent losing your session.
        </div>
      )}

      {battery.severity === 'LOW' && (
        <div className="bg-amber-50 dark:bg-amber-950/60 border-b border-amber-300 px-4 py-1.5 text-xs text-amber-900 dark:text-amber-200 font-medium flex items-center gap-2">
          <BatteryLow className="w-4 h-4 shrink-0" />
          Low battery warning ({battery.level}%). Please plug in your charger soon.
        </div>
      )}

      {recoveryNotice && (
        <div className="bg-emerald-50 dark:bg-emerald-950/60 border-b border-emerald-300 px-4 py-2 text-xs text-emerald-900 dark:text-emerald-200 flex items-center justify-between">
          <span>{recoveryNotice}</span>
          <button type="button" onClick={() => setRecoveryNotice('')} className="underline ml-4">Dismiss</button>
        </div>
      )}

      {/* PROMINENT RED ALERT (confirmed) or AMBER CAUTION (uncertain) WARNING BOX directly below header */}
      {activeRedAlert && (
        <div
          role="alert"
          aria-live="assertive"
          className={`shadow-xl px-4 sm:px-6 py-3.5 ${
            activeRedAlert.code === 'POSSIBLE_PHONE_DETECTED'
              ? 'bg-amber-500 text-slate-950 border-b-4 border-amber-800'
              : 'bg-red-600 text-white border-b-4 border-red-900'
          }`}
        >
          <div className="max-w-7xl mx-auto flex flex-wrap items-center justify-between gap-3">
            <div className="flex items-start sm:items-center gap-3.5 min-w-0">
              <div
                className={`w-10 h-10 rounded-full border-2 flex items-center justify-center shrink-0 ${
                  activeRedAlert.code === 'POSSIBLE_PHONE_DETECTED'
                    ? 'bg-amber-600/40 border-amber-900'
                    : 'bg-red-800/80 border-red-200'
                }`}
              >
                <AlertTriangle className="w-6 h-6" />
              </div>
              <div className="min-w-0">
                <p className="text-sm sm:text-base font-extrabold tracking-wide uppercase leading-tight flex flex-wrap items-center gap-2">
                  <span>{activeRedAlert.title}</span>
                  {activeRedAlert.occurredAt && (
                    <span
                      className={`px-2 py-0.5 rounded text-[11px] font-mono font-semibold tracking-normal normal-case ${
                        activeRedAlert.code === 'POSSIBLE_PHONE_DETECTED'
                          ? 'bg-amber-800/20 text-slate-950'
                          : 'bg-red-950/70 text-red-100'
                      }`}
                    >
                      {formatAlertTimestamp(activeRedAlert.occurredAt)}
                    </span>
                  )}
                  {activeRedAlert.extraCount > 0 && (
                    <span
                      className={`px-2 py-0.5 rounded text-[11px] font-bold tracking-normal normal-case ${
                        activeRedAlert.code === 'POSSIBLE_PHONE_DETECTED'
                          ? 'bg-amber-800/20'
                          : 'bg-red-900/80'
                      }`}
                    >
                      +{activeRedAlert.extraCount} more alert{activeRedAlert.extraCount === 1 ? '' : 's'}
                    </span>
                  )}
                </p>
                <p
                  className={`text-xs sm:text-sm font-medium mt-0.5 ${
                    activeRedAlert.code === 'POSSIBLE_PHONE_DETECTED'
                      ? 'text-slate-900'
                      : 'text-red-50'
                  }`}
                >
                  {activeRedAlert.message}
                </p>
                {Array.isArray(activeRedAlert.items) && activeRedAlert.items.length > 1 && (
                  <div className="flex flex-wrap gap-1.5 mt-1.5">
                    {activeRedAlert.items.slice(1).map((item, idx) => (
                      <span
                        key={`${item.code}-${idx}`}
                        className="inline-flex items-center gap-1.5 px-2 py-0.5 rounded bg-red-950/70 border border-red-300/40 text-[11px] font-semibold text-red-50"
                      >
                        <span>{item.title}</span>
                        {item.occurredAt && (
                          <span className="font-mono text-[10px] opacity-85">
                            {formatAlertTimestamp(item.occurredAt)}
                          </span>
                        )}
                      </span>
                    ))}
                  </div>
                )}
              </div>
            </div>
            <div className="flex items-center gap-3 shrink-0">
              <span
                className={`px-2.5 py-1 rounded border text-xs font-bold tabular-nums ${
                  activeRedAlert.code === 'POSSIBLE_PHONE_DETECTED'
                    ? 'bg-amber-800/15 border-amber-900/40 text-slate-950'
                    : 'bg-red-900/80 border-red-300/60 text-white'
                }`}
              >
                Warnings: {Math.min(warningCount, MAX_WARNINGS)}/{MAX_WARNINGS}
              </span>
            </div>
          </div>
        </div>
      )}

      {infoBanner && (
        <div
          role="status"
          aria-live="polite"
          className="bg-blue-50 dark:bg-blue-950/60 border-b border-blue-300 dark:border-blue-800 px-4 py-2 text-xs sm:text-sm text-blue-900 dark:text-blue-100 flex items-center justify-between gap-3"
        >
          <span className="flex items-center gap-2 font-medium">
            <Info className="w-4 h-4 shrink-0 text-blue-600 dark:text-blue-300" />
            {infoBanner}
          </span>
          <button type="button" onClick={() => setInfoBanner('')} className="underline text-xs ml-4 shrink-0">
            Dismiss
          </button>
        </div>
      )}

      {alertBanner && !activeRedAlert && (
        <div className="bg-red-50 dark:bg-red-950/70 border-b-2 border-red-400 dark:border-red-700 px-4 py-2.5 text-xs sm:text-sm text-red-900 dark:text-red-100 flex items-center justify-between gap-3">
          <span className="flex items-center gap-2 font-semibold">
            <AlertTriangle className="w-4 h-4 shrink-0 text-red-600 dark:text-red-300" />
            {alertBanner}
          </span>
          <button type="button" onClick={() => setAlertBanner('')} className="underline text-xs ml-4 shrink-0">
            Dismiss
          </button>
        </div>
      )}

      {showInstructions && (
        <div className="bg-surface border-b border-border px-4 sm:px-6 py-3">
          <div className="max-w-7xl mx-auto text-xs text-ink-muted whitespace-pre-line">
            <strong className="text-ink block mb-1">Examination Instructions:</strong>
            {session.instructions || 'Answer all questions within the allotted time. Answers auto-save automatically.'}
          </div>
        </div>
      )}

      <div className="flex-1 max-w-7xl w-full mx-auto p-4 sm:p-6 grid grid-cols-1 lg:grid-cols-4 gap-6 relative">
        <div className="lg:col-span-3 space-y-4">
          {currentQ ? (
            <div className="enterprise-card p-5 sm:p-6 space-y-5">
              <div className="flex flex-wrap items-center justify-between gap-2 pb-3 border-b border-border">
                <div className="flex items-center gap-2.5">
                  <span className="px-2.5 py-0.5 rounded bg-primary text-white text-xs font-semibold tabular-nums">
                    Question {currentIdx + 1} of {questions.length}
                  </span>
                  <span className="text-xs font-medium text-ink-muted">
                    {currentQ.subject} &bull; {currentQ.topic} &bull; {currentQ.questionType || 'MCQ'}
                  </span>
                </div>
                <div className="flex items-center gap-3 text-xs">
                  <span className="font-semibold text-accent">{currentQ.marks} Marks</span>
                  <span
                    className={`font-medium ${
                      saveState === 'Save failed'
                        ? 'text-danger'
                        : saveState === 'Saved'
                        ? 'text-success'
                        : 'text-amber-600'
                    }`}
                  >
                    {saveState}
                  </span>
                </div>
              </div>

              <MathText
                text={currentQ.questionText}
                className="text-base font-medium text-ink leading-relaxed select-none"
              />

              {(currentQ.imageUrl || (currentQ.additionalImageUrls && currentQ.additionalImageUrls.length > 0)) && (
                <div className="w-full flex flex-wrap gap-3 items-start">
                  {currentQ.imageUrl && (
                    <QuestionImage
                      key={currentQ.questionId}
                      src={currentQ.imageUrl}
                      alt={`Diagram for Question ${currentIdx + 1}`}
                      caption=""
                      maxHeightClass="max-h-[420px]"
                      allowZoom={true}
                    />
                  )}
                  {(currentQ.additionalImageUrls || []).map((imgUrl, idx) => (
                    <QuestionImage
                      key={`${currentQ.questionId}-extra-${idx}`}
                      src={imgUrl}
                      alt={`Additional diagram for Question ${currentIdx + 1}`}
                      caption=""
                      maxHeightClass="max-h-[420px]"
                      allowZoom={true}
                    />
                  ))}
                </div>
              )}

              {/* Question input renderer by type */}
              {currentQ.questionType === 'SHORT_ANSWER' ? (
                <input
                  type="text"
                  value={currentQ.submittedTextAnswer || ''}
                  onChange={(e) => saveQuestionAnswer(currentQ, { submittedTextAnswer: e.target.value }, true)}
                  placeholder="Enter your short answer..."
                  className="enterprise-input"
                />
              ) : currentQ.questionType === 'PARAGRAPH' || currentQ.questionType === 'THEORY' ? (
                <textarea
                  rows={6}
                  value={currentQ.submittedTextAnswer || ''}
                  onChange={(e) => saveQuestionAnswer(currentQ, { submittedTextAnswer: e.target.value }, true)}
                  placeholder="Write your detailed response here..."
                  className="enterprise-input"
                />
              ) : currentQ.questionType === 'CHECKBOXES' ? (
                <div className="space-y-2.5">
                  <p className="text-xs text-ink-muted">Select all correct options:</p>
                  {currentQ.options.map((opt) => {
                    const selected = Array.isArray(currentQ.selectedOptionIds) && currentQ.selectedOptionIds.includes(opt.id);
                    return (
                      <button
                        key={opt.id}
                        type="button"
                        onClick={() => toggleCheckboxOption(currentQ, opt.id)}
                        className={`w-full text-left p-3.5 rounded-xl border transition-all flex items-start gap-3 min-h-[46px] select-none ${
                          selected
                            ? 'border-accent bg-surface-alt ring-2 ring-accent/60 shadow-md'
                            : 'border-border bg-surface/60 hover:bg-surface-alt/70'
                        }`}
                      >
                        <input type="checkbox" readOnly checked={selected} className="mt-1 shrink-0" />
                        <div className="text-sm text-ink flex items-start gap-2 min-w-0 flex-1">
                          <span className="font-semibold shrink-0">{opt.optionLabel}.</span>
                          <OptionContent option={opt} maxImageHeightClass="max-h-36" className="flex-1" />
                        </div>
                      </button>
                    );
                  })}
                </div>
              ) : currentQ.questionType === 'TRUE_FALSE' && (!currentQ.options || currentQ.options.length === 0) ? (
                <div className="grid grid-cols-2 gap-3">
                  {[true, false].map((val) => {
                    const selected = currentQ.submittedBooleanAnswer === val;
                    return (
                      <button
                        key={String(val)}
                        type="button"
                        onClick={() => saveQuestionAnswer(currentQ, { submittedBooleanAnswer: val })}
                        className={`p-3.5 rounded-xl border font-medium text-sm ${
                          selected ? 'border-accent bg-primary text-white' : 'border-border bg-surface-alt text-ink'
                        }`}
                      >
                        {val ? 'True' : 'False'}
                      </button>
                    );
                  })}
                </div>
              ) : (
                <div className="space-y-2.5">
                  {currentQ.options.map((opt) => {
                    const selected = currentQ.selectedOptionId === opt.id;
                    return (
                      <button
                        key={opt.id}
                        type="button"
                        onClick={() =>
                          saveQuestionAnswer(currentQ, {
                            selectedOptionId: opt.id,
                            submittedBooleanAnswer:
                              currentQ.questionType === 'TRUE_FALSE'
                                ? opt.optionText.toLowerCase() === 'true'
                                : null
                          })
                        }
                        className={`w-full text-left p-3.5 rounded-xl border transition-all flex items-start gap-3 min-h-[46px] select-none ${
                          selected
                            ? 'border-accent bg-surface-alt ring-2 ring-accent/60 shadow-md -translate-y-0.5'
                            : 'border-border bg-surface/60 hover:bg-surface-alt/70 hover:-translate-y-0.5 hover:shadow-sm'
                        }`}
                      >
                        <span
                          className={`w-6 h-6 rounded flex items-center justify-center text-xs font-semibold shrink-0 ${
                            selected
                              ? 'bg-primary text-white'
                              : 'bg-surface-alt text-ink border border-border'
                          }`}
                        >
                          {opt.optionLabel}
                        </span>
                        <div className="text-sm text-ink pt-0.5 min-w-0 flex-1">
                          <OptionContent option={opt} maxImageHeightClass="max-h-40" />
                        </div>
                      </button>
                    );
                  })}
                </div>
              )}

              <div className="pt-4 border-t border-border flex flex-wrap items-center justify-between gap-3">
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    disabled={currentIdx === 0}
                    onClick={() => setCurrentIdx((i) => Math.max(0, i - 1))}
                    className="btn-secondary text-xs"
                  >
                    <ChevronLeft className="w-4 h-4" /> Previous
                  </button>
                  <button
                    type="button"
                    disabled={currentIdx >= questions.length - 1}
                    onClick={() => setCurrentIdx((i) => Math.min(questions.length - 1, i + 1))}
                    className="btn-primary text-xs"
                  >
                    Next <ChevronRight className="w-4 h-4" />
                  </button>
                </div>

                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={() =>
                      saveQuestionAnswer(currentQ, { markedForReview: !currentQ.markedForReview })
                    }
                    className={`btn-secondary text-xs ${
                      currentQ.markedForReview ? 'border-amber-500 text-amber-700 dark:text-amber-300' : ''
                    }`}
                  >
                    <Bookmark className="w-3.5 h-3.5" />
                    {currentQ.markedForReview ? 'Marked for Review' : 'Mark for Review'}
                  </button>
                  {isQuestionAnswered(currentQ) && (
                    <button
                      type="button"
                      onClick={() =>
                        saveQuestionAnswer(currentQ, {
                          selectedOptionId: null,
                          selectedOptionIds: [],
                          submittedTextAnswer: '',
                          submittedBooleanAnswer: null
                        })
                      }
                      className="btn-secondary text-xs"
                    >
                      Clear Response
                    </button>
                  )}
                </div>
              </div>
            </div>
          ) : (
            <div className="enterprise-card p-6 text-sm text-ink-muted">No questions assigned to this exam.</div>
          )}
        </div>

        <div className="space-y-4">
          <div className="enterprise-card p-4 space-y-3">
            <div className="bg-slate-950 rounded overflow-hidden aspect-video border border-border flex items-center justify-center">
              <video
                ref={previewVideoRef}
                autoPlay
                playsInline
                muted
                className={`w-full h-full object-cover ${cameraActive ? 'block' : 'hidden'}`}
              />
              {!cameraActive && <span className="text-xs text-slate-400">Webcam standby</span>}
            </div>
            <ul className="space-y-2 text-xs">
              <li className="flex items-center justify-between gap-2">
                <span className="flex items-center gap-1.5 text-ink-muted font-medium">
                  <Camera className="w-3.5 h-3.5" /> Camera
                </span>
                <StatusBadge
                  status={cameraActive ? 'ACTIVE' : 'REJECTED'}
                  label={cameraActive ? 'ACTIVE' : 'INACTIVE'}
                />
              </li>
              <li className="flex items-start justify-between gap-2">
                <span className="flex items-center gap-1.5 text-ink-muted font-medium">
                  <Mic className="w-3.5 h-3.5 shrink-0" /> Microphone
                </span>
                <div className="flex flex-col items-end gap-1">
                  <StatusBadge
                    status={micActive ? 'ACTIVE' : 'REJECTED'}
                    label={micActive ? 'ACTIVE' : 'INACTIVE'}
                  />
                  <span
                    className={`text-[10px] font-semibold tracking-wide ${
                      !micActive || audioEnvStatus === 'MICROPHONE INACTIVE'
                        ? 'text-danger'
                        : audioEnvStatus === 'DISTURBANCE DETECTED'
                        ? 'text-danger'
                        : 'text-success'
                    }`}
                  >
                    {!micActive ? 'MICROPHONE INACTIVE' : audioEnvStatus}
                  </span>
                </div>
              </li>
              <li className="flex items-center justify-between gap-2">
                <span className="flex items-center gap-1.5 text-ink-muted font-medium">
                  <Monitor className="w-3.5 h-3.5" /> Screen Sharing
                </span>
                <StatusBadge
                  status={screenActive ? 'ACTIVE' : 'REJECTED'}
                  label={screenActive ? 'ACTIVE' : 'INACTIVE'}
                />
              </li>
              <li className="flex items-center justify-between gap-2">
                <span className="text-ink-muted font-medium">Face Detection</span>
                <StatusBadge
                  status={
                    !cameraActive
                      ? 'REJECTED'
                      : aiTelemetry.aiServiceStatus === 'UNAVAILABLE' || aiTelemetry.moduleStatuses?.faceDetection === 'UNAVAILABLE' || aiTelemetry.faceStatus === 'UNAVAILABLE' || aiTelemetry.faceStatus === 'ERROR'
                      ? 'PENDING'
                      : aiTelemetry.faceStatus === 'MULTIPLE_FACES'
                      ? 'REJECTED'
                      : aiTelemetry.faceStatus === 'NO_FACE'
                      ? 'REJECTED'
                      : aiTelemetry.faceStatus === 'SINGLE_FACE'
                      ? 'ACTIVE'
                      : 'PENDING'
                  }
                  label={
                    !cameraActive
                      ? 'CAMERA INACTIVE'
                      : aiTelemetry.aiServiceStatus === 'RECONNECTING'
                      ? 'RECONNECTING...'
                      : aiTelemetry.aiServiceStatus === 'UNAVAILABLE' || aiTelemetry.moduleStatuses?.faceDetection === 'UNAVAILABLE' || aiTelemetry.faceStatus === 'UNAVAILABLE' || aiTelemetry.faceStatus === 'ERROR'
                      ? 'MONITORING UNAVAILABLE'
                      : aiTelemetry.faceStatus === 'MULTIPLE_FACES'
                      ? 'MULTIPLE FACES DETECTED'
                      : aiTelemetry.faceStatus === 'NO_FACE'
                      ? 'NO FACE DETECTED'
                      : aiTelemetry.faceStatus === 'SINGLE_FACE'
                      ? 'FACE DETECTED'
                      : 'CHECKING...'
                  }
                />
              </li>
            </ul>
          </div>

          <div className="enterprise-card p-4 space-y-3">
            <div className="flex items-center justify-between">
              <h3 className="text-[11px] font-semibold uppercase tracking-wider text-ink-muted">
                Question Palette
              </h3>
              <span className="text-xs text-ink-muted tabular-nums">
                {answeredCount}/{questions.length}
              </span>
            </div>
            <div className="grid grid-cols-5 gap-1.5">
              {questions.map((q, idx) => {
                const isCurrent = idx === currentIdx;
                const isAns = isQuestionAnswered(q);
                const isReview = q.markedForReview;
                let style = 'bg-surface-alt text-ink border-border';
                if (isAns) style = 'bg-emerald-600 text-white border-emerald-700';
                if (isReview) style = 'bg-amber-500 text-white border-amber-600';
                if (isCurrent) style += ' ring-2 ring-accent ring-offset-1';
                return (
                  <button
                    key={q.questionId}
                    type="button"
                    onClick={() => setCurrentIdx(idx)}
                    className={`h-8 rounded border text-xs font-semibold tabular-nums transition ${style}`}
                  >
                    {idx + 1}
                  </button>
                );
              })}
            </div>
            <div className="pt-2 border-t border-border grid grid-cols-2 gap-1.5 text-[11px] text-ink-muted">
              <span className="flex items-center gap-1.5">
                <span className="w-2.5 h-2.5 rounded-sm bg-emerald-600 inline-block" /> Answered ({answeredCount})
              </span>
              <span className="flex items-center gap-1.5">
                <span className="w-2.5 h-2.5 rounded-sm bg-amber-500 inline-block" /> Review ({reviewCount})
              </span>
              <span className="flex items-center gap-1.5">
                <span className="w-2.5 h-2.5 rounded-sm bg-surface-alt border border-border inline-block" /> Unanswered ({questions.length - answeredCount})
              </span>
            </div>
          </div>
        </div>
      </div>

      {/* Mandatory Fullscreen Enforcement Overlay */}
      {fullscreenLost && !mustBlockForScreenShare && (
        <div className="fixed inset-0 z-40 bg-black/80 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="enterprise-card max-w-md w-full p-6 space-y-4 text-center">
            <Maximize2 className="w-10 h-10 text-warning mx-auto" />
            <h3 className="text-lg font-semibold text-ink">Fullscreen Mode Required</h3>
            <p className="text-xs text-ink-muted leading-relaxed">
              {network.status === 'DISCONNECTED'
                ? 'You may exit fullscreen temporarily to reconnect Wi-Fi. No violation is recorded during verified disconnection recovery.'
                : 'Exiting fullscreen (including holding the Escape key) is recorded as a violation. You must restore fullscreen mode before continuing the examination.'}
              {network.status !== 'DISCONNECTED' && warningCount > 0
                ? ` Current warnings: (${Math.min(warningCount, MAX_WARNINGS)}/${MAX_WARNINGS}). Tab switches: (${Math.min(tabSwitchCount, session?.maxTabSwitches || 3)}/${session?.maxTabSwitches || 3}).`
                : ''}
              {' '}The server timer continues running.
            </p>
            {lockdownCapabilities.keyboardLockSupported && (
              <p className="text-[11px] text-ink-muted">
                Restoring fullscreen re-activates short Escape-key locking ({lockdownCapabilities.browser}). Holding Esc ~2s exits fullscreen per browser policy and immediately triggers a violation.
              </p>
            )}
            <button
              type="button"
              onClick={requestFullScreen}
              className="btn-primary w-full"
            >
              <Maximize2 className="w-4 h-4" /> Restore Fullscreen &amp; Continue
            </button>
          </div>
        </div>
      )}

      {/* Mandatory Screen Sharing Interruption / Recovery Gate */}
      {mustBlockForScreenShare && (
        <div className="fixed inset-0 z-40 bg-black/75 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="enterprise-card max-w-md w-full p-6 space-y-4">
            <div className="flex items-center gap-2 text-danger">
              <Monitor className="w-5 h-5" />
              <h3 className="text-base font-semibold">Mandatory Screen Sharing Interrupted</h3>
            </div>
            <p className="text-sm text-ink-muted">
              Screen sharing is required throughout this examination. Your stream stopped or ended after a page refresh.
              Re-share your entire screen to continue answering questions.
            </p>
            {error && <p className="text-xs text-danger">{error}</p>}
            <div className="flex flex-col gap-2 pt-1">
              <button
                type="button"
                disabled={resumingShare}
                onClick={handleResumeScreenShare}
                className="btn-primary w-full"
              >
                <RefreshCw className="w-4 h-4" />
                {resumingShare ? 'Initializing Screen Share...' : 'Re-Share Screen to Resume Exam'}
              </button>
              <button
                type="button"
                onClick={() => setShowConfirmSubmit(true)}
                className="btn-secondary w-full text-xs"
              >
                Submit Exam Instead
              </button>
            </div>
          </div>
        </div>
      )}

      {showConfirmSubmit && (
        <div className="fixed inset-0 z-50 bg-black/55 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="enterprise-card max-w-md w-full p-6 space-y-4">
            <h3 className="text-base font-semibold text-ink">Confirm Examination Submission</h3>
            <p className="text-sm text-ink-muted">
              You have answered <strong>{answeredCount}</strong> of <strong>{questions.length}</strong> questions
              {reviewCount > 0 ? ` (${reviewCount} marked for review)` : ''}. Once submitted, responses cannot be modified.
            </p>
            <div className="flex justify-end gap-2 pt-2">
              <button type="button" onClick={() => setShowConfirmSubmit(false)} className="btn-secondary" disabled={submitting}>
                Continue Exam
              </button>
              <button type="button" onClick={() => handleFinalSubmit(false)} className="btn-primary" disabled={submitting}>
                {submitting ? 'Submitting...' : 'Confirm & Submit'}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
