import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  Bar,
  BarChart,
  CartesianGrid,
  Cell,
  LabelList,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis
} from 'recharts';
import { Download, FileSpreadsheet, Filter, RotateCcw } from 'lucide-react';
import { api } from '../../api/client';

const SCORE_RANGES = [
  { value: 'ALL', label: 'All Score Ranges' },
  { value: '90-100', label: '90–100%' },
  { value: '80-89.99', label: '80–89%' },
  { value: '70-79.99', label: '70–79%' },
  { value: '60-69.99', label: '60–69%' },
  { value: 'BELOW_60', label: 'Below 60%' }
];

const BRACKETS = [
  { key: 'range90To100', label: '90–100%', color: '#059669' },
  { key: 'range80To89', label: '80–89%', color: '#0d9488' },
  { key: 'range70To79', label: '70–79%', color: '#d97706' },
  { key: 'range60To69', label: '60–69%', color: '#ea580c' },
  { key: 'below60', label: 'Below 60%', color: '#dc2626' }
];

function pct(count, total) {
  if (!total || total <= 0) return 0;
  return Number(((count / total) * 100).toFixed(1));
}

function ScoreDistributionTooltip({ active, payload }) {
  if (!active || !payload || !payload.length) return null;
  const d = payload[0]?.payload;
  if (!d) return null;
  return (
    <div className="enterprise-card px-3 py-2 text-xs shadow-lg space-y-0.5">
      <p className="font-semibold text-ink">{d.range}</p>
      <p className="text-ink tabular-nums">
        Percentage: <strong>{d.percentage.toFixed(1)}%</strong>
      </p>
      <p className="text-ink-muted tabular-nums">
        Students: {d.count} of {d.total}
      </p>
    </div>
  );
}

function DeptComparisonTooltip({ active, payload }) {
  if (!active || !payload || !payload.length) return null;
  const d = payload[0]?.payload;
  if (!d) return null;
  return (
    <div className="enterprise-card px-3 py-2 text-xs shadow-lg space-y-0.5">
      <p className="font-semibold text-ink">Department: {d.department}</p>
      <p className="text-ink tabular-nums">
        Average Marks: <strong>{d.average.toFixed(2)}%</strong>
      </p>
      <p className="text-ink-muted tabular-nums">
        Highest: {d.highest.toFixed(1)}% · Lowest: {d.lowest.toFixed(1)}%
      </p>
      <p className="text-ink-muted tabular-nums">
        Pass Rate: {d.passRate.toFixed(1)}% · Evaluated: {d.count}
      </p>
    </div>
  );
}

