import React, { Suspense, lazy, useEffect, useRef, useState } from 'react';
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
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import TiltCard3D from '../../components/3d/TiltCard3D';

const FeatureScene3D = lazy(() => import('../../components/3d/FeatureScene3D'));

export default function ExamReadinessPage() {
  const { examId } = useParams();
  const navigate = useNavigate();
  const { activeStudent, selectedStudentId } = usePortal();
  const {
    cameraStreamRef,
    micStreamRef,
    screenStreamRef,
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
  const [preExamStatus, setPreExamStatus] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [starting, setStarting] = useState(false);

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
  const [screenError, setScreenError] = useState('');

  const cameraVideoRef = useRef(null);
  const screenVideoRef = useRef(null);
  const audioLoopRef = useRef(null);

  const loadReadinessData = async () => {
    if (!selectedStudentId) return;
    setLoading(true);
    try {
      const [examRes, preRes] = await Promise.all([
        api.get(`/examinations/${examId}`),
        api.get('/proctoring/pre-exam/status', {
          params: { examinationId: examId, studentId: selectedStudentId }
        })
      ]);
      setExam(examRes.data?.data);
      setPreExamStatus(preRes.data?.data || null);
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadReadinessData();
    return () => {
      if (audioLoopRef.current) cancelAnimationFrame(audioLoopRef.current);
    };
  }, [examId, selectedStudentId]);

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

  const verifyMicrophone = async () => {
    setMicError('');
    setSavingMic(true);
    try {
      if (!navigator.mediaDevices?.getUserMedia) {
        throw new Error('Browser MediaDevices API is unavailable.');
      }
      const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
      setMicStream(stream);

      const AudioCtx = window.AudioContext || window.webkitAudioContext;
      if (AudioCtx) {
        const audioCtx = new AudioCtx();
        const source = audioCtx.createMediaStreamSource(stream);
        const analyser = audioCtx.createAnalyser();
        analyser.fftSize = 256;
        source.connect(analyser);
        const buffer = new Uint8Array(analyser.frequencyBinCount);
        const tick = () => {
          if (!micStreamRef.current) return;
          analyser.getByteFrequencyData(buffer);
          const avg = buffer.reduce((acc, v) => acc + v, 0) / buffer.length;
          setMicLevel(Math.min(100, Math.round(avg * 1.8)));
          audioLoopRef.current = requestAnimationFrame(tick);
        };
        tick();
      }

      const statusRes = await api.post('/proctoring/pre-exam/mic-check', null, {
        params: { examinationId: examId, passed: true }
      });
      setPreExamStatus(statusRes.data?.data || preExamStatus);
    } catch (err) {
      setMicStream(null);
      setMicError(err.message || 'Microphone permission denied or no audio input detected.');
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
      await loadReadinessData();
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
        clientBrowserInfo: navigator.userAgent.slice(0, 240)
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
    return (
      <div className="enterprise-card p-8 max-w-lg mx-auto text-center space-y-4">
        <CheckCircle2 className="w-10 h-10 text-success mx-auto" />
        <h2 className="text-lg font-semibold text-ink">
          {exam.attemptStatus === 'EXPIRED' ? 'Examination Expired' : 'Exam Submitted Successfully'}
        </h2>
        <p className="text-xs text-ink-muted">
          Status: <strong>{exam.attemptStatus.replace(/_/g, ' ')}</strong>
          {exam.submittedAt ? ` • Submitted at: ${new Date(exam.submittedAt).toLocaleString()}` : ''}
          {exam.submissionReason ? ` • Reason: ${exam.submissionReason}` : ''}
        </p>
        <p className="text-xs text-ink-muted">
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
  const micOk = !exam.requireMicrophone || (micActive && micVerifiedPersisted);
  const screenOk = !exam.requireScreenShare || screenActive;

  // Strict sequential unlocking
  const camUnlocked = infoOk && otpOk;
  const micUnlocked = camUnlocked && camOk;
  const screenUnlocked = micUnlocked && micOk;
  const allReady = screenUnlocked && screenOk;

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
        description={`Exam Code: ${exam.examCode} • Duration: ${exam.durationMinutes} minutes • Total Marks: ${exam.totalMarks}`}
        actions={<StatusBadge status={exam.status} />}
      />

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

      <TiltCard3D className="glass-3d p-4 flex items-center justify-between gap-4 text-xs text-ink-muted" maxTilt={2.5}>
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
        <div className="hidden md:block w-16 h-16 shrink-0">
          <Suspense fallback={null}>
            <FeatureScene3D variant="camera-shield" className="w-16 h-16" />
          </Suspense>
        </div>
      </TiltCard3D>

      {exam.requireSafeExamBrowser && (
        <div className="enterprise-card p-4 border-accent bg-surface-alt flex flex-wrap items-center justify-between gap-3 text-xs">
          <div>
            <p className="font-semibold text-ink">Safe Exam Browser (SEB) Required</p>
            <p className="text-ink-muted mt-0.5">
              This examination requires the official Safe Exam Browser client with the exam-specific configuration file.
            </p>
          </div>
          <a
            href={`/api/seb/config/${exam.id}`}
            download={`exam-${exam.examCode}.seb`}
            className="btn-secondary text-xs shrink-0"
          >
            Download .seb Configuration
          </a>
        </div>
      )}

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
                  A 6-digit one-time verification code will be sent exclusively to your Master Sheet email address:{' '}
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
          <div className={`enterprise-card p-5 space-y-3 ${!micUnlocked ? 'opacity-60 pointer-events-none' : ''}`}>
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                {micUnlocked ? <Mic className="w-4 h-4 text-ink-muted" /> : <Lock className="w-4 h-4 text-ink-muted" />}
                <h3 className="text-sm font-semibold text-ink">3. Mandatory Microphone Test</h3>
              </div>
              <StatusBadge status={micOk ? 'ACTIVE' : 'PENDING'} label={micOk ? 'PASSED' : micUnlocked ? 'REQUIRED' : 'LOCKED'} />
            </div>
            {!micUnlocked && <p className="text-xs text-ink-muted">Complete Step 2 (Camera Test) to unlock the microphone test.</p>}
            {micError && <p className="text-xs text-danger">{micError}</p>}
            <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
              <div className="flex-1 space-y-2">
                <p className="text-xs text-ink-muted">
                  Speak normally to verify microphone audio input level before proceeding to screen sharing.
                </p>
                <div className="w-full h-2.5 bg-surface-alt rounded overflow-hidden border border-border">
                  <div className="h-full bg-accent transition-all duration-75" style={{ width: `${micLevel}%` }} />
                </div>
              </div>
              <button type="button" onClick={verifyMicrophone} disabled={!micUnlocked || savingMic} className="btn-primary text-xs shrink-0">
                <Mic className="w-3.5 h-3.5" />
                {savingMic ? 'Checking...' : micOk ? 'Re-test Microphone' : 'Enable & Complete Mic Test'}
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
          <TiltCard3D className="glass-3d p-5 sticky top-20 space-y-4" maxTilt={3.5}>
            <h3 className="text-sm font-semibold text-ink border-b border-border pb-3">
              Pre-Exam Verification Checklist
            </h3>
            <ul className="space-y-3 text-xs">
              {[
                { label: '1. Email OTP', ok: otpOk, value: otpOk ? 'VERIFIED' : 'REQUIRED' },
                { label: '2. Camera Test', ok: camOk, value: camOk ? 'PASSED' : camVerifiedPersisted ? 'RECONNECT' : 'REQUIRED' },
                { label: '3. Microphone Test', ok: micOk, value: micOk ? 'PASSED' : micVerifiedPersisted ? 'RECONNECT' : 'REQUIRED' },
                { label: '4. Screen Sharing', ok: screenOk, value: screenActive ? 'ACTIVE' : 'REQUIRED' }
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

            <div className="pt-3 border-t border-border">
              <button
                type="button"
                disabled={!allReady || starting}
                onClick={handleStartExamination}
                className="btn-primary w-full py-2.5"
              >
                <ShieldCheck className="w-4 h-4" />
                {starting ? 'Starting Server Timer...' : 'Start Examination'}
              </button>
              {!allReady && (
                <p className="text-[11px] text-ink-muted mt-2 text-center">
                  All mandatory checks must succeed in sequence before the exam timer begins.
                </p>
              )}
            </div>
          </TiltCard3D>
        </div>
      </div>
    </div>
  );
}
