import { useSyncExternalStore } from 'react';

const query = window.matchMedia('(max-width: 47.99rem)');
const subscribe = (changed: () => void) => {
  query.addEventListener('change', changed);
  return () => {
    query.removeEventListener('change', changed);
  };
};

/** True on a phone, where tables become lists. Rendering only one of both keeps the page simple for screen readers. */
export function useNarrow(): boolean {
  return useSyncExternalStore(subscribe, () => query.matches);
}
