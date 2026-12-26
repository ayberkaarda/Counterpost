import { act, renderHook } from '@testing-library/react';
import type { ReactNode } from 'react';
import { expect, it, vi } from 'vitest';
import { createOperations, type Draft } from './operations';
import { OperationsContext, useOperation } from './useOperation';

const draft: Draft<'void'> = {
  kind: 'void',
  target: 'pay_1',
  input: {},
  words: { deed: 'x', notDone: 'x', once: 'x', where: { name: 'x', path: '/' } },
};

function render(carryOut: () => Promise<never>) {
  const operations = createOperations(carryOut, { subject: 'anna', can: () => true });
  const wrapper = ({ children }: { children: ReactNode }) => (
    <OperationsContext value={operations}>{children}</OperationsContext>
  );
  return renderHook(() => useOperation<'void'>(null), { wrapper }).result;
}

it('ignores a second click while the first is on its way', async () => {
  let finish: (value: never) => void = () => undefined;
  const carryOut = vi.fn(() => new Promise<never>((resolve) => (finish = resolve)));
  const result = render(carryOut);
  await act(async () => {
    const first = result.current.submit(draft);
    await result.current.submit(draft);
    finish('done' as never);
    await first;
  });
  expect(carryOut).toHaveBeenCalledTimes(1);
});

it('treats a success as the end', async () => {
  const carryOut = vi.fn(() => Promise.resolve('done' as never));
  const result = render(carryOut);
  await act(async () => {
    // Before React has shown the success.
    await result.current.submit(draft);
    await result.current.submit(draft);
    await result.current.sendAgain();
  });
  await act(() => result.current.submit(draft));
  expect(result.current.state).toEqual({ status: 'done', result: 'done' });
  expect(carryOut).toHaveBeenCalledTimes(1);
});
