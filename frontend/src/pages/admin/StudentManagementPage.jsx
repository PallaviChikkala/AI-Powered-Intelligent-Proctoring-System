import React, { useEffect, useState } from 'react';
import {
  CheckCircle2,
  Edit3,
  Eye,
  Plus,
  Search,
  Trash2,
  Upload,
  UserCheck,
  UserX,
  X
} from 'lucide-react';
import { api } from '../../api/client';
import { usePortal } from '../../context/PortalContext';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import StatCard3D from '../../components/3d/StatCard3D';
import SectionReveal3D from '../../components/3d/SectionReveal3D';
import Scene3DBanner from '../../components/3d/Scene3DBanner';

const EMPTY_FORM = {
  studentCode: '',
  fullName: '',
  email: '',
  phone: '',
  department: 'Engineering',
  branch: 'Computer Science & Engineering',
  yearOfStudy: 4,
  cgpa: '8.50',
  active: true
};

export default function StudentManagementPage() {
  const { refreshStudents } = usePortal();
  const [students, setStudents] = useState([]);
  const [verifications, setVerifications] = useState([]);
  const [tab, setTab] = useState('directory');
  const [search, setSearch] = useState('');
  const [department, setDepartment] = useState('ALL');
  const [yearOfStudy, setYearOfStudy] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const [showFormModal, setShowFormModal] = useState(false);
  const [editingId, setEditingId] = useState(null);
  const [form, setForm] = useState(EMPTY_FORM);
  const [saving, setSaving] = useState(false);

  const [showCsvModal, setShowCsvModal] = useState(false);
  const [csvFile, setCsvFile] = useState(null);
  const [csvResult, setCsvResult] = useState(null);

  const [historyStudent, setHistoryStudent] = useState(null);
  const [historyRows, setHistoryRows] = useState([]);

  const loadData = async () => {
    setLoading(true);
    setError('');
    try {
      const params = {};
      if (search) params.search = search;
      if (department && department !== 'ALL') params.department = department;
      if (yearOfStudy) params.yearOfStudy = yearOfStudy;
      const [sRes, vRes] = await Promise.all([
        api.get('/students', { params }),
        api.get('/id-verification')
      ]);
      setStudents(sRes.data?.data || []);
      setVerifications(vRes.data?.data || []);
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadData();
  }, [department, yearOfStudy]);

  const handleSaveStudent = async (e) => {
    e.preventDefault();
    setSaving(true);
    setError('');
    try {
      const payload = {
        ...form,
        yearOfStudy: Number(form.yearOfStudy),
        cgpa: form.cgpa ? Number(form.cgpa) : null
      };
      if (editingId) {
        await api.put(`/students/${editingId}`, payload);
      } else {
        await api.post('/students', payload);
      }
      setShowFormModal(false);
      setEditingId(null);
      setForm(EMPTY_FORM);
      await loadData();
      refreshStudents();
    } catch (err) {
      setError(err.message);
    } finally {
      setSaving(false);
    }
  };

  const toggleActive = async (student) => {
    await api.patch(`/students/${student.id}/status?active=${!student.active}`);
    await loadData();
    refreshStudents();
  };

  const deleteStudent = async (id) => {
    if (!window.confirm('Remove this student record permanently?')) return;
    await api.delete(`/students/${id}`);
    await loadData();
    refreshStudents();
  };

  const openHistory = async (student) => {
    setHistoryStudent(student);
    const res = await api.get(`/students/${student.id}/history`);
    setHistoryRows(res.data?.data || []);
  };

  const handleCsvImport = async () => {
    if (!csvFile) return;
    const fd = new FormData();
    fd.append('file', csvFile);
    const res = await api.post('/students/import-csv', fd);
    setCsvResult(res.data?.data);
    await loadData();
    refreshStudents();
  };

  const reviewIdCard = async (verificationId, status) => {
    const remarks = window.prompt(`Optional remarks for marking ID as ${status}:`, '') || '';
    await api.patch(`/id-verification/${verificationId}/review`, {
      status,
      reviewerRemarks: remarks
    });
    await loadData();
    refreshStudents();
  };

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Candidate Registry"
        title="Student Management & ID Verification"
        description="Manage eligible placement candidates, import cohorts via CSV, and review submitted college ID cards."
        actions={
          <>
            <button type="button" onClick={() => { setCsvResult(null); setShowCsvModal(true); }} className="btn-secondary">
              <Upload className="w-3.5 h-3.5" /> CSV Import
            </button>
            <button
              type="button"
              onClick={() => { setEditingId(null); setForm(EMPTY_FORM); setShowFormModal(true); }}
              className="btn-primary"
            >
              <Plus className="w-3.5 h-3.5" /> Add Student
            </button>
          </>
        }
      />

      <Scene3DBanner
        scene="admin-students"
        badge="3D Cohort Directory"
        title="Student & ID Verification Hub"
        subtitle="Manage eligible placement candidates, CSV cohort imports, and college ID card approvals."
      />

      <SectionReveal3D className="grid grid-cols-2 lg:grid-cols-4 gap-4">
        <StatCard3D label="Total Students" value={students.length} icon={UserCheck} tone="text-primary bg-primary/10" />
        <StatCard3D label="Active Accounts" value={students.filter((s) => s.active).length} icon={CheckCircle2} tone="text-success bg-emerald-500/10" />
        <StatCard3D label="ID Submissions" value={verifications.length} icon={Eye} tone="text-secondary bg-secondary/10" />
        <StatCard3D label="Pending IDs" value={verifications.filter((v) => v.status === 'PENDING').length} icon={UserX} tone="text-warning bg-amber-500/10" />
      </SectionReveal3D>

      <div className="flex border-b border-border gap-5">
        <button
          type="button"
          onClick={() => setTab('directory')}
          className={`pb-2.5 text-xs sm:text-sm font-semibold border-b-2 transition ${
            tab === 'directory' ? 'border-accent text-accent' : 'border-transparent text-ink-muted hover:text-ink'
          }`}
        >
          Student Directory ({students.length})
        </button>
        <button
          type="button"
          onClick={() => setTab('verifications')}
          className={`pb-2.5 text-xs sm:text-sm font-semibold border-b-2 transition ${
            tab === 'verifications' ? 'border-accent text-accent' : 'border-transparent text-ink-muted hover:text-ink'
          }`}
        >
          ID Verification Queue ({verifications.filter((v) => v.status === 'PENDING').length} Pending)
        </button>
      </div>

      {error && <div className="enterprise-card p-3 text-xs text-danger border-danger">{error}</div>}

      {tab === 'directory' ? (
        <>
          <div className="enterprise-card p-3.5 flex flex-wrap gap-3 items-center">
            <div className="flex-1 min-w-[200px] flex gap-2">
              <input
                type="text"
                placeholder="Search by name, student ID, or email..."
                value={search}
                onChange={(e) => setSearch(e.target.value)}
                className="enterprise-input"
              />
              <button type="button" onClick={loadData} className="btn-secondary shrink-0">
                <Search className="w-3.5 h-3.5" /> Search
              </button>
            </div>
            <select
              value={department}
              onChange={(e) => setDepartment(e.target.value)}
              className="enterprise-input w-auto min-w-[155px]"
            >
              <option value="ALL">All Departments</option>
              <option value="Engineering">Engineering</option>
              <option value="Management">Management</option>
              <option value="Sciences">Sciences</option>
            </select>
            <select
              value={yearOfStudy}
              onChange={(e) => setYearOfStudy(e.target.value)}
              className="enterprise-input w-auto min-w-[140px]"
            >
              <option value="">All Academic Years</option>
              <option value="1">Year 1</option>
              <option value="2">Year 2</option>
              <option value="3">Year 3</option>
              <option value="4">Year 4</option>
            </select>
          </div>

          <div className="enterprise-table-wrap">
            <div className="overflow-x-auto">
              <table className="w-full text-sm text-left">
                <thead className="bg-surface-alt text-[11px] font-semibold uppercase tracking-wider text-ink-muted border-b border-border">
                  <tr>
                    <th className="px-4 py-3">Student ID</th>
                    <th className="px-4 py-3">Full Name &amp; Email</th>
                    <th className="px-4 py-3">Department / Branch</th>
                    <th className="px-4 py-3">Year / CGPA</th>
                    <th className="px-4 py-3">ID Status</th>
                    <th className="px-4 py-3">Account</th>
                    <th className="px-4 py-3 text-right">Actions</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-border">
                  {loading ? (
                    <tr><td colSpan={7} className="px-4 py-8 text-center text-ink-muted">Loading students...</td></tr>
                  ) : students.length === 0 ? (
                    <tr><td colSpan={7} className="px-4 py-8 text-center text-ink-muted">No matching students found.</td></tr>
                  ) : (
                    students.map((s) => (
                      <tr key={s.id} className="hover:bg-surface-alt/50">
                        <td className="px-4 py-3 font-mono text-xs font-semibold text-ink">{s.studentCode}</td>
                        <td className="px-4 py-3">
                          <p className="font-medium text-ink">{s.fullName}</p>
                          <p className="text-xs text-ink-muted">{s.email}</p>
                        </td>
                        <td className="px-4 py-3 text-xs">
                          <p className="font-medium text-ink">{s.department}</p>
                          <p className="text-ink-muted">{s.branch}</p>
                        </td>
                        <td className="px-4 py-3 text-xs tabular-nums">
                          Year {s.yearOfStudy} &bull; {s.cgpa ?? '—'}
                        </td>
                        <td className="px-4 py-3"><StatusBadge status={s.latestIdVerificationStatus} /></td>
                        <td className="px-4 py-3">
                          <StatusBadge status={s.active ? 'ACTIVE' : 'REJECTED'} label={s.active ? 'ACTIVE' : 'INACTIVE'} />
                        </td>
                        <td className="px-4 py-3 text-right">
                          <div className="inline-flex items-center gap-1">
                            <button type="button" title="View Exam History" onClick={() => openHistory(s)} className="p-1.5 rounded hover:bg-surface-alt">
                              <Eye className="w-4 h-4 text-accent" />
                            </button>
                            <button
                              type="button"
                              title="Edit Student"
                              onClick={() => {
                                setEditingId(s.id);
                                setForm({
                                  studentCode: s.studentCode,
                                  fullName: s.fullName,
                                  email: s.email,
                                  phone: s.phone || '',
                                  department: s.department,
                                  branch: s.branch,
                                  yearOfStudy: s.yearOfStudy,
                                  cgpa: s.cgpa ?? '',
                                  active: s.active
                                });
                                setShowFormModal(true);
                              }}
                              className="p-1.5 rounded hover:bg-surface-alt"
                            >
                              <Edit3 className="w-4 h-4 text-ink" />
                            </button>
                            <button type="button" title={s.active ? 'Deactivate' : 'Activate'} onClick={() => toggleActive(s)} className="p-1.5 rounded hover:bg-surface-alt">
                              {s.active ? <UserX className="w-4 h-4 text-warning" /> : <UserCheck className="w-4 h-4 text-success" />}
                            </button>
                            <button type="button" title="Delete" onClick={() => deleteStudent(s.id)} className="p-1.5 rounded hover:bg-surface-alt">
                              <Trash2 className="w-4 h-4 text-danger" />
                            </button>
                          </div>
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
          </div>
        </>
      ) : (
        <div className="enterprise-table-wrap">
          <div className="overflow-x-auto">
            <table className="w-full text-sm text-left">
              <thead className="bg-surface-alt text-[11px] font-semibold uppercase tracking-wider text-ink-muted border-b border-border">
                <tr>
                  <th className="px-4 py-3">Student</th>
                  <th className="px-4 py-3">ID Card Image</th>
                  <th className="px-4 py-3">Method</th>
                  <th className="px-4 py-3">AI OCR Info</th>
                  <th className="px-4 py-3">Status</th>
                  <th className="px-4 py-3 text-right">Decision</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-border">
                {verifications.length === 0 ? (
                  <tr><td colSpan={6} className="px-4 py-8 text-center text-ink-muted">No ID verification submissions yet.</td></tr>
                ) : (
                  verifications.map((v) => (
                    <tr key={v.id} className="hover:bg-surface-alt/50">
                      <td className="px-4 py-3">
                        <p className="font-medium text-ink">{v.studentName}</p>
                        <p className="text-xs text-ink-muted">{v.studentCode} &bull; {v.department}</p>
                      </td>
                      <td className="px-4 py-3">
                        <a href={v.idCardImageUrl} target="_blank" rel="noreferrer" className="text-xs font-semibold text-accent hover:underline">
                          View ID Image
                        </a>
                      </td>
                      <td className="px-4 py-3 text-xs">{v.captureMethod}</td>
                      <td className="px-4 py-3 text-xs text-ink-muted">
                        {v.aiConfidenceScore ? `${v.aiConfidenceScore}% (${v.aiExtractedCode || 'N/A'})` : 'Awaiting OCR / Manual'}
                      </td>
                      <td className="px-4 py-3"><StatusBadge status={v.status} /></td>
                      <td className="px-4 py-3 text-right space-x-2">
                        <button type="button" onClick={() => reviewIdCard(v.id, 'VERIFIED')} className="btn-primary text-xs py-1 px-2.5 min-h-[30px]">
                          <CheckCircle2 className="w-3.5 h-3.5" /> Approve
                        </button>
                        <button type="button" onClick={() => reviewIdCard(v.id, 'REJECTED')} className="btn-secondary text-xs py-1 px-2.5 min-h-[30px] text-danger">
                          Reject
                        </button>
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {showFormModal && (
        <div className="fixed inset-0 z-50 bg-black/50 flex items-center justify-center p-4">
          <div className="enterprise-card max-w-lg w-full p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-3">
              <h3 className="font-semibold text-base text-ink">{editingId ? 'Edit Student Record' : 'Register New Student'}</h3>
              <button type="button" onClick={() => setShowFormModal(false)}><X className="w-5 h-5" /></button>
            </div>
            <form onSubmit={handleSaveStudent} className="space-y-3 text-sm">
              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="text-xs font-medium text-ink-muted">Student Code *</label>
                  <input required value={form.studentCode} onChange={(e) => setForm({ ...form, studentCode: e.target.value })} className="enterprise-input mt-1" />
                </div>
                <div>
                  <label className="text-xs font-medium text-ink-muted">Full Name *</label>
                  <input required value={form.fullName} onChange={(e) => setForm({ ...form, fullName: e.target.value })} className="enterprise-input mt-1" />
                </div>
              </div>
              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="text-xs font-medium text-ink-muted">Email *</label>
                  <input type="email" required value={form.email} onChange={(e) => setForm({ ...form, email: e.target.value })} className="enterprise-input mt-1" />
                </div>
                <div>
                  <label className="text-xs font-medium text-ink-muted">Phone</label>
                  <input value={form.phone} onChange={(e) => setForm({ ...form, phone: e.target.value })} className="enterprise-input mt-1" />
                </div>
              </div>
              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="text-xs font-medium text-ink-muted">Department *</label>
                  <input required value={form.department} onChange={(e) => setForm({ ...form, department: e.target.value })} className="enterprise-input mt-1" />
                </div>
                <div>
                  <label className="text-xs font-medium text-ink-muted">Branch *</label>
                  <input required value={form.branch} onChange={(e) => setForm({ ...form, branch: e.target.value })} className="enterprise-input mt-1" />
                </div>
              </div>
              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="text-xs font-medium text-ink-muted">Year of Study *</label>
                  <input type="number" min="1" max="6" required value={form.yearOfStudy} onChange={(e) => setForm({ ...form, yearOfStudy: e.target.value })} className="enterprise-input mt-1" />
                </div>
                <div>
                  <label className="text-xs font-medium text-ink-muted">CGPA</label>
                  <input type="number" step="0.01" min="0" max="10" value={form.cgpa} onChange={(e) => setForm({ ...form, cgpa: e.target.value })} className="enterprise-input mt-1" />
                </div>
              </div>
              <div className="flex justify-end gap-2 pt-3">
                <button type="button" onClick={() => setShowFormModal(false)} className="btn-secondary">Cancel</button>
                <button type="submit" disabled={saving} className="btn-primary">{saving ? 'Saving...' : 'Save Student'}</button>
              </div>
            </form>
          </div>
        </div>
      )}

      {showCsvModal && (
        <div className="fixed inset-0 z-50 bg-black/50 flex items-center justify-center p-4">
          <div className="enterprise-card max-w-md w-full p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-3">
              <h3 className="font-semibold text-base text-ink">CSV Bulk Student Import</h3>
              <button type="button" onClick={() => setShowCsvModal(false)}><X className="w-5 h-5" /></button>
            </div>
            <p className="text-xs text-ink-muted">
              Columns: <code>studentCode,fullName,email,department,branch,yearOfStudy,phone,cgpa</code>
            </p>
            <input type="file" accept=".csv,text/csv" onChange={(e) => setCsvFile(e.target.files?.[0])} className="enterprise-input text-xs" />
            {csvResult && (
              <div className="p-3 rounded bg-surface-alt border border-border text-xs space-y-1">
                <p className="font-semibold text-ink">Imported: {csvResult.importedCount} &bull; Skipped: {csvResult.skippedCount}</p>
                {csvResult.errors?.slice(0, 3).map((err, i) => <p key={i} className="text-danger">{err}</p>)}
              </div>
            )}
            <div className="flex justify-end gap-2">
              <button type="button" onClick={() => setShowCsvModal(false)} className="btn-secondary">Close</button>
              <button type="button" disabled={!csvFile} onClick={handleCsvImport} className="btn-primary">Upload &amp; Import</button>
            </div>
          </div>
        </div>
      )}

      {historyStudent && (
        <div className="fixed inset-0 z-50 bg-black/50 flex items-center justify-center p-4">
          <div className="enterprise-card max-w-2xl w-full p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-3">
              <h3 className="font-semibold text-base text-ink">
                Examination History — {historyStudent.fullName} ({historyStudent.studentCode})
              </h3>
              <button type="button" onClick={() => setHistoryStudent(null)}><X className="w-5 h-5" /></button>
            </div>
            <div className="max-h-80 overflow-y-auto">
              {historyRows.length === 0 ? (
                <p className="text-sm text-ink-muted py-4">No examination attempts recorded for this student.</p>
              ) : (
                <table className="w-full text-xs text-left">
                  <thead className="bg-surface-alt border-b border-border">
                    <tr>
                      <th className="p-2.5">Exam</th>
                      <th className="p-2.5">Status</th>
                      <th className="p-2.5">Alerts</th>
                      <th className="p-2.5">Risk</th>
                      <th className="p-2.5">Started</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-border">
                    {historyRows.map((h) => (
                      <tr key={h.attemptId}>
                        <td className="p-2.5 font-medium">{h.examCode} — {h.examinationTitle}</td>
                        <td className="p-2.5"><StatusBadge status={h.status} /></td>
                        <td className="p-2.5 tabular-nums">{h.violationCount}</td>
                        <td className="p-2.5"><StatusBadge status={h.riskLevel} /></td>
                        <td className="p-2.5 tabular-nums">{new Date(h.startedAt).toLocaleString()}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              )}
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
