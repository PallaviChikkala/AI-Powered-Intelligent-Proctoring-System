import React, { useEffect, useState } from 'react';
import { Edit3, Eye, EyeOff, Filter, Plus, RotateCcw, Send, Trash2, X } from 'lucide-react';
import { api } from '../../api/client';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import ExamQuestionsEditor, { validateInlineQuestion } from '../../components/admin/ExamQuestionsEditor';
import StatCard from '../../components/StatCard';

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
  const [successMsg, setSuccessMsg] = useState('');
  const [examToDelete, setExamToDelete] = useState(null);
  const [deletingExam, setDeletingExam] = useState(false);
  const [showDeleteAllModal, setShowDeleteAllModal] = useState(false);
  const [deleteAllPassword, setDeleteAllPassword] = useState('');
  const [showDeleteAllPassword, setShowDeleteAllPassword] = useState(false);
  const [deleteAllError, setDeleteAllError] = useState('');
  const [deletingAll, setDeletingAll] = useState(false);
  const [originalEndTime, setOriginalEndTime] = useState('');
  const [confirmShortenEndTime, setConfirmShortenEndTime] = useState(false);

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
    const end = new Date(start.getTime() + 45 * 60 * 1000);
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
      tabSwitchPolicy: 'AUTO_SUBMIT',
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
    setOriginalEndTime(exam.endTime ? exam.endTime.slice(0, 16) : '');
    setConfirmShortenEndTime(false);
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
      if (Array.isArray(q.options)) {
        q.options.forEach((o) => {
          if (Array.isArray(o?.contentBlocks)) {
            o.contentBlocks.forEach((b) => {
              if (b?.pendingFile && b?.url?.startsWith('blob:')) {
                URL.revokeObjectURL(b.url);
              }
            });
          }
        });
      }
    });
  };

  const closeModal = () => {
    cleanupPendingPreviews();
    setShowModal(false);
    setExamQuestions([]);
  };

  const sanitizeOptionForApi = (o, oi) => {
    const rawBlocks = Array.isArray(o.contentBlocks) ? o.contentBlocks : [];
    const safeBlocks = rawBlocks
      .filter((b) => {
        if (!b) return false;
        if (b.type === 'image') return Boolean(b.url) && !b.url.startsWith('blob:') && !b.pendingFile;
        return b.type === 'text';
      })
      .map((b) =>
        b.type === 'image'
          ? { type: 'image', url: b.url, originalName: b.originalName || '' }
          : { type: 'text', text: b.text || '' }
      );
    const firstSafeImg = safeBlocks.find((b) => b.type === 'image')?.url || null;
    const rawImg = o.imageUrl && !String(o.imageUrl).startsWith('blob:') ? o.imageUrl : null;
    return {
      optionLabel: o.optionLabel || String.fromCharCode(65 + oi),
      optionText: (o.optionText || '').trim(),
      contentBlocks: safeBlocks.length > 0 ? safeBlocks : undefined,
      imageUrl: safeBlocks.length > 0 ? firstSafeImg : rawImg,
      sourceImageUrl: o.sourceImageUrl && !String(o.sourceImageUrl).startsWith('blob:') ? o.sourceImageUrl : null,
      needsReview: Boolean(o.needsReview),
      reviewReason: o.reviewReason || null,
      isCorrect: Boolean(o.isCorrect),
      sortOrder: oi
    };
  };

  const persistInlineQuestions = async () => {
    const orderedIds = [];
    for (let i = 0; i < examQuestions.length; i++) {
      const q = examQuestions[i];
      const err = validateInlineQuestion(q, `Question ${i + 1}`);
      if (err) throw new Error(err);

      const subjectVal = (q.subject || form.subject || form.title || 'General').trim().slice(0, 100);
      const topicVal = (q.topic || subjectVal).trim().slice(0, 120);
      const rawOptions = Array.isArray(q.options) ? q.options : [];
      const hasPendingOptionImages = rawOptions.some(
        (o) => Array.isArray(o?.contentBlocks) && o.contentBlocks.some((b) => b?.type === 'image' && b?.pendingFile)
      );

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
        options: rawOptions.map(sanitizeOptionForApi)
      };

      let savedId = q.id;
      if (!savedId) {
        // Ensure initial POST succeeds even for image-only unsaved options by adding a temporary placeholder
        // only when all blocks in an option are pending images; immediately replaced by the PUT right below.
        if (hasPendingOptionImages) {
          qPayload.options = rawOptions.map((o, oi) => {
            const cleaned = sanitizeOptionForApi(o, oi);
            const hasPending = Array.isArray(o?.contentBlocks) && o.contentBlocks.some((b) => b?.type === 'image' && b?.pendingFile);
            if (hasPending && !cleaned.optionText && !cleaned.imageUrl) {
              return { ...cleaned, optionText: ' ', contentBlocks: undefined };
            }
            return cleaned;
          });
        }
        const res = await api.post('/questions', qPayload);
        savedId = res.data?.data?.id;
      } else if (q.dirty || hasPendingOptionImages) {
        await api.put(`/questions/${savedId}`, qPayload);
      }

      if (savedId) {
        // Upload any pending per-option images in exact block order and persist finalized durable contentBlocks
        if (hasPendingOptionImages) {
          const finalizedOptions = [];
          for (let oi = 0; oi < rawOptions.length; oi++) {
            const o = rawOptions[oi];
            const blocks = Array.isArray(o?.contentBlocks) ? o.contentBlocks : [];
            const durableBlocks = [];
            for (const b of blocks) {
              if (!b) continue;
              if (b.type === 'image' && b.pendingFile) {
                const fd = new FormData();
                fd.append('file', b.pendingFile);
                const upRes = await api.post(`/questions/${savedId}/option-image`, fd);
                const upData = upRes.data?.data || {};
                const durableUrl = upData.storageUrl || upData.publicUrl;
                if (!durableUrl) {
                  throw new Error(`Failed to upload image for Option ${o.optionLabel || String.fromCharCode(65 + oi)}.`);
                }
                if (b.url && b.url.startsWith('blob:')) {
                  URL.revokeObjectURL(b.url);
                }
                durableBlocks.push({
                  type: 'image',
                  url: durableUrl,
                  originalName: upData.originalName || b.originalName || b.pendingFile.name
                });
              } else if (b.type === 'image' && b.url && !b.url.startsWith('blob:')) {
                durableBlocks.push({
                  type: 'image',
                  url: b.url,
                  originalName: b.originalName || ''
                });
              } else if (b.type === 'text') {
                durableBlocks.push({ type: 'text', text: b.text || '' });
              }
            }
            const joinedText = durableBlocks
              .filter((b) => b.type === 'text' && b.text && b.text.trim())
              .map((b) => b.text.trim())
              .join(' ');
            const firstImg = durableBlocks.find((b) => b.type === 'image')?.url || null;
            finalizedOptions.push({
              optionLabel: o.optionLabel || String.fromCharCode(65 + oi),
              optionText: joinedText,
              contentBlocks: durableBlocks.length > 0 ? durableBlocks : undefined,
              imageUrl: firstImg,
              sourceImageUrl: o.sourceImageUrl && !String(o.sourceImageUrl).startsWith('blob:') ? o.sourceImageUrl : null,
              needsReview: Boolean(o.needsReview),
              reviewReason: o.reviewReason || null,
              isCorrect: Boolean(o.isCorrect),
              sortOrder: oi
            });
          }
          await api.put(`/questions/${savedId}`, { ...qPayload, options: finalizedOptions });
        }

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
    setSuccessMsg('');
    const isClosedStatus = editingId && ['COMPLETED', 'CLOSED', 'EXPIRED'].includes(form.status);
    const isActiveStatus = editingId && form.status === 'ACTIVE';
    if (isClosedStatus) {
      setError('Completed, closed, or expired examinations cannot be edited.');
      return;
    }
    setSaving(true);
    try {
      const payload = {
        ...form,
        eligibilityFilterJson: JSON.stringify(eligFilters),
        durationMinutes: Number(form.durationMinutes),
        totalMarks: Number(form.totalMarks),
        passingMarks: Number(form.passingMarks),
        startTime: form.startTime.length === 16 ? `${form.startTime}:00` : form.startTime,
        endTime: form.endTime.length === 16 ? `${form.endTime}:00` : form.endTime
      };
      delete payload.eligibleStudentIds;

      if (isActiveStatus) {
        // Keep existing question IDs untouched on active exams so live answers are never disrupted.
        payload.questionIds = examQuestions.map((q) => q.id).filter(Boolean);
        const shorteningActive =
          originalEndTime && form.endTime && form.endTime < originalEndTime;
        if (shorteningActive && !confirmShortenEndTime) {
          setError('Please confirm shortening the active examination end time before saving.');
          setSaving(false);
          return;
        }
        payload.confirmShortenEndTime = Boolean(shorteningActive && confirmShortenEndTime);
      } else {
        payload.questionIds = await persistInlineQuestions();
      }

      if (editingId) {
        const res = await api.put(`/examinations/${editingId}`, payload);
        const updated = res.data?.data;
        setSuccessMsg(`Updated examination "${updated?.title || form.title}" (${updated?.examCode || form.examCode}).`);
      } else {
        const res = await api.post('/examinations', payload);
        const created = res.data?.data;
        setSuccessMsg(`Created examination "${created?.title || form.title}" (${created?.examCode || form.examCode}).`);
      }
      closeModal();
      await loadAll();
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

  const confirmDeleteExam = async () => {
    if (!examToDelete) return;
    setDeletingExam(true);
    setError('');
    setSuccessMsg('');
    try {
      const res = await api.delete(`/examinations/${examToDelete.id}`);
      const d = res.data?.data || {};
      setSuccessMsg(
        `Deleted examination "${d.title || examToDelete.title}" (${d.examCode || examToDelete.examCode}).` +
        (d.deletedEvidenceFiles > 0 ? ` Removed ${d.deletedEvidenceFiles} evidence file(s).` : '')
      );
      setExamToDelete(null);
      await loadAll();
    } catch (err) {
      setError(err.message || 'Failed to delete examination.');
      setExamToDelete(null);
    } finally {
      setDeletingExam(false);
    }
  };

  const openDeleteAllModal = () => {
    setDeleteAllPassword('');
    setShowDeleteAllPassword(false);
    setDeleteAllError('');
    setError('');
    setSuccessMsg('');
    setShowDeleteAllModal(true);
  };

  const confirmDeleteAllExams = async (e) => {
    if (e?.preventDefault) e.preventDefault();
    if (deletingAll) return;
    if (!deleteAllPassword.trim()) {
      setDeleteAllError('Enter your Placement Officer account password to confirm deletion.');
      return;
    }
    setDeletingAll(true);
    setDeleteAllError('');
    setError('');
    setSuccessMsg('');
    try {
      const res = await api.post('/examinations/delete-all', { password: deleteAllPassword });
      const d = res.data?.data || {};
      const deletedCount = d.deletedCount ?? 0;
      const skippedCount = d.skippedActiveCount ?? 0;
      setSuccessMsg(
        `Deleted ${deletedCount} examination(s).` +
        (skippedCount > 0 ? ` Skipped ${skippedCount} active ongoing examination(s).` : '') +
        (d.deletedEvidenceFiles > 0 ? ` Removed ${d.deletedEvidenceFiles} evidence file(s).` : '')
      );
      setDeleteAllPassword('');
      setShowDeleteAllModal(false);
      await loadAll();
    } catch (err) {
      setDeleteAllError(err.message || 'Password verification failed. No examinations were deleted.');
    } finally {
      setDeletingAll(false);
    }
  };

  const eligibleDeleteCount = exams.filter((e) => e.status !== 'ACTIVE').length;
  const activeExamCount = exams.filter((e) => e.status === 'ACTIVE').length;

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Assessment Operations"
        title="Examination Management"
        description="Create exams, configure eligibility criteria, author questions with diagrams, and publish. Examinations start and close automatically on schedule."
        actions={
          <div className="flex flex-wrap items-center gap-2">
            {exams.length > 0 && (
              <button
                type="button"
                onClick={openDeleteAllModal}
                disabled={eligibleDeleteCount === 0}
                title={eligibleDeleteCount === 0 ? 'No non-active examinations available to delete' : 'Delete all non-active examinations'}
                className="btn-secondary text-xs text-danger border-red-300 hover:bg-red-50 dark:hover:bg-red-950/30 disabled:opacity-50"
              >
                <Trash2 className="w-3.5 h-3.5" /> Delete All Examinations
              </button>
            )}
            <button type="button" onClick={openCreateModal} className="btn-primary">
              <Plus className="w-3.5 h-3.5" /> Create Examination
            </button>
          </div>
        }
      />

      <div className="grid grid-cols-2 sm:grid-cols-4 gap-3.5">
        <StatCard label="Total Exams" value={exams.length} tone="text-primary bg-primary/10" />
        <StatCard label="Ongoing" value={exams.filter((e) => e.status === 'ACTIVE').length} tone="text-success bg-emerald-500/10" />
        <StatCard label="Scheduled" value={exams.filter((e) => e.status === 'SCHEDULED' || e.status === 'PUBLISHED').length} tone="text-accent bg-accent/10" />
        <StatCard label="Completed" value={exams.filter((e) => e.status === 'COMPLETED' || e.status === 'CLOSED' || e.status === 'EXPIRED').length} tone="text-secondary bg-secondary/10" />
      </div>

      {error && (
        <div className="enterprise-card p-3 text-xs text-danger border-danger flex items-center justify-between gap-2">
          <span>{error}</span>
          <button type="button" onClick={() => setError('')}><X className="w-4 h-4" /></button>
        </div>
      )}
      {successMsg && (
        <div className="enterprise-card p-3 text-xs text-emerald-800 dark:text-emerald-200 border-emerald-300 bg-emerald-50/70 dark:bg-emerald-950/30 flex items-center justify-between gap-2">
          <span>{successMsg}</span>
          <button type="button" onClick={() => setSuccessMsg('')}><X className="w-4 h-4" /></button>
        </div>
      )}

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
                    <div className="inline-flex flex-wrap items-center justify-end gap-1.5">
                      <button type="button" title="Edit" onClick={() => openEditModal(e)} className="inline-flex items-center gap-1 px-2 py-1 rounded border border-border hover:bg-surface-alt text-xs font-medium text-ink">
                        <Edit3 className="w-3.5 h-3.5" /> <span className="hidden sm:inline">Edit</span>
                      </button>
                      {e.status === 'DRAFT' && (
                        <button type="button" title="Publish and schedule automatically" onClick={() => publishExam(e.id)} className="btn-primary text-xs py-1 px-2.5 min-h-[30px]">
                          <Send className="w-3 h-3" /> Publish
                        </button>
                      )}
                      <button
                        type="button"
                        disabled={e.status === 'ACTIVE'}
                        title={e.status === 'ACTIVE' ? 'Active ongoing examinations cannot be deleted' : 'Delete examination'}
                        onClick={() => setExamToDelete(e)}
                        className="inline-flex items-center gap-1 px-2 py-1 rounded border border-red-300 dark:border-red-800 text-danger hover:bg-red-50 dark:hover:bg-red-950/40 text-xs font-medium disabled:opacity-40 disabled:cursor-not-allowed"
                      >
                        <Trash2 className="w-3.5 h-3.5" /> <span className="hidden sm:inline">Delete</span>
                      </button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      {showModal && form && (() => {
        const isClosedExam = Boolean(editingId && ['COMPLETED', 'CLOSED', 'EXPIRED'].includes(form.status));
        const isActiveExam = Boolean(editingId && form.status === 'ACTIVE');
        const isScheduledEditable = Boolean(editingId && (form.status === 'SCHEDULED' || form.status === 'PUBLISHED'));
        const lockProtectedFields = isActiveExam || isClosedExam;
        return (
        <div className="fixed inset-0 z-50 bg-black/50 flex items-center justify-center p-4">
          <div className="enterprise-card max-w-4xl w-full max-h-[90vh] overflow-y-auto p-5 sm:p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-3">
              <h3 className="font-semibold text-base text-ink">
                {!editingId
                  ? 'Create Placement Examination'
                  : isClosedExam
                  ? 'View Examination (Locked)'
                  : isActiveExam
                  ? 'Edit Active Examination (Protected Fields Locked)'
                  : isScheduledEditable
                  ? 'Edit Scheduled Examination'
                  : 'Edit Examination'}
              </h3>
              <button type="button" onClick={closeModal}><X className="w-5 h-5" /></button>
            </div>
            {isScheduledEditable && (
              <div className="p-3 rounded-lg border border-blue-400/60 bg-blue-50/70 dark:bg-blue-950/40 text-xs text-blue-900 dark:text-blue-200">
                This examination is scheduled (status: <strong>{form.status}</strong>) and has not started yet.
                You can edit its details, schedule window, instructions, questions, and eligibility criteria. The automatic scheduler will use your saved schedule.
              </div>
            )}
            {isActiveExam && (
              <div className="p-3 rounded-lg border border-amber-400/60 bg-amber-50/70 dark:bg-amber-950/40 text-xs text-amber-900 dark:text-amber-200">
                This examination is currently <strong>ACTIVE</strong>. To protect live attempts and saved answers, exam code, start time, duration, marks, questions, and eligibility filters are locked. You may safely update the title, subject, description, instructions, and end time.
              </div>
            )}
            {isClosedExam && (
              <div className="p-3 rounded-lg border border-amber-400/60 bg-amber-50/70 dark:bg-amber-950/40 text-xs text-amber-900 dark:text-amber-200">
                This examination has ended (status: <strong>{form.status}</strong>) and is locked against modifications to preserve historical results and records.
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
                  <input required disabled={lockProtectedFields} value={form.examCode} onChange={(e) => setForm({ ...form, examCode: e.target.value })} className="enterprise-input mt-1 disabled:opacity-60" />
                </div>
                <div className="sm:col-span-2">
                  <label className="text-xs font-medium text-ink-muted">Examination Title *</label>
                  <input required disabled={isClosedExam} value={form.title} onChange={(e) => setForm({ ...form, title: e.target.value })} className="enterprise-input mt-1 disabled:opacity-60" />
                </div>
              </div>

              <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                <div>
                  <label className="text-xs font-medium text-ink-muted">Duration (min) *</label>
                  <input
                    type="number"
                    min="5"
                    required
                    disabled={lockProtectedFields}
                    value={form.durationMinutes}
                    onChange={(e) => {
                      const nextDur = e.target.value;
                      const mins = Number(nextDur);
                      let nextEnd = form.endTime;
                      if (form.startTime && Number.isFinite(mins) && mins >= 5) {
                        const s = new Date(form.startTime);
                        if (!Number.isNaN(s.getTime())) {
                          nextEnd = toLocalInputValue(new Date(s.getTime() + mins * 60 * 1000));
                        }
                      }
                      setForm({ ...form, durationMinutes: nextDur, endTime: nextEnd });
                    }}
                    className="enterprise-input mt-1 disabled:opacity-60"
                  />
                </div>
                <div>
                  <label className="text-xs font-medium text-ink-muted">Total Marks *</label>
                  <input type="number" min="1" required disabled={lockProtectedFields} value={form.totalMarks} onChange={(e) => setForm({ ...form, totalMarks: e.target.value })} className="enterprise-input mt-1 disabled:opacity-60" />
                </div>
                <div>
                  <label className="text-xs font-medium text-ink-muted">Passing Marks</label>
                  <input type="number" min="0" disabled={lockProtectedFields} value={form.passingMarks} onChange={(e) => setForm({ ...form, passingMarks: e.target.value })} className="enterprise-input mt-1 disabled:opacity-60" />
                </div>
              </div>

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <div>
                  <label className="text-xs font-medium text-ink-muted">Start Date &amp; Time *</label>
                  <input
                    type="datetime-local"
                    required
                    disabled={lockProtectedFields}
                    value={form.startTime}
                    onChange={(e) => {
                      const nextStart = e.target.value;
                      const mins = Number(form.durationMinutes);
                      let nextEnd = form.endTime;
                      if (nextStart && Number.isFinite(mins) && mins >= 5) {
                        const s = new Date(nextStart);
                        if (!Number.isNaN(s.getTime())) {
                          nextEnd = toLocalInputValue(new Date(s.getTime() + mins * 60 * 1000));
                        }
                      }
                      setForm({ ...form, startTime: nextStart, endTime: nextEnd });
                    }}
                    className="enterprise-input mt-1 disabled:opacity-60"
                  />
                </div>
                <div>
                  <label className="text-xs font-medium text-ink-muted">End Date &amp; Time *</label>
                  <input
                    type="datetime-local"
                    required
                    disabled={isClosedExam}
                    value={form.endTime}
                    onChange={(e) => {
                      setForm({ ...form, endTime: e.target.value });
                      setConfirmShortenEndTime(false);
                    }}
                    className="enterprise-input mt-1 disabled:opacity-60"
                  />
                  {form.startTime && form.endTime && form.durationMinutes && (() => {
                    const s = new Date(form.startTime);
                    const en = new Date(form.endTime);
                    const dur = Number(form.durationMinutes);
                    if (Number.isNaN(s.getTime()) || Number.isNaN(en.getTime()) || !Number.isFinite(dur)) return null;
                    const winMins = Math.round((en.getTime() - s.getTime()) / 60000);
                    if (winMins > 0 && winMins < dur) {
                      return (
                        <p className="mt-1.5 text-[11px] font-medium text-amber-800 dark:text-amber-300 bg-amber-50/80 dark:bg-amber-950/40 border border-amber-400/50 rounded-md px-2.5 py-1.5">
                          Schedule window ({winMins} min) is shorter than Duration ({dur} min). Students will only have {winMins} min before the submission deadline.
                        </p>
                      );
                    }
                    return null;
                  })()}
                  {isActiveExam && originalEndTime && form.endTime && form.endTime < originalEndTime && (
                    <label className="mt-2 flex items-start gap-2 text-[11px] text-amber-900 dark:text-amber-200 bg-amber-50/80 dark:bg-amber-950/40 border border-amber-400/60 rounded-lg p-2 cursor-pointer">
                      <input
                        type="checkbox"
                        checked={confirmShortenEndTime}
                        onChange={(e) => setConfirmShortenEndTime(e.target.checked)}
                        className="mt-0.5"
                      />
                      <span>
                        Confirm shortening this active examination&apos;s deadline. Active student timers will be updated accordingly.
                      </span>
                    </label>
                  )}
                </div>
              </div>

              <div>
                <label className="text-xs font-medium text-ink-muted">Description</label>
                <textarea rows={2} disabled={isClosedExam} placeholder="Brief overview shown to students for this examination" value={form.description || ''} onChange={(e) => setForm({ ...form, description: e.target.value })} className="enterprise-input mt-1 disabled:opacity-60" />
              </div>

              <div>
                <label className="text-xs font-medium text-ink-muted">Instructions</label>
                <textarea rows={3} disabled={isClosedExam} value={form.instructions} onChange={(e) => setForm({ ...form, instructions: e.target.value })} className="enterprise-input mt-1 disabled:opacity-60" />
              </div>

              <div>
                <label className="text-xs font-medium text-ink-muted">Subject</label>
                <input disabled={isClosedExam} value={form.subject || ''} onChange={(e) => setForm({ ...form, subject: e.target.value })} placeholder="e.g. Data Structures" className="enterprise-input mt-1 disabled:opacity-60" />
              </div>

              {loadingQuestions ? (
                <div className="border border-border rounded-xl p-6 text-center text-xs text-ink-muted">
                  Loading examination questions...
                </div>
              ) : lockProtectedFields ? (
                <div className="border border-border rounded-xl p-4 space-y-2 bg-surface-alt/40 text-xs">
                  <p className="font-semibold text-ink">
                    Examination Questions ({examQuestions.length}) — Locked
                  </p>
                  <p className="text-ink-muted">
                    Questions and marks cannot be edited while an examination is {form.status} to protect student answers and grading integrity.
                  </p>
                  <ul className="list-decimal list-inside space-y-1 text-ink pt-1">
                    {examQuestions.map((q) => (
                      <li key={q.localKey}>
                        <span className="font-medium">{q.questionText}</span>{' '}
                        <span className="text-ink-muted">({q.questionType}, {q.marks} marks)</span>
                      </li>
                    ))}
                  </ul>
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

              <fieldset disabled={lockProtectedFields} className="border border-border rounded-xl p-3.5 space-y-3 bg-surface-alt/30 disabled:opacity-60">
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
                  <button type="button" onClick={resetEligibilityFilters} disabled={lockProtectedFields} className="btn-secondary text-xs py-1 px-2.5 min-h-[28px]">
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
              </fieldset>

              <div className="flex justify-end gap-2 pt-2">
                <button type="button" onClick={closeModal} className="btn-secondary">
                  {isClosedExam ? 'Close' : 'Cancel'}
                </button>
                {!isClosedExam && (
                  <button type="submit" disabled={saving || loadingQuestions} className="btn-primary">
                    {saving ? 'Saving Changes...' : editingId ? 'Save Changes' : 'Save Examination'}
                  </button>
                )}
              </div>
            </form>
          </div>
        </div>
        );
      })()}
      {examToDelete && (
        <div className="fixed inset-0 z-50 bg-black/55 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="enterprise-card max-w-md w-full p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-3">
              <h3 className="text-base font-semibold text-danger flex items-center gap-2">
                <Trash2 className="w-4 h-4" /> Delete Examination
              </h3>
              <button type="button" onClick={() => setExamToDelete(null)}><X className="w-5 h-5" /></button>
            </div>
            <div className="text-xs space-y-2 text-ink-muted">
              <p>You are about to permanently delete only this examination and its linked attempts, results, assignments, and evidence images:</p>
              <div className="p-3 rounded-lg bg-surface-alt border border-border space-y-1 text-ink">
                <p><strong className="font-mono">{examToDelete.examCode}</strong> — {examToDelete.title}</p>
                <p>Status: <strong>{examToDelete.status}</strong> &bull; {examToDelete.assignedQuestionCount ?? 0} question(s) &bull; {examToDelete.eligibleStudentCount ?? 0} eligible student(s)</p>
                <p className="text-ink-muted">
                  {new Date(examToDelete.startTime).toLocaleString()} to {new Date(examToDelete.endTime).toLocaleString()}
                </p>
              </div>
              <p>Student accounts, Master Sheet records, officer accounts, and other examinations will <strong>not</strong> be affected.</p>
            </div>
            <div className="flex justify-end gap-2 pt-2">
              <button type="button" onClick={() => setExamToDelete(null)} className="btn-secondary text-xs" disabled={deletingExam}>
                Cancel
              </button>
              <button type="button" onClick={confirmDeleteExam} disabled={deletingExam} className="btn-primary bg-red-600 hover:bg-red-700 border-red-700 text-xs">
                <Trash2 className="w-3.5 h-3.5" /> {deletingExam ? 'Deleting...' : 'Confirm Delete'}
              </button>
            </div>
          </div>
        </div>
      )}

      {showDeleteAllModal && (
        <div className="fixed inset-0 z-50 bg-black/60 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="enterprise-card max-w-lg w-full p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-3">
              <h3 className="text-base font-bold text-danger flex items-center gap-2">
                <Trash2 className="w-4 h-4" /> Delete All Examinations
              </h3>
              <button
                type="button"
                disabled={deletingAll}
                onClick={() => {
                  setDeleteAllPassword('');
                  setDeleteAllError('');
                  setShowDeleteAllModal(false);
                }}
              >
                <X className="w-5 h-5" />
              </button>
            </div>

            <form onSubmit={confirmDeleteAllExams} className="space-y-4 text-xs text-ink-muted">
              <div className="p-3 rounded-lg bg-red-50 dark:bg-red-950/40 border border-red-300 dark:border-red-800 text-red-900 dark:text-red-200 space-y-1">
                <p className="font-semibold">Warning: This action is permanent and cannot be undone.</p>
                <p>
                  Eligible for deletion: <strong>{eligibleDeleteCount}</strong> examination(s) (Draft, Scheduled, Published, Completed/Closed).
                </p>
                {activeExamCount > 0 && (
                  <p>
                    Protected (skipped): <strong>{activeExamCount}</strong> active ongoing examination(s).
                  </p>
                )}
              </div>

              <p>
                Linked attempts, answers, results, assignments, and evidence images for deleted examinations will be removed transactionally.
                Master Sheet records, student accounts, officer accounts, and stored questions will be <strong>preserved</strong>.
              </p>

              <div>
                <label className="text-xs font-semibold text-ink block mb-1">
                  Officer Account Password *
                </label>
                <div className="relative">
                  <input
                    type={showDeleteAllPassword ? 'text' : 'password'}
                    autoFocus
                    required
                    disabled={deletingAll}
                    autoComplete="current-password"
                    value={deleteAllPassword}
                    onChange={(e) => {
                      setDeleteAllPassword(e.target.value);
                      if (deleteAllError) setDeleteAllError('');
                    }}
                    placeholder="Enter your officer account password"
                    className="enterprise-input pr-10"
                  />
                  <button
                    type="button"
                    tabIndex={-1}
                    onClick={() => setShowDeleteAllPassword((v) => !v)}
                    aria-label={showDeleteAllPassword ? 'Hide password' : 'Show password'}
                    className="absolute right-3 top-1/2 -translate-y-1/2 text-ink-muted hover:text-ink"
                  >
                    {showDeleteAllPassword ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
                  </button>
                </div>
              </div>

              {deleteAllError && (
                <div className="p-2.5 rounded-lg border border-danger/50 bg-red-500/10 text-danger">
                  {deleteAllError}
                </div>
              )}

              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  disabled={deletingAll}
                  onClick={() => {
                    setDeleteAllPassword('');
                    setDeleteAllError('');
                    setShowDeleteAllModal(false);
                  }}
                  className="btn-secondary text-xs"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  disabled={deletingAll || !deleteAllPassword.trim()}
                  className="btn-primary bg-red-600 hover:bg-red-700 border-red-700 text-xs disabled:opacity-50"
                >
                  <Trash2 className="w-3.5 h-3.5" /> {deletingAll ? 'Verifying & Deleting...' : 'Confirm Deletion'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