export default function ResultsAnalyticsPanel({
  examinationId,
  exams = [],
  onExamChange,
  onResetExam
}) {
  const [department, setDepartment] = useState('ALL');
  const [batch, setBatch] = useState('ALL');
  const [scoreRange, setScoreRange] = useState('ALL');
  const [analytics, setAnalytics] = useState(null);
  const [loading, setLoading] = useState(true);
  const [downloading, setDownloading] = useState('');
  const [error, setError] = useState('');
  const requestSeqRef = useRef(0);

  const selectedExam = useMemo(
    () => exams.find((e) => String(e.id) === String(examinationId)) || null,
    [exams, examinationId]
  );

  const fetchAnalytics = async () => {
    const seq = ++requestSeqRef.current;
    setLoading(true);
    setError('');
    try {
      const params = {};
      if (examinationId) params.examinationId = examinationId;
      if (department && department !== 'ALL') params.department = department;
      if (batch && batch !== 'ALL') params.batch = batch;
      if (scoreRange && scoreRange !== 'ALL') params.scoreRange = scoreRange;
      const res = await api.get('/results/analytics', { params });
      if (seq !== requestSeqRef.current) return;
      setAnalytics(res.data?.data || null);
    } catch (err) {
      if (seq !== requestSeqRef.current) return;
      setError(err.message || 'Failed to load performance analytics.');
    } finally {
      if (seq === requestSeqRef.current) {
        setLoading(false);
      }
    }
  };

  useEffect(() => {
    fetchAnalytics();
    return () => {
      requestSeqRef.current += 1;
    };
  }, [examinationId, department, batch, scoreRange]);

  const hasActiveFilters = Boolean(
    examinationId || department !== 'ALL' || batch !== 'ALL' || scoreRange !== 'ALL'
  );

  const handleResetFilters = () => {
    setDepartment('ALL');
    setBatch('ALL');
    setScoreRange('ALL');
    if (onResetExam) onResetExam();
  };

  const handleExport = async (kind, scope = 'filtered') => {
    const endpoint = kind === 'excel' ? '/results/export/excel' : '/results/export/pdf';
    const ext = kind === 'excel' ? 'xlsx' : 'pdf';
    const busyKey = `${scope}-${kind}`;
    setDownloading(busyKey);
    setError('');
    try {
      const params = {};
      if (scope === 'filtered') {
        if (examinationId) params.examinationId = examinationId;
        if (department && department !== 'ALL') params.department = department;
        if (batch && batch !== 'ALL') params.batch = batch;
        if (scoreRange && scoreRange !== 'ALL') params.scoreRange = scoreRange;
      }
      const res = await api.get(endpoint, { params, responseType: 'blob' });
      const disposition = res.headers?.['content-disposition'] || '';
      const match = disposition.match(/filename="?([^"]+)"?/i);
      const fallbackName =
        scope === 'all'
          ? `NEXA_All_Examinations_Analytics.${ext}`
          : selectedExam
          ? `${selectedExam.examCode}_Filtered_Analytics.${ext}`
          : `NEXA_Filtered_Analytics.${ext}`;
      const filename = match?.[1] || fallbackName;
      const blobUrl = URL.createObjectURL(res.data);
      const a = document.createElement('a');
      a.href = blobUrl;
      a.download = filename;
      document.body.appendChild(a);
      a.click();
      a.remove();
      setTimeout(() => URL.revokeObjectURL(blobUrl), 2000);
    } catch (err) {
      setError(err.message || `Failed to download ${kind.toUpperCase()} report.`);
    } finally {
      setDownloading('');
    }
  };

  const overallBucket = analytics?.overallBucket || null;
  const activeDistributionBucket =
    department === 'ALL'
      ? overallBucket
      : (analytics?.departmentBuckets || []).find(
          (b) => b.department?.toLowerCase() === department.toLowerCase()
        ) || null;
  const distributionChartData = useMemo(() => {
    if (!activeDistributionBucket) return [];
    const total = activeDistributionBucket.total || 0;
    return BRACKETS.map((b) => {
      const count = activeDistributionBucket[b.key] ?? 0;
      return {
        range: b.label,
        percentage: pct(count, total),
        count,
        total,
        color: b.color
      };
    });
  }, [activeDistributionBucket]);
  const deptComparisonData = useMemo(
    () =>
      (analytics?.departmentSummaries || []).map((ds) => ({
        department: ds.department,
        average: Number(ds.averagePercentage || 0),
        highest: Number(ds.highestPercentage || 0),
        lowest: Number(ds.lowestPercentage || 0),
        passRate: Number(ds.passRate || 0),
        count: ds.appearedCount || 0
      })),
    [analytics]
  );

  const totalEvaluated = analytics?.evaluatedCount ?? analytics?.totalStudents ?? 0;
  const availableDepts = analytics?.availableDepartments || [];
  const availableBatches = analytics?.availableBatches || [];

  return (
    <div className="space-y-5">
      {/* 4 Working Dropdown Filters + Export */}
      <div className="enterprise-card p-4 space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex flex-wrap items-center gap-2.5">
            <span className="inline-flex items-center gap-1.5 text-xs font-semibold text-ink-muted mr-1">
              <Filter className="w-3.5 h-3.5" /> Filters
            </span>

            <select
              value={department}
              onChange={(e) => setDepartment(e.target.value)}
              aria-label="Filter by department"
              className="enterprise-input w-auto min-w-[155px] text-xs py-1.5"
            >
              <option value="ALL">All Departments</option>
              {availableDepts.map((d) => (
                <option key={d} value={d}>{d}</option>
              ))}
            </select>

            <select
              value={batch}
              onChange={(e) => setBatch(e.target.value)}
              aria-label="Filter by batch or academic year"
              className="enterprise-input w-auto min-w-[155px] text-xs py-1.5"
            >
              <option value="ALL">All Batches / Years</option>
              {availableBatches.map((b) => (
                <option key={b} value={b}>{b}</option>
              ))}
            </select>

            <select
              value={examinationId || ''}
              onChange={(e) => onExamChange?.(e.target.value)}
              aria-label="Filter by examination"
              className="enterprise-input w-auto min-w-[200px] text-xs py-1.5"
            >
              <option value="">All Examinations</option>
              {exams.map((ex) => (
                <option key={ex.id} value={ex.id}>
                  {ex.examCode} — {ex.title}
                </option>
              ))}
            </select>

            <select
              value={scoreRange}
              onChange={(e) => setScoreRange(e.target.value)}
              aria-label="Filter by score range"
              className="enterprise-input w-auto min-w-[155px] text-xs py-1.5"
            >
              {SCORE_RANGES.map((sr) => (
                <option key={sr.value} value={sr.value}>{sr.label}</option>
              ))}
            </select>

            {hasActiveFilters && (
              <button
                type="button"
                onClick={handleResetFilters}
                className="btn-secondary text-xs py-1.5 px-2.5"
              >
                <RotateCcw className="w-3.5 h-3.5" /> Reset Filters
              </button>
            )}
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <div className="inline-flex items-center gap-1 rounded-lg border border-border bg-surface-alt/50 p-1">
              <span className="text-[11px] font-semibold text-ink-muted px-1.5">Filtered:</span>
              <button
                type="button"
                disabled={Boolean(downloading) || totalEvaluated === 0}
                onClick={() => handleExport('excel', 'filtered')}
                className="btn-secondary text-xs py-1 px-2.5 disabled:opacity-50"
              >
                <FileSpreadsheet className="w-3.5 h-3.5" />
                {downloading === 'filtered-excel' ? '...' : 'Excel'}
              </button>
              <button
                type="button"
                disabled={Boolean(downloading) || totalEvaluated === 0}
                onClick={() => handleExport('pdf', 'filtered')}
                className="btn-primary text-xs py-1 px-2.5 disabled:opacity-50"
              >
                <Download className="w-3.5 h-3.5" />
                {downloading === 'filtered-pdf' ? '...' : 'PDF'}
              </button>
            </div>
            <div className="inline-flex items-center gap-1 rounded-lg border border-border bg-surface-alt/50 p-1">
              <span className="text-[11px] font-semibold text-ink-muted px-1.5">All Exams:</span>
              <button
                type="button"
                disabled={Boolean(downloading)}
                onClick={() => handleExport('excel', 'all')}
                className="btn-secondary text-xs py-1 px-2.5 disabled:opacity-50"
              >
                <FileSpreadsheet className="w-3.5 h-3.5" />
                {downloading === 'all-excel' ? '...' : 'Excel'}
              </button>
              <button
                type="button"
                disabled={Boolean(downloading)}
                onClick={() => handleExport('pdf', 'all')}
                className="btn-secondary text-xs py-1 px-2.5 disabled:opacity-50"
              >
                <Download className="w-3.5 h-3.5" />
                {downloading === 'all-pdf' ? '...' : 'PDF'}
              </button>
            </div>
          </div>
        </div>

        {(analytics?.normalizedAcrossExams || scoreRange !== 'ALL') && (
          <p className="text-[11px] text-ink-muted pt-2 border-t border-border/60">
            {analytics?.normalizedAcrossExams &&
              'Scores are normalized to percentage of maximum marks across examinations with different total marks. '}
            {scoreRange !== 'ALL' &&
              'Percentages below are calculated within the selected score-range filtered population.'}
          </p>
        )}
      </div>

      {error && (
        <div className="enterprise-card p-3 border-danger bg-red-500/10 text-xs text-danger">
          {error}
        </div>
      )}

      {loading ? (
        <div className="enterprise-card p-8 text-center text-sm text-ink-muted">
          Loading performance analytics graphs from MySQL...
        </div>
      ) : totalEvaluated === 0 || distributionChartData.length === 0 ? (
        <div className="enterprise-card p-10 text-center space-y-1.5">
          <p className="text-sm font-semibold text-ink">No evaluated results match the selected filters</p>
          <p className="text-xs text-ink-muted">
            Select another department, batch, examination, or score range, or reset filters.
          </p>
        </div>
      ) : (
        <div className="space-y-5">
          {/* Graph 1: Score Distribution Bar Chart (Overall when All Departments, or selected department only) */}
          <section className="enterprise-card p-5 space-y-3">
            <div className="flex flex-wrap items-baseline justify-between gap-2">
              <div>
                <h3 className="text-base font-bold text-ink">
                  {department === 'ALL'
                    ? 'Overall Score Distribution — All Departments'
                    : `Department: ${department} — Score Distribution`}
                </h3>
                <p className="text-xs text-ink-muted">
                  Percentage of evaluated students achieving each score range (normalized to max marks)
                </p>
              </div>
              <span className="text-xs font-medium text-ink-muted tabular-nums">
                {activeDistributionBucket?.total || 0} evaluated result{(activeDistributionBucket?.total || 0) === 1 ? '' : 's'}
              </span>
            </div>

            <div className="h-72 w-full">
              <ResponsiveContainer width="100%" height="100%">
                <BarChart data={distributionChartData} margin={{ top: 24, right: 16, left: -4, bottom: 8 }}>
                  <CartesianGrid strokeDasharray="3 3" opacity={0.25} />
                  <XAxis dataKey="range" tick={{ fontSize: 12 }} />
                  <YAxis domain={[0, 100]} unit="%" tick={{ fontSize: 11 }} />
                  <Tooltip content={<ScoreDistributionTooltip />} />
                  <Bar dataKey="percentage" name="% of Students" radius={[6, 6, 0, 0]} maxBarSize={68}>
                    {distributionChartData.map((entry, idx) => (
                      <Cell key={idx} fill={entry.color} />
                    ))}
                    <LabelList
                      dataKey="percentage"
                      position="top"
                      formatter={(v) => `${Number(v).toFixed(1)}%`}
                      style={{ fontSize: 11, fontWeight: 600, fill: 'currentColor' }}
                    />
                  </Bar>
                </BarChart>
              </ResponsiveContainer>
            </div>

            <div className="flex flex-wrap items-center justify-center gap-x-5 gap-y-1.5 pt-2 border-t border-border/60 text-xs text-ink-muted tabular-nums">
              {distributionChartData.map((item) => (
                <span key={item.range} className="inline-flex items-center gap-1.5">
                  <span
                    className="w-2.5 h-2.5 rounded-sm shrink-0"
                    style={{ backgroundColor: item.color }}
                  />
                  <span className="text-ink font-medium">{item.range}:</span>
                  <span>{item.percentage.toFixed(1)}% ({item.count})</span>
                </span>
              ))}
            </div>
          </section>

          {/* Graph 2: Department Comparison Bar Chart (Average % Marks per Department) */}
          <section className="enterprise-card p-5 space-y-3">
            <div className="flex flex-wrap items-baseline justify-between gap-2">
              <div>
                <h3 className="text-base font-bold text-ink">
                  Department Comparison — Average Examination Marks (%)
                </h3>
                <p className="text-xs text-ink-muted">
                  Actual average percentage marks across evaluated results matching the selected filters
                </p>
              </div>
              <span className="text-xs font-medium text-ink-muted tabular-nums">
                {deptComparisonData.length} department{deptComparisonData.length === 1 ? '' : 's'} · {totalEvaluated} result{totalEvaluated === 1 ? '' : 's'}
              </span>
            </div>

            <div className="h-72 w-full">
              <ResponsiveContainer width="100%" height="100%">
                <BarChart data={deptComparisonData} margin={{ top: 24, right: 16, left: -4, bottom: 8 }}>
                  <CartesianGrid strokeDasharray="3 3" opacity={0.25} />
                  <XAxis dataKey="department" tick={{ fontSize: 12 }} />
                  <YAxis domain={[0, 100]} unit="%" tick={{ fontSize: 11 }} />
                  <Tooltip content={<DeptComparisonTooltip />} />
                  <Bar dataKey="average" name="Average Marks (%)" fill="#2563eb" radius={[6, 6, 0, 0]} maxBarSize={72}>
                    <LabelList
                      dataKey="average"
                      position="top"
                      formatter={(v) => `${Number(v).toFixed(1)}%`}
                      style={{ fontSize: 11, fontWeight: 600, fill: 'currentColor' }}
                    />
                  </Bar>
                </BarChart>
              </ResponsiveContainer>
            </div>
          </section>
        </div>
      )}
    </div>
  );
}
