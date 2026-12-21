import React, { Suspense, lazy, useEffect, useState } from 'react';
import { CheckCircle2, Code2, Edit3, FileUp, Link as LinkIcon, Sparkles, Trash2, X } from 'lucide-react';
import { api } from '../../api/client';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import TiltCard3D from '../../components/3d/TiltCard3D';
import Scene3DBanner from '../../components/3d/Scene3DBanner';

const FeatureScene3D = lazy(() => import('../../components/3d/FeatureScene3D'));

export default function AiQuestionGeneratorPage() {
  const [jobs, setJobs] = useState([]);
  const [drafts, setDrafts] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');

  const [mode, setMode] = useState('FILE');
  const [title, setTitle] = useState('');
  const [subject, setSubject] = useState('Data Structures & Algorithms');
  const [quantity, setQuantity] = useState(10);
  const [difficulty, setDifficulty] = useState('MEDIUM');
  const [file, setFile] = useState(null);
  const [driveUrl, setDriveUrl] = useState('');
  const [submitting, setSubmitting] = useState(false);

  const [editingDraft, setEditingDraft] = useState(null);

  const loadData = async () => {
    setLoading(true);
    try {
      const [smRes, qRes] = await Promise.all([
        api.get('/study-materials'),
        api.get('/questions', { params: { sourceType: 'AI_GENERATED', approvalStatus: 'DRAFT' } })
      ]);
      setJobs(smRes.data?.data || []);
      setDrafts(qRes.data?.data || []);
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadData();
  }, []);

  const handleSubmitSource = async (e) => {
    e.preventDefault();
    setSubmitting(true);
    setError('');
    setMessage('');
    try {
      if (mode === 'FILE') {
        if (!file) throw new Error('Please choose a PDF, DOC, or DOCX file.');
        const fd = new FormData();
        fd.append('title', title || file.name);
        fd.append('subject', subject);
        fd.append('file', file);
        fd.append('quantity', String(quantity));
        fd.append('difficulty', difficulty);
        await api.post('/study-materials/upload', fd);
        setFile(null);
      } else {
        await api.post('/study-materials/google-drive', {
          title: title || 'Google Drive Study Resource',
          subject,
          googleDriveUrl: driveUrl,
          requestedQuantity: Number(quantity),
          targetDifficulty: difficulty
        });
        setDriveUrl('');
      }
      setTitle('');
      setMessage('Resource submitted and queued for external AI Question Generation module.');
      await loadData();
    } catch (err) {
      setError(err.message);
    } finally {
      setSubmitting(false);
    }
  };

  const approveDraft = async (id) => {
    await api.patch(`/questions/${id}/approval?status=APPROVED`);
    setMessage('Question approved and added to the active Question Bank.');
    await loadData();
  };

  const deleteDraft = async (id) => {
    await api.delete(`/questions/${id}`);
    await loadData();
  };

  const saveEditedDraft = async (e) => {
    e.preventDefault();
    await api.put(`/questions/${editingDraft.id}`, editingDraft);
    setEditingDraft(null);
    await loadData();
  };

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="AI Integration Pipeline"
        title="AI Question Generator"
        description="Upload study materials or link Google Drive resources for the external Deep Learning engine, then review, edit, and approve generated MCQs."
      />

      <Scene3DBanner
        scene="admin-ai"
        badge="3D AI Neural Engine"
        title="Intelligent Question Generation"
        subtitle="Upload PDF/DOCX study materials or Google Drive links to synthesize difficulty-calibrated MCQs."
      />

      <TiltCard3D className="glass-3d p-4 flex items-center justify-between gap-4 text-xs text-ink-muted" maxTilt={3}>
        <div className="flex items-start gap-3">
          <Code2 className="w-5 h-5 text-accent shrink-0 mt-0.5" />
          <div>
            <p className="font-semibold text-sm text-ink">External AI Module Integration Point</p>
            <p className="mt-1 leading-relaxed">
              Outbound jobs dispatch to <code>AI_ENGINE_BASE_URL</code> when configured. Generated questions received via{' '}
              <code>POST /api/integration/ai/question-generation/callback</code> are staged below for officer review before entering active examinations.
            </p>
          </div>
        </div>
        <div className="hidden md:block w-20 h-20 shrink-0">
          <Suspense fallback={null}>
            <FeatureScene3D variant="ai-brain" className="w-20 h-20" />
          </Suspense>
        </div>
      </TiltCard3D>

      {error && <div className="enterprise-card p-3 text-xs text-danger border-danger">{error}</div>}
      {message && <div className="enterprise-card p-3 text-xs text-success border-emerald-300">{message}</div>}

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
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
                PDF / DOCX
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
              placeholder="e.g., Operating Systems Placement Notes"
              className="enterprise-input mt-1"
            />
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <div>
              <label className="text-xs font-medium text-ink-muted">Subject *</label>
              <input required value={subject} onChange={(e) => setSubject(e.target.value)} className="enterprise-input mt-1" />
            </div>
            <div>
              <label className="text-xs font-medium text-ink-muted">Quantity *</label>
              <input type="number" min="1" max="100" required value={quantity} onChange={(e) => setQuantity(e.target.value)} className="enterprise-input mt-1" />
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
            <div>
              <label className="text-xs font-medium text-ink-muted">Upload Document (PDF, DOC, DOCX) *</label>
              <input
                type="file"
                accept=".pdf,.doc,.docx"
                onChange={(e) => setFile(e.target.files?.[0])}
                className="enterprise-input mt-1 text-xs"
              />
            </div>
          ) : (
            <div>
              <label className="text-xs font-medium text-ink-muted">Google Drive Share URL *</label>
              <input
                type="url"
                required
                value={driveUrl}
                onChange={(e) => setDriveUrl(e.target.value)}
                placeholder="https://drive.google.com/file/d/..."
                className="enterprise-input mt-1"
              />
            </div>
          )}

          <button type="submit" disabled={submitting} className="btn-primary w-full">
            {mode === 'FILE' ? <FileUp className="w-4 h-4" /> : <LinkIcon className="w-4 h-4" />}
            {submitting ? 'Submitting...' : 'Queue AI Question Generation Job'}
          </button>
        </form>

        <div className="enterprise-card overflow-hidden">
          <div className="px-5 py-3.5 border-b border-border">
            <h3 className="font-semibold text-sm text-ink">Submitted Material Jobs ({jobs.length})</h3>
          </div>
          <div className="divide-y divide-border max-h-[360px] overflow-y-auto">
            {loading ? (
              <p className="p-5 text-sm text-ink-muted">Loading jobs...</p>
            ) : jobs.length === 0 ? (
              <p className="p-5 text-sm text-ink-muted">No study materials submitted yet.</p>
            ) : (
              jobs.map((job) => (
                <div key={job.id} className="p-4 flex items-start justify-between gap-3">
                  <div>
                    <p className="font-medium text-sm text-ink">{job.title}</p>
                    <p className="text-xs text-ink-muted">
                      {job.subject} &bull; {job.sourceType} &bull; {job.requestedQuantity} Qs ({job.targetDifficulty})
                    </p>
                    <p className="text-[11px] font-mono text-ink-muted mt-0.5">Ref: {job.externalJobReference}</p>
                  </div>
                  <StatusBadge status={job.aiJobStatus} />
                </div>
              ))
            )}
          </div>
        </div>
      </div>

      <div className="enterprise-card overflow-hidden">
        <div className="px-5 py-3.5 border-b border-border">
          <h3 className="font-semibold text-sm text-ink">AI-Generated Draft Questions Pending Approval ({drafts.length})</h3>
          <p className="text-xs text-ink-muted">Preview, edit, or delete drafts before approving them into the official Question Bank.</p>
        </div>
        <div className="divide-y divide-border">
          {drafts.length === 0 ? (
            <p className="p-6 text-sm text-ink-muted">
              No pending AI drafts. New questions pushed to <code>/api/integration/ai/question-generation/callback</code> appear here automatically.
            </p>
          ) : (
            drafts.map((q) => (
              <div key={q.id} className="p-5 space-y-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div className="flex items-center gap-2 text-xs">
                    <span className="font-medium text-ink">{q.subject} &bull; {q.topic}</span>
                    <StatusBadge status={q.difficulty} />
                    <StatusBadge status="PENDING_REVIEW" label="DRAFT" />
                  </div>
                  <div className="flex items-center gap-2">
                    <button type="button" onClick={() => setEditingDraft(q)} className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]">
                      <Edit3 className="w-3.5 h-3.5" /> Edit
                    </button>
                    <button type="button" onClick={() => approveDraft(q.id)} className="btn-primary text-xs py-1 px-2.5 min-h-[30px]">
                      <CheckCircle2 className="w-3.5 h-3.5" /> Approve to Bank
                    </button>
                    <button type="button" onClick={() => deleteDraft(q.id)} className="p-1.5 rounded hover:bg-surface-alt">
                      <Trash2 className="w-4 h-4 text-danger" />
                    </button>
                  </div>
                </div>
                <p className="text-sm font-medium text-ink">{q.questionText}</p>
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-2 text-xs">
                  {q.options.map((o) => (
                    <div
                      key={o.optionLabel}
                      className={`p-2 rounded border ${o.isCorrect ? 'border-emerald-300 bg-emerald-50/70 dark:bg-emerald-950/30 font-semibold' : 'border-border'}`}
                    >
                      {o.optionLabel}. {o.optionText}
                    </div>
                  ))}
                </div>
              </div>
            ))
          )}
        </div>
      </div>

      {editingDraft && (
        <div className="fixed inset-0 z-50 bg-black/50 flex items-center justify-center p-4">
          <div className="enterprise-card max-w-xl w-full p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-2">
              <h3 className="font-semibold text-base text-ink">Edit AI Draft Question</h3>
              <button type="button" onClick={() => setEditingDraft(null)}><X className="w-5 h-5" /></button>
            </div>
            <form onSubmit={saveEditedDraft} className="space-y-3 text-sm">
              <div>
                <label className="text-xs font-medium text-ink-muted">Question Text</label>
                <textarea
                  rows={3}
                  value={editingDraft.questionText}
                  onChange={(e) => setEditingDraft({ ...editingDraft, questionText: e.target.value })}
                  className="enterprise-input mt-1"
                />
              </div>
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
              <div className="flex justify-end gap-2 pt-2">
                <button type="button" onClick={() => setEditingDraft(null)} className="btn-secondary">Cancel</button>
                <button type="submit" className="btn-primary">Save Draft</button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
