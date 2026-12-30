import React, { useEffect, useRef, useState } from 'react';
import {
  AlertTriangle,
  Archive,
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

export default function ViolationReportsPage({ defaultTab = 'violations' }) {
  const [activeTab, setActiveTab] = useState(defaultTab);
  const [violations, setViolations] = useState([]);
  const [activeViolations, setActiveViolations] = useState([]);
  const [students, setStudents] = useState([]);
  const [exams, setExams] = useState([]);
  const [results, setResults] = useState([]);

  const [studentId, setStudentId] = useState('');
  const [examinationId, setExaminationId] = useState('');
  const [reviewStatus, setReviewStatus] = useState('');
  const [withEvidenceOnly, setWithEvidenceOnly] = useState(false);
  const [search, setSearch] = useState('');
  const [loading, setLoading] = useState(true);

  const [reviewItem, setReviewItem] = useState(null);
  const [remarks, setRemarks] = useState('');
  const [screenshotModal, setScreenshotModal] = useState('');
  const [evidenceThumbs, setEvidenceThumbs] = useState({});
  const [evidenceSummary, setEvidenceSummary] = useState({
    referencedCount: 0,
    existingReferencedFilesCount: 0,
    orphanedFilesCount: 0,
    totalAvailableImages: 0
  });
  const evidenceThumbsRef = useRef({});
  const loadSeqRef = useRef(0);
  const loadDataRef = useRef(null);
  const socketRefreshTimerRef = useRef(null);
  const [evidenceError, setEvidenceError] = useState('');
  const [evidenceSuccess, setEvidenceSuccess] = useState('');
  const [showClearAllImagesModal, setShowClearAllImagesModal] = useState(false);
  const [clearingAllImages, setClearingAllImages] = useState(false);
  const [archivingSingleId, setArchivingSingleId] = useState(null);
  const [deleteEvidenceTarget, setDeleteEvidenceTarget] = useState(null);
  const [deletingSingleEvidence, setDeletingSingleEvidence] = useState(false);

  const [reportExamId, setReportExamId] = useState('');

  useEffect(() => {
    setActiveTab(defaultTab);
  }, [defaultTab]);

  const revokeAllEvidenceThumbs = () => {
    Object.values(evidenceThumbsRef.current).forEach((u) => {
      if (u && u !== 'UNAVAILABLE') {
        try { URL.revokeObjectURL(u); } catch {}
      }
    });
    evidenceThumbsRef.current = {};
    setEvidenceThumbs({});
  };

  useEffect(() => {
    evidenceThumbsRef.current = evidenceThumbs;
  }, [evidenceThumbs]);

  useEffect(() => {
    return () => {
      loadSeqRef.current += 1;
      if (socketRefreshTimerRef.current) {
        clearTimeout(socketRefreshTimerRef.current);
      }
      Object.values(evidenceThumbsRef.current).forEach((u) => {
        if (u && u !== 'UNAVAILABLE') {
          try { URL.revokeObjectURL(u); } catch {}
        }
      });
    };
  }, []);

  const loadData = async ({ silent = false } = {}) => {
    const seq = ++loadSeqRef.current;
    if (!silent) setLoading(true);
    try {
      const params = {};
      if (studentId) params.studentId = studentId;
      if (examinationId) params.examinationId = examinationId;
      if (reviewStatus) params.reviewStatus = reviewStatus;
      if (search.trim()) params.search = search.trim();

      const activeParams = { ...params, archived: false, _t: Date.now() };
      const [activeRes, sRes, eRes, rRes, ecRes] = await Promise.all([
        api.get('/violations', { params: activeParams }),
        api.get('/students'),
        api.get('/examinations'),
        api.get('/results', { params: reportExamId ? { examinationId: reportExamId } : {} }),
        api.get('/violations/evidence/count', { params: { ...params, _t: Date.now() } }).catch(() => ({
          data: { data: { referencedCount: 0, existingReferencedFilesCount: 0, orphanedFilesCount: 0, totalAvailableImages: 0, activeQueueCount: 0, clearableCount: 0 } }
        }))
      ]);
      if (seq !== loadSeqRef.current) return;
      const activeList = activeRes.data?.data || [];
      const tableList = withEvidenceOnly ? activeList.filter((v) => Boolean(v.screenshotUrl)) : activeList;
      revokeAllEvidenceThumbs();
      setViolations(tableList);
      setActiveViolations(activeList);
      setStudents(sRes.data?.data || []);
      setExams(eRes.data?.data || []);
      setResults(rRes.data?.data || []);
      setEvidenceSummary(ecRes.data?.data || {
        referencedCount: 0,
        existingReferencedFilesCount: 0,
        orphanedFilesCount: 0,
        totalAvailableImages: 0,
        activeQueueCount: activeList.length,
        clearableCount: activeList.length
      });
      // Preload authenticated thumbnails only for visible rows that have evidence images
      tableList.filter((v) => v.screenshotUrl).forEach((v) => {
        api.get(`/violations/${v.id}/evidence-image`, { responseType: 'blob' })
          .then((imgRes) => {
            if (seq !== loadSeqRef.current) return;
            const url = URL.createObjectURL(imgRes.data);
            setEvidenceThumbs((prev) => {
              const old = prev[v.id];
              if (old && old !== 'UNAVAILABLE' && old !== url) {
                try { URL.revokeObjectURL(old); } catch {}
              }
              return { ...prev, [v.id]: url };
            });
          })
          .catch(() => {
            if (seq !== loadSeqRef.current) return;
            setEvidenceThumbs((prev) => ({ ...prev, [v.id]: 'UNAVAILABLE' }));
          });
      });
    } finally {
      if (seq === loadSeqRef.current && !silent) {
        setLoading(false);
      }
    }
  };

  loadDataRef.current = loadData;

  useEffect(() => {
    loadData();
    const disconnect = createProctoringSocket({
      onViolation: () => {
        if (socketRefreshTimerRef.current) {
          clearTimeout(socketRefreshTimerRef.current);
        }
        socketRefreshTimerRef.current = setTimeout(() => {
          loadDataRef.current?.({ silent: true });
        }, 150);
      }
    });
    return () => {
      if (socketRefreshTimerRef.current) {
        clearTimeout(socketRefreshTimerRef.current);
      }
      disconnect();
    };
  }, [studentId, examinationId, reviewStatus, withEvidenceOnly, reportExamId]);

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

  const confirmPurgeScreenshot = async () => {
    if (!deleteEvidenceTarget) return;
    setDeletingSingleEvidence(true);
    setEvidenceError('');
    setEvidenceSuccess('');
    loadSeqRef.current += 1;
    try {
      await api.delete(`/violations/${deleteEvidenceTarget.id}/evidence`);
      const prevUrl = evidenceThumbsRef.current[deleteEvidenceTarget.id];
      if (prevUrl && prevUrl !== 'UNAVAILABLE') {
        try { URL.revokeObjectURL(prevUrl); } catch {}
      }
      setScreenshotModal('');
      setEvidenceThumbs((prev) => {
        const next = { ...prev };
        delete next[deleteEvidenceTarget.id];
        return next;
      });
      setEvidenceSuccess(`Evidence image removed for incident #${deleteEvidenceTarget.id}. Violation record preserved.`);
      setDeleteEvidenceTarget(null);
      await loadData();
    } catch (err) {
      setEvidenceError(err.message || 'Failed to delete evidence image.');
      setDeleteEvidenceTarget(null);
    } finally {
      setDeletingSingleEvidence(false);
    }
  };

  const totalAvailableImages = evidenceSummary?.totalAvailableImages ?? 0;
  const activeQueueCount = evidenceSummary?.activeQueueCount ?? activeViolations.length;
  const clearableCount = Math.max(
    evidenceSummary?.clearableCount ?? 0,
    totalAvailableImages,
    evidenceSummary?.referencedCount ?? 0,
    activeQueueCount
  );
  const orphanedFilesCount = evidenceSummary?.orphanedFilesCount ?? 0;
  const hasActiveFilters = Boolean(studentId || examinationId || reviewStatus || withEvidenceOnly || search.trim());

  const confirmClearAllImages = async () => {
    setClearingAllImages(true);
    setEvidenceError('');
    setEvidenceSuccess('');
    loadSeqRef.current += 1;
    try {
      const params = { confirm: 'CLEAR_ALL' };
      if (studentId) params.studentId = studentId;
      if (examinationId) params.examinationId = examinationId;
      if (reviewStatus) params.reviewStatus = reviewStatus;
      if (search.trim()) params.search = search.trim();
      const res = await api.delete('/violations/evidence', { params });
      const d = res.data?.data || {};
      const cleared = d.clearedCount ?? 0;
      const archivedRows = d.archivedRowsCount ?? 0;
      const deletedFiles = d.deletedFilesCount ?? 0;
      const orphanedDeleted = d.orphanedFilesDeletedCount ?? 0;
      const missingFiles = d.missingFilesCount ?? 0;
      const failedFiles = d.failedFilesCount ?? 0;
      const remainingReferenced = d.remainingReferencedCount ?? 0;
      setScreenshotModal('');
      revokeAllEvidenceThumbs();
      const expectedCount = clearableCount;
      const totalProcessed = cleared + archivedRows + deletedFiles + orphanedDeleted;
      const parts = [
        `${archivedRows} incident row(s) removed from dashboard`,
        `${deletedFiles} file(s) deleted`,
        ...(orphanedDeleted > 0 ? [`${orphanedDeleted} orphaned file(s) deleted`] : []),
        ...(missingFiles > 0 ? [`${missingFiles} already missing on disk`] : [])
      ];
      if (failedFiles > 0 || remainingReferenced > 0) {
        setEvidenceError(
          `Partial cleanup: cleared ${cleared} reference(s) (${parts.join(', ')}). ` +
          `${failedFiles} file(s) failed to delete; ${remainingReferenced} reference(s) still remain.`
        );
      } else if (expectedCount > 0 && totalProcessed === 0) {
        setEvidenceError(
          `Clearing did not remove any items: expected ${expectedCount} item(s), but the backend reported ` +
          `0 files deleted, 0 references cleared, and 0 incident rows removed. Please restart the backend with the latest build and retry.`
        );
      } else if (totalAvailableImages > 0 && deletedFiles === 0 && orphanedDeleted === 0 && missingFiles === 0) {
        setEvidenceError(
          `Expected ${totalAvailableImages} stored evidence file(s), but 0 physical files were deleted. ` +
          `Verify storage permissions and backend logs before retrying.`
        );
      } else {
        setEvidenceSuccess(
          `Cleared ${cleared} evidence image reference(s) (${parts.join(', ')}). Underlying violation records and audit history remain preserved.`
        );
      }
      setShowClearAllImagesModal(false);
      await loadData();
    } catch (err) {
      setEvidenceError(err.message || 'Failed to clear evidence images.');
      setShowClearAllImagesModal(false);
    } finally {
      setClearingAllImages(false);
    }
  };

  const handleArchiveSingle = async (v) => {
    setArchivingSingleId(v.id);
    setEvidenceError('');
    setEvidenceSuccess('');
    try {
      await api.post(`/violations/${v.id}/archive`);
      setEvidenceSuccess(
        `Cleared incident #${v.id} from the active review queue and Officer Dashboard. Audit record preserved.`
      );
      await loadData();
    } catch (err) {
      setEvidenceError(err.message || 'Failed to clear incident from active queue.');
    } finally {
      setArchivingSingleId(null);
    }
  };

  const totalAlertsCount = violations.length;
  const pendingReviewCount = violations.filter((v) => v.reviewStatus === 'PENDING_REVIEW').length;
  const confirmedCount = violations.filter((v) => v.reviewStatus === 'REVIEWED_CONFIRMED').length;
  const dismissedCount = violations.filter((v) => v.reviewStatus === 'REVIEWED_DISMISSED').length;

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

      <div className="grid grid-cols-2 sm:grid-cols-4 gap-3.5">
        <div className="enterprise-card p-4 flex items-center justify-between gap-3">
          <div>
            <p className="text-[11px] font-semibold uppercase tracking-wider text-ink-muted">Total Alerts</p>
            <p className="text-2xl font-bold text-ink tabular-nums mt-0.5">{totalAlertsCount}</p>
          </div>
          <div className="w-9 h-9 rounded-lg flex items-center justify-center text-primary bg-primary/10 shrink-0">
            <AlertTriangle className="w-4 h-4" />
          </div>
        </div>
        <div className="enterprise-card p-4 flex items-center justify-between gap-3">
          <div>
            <p className="text-[11px] font-semibold uppercase tracking-wider text-ink-muted">Pending Review</p>
            <p className="text-2xl font-bold text-ink tabular-nums mt-0.5">{pendingReviewCount}</p>
          </div>
          <div className="w-9 h-9 rounded-lg flex items-center justify-center text-warning bg-amber-500/10 shrink-0">
            <ShieldAlert className="w-4 h-4" />
          </div>
        </div>
        <div className="enterprise-card p-4 flex items-center justify-between gap-3">
          <div>
            <p className="text-[11px] font-semibold uppercase tracking-wider text-ink-muted">Confirmed</p>
            <p className="text-2xl font-bold text-ink tabular-nums mt-0.5">{confirmedCount}</p>
          </div>
          <div className="w-9 h-9 rounded-lg flex items-center justify-center text-danger bg-red-500/10 shrink-0">
            <AlertTriangle className="w-4 h-4" />
          </div>
        </div>
        <div className="enterprise-card p-4 flex items-center justify-between gap-3">
          <div>
            <p className="text-[11px] font-semibold uppercase tracking-wider text-ink-muted">Dismissed</p>
            <p className="text-2xl font-bold text-ink tabular-nums mt-0.5">{dismissedCount}</p>
          </div>
          <div className="w-9 h-9 rounded-lg flex items-center justify-center text-success bg-emerald-500/10 shrink-0">
            <CheckCircle2 className="w-4 h-4" />
          </div>
        </div>
      </div>

      <div className="flex flex-wrap border-b border-border gap-5">
        <button
          type="button"
          onClick={() => setActiveTab('violations')}
          className={`pb-2.5 text-xs sm:text-sm font-semibold border-b-2 transition ${
            activeTab === 'violations' ? 'border-accent text-accent' : 'border-transparent text-ink-muted hover:text-ink'
          }`}
        >
          Active Review Queue ({totalAlertsCount})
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
            <form
              onSubmit={(e) => {
                e.preventDefault();
                loadData();
              }}
              className="flex-1 min-w-[200px] flex gap-2"
            >
              <input
                type="text"
                placeholder="Search student or description..."
                value={search}
                onChange={(e) => setSearch(e.target.value)}
                className="enterprise-input"
              />
              <button type="submit" className="btn-secondary shrink-0">
                <Search className="w-3.5 h-3.5" /> Search
              </button>
            </form>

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

            <label className="inline-flex items-center gap-1.5 text-xs font-medium text-ink-muted cursor-pointer select-none px-2 py-1.5 rounded border border-border bg-surface-alt/50">
              <input
                type="checkbox"
                checked={withEvidenceOnly}
                onChange={(e) => setWithEvidenceOnly(e.target.checked)}
                className="rounded border-border"
              />
              With Evidence Only
            </label>

            <button
              type="button"
              disabled={clearableCount === 0 || clearingAllImages}
              onClick={() => {
                setEvidenceError('');
                setEvidenceSuccess('');
                setShowClearAllImagesModal(true);
              }}
              title={
                clearableCount === 0
                  ? 'No evidence images or stale evidence rows found in this scope'
                  : hasActiveFilters
                  ? `Clear ${clearableCount} evidence item(s) and remove their rows from the dashboard`
                  : `Clear all ${clearableCount} evidence item(s) and remove their rows from the dashboard` + (orphanedFilesCount > 0 ? ` (${orphanedFilesCount} orphaned)` : '')
              }
              className="btn-secondary text-xs text-danger border-red-300 hover:bg-red-50 dark:hover:bg-red-950/30 disabled:opacity-50 shrink-0"
            >
              <Trash2 className="w-3.5 h-3.5" /> Clear Evidence Images ({clearableCount})
            </button>
          </div>

          {evidenceSuccess && (
            <div className="enterprise-card p-3 text-xs text-emerald-800 dark:text-emerald-200 border-emerald-300 bg-emerald-50/70 dark:bg-emerald-950/30 flex items-center justify-between gap-2">
              <span>{evidenceSuccess}</span>
              <button type="button" onClick={() => setEvidenceSuccess('')}><X className="w-4 h-4" /></button>
            </div>
          )}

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
                        {withEvidenceOnly && activeViolations.length > 0 ? (
                          <span>
                            No incidents with evidence images match your filters, while{' '}
                            <strong>{activeViolations.length}</strong> active incident(s) remain in the review queue.
                            Uncheck <strong>With Evidence Only</strong> to view all active incidents.
                          </span>
                        ) : (
                          'No pending violations or active evidence items match your filters. Underlying audit records remain preserved.'
                        )}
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
                        <td className="px-4 py-3 text-xs align-top">
                          {v.screenshotUrl && evidenceThumbs[v.id] && evidenceThumbs[v.id] !== 'UNAVAILABLE' ? (
                            <div className="flex flex-col sm:flex-row sm:items-center gap-2 min-w-[190px]">
                              <img
                                src={evidenceThumbs[v.id]}
                                alt={`Evidence #${v.id}`}
                                onClick={() => setScreenshotModal(evidenceThumbs[v.id])}
                                onError={() => {
                                  setEvidenceThumbs((prev) => ({ ...prev, [v.id]: 'UNAVAILABLE' }));
                                }}
                                className="w-14 h-10 object-cover rounded border border-border cursor-pointer hover:ring-2 hover:ring-accent shrink-0"
                                title="Click to enlarge evidence"
                              />
                              <div className="flex flex-wrap items-center gap-2">
                                <button
                                  type="button"
                                  onClick={() => setScreenshotModal(evidenceThumbs[v.id])}
                                  className="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded border border-border bg-surface hover:bg-surface-alt text-accent font-semibold whitespace-nowrap transition shrink-0"
                                >
                                  <Image className="w-3.5 h-3.5 shrink-0" />
                                  <span>View Image</span>
                                </button>
                                <button
                                  type="button"
                                  title={`Delete evidence image for incident #${v.id}`}
                                  onClick={() => setDeleteEvidenceTarget(v)}
                                  className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded border border-red-300 dark:border-red-800 bg-surface hover:bg-red-50 dark:hover:bg-red-950/40 text-danger font-semibold whitespace-nowrap transition shrink-0"
                                >
                                  <Trash2 className="w-3.5 h-3.5 shrink-0" />
                                  <span>Delete</span>
                                </button>
                              </div>
                            </div>
                          ) : v.screenshotUrl ? (
                            <span className="text-[11px] text-ink-muted italic">
                              {evidenceThumbs[v.id] === 'UNAVAILABLE' ? 'Image unavailable' : 'Loading...'}
                            </span>
                          ) : (
                            <span className="text-[11px] text-ink-muted italic">No image</span>
                          )}
                        </td>
                        <td className="px-4 py-3"><StatusBadge status={v.reviewStatus} /></td>
                        <td className="px-4 py-3 text-right">
                          <div className="flex flex-wrap justify-end gap-1.5">
                            <button
                              type="button"
                              onClick={() => { setReviewItem(v); setRemarks(v.reviewerRemarks || ''); }}
                              className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]"
                            >
                              <CheckCircle2 className="w-3.5 h-3.5" /> Review Incident
                            </button>
                          </div>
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

      {deleteEvidenceTarget && (
        <div className="fixed inset-0 z-50 bg-black/55 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="enterprise-card max-w-md w-full p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-2">
              <h3 className="font-semibold text-base text-danger flex items-center gap-2">
                <Trash2 className="w-4 h-4" /> Delete Evidence Image
              </h3>
              <button type="button" onClick={() => setDeleteEvidenceTarget(null)}><X className="w-5 h-5" /></button>
            </div>
            <p className="text-xs text-ink-muted leading-relaxed">
              Delete the stored evidence screenshot for incident <strong>#{deleteEvidenceTarget.id}</strong> (
              <strong>{deleteEvidenceTarget.studentName}</strong> — {deleteEvidenceTarget.violationType.replace(/_/g, ' ')})?
              The violation record and audit timestamp will be preserved.
            </p>
            <div className="flex justify-end gap-2">
              <button type="button" onClick={() => setDeleteEvidenceTarget(null)} className="btn-secondary text-xs" disabled={deletingSingleEvidence}>
                Cancel
              </button>
              <button type="button" onClick={confirmPurgeScreenshot} disabled={deletingSingleEvidence} className="btn-primary bg-red-600 hover:bg-red-700 border-red-700 text-xs">
                <Trash2 className="w-3.5 h-3.5" /> {deletingSingleEvidence ? 'Deleting...' : 'Delete Image'}
              </button>
            </div>
          </div>
        </div>
      )}

      {showClearAllImagesModal && (
        <div className="fixed inset-0 z-50 bg-black/60 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="enterprise-card max-w-md w-full p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-2">
              <h3 className="font-semibold text-base text-danger flex items-center gap-2">
                <Trash2 className="w-4 h-4" /> Clear All Evidence Images
              </h3>
              <button type="button" onClick={() => setShowClearAllImagesModal(false)}><X className="w-5 h-5" /></button>
            </div>
            <div className="text-xs text-ink-muted space-y-2 leading-relaxed">
              <p>
                This will permanently delete <strong>{totalAvailableImages}</strong> stored evidence image file(s) and remove <strong>{activeQueueCount}</strong> active incident row(s) (including rows with no image) from the Violations &amp; Reports dashboard
                {hasActiveFilters ? ' matching your currently applied filters.' : '.'}
                {orphanedFilesCount > 0 && ` (Includes ${orphanedFilesCount} orphaned file(s) with no active database reference.)`}
              </p>
              <p>
                Examination records, student answers, results, and underlying audit metadata will remain <strong>intact</strong>.
                {hasActiveFilters && ' Evidence items outside your current filter scope will not be affected.'}
              </p>
            </div>
            <div className="flex justify-end gap-2">
              <button type="button" onClick={() => setShowClearAllImagesModal(false)} className="btn-secondary text-xs" disabled={clearingAllImages}>
                Cancel
              </button>
              <button type="button" onClick={confirmClearAllImages} disabled={clearingAllImages} className="btn-primary bg-red-600 hover:bg-red-700 border-red-700 text-xs">
                <Trash2 className="w-3.5 h-3.5" /> {clearingAllImages ? 'Clearing...' : `Clear ${clearableCount} Item(s)`}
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
            <img
              src={screenshotModal}
              alt="Incident evidence"
              onError={() => setScreenshotModal('')}
              className="w-full max-h-[70vh] object-contain rounded border border-border"
            />
          </div>
        </div>
      )}
    </div>
  );
}
