import React, { Suspense, lazy, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  Activity,
  AlertTriangle,
  BarChart3,
  Calendar,
  CheckCircle2,
  ClipboardList,
  FileWarning,
  RefreshCw,
  Sparkles,
  Users
} from 'lucide-react';
import {
  Bar,
  BarChart,
  CartesianGrid,
  Legend,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis
} from 'recharts';
import { api } from '../../api/client';
import { useTheme } from '../../context/ThemeContext';
import StatusBadge from '../../components/StatusBadge';
import StatCard3D from '../../components/3d/StatCard3D';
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

export default function AdminDashboard() {
  const { activeColors } = useTheme();
  const [summary, setSummary] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const loadSummary = () => {
    setLoading(true);
    setError('');
    api
      .get('/admin/dashboard')
      .then((res) => setSummary(res.data?.data))
      .catch((err) => setError(err.message))
      .finally(() => setLoading(false));
  };

  useEffect(() => {
    loadSummary();
    const timer = setInterval(() => {
      api.get('/admin/dashboard').then((res) => setSummary(res.data?.data)).catch(() => {});
    }, 15000);
    return () => clearInterval(timer);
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
    { label: 'Add / Manage Students', to: '/admin/students', icon: Users, tone: 'text-primary bg-primary/10' },
    { label: 'Schedule Examination', to: '/admin/examinations', icon: ClipboardList, tone: 'text-secondary bg-secondary/10' },
    { label: 'AI Question Generator', to: '/admin/ai-generator', icon: Sparkles, tone: 'text-accent bg-accent/10' },
    { label: 'Live Monitoring', to: '/admin/monitoring', icon: Activity, tone: 'text-secondary bg-secondary/10' },
    { label: 'Violations & Reports', to: '/admin/violations', icon: FileWarning, tone: 'text-primary bg-primary/10' }
  ];

  return (
    <div className="space-y-6">
      <Scene3DBanner
        scene="admin-dashboard"
        badge="3D Placement Command Center"
        title="University Assessment Analytics"
        subtitle="Real-time overview of cohorts, active examinations, participation metrics, and proctoring alerts."
      />

      {/* 3D Welcome Banner Card */}
      <SectionReveal3D>
        <TiltCard3D className="glass-3d p-5 sm:p-6 flex flex-col lg:flex-row lg:items-center lg:justify-between gap-4" maxTilt={3}>
          <div className="flex items-center gap-4">
            <div className="hidden sm:block w-16 h-16 shrink-0">
              <Suspense fallback={null}>
                <FeatureScene3D variant="analytics-orb" className="w-16 h-16" />
              </Suspense>
            </div>
            <div>
              <p className="text-xs font-semibold uppercase tracking-wider text-secondary">
                {getTimeGreeting()}, Placement Officer
              </p>
              <h2 className="text-xl sm:text-2xl font-bold text-ink tracking-tight mt-0.5">
                University Placement &amp; Assessment Control Center
              </h2>
              <p className="text-xs sm:text-sm text-ink-muted mt-1">
                {summary.totalExaminations} configured assessments &bull; {summary.totalAttempts} candidate attempts &bull;{' '}
                <span className="font-semibold text-ink">{summary.pendingViolationReviews} alerts awaiting review</span>
              </p>
            </div>
          </div>
          <div className="flex flex-wrap gap-2.5 shrink-0">
            <Link to="/admin/examinations" className="btn-secondary">
              Schedule Assessment
            </Link>
            <Link to="/admin/monitoring" className="btn-primary">
              <Activity className="w-4 h-4" />
              Open Live Monitoring
            </Link>
          </div>
        </TiltCard3D>
      </SectionReveal3D>

      {/* 5 Animated 3D KPI Statistic Cards */}
      <SectionReveal3D delay={0.05} className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-5 gap-4">
        {kpis.map((card) => (
          <StatCard3D
            key={card.label}
            label={card.label}
            value={card.value}
            icon={card.icon}
            tone={card.tone}
          />
        ))}
      </SectionReveal3D>

      {/* Quick-Access Management Feature Cards */}
      <section className="enterprise-card p-4 sm:p-5">
        <div className="flex items-center justify-between mb-3">
          <h3 className="text-xs font-semibold uppercase tracking-wider text-ink-muted">
            Quick Management Tools
          </h3>
          <span className="text-[11px] text-ink-muted">Direct Workflows</span>
        </div>
        <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-5 gap-3">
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

      {/* Analytical Charts */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        <section className="enterprise-card p-5">
          <div className="mb-4">
            <h3 className="text-sm font-semibold text-ink flex items-center gap-2">
              <BarChart3 className="w-4 h-4 text-primary" />
              Examination Participation Analytics
            </h3>
            <p className="text-xs text-ink-muted">Eligible cohort vs. recorded candidate attempts</p>
          </div>
          <div className="h-64">
            <ResponsiveContainer width="100%" height="100%">
              <BarChart data={summary.participationStats || []} margin={{ top: 8, right: 12, left: -12, bottom: 0 }}>
                <CartesianGrid strokeDasharray="3 3" strokeOpacity={0.2} />
                <XAxis dataKey="examCode" tick={{ fontSize: 11 }} />
                <YAxis allowDecimals={false} tick={{ fontSize: 11 }} />
                <Tooltip />
                <Legend wrapperStyle={{ fontSize: 12 }} />
                <Bar dataKey="eligible" name="Eligible Cohort" fill={activeColors.primary} radius={[4, 4, 0, 0]} />
                <Bar dataKey="attempts" name="Recorded Attempts" fill={activeColors.secondary} radius={[4, 4, 0, 0]} />
              </BarChart>
            </ResponsiveContainer>
          </div>
        </section>

        <section className="enterprise-card p-5">
          <div className="mb-4">
            <h3 className="text-sm font-semibold text-ink flex items-center gap-2">
              <BarChart3 className="w-4 h-4 text-accent" />
              Student Performance by Branch
            </h3>
            <p className="text-xs text-ink-muted">Average assessment percentage across academic departments</p>
          </div>
          <div className="h-64">
            <ResponsiveContainer width="100%" height="100%">
              <BarChart data={summary.performanceByDepartment || []} margin={{ top: 8, right: 12, left: -12, bottom: 0 }}>
                <CartesianGrid strokeDasharray="3 3" strokeOpacity={0.2} />
                <XAxis dataKey="branch" tick={{ fontSize: 10 }} />
                <YAxis domain={[0, 100]} tick={{ fontSize: 11 }} unit="%" />
                <Tooltip />
                <Legend wrapperStyle={{ fontSize: 12 }} />
                <Bar dataKey="averagePercentage" name="Average Score (%)" fill={activeColors.accent} radius={[4, 4, 0, 0]} />
              </BarChart>
            </ResponsiveContainer>
          </div>
        </section>
      </div>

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
            <p className="text-xs text-ink-muted py-4">No recent proctoring incidents.</p>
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
