import React, { useEffect, useMemo, useState } from 'react';
import { AlertTriangle, CheckCircle2, Clock, History, Search, ShieldCheck } from 'lucide-react';
import { api } from '../../api/client';
import { usePortal } from '../../context/PortalContext';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import SubmissionSummaryCard from '../../components/SubmissionSummaryCard';
import StatCard from '../../components/StatCard';

export default function StudentHistoryPage() {
  const { selectedStudentId } = usePortal();
  const [history, setHistory] = useState([]);
  const [loading, setLoading] = useState(true);
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState('ALL');

  useEffect(() => {
    if (!selectedStudentId) return;
    setLoading(true);
    api
      .get(`/students/${selectedStudentId}/history`)
      .then((res) => setHistory(res.data?.data || []))
      .finally(() => setLoading(false));
  }, [selectedStudentId]);

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    return history.filter((h) => {
      const matchStatus = statusFilter === 'ALL' || h.status === statusFilter;
      const matchSearch =
        !q ||
        h.examCode?.toLowerCase().includes(q) ||
        h.examinationTitle?.toLowerCase().includes(q);
      return matchStatus && matchSearch;
    });
  }, [history, search, statusFilter]);

  const stats = useMemo(
    () => ({
      total: history.length,
      submitted: history.filter((h) => ['SUBMITTED', 'AUTO_SUBMITTED', 'TERMINATED'].includes(String(h.status || '').toUpperCase())).length,
      lowRisk: history.filter((h) => h.riskLevel === 'LOW').length,
      alerts: history.reduce((acc, h) => acc + (h.violationCount || 0), 0)
    }),
    [history]
  );

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Candidate Audit Log"
        title="Examination History"
        description="Complete audit trail of placement examination attempts, timestamps, and proctoring integrity review statuses."
      />

      {/* History KPIs */}
      <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
        <StatCard label="Total Attempts" value={stats.total} icon={History} tone="text-primary bg-primary/10" />
        <StatCard label="Completed" value={stats.submitted} icon={CheckCircle2} tone="text-success bg-emerald-500/10" />
        <StatCard label="Clean Sessions" value={stats.lowRisk} icon={ShieldCheck} tone="text-secondary bg-secondary/10" />
        <StatCard label="Total Alerts" value={stats.alerts} icon={AlertTriangle} tone="text-warning bg-amber-500/10" />
      </div>

      {/* Search & Filter */}
      <div className="enterprise-card p-4 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
        <div className="flex flex-wrap gap-1.5">
          {['ALL', 'SUBMITTED', 'IN_PROGRESS', 'AUTO_SUBMITTED', 'TERMINATED'].map((st) => (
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
              {st === 'ALL' ? 'All Attempts' : st.replace(/_/g, ' ')}
            </button>
          ))}
        </div>
        <div className="relative sm:w-72">
          <Search className="w-4 h-4 text-ink-muted absolute left-3 top-1/2 -translate-y-1/2" />
          <input
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Filter by exam code or title..."
            className="enterprise-input pl-9 text-xs"
          />
        </div>
      </div>

      {/* Attempt Cards */}
      {loading ? (
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          {[1, 2].map((i) => (
            <div key={i} className="enterprise-card p-5 h-36 animate-pulse" />
          ))}
        </div>
      ) : filtered.length === 0 ? (
        <div className="enterprise-card p-10 text-center text-sm text-ink-muted">
          No examination attempts recorded for the current filter.
        </div>
      ) : (
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          {filtered.map((h) => (
            <div key={h.attemptId} className="enterprise-card p-5 space-y-3">
              <div className="flex items-start justify-between gap-2">
                <div>
                  <div className="flex items-center gap-2">
                    <span className="font-mono text-xs font-semibold px-2 py-0.5 rounded bg-primary/10 text-primary">
                      {h.examCode}
                    </span>
                    <span className="text-xs text-ink-muted font-medium">Attempt #{h.attemptNumber}</span>
                  </div>
                  <h3 className="text-base font-bold text-ink mt-1">{h.examinationTitle}</h3>
                </div>
                <StatusBadge status={h.status} />
              </div>

              <div className="grid grid-cols-2 gap-2.5 p-3 rounded-xl bg-surface-alt/70 border border-border text-xs tabular-nums">
                <div>
                  <span className="text-[10px] uppercase text-ink-muted block">Started</span>
                  <span className="font-medium text-ink inline-flex items-center gap-1 mt-0.5">
                    <Clock className="w-3 h-3 text-secondary" />
                    {new Date(h.startedAt).toLocaleString()}
                  </span>
                </div>
                <div>
                  <span className="text-[10px] uppercase text-ink-muted block">Submitted</span>
                  <span className="font-medium text-ink mt-0.5 block">
                    {h.submittedAt ? new Date(h.submittedAt).toLocaleString() : 'In Progress'}
                  </span>
                </div>
              </div>

              <div className="flex items-center justify-between pt-1 text-xs">
                <span className="text-ink-muted">
                  Proctoring Alerts: <strong className="text-ink tabular-nums">{h.violationCount}</strong>
                </span>
                <div className="flex items-center gap-2">
                  <span className="text-ink-muted">Risk:</span>
                  <StatusBadge status={h.riskLevel} />
                </div>
              </div>

              {['SUBMITTED', 'AUTO_SUBMITTED', 'TERMINATED'].includes(String(h.status || '').toUpperCase()) && (
                <SubmissionSummaryCard
                  status={h.status}
                  submissionReason={h.submissionReason}
                  submissionSummaryMessage={h.submissionSummaryMessage}
                  violationCount={h.violationCount}
                  maxWarnings={h.maxWarnings || 5}
                  submittedAt={h.submittedAt}
                  violationBreakdown={h.violationBreakdown}
                  violationTimeline={h.violationTimeline}
                  compact={h.status === 'SUBMITTED'}
                  hideTechnicalDetails={true}
                />
              )}
            </div>
          ))}
        </div>
      )}
    </div>
  );
}
