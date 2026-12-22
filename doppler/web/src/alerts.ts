// Bag alerts: a buzz and a notification when a bag crosses a step or hits a target.
export async function askForAlerts(): Promise<boolean> {
  if (!('Notification' in window)) return false;
  if (Notification.permission === 'granted') return true;
  if (Notification.permission === 'denied') return false;
  return (await Notification.requestPermission()) === 'granted';
}

export async function notify(title: string, body: string, url = '/') {
  navigator.vibrate?.([40, 60, 40]);
  if (!('Notification' in window) || Notification.permission !== 'granted') return;
  const reg = await navigator.serviceWorker?.getRegistration();
  if (reg) reg.showNotification(title, { body, icon: '/bagsy.png', badge: '/bagsy.png', tag: url, data: { url } });
  else new Notification(title, { body, icon: '/bagsy.png' });
}
