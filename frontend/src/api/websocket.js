import { Client } from '@stomp/stompjs';
import SockJS from 'sockjs-client';

export function createProctoringSocket({
  attemptId,
  onAttemptAlert,
  onMonitoring,
  onViolation,
  onNotification,
  onStatusChange
}) {
  const wsUrl = (import.meta.env.VITE_WS_URL || '/ws-proctoring').replace(/\/+$/, '');
  const client = new Client({
    webSocketFactory: () => new SockJS(wsUrl),
    reconnectDelay: 2000,
    onConnect: () => {
      onStatusChange?.('CONNECTED');
      if (attemptId && onAttemptAlert) {
        client.subscribe(`/topic/attempts/${attemptId}/alerts`, (msg) => {
          try {
            onAttemptAlert(JSON.parse(msg.body));
          } catch {}
        });
      }
      if (onMonitoring) {
        client.subscribe('/topic/monitoring', (msg) => {
          try {
            onMonitoring(JSON.parse(msg.body));
          } catch {}
        });
      }
      if (onViolation) {
        client.subscribe('/topic/violations', (msg) => {
          try {
            onViolation(JSON.parse(msg.body));
          } catch {}
        });
      }
      if (onNotification) {
        client.subscribe('/topic/notifications', (msg) => {
          try {
            onNotification(JSON.parse(msg.body));
          } catch {}
        });
      }
    },
    onDisconnect: () => onStatusChange?.('DISCONNECTED'),
    onStompError: () => onStatusChange?.('ERROR')
  });

  client.activate();
  return () => client.deactivate();
}
