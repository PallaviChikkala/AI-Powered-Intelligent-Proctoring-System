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
  Send
} from 'lucide-react';
import { api } from '../../api/client';
import { useProctoringStreams } from '../../context/ProctoringStreamContext';
import StatusBadge from '../../components/StatusBadge';

function formatSeconds(sec) {
  const s = Math.max(0, Math.floor(sec));
  const hrs = Math.floor(s / 3600);
  const mins = Math.floor((s % 3600) / 60);
  const rem = s % 60;
  return [hrs, mins, rem].map((v) => String(v).padStart(2, '0')).join(':');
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
    setCameraActive,
    setScreenActive,
    stopAllStreams
  } = useProctoringStreams();

  const [session, setSession] = useState(null);
  const [questions, setQuestions] = useState([]);
  const [currentIdx, setCurrentIdx] = useState(0);
  const [remainingSeconds, setRemainingSeconds] = useState(0);
  const [savingText, setSavingText] = useState('All answers auto-saved');
  const [showInstructions, setShowInstructions] = useState(false);
  const [showConfirmSubmit, setShowConfirmSubmit] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [alertBanner, setAlertBanner] = useState('');
  const [error, setError] = useState('');

  const previewVideoRef = useRef(null);
  const autoSubmittedRef = useRef(false);

  useEffect(() => {
    api
      .get(`/exam-attempts/${attemptId}`)
      .then((res) => {
        const s = res.data?.data;
        setSession(s);
        setQuestions(s.questions || []);
        setRemainingSeconds(s.remainingSeconds ?? 0);
      })
      .catch((err) => setError(err.message));
  }, [attemptId]);

  useEffect(() => {
    if (previewVideoRef.current && cameraStreamRef.current) {
      previewVideoRef.current.srcObject = cameraStreamRef.current;
    }
  }, [session, cameraActive]);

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

  useEffect(() => {
    if (!session || session.status !== 'IN_PROGRESS') return;

    const reportIncident = async (violationType, description, severity = 'MEDIUM') => {
      setAlertBanner(description);
      try {
        await api.post('/violations', {
          attemptId: session.attemptId,
          studentId: session.studentId,
          examinationId: session.examinationId,
          violationType,
          severity,
          source: 'BROWSER_TELEMETRY',
          description
        });
      } catch {}
    };

    const onVisibilityChange = () => {
      if (document.hidden) {
        reportIncident('TAB_SWITCHING', 'Browser tab became inactive during active examination.');
      }
    };

    const onFullscreenChange = () => {
      if (!document.fullscreenElement) {
        reportIncident('FULL_SCREEN_EXIT', 'Candidate exited full-screen examination mode.', 'LOW');
      }
    };

    const screenTrack = screenStreamRef.current?.getVideoTracks?.()[0];
    if (screenTrack) {
      screenTrack.onended = () => {
        setScreenActive(false);
        reportIncident('SCREEN_SHARING_STOPPED', 'Screen sharing was stopped by the candidate.', 'HIGH');
      };
    }

    const camTrack = cameraStreamRef.current?.getVideoTracks?.()[0];
    if (camTrack) {
      camTrack.onended = () => {
        setCameraActive(false);
        reportIncident('CAMERA_DISCONNECTED', 'Camera stream disconnected during examination.', 'HIGH');
      };
    }

    document.addEventListener('visibilitychange', onVisibilityChange);
    document.addEventListener('fullscreenchange', onFullscreenChange);

    const heartbeat = setInterval(() => {
      api
        .patch(`/exam-attempts/${session.attemptId}/telemetry`, {
          cameraActive,
          microphoneActive: micActive,
          screenShareActive: screenActive
        })
        .catch(() => {});
    }, 15000);

    return () => {
      document.removeEventListener('visibilitychange', onVisibilityChange);
      document.removeEventListener('fullscreenchange', onFullscreenChange);
      clearInterval(heartbeat);
    };
  }, [session, cameraActive, micActive, screenActive]);

  const updateQuestionAnswer = async (questionId, selectedOptionId, markedForReview) => {
    setQuestions((prev) =>
      prev.map((q) =>
        q.questionId === questionId ? { ...q, selectedOptionId, markedForReview } : q
      )
    );
    setSavingText('Saving...');
    try {
      const res = await api.put(`/exam-attempts/${attemptId}/answer`, {
        questionId,
        selectedOptionId,
        markedForReview
      });
      if (typeof res.data?.data?.remainingSeconds === 'number') {
        setRemainingSeconds(res.data.data.remainingSeconds);
      }
      setSavingText('Saved');
    } catch (err) {
      setSavingText('Save warning: ' + err.message);
    }
  };

  const handleFinalSubmit = async (autoSubmit = false) => {
    setSubmitting(true);
    try {
      await api.post(`/exam-attempts/${attemptId}/submit?autoSubmit=${autoSubmit}`);
      stopAllStreams();
      if (document.fullscreenElement) {
        document.exitFullscreen().catch(() => {});
      }
      navigate('/student/results');
    } catch (err) {
      setError(err.message);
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

  const currentQ = questions[currentIdx];
  const answeredCount = questions.filter((q) => q.selectedOptionId != null).length;
  const reviewCount = questions.filter((q) => q.markedForReview).length;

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
            {session.instructions || 'Answer all questions within the allotted time. Answers auto-save upon selection.'}
          </div>
        </div>
      )}

      <div className="flex-1 max-w-7xl w-full mx-auto p-4 sm:p-6 grid grid-cols-1 lg:grid-cols-4 gap-6">
        <div className="lg:col-span-3 space-y-4">
          {currentQ ? (
            <div className="enterprise-card glass-3d p-5 sm:p-6 space-y-5">
              <div className="flex flex-wrap items-center justify-between gap-2 pb-3 border-b border-border">
                <div className="flex items-center gap-2.5">
                  <span className="px-2.5 py-0.5 rounded bg-primary text-white text-xs font-semibold tabular-nums">
                    Question {currentIdx + 1} of {questions.length}
                  </span>
                  <span className="text-xs font-medium text-ink-muted">
                    {currentQ.subject} &bull; {currentQ.topic}
                  </span>
                </div>
                <div className="flex items-center gap-3 text-xs">
                  <span className="font-semibold text-accent">{currentQ.marks} Marks</span>
                  <span className="text-ink-muted">{savingText}</span>
                </div>
              </div>

              <p className="text-base font-medium text-ink leading-relaxed">
                {currentQ.questionText}
              </p>

              <div className="space-y-2.5">
                {currentQ.options.map((opt) => {
                  const selected = currentQ.selectedOptionId === opt.id;
                  return (
                    <button
                      key={opt.id}
                      type="button"
                      onClick={() =>
                        updateQuestionAnswer(currentQ.questionId, opt.id, currentQ.markedForReview)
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
                      updateQuestionAnswer(
                        currentQ.questionId,
                        currentQ.selectedOptionId,
                        !currentQ.markedForReview
                      )
                    }
                    className={`btn-secondary text-xs ${
                      currentQ.markedForReview ? 'border-amber-500 text-amber-700 dark:text-amber-300' : ''
                    }`}
                  >
                    <Bookmark className="w-3.5 h-3.5" />
                    {currentQ.markedForReview ? 'Marked for Review' : 'Mark for Review'}
                  </button>
                  {currentQ.selectedOptionId && (
                    <button
                      type="button"
                      onClick={() =>
                        updateQuestionAnswer(currentQ.questionId, null, currentQ.markedForReview)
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
                <StatusBadge status={screenActive ? 'ACTIVE' : 'PENDING'} label={screenActive ? 'ACTIVE' : 'INACTIVE'} />
              </li>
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
                const isAnswered = q.selectedOptionId != null;
                const isReview = q.markedForReview;
                let style = 'bg-surface-alt text-ink border-border';
                if (isAnswered) style = 'bg-emerald-600 text-white border-emerald-700';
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
