import React, { Suspense, lazy, useEffect, useState } from 'react';
import { Edit3, Filter, Plus, RotateCcw, Send, Trash2, X } from 'lucide-react';
import { api } from '../../api/client';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import ExamQuestionsEditor, { validateInlineQuestion } from '../../components/admin/ExamQuestionsEditor';
import TiltCard3D from '../../components/3d/TiltCard3D';
import StatCard3D from '../../components/3d/StatCard3D';
import SectionReveal3D from '../../components/3d/SectionReveal3D';
import Scene3DBanner from '../../components/3d/Scene3DBanner';

const FeatureScene3D = lazy(() => import('../../components/3d/FeatureScene3D'));

function toLocalInputValue(dateObj) {
  const pad = (n) => String(n).padStart(2, '0');
  return `${dateObj.getFullYear()}-${pad(dateObj.getMonth() + 1)}-${pad(dateObj.getDate())}T${pad(dateObj.getHours())}:${pad(dateObj.getMinutes())}`;
}

const DEFAULT_ELIG_FILTERS = {
  department: 'ALL',
  branch: 'ALL',
  gender: 'ALL',
  pwd: 'ALL',
  minCgpa: '',
  maxCgpa: '',
  maxActiveBacklogs: '',
  graduationBatch: 'ALL'
};

function parseSavedFilters(json) {
  if (!json) return { ...DEFAULT_ELIG_FILTERS };
  try {
    const parsed = JSON.parse(json);
    return {
      department: parsed.department || 'ALL',
      branch: parsed.branch || 'ALL',
      gender: parsed.gender || 'ALL',
      pwd: parsed.pwd || 'ALL',
      minCgpa: parsed.minCgpa ?? '',
      maxCgpa: parsed.maxCgpa ?? '',
      maxActiveBacklogs: parsed.maxActiveBacklogs ?? '',
      graduationBatch: parsed.graduationBatch || 'ALL'
    };
  } catch {
    return { ...DEFAULT_ELIG_FILTERS };
  }
}

