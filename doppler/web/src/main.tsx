import { createRoot } from 'react-dom/client';
import '../../kit/src/kit.css';
import './styles.css';
import { App } from './App';

createRoot(document.getElementById('root')!).render(<App />);
if ('serviceWorker' in navigator) navigator.serviceWorker.register('/sw.js').catch(() => {});
