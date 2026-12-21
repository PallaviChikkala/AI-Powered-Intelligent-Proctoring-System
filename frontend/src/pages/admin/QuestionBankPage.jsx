import React, { useEffect, useMemo, useState } from 'react';
import {
  BookOpen,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  Copy,
  Edit3,
  Eye,
  FileText,
  Globe,
  Plus,
  Send,
  Trash2,
  X
} from 'lucide-react';
import { api } from '../../api/client';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import StatCard3D from '../../components/3d/StatCard3D';
import TiltCard3D from '../../components/3d/TiltCard3D';
import SectionReveal3D from '../../components/3d/SectionReveal3D';
import Scene3DBanner from '../../components/3d/Scene3DBanner';
import QuestionTypeEditor from '../../components/QuestionTypeEditor';

function makeEmptyQuestion(order = 1) {
  return {
    questionType: 'MCQ',
    questionOrder: order,
    questionText: '',
    marks: 2,
    explanation: '',
    correctBooleanAnswer: true,
    expectedAnswer: '',
    markingRubric: '',
    keywords: '',
    options: [
      { optionLabel: 'A', optionText: '', isCorrect: true },
      { optionLabel: 'B', optionText: '', isCorrect: false },
      { optionLabel: 'C', optionText: '', isCorrect: false },
      { optionLabel: 'D', optionText: '', isCorrect: false }
    ]
  };
}

