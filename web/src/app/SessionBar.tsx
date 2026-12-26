import { useConsole } from './console';

/** Floats above the page, so that the numbers stay where they are. */
export function SessionBar() {
  const { session } = useConsole();
  return (
    <div className="session-bar" role="alert">
      <p>
        <strong>Your session has ended.</strong> The numbers on this page may be old.
      </p>
      <button type="button" className="button" onClick={() => void session.signIn()}>
        Sign in
      </button>
    </div>
  );
}
