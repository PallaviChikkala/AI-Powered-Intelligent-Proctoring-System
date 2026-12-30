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
import { getFinalizedAttemptLabel, isFinalizedAttemptStatus } from '../../utils/attemptStatus';
import {
  acquireExamLockdown,
  getLockdownCapabilities,
  releaseExamLockdown
} from '../../utils/fullscreenLock';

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
  const [aiReadiness, setAiReadiness] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [starting, setStarting] = useState(false);
  const [showInstructions, setShowInstructions] = useState(false);
  const [agreeingInstructions, setAgreeingInstructions] = useState(false);
  const [showFaceVerification, setShowFaceVerification] = useState(false);
  const [faceVerifying, setFaceVerifying] = useState(false);
  const [faceMessage, setFaceMessage] = useState('');
  const [faceStatus, setFaceStatus] = useState('NOT_STARTED');
  const [faceCameraError, setFaceCameraError] = useState('');
  const [faceAttemptsUsed, setFaceAttemptsUsed] = useState(0);
  const [liveGuide, setLiveGuide] = useState({ ready: true, status: 'CHECKING', message: 'Align your face inside the oval guide and look straight ahead.' });
  const liveGuideInFlightRef = useRef(false);
  const [lockdownCapabilities] = useState(() => getLockdownCapabilities());
  const faceVideoRef = useRef(null);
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
      const [examRes, preRes, healthRes] = await Promise.all([
        api.get(`/examinations/${examId}`),
        api.get('/proctoring/pre-exam/status', {
          params: { examinationId: examId, studentId: selectedStudentId }
        }),
        api.get('/health').catch(() => null)
      ]);
      const ex = examRes.data?.data;
      const pre = preRes.data?.data || null;
      setExam(ex);
      setPreExamStatus(pre);
      if (pre) {
        if (pre.faceVerificationStatus) setFaceStatus(pre.faceVerificationStatus);
        if (pre.faceVerificationMessage) setFaceMessage(pre.faceVerificationMessage);
        if (typeof pre.faceVerificationAttempts === 'number') setFaceAttemptsUsed(pre.faceVerificationAttempts);
        // Show complete examination instructions FIRST (before readiness checks) if not yet agreed
        if (!pre.instructionsAgreed && !pre.attemptFinalized && ex?.status !== 'COMPLETED' && ex?.status !== 'CLOSED' && ex?.status !== 'EXPIRED') {
          setShowInstructions(true);
        }
      }
      if (isFinalizedAttemptStatus(ex?.attemptStatus) || pre?.attemptFinalized) {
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
    if (faceVideoRef.current && cameraStreamRef.current) {
      faceVideoRef.current.srcObject = cameraStreamRef.current;
      faceVideoRef.current.play?.().catch(() => {});
    }
  }, [cameraActive, screenActive, showFaceVerification]);

  // Ensure webcam stream is active when entering the Live Face Identity Verification step
  useEffect(() => {
    if (showFaceVerification) {
      ensureFaceCameraStream();
    }
  }, [showFaceVerification]);

  // Live face positioning, lighting, distance, tilt, and blur feedback loop
  useEffect(() => {
    if (!showFaceVerification) return undefined;
    const verifiedNow = Boolean(preExamStatus?.faceVerified) || faceStatus === 'VERIFIED' || faceStatus === 'OFFICER_APPROVED';
    if (verifiedNow) return undefined;
    let cancelled = false;
    const canvas = document.createElement('canvas');

    const pollQuality = async () => {
      if (cancelled || liveGuideInFlightRef.current || faceVerifying) return;
      const video = faceVideoRef.current;
      if (!video || video.readyState < 2 || !video.videoWidth || !video.videoHeight) return;
      liveGuideInFlightRef.current = true;
      try {
        const w = Math.min(480, video.videoWidth);
        const h = Math.round((w / video.videoWidth) * video.videoHeight);
        canvas.width = w;
        canvas.height = h;
        canvas.getContext('2d').drawImage(video, 0, 0, w, h);
        const blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/jpeg', 0.72));
        if (!blob || cancelled) return;
        const fd = new FormData();
        fd.append('file', blob, 'guide.jpg');
        const res = await api.post('/face-verification/check-quality', fd, { timeout: 6000 });
        const d = res.data?.data;
        if (!cancelled && d) {
          setLiveGuide({
            ready: Boolean(d.ready),
            status: d.status || 'UNKNOWN',
            message: d.message || 'Align your face inside the oval guide and look straight ahead.'
          });
        }
      } catch {
        // Ignore transient guide preview errors without blocking capture
      } finally {
        liveGuideInFlightRef.current = false;
      }
    };

    const timer = setInterval(pollQuality, 1400);
    setTimeout(pollQuality, 500);
    return () => {
      cancelled = true;
      clearInterval(timer);
    };
  }, [showFaceVerification, faceStatus, preExamStatus?.faceVerified, faceVerifying]);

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
      // Immediately surface the large Examination Instructions card after screen sharing is activated & verified
      if (!preExamStatus?.instructionsAgreed) {
        setShowInstructions(true);
        setShowFaceVerification(false);
      } else if (preExamStatus?.faceVerificationRequired && !preExamStatus?.faceVerified) {
        setShowFaceVerification(true);
      }
    } catch (err) {
      setScreenStream(null);
      setScreenError(err.message || 'Screen-sharing permission was cancelled or denied.');
    }
  };

  const handleAgreeInstructions = async () => {
    setAgreeingInstructions(true);
    setError('');
    try {
      const res = await api.post('/proctoring/pre-exam/instructions/agree', null, {
        params: { examinationId: examId }
      });
      const updated = res.data?.data || preExamStatus;
      setPreExamStatus(updated);
      setShowInstructions(false);
      // Advance to the 4-step readiness checklist if checks are not yet complete
      if (!allReady) {
        return;
      }
      if (updated?.faceVerificationRequired && !updated?.faceVerified) {
        setFaceCameraError('');
        setShowFaceVerification(true);
        return;
      }
      await handleStartExamination();
    } catch (err) {
      setError(err.message || 'Unable to save instructions agreement.');
    } finally {
      setAgreeingInstructions(false);
    }
  };

  const ensureFaceCameraStream = async () => {
    setFaceCameraError('');
    const existing = cameraStreamRef.current;
    if (existing && existing.getVideoTracks().some((t) => t.readyState === 'live')) {
      if (faceVideoRef.current && faceVideoRef.current.srcObject !== existing) {
        faceVideoRef.current.srcObject = existing;
        await faceVideoRef.current.play?.().catch(() => {});
      }
      return existing;
    }
    try {
      if (!navigator.mediaDevices?.getUserMedia) {
        throw new Error('Camera access is required for identity verification. Please enable your camera.');
      }
      const stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'user' } });
      setCameraStream(stream);
      if (faceVideoRef.current) {
        faceVideoRef.current.srcObject = stream;
        await faceVideoRef.current.play?.().catch(() => {});
      }
      return stream;
    } catch {
      setFaceCameraError('Camera access is required for identity verification. Please enable your camera.');
      return null;
    }
  };

  const handleCaptureAndVerifyFace = async () => {
    setFaceVerifying(true);
    setError('');
    setFaceMessage('');
    try {
      const stream = await ensureFaceCameraStream();
      if (!stream) {
        return;
      }
      const video = faceVideoRef.current;
      if (!video || video.readyState < 2 || !video.videoWidth) {
        setFaceCameraError('Camera feed is still initializing. Please wait a moment and try again.');
        return;
      }
      const canvas = document.createElement('canvas');
      canvas.width = video.videoWidth;
      canvas.height = video.videoHeight;
      const ctx = canvas.getContext('2d');
      ctx.drawImage(video, 0, 0, canvas.width, canvas.height);

      const blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/jpeg', 0.92));
      if (!blob) {
        setFaceMessage('Your face could not be detected clearly. Please adjust your camera and try again.');
        return;
      }

      const fd = new FormData();
      fd.append('examinationId', String(examId));
      fd.append('file', blob, 'live_capture.jpg');

      const res = await api.post('/face-verification/verify', fd);
      const result = res.data?.data || {};
      const verified = Boolean(result.verified) || result.status === 'VERIFIED' || result.status === 'OFFICER_APPROVED';
      setFaceStatus(verified ? 'VERIFIED' : (result.status || 'FAILED'));
      setFaceMessage(
        verified
          ? 'Identity Verified Successfully'
          : (result.message || 'Identity verification could not be completed. Please try again.')
      );
      if (typeof result.attemptsUsed === 'number') setFaceAttemptsUsed(result.attemptsUsed);
      if (verified) {
        // Persist verified state immediately without requiring any extra capture or duplicate check
        setPreExamStatus((prev) => (prev ? { ...prev, faceVerified: true, faceVerificationStatus: 'VERIFIED', faceVerificationMessage: 'Identity Verified Successfully' } : prev));
      }
      await loadReadinessData(true);
    } catch (err) {
      setFaceMessage(err.message || 'Identity verification could not be completed. Please try again or contact the examination officer.');
    } finally {
      setFaceVerifying(false);
    }
  };

  const handleStartExamination = async () => {
    setStarting(true);
    setError('');
    let acquiredLock = false;
    try {
      // Acquire fullscreen (navigationUI: 'hide') and Keyboard Lock API BEFORE starting the exam timer!
      const lockRes = await acquireExamLockdown({ requireFullscreen: true });
      if (!lockRes.ok) {
        setError(
          `Fullscreen mode is required before starting the examination. ${lockRes.error || 'Please allow fullscreen and click again.'}`
        );
        return;
      }
      acquiredLock = true;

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
      // Never leave student trapped in fullscreen if backend rejects exam start
      if (acquiredLock) {
        releaseExamLockdown({ exitFs: true });
      }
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

  // Never show readiness/media verification for already-submitted, auto-submitted, terminated, or expired exams
  if (isFinalizedAttemptStatus(exam.attemptStatus) || preExamStatus?.attemptFinalized) {
    stopAllStreams();
    return (
      <div className="enterprise-card p-8 max-w-lg mx-auto space-y-4">
        <div className="text-center space-y-1.5">
          <CheckCircle2 className="w-10 h-10 text-success mx-auto" />
          <h2 className="text-lg font-semibold text-ink">
            {exam.attemptStatus === 'EXPIRED'
              ? 'Examination Expired'
              : exam.attemptStatus === 'TERMINATED'
              ? 'Examination Terminated'
              : exam.attemptStatus === 'AUTO_SUBMITTED'
              ? 'Examination Automatically Submitted'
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
          All proctoring and media monitoring for this examination have stopped. This examination is permanently closed.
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

  const instructionsAgreedPersisted = Boolean(preExamStatus?.instructionsAgreed);
  const faceVerificationRequired = Boolean(preExamStatus?.faceVerificationRequired);
  const faceVerifiedPersisted = !faceVerificationRequired || Boolean(preExamStatus?.faceVerified);

  // Dedicated Live Face Identity Verification Screen (shown AFTER Instructions "I Agree & Continue" and BEFORE questions/timer start!)
  if (showFaceVerification && allReady && !waitingForStart && !examClosed && effectiveStatus === 'ACTIVE' && instructionsAgreedPersisted) {
    const verifiedNow = Boolean(preExamStatus?.faceVerified) || faceStatus === 'VERIFIED' || faceStatus === 'OFFICER_APPROVED';
    return (
      <div className="max-w-3xl mx-auto space-y-5">
        <PageHeader
          eyebrow={`${exam.examCode} • Identity Verification`}
          title="Verify Your Identity"
          description="Position your face directly towards the camera. Keep your head straight, look at the camera, and ensure your face is clearly visible in good lighting. Avoid tilting or turning your head during capture."
        />

        {error && (
          <div className="enterprise-card p-3 border-danger bg-red-500/10 text-xs text-danger">
            {error}
          </div>
        )}

        <div className="enterprise-card p-6 sm:p-7 space-y-5">
          <div className="rounded-lg border border-primary/30 bg-primary/5 p-3.5 text-xs text-ink flex items-center gap-2.5">
            <ShieldCheck className="w-4 h-4 text-primary shrink-0" />
            <span>
              Your examination timer has <strong>not</strong> started yet. Questions remain locked until identity verification succeeds.
            </span>
          </div>

          {!verifiedNow && (
            <div className="bg-slate-950 rounded-xl overflow-hidden aspect-video flex items-center justify-center border border-border relative">
              <video
                ref={faceVideoRef}
                autoPlay
                playsInline
                muted
                className="w-full h-full object-cover"
              />
              {/* Clear SVG oval camera-positioning guide */}
              {!faceCameraError && (
                <div className="pointer-events-none absolute inset-0 flex flex-col items-center justify-center">
                  <svg viewBox="0 0 400 225" className="w-full h-full">
                    <defs>
                      <mask id="faceGuideCutout">
                        <rect width="400" height="225" fill="white" />
                        <ellipse cx="200" cy="112" rx="64" ry="82" fill="black" />
                      </mask>
                    </defs>
                    <rect width="400" height="225" fill="rgba(2, 6, 23, 0.42)" mask="url(#faceGuideCutout)" />
                    <ellipse
                      cx="200"
                      cy="112"
                      rx="64"
                      ry="82"
                      fill="none"
                      stroke={liveGuide.ready ? 'rgba(52, 211, 153, 0.95)' : 'rgba(251, 191, 36, 0.95)'}
                      strokeWidth="2.5"
                      strokeDasharray="8 5"
                    />
                    <line x1="200" y1="22" x2="200" y2="38" stroke="rgba(255,255,255,0.65)" strokeWidth="1.5" />
                    <line x1="200" y1="186" x2="200" y2="202" stroke="rgba(255,255,255,0.65)" strokeWidth="1.5" />
                    <line x1="124" y1="112" x2="140" y2="112" stroke="rgba(255,255,255,0.65)" strokeWidth="1.5" />
                    <line x1="260" y1="112" x2="276" y2="112" stroke="rgba(255,255,255,0.65)" strokeWidth="1.5" />
                  </svg>
                  <span
                    className={`absolute bottom-3 px-3 py-1 rounded-full text-[11px] font-medium border ${
                      liveGuide.ready
                        ? 'bg-emerald-950/80 text-emerald-100 border-emerald-400/40'
                        : 'bg-amber-950/85 text-amber-100 border-amber-400/40'
                    }`}
                  >
                    {liveGuide.message}
                  </span>
                </div>
              )}
              {faceCameraError && (
                <div className="absolute inset-0 bg-slate-950/90 flex items-center justify-center p-4 text-center">
                  <p className="text-xs text-red-300 font-medium">{faceCameraError}</p>
                </div>
              )}
            </div>
          )}

          {faceMessage && (
            <div
              className={`p-4 rounded-xl border text-sm font-semibold flex items-center gap-2.5 ${
                verifiedNow
                  ? 'border-emerald-400 bg-emerald-50/80 dark:bg-emerald-950/30 text-emerald-800 dark:text-emerald-200'
                  : 'border-amber-400 bg-amber-50/80 dark:bg-amber-950/30 text-amber-900 dark:text-amber-200'
              }`}
            >
              {verifiedNow ? (
                <CheckCircle2 className="w-5 h-5 shrink-0 text-success" />
              ) : (
                <AlertCircle className="w-5 h-5 shrink-0 text-warning" />
              )}
              <span>{verifiedNow ? 'Identity Verified Successfully' : faceMessage}</span>
            </div>
          )}

          {!verifiedNow && (
            <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-ink-muted">
              <span>
                Position your face directly towards the camera. Keep your head straight, look at the camera, and ensure your face is clearly visible in good lighting. Avoid tilting or turning your head during capture.
              </span>
              {!preExamStatus?.hasOfficialPhoto && (
                <span className="text-danger font-medium">Official photo not uploaded yet</span>
              )}
            </div>
          )}

          <div className="flex flex-wrap items-center justify-between gap-3 pt-4 border-t border-border">
            <button
              type="button"
              disabled={faceVerifying || starting}
              onClick={() => {
                setShowFaceVerification(false);
                setError('');
              }}
              className="btn-secondary text-xs sm:text-sm"
            >
              Back to Checklist
            </button>

            <div className="flex flex-wrap items-center gap-2.5">
              {!verifiedNow && (
                <button
                  type="button"
                  disabled={faceVerifying || !liveGuide.ready}
                  onClick={handleCaptureAndVerifyFace}
                  title={!liveGuide.ready ? liveGuide.message : 'Capture & Verify Identity'}
                  className="btn-primary text-xs sm:text-sm px-6 py-2.5 disabled:opacity-50"
                >
                  <Camera className="w-4 h-4" />
                  {faceVerifying
                    ? 'Verifying Identity...'
                    : faceAttemptsUsed > 0
                    ? 'Retake & Verify Identity'
                    : 'Capture & Verify Identity'}
                </button>
              )}

              {verifiedNow && (
                <button
                  type="button"
                  disabled={starting || !aiDetectorsReady}
                  onClick={handleStartExamination}
                  className="btn-primary text-sm px-7 py-3"
                >
                  <ShieldCheck className="w-4 h-4" />
                  {starting ? 'Starting Examination...' : 'Start Examination'}
                </button>
              )}
            </div>
          </div>
        </div>
      </div>
    );
  }

  // Step 1: Prominent Dynamic Examination Instructions Card (ALWAYS shown BEFORE readiness checks & exam start!)
  if ((showInstructions || !instructionsAgreedPersisted) && !examClosed && !isFinalizedAttemptStatus(exam?.attemptStatus) && !preExamStatus?.attemptFinalized) {
    const maxTabs = exam.maxTabSwitches && exam.maxTabSwitches > 0 ? exam.maxTabSwitches : 3;
    const autoSubmitOnTabs = String(exam.tabSwitchPolicy || 'AUTO_SUBMIT').toUpperCase() !== 'LOG_ONLY'
      && String(exam.tabSwitchPolicy || 'AUTO_SUBMIT').toUpperCase() !== 'DISABLED';
    return (
      <div className="max-w-4xl mx-auto space-y-6">
        <PageHeader
          eyebrow={`${exam.examCode} • Step 1: Mandatory Instructions`}
          title="Examination Instructions"
          description="Review the complete examination rules, schedule, and proctoring policies below before proceeding to the readiness check."
        />

        {error && (
          <div className="enterprise-card p-3.5 border-danger bg-red-500/10 text-xs text-danger">
            {error}
          </div>
        )}

        <div className="enterprise-card p-6 sm:p-8 space-y-6 border-2 border-primary/30 shadow-lg">
          <div className="flex flex-wrap items-center justify-between gap-3 border-b border-border pb-4">
            <div>
              <h2 className="text-xl font-bold text-ink">{exam.title}</h2>
              <p className="text-xs sm:text-sm text-ink-muted mt-0.5">
                {exam.subject ? `${exam.subject} • ` : ''}Your examination timer has <strong>not</strong> started yet.
              </p>
            </div>
            <span className="px-3 py-1 rounded-full bg-primary/10 text-primary border border-primary/30 text-xs font-semibold">
              {waitingForStart ? 'Scheduled' : 'Ready for Review'}
            </span>
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3.5 text-sm">
            <div className="p-3.5 rounded-xl bg-surface-alt border border-border">
              <span className="text-xs text-ink-muted block">Duration</span>
              <strong className="text-ink text-base">{exam.durationMinutes} minutes</strong>
            </div>
            <div className="p-3.5 rounded-xl bg-surface-alt border border-border">
              <span className="text-xs text-ink-muted block">Total / Passing Marks</span>
              <strong className="text-ink text-base">{exam.totalMarks} / {exam.passingMarks ?? 0}</strong>
            </div>
            <div className="p-3.5 rounded-xl bg-surface-alt border border-border">
              <span className="text-xs text-ink-muted block">Start Time</span>
              <strong className="text-ink text-xs sm:text-sm">{exam.startTime ? new Date(exam.startTime).toLocaleString() : 'Available now'}</strong>
            </div>
            <div className="p-3.5 rounded-xl bg-surface-alt border border-border">
              <span className="text-xs text-ink-muted block">Submission Deadline</span>
              <strong className="text-ink text-xs sm:text-sm">{exam.endTime ? new Date(exam.endTime).toLocaleString() : '—'}</strong>
            </div>
          </div>

          {exam.instructions && exam.instructions.trim() && (
            <div className="p-5 rounded-xl bg-primary/5 border border-primary/25 space-y-2">
              <h3 className="text-sm font-bold text-ink uppercase tracking-wide">
                Examination-Specific Instructions
              </h3>
              <p className="text-sm text-ink whitespace-pre-line leading-relaxed">
                {exam.instructions}
              </p>
            </div>
          )}

          <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
            <div className="p-4 rounded-xl border border-emerald-400/35 bg-emerald-50/40 dark:bg-emerald-950/20 space-y-2">
              <h3 className="text-xs font-bold uppercase tracking-wide text-emerald-800 dark:text-emerald-300">
                Permitted Activities &amp; Answer Saving
              </h3>
              <ul className="list-disc list-inside space-y-1.5 text-xs sm:text-sm text-ink-muted leading-relaxed">
                <li>Navigate freely between questions and mark questions for review before submitting.</li>
                <li>Answers save automatically both on your device (IndexedDB) and to the server.</li>
                <li>If Wi-Fi disconnects, continue answering normally — no violation is recorded for verified disconnection recovery, and answers sync automatically on reconnection.</li>
                <li>Brief downward glances for rough work on paper are permitted.</li>
              </ul>
            </div>

            <div className="p-4 rounded-xl border border-red-400/35 bg-red-50/40 dark:bg-red-950/20 space-y-2">
              <h3 className="text-xs font-bold uppercase tracking-wide text-red-800 dark:text-red-300">
                Prohibited Activities &amp; Consequences
              </h3>
              <ul className="list-disc list-inside space-y-1.5 text-xs sm:text-sm text-ink-muted leading-relaxed">
                <li><strong>Tab Switching:</strong> Leaving the examination tab triggers a violation warning on switches 1 and 2{autoSubmitOnTabs ? `, and automatically submits your examination on switch #${maxTabs}` : ''}.</li>
                <li><strong>Fullscreen Lockdown:</strong> Do not exit fullscreen (including holding Esc). Exiting fullscreen records a violation and requires restoring fullscreen to continue.</li>
                <li><strong>Prohibited Items &amp; Assistance:</strong> Mobile phones, additional persons, talking/loud noise, and looking away continuously are strictly prohibited.</li>
                <li>Copy, paste, cut, and right-click context menus are disabled during the examination.</li>
              </ul>
            </div>
          </div>

          <div className="space-y-2.5">
            <h3 className="text-sm font-bold text-ink">Required Monitoring, Warning Limits &amp; Submission Policy</h3>
            <ul className="list-disc list-inside space-y-1.5 text-sm text-ink-muted leading-relaxed">
              {exam.requireCamera !== false && <li><strong>Camera &amp; AI Proctoring:</strong> Keep your webcam active; AI monitors face presence, multiple faces, head turns (left/right), eye gaze, and mobile phones.</li>}
              {exam.requireMicrophone !== false && <li><strong>Microphone:</strong> Keep your microphone active in a quiet room throughout the examination.</li>}
              {exam.requireScreenShare !== false && <li><strong>Screen Sharing:</strong> Share your entire screen during the readiness check and keep it active until submission.</li>}
              {faceVerificationRequired && <li><strong>Identity Verification:</strong> Complete official passport-photo face verification after readiness checks and before questions unlock.</li>}
              <li><strong>Warning Limit:</strong> Reaching <strong>5 total confirmed warnings</strong> automatically submits your examination.</li>
              <li><strong>Auto-Submission at Deadline:</strong> The examination submits automatically when your duration ends or at {exam.endTime ? new Date(exam.endTime).toLocaleString() : 'the scheduled deadline'}.</li>
            </ul>
          </div>

          <div className="rounded-lg border border-border bg-surface-alt/60 p-3.5 text-xs space-y-1">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span className="font-semibold text-ink">Browser Fullscreen Protection ({lockdownCapabilities.browser})</span>
              <span
                className={`px-2 py-0.5 rounded-full text-[10px] font-semibold border ${
                  lockdownCapabilities.keyboardLockSupported
                    ? 'bg-emerald-500/10 text-success border-emerald-400/40'
                    : 'bg-amber-500/10 text-warning border-amber-400/40'
                }`}
              >
                {lockdownCapabilities.keyboardLockSupported
                  ? 'Short-Esc Lock Supported'
                  : 'Fullscreen Monitoring Mode'}
              </span>
            </div>
            <p className="text-[11px] text-ink-muted leading-relaxed">
              Short Escape presses are blocked where supported by the browser. Holding Escape (~2 seconds) exits fullscreen per browser security policy, but is immediately detected, recorded as a violation, and blocks exam continuation until fullscreen is restored.
            </p>
          </div>

          <div className="flex flex-wrap items-center justify-between gap-3 pt-4 border-t border-border">
            <button
              type="button"
              onClick={() => navigate('/student/exams')}
              className="btn-secondary text-sm px-4 py-2.5"
            >
              Back to Examinations
            </button>
            <button
              type="button"
              disabled={agreeingInstructions || starting}
              onClick={handleAgreeInstructions}
              className="btn-primary text-sm font-semibold px-7 py-3"
            >
              <ShieldCheck className="w-4 h-4" />
              {agreeingInstructions || starting ? 'Saving Agreement...' : 'I Have Read & Agree — Proceed to Readiness Check'}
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
    ...(faceVerificationRequired
      ? [{ num: 5, title: 'Identity Capture', done: faceVerifiedPersisted, unlocked: allReady }]
      : [])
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
                disabled={!allReady || waitingForStart || examClosed || effectiveStatus !== 'ACTIVE' || starting || agreeingInstructions || (instructionsAgreedPersisted && faceVerifiedPersisted && !aiDetectorsReady)}
                onClick={() => {
                  setError('');
                  if (instructionsAgreedPersisted && faceVerificationRequired && !faceVerifiedPersisted) {
                    setShowFaceVerification(true);
                  } else if (instructionsAgreedPersisted && faceVerifiedPersisted) {
                    handleStartExamination();
                  } else {
                    setShowInstructions(true);
                  }
                }}
                className="btn-primary w-full py-2.5"
              >
                <ShieldCheck className="w-4 h-4" />
                {examClosed
                  ? 'Examination Closed'
                  : waitingForStart
                  ? `Waiting (${formatCountdown(secondsUntilStart)})`
                  : instructionsAgreedPersisted && faceVerificationRequired && !faceVerifiedPersisted
                  ? 'Start Exam'
                  : instructionsAgreedPersisted && faceVerifiedPersisted
                  ? 'Enter Examination'
                  : 'View Examination Instructions'}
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
