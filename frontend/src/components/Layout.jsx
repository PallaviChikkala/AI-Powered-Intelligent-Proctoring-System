import React, { useEffect, useRef, useState } from 'react';
import { Link, NavLink, useLocation, useNavigate } from 'react-router-dom';
import {
  Award,
  Bell,
  Check,
  CheckCheck,
  ClipboardList,
  FileWarning,
  GraduationCap,
  History,
  LayoutDashboard,
  LogOut,
  Menu,
  Monitor,
  Moon,
  PanelLeftClose,
  PanelLeftOpen,
  Settings,
  ShieldCheck,
  Sparkles,
  Sun,
  User,
  Users,
  X
} from 'lucide-react';
import { api } from '../api/client';
import { useTheme } from '../context/ThemeContext';
import { usePortal } from '../context/PortalContext';
import { useAuth } from '../context/AuthContext';

const STUDENT_NAV = [
  { to: '/student', label: 'Dashboard', icon: LayoutDashboard, end: true },
  { to: '/student/exams', label: 'Examinations', icon: ClipboardList },
  { to: '/student/history', label: 'Exam History', icon: History },
  { to: '/student/results', label: 'Results', icon: Award },
  { to: '/student/profile', label: 'My Profile', icon: User },
  { to: '/student/settings', label: 'Settings', icon: Settings }
];

const ADMIN_NAV = [
  { to: '/admin', label: 'Dashboard', icon: LayoutDashboard, end: true },
  { to: '/admin/students', label: 'Master Sheet', icon: Users },
  { to: '/admin/examinations', label: 'Examinations', icon: ClipboardList },
  { to: '/admin/ai-generator', label: 'AI Question Generator', icon: Sparkles },
  { to: '/admin/violations', label: 'Violations & Reports', icon: FileWarning },
  { to: '/admin/results', label: 'Results', icon: Award },
  { to: '/admin/settings', label: 'Settings', icon: Settings }
];

const ADMIN_MOBILE_PATHS = [
  '/admin',
  '/admin/examinations',
  '/admin/violations',
  '/admin/results',
  '/admin/settings'
];

const STUDENT_MOBILE_PATHS = [
  '/student',
  '/student/exams',
  '/student/results',
  '/student/profile',
  '/student/settings'
];

