import { ErrorResponse, InMemoryWebStorage, UserManager, WebStorageStateStore } from 'oidc-client-ts';

export type Scope = 'ledger:read' | 'ledger:write' | 'reconciliation:write';

/** Who is signed in. The access token stays in memory and is never written to the browser's storage. */
export interface Session {
  name: string;
  /** Identifies the person at the identity provider. A name can change or be used again. */
  subject: string;
  can(scope: Scope): boolean;
  token(): Promise<string>;
  /** Leaves the page and comes back to it with a new session. */
  signIn(): Promise<void>;
  signOut(): Promise<void>;
}

/**
 * Signs the user in with the authorization code flow and PKCE. Returns null while the browser is on its way to the
 * identity provider. A reload asks the provider again, which answers without a login as long as its own session lasts.
 */
export async function openSession(issuer: string): Promise<Session | null> {
  const manager = new UserManager({
    authority: issuer,
    client_id: 'console',
    redirect_uri: `${window.location.origin}/`,
    post_logout_redirect_uri: `${window.location.origin}/`,
    scope: 'openid',
    userStore: new WebStorageStateStore({ store: new InMemoryWebStorage() }),
    stateStore: new WebStorageStateStore({ store: window.sessionStorage }),
    automaticSilentRenew: false,
  });
  const signIn = () => manager.signinRedirect({ state: window.location.pathname + window.location.search });

  const query = new URLSearchParams(window.location.search);
  if (!query.has('state') || !(query.has('code') || query.has('error'))) {
    await signIn();
    return null;
  }

  const user = await manager.signinCallback().catch((error: unknown) => {
    // A stale answer, for example after the back button. Remove it, so that a reload starts over.
    window.history.replaceState(null, '', '/');
    throw error;
  });
  if (!user) throw new Error('The identity provider sent no session.');
  window.history.replaceState(null, '', safePath(user.state));

  const scopes = new Set(user.scopes);
  let current = user;
  let renewal: Promise<string> | undefined;
  return {
    name: user.profile.preferred_username ?? user.profile.sub,
    // Unique only together with the provider that issued it.
    subject: `${user.profile.iss} ${user.profile.sub}`,
    can: (scope) => scopes.has(scope),
    token: async () => {
      if ((current.expires_in ?? 0) > 30) return current.access_token;
      renewal ??= manager
        .signinSilent()
        .then((renewed) => {
          if (!renewed) throw new SessionExpired();
          current = renewed;
          return renewed.access_token;
        })
        .catch((error: unknown) => {
          throw hasRefused(error) ? new SessionExpired() : new SessionUnavailable();
        })
        .finally(() => {
          renewal = undefined;
        });
      return renewal;
    },
    signIn,
    signOut: () => manager.signoutRedirect(),
  };
}

export class SessionExpired extends Error {
  constructor() {
    super('Your session has ended. Sign in again.');
  }
}

/** The session could not be renewed just now, for example without a network. It may work again in a moment. */
export class SessionUnavailable extends Error {
  constructor() {
    super('Your sign-in could not be renewed just now.');
  }
}

/** Answers of an identity provider that say something about the provider, not about the session. */
const TEMPORARY = ['server_error', 'temporarily_unavailable'];

function hasRefused(error: unknown): boolean {
  if (error instanceof SessionExpired) return true;
  return error instanceof ErrorResponse && !TEMPORARY.includes(error.error ?? '');
}

/** Only a path of this application. Anything else could lead to a foreign page. */
export function safePath(state: unknown): string {
  return typeof state === 'string' && /^\/(?![/\\])/.test(state) ? state : '/';
}
