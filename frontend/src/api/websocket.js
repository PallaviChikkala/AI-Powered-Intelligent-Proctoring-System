import { Client } from '@stomp/stompjs';
import SockJS from 'sockjs-client';

export function createProctoringSocket({ onMonitoring, onViolation, onNotification, onStatusChange }) {
  const client = new Client({
    webSocketFactory: () => new SockJS('/ws-proctoring'),
    reconnectDelay: 5000,
    onConnect: () => {
      onStatusChange?.('CONNECTED');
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
