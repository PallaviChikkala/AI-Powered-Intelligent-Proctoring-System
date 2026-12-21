import React, { Suspense, lazy, useEffect, useRef, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import {
  AlertCircle,
  Camera,
  CheckCircle2,
  CreditCard,
  Info,
  Mic,
  Monitor,
  RefreshCw,
  ShieldCheck,
  Upload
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
    setCameraStream,
    setMicStream,
    setScreenStream,
    setScreenActive
  } = useProctoringStreams();

  const [exam, setExam] = useState(null);
  const [idVerification, setIdVerification] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [starting, setStarting] = useState(false);

  const [selectedFile, setSelectedFile] = useState(null);
  const [previewUrl, setPreviewUrl] = useState('');
  const [uploadingId, setUploadingId] = useState(false);
  const [idMessage, setIdMessage] = useState('');

  const [cameraError, setCameraError] = useState('');
  const [micError, setMicError] = useState('');
  const [micLevel, setMicLevel] = useState(0);
  const [screenError, setScreenError] = useState('');

  const cameraVideoRef = useRef(null);
  const screenVideoRef = useRef(null);
  const audioLoopRef = useRef(null);

  const loadReadinessData = async () => {
    if (!selectedStudentId) return;
    setLoading(true);
    try {
      const [examRes, idRes] = await Promise.all([
        api.get(`/examinations/${examId}`),
        api.get(`/id-verification/student/${selectedStudentId}/latest`)
      ]);
      setExam(examRes.data?.data);
      setIdVerification(idRes.data?.data);
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadReadinessData();
  }, [examId, selectedStudentId]);

  useEffect(() => {
    if (cameraVideoRef.current && cameraStreamRef.current) {
      cameraVideoRef.current.srcObject = cameraStreamRef.current;
    }
    if (screenVideoRef.current && screenStreamRef.current) {
      screenVideoRef.current.srcObject = screenStreamRef.current;
    }
    return () => {
      if (audioLoopRef.current) cancelAnimationFrame(audioLoopRef.current);
    };
  }, [cameraActive, screenActive]);

  const handleFileSelect = (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    setSelectedFile(file);
    setPreviewUrl(URL.createObjectURL(file));
    setIdMessage('');
  };

  const captureIdFromCamera = () => {
    if (!cameraVideoRef.current || !cameraActive) {
      setCameraError('Start camera verification first to capture your college ID photo.');
      return;
    }
    const video = cameraVideoRef.current;
    const canvas = document.createElement('canvas');
    canvas.width = video.videoWidth || 640;
    canvas.height = video.videoHeight || 480;
    canvas.getContext('2d').drawImage(video, 0, 0, canvas.width, canvas.height);
    canvas.toBlob((blob) => {
      if (!blob) return;
      const capturedFile = new File([blob], 'captured-college-id.png', { type: 'image/png' });
      setSelectedFile(capturedFile);
      setPreviewUrl(URL.createObjectURL(capturedFile));
      setIdMessage('Captured image from webcam. Review preview and click Submit ID.');
    }, 'image/png');
  };

  const submitIdVerification = async () => {
    if (!selectedFile) return;
    setUploadingId(true);
    setIdMessage('');
    setError('');
    try {
      const formData = new FormData();
      formData.append('file', selectedFile);
      formData.append('captureMethod', selectedFile.name.includes('captured') ? 'CAMERA' : 'UPLOAD');
      const res = await api.post(`/id-verification/student/${selectedStudentId}`, formData);
      setIdVerification(res.data?.data);
      setSelectedFile(null);
      setIdMessage('College ID card submitted successfully. Status: ' + res.data?.data?.status);
    } catch (err) {
      setError(err.message);
    } finally {
      setUploadingId(false);
    }
  };

  const verifyCamera = async () => {
    setCameraError('');
    try {
      if (!navigator.mediaDevices?.getUserMedia) {
        throw new Error('Browser MediaDevices API is unavailable. Use HTTPS or localhost.');
      }
      const stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'user' } });
      setCameraStream(stream);
      if (cameraVideoRef.current) {
        cameraVideoRef.current.srcObject = stream;
      }
    } catch (err) {
      setCameraStream(null);
      setCameraError(err.message || 'Camera permission was denied or no camera device was found.');
    }
  };

  const verifyMicrophone = async () => {
    setMicError('');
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
    } catch (err) {
      setMicStream(null);
      setMicError(err.message || 'Microphone permission denied or no audio input detected.');
    }
  };

  const verifyScreenShare = async () => {
    setScreenError('');
    try {
      if (!navigator.mediaDevices?.getDisplayMedia) {
        throw new Error(
          'Screen Capture API (getDisplayMedia) is not supported on this mobile browser or OS. Use a supported desktop browser (Chrome, Edge, Firefox) for exams requiring entire-screen capture.'
        );
      }
      const stream = await navigator.mediaDevices.getDisplayMedia({
        video: { displaySurface: 'monitor' },
        audio: false
      });
      const track = stream.getVideoTracks()[0];
      if (track) {
        track.onended = () => {
          setScreenActive(false);
          setScreenError('Screen sharing was stopped. Re-share your entire screen before entering.');
        };
      }
      setScreenStream(stream);
      if (screenVideoRef.current) {
        screenVideoRef.current.srcObject = stream;
      }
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
        idVerified: idVerification?.status === 'VERIFIED',
        cameraActive,
        microphoneActive: micActive,
        screenShareActive: screenActive,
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
    return <div className="enterprise-card p-6 text-sm text-ink-muted">Loading examination readiness checks...</div>;
  }
  if (!exam || !activeStudent) {
    return <div className="enterprise-card p-5 text-danger text-sm">{error || 'Examination or student record unavailable.'}</div>;
  }

  const infoOk = Boolean(activeStudent?.active);
  const idOk = !exam.requireIdVerification || idVerification?.status === 'VERIFIED';
  const camOk = !exam.requireCamera || cameraActive;
  const micOk = !exam.requireMicrophone || micActive;
  const screenOk = !exam.requireScreenShare || screenActive;
  const allReady = infoOk && idOk && camOk && micOk && screenOk;

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Mandatory Examination Readiness"
        title={exam.title}
        description={`Exam Code: ${exam.examCode} • Duration: ${exam.durationMinutes} minutes • Total Marks: ${exam.totalMarks}`}
        actions={<StatusBadge status={exam.status} />}
      />

      <TiltCard3D className="glass-3d p-4 flex items-center justify-between gap-4 text-xs text-ink-muted" maxTilt={2.5}>
        <div className="flex items-start gap-2.5">
          <Info className="w-4 h-4 text-accent shrink-0 mt-0.5" />
          <div>
            <p className="font-semibold text-ink">Proctoring Disclosure &amp; Browser Compatibility Notice</p>
            <p className="mt-0.5 leading-relaxed">
              With your explicit permission, your webcam, microphone, and screen stream are monitored during this examination.
              Desktop browsers (Chrome, Edge, Firefox) support full camera, microphone, and entire-screen sharing. Mobile browsers support camera and microphone permissions, while OS-level screen sharing varies by mobile browser and OS.
            </p>
          </div>
        </div>
        <div className="hidden md:block w-16 h-16 shrink-0">
          <Suspense fallback={null}>
            <FeatureScene3D variant="camera-shield" className="w-16 h-16" />
          </Suspense>
        </div>
      </TiltCard3D>

      {error && (
        <div className="enterprise-card p-3.5 border-danger text-danger text-xs flex items-center gap-2">
          <AlertCircle className="w-4 h-4 shrink-0" />
          <span>{error}</span>
        </div>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-3 gap-6">
        <div className="lg:col-span-2 space-y-5">
          {/* Step 1 */}
          <div className="enterprise-card p-5">
            <div className="flex items-center justify-between mb-3">
              <h3 className="text-sm font-semibold text-ink">1. College Student Information Verification</h3>
              <StatusBadge status={infoOk ? 'VERIFIED' : 'REJECTED'} />
            </div>
            <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 text-xs">
              <div><span className="text-ink-muted block">Student ID</span><strong className="font-mono text-ink">{activeStudent.studentCode}</strong></div>
              <div><span className="text-ink-muted block">Full Name</span><strong className="text-ink">{activeStudent.fullName}</strong></div>
              <div><span className="text-ink-muted block">Department</span><strong className="text-ink">{activeStudent.department}</strong></div>
              <div><span className="text-ink-muted block">Academic Year</span><strong className="text-ink">Year {activeStudent.yearOfStudy}</strong></div>
            </div>
          </div>

          {/* Step 2 */}
          <div className="enterprise-card p-5 space-y-4">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <CreditCard className="w-4 h-4 text-ink-muted" />
                <h3 className="text-sm font-semibold text-ink">2. Student ID Card Verification</h3>
              </div>
              <div className="flex items-center gap-2">
                <StatusBadge status={idVerification?.status || 'NOT_SUBMITTED'} />
                <button type="button" onClick={loadReadinessData} className="btn-secondary py-1 px-2.5 text-xs min-h-[30px]">
                  <RefreshCw className="w-3.5 h-3.5" /> Refresh
                </button>
              </div>
            </div>

            {idVerification?.status === 'REJECTED' && (
              <p className="text-xs text-danger">
                Rejected: {idVerification.reviewerRemarks || 'Please upload a clearer photo of your official college ID card.'}
              </p>
            )}
            {idVerification?.status === 'PENDING' && (
              <p className="text-xs text-warning">
                Your ID card is submitted and awaiting Placement Officer / AI verification approval before entering the exam.
              </p>
            )}

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-4 items-start">
              <div className="space-y-3">
                <label className="block text-xs font-medium text-ink-muted">
                  Upload or Replace College ID Image (PNG/JPG)
                </label>
                <input
                  type="file"
                  accept="image/png,image/jpeg,image/webp"
                  onChange={handleFileSelect}
                  className="enterprise-input text-xs"
                />
                <div className="flex flex-wrap gap-2">
                  <button type="button" onClick={captureIdFromCamera} className="btn-secondary text-xs">
                    <Camera className="w-3.5 h-3.5" /> Capture via Camera
                  </button>
                  <button
                    type="button"
                    disabled={!selectedFile || uploadingId}
                    onClick={submitIdVerification}
                    className="btn-primary text-xs"
                  >
                    <Upload className="w-3.5 h-3.5" />
                    {uploadingId ? 'Uploading...' : idVerification ? 'Replace & Submit' : 'Submit ID'}
                  </button>
                </div>
                {idMessage && <p className="text-xs text-accent font-medium">{idMessage}</p>}
              </div>

              <div className="border border-border rounded bg-surface-alt p-2 flex items-center justify-center min-h-[140px]">
                {previewUrl ? (
                  <img src={previewUrl} alt="Selected ID preview" className="max-h-36 object-contain rounded" />
                ) : idVerification?.idCardImageUrl ? (
                  <img src={idVerification.idCardImageUrl} alt="Submitted ID card" className="max-h-36 object-contain rounded" />
                ) : (
                  <span className="text-xs text-ink-muted">No college ID image uploaded</span>
                )}
              </div>
            </div>
          </div>

          {/* Step 3 */}
          <div className="enterprise-card p-5 space-y-3">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <Camera className="w-4 h-4 text-ink-muted" />
                <h3 className="text-sm font-semibold text-ink">3. Camera Verification</h3>
              </div>
              <StatusBadge status={cameraActive ? 'ACTIVE' : 'PENDING'} label={cameraActive ? 'ACTIVE' : 'NOT VERIFIED'} />
            </div>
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
                <p>Ensure your face is centered and well-lit. Camera verification is mandatory before examination entry.</p>
                <button type="button" onClick={verifyCamera} className="btn-primary text-xs">
                  <Camera className="w-3.5 h-3.5" />
                  {cameraActive ? 'Re-verify Camera' : 'Enable & Verify Camera'}
                </button>
              </div>
            </div>
          </div>

          {/* Step 4 */}
          <div className="enterprise-card p-5 space-y-3">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <Mic className="w-4 h-4 text-ink-muted" />
                <h3 className="text-sm font-semibold text-ink">4. Microphone Verification</h3>
              </div>
              <StatusBadge status={micActive ? 'ACTIVE' : 'PENDING'} label={micActive ? 'ACTIVE' : 'NOT VERIFIED'} />
            </div>
            {micError && <p className="text-xs text-danger">{micError}</p>}
            <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
              <div className="flex-1 space-y-2">
                <p className="text-xs text-ink-muted">
                  Speak normally to test microphone input level. The microphone remains active during proctored sessions.
                </p>
                <div className="w-full h-2.5 bg-surface-alt rounded overflow-hidden border border-border">
                  <div className="h-full bg-accent transition-all duration-75" style={{ width: `${micLevel}%` }} />
                </div>
              </div>
              <button type="button" onClick={verifyMicrophone} className="btn-primary text-xs shrink-0">
                <Mic className="w-3.5 h-3.5" />
                {micActive ? 'Retry Mic Test' : 'Enable & Test Microphone'}
              </button>
            </div>
          </div>

          {/* Step 5 */}
          <div className="enterprise-card p-5 space-y-3">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <Monitor className="w-4 h-4 text-ink-muted" />
                <h3 className="text-sm font-semibold text-ink">5. Entire Screen-Sharing Verification</h3>
              </div>
              <StatusBadge status={screenActive ? 'ACTIVE' : 'PENDING'} label={screenActive ? 'ACTIVE' : 'NOT SHARED'} />
            </div>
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
                <p>Select <strong>Entire Screen</strong> when prompted by your browser. Stopping screen share during the exam generates an automatic alert.</p>
                <button type="button" onClick={verifyScreenShare} className="btn-primary text-xs">
                  <Monitor className="w-3.5 h-3.5" />
                  {screenActive ? 'Re-share Entire Screen' : 'Share Entire Screen'}
                </button>
              </div>
            </div>
          </div>
        </div>

        {/* Sticky 3D Readiness Summary */}
        <div>
          <TiltCard3D className="glass-3d p-5 sticky top-20 space-y-4" maxTilt={3.5}>
            <h3 className="text-sm font-semibold text-ink border-b border-border pb-3">
              Readiness Checklist Summary
            </h3>
            <ul className="space-y-3 text-xs">
              {[
                { label: 'College Information', ok: infoOk, value: infoOk ? 'Verified' : 'Inactive' },
                { label: 'Student ID', ok: idOk, value: idVerification?.status || 'Not Submitted' },
                { label: 'Camera', ok: camOk, value: cameraActive ? 'Active' : 'Inactive' },
                { label: 'Microphone', ok: micOk, value: micActive ? 'Active' : 'Inactive' },
                { label: 'Screen Sharing', ok: screenOk, value: screenActive ? 'Active' : 'Inactive' }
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
                {starting ? 'Initializing Session...' : 'Start Examination'}
              </button>
              {!allReady && (
                <p className="text-[11px] text-ink-muted mt-2 text-center">
                  All mandatory checks must succeed to unlock the examination.
                </p>
              )}
            </div>
          </TiltCard3D>
        </div>
      </div>
    </div>
  );
}
