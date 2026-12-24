import React, { Suspense, lazy, useEffect, useState } from 'react';
import {
  AlertTriangle,
  CheckCircle2,
  Download,
  FileSpreadsheet,
  FileText,
  Image,
  Search,
  ShieldAlert,
  Trash2,
  X
} from 'lucide-react';
import { api } from '../../api/client';
import { createProctoringSocket } from '../../api/websocket';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import TiltCard3D from '../../components/3d/TiltCard3D';
import StatCard3D from '../../components/3d/StatCard3D';
import SectionReveal3D from '../../components/3d/SectionReveal3D';
import Scene3DBanner from '../../components/3d/Scene3DBanner';

const FeatureScene3D = lazy(() => import('../../components/3d/FeatureScene3D'));

export default function ViolationReportsPage({ defaultTab = 'violations' }) {
  const [activeTab, setActiveTab] = useState(defaultTab);
  const [violations, setViolations] = useState([]);
  const [students, setStudents] = useState([]);
  const [exams, setExams] = useState([]);
  const [results, setResults] = useState([]);

  const [studentId, setStudentId] = useState('');
  const [examinationId, setExaminationId] = useState('');
  const [reviewStatus, setReviewStatus] = useState('');
  const [search, setSearch] = useState('');
  const [loading, setLoading] = useState(true);

  const [reviewItem, setReviewItem] = useState(null);
  const [remarks, setRemarks] = useState('');
  const [screenshotModal, setScreenshotModal] = useState('');
  const [evidenceThumbs, setEvidenceThumbs] = useState({});
  const [evidenceError, setEvidenceError] = useState('');

  const [reportExamId, setReportExamId] = useState('');

  useEffect(() => {
    setActiveTab(defaultTab);
  }, [defaultTab]);

  const loadData = async () => {
    setLoading(true);
    try {
      const params = {};
      if (studentId) params.studentId = studentId;
      if (examinationId) params.examinationId = examinationId;
      if (reviewStatus) params.reviewStatus = reviewStatus;
      if (search) params.search = search;

      const [vRes, sRes, eRes, rRes] = await Promise.all([
        api.get('/violations', { params }),
        api.get('/students'),
        api.get('/examinations'),
        api.get('/results', { params: reportExamId ? { examinationId: reportExamId } : {} })
      ]);
      const vList = vRes.data?.data || [];
      setViolations(vList);
      // Preload authenticated thumbnails for violations that have evidence URLs
      vList.filter((v) => v.screenshotUrl).forEach((v) => {
        api.get(`/violations/${v.id}/evidence-image`, { responseType: 'blob' })
          .then((imgRes) => {
            const url = URL.createObjectURL(imgRes.data);
            setEvidenceThumbs((prev) => ({ ...prev, [v.id]: url }));
          })
          .catch(() => {
            setEvidenceThumbs((prev) => ({ ...prev, [v.id]: 'UNAVAILABLE' }));
          });
      });
      setStudents(sRes.data?.data || []);
      setExams(eRes.data?.data || []);
      setResults(rRes.data?.data || []);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadData();
    const disconnect = createProctoringSocket({
      onViolation: (incoming) => {
        setViolations((prev) => [incoming, ...prev.filter((item) => item.id !== incoming.id)]);
      }
    });
    return disconnect;
  }, [studentId, examinationId, reviewStatus, reportExamId]);

  const submitReview = async (status) => {
    if (!reviewItem) return;
    await api.patch(`/violations/${reviewItem.id}/review`, {
      reviewStatus: status,
      reviewerRemarks: remarks
    });
    setReviewItem(null);
    setRemarks('');
    loadData();
  };

  const purgeScreenshot = async (id) => {
    if (!window.confirm('Delete the evidence screenshot for this incident per retention policy?')) return;
    await api.delete(`/violations/${id}/evidence`);
    loadData();
  };

  const totalCount = results.length;
  const avgPct =
    totalCount > 0
      ? (
          results.reduce((acc, r) => {
            const pct = Number(r.totalMarks) > 0
              ? (Number(r.obtainedMarks || 0) / Number(r.totalMarks)) * 100
              : Number(r.percentage || 0);
            return acc + pct;
          }, 0) / totalCount
        ).toFixed(2)
      : '0.00';
  const querySuffix = reportExamId ? `?examinationId=${reportExamId}` : '';

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Integrity & Reporting"
        title="Violations & Reports"
        description="Review proctoring alerts and captured evidence, or export official university assessment reports in CSV and PDF."
      />

      <Scene3DBanner
        scene="admin-violations"
        badge="3D Security & Evidence Vault"
        title="Violation Review & Official Reports"
        subtitle="Inspect captured evidence screenshots, adjudicate AI alerts, and export CSV/PDF reports."
      />

      <SectionReveal3D className="grid grid-cols-1 lg:grid-cols-12 gap-4 items-stretch">
        <TiltCard3D className="lg:col-span-4 glass-3d p-5 flex items-center justify-between gap-4" maxTilt={4}>
          <div>
            <p className="text-[11px] font-semibold uppercase tracking-wider text-secondary">
              3D Integrity Review
            </p>
            <h3 className="text-base font-bold text-ink mt-1">Evidence &amp; Reports</h3>
            <p className="text-xs text-ink-muted mt-1">
              AI alerts are indicators for human officer review; export official CSV &amp; PDF reports.
            </p>
          </div>
          <div className="w-20 h-20 shrink-0">
            <Suspense fallback={null}>
              <FeatureScene3D variant="camera-shield" className="w-20 h-20" />
            </Suspense>
          </div>
        </TiltCard3D>
        <div className="lg:col-span-8 grid grid-cols-2 sm:grid-cols-4 gap-3.5">
          <StatCard3D label="Total Alerts" value={violations.length} icon={AlertTriangle} tone="text-primary bg-primary/10" />
          <StatCard3D label="Pending Review" value={violations.filter((v) => v.reviewStatus === 'PENDING_REVIEW').length} icon={ShieldAlert} tone="text-warning bg-amber-500/10" />
          <StatCard3D label="Confirmed" value={violations.filter((v) => v.reviewStatus === 'REVIEWED_CONFIRMED').length} tone="text-danger bg-red-500/10" />
          <StatCard3D label="Dismissed" value={violations.filter((v) => v.reviewStatus === 'REVIEWED_DISMISSED').length} icon={CheckCircle2} tone="text-success bg-emerald-500/10" />
        </div>
      </SectionReveal3D>

      <div className="flex border-b border-border gap-5">
        <button
          type="button"
          onClick={() => setActiveTab('violations')}
          className={`pb-2.5 text-xs sm:text-sm font-semibold border-b-2 transition ${
            activeTab === 'violations' ? 'border-accent text-accent' : 'border-transparent text-ink-muted hover:text-ink'
          }`}
        >
          Violation Review &amp; Evidence ({violations.length})
        </button>
        <button
          type="button"
          onClick={() => setActiveTab('reports')}
          className={`pb-2.5 text-xs sm:text-sm font-semibold border-b-2 transition ${
            activeTab === 'reports' ? 'border-accent text-accent' : 'border-transparent text-ink-muted hover:text-ink'
          }`}
        >
          Exportable Reports (CSV / PDF)
        </button>
      </div>

      {activeTab === 'violations' ? (
        <>
          <div className="enterprise-card p-3.5 bg-amber-50/70 dark:bg-amber-950/30 border-amber-300 dark:border-amber-800 flex items-start gap-2.5 text-xs">
            <ShieldAlert className="w-4 h-4 text-warning shrink-0 mt-0.5" />
            <p className="text-ink">
              <strong>Institutional Integrity Policy:</strong> AI-generated and browser-telemetry incidents are{' '}
              <strong>reviewable alerts</strong>, not automatic proof of misconduct. Officers must inspect evidence and record review remarks before taking academic action.
            </p>
          </div>

          <div className="enterprise-card p-3.5 flex flex-wrap gap-3 items-center">
            <div className="flex-1 min-w-[200px] flex gap-2">
              <input
                type="text"
                placeholder="Search student or description..."
                value={search}
                onChange={(e) => setSearch(e.target.value)}
                className="enterprise-input"
              />
              <button type="button" onClick={loadData} className="btn-secondary shrink-0">
                <Search className="w-3.5 h-3.5" /> Search
              </button>
            </div>

            <select value={studentId} onChange={(e) => setStudentId(e.target.value)} className="enterprise-input w-auto min-w-[160px]">
              <option value="">All Students</option>
              {students.map((s) => (
                <option key={s.id} value={s.id}>{s.studentCode} — {s.fullName}</option>
              ))}
            </select>

            <select value={examinationId} onChange={(e) => setExaminationId(e.target.value)} className="enterprise-input w-auto min-w-[170px]">
              <option value="">All Examinations</option>
              {exams.map((e) => (
                <option key={e.id} value={e.id}>{e.examCode} — {e.title}</option>
              ))}
            </select>

            <select value={reviewStatus} onChange={(e) => setReviewStatus(e.target.value)} className="enterprise-input w-auto min-w-[150px]">
              <option value="">All Review Statuses</option>
              <option value="PENDING_REVIEW">Pending Review</option>
              <option value="REVIEWED_CONFIRMED">Confirmed</option>
              <option value="REVIEWED_DISMISSED">Dismissed</option>
            </select>
          </div>

          {evidenceError && (
        <div className="enterprise-card p-3 text-xs text-danger border-danger flex items-center justify-between">
          <span>{evidenceError}</span>
          <button type="button" onClick={() => setEvidenceError('')}><X className="w-4 h-4" /></button>
        </div>
      )}

      <div className="enterprise-table-wrap">
            <div className="overflow-x-auto">
              <table className="w-full text-sm text-left">
                <thead className="bg-surface-alt text-[11px] font-semibold uppercase tracking-wider text-ink-muted border-b border-border">
                  <tr>
                    <th className="px-4 py-3">Timestamp</th>
                    <th className="px-4 py-3">Student</th>
                    <th className="px-4 py-3">Examination</th>
                    <th className="px-4 py-3">Incident &amp; Description</th>
                    <th className="px-4 py-3">Severity</th>
                    <th className="px-4 py-3">Evidence</th>
                    <th className="px-4 py-3">Review Status</th>
                    <th className="px-4 py-3 text-right">Action</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-border">
                  {loading ? (
                    <tr><td colSpan={8} className="px-4 py-8 text-center text-ink-muted">Loading incidents...</td></tr>
                  ) : violations.length === 0 ? (
                    <tr>
                      <td colSpan={8} className="px-4 py-8 text-center text-ink-muted">
                        <AlertTriangle className="w-5 h-5 mx-auto mb-1 opacity-60" />
                        No violation alerts match your filters.
                      </td>
                    </tr>
                  ) : (
                    violations.map((v) => (
                      <tr key={v.id} className="hover:bg-surface-alt/50">
                        <td className="px-4 py-3 text-xs text-ink-muted whitespace-nowrap tabular-nums">
                          {new Date(v.occurredAt).toLocaleString()}
                        </td>
                        <td className="px-4 py-3">
                          <p className="font-medium text-ink">{v.studentName}</p>
                          <p className="text-xs font-mono text-ink-muted">{v.studentCode}</p>
                        </td>
                        <td className="px-4 py-3 text-xs">
                          <p className="font-medium text-ink">{v.examCode}</p>
                          <p className="text-ink-muted truncate max-w-[160px]">{v.examinationTitle}</p>
                        </td>
                        <td className="px-4 py-3 text-xs max-w-xs">
                          <p className="font-semibold text-ink">{v.violationType.replace(/_/g, ' ')}</p>
                          <p className="text-ink-muted mt-0.5">{v.description}</p>
                          {v.reviewerRemarks && (
                            <p className="text-accent mt-1">Remarks: {v.reviewerRemarks}</p>
                          )}
                        </td>
                        <td className="px-4 py-3"><StatusBadge status={v.severity} /></td>
                        <td className="px-4 py-3 text-xs">
                          {v.screenshotUrl ? (
                            <div className="flex items-center gap-2">
                              {evidenceThumbs[v.id] && evidenceThumbs[v.id] !== 'UNAVAILABLE' ? (
                                <button
                                  type="button"
                                  onClick={() => setScreenshotModal(evidenceThumbs[v.id])}
                                  className="inline-flex items-center gap-2 group"
                                  title="Click to inspect full-size evidence"
                                >
                                  <img
                                    src={evidenceThumbs[v.id]}
                                    alt="Evidence thumbnail"
                                    className="w-12 h-9 object-cover rounded border border-border group-hover:ring-2 group-hover:ring-accent"
                                  />
                                  <span className="text-accent font-semibold hover:underline">View</span>
                                </button>
                              ) : evidenceThumbs[v.id] === 'UNAVAILABLE' ? (
                                <span className="text-ink-muted italic">Evidence unavailable</span>
                              ) : (
                                <button
                                  type="button"
                                  onClick={async () => {
                                    setEvidenceError('');
                                    try {
                                      const imgRes = await api.get(`/violations/${v.id}/evidence-image`, { responseType: 'blob' });
                                      const url = URL.createObjectURL(imgRes.data);
                                      setEvidenceThumbs((prev) => ({ ...prev, [v.id]: url }));
                                      setScreenshotModal(url);
                                    } catch {
                                      setEvidenceThumbs((prev) => ({ ...prev, [v.id]: 'UNAVAILABLE' }));
                                      setEvidenceError(`Evidence unavailable for incident #${v.id}.`);
                                    }
                                  }}
                                  className="text-accent font-semibold inline-flex items-center gap-1 hover:underline"
                                >
                                  <Image className="w-3.5 h-3.5" /> View
                                </button>
                              )}
                              <button type="button" title="Purge Evidence" onClick={() => purgeScreenshot(v.id)} className="text-danger">
                                <Trash2 className="w-3.5 h-3.5" />
                              </button>
                            </div>
                          ) : (
                            <span className="text-ink-muted italic">No image</span>
                          )}
                        </td>
                        <td className="px-4 py-3"><StatusBadge status={v.reviewStatus} /></td>
                        <td className="px-4 py-3 text-right">
                          <button
                            type="button"
                            onClick={() => { setReviewItem(v); setRemarks(v.reviewerRemarks || ''); }}
                            className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]"
                          >
                            <CheckCircle2 className="w-3.5 h-3.5" /> Review
                          </button>
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
          </div>
        </>
      ) : (
        <div className="enterprise-card p-5 space-y-5">
          <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-4">
            <div className="flex-1 max-w-md">
              <label className="text-xs font-medium text-ink-muted block mb-1">Filter Report Scope</label>
              <select
                value={reportExamId}
                onChange={(e) => setReportExamId(e.target.value)}
                className="enterprise-input"
              >
                <option value="">All Placement Examinations</option>
                {exams.map((e) => (
                  <option key={e.id} value={e.id}>{e.examCode} — {e.title}</option>
                ))}
              </select>
            </div>

            <div className="flex flex-wrap gap-2.5">
              <a
                href={`/api/results/export/csv${querySuffix}`}
                download="placement-results.csv"
                className="btn-secondary"
              >
                <FileSpreadsheet className="w-4 h-4 text-success" />
                Export Results (CSV)
              </a>
              <a
                href={`/api/results/export/pdf${querySuffix}`}
                download="placement-results-report.pdf"
                className="btn-primary"
              >
                <FileText className="w-4 h-4" />
                <Download className="w-3.5 h-3.5" />
                Generate PDF Report
              </a>
            </div>
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-4 pt-4 border-t border-border">
            <div className="p-4 rounded bg-surface-alt border border-border">
              <p className="text-xs font-medium text-ink-muted">Evaluated Submissions</p>
              <p className="text-2xl font-semibold text-ink tabular-nums mt-1">{totalCount}</p>
            </div>
            <div className="p-4 rounded bg-surface-alt border border-border">
              <p className="text-xs font-medium text-ink-muted">Average Percentage</p>
              <p className="text-2xl font-semibold text-accent tabular-nums mt-1">{avgPct}%</p>
            </div>
          </div>
        </div>
      )}

      {reviewItem && (
        <div className="fixed inset-0 z-50 bg-black/50 flex items-center justify-center p-4">
          <div className="enterprise-card max-w-md w-full p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-2">
              <h3 className="font-semibold text-base text-ink">Review Incident #{reviewItem.id}</h3>
              <button type="button" onClick={() => setReviewItem(null)}><X className="w-5 h-5" /></button>
            </div>
            <div className="text-xs space-y-1 text-ink-muted">
              <p><strong className="text-ink">Student:</strong> {reviewItem.studentName} ({reviewItem.studentCode})</p>
              <p><strong className="text-ink">Type:</strong> {reviewItem.violationType.replace(/_/g, ' ')}</p>
              <p><strong className="text-ink">Description:</strong> {reviewItem.description}</p>
            </div>
            <div>
              <label className="text-xs font-medium text-ink-muted">Officer Review Remarks</label>
              <textarea
                rows={3}
                value={remarks}
                onChange={(e) => setRemarks(e.target.value)}
                placeholder="Document your verification outcome..."
                className="enterprise-input mt-1"
              />
            </div>
            <div className="flex justify-end gap-2">
              <button type="button" onClick={() => submitReview('REVIEWED_DISMISSED')} className="btn-secondary text-xs">
                Dismiss Alert
              </button>
              <button type="button" onClick={() => submitReview('REVIEWED_CONFIRMED')} className="btn-primary text-xs">
                Confirm Violation
              </button>
            </div>
          </div>
        </div>
      )}

      {screenshotModal && (
        <div className="fixed inset-0 z-50 bg-black/60 flex items-center justify-center p-4">
          <div className="enterprise-card max-w-2xl w-full p-4 space-y-3">
            <div className="flex items-center justify-between">
              <h3 className="font-semibold text-sm text-ink">Captured Evidence Frame</h3>
              <button type="button" onClick={() => setScreenshotModal('')}><X className="w-5 h-5" /></button>
            </div>
            <img src={screenshotModal} alt="Incident evidence" className="w-full max-h-[70vh] object-contain rounded border border-border" />
          </div>
        </div>
      )}
    </div>
  );
}
