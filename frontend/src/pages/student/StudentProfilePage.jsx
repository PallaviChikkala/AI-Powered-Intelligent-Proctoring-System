import React, { useEffect, useState } from 'react';
import { Camera, CheckCircle2, CreditCard, GraduationCap, ShieldCheck, Upload } from 'lucide-react';
import { api } from '../../api/client';
import { usePortal } from '../../context/PortalContext';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import TiltCard3D from '../../components/3d/TiltCard3D';
import SectionReveal3D from '../../components/3d/SectionReveal3D';
import Scene3DBanner from '../../components/3d/Scene3DBanner';

export default function StudentProfilePage() {
  const { activeStudent, selectedStudentId, refreshStudents } = usePortal();
  const [verification, setVerification] = useState(null);
  const [file, setFile] = useState(null);
  const [preview, setPreview] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [message, setMessage] = useState('');

  useEffect(() => {
    if (!selectedStudentId) return;
    api
      .get(`/id-verification/student/${selectedStudentId}/latest`)
      .then((res) => setVerification(res.data?.data))
      .catch(() => {});
  }, [selectedStudentId]);

  const handleUpload = async () => {
    if (!file) return;
    setSubmitting(true);
    setMessage('');
    try {
      const formData = new FormData();
      formData.append('file', file);
      formData.append('captureMethod', 'UPLOAD');
      const res = await api.post(`/id-verification/student/${selectedStudentId}`, formData);
      setVerification(res.data?.data);
      setFile(null);
      setMessage('College ID card uploaded and queued for verification.');
      refreshStudents();
    } catch (err) {
      setMessage(err.message);
    } finally {
      setSubmitting(false);
    }
  };

  if (!activeStudent) {
    return <div className="enterprise-card p-6 text-sm text-ink-muted">Loading student profile...</div>;
  }

  const profileFields = [
    activeStudent.studentCode,
    activeStudent.fullName,
    activeStudent.email,
    activeStudent.phone,
    activeStudent.department,
    activeStudent.branch,
    activeStudent.yearOfStudy,
    activeStudent.cgpa,
    verification?.status === 'VERIFIED' || verification?.idCardImageUrl
  ];
  const completionPct = Math.round((profileFields.filter(Boolean).length / profileFields.length) * 100);

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Candidate Record"
        title="Student Profile & ID Verification"
        description="Academic cohort details registered with the University Training & Placement Cell."
      />

      <Scene3DBanner
        scene="student-profile"
        badge="3D Identity & Biometrics"
        title="Digital Student ID & Record"
        subtitle="Manage your verified academic profile and college ID card submission."
      />

      {/* 3D Profile Hero Card */}
      <SectionReveal3D>
        <TiltCard3D className="glass-3d p-5 sm:p-6 flex flex-col md:flex-row md:items-center justify-between gap-5" maxTilt={3}>
          <div className="flex items-center gap-4">
            <div className="w-16 h-16 rounded-2xl bg-primary text-white flex items-center justify-center text-xl font-bold shadow-lg icon-badge-3d shrink-0">
              <GraduationCap className="w-8 h-8" />
            </div>
            <div>
              <span className="font-mono text-xs font-semibold text-secondary">{activeStudent.studentCode}</span>
              <h3 className="text-xl font-bold text-ink">{activeStudent.fullName}</h3>
              <p className="text-xs text-ink-muted mt-0.5">
                {activeStudent.department} &bull; {activeStudent.branch} &bull; Year {activeStudent.yearOfStudy}
              </p>
            </div>
          </div>

          <div className="min-w-[220px] space-y-1.5">
            <div className="flex items-center justify-between text-xs">
              <span className="text-ink-muted font-medium">Profile Completion</span>
              <span className="font-bold text-secondary tabular-nums">{completionPct}%</span>
            </div>
            <div className="w-full h-2.5 rounded-full bg-surface-alt border border-border overflow-hidden">
              <div className="h-full bg-secondary transition-all duration-500" style={{ width: `${completionPct}%` }} />
            </div>
          </div>
        </TiltCard3D>
      </SectionReveal3D>

      <SectionReveal3D className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        <TiltCard3D className="p-5 sm:p-6 space-y-4" maxTilt={4}>
          <h3 className="text-sm font-semibold text-ink border-b border-border pb-2.5 flex items-center gap-2">
            <CheckCircle2 className="w-4 h-4 text-primary" />
            Academic Record
          </h3>
          <dl className="grid grid-cols-2 gap-4 text-sm">
            <div className="p-3 rounded-xl bg-surface-alt/60 border border-border">
              <dt className="text-[11px] text-ink-muted">Student ID</dt>
              <dd className="font-mono font-semibold text-ink mt-0.5">{activeStudent.studentCode}</dd>
            </div>
            <div className="p-3 rounded-xl bg-surface-alt/60 border border-border">
              <dt className="text-[11px] text-ink-muted">Full Name</dt>
              <dd className="font-semibold text-ink mt-0.5">{activeStudent.fullName}</dd>
            </div>
            <div className="p-3 rounded-xl bg-surface-alt/60 border border-border col-span-2 sm:col-span-1">
              <dt className="text-[11px] text-ink-muted">Institutional Email</dt>
              <dd className="font-medium break-all text-ink text-xs mt-0.5">{activeStudent.email}</dd>
            </div>
            <div className="p-3 rounded-xl bg-surface-alt/60 border border-border col-span-2 sm:col-span-1">
              <dt className="text-[11px] text-ink-muted">Phone</dt>
              <dd className="font-medium text-ink mt-0.5">{activeStudent.phone || '—'}</dd>
            </div>
            <div className="p-3 rounded-xl bg-surface-alt/60 border border-border">
              <dt className="text-[11px] text-ink-muted">Department</dt>
              <dd className="font-medium text-ink mt-0.5">{activeStudent.department}</dd>
            </div>
            <div className="p-3 rounded-xl bg-surface-alt/60 border border-border">
              <dt className="text-[11px] text-ink-muted">Branch</dt>
              <dd className="font-medium text-ink mt-0.5">{activeStudent.branch}</dd>
            </div>
            <div className="p-3 rounded-xl bg-surface-alt/60 border border-border">
              <dt className="text-[11px] text-ink-muted">Year of Study</dt>
              <dd className="font-medium text-ink mt-0.5">Year {activeStudent.yearOfStudy}</dd>
            </div>
            <div className="p-3 rounded-xl bg-surface-alt/60 border border-border">
              <dt className="text-[11px] text-ink-muted">CGPA</dt>
              <dd className="font-semibold tabular-nums text-ink mt-0.5">{activeStudent.cgpa ?? '—'}</dd>
            </div>
          </dl>
        </TiltCard3D>

        <TiltCard3D className="p-5 sm:p-6 space-y-4" maxTilt={4}>
          <div className="flex items-center justify-between border-b border-border pb-2.5">
            <h3 className="text-sm font-semibold text-ink flex items-center gap-2">
              <CreditCard className="w-4 h-4 text-secondary" />
              College ID Card Verification
            </h3>
            <StatusBadge status={verification?.status || 'NOT_SUBMITTED'} />
          </div>

          <div className="border border-border rounded-xl bg-surface-alt/80 p-3 flex items-center justify-center min-h-[175px] shadow-inner">
            {preview ? (
              <img src={preview} alt="Preview" className="max-h-44 object-contain rounded-lg shadow" />
            ) : verification?.idCardImageUrl ? (
              <img src={verification.idCardImageUrl} alt="Uploaded College ID" className="max-h-44 object-contain rounded-lg shadow" />
            ) : (
              <span className="text-xs text-ink-muted flex items-center gap-2">
                <Camera className="w-4 h-4" /> No college ID uploaded yet
              </span>
            )}
          </div>

          <div className="space-y-3">
            <input
              type="file"
              accept="image/png,image/jpeg,image/webp"
              onChange={(e) => {
                const f = e.target.files?.[0];
                if (f) {
                  setFile(f);
                  setPreview(URL.createObjectURL(f));
                }
              }}
              className="enterprise-input text-xs"
            />
            <button
              type="button"
              disabled={!file || submitting}
              onClick={handleUpload}
              className="btn-primary w-full"
            >
              <Upload className="w-4 h-4" />
              {submitting ? 'Submitting...' : verification ? 'Replace & Re-submit ID Card' : 'Submit ID for Verification'}
            </button>
            {message && (
              <p className="text-xs text-accent font-medium flex items-center gap-1.5">
                <ShieldCheck className="w-4 h-4 shrink-0" />
                {message}
              </p>
            )}
          </div>
        </TiltCard3D>
      </SectionReveal3D>
    </div>
  );
}
