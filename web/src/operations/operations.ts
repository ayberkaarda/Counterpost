import { AnswerLost, Refused } from '../api/client';
import type { Session } from '../auth/session';
import { type Done, type Kind, type Operation, scopeOf } from './commands';

/** The service remembers a key for a day at least. An hour is left for clocks that differ and for slow answers. */
export const SAFE_FOR = 23 * 3600 * 1000;

export type Answer<K extends Kind> =
  | { status: 'done'; result: Done<K> }
  /** The service said no, or nothing was sent at all. */
  | { status: 'refused'; error: unknown }
  /** Nobody knows whether it was carried out. */
  | { status: 'lost'; error: unknown };

export type Draft<K extends Kind> = Pick<Operation<K>, 'kind' | 'target' | 'input' | 'words'>;

export interface Operations {
  /** Sends something new with a key of its own. */
  send<K extends Kind>(draft: Draft<K>, onSending?: (operation: Operation<K>) => void): Promise<Answer<K>>;
  /** Repeats exactly what was sent before, with the same key, so it cannot happen twice. */
  sendAgain<K extends Kind>(operation: Operation<K>): Promise<Answer<K>>;
  /** The unanswered operation of this kind on the same account, payment or transaction. */
  find<K extends Kind>(kind: K, target: string): Operation<K> | null;
  /** All unanswered operations of this person, the oldest first. The array changes only when they do. */
  unanswered: () => Operation[];
  /** Only for somebody who was told that the outcome stays unknown. */
  forget(operation: Operation): void;
  subscribe: (changed: () => void) => () => void;
}

interface Entry {
  operation: Operation;
  /** An attempt went out and no answer came back. */
  lost: boolean;
  sending: boolean;
  /** False if the browser had no room for it, so that it lasts only as long as the page. */
  saved: boolean;
}

const PREFIX = 'counterpost.unanswered.';

/** Characters. Browsers keep about five million per origin. */
const MOST_STORED = 1_000_000;

/**
 * Sends operations and keeps each until its outcome is known. The key and the content are stored before anything is sent:
 * whatever happens to the page or the session, the same person can ask again with the same key instead of guessing.
 */
export function createOperations(
  carryOut: <K extends Kind>(operation: Operation<K>) => Promise<Done<K>>,
  session: Pick<Session, 'subject' | 'can'>,
  /** After every attempt, because the numbers on the page may be old. */
  onSettled: () => void = () => undefined,
  storage: Storage = window.sessionStorage,
): Operations {
  const entries = new Map(restore(storage, session.subject).map((entry) => [entry.operation.key, entry]));
  const listeners = new Set<() => void>();
  const listLost = () => [...entries.values()].filter(({ lost }) => lost).map(({ operation }) => operation);
  let lost = listLost();

  const publish = () => {
    lost = listLost();
    for (const changed of listeners) changed();
  };
  const remove = ({ key }: Operation) => {
    entries.delete(key);
    storage.removeItem(PREFIX + key);
    publish();
  };

  const attempt = async <K extends Kind>(operation: Operation<K>): Promise<Answer<K>> => {
    const entry = entries.get(operation.key);
    if (!entry || entry.sending || isTooLate(operation)) return { status: 'lost', error: null };
    entry.sending = true;
    try {
      const result = await carryOut(operation);
      remove(operation);
      return { status: 'done', result };
    } catch (error) {
      if (entry.lost ? !isAnswer(error) : error instanceof AnswerLost) {
        entry.lost = true;
        publish();
        return { status: 'lost', error };
      }
      remove(operation);
      return { status: 'refused', error };
    } finally {
      entry.sending = false;
      onSettled();
    }
  };

  // The page can be left with something that is on its way, or that could not be stored.
  window.addEventListener('beforeunload', (event) => {
    if ([...entries.values()].some(({ sending, saved }) => sending || !saved)) event.preventDefault();
  });

  const find = <K extends Kind>(kind: K, target: string) =>
    (lost.find((other) => other.kind === kind && other.target === target) ?? null) as Operation<K> | null;

  return {
    send: (draft, onSending) => {
      // Asked again here, because the page that offered it may be older than the session.
      if (!session.can(scopeOf(draft.kind))) {
        const error = new Refused(403, 'forbidden', 'Your user may not do this.');
        return Promise.resolve({ status: 'refused', error });
      }
      if (find(draft.kind, draft.target)) {
        return Promise.reject(new Error('The last operation of this kind has no answer yet. Send it again.'));
      }
      const operation = {
        ...draft,
        key: crypto.randomUUID(),
        since: Date.now(),
        subject: session.subject,
      };
      entries.set(operation.key, { operation, lost: false, sending: false, saved: save(storage, operation) });
      onSending?.(operation);
      return attempt(operation);
    },
    sendAgain: attempt,
    find,
    unanswered: () => lost,
    forget: remove,
    subscribe: (changed) => {
      listeners.add(changed);
      return () => {
        listeners.delete(changed);
      };
    },
  };
}

export function isTooLate({ since }: Operation): boolean {
  return Date.now() - since >= SAFE_FOR;
}

/**
 * After an attempt without an answer, only the service itself can say that nothing was done. A proxy that turns the
 * second attempt away knows nothing about the first.
 */
function isAnswer(error: unknown): boolean {
  return (
    error instanceof Refused &&
    error.fromService &&
    [400, 404, 409, 422].includes(error.status) &&
    // Says that the key is known, not what became of it.
    error.code !== 'idempotency_key_reused'
  );
}

function save(storage: Storage, operation: Operation): boolean {
  const text = JSON.stringify(operation);
  // A large settlement file would leave no room for what moves money.
  if (text.length > MOST_STORED) return false;
  try {
    storage.setItem(PREFIX + operation.key, text);
    return true;
  } catch {
    return false;
  }
}

/** What an earlier page of this tab left behind. What belongs to somebody else stays where it is and is not shown. */
function restore(storage: Storage, subject: string): Entry[] {
  return Object.keys(storage)
    .filter((name) => name.startsWith(PREFIX))
    .map((name) => JSON.parse(storage.getItem(name) ?? '') as Operation)
    .filter((operation) => operation.subject === subject)
    .sort((a, b) => a.since - b.since)
    .map((operation) => ({ operation, lost: true, sending: false, saved: true }));
}
