import React, { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  Activity,
  AlertTriangle,
  Calendar,
  CheckCircle2,
  ClipboardList,
  FileWarning,
  RefreshCw,
  Sparkles,
  Users
} from 'lucide-react';
import { api } from '../../api/client';
import { createProctoringSocket } from '../../api/websocket';
import StatusBadge from '../../components/StatusBadge';
import StatCard from '../../components/StatCard';

function getTimeGreeting() {
  const hr = new Date().getHours();
  if (hr < 12) return 'Good morning';
  if (hr < 17) return 'Good afternoon';
  return 'Good evening';
}

export default function AdminDashboard() {
  const [summary, setSummary] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const fetchSummarySilent = () => {
    api
      .get('/admin/dashboard', { params: { _t: Date.now() } })
      .then((res) => {
        if (res.data?.data) setSummary(res.data.data);
      })
      .catch(() => {});
  };

  const loadSummary = () => {
    setLoading(true);
    setError('');
    api
      .get('/admin/dashboard', { params: { _t: Date.now() } })
      .then((res) => setSummary(res.data?.data))
      .catch((err) => setError(err.message))
      .finally(() => setLoading(false));
  };

  useEffect(() => {
    loadSummary();
    const timer = setInterval(fetchSummarySilent, 15000);
    const onFocus = () => fetchSummarySilent();
    const onVisibility = () => {
      if (document.visibilityState === 'visible') fetchSummarySilent();
    };
    window.addEventListener('focus', onFocus);
    document.addEventListener('visibilitychange', onVisibility);
    const disconnectSocket = createProctoringSocket({
      onViolation: () => fetchSummarySilent()
    });
    return () => {
      clearInterval(timer);
      window.removeEventListener('focus', onFocus);
      document.removeEventListener('visibilitychange', onVisibility);
      disconnectSocket();
    };
  }, []);

  if (loading) {
    return (
      <div className="space-y-4">
        <div className="enterprise-card p-6 animate-pulse h-24" />
        <div className="grid grid-cols-2 lg:grid-cols-5 gap-4">
          {[1, 2, 3, 4, 5].map((i) => (
            <div key={i} className="enterprise-card p-4 animate-pulse h-24" />
          ))}
        </div>
      </div>
    );
  }

  if (error || !summary) {
    return (
      <div className="enterprise-card p-6 max-w-xl mx-auto mt-6 space-y-3">
        <h2 className="text-base font-semibold text-ink">Unable to Connect to Placement Server</h2>
        <p className="text-xs text-ink-muted">
          {error || 'Administrative metrics are currently unavailable. Ensure the Spring Boot backend is running on port 8080.'}
        </p>
        <button type="button" onClick={loadSummary} className="btn-primary text-xs">
          <RefreshCw className="w-3.5 h-3.5" /> Retry Connection
        </button>
      </div>
    );
  }

  const kpis = [
    { label: 'Total Students', value: summary.totalStudents, icon: Users, tone: 'text-primary bg-primary/10' },
    { label: 'Scheduled Exams', value: summary.upcomingExaminations, icon: Calendar, tone: 'text-accent bg-accent/10' },
    { label: 'Ongoing Exams', value: summary.activeExaminations, icon: Activity, tone: 'text-secondary bg-secondary/10' },
    { label: 'Completed Exams', value: summary.completedExaminations, icon: CheckCircle2, tone: 'text-primary bg-primary/10' },
    { label: 'Flagged Incidents', value: summary.totalFlaggedIncidents, icon: AlertTriangle, tone: 'text-danger bg-red-500/10' }
  ];

  const quickActions = [
    { label: 'Master Sheet', to: '/admin/students', icon: Users, tone: 'text-primary bg-primary/10' },
    { label: 'Schedule Examination', to: '/admin/examinations', icon: ClipboardList, tone: 'text-secondary bg-secondary/10' },
    { label: 'Assessment Question Generator', to: '/admin/ai-generator', icon: Sparkles, tone: 'text-accent bg-accent/10' },
    { label: 'Violations & Reports', to: '/admin/violations', icon: FileWarning, tone: 'text-primary bg-primary/10' }
  ];

  return (
    <div className="space-y-6">
      <div className="enterprise-card p-5 flex flex-col sm:flex-row sm:items-center sm:justify-between gap-4">
        <div>
          <p className="text-xs font-semibold uppercase tracking-wider text-secondary">
            {getTimeGreeting()}, Officer
          </p>
          <h2 className="text-xl sm:text-2xl font-bold text-ink tracking-tight mt-0.5">
            University Placement &amp; Assessment Control Center
          </h2>
          <p className="text-xs sm:text-sm text-ink-muted mt-1">
            {summary.totalExaminations} configured assessments &bull; {summary.totalAttempts} examination attempts &bull;{' '}
            <span className="font-semibold text-ink">{summary.pendingViolationReviews} incidents awaiting review</span>
          </p>
        </div>
        <div className="flex flex-wrap gap-2.5 shrink-0">
          <Link to="/admin/examinations" className="btn-primary">
            Schedule Assessment
          </Link>
          <Link to="/admin/violations" className="btn-secondary">
            <FileWarning className="w-4 h-4" />
            Violations &amp; Reports
          </Link>
        </div>
      </div>

      {/* 5 KPI Statistic Cards */}
      <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-5 gap-4">
        {kpis.map((card) => (
          <StatCard
            key={card.label}
            label={card.label}
            value={card.value}
            icon={card.icon}
            tone={card.tone}
          />
        ))}
      </div>

      {/* Quick-Access Management Feature Cards */}
      <section className="enterprise-card p-4 sm:p-5">
        <div className="flex items-center justify-between mb-3">
          <h3 className="text-xs font-semibold uppercase tracking-wider text-ink-muted">
            Quick Management Tools
          </h3>
          <span className="text-[11px] text-ink-muted">Direct Workflows</span>
        </div>
        <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
          {quickActions.map((item) => {
            const Icon = item.icon;
            return (
              <Link
                key={item.label}
                to={item.to}
                className="enterprise-card-interactive p-3.5 flex flex-col items-start gap-2.5"
              >
                <div className={`w-9 h-9 rounded-lg flex items-center justify-center ${item.tone}`}>
                  <Icon className="w-4 h-4" />
                </div>
                <span className="text-xs font-semibold text-ink leading-snug">{item.label}</span>
              </Link>
            );
          })}
        </div>
      </section>

      {/* Upcoming Examination Cards & Recent Proctoring Activity Cards */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        <section className="enterprise-card p-5 space-y-3.5">
          <div className="flex items-center justify-between">
            <h3 className="text-sm font-semibold text-ink">Upcoming &amp; Active Examinations</h3>
            <Link to="/admin/examinations" className="text-xs font-semibold text-primary hover:underline">
              View All
            </Link>
          </div>
          {(summary.upcomingSchedule || []).length === 0 ? (
            <p className="text-xs text-ink-muted py-4">No active or scheduled examinations.</p>
          ) : (
            <div className="space-y-2.5">
              {summary.upcomingSchedule.map((e) => (
                <div key={e.id} className="p-3.5 rounded-lg bg-surface-alt border border-border flex items-center justify-between gap-3">
                  <div className="min-w-0">
                    <div className="flex items-center gap-2">
                      <span className="font-mono text-[11px] font-semibold text-primary">{e.examCode}</span>
                      <span className="text-[11px] text-ink-muted tabular-nums">{e.durationMinutes} min</span>
                    </div>
                    <p className="text-sm font-medium text-ink truncate mt-0.5">{e.title}</p>
                    <p className="text-[11px] text-ink-muted tabular-nums mt-0.5">
                      Starts: {new Date(e.startTime).toLocaleString()}
                    </p>
                  </div>
                  <StatusBadge status={e.status} />
                </div>
              ))}
            </div>
          )}
        </section>

        <section className="enterprise-card p-5 space-y-3.5">
          <div className="flex items-center justify-between">
            <h3 className="text-sm font-semibold text-ink">
              Recent Proctoring Activities ({summary.pendingViolationReviews} Pending)
            </h3>
            <Link to="/admin/violations" className="text-xs font-semibold text-primary hover:underline">
              Review Queue
            </Link>
          </div>
          {(summary.recentIncidents || []).length === 0 ? (
            <p className="text-xs text-ink-muted py-4">No pending proctoring activities.</p>
          ) : (
            <div className="space-y-2.5">
              {summary.recentIncidents.map((v) => (
                <div key={v.id} className="p-3.5 rounded-lg bg-surface-alt border border-border flex items-center justify-between gap-3">
                  <div className="min-w-0">
                    <p className="text-sm font-medium text-ink truncate">
                      {v.studentName} <span className="font-mono text-xs text-ink-muted">({v.studentCode})</span>
                    </p>
                    <p className="text-xs text-ink-muted truncate mt-0.5">
                      {v.violationType.replace(/_/g, ' ')} &bull; {v.examCode}
                    </p>
                  </div>
                  <StatusBadge status={v.reviewStatus} />
                </div>
              ))}
            </div>
          )}
        </section>
      </div>
    </div>
  );
}
