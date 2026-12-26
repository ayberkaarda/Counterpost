import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { AnswerLost, Refused } from '../api/client';
import { SessionExpired, SessionUnavailable } from '../auth/session';
import type { Operation } from './commands';
import { createOperations, type Draft } from './operations';

const words = { deed: 'x', notDone: 'x', once: 'x', where: { name: 'x', path: '/' } };
const draft: Draft<'deposit'> = {
  kind: 'deposit',
  target: 'CUST-0417',
  input: { accountId: 'CUST-0417', amount: 500, currency: 'EUR' },
  words,
};
const carryOut = vi.fn();
const session = (subject = 'anna', can = true) => ({ subject, can: () => can });
const create = (subject?: string) => createOperations(carryOut, session(subject));
const sent = () => carryOut.mock.calls.map(([operation]) => operation as Operation);

beforeEach(() => {
  carryOut.mockReset();
});
afterEach(() => {
  vi.useRealTimers();
});

/** An operation whose first attempt got no answer. */
async function lost(operations = create()) {
  carryOut.mockRejectedValueOnce(new AnswerLost());
  expect(await operations.send(draft)).toMatchObject({ status: 'lost' });
  const operation = operations.find('deposit', 'CUST-0417');
  if (!operation) throw new Error('It is not kept.');
  return { operations, operation };
}

it('keeps the key and the content until the outcome is known', async () => {
  const { operations, operation } = await lost();
  expect(operations.unanswered()).toEqual([operation]);
  await expect(operations.send(draft)).rejects.toThrow('no answer yet');

  carryOut.mockResolvedValueOnce('done');
  expect(await operations.sendAgain(operation)).toEqual({ status: 'done', result: 'done' });
  expect(sent()[1]).toEqual(sent()[0]);
  expect(operations.unanswered()).toEqual([]);
  expect(sessionStorage).toHaveLength(0);
});

it.each([
  new Refused(429, 'unknown', 'Too many requests'),
  new Refused(413, 'file_too_large', 'x', true),
  new Refused(401, 'unauthenticated', 'x', true),
  new Refused(403, 'forbidden', 'x', true),
  new Refused(404, 'unknown', 'A page of a proxy'),
  new Refused(422, 'idempotency_key_reused', 'x', true),
  new SessionExpired(),
  new SessionUnavailable(),
  new AnswerLost(),
])('still does not know the outcome when the second attempt fails with %s', async (error) => {
  const { operations, operation } = await lost();
  carryOut.mockRejectedValueOnce(error);
  expect(await operations.sendAgain(operation)).toEqual({ status: 'lost', error });
  expect(operations.unanswered()).toEqual([operation]);
});

it.each([400, 404, 409, 422])('takes a %i of the service for an answer', async (status) => {
  const { operations, operation } = await lost();
  carryOut.mockRejectedValueOnce(new Refused(status, 'some_code', 'x', true));
  expect(await operations.sendAgain(operation)).toMatchObject({ status: 'refused' });
  expect(operations.unanswered()).toEqual([]);
});

it('forgets what was refused at the first attempt and uses a new key for the next', async () => {
  const operations = create();
  carryOut.mockRejectedValueOnce(new SessionUnavailable()).mockResolvedValueOnce('done');
  expect(await operations.send(draft)).toMatchObject({ status: 'refused' });
  expect(sessionStorage).toHaveLength(0);
  await operations.send(draft);
  expect(sent()[1]?.key).not.toBe(sent()[0]?.key);
});

it('stores an operation before it is sent, for the same person only', () => {
  carryOut.mockReturnValue(new Promise(() => undefined));
  void create().send(draft);
  // The page is gone before the answer comes. A new one, perhaps after a new sign in, knows the operation.
  const [operation] = create().unanswered();
  expect(operation).toEqual(sent()[0]);
  expect(create('berta').unanswered()).toEqual([]);
  expect(create('anna').unanswered()).toHaveLength(1);
});

it('does not send again once the service may have forgotten the key', async () => {
  vi.useFakeTimers({ now: Date.parse('2026-03-01T00:00:00Z') });
  const { operations, operation } = await lost();
  vi.setSystemTime(Date.parse('2026-03-01T23:00:00Z'));
  expect(await operations.sendAgain(operation)).toEqual({ status: 'lost', error: null });
  expect(carryOut).toHaveBeenCalledTimes(1);
  expect(operations.unanswered()).toEqual([operation]);
  operations.forget(operation);
  expect(operations.unanswered()).toEqual([]);
});

it('works without room in the storage, and warns before the page is closed', async () => {
  const full = Object.assign(Object.create(Storage.prototype) as Storage, {
    setItem: () => {
      throw new DOMException('Full', 'QuotaExceededError');
    },
    removeItem: () => undefined,
  });
  const { operations, operation } = await lost(createOperations(carryOut, session(), undefined, full));
  const closing = new Event('beforeunload', { cancelable: true });
  window.dispatchEvent(closing);
  expect(closing.defaultPrevented).toBe(true);
  carryOut.mockResolvedValueOnce('done');
  expect(await operations.sendAgain(operation)).toMatchObject({ status: 'done' });
});

it('asks for the permission again when it sends', async () => {
  const operations = createOperations(carryOut, session('anna', false));
  expect(await operations.send(draft)).toMatchObject({ status: 'refused', error: { status: 403 } });
  expect(carryOut).not.toHaveBeenCalled();
});

it('stores no large file, so that there is room for what moves money', () => {
  const setItem = vi.spyOn(Storage.prototype, 'setItem');
  void create().send({
    kind: 'compare',
    target: '',
    input: { date: '2026-12-26', text: 'x'.repeat(1_000_001) },
    words: {} as Operation['words'],
  });
  expect(setItem).not.toHaveBeenCalled();
  setItem.mockRestore();
});
