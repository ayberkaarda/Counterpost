import { ErrorResponse, ErrorTimeout, User, UserManager } from 'oidc-client-ts';
import { describe, expect, it, vi } from 'vitest';
import { openSession, safePath, SessionExpired, SessionUnavailable } from './session';

it('returns only to paths of the console', () => {
  expect(safePath('/accounts/CUST-0417?asOf=x')).toBe('/accounts/CUST-0417?asOf=x');
  for (const foreign of [
    'https://evil.test',
    '//evil.test',
    '/\\evil.test',
    'javascript:alert(1)',
    undefined,
    7,
  ]) {
    expect(safePath(foreign)).toBe('/');
  }
});

describe('token', () => {
  /** A session whose access token is about to end, and what the identity provider says to the renewal. */
  async function renewedWith(answer: () => Promise<User | null>) {
    const user = (token: string, expires_at: number) =>
      new User({
        access_token: token,
        token_type: 'Bearer',
        scope: 'openid',
        expires_at,
        profile: { sub: '1', iss: 'x', aud: 'console', exp: 0, iat: 0 },
      });
    vi.spyOn(UserManager.prototype, 'signinCallback').mockResolvedValue(user('old', Date.now() / 1000 + 5));
    vi.spyOn(UserManager.prototype, 'signinSilent')
      .mockImplementationOnce(answer)
      .mockResolvedValue(user('new', Date.now() / 1000 + 300));
    window.history.replaceState(null, '', '/?state=x&code=y');
    const session = await openSession('http://issuer.test');
    if (!session) throw new Error('No session');
    return session;
  }

  it.each(['invalid_grant', 'login_required'])('ends the session on %s', async (error) => {
    const session = await renewedWith(() => Promise.reject(new ErrorResponse({ error })));
    await expect(session.token()).rejects.toBeInstanceOf(SessionExpired);
  });

  it.each<Error>([
    new TypeError('Failed to fetch'),
    new ErrorTimeout('IFrame timed out'),
    new ErrorResponse({ error: 'temporarily_unavailable' }),
  ])('takes "%s" for a short problem and tries again', async (error) => {
    const session = await renewedWith(() => Promise.reject(error));
    await expect(session.token()).rejects.toBeInstanceOf(SessionUnavailable);
    await expect(session.token()).resolves.toBe('new');
  });
});
