import React, { createContext, useContext, useRef, useState } from 'react';

const ProctoringStreamContext = createContext(null);

export function ProctoringStreamProvider({ children }) {
  const cameraStreamRef = useRef(null);
  const micStreamRef = useRef(null);
  const screenStreamRef = useRef(null);

  const [cameraActive, setCameraActive] = useState(false);
  const [micActive, setMicActive] = useState(false);
  const [screenActive, setScreenActive] = useState(false);

  const setCameraStream = (stream) => {
    if (cameraStreamRef.current && cameraStreamRef.current !== stream) {
      cameraStreamRef.current.getTracks().forEach((t) => t.stop());
    }
    cameraStreamRef.current = stream;
    setCameraActive(Boolean(stream && stream.getVideoTracks().some((t) => t.readyState === 'live')));
  };

  const setMicStream = (stream) => {
    if (micStreamRef.current && micStreamRef.current !== stream) {
      micStreamRef.current.getTracks().forEach((t) => t.stop());
    }
    micStreamRef.current = stream;
    setMicActive(Boolean(stream && stream.getAudioTracks().some((t) => t.readyState === 'live')));
  };

  const setScreenStream = (stream) => {
    if (screenStreamRef.current && screenStreamRef.current !== stream) {
      screenStreamRef.current.getTracks().forEach((t) => t.stop());
    }
    screenStreamRef.current = stream;
    setScreenActive(Boolean(stream && stream.getVideoTracks().some((t) => t.readyState === 'live')));
  };

  const stopAllStreams = () => {
    [cameraStreamRef, micStreamRef, screenStreamRef].forEach((ref) => {
      if (ref.current) {
        ref.current.getTracks().forEach((t) => t.stop());
        ref.current = null;
      }
    });
    setCameraActive(false);
    setMicActive(false);
    setScreenActive(false);
  };

  return (
    <ProctoringStreamContext.Provider
      value={{
        cameraStreamRef,
        micStreamRef,
        screenStreamRef,
        cameraActive,
        micActive,
        screenActive,
        setCameraActive,
        setMicActive,
        setScreenActive,
        setCameraStream,
        setMicStream,
        setScreenStream,
        stopAllStreams
      }}
    >
      {children}
    </ProctoringStreamContext.Provider>
  );
}

export function useProctoringStreams() {
  const ctx = useContext(ProctoringStreamContext);
  if (!ctx) throw new Error('useProctoringStreams must be used within ProctoringStreamProvider');
  return ctx;
}
