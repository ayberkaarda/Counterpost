import { Link } from 'react-router';
import { Message } from '../ui/Message';
import { useTitle } from './console';

export function PageNotFound() {
  useTitle('Page not found');
  return (
    <Message title="Page not found" heading="h1">
      <p>
        There is nothing at this address. Go to the <Link to="/accounts">accounts</Link>.
      </p>
    </Message>
  );
}

export function PageCrashed() {
  return (
    <main className="page">
      <Message title="This page failed" heading="h1">
        <p>The ledger is not affected. Reload the page to go on.</p>
        <button
          type="button"
          className="button"
          onClick={() => {
            window.location.reload();
          }}
        >
          Reload
        </button>
      </Message>
    </main>
  );
}
