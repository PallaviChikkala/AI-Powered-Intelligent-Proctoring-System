import React, { useEffect, useMemo, useState } from 'react';
import { Bell, Check, CheckCircle2, MailOpen, Trash2 } from 'lucide-react';
import { api } from '../../api/client';
import { usePortal } from '../../context/PortalContext';
import PageHeader from '../../components/PageHeader';
import StatusBadge from '../../components/StatusBadge';
import StatCard from '../../components/StatCard';

export default function StudentNotificationsPage() {
  const { selectedStudentId } = usePortal();
  const [items, setItems] = useState([]);
  const [loading, setLoading] = useState(true);
  const [clearing, setClearing] = useState(false);
  const [clearError, setClearError] = useState('');
  const [filter, setFilter] = useState('ALL');

  useEffect(() => {
    if (!selectedStudentId) return;
    setLoading(true);
    api
      .get(`/notifications/student/${selectedStudentId}`)
      .then((res) => setItems(res.data?.data || []))
      .finally(() => setLoading(false));
  }, [selectedStudentId]);

  const markRead = async (id) => {
    await api.patch(`/notifications/${id}/read`);
    setItems((prev) => prev.map((n) => (n.id === id ? { ...n, isRead: true } : n)));
  };

  const handleClearNotifications = async () => {
    if (!selectedStudentId || clearing || items.length === 0) return;
    setClearing(true);
    setClearError('');
    try {
      await api.delete(`/notifications/student/${selectedStudentId}`);
      setItems([]);
    } catch (err) {
      setClearError(err.message || 'Unable to clear notifications. Please try again.');
    } finally {
      setClearing(false);
    }
  };

  const unreadCount = useMemo(() => items.filter((n) => !n.isRead).length, [items]);

  const filtered = useMemo(() => {
    if (filter === 'UNREAD') return items.filter((n) => !n.isRead);
    if (filter === 'ALL') return items;
    return items.filter((n) => n.category === filter);
  }, [items, filter]);

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Communications"
        title="Notifications & Circulars"
        description="Official university announcements regarding examination schedules, ID verification, and result releases."
        actions={
          <button
            type="button"
            disabled={clearing || loading || items.length === 0}
            onClick={handleClearNotifications}
            className="btn-secondary text-xs disabled:opacity-50"
          >
            <Trash2 className="w-3.5 h-3.5" />
            {clearing ? 'Clearing...' : 'Clear Notifications'}
          </button>
        }
      />

      {clearError && (
        <div className="enterprise-card p-3 text-xs text-danger border-danger/50 bg-red-500/10">
          {clearError}
        </div>
      )}

      <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
        <StatCard label="Total Circulars" value={items.length} icon={Bell} tone="text-primary bg-primary/10" />
        <StatCard label="Unread Alerts" value={unreadCount} icon={MailOpen} tone="text-accent bg-accent/10" />
        <StatCard label="Acknowledged" value={items.length - unreadCount} icon={CheckCircle2} tone="text-success bg-emerald-500/10" />
      </div>

      <div className="enterprise-card p-3.5 flex flex-wrap gap-1.5">
        {['ALL', 'UNREAD', 'EXAMINATION', 'RESULT', 'SYSTEM'].map((cat) => (
          <button
            key={cat}
            type="button"
            onClick={() => setFilter(cat)}
            className={`px-3 py-1.5 rounded-lg text-xs font-semibold transition ${
              filter === cat ? 'bg-primary text-white shadow-sm' : 'bg-surface-alt text-ink-muted hover:text-ink'
            }`}
          >
            {cat}
          </button>
        ))}
      </div>

      {loading ? (
        <div className="space-y-3">
          {[1, 2, 3].map((i) => (
            <div key={i} className="enterprise-card p-5 h-24 animate-pulse" />
          ))}
        </div>
      ) : filtered.length === 0 ? (
        <div className="enterprise-card p-10 text-center text-sm text-ink-muted">
          {items.length === 0 ? 'You have no notifications.' : 'No notifications found in this category.'}
        </div>
      ) : (
        <div className="grid grid-cols-1 gap-3.5">
          {filtered.map((n) => (
            <div
              key={n.id}
              className={`enterprise-card p-4 sm:p-5 flex flex-col sm:flex-row sm:items-start justify-between gap-4 ${
                !n.isRead ? 'border-accent/50 bg-surface-alt/70' : ''
              }`}
            >
              <div className="space-y-1.5">
                <div className="flex flex-wrap items-center gap-2">
                  <div className={`w-7 h-7 rounded-lg flex items-center justify-center ${!n.isRead ? 'bg-accent/15 text-accent' : 'bg-surface-alt text-ink-muted'}`}>
                    <Bell className="w-3.5 h-3.5" />
                  </div>
                  <h3 className="font-semibold text-sm text-ink">{n.title}</h3>
                  <StatusBadge status={n.category} />
                  {!n.isRead && (
                    <span className="text-[10px] font-bold uppercase px-2 py-0.5 rounded-full bg-accent text-white">
                      New
                    </span>
                  )}
                </div>
                <p className="text-xs sm:text-sm text-ink-muted leading-relaxed pl-9">{n.message}</p>
                <p className="text-[11px] text-ink-muted tabular-nums pl-9">
                  {new Date(n.createdAt).toLocaleString()}
                </p>
              </div>
              {!n.isRead && (
                <button type="button" onClick={() => markRead(n.id)} className="btn-secondary text-xs shrink-0">
                  <Check className="w-3.5 h-3.5" /> Mark Read
                </button>
              )}
            </div>
          ))}
        </div>
      )}
    </div>
  );
}
