import React, { useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  Activity,
  CheckCheck,
  CheckCircle2,
  ChevronDown,
  ChevronUp,
  Code2,
  Edit3,
  Eye,
  FileUp,
  ImagePlus,
  Link as LinkIcon,
  RefreshCw,
  Send,
  Sparkles,
  Trash2,
  X
} from 'lucide-react';
import { api } from '../../api/client';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import QuestionImage from '../../components/QuestionImage';
import MathText from '../../components/MathText';
import OptionContent, { hasCorruptedGlyphs, optionHasContent, validateOptionImageFile } from '../../components/OptionContent';
import OptionBlocksEditor, { firstOptionImageUrl, normalizeOptionBlocks, summarizeOptionText } from '../../components/OptionBlocksEditor';
import { validateQuestionImageFile } from '../../components/admin/ExamQuestionsEditor';
import PdfExtractionPanel from '../../components/admin/PdfExtractionPanel';

function isQuestionValidForApproval(q) {
  if (!q || !q.questionText || !q.questionText.trim()) return false;
  const marks = Number(q.marks);
  if (!Number.isFinite(marks) || marks < 1 || marks > 100) return false;
  const type = q.questionType || 'MCQ';
  if (['SHORT_ANSWER', 'PARAGRAPH', 'THEORY'].includes(type)) return true;
  if (type === 'TRUE_FALSE') {
    if (q.correctBooleanAnswer === true || q.correctBooleanAnswer === false) return true;
    return Array.isArray(q.options) && q.options.some((o) => Boolean(o.isCorrect));
  }
  const opts = Array.isArray(q.options) ? q.options.filter(optionHasContent) : [];
  if (opts.length < 2 || !opts.some((o) => Boolean(o.isCorrect))) return false;
  if (hasCorruptedGlyphs(q.questionText)) return false;
  if (q.options?.some((o) => o.needsReview || hasCorruptedGlyphs(o.optionText))) return false;
  return true;
}

const ACTIVE_JOB_STORAGE_KEY = 'ai_generator_active_job_id';

