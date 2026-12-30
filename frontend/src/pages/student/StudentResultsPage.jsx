import React, { useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { Award, FileText, TrendingUp } from 'lucide-react';
import {
  CartesianGrid,
  Line,
  LineChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis
} from 'recharts';
import { api } from '../../api/client';
import { usePortal } from '../../context/PortalContext';
import { useTheme } from '../../context/ThemeContext';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import StatCard from '../../components/StatCard';

function computePercentage(obtained, total, fallback = 0) {
  const tot = Number(total);
  if (Number.isFinite(tot) && tot > 0) {
    return Number(((Number(obtained || 0) / tot) * 100).toFixed(2));
  }
  const fb = Number(fallback);
  return Number.isFinite(fb) ? Number(fb.toFixed(2)) : 0;
}

function formatPct(value) {
  const num = Number(value || 0);
  return Number.isInteger(num) ? `${num}%` : `${num.toFixed(2).replace(/\.?0+$/, '')}%`;
}

function formatShortDate(raw) {
  if (!raw) return '';
  const d = new Date(raw);
  if (Number.isNaN(d.getTime())) return '';
  return d.toLocaleDateString(undefined, { day: '2-digit', month: 'short', year: 'numeric' });
}

function CustomResultTooltip({ active, payload }) {
  if (!active || !payload || !payload.length) return null;
  const item = payload[0]?.payload;
  if (!item) return null;
  return (
    <div className="enterprise-card p-3 text-xs space-y-1 shadow-lg">
      <p className="font-semibold text-ink">{item.examinationTitle || item.examCode}</p>
      {item.examDateLabel && <p className="text-ink-muted">Date: {item.examDateLabel}</p>}
      <p className="text-ink font-medium tabular-nums">
        Marks: {item.obtainedMarks}/{item.totalMarks} ({formatPct(item.computedPercentage)})
      </p>
    </div>
  );
}

export default function StudentResultsPage() {
  const { selectedStudentId } = usePortal();
  const { activeColors } = useTheme();
  const [results, setResults] = useState([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    if (!selectedStudentId) return;
    setLoading(true);
    api
      .get(`/results/student/${selectedStudentId}`)
      .then((res) => setResults(res.data?.data || []))
      .finally(() => setLoading(false));
  }, [selectedStudentId]);

  const published = useMemo(
    () =>
      results
        .filter((r) => r.publicationStatus === 'PUBLISHED')
        .map((r) => {
          const tsRaw = r.submittedAt || r.evaluatedAt || r.publishedAt || null;
          const tsMs = tsRaw ? new Date(tsRaw).getTime() : 0;
          const fullName = r.examinationTitle || r.examCode || `Exam ${r.id}`;
          return {
            ...r,
            sortMs: Number.isFinite(tsMs) ? tsMs : 0,
            examDateLabel: formatShortDate(tsRaw),
            chartLabel: fullName.length > 20 ? `${fullName.slice(0, 20)}…` : fullName,
            computedPercentage: computePercentage(r.obtainedMarks, r.totalMarks, r.percentage)
          };
        })
        .sort((a, b) => a.sortMs - b.sortMs || (a.id || 0) - (b.id || 0)),
    [results]
  );

  const avgPct = useMemo(() => {
    if (published.length === 0) return 0;
    return Math.round(published.reduce((sum, r) => sum + r.computedPercentage, 0) / published.length);
  }, [published]);

  const highestPct = useMemo(() => {
    if (published.length === 0) return 0;
    return Math.round(Math.max(...published.map((r) => r.computedPercentage)));
  }, [published]);

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Academic Performance"
        title="Examination Results"
        description="Official marks, percentages, and chronological performance trend for your placement assessments."
      />

      {/* Summary KPIs */}
      <div className="grid grid-cols-1 sm:grid-cols-3 gap-3.5">
        <StatCard label="Total Results" value={results.length} icon={Award} tone="text-primary bg-primary/10" />
        <StatCard label="Average Score" value={avgPct} suffix="%" icon={TrendingUp} tone="text-secondary bg-secondary/10" />
        <StatCard label="Highest Score" value={highestPct} suffix="%" icon={Award} tone="text-accent bg-accent/10" />
      </div>

      {/* Chronological Performance Line Chart */}
      <div className="enterprise-card p-5">
        <h3 className="text-sm font-semibold text-ink mb-1">Performance Trend (%)</h3>
        <p className="text-xs text-ink-muted mb-4">Published examination percentage scores in chronological order</p>
        {published.length === 0 ? (
          <div className="h-44 flex items-center justify-center rounded-lg bg-surface-alt/60 border border-border text-xs text-ink-muted">
            No published examination results available to plot yet.
          </div>
        ) : (
          <div className="h-64">
            <ResponsiveContainer width="100%" height="100%">
              <LineChart data={published} margin={{ top: 10, right: 20, left: -8, bottom: 8 }}>
                <CartesianGrid strokeDasharray="3 3" strokeOpacity={0.22} />
                <XAxis dataKey="chartLabel" tick={{ fontSize: 11 }} interval={0} />
                <YAxis domain={[0, 100]} tick={{ fontSize: 11 }} unit="%" />
                <Tooltip content={<CustomResultTooltip />} />
                <Line
                  type="linear"
                  dataKey="computedPercentage"
                  name="Percentage (%)"
                  stroke={activeColors.primary}
                  strokeWidth={2.5}
                  connectNulls
                  dot={{ r: 5, fill: activeColors.primary, strokeWidth: 2, stroke: '#ffffff' }}
                  activeDot={{ r: 7 }}
                />
              </LineChart>
            </ResponsiveContainer>
          </div>
        )}
      </div>

      {/* Detailed Result Cards */}
      {loading ? (
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          {[1, 2].map((i) => (
            <div key={i} className="enterprise-card p-5 h-40 animate-pulse" />
          ))}
        </div>
      ) : results.length === 0 ? (
        <div className="enterprise-card p-10 text-center text-sm text-ink-muted">
          No examination results found.
        </div>
      ) : (
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          {results.map((r) => {
            const isPublished = r.publicationStatus === 'PUBLISHED';
            const pct = computePercentage(r.obtainedMarks, r.totalMarks, r.percentage);
            const totalQ = Number(r.totalQuestions ?? 0);
            const answeredQ = Number(r.answeredQuestions ?? 0);
            const correctQ = Number(r.correctAnswers ?? 0);
            const pendingSubj = Number(r.pendingSubjectiveCount ?? 0);
            const incorrectQ =
              r.incorrectAnswers != null
                ? Number(r.incorrectAnswers)
                : Math.max(0, answeredQ - correctQ - pendingSubj);
            const unansweredQ =
              r.unansweredQuestions != null
                ? Number(r.unansweredQuestions)
                : Math.max(0, totalQ - answeredQ);
            const isAutoSubmitted = r.attemptStatus === 'AUTO_SUBMITTED';
            const hasPendingSubj = pendingSubj > 0 || r.evaluationStatus === 'PENDING_EVALUATION';
            return (
              <div key={r.id} className="enterprise-card p-5 space-y-3.5">
                <div className="flex items-start justify-between gap-2">
                  <div className="min-w-0">
                    <span className="font-mono text-xs font-semibold px-2 py-0.5 rounded bg-primary/10 text-primary">
                      {r.examCode}
                    </span>
                    <h3 className="text-base font-bold text-ink mt-1">{r.examinationTitle}</h3>
                    {r.attemptStatus && (
                      <p className="text-[11px] text-ink-muted mt-0.5">
                        {isAutoSubmitted ? 'Automatically Submitted' : 'Submitted'}
                        {r.submissionSummaryMessage ? ` — ${r.submissionSummaryMessage}` : ''}
                      </p>
                    )}
                  </div>
                  <div className="flex flex-col items-end gap-1 shrink-0">
                    <StatusBadge status={r.publicationStatus} />
                    {isPublished && hasPendingSubj && (
                      <span className="text-[10px] font-semibold px-2 py-0.5 rounded-full bg-amber-500/15 text-amber-700 dark:text-amber-300 border border-amber-400/40">
                        Subjective Pending ({pendingSubj})
                      </span>
                    )}
                  </div>
                </div>

                <div className="grid grid-cols-2 sm:grid-cols-4 gap-2 p-3 rounded-xl bg-surface-alt/70 border border-border text-xs tabular-nums">
                  <div>
                    <span className="text-[10px] uppercase text-ink-muted block">Marks</span>
                    <strong className="text-ink text-sm">
                      {isPublished ? `${r.obtainedMarks}/${r.totalMarks}` : 'Pending'}
                    </strong>
                  </div>
                  <div>
                    <span className="text-[10px] uppercase text-ink-muted block">Percentage</span>
                    <strong className="text-ink text-sm">
                      {isPublished ? formatPct(pct) : 'Pending'}
                    </strong>
                  </div>
                  <div>
                    <span className="text-[10px] uppercase text-ink-muted block">Correct</span>
                    <strong className="text-emerald-700 dark:text-emerald-400 text-sm">
                      {isPublished ? correctQ : '—'}
                    </strong>
                  </div>
                  <div>
                    <span className="text-[10px] uppercase text-ink-muted block">Incorrect</span>
                    <strong className="text-rose-700 dark:text-rose-400 text-sm">
                      {isPublished ? incorrectQ : '—'}
                    </strong>
                  </div>
                </div>

                {isPublished && (
                  <div className="space-y-3">
                    <div className="flex flex-wrap items-center justify-between gap-2 text-[11px] text-ink-muted tabular-nums">
                      <span>
                        Answered: <strong className="text-ink">{answeredQ}/{totalQ}</strong>
                        {' · '}
                        Unanswered: <strong className="text-ink">{unansweredQ}</strong>
                      </span>
                      {hasPendingSubj ? (
                        <span className="font-semibold text-amber-700 dark:text-amber-300">
                          Partial score (subjective grading pending)
                        </span>
                      ) : r.passed != null ? (
                        <span className={`font-semibold ${r.passed ? 'text-emerald-700 dark:text-emerald-400' : 'text-rose-700 dark:text-rose-400'}`}>
                          {r.passed ? 'PASS' : 'FAIL'}
                        </span>
                      ) : null}
                    </div>
                    <div>
                      <div className="flex items-center justify-between text-xs mb-1">
                        <span className="text-ink-muted">Score Progress</span>
                        <span className="font-bold text-ink tabular-nums">{formatPct(pct)}</span>
                      </div>
                      <div className="w-full h-2 rounded-full bg-surface-alt border border-border overflow-hidden">
                        <div
                          className="h-full transition-all duration-500"
                          style={{
                            width: `${Math.min(100, Math.max(0, pct))}%`,
                            backgroundColor: activeColors.primary
                          }}
                        />
                      </div>
                    </div>
                    <div className="pt-1 flex justify-end">
                      <Link
                        to={`/student/results/${r.id}/review`}
                        className="btn-primary text-xs py-1.5 px-3 min-h-[34px]"
                      >
                        <FileText className="w-3.5 h-3.5" />
                        Review Answers
                      </Link>
                    </div>
                  </div>
                )}
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}
