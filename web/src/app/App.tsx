import { QueryCache, QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { useState } from 'react';
import { createBrowserRouter } from 'react-router';
import { RouterProvider } from 'react-router/dom';
import { Refused } from '../api/client';
import { ConsoleContext, type Console, sessionHasEnded } from './console';
import { routes } from './routes';
import { SessionBar } from './SessionBar';

function createQueryClient(onSession: (ended: boolean) => void) {
  return new QueryClient({
    queryCache: new QueryCache({
      onError: (error) => {
        if (sessionHasEnded(error)) onSession(true);
      },
      onSuccess: () => {
        onSession(false);
      },
    }),
    defaultOptions: {
      queries: {
        staleTime: 5_000,
        // An open tab must not show old balances for long. It rests while the tab is hidden.
        refetchInterval: (query) => (sessionHasEnded(query.state.error) ? false : 15_000),
        refetchOnWindowFocus: true,
        // A refusal does not change by asking again.
        retry: (count, error) => !(error instanceof Refused) && !sessionHasEnded(error) && count < 2,
      },
    },
  });
}

export function App({ value }: { value: Console }) {
  const [ended, setEnded] = useState(false);
  const [queries] = useState(() => createQueryClient(setEnded));
  const [router] = useState(() => createBrowserRouter(routes));
  return (
    <ConsoleContext value={value}>
      <QueryClientProvider client={queries}>
        <RouterProvider router={router} />
        {ended && <SessionBar />}
      </QueryClientProvider>
    </ConsoleContext>
  );
}