export default function ExaminationManagementPage() {
  const [exams, setExams] = useState([]);
  const [eligOptions, setEligOptions] = useState({
    activeBatchId: null,
    activeBatchName: null,
    branches: [],
    departments: [],
    graduationBatches: [],
    genders: []
  });
  const [eligFilters, setEligFilters] = useState({ ...DEFAULT_ELIG_FILTERS });
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');

  const [showModal, setShowModal] = useState(false);
  const [editingId, setEditingId] = useState(null);
  const [form, setForm] = useState(null);
  const [examQuestions, setExamQuestions] = useState([]);
  const [loadingQuestions, setLoadingQuestions] = useState(false);

  const loadAll = async () => {
    setLoading(true);
    try {
      const [eRes, optRes] = await Promise.all([
        api.get('/examinations'),
        api.get('/students/eligibility-options')
      ]);
      setExams(eRes.data?.data || []);
      if (optRes.data?.data) {
        setEligOptions(optRes.data.data);
      }
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadAll();
    // Periodically sync with backend scheduler so Scheduled -> Ongoing -> Completed updates automatically.
    const timer = setInterval(() => {
      api.get('/examinations')
        .then((res) => setExams(res.data?.data || []))
        .catch(() => {});
    }, 10000);
    return () => clearInterval(timer);
  }, []);

  const refreshEligibilityOptions = async () => {
    try {
      const optRes = await api.get('/students/eligibility-options');
      if (optRes.data?.data) {
        setEligOptions(optRes.data.data);
      }
    } catch (err) {
      setError(err.message);
    }
  };

  const openCreateModal = async () => {
    const now = new Date();
    const start = new Date(now.getTime() + 10 * 60 * 1000);
    const end = new Date(start.getTime() + 60 * 60 * 1000);
    const freshFilters = { ...DEFAULT_ELIG_FILTERS };
    setEditingId(null);
    setForm({
      examCode: `PLC-${now.getFullYear()}-${String(exams.length + 1).padStart(3, '0')}`,
      title: '',
      description: '',
      instructions: '1. Keep webcam and microphone active.\n2. Share your entire screen before entering.',
      departmentScope: 'ALL',
      durationMinutes: 45,
      totalMarks: 10,
      passingMarks: 5,
      startTime: toLocalInputValue(start),
      endTime: toLocalInputValue(end),
      status: 'DRAFT',
      requireIdVerification: true,
      requireCamera: true,
      requireMicrophone: true,
      requireScreenShare: true,
      subject: '',
      tabSwitchPolicy: 'WARN',
      maxTabSwitches: 3,
      blockOnScreenShareStop: true,
      releaseResultsAutomatically: false,
      eligibilityFilterJson: JSON.stringify(freshFilters),
      questionIds: []
    });
    setExamQuestions([]);
    setError('');
    setEligFilters(freshFilters);
    setShowModal(true);
    await refreshEligibilityOptions();
  };

  const updateEligibilityFilter = (key, value) => {
    const next = { ...eligFilters, [key]: value };
    setEligFilters(next);
    setForm((prev) => (prev ? { ...prev, eligibilityFilterJson: JSON.stringify(next) } : prev));
  };

  const resetEligibilityFilters = () => {
    const clean = { ...DEFAULT_ELIG_FILTERS };
    setEligFilters(clean);
    setForm((prev) => (prev ? { ...prev, eligibilityFilterJson: JSON.stringify(clean) } : prev));
  };

  const openEditModal = async (exam) => {
    const savedFilters = parseSavedFilters(exam.eligibilityFilterJson);
    setEditingId(exam.id);
    setError('');
    setForm({
      examCode: exam.examCode,
      title: exam.title,
      description: exam.description || '',
      instructions: exam.instructions || '',
      departmentScope: exam.departmentScope || 'ALL',
      durationMinutes: exam.durationMinutes,
      totalMarks: exam.totalMarks,
      passingMarks: exam.passingMarks,
      startTime: exam.startTime.slice(0, 16),
      endTime: exam.endTime.slice(0, 16),
      status: exam.status,
      requireIdVerification: exam.requireIdVerification,
      requireCamera: exam.requireCamera,
      requireMicrophone: exam.requireMicrophone,
      requireScreenShare: exam.requireScreenShare,
      subject: exam.subject || '',
      tabSwitchPolicy: exam.tabSwitchPolicy || 'WARN',
      maxTabSwitches: exam.maxTabSwitches ?? 3,
      blockOnScreenShareStop: exam.blockOnScreenShareStop ?? true,
      releaseResultsAutomatically: Boolean(exam.releaseResultsAutomatically),
      eligibilityFilterJson: exam.eligibilityFilterJson || JSON.stringify(savedFilters),
      questionIds: exam.questionIds || []
    });
    setEligFilters(savedFilters);
    setExamQuestions([]);
    setShowModal(true);

    refreshEligibilityOptions();

    setLoadingQuestions(true);
    try {
      const qRes = await api.get(`/examinations/${exam.id}/questions`);
      const loaded = (qRes.data?.data || []).map((q, idx) => ({
        localKey: `existing-${q.id}`,
        id: q.id,
        questionType: q.questionType || 'MCQ',
        questionText: q.questionText || '',
        subject: q.subject || exam.subject || 'General',
        topic: q.topic || '',
        difficulty: q.difficulty || 'MEDIUM',
        marks: q.marks ?? 1,
        explanation: q.explanation || '',
        expectedAnswer: q.expectedAnswer || '',
        correctBooleanAnswer: q.correctBooleanAnswer ?? (
          q.questionType === 'TRUE_FALSE' && Array.isArray(q.options)
            ? q.options.some((o) => String(o.optionText).toLowerCase() === 'true' && o.isCorrect)
            : true
        ),
        options: Array.isArray(q.options) ? q.options.map((o, i) => ({ ...o, sortOrder: o.sortOrder ?? i })) : [],
        imageUrl: q.imageUrl || null,
        imageOriginalName: q.imageOriginalName || null,
        pendingImageFile: null,
        pendingImagePreviewUrl: null,
        removeImage: false,
        dirty: false,
        questionOrder: q.questionOrder ?? idx + 1
      }));
      setExamQuestions(loaded);
    } catch (err) {
      setError(`Could not load exam questions: ${err.message}`);
    } finally {
      setLoadingQuestions(false);
    }
  };

  const cleanupPendingPreviews = (list = examQuestions) => {
    list.forEach((q) => {
      if (q.pendingImagePreviewUrl) {
        URL.revokeObjectURL(q.pendingImagePreviewUrl);
      }
    });
  };

  const closeModal = () => {
    cleanupPendingPreviews();
    setShowModal(false);
    setExamQuestions([]);
  };

  const persistInlineQuestions = async () => {
    const orderedIds = [];
    for (let i = 0; i < examQuestions.length; i++) {
      const q = examQuestions[i];
      const err = validateInlineQuestion(q, `Question ${i + 1}`);
      if (err) throw new Error(err);

      const subjectVal = (q.subject || form.subject || form.title || 'General').trim().slice(0, 100);
      const topicVal = (q.topic || subjectVal).trim().slice(0, 120);
      const qPayload = {
        subject: subjectVal,
        topic: topicVal,
        difficulty: q.difficulty || 'MEDIUM',
        questionType: q.questionType || 'MCQ',
        questionText: q.questionText.trim(),
        explanation: q.explanation?.trim() || null,
        marks: Number(q.marks),
        sourceType: 'MANUAL',
        approvalStatus: 'APPROVED',
        correctBooleanAnswer: q.questionType === 'TRUE_FALSE' ? Boolean(q.correctBooleanAnswer) : null,
        expectedAnswer: q.expectedAnswer?.trim() || null,
        options: Array.isArray(q.options)
          ? q.options.map((o, oi) => ({
              optionLabel: o.optionLabel || String.fromCharCode(65 + oi),
              optionText: o.optionText.trim(),
              isCorrect: Boolean(o.isCorrect),
              sortOrder: oi
            }))
          : []
      };

      let savedId = q.id;
      if (!savedId) {
        const res = await api.post('/questions', qPayload);
        savedId = res.data?.data?.id;
      } else if (q.dirty) {
        await api.put(`/questions/${savedId}`, qPayload);
      }

      if (savedId) {
        if (q.pendingImageFile) {
          const fd = new FormData();
          fd.append('file', q.pendingImageFile);
          await api.post(`/questions/${savedId}/image`, fd);
        } else if (q.removeImage && q.imageUrl) {
          await api.delete(`/questions/${savedId}/image`);
        }
        orderedIds.push(savedId);
      }
    }
    return orderedIds;
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError('');
    setSaving(true);
    try {
      const orderedQuestionIds = await persistInlineQuestions();
      const payload = {
        ...form,
        eligibilityFilterJson: JSON.stringify(eligFilters),
        questionIds: orderedQuestionIds,
        durationMinutes: Number(form.durationMinutes),
        totalMarks: Number(form.totalMarks),
        passingMarks: Number(form.passingMarks),
        startTime: form.startTime.length === 16 ? `${form.startTime}:00` : form.startTime,
        endTime: form.endTime.length === 16 ? `${form.endTime}:00` : form.endTime
      };
      delete payload.eligibleStudentIds;
      if (editingId) {
        await api.put(`/examinations/${editingId}`, payload);
      } else {
        await api.post('/examinations', payload);
      }
      closeModal();
      loadAll();
    } catch (err) {
      setError(err.message);
    } finally {
      setSaving(false);
    }
  };

  const publishExam = async (id) => {
    setError('');
    try {
      await api.post(`/examinations/${id}/publish`);
      loadAll();
    } catch (err) {
      setError(err.message);
    }
  };

  const deleteDraft = async (id) => {
    if (!window.confirm('Delete this draft examination?')) return;
    try {
      await api.delete(`/examinations/${id}`);
      loadAll();
    } catch (err) {
      setError(err.message);
    }
  };

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Assessment Operations"
        title="Examination Management"
        description="Create exams, configure eligibility criteria, author questions with diagrams, and publish. Examinations start and close automatically on schedule."
        actions={
          <button type="button" onClick={openCreateModal} className="btn-primary">
            <Plus className="w-3.5 h-3.5" /> Create Examination
          </button>
        }
      />

      <Scene3DBanner
        scene="admin-exams"
        badge="3D Examination Operations"
        title="Assessment Scheduling & Control"
        subtitle="Create, schedule, and publish placement assessments with proctoring policies and cohort assignments."
      />

      <SectionReveal3D className="grid grid-cols-1 lg:grid-cols-12 gap-4 items-stretch">
        <TiltCard3D className="lg:col-span-4 glass-3d p-5 flex items-center justify-between gap-4" maxTilt={4}>
          <div>
            <p className="text-[11px] font-semibold uppercase tracking-wider text-secondary">
              3D Exam Operations
            </p>
            <h3 className="text-base font-bold text-ink mt-1">Assessment Scheduler</h3>
            <p className="text-xs text-ink-muted mt-1">
              Configure durations, proctoring policies, question sets, and eligible cohorts.
            </p>
          </div>
          <div className="w-20 h-20 shrink-0">
            <Suspense fallback={null}>
              <FeatureScene3D variant="exam-cube" className="w-20 h-20" />
            </Suspense>
          </div>
        </TiltCard3D>
        <div className="lg:col-span-8 grid grid-cols-2 sm:grid-cols-4 gap-3.5">
          <StatCard3D label="Total Exams" value={exams.length} tone="text-primary bg-primary/10" />
          <StatCard3D label="Ongoing" value={exams.filter((e) => e.status === 'ACTIVE').length} tone="text-success bg-emerald-500/10" />
          <StatCard3D label="Scheduled" value={exams.filter((e) => e.status === 'SCHEDULED' || e.status === 'PUBLISHED').length} tone="text-accent bg-accent/10" />
          <StatCard3D label="Completed" value={exams.filter((e) => e.status === 'COMPLETED' || e.status === 'CLOSED' || e.status === 'EXPIRED').length} tone="text-secondary bg-secondary/10" />
        </div>
      </SectionReveal3D>

      {error && <div className="enterprise-card p-3 text-xs text-danger border-danger">{error}</div>}

      <div className="enterprise-table-wrap">
        <div className="overflow-x-auto">
          <table className="w-full text-sm text-left">
            <thead className="bg-surface-alt text-[11px] font-semibold uppercase tracking-wider text-ink-muted border-b border-border">
              <tr>
                <th className="px-4 py-3">Code</th>
                <th className="px-4 py-3">Title &amp; Scope</th>
                <th className="px-4 py-3">Schedule Window</th>
                <th className="px-4 py-3">Duration / Marks</th>
                <th className="px-4 py-3">Questions / Cohort</th>
                <th className="px-4 py-3">Status</th>
                <th className="px-4 py-3 text-right">Actions</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-border">
              {loading ? (
                <tr><td colSpan={7} className="px-4 py-8 text-center text-ink-muted">Loading examinations...</td></tr>
              ) : exams.map((e) => (
                <tr key={e.id} className="hover:bg-surface-alt/50">
                  <td className="px-4 py-3 font-mono text-xs font-semibold text-ink">{e.examCode}</td>
                  <td className="px-4 py-3">
                    <p className="font-medium text-ink">{e.title}</p>
                    <p className="text-xs text-ink-muted">Dept: {e.departmentScope}</p>
                  </td>
                  <td className="px-4 py-3 text-xs text-ink-muted tabular-nums">
                    <div>{new Date(e.startTime).toLocaleString()}</div>
                    <div>to {new Date(e.endTime).toLocaleString()}</div>
                  </td>
                  <td className="px-4 py-3 text-xs tabular-nums">
                    {e.durationMinutes} min &bull; {e.totalMarks} marks
                  </td>
                  <td className="px-4 py-3 text-xs tabular-nums">
                    {e.assignedQuestionCount} Qs &bull; {e.eligibleStudentCount ?? 0} eligible
                  </td>
                  <td className="px-4 py-3"><StatusBadge status={e.status} /></td>
                  <td className="px-4 py-3 text-right">
                    <div className="inline-flex items-center gap-1.5">
                      <button type="button" title="Edit" onClick={() => openEditModal(e)} className="p-1.5 rounded hover:bg-surface-alt">
                        <Edit3 className="w-4 h-4 text-ink" />
                      </button>
                      {e.status === 'DRAFT' && (
                        <>
                          <button type="button" title="Publish and schedule automatically" onClick={() => publishExam(e.id)} className="btn-primary text-xs py-1 px-2.5 min-h-[30px]">
                            <Send className="w-3 h-3" /> Publish
                          </button>
                          <button type="button" title="Delete Draft" onClick={() => deleteDraft(e.id)} className="p-1.5 rounded hover:bg-surface-alt">
                            <Trash2 className="w-4 h-4 text-danger" />
                          </button>
                        </>
                      )}
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      {showModal && form && (
        <div className="fixed inset-0 z-50 bg-black/50 flex items-center justify-center p-4">
          <div className="enterprise-card max-w-4xl w-full max-h-[90vh] overflow-y-auto p-5 sm:p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-3">
              <h3 className="font-semibold text-base text-ink">
                {editingId ? (form.status !== 'DRAFT' ? 'View Examination (Locked)' : 'Edit Examination') : 'Create Placement Examination'}
              </h3>
              <button type="button" onClick={closeModal}><X className="w-5 h-5" /></button>
            </div>
            {editingId && form.status !== 'DRAFT' && (
              <div className="p-3 rounded-lg border border-amber-400/60 bg-amber-50/70 dark:bg-amber-950/40 text-xs text-amber-900 dark:text-amber-200">
                This examination has been published (status: <strong>{form.status}</strong>) and is locked against modifications to protect scheduling and assessment integrity.
              </div>
            )}
            {error && (
              <div className="p-3 rounded-lg border border-danger/50 bg-red-500/10 text-xs text-danger">
                {error}
              </div>
            )}
            <form onSubmit={handleSubmit} className="space-y-4 text-sm">
              <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                <div>
                  <label className="text-xs font-medium text-ink-muted">Exam Code *</label>
                  <input required value={form.examCode} onChange={(e) => setForm({ ...form, examCode: e.target.value })} className="enterprise-input mt-1" />
                </div>
                <div className="sm:col-span-2">
                  <label className="text-xs font-medium text-ink-muted">Examination Title *</label>
                  <input required value={form.title} onChange={(e) => setForm({ ...form, title: e.target.value })} className="enterprise-input mt-1" />
                </div>
              </div>

              <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
                <div>
                  <label className="text-xs font-medium text-ink-muted">Department Scope</label>
                  <input value={form.departmentScope} onChange={(e) => setForm({ ...form, departmentScope: e.target.value })} className="enterprise-input mt-1" />
                </div>
                <div>
                  <label className="text-xs font-medium text-ink-muted">Duration (min) *</label>
                  <input type="number" min="5" required value={form.durationMinutes} onChange={(e) => setForm({ ...form, durationMinutes: e.target.value })} className="enterprise-input mt-1" />
                </div>
                <div>
                  <label className="text-xs font-medium text-ink-muted">Total Marks *</label>
                  <input type="number" min="1" required value={form.totalMarks} onChange={(e) => setForm({ ...form, totalMarks: e.target.value })} className="enterprise-input mt-1" />
                </div>
                <div>
                  <label className="text-xs font-medium text-ink-muted">Passing Marks</label>
                  <input type="number" min="0" value={form.passingMarks} onChange={(e) => setForm({ ...form, passingMarks: e.target.value })} className="enterprise-input mt-1" />
                </div>
              </div>

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <div>
                  <label className="text-xs font-medium text-ink-muted">Start Date &amp; Time *</label>
                  <input type="datetime-local" required value={form.startTime} onChange={(e) => setForm({ ...form, startTime: e.target.value })} className="enterprise-input mt-1" />
                </div>
                <div>
                  <label className="text-xs font-medium text-ink-muted">End Date &amp; Time *</label>
                  <input type="datetime-local" required value={form.endTime} onChange={(e) => setForm({ ...form, endTime: e.target.value })} className="enterprise-input mt-1" />
                </div>
              </div>

              <div>
                <label className="text-xs font-medium text-ink-muted">Instructions</label>
                <textarea rows={3} value={form.instructions} onChange={(e) => setForm({ ...form, instructions: e.target.value })} className="enterprise-input mt-1" />
              </div>

              <div className="flex flex-wrap gap-4 p-3 rounded bg-surface-alt border border-border text-xs font-medium">
                {[
                  ['requireIdVerification', 'Require ID Verification'],
                  ['requireCamera', 'Require Camera'],
                  ['requireMicrophone', 'Require Microphone'],
                  ['requireScreenShare', 'Require Entire Screen Share'],
                  ['blockOnScreenShareStop', 'Block Exam on Sharing Stop'],
                  ['releaseResultsAutomatically', 'Auto-Release Results Upon Submit']
                ].map(([key, label]) => (
                  <label key={key} className="inline-flex items-center gap-2 cursor-pointer">
                    <input
                      type="checkbox"
                      checked={Boolean(form[key])}
                      onChange={(e) => setForm({ ...form, [key]: e.target.checked })}
                    />
                    {label}
                  </label>
                ))}
              </div>

              <div className="grid grid-cols-1 sm:grid-cols-3 gap-3 p-3 rounded bg-surface-alt border border-border text-xs">
                <div>
                  <label className="text-xs font-medium text-ink-muted">Subject</label>
                  <input value={form.subject || ''} onChange={(e) => setForm({ ...form, subject: e.target.value })} placeholder="e.g. Data Structures" className="enterprise-input mt-1" />
                </div>
                <div>
                  <label className="text-xs font-medium text-ink-muted">Tab-Switch Policy</label>
                  <select value={form.tabSwitchPolicy || 'WARN'} onChange={(e) => setForm({ ...form, tabSwitchPolicy: e.target.value })} className="enterprise-input mt-1">
                    <option value="WARN">Warn &amp; Record Incident</option>
                    <option value="RESTRICT">Restrict &amp; Record Incident</option>
                    <option value="AUTO_SUBMIT">Auto-Submit at Threshold</option>
                  </select>
                </div>
                <div>
                  <label className="text-xs font-medium text-ink-muted">Max Tab Switches Allowed</label>
                  <input type="number" min="1" max="50" value={form.maxTabSwitches ?? 3} onChange={(e) => setForm({ ...form, maxTabSwitches: Number(e.target.value) })} className="enterprise-input mt-1" />
                </div>
              </div>

              {loadingQuestions ? (
                <div className="border border-border rounded-xl p-6 text-center text-xs text-ink-muted">
                  Loading examination questions...
                </div>
              ) : (
                <ExamQuestionsEditor
                  questions={examQuestions}
                  onChange={setExamQuestions}
                  defaultSubject={form.subject || form.title || 'General'}
                  onSyncTotalMarks={(sum) => {
                    if (sum > 0) {
                      setForm((prev) => ({
                        ...prev,
                        totalMarks: sum,
                        passingMarks: Math.min(Number(prev.passingMarks) || 0, sum)
                      }));
                    }
                  }}
                />
              )}

              <div className="border border-border rounded-xl p-3.5 space-y-3 bg-surface-alt/30">
                <div className="flex flex-wrap items-start justify-between gap-2">
                  <div>
                    <p className="text-xs font-semibold uppercase tracking-wider text-ink flex items-center gap-1.5">
                      <Filter className="w-3.5 h-3.5 text-accent" /> Eligibility Filters (Automatic from Active Master Sheet)
                    </p>
                    <p className="text-[11px] text-ink-muted mt-0.5">
                      {eligOptions.activeBatchId ? (
                        <>Eligibility criteria are applied automatically against the latest active Master Sheet ({eligOptions.activeBatchName || `Batch #${eligOptions.activeBatchId}`}).</>
                      ) : (
                        <span className="text-warning font-medium">No active Master Sheet uploaded. Upload and activate a Master Sheet before publishing.</span>
                      )}
                    </p>
                  </div>
                  <button type="button" onClick={resetEligibilityFilters} className="btn-secondary text-xs py-1 px-2.5 min-h-[28px]">
                    <RotateCcw className="w-3 h-3" /> Reset Filters
                  </button>
                </div>

                <div className="grid grid-cols-2 sm:grid-cols-4 gap-2.5 text-xs">
                  <div>
                    <label className="text-[11px] font-medium text-ink-muted">Department</label>
                    <select value={eligFilters.department} onChange={(e) => updateEligibilityFilter('department', e.target.value)} className="enterprise-input mt-0.5">
                      <option value="ALL">All Departments</option>
                      {(eligOptions.departments || []).map((d) => <option key={d} value={d}>{d}</option>)}
                    </select>
                  </div>
                  <div>
                    <label className="text-[11px] font-medium text-ink-muted">Branch</label>
                    <select value={eligFilters.branch} onChange={(e) => updateEligibilityFilter('branch', e.target.value)} className="enterprise-input mt-0.5">
                      <option value="ALL">All Branches</option>
                      {(eligOptions.branches || []).map((b) => <option key={b} value={b}>{b}</option>)}
                    </select>
                  </div>
                  <div>
                    <label className="text-[11px] font-medium text-ink-muted">Gender</label>
                    <select value={eligFilters.gender} onChange={(e) => updateEligibilityFilter('gender', e.target.value)} className="enterprise-input mt-0.5">
                      <option value="ALL">All Genders</option>
                      {((eligOptions.genders && eligOptions.genders.length > 0) ? eligOptions.genders : ['Male', 'Female', 'Other']).map((g) => (
                        <option key={g} value={g}>{g}</option>
                      ))}
                    </select>
                  </div>
                  <div>
                    <label className="text-[11px] font-medium text-ink-muted">PWD Status</label>
                    <select value={eligFilters.pwd} onChange={(e) => updateEligibilityFilter('pwd', e.target.value)} className="enterprise-input mt-0.5">
                      <option value="ALL">All</option>
                      <option value="PWD">PWD Only</option>
                      <option value="NON_PWD">Non-PWD Only</option>
                    </select>
                  </div>
                  <div>
                    <label className="text-[11px] font-medium text-ink-muted">Min CGPA / Score</label>
                    <input type="number" step="0.01" min="0" max="100" placeholder="Any" value={eligFilters.minCgpa} onChange={(e) => updateEligibilityFilter('minCgpa', e.target.value)} className="enterprise-input mt-0.5" />
                  </div>
                  <div>
                    <label className="text-[11px] font-medium text-ink-muted">Max CGPA / Score</label>
                    <input type="number" step="0.01" min="0" max="100" placeholder="Any" value={eligFilters.maxCgpa} onChange={(e) => updateEligibilityFilter('maxCgpa', e.target.value)} className="enterprise-input mt-0.5" />
                  </div>
                  <div>
                    <label className="text-[11px] font-medium text-ink-muted">Max Active Backlogs</label>
                    <input type="number" min="0" max="50" placeholder="Any" value={eligFilters.maxActiveBacklogs} onChange={(e) => updateEligibilityFilter('maxActiveBacklogs', e.target.value)} className="enterprise-input mt-0.5" />
                  </div>
                  {eligOptions.graduationBatches && eligOptions.graduationBatches.length > 0 && (
                    <div>
                      <label className="text-[11px] font-medium text-ink-muted">Graduation Batch</label>
                      <select value={eligFilters.graduationBatch} onChange={(e) => updateEligibilityFilter('graduationBatch', e.target.value)} className="enterprise-input mt-0.5">
                        <option value="ALL">All Batches</option>
                        {eligOptions.graduationBatches.map((gb) => <option key={gb} value={gb}>{gb}</option>)}
                      </select>
                    </div>
                  )}
                </div>
              </div>

              <div className="flex justify-end gap-2 pt-2">
                <button type="button" onClick={closeModal} className="btn-secondary">
                  {editingId && form.status !== 'DRAFT' ? 'Close' : 'Cancel'}
                </button>
                {(!editingId || form.status === 'DRAFT') && (
                  <button type="submit" disabled={saving} className="btn-primary">
                    {saving ? 'Saving Examination...' : 'Save Examination'}
                  </button>
                )}
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
