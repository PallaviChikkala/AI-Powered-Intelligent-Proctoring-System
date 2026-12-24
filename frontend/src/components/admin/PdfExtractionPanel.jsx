import React, { useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  AlertTriangle,
  ArrowDown,
  ArrowUp,
  CheckCheck,
  CheckCircle2,
  CheckSquare,
  Edit3,
  Eye,
  FileSearch,
  FileText,
  ImagePlus,
  Send,
  Square,
  Trash2,
  X
} from 'lucide-react';
import { api } from '../../api/client';
import StatusBadge from '../StatusBadge';
import QuestionImage from '../QuestionImage';
import { validateQuestionImageFile } from './ExamQuestionsEditor';

const EXTRACT_JOB_STORAGE_KEY = 'pdf_extract_active_job_id';

/**
 * Parses range/number expressions like "15-20", "15–20", "10, 13, 15-20"
 * into a deduplicated Set of positive integer source question numbers.
 */
export function parseQuestionRangeSpec(spec) {
  const result = new Set();
  if (!spec || !spec.trim()) return result;
  const parts = spec.split(/[,;\s]+/).map((p) => p.trim()).filter(Boolean);
  for (const part of parts) {
    const rangeMatch = part.match(/^(\d+)\s*[-–—]\s*(\d+)$/);
    if (rangeMatch) {
      const a = Number(rangeMatch[1]);
      const b = Number(rangeMatch[2]);
      if (Number.isInteger(a) && Number.isInteger(b) && a > 0 && b > 0) {
        const start = Math.min(a, b);
        const end = Math.max(a, b);
        for (let n = start; n <= end && n - start <= 300; n++) {
          result.add(n);
        }
      }
      continue;
    }
    const singleMatch = part.match(/^\d+$/);
    if (singleMatch) {
      const n = Number(singleMatch[0]);
      if (Number.isInteger(n) && n > 0) result.add(n);
    }
  }
  return result;
}

function isExtractedQuestionValidForApproval(q) {
  if (!q || !q.questionText || !q.questionText.trim()) return false;
  const marks = Number(q.marks);
  if (!Number.isFinite(marks) || marks < 1 || marks > 100) return false;
  const type = q.questionType || 'SHORT_ANSWER';
  if (['SHORT_ANSWER', 'PARAGRAPH', 'THEORY', 'FILE_UPLOAD', 'DATE', 'TIME', 'LINEAR_SCALE', 'RATING'].includes(type)) {
    return true;
  }
  if (type === 'TRUE_FALSE') {
    if (q.correctBooleanAnswer === true || q.correctBooleanAnswer === false) return true;
    return Array.isArray(q.options) && q.options.some((o) => Boolean(o.isCorrect));
  }
  const opts = Array.isArray(q.options) ? q.options.filter((o) => o.optionText && o.optionText.trim()) : [];
  return opts.length >= 2 && opts.some((o) => Boolean(o.isCorrect));
}

function formatPages(raw) {
  if (!raw) return '—';
  const parts = String(raw).split(',').map((s) => s.trim()).filter(Boolean);
  if (parts.length === 0) return '—';
  if (parts.length === 1) return `Page ${parts[0]}`;
  return `Pages ${parts.join(', ')}`;
}

function firstPageNumber(raw) {
  const m = String(raw || '').match(/\d+/);
  return m ? Number(m[0]) : 1;
}

