import { useEffect, useRef } from 'react';
import { Link, NavLink, Outlet, ScrollRestoration, useLocation } from 'react-router';
import { Logo } from '../ui/Logo';
import { Bars } from './Bars';
import { useConsole } from './console';
import './Layout.css';

const SECTIONS = [
  ['/accounts', 'Accounts'],
  ['/payments', 'Payments'],
  ['/reconciliation', 'Reconciliation'],
] as const;

export function Layout() {
  const { session, sampleData } = useConsole();
  const main = useRef<HTMLElement>(null);
  const { pathname } = useLocation();
  const shown = useRef(pathname);

  // A new page starts at its beginning for the keyboard and for screen readers too.
  useEffect(() => {
    if (shown.current === pathname) return;
    shown.current = pathname;
    main.current?.focus({ preventScroll: true });
  }, [pathname]);

  return (
    <>
      <a className="skip" href="#main">
        Skip to content
      </a>
      <header className="header">
        <div className="header-inner">
          <Link to="/accounts" className="header-logo" aria-label="Counterpost, accounts">
            <Logo />
          </Link>
          <nav className="header-nav" aria-label="Main">
            {SECTIONS.map(([path, name]) => (
              <NavLink key={path} to={path} className="header-link" data-text={name}>
                {name}
              </NavLink>
            ))}
          </nav>
          <div className="header-user">
            <p className="header-who">
              {sampleData && <span>Sample data</span>}
              <span className="header-name" title={session.name}>
                {session.name}
              </span>
            </p>
            <button type="button" className="header-out" onClick={() => void session.signOut()}>
              Sign out
            </button>
          </div>
        </div>
      </header>
      <main id="main" ref={main} tabIndex={-1} className="page">
        <Outlet />
      </main>
      <Bars />
      <ScrollRestoration />
    </>
  );
}
