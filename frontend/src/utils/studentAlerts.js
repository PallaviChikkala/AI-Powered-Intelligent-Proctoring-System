/**
 * Maps internal proctoring event codes to short, clear, student-friendly alerts.
 * Guarantees no technical measurements (yaw, pitch, roll, degrees, confidence,
 * RMS, coordinates, processing times, or raw AI event names) are shown to students.
 */
const STUDENT_ALERT_MAP = {
  // Head pose
  HEAD_POSE: {
    group: 'HEAD_POSE',
    title: 'Look at Your Screen',
    message: 'Please look at your screen.'
  },
  HEAD_TILT: {
    group: 'HEAD_POSE',
    title: 'Look at Your Screen',
    message: 'Please look at your screen.'
  },
  PROLONGED_LOOKING_LEFT: {
    group: 'HEAD_POSE',
    title: 'Look at Your Screen',
    message: 'Please look at your screen.'
  },
  PROLONGED_LOOKING_RIGHT: {
    group: 'HEAD_POSE',
    title: 'Look at Your Screen',
    message: 'Please look at your screen.'
  },
  PROLONGED_LOOKING_UP: {
    group: 'HEAD_POSE',
    title: 'Look at Your Screen',
    message: 'Please look at your screen.'
  },
  PROLONGED_LOOKING_DOWN: {
    group: 'HEAD_POSE',
    title: 'Look at Your Screen',
    message: 'Please look at your screen.'
  },
  ABNORMAL_HEAD_POSE: {
    group: 'HEAD_POSE',
    title: 'Look at Your Screen',
    message: 'Please look at your screen.'
  },
  SUSPICIOUS_HEAD_MOVEMENT: {
    group: 'HEAD_POSE',
    title: 'Look at Your Screen',
    message: 'Please look at your screen.'
  },

  // Eye gaze
  EYE_GAZE: {
    group: 'EYE_GAZE',
    title: 'Stay Focused on Screen',
    message: 'Please focus on your examination screen.'
  },
  PROLONGED_LOOKING_AWAY: {
    group: 'EYE_GAZE',
    title: 'Stay Focused on Screen',
    message: 'Please focus on your examination screen.'
  },
  SUSPICIOUS_EYE_GAZE: {
    group: 'EYE_GAZE',
    title: 'Stay Focused on Screen',
    message: 'Please focus on your examination screen.'
  },

  // Multiple faces / additional person
  MULTIPLE_FACES_DETECTED: {
    group: 'MULTIPLE_PEOPLE',
    title: 'Another Person Detected',
    message: 'Another person has been detected. Please ensure you are alone.'
  },
  ADDITIONAL_PERSON_DETECTED: {
    group: 'MULTIPLE_PEOPLE',
    title: 'Another Person Detected',
    message: 'Another person has been detected. Please ensure you are alone.'
  },

  // Face missing
  FACE_NOT_DETECTED: {
    group: 'FACE_MISSING',
    title: 'Face Not Visible',
    message: 'Please keep your face clearly visible on the camera.'
  },

  // Mobile phone
  PHONE_DETECTED: {
    group: 'PHONE',
    title: 'Mobile Phone Detected',
    message: 'Mobile phone detected. Please remove it from your surroundings.'
  },
  MOBILE_PHONE_DETECTED: {
    group: 'PHONE',
    title: 'Mobile Phone Detected',
    message: 'Mobile phone detected. Please remove it from your surroundings.'
  },
  POSSIBLE_PHONE_DETECTED: {
    group: 'PHONE_CAUTION',
    title: 'Check Your Surroundings',
    message: 'Please ensure no mobile phone is near your examination area.'
  },

  // Audio / noise
  EXCESSIVE_NOISE_DETECTED: {
    group: 'NOISE',
    title: 'Background Noise Detected',
    message: 'Background noise detected. Please maintain a quiet examination environment.'
  },
  MICROPHONE_DISCONNECTED: {
    group: 'MIC_DISCONNECTED',
    title: 'Microphone Disconnected',
    message: 'Your microphone is disconnected. Please reconnect it.'
  },

  // Devices & screen share
  SCREEN_SHARE_INTERRUPTED: {
    group: 'SCREEN_SHARE',
    title: 'Screen Sharing Stopped',
    message: 'Screen sharing has stopped. Please enable it again.'
  },
  SCREEN_SHARING_STOPPED: {
    group: 'SCREEN_SHARE',
    title: 'Screen Sharing Stopped',
    message: 'Screen sharing has stopped. Please enable it again.'
  },
  CAMERA_DISCONNECTED: {
    group: 'CAMERA_DISCONNECTED',
    title: 'Camera Disconnected',
    message: 'Your camera is disconnected. Please reconnect it.'
  },

  // Tab switching / window / fullscreen / session
  TAB_SWITCH_DETECTED: {
    group: 'TAB_SWITCH',
    title: 'Stay on Exam Tab',
    message: 'Please remain on the examination tab.'
  },
  TAB_SWITCHING: {
    group: 'TAB_SWITCH',
    title: 'Stay on Exam Tab',
    message: 'Please remain on the examination tab.'
  },
  WINDOW_FOCUS_LOST: {
    group: 'TAB_SWITCH',
    title: 'Stay on Exam Tab',
    message: 'Please remain on the examination tab.'
  },
  FULL_SCREEN_EXIT: {
    group: 'FULLSCREEN',
    title: 'Full Screen Required',
    message: 'Please remain in full-screen mode during the examination.'
  },
  DUPLICATE_SESSION_ATTEMPT: {
    group: 'DUPLICATE_SESSION',
    title: 'Extra Exam Tab Open',
    message: 'Please close any other open examination tabs.'
  },
  CONNECTION_INTERRUPTED: {
    group: 'CONNECTION',
    title: 'Connection Interrupted',
    message: 'Connection lost. Your answers are saved locally and will sync when reconnected.'
  }
};

const DEFAULT_STUDENT_ALERT = {
  group: 'GENERAL',
  title: 'Examination Notice',
  message: 'Please remain focused on your examination screen.'
};

export function getStudentAlertContent(code) {
  const key = String(code || '').trim().toUpperCase();
  const entry = STUDENT_ALERT_MAP[key] || DEFAULT_STUDENT_ALERT;
  return { ...entry, code: key || 'GENERAL' };
}

export function getStudentSubmissionLabel(code) {
  const content = getStudentAlertContent(code);
  return content.title;
}
