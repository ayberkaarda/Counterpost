import { Message } from '../ui/Message';

/** The console could not even sign in: its settings or the identity provider did not answer. */
export function StartFailed() {
  return (
    <main className="page" style={{ paddingTop: '20vh' }}>
      <Message title="The console could not start" heading="h1">
        <p>The sign-in service did not answer, or the sign-in was not finished.</p>
        <button
          type="button"
          className="button"
          onClick={() => {
            window.location.reload();
          }}
        >
          Try again
        </button>
      </Message>
    </main>
  );
}
