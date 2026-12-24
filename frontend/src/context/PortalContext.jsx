import React, { createContext, useContext, useEffect, useState } from 'react';
import { api } from '../api/client';
import { useAuth } from './AuthContext';

const PortalContext = createContext(null);

export function PortalProvider({ children }) {
  const { user, loading: authLoading } = useAuth();
  const [students, setStudents] = useState([]);
  const [selectedStudentId, setSelectedStudentId] = useState(null);
  const [loadingStudents, setLoadingStudents] = useState(false);

  const refreshStudents = async () => {
    if (!user) {
      setStudents([]);
      setSelectedStudentId(null);
      setLoadingStudents(false);
      return;
    }
    setLoadingStudents(true);
    try {
      if (user.role === 'OFFICER') {
        const res = await api.get('/students');
        const list = res.data?.data || [];
        setStudents(list);
        if (list.length > 0 && !list.some((s) => s.id === selectedStudentId)) {
          setSelectedStudentId(list[0].id);
        }
      } else if (user.role === 'STUDENT' && user.studentId) {
        const res = await api.get(`/students/${user.studentId}`);
        const stu = res.data?.data;
        setStudents(stu ? [stu] : []);
        setSelectedStudentId(user.studentId);
      } else {
        setStudents([]);
        setSelectedStudentId(null);
      }
    } catch {
      // ignore if session expired or backend still starting
    } finally {
      setLoadingStudents(false);
    }
  };

  useEffect(() => {
    if (!authLoading) {
      refreshStudents();
    }
  }, [user, authLoading]);

  const effectiveStudentId =
    user?.role === 'STUDENT' ? user.studentId : (selectedStudentId || students[0]?.id || null);

  const activeStudent =
    user?.role === 'STUDENT'
      ? students.find((s) => s.id === user.studentId) || students[0] || null
      : students.find((s) => s.id === effectiveStudentId) || students[0] || null;

  return (
    <PortalContext.Provider
      value={{
        students,
        selectedStudentId: activeStudent?.id || effectiveStudentId,
        setSelectedStudentId: (id) => {
          if (user?.role === 'OFFICER') setSelectedStudentId(id);
        },
        activeStudent,
        refreshStudents,
        loadingStudents
      }}
    >
      {children}
    </PortalContext.Provider>
  );
}

export function usePortal() {
  const ctx = useContext(PortalContext);
  if (!ctx) throw new Error('usePortal must be used inside PortalProvider');
  return ctx;
}
