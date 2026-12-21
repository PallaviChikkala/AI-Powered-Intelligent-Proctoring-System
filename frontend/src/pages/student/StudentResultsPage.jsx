import React, { Suspense, lazy, useEffect, useMemo, useState } from 'react';
import { Award, BarChart3, CheckCircle2, Printer, TrendingUp } from 'lucide-react';
import { Bar, BarChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import { api } from '../../api/client';
import { usePortal } from '../../context/PortalContext';
import { useTheme } from '../../context/ThemeContext';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import TiltCard3D from '../../components/3d/TiltCard3D';
import StatCard3D from '../../components/3d/StatCard3D';
import SectionReveal3D from '../../components/3d/SectionReveal3D';
import Scene3DBanner from '../../components/3d/Scene3DBanner';

const FeatureScene3D = lazy(() => import('../../components/3d/FeatureScene3D'));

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
    () => results.filter((r) => r.publicationStatus === 'PUBLISHED'),
    [results]
  );

  const avgPct = useMemo(() => {
    if (published.length === 0) return 0;
    return Math.round(published.reduce((sum, r) => sum + Number(r.percentage || 0), 0) / published.length);
  }, [published]);

  const highestPct = useMemo(() => {
    if (published.length === 0) return 0;
    return Math.round(Math.max(...published.map((r) => Number(r.percentage || 0))));
  }, [published]);

  const passedCount = useMemo(() => published.filter((r) => r.passed).length, [published]);

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Academic Transcript"
        title="Examination Results"
        description="Official marks, accuracy breakdown, and 3D performance analytics for your placement assessments."
        actions={
          <button type="button" onClick={() => window.print()} className="btn-secondary text-xs">
            <Printer className="w-3.5 h-3.5" /> Print Transcript
          </button>
        }
      />

      <Scene3DBanner
        scene="student-results"
        badge="3D Performance Studio"
        title="Academic Score & Achievement"
        subtitle="Visualizing your published placement scores, accuracy, and pass status."
      />

      {/* 3D Summary KPIs + 3D Analytics Visual */}
      <SectionReveal3D className="grid grid-cols-1 lg:grid-cols-12 gap-4 items-stretch">
        <TiltCard3D className="lg:col-span-4 glass-3d p-5 flex items-center justify-between gap-4" maxTilt={4}>
          <div>
            <p className="text-[11px] font-semibold uppercase tracking-wider text-accent">
              Performance Summary
            </p>
            <h3 className="text-base font-bold text-ink mt-1">Assessment Analytics</h3>
            <p className="text-xs text-ink-muted mt-1">
              {published.length} published out of {results.length} recorded assessments.
            </p>
          </div>
          <div className="w-20 h-20 shrink-0">
            <Suspense fallback={null}>
              <FeatureScene3D variant="analytics-orb" className="w-20 h-20" />
            </Suspense>
          </div>
        </TiltCard3D>

        <div className="lg:col-span-8 grid grid-cols-2 sm:grid-cols-4 gap-3.5">
          <StatCard3D label="Total Results" value={results.length} icon={Award} tone="text-primary bg-primary/10" />
          <StatCard3D label="Passed" value={passedCount} icon={CheckCircle2} tone="text-success bg-emerald-500/10" />
          <StatCard3D label="Average Score" value={avgPct} suffix="%" icon={TrendingUp} tone="text-secondary bg-secondary/10" />
          <StatCard3D label="Highest Score" value={highestPct} suffix="%" icon={BarChart3} tone="text-accent bg-accent/10" />
        </div>
      </SectionReveal3D>

      {/* Performance Chart */}
      {published.length > 0 && (
        <SectionReveal3D>
          <TiltCard3D className="p-5" maxTilt={2}>
            <h3 className="text-sm font-semibold text-ink mb-1">Score Distribution (%)</h3>
            <p className="text-xs text-ink-muted mb-4">Published examination percentage breakdown</p>
            <div className="h-56">
              <ResponsiveContainer width="100%" height="100%">
                <BarChart data={published} margin={{ top: 8, right: 12, left: -12, bottom: 0 }}>
                  <CartesianGrid strokeDasharray="3 3" strokeOpacity={0.2} />
                  <XAxis dataKey="examCode" tick={{ fontSize: 11 }} />
                  <YAxis domain={[0, 100]} tick={{ fontSize: 11 }} unit="%" />
                  <Tooltip />
                  <Bar dataKey="percentage" name="Score (%)" fill={activeColors.primary} radius={[6, 6, 0, 0]} />
                </BarChart>
              </ResponsiveContainer>
            </div>
          </TiltCard3D>
        </SectionReveal3D>
      )}

      {/* 3D Result Cards */}
      {loading ? (
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          {[1, 2].map((i) => (
            <div key={i} className="enterprise-card p-5 h-40 animate-pulse" />
          ))}
        </div>
      ) : results.length === 0 ? (
        <TiltCard3D className="p-10 text-center text-sm text-ink-muted" maxTilt={2}>
          No examination results found.
        </TiltCard3D>
      ) : (
        <SectionReveal3D className="grid grid-cols-1 md:grid-cols-2 gap-4">
          {results.map((r) => {
            const isPublished = r.publicationStatus === 'PUBLISHED';
            return (
              <TiltCard3D key={r.id} className="p-5 space-y-3.5" maxTilt={5}>
                <div className="flex items-start justify-between gap-2">
                  <div>
                    <span className="font-mono text-xs font-semibold px-2 py-0.5 rounded bg-primary/10 text-primary">
                      {r.examCode}
                    </span>
                    <h3 className="text-base font-bold text-ink mt-1">{r.examinationTitle}</h3>
                  </div>
                  <div className="flex items-center gap-1.5">
                    <StatusBadge status={r.publicationStatus} />
                    {isPublished ? (
                      <StatusBadge status={r.passed ? 'PASS' : 'FAIL'} />
                    ) : (
                      <StatusBadge status="PENDING" />
                    )}
                  </div>
                </div>

                <div className="grid grid-cols-3 gap-2 p-3 rounded-xl bg-surface-alt/70 border border-border text-xs tabular-nums">
                  <div>
                    <span className="text-[10px] uppercase text-ink-muted block">Answered</span>
                    <strong className="text-ink">{r.answeredQuestions}/{r.totalQuestions}</strong>
                  </div>
                  <div>
                    <span className="text-[10px] uppercase text-ink-muted block">Correct</span>
                    <strong className="text-ink">{r.correctAnswers}</strong>
                  </div>
                  <div>
                    <span className="text-[10px] uppercase text-ink-muted block">Marks</span>
                    <strong className="text-ink">
                      {isPublished ? `${r.obtainedMarks}/${r.totalMarks}` : 'Withheld'}
                    </strong>
                  </div>
                </div>

                {isPublished && (
                  <div>
                    <div className="flex items-center justify-between text-xs mb-1">
                      <span className="text-ink-muted">Overall Percentage</span>
                      <span className="font-bold text-ink tabular-nums">{r.percentage}%</span>
                    </div>
                    <div className="w-full h-2 rounded-full bg-surface-alt border border-border overflow-hidden">
                      <div
                        className="h-full transition-all duration-500"
                        style={{
                          width: `${Math.min(100, Number(r.percentage || 0))}%`,
                          backgroundColor: r.passed ? activeColors.secondary : activeColors.accent
                        }}
                      />
                    </div>
                  </div>
                )}
              </TiltCard3D>
            );
          })}
        </SectionReveal3D>
      )}
    </div>
  );
}
