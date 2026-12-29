import React, { useEffect, useMemo, useState } from 'react';
import {
  Award,
  CheckCircle2,
  Download,
  Eye,
  FileSpreadsheet,
  FileText,
  Mail,
  RefreshCw,
  Search,
  Send,
  TrendingUp,
  X
} from 'lucide-react';
import { api } from '../../api/client';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import SubmissionSummaryCard from '../../components/SubmissionSummaryCard';
import StatCard from '../../components/StatCard';
import MathText from '../../components/MathText';
import QuestionImage from '../../components/QuestionImage';
import OptionContent from '../../components/OptionContent';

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

export default function AdminResultsPage() {
  const [results, setResults] = useState([]);
  const [exams, setExams] = useState([]);
  const [examFilter, setExamFilter] = useState('');
  const [tab, setTab] = useState('results'); // results | report
  const [report, setReport] = useState(null);
  const [reportSearch, setReportSearch] = useState('');
  const [reportAttendance, setReportAttendance] = useState('ALL');
  const [loading, setLoading] = useState(true);
  const [downloading, setDownloading] = useState('');
  const [releasing, setReleasing] = useState(false);
  const [retryingEmails, setRetryingEmails] = useState(false);
  const [releaseBanner, setReleaseBanner] = useState('');
  const [emailSummary, setEmailSummary] = useState(null);
  const [showEmailDetails, setShowEmailDetails] = useState(false);
  const [error, setError] = useState('');

  // Attempt answer detail & subjective grading modal
  const [activeRow, setActiveRow] = useState(null);
  const [attemptReview, setAttemptReview] = useState(null);
  const [reviewLoading, setReviewLoading] = useState(false);
  const [reviewError, setReviewError] = useState('');
  const [gradeInputs, setGradeInputs] = useState({});

  const loadData = async () => {
    setLoading(true);
    setError('');
    try {
      const [rRes, eRes] = await Promise.all([
        api.get('/results', { params: examFilter ? { examinationId: examFilter } : {} }),
        api.get('/examinations')
      ]);
      const loadedExams = eRes.data?.data || [];
      setResults(rRes.data?.data || []);
      setExams(loadedExams);

      const targetExamId = examFilter || (loadedExams[0]?.id ? String(loadedExams[0].id) : '');
      if (targetExamId) {
        const [repRes, notifRes] = await Promise.all([
          api.get(`/results/exam/${targetExamId}/report`),
          api.get(`/results/exam/${targetExamId}/notifications`).catch(() => ({ data: { data: null } }))
        ]);
        setReport(repRes.data?.data || null);
        setEmailSummary(notifRes.data?.data || null);
      } else {
        setReport(null);
        setEmailSummary(null);
      }
    } catch (err) {
      setError(err.message);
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

  const publishAllForExam = async (status) => {
    const target = examFilter || report?.examinationId;
    if (!target) return;
    setReleasing(true);
    setError('');
    setReleaseBanner('');
    try {
      const res = await api.post(`/results/exam/${target}/publication?status=${status}`);
      setReleaseBanner(res.data?.message || 'Publication status updated.');
      if (res.data?.data?.notificationSummary) {
        setEmailSummary(res.data.data.notificationSummary);
      }
      await loadData();
      if (status === 'PUBLISHED') {
        setTimeout(() => refreshEmailSummary(target), 2500);
      }
    } catch (err) {
      setError(err.message || 'Failed to update result publication status.');
    } finally {
      setReleasing(false);
    }
  };

  const refreshEmailSummary = async (targetId) => {
    const target = targetId || examFilter || report?.examinationId;
    if (!target) return;
    try {
      const res = await api.get(`/results/exam/${target}/notifications`);
      setEmailSummary(res.data?.data || null);
    } catch {}
  };

  const handleRetryFailedEmails = async () => {
    const target = examFilter || report?.examinationId;
    if (!target) return;
    setRetryingEmails(true);
    setError('');
    setReleaseBanner('');
    try {
      const res = await api.post(`/results/exam/${target}/notifications/retry-failed`);
      setReleaseBanner(res.data?.message || 'Retry queued for failed notification emails.');
      setEmailSummary(res.data?.data || null);
      setTimeout(() => refreshEmailSummary(target), 2500);
    } catch (err) {
      setError(err.message || 'Failed to retry notification emails.');
    } finally {
      setRetryingEmails(false);
    }
  };

  const downloadExamResults = async (format) => {
    const targetExamId = examFilter || (report?.examinationId ? String(report.examinationId) : '');
    if (!targetExamId) {
      setError('Select an examination before downloading results.');
      return;
    }
    if (results.length === 0) {
      setError('No results are available to download for the selected examination.');
      return;
    }
    setDownloading(format);
    setError('');
    try {
      const res = await api.get(`/results/export/${format}`, {
        params: { examinationId: targetExamId },
        responseType: 'blob'
      });
      const disposition = res.headers?.['content-disposition'] || '';
      const match = disposition.match(/filename="?([^"]+)"?/i);
      const selectedExam = exams.find((ex) => String(ex.id) === String(targetExamId));
      const fallbackBase = selectedExam
        ? `${(selectedExam.title || 'Examination').replace(/[^a-zA-Z0-9]+/g, '_')}_${selectedExam.examCode}_Results`
        : `Examination_${targetExamId}_Results`;
      const filename = match?.[1] || `${fallbackBase}.${format}`;
      const blobUrl = URL.createObjectURL(res.data);
      const link = document.createElement('a');
      link.href = blobUrl;
      link.download = filename;
      document.body.appendChild(link);
      link.click();
      link.remove();
      setTimeout(() => URL.revokeObjectURL(blobUrl), 2000);
    } catch (err) {
      setError(err.message || `Failed to download ${format.toUpperCase()} results.`);
    } finally {
      setDownloading('');
    }
  };

  const openAttemptAnswers = async (row) => {
    if (!row.attemptId) return;
    setActiveRow(row);
    setReviewLoading(true);
    setReviewError('');
    setAttemptReview(null);
    try {
      const res = await api.get(`/results/attempt/${row.attemptId}/review`);
      const data = res.data?.data || null;
      setAttemptReview(data);
      const init = {};
      (data?.questions || []).forEach((q) => {
        if (q.answerId != null) {
          init[q.answerId] = {
            marksAwarded: q.marksAwarded ?? 0,
            evaluatorRemarks: q.evaluatorRemarks || ''
          };
        }
      });
      setGradeInputs(init);
    } catch (err) {
      setReviewError(err.message || 'Failed to load question-wise answers for this attempt.');
    } finally {
      setReviewLoading(false);
    }
  };

  const submitSubjectiveGrade = async (answerId) => {
    const g = gradeInputs[answerId] || { marksAwarded: 0, evaluatorRemarks: '' };
    await api.patch(`/results/attempt/${activeRow.attemptId}/answers/${answerId}/grade`, {
      marksAwarded: Number(g.marksAwarded),
      evaluatorRemarks: g.evaluatorRemarks
    });
    await openAttemptAnswers(activeRow);
    await loadData();
  };

  const stats = useMemo(() => {
    const total = results.length;
    const published = results.filter((r) => r.publicationStatus === 'PUBLISHED').length;
    const avg =
      total > 0
        ? Math.round(
            results.reduce((s, r) => s + computePercentage(r.obtainedMarks, r.totalMarks, r.percentage), 0) / total
          )
        : 0;
    return { total, published, avg };
  }, [results]);

  const filteredReportRows = useMemo(() => {
    const rows = report?.rows || [];
    return rows.filter((r) => {
      if (reportAttendance !== 'ALL' && r.attendanceStatus !== reportAttendance) return false;
      if (reportSearch.trim()) {
        const q = reportSearch.trim().toLowerCase();
        const hay = `${r.studentCode} ${r.fullName} ${r.email} ${r.branch}`.toLowerCase();
        if (!hay.includes(q)) return false;
      }
      return true;
    });
  }, [report, reportAttendance, reportSearch]);

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Evaluation & Officer Reporting"
        title="Assessment Results & Reporting"
        description="Review eligible vs attended cohorts, proctoring incidents, student answers, subjective marks, and result release."
        actions={
          <div className="flex flex-wrap items-center gap-2">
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
            {(examFilter || report?.examinationId) && (
              <>
                <button
                  type="button"
                  disabled={Boolean(downloading) || results.length === 0}
                  onClick={() => downloadExamResults('csv')}
                  className="btn-secondary text-xs disabled:opacity-50"
                >
                  <FileSpreadsheet className="w-3.5 h-3.5" />
                  {downloading === 'csv' ? 'Downloading...' : 'Download Results (CSV)'}
                </button>
                <button
                  type="button"
                  disabled={Boolean(downloading) || results.length === 0}
                  onClick={() => downloadExamResults('pdf')}
                  className="btn-secondary text-xs disabled:opacity-50"
                >
                  <Download className="w-3.5 h-3.5" />
                  {downloading === 'pdf' ? 'Downloading...' : 'Download Results (PDF)'}
                </button>
                <button
                  type="button"
                  disabled={releasing || results.length === 0}
                  onClick={() => publishAllForExam('PUBLISHED')}
                  className="btn-primary text-xs disabled:opacity-50"
                >
                  <Send className="w-3.5 h-3.5" /> {releasing ? 'Releasing...' : 'Release Results'}
                </button>
                <button
                  type="button"
                  disabled={releasing}
                  onClick={() => publishAllForExam('PENDING')}
                  className="btn-secondary text-xs disabled:opacity-50"
                >
                  Hold Results
                </button>
              </>
            )}
          </div>
        }
      />

      <div className="grid grid-cols-1 sm:grid-cols-3 gap-3.5">
        <StatCard label="Evaluated" value={stats.total} icon={Award} tone="text-primary bg-primary/10" />
        <StatCard label="Published" value={stats.published} icon={Eye} tone="text-secondary bg-secondary/10" />
        <StatCard label="Average Score" value={stats.avg} suffix="%" icon={TrendingUp} tone="text-accent bg-accent/10" />
      </div>

      <div className="flex border-b border-border gap-5">
        <button
          type="button"
          onClick={() => setTab('results')}
          className={`pb-2.5 text-xs sm:text-sm font-semibold border-b-2 transition ${
            tab === 'results' ? 'border-accent text-accent' : 'border-transparent text-ink-muted hover:text-ink'
          }`}
        >
          Evaluated Results ({results.length})
        </button>
        <button
          type="button"
          onClick={() => setTab('report')}
          className={`pb-2.5 text-xs sm:text-sm font-semibold border-b-2 transition ${
            tab === 'report' ? 'border-accent text-accent' : 'border-transparent text-ink-muted hover:text-ink'
          }`}
        >
          Cohort Audit Report ({report?.eligibleCount ?? 0} Eligible)
        </button>
      </div>

      {releaseBanner && (
        <div className="enterprise-card p-3 text-xs text-emerald-800 dark:text-emerald-200 border-emerald-300 bg-emerald-50/70 dark:bg-emerald-950/30 flex items-center justify-between gap-2">
          <span className="flex items-center gap-2">
            <CheckCircle2 className="w-4 h-4 shrink-0" />
            {releaseBanner}
          </span>
          <button type="button" onClick={() => setReleaseBanner('')}><X className="w-4 h-4" /></button>
        </div>
      )}

      {emailSummary && emailSummary.total > 0 && (
        <section className="enterprise-card p-4 space-y-3 text-xs">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="flex flex-wrap items-center gap-3">
              <span className="inline-flex items-center gap-1.5 font-semibold text-ink">
                <Mail className="w-4 h-4 text-primary" />
                Result Release Email Notifications
              </span>
              <span className="px-2 py-0.5 rounded bg-emerald-500/15 text-emerald-700 dark:text-emerald-300 font-semibold tabular-nums">
                Sent: {emailSummary.sent}
              </span>
              <span className="px-2 py-0.5 rounded bg-amber-500/15 text-amber-700 dark:text-amber-300 font-semibold tabular-nums">
                Pending: {emailSummary.pending}
              </span>
              <span className="px-2 py-0.5 rounded bg-red-500/15 text-red-700 dark:text-red-300 font-semibold tabular-nums">
                Failed: {emailSummary.failed}
              </span>
            </div>
            <div className="flex flex-wrap items-center gap-2">
              <button
                type="button"
                onClick={() => refreshEmailSummary()}
                className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]"
              >
                <RefreshCw className="w-3.5 h-3.5" /> Refresh Status
              </button>
              {emailSummary.failed > 0 && (
                <button
                  type="button"
                  disabled={retryingEmails}
                  onClick={handleRetryFailedEmails}
                  className="btn-primary text-xs py-1 px-2.5 min-h-[30px] disabled:opacity-50"
                >
                  <Send className="w-3.5 h-3.5" />
                  {retryingEmails ? 'Retrying...' : `Retry Failed Emails (${emailSummary.failed})`}
                </button>
              )}
              <button
                type="button"
                onClick={() => setShowEmailDetails((v) => !v)}
                className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]"
              >
                {showEmailDetails ? 'Hide Details' : 'View Details'}
              </button>
            </div>
          </div>

          {showEmailDetails && (
            <div className="overflow-x-auto border border-border rounded-lg">
              <table className="w-full text-xs text-left">
                <thead className="bg-surface-alt text-[10px] uppercase tracking-wider text-ink-muted border-b border-border">
                  <tr>
                    <th className="px-3 py-2">Student</th>
                    <th className="px-3 py-2">Email</th>
                    <th className="px-3 py-2">Status</th>
                    <th className="px-3 py-2">Attempts</th>
                    <th className="px-3 py-2">Details / Error</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-border">
                  {(emailSummary.rows || []).map((row) => (
                    <tr key={row.id}>
                      <td className="px-3 py-2 font-medium text-ink">
                        {row.studentName} <span className="font-mono text-ink-muted">({row.studentCode})</span>
                      </td>
                      <td className="px-3 py-2 text-ink-muted">{row.recipientEmail}</td>
                      <td className="px-3 py-2">
                        <span
                          className={`px-2 py-0.5 rounded font-semibold ${
                            row.status === 'SENT'
                              ? 'bg-emerald-500/15 text-emerald-700 dark:text-emerald-300'
                              : row.status === 'FAILED'
                              ? 'bg-red-500/15 text-red-700 dark:text-red-300'
                              : 'bg-amber-500/15 text-amber-700 dark:text-amber-300'
                          }`}
                        >
                          {row.status}
                        </span>
                      </td>
                      <td className="px-3 py-2 tabular-nums">{row.attempts}</td>
                      <td className="px-3 py-2 text-ink-muted">
                        {row.status === 'SENT' && row.sentAt
                          ? `Delivered ${new Date(row.sentAt).toLocaleString()}`
                          : row.lastError || 'Queued for background delivery'}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
      )}

      {error && <div className="enterprise-card p-3 text-xs text-danger border-danger">{error}</div>}

      {tab === 'results' ? (
        <div className="enterprise-table-wrap">
          <div className="overflow-x-auto">
            <table className="w-full text-sm text-left">
              <thead className="bg-surface-alt text-[11px] font-semibold uppercase tracking-wider text-ink-muted border-b border-border">
                <tr>
                  <th className="px-4 py-3">Student</th>
                  <th className="px-4 py-3">Branch</th>
                  <th className="px-4 py-3">Examination</th>
                  <th className="px-4 py-3">Correct / Total</th>
                  <th className="px-4 py-3">Marks Obtained</th>
                  <th className="px-4 py-3">Percentage</th>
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
                  results.map((r) => {
                    const pct = computePercentage(r.obtainedMarks, r.totalMarks, r.percentage);
                    return (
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
                        {r.obtainedMarks}/{r.totalMarks}
                      </td>
                      <td className="px-4 py-3 font-semibold tabular-nums">{formatPct(pct)}</td>
                      <td className="px-4 py-3"><StatusBadge status={r.publicationStatus} /></td>
                      <td className="px-4 py-3 text-right space-x-2">
                        <button
                          type="button"
                          onClick={() => openAttemptAnswers({
                            attemptId: r.attemptId,
                            fullName: r.studentName,
                            studentCode: r.studentCode,
                            attendanceStatus: r.attemptStatus,
                            submissionReason: r.submissionReason,
                            submissionSummaryMessage: r.submissionSummaryMessage,
                            totalViolations: r.violationCount,
                            maxWarnings: r.maxWarnings,
                            submittedAt: r.submittedAt,
                            violationBreakdown: r.violationBreakdown,
                            violationTimeline: r.violationTimeline
                          })}
                          className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]"
                        >
                          <FileText className="w-3.5 h-3.5" /> Answers
                        </button>
                        <button type="button" onClick={() => togglePublication(r)} className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]">
                          {r.publicationStatus === 'PUBLISHED' ? 'Unpublish' : 'Publish'}
                        </button>
                      </td>
                    </tr>
                    );
                  })
                )}
              </tbody>
            </table>
          </div>
        </div>
      ) : (
        <div className="space-y-4">
          {report && (
            <div className="enterprise-card p-4 flex flex-wrap items-center justify-between gap-3 text-xs">
              <div>
                <p className="font-semibold text-sm text-ink">{report.examCode} — {report.title}</p>
                <p className="text-ink-muted mt-0.5">
                  Eligible: <strong>{report.eligibleCount}</strong> &bull;
                  Started: <strong>{report.startedCount}</strong> &bull;
                  Submitted: <strong>{report.submittedCount}</strong> &bull;
                  Auto-Submitted: <strong>{report.autoSubmittedCount}</strong> &bull;
                  Not Attended: <strong>{report.notAttendedCount}</strong>
                </p>
              </div>
              <div className="flex flex-wrap gap-2">
                <div className="relative">
                  <Search className="w-3.5 h-3.5 absolute left-2.5 top-2.5 text-ink-muted" />
                  <input
                    placeholder="Search student..."
                    value={reportSearch}
                    onChange={(e) => setReportSearch(e.target.value)}
                    className="enterprise-input pl-8 text-xs"
                  />
                </div>
                <select value={reportAttendance} onChange={(e) => setReportAttendance(e.target.value)} className="enterprise-input text-xs w-auto">
                  <option value="ALL">All Attendance</option>
                  <option value="SUBMITTED">Submitted</option>
                  <option value="AUTO_SUBMITTED">Auto-Submitted</option>
                  <option value="IN_PROGRESS">In Progress</option>
                  <option value="NOT_ATTENDED">Did Not Attend</option>
                </select>
              </div>
            </div>
          )}

          <div className="enterprise-table-wrap">
            <div className="overflow-x-auto">
              <table className="w-full text-xs text-left">
                <thead className="bg-surface-alt text-[11px] font-semibold uppercase tracking-wider text-ink-muted border-b border-border">
                  <tr>
                    <th className="px-4 py-3">Student</th>
                    <th className="px-4 py-3">Branch / CGPA</th>
                    <th className="px-4 py-3">ID Status</th>
                    <th className="px-4 py-3">Attendance &amp; Reason</th>
                    <th className="px-4 py-3">Proctoring (Tab / Screen / AI)</th>
                    <th className="px-4 py-3">Marks</th>
                    <th className="px-4 py-3 text-right">Inspect</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-border">
                  {filteredReportRows.length === 0 ? (
                    <tr><td colSpan={7} className="px-4 py-8 text-center text-ink-muted">No matching cohort rows.</td></tr>
                  ) : (
                    filteredReportRows.map((row) => (
                      <tr key={row.studentId} className="hover:bg-surface-alt/50">
                        <td className="px-4 py-3">
                          <p className="font-semibold text-ink">{row.fullName}</p>
                          <p className="font-mono text-ink-muted">{row.studentCode}</p>
                        </td>
                        <td className="px-4 py-3">
                          {row.branch} &bull; {row.cgpa ?? '—'} &bull; {row.gender || '—'}{row.pwd ? ' • PWD' : ''}
                        </td>
                        <td className="px-4 py-3"><StatusBadge status={row.idVerificationStatus} /></td>
                        <td className="px-4 py-3 space-y-1">
                          <StatusBadge status={row.attendanceStatus} />
                          {(row.attendanceStatus === 'SUBMITTED' || row.attendanceStatus === 'AUTO_SUBMITTED') && (
                            <SubmissionSummaryCard
                              status={row.attendanceStatus}
                              submissionReason={row.submissionReason}
                              submissionSummaryMessage={row.submissionSummaryMessage}
                              violationCount={row.totalViolations}
                              maxWarnings={row.maxWarnings || 5}
                              submittedAt={row.submittedAt}
                              violationBreakdown={row.violationBreakdown}
                              violationTimeline={row.violationTimeline}
                              compact={true}
                            />
                          )}
                        </td>
                        <td className="px-4 py-3 tabular-nums">
                          Tab: <strong>{row.tabSwitchCount}</strong> &bull; Screen: <strong>{row.screenShareInterruptions}</strong> &bull; Total: <strong>{row.totalViolations}</strong>
                        </td>
                        <td className="px-4 py-3 font-semibold tabular-nums">
                          {row.obtainedMarks != null
                            ? `${row.obtainedMarks}/${row.totalMarks} (${formatPct(computePercentage(row.obtainedMarks, row.totalMarks, row.percentage))})`
                            : '—'}
                          {row.subjectivePendingCount > 0 && (
                            <p className="text-[11px] text-amber-600">{row.subjectivePendingCount} subjective pending</p>
                          )}
                        </td>
                        <td className="px-4 py-3 text-right">
                          {row.attemptId ? (
                            <button type="button" onClick={() => openAttemptAnswers(row)} className="btn-secondary text-xs py-1 px-2.5 min-h-[28px]">
                              Answers &amp; Grade
                            </button>
                          ) : (
                            <span className="text-ink-muted">—</span>
                          )}
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
          </div>
        </div>
      )}

      {activeRow && (
        <div className="fixed inset-0 z-50 bg-black/50 flex items-center justify-center p-4">
          <div className="enterprise-card max-w-4xl w-full max-h-[90vh] overflow-y-auto p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-3">
              <div>
                <h3 className="font-semibold text-base text-ink">
                  Attempt Responses — {activeRow.fullName} ({activeRow.studentCode})
                </h3>
                {attemptReview && (
                  <p className="text-xs text-ink-muted mt-0.5 tabular-nums">
                    {attemptReview.examCode} &bull; {attemptReview.examinationTitle} &bull; Score:{' '}
                    <strong>{attemptReview.obtainedMarks}/{attemptReview.totalMarks}</strong> ({formatPct(attemptReview.percentage)}) &bull;{' '}
                    {attemptReview.totalQuestions} question(s)
                  </p>
                )}
              </div>
              <button type="button" onClick={() => setActiveRow(null)} aria-label="Close"><X className="w-5 h-5" /></button>
            </div>
            {(activeRow.attendanceStatus === 'SUBMITTED' || activeRow.attendanceStatus === 'AUTO_SUBMITTED') && (
              <SubmissionSummaryCard
                status={activeRow.attendanceStatus}
                submissionReason={activeRow.submissionReason}
                submissionSummaryMessage={activeRow.submissionSummaryMessage}
                violationCount={activeRow.totalViolations ?? activeRow.violationCount ?? 0}
                maxWarnings={activeRow.maxWarnings || 5}
                submittedAt={activeRow.submittedAt}
                violationBreakdown={activeRow.violationBreakdown}
                violationTimeline={activeRow.violationTimeline}
              />
            )}
            {reviewLoading ? (
              <p className="text-sm text-ink-muted py-6 text-center">Loading question-wise responses...</p>
            ) : reviewError ? (
              <div className="p-3 rounded border border-danger/50 bg-red-500/10 text-xs text-danger">{reviewError}</div>
            ) : !attemptReview || (attemptReview.questions || []).length === 0 ? (
              <p className="text-sm text-ink-muted">No questions are linked to this examination attempt.</p>
            ) : (
              <div className="space-y-4">
                <div className="grid grid-cols-2 sm:grid-cols-5 gap-2 text-xs">
                  <div className="p-2.5 rounded border border-border bg-surface-alt/60 text-center">
                    <p className="text-[10px] uppercase tracking-wider text-ink-muted">Correct</p>
                    <p className="text-base font-bold text-success tabular-nums">{attemptReview.correctCount}</p>
                  </div>
                  <div className="p-2.5 rounded border border-border bg-surface-alt/60 text-center">
                    <p className="text-[10px] uppercase tracking-wider text-ink-muted">Incorrect</p>
                    <p className="text-base font-bold text-danger tabular-nums">{attemptReview.incorrectCount}</p>
                  </div>
                  <div className="p-2.5 rounded border border-border bg-surface-alt/60 text-center">
                    <p className="text-[10px] uppercase tracking-wider text-ink-muted">Unanswered</p>
                    <p className="text-base font-bold text-ink-muted tabular-nums">{attemptReview.unansweredCount}</p>
                  </div>
                  <div className="p-2.5 rounded border border-border bg-surface-alt/60 text-center">
                    <p className="text-[10px] uppercase tracking-wider text-ink-muted">Manual/Pending</p>
                    <p className="text-base font-bold text-warning tabular-nums">{attemptReview.manualOrPendingCount}</p>
                  </div>
                  <div className="p-2.5 rounded border border-border bg-surface-alt/60 text-center col-span-2 sm:col-span-1">
                    <p className="text-[10px] uppercase tracking-wider text-ink-muted">Total Qs</p>
                    <p className="text-base font-bold text-ink tabular-nums">{attemptReview.totalQuestions}</p>
                  </div>
                </div>

                {attemptReview.questions.map((q) => {
                  const isSubjective = ['SHORT_ANSWER', 'PARAGRAPH', 'THEORY'].includes(q.questionType);
                  const outcomeBadge =
                    q.outcomeStatus === 'CORRECT'
                      ? 'bg-emerald-500/15 text-emerald-700 dark:text-emerald-300 border-emerald-500/30'
                      : q.outcomeStatus === 'INCORRECT'
                      ? 'bg-red-500/15 text-red-700 dark:text-red-300 border-red-500/30'
                      : q.outcomeStatus === 'MANUAL_EVALUATED'
                      ? 'bg-blue-500/15 text-blue-700 dark:text-blue-300 border-blue-500/30'
                      : q.outcomeStatus === 'PENDING_EVALUATION'
                      ? 'bg-amber-500/15 text-amber-700 dark:text-amber-300 border-amber-500/30'
                      : 'bg-surface-alt text-ink-muted border-border';

                  return (
                    <div key={`${q.questionId}-${q.questionNumber}`} className="p-4 rounded-xl border border-border bg-surface-alt/30 space-y-3 text-xs">
                      <div className="flex flex-wrap items-start justify-between gap-2">
                        <div className="flex flex-wrap items-center gap-2">
                          <span className="px-2 py-0.5 rounded bg-primary text-white font-bold tabular-nums">
                            Q{q.questionNumber}
                          </span>
                          <span className="px-2 py-0.5 rounded border border-border bg-surface font-semibold text-ink-muted">
                            {q.questionType}
                          </span>
                          {q.subject && <span className="text-ink-muted">{q.subject}</span>}
                        </div>
                        <div className="flex flex-wrap items-center gap-2">
                          <span className={`px-2 py-0.5 rounded border font-semibold ${outcomeBadge}`}>
                            {(q.outcomeStatus || '').replace(/_/g, ' ')}
                          </span>
                          <span className="font-bold text-ink tabular-nums">
                            {q.marksAwarded != null ? q.marksAwarded : '—'} / {q.maxMarks} marks
                          </span>
                        </div>
                      </div>

                      <div className="text-sm text-ink leading-relaxed">
                        <MathText text={q.questionText} />
                      </div>

                      {(q.imageUrl || (Array.isArray(q.additionalImageUrls) && q.additionalImageUrls.length > 0)) && (
                        <div className="flex flex-wrap gap-3">
                          {q.imageUrl && (
                            <QuestionImage
                              src={q.imageUrl}
                              alt={q.imageOriginalName || `Question ${q.questionNumber} diagram`}
                              maxHeightClass="max-h-64"
                            />
                          )}
                          {(q.additionalImageUrls || []).map((imgUrl, idx) => (
                            <QuestionImage
                              key={`${q.questionId}-add-img-${idx}`}
                              src={imgUrl}
                              alt={`Question ${q.questionNumber} diagram ${idx + 2}`}
                              maxHeightClass="max-h-64"
                            />
                          ))}
                        </div>
                      )}

                      {Array.isArray(q.options) && q.options.length > 0 && (
                        <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                          {q.options.map((opt) => {
                            const selected = Boolean(opt.selectedByStudent);
                            const correct = Boolean(opt.isCorrect);
                            const cardTone =
                              selected && correct
                                ? 'border-emerald-500 bg-emerald-500/10'
                                : selected && !correct
                                ? 'border-red-500 bg-red-500/10'
                                : correct
                                ? 'border-emerald-400/70 bg-emerald-500/5'
                                : 'border-border bg-surface';
                            return (
                              <div key={opt.id} className={`p-3 rounded-lg border ${cardTone} space-y-1.5 min-w-0`}>
                                <div className="flex flex-wrap items-center justify-between gap-1.5">
                                  <span className="font-bold text-ink">{opt.optionLabel}.</span>
                                  <div className="flex flex-wrap items-center gap-1">
                                    {selected && (
                                      <span className="px-1.5 py-0.5 rounded bg-primary/15 text-primary border border-primary/30 text-[10px] font-semibold">
                                        Student Selected
                                      </span>
                                    )}
                                    {correct && (
                                      <span className="px-1.5 py-0.5 rounded bg-emerald-500/15 text-emerald-700 dark:text-emerald-300 border border-emerald-500/30 text-[10px] font-semibold">
                                        Correct Answer
                                      </span>
                                    )}
                                  </div>
                                </div>
                                <OptionContent option={opt} maxImageHeightClass="max-h-40" />
                              </div>
                            );
                          })}
                        </div>
                      )}

                      {(isSubjective || q.questionType === 'TRUE_FALSE') && (
                        <div className="space-y-1.5 pt-1">
                          <div className="p-2.5 rounded border border-border bg-surface">
                            <p className="font-semibold text-ink mb-1">Student Response:</p>
                            {q.submittedAnswer ? (
                              <MathText text={q.submittedAnswer} />
                            ) : (
                              <span className="italic text-ink-muted">Unanswered</span>
                            )}
                          </div>
                          {q.correctAnswer && (
                            <div className="p-2.5 rounded border border-emerald-500/30 bg-emerald-500/5">
                              <p className="font-semibold text-emerald-700 dark:text-emerald-300 mb-1">Correct Answer:</p>
                              <MathText text={q.correctAnswer} />
                            </div>
                          )}
                        </div>
                      )}

                      {q.questionType !== 'TRUE_FALSE' && !isSubjective && (
                        <p className="text-ink-muted">
                          <strong>Selected:</strong>{' '}
                          {q.submittedAnswer ? <MathText text={q.submittedAnswer} inline /> : <span className="italic">Unanswered</span>}
                        </p>
                      )}

                      {q.markingRubric && (
                        <div className="p-2.5 rounded border border-border bg-surface/70 text-ink-muted">
                          <strong className="text-ink">Marking Rubric:</strong> <MathText text={q.markingRubric} inline />
                        </div>
                      )}
                      {q.explanation && (
                        <div className="p-2.5 rounded border border-border bg-surface/70 text-ink-muted">
                          <strong className="text-ink">Explanation:</strong> <MathText text={q.explanation} inline />
                        </div>
                      )}
                      {q.evaluatorRemarks && (
                        <p className="text-accent">
                          <strong>Evaluator Remarks:</strong> {q.evaluatorRemarks}
                        </p>
                      )}

                      {q.answerId != null ? (
                        <div className="flex flex-wrap items-center gap-2 pt-2 border-t border-border/70">
                          <label className="text-ink-muted">Marks (max {q.maxMarks}):</label>
                          <input
                            type="number"
                            min="0"
                            max={q.maxMarks}
                            value={gradeInputs[q.answerId]?.marksAwarded ?? 0}
                            onChange={(e) => setGradeInputs({
                              ...gradeInputs,
                              [q.answerId]: { ...gradeInputs[q.answerId], marksAwarded: e.target.value }
                            })}
                            className="enterprise-input w-20 text-xs"
                          />
                          <input
                            placeholder="Evaluator remarks"
                            value={gradeInputs[q.answerId]?.evaluatorRemarks ?? ''}
                            onChange={(e) => setGradeInputs({
                              ...gradeInputs,
                              [q.answerId]: { ...gradeInputs[q.answerId], evaluatorRemarks: e.target.value }
                            })}
                            className="enterprise-input flex-1 min-w-[160px] text-xs"
                          />
                          <button type="button" onClick={() => submitSubjectiveGrade(q.answerId)} className="btn-primary text-xs py-1 px-2.5 min-h-[30px]">
                            Save Grade
                          </button>
                        </div>
                      ) : (
                        <p className="text-[11px] italic text-ink-muted pt-1 border-t border-border/70">
                          Not answered by student (no response record to grade).
                        </p>
                      )}
                    </div>
                  );
                })}
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
