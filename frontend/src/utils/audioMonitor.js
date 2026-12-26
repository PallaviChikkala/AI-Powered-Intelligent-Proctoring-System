/**
 * Configurable relative microphone monitoring parameters.
 * Note: Browser Web Audio API values are relative input levels (0.0 - 1.0 RMS),
 * NOT calibrated real-world decibel (dB SPL) measurements.
 */
export const AUDIO_MONITOR_CONFIG = {
  moderateRmsFloor: 0.055,
  loudRmsFloor: 0.175,
  moderateAboveBaseline: 0.04,
  loudAboveBaseline: 0.125,
  sustainedLoudMs: 2500, // Ignore brief clicks/coughs/keyboard typing
  quietRecoveryMs: 2200, // Reset active incident only after noise subsides
  baselineSampleMs: 1200, // Measure initial ambient baseline during readiness
  sampleIntervalMs: 120,
  fftSize: 1024,
  smoothingEmaAlpha: 0.35
};

export function classifyMicrophoneError(err) {
  const name = String(err?.name || '');
  const msg = String(err?.message || '');
  if (name === 'NotAllowedError' || name === 'PermissionDeniedError' || /denied|permission/i.test(msg)) {
    return {
      code: 'DENIED',
      permissionStatus: 'DENIED',
      deviceStatus: 'UNKNOWN',
      message: 'Microphone permission was denied. Enable microphone access in your browser site settings and click Test Microphone again.'
    };
  }
  if (name === 'NotFoundError' || name === 'DevicesNotFoundError' || /not found|no audio/i.test(msg)) {
    return {
      code: 'NO_DEVICE',
      permissionStatus: 'UNKNOWN',
      deviceStatus: 'NOT_CONNECTED',
      message: 'No microphone device was detected. Connect a working microphone and click Test Microphone again.'
    };
  }
  if (name === 'NotReadableError' || name === 'TrackStartError' || /in use|readable/i.test(msg)) {
    return {
      code: 'UNAVAILABLE',
      permissionStatus: 'GRANTED',
      deviceStatus: 'BUSY',
      message: 'Microphone is unavailable or currently used by another application. Close other audio apps and retry.'
    };
  }
  if (name === 'NotSupportedError' || /unsupported|unavailable/i.test(msg)) {
    return {
      code: 'UNSUPPORTED',
      permissionStatus: 'UNSUPPORTED',
      deviceStatus: 'UNAVAILABLE',
      message: 'This browser does not support microphone access (MediaDevices API). Use Chrome, Edge, or Firefox over localhost/HTTPS.'
    };
  }
  return {
    code: 'UNAVAILABLE',
    permissionStatus: 'UNKNOWN',
    deviceStatus: 'UNAVAILABLE',
    message: msg || 'Unable to access microphone. Verify your device and browser permissions.'
  };
}

export async function requestRealMicrophoneStream() {
  if (typeof navigator === 'undefined' || !navigator.mediaDevices?.getUserMedia) {
    const e = new Error('Browser MediaDevices API is not supported.');
    e.name = 'NotSupportedError';
    throw e;
  }

  // Prefer disabling automatic gain control/noise suppression so ambient noise readings stay realistic
  let stream;
  try {
    stream = await navigator.mediaDevices.getUserMedia({
      audio: {
        echoCancellation: false,
        noiseSuppression: false,
        autoGainControl: false
      },
      video: false
    });
  } catch (err) {
    // Only fall back to default constraints if the device specifically rejected the constraints
    if (err?.name === 'OverconstrainedError' || err?.name === 'TypeError') {
      stream = await navigator.mediaDevices.getUserMedia({ audio: true, video: false });
    } else {
      throw err;
    }
  }

  const audioTracks = stream.getAudioTracks();
  if (!audioTracks.length || !audioTracks.some((t) => t.readyState === 'live')) {
    stream.getTracks().forEach((t) => t.stop());
    const e = new Error('No live audio input track was returned by the microphone.');
    e.name = 'NotFoundError';
    throw e;
  }

  const primaryTrack = audioTracks[0];
  let deviceCount = 1;
  try {
    if (navigator.mediaDevices.enumerateDevices) {
      const devices = await navigator.mediaDevices.enumerateDevices();
      const inputs = devices.filter((d) => d.kind === 'audioinput');
      if (inputs.length > 0) deviceCount = inputs.length;
    }
  } catch {}

  const settings = primaryTrack.getSettings ? primaryTrack.getSettings() : {};
  return {
    stream,
    deviceLabel: primaryTrack.label || 'Connected Microphone',
    deviceCount,
    autoGainControl: settings.autoGainControl
  };
}

export function computeEffectiveThresholds(baselineRms = 0, config = AUDIO_MONITOR_CONFIG) {
  const safeBase = Math.max(0, Math.min(0.12, Number(baselineRms) || 0));
  return {
    moderate: Math.max(config.moderateRmsFloor, safeBase + config.moderateAboveBaseline),
    loud: Math.max(config.loudRmsFloor, safeBase + config.loudAboveBaseline)
  };
}

