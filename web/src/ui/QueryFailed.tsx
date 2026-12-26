import { AnswerLost, Refused } from '../api/client';
import { SessionUnavailable } from '../auth/session';
import { sessionHasEnded, useConsole } from '../app/console';
import { Message } from './Message';

interface Props {
  error: unknown;
  retry: () => unknown;
  /** What was asked for, for example "account CUST-0417". */
  what: string;
  heading?: 'h1' | 'h2';
}

/** One explanation for every way in which reading can fail. */
export function QueryFailed({ error, retry, what, heading = 'h2' }: Props) {
  const { session } = useConsole();
  // The session bar has the button.
  if (sessionHasEnded(error)) {
    return (
      <Message title="Your session has ended" heading={heading}>
        <p>Sign in again to see {what}.</p>
      </Message>
    );
  }
  if (error instanceof Refused && error.status === 403) {
    return (
      <Message title="No permission" heading={heading}>
        <p>The user {session.name} may not read the ledger. Ask an administrator for the role.</p>
      </Message>
    );
  }
  // An ID that cannot exist is refused with 400, one that does not exist with 404.
  if (error instanceof Refused && (error.status === 404 || error.status === 400)) {
    return (
      <Message title="Not found" heading={heading}>
        <p>There is no {what}. Check the ID.</p>
      </Message>
    );
  }
  return (
    <Message title="No answer" heading={heading}>
      <p>
        {error instanceof AnswerLost
          ? 'The service did not answer'
          : error instanceof SessionUnavailable
            ? 'Your sign-in could not be renewed just now'
            : 'Something went wrong'}
        , so {what} cannot be shown.
      </p>
      <button type="button" className="button" onClick={() => void retry()}>
        Try again
      </button>
    </Message>
  );
}
