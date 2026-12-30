import React, { useEffect, useState } from 'react';
import { CheckCircle2, Eye, EyeOff, KeyRound, Lock, Mail, RefreshCw, X } from 'lucide-react';
import { api } from '../../api/client';

/**
 * Reusable 3-step backend-verified password reset modal:
 *   Step 1: Enter email address -> POST /auth/{portal}/forgot-password
 *   Step 2: Verify OTP          -> POST /auth/{portal}/verify-reset-otp (issues opaque backend resetToken)
 *   Step 3: Set new password    -> POST /auth/{portal}/reset-password (consumes & invalidates resetToken)
 */
export default function ForgotPasswordModal({ open, portal, onClose }) {
  const isOfficer = portal === 'officer';
  const apiBase = isOfficer ? '/auth/officer' : '/auth/student';
  const accentText = isOfficer ? 'text-secondary' : 'text-primary';

  const [step, setStep] = useState(1); // 1 | 2 | 3 | 4 (success)
  const [email, setEmail] = useState('');
  const [otp, setOtp] = useState('');
  const [resetToken, setResetToken] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [showNewPwd, setShowNewPwd] = useState(false);
  const [showConfirmPwd, setShowConfirmPwd] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [resendCooldown, setResendCooldown] = useState(0);

  useEffect(() => {
    if (!open) {
      setStep(1);
      setEmail('');
      setOtp('');
      setResetToken('');
      setNewPassword('');
      setConfirmPassword('');
      setShowNewPwd(false);
      setShowConfirmPwd(false);
      setSubmitting(false);
      setError('');
      setMessage('');
      setResendCooldown(0);
    }
  }, [open]);

  useEffect(() => {
    if (!open || resendCooldown <= 0) return undefined;
    const t = setTimeout(() => setResendCooldown((s) => Math.max(0, s - 1)), 1000);
    return () => clearTimeout(t);
  }, [open, resendCooldown]);

  if (!open) return null;

  const handleSendOtp = async (e) => {
    if (e?.preventDefault) e.preventDefault();
    if (submitting || resendCooldown > 0 || !email.trim()) return;
    setSubmitting(true);
    setError('');
    setMessage('');
    try {
      const res = await api.post(`${apiBase}/forgot-password`, { email: email.trim() });
      setStep(2);
      setResendCooldown(60);
      setMessage(res.data?.message || 'If the email is registered, a password reset OTP is being sent.');
    } catch (err) {
      setError(err.message || 'Unable to process password reset request. Please try again.');
    } finally {
      setSubmitting(false);
    }
  };

  const handleVerifyOtp = async (e) => {
    e.preventDefault();
    if (submitting) return;
    const cleanOtp = otp.trim();
    if (!/^\d{6}$/.test(cleanOtp)) {
      setError('Enter the 6-digit verification code sent to your email.');
      return;
    }
    setSubmitting(true);
    setError('');
    setMessage('');
    try {
      const res = await api.post(`${apiBase}/verify-reset-otp`, {
        email: email.trim(),
        otp: cleanOtp
      });
      const token = res.data?.data?.resetToken;
      if (!token) {
        throw new Error('OTP verification did not return a valid reset session. Please try again.');
      }
      setResetToken(token);
      setStep(3);
      setMessage('OTP verified successfully. Please set your new password.');
    } catch (err) {
      setError(err.message || 'Invalid or expired OTP. Please try again.');
    } finally {
      setSubmitting(false);
    }
  };

  const handleResetPassword = async (e) => {
    e.preventDefault();
    if (submitting) return;
    setError('');
    setMessage('');
    if (!resetToken) {
      setError('Reset session expired. Please verify your OTP again.');
      setStep(1);
      return;
    }
    if (newPassword.length < 6) {
      setError('New password must be at least 6 characters long.');
      return;
    }
    if (newPassword !== confirmPassword) {
      setError('New password and confirmation do not match.');
      return;
    }
    setSubmitting(true);
    try {
      const res = await api.post(`${apiBase}/reset-password`, {
        email: email.trim(),
        resetToken,
        newPassword
      });
      setResetToken('');
      setOtp('');
      setNewPassword('');
      setConfirmPassword('');
      setMessage(res.data?.message || 'Password updated successfully. You can now sign in with your new password.');
      setStep(4);
    } catch (err) {
      setError(err.message || 'Unable to reset password. Please try again.');
    } finally {
      setSubmitting(false);
    }
  };

  const stepsMeta = [
    { num: 1, label: 'Email' },
    { num: 2, label: 'Verify OTP' },
    { num: 3, label: 'New Password' }
  ];

  return (
    <div className="fixed inset-0 z-50 bg-black/55 backdrop-blur-sm flex items-center justify-center p-4">
      <div className="enterprise-card max-w-md w-full p-6 space-y-5">
        <div className="flex items-center justify-between border-b border-border pb-3">
          <h3 className="font-bold text-sm text-ink flex items-center gap-2">
            <KeyRound className={`w-4 h-4 ${accentText}`} />
            {isOfficer ? 'Officer Password Reset' : 'Student Password Reset'}
          </h3>
          <button
            type="button"
            disabled={submitting}
            onClick={onClose}
            aria-label="Close password reset modal"
            className="text-ink-muted hover:text-ink"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* 3-Step Progress Indicator */}
        {step <= 3 && (
          <div className="grid grid-cols-3 gap-2 text-[11px]">
            {stepsMeta.map((s) => {
              const done = step > s.num;
              const active = step === s.num;
              return (
                <div
                  key={s.num}
                  className={`flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg border font-medium ${
                    done
                      ? 'border-emerald-400/60 bg-emerald-500/10 text-success'
                      : active
                      ? 'border-primary/60 bg-primary/10 text-primary font-semibold'
                      : 'border-border bg-surface-alt/50 text-ink-muted'
                  }`}
                >
                  <span className="font-mono">{done ? '✓' : s.num}</span>
                  <span className="truncate">{s.label}</span>
                </div>
              );
            })}
          </div>
        )}

        {error && (
          <p className="text-xs text-danger bg-red-500/10 border border-danger/40 rounded-lg p-2.5">
            {error}
          </p>
        )}
        {message && step !== 4 && (
          <p className="text-xs text-success bg-emerald-500/10 border border-emerald-500/40 rounded-lg p-2.5">
            {message}
          </p>
        )}

        {step === 1 && (
          <form onSubmit={handleSendOtp} className="space-y-4">
            <p className="text-xs text-ink-muted">
              Enter your registered {isOfficer ? 'official' : 'College'} email address to receive a 6-digit password reset code.
            </p>
            <div>
              <label className="text-xs font-medium text-ink-muted">{isOfficer ? 'Email Address' : 'College Email Address'}</label>
              <div className="relative mt-1">
                <Mail className="w-4 h-4 text-ink-muted absolute left-3 top-1/2 -translate-y-1/2 pointer-events-none" />
                <input
                  type="email"
                  required
                  disabled={submitting}
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  placeholder={isOfficer ? 'officer@nitandhra.ac.in' : 'student@nitandhra.ac.in'}
                  className="enterprise-input pl-10"
                />
              </div>
            </div>
            <button type="submit" disabled={submitting || resendCooldown > 0} className="btn-primary w-full text-xs">
              {submitting ? (
                <span className="inline-flex items-center gap-1.5">
                  <RefreshCw className="w-3.5 h-3.5 animate-spin" /> Sending Reset OTP...
                </span>
              ) : resendCooldown > 0 ? (
                `Wait ${resendCooldown}s before resending`
              ) : (
                'Send Reset OTP'
              )}
            </button>
          </form>
        )}

        {step === 2 && (
          <form onSubmit={handleVerifyOtp} className="space-y-4">
            <p className="text-xs text-ink-muted">
              Enter the 6-digit verification code sent to <strong className="text-ink">{email.trim()}</strong>.
            </p>
            <div>
              <label className="text-xs font-medium text-ink-muted">6-Digit OTP</label>
              <div className="relative mt-1">
                <KeyRound className="w-4 h-4 text-ink-muted absolute left-3 top-1/2 -translate-y-1/2 pointer-events-none" />
                <input
                  type="text"
                  inputMode="numeric"
                  required
                  maxLength={6}
                  disabled={submitting}
                  value={otp}
                  onChange={(e) => setOtp(e.target.value.replace(/\D/g, '').slice(0, 6))}
                  placeholder="Enter 6-digit OTP"
                  className="enterprise-input pl-10 font-mono tracking-widest"
                />
              </div>
            </div>
            <div className="flex items-center justify-between text-[11px]">
              <button
                type="button"
                disabled={submitting || resendCooldown > 0}
                onClick={handleSendOtp}
                className={`font-semibold ${accentText} hover:underline disabled:opacity-50`}
              >
                {resendCooldown > 0 ? `Resend OTP (${resendCooldown}s)` : 'Resend OTP'}
              </button>
              <button
                type="button"
                disabled={submitting}
                onClick={() => { setStep(1); setError(''); setMessage(''); setOtp(''); }}
                className="text-ink-muted hover:text-ink"
              >
                Change email
              </button>
            </div>
            <button type="submit" disabled={submitting || otp.length !== 6} className="btn-primary w-full text-xs">
              {submitting ? 'Verifying OTP...' : 'Verify OTP'}
            </button>
          </form>
        )}

        {step === 3 && (
          <form onSubmit={handleResetPassword} className="space-y-4">
            <div>
              <label className="text-xs font-medium text-ink-muted">New Password</label>
              <div className="relative mt-1">
                <Lock className="w-4 h-4 text-ink-muted absolute left-3 top-1/2 -translate-y-1/2 pointer-events-none" />
                <input
                  type={showNewPwd ? 'text' : 'password'}
                  required
                  minLength={6}
                  disabled={submitting}
                  value={newPassword}
                  onChange={(e) => setNewPassword(e.target.value)}
                  placeholder="Minimum 6 characters"
                  className="enterprise-input pl-10 pr-10"
                />
                <button
                  type="button"
                  onClick={() => setShowNewPwd((v) => !v)}
                  aria-label="Toggle new password visibility"
                  className="absolute right-3 top-1/2 -translate-y-1/2 text-ink-muted hover:text-ink"
                >
                  {showNewPwd ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
                </button>
              </div>
            </div>
            <div>
              <label className="text-xs font-medium text-ink-muted">Confirm New Password</label>
              <div className="relative mt-1">
                <Lock className="w-4 h-4 text-ink-muted absolute left-3 top-1/2 -translate-y-1/2 pointer-events-none" />
                <input
                  type={showConfirmPwd ? 'text' : 'password'}
                  required
                  minLength={6}
                  disabled={submitting}
                  value={confirmPassword}
                  onChange={(e) => setConfirmPassword(e.target.value)}
                  placeholder="Re-enter new password"
                  className="enterprise-input pl-10 pr-10"
                />
                <button
                  type="button"
                  onClick={() => setShowConfirmPwd((v) => !v)}
                  aria-label="Toggle confirm password visibility"
                  className="absolute right-3 top-1/2 -translate-y-1/2 text-ink-muted hover:text-ink"
                >
                  {showConfirmPwd ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
                </button>
              </div>
            </div>
            <button type="submit" disabled={submitting} className="btn-primary w-full text-xs">
              {submitting ? 'Resetting Password...' : 'Reset Password'}
            </button>
          </form>
        )}

        {step === 4 && (
          <div className="space-y-4 text-center py-2">
            <div className="w-12 h-12 rounded-full bg-emerald-500/15 text-success mx-auto flex items-center justify-center">
              <CheckCircle2 className="w-6 h-6" />
            </div>
            <div className="space-y-1">
              <p className="text-sm font-bold text-ink">Password Updated</p>
              <p className="text-xs text-ink-muted">{message}</p>
            </div>
            <button type="button" onClick={onClose} className="btn-primary w-full text-xs">
              Return to Sign In
            </button>
          </div>
        )}
      </div>
    </div>
  );
}
