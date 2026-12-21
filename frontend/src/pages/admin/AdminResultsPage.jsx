import React, { Suspense, lazy, useEffect, useMemo, useState } from 'react';
import { Award, CheckCircle2, Eye, TrendingUp } from 'lucide-react';
import { api } from '../../api/client';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import TiltCard3D from '../../components/3d/TiltCard3D';
import StatCard3D from '../../components/3d/StatCard3D';
import SectionReveal3D from '../../components/3d/SectionReveal3D';
import Scene3DBanner from '../../components/3d/Scene3DBanner';

const FeatureScene3D = lazy(() => import('../../components/3d/FeatureScene3D'));

export default function AdminResultsPage() {
  const [results, setResults] = useState([]);
  const [exams, setExams] = useState([]);
  const [examFilter, setExamFilter] = useState('');
  const [loading, setLoading] = useState(true);

  const loadData = async () => {
    setLoading(true);
    try {
      const [rRes, eRes] = await Promise.all([
        api.get('/results', { params: examFilter ? { examinationId: examFilter } : {} }),
        api.get('/examinations')
      ]);
      setResults(rRes.data?.data || []);
      setExams(eRes.data?.data || []);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadData();
  }, [examFilter]);

  const togglePublication = async (r) => {
    const next = r.publicationStatus === 'PUBLISHED' ? 'PENDING' : 'PUBLISHED';
    await api.patch(`/results/${r.id}/publication?status=${next}`);
    loadData();
  };

  const stats = useMemo(() => {
    const total = results.length;
    const passed = results.filter((r) => r.passed).length;
    const published = results.filter((r) => r.publicationStatus === 'PUBLISHED').length;
    const avg = total > 0 ? Math.round(results.reduce((s, r) => s + Number(r.percentage || 0), 0) / total) : 0;
    return { total, passed, published, avg };
  }, [results]);

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Evaluation & Grading"
        title="Assessment Results Management"
        description="Review individual candidate performance and control official result publication visibility."
        actions={
          <select
            value={examFilter}
            onChange={(e) => setExamFilter(e.target.value)}
            className="enterprise-input w-auto min-w-[220px]"
          >
            <option value="">All Examinations</option>
            {exams.map((e) => (
              <option key={e.id} value={e.id}>{e.examCode} — {e.title}</option>
            ))}
          </select>
        }
      />

      <Scene3DBanner
        scene="admin-results"
        badge="3D Grading & Evaluation"
        title="Results & Publication Control"
        subtitle="Review candidate scores, pass/fail outcomes, and publish official placement transcripts."
      />

      <SectionReveal3D className="grid grid-cols-1 lg:grid-cols-12 gap-4 items-stretch">
        <TiltCard3D className="lg:col-span-4 glass-3d p-5 flex items-center justify-between gap-4" maxTilt={4}>
          <div>
            <p className="text-[11px] font-semibold uppercase tracking-wider text-accent">
              3D Evaluation Hub
            </p>
            <h3 className="text-base font-bold text-ink mt-1">Cohort Performance</h3>
            <p className="text-xs text-ink-muted mt-1">
              Control publication visibility and inspect candidate accuracy across drives.
            </p>
          </div>
          <div className="w-20 h-20 shrink-0">
            <Suspense fallback={null}>
              <FeatureScene3D variant="analytics-orb" className="w-20 h-20" />
            </Suspense>
          </div>
        </TiltCard3D>

        <div className="lg:col-span-8 grid grid-cols-2 sm:grid-cols-4 gap-3.5">
          <StatCard3D label="Evaluated" value={stats.total} icon={Award} tone="text-primary bg-primary/10" />
          <StatCard3D label="Passed" value={stats.passed} icon={CheckCircle2} tone="text-success bg-emerald-500/10" />
          <StatCard3D label="Published" value={stats.published} icon={Eye} tone="text-secondary bg-secondary/10" />
          <StatCard3D label="Average Score" value={stats.avg} suffix="%" icon={TrendingUp} tone="text-accent bg-accent/10" />
        </div>
      </SectionReveal3D>

      <div className="enterprise-table-wrap">
        <div className="overflow-x-auto">
          <table className="w-full text-sm text-left">
            <thead className="bg-surface-alt text-[11px] font-semibold uppercase tracking-wider text-ink-muted border-b border-border">
              <tr>
                <th className="px-4 py-3">Student</th>
                <th className="px-4 py-3">Branch</th>
                <th className="px-4 py-3">Examination</th>
                <th className="px-4 py-3">Correct / Total</th>
                <th className="px-4 py-3">Score</th>
                <th className="px-4 py-3">Outcome</th>
                <th className="px-4 py-3">Publication</th>
                <th className="px-4 py-3 text-right">Action</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-border">
              {loading ? (
                <tr><td colSpan={8} className="px-4 py-8 text-center text-ink-muted">Loading results...</td></tr>
              ) : results.length === 0 ? (
                <tr><td colSpan={8} className="px-4 py-8 text-center text-ink-muted">No evaluated results found.</td></tr>
              ) : (
                results.map((r) => (
                  <tr key={r.id} className="hover:bg-surface-alt/50 transition">
                    <td className="px-4 py-3">
                      <p className="font-medium text-ink">{r.studentName}</p>
                      <p className="text-xs font-mono text-ink-muted">{r.studentCode}</p>
                    </td>
                    <td className="px-4 py-3 text-xs">{r.branch}</td>
                    <td className="px-4 py-3 text-xs">
                      <p className="font-medium text-ink">{r.examCode}</p>
                      <p className="text-ink-muted truncate max-w-[180px]">{r.examinationTitle}</p>
                    </td>
                    <td className="px-4 py-3 text-xs tabular-nums">{r.correctAnswers} / {r.totalQuestions}</td>
                    <td className="px-4 py-3 font-semibold tabular-nums">
                      {r.obtainedMarks}/{r.totalMarks} ({r.percentage}%)
                    </td>
                    <td className="px-4 py-3"><StatusBadge status={r.passed ? 'PASS' : 'FAIL'} /></td>
                    <td className="px-4 py-3"><StatusBadge status={r.publicationStatus} /></td>
                    <td className="px-4 py-3 text-right">
                      <button type="button" onClick={() => togglePublication(r)} className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]">
                        {r.publicationStatus === 'PUBLISHED' ? 'Unpublish' : 'Publish'}
                      </button>
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
