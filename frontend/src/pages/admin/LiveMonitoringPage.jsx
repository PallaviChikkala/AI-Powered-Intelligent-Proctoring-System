import React, { Suspense, lazy, useEffect, useState } from 'react';
import { Activity, Camera, Eye, Mic, Monitor, RefreshCw, X } from 'lucide-react';
import { api } from '../../api/client';
import { createProctoringSocket } from '../../api/websocket';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import TiltCard3D from '../../components/3d/TiltCard3D';
import Scene3DBanner from '../../components/3d/Scene3DBanner';

const FeatureScene3D = lazy(() => import('../../components/3d/FeatureScene3D'));

export default function LiveMonitoringPage() {
  const [sessions, setSessions] = useState([]);
  const [wsStatus, setWsStatus] = useState('CONNECTING');
  const [loading, setLoading] = useState(true);
  const [selectedDetail, setSelectedDetail] = useState(null);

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
      }
    });
    return disconnect;
  }, []);

  const openSessionDetail = async (attemptId) => {
    const res = await api.get(`/monitoring/sessions/${attemptId}`);
    setSelectedDetail(res.data?.data);
  };

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Real-Time Telemetry"
        title="Live Examination Monitoring"
        description="WebSocket stream tracking active candidates, hardware device health, and AI/browser proctoring alerts."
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
        title="Real-Time Proctoring Command"
        subtitle="Monitor active candidate webcams, microphones, screen shares, and AI detection alerts."
      />

      <TiltCard3D className="glass-3d p-4 sm:p-5 flex items-center justify-between gap-4" maxTilt={3}>
        <div className="grid grid-cols-2 sm:grid-cols-4 gap-4 flex-1">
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

      <div className="enterprise-table-wrap">
        <div className="overflow-x-auto">
          <table className="w-full text-sm text-left">
            <thead className="bg-surface-alt text-[11px] font-semibold uppercase tracking-wider text-ink-muted border-b border-border">
              <tr>
                <th className="px-4 py-3">Student</th>
                <th className="px-4 py-3">Department</th>
                <th className="px-4 py-3">Examination</th>
                <th className="px-4 py-3">Status</th>
                <th className="px-4 py-3">Devices</th>
                <th className="px-4 py-3">Incidents</th>
                <th className="px-4 py-3">Risk Status</th>
                <th className="px-4 py-3 text-right">Inspect</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-border">
              {loading ? (
                <tr><td colSpan={8} className="px-4 py-8 text-center text-ink-muted">Connecting to live sessions...</td></tr>
              ) : sessions.length === 0 ? (
                <tr>
                  <td colSpan={8} className="px-4 py-10 text-center text-ink-muted">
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
                    <td className="px-4 py-3 text-xs">{s.department}</td>
                    <td className="px-4 py-3 text-xs">
                      <p className="font-medium text-ink">{s.examinationName}</p>
                      <p className="text-ink-muted">{s.examCode}</p>
                    </td>
                    <td className="px-4 py-3"><StatusBadge status={s.attemptStatus} /></td>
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
                    <td className="px-4 py-3 font-semibold tabular-nums">{s.incidentCount}</td>
                    <td className="px-4 py-3"><StatusBadge status={s.riskStatus} /></td>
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

      {selectedDetail && (
        <div className="fixed inset-0 z-50 bg-black/50 flex items-center justify-center p-4">
          <div className="enterprise-card max-w-2xl w-full max-h-[88vh] overflow-y-auto p-6 space-y-4">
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
                <span className="text-ink-muted block">Camera</span>
                <strong className={selectedDetail.session.cameraActive ? 'text-success' : 'text-danger'}>
                  {selectedDetail.session.cameraActive ? 'Active' : 'Disconnected'}
                </strong>
              </div>
              <div className="p-3 rounded bg-surface-alt border border-border">
                <span className="text-ink-muted block">Microphone</span>
                <strong className={selectedDetail.session.microphoneActive ? 'text-success' : 'text-danger'}>
                  {selectedDetail.session.microphoneActive ? 'Active' : 'Disconnected'}
                </strong>
              </div>
              <div className="p-3 rounded bg-surface-alt border border-border">
                <span className="text-ink-muted block">Screen Share</span>
                <strong className={selectedDetail.session.screenShareActive ? 'text-success' : 'text-warning'}>
                  {selectedDetail.session.screenShareActive ? 'Active' : 'Inactive'}
                </strong>
              </div>
              <div className="p-3 rounded bg-surface-alt border border-border">
                <span className="text-ink-muted block">Risk Level</span>
                <StatusBadge status={selectedDetail.session.riskStatus} />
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
                        <p className="text-[11px] text-ink-muted mt-0.5 tabular-nums">{new Date(v.occurredAt).toLocaleString()}</p>
                      </div>
                      <StatusBadge status={v.reviewStatus} />
                    </div>
                  ))}
                </div>
              )}
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
