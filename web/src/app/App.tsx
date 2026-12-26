import { QueryCache, QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { useState } from 'react';
import { createBrowserRouter } from 'react-router';
import { RouterProvider } from 'react-router/dom';
import { Refused } from '../api/client';
import { carryOut } from '../operations/commands';
import { createOperations } from '../operations/operations';
import { OperationsContext } from '../operations/useOperation';
import { ConsoleContext, type Console, sessionHasEnded } from './console';
import { routes } from './routes';

function createQueryClient() {
  const client: QueryClient = new QueryClient({
    queryCache: new QueryCache({
      // The session works again, so what failed because of it is asked for again.
      onSuccess: () => {
        void client.refetchQueries({
          type: 'active',
          fetchStatus: 'idle',
          predicate: (query) => sessionHasEnded(query.state.error),
        });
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
  return client;
}

export function App({ value }: { value: Console }) {
  const [queries] = useState(createQueryClient);
  const [operations] = useState(() =>
    createOperations(
      (operation) => carryOut(value.api, operation),
      value.session,
      () => void queries.invalidateQueries(),
    ),
  );
  const [router] = useState(() => createBrowserRouter(routes));
  return (
    <ConsoleContext value={value}>
      <OperationsContext value={operations}>
        <QueryClientProvider client={queries}>
          <RouterProvider router={router} />
        </QueryClientProvider>
      </OperationsContext>
    </ConsoleContext>
  );
}