export default function AiQuestionGeneratorPage() {
  const navigate = useNavigate();
  const [workflowMode, setWorkflowMode] = useState('EXTRACT'); // EXTRACT (Mode A primary) | GENERATE (Mode B existing)
  const [activeJob, setActiveJob] = useState(null);
  const [sessionQuestions, setSessionQuestions] = useState([]);
  const [allApprovedQuestions, setAllApprovedQuestions] = useState([]);
  const [publishScope, setPublishScope] = useState('SESSION'); // SESSION | ALL
  const [showApprovedList, setShowApprovedList] = useState(false);

  const [draftExams, setDraftExams] = useState([]);
  const [selectedExamId, setSelectedExamId] = useState('');
  const [aiHealth, setAiHealth] = useState({ checked: false, up: false, url: '', error: '' });
  const [checkingHealth, setCheckingHealth] = useState(false);

  const [error, setError] = useState('');
  const [message, setMessage] = useState('');

  const [mode, setMode] = useState('FILE');
  const [title, setTitle] = useState('');
  const [subject, setSubject] = useState('');
  const [topics, setTopics] = useState('');
  const [quantity, setQuantity] = useState(6);
  const [marksPerQuestion, setMarksPerQuestion] = useState(2);
  const [selectedTypes, setSelectedTypes] = useState(['MCQ', 'CHECKBOXES', 'TRUE_FALSE', 'SHORT_ANSWER']);
  const [difficulty, setDifficulty] = useState('MEDIUM');
  const [files, setFiles] = useState([]);
  const [driveUrl, setDriveUrl] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [uploadProgress, setUploadProgress] = useState(0);
  const [docStatuses, setDocStatuses] = useState([]);
  const [coveragePlan, setCoveragePlan] = useState(null);
  const [coverageLoading, setCoverageLoading] = useState(false);
  const [coverageError, setCoverageError] = useState('');

  const [busyId, setBusyId] = useState(null); // tracks regenerating / image action per question
  const [approvingAll, setApprovingAll] = useState(false);
  const [publishingExam, setPublishingExam] = useState(false);
  const [editingDraft, setEditingDraft] = useState(null);
  const [previewQuestion, setPreviewQuestion] = useState(null);

  const fileInputRef = useRef(null);
  const cardFileInputRef = useRef(null);
  const cardTargetIdRef = useRef(null);
  const modalFileInputRef = useRef(null);
  const optImgInputRef = useRef(null);
  const optImgTargetRef = useRef(null);

  const checkAiHealth = async () => {
    setCheckingHealth(true);
    try {
      const res = await api.get('/study-materials/ai-health');
      const data = res.data?.data || {};
      const statusUpper = String(data.status || '').toUpperCase();
      const isUp = Boolean(data.up) || statusUpper === 'UP';
      setAiHealth({
        checked: true,
        up: isUp,
        url: data.url || '',
        questionGeneratorReady: Boolean(data.questionGeneratorReady),
        ocrAvailable: Boolean(data.ocrAvailable),
        error: isUp ? '' : data.error || 'AI service reported unavailable'
      });
    } catch (err) {
      const status = err?.response?.status;
      const hint =
        status === 404
          ? 'Backend endpoint /api/study-materials/ai-health returned 404. Restart the Spring Boot backend with the latest build.'
          : err.message;
      setAiHealth({ checked: true, up: false, url: '', questionGeneratorReady: false, ocrAvailable: false, error: hint });
    } finally {
      setCheckingHealth(false);
    }
  };

  const loadData = async (overrideJobId, options = {}) => {
    const { skipJobRefetch = false } = options;
    try {
      const targetJobId =
        overrideJobId !== undefined
          ? overrideJobId
          : activeJob?.id || sessionStorage.getItem(ACTIVE_JOB_STORAGE_KEY);

      const [approvedRes, examRes] = await Promise.all([
        api.get('/questions', { params: { sourceType: 'AI_GENERATED', approvalStatus: 'APPROVED' } }),
        api.get('/examinations')
      ]);
      const approvedList = (approvedRes.data?.data || []).filter((q) => q.approvalStatus === 'APPROVED');
      setAllApprovedQuestions(approvedList);

      const drafts = (examRes.data?.data || []).filter((e) => e.status === 'DRAFT');
      setDraftExams(drafts);
      if (selectedExamId && !drafts.some((d) => String(d.id) === String(selectedExamId))) {
        setSelectedExamId('');
      }

      if (targetJobId && !skipJobRefetch) {
        try {
          const jobRes = await api.get(`/study-materials/${targetJobId}`);
          const job = jobRes.data?.data;
          if (job) {
            setActiveJob({
              id: job.id,
              title: job.title,
              originalFilename: job.originalFilename,
              subject: job.subject,
              externalJobReference: job.externalJobReference,
              createdAt: job.createdAt,
              documents: Array.isArray(job.documents) ? job.documents : []
            });
            setDocStatuses(Array.isArray(job.documents) ? job.documents : []);
            setSessionQuestions((job.draftQuestions || []).filter((q) => q.approvalStatus !== 'REJECTED'));
            sessionStorage.setItem(ACTIVE_JOB_STORAGE_KEY, String(job.id));
          }
        } catch (jobErr) {
          const status = jobErr?.response?.status;
          const msg = String(jobErr?.message || '');
          // Only clear the saved session ID if that specific study material job truly no longer exists.
          if (status === 404 && /study material job not found/i.test(msg)) {
            sessionStorage.removeItem(ACTIVE_JOB_STORAGE_KEY);
            setActiveJob(null);
            setSessionQuestions([]);
          } else {
            setError(
              `Unable to retrieve questions for generation job #${targetJobId}: ${msg}` +
                (status === 404 ? ' (Restart the Spring Boot backend with the latest build.)' : '')
            );
          }
        }
      }
    } catch (err) {
      setError(err.message);
    }
  };

  useEffect(() => {
    checkAiHealth();
    loadData();
  }, []);

  const ALLOWED_STUDY_EXTS = ['.pdf', '.pptx', '.docx', '.txt', '.xlsx'];
  const MAX_STUDY_FILE_BYTES = 25 * 1024 * 1024;

  const formatBytes = (bytes) => {
    if (!Number.isFinite(bytes) || bytes <= 0) return '0 KB';
    if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
    return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
  };

  const handleFileChange = (e) => {
    const picked = Array.from(e.target.files || []);
    if (picked.length === 0) return;

    const validNew = [];
    const rejectedMsgs = [];
    for (const f of picked) {
      const lower = (f.name || '').toLowerCase();
      if (!ALLOWED_STUDY_EXTS.some((ext) => lower.endsWith(ext))) {
        rejectedMsgs.push(`"${f.name}" (unsupported format — use PDF, PPTX, DOCX, TXT, or XLSX)`);
      } else if (f.size === 0) {
        rejectedMsgs.push(`"${f.name}" (empty file)`);
      } else if (f.size > MAX_STUDY_FILE_BYTES) {
        rejectedMsgs.push(`"${f.name}" (exceeds 25 MB limit)`);
      } else {
        validNew.push(f);
      }
    }

    if (validNew.length > 0) {
      setFiles((prev) => {
        const seen = new Set(prev.map((p) => `${p.name}::${p.size}::${p.lastModified}`));
        const merged = [...prev];
        for (const f of validNew) {
          const key = `${f.name}::${f.size}::${f.lastModified}`;
          if (!seen.has(key)) {
            seen.add(key);
            merged.push(f);
          }
        }
        return merged;
      });
    }

    if (rejectedMsgs.length > 0) {
      setError(`Skipped invalid file(s): ${rejectedMsgs.join('; ')}`);
    } else {
      setError('');
    }
    e.target.value = '';
  };

  const removeSelectedFile = (index) => {
    setFiles((prev) => prev.filter((_, idx) => idx !== index));
    setCoveragePlan(null);
    setCoverageError('');
  };

  const clearAllSelectedFiles = () => {
    setFiles([]);
    setCoveragePlan(null);
    setCoverageError('');
    if (fileInputRef.current) fileInputRef.current.value = '';
  };

  const coverageAbortRef = useRef(null);

  const fetchCoveragePlan = async (targetFiles = files, targetQty = quantity, targetDiff = difficulty) => {
    if (!targetFiles || targetFiles.length === 0) {
      if (coverageAbortRef.current) coverageAbortRef.current.abort();
      setCoveragePlan(null);
      setCoverageError('');
      return;
    }
    if (coverageAbortRef.current) {
      coverageAbortRef.current.abort();
    }
    const controller = new AbortController();
    coverageAbortRef.current = controller;
    setCoverageLoading(true);
    setCoverageError('');
    try {
      const fd = new FormData();
      targetFiles.forEach((f) => fd.append('files', f));
      fd.append('quantity', String(Math.max(1, Math.min(Number(targetQty) || 6, 50))));
      fd.append('difficulty', targetDiff || 'MIXED');
      const res = await api.post('/study-materials/coverage-plan', fd, {
        timeout: 120000,
        signal: controller.signal
      });
      setCoveragePlan(res.data?.data || null);
    } catch (err) {
      if (err?.name === 'CanceledError' || err?.message === 'canceled' || controller.signal.aborted) {
        return;
      }
      setCoveragePlan(null);
      setCoverageError(err.message || 'Unable to compute document coverage plan.');
    } finally {
      if (coverageAbortRef.current === controller) {
        coverageAbortRef.current = null;
        setCoverageLoading(false);
      }
    }
  };

  useEffect(() => {
    if (workflowMode !== 'GENERATE' || mode !== 'FILE' || files.length === 0) {
      if (files.length === 0) {
        setCoveragePlan(null);
        setCoverageError('');
      }
      return undefined;
    }
    const timer = setTimeout(() => {
      fetchCoveragePlan(files, quantity, difficulty);
    }, 350);
    return () => clearTimeout(timer);
  }, [workflowMode, mode, files, quantity, difficulty]);

  const handleClearSession = () => {
    sessionStorage.removeItem(ACTIVE_JOB_STORAGE_KEY);
    setActiveJob(null);
    setDocStatuses([]);
    setSessionQuestions([]);
    setShowApprovedList(false);
    setMessage('');
    setError('');
  };

  const handleSubmitSource = async (e) => {
    e.preventDefault();
    setError('');
    setMessage('');

    const trimmedSubject = subject.trim();
    const qtyNum = Number(quantity);
    const marksNum = Number(marksPerQuestion);

    if (mode === 'FILE' && (!files || files.length === 0)) {
      setError('Please select at least one PDF, DOCX, TXT, or XLSX file before generating questions.');
      return;
    }
    if (mode === 'DRIVE' && (!driveUrl.trim() || !driveUrl.trim().startsWith('http'))) {
      setError('Please enter a valid Google Drive share URL starting with http/https.');
      return;
    }
    if (!Number.isFinite(qtyNum) || qtyNum < 1 || qtyNum > 50) {
      setError('Quantity must be between 1 and 50.');
      return;
    }
    if (!Number.isFinite(marksNum) || marksNum < 1 || marksNum > 20) {
      setError('Marks per question must be between 1 and 20.');
      return;
    }

    const effectiveSubject =
      trimmedSubject ||
      (mode === 'FILE' && files.length > 1
        ? 'Multi-Document Assessment'
        : mode === 'FILE' && files[0]?.name
        ? files[0].name.replace(/\.(pdf|pptx|docx|txt|xlsx)$/i, '').replace(/[_-]+/g, ' ').trim()
        : 'General Assessment');

    setSubmitting(true);
    setUploadProgress(5);
    // Immediately clear previous session's questions so stale content can never appear alongside a new upload.
    sessionStorage.removeItem(ACTIVE_JOB_STORAGE_KEY);
    setActiveJob(null);
    setDocStatuses([]);
    setSessionQuestions([]);
    setShowApprovedList(false);
    setPublishScope('SESSION');

    try {
      let newJobId = null;
      if (mode === 'FILE') {
        const fd = new FormData();
        fd.append('title', title.trim() || files.map((f) => f.name).join(', '));
        fd.append('subject', effectiveSubject);
        files.forEach((f) => fd.append('files', f));
        fd.append('quantity', String(qtyNum));
        fd.append('difficulty', difficulty);
        fd.append('marksPerQuestion', String(marksNum));
        if (selectedTypes.length > 0) fd.append('questionTypes', selectedTypes.join(','));
        if (topics.trim()) fd.append('topics', topics.trim());

        const res = await api.post('/study-materials/upload', fd, {
          timeout: 150000,
          onUploadProgress: (evt) => {
            if (evt.total) {
              setUploadProgress(Math.min(90, Math.round((evt.loaded / evt.total) * 90)));
            }
          }
        });
        setUploadProgress(100);
        const createdJob = res.data?.data;
        newJobId = createdJob?.id || null;
        const generated = (createdJob?.draftQuestions || []).filter((q) => q.approvalStatus !== 'REJECTED');
        const imgCount = generated.filter((q) => Boolean(q.imageUrl)).length;
        const extractedDocs = Array.isArray(createdJob?.documents) ? createdJob.documents : [];
        setDocStatuses(extractedDocs);

        if (newJobId) {
          sessionStorage.setItem(ACTIVE_JOB_STORAGE_KEY, String(newJobId));
          setActiveJob({
            id: createdJob.id,
            title: createdJob.title,
            originalFilename: createdJob.originalFilename,
            subject: createdJob.subject,
            externalJobReference: createdJob.externalJobReference,
            createdAt: createdJob.createdAt,
            documents: extractedDocs
          });
          setSessionQuestions(generated);
        }

        const uploadedNames = files.map((f) => f.name).join(', ');
        setFiles([]);
        setCoveragePlan(null);
        setCoverageError('');
        if (fileInputRef.current) fileInputRef.current.value = '';
        const warningsList = Array.isArray(createdJob?.warnings) ? createdJob.warnings.filter(Boolean) : [];
        const failedCount = extractedDocs.filter((d) => d.status === 'FAILED').length;
        setMessage(
          `Generated ${generated.length} draft question(s) from "${createdJob?.originalFilename || uploadedNames}"` +
            (imgCount > 0 ? ` with ${imgCount} technical diagram(s)` : '') +
            (failedCount > 0 ? ` (${failedCount} document(s) failed extraction)` : '') +
            '. Review, edit, and approve them below.' +
            (warningsList.length > 0 ? ` Note: ${warningsList.join(' ')}` : '')
        );
      } else {
        const res = await api.post('/study-materials/google-drive', {
          title: title.trim() || 'Google Drive Study Resource',
          subject: effectiveSubject,
          googleDriveUrl: driveUrl.trim(),
          requestedQuantity: qtyNum,
          targetDifficulty: difficulty
        });
        const createdJob = res.data?.data;
        newJobId = createdJob?.id || null;
        if (newJobId) {
          sessionStorage.setItem(ACTIVE_JOB_STORAGE_KEY, String(newJobId));
          setActiveJob({
            id: createdJob.id,
            title: createdJob.title,
            originalFilename: createdJob.originalFilename,
            subject: createdJob.subject,
            externalJobReference: createdJob.externalJobReference,
            createdAt: createdJob.createdAt
          });
          setSessionQuestions(createdJob.draftQuestions || []);
        }
        setDriveUrl('');
        setMessage('Google Drive resource submitted for AI Question Generation.');
      }
      setTitle('');
      await loadData(newJobId, { skipJobRefetch: true });
      await checkAiHealth();
    } catch (err) {
      setError(err.message);
      await checkAiHealth();
    } finally {
      setSubmitting(false);
      setUploadProgress(0);
    }
  };

  const approveDraft = async (id) => {
    setError('');
    setMessage('');
    setBusyId(`approve-${id}`);
    try {
      await api.patch(`/questions/${id}/approval?status=APPROVED`);
      setMessage('Question approved and moved to Approved Questions Ready to Publish.');
      await loadData();
    } catch (err) {
      setError(err.message);
    } finally {
      setBusyId(null);
    }
  };

  const approveAllDrafts = async () => {
    const draftIds = sessionQuestions.filter((q) => q.approvalStatus === 'DRAFT').map((q) => q.id);
    if (draftIds.length === 0) return;
    setError('');
    setMessage('');
    setApprovingAll(true);
    try {
      const res = await api.post('/questions/approve-all', { questionIds: draftIds });
      const data = res.data?.data || {};
      const approvedCount = data.approvedCount ?? 0;
      const invalidCount = data.invalidCount ?? 0;
      const skippedCount = data.skippedAlreadyApprovedCount ?? 0;
      let msg = `Approved ${approvedCount} question(s).`;
      if (skippedCount > 0) msg += ` ${skippedCount} already approved.`;
      if (invalidCount > 0) {
        setError(`${invalidCount} invalid/incomplete question(s) were skipped. Edit them before approval.`);
      }
      setMessage(msg);
      await loadData();
    } catch (err) {
      setError(err.message);
    } finally {
      setApprovingAll(false);
    }
  };

  const deleteDraft = async (id) => {
    if (!window.confirm('Delete this question?')) return;
    setError('');
    try {
      await api.delete(`/questions/${id}`);
      await loadData();
    } catch (err) {
      setError(err.message);
    }
  };

  const regenerateDraft = async (id) => {
    setError('');
    setMessage('');
    setBusyId(`regen-${id}`);
    try {
      await api.post(`/questions/${id}/regenerate`);
      setMessage('Regenerated a distinct replacement for the selected question.');
      await loadData();
    } catch (err) {
      setError(err.message);
    } finally {
      setBusyId(null);
    }
  };

  const regenerateImage = async (id) => {
    setError('');
    setMessage('');
    setBusyId(`img-${id}`);
    try {
      const res = await api.post(`/questions/${id}/regenerate-image`);
      const updated = res.data?.data;
      setMessage('Diagram image regenerated and attached to the question.');
      await loadData();
      if (editingDraft?.id === id && updated) {
        setEditingDraft(updated);
      }
    } catch (err) {
      setError(err.message);
    } finally {
      setBusyId(null);
    }
  };

  const uploadImageForQuestion = async (id, file) => {
    const err = validateQuestionImageFile(file);
    if (err) {
      setError(err);
      return;
    }
    setError('');
    setMessage('');
    setBusyId(`img-${id}`);
    try {
      const fd = new FormData();
      fd.append('file', file);
      const res = await api.post(`/questions/${id}/image`, fd);
      const updated = res.data?.data;
      setMessage('Image uploaded and attached to the question.');
      await loadData();
      if (editingDraft?.id === id && updated) {
        setEditingDraft(updated);
      }
    } catch (uploadErr) {
      setError(uploadErr.message);
    } finally {
      setBusyId(null);
    }
  };

  const removeImageForQuestion = async (id) => {
    setError('');
    setMessage('');
    setBusyId(`img-${id}`);
    try {
      const res = await api.delete(`/questions/${id}/image`);
      const updated = res.data?.data;
      setMessage('Image removed from question.');
      await loadData();
      if (editingDraft?.id === id && updated) {
        setEditingDraft(updated);
      }
    } catch (remErr) {
      setError(remErr.message);
    } finally {
      setBusyId(null);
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
    setBusyId(`opt-img-${q.id}-${optIndex}`);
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
      await loadData();
      setMessage(`Option ${targetOpt.optionLabel} image ${replace ? 'replaced' : 'added'}.`);
    } catch (upErr) {
      setError(upErr.message || 'Failed to upload option image.');
    } finally {
      setBusyId(null);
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
    setBusyId(`opt-img-${q.id}-${optIndex}`);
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
      await loadData();
      setMessage(`Removed image from Option ${targetOpt.optionLabel}. Existing text preserved.`);
    } catch (remErr) {
      setError(remErr.message || 'Failed to remove option image.');
    } finally {
      setBusyId(null);
    }
  };

  const pendingDrafts = sessionQuestions.filter((q) => q.approvalStatus === 'DRAFT');
  const sessionApproved = sessionQuestions.filter((q) => q.approvalStatus === 'APPROVED');
  // Never silently fall back to historical approved questions when the current upload has none.
  const publishableApproved = publishScope === 'SESSION' ? sessionApproved : allApprovedQuestions;

  const handlePublishLinkedExam = async () => {
    if (!selectedExamId) {
      setError('Select a Draft Examination to publish.');
      return;
    }
    if (pendingDrafts.length > 0) {
      setError('Approve all pending questions before publishing the examination.');
      return;
    }
    if (publishableApproved.length === 0) {
      setError('At least one approved question is required before publishing.');
      return;
    }
    const targetExam = draftExams.find((e) => String(e.id) === String(selectedExamId));
    if (!targetExam) {
      setError('Selected examination is no longer a draft.');
      return;
    }

    setError('');
    setMessage('');
    setPublishingExam(true);
    try {
      const totalMarks = publishableApproved.reduce((acc, q) => acc + (Number(q.marks) || 0), 0);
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
        subject: targetExam.subject || activeJob?.subject || subject || 'General Assessment',
        tabSwitchPolicy: targetExam.tabSwitchPolicy || 'WARN',
        maxTabSwitches: targetExam.maxTabSwitches ?? 3,
        blockOnScreenShareStop: targetExam.blockOnScreenShareStop ?? true,
        releaseResultsAutomatically: Boolean(targetExam.releaseResultsAutomatically),
        eligibilityFilterJson: targetExam.eligibilityFilterJson || '{}',
        questionIds: publishableApproved.map((q) => q.id)
      };
      await api.put(`/examinations/${targetExam.id}`, payload);
      const pubRes = await api.post(`/examinations/${targetExam.id}/publish`);
      const nextStatus = pubRes.data?.data?.status;
      setMessage(
        `Examination ${targetExam.examCode} published with ${publishableApproved.length} approved question(s) (${nextStatus === 'ACTIVE' ? 'Ongoing' : 'Scheduled'}). Automatic scheduling is active.`
      );
      setSelectedExamId('');
      await loadData();
    } catch (err) {
      setError(err.message);
    } finally {
      setPublishingExam(false);
    }
  };

  const toggleType = (type) => {
    setSelectedTypes((prev) =>
      prev.includes(type) ? prev.filter((t) => t !== type) : [...prev, type]
    );
  };

  const saveEditedDraft = async (e) => {
    e.preventDefault();
    setError('');
    try {
      await api.put(`/questions/${editingDraft.id}`, editingDraft);
      setEditingDraft(null);
      setMessage('Question changes saved.');
      await loadData();
    } catch (err) {
      setError(err.message);
    }
  };

  const draftCount = pendingDrafts.length;
  const approvedCount = publishableApproved.length;
  const canPublish = Boolean(selectedExamId) && draftCount === 0 && approvedCount > 0;

  return (
    <div className="space-y-6">
      <input
        ref={cardFileInputRef}
        type="file"
        accept="image/png,image/jpeg,image/webp,.png,.jpg,.jpeg,.webp"
        className="hidden"
        onChange={(e) => {
          const f = e.target.files?.[0];
          const targetId = cardTargetIdRef.current;
          e.target.value = '';
          if (f && targetId) uploadImageForQuestion(targetId, f);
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

      <PageHeader
        eyebrow="AI Integration Pipeline"
        title="Assessment Question Generator"
        description="Generate questions and technical diagrams from study materials, review & edit images, approve all questions, and publish scheduled examinations."
      />

      {/* Live AI Microservice Health Bar */}
      <div className="enterprise-card p-4 flex flex-wrap items-center justify-between gap-4 text-xs">
        <div className="flex items-start gap-3">
          <Activity className={`w-5 h-5 shrink-0 mt-0.5 ${aiHealth.up ? 'text-success' : 'text-danger'}`} />
          <div>
            <p className="font-semibold text-sm text-ink flex items-center gap-2">
              FastAPI AI Microservice
              <StatusBadge
                status={aiHealth.up ? 'VERIFIED' : 'REJECTED'}
                label={aiHealth.checked ? (aiHealth.up ? 'Available' : 'Unavailable') : 'Checking...'}
              />
            </p>
            <p className="text-ink-muted mt-0.5">
              Endpoint: <code>{aiHealth.url || 'AI_ENGINE_BASE_URL'}</code>
              {aiHealth.up && aiHealth.checked && (
                <span className="ml-2 text-success font-medium">
                  {aiHealth.questionGeneratorReady ? '• Generator Ready' : ''}
                  {aiHealth.ocrAvailable ? ' • OCR Ready' : ''}
                </span>
              )}
              {!aiHealth.up && aiHealth.checked && (
                <span className="block text-danger mt-0.5">
                  {aiHealth.error || (
                    <>Start the Python AI service (<code>start_all.ps1</code> or <code>uvicorn AI.api:app --port 8000</code>) to enable generation &amp; regeneration.</>
                  )}
                </span>
              )}
            </p>
          </div>
        </div>
        <div className="flex items-center gap-3">
          <button type="button" onClick={checkAiHealth} disabled={checkingHealth} className="btn-secondary text-xs py-1.5 px-3 min-h-[32px]">
            <RefreshCw className={`w-3.5 h-3.5 ${checkingHealth ? 'animate-spin' : ''}`} />
            Check Status
          </button>
        </div>
      </div>

      {/* Primary Workflow Mode Switcher: Mode A (Extract Exact PDF) vs Mode B (Generate New Questions) */}
      <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
        <button
          type="button"
          onClick={() => setWorkflowMode('EXTRACT')}
          className={`p-4 rounded-xl border-2 text-left transition ${
            workflowMode === 'EXTRACT'
              ? 'border-primary bg-primary/5 shadow-md'
              : 'border-border bg-surface hover:border-primary/40'
          }`}
        >
          <div className="flex items-center justify-between gap-2">
            <span className="text-sm font-bold text-ink">Mode A: Extract Questions from File (PDF / Word / Excel)</span>
            <span className="px-2 py-0.5 rounded bg-primary/15 text-primary text-[10px] font-bold uppercase">Primary</span>
          </div>
          <p className="text-xs text-ink-muted mt-1">
            Upload a PDF, Word, or Excel question paper, select exact ranges or individual numbers before extraction, then review, edit, add images, approve, and publish.
          </p>
        </button>
        <button
          type="button"
          onClick={() => setWorkflowMode('GENERATE')}
          className={`p-4 rounded-xl border-2 text-left transition ${
            workflowMode === 'GENERATE'
              ? 'border-accent bg-accent/5 shadow-md'
              : 'border-border bg-surface hover:border-accent/40'
          }`}
        >
          <div className="flex items-center justify-between gap-2">
            <span className="text-sm font-bold text-ink">Mode B: Generate New Questions from Study Material</span>
            <span className="px-2 py-0.5 rounded bg-surface-alt border border-border text-ink-muted text-[10px] font-bold uppercase">AI Generator</span>
          </div>
          <p className="text-xs text-ink-muted mt-1">
            Upload notes or textbooks (PDF, DOCX, TXT) to generate new placement questions and diagrams automatically.
          </p>
        </button>
      </div>

      {workflowMode === 'EXTRACT' ? (
        <PdfExtractionPanel aiHealth={aiHealth} onHealthRefresh={checkAiHealth} />
      ) : (
        <>
      {error && <div className="enterprise-card p-3 text-xs text-danger border-danger">{error}</div>}
      {message && <div className="enterprise-card p-3 text-xs text-success border-emerald-300">{message}</div>}

      <div className="max-w-3xl">
        <form onSubmit={handleSubmitSource} className="enterprise-card p-5 space-y-4 text-sm">
          <div className="flex items-center justify-between border-b border-border pb-3">
            <h3 className="font-semibold text-sm text-ink flex items-center gap-2">
              <Sparkles className="w-4 h-4 text-ink-muted" />
              Submit Source Material
            </h3>
            <div className="inline-flex rounded border border-border overflow-hidden text-xs">
              <button
                type="button"
                onClick={() => setMode('FILE')}
                className={`px-3 py-1 font-medium ${mode === 'FILE' ? 'bg-primary text-white' : 'bg-surface-alt text-ink'}`}
              >
                PDF / DOCX / TXT
              </button>
              <button
                type="button"
                onClick={() => setMode('DRIVE')}
                className={`px-3 py-1 font-medium ${mode === 'DRIVE' ? 'bg-primary text-white' : 'bg-surface-alt text-ink'}`}
              >
                Google Drive
              </button>
            </div>
          </div>

          <div>
            <label className="text-xs font-medium text-ink-muted">Resource Title</label>
            <input
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder="e.g., Electrical Circuits / Digital Logic / DSA Notes"
              className="enterprise-input mt-1"
            />
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
            <div>
              <label className="text-xs font-medium text-ink-muted">Subject (Optional — defaults to filename)</label>
              <input
                value={subject}
                onChange={(e) => setSubject(e.target.value)}
                placeholder="e.g., Electrical Engineering"
                className="enterprise-input mt-1"
              />
            </div>
            <div>
              <label className="text-xs font-medium text-ink-muted">Quantity *</label>
              <input type="number" min="1" max="50" required value={quantity} onChange={(e) => setQuantity(e.target.value)} className="enterprise-input mt-1" />
            </div>
            <div>
              <label className="text-xs font-medium text-ink-muted">Marks / Question *</label>
              <input type="number" min="1" max="20" required value={marksPerQuestion} onChange={(e) => setMarksPerQuestion(e.target.value)} className="enterprise-input mt-1" />
            </div>
          </div>

          <div>
            <label className="text-xs font-medium text-ink-muted">Topics / Chapters (Optional comma-separated)</label>
            <input value={topics} onChange={(e) => setTopics(e.target.value)} placeholder="e.g., Kirchhoff's Law, Logic Gates, Trees, Free-Body Diagrams" className="enterprise-input mt-1" />
          </div>

          <div>
            <label className="text-xs font-medium text-ink-muted block mb-1.5">Question Types</label>
            <div className="flex flex-wrap gap-2 text-xs">
              {[
                ['MCQ', 'MCQ'],
                ['CHECKBOXES', 'Multiple Select'],
                ['TRUE_FALSE', 'True / False'],
                ['SHORT_ANSWER', 'Short Answer'],
                ['PARAGRAPH', 'Long Answer']
              ].map(([id, label]) => {
                const active = selectedTypes.includes(id);
                return (
                  <button
                    key={id}
                    type="button"
                    onClick={() => toggleType(id)}
                    className={`px-2.5 py-1 rounded border font-medium ${active ? 'bg-primary text-white border-primary' : 'bg-surface-alt text-ink border-border'}`}
                  >
                    {label}
                  </button>
                );
              })}
            </div>
          </div>

          <div>
            <label className="text-xs font-medium text-ink-muted block mb-1.5">Target Difficulty</label>
            <div className="grid grid-cols-4 gap-2">
              {[
                { id: 'MIXED', label: 'Mixed', hint: 'Balanced' },
                { id: 'EASY', label: 'Easy', hint: 'Foundational' },
                { id: 'MEDIUM', label: 'Medium', hint: 'Placement' },
                { id: 'HARD', label: 'Hard', hint: 'Advanced' }
              ].map((lvl) => {
                const active = difficulty === lvl.id;
                return (
                  <button
                    key={lvl.id}
                    type="button"
                    onClick={() => setDifficulty(lvl.id)}
                    className={`p-2.5 rounded-xl border text-left transition-all ${
                      active
                        ? 'border-accent bg-accent/10 ring-1 ring-accent -translate-y-0.5 shadow-md'
                        : 'border-border bg-surface-alt/50 hover:bg-surface-alt'
                    }`}
                  >
                    <p className={`text-xs font-semibold ${active ? 'text-accent' : 'text-ink'}`}>{lvl.label}</p>
                    <p className="text-[10px] text-ink-muted">{lvl.hint}</p>
                  </button>
                );
              })}
            </div>
          </div>

          {mode === 'FILE' ? (
            <div className="space-y-2.5">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <label className="text-xs font-medium text-ink-muted">
                  Upload Study Materials (PDF, PPTX, DOCX, TXT, XLSX — Multiple files supported) *
                </label>
                {files.length > 0 && (
                  <button
                    type="button"
                    onClick={clearAllSelectedFiles}
                    className="text-[11px] font-semibold text-danger hover:underline inline-flex items-center gap-1"
                  >
                    <Trash2 className="w-3 h-3" /> Clear All ({files.length})
                  </button>
                )}
              </div>
              <input
                ref={fileInputRef}
                type="file"
                multiple
                accept=".pdf,.pptx,.docx,.txt,.xlsx"
                onChange={handleFileChange}
                className="enterprise-input text-xs"
              />
              {files.length > 0 ? (
                <div className="border border-border rounded-xl divide-y divide-border bg-surface-alt/40 max-h-48 overflow-y-auto">
                  {files.map((f, idx) => {
                    const ext = (f.name.split('.').pop() || '').toUpperCase();
                    return (
                      <div key={`${f.name}-${f.size}-${f.lastModified}`} className="px-3 py-2 flex items-center justify-between gap-2 text-xs">
                        <div className="flex items-center gap-2 min-w-0">
                          <span className="px-1.5 py-0.5 rounded bg-primary/10 text-primary font-mono text-[10px] font-bold shrink-0">
                            {ext}
                          </span>
                          <span className="text-ink font-medium truncate">{f.name}</span>
                          <span className="text-[11px] text-ink-muted shrink-0">({formatBytes(f.size)})</span>
                        </div>
                        <button
                          type="button"
                          onClick={() => removeSelectedFile(idx)}
                          className="p-1 rounded text-ink-muted hover:text-danger hover:bg-red-500/10 shrink-0"
                          title={`Remove ${f.name}`}
                          aria-label={`Remove ${f.name}`}
                        >
                          <X className="w-3.5 h-3.5" />
                        </button>
                      </div>
                    );
                  })}
                </div>
              ) : (
                <p className="text-[11px] text-ink-muted">
                  Select one or more study documents (e.g., Unit 1.pdf, Unit 2.pdf, Notes.docx). You can add files across multiple selections.
                </p>
              )}
              {files.length > 0 && (
                <div className="p-3 rounded-xl border border-border bg-surface-alt/50 space-y-2.5 text-xs">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div>
                      <p className="font-semibold text-ink">Document Coverage Plan (Before Generation)</p>
                      <p className="text-[11px] text-ink-muted">
                        Every eligible document is extracted and allocated independently before generation.
                      </p>
                    </div>
                    <button
                      type="button"
                      disabled={coverageLoading}
                      onClick={() => fetchCoveragePlan(files, quantity, difficulty)}
                      className="btn-secondary text-[11px] py-1 px-2.5 min-h-[28px]"
                    >
                      <RefreshCw className={`w-3 h-3 ${coverageLoading ? 'animate-spin' : ''}`} />
                      {coverageLoading ? 'Analyzing...' : 'Refresh Plan'}
                    </button>
                  </div>

                  {coverageError && (
                    <p className="text-[11px] text-danger">{coverageError}</p>
                  )}

                  {coveragePlan && Array.isArray(coveragePlan.documents) && (
                    <div className="overflow-x-auto border border-border rounded-lg bg-surface">
                      <table className="w-full text-[11px] text-left">
                        <thead className="bg-surface-alt text-ink-muted border-b border-border">
                          <tr>
                            <th className="py-1.5 px-2.5 font-semibold">Document</th>
                            <th className="py-1.5 px-2 font-semibold">Status</th>
                            <th className="py-1.5 px-2 font-semibold">Content</th>
                            <th className="py-1.5 px-2 font-semibold">Identified Topics</th>
                            <th className="py-1.5 px-2.5 font-semibold text-right">Planned</th>
                          </tr>
                        </thead>
                        <tbody className="divide-y divide-border">
                          {coveragePlan.documents.map((doc, idx) => {
                            const failed = String(doc.status || '').toUpperCase() === 'FAILED';
                            return (
                              <tr key={`${doc.docId || doc.filename}-${idx}`}>
                                <td className="py-1.5 px-2.5 font-medium text-ink max-w-[180px] truncate" title={doc.filename}>
                                  {doc.filename}
                                </td>
                                <td className="py-1.5 px-2">
                                  <span
                                    className={`inline-flex items-center gap-1 px-1.5 py-0.5 rounded-full text-[10px] font-semibold ${
                                      failed ? 'bg-red-500/10 text-danger' : 'bg-emerald-500/10 text-success'
                                    }`}
                                  >
                                    {failed ? 'Failed' : 'Eligible'}
                                  </span>
                                </td>
                                <td className="py-1.5 px-2 text-ink-muted whitespace-nowrap">
                                  {failed ? (
                                    <span className="text-danger">{doc.error || 'Unreadable'}</span>
                                  ) : (
                                    `${doc.pages || 1}p · ${doc.wordCount || 0}w · ${doc.chunkCount || 1}c`
                                  )}
                                </td>
                                <td className="py-1.5 px-2 text-ink-muted max-w-[200px] truncate" title={(doc.topics || []).join(', ')}>
                                  {failed ? '—' : ((doc.topics || []).slice(0, 3).join(', ') || 'Core Concepts')}
                                </td>
                                <td className="py-1.5 px-2.5 text-right font-semibold tabular-nums text-ink">
                                  {failed ? 0 : (doc.plannedQuestions ?? 0)}
                                </td>
                              </tr>
                            );
                          })}
                        </tbody>
                      </table>
                    </div>
                  )}

                  {Array.isArray(coveragePlan?.warnings) && coveragePlan.warnings.length > 0 && (
                    <ul className="text-[11px] text-warning space-y-0.5 list-disc pl-4">
                      {coveragePlan.warnings.map((w, i) => (
                        <li key={i}>{w}</li>
                      ))}
                    </ul>
                  )}
                </div>
              )}

              {submitting && (
                <div className="space-y-1 text-xs">
                  <div className="flex items-center justify-between">
                    <span className="text-ink font-medium">Uploading &amp; extracting study materials...</span>
                    <span className="tabular-nums text-ink-muted">{uploadProgress}%</span>
                  </div>
                  <div className="w-full h-2 bg-border rounded-full overflow-hidden">
                    <div className="h-full bg-accent transition-all duration-300" style={{ width: `${uploadProgress}%` }} />
                  </div>
                </div>
              )}
            </div>
          ) : (
            <div>
              <label className="text-xs font-medium text-ink-muted">Google Drive Share URL *</label>
              <input
                type="url"
                value={driveUrl}
                onChange={(e) => setDriveUrl(e.target.value)}
                placeholder="https://drive.google.com/file/d/..."
                className="enterprise-input mt-1"
              />
            </div>
          )}

          {aiHealth.checked && !aiHealth.up && (
            <div className="rounded-lg border border-amber-300 bg-amber-50/70 dark:bg-amber-950/30 p-2.5 text-xs text-amber-800 dark:text-amber-300">
              AI microservice is currently unreachable. You can still click Generate Questions to test connection, or start <code>start_all.ps1</code> first.
            </div>
          )}

          <button type="submit" disabled={submitting} className="btn-primary w-full">
            {mode === 'FILE' ? <FileUp className="w-4 h-4" /> : <LinkIcon className="w-4 h-4" />}
            {submitting ? 'Extracting Document & Generating Questions...' : 'Generate Questions'}
          </button>
        </form>
      </div>

      {/* Pending Review Section (strictly scoped to the active generation job's DRAFT questions) */}
      <div className="enterprise-card overflow-hidden">
        <div className="px-5 py-4 border-b border-border flex flex-wrap items-center justify-between gap-3">
          <div>
            <h3 className="font-semibold text-sm text-ink flex flex-wrap items-center gap-2">
              <span>AI-Generated Questions Review ({draftCount} pending review)</span>
              {activeJob && (
                <span className="px-2 py-0.5 rounded bg-primary/10 text-primary text-[11px] font-medium">
                  Source: {activeJob.originalFilename || activeJob.title}
                </span>
              )}
            </h3>
            <p className="text-xs text-ink-muted">
              Only unapproved draft questions from your current upload appear here. Approved questions are removed from pending review and saved to MySQL.
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            {activeJob && (
              <button
                type="button"
                onClick={handleClearSession}
                className="btn-secondary text-xs py-1.5 px-3 min-h-[34px]"
              >
                Clear View
              </button>
            )}
            {draftCount > 0 ? (
              <button
                type="button"
                onClick={approveAllDrafts}
                disabled={approvingAll}
                className="btn-primary text-xs py-1.5 px-3 min-h-[34px]"
              >
                <CheckCheck className="w-4 h-4" />
                {approvingAll ? 'Approving...' : `Approve All Questions (${draftCount})`}
              </button>
            ) : sessionApproved.length > 0 ? (
              <span className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg text-xs font-semibold border border-emerald-300 bg-emerald-50 text-emerald-800 dark:bg-emerald-950/40 dark:text-emerald-300 dark:border-emerald-800">
                <CheckCircle2 className="w-4 h-4" />
                All Questions Approved ({sessionApproved.length})
              </span>
            ) : null}
          </div>
        </div>

        {docStatuses.length > 0 && (
          <div className="px-5 py-3 border-b border-border bg-surface-alt/40 space-y-2 text-xs">
            <p className="font-semibold text-ink">
              Document Coverage &amp; Extraction ({docStatuses.filter((d) => String(d.status || '').toUpperCase() !== 'FAILED').length}/{docStatuses.length} extracted)
            </p>
            <div className="overflow-x-auto border border-border rounded-lg bg-surface">
              <table className="w-full text-[11px] text-left">
                <thead className="bg-surface-alt text-ink-muted border-b border-border">
                  <tr>
                    <th className="py-1.5 px-2.5 font-semibold">Source File</th>
                    <th className="py-1.5 px-2 font-semibold">Status</th>
                    <th className="py-1.5 px-2 font-semibold">Topics</th>
                    <th className="py-1.5 px-2 font-semibold text-right">Planned</th>
                    <th className="py-1.5 px-2.5 font-semibold text-right">Generated</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-border">
                  {docStatuses.map((doc, i) => {
                    const failed = String(doc.status || '').toUpperCase() === 'FAILED';
                    const planned = doc.plannedQuestions ?? null;
                    const generated = doc.generatedQuestions ?? 0;
                    return (
                      <tr key={`${doc.docId || doc.filename}-${i}`}>
                        <td className="py-1.5 px-2.5 font-medium text-ink max-w-[220px] truncate" title={doc.filename}>
                          {doc.filename}
                        </td>
                        <td className="py-1.5 px-2">
                          <span
                            className={`inline-flex items-center gap-1 px-1.5 py-0.5 rounded-full text-[10px] font-semibold ${
                              failed ? 'bg-red-500/10 text-danger' : 'bg-emerald-500/10 text-success'
                            }`}
                          >
                            {failed ? <X className="w-2.5 h-2.5" /> : <CheckCircle2 className="w-2.5 h-2.5" />}
                            {failed ? 'Failed' : 'Extracted'}
                          </span>
                        </td>
                        <td className="py-1.5 px-2 text-ink-muted max-w-[220px] truncate" title={failed ? (doc.error || '') : ((doc.topics || []).join(', ') || doc.note || '')}>
                          {failed ? (doc.error || 'Extraction failed') : ((doc.topics || []).slice(0, 3).join(', ') || 'Core Concepts')}
                        </td>
                        <td className="py-1.5 px-2 text-right tabular-nums text-ink-muted">
                          {failed || planned === null ? '—' : planned}
                        </td>
                        <td className="py-1.5 px-2.5 text-right font-semibold tabular-nums text-ink">
                          {failed ? 0 : generated}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          </div>
        )}

        <div className="divide-y divide-border">
          {submitting ? (
            <div className="p-6 text-sm text-ink-muted flex items-center gap-2">
              <RefreshCw className="w-4 h-4 animate-spin text-primary" />
              Extracting text from your uploaded document and generating fresh questions...
            </div>
          ) : pendingDrafts.length === 0 ? (
            <div className="p-6 text-sm text-ink-muted">
              {sessionApproved.length > 0 ? (
                <p>
                  All <strong>{sessionApproved.length}</strong> question(s) generated from{' '}
                  <strong>{activeJob?.originalFilename || activeJob?.title}</strong> have been approved and moved to{' '}
                  <strong>Approved Questions Ready to Publish</strong> below.
                </p>
              ) : (
                <p>
                  No pending draft questions awaiting review. Upload a PDF, DOCX, or TXT document above to start a new generation session.
                </p>
              )}
            </div>
          ) : (
            pendingDrafts.map((q) => {
              const valid = isQuestionValidForApproval(q);
              const isBusy = busyId === `regen-${q.id}` || busyId === `img-${q.id}` || busyId === `approve-${q.id}`;
              return (
                <div key={q.id} className="p-5 space-y-3">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex flex-wrap items-center gap-2 text-xs">
                      <span className="font-medium text-ink">{q.subject} &bull; {q.topic}</span>
                      <span className="px-1.5 py-0.5 rounded bg-surface-alt border border-border text-[11px] font-medium">
                        {q.questionType || 'MCQ'} &bull; {q.marks}m
                      </span>
                      <StatusBadge status={q.difficulty} />
                      <StatusBadge status="PENDING_REVIEW" label="DRAFT" />
                      {q.sourceDocumentName && (
                        <span
                          className="px-1.5 py-0.5 rounded bg-primary/10 text-primary border border-primary/20 text-[10px] font-medium truncate max-w-[220px]"
                          title={`Source document: ${q.sourceDocumentName}${q.sourceChunkRef ? ` (${q.sourceChunkRef})` : ''}${q.sourceTopic ? ` • Topic: ${q.sourceTopic}` : ''} — hidden from students`}
                        >
                          Source: {q.sourceDocumentName}
                          {q.sourceChunkRef ? ` (${q.sourceChunkRef})` : ''}
                        </span>
                      )}
                      {!valid && (
                        <StatusBadge status="REJECTED" label="INVALID" />
                      )}
                    </div>
                    <div className="flex flex-wrap items-center gap-1.5">
                      <button
                        type="button"
                        disabled={isBusy}
                        onClick={() => regenerateDraft(q.id)}
                        className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]"
                      >
                        <RefreshCw className={`w-3.5 h-3.5 ${busyId === `regen-${q.id}` ? 'animate-spin' : ''}`} />
                        Regenerate
                      </button>
                      <button
                        type="button"
                        disabled={isBusy}
                        onClick={() => {
                          cardTargetIdRef.current = q.id;
                          cardFileInputRef.current?.click();
                        }}
                        className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]"
                      >
                        <ImagePlus className="w-3.5 h-3.5" />
                        {q.imageUrl ? 'Replace Image' : 'Add Image'}
                      </button>
                      <button
                        type="button"
                        disabled={isBusy}
                        onClick={() => regenerateImage(q.id)}
                        className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]"
                      >
                        <Sparkles className={`w-3.5 h-3.5 ${busyId === `img-${q.id}` ? 'animate-spin' : ''}`} />
                        {q.imageUrl ? 'Regenerate Image' : 'Generate Diagram'}
                      </button>
                      {q.imageUrl && (
                        <button
                          type="button"
                          disabled={isBusy}
                          onClick={() => removeImageForQuestion(q.id)}
                          className="btn-secondary text-xs py-1 px-2.5 min-h-[30px] text-danger border-danger/40"
                        >
                          <Trash2 className="w-3 h-3" /> Remove Image
                        </button>
                      )}
                      <button
                        type="button"
                        onClick={() => setPreviewQuestion(q)}
                        className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]"
                      >
                        <Eye className="w-3.5 h-3.5" /> Preview
                      </button>
                      <button
                        type="button"
                        onClick={() => setEditingDraft(JSON.parse(JSON.stringify(q)))}
                        className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]"
                      >
                        <Edit3 className="w-3.5 h-3.5" /> Edit
                      </button>
                      <button
                        type="button"
                        disabled={isBusy || !valid}
                        onClick={() => approveDraft(q.id)}
                        className="btn-primary text-xs py-1 px-2.5 min-h-[30px]"
                      >
                        <CheckCircle2 className="w-3.5 h-3.5" /> Approve
                      </button>
                      <button
                        type="button"
                        onClick={() => deleteDraft(q.id)}
                        title="Delete question"
                        className="p-1.5 rounded hover:bg-red-500/10"
                      >
                        <Trash2 className="w-4 h-4 text-danger" />
                      </button>
                    </div>
                  </div>

                  <MathText text={q.questionText} className="text-sm font-medium text-ink" />

                  {q.imageUrl && (
                    <div>
                      <QuestionImage
                        key={`${q.id}-${q.imageUrl}`}
                        src={q.imageUrl}
                        alt={`Diagram for question ${q.id}`}
                        caption=""
                        maxHeightClass="max-h-60"
                      />
                    </div>
                  )}

                  {q.options?.length > 0 && (
                    <div className="grid grid-cols-1 sm:grid-cols-2 gap-2 text-xs">
                      {q.options.map((o, oi) => {
                        const hasOptImg = Boolean(o.imageUrl) || (Array.isArray(o.contentBlocks) && o.contentBlocks.some((b) => b?.type === 'image' && b?.url));
                        const optBusy = busyId === `opt-img-${q.id}-${oi}`;
                        return (
                          <div
                            key={o.id || `${o.optionLabel}-${oi}`}
                            className={`p-2.5 rounded border space-y-2 min-w-0 ${o.isCorrect ? 'border-emerald-300 bg-emerald-50/70 dark:bg-emerald-950/30 font-semibold' : 'border-border'}`}
                          >
                            <div className="flex items-start gap-1.5 min-w-0">
                              <span className="font-semibold shrink-0">{o.optionLabel}.</span>
                              <OptionContent option={o} maxImageHeightClass="max-h-24" className="flex-1" />
                            </div>
                            <div className="flex flex-wrap items-center gap-1 pt-1 border-t border-border/60 font-normal">
                              <button
                                type="button"
                                onClick={() => setEditingDraft(JSON.parse(JSON.stringify(q)))}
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

                  {(q.questionType === 'SHORT_ANSWER' || q.questionType === 'PARAGRAPH') && q.expectedAnswer && (
                    <p className="text-xs text-ink-muted bg-surface-alt/60 rounded p-2">
                      <strong>Expected Answer / Key:</strong> {q.expectedAnswer}
                    </p>
                  )}
                </div>
              );
            })
          )}
        </div>
      </div>

      {/* Separate Approved Questions & Publish Panel */}
      <div className="enterprise-card overflow-hidden">
        <div className="px-5 py-4 border-b border-border flex flex-wrap items-center justify-between gap-3">
          <div>
            <h3 className="font-semibold text-sm text-ink">
              Approved Questions Ready to Publish ({approvedCount})
            </h3>
            <p className="text-xs text-ink-muted">
              Approved questions stay safely persisted in the database and can be assigned to any draft examination.
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2 text-xs">
            <div className="inline-flex rounded border border-border overflow-hidden">
              <button
                type="button"
                onClick={() => setPublishScope('SESSION')}
                className={`px-2.5 py-1 font-medium ${publishScope === 'SESSION' ? 'bg-primary text-white' : 'bg-surface-alt text-ink'}`}
              >
                Current Upload ({sessionApproved.length})
              </button>
              <button
                type="button"
                onClick={() => setPublishScope('ALL')}
                className={`px-2.5 py-1 font-medium ${publishScope === 'ALL' ? 'bg-primary text-white' : 'bg-surface-alt text-ink'}`}
              >
                All Historical ({allApprovedQuestions.length})
              </button>
            </div>
            <button
              type="button"
              onClick={() => setShowApprovedList((v) => !v)}
              className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]"
            >
              {showApprovedList ? <ChevronUp className="w-3.5 h-3.5" /> : <ChevronDown className="w-3.5 h-3.5" />}
              {showApprovedList ? 'Hide Approved' : 'View Approved'}
            </button>
          </div>
        </div>

        <div className="px-5 py-3 bg-surface-alt/50 border-b border-border flex flex-wrap items-center justify-between gap-3 text-xs">
          <div className="flex flex-wrap items-center gap-2.5 flex-1 min-w-[260px]">
            <label className="font-semibold text-ink whitespace-nowrap">Publish to Draft Exam:</label>
            <select
              value={selectedExamId}
              onChange={(e) => setSelectedExamId(e.target.value)}
              className="enterprise-input max-w-sm text-xs py-1.5"
            >
              <option value="">-- Select a Draft Examination --</option>
              {draftExams.map((e) => (
                <option key={e.id} value={e.id}>
                  {e.examCode} — {e.title} ({new Date(e.startTime).toLocaleString()})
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
          </div>
          <button
            type="button"
            onClick={handlePublishLinkedExam}
            disabled={!canPublish || publishingExam}
            title={!selectedExamId ? 'Select a draft exam' : draftCount > 0 ? 'Approve all pending questions first' : approvedCount === 0 ? 'No approved questions selected' : 'Publish examination for automatic scheduling'}
            className="btn-primary text-xs py-1.5 px-3.5 min-h-[34px]"
          >
            <Send className="w-3.5 h-3.5" />
            {publishingExam ? 'Publishing...' : `Publish Examination (${approvedCount})`}
          </button>
        </div>

        {showApprovedList && (
        <div className="divide-y divide-border">
            {publishableApproved.length === 0 ? (
              <p className="p-5 text-xs text-ink-muted">No approved questions in this view yet.</p>
            ) : (
              publishableApproved.map((q) => (
                <div key={q.id} className="p-4 space-y-2 text-xs">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="font-medium text-ink">{q.subject} &bull; {q.topic}</span>
                      <span className="px-1.5 py-0.5 rounded bg-surface-alt border border-border text-[11px]">
                        {q.questionType || 'MCQ'} &bull; {q.marks}m
                      </span>
                      <StatusBadge status="APPROVED" label="APPROVED" />
                    </div>
                    <button
                      type="button"
                      onClick={() => setPreviewQuestion(q)}
                      className="btn-secondary text-xs py-1 px-2 min-h-[28px]"
                    >
                      <Eye className="w-3 h-3" /> Preview
                    </button>
                  </div>
                  <MathText text={q.questionText} className="text-sm font-medium text-ink" />
                  {q.imageUrl && (
                    <QuestionImage
                      key={`${q.id}-${q.imageUrl}`}
                      src={q.imageUrl}
                      alt={`Approved diagram ${q.id}`}
                      caption=""
                      maxHeightClass="max-h-48"
                    />
                  )}
                </div>
              ))
            )}
          </div>
        )}
      </div>

      {/* Preview Modal */}
      {previewQuestion && (
        <div
          className="fixed inset-0 z-50 bg-black/55 backdrop-blur-sm flex items-center justify-center p-4"
          onClick={() => setPreviewQuestion(null)}
        >
          <div className="enterprise-card max-w-2xl w-full max-h-[90vh] overflow-y-auto p-6 space-y-4" onClick={(e) => e.stopPropagation()}>
            <div className="flex items-center justify-between border-b border-border pb-2.5">
              <h3 className="font-semibold text-base text-ink">Question Preview</h3>
              <button type="button" onClick={() => setPreviewQuestion(null)}><X className="w-5 h-5" /></button>
            </div>
            <div className="flex flex-wrap items-center gap-2 text-xs">
              <span className="font-semibold text-ink">{previewQuestion.subject} &bull; {previewQuestion.topic}</span>
              <StatusBadge status={previewQuestion.difficulty} />
              <span className="font-semibold text-accent">{previewQuestion.marks} Marks</span>
              {previewQuestion.sourceDocumentName && (
                <span className="px-1.5 py-0.5 rounded bg-primary/10 text-primary border border-primary/20 text-[10px] font-medium">
                  Source: {previewQuestion.sourceDocumentName}
                  {previewQuestion.sourceChunkRef ? ` (${previewQuestion.sourceChunkRef})` : ''}
                </span>
              )}
            </div>
            <MathText text={previewQuestion.questionText} className="text-sm font-medium text-ink leading-relaxed" />
            {previewQuestion.imageUrl && (
              <QuestionImage
                src={previewQuestion.imageUrl}
                alt="Question preview diagram"
                caption=""
                maxHeightClass="max-h-72"
              />
            )}
            {previewQuestion.options?.length > 0 && (
              <div className="space-y-1.5 text-xs">
                {previewQuestion.options.map((o, oi) => (
                  <div
                    key={oi}
                    className={`p-2.5 rounded-lg border ${o.isCorrect ? 'border-emerald-400 bg-emerald-50/70 dark:bg-emerald-950/30 font-semibold' : 'border-border'}`}
                  >
                    <span className="font-semibold mr-1 shrink-0">{o.optionLabel}.</span>
                    <OptionContent option={o} maxImageHeightClass="max-h-28" className="inline-flex align-middle" />
                  </div>
                ))}
              </div>
            )}
            <div className="flex justify-end gap-2 pt-2">
              <button type="button" onClick={() => setPreviewQuestion(null)} className="btn-secondary text-xs">Close</button>
            </div>
          </div>
        </div>
      )}

      {/* Edit Modal */}
      {editingDraft && (
        <div className="fixed inset-0 z-50 bg-black/50 flex items-center justify-center p-4">
          <div className="enterprise-card max-w-2xl w-full max-h-[90vh] overflow-y-auto p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-2">
              <h3 className="font-semibold text-base text-ink">Edit AI Question</h3>
              <button type="button" onClick={() => setEditingDraft(null)}><X className="w-5 h-5" /></button>
            </div>
            <form onSubmit={saveEditedDraft} className="space-y-3 text-sm">
              <div>
                <label className="text-xs font-medium text-ink-muted">Question Text</label>
                <textarea
                  rows={3}
                  required
                  value={editingDraft.questionText}
                  onChange={(e) => setEditingDraft({ ...editingDraft, questionText: e.target.value })}
                  className="enterprise-input mt-1"
                />
              </div>

              {/* Image controls inside edit modal */}
              <div className="rounded-lg border border-dashed border-border p-3 bg-surface-alt/40 space-y-2">
                <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                  <span className="font-semibold text-ink">Question Image / Diagram</span>
                  <div className="flex flex-wrap items-center gap-1.5">
                    <input
                      ref={modalFileInputRef}
                      type="file"
                      accept="image/png,image/jpeg,image/webp,.png,.jpg,.jpeg,.webp"
                      className="hidden"
                      onChange={(e) => {
                        const f = e.target.files?.[0];
                        e.target.value = '';
                        if (f) uploadImageForQuestion(editingDraft.id, f);
                      }}
                    />
                    <button
                      type="button"
                      onClick={() => modalFileInputRef.current?.click()}
                      className="btn-secondary text-xs py-1 px-2.5 min-h-[28px]"
                    >
                      <ImagePlus className="w-3.5 h-3.5" /> {editingDraft.imageUrl ? 'Replace Image' : 'Add Image'}
                    </button>
                    <button
                      type="button"
                      onClick={() => regenerateImage(editingDraft.id)}
                      className="btn-secondary text-xs py-1 px-2.5 min-h-[28px]"
                    >
                      <Sparkles className="w-3.5 h-3.5" /> Regenerate Image
                    </button>
                    {editingDraft.imageUrl && (
                      <button
                        type="button"
                        onClick={() => removeImageForQuestion(editingDraft.id)}
                        className="btn-secondary text-xs py-1 px-2.5 min-h-[28px] text-danger border-danger/40"
                      >
                        <Trash2 className="w-3 h-3" /> Remove
                      </button>
                    )}
                  </div>
                </div>
                {editingDraft.imageUrl && (
                  <QuestionImage
                    key={`${editingDraft.id}-${editingDraft.imageUrl}`}
                    src={editingDraft.imageUrl}
                    alt="Question diagram preview"
                    caption=""
                    maxHeightClass="max-h-48"
                  />
                )}
              </div>

              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="text-xs font-medium text-ink-muted">Difficulty</label>
                  <select
                    value={editingDraft.difficulty}
                    onChange={(e) => setEditingDraft({ ...editingDraft, difficulty: e.target.value })}
                    className="enterprise-input mt-1"
                  >
                    <option value="EASY">Easy</option>
                    <option value="MEDIUM">Medium</option>
                    <option value="HARD">Hard</option>
                  </select>
                </div>
                <div>
                  <label className="text-xs font-medium text-ink-muted">Marks</label>
                  <input
                    type="number"
                    min="1"
                    max="100"
                    required
                    value={editingDraft.marks}
                    onChange={(e) => setEditingDraft({ ...editingDraft, marks: Number(e.target.value) })}
                    className="enterprise-input mt-1"
                  />
                </div>
              </div>
              {editingDraft.options?.length > 0 && (
                <div className="space-y-2.5">
                  <div className="flex items-center justify-between gap-2">
                    <label className="text-xs font-medium text-ink-muted">
                      Options — Ordered Text &amp; Image Content (mark correct answer(s))
                    </label>
                    <button
                      type="button"
                      onClick={() => {
                        const existing = Array.isArray(editingDraft.options) ? editingDraft.options : [];
                        const nextLabel = String.fromCharCode(65 + existing.length);
                        setEditingDraft({
                          ...editingDraft,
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
                  {editingDraft.options.map((opt, idx) => (
                    <OptionBlocksEditor
                      key={opt.id || `${opt.optionLabel}-${idx}`}
                      questionId={editingDraft.id}
                      option={opt}
                      optionIndex={idx}
                      isCheckbox={editingDraft.questionType === 'CHECKBOXES'}
                      canRemove={editingDraft.options.length > 2}
                      onRemove={() => {
                        const next = editingDraft.options
                          .filter((_, i) => i !== idx)
                          .map((o, i) => ({
                            ...o,
                            optionLabel: String.fromCharCode(65 + i),
                            sortOrder: i
                          }));
                        setEditingDraft({ ...editingDraft, options: next });
                      }}
                      onChange={(updatedOpt) => {
                        const isMulti = editingDraft.questionType === 'CHECKBOXES';
                        const next = editingDraft.options.map((o, i) => {
                          if (i === idx) return updatedOpt;
                          if (!isMulti && updatedOpt.isCorrect && !opt.isCorrect) {
                            return { ...o, isCorrect: false };
                          }
                          return o;
                        });
                        setEditingDraft({ ...editingDraft, options: next });
                      }}
                    />
                  ))}
                </div>
              )}
              {(editingDraft.questionType === 'SHORT_ANSWER' || editingDraft.questionType === 'PARAGRAPH') && (
                <div>
                  <label className="text-xs font-medium text-ink-muted">Expected Answer / Rubric</label>
                  <textarea
                    rows={2}
                    value={editingDraft.expectedAnswer || ''}
                    onChange={(e) => setEditingDraft({ ...editingDraft, expectedAnswer: e.target.value })}
                    className="enterprise-input mt-1"
                  />
                </div>
              )}
              <div className="flex justify-end gap-2 pt-2">
                <button type="button" onClick={() => setEditingDraft(null)} className="btn-secondary">Cancel</button>
                <button type="submit" className="btn-primary">Save Changes</button>
              </div>
            </form>
          </div>
        </div>
      )}
        </>
      )}
    </div>
  );
}