export default function PdfExtractionPanel({ aiHealth, onHealthRefresh }) {
  const navigate = useNavigate();
  const [pdfFile, setPdfFile] = useState(null);
  const [title, setTitle] = useState('');
  const [subject, setSubject] = useState('');
  const [extracting, setExtracting] = useState(false);

  const [job, setJob] = useState(null);
  const [questions, setQuestions] = useState([]);
  const [selectedIds, setSelectedIds] = useState([]); // ordered array of question IDs for exam
  const [rangeInput, setRangeInput] = useState('');

  const [draftExams, setDraftExams] = useState([]);
  const [selectedExamId, setSelectedExamId] = useState('');

  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [busyKey, setBusyKey] = useState(null);

  const [editingQ, setEditingQ] = useState(null);
  const [comparePage, setComparePage] = useState(null); // { pageNumber, sourceLabel }
  const [comparePageUrl, setComparePageUrl] = useState(null);
  const [compareLoading, setCompareLoading] = useState(false);

  const fileInputRef = useRef(null);
  const cardImgInputRef = useRef(null);
  const cardImgTargetRef = useRef(null);
  const modalImgInputRef = useRef(null);

  const loadDraftExams = async () => {
    const res = await api.get('/examinations');
    const drafts = (res.data?.data || []).filter((e) => e.status === 'DRAFT');
    setDraftExams(drafts);
    if (selectedExamId && !drafts.some((d) => String(d.id) === String(selectedExamId))) {
      setSelectedExamId('');
    }
  };

  const loadJobById = async (jobId) => {
    const res = await api.get(`/study-materials/${jobId}`);
    const data = res.data?.data;
    if (!data) return;
    setJob(data);
    const qs = (data.draftQuestions || []).filter((q) => q.approvalStatus !== 'REJECTED');
    setQuestions(qs);
    setSelectedIds((prev) => prev.filter((id) => qs.some((q) => q.id === id)));
    sessionStorage.setItem(EXTRACT_JOB_STORAGE_KEY, String(data.id));
  };

  useEffect(() => {
    loadDraftExams().catch((err) => setError(err.message));
    const savedId = sessionStorage.getItem(EXTRACT_JOB_STORAGE_KEY);
    if (savedId) {
      loadJobById(savedId).catch((err) => {
        if (err?.response?.status === 404 && /not found/i.test(err.message || '')) {
          sessionStorage.removeItem(EXTRACT_JOB_STORAGE_KEY);
        } else {
          setError(`Unable to restore extraction job #${savedId}: ${err.message}`);
        }
      });
    }
  }, []);

  useEffect(() => {
    if (!comparePage || !job?.id) {
      setComparePageUrl(null);
      return;
    }
    let cancelled = false;
    let objUrl = null;
    setCompareLoading(true);
    setComparePageUrl(null);
    api
      .get(`/study-materials/${job.id}/pages/${comparePage.pageNumber}`, { responseType: 'blob' })
      .then((res) => {
        if (cancelled) return;
        objUrl = URL.createObjectURL(res.data);
        setComparePageUrl(objUrl);
      })
      .catch((err) => {
        if (!cancelled) setError(`Failed to render PDF page ${comparePage.pageNumber}: ${err.message}`);
      })
      .finally(() => {
        if (!cancelled) setCompareLoading(false);
      });
    return () => {
      cancelled = true;
      if (objUrl) URL.revokeObjectURL(objUrl);
    };
  }, [comparePage, job?.id]);

  const handleExtractPdf = async (e) => {
    e.preventDefault();
    setError('');
    setMessage('');
    if (!pdfFile) {
      setError('Please select a question-paper PDF file first.');
      return;
    }
    if (!pdfFile.name.toLowerCase().endsWith('.pdf')) {
      setError('Only PDF (.pdf) files are supported for exact question extraction.');
      return;
    }

    setExtracting(true);
    sessionStorage.removeItem(EXTRACT_JOB_STORAGE_KEY);
    setJob(null);
    setQuestions([]);
    setSelectedIds([]);

    try {
      const fd = new FormData();
      fd.append('file', pdfFile);
      if (title.trim()) fd.append('title', title.trim());
      if (subject.trim()) fd.append('subject', subject.trim());

      const res = await api.post('/study-materials/extract-pdf', fd);
      const created = res.data?.data;
      if (!created?.id) {
        throw new Error('Extraction completed without returning a job record.');
      }
      const extractedQs = (created.draftQuestions || []).filter((q) => q.approvalStatus !== 'REJECTED');
      setJob(created);
      setQuestions(extractedQs);
      setSelectedIds([]);
      sessionStorage.setItem(EXTRACT_JOB_STORAGE_KEY, String(created.id));
      setPdfFile(null);
      setTitle('');
      if (fileInputRef.current) fileInputRef.current.value = '';
      setMessage(
        `Extracted ${extractedQs.length} exact question(s) from "${created.originalFilename}"` +
          (created.pageCount ? ` (${created.pageCount} page(s))` : '') +
          (created.ocrUsed ? ' using OCR.' : '.') +
          ' Select a range or individual questions below to review and approve.'
      );
      await loadDraftExams();
      if (onHealthRefresh) await onHealthRefresh();
    } catch (err) {
      setError(err.message);
      if (onHealthRefresh) await onHealthRefresh();
    } finally {
      setExtracting(false);
    }
  };

  const handleClearView = () => {
    sessionStorage.removeItem(EXTRACT_JOB_STORAGE_KEY);
    setJob(null);
    setQuestions([]);
    setSelectedIds([]);
    setRangeInput('');
    setMessage('');
    setError('');
  };

  const toggleSelectId = (id) => {
    setSelectedIds((prev) => (prev.includes(id) ? prev.filter((x) => x !== id) : [...prev, id]));
  };

  const applyRange = (mode = 'ADD') => {
    setError('');
    const targetNums = parseQuestionRangeSpec(rangeInput);
    if (targetNums.size === 0) {
      setError('Enter a valid question range or numbers (e.g., 15-20 or 10, 13, 15).');
      return;
    }
    const matchingIds = questions
      .filter((q) => {
        const num = Number(String(q.sourceQuestionNumber || '').match(/\d+/)?.[0]);
        return Number.isInteger(num) && targetNums.has(num);
      })
      .map((q) => q.id);

    if (matchingIds.length === 0) {
      setError(`No extracted questions match "${rangeInput}".`);
      return;
    }
    if (mode === 'REPLACE') {
      setSelectedIds(Array.from(new Set(matchingIds)));
    } else {
      setSelectedIds((prev) => {
        const merged = new Set(prev);
        matchingIds.forEach((id) => merged.add(id));
        return Array.from(merged);
      });
    }
    setMessage(`${mode === 'REPLACE' ? 'Selected' : 'Added'} ${matchingIds.length} matching question(s).`);
  };

  const moveSelectedOrder = (id, dir) => {
    setSelectedIds((prev) => {
      const idx = prev.indexOf(id);
      if (idx === -1) return prev;
      const target = idx + dir;
      if (target < 0 || target >= prev.length) return prev;
      const copy = [...prev];
      const [item] = copy.splice(idx, 1);
      copy.splice(target, 0, item);
      return copy;
    });
  };

  const approveSingle = async (id) => {
    setError('');
    setMessage('');
    setBusyKey(`approve-${id}`);
    try {
      await api.patch(`/questions/${id}/approval?status=APPROVED`);
      await loadJobById(job.id);
      setMessage('Question approved.');
    } catch (err) {
      setError(err.message);
    } finally {
      setBusyKey(null);
    }
  };

  const approveSelected = async () => {
    const draftSelectedIds = selectedQuestions
      .filter((q) => q.approvalStatus !== 'APPROVED')
      .map((q) => q.id);
    if (draftSelectedIds.length === 0) return;
    setError('');
    setMessage('');
    setBusyKey('approve-selected');
    try {
      const res = await api.post('/questions/approve-all', { questionIds: draftSelectedIds });
      const data = res.data?.data || {};
      let msg = `Approved ${data.approvedCount ?? 0} selected question(s).`;
      if ((data.invalidCount ?? 0) > 0) {
        setError(
          `${data.invalidCount} selected question(s) could not be approved (mark correct answer(s) or complete options first).`
        );
      }
      setMessage(msg);
      await loadJobById(job.id);
    } catch (err) {
      setError(err.message);
    } finally {
      setBusyKey(null);
    }
  };

  const updateMarksInline = async (q, newMarks) => {
    const marksNum = Math.max(1, Math.min(100, Number(newMarks) || 1));
    if (marksNum === q.marks) return;
    setError('');
    try {
      await api.put(`/questions/${q.id}`, { ...q, marks: marksNum });
      setQuestions((prev) => prev.map((x) => (x.id === q.id ? { ...x, marks: marksNum } : x)));
    } catch (err) {
      setError(err.message);
    }
  };

  const saveEditModal = async (e) => {
    e.preventDefault();
    setError('');
    try {
      await api.put(`/questions/${editingQ.id}`, editingQ);
      setEditingQ(null);
      await loadJobById(job.id);
      setMessage('Question updated.');
    } catch (err) {
      setError(err.message);
    }
  };

  const uploadImage = async (id, file) => {
    const err = validateQuestionImageFile(file);
    if (err) {
      setError(err);
      return;
    }
    setError('');
    setBusyKey(`img-${id}`);
    try {
      const fd = new FormData();
      fd.append('file', file);
      const res = await api.post(`/questions/${id}/image`, fd);
      const updated = res.data?.data;
      await loadJobById(job.id);
      if (editingQ?.id === id && updated) setEditingQ(updated);
      setMessage('Image updated for question.');
    } catch (uploadErr) {
      setError(uploadErr.message);
    } finally {
      setBusyKey(null);
    }
  };

  const removePrimaryImage = async (id) => {
    setError('');
    setBusyKey(`img-${id}`);
    try {
      const res = await api.delete(`/questions/${id}/image`);
      const updated = res.data?.data;
      await loadJobById(job.id);
      if (editingQ?.id === id && updated) setEditingQ(updated);
      setMessage('Image removed.');
    } catch (remErr) {
      setError(remErr.message);
    } finally {
      setBusyKey(null);
    }
  };

  const removeExtraImage = async (id, index) => {
    setError('');
    setBusyKey(`img-${id}`);
    try {
      const res = await api.delete(`/questions/${id}/images/${index}`);
      const updated = res.data?.data;
      await loadJobById(job.id);
      if (editingQ?.id === id && updated) setEditingQ(updated);
      setMessage('Additional image removed.');
    } catch (remErr) {
      setError(remErr.message);
    } finally {
      setBusyKey(null);
    }
  };

  const assignSelectedToExam = async (andPublish = false) => {
    if (!selectedExamId) {
      setError('Select a Draft Examination first.');
      return;
    }
    if (selectedQuestions.length === 0) {
      setError('Select at least one question using range or checkboxes.');
      return;
    }
    if (andPublish && selectedPendingCount > 0) {
      setError('Approve all selected questions before publishing the examination.');
      return;
    }
    const targetExam = draftExams.find((e) => String(e.id) === String(selectedExamId));
    if (!targetExam) {
      setError('Selected examination is no longer a draft.');
      return;
    }

    setError('');
    setMessage('');
    setBusyKey(andPublish ? 'publish-exam' : 'assign-exam');
    try {
      const totalMarks = selectedQuestions.reduce((acc, q) => acc + (Number(q.marks) || 0), 0);
      const payload = {
        examCode: targetExam.examCode,
        title: targetExam.title,
        description: targetExam.description || '',
        instructions: targetExam.instructions || '',
        departmentScope: targetExam.departmentScope || 'ALL',
        durationMinutes: targetExam.durationMinutes,
        totalMarks: Math.max(1, totalMarks),
        passingMarks: Math.min(Number(targetExam.passingMarks) || 0, Math.max(1, totalMarks)),
        startTime: targetExam.startTime,
        endTime: targetExam.endTime,
        status: 'DRAFT',
        requireIdVerification: targetExam.requireIdVerification,
        requireCamera: targetExam.requireCamera,
        requireMicrophone: targetExam.requireMicrophone,
        requireScreenShare: targetExam.requireScreenShare,
        subject: targetExam.subject || job?.subject || subject || 'General Assessment',
        tabSwitchPolicy: targetExam.tabSwitchPolicy || 'WARN',
        maxTabSwitches: targetExam.maxTabSwitches ?? 3,
        blockOnScreenShareStop: targetExam.blockOnScreenShareStop ?? true,
        releaseResultsAutomatically: Boolean(targetExam.releaseResultsAutomatically),
        eligibilityFilterJson: targetExam.eligibilityFilterJson || '{}',
        questionIds: selectedQuestions.map((q) => q.id)
      };
      await api.put(`/examinations/${targetExam.id}`, payload);
      if (andPublish) {
        const pubRes = await api.post(`/examinations/${targetExam.id}/publish`);
        const nextStatus = pubRes.data?.data?.status;
        setMessage(
          `Published ${targetExam.examCode} with exactly ${selectedQuestions.length} selected question(s) (${nextStatus === 'ACTIVE' ? 'Ongoing' : 'Scheduled'}).`
        );
        setSelectedExamId('');
      } else {
        setMessage(
          `Assigned exactly ${selectedQuestions.length} selected question(s) (${selectedSourceLabel}) to draft exam ${targetExam.examCode}.`
        );
      }
      await loadDraftExams();
    } catch (err) {
      setError(err.message);
    } finally {
      setBusyKey(null);
    }
  };

  const selectedQuestions = useMemo(
    () => selectedIds.map((id) => questions.find((q) => q.id === id)).filter(Boolean),
    [selectedIds, questions]
  );
  const selectedPendingCount = selectedQuestions.filter((q) => q.approvalStatus !== 'APPROVED').length;
  const lowConfidenceCount = questions.filter(
    (q) => q.extractionStatus === 'LOW_CONFIDENCE' || q.extractionStatus === 'NEEDS_REVIEW'
  ).length;
  const selectedSourceLabel = selectedQuestions
    .map((q) => `#${q.sourceQuestionNumber || q.questionOrder}`)
    .join(', ');

  return (
    <div className="space-y-5">
      <input
        ref={cardImgInputRef}
        type="file"
        accept="image/png,image/jpeg,image/webp,.png,.jpg,.jpeg,.webp"
        className="hidden"
        onChange={(e) => {
          const f = e.target.files?.[0];
          const tid = cardImgTargetRef.current;
          e.target.value = '';
          if (f && tid) uploadImage(tid, f);
        }}
      />

      {error && <div className="enterprise-card p-3 text-xs text-danger border-danger">{error}</div>}
      {message && <div className="enterprise-card p-3 text-xs text-success border-emerald-300">{message}</div>}

      {/* Upload Form */}
      <div className="max-w-3xl">
        <form onSubmit={handleExtractPdf} className="enterprise-card p-5 space-y-4 text-sm">
          <div className="border-b border-border pb-3">
            <h3 className="font-semibold text-sm text-ink flex items-center gap-2">
              <FileSearch className="w-4 h-4 text-primary" />
              Mode A: Extract Existing Questions from Question-Paper PDF
            </h3>
            <p className="text-xs text-ink-muted mt-0.5">
              Preserves exact wording, numbering, options, and real embedded/vector diagrams from the uploaded PDF. Never rewrites questions or invents images.
            </p>
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <div>
              <label className="text-xs font-medium text-ink-muted">Paper Title (Optional)</label>
              <input
                value={title}
                onChange={(e) => setTitle(e.target.value)}
                placeholder="e.g., Mid-Sem Electrical Circuits Paper"
                className="enterprise-input mt-1"
              />
            </div>
            <div>
              <label className="text-xs font-medium text-ink-muted">Subject (Optional — defaults to filename)</label>
              <input
                value={subject}
                onChange={(e) => setSubject(e.target.value)}
                placeholder="e.g., Electrical Engineering"
                className="enterprise-input mt-1"
              />
            </div>
          </div>

          <div>
            <label className="text-xs font-medium text-ink-muted">Question-Paper PDF File *</label>
            <input
              ref={fileInputRef}
              type="file"
              accept=".pdf,application/pdf"
              onChange={(e) => {
                const f = e.target.files?.[0] || null;
                setError('');
                if (f && !f.name.toLowerCase().endsWith('.pdf')) {
                  setError('Only PDF (.pdf) files are supported in extraction mode.');
                  e.target.value = '';
                  setPdfFile(null);
                  return;
                }
                setPdfFile(f);
              }}
              className="enterprise-input mt-1 text-xs"
            />
            {pdfFile && (
              <p className="text-xs text-success mt-1.5 font-medium">
                Ready to extract from: {pdfFile.name}
              </p>
            )}
          </div>

          {aiHealth?.checked && !aiHealth?.up && (
            <div className="rounded-lg border border-amber-300 bg-amber-50/70 dark:bg-amber-950/30 p-2.5 text-xs text-amber-800 dark:text-amber-300">
              FastAPI AI service is unavailable. You can still click to check connectivity, or restart services with <code>start_all.ps1</code>.
            </div>
          )}

          <button type="submit" disabled={extracting} className="btn-primary w-full">
            <FileSearch className="w-4 h-4" />
            {extracting ? 'Extracting Exact Questions & Diagrams from PDF...' : 'Extract Questions from PDF'}
          </button>
        </form>
      </div>

      {/* Extraction Session Summary + Flexible Selection Bar */}
      {job && (
        <div className="enterprise-card overflow-hidden">
          <div className="px-5 py-4 border-b border-border flex flex-wrap items-center justify-between gap-3">
            <div>
              <h3 className="font-semibold text-sm text-ink flex flex-wrap items-center gap-2">
                <span>Extracted Questions ({questions.length})</span>
                <span className="px-2 py-0.5 rounded bg-primary/10 text-primary text-[11px] font-medium">
                  Source: {job.originalFilename || job.title}
                </span>
                {job.ocrUsed && <StatusBadge status="PENDING_REVIEW" label="OCR Used" />}
                {lowConfidenceCount > 0 && (
                  <StatusBadge status="HIGH" label={`${lowConfidenceCount} Needs Verification`} />
                )}
              </h3>
              <p className="text-xs text-ink-muted mt-0.5">
                Job #{job.id}
                {job.pageCount ? ` • ${job.pageCount} page(s)` : ''}
                {job.answerKeyDetected ? ' • Answer key detected' : ' • Mark correct answers manually before approval'}
                {(job.unassignedImageCount || 0) > 0 ? ` • ${job.unassignedImageCount} unassigned image(s)` : ''}
              </p>
            </div>
            <button type="button" onClick={handleClearView} className="btn-secondary text-xs py-1.5 px-3 min-h-[32px]">
              Clear View
            </button>
          </div>

          {/* Selection Controls: Range + Individual + Count */}
          <div className="px-5 py-3.5 bg-surface-alt/50 border-b border-border space-y-3 text-xs">
            <div className="flex flex-wrap items-center gap-2.5">
              <label className="font-semibold text-ink whitespace-nowrap">Select Range / Numbers:</label>
              <input
                value={rangeInput}
                onChange={(e) => setRangeInput(e.target.value)}
                placeholder="e.g., 15-20 or 10, 13, 15"
                className="enterprise-input w-56 text-xs py-1.5"
              />
              <button type="button" onClick={() => applyRange('ADD')} className="btn-secondary text-xs py-1.5 px-3 min-h-[32px]">
                Add to Selection
              </button>
              <button type="button" onClick={() => applyRange('REPLACE')} className="btn-secondary text-xs py-1.5 px-3 min-h-[32px]">
                Select Only Range
              </button>
              <button
                type="button"
                onClick={() => setSelectedIds(questions.map((q) => q.id))}
                className="btn-secondary text-xs py-1.5 px-3 min-h-[32px]"
              >
                <CheckSquare className="w-3.5 h-3.5" /> Select All
              </button>
              <button
                type="button"
                onClick={() => setSelectedIds([])}
                className="btn-secondary text-xs py-1.5 px-3 min-h-[32px]"
              >
                <Square className="w-3.5 h-3.5" /> Clear Selection
              </button>
            </div>

            <div className="flex flex-wrap items-center justify-between gap-3">
              <div className="text-ink">
                <strong>{selectedIds.length}</strong> of <strong>{questions.length}</strong> selected
                {selectedIds.length > 0 && (
                  <span className="text-ink-muted ml-2">({selectedSourceLabel})</span>
                )}
              </div>
              <div className="flex flex-wrap items-center gap-2">
                {selectedPendingCount > 0 && (
                  <button
                    type="button"
                    disabled={busyKey === 'approve-selected'}
                    onClick={approveSelected}
                    className="btn-primary text-xs py-1.5 px-3 min-h-[32px]"
                  >
                    <CheckCheck className="w-3.5 h-3.5" />
                    {busyKey === 'approve-selected' ? 'Approving...' : `Approve Selected (${selectedPendingCount})`}
                  </button>
                )}
                <select
                  value={selectedExamId}
                  onChange={(e) => setSelectedExamId(e.target.value)}
                  className="enterprise-input max-w-xs text-xs py-1.5"
                >
                  <option value="">-- Select Draft Examination --</option>
                  {draftExams.map((e) => (
                    <option key={e.id} value={e.id}>
                      {e.examCode} — {e.title}
                    </option>
                  ))}
                </select>
                {draftExams.length === 0 && (
                  <button
                    type="button"
                    onClick={() => navigate('/admin/examinations')}
                    className="text-accent font-semibold hover:underline"
                  >
                    Create Draft Exam &rarr;
                  </button>
                )}
                <button
                  type="button"
                  disabled={!selectedExamId || selectedIds.length === 0 || busyKey === 'assign-exam'}
                  onClick={() => assignSelectedToExam(false)}
                  className="btn-secondary text-xs py-1.5 px-3 min-h-[32px]"
                >
                  Add Selected to Draft ({selectedIds.length})
                </button>
                <button
                  type="button"
                  disabled={!selectedExamId || selectedIds.length === 0 || selectedPendingCount > 0 || busyKey === 'publish-exam'}
                  onClick={() => assignSelectedToExam(true)}
                  title={selectedPendingCount > 0 ? 'Approve all selected questions first' : 'Publish examination'}
                  className="btn-primary text-xs py-1.5 px-3 min-h-[32px]"
                >
                  <Send className="w-3.5 h-3.5" />
                  {busyKey === 'publish-exam' ? 'Publishing...' : `Publish (${selectedIds.length})`}
                </button>
              </div>
            </div>
          </div>

          {/* Question List */}
          <div className="divide-y divide-border">
            {questions.map((q) => {
              const selIdx = selectedIds.indexOf(q.id);
              const isSelected = selIdx !== -1;
              const isApproved = q.approvalStatus === 'APPROVED';
              const valid = isExtractedQuestionValidForApproval(q);
              const isLow = q.extractionStatus === 'LOW_CONFIDENCE' || q.extractionStatus === 'NEEDS_REVIEW';
              const extraUrls = Array.isArray(q.additionalImageUrls) ? q.additionalImageUrls : [];

              return (
                <div
                  key={q.id}
                  className={`p-5 space-y-3 transition ${isSelected ? 'bg-primary/[0.03]' : ''}`}
                >
                  <div className="flex flex-wrap items-start justify-between gap-2">
                    <div className="flex flex-wrap items-center gap-2 text-xs">
                      <label className="inline-flex items-center gap-1.5 cursor-pointer select-none font-semibold text-ink">
                        <input
                          type="checkbox"
                          checked={isSelected}
                          onChange={() => toggleSelectId(q.id)}
                          className="w-4 h-4 accent-primary"
                        />
                        <span className="px-2 py-0.5 rounded bg-slate-900 text-white dark:bg-slate-100 dark:text-slate-900 font-mono text-[11px]">
                          Source Q#{q.sourceQuestionNumber || q.questionOrder}
                        </span>
                      </label>
                      {isSelected && (
                        <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded bg-primary/15 text-primary font-semibold text-[11px]">
                          Exam #{selIdx + 1}
                          <button
                            type="button"
                            onClick={() => moveSelectedOrder(q.id, -1)}
                            disabled={selIdx === 0}
                            className="disabled:opacity-30"
                            title="Move up in exam order"
                          >
                            <ArrowUp className="w-3 h-3" />
                          </button>
                          <button
                            type="button"
                            onClick={() => moveSelectedOrder(q.id, 1)}
                            disabled={selIdx === selectedIds.length - 1}
                            className="disabled:opacity-30"
                            title="Move down in exam order"
                          >
                            <ArrowDown className="w-3 h-3" />
                          </button>
                        </span>
                      )}
                      <span className="px-1.5 py-0.5 rounded bg-surface-alt border border-border text-[11px]">
                        {formatPages(q.sourcePageNumbers)}
                      </span>
                      <span className="px-1.5 py-0.5 rounded bg-surface-alt border border-border text-[11px]">
                        {q.questionType || 'SHORT_ANSWER'}
                      </span>
                      <label className="inline-flex items-center gap-1 text-[11px] text-ink-muted">
                        Marks:
                        <input
                          type="number"
                          min="1"
                          max="100"
                          defaultValue={q.marks}
                          onBlur={(e) => updateMarksInline(q, e.target.value)}
                          className="w-12 px-1 py-0.5 rounded border border-border bg-surface text-ink text-center text-[11px]"
                        />
                      </label>
                      <StatusBadge
                        status={isApproved ? 'APPROVED' : 'PENDING_REVIEW'}
                        label={isApproved ? 'APPROVED' : 'DRAFT'}
                      />
                      <StatusBadge
                        status={isLow ? 'MEDIUM' : 'VERIFIED'}
                        label={
                          q.extractionConfidence != null
                            ? `${isLow ? 'Verify' : 'Verified'} ${Math.round(q.extractionConfidence * 100)}%`
                            : q.extractionStatus || 'EXTRACTED'
                        }
                      />
                    </div>

                    <div className="flex flex-wrap items-center gap-1.5">
                      <button
                        type="button"
                        onClick={() =>
                          setComparePage({
                            pageNumber: firstPageNumber(q.sourcePageNumbers),
                            sourceLabel: `Source Q#${q.sourceQuestionNumber || q.questionOrder} (${formatPages(q.sourcePageNumbers)})`
                          })
                        }
                        className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]"
                      >
                        <FileText className="w-3.5 h-3.5" /> Compare PDF Page
                      </button>
                      <button
                        type="button"
                        disabled={busyKey === `img-${q.id}`}
                        onClick={() => {
                          cardImgTargetRef.current = q.id;
                          cardImgInputRef.current?.click();
                        }}
                        className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]"
                      >
                        <ImagePlus className="w-3.5 h-3.5" /> {q.imageUrl ? 'Replace Image' : 'Add Image'}
                      </button>
                      <button
                        type="button"
                        onClick={() => setEditingQ(JSON.parse(JSON.stringify(q)))}
                        className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]"
                      >
                        <Edit3 className="w-3.5 h-3.5" /> Edit
                      </button>
                      {!isApproved && (
                        <button
                          type="button"
                          disabled={!valid || busyKey === `approve-${q.id}`}
                          onClick={() => approveSingle(q.id)}
                          title={!valid ? 'Mark correct answer(s) and verify options before approving' : 'Approve question'}
                          className="btn-primary text-xs py-1 px-2.5 min-h-[30px]"
                        >
                          <CheckCircle2 className="w-3.5 h-3.5" /> Approve
                        </button>
                      )}
                    </div>
                  </div>

                  {q.extractionNotes && (
                    <div className="flex items-start gap-2 rounded-lg border border-amber-300 bg-amber-50/70 dark:bg-amber-950/30 p-2 text-xs text-amber-800 dark:text-amber-300">
                      <AlertTriangle className="w-3.5 h-3.5 shrink-0 mt-0.5" />
                      <span>{q.extractionNotes}</span>
                    </div>
                  )}

                  <p className="text-sm font-medium text-ink whitespace-pre-wrap leading-relaxed">
                    {q.questionText}
                  </p>

                  {(q.imageUrl || extraUrls.length > 0) && (
                    <div className="flex flex-wrap gap-3 items-start">
                      {q.imageUrl && (
                        <div className="space-y-1">
                          <QuestionImage
                            key={`${q.id}-${q.imageUrl}`}
                            src={q.imageUrl}
                            alt={`Extracted image for Q#${q.sourceQuestionNumber}`}
                            caption={q.imageOriginalName || 'Extracted PDF figure'}
                            maxHeightClass="max-h-60"
                          />
                          <div>
                            <button
                              type="button"
                              onClick={() => removePrimaryImage(q.id)}
                              className="text-[11px] text-danger hover:underline inline-flex items-center gap-1"
                            >
                              <Trash2 className="w-3 h-3" /> Remove image
                            </button>
                          </div>
                        </div>
                      )}
                      {extraUrls.map((url, idx) => (
                        <div key={`${q.id}-extra-${idx}`} className="space-y-1">
                          <QuestionImage
                            src={url}
                            alt={`Extracted figure ${idx + 2} for Q#${q.sourceQuestionNumber}`}
                            caption={`Extracted figure ${idx + 2}`}
                            maxHeightClass="max-h-60"
                          />
                          <div>
                            <button
                              type="button"
                              onClick={() => removeExtraImage(q.id, idx)}
                              className="text-[11px] text-danger hover:underline inline-flex items-center gap-1"
                            >
                              <Trash2 className="w-3 h-3" /> Remove image
                            </button>
                          </div>
                        </div>
                      ))}
                    </div>
                  )}

                  {q.options?.length > 0 && (
                    <div className="grid grid-cols-1 sm:grid-cols-2 gap-2 text-xs">
                      {q.options.map((o, oi) => (
                        <div
                          key={o.id || `${o.optionLabel}-${oi}`}
                          className={`p-2 rounded border ${o.isCorrect ? 'border-emerald-400 bg-emerald-50/70 dark:bg-emerald-950/30 font-semibold' : 'border-border'}`}
                        >
                          {o.optionLabel}. {o.optionText}
                        </div>
                      ))}
                    </div>
                  )}
                </div>
              );
            })}
          </div>
        </div>
      )}

      {/* Compare Original PDF Page Modal */}
      {comparePage && (
        <div
          className="fixed inset-0 z-50 bg-black/70 backdrop-blur-sm flex items-center justify-center p-4"
          onClick={() => setComparePage(null)}
        >
          <div
            className="enterprise-card max-w-4xl w-full max-h-[92vh] overflow-y-auto p-5 space-y-3"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between border-b border-border pb-2.5">
              <div className="flex items-center gap-3">
                <h3 className="font-semibold text-sm text-ink">{comparePage.sourceLabel} — Original PDF</h3>
                <div className="inline-flex items-center gap-1 text-xs">
                  <button
                    type="button"
                    disabled={comparePage.pageNumber <= 1}
                    onClick={() => setComparePage({ ...comparePage, pageNumber: comparePage.pageNumber - 1 })}
                    className="btn-secondary text-xs py-1 px-2 min-h-[26px]"
                  >
                    Prev Page
                  </button>
                  <span className="px-2">Page {comparePage.pageNumber}</span>
                  <button
                    type="button"
                    disabled={job?.pageCount && comparePage.pageNumber >= job.pageCount}
                    onClick={() => setComparePage({ ...comparePage, pageNumber: comparePage.pageNumber + 1 })}
                    className="btn-secondary text-xs py-1 px-2 min-h-[26px]"
                  >
                    Next Page
                  </button>
                </div>
              </div>
              <button type="button" onClick={() => setComparePage(null)}><X className="w-5 h-5" /></button>
            </div>
            {compareLoading ? (
              <div className="h-64 flex items-center justify-center text-sm text-ink-muted">Rendering PDF page...</div>
            ) : comparePageUrl ? (
              <img
                src={comparePageUrl}
                alt={`Source PDF page ${comparePage.pageNumber}`}
                className="w-full h-auto rounded border border-border bg-white"
              />
            ) : (
              <p className="text-xs text-danger">Unable to display this PDF page.</p>
            )}
          </div>
        </div>
      )}

      {/* Edit Extracted Question Modal */}
      {editingQ && (
        <div className="fixed inset-0 z-50 bg-black/50 flex items-center justify-center p-4">
          <div className="enterprise-card max-w-2xl w-full max-h-[90vh] overflow-y-auto p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-2">
              <h3 className="font-semibold text-base text-ink">
                Edit Extracted Question (Source Q#{editingQ.sourceQuestionNumber || editingQ.questionOrder})
              </h3>
              <button type="button" onClick={() => setEditingQ(null)}><X className="w-5 h-5" /></button>
            </div>
            <form onSubmit={saveEditModal} className="space-y-3 text-sm">
              <div>
                <label className="text-xs font-medium text-ink-muted">Question Text</label>
                <textarea
                  rows={4}
                  required
                  value={editingQ.questionText}
                  onChange={(e) => setEditingQ({ ...editingQ, questionText: e.target.value })}
                  className="enterprise-input mt-1"
                />
              </div>

              <div className="rounded-lg border border-dashed border-border p-3 bg-surface-alt/40 space-y-2">
                <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                  <span className="font-semibold text-ink">Question Image (Manual Upload / Replace)</span>
                  <div className="flex items-center gap-2">
                    <input
                      ref={modalImgInputRef}
                      type="file"
                      accept="image/png,image/jpeg,image/webp,.png,.jpg,.jpeg,.webp"
                      className="hidden"
                      onChange={(e) => {
                        const f = e.target.files?.[0];
                        e.target.value = '';
                        if (f) uploadImage(editingQ.id, f);
                      }}
                    />
                    <button
                      type="button"
                      onClick={() => modalImgInputRef.current?.click()}
                      className="btn-secondary text-xs py-1 px-2.5 min-h-[28px]"
                    >
                      <ImagePlus className="w-3.5 h-3.5" /> {editingQ.imageUrl ? 'Replace Image' : 'Add Image'}
                    </button>
                    {editingQ.imageUrl && (
                      <button
                        type="button"
                        onClick={() => removePrimaryImage(editingQ.id)}
                        className="btn-secondary text-xs py-1 px-2.5 min-h-[28px] text-danger border-danger/40"
                      >
                        <Trash2 className="w-3 h-3" /> Remove
                      </button>
                    )}
                  </div>
                </div>
                {editingQ.imageUrl && (
                  <QuestionImage
                    key={`${editingQ.id}-${editingQ.imageUrl}`}
                    src={editingQ.imageUrl}
                    alt="Question diagram preview"
                    maxHeightClass="max-h-48"
                  />
                )}
              </div>

              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="text-xs font-medium text-ink-muted">Question Type</label>
                  <select
                    value={editingQ.questionType || 'SHORT_ANSWER'}
                    onChange={(e) => setEditingQ({ ...editingQ, questionType: e.target.value })}
                    className="enterprise-input mt-1"
                  >
                    <option value="MCQ">MCQ (Single Choice)</option>
                    <option value="CHECKBOXES">Multiple Select</option>
                    <option value="TRUE_FALSE">True / False</option>
                    <option value="SHORT_ANSWER">Short Answer / Numerical</option>
                    <option value="PARAGRAPH">Long Answer / Descriptive</option>
                  </select>
                </div>
                <div>
                  <label className="text-xs font-medium text-ink-muted">Marks</label>
                  <input
                    type="number"
                    min="1"
                    max="100"
                    required
                    value={editingQ.marks}
                    onChange={(e) => setEditingQ({ ...editingQ, marks: Number(e.target.value) })}
                    className="enterprise-input mt-1"
                  />
                </div>
              </div>

              {editingQ.questionType === 'TRUE_FALSE' && (
                <div className="flex items-center gap-4 text-xs">
                  <span className="text-ink-muted font-medium">Correct Answer:</span>
                  <label className="inline-flex items-center gap-1.5">
                    <input
                      type="radio"
                      name="tf-edit"
                      checked={editingQ.correctBooleanAnswer === true}
                      onChange={() => setEditingQ({ ...editingQ, correctBooleanAnswer: true })}
                    /> True
                  </label>
                  <label className="inline-flex items-center gap-1.5">
                    <input
                      type="radio"
                      name="tf-edit"
                      checked={editingQ.correctBooleanAnswer === false}
                      onChange={() => setEditingQ({ ...editingQ, correctBooleanAnswer: false })}
                    /> False
                  </label>
                </div>
              )}

              {editingQ.options?.length > 0 && (
                <div className="space-y-2">
                  <label className="text-xs font-medium text-ink-muted">Options (mark correct answer(s))</label>
                  {editingQ.options.map((opt, idx) => (
                    <div key={idx} className="flex items-center gap-2">
                      <input
                        type={editingQ.questionType === 'CHECKBOXES' ? 'checkbox' : 'radio'}
                        name="edit-ext-correct"
                        checked={Boolean(opt.isCorrect)}
                        onChange={(e) => {
                          const next = editingQ.options.map((o, i) =>
                            editingQ.questionType === 'CHECKBOXES'
                              ? i === idx ? { ...o, isCorrect: e.target.checked } : o
                              : { ...o, isCorrect: i === idx }
                          );
                          setEditingQ({ ...editingQ, options: next });
                        }}
                      />
                      <span className="text-xs font-bold w-6">{opt.optionLabel}</span>
                      <input
                        value={opt.optionText}
                        onChange={(e) => {
                          const next = editingQ.options.map((o, i) =>
                            i === idx ? { ...o, optionText: e.target.value } : o
                          );
                          setEditingQ({ ...editingQ, options: next });
                        }}
                        className="enterprise-input text-xs flex-1"
                      />
                    </div>
                  ))}
                </div>
              )}

              <div className="flex justify-end gap-2 pt-2">
                <button type="button" onClick={() => setEditingQ(null)} className="btn-secondary">Cancel</button>
                <button type="submit" className="btn-primary">Save Changes</button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
