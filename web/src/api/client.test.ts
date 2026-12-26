import { describe, expect, it } from 'vitest';
import type { Session } from '../auth/session';
import { AnswerLost, answer, createApi, Refused } from './client';

const session: Session = {
  name: 'operator',
  can: () => true,
  token: () => Promise.resolve('token-1'),
  signIn: () => Promise.resolve(),
  signOut: () => Promise.resolve(),
};
const get = (send: typeof fetch) => answer(createApi(session, send).GET('/v1/accounts'));
const json = (status: number, body: unknown) =>
  Promise.resolve(
    new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } }),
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
});
