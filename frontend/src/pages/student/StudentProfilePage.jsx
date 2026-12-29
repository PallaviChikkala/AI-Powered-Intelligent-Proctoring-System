import React from 'react';
import { CheckCircle2, GraduationCap } from 'lucide-react';
import { usePortal } from '../../context/PortalContext';
import PageHeader from '../../components/PageHeader';

export default function StudentProfilePage() {
  const { activeStudent } = usePortal();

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
    activeStudent.cgpa
  ];
  const completionPct = Math.round((profileFields.filter(Boolean).length / profileFields.length) * 100);

  return (
    <div className="space-y-6 max-w-5xl mx-auto">
      <PageHeader
        eyebrow="Candidate Record"
        title="Student Profile"
        description="Academic cohort details registered with Placement Administration."
      />

      {/* Profile Hero Card */}
      <div className="enterprise-card p-5 sm:p-6 flex flex-col md:flex-row md:items-center justify-between gap-5">
        <div className="flex items-center gap-4">
          <div className="w-16 h-16 rounded-2xl bg-primary text-white flex items-center justify-center text-xl font-bold shadow-lg shrink-0">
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
      </div>

      <div className="enterprise-card p-5 sm:p-6 space-y-4">
        <h3 className="text-sm font-semibold text-ink border-b border-border pb-2.5 flex items-center gap-2">
          <CheckCircle2 className="w-4 h-4 text-primary" />
          Academic Record
        </h3>
        <dl className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4 text-sm">
          <div className="p-3.5 rounded-xl bg-surface-alt/60 border border-border">
            <dt className="text-[11px] text-ink-muted">Student ID</dt>
            <dd className="font-mono font-semibold text-ink mt-0.5">{activeStudent.studentCode}</dd>
          </div>
          <div className="p-3.5 rounded-xl bg-surface-alt/60 border border-border">
            <dt className="text-[11px] text-ink-muted">Full Name</dt>
            <dd className="font-semibold text-ink mt-0.5">{activeStudent.fullName}</dd>
          </div>
          <div className="p-3.5 rounded-xl bg-surface-alt/60 border border-border sm:col-span-2">
            <dt className="text-[11px] text-ink-muted">Institutional Email</dt>
            <dd className="font-medium break-all text-ink text-xs mt-1">{activeStudent.email}</dd>
          </div>
          <div className="p-3.5 rounded-xl bg-surface-alt/60 border border-border">
            <dt className="text-[11px] text-ink-muted">Phone</dt>
            <dd className="font-medium text-ink mt-0.5">{activeStudent.phone || '—'}</dd>
          </div>
          <div className="p-3.5 rounded-xl bg-surface-alt/60 border border-border">
            <dt className="text-[11px] text-ink-muted">Department</dt>
            <dd className="font-medium text-ink mt-0.5">{activeStudent.department}</dd>
          </div>
          <div className="p-3.5 rounded-xl bg-surface-alt/60 border border-border">
            <dt className="text-[11px] text-ink-muted">Branch</dt>
            <dd className="font-medium text-ink mt-0.5">{activeStudent.branch}</dd>
          </div>
          <div className="p-3.5 rounded-xl bg-surface-alt/60 border border-border">
            <dt className="text-[11px] text-ink-muted">Year of Study</dt>
            <dd className="font-medium text-ink mt-0.5">Year {activeStudent.yearOfStudy}</dd>
          </div>
          <div className="p-3.5 rounded-xl bg-surface-alt/60 border border-border">
            <dt className="text-[11px] text-ink-muted">CGPA</dt>
            <dd className="font-semibold tabular-nums text-ink mt-0.5">{activeStudent.cgpa ?? '—'}</dd>
          </div>
        </dl>
      </div>
    </div>
  );
}
