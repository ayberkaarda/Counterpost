import { act, renderHook } from '@testing-library/react';
import { expect, it, vi } from 'vitest';
import { SessionUnavailable } from '../auth/session';
import { AnswerLost, Refused } from './client';
import { useOperation } from './useOperation';

type Send = (input: number, key: string) => Promise<string>;

it('keeps the key and the input while the answer is unknown', async () => {
  const send = vi.fn<Send>().mockRejectedValueOnce(new AnswerLost()).mockResolvedValueOnce('txn_1');
  const { result } = renderHook(() => useOperation(send));
  await act(() => result.current.submit(500));
  expect(result.current.state.status).toBe('lost');
  await expect(result.current.submit(900)).rejects.toThrow('no answer yet');
  await act(() => result.current.sendAgain());
  expect(result.current.state).toEqual({ status: 'done', result: 'txn_1' });
  expect(send.mock.calls[1]).toEqual(send.mock.calls[0]);
});

it('stays uncertain when the session ends before the second attempt', async () => {
  const send = vi
    .fn<Send>()
    .mockRejectedValueOnce(new AnswerLost())
    .mockRejectedValueOnce(new Refused(401, 'unauthenticated', 'x'))
    .mockRejectedValueOnce(new Error('Your session has ended.'))
    .mockResolvedValueOnce('txn_1');
  const { result } = renderHook(() => useOperation(send));
  await act(() => result.current.submit(500));
  await act(() => result.current.sendAgain());
  expect(result.current.state.status).toBe('lost');
  await act(() => result.current.sendAgain());
  expect(result.current.state.status).toBe('lost');
  await act(() => result.current.sendAgain());
  expect(result.current.state.status).toBe('done');
  expect(new Set(send.mock.calls.map(([, key]) => key)).size).toBe(1);
});

it('uses a new key after a refusal', async () => {
  const send = vi
    .fn<Send>()
    .mockRejectedValueOnce(new Refused(422, 'insufficient_funds', 'x'))
    .mockResolvedValue('ok');
  const { result } = renderHook(() => useOperation(send));
  await act(() => result.current.submit(500));
  expect(result.current.state.status).toBe('refused');
  await act(() => result.current.submit(400));
  expect(send.mock.calls[1]?.[1]).not.toBe(send.mock.calls[0]?.[1]);
});

it('ignores a second click while the first is on its way', async () => {
  let finish: (value: string) => void = () => undefined;
  const send = vi.fn<Send>(() => new Promise((resolve) => (finish = resolve)));
  const { result } = renderHook(() => useOperation(send));
  await act(async () => {
    const first = result.current.submit(500);
    await result.current.submit(500);
    finish('ok');
    await first;
  });
  expect(send).toHaveBeenCalledTimes(1);
});

it('treats a success as the end', async () => {
  const send = vi.fn<Send>().mockResolvedValue('txn_1');
  const { result } = renderHook(() => useOperation(send));
  await act(async () => {
    // Before React has shown the success.
    await result.current.submit(500);
    await result.current.submit(500);
    await result.current.sendAgain();
  });
  await act(() => result.current.submit(500));
  expect(result.current.state).toEqual({ status: 'done', result: 'txn_1' });
  expect(send).toHaveBeenCalledTimes(1);
});

it('says that nothing was sent when the first attempt gets no token, but stays uncertain after a lost one', async () => {
  const send = vi
    .fn<Send>()
    .mockRejectedValueOnce(new SessionUnavailable())
    .mockRejectedValueOnce(new AnswerLost())
    .mockRejectedValueOnce(new SessionUnavailable());
  const { result } = renderHook(() => useOperation(send));
  await act(() => result.current.submit(500));
  expect(result.current.state.status).toBe('refused');
  await act(() => result.current.submit(500));
  await act(() => result.current.sendAgain());
  expect(result.current.state.status).toBe('lost');
});
