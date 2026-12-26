import { Navigate, type RouteObject } from 'react-router';
import { AccountPage } from '../accounts/AccountPage';
import { AccountsPage } from '../accounts/AccountsPage';
import { PaymentPage } from '../payments/PaymentPage';
import { PaymentsPage } from '../payments/PaymentsPage';
import { RunPage } from '../reconciliation/RunPage';
import { RunsPage } from '../reconciliation/RunsPage';
import { Layout } from './Layout';
import { PageCrashed, PageNotFound } from './PageNotFound';

export const routes: RouteObject[] = [
  {
    element: <Layout />,
    errorElement: <PageCrashed />,
    children: [
      { path: '/', element: <Navigate to="/accounts" replace /> },
      { path: '/accounts', element: <AccountsPage /> },
      { path: '/accounts/:id', element: <AccountPage /> },
      { path: '/payments', element: <PaymentsPage /> },
      { path: '/payments/:id', element: <PaymentPage /> },
      { path: '/reconciliation', element: <RunsPage /> },
      { path: '/reconciliation/:id', element: <RunPage /> },
      { path: '*', element: <PageNotFound /> },
    ],
  },
];
