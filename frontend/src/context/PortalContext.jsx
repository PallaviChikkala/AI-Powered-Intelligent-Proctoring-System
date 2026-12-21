import React, { createContext, useContext, useEffect, useState } from 'react';
import { api } from '../api/client';

const PortalContext = createContext(null);

export function PortalProvider({ children }) {
  const [students, setStudents] = useState([]);
  const [selectedStudentId, setSelectedStudentId] = useState(() => {
    const saved = localStorage.getItem('uni_proctor_active_student_id');
    return saved ? Number(saved) : 1;
  });
  const [loadingStudents, setLoadingStudents] = useState(true);

  const refreshStudents = async () => {
    try {
      const res = await api.get('/students');
      const list = res.data?.data || [];
      setStudents(list);
      if (list.length > 0 && !list.some((s) => s.id === selectedStudentId)) {
        setSelectedStudentId(list[0].id);
      }
    } catch {
      // Backend may still be starting up
    } finally {
      setLoadingStudents(false);
    }
  };

  useEffect(() => {
    refreshStudents();
  }, []);

  useEffect(() => {
    if (selectedStudentId) {
      localStorage.setItem('uni_proctor_active_student_id', String(selectedStudentId));
    }
  }, [selectedStudentId]);

  const activeStudent = students.find((s) => s.id === selectedStudentId) || students[0] || null;

  return (
    <PortalContext.Provider
      value={{
        students,
        selectedStudentId: activeStudent?.id || selectedStudentId,
        setSelectedStudentId,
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
