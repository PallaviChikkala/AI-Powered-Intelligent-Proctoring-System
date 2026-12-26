import React, { useEffect, useMemo, useState } from 'react';
import { Award, Eye, FileText, Search, Send, TrendingUp, X } from 'lucide-react';
import { api } from '../../api/client';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import SubmissionSummaryCard from '../../components/SubmissionSummaryCard';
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

export default function AdminResultsPage() {
  const [results, setResults] = useState([]);
  const [exams, setExams] = useState([]);
  const [examFilter, setExamFilter] = useState('');
  const [tab, setTab] = useState('results'); // results | report
  const [report, setReport] = useState(null);
  const [reportSearch, setReportSearch] = useState('');
  const [reportAttendance, setReportAttendance] = useState('ALL');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  // Attempt answer detail & subjective grading modal
  const [activeRow, setActiveRow] = useState(null);
  const [answers, setAnswers] = useState([]);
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
        const repRes = await api.get(`/results/exam/${targetExamId}/report`);
        setReport(repRes.data?.data || null);
      } else {
        setReport(null);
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
    await api.post(`/results/exam/${target}/publication?status=${status}`);
    loadData();
  };

  const openAttemptAnswers = async (row) => {
    if (!row.attemptId) return;
    setActiveRow(row);
    const res = await api.get(`/results/attempt/${row.attemptId}/answers`);
    const list = res.data?.data || [];
    setAnswers(list);
    const init = {};
    list.forEach((a) => {
      init[a.answerId] = {
        marksAwarded: a.marksAwarded ?? 0,
        evaluatorRemarks: a.evaluatorRemarks || ''
      };
    });
    setGradeInputs(init);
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
                <button type="button" onClick={() => publishAllForExam('PUBLISHED')} className="btn-primary text-xs">
                  <Send className="w-3.5 h-3.5" /> Release Exam Results
                </button>
                <button type="button" onClick={() => publishAllForExam('PENDING')} className="btn-secondary text-xs">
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
          <div className="enterprise-card max-w-3xl w-full max-h-[88vh] overflow-y-auto p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-3">
              <h3 className="font-semibold text-base text-ink">
                Attempt Responses — {activeRow.fullName} ({activeRow.studentCode})
              </h3>
              <button type="button" onClick={() => setActiveRow(null)}><X className="w-5 h-5" /></button>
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
            {answers.length === 0 ? (
              <p className="text-sm text-ink-muted">No recorded responses for this attempt.</p>
            ) : (
              <div className="space-y-3">
                {answers.map((a) => (
                  <div key={a.answerId} className="p-4 rounded border border-border bg-surface-alt/40 space-y-2 text-xs">
                    <div className="flex items-center justify-between gap-2">
                      <span className="font-semibold text-ink">[{a.questionType}] {a.questionText}</span>
                      <StatusBadge status={a.evaluationStatus} />
                    </div>
                    <p className="text-ink-muted">
                      <strong>Student Response:</strong>{' '}
                      {a.submittedTextAnswer || a.selectedOptionText || (a.submittedBooleanAnswer != null ? String(a.submittedBooleanAnswer) : 'Unanswered')}
                    </p>
                    {a.expectedAnswer && (
                      <p className="text-ink-muted"><strong>Expected / Rubric:</strong> {a.expectedAnswer}</p>
                    )}
                    <div className="flex flex-wrap items-center gap-2 pt-1">
                      <label className="text-ink-muted">Marks (max {a.maxMarks}):</label>
                      <input
                        type="number"
                        min="0"
                        max={a.maxMarks}
                        value={gradeInputs[a.answerId]?.marksAwarded ?? 0}
                        onChange={(e) => setGradeInputs({
                          ...gradeInputs,
                          [a.answerId]: { ...gradeInputs[a.answerId], marksAwarded: e.target.value }
                        })}
                        className="enterprise-input w-20 text-xs"
                      />
                      <input
                        placeholder="Evaluator remarks"
                        value={gradeInputs[a.answerId]?.evaluatorRemarks ?? ''}
                        onChange={(e) => setGradeInputs({
                          ...gradeInputs,
                          [a.answerId]: { ...gradeInputs[a.answerId], evaluatorRemarks: e.target.value }
                        })}
                        className="enterprise-input flex-1 min-w-[160px] text-xs"
                      />
                      <button type="button" onClick={() => submitSubjectiveGrade(a.answerId)} className="btn-primary text-xs py-1 px-2.5 min-h-[30px]">
                        Save Grade
                      </button>
                    </div>
                  </div>
                ))}
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
