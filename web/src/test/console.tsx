import { fireEvent, render, screen } from '@testing-library/react';
import { userEvent } from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { createApi } from '../api/client';
import { App } from '../app/App';
import type { Session } from '../auth/session';
import { service } from './service';

/** Opens a page of the console as somebody who may do everything, or only read. `leave` closes it again. */
export function open(path: string, mayWrite = true, subject = 'anna') {
  window.history.replaceState(null, '', path);
  const session: Session = {
    name: mayWrite ? 'operator' : 'auditor',
    subject,
    can: (scope) => mayWrite || scope === 'ledger:read',
    token: () => Promise.resolve('token'),
    signIn: () => Promise.resolve(),
    signOut: () => Promise.resolve(),
  };
  const { unmount } = render(<App value={{ api: createApi(session), session, sampleData: false }} />);
  return Object.assign(userEvent.setup(), { leave: unmount });
}

export const button = (name: string | RegExp) => screen.findByRole('button', { name });

/** What a browser sends to an open dialog for the Escape key. */
export const escape = () => fireEvent(screen.getByRole('dialog'), new Event('cancel', { cancelable: true }));

export const noAnswer = () => HttpResponse.error();

/** Answers an operation one time after the other and remembers what was sent. */
export function answersTo(path: string, ...answers: (() => Response | Promise<Response>)[]) {
  const sent: { key: string | null; body: unknown }[] = [];
  service.use(
    http.post(`*${path}`, async ({ request }) => {
      sent.push({ key: request.headers.get('Idempotency-Key'), body: await request.json() });
      return (answers[sent.length - 1] ?? noAnswer)();
    }),
  );
  return sent;
}
