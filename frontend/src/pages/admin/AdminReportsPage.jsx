import React, { useEffect, useState } from 'react';
import { Download, FileSpreadsheet, FileText } from 'lucide-react';
import { api } from '../../api/client';

export default function AdminReportsPage() {
  const [exams, setExams] = useState([]);
  const [selectedExamId, setSelectedExamId] = useState('');
  const [results, setResults] = useState([]);

  useEffect(() => {
    Promise.all([
      api.get('/examinations'),
      api.get('/results', { params: selectedExamId ? { examinationId: selectedExamId } : {} })
    ]).then(([eRes, rRes]) => {
      setExams(eRes.data?.data || []);
      setResults(rRes.data?.data || []);
    });
  }, [selectedExamId]);

  const totalCount = results.length;
  const passCount = results.filter((r) => r.passed).length;
  const avgPct = totalCount > 0
    ? (results.reduce((acc, r) => acc + Number(r.percentage || 0), 0) / totalCount).toFixed(2)
    : '0.00';

  const querySuffix = selectedExamId ? `?examinationId=${selectedExamId}` : '';

  return (
    <div className="space-y-6">
      <div>
        <h2 className="text-xl font-bold text-ink">Examination Statistics &amp; Export Reports</h2>
        <p className="text-sm text-ink-muted mt-0.5">
          Generate official university placement transcripts in CSV spreadsheet and PDF report formats.
        </p>
      </div>

      <div className="institutional-card p-5 space-y-4">
        <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-4">
          <div className="flex-1 max-w-md">
            <label className="text-xs font-semibold text-ink-muted block mb-1">Filter Report Scope</label>
            <select
              value={selectedExamId}
              onChange={(e) => setSelectedExamId(e.target.value)}
              className="institutional-input"
            >
              <option value="">All Placement Examinations</option>
              {exams.map((e) => (
                <option key={e.id} value={e.id}>{e.examCode} — {e.title}</option>
              ))}
            </select>
          </div>

          <div className="flex flex-wrap gap-3">
            <a
              href={`/api/results/export/csv${querySuffix}`}
              download="placement-results.csv"
              className="btn-secondary text-xs"
            >
              <FileSpreadsheet className="w-4 h-4 text-success" />
              Export Results (CSV)
            </a>
            <a
              href={`/api/results/export/pdf${querySuffix}`}
              download="placement-results-report.pdf"
              className="btn-primary text-xs"
            >
              <FileText className="w-4 h-4" />
              <Download className="w-3.5 h-3.5" />
              Generate PDF Report
            </a>
          </div>
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-3 gap-4 pt-3 border-t border-border">
          <div className="p-4 rounded bg-surface-alt border border-border">
            <p className="text-xs font-bold uppercase text-ink-muted">Evaluated Submissions</p>
            <p className="text-2xl font-bold text-ink mt-1">{totalCount}</p>
          </div>
          <div className="p-4 rounded bg-surface-alt border border-border">
            <p className="text-xs font-bold uppercase text-ink-muted">Pass Rate</p>
            <p className="text-2xl font-bold text-success mt-1">
              {totalCount > 0 ? `${Math.round((passCount / totalCount) * 100)}%` : '0%'} ({passCount}/{totalCount})
            </p>
          </div>
          <div className="p-4 rounded bg-surface-alt border border-border">
            <p className="text-xs font-bold uppercase text-ink-muted">Average Percentage</p>
            <p className="text-2xl font-bold text-secondary mt-1">{avgPct}%</p>
          </div>
        </div>
      </div>
    </div>
  );
}
