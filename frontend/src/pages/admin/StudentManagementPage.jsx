import React, { useRef, useState } from 'react';
import {
  AlertTriangle,
  CheckCircle2,
  FileSpreadsheet,
  Lock,
  RotateCcw,
  ShieldAlert,
  Upload,
  UserCheck,
  X
} from 'lucide-react';
import { api } from '../../api/client';
import { usePortal } from '../../context/PortalContext';
import PageHeader from '../../components/PageHeader';
import StatCard from '../../components/StatCard';
import StudentPhotoManagementCard from '../../components/admin/StudentPhotoManagementCard';

export default function StudentManagementPage() {
  const { refreshStudents } = usePortal();
  const fileInputRef = useRef(null);

  // Scoped unlock token kept ONLY in memory (re-locks on page leave or browser refresh)
  const [unlockToken, setUnlockToken] = useState('');
  const [passwordInput, setPasswordInput] = useState('');
  const [unlockError, setUnlockError] = useState('');
  const [unlocking, setUnlocking] = useState(false);

  // Minimal Master Sheet status (NO individual student rows or details)
  const [status, setStatus] = useState({
    configured: false,
    status: 'NOT_CONFIGURED',
    activeFilename: null,
    lastUpdatedAt: null,
    totalRows: 0,
    validRows: 0,
    invalidRows: 0,
    duplicateRows: 0,
    authorizedStudents: 0
  });
  const [loading, setLoading] = useState(false);
  const [uploading, setUploading] = useState(false);
  const [uploadProgress, setUploadProgress] = useState(0);
  const [banner, setBanner] = useState('');
  const [error, setError] = useState('');

  // Reset Master Sheet modal (warning -> password -> final confirmation)
  const [resetOpen, setResetOpen] = useState(false);
  const [resetStep, setResetStep] = useState(1); // 1 = warning, 2 = password + final confirm
  const [resetPassword, setResetPassword] = useState('');
  const [resetConfirmChecked, setResetConfirmChecked] = useState(false);
  const [resetError, setResetError] = useState('');
  const [resetting, setResetting] = useState(false);

  const authHeaders = (tokenOverride) => ({
    headers: { 'X-Master-Sheet-Token': tokenOverride || unlockToken }
  });

  const loadStatus = async (tokenOverride) => {
    setLoading(true);
    setError('');
    try {
      const res = await api.get('/master-sheets/status', authHeaders(tokenOverride));
      const d = res.data?.data || {};
      setStatus({
        configured: Boolean(d.configured),
        status: d.status || 'NOT_CONFIGURED',
        activeFilename: d.activeFilename || null,
        lastUpdatedAt: d.lastUpdatedAt || null,
        totalRows: d.totalRows ?? 0,
        validRows: d.validRows ?? 0,
        invalidRows: d.invalidRows ?? 0,
        duplicateRows: d.duplicateRows ?? 0,
        authorizedStudents: d.authorizedStudents ?? 0
      });
    } catch (err) {
      const msg = String(err.message || '');
      if (msg.toLowerCase().includes('locked') || msg.toLowerCase().includes('expired')) {
        setUnlockToken('');
        setUnlockError('Your session expired. Please enter your officer password again.');
      } else {
        setError(msg || 'Unable to load Master Sheet status.');
      }
    } finally {
      setLoading(false);
    }
  };

  const handleUnlock = async (e) => {
    e.preventDefault();
    if (!passwordInput.trim() || unlocking) return;
    setUnlocking(true);
    setUnlockError('');
    try {
      const res = await api.post('/master-sheets/unlock', { password: passwordInput });
      const token = res.data?.data?.accessToken;
      if (!token) throw new Error('Unable to unlock Master Sheet session.');
      setUnlockToken(token);
      setPasswordInput('');
      await loadStatus(token);
    } catch (err) {
      setUnlockError(err.message || 'Incorrect password. Access denied.');
    } finally {
      setUnlocking(false);
    }
  };

  const handleExcelSelected = async (e) => {
    const file = e.target.files?.[0];
    if (fileInputRef.current) fileInputRef.current.value = '';
    if (!file) return;

    setUploading(true);
    setUploadProgress(10);
    setError('');
    setBanner('');
    try {
      const fd = new FormData();
      fd.append('file', file);
      fd.append('batchName', file.name.replace(/\.(xlsx|xls)$/i, ''));
      fd.append('activateImmediately', 'true');
      fd.append('idempotencyKey', `${file.name}_${file.size}_${file.lastModified}_${Date.now()}`);

      const upRes = await api.post('/master-sheets/upload-async', fd, authHeaders());
      const jobId = upRes.data?.data?.jobId;
      if (!jobId) throw new Error('Server could not start Excel import.');

      // Poll internally — never expose job IDs, batch IDs, or staging state to officer
      let completed = null;
      for (let i = 0; i < 180; i++) {
        await new Promise((r) => setTimeout(r, 800));
        const stRes = await api.get(`/master-sheets/jobs/${jobId}`);
        const job = stRes.data?.data;
        if (job) setUploadProgress(Math.min(99, Math.max(15, job.progressPercent || 20)));
        if (job?.status === 'FAILED' || job?.processingStage === 'FAILED') {
          throw new Error(job.errorMessage || 'Failed to process Excel file.');
        }
        if (job && job.status !== 'PROCESSING' && job.processingStage !== 'PROVISIONING_ACCOUNTS' && job.processingStage !== 'ACTIVATING') {
          completed = job;
          break;
        }
      }
      if (!completed) {
        throw new Error('Upload is taking longer than expected. Please refresh shortly to check status.');
      }

      setUploadProgress(100);
      await loadStatus();
      await refreshStudents();

      const skipped = (completed.invalidRows || 0) + (completed.duplicateRows || 0);
      setBanner(
        skipped > 0
          ? `Master Sheet updated: ${completed.savedRows} of ${completed.totalRows} student(s) imported and eligible (${completed.invalidRows || 0} invalid, ${completed.duplicateRows || 0} duplicate skipped).`
          : `Master Sheet updated successfully: all ${completed.savedRows} student(s) imported and eligible.`
      );
    } catch (err) {
      setError(err.message || 'Failed to upload Master Sheet.');
    } finally {
      setUploading(false);
      setUploadProgress(0);
    }
  };

  const openResetModal = () => {
    setResetStep(1);
    setResetPassword('');
    setResetConfirmChecked(false);
    setResetError('');
    setResetOpen(true);
  };

  const handleConfirmReset = async (e) => {
    e.preventDefault();
    if (!resetConfirmChecked) {
      setResetError('Please confirm that you want to revoke all active student login access.');
      return;
    }
    if (!resetPassword.trim()) {
      setResetError('Enter your officer account password to confirm reset.');
      return;
    }
    setResetting(true);
    setResetError('');
    setError('');
    setBanner('');
    try {
      await api.post(
        '/master-sheets/reset',
        { password: resetPassword, confirmReset: true },
        authHeaders()
      );
      setResetOpen(false);
      setResetPassword('');
      setResetConfirmChecked(false);
      await loadStatus();
      await refreshStudents();
      setBanner(
        'Master Sheet reset successfully. All active student logins have been revoked. Historical examination records remain preserved.'
      );
    } catch (err) {
      setResetError(err.message || 'Reset failed. No changes were applied.');
    } finally {
      setResetting(false);
    }
  };

  // Password Gate
  if (!unlockToken) {
    return (
      <div className="min-h-[70vh] flex items-center justify-center p-4">
        <div className="enterprise-card max-w-md w-full p-6 sm:p-8 space-y-5">
          <div className="flex items-center gap-3 border-b border-border pb-4">
            <div className="w-10 h-10 rounded-xl bg-primary/10 text-primary flex items-center justify-center shrink-0">
              <Lock className="w-5 h-5" />
            </div>
            <div>
              <h1 className="text-lg font-bold text-ink">Master Sheet Management</h1>
              <p className="text-xs text-ink-muted">Enter your Placement Officer password to continue</p>
            </div>
          </div>

          {unlockError && (
            <div className="p-3 rounded-lg border border-danger/50 bg-red-500/10 text-xs text-danger">
              {unlockError}
            </div>
          )}

          <form onSubmit={handleUnlock} className="space-y-4">
            <div>
              <label className="text-xs font-medium text-ink-muted">Officer Account Password</label>
              <input
                type="password"
                autoFocus
                required
                value={passwordInput}
                onChange={(e) => setPasswordInput(e.target.value)}
                placeholder="Enter your password"
                className="enterprise-input mt-1"
              />
            </div>
            <button type="submit" disabled={unlocking} className="btn-primary w-full py-2.5">
              {unlocking ? 'Verifying...' : 'Unlock Master Sheet'}
            </button>
          </form>

          <p className="text-[11px] text-ink-muted text-center">
            Password verification is required each time you open this page.
          </p>
        </div>
      </div>
    );
  }

  // Centered, balanced responsive Student Eligibility Register view — NO student table or individual details
  return (
    <div className="w-full max-w-7xl mx-auto space-y-6">
      <PageHeader
        eyebrow="Access Control"
        title="Master Sheet Management"
        description="Upload an Excel Master Sheet to authorize eligible students, or reset the active sheet to revoke student login access."
      />

      <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
        <StatCard
          label="Current Status"
          value={loading ? '...' : status.configured ? 'Active' : 'Not Configured'}
          icon={FileSpreadsheet}
          tone={status.configured ? 'text-success bg-emerald-500/10' : 'text-warning bg-amber-500/10'}
        />
        <StatCard
          label="Eligible Students"
          value={loading ? '...' : status.authorizedStudents}
          icon={UserCheck}
          tone="text-primary bg-primary/10"
        />
      </div>

      {uploading && (
        <div className="enterprise-card p-4 space-y-2 text-xs">
          <div className="flex items-center justify-between">
            <span className="font-semibold text-ink">Processing and saving Master Sheet...</span>
            <span className="tabular-nums text-ink-muted">{uploadProgress}%</span>
          </div>
          <div className="w-full h-2 bg-border rounded-full overflow-hidden">
            <div className="h-full bg-accent transition-all duration-300" style={{ width: `${uploadProgress}%` }} />
          </div>
        </div>
      )}

      {banner && (
        <div className="enterprise-card p-3.5 text-xs text-success border-emerald-500/40 bg-emerald-500/10 flex items-center justify-between gap-2">
          <span className="inline-flex items-center gap-2">
            <CheckCircle2 className="w-4 h-4 shrink-0" /> {banner}
          </span>
          <button type="button" onClick={() => setBanner('')}><X className="w-3.5 h-3.5" /></button>
        </div>
      )}

      {error && (
        <div className="enterprise-card p-3.5 text-xs text-danger border-danger/50 bg-red-500/10 flex items-center justify-between gap-2">
          <span>{error}</span>
          <button type="button" onClick={() => setError('')}><X className="w-3.5 h-3.5" /></button>
        </div>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6 items-start">
      <div className="enterprise-card p-6 sm:p-8 space-y-6">
        <div className="flex flex-col lg:flex-row lg:items-center lg:justify-between gap-5">
          <div className="space-y-1 text-xs text-ink-muted">
            <p className="text-base font-semibold text-ink">Master Sheet Controls</p>
            {status.configured ? (
              <p>
                Active file: <strong className="text-ink">{status.activeFilename}</strong>
                {status.lastUpdatedAt ? ` • Last updated ${new Date(status.lastUpdatedAt).toLocaleString()}` : ''}
                {(status.invalidRows > 0 || status.duplicateRows > 0)
                  ? ` • ${status.invalidRows} invalid, ${status.duplicateRows} duplicate skipped`
                  : ''}
              </p>
            ) : (
              <p>No Master Sheet is currently active. No students can sign in until you upload one.</p>
            )}
          </div>

          <input
            ref={fileInputRef}
            type="file"
            accept=".xlsx,.xls,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet,application/vnd.ms-excel"
            onChange={handleExcelSelected}
            className="hidden"
          />

          <div className="flex flex-wrap items-center gap-3 shrink-0">
            <button
              type="button"
              disabled={uploading || resetting}
              onClick={() => fileInputRef.current?.click()}
              className="btn-primary px-5 py-2.5"
            >
              <Upload className="w-4 h-4" />
              {uploading ? `Uploading (${uploadProgress}%)...` : 'Upload Master Sheet'}
            </button>

            <button
              type="button"
              disabled={uploading || resetting || !status.configured}
              onClick={openResetModal}
              className="inline-flex items-center gap-2 px-5 py-2.5 rounded-lg border border-red-500/60 bg-red-500/10 text-danger text-sm font-semibold hover:bg-red-500/20 disabled:opacity-45 disabled:cursor-not-allowed transition"
            >
              <RotateCcw className="w-4 h-4" />
              Reset Master Sheet
            </button>
          </div>
        </div>

        <p className="text-xs text-ink-muted leading-relaxed border-t border-border pt-4">
          Excel files must contain <strong>Name</strong>, <strong>Roll Number</strong>, and <strong>Email</strong> columns (in any order). All additional columns (including <strong>Registration Number</strong> and custom columns) are preserved automatically. Historical examination records are never deleted by uploading or resetting the Master Sheet.
        </p>
      </div>

      {/* Student Photo Management Card — placed directly inside Officer Portal → Master Sheet page */}
      <StudentPhotoManagementCard
        unlockToken={unlockToken}
        masterSheetConfigured={status.configured}
        onSessionExpired={() => {
          setUnlockToken('');
          setUnlockError('Your session expired. Please enter your officer password again.');
        }}
      />
      </div>

      {/* Reset Student Eligibility Register Confirmation Modal */}
      {resetOpen && (
        <div className="fixed inset-0 z-50 bg-black/60 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="enterprise-card max-w-md w-full p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-3">
              <h3 className="font-bold text-base text-danger flex items-center gap-2">
                <ShieldAlert className="w-5 h-5" /> Reset Master Sheet
              </h3>
              <button type="button" disabled={resetting} onClick={() => setResetOpen(false)}>
                <X className="w-5 h-5" />
              </button>
            </div>

            {resetStep === 1 ? (
              <div className="space-y-4 text-xs">
                <div className="p-3.5 rounded-lg border border-amber-500/50 bg-amber-500/10 text-amber-900 dark:text-amber-200 space-y-2">
                  <p className="font-semibold flex items-center gap-1.5">
                    <AlertTriangle className="w-4 h-4 shrink-0" /> Warning: This disables all student access
                  </p>
                  <ul className="list-disc pl-4 space-y-1">
                    <li>The currently active Master Sheet will be deactivated.</li>
                    <li>All <strong>{status.authorizedStudents}</strong> eligible students will lose login access immediately.</li>
                    <li>Existing student sessions and protected student API access will be rejected.</li>
                    <li>No students will be able to sign in until a new Master Sheet is uploaded.</li>
                  </ul>
                </div>
                <p className="text-ink-muted">
                  Historical examination attempts, answers, results, incidents, and evidence will remain completely preserved and accessible to officers.
                </p>
                <div className="flex justify-end gap-2 pt-2">
                  <button type="button" onClick={() => setResetOpen(false)} className="btn-secondary">Cancel</button>
                  <button
                    type="button"
                    onClick={() => setResetStep(2)}
                    className="px-4 py-2 rounded-lg bg-red-600 hover:bg-red-700 text-white text-xs font-semibold transition"
                  >
                    Continue to Confirm
                  </button>
                </div>
              </div>
            ) : (
              <form onSubmit={handleConfirmReset} className="space-y-4 text-xs">
                <p className="text-ink-muted">
                  Enter your Placement Officer password and check the confirmation box to complete the reset.
                </p>
                <div>
                  <label className="font-semibold text-ink">Officer Account Password *</label>
                  <input
                    type="password"
                    autoFocus
                    required
                    disabled={resetting}
                    value={resetPassword}
                    onChange={(e) => setResetPassword(e.target.value)}
                    placeholder="Enter your password"
                    className="enterprise-input mt-1"
                  />
                </div>
                <label className="flex items-start gap-2 cursor-pointer text-ink">
                  <input
                    type="checkbox"
                    disabled={resetting}
                    checked={resetConfirmChecked}
                    onChange={(e) => setResetConfirmChecked(e.target.checked)}
                    className="mt-0.5"
                  />
                  <span>I understand this will immediately revoke login access for all currently eligible students until a new Master Sheet is uploaded.</span>
                </label>

                {resetError && (
                  <div className="p-3 rounded-lg border border-danger/50 bg-red-500/10 text-danger">
                    {resetError}
                  </div>
                )}

                <div className="flex justify-end gap-2 pt-2">
                  <button type="button" disabled={resetting} onClick={() => setResetOpen(false)} className="btn-secondary">
                    Cancel
                  </button>
                  <button
                    type="submit"
                    disabled={resetting}
                    className="px-4 py-2 rounded-lg bg-red-600 hover:bg-red-700 text-white text-xs font-semibold disabled:opacity-50 transition"
                  >
                    {resetting ? 'Resetting...' : 'Confirm Reset Master Sheet'}
                  </button>
                </div>
              </form>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
