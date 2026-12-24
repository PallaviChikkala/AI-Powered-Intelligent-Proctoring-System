import React, { Suspense, lazy, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  ArrowRight,
  Award,
  Bell,
  Calendar,
  CheckCircle2,
  ClipboardList,
  Clock,
  CreditCard,
  History,
  Palette,
  RefreshCw,
  ShieldAlert,
  ShieldCheck,
  User
} from 'lucide-react';
import { api } from '../../api/client';
import { usePortal } from '../../context/PortalContext';
import StatusBadge from '../../components/StatusBadge';
import TiltCard3D from '../../components/3d/TiltCard3D';
import SectionReveal3D from '../../components/3d/SectionReveal3D';
import Scene3DBanner from '../../components/3d/Scene3DBanner';

const FeatureScene3D = lazy(() => import('../../components/3d/FeatureScene3D'));

function getTimeGreeting() {
  const hr = new Date().getHours();
  if (hr < 12) return 'Good Morning';
  if (hr < 17) return 'Good Afternoon';
  return 'Good Evening';
}

function getInitials(name) {
  if (!name) return 'ST';
  return name
    .split(' ')
    .filter(Boolean)
    .slice(0, 2)
    .map((p) => p[0].toUpperCase())
    .join('');
}

export default function StudentDashboard() {
  const { selectedStudentId } = usePortal();
  const [data, setData] = useState(null);
  const [history, setHistory] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const loadDashboard = () => {
    if (!selectedStudentId) return;
    setLoading(true);
    setError('');
    Promise.all([
      api.get(`/students/${selectedStudentId}/dashboard`),
      api.get(`/students/${selectedStudentId}/history`).catch(() => ({ data: { data: [] } }))
    ])
      .then(([dashRes, histRes]) => {
        setData(dashRes.data?.data);
        setHistory(histRes.data?.data || []);
      })
      .catch((err) => setError(err.message))
      .finally(() => setLoading(false));
  };

  useEffect(() => {
    loadDashboard();
    if (!selectedStudentId) return;
    const timer = setInterval(() => {
      api.get(`/students/${selectedStudentId}/dashboard`)
        .then((res) => setData(res.data?.data))
        .catch(() => {});
    }, 15000);
    return () => clearInterval(timer);
  }, [selectedStudentId]);

  if (loading) {
    return (
      <div className="space-y-4">
        <div className="enterprise-card p-6 animate-pulse h-28" />
        <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
          {[1, 2, 3, 4].map((i) => (
            <div key={i} className="enterprise-card p-5 animate-pulse h-24" />
          ))}
        </div>
      </div>
    );
  }

  if (error || !data) {
    return (
      <div className="enterprise-card p-6 max-w-xl mx-auto mt-6 space-y-3">
        <h2 className="text-base font-semibold text-ink">Unable to Connect to Placement Server</h2>
        <p className="text-xs text-ink-muted">
          {error || 'Student dashboard data is currently unavailable. Ensure the Spring Boot backend is running on port 8080.'}
        </p>
        <button type="button" onClick={loadDashboard} className="btn-primary text-xs">
          <RefreshCw className="w-3.5 h-3.5" /> Retry Connection
        </button>
      </div>
    );
  }

  const {
    student,
    latestIdVerification,
    activeExaminations = [],
    upcomingExaminations = [],
    completedExaminations = [],
    recentResults = [],
    notifications = []
  } = data;

  const idStatus = latestIdVerification?.status || 'NOT_SUBMITTED';
  const unreadCount = notifications.filter((n) => !n.isRead).length;
  const totalExamsCount = activeExaminations.length + upcomingExaminations.length + completedExaminations.length;
  const completionPct =
    totalExamsCount > 0 ? Math.round((completedExaminations.length / totalExamsCount) * 100) : 0;

  const quickActions = [
    { label: 'Examinations', to: '/student/exams', icon: ClipboardList, tone: 'text-primary bg-primary/10' },
    { label: 'Verify ID', to: '/student/profile', icon: CreditCard, tone: 'text-secondary bg-secondary/10' },
    { label: 'Results', to: '/student/results', icon: Award, tone: 'text-accent bg-accent/10' },
    { label: 'Exam History', to: '/student/history', icon: History, tone: 'text-primary bg-primary/10' },
    { label: 'Notifications', to: '/student/notifications', icon: Bell, tone: 'text-secondary bg-secondary/10', badge: unreadCount },
    { label: 'My Profile', to: '/student/profile', icon: User, tone: 'text-accent bg-accent/10' },
    { label: 'Theme', to: '/student/settings', icon: Palette, tone: 'text-primary bg-primary/10' }
  ];

  return (
    <div className="space-y-6">
      <Scene3DBanner
        scene="student-dashboard"
        badge="3D Academic Environment"
        title="Candidate Placement Workspace"
        subtitle="Explore your upcoming proctored assessments, readiness status, and academic progress in real time."
      />

      {/* 3D Welcome & Profile Hero Card */}
      <SectionReveal3D>
        <TiltCard3D className="glass-3d p-5 sm:p-6" maxTilt={3.5}>
          <div className="flex flex-col lg:flex-row lg:items-center lg:justify-between gap-5">
            <div className="flex items-start sm:items-center gap-4">
              <div className="w-14 h-14 rounded-2xl bg-primary text-white flex items-center justify-center text-lg font-bold shrink-0 shadow-lg icon-badge-3d">
                {getInitials(student.fullName)}
              </div>
              <div className="min-w-0">
                <p className="text-xs font-semibold text-secondary uppercase tracking-wider">
                  {getTimeGreeting()}, Candidate
                </p>
                <h2 className="text-xl sm:text-2xl font-bold text-ink tracking-tight truncate">
                  {student.fullName}
                </h2>
                <div className="mt-1.5 flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-ink-muted">
                  <span className="font-mono font-semibold text-ink">{student.studentCode}</span>
                  <span>{student.department} &bull; {student.branch}</span>
                  <span>Year {student.yearOfStudy}</span>
                  {student.cgpa && <span className="tabular-nums font-medium text-ink">CGPA {student.cgpa}</span>}
                </div>
              </div>
            </div>

            <div className="flex flex-wrap items-center gap-3 pt-3 lg:pt-0 border-t lg:border-t-0 border-border">
              <div className="hidden xl:block w-16 h-16">
                <Suspense fallback={null}>
                  <FeatureScene3D variant="exam-cube" className="w-16 h-16" />
                </Suspense>
              </div>
              <div className="px-3.5 py-2 rounded-xl bg-surface-alt/80 border border-border flex items-center gap-2.5 shadow-sm">
                {idStatus === 'VERIFIED' ? (
                  <ShieldCheck className="w-4 h-4 text-success shrink-0" />
                ) : (
                  <ShieldAlert className="w-4 h-4 text-warning shrink-0" />
                )}
                <div>
                  <span className="text-[10px] uppercase tracking-wider text-ink-muted block leading-none">
                    College ID Status
                  </span>
                  <div className="mt-1">
                    <StatusBadge status={idStatus} />
                  </div>
                </div>
              </div>

              {activeExaminations.length > 0 ? (
                <Link to={`/student/readiness/${activeExaminations[0].id}`} className="btn-primary">
                  Enter Active Exam
                  <ArrowRight className="w-4 h-4" />
                </Link>
              ) : (
                <Link to="/student/exams" className="btn-secondary">
                  View Schedule
                </Link>
              )}
            </div>
          </div>
        </TiltCard3D>
      </SectionReveal3D>

      {/* Mobile-First Quick Access Feature Grid */}
      <SectionReveal3D delay={0.05}>
        <section className="enterprise-card p-4 sm:p-5">
          <div className="flex items-center justify-between mb-3">
            <h3 className="text-xs font-semibold uppercase tracking-wider text-ink-muted">
              Quick Access
            </h3>
            <span className="text-[11px] text-ink-muted">Student Services</span>
          </div>
          <div className="grid grid-cols-3 sm:grid-cols-4 lg:grid-cols-7 gap-2.5 sm:gap-3">
            {quickActions.map((item) => {
              const Icon = item.icon;
              return (
                <Link
                  key={item.label}
                  to={item.to}
                  className="group relative p-3 rounded-xl border border-border bg-surface-alt/50 hover:bg-surface-alt hover:border-primary/40 hover:-translate-y-1 transition-all duration-200 flex flex-col items-center justify-center text-center gap-2 min-h-[84px] shadow-sm hover:shadow-md"
                >
                  {item.badge > 0 && (
                    <span className="absolute top-2 right-2 px-1.5 py-0.5 rounded-full bg-accent text-white text-[10px] font-bold leading-none tabular-nums shadow">
                      {item.badge}
                    </span>
                  )}
                  <div className={`w-9 h-9 rounded-xl flex items-center justify-center icon-badge-3d ${item.tone}`}>
                    <Icon className="w-4 h-4" />
                  </div>
                  <span className="text-xs font-medium text-ink leading-tight">{item.label}</span>
                </Link>
              );
            })}
          </div>
        </section>
      </SectionReveal3D>

      {/* Varied Dashboard Cards: Assessment Progress + Key Counts */}
      <SectionReveal3D delay={0.1} className="grid grid-cols-1 lg:grid-cols-3 gap-5">
        {/* Progress Card */}
        <TiltCard3D className="p-5 flex flex-col justify-between" maxTilt={5}>
          <div>
            <div className="flex items-center justify-between">
              <h3 className="text-sm font-semibold text-ink">Assessment Progress</h3>
              <span className="text-xs font-semibold text-secondary tabular-nums">{completionPct}%</span>
            </div>
            <p className="text-xs text-ink-muted mt-1">
              {completedExaminations.length} of {totalExamsCount} assigned placement assessments completed
            </p>
            <div className="w-full h-2.5 bg-surface-alt rounded-full overflow-hidden border border-border mt-3 shadow-inner">
              <div
                className="h-full bg-secondary transition-all duration-500"
                style={{ width: `${completionPct}%` }}
              />
            </div>
          </div>

          <div className="grid grid-cols-3 gap-2 mt-5 pt-4 border-t border-border text-center">
            <div className="p-2 rounded-lg bg-surface-alt/60">
              <p className="text-lg font-bold text-primary tabular-nums">{activeExaminations.length}</p>
              <p className="text-[11px] text-ink-muted">Active</p>
            </div>
            <div className="p-2 rounded-lg bg-surface-alt/60">
              <p className="text-lg font-bold text-accent tabular-nums">{upcomingExaminations.length}</p>
              <p className="text-[11px] text-ink-muted">Upcoming</p>
            </div>
            <div className="p-2 rounded-lg bg-surface-alt/60">
              <p className="text-lg font-bold text-secondary tabular-nums">{recentResults.length}</p>
              <p className="text-[11px] text-ink-muted">Results</p>
            </div>
          </div>
        </TiltCard3D>

        {/* Upcoming & Active Examinations as 3D Cards */}
        <div className="lg:col-span-2 enterprise-card p-5 space-y-3.5">
          <div className="flex items-center justify-between">
            <div>
              <h3 className="text-sm font-semibold text-ink">Upcoming &amp; Active Examinations</h3>
              <p className="text-xs text-ink-muted">Complete readiness verification before entering active sessions</p>
            </div>
            <Link to="/student/exams" className="text-xs font-semibold text-primary hover:underline">
              Full Schedule
            </Link>
          </div>

          {[...activeExaminations, ...upcomingExaminations].length === 0 ? (
            <div className="p-5 rounded-lg bg-surface-alt border border-border text-xs text-ink-muted text-center">
              No active or upcoming placement examinations scheduled at this time.
            </div>
          ) : (
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3.5">
              {[...activeExaminations, ...upcomingExaminations].slice(0, 4).map((exam) => (
                <TiltCard3D
                  key={exam.id}
                  className="p-4 bg-surface-alt/40 flex flex-col justify-between gap-3"
                  maxTilt={6}
                >
                  <div className="space-y-1.5">
                    <div className="flex items-center justify-between gap-2">
                      <span className="font-mono text-[11px] font-semibold text-primary bg-primary/10 px-2 py-0.5 rounded">
                        {exam.examCode}
                      </span>
                      <StatusBadge status={exam.status} />
                    </div>
                    <h4 className="text-sm font-semibold text-ink line-clamp-2">{exam.title}</h4>
                    <div className="flex flex-wrap items-center gap-3 text-[11px] text-ink-muted tabular-nums">
                      <span className="inline-flex items-center gap-1">
                        <Clock className="w-3.5 h-3.5" /> {exam.durationMinutes} min
                      </span>
                      <span className="inline-flex items-center gap-1">
                        <Calendar className="w-3.5 h-3.5" /> {new Date(exam.startTime).toLocaleDateString()}
                      </span>
                      <span>{exam.totalMarks} marks</span>
                    </div>
                  </div>

                  {exam.status === 'ACTIVE' ? (
                    <Link to={`/student/readiness/${exam.id}`} className="btn-primary w-full text-xs py-1.5 min-h-[34px]">
                      Start Readiness Check
                    </Link>
                  ) : (
                    <span className="text-[11px] text-ink-muted font-medium">
                      Scheduled for {new Date(exam.startTime).toLocaleString()}
                    </span>
                  )}
                </TiltCard3D>
              ))}
            </div>
          )}
        </div>
      </SectionReveal3D>

      {/* Bottom 3-Column Card Grid: Results, Notifications, Recent Activity */}
      <div className="grid grid-cols-1 lg:grid-cols-3 gap-5">
        {/* Recent Results */}
        <section className="enterprise-card p-5 space-y-3">
          <div className="flex items-center justify-between">
            <h3 className="text-sm font-semibold text-ink flex items-center gap-2">
              <Award className="w-4 h-4 text-accent" />
              Latest Results
            </h3>
            <Link to="/student/results" className="text-xs font-semibold text-primary hover:underline">
              View All
            </Link>
          </div>
          {recentResults.length === 0 ? (
            <p className="text-xs text-ink-muted py-4">No published results yet.</p>
          ) : (
            <div className="space-y-2.5">
              {recentResults.slice(0, 3).map((r) => {
                const pct =
                  Number(r.totalMarks) > 0
                    ? Number(((Number(r.obtainedMarks || 0) / Number(r.totalMarks)) * 100).toFixed(2))
                    : Number(r.percentage || 0);
                const pctLabel = Number.isInteger(pct) ? `${pct}%` : `${pct.toFixed(2).replace(/\.?0+$/, '')}%`;
                return (
                  <div key={r.id} className="p-3 rounded-lg bg-surface-alt border border-border flex items-center justify-between gap-2">
                    <div className="min-w-0">
                      <p className="text-xs font-semibold text-ink truncate">{r.examinationTitle}</p>
                      <p className="text-[11px] text-ink-muted tabular-nums">
                        Marks Obtained: {r.obtainedMarks}/{r.totalMarks}
                      </p>
                    </div>
                    <span className="text-xs font-bold text-primary tabular-nums whitespace-nowrap">
                      {pctLabel}
                    </span>
                  </div>
                );
              })}
            </div>
          )}
        </section>

        {/* Compact Notification Cards */}
        <section className="enterprise-card p-5 space-y-3">
          <div className="flex items-center justify-between">
            <h3 className="text-sm font-semibold text-ink flex items-center gap-2">
              <Bell className="w-4 h-4 text-secondary" />
              Notifications
            </h3>
            <Link to="/student/notifications" className="text-xs font-semibold text-primary hover:underline">
              All Alerts
            </Link>
          </div>
          {notifications.length === 0 ? (
            <p className="text-xs text-ink-muted py-4">No notifications.</p>
          ) : (
            <div className="space-y-2.5">
              {notifications.slice(0, 3).map((n) => (
                <div key={n.id} className="p-3 rounded-lg bg-surface-alt border border-border space-y-1">
                  <div className="flex items-center justify-between gap-2">
                    <p className="text-xs font-semibold text-ink truncate">{n.title}</p>
                    <StatusBadge status={n.category} />
                  </div>
                  <p className="text-[11px] text-ink-muted line-clamp-2">{n.message}</p>
                </div>
              ))}
            </div>
          )}
        </section>

        {/* Recent Examination History */}
        <section className="enterprise-card p-5 space-y-3">
          <div className="flex items-center justify-between">
            <h3 className="text-sm font-semibold text-ink flex items-center gap-2">
              <CheckCircle2 className="w-4 h-4 text-primary" />
              Recent Activity
            </h3>
            <Link to="/student/history" className="text-xs font-semibold text-primary hover:underline">
              History
            </Link>
          </div>
          {history.length === 0 ? (
            <p className="text-xs text-ink-muted py-4">No examination attempts recorded yet.</p>
          ) : (
            <div className="space-y-2.5">
              {history.slice(0, 3).map((h) => (
                <div key={h.attemptId} className="p-3 rounded-lg bg-surface-alt border border-border flex items-center justify-between gap-2">
                  <div className="min-w-0">
                    <p className="text-xs font-semibold text-ink truncate">{h.examinationTitle}</p>
                    <p className="text-[11px] text-ink-muted tabular-nums">
                      {new Date(h.startedAt).toLocaleDateString()} &bull; {h.violationCount} alerts
                    </p>
                  </div>
                  <StatusBadge status={h.status} />
                </div>
              ))}
            </div>
          )}
        </section>
      </div>
    </div>
  );
}
