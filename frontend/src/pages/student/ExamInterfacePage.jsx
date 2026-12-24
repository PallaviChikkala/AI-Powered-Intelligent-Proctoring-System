import React, { useEffect, useRef, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import {
  AlertTriangle,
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
  ShieldAlert
} from 'lucide-react';
import { api } from '../../api/client';
import { useProctoringStreams } from '../../context/ProctoringStreamContext';
import StatusBadge from '../../components/StatusBadge';
import QuestionImage from '../../components/QuestionImage';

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
    screenStreamRef,
    cameraActive,
    micActive,
    screenActive,
    screenShareSessionToken,
    screenShareStatus,
    updateScreenShareSession,
    setCameraActive,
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
  const [tabSwitchCount, setTabSwitchCount] = useState(0);
  const [warningCount, setWarningCount] = useState(0);
  const [fullscreenLost, setFullscreenLost] = useState(false);
  const [recoveryNotice, setRecoveryNotice] = useState('');
  const MAX_WARNINGS = 5;
  const [resumingShare, setResumingShare] = useState(false);
  const [error, setError] = useState('');
  const [aiTelemetry, setAiTelemetry] = useState({
    aiServiceStatus: 'INITIALIZING',
    faceCount: null,
    faceStatus: 'PENDING',
    phoneDetected: false,
    phoneConfidence: null,
    phoneDetectionStatus: 'NO_PHONE',
    additionalPersonDetected: false,
    gazeDirection: 'CENTER',
    headPoseDirection: 'CENTER',
    headPose: null
  });
  const [isFinalizing, setIsFinalizing] = useState(false);

  const previewVideoRef = useRef(null);
  const autoSubmittedRef = useRef(false);
  const hiddenSinceRef = useRef(null);
  const pendingSaveSeqRef = useRef(0);
  const textDebounceRef = useRef(null);
  const aiInFlightRef = useRef(false);
  const monitoringActiveRef = useRef(true);
  const aiIntervalRef = useRef(null);
  const heartbeatIntervalRef = useRef(null);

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
    if (previewVideoRef.current) {
      previewVideoRef.current.srcObject = null;
    }
    stopAllStreams();
    if (document.fullscreenElement) {
      document.exitFullscreen().catch(() => {});
    }
  };

  useEffect(() => {
    api
      .get(`/exam-attempts/${attemptId}`)
      .then((res) => {
        const s = res.data?.data;
        setSession(s);
        setQuestions(s.questions || []);
        setRemainingSeconds(s.remainingSeconds ?? 0);
        setTabSwitchCount(s.tabSwitchCount ?? 0);
        setWarningCount(s.violationCount ?? 0);
        if (s.screenShareSessionToken && !screenShareSessionToken) {
          updateScreenShareSession(s.screenShareSessionToken, s.screenShareStatus || 'NOT_STARTED');
        }
        if (s.status !== 'IN_PROGRESS') {
          shutdownProctoring();
          return;
        }
        monitoringActiveRef.current = true;
        // Automatically request fullscreen when exam is IN_PROGRESS
        if (s.status === 'IN_PROGRESS' && !document.fullscreenElement) {
          document.documentElement.requestFullscreen?.().catch(() => {
            setFullscreenLost(true);
          });
        }
      })
      .catch((err) => setError(err.message));
  }, [attemptId]);

  useEffect(() => {
    if (previewVideoRef.current && cameraStreamRef.current) {
      previewVideoRef.current.srcObject = cameraStreamRef.current;
    }
  }, [session, cameraActive]);

  // Continuous live AI proctoring frame analysis while exam is IN_PROGRESS
  useEffect(() => {
    if (!session || session.status !== 'IN_PROGRESS' || !cameraActive || !monitoringActiveRef.current) return;

    const captureAndAnalyze = async () => {
      if (!monitoringActiveRef.current || aiInFlightRef.current) return;
      const video = previewVideoRef.current;
      if (!video || video.readyState < 2 || !video.videoWidth || !video.videoHeight) return;

      aiInFlightRef.current = true;
      try {
        const targetW = Math.min(480, video.videoWidth);
        const targetH = Math.round((targetW / video.videoWidth) * video.videoHeight);
        const canvas = document.createElement('canvas');
        canvas.width = targetW;
        canvas.height = targetH;
        canvas.getContext('2d').drawImage(video, 0, 0, targetW, targetH);

        const blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/jpeg', 0.72));
        if (!blob || !monitoringActiveRef.current) return;

        const formData = new FormData();
        formData.append('attemptId', String(session.attemptId));
        formData.append('file', blob, `frame-${Date.now()}.jpg`);

        const res = await api.post('/proctoring/ai/analyze-frame', formData);
        const data = res.data?.data;
        if (!data || !monitoringActiveRef.current) return;

        if (data.monitoringStopped || (data.attemptStatus && data.attemptStatus !== 'IN_PROGRESS')) {
          shutdownProctoring();
          setSession((prev) => prev ? { ...prev, status: data.attemptStatus || 'AUTO_SUBMITTED' } : prev);
          return;
        }

        if (data.aiServiceStatus === 'UNAVAILABLE' || data.ok === false) {
          setAiTelemetry((prev) => ({ ...prev, aiServiceStatus: 'UNAVAILABLE', phoneDetectionStatus: 'UNAVAILABLE' }));
          return;
        }

        const detStatus = data.detectionStatus || 'NO_PHONE';
        const phoneConf = typeof data.phoneConfidence === 'number' && data.phoneConfidence > 0 ? data.phoneConfidence : null;
        setAiTelemetry({
          aiServiceStatus: data.aiServiceStatus || 'ACTIVE',
          faceCount: typeof data.faceCount === 'number' ? data.faceCount : null,
          faceStatus: data.faceStatus || 'UNKNOWN',
          phoneDetected: detStatus === 'CONFIRMED' && Boolean(data.phoneDetected) && phoneConf !== null,
          phoneConfidence: phoneConf,
          phoneDetectionStatus: detStatus,
          additionalPersonDetected: Boolean(data.additionalPersonDetected),
          gazeDirection: data.gazeDirection || 'CENTER',
          headPoseDirection: data.headPoseDirection || 'CENTER',
          headPose: data.headPose || null
        });

        if (typeof data.warningCount === 'number') {
          setWarningCount(data.warningCount);
          if (data.warningCount >= MAX_WARNINGS && !autoSubmittedRef.current) {
            autoSubmittedRef.current = true;
            shutdownProctoring();
            setSession((prev) => prev ? { ...prev, status: 'AUTO_SUBMITTED', submissionReason: 'MAXIMUM_WARNINGS_REACHED' } : prev);
            return;
          }
        }

        if (Array.isArray(data.persistedEvents) && data.persistedEvents.length > 0) {
          const latest = data.persistedEvents[0];
          const confNote = latest.confidenceScore > 0 ? ` (${Number(latest.confidenceScore).toFixed(1)}%)` : '';
          setAlertBanner(
            `AI Warning (${String(latest.violationType || '').replace(/_/g, ' ')})${confNote}: ${latest.description || 'Recorded for officer review.'}`
          );
        }
      } catch {
        if (monitoringActiveRef.current) {
          setAiTelemetry((prev) => ({ ...prev, aiServiceStatus: 'UNAVAILABLE' }));
        }
      } finally {
        aiInFlightRef.current = false;
      }
    };

    const initialTimer = setTimeout(captureAndAnalyze, 1200);
    aiIntervalRef.current = setInterval(captureAndAnalyze, 2500);
    return () => {
      clearTimeout(initialTimer);
      if (aiIntervalRef.current) {
        clearInterval(aiIntervalRef.current);
        aiIntervalRef.current = null;
      }
    };
  }, [session, cameraActive]);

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
        setAlertBanner(
          `Tab switch incident #${data?.incidentNumber || ''} recorded (${durationSeconds}s away).`
        );
        if (data?.autoSubmitted && !autoSubmittedRef.current) {
          autoSubmittedRef.current = true;
          stopAllStreams();
          navigate('/student/results');
        }
      } catch {
        // Ignore if session already closed
      }
    };

    const onVisibilityChange = () => {
      if (document.hidden) {
        if (hiddenSinceRef.current === null) {
          hiddenSinceRef.current = Date.now();
          setAlertBanner('Exam window lost visibility. Returning now will record duration away.');
        }
      } else if (hiddenSinceRef.current !== null) {
        const durationSeconds = Math.max(1, Math.round((Date.now() - hiddenSinceRef.current) / 1000));
        hiddenSinceRef.current = null;
        sendTabSwitchIncident(durationSeconds, 'PAGE_VISIBILITY', false);
      }
    };

    const onWindowBlur = () => {
      // Do not count ordinary window.blur alone as a confirmed tab switch; notify softly unless document becomes hidden
      if (!document.hidden && hiddenSinceRef.current === null) {
        setAlertBanner('Please keep focus inside the active examination window.');
      }
    };

    const onWindowFocus = () => {
      if (!document.hidden && hiddenSinceRef.current !== null) {
        const durationSeconds = Math.max(1, Math.round((Date.now() - hiddenSinceRef.current) / 1000));
        hiddenSinceRef.current = null;
        sendTabSwitchIncident(durationSeconds, 'WINDOW_FOCUS_RETURN', false);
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
      if (!document.fullscreenElement) {
        setFullscreenLost(true);
        setWarningCount((c) => c + 1);
        setAlertBanner('Fullscreen exited! You must restore fullscreen mode to continue the examination.');
        api.post('/violations', {
          attemptId: session.attemptId,
          studentId: session.studentId,
          examinationId: session.examinationId,
          violationType: 'FULL_SCREEN_EXIT',
          severity: 'MEDIUM',
          source: 'BROWSER_TELEMETRY',
          description: 'Candidate exited full-screen examination mode.'
        }).catch(() => {});
      } else {
        setFullscreenLost(false);
      }
    };

    const activeToken = screenShareSessionToken || session.screenShareSessionToken;
    const notifyScreenInterrupted = (reason, eventSource) => {
      setScreenActive(false);
      updateScreenShareSession(activeToken, 'INTERRUPTED');
      setRecoveryNotice('');
      setAlertBanner(reason);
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
        api.post('/violations', {
          attemptId: session.attemptId,
          studentId: session.studentId,
          examinationId: session.examinationId,
          violationType: 'CAMERA_DISCONNECTED',
          severity: 'HIGH',
          source: 'BROWSER_TELEMETRY',
          description: 'Camera stream disconnected during examination.'
        }).catch(() => {});
      };
    }

    document.addEventListener('visibilitychange', onVisibilityChange);
    window.addEventListener('blur', onWindowBlur);
    window.addEventListener('focus', onWindowFocus);
    window.addEventListener('beforeunload', onBeforeUnload);
    document.addEventListener('fullscreenchange', onFullscreenChange);

    heartbeatIntervalRef.current = setInterval(async () => {
      if (!monitoringActiveRef.current) return;
      const liveTrack = screenStreamRef.current?.getVideoTracks?.()?.[0];
      const trackAlive = Boolean(liveTrack && liveTrack.readyState === 'live');
      if (!trackAlive && session.requireScreenShare && screenShareStatus === 'ACTIVE') {
        notifyScreenInterrupted('Screen sharing video track is no longer live.', 'HEARTBEAT_TRACK_CHECK');
      }
      api.patch(`/exam-attempts/${session.attemptId}/telemetry`, {
        cameraActive,
        microphoneActive: micActive,
        screenShareActive: trackAlive
      }).catch(() => {});

      if (activeToken && trackAlive) {
        api.post(`/proctoring/screen-share/${activeToken}/heartbeat`, { trackAlive: true })
          .then((r) => {
            if (r.data?.data?.status) {
              updateScreenShareSession(activeToken, r.data.data.status);
            }
          })
          .catch(() => {});
      }
    }, 10000);

    return () => {
      document.removeEventListener('visibilitychange', onVisibilityChange);
      window.removeEventListener('blur', onWindowBlur);
      window.removeEventListener('focus', onWindowFocus);
      window.removeEventListener('beforeunload', onBeforeUnload);
      document.removeEventListener('fullscreenchange', onFullscreenChange);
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

  const persistAnswerWithRetry = async (payload, retryCount = 0) => {
    const seq = ++pendingSaveSeqRef.current;
    setSaveState(retryCount > 0 ? 'Retrying' : 'Saving');
    try {
      const res = await api.put(`/exam-attempts/${attemptId}/answer`, payload);
      if (seq === pendingSaveSeqRef.current) {
        setSaveState('Saved');
      }
      if (typeof res.data?.data?.remainingSeconds === 'number') {
        setRemainingSeconds(res.data.data.remainingSeconds);
      }
    } catch (err) {
      if (retryCount < 2 && !err.message.toLowerCase().includes('expired')) {
        setSaveState('Retrying');
        setTimeout(() => persistAnswerWithRetry(payload, retryCount + 1), 1500 * (retryCount + 1));
      } else {
        setSaveState('Save failed');
        setError(err.message);
      }
    }
  };

  const patchQuestionLocal = (questionId, patch) => {
    setQuestions((prev) =>
      prev.map((q) => (q.questionId === questionId ? { ...q, ...patch } : q))
    );
  };

  const saveQuestionAnswer = (q, patch, debounce = false) => {
    if (session.status !== 'IN_PROGRESS' || isFinalizing) return;
    const updated = { ...q, ...patch };
    patchQuestionLocal(q.questionId, patch);
    const payload = {
      questionId: q.questionId,
      selectedOptionId: updated.selectedOptionId ?? null,
      selectedOptionIds: updated.selectedOptionIds ?? [],
      submittedTextAnswer: updated.submittedTextAnswer ?? null,
      submittedBooleanAnswer: updated.submittedBooleanAnswer ?? null,
      markedForReview: Boolean(updated.markedForReview)
    };
    if (debounce) {
      if (textDebounceRef.current) clearTimeout(textDebounceRef.current);
      setSaveState('Saving');
      textDebounceRef.current = setTimeout(() => persistAnswerWithRetry(payload, 0), 500);
    } else {
      persistAnswerWithRetry(payload, 0);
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
      // Confirm submission on backend FIRST before stopping media tracks.
      const submitRes = await api.post(`/exam-attempts/${attemptId}/submit?autoSubmit=${autoSubmit}`);
      if (token) {
        await api.post(`/proctoring/screen-share/${token}/stop?examEnded=true`).catch(() => {});
      }
      shutdownProctoring();
      const submittedAt = submitRes.data?.data?.submittedAt || new Date().toISOString();
      setSession((prev) =>
        prev
          ? {
              ...prev,
              status: autoSubmit ? 'AUTO_SUBMITTED' : 'SUBMITTED',
              submittedAt,
              submissionReason: autoSubmit ? 'TIME_EXPIRED' : 'MANUAL_SUBMIT'
            }
          : prev
      );
      setShowConfirmSubmit(false);
    } catch (err) {
      setError(err.message);
      setIsFinalizing(false);
      setSubmitting(false);
    }
  };

  const requestFullScreen = () => {
    document.documentElement.requestFullscreen?.().catch(() => {});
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
    return (
      <div className="min-h-screen bg-canvas flex items-center justify-center p-6">
        <div className="enterprise-card p-6 max-w-md w-full space-y-4 text-center">
          <CheckCircle2 className="w-10 h-10 text-success mx-auto" />
          <h2 className="text-lg font-semibold text-ink">Exam Submitted Successfully</h2>
          <p className="text-xs text-ink-muted">
            Status: <strong>{session.status.replace(/_/g, ' ')}</strong>
            {session.submittedAt ? ` • Submitted: ${new Date(session.submittedAt).toLocaleString()}` : ''}
          </p>
          <p className="text-sm text-ink-muted">
            Reason: {session.submissionReason || 'SUBMITTED'}. All webcam, microphone, screen sharing, and AI proctoring monitoring have completely stopped.
          </p>
          <div className="flex flex-col gap-2">
            <button type="button" onClick={() => navigate('/student/results')} className="btn-primary w-full">
              Go to Results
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
    <div className="min-h-screen bg-canvas bg-grid-3d text-ink flex flex-col">
      <header className="sticky top-0 z-30 bg-navbar text-navbar-ink border-b border-navbar-border px-4 sm:px-6 py-2.5 shadow-md">
        <div className="max-w-7xl mx-auto flex flex-wrap items-center justify-between gap-3">
          <div>
            <p className="text-[11px] uppercase tracking-wider opacity-75 font-medium">
              {session.examCode} &bull; {session.studentCode} ({session.studentName})
            </p>
            <h1 className="text-sm sm:text-base font-semibold">{session.examTitle}</h1>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <div className="px-2.5 py-1 rounded bg-black/15 border border-navbar-border text-xs font-medium flex items-center gap-1.5">
              <Monitor className="w-3.5 h-3.5" />
              <span>Screen: {screenActive ? 'ACTIVE' : (screenShareStatus || 'INTERRUPTED')}</span>
            </div>
            <div className={`px-2.5 py-1 rounded border text-xs font-semibold ${
              warningCount >= MAX_WARNINGS - 1
                ? 'bg-red-600/80 border-red-300 text-white'
                : 'bg-black/15 border-navbar-border'
            }`}>
              Warnings: <strong className="tabular-nums">{Math.min(warningCount, MAX_WARNINGS)}/{MAX_WARNINGS}</strong>
            </div>
            <div className="px-2.5 py-1 rounded bg-black/15 border border-navbar-border text-xs font-medium">
              Tab Switches: <strong className="tabular-nums">{tabSwitchCount}</strong>
            </div>
            <div className="px-3 py-1.5 rounded bg-black/15 dark:bg-white/15 border border-navbar-border flex items-center gap-2 font-mono text-sm font-semibold tabular-nums">
              <Clock className="w-4 h-4 text-amber-300" />
              <span>{formatSeconds(remainingSeconds)}</span>
            </div>
            <button
              type="button"
              onClick={() => setShowInstructions((v) => !v)}
              className="px-3 py-1.5 rounded bg-black/10 dark:bg-white/10 hover:bg-black/20 text-xs font-medium flex items-center gap-1.5"
            >
              <Info className="w-3.5 h-3.5" /> Instructions
            </button>
            <button
              type="button"
              onClick={requestFullScreen}
              className="hidden sm:inline-flex px-3 py-1.5 rounded bg-black/10 dark:bg-white/10 hover:bg-black/20 text-xs font-medium items-center gap-1.5"
            >
              <Maximize2 className="w-3.5 h-3.5" /> Full Screen
            </button>
            <button
              type="button"
              onClick={() => setShowConfirmSubmit(true)}
              className="btn-primary text-xs py-1.5 px-3 min-h-[34px]"
            >
              <Send className="w-3.5 h-3.5" /> Submit Exam
            </button>
          </div>
        </div>
      </header>

      {recoveryNotice && (
        <div className="bg-emerald-50 dark:bg-emerald-950/60 border-b border-emerald-300 px-4 py-2 text-xs text-emerald-900 dark:text-emerald-200 flex items-center justify-between">
          <span>{recoveryNotice}</span>
          <button type="button" onClick={() => setRecoveryNotice('')} className="underline ml-4">Dismiss</button>
        </div>
      )}

      {alertBanner && (
        <div className="bg-amber-50 dark:bg-amber-950/60 border-b border-amber-300 dark:border-amber-800 px-4 py-2 text-xs text-amber-900 dark:text-amber-200 flex items-center justify-between">
          <span className="flex items-center gap-2 font-medium">
            <AlertTriangle className="w-4 h-4 shrink-0" />
            Proctoring Notice: {alertBanner}
          </span>
          <button type="button" onClick={() => setAlertBanner('')} className="underline ml-4">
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
            <div className="enterprise-card glass-3d p-5 sm:p-6 space-y-5">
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

              <p className="text-base font-medium text-ink leading-relaxed whitespace-pre-wrap">
                {currentQ.questionText}
              </p>

              {(currentQ.imageUrl || (currentQ.additionalImageUrls && currentQ.additionalImageUrls.length > 0)) && (
                <div className="w-full flex flex-wrap gap-3 items-start">
                  {currentQ.imageUrl && (
                    <QuestionImage
                      key={currentQ.questionId}
                      src={currentQ.imageUrl}
                      alt={`Diagram for Question ${currentIdx + 1}`}
                      caption={currentQ.imageOriginalName ? `Figure: ${currentQ.imageOriginalName} (click to enlarge)` : 'Click image to enlarge'}
                      maxHeightClass="max-h-[420px]"
                      allowZoom={true}
                    />
                  )}
                  {(currentQ.additionalImageUrls || []).map((imgUrl, idx) => (
                    <QuestionImage
                      key={`${currentQ.questionId}-extra-${idx}`}
                      src={imgUrl}
                      alt={`Figure ${idx + 2} for Question ${currentIdx + 1}`}
                      caption={`Figure ${idx + 2} (click to enlarge)`}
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
                        className={`w-full text-left p-3.5 rounded-xl border transition-all flex items-start gap-3 min-h-[46px] ${
                          selected
                            ? 'border-accent bg-surface-alt ring-2 ring-accent/60 shadow-md'
                            : 'border-border bg-surface/60 hover:bg-surface-alt/70'
                        }`}
                      >
                        <input type="checkbox" readOnly checked={selected} className="mt-1" />
                        <span className="text-sm text-ink">{opt.optionLabel}. {opt.optionText}</span>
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
                        className={`w-full text-left p-3.5 rounded-xl border transition-all flex items-start gap-3 min-h-[46px] ${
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
                        <span className="text-sm text-ink pt-0.5">{opt.optionText}</span>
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
          <div className="enterprise-card glass-3d p-4 space-y-3">
            <h3 className="text-[11px] font-semibold uppercase tracking-wider text-ink-muted">
              Monitoring Status
            </h3>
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
              <li className="flex items-center justify-between">
                <span className="flex items-center gap-1.5 text-ink-muted"><Camera className="w-3.5 h-3.5" /> Camera</span>
                <StatusBadge status={cameraActive ? 'ACTIVE' : 'REJECTED'} label={cameraActive ? 'ACTIVE' : 'OFF'} />
              </li>
              <li className="flex items-center justify-between">
                <span className="flex items-center gap-1.5 text-ink-muted"><Mic className="w-3.5 h-3.5" /> Microphone</span>
                <StatusBadge status={micActive ? 'ACTIVE' : 'REJECTED'} label={micActive ? 'ACTIVE' : 'OFF'} />
              </li>
              <li className="flex items-center justify-between">
                <span className="flex items-center gap-1.5 text-ink-muted"><Monitor className="w-3.5 h-3.5" /> Screen Share</span>
                <StatusBadge
                  status={screenActive ? 'ACTIVE' : 'REJECTED'}
                  label={screenActive ? 'ACTIVE' : (screenShareStatus || 'INTERRUPTED')}
                />
              </li>
              <li className="flex items-center justify-between">
                <span className="flex items-center gap-1.5 text-ink-muted"><ShieldAlert className="w-3.5 h-3.5" /> Tab Switches</span>
                <span className="font-mono font-semibold text-ink">{tabSwitchCount}</span>
              </li>
              <li className="flex items-center justify-between">
                <span className="text-ink-muted">AI Engine</span>
                <StatusBadge
                  status={aiTelemetry.aiServiceStatus === 'ACTIVE' ? 'ACTIVE' : aiTelemetry.aiServiceStatus === 'UNAVAILABLE' ? 'REJECTED' : 'PENDING'}
                  label={aiTelemetry.aiServiceStatus}
                />
              </li>
              <li className="flex items-center justify-between">
                <span className="text-ink-muted">Face Status</span>
                <span className={`font-semibold ${aiTelemetry.faceStatus === 'SINGLE_FACE' ? 'text-success' : aiTelemetry.faceStatus === 'MULTIPLE_FACES' || aiTelemetry.faceStatus === 'NO_FACE' ? 'text-danger' : 'text-ink-muted'}`}>
                  {aiTelemetry.faceCount != null ? `${aiTelemetry.faceCount} (${aiTelemetry.faceStatus.replace(/_/g, ' ')})` : 'Scanning...'}
                </span>
              </li>
              {(aiTelemetry.phoneDetected || aiTelemetry.additionalPersonDetected) && (
                <li className="p-2 rounded bg-red-50 dark:bg-red-950/40 border border-red-300 text-danger text-[11px] font-medium">
                  {aiTelemetry.phoneDetected && aiTelemetry.phoneConfidence != null
                    ? `Phone confirmed (${aiTelemetry.phoneConfidence.toFixed(1)}%). `
                    : ''}
                  {aiTelemetry.additionalPersonDetected ? 'Additional person detected.' : ''}
                </li>
              )}
              {aiTelemetry.headPose && aiTelemetry.headPose.detectionStatus === 'DETECTED' && (
                <li className="flex items-center justify-between text-[11px]">
                  <span className="text-ink-muted">Head Pose (Y/P/R)</span>
                  <span className="font-mono text-ink">
                    {aiTelemetry.headPose.yaw}° / {aiTelemetry.headPose.pitch}° / {aiTelemetry.headPose.roll}°
                  </span>
                </li>
              )}
              <li className="flex items-center justify-between">
                <span className="flex items-center gap-1.5 text-ink-muted"><CheckCircle2 className="w-3.5 h-3.5" /> Status</span>
                <StatusBadge status={session.status} />
              </li>
            </ul>
          </div>

          <div className="enterprise-card glass-3d p-4 space-y-3">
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
              You exited fullscreen mode. A warning has been recorded ({Math.min(warningCount, MAX_WARNINGS)}/{MAX_WARNINGS}).
              Reaching {MAX_WARNINGS} warnings automatically submits your examination.
              The server timer continues running.
            </p>
            <button
              type="button"
              onClick={() => {
                document.documentElement.requestFullscreen?.()
                  .then(() => setFullscreenLost(false))
                  .catch(() => setFullscreenLost(false));
              }}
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
          <div className="enterprise-card glass-3d max-w-md w-full p-6 space-y-4">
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
