import createClient, { type Client } from 'openapi-fetch';
import type { Session } from '../auth/session';
import type { components, paths } from './schema';

export type Schemas = components['schemas'];
export type Api = Client<paths>;

/** The service answered and refused. `code` is stable, `message` is for people. */
export class Refused extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    detail: string,
  ) {
    super(detail);
  }
}

/** Nobody knows whether the request was carried out: no answer arrived, or the server failed on the way. */
export class AnswerLost extends Error {
  constructor() {
    super('No answer arrived.');
  }
}

export function createApi(session: Session, send: typeof fetch = fetch): Api {
  const api = createClient<paths>({
    baseUrl: window.location.origin,
    // Looked up late, so that tests can replace it.
    fetch: (request) => send(request),
  });
  api.use({
    async onRequest({ request }) {
      request.headers.set('Authorization', `Bearer ${await session.token()}`);
      return request;
    },
  });
  return api;
}

interface Result<T> {
  data?: T;
  error?: unknown;
  response: Response;
}

/** Waits for the answer and returns its body, or throws {@link Refused} or {@link AnswerLost}. */
export async function answer<T>(call: Promise<Result<T>>): Promise<T> {
  let result: Result<T>;
  try {
    result = await call;
  } catch (error) {
    // fetch reports every network problem as a TypeError, and a body that is cut off as a SyntaxError.
    if (error instanceof TypeError || error instanceof SyntaxError || error instanceof DOMException) {
      throw new AnswerLost();
    }
    throw error;
  }
  if (result.response.ok && result.data !== undefined) return result.data;
  if (result.response.status >= 500) throw new AnswerLost();
  const problem = (result.error ?? {}) as Partial<Schemas['Problem']>;
  throw new Refused(
    result.response.status,
    problem.code ?? 'unknown',
    problem.detail ?? `The request was refused (${result.response.status}).`,
  );
}
