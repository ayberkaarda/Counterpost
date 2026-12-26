import createClient, { type Client } from 'openapi-fetch';
import type { Session } from '../auth/session';
import type { components, paths } from './schema';

export type Schemas = components['schemas'];
export type Api = Client<paths>;

/**
 * The request was refused. `code` is stable, `message` is for people. `fromService` is false if something on the way
 * refused it, for example a proxy.
 */
export class Refused extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    detail: string,
    readonly fromService = false,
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
    // The web server gives up earlier. This is for a connection that died without a word.
    fetch: (request) => send(request, { signal: AbortSignal.timeout(40_000) }),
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

/** `repeated` says that the service had carried out the same request before and only answered again. */
export interface Outcome<T> {
  data: T;
  repeated: boolean;
}

/** Waits for the answer of an operation, or throws {@link Refused} or {@link AnswerLost}. */
export async function outcome<T>(call: Promise<Result<T>>): Promise<Outcome<T>> {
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
  const { response, data } = result;
  if (response.ok && data !== undefined) {
    return { data, repeated: response.headers.get('Idempotency-Replayed') === 'true' };
  }
  // 408: something on the way stopped waiting.
  if (response.status >= 500 || response.status === 408) throw new AnswerLost();
  throw refusal(response, result.error);
}

/** Like {@link outcome}, for requests that only read. */
export async function answer<T>(call: Promise<Result<T>>): Promise<T> {
  return (await outcome(call)).data;
}

/** The fields that a malformed request got wrong. The API document does not describe them. */
interface Violations {
  violations?: { field: string; message: string }[];
}

function refusal({ status, headers }: Response, body: unknown): Refused {
  const problem = (body ?? {}) as Partial<Schemas['Problem']> & Violations;
  const detail = problem.detail ?? `The request was refused (${status}).`;
  const fields = (problem.violations ?? []).map(({ field, message }) => `${field}: ${message}.`);
  const fromService =
    headers.get('Content-Type')?.startsWith('application/problem+json') === true &&
    problem.code !== undefined;
  return new Refused(status, problem.code ?? 'unknown', [detail, ...fields].join(' '), fromService);
}
