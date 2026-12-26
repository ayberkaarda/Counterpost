import { createRoot } from 'react-dom/client';
import { answer, createApi } from './api/client';
import { openSession } from './auth/session';
import { loadConfig } from './config';

async function start() {
  const { issuer } = await loadConfig();
  const session = await openSession(issuer);
  if (!session) return;
  const page = await answer(createApi(session).GET('/v1/accounts'));
  createRoot(document.getElementById('root') as HTMLElement).render(
    <p>
      {session.name}: {page.items.length} accounts
    </p>,
  );
}

void start();
