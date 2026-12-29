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
  ImagePlus,
  Send,
  Square,
  Trash2,
  X
} from 'lucide-react';
import { api } from '../../api/client';
import StatusBadge from '../StatusBadge';
import QuestionImage from '../QuestionImage';
import MathText from '../MathText';
import OptionContent, { hasCorruptedGlyphs, optionHasContent, validateOptionImageFile } from '../OptionContent';
import OptionBlocksEditor, { firstOptionImageUrl, normalizeOptionBlocks, summarizeOptionText } from '../OptionBlocksEditor';
import { validateQuestionImageFile } from './ExamQuestionsEditor';

const EXTRACT_JOB_STORAGE_KEY = 'pdf_extract_active_job_id';
const selectionStorageKey = (jobId) => `pdf_extract_selected_ids_${jobId}`;
const filterMetaStorageKey = (jobId) => `pdf_extract_filter_meta_${jobId}`;
const ALLOWED_DOC_EXTS = ['.pdf', '.docx', '.doc', '.xlsx', '.xls'];

function isAllowedDocFile(filename) {
  const lower = String(filename || '').toLowerCase();
  return ALLOWED_DOC_EXTS.some((ext) => lower.endsWith(ext));
}

function getApprovalBlockerReason(q) {
  if (!q || !q.questionText || !q.questionText.trim()) return 'Question text is empty.';
  if (hasCorruptedGlyphs(q.questionText)) {
    return 'Question text contains corrupted PDF font glyphs (□/▯/missing Unicode). Fix the text before approving.';
  }
  const marks = Number(q.marks);
  if (!Number.isFinite(marks) || marks < 1 || marks > 100) return 'Marks must be between 1 and 100.';
  const type = q.questionType || 'SHORT_ANSWER';
  if (['SHORT_ANSWER', 'PARAGRAPH', 'THEORY', 'FILE_UPLOAD', 'DATE', 'TIME', 'LINEAR_SCALE', 'RATING'].includes(type)) {
    return null;
  }
  if (type === 'TRUE_FALSE') {
    if (q.correctBooleanAnswer === true || q.correctBooleanAnswer === false) return null;
    if (Array.isArray(q.options) && q.options.some((o) => Boolean(o.isCorrect))) return null;
    return 'Select True or False as the correct answer.';
  }
  const allOpts = Array.isArray(q.options) ? q.options : [];
  for (const o of allOpts) {
    if (hasCorruptedGlyphs(o.optionText)) {
      return `Option ${o.optionLabel} contains corrupted PDF font glyphs. Replace with the original PDF crop or edit before approving.`;
    }
    if (o.needsReview) {
      return `Option ${o.optionLabel} requires math review against the source PDF before approving.`;
    }
  }
  const opts = allOpts.filter(optionHasContent);
  if (opts.length < 2) return 'Add at least 2 answer options (text or image).';
  if (!opts.some((o) => Boolean(o.isCorrect))) return 'Mark at least one correct option before approving.';
  return null;
}

function isExtractedQuestionValidForApproval(q) {
  return getApprovalBlockerReason(q) === null;
}

function formatPages(raw) {
  if (!raw) return null;
  const parts = String(raw).split(',').map((s) => s.trim()).filter(Boolean);
  if (parts.length === 0) return null;
  if (parts.length === 1) return `Page ${parts[0]}`;
  return `Pages ${parts.join(', ')}`;
}

/**
 * Parses and validates pre-extraction filter inputs (range start/end and/or individual numbers).
 * Returns { error, startNum, endNum, cleanedIndividual, summaryLabel, count }.
 */
export function buildPreExtractFilter(rangeStart, rangeEnd, individualInput) {
  const sRaw = String(rangeStart ?? '').trim();
  const eRaw = String(rangeEnd ?? '').trim();
  const iRaw = String(individualInput ?? '').trim();

  if (!sRaw && !eRaw && !iRaw) {
    return {
      error: '',
      startNum: null,
      endNum: null,
      cleanedIndividual: '',
      summaryLabel: 'All questions detected in file',
      count: null
    };
  }

  let startNum = null;
  let endNum = null;
  const combined = new Set();

  if (sRaw || eRaw) {
    if (!sRaw || !eRaw) {
      return {
        error: 'Provide both Starting and Ending Question Numbers for a range (or leave both blank).',
        startNum: null,
        endNum: null,
        cleanedIndividual: '',
        summaryLabel: '',
        count: 0
      };
    }
    if (!/^\d+$/.test(sRaw) || !/^\d+$/.test(eRaw)) {
      return {
        error: 'Starting and Ending Question Numbers must be positive integers.',
        startNum: null,
        endNum: null,
        cleanedIndividual: '',
        summaryLabel: '',
        count: 0
      };
    }
    startNum = Number(sRaw);
    endNum = Number(eRaw);
    if (startNum <= 0 || endNum <= 0) {
      return {
        error: 'Question numbers must be greater than 0.',
        startNum: null,
        endNum: null,
        cleanedIndividual: '',
        summaryLabel: '',
        count: 0
      };
    }
    if (startNum > endNum) {
      return {
        error: `Starting question (${startNum}) cannot exceed ending question (${endNum}).`,
        startNum: null,
        endNum: null,
        cleanedIndividual: '',
        summaryLabel: '',
        count: 0
      };
    }
    if (endNum - startNum > 500) {
      return {
        error: 'Range cannot span more than 500 questions at once.',
        startNum: null,
        endNum: null,
        cleanedIndividual: '',
        summaryLabel: '',
        count: 0
      };
    }
    for (let n = startNum; n <= endNum; n++) combined.add(n);
  }

  const indivNums = [];
  if (iRaw) {
    const tokens = iRaw.split(/[,;\s]+/).map((t) => t.trim()).filter(Boolean);
    for (const token of tokens) {
      const rangeMatch = token.match(/^(\d+)\s*[-–—]\s*(\d+)$/);
      if (rangeMatch) {
        const a = Number(rangeMatch[1]);
        const b = Number(rangeMatch[2]);
        if (a <= 0 || b <= 0 || a > b || b - a > 500) {
          return {
            error: `Invalid range "${token}" in individual numbers. Use e.g. 15-20 or 5, 12, 19, 30.`,
            startNum: null,
            endNum: null,
            cleanedIndividual: '',
            summaryLabel: '',
            count: 0
          };
        }
        for (let n = a; n <= b; n++) {
          indivNums.push(n);
          combined.add(n);
        }
        continue;
      }
      if (!/^\d+$/.test(token) || Number(token) <= 0) {
        return {
          error: `Invalid question number "${token}". Use positive integers separated by commas (e.g., 5, 12, 19, 30).`,
          startNum: null,
          endNum: null,
          cleanedIndividual: '',
          summaryLabel: '',
          count: 0
        };
      }
      const n = Number(token);
      indivNums.push(n);
      combined.add(n);
    }
  }

  const parts = [];
  if (startNum !== null && endNum !== null) parts.push(`Questions ${startNum}–${endNum}`);
  if (indivNums.length > 0) parts.push(`Individual: ${Array.from(new Set(indivNums)).join(', ')}`);
  const sorted = Array.from(combined).sort((a, b) => a - b);
  return {
    error: '',
    startNum,
    endNum,
    cleanedIndividual: Array.from(new Set(indivNums)).join(', '),
    summaryLabel: `${parts.join(' + ')} (${sorted.length} unique: Q${sorted.slice(0, 12).join(', Q')}${sorted.length > 12 ? ', ...' : ''})`,
    count: sorted.length
  };
}

