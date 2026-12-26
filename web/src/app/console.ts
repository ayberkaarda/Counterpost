import { createContext, useContext, useEffect } from 'react';
import { type Api, Refused } from '../api/client';
import { type Session, SessionExpired } from '../auth/session';

/** What every page needs: who is signed in, how to reach the service, and whether the data is real. */
export interface Console {
  api: Api;
  session: Session;
  sampleData: boolean;
}

export const ConsoleContext = createContext<Console | null>(null);

export function useConsole(): Console {
  const console = useContext(ConsoleContext);
  if (!console) throw new Error('This component needs a ConsoleContext.');
  return console;
}

export function sessionHasEnded(error: unknown): boolean {
  return error instanceof SessionExpired || (error instanceof Refused && error.status === 401);
}

export function useTitle(title: string) {
  useEffect(() => {
    document.title = `${title}, counterpost`;
  }, [title]);
}