export function measureTrackLevel(analyser, floatBuf, byteBuf) {
  let sumSq = 0;
  let peak = 0;
  if (typeof analyser.getFloatTimeDomainData === 'function') {
    analyser.getFloatTimeDomainData(floatBuf);
    for (let i = 0; i < floatBuf.length; i++) {
      const s = floatBuf[i];
      sumSq += s * s;
      const abs = Math.abs(s);
      if (abs > peak) peak = abs;
    }
    const rms = Math.sqrt(sumSq / floatBuf.length);
    return { rms, peak };
  }
  analyser.getByteTimeDomainData(byteBuf);
  for (let i = 0; i < byteBuf.length; i++) {
    const s = (byteBuf[i] - 128) / 128;
    sumSq += s * s;
    const abs = Math.abs(s);
    if (abs > peak) peak = abs;
  }
  const rms = Math.sqrt(sumSq / byteBuf.length);
  return { rms, peak };
}

/**
 * Starts real-time Web Audio RMS/peak monitoring on an active MediaStream (no recording).
 * Returns a stop() cleanup function that closes the AudioContext without stopping the caller's stream.
 */
export function startAudioLevelMonitor({
  stream,
  baselineRms = 0,
  config = AUDIO_MONITOR_CONFIG,
  onSample,
  onSustainedLoud,
  onNoiseCleared,
  onTrackEnded
}) {
  const AudioCtx = window.AudioContext || window.webkitAudioContext;
  if (!AudioCtx || !stream) {
    return () => {};
  }

  const audioTrack = stream.getAudioTracks()[0];
  if (!audioTrack || audioTrack.readyState !== 'live') {
    onTrackEnded?.();
    return () => {};
  }

  const audioCtx = new AudioCtx();
  if (audioCtx.state === 'suspended') {
    audioCtx.resume().catch(() => {});
  }
  const source = audioCtx.createMediaStreamSource(stream);
  const analyser = audioCtx.createAnalyser();
  analyser.fftSize = config.fftSize;
  source.connect(analyser);

  const floatBuf = new Float32Array(analyser.fftSize);
  const byteBuf = new Uint8Array(analyser.fftSize);

  let smoothedRms = 0;
  let loudSinceMs = null;
  let quietSinceMs = null;
  let incidentActive = false;
  let stopped = false;

  const thresholds = computeEffectiveThresholds(baselineRms, config);

  const handleEnded = () => {
    if (stopped) return;
    stop();
    onTrackEnded?.();
  };
  audioTrack.addEventListener('ended', handleEnded);

  const intervalId = setInterval(() => {
    if (stopped) return;
    if (audioTrack.readyState !== 'live') {
      handleEnded();
      return;
    }

    const now = Date.now();
    const { rms, peak } = measureTrackLevel(analyser, floatBuf, byteBuf);
    smoothedRms = smoothedRms === 0
      ? rms
      : config.smoothingEmaAlpha * rms + (1 - config.smoothingEmaAlpha) * smoothedRms;

    // Relative display scale (0 - 100%)
    const meterPercent = Math.min(100, Math.round(smoothedRms * 260));
    const peakPercent = Math.min(100, Math.round(peak * 100));

    let noiseLevel = 'QUIET';
    if (smoothedRms >= thresholds.loud) {
      noiseLevel = 'LOUD';
      quietSinceMs = null;
      if (loudSinceMs === null) {
        loudSinceMs = now;
      }
      const heldMs = now - loudSinceMs;
      if (heldMs >= config.sustainedLoudMs && !incidentActive) {
        incidentActive = true;
        onSustainedLoud?.({
          rms: Number(smoothedRms.toFixed(4)),
          peak: Number(peak.toFixed(4)),
          meterPercent,
          thresholdRms: Number(thresholds.loud.toFixed(4)),
          heldMs,
          occurredAt: new Date(now).toISOString()
        });
      }
    } else {
      loudSinceMs = null;
      if (smoothedRms >= thresholds.moderate) {
        noiseLevel = 'MODERATE';
      }
      if (incidentActive) {
        if (quietSinceMs === null) {
          quietSinceMs = now;
        } else if (now - quietSinceMs >= config.quietRecoveryMs) {
          incidentActive = false;
          quietSinceMs = null;
          onNoiseCleared?.();
        }
      }
    }

    onSample?.({
      rms: Number(smoothedRms.toFixed(4)),
      peak: Number(peak.toFixed(4)),
      meterPercent,
      peakPercent,
      noiseLevel,
      thresholds,
      sustainedLoud: incidentActive,
      heldLoudMs: loudSinceMs ? now - loudSinceMs : 0
    });
  }, config.sampleIntervalMs);

  const stop = () => {
    if (stopped) return;
    stopped = true;
    clearInterval(intervalId);
    audioTrack.removeEventListener('ended', handleEnded);
    try { source.disconnect(); } catch {}
    try { analyser.disconnect(); } catch {}
    audioCtx.close().catch(() => {});
  };

  return stop;
}
