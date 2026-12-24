import React, { createContext, useContext, useEffect, useState } from 'react';
import { api } from '../api/client';

const AuthContext = createContext(null);

function saveTabToken(token) {
  try {
    if (token) sessionStorage.setItem('uniproctor_tab_token', token);
    else sessionStorage.removeItem('uniproctor_tab_token');
  } catch {}
}

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null);
  const [loading, setLoading] = useState(true);

  const refreshProfile = async () => {
    try {
      const res = await api.get('/auth/profile', { withCredentials: true });
      setUser(res.data?.data || null);
    } catch {
      setUser(null);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    refreshProfile();
  }, []);

  const loginStudent = async (payload) => {
    const res = await api.post('/auth/student/login', payload, { withCredentials: true });
    const profile = res.data?.data || null;
    if (profile?.accessToken) {
      saveTabToken(profile.accessToken);
    }
    setUser(profile);
    return profile;
  };

  const loginOfficer = async (payload) => {
    const res = await api.post('/auth/officer/login', payload, { withCredentials: true });
    const profile = res.data?.data || null;
    if (profile?.accessToken) {
      saveTabToken(profile.accessToken);
    }
    setUser(profile);
    return profile;
  };

  const logout = async () => {
    saveTabToken(null);
    try {
      await api.post('/auth/logout', {}, { withCredentials: true });
    } finally {
      setUser(null);
    }
  };

  return (
    <AuthContext.Provider value={{ user, loading, loginStudent, loginOfficer, logout, refreshProfile }}>
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth must be used inside AuthProvider');
  return ctx;
}
