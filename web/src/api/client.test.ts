import { describe, expect, it } from 'vitest';
import type { Session } from '../auth/session';
import { AnswerLost, answer, createApi, outcome, Refused } from './client';

const session: Session = {
  name: 'operator',
  subject: 'anna',
  can: () => true,
  token: () => Promise.resolve('token-1'),
  signIn: () => Promise.resolve(),
  signOut: () => Promise.resolve(),
};
const get = (send: typeof fetch) => answer(createApi(session, send).GET('/v1/accounts'));
const json = (status: number, body: unknown, headers = {}) =>
  Promise.resolve(
    new Response(JSON.stringify(body), {
      status,
      headers: { 'Content-Type': 'application/json', ...headers },
    }),
  );

describe('answer', () => {
  it('sends the token and returns the body', async () => {
    let authorization: string | null = null;
    const page = await get((request) => {
      authorization = (request as Request).headers.get('Authorization');
      return json(200, { items: [], nextCursor: null });
    });
    expect(page.items).toEqual([]);
    expect(authorization).toBe('Bearer token-1');
  });

  it('tells a refusal from a lost answer', async () => {
    const refusal = get(() =>
      json(422, { status: 422, code: 'insufficient_funds', detail: 'Not enough', title: 'x' }),
    );
    await expect(refusal).rejects.toMatchObject({ code: 'insufficient_funds', message: 'Not enough' });
    await expect(refusal).rejects.toBeInstanceOf(Refused);
    await expect(get(() => Promise.reject(new TypeError('Failed to fetch')))).rejects.toBeInstanceOf(
      AnswerLost,
    );
    await expect(get(() => json(503, {}))).rejects.toBeInstanceOf(AnswerLost);
    await expect(get(() => Promise.resolve(new Response('<html>', { status: 502 })))).rejects.toBeInstanceOf(
      AnswerLost,
    );
  });

  it('tells a refusal of the service from one of something on the way', async () => {
    const problem = { 'Content-Type': 'application/problem+json' };
    await expect(get(() => json(422, { code: 'x' }, problem))).rejects.toMatchObject({ fromService: true });
    await expect(get(() => json(422, {}, problem))).rejects.toMatchObject({ fromService: false });
    await expect(get(() => json(429, { code: 'x' }))).rejects.toMatchObject({ fromService: false });
    await expect(get(() => json(408, {}))).rejects.toBeInstanceOf(AnswerLost);
  });

  it('names the fields of a malformed request', async () => {
    const violations = [{ field: 'name', message: 'must not be blank' }];
    await expect(
      get(() => json(400, { code: 'invalid_request', detail: 'Invalid values.', violations })),
    ).rejects.toThrow('Invalid values. name: must not be blank.');
  });

  it('knows a repeated answer', async () => {
    const send = (headers: Record<string, string>) =>
      outcome(createApi(session, () => json(200, { items: [] }, headers)).GET('/v1/accounts'));
    expect((await send({})).repeated).toBe(false);
    expect((await send({ 'Idempotency-Replayed': 'true' })).repeated).toBe(true);
  });
});