export default function Layout({ children }) {
  const { mode, setModeImmediate } = useTheme();
  const { students, selectedStudentId, setSelectedStudentId, activeStudent } = usePortal();
  const { user, logout } = useAuth();
  const location = useLocation();
  const navigate = useNavigate();

  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);
  const [collapsed, setCollapsed] = useState(() => {
    try {
      return localStorage.getItem('uniproctor_sidebar_collapsed') === 'true';
    } catch {
      return false;
    }
  });

  const toggleCollapsed = () => {
    setCollapsed((prev) => {
      const next = !prev;
      try {
        localStorage.setItem('uniproctor_sidebar_collapsed', String(next));
      } catch {}
      return next;
    });
  };

  const isHome = location.pathname === '/';
  const isAdmin = location.pathname.startsWith('/admin');
  const navItems = isAdmin ? ADMIN_NAV : STUDENT_NAV;

  const [notifOpen, setNotifOpen] = useState(false);
  const [notifications, setNotifications] = useState([]);
  const notifRef = useRef(null);

  const loadNotifications = async () => {
    try {
      const url = isAdmin
        ? '/notifications/admin'
        : selectedStudentId
        ? `/notifications/student/${selectedStudentId}`
        : null;
      if (!url) return;
      const res = await api.get(url);
      setNotifications(res.data?.data || []);
    } catch {}
  };

  useEffect(() => {
    loadNotifications();
  }, [isAdmin, selectedStudentId]);

  useEffect(() => {
    const onDocClick = (e) => {
      if (notifRef.current && !notifRef.current.contains(e.target)) {
        setNotifOpen(false);
      }
    };
    document.addEventListener('mousedown', onDocClick);
    return () => document.removeEventListener('mousedown', onDocClick);
  }, []);

  const unreadCount = notifications.filter((n) => !n.isRead).length;

  const markAsRead = async (id) => {
    await api.patch(`/notifications/${id}/read`);
    setNotifications((prev) => prev.map((n) => (n.id === id ? { ...n, isRead: true } : n)));
  };

  const markAllAsRead = async () => {
    const unread = notifications.filter((n) => !n.isRead);
    await Promise.all(unread.map((n) => api.patch(`/notifications/${n.id}/read`).catch(() => {})));
    setNotifications((prev) => prev.map((n) => ({ ...n, isRead: true })));
  };

  const mobileQuickNav = (isAdmin ? ADMIN_MOBILE_PATHS : STUDENT_MOBILE_PATHS)
    .map((path) => navItems.find((item) => item.to === path))
    .filter((item) => item && item.icon);

  return (
    <div className="min-h-screen flex flex-col bg-canvas text-ink">
      {/* Top Institutional Navigation Bar */}
      <header className="sticky top-0 z-40 h-14 bg-navbar text-navbar-ink border-b border-navbar-border shadow-md">
        <div className="h-full px-3 sm:px-5 flex items-center justify-between gap-3">
          <div className="flex items-center gap-2.5 min-w-0">
            <button
              type="button"
              onClick={() => setMobileMenuOpen((v) => !v)}
              aria-label="Toggle navigation menu"
              className="md:hidden p-1.5 rounded hover:bg-black/10 dark:hover:bg-white/10 transition"
            >
              {mobileMenuOpen ? <X className="w-5 h-5" /> : <Menu className="w-5 h-5" />}
            </button>

            <button
              type="button"
              onClick={toggleCollapsed}
              title={collapsed ? 'Expand sidebar' : 'Collapse sidebar'}
              aria-label={collapsed ? 'Expand sidebar' : 'Collapse sidebar'}
              className="hidden md:inline-flex p-1.5 rounded hover:bg-black/10 dark:hover:bg-white/10 transition"
            >
              {collapsed ? <PanelLeftOpen className="w-4 h-4" /> : <PanelLeftClose className="w-4 h-4" />}
            </button>

            <Link to="/" className="flex items-center gap-2.5 min-w-0 hover:opacity-90 transition">
              <div className="w-8 h-8 rounded-lg bg-white/15 border border-white/25 flex items-center justify-center shrink-0 shadow-inner">
                <ShieldCheck className="w-4 h-4" />
              </div>
              <div className="min-w-0">
                <div className="flex items-center gap-2">
                  <span className="text-sm font-semibold tracking-tight truncate">
                    UniProctor
                  </span>
                  <span className="hidden sm:inline-block text-[10px] font-medium uppercase tracking-wider px-1.5 py-0.5 rounded bg-black/15 dark:bg-white/15 opacity-90">
                    Placement Cell
                  </span>
                </div>
                <p className="hidden lg:block text-[11px] opacity-75 leading-none mt-0.5 truncate">
                  University Placement &amp; Assessment Management System
                </p>
              </div>
            </Link>
          </div>

          <div className="flex items-center gap-2 sm:gap-2.5">
            {user?.role === 'OFFICER' && !isAdmin && students.length > 0 && (
              <div className="hidden lg:flex items-center gap-1.5 px-2.5 py-1 rounded border border-navbar-border bg-black/10 dark:bg-white/10">
                <GraduationCap className="w-3.5 h-3.5 opacity-80" />
                <select
                  aria-label="Select active student profile"
                  value={selectedStudentId || ''}
                  onChange={(e) => setSelectedStudentId(Number(e.target.value))}
                  className="bg-transparent text-xs font-medium focus:outline-none cursor-pointer"
                >
                  {students.map((s) => (
                    <option key={s.id} value={s.id} className="text-slate-900 bg-white">
                      {s.studentCode} — {s.fullName}
                    </option>
                  ))}
                </select>
              </div>
            )}
            {user?.role === 'STUDENT' && activeStudent && (
              <div className="hidden lg:flex items-center gap-1.5 px-2.5 py-1 rounded border border-navbar-border bg-black/10 dark:bg-white/10 text-xs font-medium">
                <GraduationCap className="w-3.5 h-3.5 opacity-80" />
                <span>{activeStudent.studentCode} — {activeStudent.fullName}</span>
              </div>
            )}

            {/* Portal Navigation */}
            <div className="inline-flex rounded-lg border border-navbar-border bg-black/10 dark:bg-white/10 p-0.5">
              <button
                type="button"
                onClick={() => navigate('/')}
                className={`hidden sm:inline-flex px-2.5 py-1 text-xs font-medium rounded-md transition ${
                  isHome
                    ? 'bg-surface text-ink shadow-sm font-semibold'
                    : 'opacity-80 hover:opacity-100'
                }`}
              >
                Home
              </button>
              {(!user || user.role === 'STUDENT') && (
                <button
                  type="button"
                  onClick={() => navigate(user ? '/student' : '/student/login')}
                  className={`px-2.5 py-1 text-xs font-medium rounded-md transition ${
                    !isAdmin && !isHome
                      ? 'bg-surface text-ink shadow-sm font-semibold'
                      : 'opacity-80 hover:opacity-100'
                  }`}
                >
                  {user ? 'Student Portal' : 'Student Login'}
                </button>
              )}
              {(!user || user.role === 'OFFICER') && (
                <button
                  type="button"
                  onClick={() => navigate(user ? '/admin' : '/officer/login')}
                  className={`px-2.5 py-1 text-xs font-medium rounded-md transition ${
                    isAdmin
                      ? 'bg-surface text-ink shadow-sm font-semibold'
                      : 'opacity-80 hover:opacity-100'
                  }`}
                >
                  {user ? 'Officer Portal' : 'Officer Login'}
                </button>
              )}
            </div>

            {user && (
              <button
                type="button"
                onClick={async () => {
                  await logout();
                  navigate('/');
                }}
                title={`Sign out (${user.email})`}
                className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded border border-navbar-border bg-black/10 dark:bg-white/10 hover:bg-black/20 text-xs font-medium transition"
              >
                <LogOut className="w-3.5 h-3.5" />
                <span className="hidden sm:inline">Sign Out</span>
              </button>
            )}

            {/* Light / Dark / System Theme Toggle */}
            <div
              className="inline-flex items-center rounded border border-navbar-border bg-black/10 dark:bg-white/10 p-0.5"
              role="group"
              aria-label="Theme appearance mode"
            >
              <button
                type="button"
                onClick={() => setModeImmediate('light')}
                title="Light Mode"
                aria-label="Light Mode"
                className={`p-1.5 rounded transition ${
                  mode === 'light' ? 'bg-surface text-ink shadow-sm' : 'opacity-75 hover:opacity-100'
                }`}
              >
                <Sun className="w-3.5 h-3.5" />
              </button>
              <button
                type="button"
                onClick={() => setModeImmediate('dark')}
                title="Dark Mode"
                aria-label="Dark Mode"
                className={`p-1.5 rounded transition ${
                  mode === 'dark' ? 'bg-surface text-ink shadow-sm' : 'opacity-75 hover:opacity-100'
                }`}
              >
                <Moon className="w-3.5 h-3.5" />
              </button>
              <button
                type="button"
                onClick={() => setModeImmediate('system')}
                title="System Default Mode"
                aria-label="System Default Mode"
                className={`hidden sm:inline-flex p-1.5 rounded transition ${
                  mode === 'system' ? 'bg-surface text-ink shadow-sm' : 'opacity-75 hover:opacity-100'
                }`}
              >
                <Monitor className="w-3.5 h-3.5" />
              </button>
            </div>

            {/* Top-Right Notification Bell & Dropdown */}
            <div className="relative" ref={notifRef}>
              <button
                type="button"
                onClick={() => {
                  setNotifOpen((v) => !v);
                  loadNotifications();
                }}
                aria-label="Notifications"
                className="relative p-2 rounded-lg border border-navbar-border bg-black/10 dark:bg-white/10 hover:bg-black/20 transition"
              >
                <Bell className="w-4 h-4" />
                {unreadCount > 0 && (
                  <span className="absolute -top-1 -right-1 min-w-[17px] h-[17px] px-1 rounded-full bg-red-600 text-white text-[10px] font-bold flex items-center justify-center tabular-nums shadow">
                    {unreadCount > 9 ? '9+' : unreadCount}
                  </span>
                )}
              </button>

              {notifOpen && (
                <div className="absolute right-0 mt-2 w-80 sm:w-96 rounded-2xl border border-border bg-surface text-ink shadow-2xl z-50 overflow-hidden">
                  <div className="px-4 py-3 border-b border-border flex items-center justify-between bg-surface-alt">
                    <div>
                      <p className="text-xs font-bold text-ink">Notifications</p>
                      <p className="text-[11px] text-ink-muted">{unreadCount} unread</p>
                    </div>
                    {unreadCount > 0 && (
                      <button
                        type="button"
                        onClick={markAllAsRead}
                        className="text-[11px] font-semibold text-primary hover:underline inline-flex items-center gap-1"
                      >
                        <CheckCheck className="w-3.5 h-3.5" /> Mark all read
                      </button>
                    )}
                  </div>

                  <div className="max-h-80 overflow-y-auto divide-y divide-border">
                    {notifications.length === 0 ? (
                      <p className="p-5 text-xs text-ink-muted text-center">No notifications.</p>
                    ) : (
                      notifications.slice(0, 8).map((n) => (
                        <div
                          key={n.id}
                          className={`p-3.5 text-xs space-y-1 hover:bg-surface-alt/60 transition ${
                            !n.isRead ? 'bg-primary/5' : ''
                          }`}
                        >
                          <div className="flex items-start justify-between gap-2">
                            <p className="font-semibold text-ink">{n.title}</p>
                            {!n.isRead && (
                              <button
                                type="button"
                                onClick={() => markAsRead(n.id)}
                                title="Mark as read"
                                className="text-primary hover:underline shrink-0"
                              >
                                <Check className="w-3.5 h-3.5" />
                              </button>
                            )}
                          </div>
                          <p className="text-ink-muted line-clamp-2">{n.message}</p>
                          <p className="text-[10px] text-ink-muted tabular-nums">
                            {new Date(n.createdAt).toLocaleString()}
                          </p>
                        </div>
                      ))
                    )}
                  </div>

                  <div className="px-4 py-2.5 border-t border-border bg-surface-alt text-center">
                    <Link
                      to={isAdmin ? '/admin/notifications' : '/student/notifications'}
                      onClick={() => setNotifOpen(false)}
                      className="text-xs font-semibold text-primary hover:underline"
                    >
                      View all notifications
                    </Link>
                  </div>
                </div>
              )}
            </div>
          </div>
        </div>
      </header>

      <div className="flex flex-1 min-h-0">
        {/* Collapsible Desktop Sidebar */}
        <aside
          className={`hidden md:flex md:flex-col shrink-0 bg-sidebar text-sidebar-ink border-r border-sidebar-border transition-all duration-200 ${
            collapsed ? 'w-16' : 'w-60'
          }`}
        >
          {!collapsed && (
            <div className="px-4 py-3 border-b border-sidebar-border">
              <p className="text-[11px] font-semibold uppercase tracking-wider text-sidebar-muted">
                {isAdmin ? 'Placement Officer' : 'Candidate Portal'}
              </p>
            </div>
          )}
          <nav className="flex-1 p-2.5 space-y-0.5 overflow-y-auto">
            {navItems.map((item) => {
              const Icon = item.icon;
              return (
                <NavLink
                  key={item.to}
                  to={item.to}
                  end={item.end}
                  title={collapsed ? item.label : undefined}
                  className={({ isActive }) =>
                    `flex items-center ${
                      collapsed ? 'justify-center px-2' : 'gap-3 px-3'
                    } py-2 rounded text-[13px] font-medium transition ${
                      isActive
                        ? 'bg-primary text-white'
                        : 'text-sidebar-ink hover:bg-black/5 dark:hover:bg-white/5'
                    }`
                  }
                >
                  <Icon className="w-4 h-4 shrink-0" />
                  {!collapsed && <span className="truncate">{item.label}</span>}
                </NavLink>
              );
            })}
          </nav>
          {!collapsed && (
            <div className="px-4 py-2.5 border-t border-sidebar-border text-[11px] text-sidebar-muted flex items-center justify-between">
              <span>Enterprise Portal</span>
              <span className="font-mono">v2.0</span>
            </div>
          )}
        </aside>

        {/* Mobile Drawer */}
        {mobileMenuOpen && (
          <div className="fixed inset-0 z-50 md:hidden flex">
            <div
              className="fixed inset-0 bg-black/50"
              onClick={() => setMobileMenuOpen(false)}
            />
            <aside className="relative z-10 w-72 max-w-[85vw] bg-sidebar text-sidebar-ink h-full flex flex-col border-r border-sidebar-border">
              <div className="px-4 h-14 border-b border-sidebar-border flex items-center justify-between bg-navbar text-navbar-ink">
                <span className="font-semibold text-sm">
                  {isAdmin ? 'Placement Officer Menu' : 'Student Portal Menu'}
                </span>
                <button
                  type="button"
                  onClick={() => setMobileMenuOpen(false)}
                  className="p-1.5 rounded hover:bg-black/10 dark:hover:bg-white/10"
                >
                  <X className="w-5 h-5" />
                </button>
              </div>
              {!isAdmin && students.length > 0 && (
                <div className="p-3 border-b border-sidebar-border">
                  <label className="block text-[11px] font-semibold uppercase tracking-wider text-sidebar-muted mb-1">
                    Active Student Profile
                  </label>
                  <select
                    value={selectedStudentId || ''}
                    onChange={(e) => setSelectedStudentId(Number(e.target.value))}
                    className="enterprise-input text-xs"
                  >
                    {students.map((s) => (
                      <option key={s.id} value={s.id}>
                        {s.studentCode} — {s.fullName}
                      </option>
                    ))}
                  </select>
                </div>
              )}
              <nav className="flex-1 p-3 space-y-0.5 overflow-y-auto">
                {navItems.map((item) => {
                  const Icon = item.icon;
                  return (
                    <NavLink
                      key={item.to}
                      to={item.to}
                      end={item.end}
                      onClick={() => setMobileMenuOpen(false)}
                      className={({ isActive }) =>
                        `flex items-center gap-3 px-3 py-2.5 rounded text-sm font-medium transition ${
                          isActive
                            ? 'bg-primary text-white'
                            : 'text-sidebar-ink hover:bg-black/5 dark:hover:bg-white/5'
                        }`
                      }
                    >
                      <Icon className="w-4 h-4 shrink-0" />
                      <span>{item.label}</span>
                    </NavLink>
                  );
                })}
              </nav>
            </aside>
          </div>
        )}

        {/* Main Workspace */}
        <main className="flex-1 min-w-0 p-4 sm:p-6 pb-20 md:pb-8 overflow-y-auto">
          <div className="max-w-7xl mx-auto">{children}</div>
        </main>
      </div>

      {/* Mobile Bottom Quick Bar */}
      <nav className="md:hidden fixed bottom-0 inset-x-0 z-30 bg-sidebar text-sidebar-ink border-t border-sidebar-border flex justify-around items-center h-16 px-2 shadow-[0_-2px_10px_rgba(15,23,42,0.06)]">
        {mobileQuickNav.map((item) => {
          const Icon = item.icon;
          const shortLabel =
            item.label === 'Dashboard'
              ? 'Home'
              : item.label === 'Violations & Reports'
              ? 'Reports'
              : item.label.split(' ')[0];
          return (
            <NavLink
              key={item.to}
              to={item.to}
              end={item.end}
              className={({ isActive }) =>
                `flex flex-col items-center justify-center flex-1 py-1.5 rounded-lg text-[11px] font-medium transition ${
                  isActive ? 'text-primary font-semibold' : 'text-sidebar-muted'
                }`
              }
            >
              <Icon className="w-5 h-5 mb-0.5" />
              <span className="truncate max-w-[68px]">{shortLabel}</span>
            </NavLink>
          );
        })}
      </nav>
    </div>
  );
}
