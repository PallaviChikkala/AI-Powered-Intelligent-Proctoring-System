import React, { Suspense, lazy, useEffect, useState } from 'react';
import { CheckSquare, Edit3, Lock, Play, Plus, Trash2, X } from 'lucide-react';
import { api } from '../../api/client';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import TiltCard3D from '../../components/3d/TiltCard3D';
import StatCard3D from '../../components/3d/StatCard3D';
import SectionReveal3D from '../../components/3d/SectionReveal3D';
import Scene3DBanner from '../../components/3d/Scene3DBanner';

const FeatureScene3D = lazy(() => import('../../components/3d/FeatureScene3D'));

function toLocalInputValue(dateObj) {
  const pad = (n) => String(n).padStart(2, '0');
  return `${dateObj.getFullYear()}-${pad(dateObj.getMonth() + 1)}-${pad(dateObj.getDate())}T${pad(dateObj.getHours())}:${pad(dateObj.getMinutes())}`;
}

export default function ExaminationManagementPage() {
  const [exams, setExams] = useState([]);
  const [questions, setQuestions] = useState([]);
  const [students, setStudents] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const [showModal, setShowModal] = useState(false);
  const [editingId, setEditingId] = useState(null);
  const [form, setForm] = useState(null);

  const loadAll = async () => {
    setLoading(true);
    try {
      const [eRes, qRes, sRes] = await Promise.all([
        api.get('/examinations'),
        api.get('/questions', { params: { approvalStatus: 'APPROVED' } }),
        api.get('/students')
      ]);
      setExams(eRes.data?.data || []);
      setQuestions(qRes.data?.data || []);
      setStudents(sRes.data?.data || []);
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadAll();
  }, []);

  const openCreateModal = () => {
    const now = new Date();
    const end = new Date(now.getTime() + 4 * 3600 * 1000);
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
      startTime: toLocalInputValue(now),
      endTime: toLocalInputValue(end),
      status: 'DRAFT',
      requireIdVerification: true,
      requireCamera: true,
      requireMicrophone: true,
      requireScreenShare: true,
      questionIds: questions.slice(0, 5).map((q) => q.id),
      eligibleStudentIds: students.map((s) => s.id)
    });
    setShowModal(true);
  };

  const openEditModal = (exam) => {
    setEditingId(exam.id);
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
      questionIds: exam.questionIds || [],
      eligibleStudentIds: exam.eligibleStudentIds || []
    });
    setShowModal(true);
  };

  const toggleIdInList = (field, id) => {
    setForm((prev) => {
      const exists = prev[field].includes(id);
      return {
        ...prev,
        [field]: exists ? prev[field].filter((x) => x !== id) : [...prev[field], id]
      };
    });
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError('');
    try {
      const payload = {
        ...form,
        durationMinutes: Number(form.durationMinutes),
        totalMarks: Number(form.totalMarks),
        passingMarks: Number(form.passingMarks),
        startTime: form.startTime.length === 16 ? `${form.startTime}:00` : form.startTime,
        endTime: form.endTime.length === 16 ? `${form.endTime}:00` : form.endTime
      };
      if (editingId) {
        await api.put(`/examinations/${editingId}`, payload);
      } else {
        await api.post('/examinations', payload);
      }
      setShowModal(false);
      loadAll();
    } catch (err) {
      setError(err.message);
    }
  };

  const publishExam = async (id, activateNow) => {
    try {
      await api.post(`/examinations/${id}/publish?activateNow=${activateNow}`);
      loadAll();
    } catch (err) {
      setError(err.message);
    }
  };

  const closeExam = async (id) => {
    await api.post(`/examinations/${id}/close`);
    loadAll();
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
        description="Create, schedule, assign questions & eligible cohorts, publish, and close placement assessments."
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
          <StatCard3D label="Active" value={exams.filter((e) => e.status === 'ACTIVE').length} tone="text-success bg-emerald-500/10" />
          <StatCard3D label="Scheduled" value={exams.filter((e) => e.status === 'SCHEDULED').length} tone="text-accent bg-accent/10" />
          <StatCard3D label="Drafts" value={exams.filter((e) => e.status === 'DRAFT').length} tone="text-secondary bg-secondary/10" />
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
                    {e.assignedQuestionCount} Qs &bull; {e.eligibleStudentCount || 'All'} students
                  </td>
                  <td className="px-4 py-3"><StatusBadge status={e.status} /></td>
                  <td className="px-4 py-3 text-right">
                    <div className="inline-flex items-center gap-1.5">
                      <button type="button" title="Edit" onClick={() => openEditModal(e)} className="p-1.5 rounded hover:bg-surface-alt">
                        <Edit3 className="w-4 h-4 text-ink" />
                      </button>
                      {(e.status === 'DRAFT' || e.status === 'SCHEDULED') && (
                        <button type="button" title="Publish & Activate Now" onClick={() => publishExam(e.id, true)} className="btn-primary text-xs py-1 px-2.5 min-h-[30px]">
                          <Play className="w-3 h-3" /> Activate
                        </button>
                      )}
                      {e.status === 'ACTIVE' && (
                        <button type="button" title="Close Examination" onClick={() => closeExam(e.id)} className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]">
                          <Lock className="w-3 h-3" /> Close
                        </button>
                      )}
                      {e.status === 'DRAFT' && (
                        <button type="button" title="Delete Draft" onClick={() => deleteDraft(e.id)} className="p-1.5 rounded hover:bg-surface-alt">
                          <Trash2 className="w-4 h-4 text-danger" />
                        </button>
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
          <div className="enterprise-card max-w-3xl w-full max-h-[90vh] overflow-y-auto p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-3">
              <h3 className="font-semibold text-base text-ink">{editingId ? 'Edit Examination' : 'Create Placement Examination'}</h3>
              <button type="button" onClick={() => setShowModal(false)}><X className="w-5 h-5" /></button>
            </div>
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
                  ['requireScreenShare', 'Require Entire Screen Share']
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

              <div className="border border-border rounded p-3 space-y-2">
                <p className="text-xs font-semibold uppercase text-ink-muted flex items-center gap-1.5">
                  <CheckSquare className="w-3.5 h-3.5" /> Assign Questions ({form.questionIds.length} selected)
                </p>
                <div className="max-h-40 overflow-y-auto divide-y divide-border text-xs">
                  {questions.map((q) => (
                    <label key={q.id} className="py-2 flex items-start gap-2 cursor-pointer">
                      <input
                        type="checkbox"
                        checked={form.questionIds.includes(q.id)}
                        onChange={() => toggleIdInList('questionIds', q.id)}
                      />
                      <span>
                        <strong>[{q.subject} / {q.difficulty}]</strong> {q.questionText} ({q.marks}m)
                      </span>
                    </label>
                  ))}
                </div>
              </div>

              <div className="border border-border rounded p-3 space-y-2">
                <p className="text-xs font-semibold uppercase text-ink-muted">
                  Eligible Students ({form.eligibleStudentIds.length} selected)
                </p>
                <div className="max-h-32 overflow-y-auto grid grid-cols-1 sm:grid-cols-2 gap-1.5 text-xs">
                  {students.map((s) => (
                    <label key={s.id} className="flex items-center gap-2 cursor-pointer">
                      <input
                        type="checkbox"
                        checked={form.eligibleStudentIds.includes(s.id)}
                        onChange={() => toggleIdInList('eligibleStudentIds', s.id)}
                      />
                      <span>{s.studentCode} — {s.fullName}</span>
                    </label>
                  ))}
                </div>
              </div>

              <div className="flex justify-end gap-2 pt-2">
                <button type="button" onClick={() => setShowModal(false)} className="btn-secondary">Cancel</button>
                <button type="submit" className="btn-primary">Save Examination</button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
