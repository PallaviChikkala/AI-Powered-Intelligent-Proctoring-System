import React, { Suspense, lazy, useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { Calendar, Clock, Eye, Filter, Search, ShieldCheck, X } from 'lucide-react';
import { api } from '../../api/client';
import { usePortal } from '../../context/PortalContext';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import TiltCard3D from '../../components/3d/TiltCard3D';
import StatCard3D from '../../components/3d/StatCard3D';
import SectionReveal3D from '../../components/3d/SectionReveal3D';
import Scene3DBanner from '../../components/3d/Scene3DBanner';

const FeatureScene3D = lazy(() => import('../../components/3d/FeatureScene3D'));

export default function StudentExaminations() {
  const { selectedStudentId } = usePortal();
  const [exams, setExams] = useState([]);
  const [loading, setLoading] = useState(true);
  const [statusFilter, setStatusFilter] = useState('ALL');
  const [search, setSearch] = useState('');
  const [selectedExam, setSelectedExam] = useState(null);

  useEffect(() => {
    if (!selectedStudentId) return;
    setLoading(true);
    api
      .get(`/examinations/student/${selectedStudentId}`)
      .then((res) => setExams(res.data?.data || []))
      .finally(() => setLoading(false));

    // Poll backend automatically so exams transition Scheduled -> Ongoing -> Completed in real time
    const timer = setInterval(() => {
      api.get(`/examinations/student/${selectedStudentId}`)
        .then((res) => setExams(res.data?.data || []))
        .catch(() => {});
    }, 10000);
    return () => clearInterval(timer);
  }, [selectedStudentId]);

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    return exams.filter((e) => {
      const matchStatus =
        statusFilter === 'ALL' ||
        e.status === statusFilter ||
        (statusFilter === 'SCHEDULED' && e.status === 'PUBLISHED') ||
        (statusFilter === 'COMPLETED' && (e.status === 'CLOSED' || e.status === 'EXPIRED'));
      const matchSearch =
        !q ||
        e.title?.toLowerCase().includes(q) ||
        e.examCode?.toLowerCase().includes(q) ||
        e.departmentScope?.toLowerCase().includes(q);
      return matchStatus && matchSearch;
    });
  }, [exams, statusFilter, search]);

  const counts = useMemo(
    () => ({
      total: exams.length,
      active: exams.filter((e) => e.status === 'ACTIVE').length,
      scheduled: exams.filter((e) => e.status === 'SCHEDULED' || e.status === 'PUBLISHED').length,
      completed: exams.filter((e) => e.status === 'COMPLETED' || e.status === 'CLOSED' || e.status === 'EXPIRED').length
    }),
    [exams]
  );

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Assessment Schedule"
        title="My Placement Examinations"
        description="Assessments assigned to your cohort. Active exams require passing the 5-step readiness verification before entry."
      />

      <Scene3DBanner
        scene="student-exams"
        badge="3D Examination Workstation"
        title="Interactive Assessment Environment"
        subtitle="Inspect active, upcoming, and completed placement examinations with live proctoring requirements."
      />

      {/* 3D Overview & KPI Strip */}
      <SectionReveal3D className="grid grid-cols-1 lg:grid-cols-12 gap-4 items-stretch">
        <TiltCard3D className="lg:col-span-4 glass-3d p-5 flex items-center justify-between gap-4" maxTilt={4}>
          <div>
            <p className="text-[11px] font-semibold uppercase tracking-wider text-secondary">
              3D Assessment Hub
            </p>
            <h3 className="text-base font-bold text-ink mt-1">Proctored Exam Readiness</h3>
            <p className="text-xs text-ink-muted mt-1">
              Review proctoring requirements, duration, and instructions before launching.
            </p>
          </div>
          <div className="w-20 h-20 shrink-0">
            <Suspense fallback={null}>
              <FeatureScene3D variant="exam-cube" className="w-20 h-20" />
            </Suspense>
          </div>
        </TiltCard3D>

        <div className="lg:col-span-8 grid grid-cols-2 sm:grid-cols-4 gap-3.5">
          <StatCard3D label="Assigned" value={counts.total} tone="text-primary bg-primary/10" />
          <StatCard3D label="Ongoing" value={counts.active} tone="text-success bg-emerald-500/10" />
          <StatCard3D label="Scheduled" value={counts.scheduled} tone="text-accent bg-accent/10" />
          <StatCard3D label="Completed" value={counts.completed} tone="text-secondary bg-secondary/10" />
        </div>
      </SectionReveal3D>

      {/* Interactive Filter & Search Bar */}
      <div className="enterprise-card p-4 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-1.5">
          <Filter className="w-3.5 h-3.5 text-ink-muted mr-1" />
          {['ALL', 'ACTIVE', 'SCHEDULED', 'COMPLETED'].map((st) => (
            <button
              key={st}
              type="button"
              onClick={() => setStatusFilter(st)}
              className={`px-3 py-1.5 rounded-lg text-xs font-semibold transition ${
                statusFilter === st
                  ? 'bg-primary text-white shadow-sm'
                  : 'bg-surface-alt text-ink-muted hover:text-ink'
              }`}
            >
              {st === 'ALL' ? 'All Exams' : st === 'ACTIVE' ? 'Ongoing' : st === 'SCHEDULED' ? 'Scheduled' : 'Completed'}
            </button>
          ))}
        </div>

        <div className="relative sm:w-72">
          <Search className="w-4 h-4 text-ink-muted absolute left-3 top-1/2 -translate-y-1/2" />
          <input
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Search exam code or title..."
            className="enterprise-input pl-9 text-xs"
          />
        </div>
      </div>

      {/* 3D Examination Cards Grid */}
      {loading ? (
        <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-5">
          {[1, 2, 3].map((i) => (
            <div key={i} className="enterprise-card p-6 h-52 animate-pulse" />
          ))}
        </div>
      ) : filtered.length === 0 ? (
        <TiltCard3D className="p-10 text-center text-sm text-ink-muted" maxTilt={2}>
          No examinations match the selected filter.
        </TiltCard3D>
      ) : (
        <SectionReveal3D className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-5">
          {filtered.map((e) => {
            const policies = [
              e.requireIdVerification && 'Email OTP',
              e.requireCamera && 'Camera',
              e.requireMicrophone && 'Mic',
              e.requireScreenShare && 'Screen'
            ].filter(Boolean);

            return (
              <TiltCard3D key={e.id} className="p-5 flex flex-col justify-between gap-4" maxTilt={6}>
                <div className="space-y-3">
                  <div className="flex items-center justify-between gap-2">
                    <span className="font-mono text-xs font-semibold px-2.5 py-1 rounded-md bg-primary/10 text-primary">
                      {e.examCode}
                    </span>
                    <StatusBadge status={e.status} />
                  </div>

                  <div>
                    <h3 className="text-base font-bold text-ink leading-snug">{e.title}</h3>
                    <p className="text-xs text-ink-muted mt-0.5">Scope: {e.departmentScope}</p>
                  </div>

                  <div className="grid grid-cols-2 gap-2 p-3 rounded-xl bg-surface-alt/70 border border-border text-xs tabular-nums">
                    <div>
                      <span className="text-[10px] uppercase text-ink-muted block">Duration</span>
                      <span className="font-semibold text-ink inline-flex items-center gap-1 mt-0.5">
                        <Clock className="w-3.5 h-3.5 text-secondary" /> {e.durationMinutes} min
                      </span>
                    </div>
                    <div>
                      <span className="text-[10px] uppercase text-ink-muted block">Marks / Qs</span>
                      <span className="font-semibold text-ink mt-0.5 block">
                        {e.totalMarks} ({e.assignedQuestionCount} Qs)
                      </span>
                    </div>
                  </div>

                  <div className="text-[11px] text-ink-muted space-y-1 tabular-nums">
                    <div className="flex items-center gap-1.5">
                      <Calendar className="w-3.5 h-3.5 text-primary shrink-0" />
                      <span>Starts: {new Date(e.startTime).toLocaleString()}</span>
                    </div>
                    <div className="pl-5">Deadline: {new Date(e.endTime).toLocaleString()}</div>
                  </div>

                  {policies.length > 0 && (
                    <div className="flex flex-wrap gap-1.5">
                      {policies.map((p) => (
                        <span
                          key={p}
                          className="text-[10px] font-semibold px-2 py-0.5 rounded-full bg-surface-alt border border-border text-ink-muted"
                        >
                          {p}
                        </span>
                      ))}
                    </div>
                  )}
                </div>

                <div className="flex items-center gap-2 pt-2 border-t border-border">
                  <button
                    type="button"
                    onClick={() => setSelectedExam(e)}
                    className="btn-secondary text-xs flex-1"
                  >
                    <Eye className="w-3.5 h-3.5" /> Details
                  </button>
                  {e.attemptStatus === 'SUBMITTED' || e.attemptStatus === 'AUTO_SUBMITTED' ? (
                    <span className="inline-flex items-center justify-center flex-1 text-xs font-semibold px-3 py-2 rounded-lg bg-emerald-500/10 text-success border border-emerald-400/40">
                      {e.attemptStatus === 'AUTO_SUBMITTED' ? 'Auto-submitted' : 'Submitted'}
                    </span>
                  ) : e.attemptStatus === 'EXPIRED' ? (
                    <span className="inline-flex items-center justify-center flex-1 text-xs font-semibold px-3 py-2 rounded-lg bg-amber-500/10 text-warning border border-amber-400/40">
                      Expired
                    </span>
                  ) : e.attemptStatus === 'IN_PROGRESS' && e.attemptId ? (
                    <Link
                      to={`/student/exam/${e.attemptId}`}
                      className="btn-primary text-xs flex-1"
                    >
                      Resume Exam
                    </Link>
                  ) : e.status === 'ACTIVE' ? (
                    <Link
                      to={`/student/readiness/${e.id}`}
                      className="btn-primary text-xs flex-1"
                    >
                      <ShieldCheck className="w-3.5 h-3.5" /> Verify &amp; Enter
                    </Link>
                  ) : null}
                </div>
              </TiltCard3D>
            );
          })}
        </SectionReveal3D>
      )}

      {/* 3D Exam Details Modal */}
      {selectedExam && (
        <div className="fixed inset-0 z-50 bg-black/55 backdrop-blur-sm flex items-center justify-center p-4">
          <TiltCard3D className="max-w-lg w-full p-6 space-y-4" maxTilt={2}>
            <div className="flex items-start justify-between gap-3 border-b border-border pb-3">
              <div>
                <span className="font-mono text-xs font-semibold text-primary">{selectedExam.examCode}</span>
                <h3 className="text-lg font-bold text-ink mt-0.5">{selectedExam.title}</h3>
              </div>
              <button type="button" onClick={() => setSelectedExam(null)} className="p-1 rounded hover:bg-surface-alt">
                <X className="w-5 h-5" />
              </button>
            </div>

            <div className="grid grid-cols-2 gap-3 text-xs">
              <div className="p-3 rounded-xl bg-surface-alt border border-border">
                <span className="text-ink-muted block">Duration</span>
                <strong className="text-ink">{selectedExam.durationMinutes} minutes</strong>
              </div>
              <div className="p-3 rounded-xl bg-surface-alt border border-border">
                <span className="text-ink-muted block">Total Marks</span>
                <strong className="text-ink">{selectedExam.totalMarks} ({selectedExam.assignedQuestionCount} Qs)</strong>
              </div>
              <div className="p-3 rounded-xl bg-surface-alt border border-border col-span-2">
                <span className="text-ink-muted block">Instructions</span>
                <p className="text-ink mt-1 leading-relaxed">
                  {selectedExam.instructions ||
                    'Complete all readiness verification checks (Email OTP, Camera, Microphone, Screen Share) before starting. Answers auto-save automatically.'}
                </p>
              </div>
            </div>

            <div className="flex justify-end gap-2 pt-2">
              <button type="button" onClick={() => setSelectedExam(null)} className="btn-secondary text-xs">
                Close
              </button>
              {selectedExam.attemptStatus === 'SUBMITTED' || selectedExam.attemptStatus === 'AUTO_SUBMITTED' ? (
                <span className="inline-flex items-center text-xs font-semibold px-3 py-2 rounded-lg bg-emerald-500/10 text-success border border-emerald-400/40">
                  {selectedExam.attemptStatus === 'AUTO_SUBMITTED' ? 'Auto-submitted' : 'Submitted'}
                </span>
              ) : selectedExam.attemptStatus === 'IN_PROGRESS' && selectedExam.attemptId ? (
                <Link to={`/student/exam/${selectedExam.attemptId}`} className="btn-primary text-xs">
                  Resume Exam
                </Link>
              ) : selectedExam.status === 'ACTIVE' && selectedExam.attemptStatus !== 'EXPIRED' ? (
                <Link to={`/student/readiness/${selectedExam.id}`} className="btn-primary text-xs">
                  <ShieldCheck className="w-3.5 h-3.5" /> Start Readiness Check
                </Link>
              ) : null}
            </div>
          </TiltCard3D>
        </div>
      )}
    </div>
  );
}
