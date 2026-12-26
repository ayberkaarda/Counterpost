import { createContext, useContext } from 'react';

/** An operation that the person gave up while nobody knew whether it went through. */
export interface Unanswered {
  /** For example "deposit 25.50 EUR". */
  deed: string;
  /** Where to look for it, for example "the statement". */
  where: string;
  /** Numbers from before this time cannot contain it. */
  since: number;
}

export const LeaveUnansweredContext = createContext<(operation: Omit<Unanswered, 'since'>) => void>(
  () => undefined,
);

export function useLeaveUnanswered() {
  return useContext(LeaveUnansweredContext);
}
