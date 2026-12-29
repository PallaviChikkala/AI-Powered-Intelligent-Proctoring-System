import React, { useEffect, useRef, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import {
  AlertCircle,
  Camera,
  CheckCircle2,
  Info,
  KeyRound,
  Lock,
  Mail,
  Mic,
  Monitor,
  RefreshCw,
  ShieldCheck
} from 'lucide-react';
import { api } from '../../api/client';
import { usePortal } from '../../context/PortalContext';
import { useProctoringStreams } from '../../context/ProctoringStreamContext';
import { useBatteryStatus } from '../../hooks/useBatteryStatus';
import {
  AUDIO_MONITOR_CONFIG,
  classifyMicrophoneError,
  requestRealMicrophoneStream,
  startAudioLevelMonitor
} from '../../utils/audioMonitor';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import SubmissionSummaryCard from '../../components/SubmissionSummaryCard';

export default function ExamReadinessPage() {
  const { examId } = useParams();
  const navigate = useNavigate();
  const { activeStudent, selectedStudentId } = usePortal();
  const {
    cameraStreamRef,
    micStreamRef,
    screenStreamRef,
    micNoiseBaselineRef,
    cameraActive,
    micActive,
    screenActive,
    screenShareSessionToken,
    updateScreenShareSession,
    setCameraStream,
    setMicStream,
    setScreenStream,
    setScreenActive,
    stopAllStreams
  } = useProctoringStreams();

  const [exam, setExam] = useState(null);
  const [submittedSummary, setSubmittedSummary] = useState(null);
  const [preExamStatus, setPreExamStatus] = useState(null);
  const [sebStatus, setSebStatus] = useState(null);
  const [aiReadiness, setAiReadiness] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [starting, setStarting] = useState(false);
  const [showInstructions, setShowInstructions] = useState(false);
  const aiHealthFailuresRef = useRef(0);
  const battery = useBatteryStatus();

  // Email OTP state
  const [otpInput, setOtpInput] = useState('');
  const [otpSending, setOtpSending] = useState(false);
  const [otpVerifying, setOtpVerifying] = useState(false);
  const [otpSent, setOtpSent] = useState(false);
  const [otpMessage, setOtpMessage] = useState('');
  const [otpError, setOtpError] = useState('');
  const [resendCooldown, setResendCooldown] = useState(0);

  const [cameraError, setCameraError] = useState('');
  const [savingCamera, setSavingCamera] = useState(false);
  const [micError, setMicError] = useState('');
  const [savingMic, setSavingMic] = useState(false);
  const [micLevel, setMicLevel] = useState(0);
  const [micPeakLevel, setMicPeakLevel] = useState(0);
  const [micRms, setMicRms] = useState(0);
  const [micPermissionStatus, setMicPermissionStatus] = useState('NOT_REQUESTED'); // NOT_REQUESTED | GRANTED | DENIED | UNSUPPORTED
  const [micDeviceStatus, setMicDeviceStatus] = useState('NOT_CHECKED'); // NOT_CHECKED | CONNECTED | NOT_CONNECTED | BUSY | DISCONNECTED | UNAVAILABLE
  const [micDeviceLabel, setMicDeviceLabel] = useState('');
  const [micNoiseStatus, setMicNoiseStatus] = useState('MICROPHONE_UNAVAILABLE'); // QUIET | MODERATE | LOUD | MICROPHONE_UNAVAILABLE
  const [micCalibrating, setMicCalibrating] = useState(false);
  const [micSustainedWarning, setMicSustainedWarning] = useState(false);
  const [micBaselineRms, setMicBaselineRms] = useState(null);
  const [micVerifiedThisSession, setMicVerifiedThisSession] = useState(false);
  const [screenError, setScreenError] = useState('');

  const cameraVideoRef = useRef(null);
  const screenVideoRef = useRef(null);
  const micMonitorStopRef = useRef(null);
  const baselineSamplesRef = useRef([]);
  const baselineStartedAtRef = useRef(null);
  const baselineFinalizedRef = useRef(false);
  const serverOffsetMsRef = useRef(0);
  const [secondsUntilStart, setSecondsUntilStart] = useState(0);
  const autoRefreshedOnStartRef = useRef(false);

  const formatCountdown = (totalSec) => {
    const s = Math.max(0, Math.floor(totalSec));
    const hrs = Math.floor(s / 3600);
    const mins = Math.floor((s % 3600) / 60);
    const secs = s % 60;
    return [hrs, mins, secs].map((n) => String(n).padStart(2, '0')).join(':');
  };

  const loadReadinessData = async (silent = false) => {
    if (!selectedStudentId) return;
    if (!silent) setLoading(true);
    try {
      const [examRes, preRes, sebRes, healthRes] = await Promise.all([
        api.get(`/examinations/${examId}`),
        api.get('/proctoring/pre-exam/status', {
          params: { examinationId: examId, studentId: selectedStudentId }
        }),
        api.get(`/seb/status/${examId}`).catch(() => null),
        api.get('/health').catch(() => null)
      ]);
      const ex = examRes.data?.data;
      const pre = preRes.data?.data || null;
      setExam(ex);
      setPreExamStatus(pre);
      setSebStatus(sebRes?.data?.data || null);
      if (ex?.attemptStatus === 'SUBMITTED' || ex?.attemptStatus === 'AUTO_SUBMITTED') {
        api.get(`/students/${selectedStudentId}/history`)
          .then((hRes) => {
            const match = (hRes.data?.data || []).find(
              (h) => String(h.examinationId) === String(examId)
            );
            if (match) setSubmittedSummary(match);
          })
          .catch(() => {});
      }
      const hData = healthRes?.data?.data || null;
      const lp = hData?.aiHealth?.liveProctoring || null;
      if (hData?.aiServiceUp && lp) {
        aiHealthFailuresRef.current = 0;
        setAiReadiness({
          status: lp.status || (lp.initialized ? 'READY' : 'INITIALIZING'),
          modules: lp.moduleReadiness || {
            faceDetection: lp.faceLandmarkerReady ? 'READY' : 'UNAVAILABLE',
            objectDetection: lp.objectDetectorReady ? 'READY' : 'UNAVAILABLE',
            headPose: lp.faceLandmarkerReady ? 'READY' : 'UNAVAILABLE',
            eyeGaze: lp.faceLandmarkerReady ? 'READY' : 'UNAVAILABLE'
          },
          errors: lp.detectorErrors || {},
          lastError: lp.lastError || ''
        });
      } else {
        aiHealthFailuresRef.current += 1;
        setAiReadiness((prev) => {
          // Keep previously READY/INITIALIZING state on a single transient health timeout
          if (aiHealthFailuresRef.current < 2 && prev && prev.status === 'READY') {
            return prev;
          }
          return {
            status: aiHealthFailuresRef.current < 2 ? 'INITIALIZING' : 'UNAVAILABLE',
            modules: {
              faceDetection: aiHealthFailuresRef.current < 2 ? 'INITIALIZING' : 'UNAVAILABLE',
              objectDetection: aiHealthFailuresRef.current < 2 ? 'INITIALIZING' : 'UNAVAILABLE',
              headPose: aiHealthFailuresRef.current < 2 ? 'INITIALIZING' : 'UNAVAILABLE',
              eyeGaze: aiHealthFailuresRef.current < 2 ? 'INITIALIZING' : 'UNAVAILABLE'
            },
            errors: {},
            lastError: hData?.aiHealth?.error || 'AI proctoring service is unreachable.'
          };
        });
      }

      if (pre?.serverTime) {
        const srvMs = Date.parse(pre.serverTime);
        if (Number.isFinite(srvMs)) {
          serverOffsetMsRef.current = srvMs - Date.now();
        }
      }
      if (typeof pre?.secondsUntilStart === 'number') {
        setSecondsUntilStart(Math.max(0, Math.floor(pre.secondsUntilStart)));
        if (pre.secondsUntilStart <= 0) autoRefreshedOnStartRef.current = false;
      } else if (ex?.startTime) {
        const startMs = Date.parse(ex.startTime);
        const nowSrv = Date.now() + serverOffsetMsRef.current;
        setSecondsUntilStart(Number.isFinite(startMs) ? Math.max(0, Math.floor((startMs - nowSrv) / 1000)) : 0);
      }
    } catch (err) {
      if (!silent) setError(err.message);
    } finally {
      if (!silent) setLoading(false);
    }
  };

  useEffect(() => {
    loadReadinessData(false);
    return () => {
      if (micMonitorStopRef.current) {
        micMonitorStopRef.current();
        micMonitorStopRef.current = null;
      }
    };
  }, [examId, selectedStudentId]);

  // Automatically retry AI readiness check every 6s until all detectors report READY
  useEffect(() => {
    if (!exam || aiReadiness?.status === 'READY') return;
    const t = setInterval(() => loadReadinessData(true), 6000);
    return () => clearInterval(t);
  }, [exam?.id, aiReadiness?.status]);

  // Server-synced countdown tick for scheduled upcoming examinations
  useEffect(() => {
    if (!exam) return;
    const isUpcoming =
      exam.status === 'SCHEDULED' ||
      exam.status === 'PUBLISHED' ||
      (preExamStatus?.examStatus === 'SCHEDULED' || preExamStatus?.examStatus === 'PUBLISHED') ||
      secondsUntilStart > 0;
    if (!isUpcoming) return;

    const timer = setInterval(() => {
      const startIso = preExamStatus?.examStartTime || exam.startTime;
      const startMs = startIso ? Date.parse(startIso) : NaN;
      const nowSrv = Date.now() + serverOffsetMsRef.current;
      const left = Number.isFinite(startMs) ? Math.max(0, Math.ceil((startMs - nowSrv) / 1000)) : 0;
      setSecondsUntilStart(left);
      if (left <= 0 && !autoRefreshedOnStartRef.current) {
        autoRefreshedOnStartRef.current = true;
        // Silently sync status from backend so Start Examination enables automatically without dropping media streams
        loadReadinessData(true);
      }
    }, 1000);

    // Also poll silently every 15s while waiting so backend status/deadline changes reflect automatically
    const poll = setInterval(() => loadReadinessData(true), 15000);
    return () => {
      clearInterval(timer);
      clearInterval(poll);
    };
  }, [exam?.id, exam?.status, exam?.startTime, preExamStatus?.examStatus, preExamStatus?.examStartTime]);

  useEffect(() => {
    if (resendCooldown <= 0) return;
    const t = setInterval(() => {
      setResendCooldown((prev) => (prev <= 1 ? 0 : prev - 1));
    }, 1000);
    return () => clearInterval(t);
  }, [resendCooldown]);

  useEffect(() => {
    if (cameraVideoRef.current && cameraStreamRef.current) {
      cameraVideoRef.current.srcObject = cameraStreamRef.current;
    }
    if (screenVideoRef.current && screenStreamRef.current) {
      screenVideoRef.current.srcObject = screenStreamRef.current;
    }
  }, [cameraActive, screenActive]);

  // Keep pre-exam screen-share session alive while waiting so backend timeout never fires a phantom 1/5 warning on entry
  useEffect(() => {
    if (!screenActive || !screenShareSessionToken) return;
    const ping = () => {
      const track = screenStreamRef.current?.getVideoTracks?.()?.[0];
      const alive = Boolean(track && track.readyState === 'live');
      if (!alive) return;
      api.post(`/proctoring/screen-share/${screenShareSessionToken}/heartbeat`, { trackAlive: true }).catch(() => {});
    };
    ping();
    const t = setInterval(ping, 15000);
    return () => clearInterval(t);
  }, [screenActive, screenShareSessionToken]);

  const handleSendOtp = async () => {
    if (otpSending || resendCooldown > 0) return;
    setOtpSending(true);
    setOtpError('');
    setOtpMessage('');
    try {
      const res = await api.post('/proctoring/pre-exam/otp/send', null, {
        params: { examinationId: examId }
      });
      const data = res.data?.data;
      setOtpSent(true);
      setResendCooldown(data?.cooldownSeconds ?? 60);
      setOtpMessage(
        data?.message || `An OTP has been sent to ${data?.maskedEmail || preExamStatus?.maskedEmail || 'your registered email'}.`
      );
    } catch (err) {
      setOtpError(err.message || 'Unable to send verification OTP.');
    } finally {
      setOtpSending(false);
    }
  };

  const handleVerifyOtp = async (e) => {
    e.preventDefault();
    if (otpVerifying) return;
    const clean = otpInput.trim();
    if (!/^\d{6}$/.test(clean)) {
      setOtpError('Enter the 6-digit numeric OTP sent to your registered email.');
      return;
    }
    setOtpVerifying(true);
    setOtpError('');
    setOtpMessage('');
    try {
      const res = await api.post('/proctoring/pre-exam/otp/verify', null, {
        params: { examinationId: examId, otp: clean }
      });
      setPreExamStatus(res.data?.data || preExamStatus);
      setOtpInput('');
      setOtpMessage('Email OTP verified successfully. Step 2 (Camera Test) is now unlocked.');
    } catch (err) {
      setOtpError(err.message || 'OTP verification failed.');
    } finally {
      setOtpVerifying(false);
    }
  };

  const verifyCamera = async () => {
    setCameraError('');
    setSavingCamera(true);
    try {
      if (!navigator.mediaDevices?.getUserMedia) {
        throw new Error('Browser MediaDevices API is unavailable. Use HTTPS or localhost.');
      }
      const stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'user' } });
      setCameraStream(stream);
      if (cameraVideoRef.current) {
        cameraVideoRef.current.srcObject = stream;
      }
      const statusRes = await api.post('/proctoring/pre-exam/camera-check', null, {
        params: { examinationId: examId, passed: true }
      });
      setPreExamStatus(statusRes.data?.data || preExamStatus);
    } catch (err) {
      setCameraStream(null);
      setCameraError(err.message || 'Camera permission was denied or no camera device was found.');
    } finally {
      setSavingCamera(false);
    }
  };

  const stopLocalMicMonitor = () => {
    if (micMonitorStopRef.current) {
      micMonitorStopRef.current();
      micMonitorStopRef.current = null;
    }
  };

  const verifyMicrophone = async () => {
    setMicError('');
    setSavingMic(true);
    setMicSustainedWarning(false);
    setMicVerifiedThisSession(false);
    stopLocalMicMonitor();
    baselineSamplesRef.current = [];
    baselineStartedAtRef.current = null;
    baselineFinalizedRef.current = false;

    try {
      const { stream, deviceLabel } = await requestRealMicrophoneStream();
      setMicStream(stream);
      setMicPermissionStatus('GRANTED');
      setMicDeviceStatus('CONNECTED');
      setMicDeviceLabel(deviceLabel);
      setMicCalibrating(true);
      setMicNoiseStatus('QUIET');

      baselineStartedAtRef.current = Date.now();
      let backendCheckSent = false;

      micMonitorStopRef.current = startAudioLevelMonitor({
        stream,
        baselineRms: 0,
        onSample: (sample) => {
          setMicLevel(sample.meterPercent);
          setMicPeakLevel(sample.peakPercent);
          setMicRms(sample.rms);
          setMicNoiseStatus(sample.noiseLevel);

          if (!baselineFinalizedRef.current && baselineStartedAtRef.current) {
            baselineSamplesRef.current.push(sample.rms);
            if (Date.now() - baselineStartedAtRef.current >= AUDIO_MONITOR_CONFIG.baselineSampleMs) {
              baselineFinalizedRef.current = true;
              const vals = baselineSamplesRef.current;
              const avgBase = vals.length > 0
                ? vals.reduce((a, b) => a + b, 0) / vals.length
                : 0;
              const clampedBase = Number(Math.min(0.10, avgBase).toFixed(4));
              micNoiseBaselineRef.current = clampedBase;
              setMicBaselineRms(clampedBase);
              setMicCalibrating(false);
            }
          }

          if (!backendCheckSent) {
            backendCheckSent = true;
            setMicVerifiedThisSession(true);
            api.post('/proctoring/pre-exam/mic-check', null, {
              params: { examinationId: examId, passed: true }
            }).then((statusRes) => {
              setPreExamStatus(statusRes.data?.data || preExamStatus);
            }).catch((err) => {
              setMicError(err.message || 'Unable to save microphone verification status.');
            });
          }
        },
        onSustainedLoud: () => {
          setMicSustainedWarning(true);
          setMicNoiseStatus('LOUD');
        },
        onNoiseCleared: () => {
          setMicSustainedWarning(false);
        },
        onTrackEnded: () => {
          stopLocalMicMonitor();
          setMicStream(null);
          setMicDeviceStatus('DISCONNECTED');
          setMicNoiseStatus('MICROPHONE_UNAVAILABLE');
          setMicLevel(0);
          setMicPeakLevel(0);
          setMicRms(0);
          setMicCalibrating(false);
          setMicVerifiedThisSession(false);
          setMicError('Microphone disconnected during testing. Reconnect your microphone and test again.');
        }
      });

      // Wait briefly so we confirm real analyser sampling & baseline finish before clearing spinner
      await new Promise((resolve) => setTimeout(resolve, AUDIO_MONITOR_CONFIG.baselineSampleMs + 150));
    } catch (err) {
      stopLocalMicMonitor();
      setMicStream(null);
      const classified = classifyMicrophoneError(err);
      setMicPermissionStatus(classified.permissionStatus);
      setMicDeviceStatus(classified.deviceStatus);
      setMicNoiseStatus('MICROPHONE_UNAVAILABLE');
      setMicLevel(0);
      setMicPeakLevel(0);
      setMicRms(0);
      setMicCalibrating(false);
      setMicVerifiedThisSession(false);
      setMicError(classified.message);
      api.post('/proctoring/pre-exam/mic-check', null, {
        params: { examinationId: examId, passed: false }
      }).catch(() => {});
    } finally {
      setSavingMic(false);
    }
  };

  const verifyScreenShare = async () => {
    setScreenError('');
    try {
      if (!navigator.mediaDevices?.getDisplayMedia) {
        throw new Error(
          'Screen Capture API (getDisplayMedia) is not supported on this browser. Use a supported desktop browser (Chrome, Edge, Firefox) for mandatory entire-screen sharing.'
        );
      }
      const stream = await navigator.mediaDevices.getDisplayMedia({
        video: { displaySurface: 'monitor' },
        audio: false
      });
      const track = stream.getVideoTracks()[0];
      const settings = track?.getSettings?.() || {};
      const ssRes = await api.post('/proctoring/screen-share/start', {
        examinationId: Number(examId),
        displaySurface: settings.displaySurface || 'monitor'
      });
      const ssData = ssRes.data?.data;
      if (ssData?.sessionToken) {
        updateScreenShareSession(ssData.sessionToken, ssData.status || 'ACTIVE');
      }
      if (track) {
        track.onended = () => {
          setScreenActive(false);
          updateScreenShareSession(ssData?.sessionToken, 'INTERRUPTED');
          if (ssData?.sessionToken) {
            api.post(`/proctoring/screen-share/${ssData.sessionToken}/interrupt`, {
              reason: 'Screen sharing stopped before examination started.',
              eventSource: 'READINESS_TRACK_ENDED'
            }).catch(() => {});
          }
          setScreenError('Screen sharing was stopped. Re-share your entire screen before entering.');
        };
      }
      setScreenStream(stream);
      if (screenVideoRef.current) {
        screenVideoRef.current.srcObject = stream;
      }
      await loadReadinessData(true);
    } catch (err) {
      setScreenStream(null);
      setScreenError(err.message || 'Screen-sharing permission was cancelled or denied.');
    }
  };

  const handleStartExamination = async () => {
    setStarting(true);
    setError('');
    try {
      const res = await api.post('/exam-attempts/start', {
        examinationId: Number(examId),
        studentId: selectedStudentId,
        idVerified: Boolean(preExamStatus?.otpVerified),
        cameraActive,
        microphoneActive: micActive,
        screenShareActive: screenActive,
        screenShareSessionToken,
        instructionsAgreed: true,
        clientBrowserInfo: navigator.userAgent.slice(0, 240),
        batteryPercent: battery.supported ? battery.level : null,
        batteryCharging: battery.supported ? battery.charging : null,
        batteryApiAvailable: battery.supported
      });
      const session = res.data?.data;
      navigate(`/student/exam/${session.attemptId}`);
    } catch (err) {
      setError(err.message);
    } finally {
      setStarting(false);
    }
  };

  if (loading) {
    return <div className="enterprise-card p-6 text-sm text-ink-muted">Loading mandatory pre-exam verification...</div>;
  }
  if (!exam || !activeStudent) {
    return <div className="enterprise-card p-5 text-danger text-sm">{error || 'Examination or student record unavailable.'}</div>;
  }

  // Never show readiness/media verification for already-submitted or expired exams
  if (exam.attemptStatus === 'SUBMITTED' || exam.attemptStatus === 'AUTO_SUBMITTED' || exam.attemptStatus === 'EXPIRED') {
    stopAllStreams();
    const isAuto = exam.attemptStatus === 'AUTO_SUBMITTED';
    return (
      <div className="enterprise-card p-8 max-w-lg mx-auto space-y-4">
        <div className="text-center space-y-1.5">
          <CheckCircle2 className="w-10 h-10 text-success mx-auto" />
          <h2 className="text-lg font-semibold text-ink">
            {exam.attemptStatus === 'EXPIRED'
              ? 'Examination Expired'
              : isAuto
              ? 'Examination automatically submitted'
              : 'Exam Submitted Successfully'}
          </h2>
        </div>
        {exam.attemptStatus !== 'EXPIRED' && (
          <SubmissionSummaryCard
            status={submittedSummary?.status || exam.attemptStatus}
            submissionReason={submittedSummary?.submissionReason || exam.submissionReason}
            submissionSummaryMessage={submittedSummary?.submissionSummaryMessage}
            violationCount={submittedSummary?.violationCount ?? 0}
            maxWarnings={submittedSummary?.maxWarnings || 5}
            submittedAt={submittedSummary?.submittedAt || exam.submittedAt}
            violationBreakdown={submittedSummary?.violationBreakdown}
            violationTimeline={submittedSummary?.violationTimeline}
            hideTechnicalDetails={true}
          />
        )}
        <p className="text-xs text-ink-muted text-center">
          All proctoring and media monitoring for this examination have stopped.
        </p>
        <div className="flex justify-center gap-3">
          <button type="button" onClick={() => navigate('/student/results')} className="btn-primary text-xs">
            View Results
          </button>
          <button type="button" onClick={() => navigate('/student/exams')} className="btn-secondary text-xs">
            Back to Examinations
          </button>
        </div>
      </div>
    );
  }

  const infoOk = Boolean(activeStudent?.active);
  const otpOk = !exam.requireIdVerification || Boolean(preExamStatus?.otpVerified);
  const camVerifiedPersisted = !exam.requireCamera || Boolean(preExamStatus?.cameraVerified);
  const camOk = !exam.requireCamera || (cameraActive && camVerifiedPersisted);
  const micVerifiedPersisted = !exam.requireMicrophone || Boolean(preExamStatus?.micVerified);
  const micOk = !exam.requireMicrophone || (micActive && (micVerifiedPersisted || micVerifiedThisSession));
  const screenVerifiedPersisted = !exam.requireScreenShare || Boolean(preExamStatus?.screenShareVerified);
  const screenOk = !exam.requireScreenShare || screenActive;
  const persistedAllVerified = otpOk && camVerifiedPersisted && micVerifiedPersisted && screenVerifiedPersisted;

  // Strict sequential unlocking (allowed BEFORE scheduled start time!)
  const camUnlocked = infoOk && otpOk;
  const micUnlocked = camUnlocked && camOk;
  const screenUnlocked = micUnlocked && micOk;
  const allReady = screenUnlocked && screenOk;

  const effectiveStatus = preExamStatus?.examStatus || exam.status;
  const waitingForStart =
    secondsUntilStart > 0 || effectiveStatus === 'SCHEDULED' || effectiveStatus === 'PUBLISHED';
  const examClosed =
    effectiveStatus === 'COMPLETED' || effectiveStatus === 'CLOSED' || effectiveStatus === 'EXPIRED';
  const aiModules = aiReadiness?.modules || {
    faceDetection: 'INITIALIZING',
    objectDetection: 'INITIALIZING',
    headPose: 'INITIALIZING',
    eyeGaze: 'INITIALIZING'
  };
  const aiDetectorsReady =
    aiReadiness?.status === 'READY' &&
    aiModules.faceDetection === 'READY' &&
    aiModules.objectDetection === 'READY' &&
    aiModules.headPose === 'READY' &&
    aiModules.eyeGaze === 'READY';
  const canEnterExamNow =
    allReady && aiDetectorsReady && !waitingForStart && !examClosed && effectiveStatus === 'ACTIVE';

  // Step 2 & Step 3: Mandatory Examination Instructions + explicit "OK, I Agree" before starting timer/attempt
  if (showInstructions && canEnterExamNow) {
    return (
      <div className="max-w-3xl mx-auto space-y-5">
        <PageHeader
          eyebrow={`${exam.examCode} • Examination Instructions`}
          title={exam.title}
          description="Read all examination rules carefully before agreeing and starting your timed attempt."
        />

        {error && (
          <div className="enterprise-card p-3 border-danger bg-red-500/10 text-xs text-danger">
            {error}
          </div>
        )}

        <div className="enterprise-card p-5 sm:p-6 space-y-5 text-sm">
          <div className="grid grid-cols-1 sm:grid-cols-3 gap-3 text-xs">
            <div className="p-3 rounded-lg bg-surface-alt border border-border">
              <span className="text-ink-muted block">Duration</span>
              <strong className="text-ink text-sm">{exam.durationMinutes} minutes</strong>
            </div>
            <div className="p-3 rounded-lg bg-surface-alt border border-border">
              <span className="text-ink-muted block">Total Marks</span>
              <strong className="text-ink text-sm">{exam.totalMarks} marks</strong>
            </div>
            <div className="p-3 rounded-lg bg-surface-alt border border-border">
              <span className="text-ink-muted block">Deadline</span>
              <strong className="text-ink">{new Date(exam.endTime).toLocaleString()}</strong>
            </div>
          </div>

          <div className="space-y-2">
            <h3 className="text-sm font-semibold text-ink">Mandatory Examination &amp; Proctoring Rules</h3>
            <ul className="list-disc list-inside space-y-1.5 text-xs sm:text-sm text-ink-muted leading-relaxed">
              <li>Your timer starts only when you click <strong>OK, I Agree</strong> below.</li>
              <li>The examination will automatically submit when your duration ends or at the scheduled deadline ({new Date(exam.endTime).toLocaleString()}).</li>
              {exam.requireCamera !== false && <li>Keep your webcam enabled and stay clearly visible throughout the examination.</li>}
              {exam.requireMicrophone !== false && <li>Keep your microphone active in a quiet environment during the examination.</li>}
              {exam.requireScreenShare !== false && <li>Keep entire-screen sharing active until you submit the examination.</li>}
              <li>Do not switch browser tabs, minimize, or leave the examination window. Violations are recorded automatically.</li>
              <li>Copying, pasting, cutting, and context menus are restricted during the examination.</li>
              <li>Reaching the maximum warning limit (<strong>5 warnings</strong>) will automatically submit your examination.</li>
            </ul>
          </div>

          {exam.instructions && exam.instructions.trim() && (
            <div className="p-4 rounded-xl bg-surface-alt border border-border space-y-1.5">
              <h4 className="text-xs font-semibold uppercase tracking-wider text-ink-muted">
                Additional Instructions
              </h4>
              <p className="text-xs sm:text-sm text-ink whitespace-pre-line leading-relaxed">
                {exam.instructions}
              </p>
            </div>
          )}

          <div className="rounded-lg border border-emerald-300 bg-emerald-50/70 dark:bg-emerald-950/30 p-3 text-xs text-emerald-800 dark:text-emerald-200 flex items-center gap-2">
            <CheckCircle2 className="w-4 h-4 shrink-0" />
            <span>All four readiness verification checks are complete. Your timer has not started yet.</span>
          </div>

          <div className="flex flex-wrap items-center justify-between gap-3 pt-2 border-t border-border">
            <button
              type="button"
              disabled={starting}
              onClick={() => {
                setShowInstructions(false);
                setError('');
              }}
              className="btn-secondary text-xs sm:text-sm"
            >
              Back to Verification
            </button>
            <button
              type="button"
              disabled={starting}
              onClick={handleStartExamination}
              className="btn-primary text-xs sm:text-sm px-6 py-2.5"
            >
              <ShieldCheck className="w-4 h-4" />
              {starting ? 'Starting Examination...' : 'OK, I Agree'}
            </button>
          </div>
        </div>
      </div>
    );
  }

  const steps = [
    { num: 1, title: 'Email OTP', done: otpOk, unlocked: true },
    { num: 2, title: 'Camera Test', done: camOk, unlocked: camUnlocked },
    { num: 3, title: 'Microphone Test', done: micOk, unlocked: micUnlocked },
    { num: 4, title: 'Screen Sharing', done: screenOk, unlocked: screenUnlocked },
    { num: 5, title: 'Start Exam', done: allReady, unlocked: allReady }
  ];

  const maskedEmail = preExamStatus?.maskedEmail || 'your registered email';

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Enforced Pre-Exam Sequence"
        title={exam.title}
        description={`Exam Code: ${exam.examCode}${exam.subject ? ` • Subject: ${exam.subject}` : ''} • Duration: ${exam.durationMinutes} minutes • Total Marks: ${exam.totalMarks}${exam.description ? ` — ${exam.description}` : ''}`}
        actions={<StatusBadge status={effectiveStatus} />}
      />

      {/* Early Verification / Scheduled Start Countdown Banner */}
      {waitingForStart && !examClosed && (
        <div
          className={`enterprise-card p-4 border-2 flex flex-wrap items-center justify-between gap-4 ${
            persistedAllVerified
              ? 'border-emerald-400 bg-emerald-50/70 dark:bg-emerald-950/30'
              : 'border-primary/40 bg-primary/5'
          }`}
        >
          <div className="space-y-1">
            <p className={`text-sm font-bold ${persistedAllVerified ? 'text-emerald-800 dark:text-emerald-200' : 'text-ink'}`}>
              {persistedAllVerified
                ? 'VERIFICATION COMPLETED – Your examination will begin at the scheduled time.'
                : 'Early Verification Open – Complete all checks before the scheduled start time.'}
            </p>
            <p className="text-xs text-ink-muted">
              Scheduled start: <strong>{new Date(preExamStatus?.examStartTime || exam.startTime).toLocaleString()}</strong>
              {allReady
                ? ' • Keep this tab open. Entry unlocks automatically with no need to re-verify.'
                : persistedAllVerified
                ? ' • Your verification status is saved. Reconnect live camera/mic/screen stream when ready to enter.'
                : ' • Exam questions and timer stay locked until the scheduled start time.'}
            </p>
          </div>
          <div className="px-4 py-2 rounded-lg bg-slate-900 text-white font-mono text-sm font-bold tabular-nums shrink-0">
            Exam starts in: {formatCountdown(secondsUntilStart)}
          </div>
        </div>
      )}

      {/* Sequential Progress Bar */}
      <div className="enterprise-card p-4">
        <div className="grid grid-cols-2 sm:grid-cols-5 gap-3">
          {steps.map((st) => (
            <div
              key={st.num}
              className={`rounded-lg border px-3 py-2.5 text-xs flex items-center gap-2 transition ${
                st.done
                  ? 'border-emerald-400 bg-emerald-50/70 dark:bg-emerald-950/30 text-emerald-800 dark:text-emerald-200'
                  : st.unlocked
                  ? 'border-accent bg-surface-alt text-ink'
                  : 'border-border bg-surface text-ink-muted opacity-65'
              }`}
            >
              {st.done ? (
                <CheckCircle2 className="w-4 h-4 text-success shrink-0" />
              ) : st.unlocked ? (
                <span className="w-5 h-5 rounded-full bg-accent text-white text-[10px] font-bold flex items-center justify-center shrink-0">
                  {st.num}
                </span>
              ) : (
                <Lock className="w-3.5 h-3.5 shrink-0" />
              )}
              <span className="font-semibold truncate">{st.title}</span>
            </div>
          ))}
        </div>
        <p className="text-[11px] text-ink-muted mt-2.5">
          The examination timer does <strong>not</strong> start during verification. Complete each step in order to unlock the exam.
        </p>
      </div>

      <div className="enterprise-card p-4 flex items-center justify-between gap-4 text-xs text-ink-muted">
        <div className="flex items-start gap-2.5">
          <Info className="w-4 h-4 text-accent shrink-0 mt-0.5" />
          <div>
            <p className="font-semibold text-ink">Registered Candidate Identity &amp; Proctoring Notice</p>
            <p className="mt-0.5 leading-relaxed">
              Candidate: <strong>{activeStudent.fullName}</strong> (<span className="font-mono">{activeStudent.studentCode}</span>) &bull; {activeStudent.department}.
              With your explicit permission, your webcam, microphone, and screen stream are continuously monitored throughout the exam.
            </p>
          </div>
        </div>
      </div>

      {error && (
        <div className="enterprise-card p-3.5 border-danger text-danger text-xs flex items-center gap-2">
          <AlertCircle className="w-4 h-4 shrink-0" />
          <span>{error}</span>
        </div>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-3 gap-6">
        <div className="lg:col-span-2 space-y-5">
          {/* Step 1: Email OTP Verification */}
          <div className="enterprise-card p-5 space-y-4">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <Mail className="w-4 h-4 text-ink-muted" />
                <h3 className="text-sm font-semibold text-ink">1. Email OTP Identity Verification</h3>
              </div>
              <div className="flex items-center gap-2">
                <StatusBadge status={otpOk ? 'VERIFIED' : 'PENDING'} label={otpOk ? 'VERIFIED' : 'REQUIRED'} />
                <button type="button" onClick={loadReadinessData} className="btn-secondary py-1 px-2.5 text-xs min-h-[30px]">
                  <RefreshCw className="w-3.5 h-3.5" /> Refresh
                </button>
              </div>
            </div>

            {otpOk ? (
              <div className="p-3 rounded-lg border border-emerald-300 bg-emerald-50/70 dark:bg-emerald-950/30 text-xs text-emerald-800 dark:text-emerald-200 flex items-center gap-2">
                <CheckCircle2 className="w-4 h-4 shrink-0" />
                <span>
                  Identity verified via one-time passcode sent to <strong>{maskedEmail}</strong>.
                  {preExamStatus?.otpVerifiedAt ? ` (${new Date(preExamStatus.otpVerifiedAt).toLocaleTimeString()})` : ''}
                </span>
              </div>
            ) : (
              <div className="space-y-3 text-xs">
                <p className="text-ink-muted leading-relaxed">
                  A 6-digit one-time verification code will be sent exclusively to your registered institutional email address:{' '}
                  <strong className="font-mono text-ink">{maskedEmail}</strong>. The code expires in <strong>5 minutes</strong>.
                </p>

                {preExamStatus && preExamStatus.smtpConfigured === false && (
                  <div className="p-3 rounded-lg border border-amber-400 bg-amber-50/70 dark:bg-amber-950/30 text-amber-900 dark:text-amber-200">
                    SMTP email credentials (<code>SMTP_USERNAME</code> / <code>SMTP_PASSWORD</code>) are not configured on the backend server yet.
                    Ask your administrator to configure SMTP before sending examination OTP emails.
                  </div>
                )}

                {otpError && <p className="text-danger font-medium">{otpError}</p>}
                {otpMessage && <p className="text-accent font-medium">{otpMessage}</p>}

                <div className="flex flex-wrap items-center gap-2.5">
                  <button
                    type="button"
                    disabled={otpSending || resendCooldown > 0}
                    onClick={handleSendOtp}
                    className="btn-secondary text-xs"
                  >
                    <Mail className="w-3.5 h-3.5" />
                    {otpSending
                      ? 'Sending OTP...'
                      : resendCooldown > 0
                      ? `Resend OTP (${resendCooldown}s)`
                      : otpSent
                      ? 'Resend OTP'
                      : 'Send Verification OTP'}
                  </button>
                </div>

                <form onSubmit={handleVerifyOtp} className="flex flex-col sm:flex-row gap-2.5 pt-1">
                  <div className="relative flex-1 max-w-xs">
                    <KeyRound className="w-4 h-4 text-ink-muted absolute left-3 top-1/2 -translate-y-1/2" />
                    <input
                      type="text"
                      inputMode="numeric"
                      pattern="\d{6}"
                      maxLength={6}
                      value={otpInput}
                      onChange={(e) => setOtpInput(e.target.value.replace(/\D/g, '').slice(0, 6))}
                      placeholder="Enter 6-digit OTP"
                      className="enterprise-input pl-9 font-mono tracking-widest text-sm"
                    />
                  </div>
                  <button
                    type="submit"
                    disabled={otpVerifying || otpInput.length !== 6}
                    className="btn-primary text-xs"
                  >
                    <ShieldCheck className="w-3.5 h-3.5" />
                    {otpVerifying ? 'Verifying...' : 'Verify OTP'}
                  </button>
                </form>
              </div>
            )}
          </div>

          {/* Step 2: Camera Test */}
          <div className={`enterprise-card p-5 space-y-3 ${!camUnlocked ? 'opacity-60 pointer-events-none' : ''}`}>
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                {camUnlocked ? <Camera className="w-4 h-4 text-ink-muted" /> : <Lock className="w-4 h-4 text-ink-muted" />}
                <h3 className="text-sm font-semibold text-ink">2. Mandatory Camera Test</h3>
              </div>
              <StatusBadge status={camOk ? 'ACTIVE' : 'PENDING'} label={camOk ? 'PASSED' : camUnlocked ? 'REQUIRED' : 'LOCKED'} />
            </div>
            {!camUnlocked && <p className="text-xs text-ink-muted">Complete Step 1 (Email OTP Verification) to unlock the camera test.</p>}
            {cameraError && <p className="text-xs text-danger">{cameraError}</p>}
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-4 items-center">
              <div className="bg-slate-950 rounded overflow-hidden aspect-video flex items-center justify-center border border-border">
                <video
                  ref={cameraVideoRef}
                  autoPlay
                  playsInline
                  muted
                  className={`w-full h-full object-cover ${cameraActive ? 'block' : 'hidden'}`}
                />
                {!cameraActive && <span className="text-xs text-slate-400">Camera preview inactive</span>}
              </div>
              <div className="space-y-2.5 text-xs text-ink-muted">
                <p>Ensure your face is centered, clearly visible, and well-lit. AI monitoring starts only after the exam officially begins.</p>
                <button type="button" onClick={verifyCamera} disabled={!camUnlocked || savingCamera} className="btn-primary text-xs">
                  <Camera className="w-3.5 h-3.5" />
                  {savingCamera ? 'Checking...' : camOk ? 'Re-verify Camera' : 'Enable & Complete Camera Test'}
                </button>
              </div>
            </div>
          </div>

          {/* Step 3: Microphone Test */}
          <div className={`enterprise-card p-5 space-y-4 ${!micUnlocked ? 'opacity-60 pointer-events-none' : ''}`}>
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                {micUnlocked ? <Mic className="w-4 h-4 text-ink-muted" /> : <Lock className="w-4 h-4 text-ink-muted" />}
                <h3 className="text-sm font-semibold text-ink">3. Microphone Test &amp; Environment Check</h3>
              </div>
              <StatusBadge
                status={micOk ? 'ACTIVE' : micDeviceStatus === 'DISCONNECTED' || micPermissionStatus === 'DENIED' ? 'REJECTED' : 'PENDING'}
                label={micOk ? 'PASSED' : micUnlocked ? 'REQUIRED' : 'LOCKED'}
              />
            </div>
            {!micUnlocked && <p className="text-xs text-ink-muted">Complete Step 2 (Camera Test) to unlock the microphone test.</p>}
            {micError && (
              <div className="p-3 rounded-lg border border-red-300 bg-red-50/80 dark:bg-red-950/40 text-xs text-danger flex items-start gap-2">
                <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
                <span>{micError}</span>
              </div>
            )}

            <div className="grid grid-cols-2 sm:grid-cols-4 gap-2.5 text-xs">
              <div className="p-2.5 rounded-lg bg-surface-alt/70 border border-border">
                <span className="text-[10px] uppercase text-ink-muted block">Microphone</span>
                <strong className={micActive ? 'text-success' : 'text-danger'}>
                  {micActive
                    ? 'Connected'
                    : micDeviceStatus === 'NOT_CONNECTED'
                    ? 'Not Connected'
                    : micDeviceStatus === 'BUSY'
                    ? 'Busy'
                    : micDeviceStatus === 'DISCONNECTED'
                    ? 'Disconnected'
                    : micDeviceStatus === 'UNAVAILABLE'
                    ? 'Unavailable'
                    : 'Not Tested'}
                </strong>
              </div>
              <div className="p-2.5 rounded-lg bg-surface-alt/70 border border-border">
                <span className="text-[10px] uppercase text-ink-muted block">Permission</span>
                <strong className={micPermissionStatus === 'GRANTED' ? 'text-success' : micPermissionStatus === 'DENIED' || micPermissionStatus === 'UNSUPPORTED' ? 'text-danger' : 'text-ink-muted'}>
                  {micPermissionStatus === 'GRANTED'
                    ? 'Granted'
                    : micPermissionStatus === 'DENIED'
                    ? 'Denied'
                    : micPermissionStatus === 'UNSUPPORTED'
                    ? 'Unsupported'
                    : 'Not Requested'}
                </strong>
              </div>
              <div className="p-2.5 rounded-lg bg-surface-alt/70 border border-border">
                <span className="text-[10px] uppercase text-ink-muted block">Audio Input</span>
                <strong className={micActive ? 'text-success' : 'text-ink-muted'}>
                  {micActive ? 'Active' : 'Inactive'}
                </strong>
              </div>
              <div className="p-2.5 rounded-lg bg-surface-alt/70 border border-border">
                <span className="text-[10px] uppercase text-ink-muted block">Ambient Noise</span>
                <strong className={
                  !micActive || micNoiseStatus === 'MICROPHONE_UNAVAILABLE'
                    ? 'text-ink-muted'
                    : micNoiseStatus === 'LOUD'
                    ? 'text-danger'
                    : micNoiseStatus === 'MODERATE'
                    ? 'text-warning'
                    : 'text-success'
                }>
                  {!micActive || micNoiseStatus === 'MICROPHONE_UNAVAILABLE'
                    ? 'MICROPHONE UNAVAILABLE'
                    : micCalibrating
                    ? 'MEASURING...'
                    : micNoiseStatus}
                </strong>
              </div>
            </div>

            {micActive && micDeviceLabel && (
              <p className="text-[11px] text-ink-muted">
                Active input device: <strong className="text-ink">{micDeviceLabel}</strong>
                {micBaselineRms !== null ? ` • Baseline RMS: ${micBaselineRms}` : ''}
              </p>
            )}

            <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
              <div className="flex-1 space-y-2">
                <div className="flex items-center justify-between text-[11px] text-ink-muted tabular-nums">
                  <span>Live Audio Input Level (relative)</span>
                  <span>
                    {micActive ? `${micLevel}% (RMS ${micRms.toFixed(3)} • Peak ${micPeakLevel}%)` : 'No active stream'}
                  </span>
                </div>
                <div className="relative w-full h-3 bg-surface-alt rounded-full overflow-hidden border border-border">
                  <div
                    className={`h-full transition-all duration-100 ${
                      !micActive
                        ? 'bg-slate-400'
                        : micNoiseStatus === 'LOUD'
                        ? 'bg-red-600'
                        : micNoiseStatus === 'MODERATE'
                        ? 'bg-amber-500'
                        : 'bg-emerald-600'
                    }`}
                    style={{ width: `${micActive ? micLevel : 0}%` }}
                  />
                  {/* Threshold markers (relative scale: moderate ~14%, loud ~45%) */}
                  <span
                    className="absolute top-0 bottom-0 w-px bg-amber-600/80"
                    style={{ left: `${Math.min(95, Math.round(AUDIO_MONITOR_CONFIG.moderateRmsFloor * 260))}%` }}
                    title="Moderate noise threshold (relative)"
                  />
                  <span
                    className="absolute top-0 bottom-0 w-0.5 bg-red-700/90"
                    style={{ left: `${Math.min(95, Math.round(AUDIO_MONITOR_CONFIG.loudRmsFloor * 260))}%` }}
                    title="Excessive noise threshold (relative)"
                  />
                </div>
                <p className="text-[11px] text-ink-muted">
                  <strong>Environment:</strong>{' '}
                  {!micActive || micNoiseStatus === 'MICROPHONE_UNAVAILABLE' ? (
                    <span className="text-ink-muted">Cannot verify the environment until a working microphone is connected.</span>
                  ) : micCalibrating ? (
                    <span className="text-accent">Sampling ambient noise baseline...</span>
                  ) : micSustainedWarning || micNoiseStatus === 'LOUD' ? (
                    <span className="text-danger font-semibold">Excessive noise detected — please move to a quieter place before starting.</span>
                  ) : micNoiseStatus === 'MODERATE' ? (
                    <span className="text-warning font-medium">Some background noise detected. Reduce noise if possible.</span>
                  ) : (
                    <span className="text-success font-semibold">Suitable for examination (quiet).</span>
                  )}
                </p>
                <p className="text-[10px] text-ink-muted">
                  Speak normally to verify the meter responds. Readings reflect relative browser input levels (not calibrated dB SPL). Raw audio is never recorded.
                </p>
              </div>
              <button type="button" onClick={verifyMicrophone} disabled={!micUnlocked || savingMic} className="btn-primary text-xs shrink-0">
                <Mic className="w-3.5 h-3.5" />
                {savingMic ? 'Testing Microphone...' : micActive ? 'Re-test Microphone' : 'Test Microphone'}
              </button>
            </div>
          </div>

          {/* Step 4: Screen Share */}
          <div className={`enterprise-card p-5 space-y-3 ${!screenUnlocked ? 'opacity-60 pointer-events-none' : ''}`}>
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                {screenUnlocked ? <Monitor className="w-4 h-4 text-ink-muted" /> : <Lock className="w-4 h-4 text-ink-muted" />}
                <h3 className="text-sm font-semibold text-ink">4. Mandatory Continuous Screen Sharing</h3>
              </div>
              <StatusBadge status={screenOk ? 'ACTIVE' : 'PENDING'} label={screenOk ? 'ACTIVE' : screenUnlocked ? 'REQUIRED' : 'LOCKED'} />
            </div>
            {!screenUnlocked && <p className="text-xs text-ink-muted">Complete Step 3 (Microphone Test) to unlock screen sharing.</p>}
            {screenError && <p className="text-xs text-danger">{screenError}</p>}
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-4 items-center">
              <div className="bg-slate-950 rounded overflow-hidden aspect-video flex items-center justify-center border border-border">
                <video
                  ref={screenVideoRef}
                  autoPlay
                  playsInline
                  muted
                  className={`w-full h-full object-contain ${screenActive ? 'block' : 'hidden'}`}
                />
                {!screenActive && <span className="text-xs text-slate-400">Screen preview inactive</span>}
              </div>
              <div className="space-y-2.5 text-xs text-ink-muted">
                <p>Select <strong>Entire Screen</strong> when prompted. Screen sharing must remain active throughout the entire examination.</p>
                <button type="button" onClick={verifyScreenShare} disabled={!screenUnlocked} className="btn-primary text-xs">
                  <Monitor className="w-3.5 h-3.5" />
                  {screenActive ? 'Re-share Entire Screen' : 'Share Entire Screen'}
                </button>
              </div>
            </div>
          </div>
        </div>

        {/* Sticky Readiness Summary */}
        <div>
          <div className="enterprise-card p-5 sticky top-20 space-y-4">
            <h3 className="text-sm font-semibold text-ink border-b border-border pb-3">
              Pre-Exam Verification Checklist
            </h3>
            <ul className="space-y-3 text-xs">
              {[
                { label: '1. Email OTP', ok: otpOk, value: otpOk ? 'VERIFIED' : 'REQUIRED' },
                { label: '2. Camera Test', ok: camOk, value: camOk ? 'PASSED' : camVerifiedPersisted ? 'RECONNECT' : 'REQUIRED' },
                { label: '3. Microphone Test', ok: micOk, value: micOk ? 'PASSED' : micVerifiedPersisted ? 'RECONNECT' : 'REQUIRED' },
                { label: '4. Screen Sharing', ok: screenOk, value: screenActive ? 'ACTIVE' : screenVerifiedPersisted ? 'RECONNECT' : 'REQUIRED' }
              ].map((row) => (
                <li key={row.label} className="flex items-center justify-between">
                  <span className="flex items-center gap-2 text-ink font-medium">
                    {row.ok ? (
                      <CheckCircle2 className="w-4 h-4 text-success shrink-0" />
                    ) : (
                      <AlertCircle className="w-4 h-4 text-warning shrink-0" />
                    )}
                    {row.label}
                  </span>
                  <span className={`font-semibold ${row.ok ? 'text-success' : 'text-warning'}`}>
                    {row.value}
                  </span>
                </li>
              ))}
            </ul>

            <div className="pt-3 border-t border-border space-y-2">
              <div className="flex items-center justify-between text-[11px] font-semibold uppercase tracking-wider text-ink-muted">
                <span>AI Detectors</span>
                <span className={
                  aiDetectorsReady ? 'text-success'
                    : aiReadiness?.status === 'INITIALIZING' || !aiReadiness ? 'text-warning'
                    : 'text-danger'
                }>
                  {aiReadiness?.status || 'INITIALIZING'}
                </span>
              </div>
              <ul className="space-y-1.5 text-[11px]">
                {[
                  { label: 'Face Detection', status: aiModules.faceDetection },
                  { label: 'Object / Phone', status: aiModules.objectDetection },
                  { label: 'Head Pose', status: aiModules.headPose },
                  { label: 'Eye Gaze', status: aiModules.eyeGaze }
                ].map((m) => (
                  <li key={m.label} className="flex items-center justify-between">
                    <span className="text-ink-muted">{m.label}</span>
                    <span className={`font-semibold ${
                      m.status === 'READY' ? 'text-success'
                        : m.status === 'INITIALIZING' ? 'text-warning'
                        : 'text-danger'
                    }`}>
                      {m.status}
                    </span>
                  </li>
                ))}
              </ul>
              {!aiDetectorsReady && aiReadiness && aiReadiness.status !== 'INITIALIZING' && (
                <p className="text-[11px] text-danger leading-snug">
                  {aiReadiness.lastError || Object.values(aiReadiness.errors || {}).filter(Boolean).join(' • ') || 'Required AI detectors are not ready.'}
                </p>
              )}
            </div>

            <div className="pt-3 border-t border-border space-y-2">
              {persistedAllVerified && waitingForStart && !examClosed && (
                <div className="rounded-lg border border-emerald-300 bg-emerald-50/80 dark:bg-emerald-950/30 p-3 text-center space-y-1">
                  <p className="text-xs font-bold text-emerald-800 dark:text-emerald-200">
                    VERIFICATION COMPLETED
                  </p>
                  <p className="text-[11px] text-emerald-700 dark:text-emerald-300">
                    Your examination will begin at the scheduled time.
                  </p>
                  <p className="font-mono text-sm font-bold text-slate-900 dark:text-white tabular-nums pt-0.5">
                    Exam starts in: {formatCountdown(secondsUntilStart)}
                  </p>
                </div>
              )}

              <button
                type="button"
                disabled={!canEnterExamNow || starting}
                onClick={() => {
                  setError('');
                  setShowInstructions(true);
                }}
                className="btn-primary w-full py-2.5"
              >
                <ShieldCheck className="w-4 h-4" />
                {examClosed
                  ? 'Examination Closed'
                  : waitingForStart
                  ? `Waiting (${formatCountdown(secondsUntilStart)})`
                  : 'Proceed to Instructions'}
              </button>
              {!allReady && (
                <p className="text-[11px] text-ink-muted text-center">
                  All mandatory checks must succeed in sequence before entering. You can complete them early before the scheduled start time.
                </p>
              )}
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