export default function QuestionBankPage() {
  const [papers, setPapers] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');

  // Builder Modal State
  const [builderOpen, setBuilderOpen] = useState(false);
  const [builderStep, setBuilderStep] = useState(1); // 1 = details, 2 = questions, 3 = preview
  const [editingId, setEditingId] = useState(null);
  const [activeQIdx, setActiveQIdx] = useState(0);
  const [saving, setSaving] = useState(false);

  const [paperMeta, setPaperMeta] = useState({
    title: '',
    subject: 'Data Structures and Algorithms',
    topic: '',
    description: '',
    instructions: '',
    difficulty: 'MEDIUM',
    durationMinutes: 45,
    questionCount: 10,
    createdByName: 'Placement Officer'
  });
  const [questions, setQuestions] = useState([]);

  // View Paper Modal
  const [viewPaper, setViewPaper] = useState(null);

  // Google Forms Import Modal
  const [gfOpen, setGfOpen] = useState(false);
  const [gfConnected, setGfConnected] = useState(false);
  const [gfForm, setGfForm] = useState({
    formUrl: '',
    title: '',
    subject: 'Data Structures and Algorithms',
    difficulty: 'MEDIUM'
  });
  const [gfLoading, setGfLoading] = useState(false);
  const [gfResult, setGfResult] = useState(null);

  const checkGoogleOAuthStatus = async () => {
    try {
      const res = await api.get('/oauth/google/status');
      setGfConnected(Boolean(res.data?.data?.connected));
    } catch {
      setGfConnected(false);
    }
  };

  const handleConnectGoogle = async () => {
    setError('');
    try {
      const res = await api.get('/oauth/google/authorize');
      const authUrl = res.data?.data?.authorizationUrl;
      if (authUrl) {
        window.open(authUrl, 'google-oauth', 'width=540,height=660');
      }
    } catch (err) {
      setError(err.message);
    }
  };

  const loadPapers = async () => {
    setLoading(true);
    setError('');
    try {
      const res = await api.get('/question-sets');
      setPapers(res.data?.data || []);
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadPapers();
    checkGoogleOAuthStatus();
    const onMsg = (e) => {
      if (e.data === 'google-oauth-connected') {
        checkGoogleOAuthStatus();
      }
    };
    window.addEventListener('message', onMsg);
    return () => window.removeEventListener('message', onMsg);
  }, []);

  const totalMarks = useMemo(
    () => questions.reduce((sum, q) => sum + (Number(q.marks) || 0), 0),
    [questions]
  );

  const completedCount = useMemo(
    () =>
      questions.filter((q) => {
        if (!q.questionText?.trim()) return false;
        if (q.questionType === 'MCQ') {
          return q.options?.some((o) => o.optionText?.trim()) && q.options?.some((o) => o.isCorrect);
        }
        if (q.questionType === 'THEORY') {
          return Boolean(q.expectedAnswer?.trim());
        }
        return true;
      }).length,
    [questions]
  );

  const openCreateManual = () => {
    setEditingId(null);
    setPaperMeta({
      title: '',
      subject: 'Data Structures and Algorithms',
      topic: '',
      description: '',
      instructions: '',
      difficulty: 'MEDIUM',
      durationMinutes: 45,
      questionCount: 10,
      createdByName: 'Placement Officer'
    });
    setQuestions([]);
    setBuilderStep(1);
    setActiveQIdx(0);
    setBuilderOpen(true);
  };

  const openEditPaper = async (id) => {
    const res = await api.get(`/question-sets/${id}`);
    const data = res.data?.data;
    if (!data) return;
    setEditingId(data.id);
    setPaperMeta({
      title: data.title,
      subject: data.subject,
      topic: data.topic || '',
      description: data.description || '',
      instructions: data.instructions || '',
      difficulty: data.difficulty || 'MEDIUM',
      durationMinutes: data.durationMinutes || 45,
      questionCount: data.questions?.length || 1,
      createdByName: data.createdByName || 'Placement Officer'
    });
    setQuestions(
      (data.questions || []).map((q, idx) => ({
        ...makeEmptyQuestion(idx + 1),
        ...q,
        options:
          q.options && q.options.length > 0
            ? q.options
            : makeEmptyQuestion(idx + 1).options
      }))
    );
    setActiveQIdx(0);
    setBuilderStep(2);
    setBuilderOpen(true);
  };

  const handleContinueToQuestions = (e) => {
    e.preventDefault();
    const count = Math.max(1, Math.min(100, Number(paperMeta.questionCount) || 1));
    const generated = Array.from({ length: count }, (_, idx) =>
      questions[idx] ? { ...questions[idx], questionOrder: idx + 1 } : makeEmptyQuestion(idx + 1)
    );
    setQuestions(generated);
    setActiveQIdx(0);
    setBuilderStep(2);
  };

  const updateCurrentQuestion = (patch) => {
    setQuestions((prev) =>
      prev.map((q, idx) => (idx === activeQIdx ? { ...q, ...patch } : q))
    );
  };

  const duplicateQuestion = (idx) => {
    setQuestions((prev) => {
      const copy = { ...prev[idx], id: undefined, questionOrder: prev.length + 1 };
      return [...prev, copy];
    });
  };

  const deleteQuestionAt = (idx) => {
    if (questions.length <= 1) return;
    setQuestions((prev) =>
      prev.filter((_, i) => i !== idx).map((q, i) => ({ ...q, questionOrder: i + 1 }))
    );
    setActiveQIdx((prev) => Math.max(0, Math.min(prev, questions.length - 2)));
  };

  const savePaper = async (targetStatus) => {
    if (targetStatus === 'PUBLISHED') {
      const incomplete = questions.findIndex((q) => !q.questionText?.trim());
      if (incomplete !== -1) {
        setError(`Please complete Question ${incomplete + 1} before publishing.`);
        setActiveQIdx(incomplete);
        return;
      }
    }
    setSaving(true);
    setError('');
    try {
      const payload = {
        ...paperMeta,
        durationMinutes: Number(paperMeta.durationMinutes) || 45,
        status: targetStatus,
        questions: questions.map((q, i) => ({
          ...q,
          questionOrder: i + 1,
          marks: Number(q.marks) || 1
        }))
      };
      if (editingId) {
        await api.put(`/question-sets/${editingId}`, payload);
      } else {
        await api.post('/question-sets', payload);
      }
      setBuilderOpen(false);
      setMessage(
        targetStatus === 'PUBLISHED'
          ? 'Question Paper published and ready for examination assignment.'
          : 'Question Paper saved as draft.'
      );
      await loadPapers();
    } catch (err) {
      setError(err.message);
    } finally {
      setSaving(false);
    }
  };

  const handlePublish = async (id) => {
    await api.patch(`/question-sets/${id}/publish`);
    setMessage('Question Paper published.');
    loadPapers();
  };

  const handleDuplicate = async (id) => {
    await api.post(`/question-sets/${id}/duplicate`);
    setMessage('Question Paper duplicated as a new draft.');
    loadPapers();
  };

  const handleDelete = async (id) => {
    if (!window.confirm('Delete this Question Paper permanently?')) return;
    await api.delete(`/question-sets/${id}`);
    loadPapers();
  };

  const handleView = async (id) => {
    const res = await api.get(`/question-sets/${id}`);
    setViewPaper(res.data?.data);
  };

  const handleGoogleFormsImport = async (e) => {
    e.preventDefault();
    setGfLoading(true);
    setError('');
    setGfResult(null);
    try {
      const res = await api.post('/question-sets/import-google-forms', gfForm);
      setGfResult(res.data?.data);
      setMessage('Google Form imported as draft for officer review.');
      await loadPapers();
    } catch (err) {
      setError(err.message);
    } finally {
      setGfLoading(false);
    }
  };

  const currentQ = questions[activeQIdx];

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Question Paper Management"
        title="Question Bank & Examination Papers"
        description="Create complete multi-type question papers (MCQ, True/False, Theory) or import from authorised Google Forms."
        actions={
          <div className="flex flex-wrap gap-2">
            <button type="button" onClick={() => { setGfResult(null); setGfOpen(true); }} className="btn-secondary">
              <Globe className="w-3.5 h-3.5 text-secondary" /> Import from Google Forms
            </button>
            <button type="button" onClick={openCreateManual} className="btn-primary">
              <Plus className="w-3.5 h-3.5" /> Create Question Paper Manually
            </button>
          </div>
        }
      />

      <Scene3DBanner
        scene="admin-questions"
        badge="3D Educational Repository"
        title="Question Paper Creation Studio"
        subtitle="Build structured assessment papers with automatic mark calculation, answer keys, and Google Forms import."
      />

      <SectionReveal3D className="grid grid-cols-2 sm:grid-cols-4 gap-4">
        <StatCard3D label="Question Papers" value={papers.length} icon={BookOpen} tone="text-primary bg-primary/10" />
        <StatCard3D label="Published" value={papers.filter((p) => p.status === 'PUBLISHED').length} icon={CheckCircle2} tone="text-success bg-emerald-500/10" />
        <StatCard3D label="Drafts" value={papers.filter((p) => p.status === 'DRAFT').length} icon={FileText} tone="text-warning bg-amber-500/10" />
        <StatCard3D label="Total Questions" value={papers.reduce((s, p) => s + (p.totalQuestions || 0), 0)} tone="text-accent bg-accent/10" />
      </SectionReveal3D>

      {error && <div className="enterprise-card p-3 text-xs text-danger border-danger">{error}</div>}
      {message && <div className="enterprise-card p-3 text-xs text-success border-emerald-400">{message}</div>}

      {/* Question Papers Grid */}
      {loading ? (
        <div className="enterprise-card p-6 text-sm text-ink-muted">Loading question papers...</div>
      ) : papers.length === 0 ? (
        <TiltCard3D className="p-10 text-center space-y-3" maxTilt={2}>
          <p className="text-sm text-ink-muted">No question papers created yet.</p>
          <button type="button" onClick={openCreateManual} className="btn-primary text-xs">
            <Plus className="w-3.5 h-3.5" /> Create Your First Question Paper
          </button>
        </TiltCard3D>
      ) : (
        <SectionReveal3D className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-5">
          {papers.map((p) => (
            <TiltCard3D key={p.id} className="p-5 flex flex-col justify-between gap-4" maxTilt={5}>
              <div className="space-y-2.5">
                <div className="flex items-center justify-between gap-2">
                  <StatusBadge status={p.difficulty} />
                  <StatusBadge status={p.status} />
                </div>
                <h3 className="text-base font-bold text-ink leading-snug">{p.title}</h3>
                <p className="text-xs text-ink-muted">Subject: <strong className="text-ink">{p.subject}</strong></p>

                <div className="grid grid-cols-3 gap-2 p-2.5 rounded-xl bg-surface-alt/70 border border-border text-xs tabular-nums">
                  <div>
                    <span className="text-[10px] uppercase text-ink-muted block">Questions</span>
                    <strong className="text-ink">{p.totalQuestions}</strong>
                  </div>
                  <div>
                    <span className="text-[10px] uppercase text-ink-muted block">Marks</span>
                    <strong className="text-ink">{p.totalMarks}</strong>
                  </div>
                  <div>
                    <span className="text-[10px] uppercase text-ink-muted block">Duration</span>
                    <strong className="text-ink">{p.durationMinutes || 45}m</strong>
                  </div>
                </div>

                <div className="text-[11px] text-ink-muted flex items-center justify-between">
                  <span>By {p.createdByName}</span>
                  <span>{new Date(p.createdAt).toLocaleDateString()}</span>
                </div>
              </div>

              <div className="flex flex-wrap gap-1.5 pt-2 border-t border-border">
                <button type="button" onClick={() => handleView(p.id)} className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]">
                  <Eye className="w-3.5 h-3.5" /> View
                </button>
                <button type="button" onClick={() => openEditPaper(p.id)} className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]">
                  <Edit3 className="w-3.5 h-3.5" /> Edit
                </button>
                <button type="button" onClick={() => handleDuplicate(p.id)} className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]">
                  <Copy className="w-3.5 h-3.5" /> Duplicate
                </button>
                {p.status !== 'PUBLISHED' && (
                  <button type="button" onClick={() => handlePublish(p.id)} className="btn-primary text-xs py-1 px-2.5 min-h-[30px]">
                    <Send className="w-3.5 h-3.5" /> Publish
                  </button>
                )}
                <button type="button" onClick={() => handleDelete(p.id)} className="btn-secondary text-xs py-1 px-2.5 min-h-[30px] text-danger">
                  <Trash2 className="w-3.5 h-3.5" />
                </button>
              </div>
            </TiltCard3D>
          ))}
        </SectionReveal3D>
      )}

      {/* Question Paper Builder Modal */}
      {builderOpen && (
        <div className="fixed inset-0 z-50 bg-black/55 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="enterprise-card glass-3d max-w-4xl w-full max-h-[92vh] overflow-y-auto p-6 space-y-5">
            <div className="flex items-center justify-between border-b border-border pb-3">
              <div>
                <h3 className="text-base font-bold text-ink">
                  {editingId ? 'Edit Question Paper' : 'Create Question Paper Manually'}
                </h3>
                <p className="text-xs text-ink-muted">
                  {builderStep === 1 && 'Step 1: Enter Question Paper Details & Number of Questions'}
                  {builderStep === 2 && `Step 2: Questions Completed: ${completedCount} / ${questions.length} • Total Marks: ${totalMarks}`}
                  {builderStep === 3 && `Step 3: Preview Question Paper (${questions.length} Questions • ${totalMarks} Marks)`}
                </p>
              </div>
              <button type="button" onClick={() => setBuilderOpen(false)}><X className="w-5 h-5" /></button>
            </div>

            {builderStep === 1 && (
              <form onSubmit={handleContinueToQuestions} className="space-y-4 text-sm">
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
                  <div>
                    <label className="text-xs font-medium text-ink-muted">Question Paper Title *</label>
                    <input
                      required
                      value={paperMeta.title}
                      onChange={(e) => setPaperMeta({ ...paperMeta, title: e.target.value })}
                      placeholder="e.g., Data Structures – Assessment 1"
                      className="enterprise-input mt-1"
                    />
                  </div>
                  <div>
                    <label className="text-xs font-medium text-ink-muted">Subject *</label>
                    <input
                      required
                      value={paperMeta.subject}
                      onChange={(e) => setPaperMeta({ ...paperMeta, subject: e.target.value })}
                      className="enterprise-input mt-1"
                    />
                  </div>
                  <div>
                    <label className="text-xs font-medium text-ink-muted">Number of Questions *</label>
                    <input
                      type="number"
                      min="1"
                      max="100"
                      required
                      value={paperMeta.questionCount}
                      onChange={(e) => setPaperMeta({ ...paperMeta, questionCount: e.target.value })}
                      className="enterprise-input mt-1"
                    />
                  </div>
                  <div>
                    <label className="text-xs font-medium text-ink-muted">Difficulty Level</label>
                    <select
                      value={paperMeta.difficulty}
                      onChange={(e) => setPaperMeta({ ...paperMeta, difficulty: e.target.value })}
                      className="enterprise-input mt-1"
                    >
                      <option value="EASY">Easy</option>
                      <option value="MEDIUM">Medium</option>
                      <option value="HARD">Hard</option>
                    </select>
                  </div>
                  <div>
                    <label className="text-xs font-medium text-ink-muted">Topic (Optional)</label>
                    <input
                      value={paperMeta.topic}
                      onChange={(e) => setPaperMeta({ ...paperMeta, topic: e.target.value })}
                      className="enterprise-input mt-1"
                    />
                  </div>
                  <div>
                    <label className="text-xs font-medium text-ink-muted">Duration (Minutes)</label>
                    <input
                      type="number"
                      min="5"
                      value={paperMeta.durationMinutes}
                      onChange={(e) => setPaperMeta({ ...paperMeta, durationMinutes: e.target.value })}
                      className="enterprise-input mt-1"
                    />
                  </div>
                </div>
                <div>
                  <label className="text-xs font-medium text-ink-muted">Description / Instructions (Optional)</label>
                  <textarea
                    rows={2}
                    value={paperMeta.instructions}
                    onChange={(e) => setPaperMeta({ ...paperMeta, instructions: e.target.value })}
                    className="enterprise-input mt-1"
                  />
                </div>
                <div className="flex justify-end gap-2 pt-2">
                  <button type="button" onClick={() => setBuilderOpen(false)} className="btn-secondary">Cancel</button>
                  <button type="submit" className="btn-primary">
                    Continue &amp; Generate {paperMeta.questionCount} Questions
                  </button>
                </div>
              </form>
            )}

            {builderStep === 2 && currentQ && (
              <div className="space-y-4">
                {/* Question Number Pills */}
                <div className="flex flex-wrap gap-1.5 pb-2 border-b border-border">
                  {questions.map((q, idx) => (
                    <button
                      key={idx}
                      type="button"
                      onClick={() => setActiveQIdx(idx)}
                      className={`px-2.5 py-1 rounded-lg text-xs font-semibold border transition ${
                        idx === activeQIdx
                          ? 'bg-primary text-white border-primary'
                          : q.questionText?.trim()
                          ? 'bg-emerald-500/15 text-emerald-700 dark:text-emerald-300 border-emerald-400/50'
                          : 'bg-surface-alt text-ink-muted border-border'
                      }`}
                    >
                      Q{idx + 1}
                    </button>
                  ))}
                </div>

                <QuestionTypeEditor
                  question={currentQ}
                  onChange={(patch) => updateCurrentQuestion(patch)}
                />

                <div className="flex items-center gap-2 pt-1">
                  <button type="button" onClick={() => duplicateQuestion(activeQIdx)} className="btn-secondary text-xs">
                    <Copy className="w-3.5 h-3.5" /> Duplicate Question
                  </button>
                  <button
                    type="button"
                    disabled={questions.length <= 1}
                    onClick={() => deleteQuestionAt(activeQIdx)}
                    className="btn-secondary text-xs text-danger"
                  >
                    <Trash2 className="w-3.5 h-3.5" /> Delete Question
                  </button>
                </div>

                <div>
                  <label className="text-xs font-medium text-ink-muted">Explanation (Optional)</label>
                  <input
                    value={currentQ.explanation || ''}
                    onChange={(e) => updateCurrentQuestion({ explanation: e.target.value })}
                    className="enterprise-input mt-1"
                  />
                </div>

                <div className="flex flex-wrap items-center justify-between gap-2 pt-3 border-t border-border">
                  <div className="flex gap-2">
                    <button
                      type="button"
                      disabled={activeQIdx === 0}
                      onClick={() => setActiveQIdx((i) => Math.max(0, i - 1))}
                      className="btn-secondary text-xs"
                    >
                      <ChevronLeft className="w-3.5 h-3.5" /> Previous Question
                    </button>
                    <button
                      type="button"
                      disabled={activeQIdx >= questions.length - 1}
                      onClick={() => setActiveQIdx((i) => Math.min(questions.length - 1, i + 1))}
                      className="btn-secondary text-xs"
                    >
                      Next Question <ChevronRight className="w-3.5 h-3.5" />
                    </button>
                  </div>
                  <div className="flex flex-wrap gap-2">
                    <button type="button" onClick={() => setBuilderStep(3)} className="btn-secondary text-xs">
                      <Eye className="w-3.5 h-3.5" /> Preview Paper
                    </button>
                    <button type="button" disabled={saving} onClick={() => savePaper('DRAFT')} className="btn-secondary text-xs">
                      Save as Draft
                    </button>
                    <button type="button" disabled={saving} onClick={() => savePaper('PUBLISHED')} className="btn-primary text-xs">
                      <Send className="w-3.5 h-3.5" /> Publish Question Paper
                    </button>
                  </div>
                </div>
              </div>
            )}

            {builderStep === 3 && (
              <div className="space-y-4">
                <div className="p-4 rounded-xl bg-surface-alt border border-border">
                  <h4 className="font-bold text-ink">{paperMeta.title}</h4>
                  <p className="text-xs text-ink-muted">
                    {paperMeta.subject} &bull; {questions.length} Questions &bull; Total Marks: {totalMarks}
                  </p>
                </div>
                <div className="space-y-3 max-h-[50vh] overflow-y-auto">
                  {questions.map((q, idx) => (
                    <div key={idx} className="p-3.5 rounded-xl border border-border bg-surface/60 text-xs space-y-1">
                      <div className="flex justify-between font-semibold text-ink">
                        <span>Q{idx + 1}. {q.questionText || '(Untitled)'}</span>
                        <span>{q.questionType} &bull; {q.marks}m</span>
                      </div>
                    </div>
                  ))}
                </div>
                <div className="flex justify-between pt-2">
                  <button type="button" onClick={() => setBuilderStep(2)} className="btn-secondary text-xs">Back to Editor</button>
                  <button type="button" disabled={saving} onClick={() => savePaper('PUBLISHED')} className="btn-primary text-xs">
                    Publish Question Paper
                  </button>
                </div>
              </div>
            )}
          </div>
        </div>
      )}

      {/* View Question Paper Modal */}
      {viewPaper && (
        <div className="fixed inset-0 z-50 bg-black/55 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="enterprise-card glass-3d max-w-3xl w-full max-h-[88vh] overflow-y-auto p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-3">
              <div>
                <h3 className="font-bold text-base text-ink">{viewPaper.title}</h3>
                <p className="text-xs text-ink-muted">
                  {viewPaper.subject} &bull; {viewPaper.totalQuestions} Questions &bull; {viewPaper.totalMarks} Marks
                </p>
              </div>
              <button type="button" onClick={() => setViewPaper(null)}><X className="w-5 h-5" /></button>
            </div>
            <div className="space-y-3">
              {(viewPaper.questions || []).map((q, i) => (
                <div key={q.id || i} className="p-4 rounded-xl border border-border bg-surface-alt/60 text-xs space-y-2">
                  <div className="flex items-center justify-between">
                    <span className="font-bold text-ink">Q{i + 1}. {q.questionText}</span>
                    <StatusBadge status={q.questionType} />
                  </div>
                  {q.questionType === 'MCQ' && (
                    <div className="grid grid-cols-1 sm:grid-cols-2 gap-1.5">
                      {(q.options || []).map((o) => (
                        <div key={o.id || o.optionLabel} className={`p-2 rounded border ${o.isCorrect ? 'border-emerald-500 bg-emerald-500/10 font-semibold' : 'border-border'}`}>
                          {o.optionLabel}. {o.optionText}
                        </div>
                      ))}
                    </div>
                  )}
                  {q.questionType === 'TRUE_FALSE' && (
                    <p className="text-ink-muted">Correct Answer: <strong className="text-ink">{q.correctBooleanAnswer ? 'True' : 'False'}</strong></p>
                  )}
                  {q.questionType === 'THEORY' && (
                    <p className="text-ink-muted">Expected Answer: <span className="text-ink">{q.expectedAnswer}</span></p>
                  )}
                </div>
              ))}
            </div>
          </div>
        </div>
      )}

      {/* Google Forms Import Modal */}
      {gfOpen && (
        <div className="fixed inset-0 z-50 bg-black/55 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="enterprise-card glass-3d max-w-lg w-full p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-3">
              <h3 className="font-bold text-base text-ink">Import Question Paper from Google Forms</h3>
              <button type="button" onClick={() => setGfOpen(false)}><X className="w-5 h-5" /></button>
            </div>
            <form onSubmit={handleGoogleFormsImport} className="space-y-3 text-sm">
              <div>
                <label className="text-xs font-medium text-ink-muted">Google Forms URL *</label>
                <input
                  required
                  type="url"
                  value={gfForm.formUrl}
                  onChange={(e) => setGfForm({ ...gfForm, formUrl: e.target.value })}
                  placeholder="https://docs.google.com/forms/d/..."
                  className="enterprise-input mt-1"
                />
              </div>
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <div>
                  <label className="text-xs font-medium text-ink-muted">Question Set Title</label>
                  <input
                    value={gfForm.title}
                    onChange={(e) => setGfForm({ ...gfForm, title: e.target.value })}
                    placeholder="Auto-detect from Form"
                    className="enterprise-input mt-1"
                  />
                </div>
                <div>
                  <label className="text-xs font-medium text-ink-muted">Subject *</label>
                  <input
                    required
                    value={gfForm.subject}
                    onChange={(e) => setGfForm({ ...gfForm, subject: e.target.value })}
                    className="enterprise-input mt-1"
                  />
                </div>
              </div>
              <div className="p-3.5 rounded-xl bg-surface-alt border border-border flex items-center justify-between gap-3">
                <div>
                  <p className="text-xs font-semibold text-ink">Google Account Authorization</p>
                  <p className="text-[11px] text-ink-muted">
                    {gfConnected ? 'Connected via Google OAuth 2.0 (forms.body.readonly)' : 'Connect your Google account to import accessible forms.'}
                  </p>
                </div>
                {gfConnected ? (
                  <StatusBadge status="ACTIVE" label="Connected" />
                ) : (
                  <button type="button" onClick={handleConnectGoogle} className="btn-secondary text-xs shrink-0">
                    <Globe className="w-3.5 h-3.5" /> Connect Google Account
                  </button>
                )}
              </div>
              {gfResult && (
                <div className="p-3 rounded-xl bg-emerald-500/10 border border-emerald-500/30 text-xs space-y-1">
                  <p className="font-semibold text-ink">Imported: {gfResult.importedTitle}</p>
                  <p className="text-ink-muted">
                    {gfResult.importedCount} Questions &bull; Status: {gfResult.importStatus} &bull; Manual Review Needed: {gfResult.manualReviewRequiredCount}
                  </p>
                </div>
              )}
              <div className="flex justify-end gap-2 pt-2">
                <button type="button" onClick={() => setGfOpen(false)} className="btn-secondary">Close</button>
                <button type="submit" disabled={gfLoading} className="btn-primary">
                  {gfLoading ? 'Importing...' : 'Import Questions'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
