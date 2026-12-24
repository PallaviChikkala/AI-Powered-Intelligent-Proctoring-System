import React, { Suspense, lazy, useEffect, useState } from 'react';
import { Activity, AlertTriangle, Camera, Eye, Image, Mic, Monitor, RefreshCw, ShieldAlert, X } from 'lucide-react';
import { api } from '../../api/client';
import { createProctoringSocket } from '../../api/websocket';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import TiltCard3D from '../../components/3d/TiltCard3D';
import Scene3DBanner from '../../components/3d/Scene3DBanner';

const FeatureScene3D = lazy(() => import('../../components/3d/FeatureScene3D'));

export default function LiveMonitoringPage() {
  const [sessions, setSessions] = useState([]);
  const [liveAlerts, setLiveAlerts] = useState([]);
  const [wsStatus, setWsStatus] = useState('CONNECTING');
  const [loading, setLoading] = useState(true);
  const [selectedDetail, setSelectedDetail] = useState(null);
  const [evidencePreview, setEvidencePreview] = useState(null);
  const [evidenceError, setEvidenceError] = useState('');

  const loadLiveSessions = () => {
    setLoading(true);
    api
      .get('/monitoring/live')
      .then((res) => setSessions(res.data?.data || []))
      .finally(() => setLoading(false));
  };

  useEffect(() => {
    loadLiveSessions();
    const disconnect = createProctoringSocket({
      onStatusChange: setWsStatus,
      onMonitoring: (update) => {
        setSessions((prev) => {
          const exists = prev.some((s) => s.attemptId === update.attemptId);
          if (update.attemptStatus !== 'IN_PROGRESS') {
            return prev.filter((s) => s.attemptId !== update.attemptId);
          }
          if (exists) {
            return prev.map((s) => (s.attemptId === update.attemptId ? update : s));
          }
          return [update, ...prev];
        });
      },
      onViolation: (violation) => {
        setLiveAlerts((prev) => [violation, ...prev.filter((v) => v.id !== violation.id)].slice(0, 20));
      }
    });
    return disconnect;
  }, []);

  const openSessionDetail = async (attemptId) => {
    const res = await api.get(`/monitoring/sessions/${attemptId}`);
    setSelectedDetail(res.data?.data);
  };

  const openEvidenceImage = async (violation) => {
    setEvidenceError('');
    try {
      const res = await api.get(`/violations/${violation.id}/evidence-image`, { responseType: 'blob' });
      const url = URL.createObjectURL(res.data);
      setEvidencePreview({
        url,
        title: `${violation.violationType?.replace(/_/g, ' ')} — ${violation.studentName || ''}`,
        occurredAt: violation.occurredAt,
        description: violation.description
      });
    } catch {
      setEvidenceError('Evidence image could not be loaded or is not available for this incident.');
    }
  };

  const closeEvidencePreview = () => {
    if (evidencePreview?.url) URL.revokeObjectURL(evidencePreview.url);
    setEvidencePreview(null);
  };

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Real-Time Telemetry & AI Alerts"
        title="Live Examination Monitoring"
        description="WebSocket stream tracking active candidates, face count, phone/person detection, gaze/head pose, tab switches, and screen sharing."
        actions={
          <>
            <StatusBadge
              status={wsStatus === 'CONNECTED' ? 'ACTIVE' : 'PENDING'}
              label={`WebSocket: ${wsStatus}`}
            />
            <button type="button" onClick={loadLiveSessions} className="btn-secondary">
              <RefreshCw className="w-3.5 h-3.5" /> Refresh
            </button>
          </>
        }
      />

      <Scene3DBanner
        scene="admin-monitoring"
        badge="3D Live Surveillance"
        title="Real-Time AI Proctoring Command"
        subtitle="Monitor active candidate webcams, microphones, screen shares, and live AI detection alerts without refreshing."
      />

      <TiltCard3D className="glass-3d p-4 sm:p-5 flex items-center justify-between gap-4" maxTilt={3}>
        <div className="grid grid-cols-2 sm:grid-cols-5 gap-3 flex-1">
          <div className="p-3 rounded-xl bg-surface/70 border border-border">
            <span className="text-[11px] text-ink-muted block">Active Sessions</span>
            <span className="text-xl font-bold text-ink tabular-nums">{sessions.length}</span>
          </div>
          <div className="p-3 rounded-xl bg-surface/70 border border-border">
            <span className="text-[11px] text-ink-muted block">Cameras Online</span>
            <span className="text-xl font-bold text-success tabular-nums">
              {sessions.filter((s) => s.cameraActive).length}
            </span>
          </div>
          <div className="p-3 rounded-xl bg-surface/70 border border-border">
            <span className="text-[11px] text-ink-muted block">Screen Shares</span>
            <span className="text-xl font-bold text-secondary tabular-nums">
              {sessions.filter((s) => s.screenShareActive).length}
            </span>
          </div>
          <div className="p-3 rounded-xl bg-surface/70 border border-border">
            <span className="text-[11px] text-ink-muted block">AI Active</span>
            <span className="text-xl font-bold text-accent tabular-nums">
              {sessions.filter((s) => s.aiServiceStatus === 'ACTIVE').length}
            </span>
          </div>
          <div className="p-3 rounded-xl bg-surface/70 border border-border">
            <span className="text-[11px] text-ink-muted block">Total Alerts</span>
            <span className="text-xl font-bold text-warning tabular-nums">
              {sessions.reduce((acc, s) => acc + (s.incidentCount || 0), 0)}
            </span>
          </div>
        </div>
        <div className="hidden md:block w-20 h-20 shrink-0">
          <Suspense fallback={null}>
            <FeatureScene3D variant="camera-shield" className="w-20 h-20" />
          </Suspense>
        </div>
      </TiltCard3D>

      {evidenceError && (
        <div className="enterprise-card p-3 text-xs text-danger border-danger flex items-center justify-between">
          <span>{evidenceError}</span>
          <button type="button" onClick={() => setEvidenceError('')}><X className="w-4 h-4" /></button>
        </div>
      )}

      <div className="enterprise-table-wrap">
        <div className="overflow-x-auto">
          <table className="w-full text-sm text-left">
            <thead className="bg-surface-alt text-[11px] font-semibold uppercase tracking-wider text-ink-muted border-b border-border">
              <tr>
                <th className="px-4 py-3">Student</th>
                <th className="px-4 py-3">Examination</th>
                <th className="px-4 py-3">Devices</th>
                <th className="px-4 py-3">Face Status</th>
                <th className="px-4 py-3">AI Flags</th>
                <th className="px-4 py-3">Gaze / Pose</th>
                <th className="px-4 py-3">Tabs / SS Int.</th>
                <th className="px-4 py-3">Incidents</th>
                <th className="px-4 py-3 text-right">Inspect</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-border">
              {loading ? (
                <tr><td colSpan={9} className="px-4 py-8 text-center text-ink-muted">Connecting to live sessions...</td></tr>
              ) : sessions.length === 0 ? (
                <tr>
                  <td colSpan={9} className="px-4 py-10 text-center text-ink-muted">
                    <Activity className="w-5 h-5 mx-auto mb-2 opacity-60" />
                    No candidates are currently taking an examination. Active attempts appear here automatically in real time.
                  </td>
                </tr>
              ) : (
                sessions.map((s) => (
                  <tr key={s.attemptId} className="hover:bg-surface-alt/50">
                    <td className="px-4 py-3">
                      <p className="font-medium text-ink">{s.studentName}</p>
                      <p className="text-xs font-mono text-ink-muted">{s.studentCode}</p>
                    </td>
                    <td className="px-4 py-3 text-xs">
                      <p className="font-medium text-ink">{s.examinationName}</p>
                      <p className="text-ink-muted">{s.examCode} &bull; AI: {s.aiServiceStatus || 'PENDING'}</p>
                    </td>
                    <td className="px-4 py-3">
                      <div className="flex items-center gap-2 text-xs">
                        <span className={s.cameraActive ? 'text-success' : 'text-danger'} title="Camera">
                          <Camera className="w-4 h-4" />
                        </span>
                        <span className={s.microphoneActive ? 'text-success' : 'text-danger'} title="Microphone">
                          <Mic className="w-4 h-4" />
                        </span>
                        <span className={s.screenShareActive ? 'text-success' : 'text-warning'} title="Screen Share">
                          <Monitor className="w-4 h-4" />
                        </span>
                      </div>
                    </td>
                    <td className="px-4 py-3 text-xs">
                      <span className={`font-semibold ${
                        s.liveFaceStatus === 'SINGLE_FACE' ? 'text-success' :
                        s.liveFaceStatus === 'MULTIPLE_FACES' || s.liveFaceStatus === 'NO_FACE' ? 'text-danger' : 'text-ink-muted'
                      }`}>
                        {s.liveFaceCount != null ? `${s.liveFaceCount} — ${String(s.liveFaceStatus || '').replace(/_/g, ' ')}` : 'Pending'}
                      </span>
                    </td>
                    <td className="px-4 py-3 text-xs space-x-1">
                      {s.livePhoneDetected && <span className="px-1.5 py-0.5 rounded bg-red-100 text-red-700 font-semibold">PHONE</span>}
                      {s.liveAdditionalPersonDetected && <span className="px-1.5 py-0.5 rounded bg-amber-100 text-amber-800 font-semibold">+PERSON</span>}
                      {!s.livePhoneDetected && !s.liveAdditionalPersonDetected && <span className="text-success">Clear</span>}
                    </td>
                    <td className="px-4 py-3 text-xs text-ink-muted">
                      {s.liveGazeDirection || '—'} / {s.liveHeadPoseDirection || '—'}
                    </td>
                    <td className="px-4 py-3 text-xs tabular-nums">
                      {s.tabSwitchCount ?? 0} / {s.screenShareInterruptionCount ?? 0}
                    </td>
                    <td className="px-4 py-3">
                      <span className="font-semibold tabular-nums mr-2">{s.incidentCount}</span>
                      <StatusBadge status={s.riskStatus} />
                    </td>
                    <td className="px-4 py-3 text-right">
                      <button type="button" onClick={() => openSessionDetail(s.attemptId)} className="btn-secondary text-xs py-1 px-2.5 min-h-[30px]">
                        <Eye className="w-3.5 h-3.5" /> Monitor
                      </button>
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </div>

      {/* Live WebSocket Alerts Feed */}
      <div className="enterprise-card p-5 space-y-3">
        <div className="flex items-center justify-between">
          <h3 className="text-sm font-semibold text-ink flex items-center gap-2">
            <ShieldAlert className="w-4 h-4 text-warning" /> Live AI &amp; Proctoring Alert Stream ({liveAlerts.length})
          </h3>
          <span className="text-[11px] text-ink-muted">Evidence for officer review — not automatic proof of malpractice</span>
        </div>
        {liveAlerts.length === 0 ? (
          <p className="text-xs text-ink-muted">Alerts appear here in real time as candidates trigger proctoring events.</p>
        ) : (
          <div className="divide-y divide-border border border-border rounded max-h-64 overflow-y-auto">
            {liveAlerts.map((v) => (
              <div key={v.id} className="p-3 text-xs flex items-start justify-between gap-3">
                <div>
                  <p className="font-semibold text-ink flex items-center gap-1.5">
                    <AlertTriangle className="w-3.5 h-3.5 text-warning" />
                    {String(v.violationType || '').replace(/_/g, ' ')} — {v.studentName} ({v.studentCode})
                  </p>
                  <p className="text-ink-muted mt-0.5">{v.description}</p>
                  <p className="text-[11px] text-ink-muted mt-0.5 tabular-nums">
                    {v.occurredAt ? new Date(v.occurredAt).toLocaleString() : ''}
                    {v.confidenceScore != null ? ` • Confidence: ${v.confidenceScore}` : ''}
                  </p>
                </div>
                <div className="flex items-center gap-2 shrink-0">
                  {v.screenshotUrl && (
                    <button type="button" onClick={() => openEvidenceImage(v)} className="btn-secondary text-[11px] py-1 px-2 min-h-[26px]">
                      <Image className="w-3 h-3" /> Evidence
                    </button>
                  )}
                  <StatusBadge status={v.severity || 'MEDIUM'} />
                </div>
              </div>
            ))}
          </div>
        )}
      </div>

      {selectedDetail && (
        <div className="fixed inset-0 z-50 bg-black/50 flex items-center justify-center p-4">
          <div className="enterprise-card max-w-3xl w-full max-h-[88vh] overflow-y-auto p-6 space-y-4">
            <div className="flex items-center justify-between border-b border-border pb-3">
              <div>
                <h3 className="font-semibold text-base text-ink">
                  Detailed Student Monitoring — {selectedDetail.session.studentName}
                </h3>
                <p className="text-xs text-ink-muted">
                  {selectedDetail.session.studentCode} &bull; {selectedDetail.session.examinationName}
                </p>
              </div>
              <button type="button" onClick={() => setSelectedDetail(null)}><X className="w-5 h-5" /></button>
            </div>

            <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 text-xs">
              <div className="p-3 rounded bg-surface-alt border border-border">
                <span className="text-ink-muted block">Camera / AI</span>
                <strong className={selectedDetail.session.cameraActive ? 'text-success' : 'text-danger'}>
                  {selectedDetail.session.cameraActive ? 'Active' : 'Off'} / {selectedDetail.session.aiServiceStatus || 'PENDING'}
                </strong>
              </div>
              <div className="p-3 rounded bg-surface-alt border border-border">
                <span className="text-ink-muted block">Face Status</span>
                <strong className="text-ink">
                  {selectedDetail.session.liveFaceCount ?? '—'} ({String(selectedDetail.session.liveFaceStatus || 'Pending').replace(/_/g, ' ')})
                </strong>
              </div>
              <div className="p-3 rounded bg-surface-alt border border-border">
                <span className="text-ink-muted block">Screen Share / Tabs</span>
                <strong className={selectedDetail.session.screenShareActive ? 'text-success' : 'text-warning'}>
                  {selectedDetail.session.screenShareActive ? 'Active' : 'Inactive'} / {selectedDetail.session.tabSwitchCount ?? 0} tabs
                </strong>
              </div>
              <div className="p-3 rounded bg-surface-alt border border-border">
                <span className="text-ink-muted block">Gaze / Head Pose</span>
                <strong className="text-ink">
                  {selectedDetail.session.liveGazeDirection || '—'} / {selectedDetail.session.liveHeadPoseDirection || '—'}
                </strong>
              </div>
            </div>

            <div>
              <h4 className="text-xs font-semibold uppercase text-ink-muted mb-2">
                Session Alert Timeline ({selectedDetail.violations.length})
              </h4>
              {selectedDetail.violations.length === 0 ? (
                <p className="text-sm text-ink-muted">No incidents detected for this session.</p>
              ) : (
                <div className="divide-y divide-border border border-border rounded">
                  {selectedDetail.violations.map((v) => (
                    <div key={v.id} className="p-3 text-xs flex items-start justify-between gap-3">
                      <div>
                        <p className="font-semibold text-ink">{v.violationType.replace(/_/g, ' ')}</p>
                        <p className="text-ink-muted mt-0.5">{v.description}</p>
                        <p className="text-[11px] text-ink-muted mt-0.5 tabular-nums">
                          {new Date(v.occurredAt).toLocaleString()}
                          {v.confidenceScore != null ? ` • Confidence: ${v.confidenceScore}` : ''}
                        </p>
                      </div>
                      <div className="flex items-center gap-2 shrink-0">
                        {v.screenshotUrl && (
                          <button type="button" onClick={() => openEvidenceImage(v)} className="btn-secondary text-[11px] py-1 px-2 min-h-[26px]">
                            <Image className="w-3 h-3" /> Evidence
                          </button>
                        )}
                        <StatusBadge status={v.reviewStatus} />
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </div>
          </div>
        </div>
      )}

      {evidencePreview && (
        <div className="fixed inset-0 z-[60] bg-black/70 flex items-center justify-center p-4">
          <div className="enterprise-card max-w-2xl w-full p-5 space-y-3">
            <div className="flex items-center justify-between border-b border-border pb-2">
              <h4 className="text-sm font-semibold text-ink">{evidencePreview.title}</h4>
              <button type="button" onClick={closeEvidencePreview}><X className="w-5 h-5" /></button>
            </div>
            <img src={evidencePreview.url} alt="AI Proctoring Evidence" className="w-full max-h-[60vh] object-contain rounded bg-black" />
            <p className="text-xs text-ink-muted">{evidencePreview.description}</p>
          </div>
        </div>
      )}
    </div>
  );
}