export default function PdfExtractionPanel({ aiHealth, onHealthRefresh }) {
  const navigate = useNavigate();
  const [docFile, setDocFile] = useState(null);
  const [title, setTitle] = useState('');
  const [subject, setSubject] = useState('');
  const [rangeStart, setRangeStart] = useState('');
  const [rangeEnd, setRangeEnd] = useState('');
  const [individualInput, setIndividualInput] = useState('');
  const [extracting, setExtracting] = useState(false);

  const [job, setJob] = useState(null);
  const [questions, setQuestions] = useState([]);
  const [selectedIds, setSelectedIds] = useState([]); // ordered array of question IDs for exam
  const [filterMeta, setFilterMeta] = useState(null); // { appliedFilter, totalDetectedInSource }

  const [draftExams, setDraftExams] = useState([]);
  const [selectedExamId, setSelectedExamId] = useState('');

  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [busyKey, setBusyKey] = useState(null);

  const [editingQ, setEditingQ] = useState(null);
  const [previewQ, setPreviewQ] = useState(null);
  const [extractStage, setExtractStage] = useState('');

  const fileInputRef = useRef(null);
  const cardImgInputRef = useRef(null);
  const cardImgTargetRef = useRef(null);
  const modalImgInputRef = useRef(null);
  const optImgInputRef = useRef(null);
  const optImgTargetRef = useRef(null);

  const liveFilter = useMemo(
    () => buildPreExtractFilter(rangeStart, rangeEnd, individualInput),
    [rangeStart, rangeEnd, individualInput]
  );

  const loadDraftExams = async () => {
    const res = await api.get('/examinations');
    const drafts = (res.data?.data || []).filter((e) => e.status === 'DRAFT');
    setDraftExams(drafts);
    if (selectedExamId && !drafts.some((d) => String(d.id) === String(selectedExamId))) {
      setSelectedExamId('');
    }
  };

  const loadJobById = async (jobId, restoreSelection = false) => {
    const res = await api.get(`/study-materials/${jobId}`);
    const data = res.data?.data;
    if (!data) return;
    setJob(data);
    const qs = (data.draftQuestions || []).filter((q) => q.approvalStatus !== 'REJECTED');
    setQuestions(qs);

    if (data.appliedFilter || data.totalDetectedInSource != null) {
      setFilterMeta({
        appliedFilter: data.appliedFilter || 'ALL',
        totalDetectedInSource: data.totalDetectedInSource ?? qs.length
      });
    } else {
      try {
        const savedMeta = JSON.parse(sessionStorage.getItem(filterMetaStorageKey(data.id)) || 'null');
        if (savedMeta) setFilterMeta(savedMeta);
      } catch {
        // ignore storage errors
      }
    }

    if (restoreSelection) {
      try {
        const savedSel = JSON.parse(sessionStorage.getItem(selectionStorageKey(data.id)) || 'null');
        if (Array.isArray(savedSel) && savedSel.length > 0) {
          const validIds = Array.from(new Set(savedSel.filter((id) => qs.some((q) => q.id === id))));
          setSelectedIds(validIds.length > 0 ? validIds : qs.map((q) => q.id));
        } else {
          setSelectedIds(qs.map((q) => q.id));
        }
      } catch {
        setSelectedIds(qs.map((q) => q.id));
      }
    } else {
      setSelectedIds((prev) => {
        const kept = prev.filter((id) => qs.some((q) => q.id === id));
        return kept.length > 0 ? kept : qs.map((q) => q.id);
      });
    }
    sessionStorage.setItem(EXTRACT_JOB_STORAGE_KEY, String(data.id));
  };

  useEffect(() => {
    if (!job?.id) return;
    try {
      sessionStorage.setItem(selectionStorageKey(job.id), JSON.stringify(selectedIds));
    } catch {
      // ignore storage quota errors
    }
  }, [job?.id, selectedIds]);

  useEffect(() => {
    loadDraftExams().catch((err) => setError(err.message));
    const savedId = sessionStorage.getItem(EXTRACT_JOB_STORAGE_KEY);
    if (savedId) {
      loadJobById(savedId, true).catch((err) => {
        if (err?.response?.status === 404 && /not found/i.test(err.message || '')) {
          sessionStorage.removeItem(EXTRACT_JOB_STORAGE_KEY);
        } else {
          setError(`Unable to restore extraction job #${savedId}: ${err.message}`);
        }
      });
    }
  }, []);

  const handleExtractDocument = async (e) => {
    e.preventDefault();
    setError('');
    setMessage('');

    if (!docFile) {
      setError('Please upload a PDF (.pdf), Word (.docx, .doc), or Excel (.xlsx, .xls) file first.');
      return;
    }
    if (!isAllowedDocFile(docFile.name)) {
      setError('Unsupported file type. Please upload PDF (.pdf), Word (.docx, .doc), or Excel (.xlsx, .xls).');
      return;
    }
    if (liveFilter.error) {
      setError(liveFilter.error);
      return;
    }

    setExtracting(true);
    setExtractStage(`1. Uploading ${docFile.name}...`);
    sessionStorage.removeItem(EXTRACT_JOB_STORAGE_KEY);
    setJob(null);
    setQuestions([]);
    setSelectedIds([]);
    setFilterMeta(null);

    const stageTimers = [
      setTimeout(() => setExtractStage('2. Reading document content & structure...'), 700),
      setTimeout(() => setExtractStage('3. Detecting original numbered questions & applying filter...'), 2200),
      setTimeout(() => setExtractStage('4. Extracting embedded diagrams & images...'), 4200),
      setTimeout(() => setExtractStage('5. Saving filtered questions to MySQL...'), 6800)
    ];

    try {
      const fd = new FormData();
      fd.append('file', docFile);
      if (title.trim()) fd.append('title', title.trim());
      if (subject.trim()) fd.append('subject', subject.trim());
      if (liveFilter.startNum !== null) fd.append('startQuestion', String(liveFilter.startNum));
      if (liveFilter.endNum !== null) fd.append('endQuestion', String(liveFilter.endNum));
      if (liveFilter.cleanedIndividual) fd.append('individualNumbers', liveFilter.cleanedIndividual);

      const res = await api.post('/study-materials/extract-document', fd);
      const created = res.data?.data;
      if (!created?.id) {
        throw new Error('Extraction completed without returning a job record.');
      }
      const extractedQs = (created.draftQuestions || []).filter((q) => q.approvalStatus !== 'REJECTED');
      if (extractedQs.length === 0) {
        throw new Error(
          'No matching questions were extracted. Verify that the document has numbered questions and that your selected range/numbers exist in the file.'
        );
      }

      const meta = {
        appliedFilter: created.appliedFilter || (liveFilter.count ? liveFilter.summaryLabel : 'ALL'),
        totalDetectedInSource: created.totalDetectedInSource ?? extractedQs.length
      };
      setFilterMeta(meta);
      try {
        sessionStorage.setItem(filterMetaStorageKey(created.id), JSON.stringify(meta));
      } catch {
        // ignore quota errors
      }

      const allNewIds = extractedQs.map((q) => q.id);
      setExtractStage(`6. Extraction completed — ${extractedQs.length} matching question(s) ready for review.`);
      setJob(created);
      setQuestions(extractedQs);
      setSelectedIds(allNewIds);
      sessionStorage.setItem(EXTRACT_JOB_STORAGE_KEY, String(created.id));
      try {
        sessionStorage.setItem(selectionStorageKey(created.id), JSON.stringify(allNewIds));
      } catch {
        // ignore quota errors
      }

      setDocFile(null);
      setTitle('');
      if (fileInputRef.current) fileInputRef.current.value = '';

      const sourceNote =
        meta.totalDetectedInSource > extractedQs.length
          ? ` (filtered from ${meta.totalDetectedInSource} total detected using ${meta.appliedFilter})`
          : '';
      setMessage(
        `Extracted ${extractedQs.length} exact question(s)${sourceNote} from "${created.originalFilename}"` +
          (created.pageCount ? ` (${created.pageCount} page(s))` : '') +
          (created.ocrUsed ? ' using OCR.' : '.') +
          ' Review, edit, add/replace images, approve, and add to an examination draft below.'
      );
      await loadDraftExams();
      if (onHealthRefresh) await onHealthRefresh();
    } catch (err) {
      setExtractStage('');
      setError(err.message);
      if (onHealthRefresh) await onHealthRefresh();
    } finally {
      stageTimers.forEach((t) => clearTimeout(t));
      setExtracting(false);
    }
  };

  const handleClearView = () => {
    if (job?.id) {
      sessionStorage.removeItem(selectionStorageKey(job.id));
      sessionStorage.removeItem(filterMetaStorageKey(job.id));
    }
    sessionStorage.removeItem(EXTRACT_JOB_STORAGE_KEY);
    setJob(null);
    setQuestions([]);
    setSelectedIds([]);
    setFilterMeta(null);
    setMessage('');
    setError('');
  };

  const toggleSelectId = (id) => {
    setSelectedIds((prev) => (prev.includes(id) ? prev.filter((x) => x !== id) : [...prev, id]));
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

  const approveSingle = async (q) => {
    const blocker = getApprovalBlockerReason(q);
    if (blocker) {
      setError(`Cannot approve Q#${q.sourceQuestionNumber || q.questionOrder}: ${blocker}`);
      return;
    }
    setError('');
    setMessage('');
    setBusyKey(`approve-${q.id}`);
    try {
      await api.patch(`/questions/${q.id}/approval?status=APPROVED`);
      await loadJobById(job.id);
      setMessage(`Question Q#${q.sourceQuestionNumber || q.questionOrder} approved.`);
    } catch (err) {
      setError(err.message);
    } finally {
      setBusyKey(null);
    }
  };

  const approveSelected = async () => {
    const draftSelected = selectedQuestions.filter((q) => q.approvalStatus !== 'APPROVED');
    if (draftSelected.length === 0) return;
    const validIds = draftSelected.filter((q) => isExtractedQuestionValidForApproval(q)).map((q) => q.id);
    const invalidQs = draftSelected.filter((q) => !isExtractedQuestionValidForApproval(q));

    setError('');
    setMessage('');
    if (validIds.length === 0) {
      const reasons = invalidQs
        .slice(0, 5)
        .map((q) => `Q#${q.sourceQuestionNumber || q.questionOrder}: ${getApprovalBlockerReason(q)}`)
        .join(' | ');
      setError(`None of the selected questions can be approved yet. ${reasons}`);
      return;
    }

    setBusyKey('approve-selected');
    try {
      const res = await api.post('/questions/approve-all', { questionIds: validIds });
      const data = res.data?.data || {};
      setMessage(`Approved ${data.approvedCount ?? validIds.length} question(s).`);
      if (invalidQs.length > 0 || (data.invalidCount ?? 0) > 0) {
        const reasons = invalidQs
          .slice(0, 5)
          .map((q) => `Q#${q.sourceQuestionNumber || q.questionOrder}: ${getApprovalBlockerReason(q)}`)
          .join(' | ');
        setError(
          `${invalidQs.length || data.invalidCount} question(s) need attention before approval. ${reasons}`
        );
      }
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
      setMessage('Question changes saved.');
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

  const uploadOptionImageInline = async (q, optIndex, file, replace = false) => {
    const valErr = validateOptionImageFile(file);
    if (valErr) {
      setError(valErr);
      return;
    }
    const targetOpt = q?.options?.[optIndex];
    if (!targetOpt) return;
    setError('');
    setMessage('');
    setBusyKey(`opt-img-${q.id}-${optIndex}`);
    try {
      const fd = new FormData();
      fd.append('file', file);
      const upRes = await api.post(`/questions/${q.id}/option-image`, fd);
      const upData = upRes.data?.data || {};
      const imgUrl = upData.storageUrl || upData.publicUrl;
      if (!imgUrl) throw new Error('Server did not return an uploaded option image URL.');
      const newBlock = { type: 'image', url: imgUrl, originalName: upData.originalName || file.name };
      const curBlocks = normalizeOptionBlocks(targetOpt);
      const firstImgIdx = curBlocks.findIndex((b) => b && b.type === 'image' && b.url);
      const nextBlocks =
        replace && firstImgIdx >= 0
          ? curBlocks.map((b, i) => (i === firstImgIdx ? newBlock : b))
          : [...curBlocks, newBlock];
      const nextOptions = (q.options || []).map((o, i) =>
        i === optIndex
          ? {
              ...o,
              contentBlocks: nextBlocks,
              optionText: summarizeOptionText(nextBlocks),
              imageUrl: firstOptionImageUrl(nextBlocks)
            }
          : o
      );
      await api.put(`/questions/${q.id}`, { ...q, options: nextOptions });
      await loadJobById(job.id);
      setMessage(`Option ${targetOpt.optionLabel} image ${replace ? 'replaced' : 'added'}.`);
    } catch (upErr) {
      setError(upErr.message || 'Failed to upload option image.');
    } finally {
      setBusyKey(null);
    }
  };

  const removeOptionImageInline = async (q, optIndex) => {
    const targetOpt = q?.options?.[optIndex];
    if (!targetOpt) return;
    const curBlocks = normalizeOptionBlocks(targetOpt);
    let lastImgIdx = -1;
    for (let i = curBlocks.length - 1; i >= 0; i--) {
      if (curBlocks[i]?.type === 'image' && curBlocks[i]?.url) {
        lastImgIdx = i;
        break;
      }
    }
    if (lastImgIdx < 0) return;
    setError('');
    setMessage('');
    setBusyKey(`opt-img-${q.id}-${optIndex}`);
    try {
      const nextBlocks = curBlocks.filter((_, i) => i !== lastImgIdx);
      const nextOptions = (q.options || []).map((o, i) =>
        i === optIndex
          ? {
              ...o,
              contentBlocks: nextBlocks.length > 0 ? nextBlocks : [{ type: 'text', text: '' }],
              optionText: summarizeOptionText(nextBlocks),
              imageUrl: firstOptionImageUrl(nextBlocks)
            }
          : o
      );
      await api.put(`/questions/${q.id}`, { ...q, options: nextOptions });
      await loadJobById(job.id);
      setMessage(`Removed image from Option ${targetOpt.optionLabel}. Existing text preserved.`);
    } catch (remErr) {
      setError(remErr.message || 'Failed to remove option image.');
    } finally {
      setBusyKey(null);
    }
  };

  const assignSelectedToExam = async (andPublish = false) => {
    if (!selectedExamId) {
      setError('Select a Draft Examination first.');
      return;
    }
    const approvedSelected = selectedQuestions.filter((q) => q.approvalStatus === 'APPROVED');
    if (approvedSelected.length === 0) {
      setError('Approve at least one extracted question before adding to a draft examination.');
      return;
    }
    if (selectedPendingCount > 0) {
      setError(
        `Approve all ${selectedPendingCount} remaining unapproved selected question(s) before ${andPublish ? 'publishing' : 'adding to draft'}.`
      );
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
      const totalMarks = approvedSelected.reduce((acc, q) => acc + (Number(q.marks) || 0), 0);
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
        questionIds: approvedSelected.map((q) => q.id)
      };
      await api.put(`/examinations/${targetExam.id}`, payload);
      if (andPublish) {
        const pubRes = await api.post(`/examinations/${targetExam.id}/publish`);
        const nextStatus = pubRes.data?.data?.status;
        setMessage(
          `Published ${targetExam.examCode} with exactly ${approvedSelected.length} approved question(s) (${nextStatus === 'ACTIVE' ? 'Ongoing' : 'Scheduled'}).`
        );
        setSelectedExamId('');
      } else {
        setMessage(
          `Added ${approvedSelected.length} approved question(s) (${selectedSourceLabel}) to draft exam ${targetExam.examCode}.`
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
  const selectedApprovedCount = selectedQuestions.length - selectedPendingCount;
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
      <input
        ref={optImgInputRef}
        type="file"
        accept="image/png,image/jpeg,image/webp,.png,.jpg,.jpeg,.webp"
        className="hidden"
        onChange={(e) => {
          const f = e.target.files?.[0];
          const target = optImgTargetRef.current;
          optImgTargetRef.current = null;
          e.target.value = '';
          if (f && target) {
            uploadOptionImageInline(target.q, target.optIndex, f, target.replace);
          }
        }}
      />

      {error && <div className="enterprise-card p-3 text-xs text-danger border-danger">{error}</div>}
      {message && <div className="enterprise-card p-3 text-xs text-success border-emerald-300">{message}</div>}

      {/* Steps 1–4: Paper Title & Subject -> Upload File -> Question Range Filters -> Extract Questions */}
      <div className="max-w-3xl">
        <form onSubmit={handleExtractDocument} className="enterprise-card p-5 space-y-4 text-sm">
          <div className="border-b border-border pb-3">
            <h3 className="font-semibold text-sm text-ink flex items-center gap-2">
              <FileSearch className="w-4 h-4 text-primary" />
              Extract Questions from Document (PDF / Word / Excel)
            </h3>
            <p className="text-xs text-ink-muted mt-0.5">
              Upload your file, pick the exact question range or individual numbers you need, then click Extract Questions. Only those matching questions are extracted and saved.
            </p>
          </div>

          {/* Step 1: Paper Title and Subject */}
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <div>
              <label className="text-xs font-medium text-ink-muted">1. Paper Title (Optional)</label>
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

          {/* Step 2: Upload File */}
          <div>
            <label className="text-xs font-medium text-ink-muted">
              2. Upload Question Paper File (PDF, Word, or Excel) *
            </label>
            <input
              ref={fileInputRef}
              type="file"
              accept=".pdf,.docx,.doc,.xlsx,.xls,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document,application/msword,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet,application/vnd.ms-excel"
              onChange={(e) => {
                const f = e.target.files?.[0] || null;
                setError('');
                if (f && !isAllowedDocFile(f.name)) {
                  setError('Unsupported file format. Upload PDF (.pdf), Word (.docx, .doc), or Excel (.xlsx, .xls).');
                  e.target.value = '';
                  setDocFile(null);
                  return;
                }
                setDocFile(f);
              }}
              className="enterprise-input mt-1 text-xs"
            />
            {docFile && (
              <p className="text-xs text-success mt-1.5 font-medium">
                Selected file: {docFile.name}
              </p>
            )}
          </div>

          {/* Step 3: Question Range Filters (BEFORE Extract button) */}
          <div className="rounded-lg border border-border bg-surface-alt/50 p-4 space-y-3 text-xs">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <p className="font-semibold text-ink">3. Select Question Range / Numbers (Before Extraction)</p>
              {(rangeStart || rangeEnd || individualInput) && (
                <button
                  type="button"
                  onClick={() => {
                    setRangeStart('');
                    setRangeEnd('');
                    setIndividualInput('');
                  }}
                  className="text-[11px] text-ink-muted hover:text-danger"
                >
                  Clear filters
                </button>
              )}
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
              <div>
                <label className="text-[11px] font-medium text-ink-muted">Starting Question Number</label>
                <input
                  type="number"
                  min="1"
                  value={rangeStart}
                  onChange={(e) => setRangeStart(e.target.value)}
                  placeholder="e.g., 15"
                  className="enterprise-input mt-1 text-xs"
                />
              </div>
              <div>
                <label className="text-[11px] font-medium text-ink-muted">Ending Question Number</label>
                <input
                  type="number"
                  min="1"
                  value={rangeEnd}
                  onChange={(e) => setRangeEnd(e.target.value)}
                  placeholder="e.g., 20"
                  className="enterprise-input mt-1 text-xs"
                />
              </div>
              <div>
                <label className="text-[11px] font-medium text-ink-muted">Individual Question Numbers</label>
                <input
                  type="text"
                  value={individualInput}
                  onChange={(e) => setIndividualInput(e.target.value)}
                  placeholder="e.g., 5, 12, 19, 30"
                  className="enterprise-input mt-1 text-xs"
                />
              </div>
            </div>

            {liveFilter.error ? (
              <p className="text-[11px] text-danger font-medium">{liveFilter.error}</p>
            ) : (
              <div className="flex flex-wrap items-center gap-2 pt-0.5">
                <span className="text-[11px] text-ink-muted">Will extract:</span>
                <span className="px-2 py-0.5 rounded bg-primary/10 text-primary font-semibold text-[11px]">
                  {liveFilter.summaryLabel}
                </span>
              </div>
            )}
            <p className="text-[11px] text-ink-muted">
              You can specify a range (15–20), individual numbers (5, 12, 19, 30), or combine both (range 15–20 + individual 10 &rarr; 7 unique questions). Leave blank to extract all questions.
            </p>
          </div>

          {aiHealth?.checked && !aiHealth?.up && (
            <div className="rounded-lg border border-amber-300 bg-amber-50/70 dark:bg-amber-950/30 p-2.5 text-xs text-amber-800 dark:text-amber-300">
              FastAPI AI service is unavailable. You can still click to check connectivity, or restart services with <code>start_all.ps1</code>.
            </div>
          )}

          {/* Step 4: Extract Questions */}
          <button type="submit" disabled={extracting || !docFile || Boolean(liveFilter.error)} className="btn-primary w-full">
            <FileSearch className="w-4 h-4" />
            {extracting ? (extractStage || 'Extracting Selected Questions...') : '4. Extract Questions'}
          </button>

          {extractStage && extracting && (
            <div className="rounded-lg border border-primary/30 bg-primary/5 p-2.5 text-xs text-primary font-medium flex items-center gap-2">
              <FileSearch className="w-4 h-4 animate-pulse shrink-0" />
              <span>{extractStage}</span>
            </div>
          )}
        </form>
      </div>

      {/* Step 5–8: Extracted Questions (ONLY the filtered/selected questions returned by backend) */}
      {job && (
        <div className="enterprise-card overflow-hidden">
          <div className="px-5 py-4 border-b border-border flex flex-wrap items-center justify-between gap-3">
            <div>
              <h3 className="font-semibold text-sm text-ink flex flex-wrap items-center gap-2">
                <span>5. Extracted Questions ({questions.length})</span>
                <span className="px-2 py-0.5 rounded bg-primary/10 text-primary text-[11px] font-medium">
                  Source: {job.originalFilename || job.title}
                </span>
                {filterMeta?.appliedFilter && filterMeta.appliedFilter !== 'ALL' && (
                  <span className="px-2 py-0.5 rounded bg-emerald-50 dark:bg-emerald-950/30 border border-emerald-300 text-emerald-700 dark:text-emerald-300 text-[11px] font-medium">
                    Filter: {filterMeta.appliedFilter}
                    {filterMeta.totalDetectedInSource ? ` (of ${filterMeta.totalDetectedInSource} detected)` : ''}
                  </span>
                )}
                {job.ocrUsed && <StatusBadge status="PENDING_REVIEW" label="OCR Used" />}
                {lowConfidenceCount > 0 && (
                  <StatusBadge status="HIGH" label={`${lowConfidenceCount} Needs Verification`} />
                )}
              </h3>
              <p className="text-xs text-ink-muted mt-0.5">
                Job #{job.id}
                {job.pageCount ? ` • ${job.pageCount} page(s)` : ''}
                {job.answerKeyDetected ? ' • Answer key detected' : ' • Mark correct answers before approval'}
                {(job.unassignedImageCount || 0) > 0 ? ` • ${job.unassignedImageCount} unassigned image(s)` : ''}
              </p>
            </div>
            <button type="button" onClick={handleClearView} className="btn-secondary text-xs py-1.5 px-3 min-h-[32px]">
              Clear View
            </button>
          </div>

          {/* Selection, Approval, Draft Assignment & Publish Bar */}
          <div className="px-5 py-3.5 bg-surface-alt/50 border-b border-border flex flex-wrap items-center justify-between gap-3 text-xs">
            <div className="flex flex-wrap items-center gap-2.5 text-ink">
              <span className="px-2 py-0.5 rounded bg-primary/10 text-primary border border-primary/20">
                Selected: <strong>{selectedIds.length}</strong> / {questions.length}
              </span>
              <span className="px-2 py-0.5 rounded bg-emerald-50 dark:bg-emerald-950/30 text-emerald-700 dark:text-emerald-300 border border-emerald-200">
                Approved: <strong>{selectedApprovedCount}</strong>
              </span>
              <span className="px-2 py-0.5 rounded bg-amber-50 dark:bg-amber-950/30 text-amber-700 dark:text-amber-300 border border-amber-200">
                Pending: <strong>{selectedPendingCount}</strong>
              </span>
              <button
                type="button"
                onClick={() => setSelectedIds(questions.map((q) => q.id))}
                className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]"
              >
                <CheckSquare className="w-3.5 h-3.5" /> Select All
              </button>
              <button
                type="button"
                onClick={() => setSelectedIds([])}
                className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]"
              >
                <Square className="w-3.5 h-3.5" /> Clear Selection
              </button>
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
                  {busyKey === 'approve-selected' ? 'Approving...' : `Approve All (${selectedPendingCount})`}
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
                disabled={!selectedExamId || selectedIds.length === 0 || selectedPendingCount > 0 || busyKey === 'assign-exam'}
                onClick={() => assignSelectedToExam(false)}
                title={selectedPendingCount > 0 ? 'Approve all selected questions first' : 'Add approved questions to draft'}
                className="btn-secondary text-xs py-1.5 px-3 min-h-[32px]"
              >
                7. Add Approved to Draft ({selectedApprovedCount})
              </button>
              <button
                type="button"
                disabled={!selectedExamId || selectedIds.length === 0 || selectedPendingCount > 0 || busyKey === 'publish-exam'}
                onClick={() => assignSelectedToExam(true)}
                title={selectedPendingCount > 0 ? 'Approve all selected questions first' : 'Publish examination'}
                className="btn-primary text-xs py-1.5 px-3 min-h-[32px]"
              >
                <Send className="w-3.5 h-3.5" />
                {busyKey === 'publish-exam' ? 'Publishing...' : `8. Publish (${selectedApprovedCount})`}
              </button>
            </div>
          </div>

          {/* Exam Order Summary Strip */}
          {selectedQuestions.length > 0 && (
            <div className="px-5 py-3 bg-primary/[0.04] border-b border-border space-y-2 text-xs">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <p className="font-semibold text-primary">
                  Selected for Examination ({selectedQuestions.length} question{selectedQuestions.length === 1 ? '' : 's'} &bull; Total {selectedQuestions.reduce((s, q) => s + (Number(q.marks) || 0), 0)} marks)
                </p>
                <span className="text-[11px] text-ink-muted">
                  Reorder or preview questions before adding to draft and publishing.
                </span>
              </div>
              <div className="flex flex-wrap gap-1.5">
                {selectedQuestions.map((sq, idx) => (
                  <span
                    key={sq.id}
                    className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-md bg-surface border border-border text-[11px]"
                  >
                    <strong className="text-primary">#{idx + 1}</strong>
                    <span className="font-mono">Q{sq.sourceQuestionNumber || sq.questionOrder}</span>
                    <span className={sq.approvalStatus === 'APPROVED' ? 'text-success font-semibold' : 'text-amber-600'}>
                      ({sq.approvalStatus === 'APPROVED' ? 'Approved' : 'Draft'})
                    </span>
                    <button
                      type="button"
                      onClick={() => setPreviewQ(sq)}
                      className="text-primary hover:underline inline-flex items-center gap-0.5"
                      title="Preview extracted question"
                    >
                      <Eye className="w-3 h-3" /> Preview
                    </button>
                    <button
                      type="button"
                      onClick={() => setEditingQ(JSON.parse(JSON.stringify(sq)))}
                      className="text-ink-muted hover:text-ink"
                      title="Edit question"
                    >
                      <Edit3 className="w-3 h-3" />
                    </button>
                    <button
                      type="button"
                      onClick={() => moveSelectedOrder(sq.id, -1)}
                      disabled={idx === 0}
                      className="disabled:opacity-30 hover:text-primary"
                      title="Move earlier"
                    >
                      <ArrowUp className="w-3 h-3" />
                    </button>
                    <button
                      type="button"
                      onClick={() => moveSelectedOrder(sq.id, 1)}
                      disabled={idx === selectedQuestions.length - 1}
                      className="disabled:opacity-30 hover:text-primary"
                      title="Move later"
                    >
                      <ArrowDown className="w-3 h-3" />
                    </button>
                    <button
                      type="button"
                      onClick={() => toggleSelectId(sq.id)}
                      className="hover:text-danger"
                      title="Remove from selection"
                    >
                      <X className="w-3 h-3" />
                    </button>
                  </span>
                ))}
              </div>
            </div>
          )}

          {/* Question Cards (Step 6: Edit / Add Image / Replace Image / Approve) */}
          <div className="divide-y divide-border">
            {questions.map((q) => {
              const selIdx = selectedIds.indexOf(q.id);
              const isSelected = selIdx !== -1;
              const isApproved = q.approvalStatus === 'APPROVED';
              const blockerReason = getApprovalBlockerReason(q);
              const valid = blockerReason === null;
              const isLow = q.extractionStatus === 'LOW_CONFIDENCE' || q.extractionStatus === 'NEEDS_REVIEW';
              const extraUrls = Array.isArray(q.additionalImageUrls) ? q.additionalImageUrls : [];
              const pagesLabel = formatPages(q.sourcePageNumbers);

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
                          Q#{q.sourceQuestionNumber || q.questionOrder}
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
                      {pagesLabel && (
                        <span className="px-1.5 py-0.5 rounded bg-surface-alt border border-border text-[11px]">
                          {pagesLabel}
                        </span>
                      )}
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
                        status={
                          hasCorruptedGlyphs(q.questionText) ||
                          (q.options || []).some((o) => o.needsReview || hasCorruptedGlyphs(o.optionText)) ||
                          isLow
                            ? 'MEDIUM'
                            : 'VERIFIED'
                        }
                        label={
                          hasCorruptedGlyphs(q.questionText) ||
                          (q.options || []).some((o) => o.needsReview || hasCorruptedGlyphs(o.optionText))
                            ? 'Needs Math Review'
                            : q.extractionConfidence != null
                            ? `${isLow ? 'Verify' : 'Verified'} ${Math.round(q.extractionConfidence * 100)}%`
                            : q.extractionStatus || 'EXTRACTED'
                        }
                      />
                    </div>

                    <div className="flex flex-wrap items-center gap-1.5">
                      <button
                        type="button"
                        onClick={() => setPreviewQ(q)}
                        className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]"
                      >
                        <Eye className="w-3.5 h-3.5" /> Preview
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
                          disabled={busyKey === `approve-${q.id}`}
                          onClick={() => approveSingle(q)}
                          title={valid ? 'Approve question' : blockerReason}
                          className={`text-xs py-1 px-2.5 min-h-[30px] ${valid ? 'btn-primary' : 'btn-secondary opacity-70'}`}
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

                  {!isApproved && blockerReason && (
                    <div className="flex items-start gap-2 rounded-lg border border-amber-200 bg-amber-50/40 dark:bg-amber-950/20 px-2.5 py-1.5 text-[11px] text-amber-700 dark:text-amber-300">
                      <AlertTriangle className="w-3 h-3 shrink-0 mt-0.5" />
                      <span>Needs before approval: {blockerReason}</span>
                    </div>
                  )}

                  <MathText
                    text={q.questionText}
                    className="text-sm font-medium text-ink leading-relaxed"
                  />

                  {(q.imageUrl || extraUrls.length > 0) && (
                    <div className="flex flex-wrap gap-3 items-start">
                      {q.imageUrl && (
                        <div className="space-y-1">
                          <QuestionImage
                            key={`${q.id}-${q.imageUrl}`}
                            src={q.imageUrl}
                            alt={`Diagram for Q#${q.sourceQuestionNumber}`}
                            caption=""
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
                            alt={`Additional diagram for Q#${q.sourceQuestionNumber}`}
                            caption=""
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
                      {q.options.map((o, oi) => {
                        const optFlagged = Boolean(o.needsReview) || hasCorruptedGlyphs(o.optionText);
                        const hasOptImg = Boolean(o.imageUrl) || (Array.isArray(o.contentBlocks) && o.contentBlocks.some((b) => b?.type === 'image' && b?.url));
                        const optBusy = busyKey === `opt-img-${q.id}-${oi}`;
                        return (
                          <div
                            key={o.id || `${o.optionLabel}-${oi}`}
                            className={`p-2.5 rounded border space-y-2 min-w-0 ${
                              o.isCorrect
                                ? 'border-emerald-400 bg-emerald-50/70 dark:bg-emerald-950/30 font-semibold'
                                : optFlagged
                                ? 'border-amber-400 bg-amber-50/50 dark:bg-amber-950/25'
                                : 'border-border'
                            }`}
                          >
                            <div className="flex items-start gap-1.5 min-w-0">
                              <span className="font-semibold shrink-0">{o.optionLabel}.</span>
                              <OptionContent option={o} maxImageHeightClass="max-h-24" className="flex-1" />
                              {optFlagged && (
                                <AlertTriangle
                                  className="w-3.5 h-3.5 text-amber-600 shrink-0 mt-0.5"
                                  title={o.reviewReason || 'Review this option in Edit mode'}
                                />
                              )}
                            </div>
                            <div className="flex flex-wrap items-center gap-1 pt-1 border-t border-border/60 font-normal">
                              <button
                                type="button"
                                onClick={() => setEditingQ(JSON.parse(JSON.stringify(q)))}
                                className="inline-flex items-center gap-1 px-1.5 py-0.5 rounded border border-border bg-surface text-[10px] text-ink hover:bg-surface-alt"
                              >
                                <Edit3 className="w-2.5 h-2.5" /> Add Text / Edit
                              </button>
                              <button
                                type="button"
                                disabled={optBusy}
                                onClick={() => {
                                  optImgTargetRef.current = { q, optIndex: oi, replace: false };
                                  optImgInputRef.current?.click();
                                }}
                                className="inline-flex items-center gap-1 px-1.5 py-0.5 rounded border border-border bg-surface text-[10px] text-ink hover:bg-surface-alt disabled:opacity-50"
                              >
                                <ImagePlus className="w-2.5 h-2.5" /> {optBusy ? 'Uploading...' : 'Add Image'}
                              </button>
                              {hasOptImg && (
                                <>
                                  <button
                                    type="button"
                                    disabled={optBusy}
                                    onClick={() => {
                                      optImgTargetRef.current = { q, optIndex: oi, replace: true };
                                      optImgInputRef.current?.click();
                                    }}
                                    className="inline-flex items-center gap-1 px-1.5 py-0.5 rounded border border-border bg-surface text-[10px] text-ink hover:bg-surface-alt disabled:opacity-50"
                                  >
                                    Replace Image
                                  </button>
                                  <button
                                    type="button"
                                    disabled={optBusy}
                                    onClick={() => removeOptionImageInline(q, oi)}
                                    className="inline-flex items-center gap-1 px-1.5 py-0.5 rounded border border-danger/30 bg-surface text-[10px] text-danger hover:bg-red-500/10 disabled:opacity-50"
                                  >
                                    <Trash2 className="w-2.5 h-2.5" /> Remove Image
                                  </button>
                                </>
                              )}
                            </div>
                          </div>
                        );
                      })}
                    </div>
                  )}
                </div>
              );
            })}
          </div>
        </div>
      )}

      {/* Preview Selected Question Modal */}
      {previewQ && (
        <div
          className="fixed inset-0 z-50 bg-black/60 backdrop-blur-sm flex items-center justify-center p-4"
          onClick={() => setPreviewQ(null)}
        >
          <div
            className="enterprise-card max-w-2xl w-full max-h-[90vh] overflow-y-auto p-6 space-y-4"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between border-b border-border pb-2.5">
              <div className="flex flex-wrap items-center gap-2 text-xs">
                <span className="px-2 py-0.5 rounded bg-slate-900 text-white dark:bg-slate-100 dark:text-slate-900 font-mono">
                  Q#{previewQ.sourceQuestionNumber || previewQ.questionOrder}
                </span>
                {formatPages(previewQ.sourcePageNumbers) && (
                  <span className="px-1.5 py-0.5 rounded bg-surface-alt border border-border">
                    {formatPages(previewQ.sourcePageNumbers)}
                  </span>
                )}
                <span className="font-semibold text-accent">{previewQ.marks} Mark(s)</span>
                <StatusBadge
                  status={previewQ.approvalStatus === 'APPROVED' ? 'APPROVED' : 'PENDING_REVIEW'}
                  label={previewQ.approvalStatus === 'APPROVED' ? 'APPROVED' : 'DRAFT'}
                />
              </div>
              <button type="button" onClick={() => setPreviewQ(null)}><X className="w-5 h-5" /></button>
            </div>
            <MathText
              text={previewQ.questionText}
              className="text-sm font-medium text-ink leading-relaxed"
            />
            {(previewQ.imageUrl || (Array.isArray(previewQ.additionalImageUrls) && previewQ.additionalImageUrls.length > 0)) && (
              <div className="flex flex-wrap gap-3 items-start">
                {previewQ.imageUrl && (
                  <QuestionImage
                    src={previewQ.imageUrl}
                    alt={`Diagram for Q#${previewQ.sourceQuestionNumber}`}
                    caption=""
                    maxHeightClass="max-h-72"
                  />
                )}
                {(previewQ.additionalImageUrls || []).map((u, idx) => (
                  <QuestionImage
                    key={idx}
                    src={u}
                    alt={`Additional diagram for Q#${previewQ.sourceQuestionNumber}`}
                    caption=""
                    maxHeightClass="max-h-72"
                  />
                ))}
              </div>
            )}
            {previewQ.options?.length > 0 && (
              <div className="space-y-1.5 text-xs">
                {previewQ.options.map((o, oi) => (
                  <div
                    key={oi}
                    className={`p-2.5 rounded-lg border flex items-start gap-2 min-w-0 ${o.isCorrect ? 'border-emerald-400 bg-emerald-50/70 dark:bg-emerald-950/30 font-semibold' : 'border-border'}`}
                  >
                    <span className="font-semibold shrink-0">{o.optionLabel}.</span>
                    <OptionContent option={o} maxImageHeightClass="max-h-32" className="flex-1" />
                  </div>
                ))}
              </div>
            )}
            <div className="flex justify-end gap-2 pt-2">
              <button
                type="button"
                onClick={() => {
                  const toEdit = JSON.parse(JSON.stringify(previewQ));
                  setPreviewQ(null);
                  setEditingQ(toEdit);
                }}
                className="btn-secondary text-xs"
              >
                <Edit3 className="w-3.5 h-3.5" /> Edit
              </button>
              <button type="button" onClick={() => setPreviewQ(null)} className="btn-primary text-xs">
                Close Preview
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Edit Extracted Question Modal */}
      {editingQ && (
        <div className="fixed inset-0 z-50 bg-black/50 flex items-center justify-center p-4">
          <div className="enterprise-card max-w-2xl w-full max-h-[90vh] overflow-y-auto p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-2">
              <h3 className="font-semibold text-base text-ink">
                Edit Extracted Question (Q#{editingQ.sourceQuestionNumber || editingQ.questionOrder})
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
                  className="enterprise-input mt-1 font-mono text-xs"
                />
                {editingQ.questionText && /\$|\\\[|\\\(/.test(editingQ.questionText) && (
                  <div className="mt-2 p-2.5 rounded-lg border border-border bg-surface-alt/50">
                    <p className="text-[10px] font-semibold uppercase tracking-wide text-ink-muted mb-1">
                      Live Math Preview
                    </p>
                    <MathText text={editingQ.questionText} className="text-sm text-ink leading-relaxed" />
                  </div>
                )}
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

              {(editingQ.questionType === 'MCQ' ||
                editingQ.questionType === 'MULTIPLE_CHOICE' ||
                editingQ.questionType === 'CHECKBOXES' ||
                editingQ.questionType === 'DROPDOWN' ||
                editingQ.options?.length > 0) && (
                <div className="space-y-2.5">
                  <div className="flex items-center justify-between gap-2">
                    <label className="text-xs font-medium text-ink-muted">
                      Options — Ordered Text &amp; Image Content (mark correct answer(s))
                    </label>
                    <button
                      type="button"
                      onClick={() => {
                        const existing = Array.isArray(editingQ.options) ? editingQ.options : [];
                        const nextLabel = String.fromCharCode(65 + existing.length);
                        setEditingQ({
                          ...editingQ,
                          options: [
                            ...existing,
                            {
                              optionLabel: nextLabel,
                              optionText: '',
                              contentBlocks: [{ type: 'text', text: '' }],
                              isCorrect: false,
                              sortOrder: existing.length
                            }
                          ]
                        });
                      }}
                      className="btn-secondary text-[11px] py-1 px-2.5 min-h-[28px]"
                    >
                      + Add Option
                    </button>
                  </div>
                  {(editingQ.options || []).map((opt, idx) => (
                    <OptionBlocksEditor
                      key={opt.id || `${opt.optionLabel}-${idx}`}
                      questionId={editingQ.id}
                      option={opt}
                      optionIndex={idx}
                      isCheckbox={editingQ.questionType === 'CHECKBOXES'}
                      canRemove={(editingQ.options || []).length > 2}
                      onRemove={() => {
                        const next = (editingQ.options || [])
                          .filter((_, i) => i !== idx)
                          .map((o, i) => ({
                            ...o,
                            optionLabel: String.fromCharCode(65 + i),
                            sortOrder: i
                          }));
                        setEditingQ({ ...editingQ, options: next });
                      }}
                      onChange={(updatedOpt) => {
                        const isMulti = editingQ.questionType === 'CHECKBOXES';
                        const next = (editingQ.options || []).map((o, i) => {
                          if (i === idx) return updatedOpt;
                          if (!isMulti && updatedOpt.isCorrect && !opt.isCorrect) {
                            return { ...o, isCorrect: false };
                          }
                          return o;
                        });
                        setEditingQ({ ...editingQ, options: next });
                      }}
                    />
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
