import { createRoot } from 'react-dom/client';
import '@fontsource-variable/familjen-grotesk';
import './styles/tokens.css';
import './styles/base.css';
import './ui/controls.css';
import './ui/page.css';
import './ui/table.css';
import { createApi } from './api/client';
import { App } from './app/App';
import { StartFailed } from './app/StartFailed';
import { openSession } from './auth/session';
import { loadConfig } from './config';

async function start() {
  // Asked for early, because the first text appears only after the sign-in.
  void document.fonts.load('1rem "Familjen Grotesk Variable"');
  const root = createRoot(document.getElementById('root') as HTMLElement);
  try {
    const { issuer, sampleData } = await loadConfig();
    const session = await openSession(issuer);
    if (session) root.render(<App value={{ api: createApi(session), session, sampleData }} />);
  } catch {
    root.render(<StartFailed />);
  }
}

void start();
